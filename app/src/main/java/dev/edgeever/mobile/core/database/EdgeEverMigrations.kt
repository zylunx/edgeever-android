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

    /**
     * v5：新增 remoteMissing。
     *
     * 服务端已删除、但本地仍有草稿或待同步操作的笔记，不能再当作正常笔记展示。
     * 新增标记后统一归入本机「最近删除」，由用户决定找回或彻底删除。
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `memos` ADD COLUMN `remoteMissing` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * v6：清空 remoteMissing。
     *
     * v5 的对账条件缺少 !trash 判断，回收站查询也会被当成全量快照，
     * 导致正常笔记被误标为「服务端已删除」，全部笔记变空。
     * 这里把标记归零，恢复正常展示；真正的远端删除会在下一次对账时重新标记。
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE `memos` SET `remoteMissing` = 0")
        }
    }

    val ALL: Array<Migration> =
        arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
}
