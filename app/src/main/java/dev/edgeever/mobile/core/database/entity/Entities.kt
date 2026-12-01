package dev.edgeever.mobile.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 本地笔记镜像。
 *
 * 字段映射自 API.md §2 的 MemoDetail / MemoSummary（CONFIRMED）。
 * 不含 contentJson 之外的服务端私有字段；contentJson 以原始 JSON 字符串保存，
 * 避免客户端臆造 Tiptap 结构（PROJECT_CONTEXT 规则 2）。
 *
 * accountId 用于多实例 / 多账户隔离（SECURITY.md §3.1）。
 */
@Entity(
    tableName = "memos",
    primaryKeys = ["accountId", "id"],
    indices = [
        Index(value = ["accountId", "notebookId"]),
        Index(value = ["accountId", "updatedAt"]),
        Index(value = ["accountId", "isDeleted"]),
    ],
)
data class MemoEntity(
    val accountId: String,
    val id: String,
    val notebookId: String,
    val title: String?,
    val excerpt: String,
    val contentMarkdown: String?,
    val contentJson: String?,
    val contentText: String?,
    val contentHash: String?,
    val tagsCsv: String,
    val isPinned: Boolean,
    val isArchived: Boolean,
    val isDeleted: Boolean,
    val revision: Long,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
    /** 本地同步状态：SYNCED / DIRTY / PENDING_DELETE */
    val syncState: String,
    /**
     * 正文缓存标记：非空表示 contentMarkdown 已从详情接口拉到过（可用于离线阅读）。
     *
     * 列表接口只给摘要，bootstrap 必须逐篇补详情才能离线可读；
     * 这个字段让 bootstrap 能跳过已缓存且未变更的笔记，避免每次全量拉正文。
     */
    val contentCachedAt: String? = null,
    /** 正文真正来自的远端 revision；摘要刷新不得前移这个编辑基准。 */
    val contentRevision: Long? = null,
    /** 离线创建后保留稳定本地 id，远端 id 只用于网络。 */
    val remoteId: String? = null,
    /**
     * 服务端已不存在这条笔记（远端删除或彻底删除）。
     *
     * 这类笔记只保留在本机「最近删除」里，供用户找回或手动彻底删除；
     * 不再出现在全部笔记，也不会被再次推送到服务端（恢复时清空此标记并要求重新同步）。
     */
    @ColumnInfo(defaultValue = "0") val remoteMissing: Boolean = false,
)

@Entity(
    tableName = "notebooks",
    primaryKeys = ["accountId", "id"],
    indices = [Index(value = ["accountId", "parentId"])],
)
data class NotebookEntity(
    val accountId: String,
    val id: String,
    val parentId: String?,
    val name: String,
    val slug: String?,
    val icon: String?,
    val color: String?,
    val textColor: String?,
    val colorTarget: String?,
    val isBold: Boolean,
    val iconInverted: Boolean,
    val rowInverted: Boolean,
    val sortOrder: Long,
    val memoCount: Int,
    val lastMemoUpdatedAt: String?,
    val createdAt: String,
    val updatedAt: String,
    val remoteId: String? = null,
    @ColumnInfo(defaultValue = "'SYNCED'") val syncState: String = "SYNCED",
)

/**
 * 同步状态单例表（每个 accountId 一行）。
 * cursor 与 syncIdentity 必须与数据同事务提交（SYNC_PROTOCOL.md §3）。
 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val accountId: String,
    val cursor: Long,
    val syncIdentity: String?,
    val bootstrapCompleted: Boolean,
    val lastSyncedAt: String?,
)

/**
 * 本地写操作队列（SYNC_PROTOCOL.md §4）。
 * 先持久化再尝试网络提交，进程被杀后可恢复。
 */
@Entity(
    tableName = "pending_operations",
    indices = [Index(value = ["accountId", "state"]), Index(value = ["accountId", "entityId"])],
)
data class PendingOperationEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    /** CREATE_MEMO / UPDATE_MEMO_METADATA / UPDATE_MEMO_CONTENT / DELETE_MEMO ... */
    val type: String,
    val entityId: String,
    /** JSON 负载，具体结构由各操作类型定义 */
    val payloadJson: String,
    /** PENDING / RUNNING / SUCCEEDED / RETRY_WAIT / CONFLICT / FAILED_PERMANENT */
    val state: String,
    val attemptCount: Int,
    val lastErrorCode: String?,
    val nextAttemptAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * 本地草稿（EDITOR.md §6）。
 *
 * 与 MemoEntity 分离存放：正文编辑中的内容先写这里，不依赖网络，
 * 进程被杀后可恢复。保存成功后才清理对应草稿。
 *
 * 与 MemoEntity.contentMarkdown 的区别：
 *  - MemoEntity 是"服务端已确认的镜像"
 *  - DraftEntity 是"用户还没提交的本地编辑"
 */
@Entity(
    tableName = "drafts",
    primaryKeys = ["accountId", "memoId"],
)
data class DraftEntity(
    val accountId: String,
    val memoId: String,
    val markdown: String,
    /** 开始编辑时的服务端版本，用于冲突检测 */
    val baseRevision: Long,
    val baseContentHash: String?,
    val updatedAt: Long,
)
