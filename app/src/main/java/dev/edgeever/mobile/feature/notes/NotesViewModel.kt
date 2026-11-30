package dev.edgeever.mobile.feature.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.data.memo.MemoRepository
import dev.edgeever.mobile.data.memo.NotebookTreeBuilder
import dev.edgeever.mobile.data.sync.BootstrapProgress
import dev.edgeever.mobile.data.sync.BootstrapSyncer
import javax.inject.Inject

data class NotesUiState(
    val loading: Boolean = true,
    val memos: List<MemoEntity> = emptyList(),
    val notebooks: List<NotebookEntity> = emptyList(),
    val selectedNotebookId: String? = null,
    val selectedTag: String? = null,
    val tags: List<NoteTag> = emptyList(),
    val totalNotes: Int? = null,
    val searchQuery: String = "",
    val errorMessage: String? = null,
    val busy: Boolean = false,
    val searchSubmitted: Boolean = false,
    /** bootstrap 全量同步状态（离线可读的基础） */
    val bootstrap: BootstrapProgress = BootstrapProgress(),
) {
    /** 笔记本树（按 parentId 组，孤儿提升为顶层）。 */
    val notebookTree get() = NotebookTreeBuilder.build(notebooks)
}

@HiltViewModel
class NotesViewModel @Inject constructor(
    private val repo: MemoRepository,
    private val credentialStore: CredentialStore,
    private val bootstrapSyncer: BootstrapSyncer,
) : ViewModel() {

    private val _state = MutableStateFlow(NotesUiState())
    val state: StateFlow<NotesUiState> = _state.asStateFlow()

    private var accountId: String? = null
    private var baseUrl: String? = null
    private var userId: String? = null

    private var notebookObserver: Job? = null
    private var tagObserver: Job? = null
    private var memoObserver: Job? = null
    private var refreshJob: Job? = null
    private var searchJob: Job? = null

    fun start(baseUrl: String, userId: String, searchOnly: Boolean = false) {
        val account = credentialStore.accountKeyOf(baseUrl, userId)
        if (this.baseUrl == baseUrl && accountId == account) return
        notebookObserver?.cancel()
        tagObserver?.cancel()
        memoObserver?.cancel()
        refreshJob?.cancel()
        searchJob?.cancel()
        this.baseUrl = baseUrl
        this.userId = userId
        accountId = account
        _state.value = NotesUiState(loading = !searchOnly)
        if (searchOnly) return
        notebookObserver = viewModelScope.launch {
            repo.observeNotebooks(account).collect { list ->
                _state.update { it.copy(notebooks = list) }
            }
        }
        tagObserver = viewModelScope.launch {
            repo.observeTagGroups(account).collect { groups ->
                val tags = collectNoteTags(groups)
                _state.update { it.copy(tags = tags, totalNotes = groups.sumOf { group -> group.memoCount }) }
            }
        }
        observeSelection()
        refresh(showLoading = true)
        runBootstrap(baseUrl, userId)
    }

    /**
     * 首次进入首页时做一次全量同步（M3 3.4）。
     *
     * 只在 bootstrap 未完成时跑，避免每次进首页都全量拉一遍；
     * 完成后会把未缓存的正文补齐，未打开过的笔记也能离线阅读。
     */
    private fun runBootstrap(baseUrl: String, userId: String) {
        viewModelScope.launch {
            _state.update { it.copy(bootstrap = BootstrapProgress(running = true)) }
            val result = bootstrapSyncer.run(baseUrl, userId) { progress ->
                _state.update { it.copy(bootstrap = progress) }
            }
            if (result.isFailure) {
                _state.update {
                    it.copy(
                        bootstrap = it.bootstrap.copy(
                            running = false,
                            errorMessage = result.exceptionOrNull()?.message,
                        ),
                    )
                }
            }
        }
    }

    /** 手动触发一次全量同步（设置页/下拉刷新用）。 */
    fun syncNow() {
        val base = baseUrl ?: return
        val user = userId ?: return
        viewModelScope.launch {
            _state.update { it.copy(bootstrap = BootstrapProgress(running = true)) }
            bootstrapSyncer.run(base, user, force = true) { progress ->
                _state.update { it.copy(bootstrap = progress) }
            }.onFailure { error ->
                _state.update {
                    it.copy(bootstrap = it.bootstrap.copy(running = false, errorMessage = error.message))
                }
            }
        }
    }

    private fun observeSelection() {
        val account = accountId ?: return
        val notebook = _state.value.selectedNotebookId
        val tag = _state.value.selectedTag
        memoObserver?.cancel()
        memoObserver = viewModelScope.launch {
            val notes = if (tag == null) repo.observeMemos(account, notebook) else repo.observeMemosByTag(account, tag)
            notes.collect { list -> _state.update { it.copy(memos = list, loading = false) } }
        }
    }

    fun refresh(showLoading: Boolean = false) {
        val base = baseUrl ?: return
        val notebook = _state.value.selectedNotebookId
        val tag = _state.value.selectedTag
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (showLoading && _state.value.memos.isEmpty()) _state.update { it.copy(loading = true) }
            val notebooks = repo.refreshNotebooks(base)
            ensureActive()
            val result = if (notebooks.isSuccess) {
                repo.refreshMemos(base, notebookId = notebook, tag = tag, includeDescendants = false)
            } else notebooks
            ensureActive()
            _state.update { it.copy(loading = false, errorMessage = result.exceptionOrNull()?.let(::describe)) }
        }
    }

    fun selectNotebook(id: String?) {
        if (_state.value.selectedNotebookId == id && _state.value.selectedTag == null) return
        _state.update { it.copy(selectedNotebookId = id, selectedTag = null, memos = emptyList(), loading = true) }
        observeSelection()
        refresh()
    }

    fun selectTag(tag: String) {
        if (_state.value.selectedTag == tag) return
        refreshJob?.cancel()
        _state.update { it.copy(selectedNotebookId = null, selectedTag = tag, memos = emptyList(), loading = true, errorMessage = null) }
        observeSelection()
    }

    fun onSearchChange(query: String) {
        searchJob?.cancel()
        _state.update { it.copy(searchQuery = query, memos = emptyList(), loading = false, searchSubmitted = false, errorMessage = null) }
    }

    fun search() {
        val base = baseUrl ?: return
        val query = _state.value.searchQuery.trim().ifEmpty { return }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, searchSubmitted = true, errorMessage = null) }
            val result = repo.searchSummaries(base, query)
            ensureActive()
            _state.update {
                it.copy(memos = result.getOrDefault(emptyList()), loading = false,
                    errorMessage = result.exceptionOrNull()?.let(::describe))
            }
        }
    }

    fun createMemo(onCreated: (String) -> Unit) {
        val base = baseUrl ?: return
        val ui = _state.value
        if (ui.busy) return
        val notebookId = ui.selectedNotebookId ?: ui.notebooks.firstOrNull()?.id
        if (notebookId == null) {
            _state.update { it.copy(errorMessage = "没有可用的笔记本，请先刷新或创建笔记本") }
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            repo.createMemo(base, notebookId, title = "无标题笔记", markdown = "")
                .onSuccess { memo ->
                    _state.update { it.copy(busy = false, errorMessage = null) }
                    onCreated(memo.id)
                }.onFailure { error ->
                    _state.update { it.copy(busy = false, errorMessage = describe(error)) }
                }
        }
    }

    fun togglePin(memo: MemoEntity) {
        val base = baseUrl ?: return
        viewModelScope.launch {
            repo.updateMetadata(base, memo.id, isPinned = !memo.isPinned)
                .onFailure { e -> _state.update { it.copy(errorMessage = describe(e)) } }
        }
    }

    fun trash(memo: MemoEntity) {
        val base = baseUrl ?: return
        viewModelScope.launch {
            repo.trashMemo(base, memo.id)
                .onSuccess { _state.update { s -> s.copy(memos = s.memos.filterNot { it.id == memo.id }) } }
                .onFailure { e -> _state.update { it.copy(errorMessage = describe(e)) } }
        }
    }

    fun clearError() = _state.update { it.copy(errorMessage = null) }

    private fun describe(t: Throwable?): String {
        val failure = (t as? dev.edgeever.mobile.core.network.ApiException)?.failure
        if (failure == null) return t?.message ?: "未知错误"
        return describeFailure(failure)
    }

    private fun describeFailure(f: ApiFailure): String = when (f.kind) {
        dev.edgeever.mobile.core.network.ApiErrorKind.UNAUTHORIZED -> "登录已失效，请重新登录"
        dev.edgeever.mobile.core.network.ApiErrorKind.NOT_FOUND -> "笔记或笔记本不存在"
        dev.edgeever.mobile.core.network.ApiErrorKind.FORBIDDEN -> "没有权限执行该操作"
        dev.edgeever.mobile.core.network.ApiErrorKind.RATE_LIMITED -> "操作过于频繁"
        dev.edgeever.mobile.core.network.ApiErrorKind.SERVER_ERROR -> "服务端错误（${f.httpStatus}）"
        else -> if (f.httpStatus == 0) "网络连接失败" else f.message.ifBlank { f.code }
    }
}
