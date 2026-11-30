package dev.edgeever.mobile.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import dev.edgeever.mobile.core.database.entity.DraftEntity
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.database.entity.PendingOperationEntity
import dev.edgeever.mobile.core.database.entity.SyncStateEntity

data class MemoTagGroup(val tagsCsv: String, val memoCount: Int)

@Dao
interface MemoDao {

    @Query(
        """
        SELECT * FROM memos
        WHERE accountId = :accountId AND isDeleted = 0
          AND (:notebookId IS NULL OR notebookId = :notebookId)
        ORDER BY isPinned DESC, updatedAt DESC
        """
    )
    fun observeMemos(accountId: String, notebookId: String?): Flow<List<MemoEntity>>

    @Query("""
        SELECT * FROM memos WHERE accountId = :accountId AND isDeleted = 0
        AND instr(char(31) || tagsCsv || char(31), char(31) || :tag || char(31)) > 0
        ORDER BY isPinned DESC, updatedAt DESC
    """)
    fun observeMemosByTag(accountId: String, tag: String): Flow<List<MemoEntity>>

    // Read tag metadata without loading any note bodies into the sidebar.
    @Query("SELECT tagsCsv, COUNT(*) AS memoCount FROM memos WHERE accountId = :accountId AND isDeleted = 0 GROUP BY tagsCsv")
    fun observeTagGroups(accountId: String): Flow<List<MemoTagGroup>>

    @Query("SELECT * FROM memos WHERE accountId = :accountId AND id = :id")
    fun observeMemo(accountId: String, id: String): Flow<MemoEntity?>

    @Query("SELECT * FROM memos WHERE accountId = :accountId AND id = :id")
    suspend fun getMemo(accountId: String, id: String): MemoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memo: MemoEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(memos: List<MemoEntity>)

    /**
     * 只更新摘要字段，绝不触碰正文列。
     *
     * 原因：列表接口（GET /api/v1/memos）只返回 MemoSummary，不含 contentMarkdown。
     * 如果直接用 REPLACE 整行写入，会把详情页刚拉到的正文覆盖成空 —— 这是实测复现过的缺陷。
     * 因此列表刷新必须走这个"只更摘要"的路径。
     */
    @Query(
        """
        UPDATE memos SET
            notebookId = :notebookId,
            title = :title,
            excerpt = :excerpt,
            tagsCsv = :tagsCsv,
            isPinned = :isPinned,
            isArchived = :isArchived,
            isDeleted = :isDeleted,
            revision = :revision,
            createdAt = :createdAt,
            updatedAt = :updatedAt,
            deletedAt = :deletedAt
        WHERE accountId = :accountId AND id = :id
        """
    )
    suspend fun updateSummaryOnly(
        accountId: String,
        id: String,
        notebookId: String,
        title: String?,
        excerpt: String,
        tagsCsv: String,
        isPinned: Boolean,
        isArchived: Boolean,
        isDeleted: Boolean,
        revision: Long,
        createdAt: String,
        updatedAt: String,
        deletedAt: String?,
    ): Int

    @Query("DELETE FROM memos WHERE accountId = :accountId AND id = :id")
    suspend fun delete(accountId: String, id: String)

    /**
     * 删除本地存在但服务端已不存在的笔记（孤儿清理）。
     *
     * 只应在"未筛选的完整列表"刷新后调用；否则会把筛选结果外的笔记误删。
     * 保留 DIRTY 状态的记录：那是本地未提交的编辑，不能因服务端没有就丢掉。
     */
    @Query(
        """
        DELETE FROM memos
        WHERE accountId = :accountId
          AND id NOT IN (:serverIds)
          AND syncState != 'DIRTY'
        """
    )
    suspend fun deleteOrphans(accountId: String, serverIds: List<String>): Int

    @Query("SELECT COUNT(*) FROM memos WHERE accountId = :accountId AND isDeleted = 0")
    suspend fun countActive(accountId: String): Int

    /** bootstrap 用：列出需要补正文的笔记（未删除、未缓存、非本地待提交）。 */
    @Query(
        """
        SELECT * FROM memos
        WHERE accountId = :accountId
          AND isDeleted = 0
          AND contentCachedAt IS NULL
          AND syncState != 'DIRTY'
        ORDER BY updatedAt DESC
        """
    )
    suspend fun listNeedingContent(accountId: String): List<MemoEntity>

