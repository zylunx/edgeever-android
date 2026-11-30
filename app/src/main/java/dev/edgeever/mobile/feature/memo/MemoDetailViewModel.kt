package dev.edgeever.mobile.feature.memo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.data.memo.MemoRepository
import dev.edgeever.mobile.data.memo.SaveContentResult
import javax.inject.Inject

data class MemoDetailUiState(
    val loading: Boolean = true,
    val memo: MemoEntity? = null,
    val editing: Boolean = false,
    val draft: String = "",
    val saving: Boolean = false,
    val errorMessage: String? = null,
    /** 冲突时保留本地草稿，让用户选择（SYNC_PROTOCOL §5.3） */
    val conflict: ConflictInfo? = null,
    val remoteMarkdownOnConflict: String? = null,
    /** 存在未提交的本地草稿 */
    val hasDraft: Boolean = false,
    /** 草稿是否已从服务端版本恢复（用于提示用户） */
    val draftRestored: Boolean = false,
)

data class ConflictInfo(
    val code: String,
    val message: String,
)

@HiltViewModel
class MemoDetailViewModel @Inject constructor(
    private val repo: MemoRepository,
    private val credentialStore: CredentialStore,
    private val draftDao: dev.edgeever.mobile.core.database.DraftDao,
) : ViewModel() {

    private val _state = MutableStateFlow(MemoDetailUiState())
    val state: StateFlow<MemoDetailUiState> = _state.asStateFlow()

    private var baseUrl: String? = null
    private var accountId: String? = null
    private var memoId: String? = null

    fun start(baseUrl: String, userId: String, memoId: String) {
        if (this.memoId == memoId) return
        this.baseUrl = baseUrl
        this.memoId = memoId
        accountId = credentialStore.accountKeyOf(baseUrl, userId)

        viewModelScope.launch {
            repo.observeMemo(accountId!!, memoId).collect { entity ->
                _state.update { s ->
                    s.copy(
                        memo = entity,
                        // 未进入编辑态时，草稿跟随服务端内容
                        draft = if (!s.editing) entity?.contentMarkdown ?: "" else s.draft,
                        loading = false,
                    )
                }
            }
        }
        // 恢复未提交的草稿（EDITOR.md §6：进程被杀后可恢复）
        viewModelScope.launch {
            val draft = draftDao.get(accountId!!, memoId)
            if (draft != null) {
                _state.update {
                    it.copy(
                        draft = draft.markdown,
                        hasDraft = true,
                        draftRestored = true,
                        editing = true,
                    )
                }
            }
        }

        // 拉最新详情
        viewModelScope.launch {
            repo.loadMemoDetail(baseUrl, memoId)
                .onSuccess { dto ->
                    // 不依赖 Room Flow 的时序：直接把详情回写到 UI 状态，
                    // 避免"本地行存在但正文还没刷进 UI"的窗口期显示成空笔记。
                    _state.update { s ->
                        s.copy(
                            loading = false,
                            draft = if (!s.editing) (dto.contentMarkdown ?: "") else s.draft,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loading = false, errorMessage = describe(e)) }
                }
        }
    }

    fun beginEdit() {
        _state.update { it.copy(editing = true, draft = it.memo?.contentMarkdown ?: "") }
    }

    /** 取消编辑：回到服务端版本，但保留本地草稿（可再次恢复）。 */
    fun cancelEdit() {
        _state.update {
            it.copy(
                editing = false,
                draft = it.memo?.contentMarkdown ?: "",
                conflict = null,
                draftRestored = false,
            )
        }
    }

    /** 放弃本地草稿（用户明确选择）。 */
    fun discardDraft() {
        val acc = accountId ?: return
        val id = memoId ?: return
        viewModelScope.launch {
            draftJob?.cancel()
            draftDao.delete(acc, id)
            _state.update {
                it.copy(
                    editing = false,
                    draft = it.memo?.contentMarkdown ?: "",
                    hasDraft = false,
                    draftRestored = false,
                    conflict = null,
                )
            }
        }
    }

    private var draftJob: kotlinx.coroutines.Job? = null

    /** 内容变化：更新 UI + 防抖 1000ms 写本地草稿（不依赖网络）。 */
    fun onDraftChange(v: String) {
        _state.update { it.copy(draft = v) }
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            kotlinx.coroutines.delay(DRAFT_DEBOUNCE_MS)
            persistDraft(v)
        }
    }

    private suspend fun persistDraft(markdown: String) {
        val acc = accountId ?: return
        val id = memoId ?: return
        val memo = _state.value.memo
        draftDao.upsert(
            dev.edgeever.mobile.core.database.entity.DraftEntity(
                accountId = acc,
                memoId = id,
                markdown = markdown,
                baseRevision = memo?.revision ?: 0,
                baseContentHash = memo?.contentHash,
                updatedAt = System.currentTimeMillis(),
            )
        )
        _state.update { it.copy(hasDraft = true) }
    }

    /** 保存正文：走 edit session + 乐观锁。 */
    fun save() {
        val base = baseUrl ?: return
        val id = memoId ?: return
        val markdown = _state.value.draft
        viewModelScope.launch {
            _state.update { it.copy(saving = true, errorMessage = null) }
            when (val result = repo.saveContent(base, id, markdown)) {
                is SaveContentResult.Success -> {
                    draftDao.delete(accountId!!, id)
                    _state.update {
                        it.copy(
                            saving = false,
                            editing = false,
                            conflict = null,
                            draft = markdown,
                            hasDraft = false,
                            draftRestored = false,
                        )
                    }
                }
                is SaveContentResult.Conflict -> {
                    // 不静默覆盖：保留本地草稿，同时把远端版本拉下来给用户对比
                    val remote = repo.loadMemoDetail(base, id).getOrNull()
                    _state.update {
                        it.copy(
                            saving = false,
                            conflict = ConflictInfo(result.failure.code, result.failure.message),
                            remoteMarkdownOnConflict = remote?.contentMarkdown,
                        )
                    }
                }
                is SaveContentResult.Failure -> _state.update {
                    it.copy(saving = false, errorMessage = describeFailure(result.failure))
                }
            }
        }
    }

    /** 冲突处理：采用远端版本（放弃本地草稿）。 */
    fun useRemoteVersion() {
        _state.update {
            it.copy(
                draft = it.remoteMarkdownOnConflict ?: "",
                conflict = null,
                editing = false,
            )
        }
    }

    /** 冲突处理：保留本地草稿继续编辑（用户可手动合并）。 */
    fun keepLocalDraft() {
        _state.update { it.copy(conflict = null) }
    }

    fun togglePin() {
        val base = baseUrl ?: return
        val memo = _state.value.memo ?: return
        viewModelScope.launch {
            repo.updateMetadata(base, memo.id, isPinned = !memo.isPinned)
                .onFailure { e -> _state.update { s -> s.copy(errorMessage = describe(e)) } }
        }
    }

    fun rename(title: String) {
        val base = baseUrl ?: return
        val id = memoId ?: return
        viewModelScope.launch {
            repo.updateMetadata(base, id, title = title)
                .onFailure { e -> _state.update { s -> s.copy(errorMessage = describe(e)) } }
        }
    }

    fun trash(onDone: () -> Unit) {
        val base = baseUrl ?: return
        val id = memoId ?: return
        viewModelScope.launch {
            repo.trashMemo(base, id)
                .onSuccess { onDone() }
                .onFailure { e -> _state.update { s -> s.copy(errorMessage = describe(e)) } }
        }
    }

    fun clearError() = _state.update { it.copy(errorMessage = null) }

    private fun describe(t: Throwable?): String {
        val failure = (t as? dev.edgeever.mobile.core.network.ApiException)?.failure
            ?: return t?.message ?: "未知错误"
        return describeFailure(failure)
    }

    private fun describeFailure(f: ApiFailure): String = when (f.kind) {
        dev.edgeever.mobile.core.network.ApiErrorKind.UNAUTHORIZED -> "登录已失效，请重新登录"
        dev.edgeever.mobile.core.network.ApiErrorKind.EDIT_SESSION_REQUIRED -> "保存被拒绝（缺少编辑会话）"
        dev.edgeever.mobile.core.network.ApiErrorKind.NOT_FOUND -> "笔记已被删除"
        dev.edgeever.mobile.core.network.ApiErrorKind.SERVER_ERROR -> "服务端错误（${f.httpStatus}）"
        else -> if (f.httpStatus == 0) "网络连接失败，草稿已保留" else f.message.ifBlank { f.code }
    }

    private companion object {
        /** 自动保存防抖（EDITOR.md §6 要求 800–1500ms） */
        const val DRAFT_DEBOUNCE_MS = 1000L
    }
}
