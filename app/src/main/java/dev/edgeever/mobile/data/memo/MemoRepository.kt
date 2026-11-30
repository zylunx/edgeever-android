package dev.edgeever.mobile.data.memo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import dev.edgeever.mobile.core.database.entity.MemoEntity
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.MediaType.Companion.toMediaType
import dev.edgeever.mobile.core.database.MemoDao
import dev.edgeever.mobile.core.database.NotebookDao
import dev.edgeever.mobile.core.network.ApiErrorMapper
import dev.edgeever.mobile.core.network.ApiException
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.network.EdgeEverMemoApi
import dev.edgeever.mobile.core.network.dto.ApiErrorResponseDto
import dev.edgeever.mobile.core.network.dto.MemoCreateRequestDto
import dev.edgeever.mobile.core.network.dto.MemoDetailDto
import dev.edgeever.mobile.core.network.dto.MemoUpdateRequestDto
import dev.edgeever.mobile.core.security.CredentialStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import javax.inject.Inject
import javax.inject.Singleton

/** 保存正文的结果，明确区分"成功"、"冲突"、"其他失败"。 */
sealed interface SaveContentResult {
    data class Success(val memo: MemoDetailDto) : SaveContentResult
    /** 409 revision_conflict / content_conflict：本地内容必须保留 */
    data class Conflict(val failure: ApiFailure) : SaveContentResult
    data class Failure(val failure: ApiFailure) : SaveContentResult
}

/**
 * 笔记仓库（ARCHITECTURE.md §5）。
 *
 * 规则遵守：
 *  - 正文更新必走 edit session + 乐观锁（规则 5）；
 *  - 409 不静默覆盖，返回 Conflict 让上层保留本地内容（规则 7）；
 *  - UI 只观察 Room，不直接发请求（规则 3/4）。
 */
