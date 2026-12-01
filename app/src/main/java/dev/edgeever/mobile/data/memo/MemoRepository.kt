package dev.edgeever.mobile.data.memo

import androidx.room.withTransaction
import dev.edgeever.mobile.core.database.DraftDao
import dev.edgeever.mobile.core.database.EdgeEverDatabase
import dev.edgeever.mobile.core.database.MemoDao
import dev.edgeever.mobile.core.database.NotebookDao
import dev.edgeever.mobile.core.database.PendingOperationDao
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.database.entity.PendingOperationEntity
import dev.edgeever.mobile.core.network.ApiErrorKind
import dev.edgeever.mobile.core.network.ApiErrorMapper
import dev.edgeever.mobile.core.network.ApiException
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.network.EdgeEverMemoApi
import dev.edgeever.mobile.core.network.dto.*
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.core.security.StoredCredential
import dev.edgeever.mobile.data.sync.OfflineOperation
import dev.edgeever.mobile.data.sync.OfflineOperationType as Op
import dev.edgeever.mobile.data.sync.OfflineSyncPolicy
import dev.edgeever.mobile.data.sync.OfflineSyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SaveContentResult {
    data class Success(val memo: MemoDetailDto) : SaveContentResult
    /** Room transaction committed. This is not an acknowledgement from the server. */
    data class Queued(val memo: MemoDetailDto, val operationId: String) : SaveContentResult
    data class Conflict(val failure: ApiFailure) : SaveContentResult
    data class Failure(val failure: ApiFailure) : SaveContentResult
}

