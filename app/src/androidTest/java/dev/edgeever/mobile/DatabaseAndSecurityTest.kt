package dev.edgeever.mobile

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import dev.edgeever.mobile.core.database.EdgeEverDatabase
import dev.edgeever.mobile.core.database.SyncTransactionDao
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.security.CredentialCipher

/**
 * M0 验收：Room 真机可用、事务原子性、Keystore 加解密。
 * 对应 ROADMAP.md §2 的「Room Migration Test 通过」与 SECURITY.md §2.1。
 */
@RunWith(AndroidJUnit4::class)
class DatabaseAndSecurityTest {

    private lateinit var db: EdgeEverDatabase
    private val account = "https://test.local|usr_1"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EdgeEverDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    private fun memo(id: String, notebookId: String = "nb_1", revision: Long = 1) = MemoEntity(
        accountId = account,
        id = id,
        notebookId = notebookId,
        title = "t-$id",
        excerpt = "e",
        contentMarkdown = "# $id",
        contentJson = null,
        contentText = id,
        contentHash = "hash-$id",
        tagsCsv = "AI",
        isPinned = false,
        isArchived = false,
        isDeleted = false,
        revision = revision,
        createdAt = "2026-11-28T00:00:00.000Z",
        updatedAt = "2026-11-28T00:00:00.000Z",
        deletedAt = null,
        syncState = "SYNCED",
    )

    private fun notebook(id: String) = NotebookEntity(
        accountId = account,
        id = id,
        parentId = null,
        name = "nb-$id",
        slug = null,
        icon = null,
        color = null,
        textColor = null,
        colorTarget = null,
        isBold = false,
        iconInverted = false,
        rowInverted = false,
        sortOrder = 0,
        memoCount = 0,
        lastMemoUpdatedAt = null,
        createdAt = "2026-11-28T00:00:00.000Z",
        updatedAt = "2026-11-28T00:00:00.000Z",
    )

    @Test
    fun room_能写入并读回笔记() = runBlocking {
        db.memoDao().upsert(memo("memo_1"))
        val loaded = db.memoDao().getMemo(account, "memo_1")
        assertNotNull(loaded)
        assertEquals("t-memo_1", loaded!!.title)
        assertEquals(1, db.memoDao().countActive(account))
    }

    @Test
    fun 账户隔离_不同accountId互不可见() = runBlocking {
        db.memoDao().upsert(memo("memo_1"))
        db.memoDao().upsert(memo("memo_1").copy(accountId = "https://other.local|usr_2"))
        assertEquals(1, db.memoDao().countActive(account))
        assertEquals(1, db.memoDao().countActive("https://other.local|usr_2"))
    }

    @Test
    fun 事务提交_数据与游标一起落库() = runBlocking {
        val tx = SyncTransactionDao(db, db.memoDao(), db.notebookDao(), db.syncStateDao())
        tx.applyChangesAtomically(
            memos = listOf(memo("memo_a"), memo("memo_b")),
            notebooks = listOf(notebook("nb_1")),
            deletedMemoIds = emptyList(),
            deletedNotebookIds = emptyList(),
            newCursor = 4321,
            newSyncIdentity = "2026-11-01T00:00:00.000Z",
            accountId = account,
        )
        assertEquals(2, db.memoDao().countActive(account))
        val state = db.syncStateDao().get(account)
        assertEquals(4321L, state!!.cursor)
        assertTrue(state.bootstrapCompleted)
    }

    @Test
    fun 事务回滚_块内抛异常时数据与游标都不落库() = runBlocking {
        var threw = false
        try {
            db.withTransaction {
                db.memoDao().upsert(memo("memo_rollback"))
                db.syncStateDao().upsert(
                    dev.edgeever.mobile.core.database.entity.SyncStateEntity(
                        accountId = account,
                        cursor = 777,
                        syncIdentity = "id-x",
                        bootstrapCompleted = true,
                        lastSyncedAt = null,
                    )
                )
                throw IllegalStateException("模拟同步中途崩溃")
            }
        } catch (e: IllegalStateException) {
            threw = true
        }
        assertTrue("异常必须向外抛出", threw)
        assertEquals("数据不应落库", 0, db.memoDao().countActive(account))
        assertEquals("游标不应推进", null, db.syncStateDao().get(account))
    }

    @Test
    fun keystore_加密后能解密且密文不含明文() {
        val cipher = CredentialCipher()
        val secret = "eev_test_token_1234567890"
        val encrypted = cipher.encrypt(secret)
        assertTrue("密文不应包含明文", !encrypted.contains(secret))
        assertEquals(secret, cipher.decrypt(encrypted))
    }

    @Test
    fun keystore_同一明文两次加密结果不同_IV随机() {
        val cipher = CredentialCipher()
        val a = cipher.encrypt("same")
        val b = cipher.encrypt("same")
        assertTrue("GCM 每次应使用随机 IV", a != b)
        assertEquals("same", cipher.decrypt(a))
        assertEquals("same", cipher.decrypt(b))
    }
}
