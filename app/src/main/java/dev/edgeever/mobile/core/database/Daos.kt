package dev.edgeever.mobile.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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
        WHERE accountId = :accountId AND isDeleted = 0 AND syncState != 'PENDING_DELETE'
          AND remoteMissing = 0
          AND (:notebookId IS NULL OR notebookId = :notebookId)
        ORDER BY isPinned DESC, updatedAt DESC
        """
    )
    fun observeMemos(accountId: String, notebookId: String?): Flow<List<MemoEntity>>

    @Query("""
        SELECT * FROM memos WHERE accountId = :accountId AND isDeleted = 0 AND remoteMissing = 0
        AND instr(char(31) || tagsCsv || char(31), char(31) || :tag || char(31)) > 0
        ORDER BY isPinned DESC, updatedAt DESC
    """)
    fun observeMemosByTag(accountId: String, tag: String): Flow<List<MemoEntity>>

    // Read tag metadata without loading any note bodies into the sidebar.
    @Query("SELECT tagsCsv, COUNT(*) AS memoCount FROM memos WHERE accountId = :accountId AND isDeleted = 0 AND remoteMissing = 0 GROUP BY tagsCsv")
    fun observeTagGroups(accountId: String): Flow<List<MemoTagGroup>>

    @Query("SELECT * FROM memos WHERE accountId = :accountId AND id = :id")
    fun observeMemo(accountId: String, id: String): Flow<MemoEntity?>

    @Query("SELECT * FROM memos WHERE accountId = :accountId AND id = :id")
    suspend fun getMemo(accountId: String, id: String): MemoEntity?

    @Query("SELECT * FROM memos WHERE accountId = :accountId AND (id = :id OR remoteId = :id) LIMIT 1")
    suspend fun getByAnyId(accountId: String, id: String): MemoEntity?

    /**
     * 最近删除：两类记录
     *   1. 用户主动删除（isDeleted = 1）
     *   2. 服务端已不存在、但本地还留有草稿或缓存的（remoteMissing = 1）
     * 第二类是本机独有的，不会出现在全部笔记，也不会被推送到服务端。
     */
    @Query(
        """
        SELECT * FROM memos
        WHERE accountId = :accountId
          AND (isDeleted = 1 OR remoteMissing = 1)
          AND syncState != 'PENDING_DELETE'
        ORDER BY deletedAt DESC, updatedAt DESC
        """
    )
    fun observeTrash(accountId: String): Flow<List<MemoEntity>>

    /** 字面子串搜索整个缓存正文（含 Markdown/纯文本），不把 %/_ 当通配符。 */
    @Query("""
        SELECT * FROM memos WHERE accountId = :accountId AND isDeleted = 0 AND remoteMissing = 0
        AND (instr(lower(COALESCE(title, '')), lower(:query)) > 0
          OR instr(lower(COALESCE(contentMarkdown, '')), lower(:query)) > 0
          OR instr(lower(COALESCE(contentText, '')), lower(:query)) > 0
          OR instr(lower(excerpt), lower(:query)) > 0
          OR instr(lower(tagsCsv), lower(:query)) > 0)
        ORDER BY isPinned DESC, updatedAt DESC
    """)
    fun searchLocal(accountId: String, query: String): Flow<List<MemoEntity>>

    @Query("SELECT * FROM memos WHERE accountId = :accountId AND isDeleted = 0 AND remoteMissing = 0")
    suspend fun listActive(accountId: String): List<MemoEntity>

    @Query("SELECT COUNT(*) FROM memos WHERE accountId = :accountId AND isDeleted = 0 AND remoteMissing = 0 AND syncState != 'PENDING_DELETE'")
    suspend fun countByAccount(accountId: String): Int

    @Query("SELECT COUNT(*) FROM memos WHERE accountId = :accountId AND (isDeleted = 1 OR remoteMissing = 1)")
    suspend fun countDeleted(accountId: String): Int

    @Query("SELECT * FROM memos WHERE accountId = :accountId")
    suspend fun listAll(accountId: String): List<MemoEntity>

    @Query("""
        SELECT (EXISTS(SELECT 1 FROM memos WHERE accountId = :accountId AND id = :id AND syncState != 'SYNCED')
          OR EXISTS(SELECT 1 FROM drafts WHERE accountId = :accountId AND memoId = :id)
          OR EXISTS(SELECT 1 FROM pending_operations WHERE accountId = :accountId AND entityId = :id AND state NOT IN ('SUCCEEDED', 'SUPERSEDED')))
    """)
    suspend fun isProtected(accountId: String, id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocal(memo: MemoEntity)

    /** 所有远端详情/增量入口都使用保护写入；本地操作使用 upsertLocal。 */
    @Transaction
    suspend fun upsert(memo: MemoEntity) {
        val existing = getByAnyId(memo.accountId, memo.id)
        val id = existing?.id ?: memo.id
        if (!isProtected(memo.accountId, id)) {
            val notebook = localNotebookId(memo.accountId, memo.notebookId) ?: memo.notebookId
            upsertLocal(memo.copy(id = id, notebookId = notebook, remoteId = existing?.remoteId ?: memo.remoteId))
        }
    }

    @Query("SELECT id FROM notebooks WHERE accountId = :accountId AND (id = :remoteId OR remoteId = :remoteId) LIMIT 1")
    suspend fun localNotebookId(accountId: String, remoteId: String): String?

    @Transaction
    suspend fun upsertAll(memos: List<MemoEntity>) {
        memos.forEach { upsert(it) }
    }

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
            notebookId = COALESCE((SELECT id FROM notebooks WHERE accountId = :accountId AND (id = :notebookId OR remoteId = :notebookId) LIMIT 1), :notebookId),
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
        WHERE accountId = :accountId AND (id = :id OR remoteId = :id)
          AND syncState = 'SYNCED'
          AND NOT EXISTS(SELECT 1 FROM drafts WHERE drafts.accountId = memos.accountId AND drafts.memoId = memos.id)
          AND NOT EXISTS(SELECT 1 FROM pending_operations WHERE pending_operations.accountId = memos.accountId AND entityId = memos.id AND state NOT IN ('SUCCEEDED', 'SUPERSEDED'))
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
     * 服务端已不存在的笔记：标记 [remoteMissing]，移入本机「最近删除」。
     *
     * 不做物理删除，因为在服务端删除后用户可能仍想找回正文或查看历史。
     * 标记后的效果：
     *   - 不再出现在全部笔记 / 标签 / 搜索结果里
     *   - 出现在「最近删除」，可手动彻底删除
     *   - 不会被推送到服务端
     *
     * 已经处于 PENDING_DELETE（本地发起删除、等待上传）的记录跳过，
     * 避免把"还没上传成功的删除"误判成"远端已删除"。
     */
    @Query(
        """
        UPDATE memos SET remoteMissing = 1
        WHERE accountId = :accountId
          AND COALESCE(remoteId, id) NOT IN (:serverIds)
          AND remoteMissing = 0
          AND syncState != 'PENDING_DELETE'
        """
    )
    suspend fun markRemoteMissing(accountId: String, serverIds: List<String>): Int

    @Query("SELECT COUNT(*) FROM memos WHERE accountId = :accountId AND isDeleted = 0 AND remoteMissing = 0")
    suspend fun countActive(accountId: String): Int

    /** bootstrap 用：列出需要补正文的笔记（未删除、未缓存、非本地待提交）。 */
    @Query(
        """
        SELECT * FROM memos
        WHERE accountId = :accountId
          AND isDeleted = 0
          AND (contentCachedAt IS NULL OR contentRevision IS NULL OR contentRevision != revision)
          AND syncState = 'SYNCED'
          AND NOT EXISTS(SELECT 1 FROM drafts WHERE drafts.accountId = memos.accountId AND drafts.memoId = memos.id)
          AND NOT EXISTS(SELECT 1 FROM pending_operations WHERE pending_operations.accountId = memos.accountId AND entityId = memos.id AND state NOT IN ('SUCCEEDED', 'SUPERSEDED'))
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

    @Query("SELECT * FROM notebooks WHERE accountId = :accountId AND syncState != 'PENDING_DELETE' ORDER BY sortOrder ASC, name ASC")
    fun observeNotebooks(accountId: String): Flow<List<NotebookEntity>>

    @Query("SELECT * FROM notebooks WHERE accountId = :accountId AND (id = :id OR remoteId = :id) LIMIT 1")
    suspend fun get(accountId: String, id: String): NotebookEntity?

    @Query("SELECT * FROM notebooks WHERE accountId = :accountId AND syncState != 'PENDING_DELETE' ORDER BY sortOrder, name")
    suspend fun list(accountId: String): List<NotebookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocal(notebook: NotebookEntity)

    @Transaction
    suspend fun upsertAll(notebooks: List<NotebookEntity>) {
        notebooks.forEach { incoming ->
            val existing = get(incoming.accountId, incoming.id)
            if (existing == null || existing.syncState == "SYNCED") {
                val parent = incoming.parentId?.let { get(incoming.accountId, it)?.id ?: it }
                upsertLocal(incoming.copy(id = existing?.id ?: incoming.id, parentId = parent, remoteId = existing?.remoteId ?: incoming.remoteId))
            }
        }
    }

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

    @Query("SELECT COUNT(*) FROM pending_operations WHERE accountId = :accountId AND state IN ('PENDING','RUNNING','RETRY_WAIT','CONFLICT')")
    suspend fun countPending(accountId: String): Int

    @Query("SELECT * FROM pending_operations WHERE accountId = :accountId AND state NOT IN ('SUCCEEDED', 'SUPERSEDED') ORDER BY createdAt, rowid")
    fun observeQueue(accountId: String): Flow<List<PendingOperationEntity>>

    @Query("SELECT * FROM pending_operations WHERE state IN ('PENDING', 'RETRY_WAIT', 'RUNNING') ORDER BY createdAt, rowid")
    suspend fun runnable(): List<PendingOperationEntity>

    @Query("SELECT * FROM pending_operations WHERE id = :id")
    suspend fun get(id: String): PendingOperationEntity?

    @Query("SELECT * FROM pending_operations WHERE accountId = :accountId AND entityId = :entityId ORDER BY createdAt DESC, rowid DESC LIMIT 1")
    suspend fun latest(accountId: String, entityId: String): PendingOperationEntity?

    @Query("SELECT * FROM pending_operations WHERE accountId = :accountId AND entityId = :entityId AND state NOT IN ('SUCCEEDED', 'SUPERSEDED') ORDER BY createdAt, rowid")
    suspend fun unresolved(accountId: String, entityId: String): List<PendingOperationEntity>

    @Query("UPDATE pending_operations SET state = 'SUPERSEDED', updatedAt = :now WHERE accountId = :accountId AND entityId = :entityId AND state = 'CONFLICT'")
    suspend fun supersedeConflicts(accountId: String, entityId: String, now: Long)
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
            deletedMemoIds.forEach { id ->
                val local = memoDao.getByAnyId(accountId, id)
                if (local != null && !memoDao.isProtected(accountId, local.id)) memoDao.delete(accountId, local.id)
            }
            deletedNotebookIds.forEach { id ->
                val local = notebookDao.get(accountId, id)
                if (local?.syncState == "SYNCED") notebookDao.delete(accountId, local.id)
            }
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
