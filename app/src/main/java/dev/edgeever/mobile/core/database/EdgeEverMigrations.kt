package dev.edgeever.mobile.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 数据库迁移（TECH_STACK.md：schema 变更必须提供 Migration 和 Migration Test）。
 *
 * v1 → v2：新增 drafts 表（M3 草稿持久化）。
 * v2 → v3：memos 增加 contentCachedAt（M3 3.4 bootstrap 离线可读判定）。
 */
object EdgeEverMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `drafts` (
                    `accountId` TEXT NOT NULL,
                    `memoId` TEXT NOT NULL,
                    `markdown` TEXT NOT NULL,
                    `baseRevision` INTEGER NOT NULL,
                    `baseContentHash` TEXT,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`accountId`, `memoId`)
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 老数据无法确定正文是否已缓存，统一置 NULL，由 bootstrap 重新补齐
            db.execSQL("ALTER TABLE `memos` ADD COLUMN `contentCachedAt` TEXT")
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 旧版本可能已用摘要 revision 覆盖正文基准，不能推测一个安全的 contentRevision。
            db.execSQL("ALTER TABLE `memos` ADD COLUMN `contentRevision` INTEGER")
            db.execSQL("ALTER TABLE `memos` ADD COLUMN `remoteId` TEXT")
            db.execSQL("ALTER TABLE `notebooks` ADD COLUMN `remoteId` TEXT")
            db.execSQL("ALTER TABLE `notebooks` ADD COLUMN `syncState` TEXT NOT NULL DEFAULT 'SYNCED'")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
