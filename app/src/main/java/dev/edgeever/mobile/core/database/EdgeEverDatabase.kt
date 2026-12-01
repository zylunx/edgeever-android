package dev.edgeever.mobile.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import dev.edgeever.mobile.core.database.entity.DraftEntity
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.database.entity.PendingOperationEntity
import dev.edgeever.mobile.core.database.entity.SyncStateEntity

@Database(
    entities = [
        MemoEntity::class,
        NotebookEntity::class,
        SyncStateEntity::class,
        PendingOperationEntity::class,
        DraftEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class EdgeEverDatabase : RoomDatabase() {
    abstract fun memoDao(): MemoDao
    abstract fun notebookDao(): NotebookDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun pendingOperationDao(): PendingOperationDao
    abstract fun draftDao(): DraftDao

    companion object {
        const val NAME = "edgeever.db"
    }
}
