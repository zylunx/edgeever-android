package dev.edgeever.mobile.data.memo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.network.dto.MemoDetailDto
import dev.edgeever.mobile.core.network.dto.MemoSummaryDto
import dev.edgeever.mobile.core.network.dto.NotebookDto

/**
 * DTO ↔ Entity 映射（ARCHITECTURE.md §1「DTO 与领域模型分离」）。
 *
 * 双份正文策略（依据 2026-11-28 实测，见 docs/API_VERIFIED.md）：
 *  - 只传 Markdown 时服务端会重算 JSON，两者一致；
 *  - 同时传两者时服务端各存各的，不互转 → 客户端一律只写 Markdown，
 *    contentJson 仅作为"服务端算出来的结果"保存，绝不作为写入源。
 */
object MemoMapper {

    fun toEntity(
        dto: MemoDetailDto,
        accountId: String,
        json: Json,
        syncState: String = SYNC_SYNCED,
    ): MemoEntity = MemoEntity(
        accountId = accountId,
        id = dto.id,
        notebookId = dto.notebookId,
        title = dto.title,
        excerpt = dto.excerpt,
        contentMarkdown = dto.contentMarkdown,
        contentJson = dto.contentJson?.let { json.encodeToString(JsonElement.serializer(), it) },
        contentText = dto.contentText,
        contentHash = dto.contentHash,
        tagsCsv = dto.tags.joinToString(TAG_SEPARATOR),
        isPinned = dto.isPinned,
        isArchived = dto.isArchived,
        isDeleted = dto.isDeleted,
        revision = dto.revision,
        createdAt = dto.createdAt,
        updatedAt = dto.updatedAt,
        deletedAt = dto.deletedAt,
        syncState = syncState,
    )

    fun summaryToEntity(
        dto: MemoSummaryDto,
        accountId: String,
        existing: MemoEntity? = null,
        syncState: String = SYNC_SYNCED,
    ): MemoEntity = MemoEntity(
        accountId = accountId,
        id = dto.id,
        notebookId = dto.notebookId,
        title = dto.title,
        excerpt = dto.excerpt,
        // 列表接口不含正文，保留本地已有正文，避免被摘要覆盖成空
        contentMarkdown = existing?.contentMarkdown,
        contentJson = existing?.contentJson,
        contentText = existing?.contentText,
        contentHash = existing?.contentHash ?: "",
        tagsCsv = dto.tags.joinToString(TAG_SEPARATOR),
        isPinned = dto.isPinned,
        isArchived = dto.isArchived,
        isDeleted = dto.isDeleted,
        revision = dto.revision,
        createdAt = dto.createdAt,
        updatedAt = dto.updatedAt,
        deletedAt = dto.deletedAt,
        syncState = syncState,
    )

    fun toEntity(dto: NotebookDto, accountId: String): NotebookEntity = NotebookEntity(
        accountId = accountId,
        id = dto.id,
        parentId = dto.parentId,
        name = dto.name,
        slug = dto.slug,
        icon = dto.icon,
        color = dto.color,
        textColor = dto.textColor,
        colorTarget = dto.colorTarget,
        isBold = dto.isBold,
        iconInverted = dto.iconInverted,
        rowInverted = dto.rowInverted,
        sortOrder = dto.sortOrder,
        memoCount = dto.memoCount,
        lastMemoUpdatedAt = dto.lastMemoUpdatedAt,
        createdAt = dto.createdAt,
        updatedAt = dto.updatedAt,
    )

    fun tagsOf(entity: MemoEntity): List<String> =
        if (entity.tagsCsv.isBlank()) emptyList() else entity.tagsCsv.split(TAG_SEPARATOR)

    const val SYNC_SYNCED = "SYNCED"
    const val SYNC_DIRTY = "DIRTY"
    const val SYNC_PENDING_DELETE = "PENDING_DELETE"
    const val TAG_SEPARATOR = "\u001F"
}

/** 笔记本树节点（UI 层按 parentId 组树，API 只给扁平列表）。 */
data class NotebookNode(
    val entity: NotebookEntity,
    val children: List<NotebookNode> = emptyList(),
) {
    val depth: Int get() = 0
}

object NotebookTreeBuilder {

    /** 按 parentId 组树；孤儿节点（父不存在）提升为顶层，不丢数据。 */
    fun build(notebooks: List<NotebookEntity>): List<NotebookNode> {
        val byParent = notebooks.groupBy { it.parentId }
        val ids = notebooks.map { it.id }.toSet()

        fun childrenOf(parentId: String?, visited: Set<String>): List<NotebookNode> {
            val list = byParent[parentId] ?: emptyList()
            return list
                .filter { it.id !in visited }
                .sortedWith(compareBy({ it.sortOrder }, { it.name }))
                .map { nb ->
                    NotebookNode(
                        entity = nb,
                        children = childrenOf(nb.id, visited + nb.id),
                    )
                }
        }

        val roots = childrenOf(null, emptySet()).toMutableList()
        // 孤儿：parentId 非空但父节点不在集合里
        val orphans = notebooks
            .filter { it.parentId != null && it.parentId !in ids }
            .sortedWith(compareBy({ it.sortOrder }, { it.name }))
            .map { NotebookNode(it) }
        roots += orphans
        return roots
    }
}
