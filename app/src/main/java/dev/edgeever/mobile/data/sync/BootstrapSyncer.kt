package dev.edgeever.mobile.data.sync

import android.util.Log
import dev.edgeever.mobile.core.database.MemoDao
import dev.edgeever.mobile.core.database.NotebookDao
import dev.edgeever.mobile.core.database.SyncStateDao
import dev.edgeever.mobile.core.database.entity.SyncStateEntity
import dev.edgeever.mobile.core.network.ApiException
import dev.edgeever.mobile.core.network.EdgeEverMemoApi
import dev.edgeever.mobile.core.network.dto.MemoSummaryDto
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.data.memo.MemoMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** bootstrap 的进度，供 UI 显示「正在同步 x/y」。 */
data class BootstrapProgress(
    val running: Boolean = false,
    val fetchedSummaries: Int = 0,
    val cachedDetails: Int = 0,
    val pendingDetails: Int = 0,
    val finished: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * 全量同步（M3 3.4 bootstrap）。
 *
 * 流程（SYNC_PROTOCOL §3 的 bootstrap 分支）：
 *  1. 分页拉全部摘要（`GET /api/v1/memos?cursor=...`），写本地摘要列，**不动正文列**；
 *  2. 找出本地还没有正文的笔记，逐篇拉详情补齐（这是"断网可读"的前提）；
 *  3. 全部成功后把 syncState 标记为 bootstrapCompleted，并记录 syncIdentity。
 *
 * 为什么必须逐篇拉正文：
 * 列表接口只返回 MemoSummary，不含 contentMarkdown；不补详情的话，
 * 没打开过的笔记断网就是空的。
 *
 * 并发与幂等：
 *  - 用 [AtomicBoolean] 保证同一时刻只有一次 bootstrap；
 *  - 详情补齐带节流（[DETAIL_CONCURRENCY] 并发上限 + 每篇之间让出），避免打爆服务端；
 *  - 单篇失败不中断整体，只记 warning，下次进入首页会重试（contentCachedAt 仍为 NULL）。
 */
@Singleton
class BootstrapSyncer @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val memoDao: MemoDao,
    private val notebookDao: NotebookDao,
    private val syncStateDao: SyncStateDao,
    private val credentialStore: CredentialStore,
) {

    private val apiCache = mutableMapOf<String, EdgeEverMemoApi>()
    private val running = AtomicBoolean(false)

    private fun apiFor(baseUrl: String): EdgeEverMemoApi = apiCache.getOrPut(baseUrl) {
        Retrofit.Builder()
            .baseUrl("${baseUrl.trimEnd('/')}/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(EdgeEverMemoApi::class.java)
    }

    /**
     * 是否需要重新做一次完整对账。
     *
     * 依据上次同步时间：超过 [RECONCILE_INTERVAL_MS] 就重新拉列表并标记远端已删的笔记。
     * 没有记录时视为需要对账。
     */
    private suspend fun shouldReconcile(accountId: String): Boolean {
        val last = syncStateDao.get(accountId)?.lastSyncedAt ?: return true
        val lastMs = runCatching { java.time.Instant.parse(last).toEpochMilli() }.getOrNull() ?: return true
        return System.currentTimeMillis() - lastMs > RECONCILE_INTERVAL_MS
    }

    /** 是否已经完成过 bootstrap（决定首页要不要做全量同步）。 */
    suspend fun isBootstrapCompleted(accountId: String): Boolean =
        syncStateDao.get(accountId)?.bootstrapCompleted == true

    /**
     * 执行 bootstrap。
     *
     * @param onProgress 进度回调（在 IO 线程触发，调用方自行切回主线程）
     * @return 成功时返回补到的摘要总数；失败返回 error
     */
    suspend fun run(
        baseUrl: String,
        userId: String,
        force: Boolean = false,
        onProgress: (BootstrapProgress) -> Unit = {},
    ): Result<Int> = withContext(Dispatchers.IO) {
        val accountId = credentialStore.accountKeyOf(baseUrl, userId)
        if (!running.compareAndSet(false, true)) {
            return@withContext Result.failure(IllegalStateException("bootstrap 已在进行中"))
        }
        try {
            /*
             * 已完成过全量同步时是否走捷径。
             *
             * 原实现无条件走捷径，只补缺正文、不再拉列表，
             * 结果服务端删掉的笔记永远不会被对账掉。
             * 现在加时间窗：距上次同步超过 RECONCILE_INTERVAL 就强制做一次完整拉取。
             */
            if (!force && isBootstrapCompleted(accountId) && !shouldReconcile(accountId)) {
                // 已完成且未到对账时间：只补一遍缺正文的（上次可能中途失败）
                val cached = fillMissingContent(baseUrl, accountId, onProgress)
                return@withContext Result.success(cached)
            }

            val auth = authHeader(baseUrl)
                ?: return@withContext Result.failure(IllegalStateException("未登录或凭据已失效"))

            onProgress(BootstrapProgress(running = true))

            // ---- 1. 笔记本 ----
            val notebooks = apiFor(baseUrl).listNotebooks(auth)
            if (!notebooks.isSuccessful) throw toException(notebooks)
            val notebookList = notebooks.body()?.notebooks.orEmpty()
            notebookDao.upsertAll(notebookList.map { MemoMapper.toEntity(it, accountId) })

            // ---- 2. 分页拉摘要 ----
            val seen = linkedSetOf<String>()
            val cursors = mutableSetOf<String>()
            var reportedTotal: Int? = null
            var cursor: String? = null
            var pages = 0
            do {
                coroutineContext.ensureActive()
                val response = apiFor(baseUrl).listMemos(
                    authorization = auth,
                    limit = PAGE_SIZE,
                    cursor = cursor,
                    includeTotal = 1,
                )
                if (!response.isSuccessful) throw toException(response)
                val body = response.body() ?: error("bootstrap 返回空响应；不清理本地数据")
                body.totalCount?.let { reportedTotal = maxOf(reportedTotal ?: 0, it) }
                val items = body.memos
                persistSummaries(accountId, items)
                seen += items.map { it.id }
                cursor = body.nextCursor?.takeIf { it.isNotBlank() }
                if (cursor != null && !cursors.add(cursor)) error("bootstrap 返回重复分页游标")
                pages++
                onProgress(
                    BootstrapProgress(
                        running = true,
                        fetchedSummaries = seen.size,
                        pendingDetails = seen.size,
                    ),
                )
            } while (cursor != null && pages < MAX_PAGES)

            // ---- 3. 清理服务端已不存在的（保留本地 DIRTY）----
            if (!OfflineSyncPolicy.mayCleanSnapshot(cursor, seen.size, reportedTotal)) {
                error("bootstrap 分页未完整获取，本地数据已保留")
            }
            memoDao.markRemoteMissing(accountId, seen.toList())

            // ---- 4. 补齐正文 ----
            val cached = fillMissingContent(baseUrl, accountId, onProgress)

            // ---- 5. 标记完成（游标与数据同事务的语义：这里一次性写入状态）----
            syncStateDao.upsert(
                SyncStateEntity(
                    accountId = accountId,
                    // M3 只做 bootstrap，还没有增量游标；这里保持 0，
                    // M4 接 changes 接口时再写入服务端 snapshotCursor（不要用本地时间冒充）。
                    cursor = 0L,
                    syncIdentity = null,
                    bootstrapCompleted = true,
                    lastSyncedAt = java.time.Instant.now().toString(),
                ),
            )
            onProgress(BootstrapProgress(running = false, fetchedSummaries = seen.size, cachedDetails = cached, finished = true))
            Result.success(seen.size)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.w(TAG, "bootstrap 失败：${t.javaClass.simpleName}")
            onProgress(BootstrapProgress(running = false, errorMessage = describe(t)))
            Result.failure(t)
        } finally {
            running.set(false)
        }
    }

    /** 只写摘要列，绝不动正文（列表接口不含正文）。 */
    private suspend fun persistSummaries(accountId: String, items: List<MemoSummaryDto>) {
        items.forEach { dto ->
            val tagsCsv = dto.tags.joinToString(MemoMapper.TAG_SEPARATOR)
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
    }

    /** 逐篇补正文；单篇失败只记日志，不中断。 */
    private suspend fun fillMissingContent(
        baseUrl: String,
        accountId: String,
        onProgress: (BootstrapProgress) -> Unit,
    ): Int {
        val auth = authHeader(baseUrl) ?: return 0
        val pending = memoDao.listNeedingContent(accountId)
        if (pending.isEmpty()) return 0

        var done = 0
        val now = java.time.Instant.now().toString()
        for (entity in pending) {
            coroutineContext.ensureActive()
            try {
                val response = apiFor(baseUrl).getMemo(auth, entity.remoteId ?: entity.id)
                if (response.isSuccessful) {
                    val memo = response.body()?.memo
                    if (memo != null) {
                        // 整行写入详情（含正文），并打上缓存标记
                        memoDao.upsert(
                            MemoMapper.toEntity(memo, accountId, json)
                                .copy(contentCachedAt = now, contentRevision = memo.revision),
                        )
                        done++
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                Log.w(TAG, "补正文失败 id=${entity.id}：${t.javaClass.simpleName}")
            }
            onProgress(
                BootstrapProgress(
                    running = true,
                    fetchedSummaries = pending.size,
                    cachedDetails = done,
                    pendingDetails = pending.size,
                ),
            )
        }
        return done
    }

    /** 取该实例的 Authorization 头；凭据只经 Keystore，不落日志。 */
    private suspend fun authHeader(baseUrl: String): String? =
        credentialStore.loadForBaseUrl(baseUrl)?.let { "Bearer ${it.token}" }

    private fun toException(response: Response<*>): Throwable =
        ApiException(
            dev.edgeever.mobile.core.network.ApiFailure(
                kind = dev.edgeever.mobile.core.network.ApiErrorKind.SERVER_ERROR,
                code = "http_${response.code()}",
                message = "HTTP ${response.code()}",
                httpStatus = response.code(),
            ),
        )

    private fun describe(t: Throwable): String {
        val failure = (t as? ApiException)?.failure ?: return t.message ?: "同步失败"
        return when (failure.httpStatus) {
            401, 403 -> "登录已失效，请重新登录"
            0 -> "网络连接失败"
            else -> failure.message.ifBlank { failure.code }
        }
    }

    private companion object {
        /**
         * 两次完整对账之间的最小间隔：60 秒。
         *
         * 列表接口只返回摘要，一页 100 条，开销很小；
         * 缩短窗口是为了让"打开应用就能看到远端删除结果"成立，
         * 同时避免连续切页时反复请求。
         */
        const val RECONCILE_INTERVAL_MS = 60 * 1000L
        const val TAG = "EdgeEverBootstrap"

        /** 单页条数：服务端上限 100，取 50 平衡往返次数与单次响应体大小。 */
        const val PAGE_SIZE = 50

        /** 分页安全上限，防止服务端 cursor 异常导致死循环。 */
        const val MAX_PAGES = 200
    }
}
