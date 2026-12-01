package dev.edgeever.mobile.data.sync

import dev.edgeever.mobile.core.network.dto.MemoDetailDto
import dev.edgeever.mobile.core.network.dto.MemoUpdateRequestDto
import dev.edgeever.mobile.core.network.dto.NotebookDto
import dev.edgeever.mobile.core.network.dto.NotebookUpdateRequestDto
import kotlinx.serialization.Serializable

/** Durable, account-scoped intent. Tokens and edit sessions are deliberately never persisted here. */
@Serializable
data class OfflineOperation(
    val baseUrl: String,
    val userId: String,
    val memo: MemoDetailDto? = null,
    val notebook: NotebookDto? = null,
    val metadata: MemoUpdateRequestDto? = null,
    val notebookUpdate: NotebookUpdateRequestDto? = null,
    val baseRevision: Long? = null,
    val baseContentHash: String? = null,
    /** Only our own successful predecessor may advance a queued edit's base. */
    val dependsOn: String? = null,
    val acknowledgedMemo: MemoDetailDto? = null,
    val acknowledgedNotebook: NotebookDto? = null,
)

object OfflineOperationType {
    const val CREATE_MEMO = "CREATE_MEMO"
    const val CONTENT = "UPDATE_MEMO_CONTENT"
    const val METADATA = "UPDATE_MEMO_METADATA"
    const val TRASH = "DELETE_MEMO"
    const val RESTORE = "RESTORE_MEMO"
    const val DELETE = "DELETE_MEMO_PERMANENT"
    const val CREATE_NOTEBOOK = "CREATE_NOTEBOOK"
    const val UPDATE_NOTEBOOK = "UPDATE_NOTEBOOK"
    const val DELETE_NOTEBOOK = "DELETE_NOTEBOOK"
}