    /** bootstrap 用：标记正文已缓存。 */
    @Query("UPDATE memos SET contentCachedAt = :cachedAt WHERE accountId = :accountId AND id = :id")
    suspend fun markContentCached(accountId: String, id: String, cachedAt: String)

    @Query("SELECT COUNT(*) FROM memos WHERE accountId = :accountId AND contentMarkdown IS NOT NULL AND contentMarkdown != ''")
    suspend fun countWithContent(accountId: String): Int
}

@Dao
interface NotebookDao {

    @Query("SELECT * FROM notebooks WHERE accountId = :accountId ORDER BY sortOrder ASC, name ASC")
    fun observeNotebooks(accountId: String): Flow<List<NotebookEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(notebooks: List<NotebookEntity>)

    @Query("DELETE FROM notebooks WHERE accountId = :accountId AND id = :id")
    suspend fun delete(accountId: String, id: String)
}

@Dao
interface SyncStateDao {

    @Query("SELECT * FROM sync_state WHERE accountId = :accountId")
    suspend fun get(accountId: String): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE accountId = :accountId")
    fun observe(accountId: String): Flow<SyncStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SyncStateEntity)
}

@Dao
interface PendingOperationDao {

    @Query(
        """
        SELECT * FROM pending_operations
        WHERE accountId = :accountId AND state IN ('PENDING', 'RETRY_WAIT')
        ORDER BY createdAt ASC
        """
    )
    suspend fun nextBatch(accountId: String): List<PendingOperationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(op: PendingOperationEntity)

    @Query("UPDATE pending_operations SET state = :state, updatedAt = :now WHERE id = :id")
    suspend fun updateState(id: String, state: String, now: Long)

    @Query("DELETE FROM pending_operations WHERE accountId = :accountId AND entityId = :entityId")
    suspend fun deleteByEntity(accountId: String, entityId: String)

    @Query("SELECT COUNT(*) FROM pending_operations WHERE accountId = :accountId AND state IN ('PENDING','RUNNING','RETRY_WAIT')")
    fun observePendingCount(accountId: String): Flow<Int>
}

/**
 * 同步事务边界：游标与数据必须在同一事务中提交（SYNC_PROTOCOL.md §3）。
 *
 * 注意：这里不能用 @Dao 抽象类 + 抽象访问器，Room 会把访问器当成 DAO 方法。
 * 改为普通类，事务由 RoomDatabase.withTransaction 提供。
 */
class SyncTransactionDao(
    private val database: androidx.room.RoomDatabase,
    private val memoDao: MemoDao,
    private val notebookDao: NotebookDao,
    private val syncStateDao: SyncStateDao,
) {
    suspend fun applyChangesAtomically(
        memos: List<MemoEntity>,
        notebooks: List<NotebookEntity>,
        deletedMemoIds: List<String>,
        deletedNotebookIds: List<String>,
        newCursor: Long,
        newSyncIdentity: String?,
        accountId: String,
    ) {
        database.withTransaction {
            memoDao.upsertAll(memos)
            notebookDao.upsertAll(notebooks)
            deletedMemoIds.forEach { memoDao.delete(accountId, it) }
            deletedNotebookIds.forEach { notebookDao.delete(accountId, it) }
            syncStateDao.upsert(
                SyncStateEntity(
                    accountId = accountId,
                    cursor = newCursor,
                    syncIdentity = newSyncIdentity,
                    bootstrapCompleted = true,
                    lastSyncedAt = null,
                )
            )
        }
    }
}

@Dao
interface DraftDao {

    @Query("SELECT * FROM drafts WHERE accountId = :accountId AND memoId = :memoId")
    suspend fun get(accountId: String, memoId: String): DraftEntity?

    @Query("SELECT * FROM drafts WHERE accountId = :accountId AND memoId = :memoId")
    fun observe(accountId: String, memoId: String): Flow<DraftEntity?>

    @Query("SELECT * FROM drafts WHERE accountId = :accountId ORDER BY updatedAt DESC")
    fun observeAll(accountId: String): Flow<List<DraftEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE accountId = :accountId AND memoId = :memoId")
    suspend fun delete(accountId: String, memoId: String)

    @Query("SELECT COUNT(*) FROM drafts WHERE accountId = :accountId")
    suspend fun count(accountId: String): Int
}
