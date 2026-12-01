package dev.edgeever.mobile.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 笔记与笔记本 DTO。
 *
 * 事实来源：API.md §2、§3（CONFIRMED）+ 2026-11-28 实测（见 docs/API_VERIFIED.md）。
 */

@Serializable
data class MemoSummaryDto(
    val id: String,
    val notebookId: String,
    val title: String? = null,
    val excerpt: String = "",
    val tags: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isDeleted: Boolean = false,
    val revision: Long = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val deletedAt: String? = null,
)

@Serializable
data class MemoDetailDto(
    val id: String,
    val notebookId: String,
    val title: String? = null,
    val excerpt: String = "",
    val tags: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isDeleted: Boolean = false,
    val revision: Long = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val deletedAt: String? = null,
    val contentJson: JsonElement? = null,
    val contentMarkdown: String? = null,
    val contentText: String? = null,
    val contentHash: String? = null,
    val sourceMemoIds: List<String> = emptyList(),
    val mergeSourceCount: Int = 0,
    val mergedIntoMemoId: String? = null,
)

@Serializable
data class MemoListResponseDto(
    val memos: List<MemoSummaryDto> = emptyList(),
    val totalCount: Int? = null,
    val nextCursor: String? = null,
)

@Serializable
data class MemoDetailEnvelopeDto(
    val memo: MemoDetailDto,
)

/**
 * 新建笔记请求（API.md §2.2）。
 *
 * 实测结论（docs/API_VERIFIED.md）：
 *  - 只传 contentMarkdown 可行，服务端会转换成 contentJson；
 *  - 只传 contentJson 可行，但 contentMarkdown 会被置为空串（不是 null）；
 *  - 两者同时传时服务端**不做互转**，各存各的 → 客户端必须只传一个，避免双份不一致。
 */
@Serializable
data class MemoCreateRequestDto(
    val notebookId: String,
    val title: String? = null,
    val contentMarkdown: String? = null,
    val contentJson: JsonElement? = null,
    val tags: List<String>? = null,
)

/**
 * 更新笔记请求（API.md §2.4）。
 *
 * 改正文时 editSessionId / expectedRevision / expectedContentHash 三者必须同时传，
 * 缺一个就 428（已实测）。
 */
@Serializable
data class MemoUpdateRequestDto(
    val editSessionId: String? = null,
    val expectedRevision: Long? = null,
    val expectedContentHash: String? = null,
    val title: String? = null,
    val contentMarkdown: String? = null,
    val contentJson: JsonElement? = null,
    val tags: List<String>? = null,
    val isPinned: Boolean? = null,
    val notebookId: String? = null,
)

@Serializable
data class EditSessionDto(
    val id: String,
    val memoId: String,
    val baseRevision: Long,
    val baseContentHash: String,
    val expiresAt: String? = null,
)

@Serializable
data class EditSessionEnvelopeDto(
    val editSession: EditSessionDto,
)

@Serializable
data class NotebookDto(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val slug: String? = null,
    val icon: String? = null,
    val color: String? = null,
    val textColor: String? = null,
    val colorTarget: String? = null,
    val isBold: Boolean = false,
    val iconInverted: Boolean = false,
    val rowInverted: Boolean = false,
    val sortOrder: Long = 0,
    val memoCount: Int = 0,
    val lastMemoUpdatedAt: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/** Verified against upstream shared/schemas.ts at f89a05c73bcf016630f6e6e1c4a3c69306b67430. */
@Serializable
data class NotebookUpdateRequestDto(
    val name: String? = null,
    val parentId: String? = null,
    val sortOrder: Long? = null,
)

@Serializable
data class NotebookListResponseDto(
    val notebooks: List<NotebookDto> = emptyList(),
)

@Serializable
data class NotebookEnvelopeDto(
    val notebook: NotebookDto,
)

@Serializable
data class TagSummaryDto(
    val name: String,
    val memoCount: Int = 0,
    val updatedAt: String? = null,
)

@Serializable
data class TagListResponseDto(
    val tags: List<TagSummaryDto> = emptyList(),
)

@Serializable
data class BatchMoveRequestDto(
    val memoIds: List<String>,
    val notebookId: String,
)

@Serializable
data class BatchResultDto(
    val ok: Boolean = true,
    @SerialName("moved") val moved: Int? = null,
    @SerialName("deleted") val deleted: Int? = null,
)