@Singleton
class MemoRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val memoDao: MemoDao,
    private val notebookDao: NotebookDao,
    private val credentialStore: CredentialStore,
) {

    private val apiCache = mutableMapOf<String, EdgeEverMemoApi>()

    private fun apiFor(baseUrl: String): EdgeEverMemoApi = apiCache.getOrPut(baseUrl) {
        Retrofit.Builder()
            .baseUrl("${baseUrl.trimEnd('/')}/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(EdgeEverMemoApi::class.java)
    }

    private suspend fun auth(baseUrl: String): Pair<String, String> {
        val cred = credentialStore.loadForBaseUrl(baseUrl)
            ?: throw ApiException(
                ApiFailure(
                    kind = dev.edgeever.mobile.core.network.ApiErrorKind.UNAUTHORIZED,
                    httpStatus = 0,
                    code = "no_credential",
                    message = "本地没有该实例的凭据",
                )
            )
        val accountId = credentialStore.accountKeyOf(cred.baseUrl, cred.userId)
        return "Bearer ${cred.token}" to accountId
    }

    // ---------- 本地观察（UI 数据源） ----------

    fun observeMemos(accountId: String, notebookId: String?) = memoDao.observeMemos(accountId, notebookId)

    fun observeMemosByTag(accountId: String, tag: String) = memoDao.observeMemosByTag(accountId, tag)

    fun observeTagGroups(accountId: String) = memoDao.observeTagGroups(accountId)

    fun observeNotebooks(accountId: String) = notebookDao.observeNotebooks(accountId)

    fun observeMemo(accountId: String, memoId: String) = memoDao.observeMemo(accountId, memoId)

    /** 服务端全文搜索结果不替换首页的本地镜像。 */
    suspend fun searchSummaries(baseUrl: String, query: String): Result<List<MemoEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val (authHeader, accountId) = auth(baseUrl)
            val response = apiFor(baseUrl).listMemos(authorization = authHeader, query = query, limit = 100)
            if (!response.isSuccessful) throw parseError(response)
            response.body()?.memos.orEmpty().map { MemoMapper.summaryToEntity(it, accountId) }
        }
    }

    // ---------- 同步写入 ----------

    /** 拉笔记本列表并写本地。 */
    suspend fun refreshNotebooks(baseUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val (authHeader, accountId) = auth(baseUrl)
            val resp = apiFor(baseUrl).listNotebooks(authHeader)
            if (!resp.isSuccessful) throw parseError(resp)
            val list = resp.body()?.notebooks ?: emptyList()
            notebookDao.upsertAll(list.map { MemoMapper.toEntity(it, accountId) })
            list.size
        }
    }

    /** 拉笔记列表并写本地；绝不覆盖已有正文（列表接口不含正文）。 */
    suspend fun refreshMemos(
        baseUrl: String,
        notebookId: String? = null,
        query: String? = null,
        tag: String? = null,
        trash: Boolean = false,
        includeDescendants: Boolean = true,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val (authHeader, accountId) = auth(baseUrl)
            val resp = apiFor(baseUrl).listMemos(
                authorization = authHeader,
                notebookId = notebookId,
                includeDescendants = if (includeDescendants) 1 else null,
                query = query?.takeIf { it.isNotBlank() },
                tag = tag,
                trash = if (trash) 1 else null,
                limit = 100,
            )
            if (!resp.isSuccessful) throw parseError(resp)
            val items = resp.body()?.memos ?: emptyList()

            items.forEach { dto ->
                val tagsCsv = dto.tags.joinToString(MemoMapper.TAG_SEPARATOR)
                // 先尝试只更摘要；本地没有这条记录时再插入（正文留空，等详情页填充）
                val updated = memoDao.updateSummaryOnly(
                    accountId = accountId,
                    id = dto.id,
                    notebookId = dto.notebookId,
                    title = dto.title,
                    excerpt = dto.excerpt,
                    tagsCsv = tagsCsv,
                    isPinned = dto.isPinned,
                    isArchived = dto.isArchived,
                    isDeleted = dto.isDeleted,
                    revision = dto.revision,
                    createdAt = dto.createdAt,
                    updatedAt = dto.updatedAt,
                    deletedAt = dto.deletedAt,
                )
                if (updated == 0) {
                    memoDao.upsert(MemoMapper.summaryToEntity(dto, accountId))
                }
            }

            // 清理服务端已不存在的本地孤儿记录。
            // 只在"未筛选的完整列表"时执行：带 notebookId / q / tag / trash 时返回的是子集，
            // 不能据此删除其他笔记。
            if (notebookId == null && query == null && tag == null && !trash) {
                val serverIds = items.map { it.id }.toSet()
                memoDao.deleteOrphans(accountId, serverIds.toList())
            }

            items.size
        }
    }

    /** 读详情并写本地（含正文）。 */
    suspend fun loadMemoDetail(baseUrl: String, memoId: String): Result<MemoDetailDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (authHeader, accountId) = auth(baseUrl)
                val resp = apiFor(baseUrl).getMemo(authHeader, memoId)
                if (!resp.isSuccessful) throw parseError(resp)
                val memo = resp.body()?.memo ?: error("empty memo")
                memoDao.upsert(MemoMapper.toEntity(memo, accountId, json))
                memo
            }
        }

    // ---------- 写操作 ----------

    /**
     * 新建笔记。
     *
     * 只传 contentMarkdown：实测证明服务端会转换成 contentJson；
     * 同时传两者时服务端不互转，会造成双份不一致。
     */
    suspend fun createMemo(
        baseUrl: String,
        notebookId: String,
        title: String?,
        markdown: String,
    ): Result<MemoDetailDto> = withContext(Dispatchers.IO) {
        runCatching {
            val (authHeader, accountId) = auth(baseUrl)
            val resp = apiFor(baseUrl).createMemo(
                authHeader,
                MemoCreateRequestDto(
                    notebookId = notebookId,
                    title = title,
                    contentMarkdown = markdown,
                ),
            )
            if (!resp.isSuccessful) throw parseError(resp)
            val memo = resp.body()?.memo ?: error("empty memo")
            memoDao.upsert(MemoMapper.toEntity(memo, accountId, json))
            memo
        }
    }

    /**
     * 保存正文：先开 edit session，再带三元组提交（规则 5）。
     *
     * 严格按 API.md §2.4：editSessionId + expectedRevision + expectedContentHash 缺一不可。
     * 基准值取自 edit session 返回值（服务端权威），而不是本地缓存。
     */
    suspend fun saveContent(
        baseUrl: String,
        memoId: String,
        markdown: String,
    ): SaveContentResult = withContext(Dispatchers.IO) {
        val (authHeader, accountId) = try {
            auth(baseUrl)
        } catch (e: ApiException) {
            return@withContext SaveContentResult.Failure(e.failure)
        }

        // 1) 开编辑会话
        val sessionResp = try {
            apiFor(baseUrl).createEditSession(authHeader, memoId)
        } catch (e: Exception) {
            return@withContext SaveContentResult.Failure(networkFailure(e))
        }
        if (!sessionResp.isSuccessful) {
            return@withContext SaveContentResult.Failure(parseError(sessionResp).failure)
        }
        val session = sessionResp.body()?.editSession
            ?: return@withContext SaveContentResult.Failure(unknownFailure())

        // 2) 提交，三元组全部来自 session
        val updateResp = try {
            apiFor(baseUrl).updateMemo(
                authHeader,
                memoId,
                MemoUpdateRequestDto(
                    editSessionId = session.id,
                    expectedRevision = session.baseRevision,
                    expectedContentHash = session.baseContentHash,
                    contentMarkdown = markdown,
                ),
            )
        } catch (e: Exception) {
            return@withContext SaveContentResult.Failure(networkFailure(e))
        }

        if (updateResp.isSuccessful) {
            val memo = updateResp.body()?.memo
                ?: return@withContext SaveContentResult.Failure(unknownFailure())
            memoDao.upsert(MemoMapper.toEntity(memo, accountId, json))
            return@withContext SaveContentResult.Success(memo)
        }

        val failure = parseError(updateResp).failure
        return@withContext when (failure.kind) {
            dev.edgeever.mobile.core.network.ApiErrorKind.REVISION_CONFLICT,
            dev.edgeever.mobile.core.network.ApiErrorKind.CONTENT_CONFLICT,
            dev.edgeever.mobile.core.network.ApiErrorKind.EDIT_SESSION_CONFLICT,
            -> SaveContentResult.Conflict(failure)
            else -> SaveContentResult.Failure(failure)
        }
    }

    /** 只改元数据（标题 / 标签 / 置顶 / 移动），不需要 edit session（API.md §2.4 已实测）。 */
    suspend fun updateMetadata(
        baseUrl: String,
        memoId: String,
        title: String? = null,
        tags: List<String>? = null,
        isPinned: Boolean? = null,
        notebookId: String? = null,
    ): Result<MemoDetailDto> = withContext(Dispatchers.IO) {
        runCatching {
            val (authHeader, accountId) = auth(baseUrl)
            val resp = apiFor(baseUrl).updateMemo(
                authHeader,
                memoId,
                MemoUpdateRequestDto(
                    title = title,
                    tags = tags,
                    isPinned = isPinned,
                    notebookId = notebookId,
                ),
            )
            if (!resp.isSuccessful) throw parseError(resp)
            val memo = resp.body()?.memo ?: error("empty memo")
            memoDao.upsert(MemoMapper.toEntity(memo, accountId, json))
            memo
        }
    }

    /** 移入回收站。 */
    suspend fun trashMemo(baseUrl: String, memoId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (authHeader, _) = auth(baseUrl)
            val resp = apiFor(baseUrl).deleteMemo(authHeader, memoId)
            if (!resp.isSuccessful) throw parseError(resp)
        }
    }

    /** 从回收站恢复。 */
    suspend fun restoreMemo(baseUrl: String, memoId: String): Result<MemoDetailDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (authHeader, accountId) = auth(baseUrl)
                val resp = apiFor(baseUrl).restoreMemo(authHeader, memoId)
                if (!resp.isSuccessful) throw parseError(resp)
                val memo = resp.body()?.memo ?: error("empty memo")
                memoDao.upsert(MemoMapper.toEntity(memo, accountId, json))
                memo
            }
        }

    /** 彻底删除（高风险，必须由明确用户操作触发，规则 11）。 */
    suspend fun deletePermanently(baseUrl: String, memoId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (authHeader, _) = auth(baseUrl)
                val resp = apiFor(baseUrl).deleteMemo(authHeader, memoId, permanent = 1)
                if (!resp.isSuccessful) throw parseError(resp)
            }
        }

    // ---------- 错误解析 ----------

    private fun networkFailure(e: Exception) = ApiFailure(
        kind = dev.edgeever.mobile.core.network.ApiErrorKind.UNKNOWN,
        httpStatus = 0,
        code = "network_error",
        message = e.message ?: "网络错误",
    )

    private fun unknownFailure() = ApiFailure(
        kind = dev.edgeever.mobile.core.network.ApiErrorKind.UNKNOWN,
        httpStatus = 0,
        code = "empty_body",
        message = "服务端返回空响应体",
    )

    private fun parseError(resp: Response<*>): ApiException {
        val raw = runCatching { resp.errorBody()?.string() }.getOrNull()
        var code: String? = null
        var message: String? = null
        var details: Map<String, String>? = null
        if (!raw.isNullOrBlank()) {
            runCatching {
                val dto = json.decodeFromString(ApiErrorResponseDto.serializer(), raw)
                code = dto.error.code
                message = dto.error.message
                details = dto.error.details?.jsonObject?.mapValues { (_, v) ->
                    when (v) {
                        is JsonPrimitive -> v.content
                        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(",")
                        else -> v.toString()
                    }
                }
            }
        }
        return ApiException(ApiErrorMapper.from(resp.code(), code, message, details))
    }
}