/** Room is authoritative for UI; every mutation and its durable outbox intent commit together. */
@Singleton
class MemoRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val memoDao: MemoDao,
    private val notebookDao: NotebookDao,
    private val credentialStore: CredentialStore,
    private val database: EdgeEverDatabase,
    private val pendingDao: PendingOperationDao,
    private val draftDao: DraftDao,
    private val scheduler: OfflineSyncScheduler,
) {
    private val apiCache = ConcurrentHashMap<String, EdgeEverMemoApi>()
    private val uploadMutex = Mutex()

    init { scheduler.ensureRecovery() }

    private fun apiFor(baseUrl: String): EdgeEverMemoApi = apiCache.getOrPut(baseUrl) {
        Retrofit.Builder().baseUrl("${baseUrl.trimEnd('/')}/").client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build().create(EdgeEverMemoApi::class.java)
    }

    private suspend fun credential(baseUrl: String): StoredCredential =
        credentialStore.loadForBaseUrl(baseUrl) ?: throw ApiException(failure("no_credential", "本地没有该实例的凭据", ApiErrorKind.UNAUTHORIZED))

    private fun account(credential: StoredCredential) = credentialStore.accountKeyOf(credential.baseUrl, credential.userId)
    private suspend fun auth(baseUrl: String): Pair<String, String> = credential(baseUrl).let { "Bearer ${it.token}" to account(it) }

    fun observeMemos(accountId: String, notebookId: String?) = memoDao.observeMemos(accountId, notebookId)
    fun observeMemosByTag(accountId: String, tag: String) = memoDao.observeMemosByTag(accountId, tag)
    fun observeTagGroups(accountId: String) = memoDao.observeTagGroups(accountId)
    fun observeNotebooks(accountId: String) = notebookDao.observeNotebooks(accountId)
    fun observeMemo(accountId: String, memoId: String) = memoDao.observeMemo(accountId, memoId)
    fun observeTrash(accountId: String) = memoDao.observeTrash(accountId)
    fun searchLocal(accountId: String, query: String): Flow<List<MemoEntity>> = memoDao.searchLocal(accountId, query.trim())
    fun observeQueue(accountId: String) = pendingDao.observeQueue(accountId)
    fun observePendingCount(accountId: String) = pendingDao.observePendingCount(accountId)
    fun requestSync() = scheduler.requestUpload()

    /** Search results never become a complete snapshot and never trigger cleanup. */
    suspend fun searchSummaries(baseUrl: String, query: String): Result<List<MemoEntity>> = ioResult {
        val (header, accountId) = auth(baseUrl)
        val body = checked(apiFor(baseUrl).listMemos(authorization = header, query = query, limit = 100))
        body.memos.map { MemoMapper.summaryToEntity(it, accountId) }
    }

    suspend fun refreshNotebooks(baseUrl: String): Result<Int> = ioResult {
        val (header, accountId) = auth(baseUrl)
        val items = checked(apiFor(baseUrl).listNotebooks(header)).notebooks
        database.withTransaction { notebookDao.upsertAll(items.map { MemoMapper.toEntity(it, accountId) }) }
        items.size
    }

    /** Only a fully fetched, unfiltered active snapshot is eligible for protected orphan cleanup. */
    suspend fun refreshMemos(
        baseUrl: String,
        notebookId: String? = null,
        query: String? = null,
        tag: String? = null,
        trash: Boolean = false,
        includeDescendants: Boolean = true,
    ): Result<Int> = ioResult {
        val (header, accountId) = auth(baseUrl)
        val remoteNotebook = notebookId?.let { notebookDao.get(accountId, it)?.remoteId ?: it }
        if (remoteNotebook?.startsWith(LOCAL_PREFIX) == true) return@ioResult 0
        val ids = linkedSetOf<String>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        var reportedTotal: Int? = null
        var pages = 0
        do {
            val body = checked(apiFor(baseUrl).listMemos(
                authorization = header, notebookId = remoteNotebook,
                includeDescendants = if (includeDescendants) 1 else null,
                query = query?.takeIf(String::isNotBlank), tag = tag, trash = if (trash) 1 else null,
                limit = 100, cursor = cursor, includeTotal = 1,
            ))
            body.totalCount?.let { reportedTotal = maxOf(reportedTotal ?: 0, it) }
            database.withTransaction {
                body.memos.forEach { dto ->
                    val updated = memoDao.updateSummaryOnly(
                        accountId, dto.id, dto.notebookId, dto.title, dto.excerpt,
                        dto.tags.joinToString(MemoMapper.TAG_SEPARATOR), dto.isPinned, dto.isArchived,
                        dto.isDeleted, dto.revision, dto.createdAt, dto.updatedAt, dto.deletedAt,
                    )
                    if (updated == 0) memoDao.upsert(MemoMapper.summaryToEntity(dto, accountId))
                }
            }
            ids += body.memos.map { it.id }
            cursor = body.nextCursor?.takeIf(String::isNotBlank)
            pages++
            if (cursor != null && !cursors.add(cursor)) error("服务端返回了重复分页游标，本地数据已保留")
        } while (cursor != null && pages < MAX_PAGES)
        /*
         * 对账条件：必须是「全量、未筛选、非回收站」的列表快照。
         *
         * 三个条件缺一不可：
         *   - notebookId / query / tag 为空：否则 ids 只是子集
         *   - !trash：回收站列表天然不含正常笔记，用它当全集会把所有笔记误标为远端已删
         *   - mayCleanSnapshot：分页完整、正文有效性校验通过
         *
         * 首页因此必须显式调用一次 refreshMemos(trash = false)，
         * 只调回收站是不会触发对账的。
         */
        if (notebookId == null && query.isNullOrBlank() && tag == null && !trash &&
            OfflineSyncPolicy.mayCleanSnapshot(cursor, ids.size, reportedTotal)) {
            database.withTransaction { memoDao.markRemoteMissing(accountId, ids.toList()) }
        }
        if (cursor != null) error("分页未完成，本地数据已保留")
        ids.size
    }

    suspend fun loadMemoDetail(baseUrl: String, memoId: String): Result<MemoDetailDto> = ioResult {
        val (header, accountId) = auth(baseUrl)
        val existing = memoDao.getByAnyId(accountId, memoId)
        if (existing != null && (existing.syncState != "SYNCED" || existing.id.startsWith(LOCAL_PREFIX) && existing.remoteId == null)) {
            return@ioResult toDto(existing)
        }
        val remote = checked(apiFor(baseUrl).getMemo(header, existing?.remoteId ?: memoId, includeDeleted = 1)).memo
        memoDao.upsert(MemoMapper.toEntity(remote, accountId, json).copy(contentRevision = remote.revision, contentCachedAt = now()))
        // A concurrent editor/outbox write wins over the response that was in flight.
        memoDao.getByAnyId(accountId, memoId)?.let(::toDto) ?: remote
    }

    /** Blank notebookId is supported offline, including first use before notebook bootstrap. */
    suspend fun createMemo(baseUrl: String, notebookId: String, title: String?, markdown: String): Result<MemoDetailDto> = localResult {
        val cred = credential(baseUrl)
        val accountId = account(cred)
        database.withTransaction {
            val destination = notebookId.takeIf(String::isNotBlank) ?: ensureDefaultNotebook(cred).id
            val timestamp = now()
            val dto = MemoDetailDto(
                id = localId(), notebookId = destination, title = title, contentMarkdown = markdown,
                contentText = markdown, excerpt = markdown.take(200), revision = 0,
                createdAt = timestamp, updatedAt = timestamp,
            )
            memoDao.upsertLocal(MemoMapper.toEntity(dto, accountId, json, "DIRTY").copy(contentCachedAt = timestamp))
            enqueue(cred, Op.CREATE_MEMO, dto.id, OfflineOperation(cred.baseUrl, cred.userId, memo = dto))
            dto
        }
    }

    /** The original editor/draft base is immutable. A newly opened session can only validate it. */
    suspend fun saveContent(
        baseUrl: String, memoId: String, markdown: String,
        baseRevision: Long? = null, baseContentHash: String? = null,
    ): SaveContentResult = withContext(Dispatchers.IO) {
        try {
            val cred = credential(baseUrl)
            val accountId = account(cred)
            val result = database.withTransaction {
                val existing = memoDao.getByAnyId(accountId, memoId) ?: error("笔记未缓存，无法安全保存")
                val draft = draftDao.get(accountId, existing.id)
                val revision = baseRevision ?: draft?.baseRevision ?: existing.contentRevision
                val hash = baseContentHash ?: draft?.baseContentHash ?: existing.contentHash
                val previous = pendingDao.latest(accountId, existing.id)
                val previousPayload = previous?.let { decode(it) }
                val dependsOn = previous?.takeIf {
                    it.state !in setOf("CONFLICT", "FAILED_PERMANENT", "SUPERSEDED") &&
                        (it.state != "SUCCEEDED" ||
                            OfflineSyncPolicy.baseMatches(revision, hash, previousPayload?.baseRevision ?: -1, previousPayload?.baseContentHash.orEmpty()) ||
                            OfflineSyncPolicy.baseMatches(revision, hash, previousPayload?.acknowledgedMemo?.revision ?: -1, previousPayload?.acknowledgedMemo?.contentHash.orEmpty()))
                }?.id
                val isNew = existing.id.startsWith(LOCAL_PREFIX) && existing.remoteId == null
                val missingBase = !isNew && dependsOn == null && (revision == null || hash.isNullOrBlank())
                val timestamp = now()
                val updated = existing.copy(contentMarkdown = markdown, contentText = markdown, contentJson = null,
                    excerpt = markdown.take(200), updatedAt = timestamp, syncState = if (missingBase) "CONFLICT" else "DIRTY")
                memoDao.upsertLocal(updated)
                val dto = toDto(updated)
                val operation = enqueue(cred, Op.CONTENT, existing.id, OfflineOperation(
                    cred.baseUrl, cred.userId, memo = dto, baseRevision = revision, baseContentHash = hash, dependsOn = dependsOn,
                ), state = if (missingBase) "CONFLICT" else "PENDING", errorCode = if (missingBase) "missing_edit_base" else null)
                if (missingBase) SaveContentResult.Conflict(failure("missing_edit_base", "已保留本地内容；缺少原始编辑基准，请先对比远端版本", ApiErrorKind.CONTENT_CONFLICT, 409))
                else SaveContentResult.Queued(dto, operation.id)
            }
            scheduler.requestUpload()
            result
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { SaveContentResult.Failure((e as? ApiException)?.failure ?: failure("local_save_failed", e.message ?: "本地保存失败")) }
    }

    suspend fun updateMetadata(
        baseUrl: String, memoId: String, title: String? = null, tags: List<String>? = null,
        isPinned: Boolean? = null, notebookId: String? = null,
    ): Result<MemoDetailDto> = localResult {
        val cred = credential(baseUrl)
        database.withTransaction {
            val existing = memoDao.getByAnyId(account(cred), memoId) ?: error("笔记未缓存")
            val patch = MemoUpdateRequestDto(title = title, tags = tags, isPinned = isPinned, notebookId = notebookId)
            val updated = existing.copy(title = title ?: existing.title,
                tagsCsv = tags?.distinct()?.joinToString(MemoMapper.TAG_SEPARATOR) ?: existing.tagsCsv,
                isPinned = isPinned ?: existing.isPinned, notebookId = notebookId ?: existing.notebookId,
                updatedAt = now(), syncState = "DIRTY")
            memoDao.upsertLocal(updated)
            enqueue(cred, Op.METADATA, existing.id, OfflineOperation(cred.baseUrl, cred.userId, memo = toDto(updated), metadata = patch,
                baseRevision = existing.revision, baseContentHash = existing.contentHash, dependsOn = predecessor(account(cred), existing.id)))
            toDto(updated)
        }
    }

    suspend fun trashMemo(baseUrl: String, memoId: String): Result<Unit> = changeDeletion(baseUrl, memoId, Op.TRASH).map { }
    suspend fun restoreMemo(baseUrl: String, memoId: String): Result<MemoDetailDto> = changeDeletion(baseUrl, memoId, Op.RESTORE)
    suspend fun deletePermanently(baseUrl: String, memoId: String): Result<Unit> = changeDeletion(baseUrl, memoId, Op.DELETE).map { }

    private suspend fun changeDeletion(baseUrl: String, memoId: String, type: String): Result<MemoDetailDto> = localResult {
        val cred = credential(baseUrl)
        database.withTransaction {
            val existing = memoDao.getByAnyId(account(cred), memoId) ?: error("笔记未缓存")

            /*
             * 服务端已不存在的笔记（remoteMissing）：
             *  - 恢复：不能推回服务端（远端确实没这条了），只能作为本机笔记重新创建，
             *    所以这里直接拒绝恢复，让用户明确选择"另存为新笔记"或"彻底删除"。
             *  - 彻底删除：只清本地记录，不需要排队上传。
             */
            if (existing.remoteMissing) {
                if (type == Op.RESTORE) {
                    error("这条笔记在服务器上已被删除，仅保留在本机；可复制内容另存为新笔记，或直接彻底删除。")
                }
                memoDao.delete(existing.accountId, existing.id)
                // 本机独有的记录，无需排队上传
                toDto(existing)
            } else {
            if (type == Op.DELETE) require(existing.isDeleted) { "请先移入回收站" }
            val deleted = type != Op.RESTORE
            val updated = existing.copy(isDeleted = deleted, deletedAt = if (deleted) now() else null,
                updatedAt = now(), syncState = if (type == Op.DELETE) "PENDING_DELETE" else "DIRTY")
            memoDao.upsertLocal(updated)
            enqueue(cred, type, existing.id, OfflineOperation(cred.baseUrl, cred.userId, memo = toDto(updated),
                baseRevision = existing.revision, baseContentHash = existing.contentHash, dependsOn = predecessor(account(cred), existing.id)))
            toDto(updated)
            }
        }
    }

    suspend fun createNotebook(baseUrl: String, name: String, parentId: String? = null): Result<NotebookDto> = localResult {
        val cred = credential(baseUrl)
        database.withTransaction { createNotebookLocal(cred, name, parentId) }
    }

    suspend fun updateNotebook(
        baseUrl: String, notebookId: String, name: String? = null, parentId: String? = null, sortOrder: Long? = null,
    ): Result<NotebookDto> = localResult {
        val cred = credential(baseUrl)
        database.withTransaction {
            val old = notebookDao.get(account(cred), notebookId) ?: error("笔记本未缓存")
            name?.let { require(it.trim().length in 1..80) { "笔记本名称长度应为1–80" } }
            val updated = old.copy(name = name?.trim() ?: old.name, parentId = parentId ?: old.parentId,
                sortOrder = sortOrder ?: old.sortOrder, updatedAt = now(), syncState = "DIRTY")
            notebookDao.upsertLocal(updated)
            enqueue(cred, Op.UPDATE_NOTEBOOK, old.id, OfflineOperation(cred.baseUrl, cred.userId, notebook = notebookDto(updated),
                notebookUpdate = NotebookUpdateRequestDto(name?.trim(), parentId, sortOrder), dependsOn = predecessor(account(cred), old.id)))
            notebookDto(updated)
        }
    }

    suspend fun reorderNotebooks(baseUrl: String, notebookIds: List<String>): Result<Unit> = localResult {
        val cred = credential(baseUrl)
        database.withTransaction {
            val items = notebookIds.distinct().map { notebookDao.get(account(cred), it) ?: error("笔记本未缓存") }
            require(items.map { it.parentId }.distinct().size <= 1) { "只能对同层笔记本排序" }
            items.forEachIndexed { index, old ->
                val updated = old.copy(sortOrder = index.toLong(), updatedAt = now(), syncState = "DIRTY")
                notebookDao.upsertLocal(updated)
                enqueue(cred, Op.UPDATE_NOTEBOOK, old.id, OfflineOperation(cred.baseUrl, cred.userId, notebook = notebookDto(updated),
                    notebookUpdate = NotebookUpdateRequestDto(sortOrder = index.toLong()), dependsOn = predecessor(account(cred), old.id)))
            }
        }
    }

    suspend fun deleteNotebook(baseUrl: String, notebookId: String): Result<Unit> = localResult {
        val cred = credential(baseUrl)
        database.withTransaction {
            val accountId = account(cred)
            val old = notebookDao.get(accountId, notebookId) ?: error("笔记本未缓存")
            require(notebookDao.list(accountId).none { it.parentId == old.id }) { "请先移动或删除子笔记本" }
            require(memoDao.listAll(accountId).none { it.notebookId == old.id }) { "请先移动或删除笔记（含回收站）" }
            notebookDao.upsertLocal(old.copy(syncState = "PENDING_DELETE"))
            enqueue(cred, Op.DELETE_NOTEBOOK, old.id, OfflineOperation(cred.baseUrl, cred.userId, notebook = notebookDto(old),
                dependsOn = predecessor(accountId, old.id)))
        }
        Unit
    }

    suspend fun renameTag(baseUrl: String, oldTag: String, newTag: String): Result<Int> = updateTag(baseUrl, oldTag, newTag.trim())
    suspend fun deleteTag(baseUrl: String, tag: String): Result<Int> = updateTag(baseUrl, tag, null)

    private suspend fun updateTag(baseUrl: String, oldTag: String, replacement: String?): Result<Int> = ioResult {
        if (replacement != null) require(replacement.isNotBlank()) { "标签不能为空" }
        val accountId = account(credential(baseUrl))
        val items = memoDao.listActive(accountId).filter { oldTag in MemoMapper.tagsOf(it) }
        items.forEach { memo ->
            val tags = MemoMapper.tagsOf(memo).mapNotNull { if (it == oldTag) replacement else it }.distinct()
            updateMetadata(baseUrl, memo.id, tags = tags).getOrThrow()
        }
        items.size
    }

    /** Explicit retry never discards payloads. Conflicts require an explicit reviewed base via resolveContentConflict. */
    suspend fun retryOperation(operationId: String): Result<Unit> = localResult {
        val operation = pendingDao.get(operationId) ?: error("队列操作不存在")
        require(operation.state != "CONFLICT") { "请先对比并解决冲突" }
        pendingDao.upsert(operation.copy(state = "PENDING", nextAttemptAt = null, lastErrorCode = null, updatedAt = System.currentTimeMillis()))
    }

    suspend fun resolveContentConflict(baseUrl: String, memoId: String, markdown: String, baseRevision: Long, baseContentHash: String): SaveContentResult {
        val cred = credential(baseUrl)
        // Only an explicit resolution supersedes conflicts; ordinary editor autosave never does.
        database.withTransaction { pendingDao.supersedeConflicts(account(cred), memoId, System.currentTimeMillis()) }
        return saveContent(baseUrl, memoId, markdown, baseRevision, baseContentHash)
    }

    /** WorkManager invokes this under CONNECTED constraints; true requests backoff/retry. */
    suspend fun syncPendingOperations(): Boolean = withContext(Dispatchers.IO) {
        uploadMutex.withLock {
            var retry = false
            // RUNNING persisted by a previous process is an unknown outcome, never blindly recreate.
            pendingDao.runnable().filter { it.state == "RUNNING" }.forEach { operation ->
                val state = OfflineSyncPolicy.recoveryState(operation.type)
                recordFailure(operation, state, if (state == "CONFLICT") "create_outcome_unknown" else "interrupted_upload")
            }
            for (candidate in pendingDao.runnable()) {
                val operation = pendingDao.get(candidate.id) ?: continue
                if (pendingDao.unresolved(operation.accountId, operation.entityId).firstOrNull()?.id != operation.id) continue
                if ((operation.nextAttemptAt ?: 0) > System.currentTimeMillis()) { retry = true; continue }
                val payload = try { decode(operation) } catch (e: Exception) {
                    recordFailure(operation, "FAILED_PERMANENT", "invalid_local_payload"); continue
                }
                val previous = payload.dependsOn?.let { pendingDao.get(it) }
                if (!OfflineSyncPolicy.predecessorAllowsUpload(previous?.state)) {
                    if (previous?.state in setOf("CONFLICT", "FAILED_PERMANENT")) recordFailure(operation, "CONFLICT", "dependency_conflict")
                    else retry = true
                    continue
                }
                val previousPayload = previous?.takeIf { it.state == "SUCCEEDED" }?.let { decode(it) }
                val effective = payload.copy(
                    baseRevision = previousPayload?.acknowledgedMemo?.revision ?: payload.baseRevision,
                    baseContentHash = previousPayload?.acknowledgedMemo?.contentHash ?: payload.baseContentHash,
                )
                val cred = credentialStore.load(payload.baseUrl, payload.userId)
                if (cred == null || account(cred) != operation.accountId) {
                    recordFailure(operation, "RETRY_WAIT", "no_credential"); retry = true; continue
                }
                val running = operation.copy(state = "RUNNING", attemptCount = operation.attemptCount + 1, updatedAt = System.currentTimeMillis())
                pendingDao.upsert(running)
                try {
                    val result = upload(running, effective, "Bearer ${cred.token}")
                    acknowledge(running, payload, result)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) {
                    val problem = (e as? ApiException)?.failure ?: failure("network_error", "网络连接失败")
                    val createUnknown = running.type in setOf(Op.CREATE_MEMO, Op.CREATE_NOTEBOOK) &&
                        (problem.httpStatus == 0 || problem.httpStatus >= 500 || problem.httpStatus == 408)
                    val state = when {
                        createUnknown || problem.httpStatus == 409 || problem.httpStatus == 428 -> "CONFLICT"
                        OfflineSyncPolicy.retryable(problem.httpStatus) || problem.httpStatus == 401 -> "RETRY_WAIT"
                        else -> "FAILED_PERMANENT"
                    }
                    recordFailure(running, state, if (createUnknown) "create_outcome_unknown" else problem.code)
                    if (state == "RETRY_WAIT") retry = true
                }
            }
            retry
        }
    }

    private data class UploadResult(val memo: MemoDetailDto? = null, val notebook: NotebookDto? = null)

    private suspend fun upload(operation: PendingOperationEntity, payload: OfflineOperation, header: String): UploadResult {
        val api = apiFor(payload.baseUrl)
        val local = memoDao.getByAnyId(operation.accountId, operation.entityId)
        val remoteId = local?.remoteId ?: operation.entityId
        val memo = payload.memo
        fun revisionConflict(): Nothing = throw ApiException(failure("revision_conflict", "远端已经更改，本地内容已保留", ApiErrorKind.REVISION_CONFLICT, 409))
        return when (operation.type) {
            Op.CREATE_MEMO -> {
                requireNotNull(memo)
                val notebookId = remoteNotebookId(operation.accountId, memo.notebookId)
                UploadResult(memo = checked(api.createMemo(header, MemoCreateRequestDto(notebookId, memo.title,
                    contentMarkdown = memo.contentMarkdown.orEmpty(), tags = memo.tags))).memo)
            }
            Op.CONTENT -> {
                requireNotNull(memo)
                val session = checked(api.createEditSession(header, remoteId)).editSession
                if (!OfflineSyncPolicy.baseMatches(payload.baseRevision, payload.baseContentHash, session.baseRevision, session.baseContentHash)) {
                    val remote = checked(api.getMemo(header, remoteId, includeDeleted = 1)).memo
                    if (remote.contentMarkdown == memo.contentMarkdown) UploadResult(memo = remote)
                    else revisionConflict()
                } else UploadResult(memo = checked(api.updateMemo(header, remoteId, MemoUpdateRequestDto(
                    editSessionId = session.id, expectedRevision = payload.baseRevision,
                    expectedContentHash = payload.baseContentHash, contentMarkdown = memo.contentMarkdown.orEmpty(),
                ))).memo)
            }
            Op.METADATA -> {
                val patch = requireNotNull(payload.metadata)
                val target = patch.notebookId?.let { remoteNotebookId(operation.accountId, it) }
                UploadResult(memo = checked(api.updateMemo(header, remoteId, patch.copy(
                    notebookId = target, expectedRevision = payload.baseRevision,
                ))).memo)
            }
            Op.TRASH, Op.RESTORE, Op.DELETE -> {
                val remoteResponse = api.getMemo(header, remoteId, includeDeleted = 1)
                if (operation.type == Op.DELETE && remoteResponse.code() == 404) return UploadResult()
                val remote = checked(remoteResponse).memo
                val alreadyApplied = operation.type == Op.TRASH && remote.isDeleted || operation.type == Op.RESTORE && !remote.isDeleted
                if (alreadyApplied) UploadResult(memo = remote)
                else {
                    if (payload.baseRevision == null || remote.revision != payload.baseRevision) revisionConflict()
                    when (operation.type) {
                        Op.RESTORE -> UploadResult(memo = checked(api.restoreMemo(header, remoteId)).memo)
                        Op.DELETE -> { checked(api.deleteMemo(header, remoteId, permanent = 1)); UploadResult() }
                        else -> {
                            checked(api.deleteMemo(header, remoteId))
                            UploadResult(memo = checked(api.getMemo(header, remoteId, includeDeleted = 1)).memo)
                        }
                    }
                }
            }
            Op.CREATE_NOTEBOOK -> {
                val notebook = requireNotNull(payload.notebook)
                val parent = notebook.parentId?.let { remoteNotebookId(operation.accountId, it) }
                UploadResult(notebook = checked(api.createNotebook(header, mapOf("name" to notebook.name, "parentId" to parent))).notebook)
            }
            Op.UPDATE_NOTEBOOK -> {
                val notebook = notebookDao.get(operation.accountId, operation.entityId) ?: error("笔记本不存在")
                val patch = requireNotNull(payload.notebookUpdate)
                UploadResult(notebook = checked(api.updateNotebook(header, notebook.remoteId ?: notebook.id,
                    patch.copy(parentId = patch.parentId?.let { remoteNotebookId(operation.accountId, it) }))).notebook)
            }
            Op.DELETE_NOTEBOOK -> {
                val notebook = notebookDao.get(operation.accountId, operation.entityId) ?: return UploadResult()
                val response = api.deleteNotebook(header, notebook.remoteId ?: notebook.id)
                if (response.code() != 404) checked(response)
                UploadResult()
            }
            else -> throw ApiException(failure("unsupported_local_operation", "不支持的本地队列操作", http = 400))
        }
    }

    private suspend fun acknowledge(operation: PendingOperationEntity, payload: OfflineOperation, result: UploadResult) = database.withTransaction {
        pendingDao.upsert(operation.copy(state = "SUCCEEDED", lastErrorCode = null, nextAttemptAt = null,
            payloadJson = encode(payload.copy(acknowledgedMemo = result.memo, acknowledgedNotebook = result.notebook)), updatedAt = System.currentTimeMillis()))
        val hasNewer = pendingDao.unresolved(operation.accountId, operation.entityId).isNotEmpty()
        val local = memoDao.getByAnyId(operation.accountId, operation.entityId)
        when {
            operation.type == Op.DELETE -> {
                if (!hasNewer && draftDao.get(operation.accountId, operation.entityId) == null) memoDao.delete(operation.accountId, operation.entityId)
            }
            result.memo != null && local != null -> {
                val remote = result.memo
                if (hasNewer || draftDao.get(operation.accountId, local.id) != null) {
                    memoDao.upsertLocal(local.copy(remoteId = remote.id, revision = remote.revision,
                        contentRevision = remote.revision, contentHash = remote.contentHash,
                        syncState = if (hasNewer) local.syncState else "SYNCED"))
                } else {
                    memoDao.upsertLocal(MemoMapper.toEntity(remote, operation.accountId, json).copy(id = local.id,
                        remoteId = remote.id, notebookId = memoDao.localNotebookId(operation.accountId, remote.notebookId) ?: remote.notebookId,
                        contentRevision = remote.revision, contentCachedAt = now()))
                }
            }
            operation.type == Op.DELETE_NOTEBOOK -> if (!hasNewer) notebookDao.delete(operation.accountId, operation.entityId)
            result.notebook != null -> {
                val old = notebookDao.get(operation.accountId, operation.entityId)
                val remote = result.notebook
                if (old != null) {
                    if (hasNewer) notebookDao.upsertLocal(old.copy(remoteId = remote.id))
                    else notebookDao.upsertLocal(MemoMapper.toEntity(remote, operation.accountId).copy(id = old.id, remoteId = remote.id,
                        parentId = remote.parentId?.let { notebookDao.get(operation.accountId, it)?.id ?: it }))
                }
            }
        }
    }

    private suspend fun recordFailure(operation: PendingOperationEntity, state: String, code: String) = database.withTransaction {
        val timestamp = System.currentTimeMillis()
        val delay = minOf(3_600_000L, 30_000L * (1L shl operation.attemptCount.coerceIn(0, 7)))
        pendingDao.upsert(operation.copy(state = state, lastErrorCode = code, updatedAt = timestamp,
            nextAttemptAt = if (state == "RETRY_WAIT") timestamp + delay else null))
        if (state == "CONFLICT") {
            memoDao.getByAnyId(operation.accountId, operation.entityId)?.let {
                if (it.syncState != "PENDING_DELETE") memoDao.upsertLocal(it.copy(syncState = "CONFLICT"))
            }
        }
    }

    private suspend fun remoteNotebookId(accountId: String, id: String): String {
        val notebook = notebookDao.get(accountId, id)
        val remote = notebook?.remoteId ?: id
        if (remote.startsWith(LOCAL_PREFIX)) throw ApiException(failure("notebook_pending", "笔记本尚未同步"))
        return remote
    }

    private suspend fun predecessor(accountId: String, entityId: String): String? =
        pendingDao.latest(accountId, entityId)?.takeIf { it.state !in setOf("SUCCEEDED", "SUPERSEDED") }?.id

    private suspend fun enqueue(cred: StoredCredential, type: String, id: String, payload: OfflineOperation,
        state: String = "PENDING", errorCode: String? = null): PendingOperationEntity {
        val timestamp = System.currentTimeMillis()
        val operation = PendingOperationEntity(UUID.randomUUID().toString(), account(cred), type, id, encode(payload), state,
            attemptCount = 0, lastErrorCode = errorCode, nextAttemptAt = null, createdAt = timestamp, updatedAt = timestamp)
        pendingDao.upsert(operation)
        return operation
    }

    private suspend fun ensureDefaultNotebook(cred: StoredCredential): NotebookDto {
        val existing = notebookDao.list(account(cred)).firstOrNull { it.name == "未分类" } ?: notebookDao.list(account(cred)).firstOrNull()
        return existing?.let(::notebookDto) ?: createNotebookLocal(cred, "未分类", null)
    }

    private suspend fun createNotebookLocal(cred: StoredCredential, name: String, parentId: String?): NotebookDto {
        require(name.trim().length in 1..80) { "笔记本名称长度应为1–80" }
        val timestamp = now()
        val dto = NotebookDto(id = localId(), name = name.trim(), parentId = parentId, createdAt = timestamp, updatedAt = timestamp)
        notebookDao.upsertLocal(MemoMapper.toEntity(dto, account(cred)).copy(syncState = "DIRTY"))
        enqueue(cred, Op.CREATE_NOTEBOOK, dto.id, OfflineOperation(cred.baseUrl, cred.userId, notebook = dto))
        return dto
    }

    private fun toDto(entity: MemoEntity) = MemoDetailDto(
        id = entity.id, notebookId = entity.notebookId, title = entity.title, excerpt = entity.excerpt,
        tags = MemoMapper.tagsOf(entity), isPinned = entity.isPinned, isArchived = entity.isArchived,
        isDeleted = entity.isDeleted, revision = entity.contentRevision ?: entity.revision,
        createdAt = entity.createdAt, updatedAt = entity.updatedAt, deletedAt = entity.deletedAt,
        contentJson = entity.contentJson?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() },
        contentMarkdown = entity.contentMarkdown, contentText = entity.contentText, contentHash = entity.contentHash,
    )

    private fun notebookDto(entity: NotebookEntity) = NotebookDto(
        id = entity.id, name = entity.name, parentId = entity.parentId, slug = entity.slug, icon = entity.icon,
        color = entity.color, textColor = entity.textColor, colorTarget = entity.colorTarget, isBold = entity.isBold,
        iconInverted = entity.iconInverted, rowInverted = entity.rowInverted, sortOrder = entity.sortOrder,
        memoCount = entity.memoCount, lastMemoUpdatedAt = entity.lastMemoUpdatedAt, createdAt = entity.createdAt, updatedAt = entity.updatedAt,
    )

    private fun encode(payload: OfflineOperation) = json.encodeToString(OfflineOperation.serializer(), payload)
    private fun decode(operation: PendingOperationEntity) = json.decodeFromString(OfflineOperation.serializer(), operation.payloadJson)
    private fun now() = Instant.now().toString()
    private fun localId() = "$LOCAL_PREFIX${UUID.randomUUID()}"

    private suspend fun <T> ioResult(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try { Result.success(block()) } catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { Result.failure(e) }
    }

    private suspend fun <T> localResult(block: suspend () -> T): Result<T> = ioResult {
        val result = block()
        // The Room result is already durable even if WorkManager enqueue throws during startup.
        runCatching { scheduler.requestUpload() }
        result
    }

    private fun <T : Any> checked(response: Response<T>): T {
        if (!response.isSuccessful) throw parseError(response)
        return response.body() ?: throw ApiException(failure("empty_body", "服务端返回空响应体"))
    }

    private fun failure(code: String, message: String, kind: ApiErrorKind = ApiErrorKind.UNKNOWN, http: Int = 0) =
        ApiFailure(kind, http, code, message)

    private fun parseError(response: Response<*>): ApiException {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull()
        val error = raw?.let { runCatching { json.decodeFromString(ApiErrorResponseDto.serializer(), it).error }.getOrNull() }
        val details = (error?.details as? JsonObject)?.mapValues { (_, value) ->
            when (value) {
                is JsonPrimitive -> value.content
                is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(",")
                else -> value.toString()
            }
        }
        return ApiException(ApiErrorMapper.from(response.code(), error?.code, error?.message, details))
    }

    private companion object {
        const val LOCAL_PREFIX = "local-"
        const val MAX_PAGES = 200
    }
}
