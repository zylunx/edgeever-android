package dev.edgeever.mobile

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.edgeever.mobile.core.database.EdgeEverMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Migration 测试（ROADMAP §2 验收项）。
 *
 * v1 → v2 新增 drafts 表，必须验证：
 *  1. 迁移后 schema 与 Room 期望一致（runMigrationsAndValidate 会校验 identity hash）；
 *  2. 迁移不丢旧数据；
 *  3. 新表可读写。
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val dbName = "migration-test.db"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        dev.edgeever.mobile.core.database.EdgeEverDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrate_1_to_2_新增drafts表且保留旧数据() {
        // 建 v1 并写入一条笔记
        helper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO memos (accountId, id, notebookId, title, excerpt, contentMarkdown,
                    contentJson, contentText, contentHash, tagsCsv, isPinned, isArchived,
                    isDeleted, revision, createdAt, updatedAt, deletedAt, syncState)
                VALUES ('acc', 'memo_1', 'nb_1', '旧标题', '摘要', '# 旧正文',
                    NULL, '旧正文', 'hash', '', 0, 0, 0, 5, '2026-01-01', '2026-01-01', NULL, 'SYNCED')
                """.trimIndent()
            )
            close()
        }

        // 迁移到 v2 并校验 schema
        val db = helper.runMigrationsAndValidate(
            dbName, 2, true, EdgeEverMigrations.MIGRATION_1_2,
        )

        // 旧数据必须还在
        db.query("SELECT title, contentMarkdown, revision FROM memos WHERE id = 'memo_1'").use { c ->
            assertTrue("迁移后旧笔记应保留", c.moveToFirst())
            assertEquals("旧标题", c.getString(0))
            assertEquals("# 旧正文", c.getString(1))
            assertEquals(5L, c.getLong(2))
        }

        // 新表必须可用
        db.execSQL(
            """
            INSERT INTO drafts (accountId, memoId, markdown, baseRevision, baseContentHash, updatedAt)
            VALUES ('acc', 'memo_1', '# 草稿', 5, 'hash', 123456)
            """.trimIndent()
        )
        db.query("SELECT markdown, baseRevision FROM drafts WHERE memoId = 'memo_1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("# 草稿", c.getString(0))
            assertEquals(5L, c.getLong(1))
        }
        db.close()
    }

    @Test
    fun v2_schema_可以创建() {
        helper.createDatabase(dbName, 2).apply {
            execSQL(
                """
                INSERT INTO drafts (accountId, memoId, markdown, baseRevision, baseContentHash, updatedAt)
                VALUES ('a', 'm', 'x', 0, NULL, 1)
                """.trimIndent()
            )
            query("SELECT count(*) FROM drafts").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
            close()
        }
    }

    /**
     * v2 → v3：memos 增加 contentCachedAt（bootstrap 离线可读判定）。
     * 旧笔记的正文必须保留；新列为 NULL 表示"待补正文"。
     */
    @Test
    fun migrate_2_to_3_新增contentCachedAt且保留正文() {
        helper.createDatabase(dbName, 2).apply {
            execSQL(
                """
                INSERT INTO memos (accountId, id, notebookId, title, excerpt, contentMarkdown,
                    contentJson, contentText, contentHash, tagsCsv, isPinned, isArchived,
                    isDeleted, revision, createdAt, updatedAt, deletedAt, syncState)
                VALUES ('acc', 'memo_2', 'nb_1', '标题', '摘要', '# 正文',
                    NULL, '正文', 'hash', '', 0, 0, 0, 3, '2026-02-02', '2026-02-02', NULL, 'SYNCED')
                """.trimIndent()
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            dbName, 3, true, EdgeEverMigrations.MIGRATION_2_3,
        )

        db.query("SELECT title, contentMarkdown, contentCachedAt FROM memos WHERE id = 'memo_2'").use { c ->
            assertTrue("迁移后旧笔记应保留", c.moveToFirst())
            assertEquals("标题", c.getString(0))
            assertEquals("# 正文", c.getString(1))
            assertTrue("老数据正文缓存标记应为空，等待 bootstrap 补齐", c.isNull(2))
        }

        // 新列可写
        db.execSQL("UPDATE memos SET contentCachedAt = '2026-03-03T00:00:00Z' WHERE id = 'memo_2'")
        db.query("SELECT contentCachedAt FROM memos WHERE id = 'memo_2'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("2026-03-03T00:00:00Z", c.getString(0))
        }
        db.close()
    }
}
