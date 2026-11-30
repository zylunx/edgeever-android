package dev.edgeever.data.sync

import dev.edgeever.mobile.core.database.MemoDao
import dev.edgeever.mobile.core.database.NotebookDao
import dev.edgeever.mobile.core.database.SyncStateDao
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.database.entity.SyncStateEntity
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.core.security.StoredCredential
import dev.edgeever.mobile.data.sync.BootstrapSyncer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * BootstrapSyncer 的 MockWebServer 测试（M3 3.4）。
 *
 * 重点验证三条不能破的规则：
 *  1. 分页要跟着 nextCursor 走完，不能只拉第一页；
 *  2. 列表接口只写摘要列，**绝不把正文覆盖成空**；
 *  3. 摘要之后必须逐篇拉详情补正文，否则断网读不到内容。
 */
class BootstrapSyncerTest {

    private lateinit var server: MockWebServer
    private lateinit var memoDao: FakeMemoDao
    private lateinit var notebookDao: FakeNotebookDao
    private lateinit var syncStateDao: FakeSyncStateDao
    private lateinit var store: FakeCredentialStore
    private lateinit var syncer: BootstrapSyncer

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }
    private val baseUrl get() = server.url("/").toString().trimEnd('/')

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        server = MockWebServer()
        server.start()
        memoDao = FakeMemoDao()
        notebookDao = FakeNotebookDao()
        syncStateDao = FakeSyncStateDao()
        store = FakeCredentialStore()
        store.save(
            StoredCredential(
                baseUrl = baseUrl,
                userId = "usr_demo",
                username = "demo-user",
                token = "sess_abc",
                savedAt = 1L,
            ),
        )
        syncer = BootstrapSyncer(
            okHttpClient = OkHttpClient(),
            json = json,
            memoDao = memoDao,
            notebookDao = notebookDao,
            syncStateDao = syncStateDao,
            credentialStore = store,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueue(code: Int, body: String) {
        server.enqueue(
            MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body),
        )
    }

    private fun summary(id: String, revision: Long = 1) = """
        {"id":"$id","notebookId":"nb_1","title":"标题-$id","excerpt":"摘要-$id",
         "tags":["t1"],"isPinned":false,"isArchived":false,"isDeleted":false,
         "revision":$revision,"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-02T00:00:00Z",
         "deletedAt":null}
    """.trimIndent()

    private fun detail(id: String) = """
        {"memo":{"id":"$id","notebookId":"nb_1","title":"标题-$id","excerpt":"摘要-$id",
         "contentMarkdown":"# 正文-$id","contentJson":null,"contentText":"正文-$id",
         "contentHash":"hash-$id","tags":["t1"],"isPinned":false,"isArchived":false,
         "isDeleted":false,"revision":1,"createdAt":"2026-01-01T00:00:00Z",
         "updatedAt":"2026-01-02T00:00:00Z","deletedAt":null}}
    """.trimIndent()

    @Test
    fun `分页跟随nextCursor_拉完所有摘要并逐篇补正文`() = runTest {
        // 笔记本
        enqueue(200, """{"notebooks":[{"id":"nb_1","parentId":null,"name":"默认","slug":null,
            "icon":null,"color":null,"textColor":null,"colorTarget":null,"isBold":false,
            "iconInverted":false,"rowInverted":false,"sortOrder":1,"memoCount":2,
            "lastMemoUpdatedAt":null,"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}]}""")
        // 第 1 页：有一条，还有 nextCursor
        enqueue(200, """{"memos":[${summary("m1")}],"totalCount":2,"nextCursor":"c2"}""")
        // 第 2 页：最后一条，nextCursor 为 null
        enqueue(200, """{"memos":[${summary("m2")}],"totalCount":2,"nextCursor":null}""")
        // 两篇详情
        enqueue(200, detail("m1"))
        enqueue(200, detail("m2"))

        val result = syncer.run(baseUrl, "usr_demo", force = true)

        assertTrue("bootstrap 应成功：${result.exceptionOrNull()}", result.isSuccess)
        assertEquals(2, result.getOrNull())

        // 两个分页请求都要发出（用 cursor 参数区分）
        val paths = mutableListOf<String>()
        repeat(5) {
            val req = server.takeRequest()
            paths += req.path.orEmpty()
        }
        assertTrue("第 2 页必须带 cursor=c2，实际：$paths", paths.any { it.contains("cursor=c2") })

        // 正文必须补齐（离线可读的前提）
        assertEquals("# 正文-m1", memoDao.get("m1")?.contentMarkdown)
        assertEquals("# 正文-m2", memoDao.get("m2")?.contentMarkdown)
        assertEquals("hash-m1", memoDao.get("m1")?.contentHash)

        // 完成后要写 bootstrapCompleted
        assertTrue(syncStateDao.state?.bootstrapCompleted == true)
    }

    @Test
    fun `列表刷新绝不覆盖已缓存的正文`() = runTest {
        // 本地已有正文
        memoDao.seed(
            MemoEntity(
                accountId = store.accountKeyOf(baseUrl, "usr_demo"),
                id = "m1",
                notebookId = "nb_1",
                title = "旧标题",
                excerpt = "旧摘要",
                contentMarkdown = "# 本地已有正文",
                contentJson = null,
                contentText = "本地已有正文",
                contentHash = "old-hash",
                tagsCsv = "",
                isPinned = false,
                isArchived = false,
                isDeleted = false,
                revision = 1,
                createdAt = "2026-01-01T00:00:00Z",
                updatedAt = "2026-01-01T00:00:00Z",
                deletedAt = null,
                syncState = "SYNCED",
                contentCachedAt = "2026-01-01T00:00:00Z",
            ),
        )

        enqueue(200, """{"notebooks":[]}""")
        enqueue(200, """{"memos":[${summary("m1", revision = 2)}],"nextCursor":null}""")
        // 该笔记已缓存正文，不应再请求详情

        val result = syncer.run(baseUrl, "usr_demo", force = true)
        assertTrue(result.isSuccess)

        val after = memoDao.get("m1")
        assertEquals("列表刷新后正文必须原样保留", "# 本地已有正文", after?.contentMarkdown)
        assertEquals("摘要应更新为新值", "摘要-m1", after?.excerpt)
        assertEquals("revision 应更新", 2L, after?.revision)
    }

    @Test
    fun `未登录时返回失败且不写同步状态`() = runTest {
        store.deleteAll()
        val result = syncer.run(baseUrl, "usr_demo", force = true)
        assertTrue(result.isFailure)
        assertNull(syncStateDao.state)
    }

    // ---------- Fakes ----------

    private class FakeCredentialStore : CredentialStore {
        private val map = mutableMapOf<String, StoredCredential>()
        override suspend fun save(credential: StoredCredential) {
            map["${credential.baseUrl}|${credential.userId}"] = credential
        }
        override suspend fun load(baseUrl: String, userId: String): StoredCredential? =
            map["$baseUrl|$userId"]
        override suspend fun loadForBaseUrl(baseUrl: String): StoredCredential? =
            map.values.firstOrNull { it.baseUrl == baseUrl }
        override suspend fun delete(baseUrl: String, userId: String) {
            map.remove("$baseUrl|$userId")
        }
        override suspend fun deleteAll() = map.clear()
        override fun accountKeyOf(baseUrl: String, userId: String): String = "$baseUrl#$userId"
    }

    private class FakeMemoDao : MemoDao {
        val rows = linkedMapOf<String, MemoEntity>()

        fun get(id: String) = rows[id]
        fun seed(entity: MemoEntity) { rows[entity.id] = entity }

        override fun observeMemos(accountId: String, notebookId: String?): Flow<List<MemoEntity>> =
            flowOf(rows.values.toList())

        override fun observeMemosByTag(accountId: String, tag: String): Flow<List<MemoEntity>> =
            flowOf(emptyList())

        override fun observeTagGroups(accountId: String): Flow<List<dev.edgeever.mobile.core.database.MemoTagGroup>> =
            flowOf(emptyList())

        override fun observeMemo(accountId: String, id: String): Flow<MemoEntity?> =
            flowOf(rows[id])

        override suspend fun getMemo(accountId: String, id: String): MemoEntity? = rows[id]

        override suspend fun upsert(memo: MemoEntity) { rows[memo.id] = memo }

        override suspend fun upsertAll(memos: List<MemoEntity>) {
            memos.forEach { rows[it.id] = it }
        }

        override suspend fun updateSummaryOnly(
            accountId: String, id: String, notebookId: String, title: String?, excerpt: String,
            tagsCsv: String, isPinned: Boolean, isArchived: Boolean, isDeleted: Boolean,
            revision: Long, createdAt: String, updatedAt: String, deletedAt: String?,
        ): Int {
            val old = rows[id] ?: return 0
            // 关键：只改摘要列，正文列保持不动
            rows[id] = old.copy(
                notebookId = notebookId, title = title, excerpt = excerpt, tagsCsv = tagsCsv,
                isPinned = isPinned, isArchived = isArchived, isDeleted = isDeleted,
                revision = revision, createdAt = createdAt, updatedAt = updatedAt,
                deletedAt = deletedAt,
            )
            return 1
        }

        override suspend fun delete(accountId: String, id: String) { rows.remove(id) }

        override suspend fun deleteOrphans(accountId: String, serverIds: List<String>): Int {
            val before = rows.size
            rows.keys.filter { it !in serverIds && rows[it]?.syncState != "DIRTY" }
                .forEach { rows.remove(it) }
            return before - rows.size
        }

        override suspend fun countActive(accountId: String): Int = rows.size

        override suspend fun listNeedingContent(accountId: String): List<MemoEntity> =
            rows.values.filter { it.contentCachedAt == null && it.syncState != "DIRTY" }

        override suspend fun markContentCached(accountId: String, id: String, cachedAt: String) {
            rows[id]?.let { rows[id] = it.copy(contentCachedAt = cachedAt) }
        }

        override suspend fun countWithContent(accountId: String): Int =
            rows.values.count { it.contentCachedAt != null }
    }

    private class FakeNotebookDao : NotebookDao {
        val rows = linkedMapOf<String, NotebookEntity>()
        override fun observeNotebooks(accountId: String): Flow<List<NotebookEntity>> =
            flowOf(rows.values.toList())
        override suspend fun upsertAll(notebooks: List<NotebookEntity>) {
            notebooks.forEach { rows[it.id] = it }
        }
        override suspend fun delete(accountId: String, id: String) { rows.remove(id) }
    }

    private class FakeSyncStateDao : SyncStateDao {
        var state: SyncStateEntity? = null
        override suspend fun get(accountId: String): SyncStateEntity? = state
        override fun observe(accountId: String): Flow<SyncStateEntity?> = flowOf(state)
        override suspend fun upsert(state: SyncStateEntity) { this.state = state }
    }
}
