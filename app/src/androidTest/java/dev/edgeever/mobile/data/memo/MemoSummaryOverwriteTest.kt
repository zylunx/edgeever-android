package dev.edgeever.mobile.data.memo

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import dev.edgeever.mobile.core.database.EdgeEverDatabase
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.core.security.StoredCredential

/**
 * 回归测试：列表刷新不得清空已拉取的正文。
 *
 * 缺陷来源：GET /api/v1/memos 只返回 MemoSummary（无 contentMarkdown）。
 * 若用 REPLACE 整行写入，会把详情页刚写入的正文覆盖成空。
 * 真机实测复现过（详情页显示"（空笔记）"），本测试锁定该行为。
 */
@RunWith(AndroidJUnit4::class)
class MemoSummaryOverwriteTest {

    private lateinit var server: MockWebServer
    private lateinit var db: EdgeEverDatabase
    private lateinit var repo: MemoRepository
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }
    private lateinit var baseUrl: String
    private val account get() = "$baseUrl|usr_1"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, EdgeEverDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MemoRepository(OkHttpClient(), json, db.memoDao(), db.notebookDao(), FakeStore())
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    private fun enqueue(code: Int, body: String) {
        server.enqueue(
            MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body)
        )
    }

    @Test
    fun 列表刷新不清空已拉取的正文() = runBlocking {
        // 1) 详情：写入带正文的记录
        enqueue(
            200,
            """{"memo":{"id":"memo_1","notebookId":"nb_1","title":"标题","excerpt":"摘要",
               "tags":["AI"],"isPinned":false,"isArchived":false,"isDeleted":false,
               "revision":3,"createdAt":"2026-11-28T00:00:00.000Z","updatedAt":"2026-11-28T00:00:00.000Z",
               "contentMarkdown":"# 真实正文\n\n不应被列表清空","contentHash":"h1"}}"""
        )
        val detail = repo.loadMemoDetail(baseUrl, "memo_1").getOrThrow()
        assertEquals("# 真实正文\n\n不应被列表清空", detail.contentMarkdown)

        val before = db.memoDao().getMemo(account, "memo_1")
        assertNotNull(before)
        assertTrue("正文应已写入", (before!!.contentMarkdown ?: "").isNotEmpty())

        // 2) 列表刷新：只含摘要，没有 contentMarkdown
        enqueue(
            200,
            """{"memos":[{"id":"memo_1","notebookId":"nb_1","title":"标题已改","excerpt":"新摘要",
               "tags":["AI","新标签"],"isPinned":true,"isArchived":false,"isDeleted":false,
               "revision":4,"createdAt":"2026-11-28T00:00:00.000Z","updatedAt":"2026-11-28T01:00:00.000Z"}]}"""
        )
        repo.refreshMemos(baseUrl).getOrThrow()

        // 3) 摘要字段应更新，正文必须保留
        val after = db.memoDao().getMemo(account, "memo_1")!!
        assertEquals("标题已改", after.title)
        assertEquals("新摘要", after.excerpt)
        assertEquals(4L, after.revision)
        assertTrue("置顶状态应更新", after.isPinned)
        assertEquals(
            "正文绝不能被列表刷新清空",
            "# 真实正文\n\n不应被列表清空",
            after.contentMarkdown,
        )
    }

    @Test
    fun 列表里出现本地没有的新笔记时插入且正文为空() = runBlocking {
        enqueue(
            200,
            """{"memos":[{"id":"memo_new","notebookId":"nb_1","title":"新笔记","excerpt":"",
               "tags":[],"isPinned":false,"isArchived":false,"isDeleted":false,
               "revision":0,"createdAt":"2026-11-28T00:00:00.000Z","updatedAt":"2026-11-28T00:00:00.000Z"}]}"""
        )
        repo.refreshMemos(baseUrl).getOrThrow()
        val memo = db.memoDao().getMemo(account, "memo_new")
        assertNotNull("新笔记应被插入", memo)
        assertEquals(null, memo!!.contentMarkdown)
    }

    private inner class FakeStore : CredentialStore {
        override fun accountKeyOf(baseUrl: String, userId: String) = "$baseUrl|$userId"
        override suspend fun save(credential: StoredCredential) = Unit
        override suspend fun load(baseUrl: String, userId: String): StoredCredential? = null
        override suspend fun loadForBaseUrl(baseUrl: String) =
            StoredCredential(
                baseUrl = baseUrl, userId = "usr_demo", username = "demo-user",
                token = "test-token", savedAt = 1L,
            )
        override suspend fun delete(baseUrl: String, userId: String) = Unit
        override suspend fun deleteAll() = Unit
    }
}
