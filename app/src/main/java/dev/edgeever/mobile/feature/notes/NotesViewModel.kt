package dev.edgeever.mobile.feature.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.database.entity.NotebookEntity
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.data.memo.MemoRepository
import dev.edgeever.mobile.data.memo.NotebookTreeBuilder
import dev.edgeever.mobile.data.preferences.AppPreferences
import dev.edgeever.mobile.data.preferences.AppPreferencesState
import dev.edgeever.mobile.data.preferences.SavedFilter
import dev.edgeever.mobile.data.sync.BootstrapProgress
import dev.edgeever.mobile.data.sync.BootstrapSyncer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotesUiState(
    val loading: Boolean = true,
    val allMemos: List<MemoEntity> = emptyList(),
    val deletedMemos: List<MemoEntity> = emptyList(),
    val notebooks: List<NotebookEntity> = emptyList(),
    val selectedNotebookId: String? = null,
    val selectedTag: String? = null,
    val scope: String = "all",
    val tags: List<NoteTag> = emptyList(),
    val searchQuery: String = "",
    val errorMessage: String? = null,
    val busy: Boolean = false,
    val searchSubmitted: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val selectionMode: Boolean = false,
    val preferences: AppPreferencesState = AppPreferencesState(),
    val accountId: String = "",
    val pendingCount: Int = 0,
    val bootstrap: BootstrapProgress = BootstrapProgress(),
    /** 实例校验中：首页右上角状态圈显示转圈。 */
    val verifying: Boolean = false,
    /** 最近一次校验失败原因；null 表示连接正常。 */
    val verifyError: String? = null,
) {
    val notebookTree get() = NotebookTreeBuilder.build(notebooks)
    val totalNotes get() = allMemos.size
    val filterHistory get() = preferences.filters.filter { it.accountId == accountId }
    val memos: List<MemoEntity> get() {
        val source = if (scope == "trash") deletedMemos else allMemos
        val notebookIds = selectedNotebookId?.let { selected ->
            buildSet {
                add(selected)
                repeat(notebooks.size) { notebooks.filter { it.parentId in this }.forEach { add(it.id) } }
            }
        }
        val filtered = source.filter { memo ->
            (notebookIds == null || memo.notebookId in notebookIds) &&
                (scope != "uncategorized" || memo.notebookId.isBlank() || notebooks.any { it.id == memo.notebookId && it.name == "未分类" }) &&
                (selectedTag == null || selectedTag in memo.tagsCsv.split('\u001f')) &&
                (searchQuery.isBlank() || listOfNotNull(memo.title, memo.contentMarkdown, memo.contentText, memo.excerpt, memo.tagsCsv)
                    .any { it.contains(searchQuery.trim(), ignoreCase = true) })
        }
        val comparator = when (preferences.sort) {
            "created" -> compareByDescending<MemoEntity> { it.createdAt }
            "title" -> compareBy<MemoEntity> { it.title.orEmpty().lowercase() }
            else -> compareByDescending<MemoEntity> { it.updatedAt }
        }
        return filtered.sortedWith(compareByDescending<MemoEntity> { it.isPinned }.then(comparator))
    }
}

@HiltViewModel
class NotesViewModel @Inject constructor(
    private val repo: MemoRepository,
    private val credentialStore: CredentialStore,
    private val bootstrapSyncer: BootstrapSyncer,
    private val authRepository: dev.edgeever.mobile.data.auth.AuthRepository,
    val preferences: AppPreferences,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {
    private val mutable = MutableStateFlow(NotesUiState())
    val state: StateFlow<NotesUiState> = mutable.asStateFlow()
    private var baseUrl: String? = null
    private var userId: String? = null
    private val observers = mutableListOf<Job>()
    private var refreshJob: Job? = null

    fun start(baseUrl: String, userId: String, searchOnly: Boolean = false) {
        val account = credentialStore.accountKeyOf(baseUrl, userId)
        if (this.baseUrl == baseUrl && mutable.value.accountId == account) {
            /*
             * 已经初始化过：不重建观察者，但**仍然要同步一次**。
             *
             * 之前的实现直接 return，导致从编辑页/设置页返回首页时
             * 完全不拉远端，服务端的新增与删除都看不到。
             * 这里沿用同一个 refresh()，它内部有 refreshJob 去重，
             * 短时间内多次返回不会叠加请求。
             */
            if (!searchOnly) refresh()
            return
        }
        observers.forEach(Job::cancel)
        observers.clear()
        this.baseUrl = baseUrl
        this.userId = userId
        mutable.value = NotesUiState(accountId = account, preferences = preferences.state.value)
        observers += viewModelScope.launch { repo.observeMemos(account, null).collect { notes ->
            mutable.update { it.copy(allMemos = notes, loading = false) }; rebuildTags()
        } }
        observers += viewModelScope.launch { repo.observeNotebooks(account).collect { notes -> mutable.update { it.copy(notebooks = notes) } } }
        observers += viewModelScope.launch { repo.observeTrash(account).collect { notes -> mutable.update { it.copy(deletedMemos = notes) } } }
        observers += viewModelScope.launch { repo.observePendingCount(account).collect { count -> mutable.update { it.copy(pendingCount = count) } } }
        observers += viewModelScope.launch { preferences.state.collect { settings -> mutable.update { it.copy(preferences = settings) }; rebuildTags() } }
        startVerify()
        if (!searchOnly) refresh()
    }

    private fun rebuildTags() {
        mutable.update { state ->
            val counts = mutableMapOf<String, Int>()
            state.allMemos.forEach { memo -> memo.tagsCsv.split('\u001f').filter(String::isNotBlank).distinct().forEach { counts[it] = (counts[it] ?: 0) + 1 } }
            state.preferences.tagColors.keys.filter { it.startsWith("${state.accountId}\u001f") }.forEach { counts.putIfAbsent(it.substringAfter('\u001f'), 0) }
            state.copy(tags = counts.entries.sortedBy { it.key }.map { NoteTag(it.key, it.value) })
        }
    }

    /**
     * 校验实例状态。
     *
     * 放在首页 ViewModel 而不是认证流程里：认证页进入主界面后就会被销毁，
     * 它的协程会跟着取消，状态永远停在「校验中」。
     * 这里用首页自己的 viewModelScope，状态能持续回传给右上角状态圈。
     */
    private fun startVerify() {
        val base = baseUrl ?: return
        viewModelScope.launch {
            mutable.update { it.copy(verifying = true) }
            val session = authRepository.checkSession(base)
            mutable.update {
                it.copy(
                    verifying = false,
                    verifyError = if (session is dev.edgeever.mobile.data.auth.SessionState.Offline) session.reason else null,
                )
            }
            // 明确判定登录失效时，提示用户需要重新登录（不静默）
            if (session is dev.edgeever.mobile.data.auth.SessionState.Expired ||
                session is dev.edgeever.mobile.data.auth.SessionState.NotAuthenticated
            ) {
                mutable.update { it.copy(errorMessage = "登录状态已失效，请到设置里重新登录") }
            }
        }
    }

    fun recheckInstance() = startVerify()

    fun refresh(showLoading: Boolean = false) {
        val base = baseUrl ?: return
        val user = userId ?: return
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            if (showLoading && mutable.value.allMemos.isEmpty()) mutable.update { it.copy(loading = true) }
            mutable.update { it.copy(bootstrap = BootstrapProgress(running = true)) }
            bootstrapSyncer.run(base, user, force = showLoading) { p -> mutable.update { it.copy(bootstrap = p) } }
                .onFailure { e -> mutable.update { it.copy(errorMessage = "同步未完成：${describe(e)}；本地笔记仍可使用", bootstrap = it.bootstrap.copy(running = false)) } }

            /*
             * 必须拉一次「全量未筛选列表」，这是唯一会对账远端删除的入口。
             *
             * 之前这里只调了 refreshMemos(trash = true)：那是一次回收站查询，
             * 服务端删掉的笔记永远进不了对账范围，所以本地一直留着。
             */
            repo.refreshMemos(base, trash = false).onFailure {
                // 网络失败时保留本地数据，不提示打断
            }
            repo.refreshMemos(base, trash = true).onFailure { /* Offline trash stays visible from Room. */ }
            mutable.update { it.copy(loading = false) }
        }
    }

    fun syncNow() = refresh(true)
    fun selectNotebook(id: String?) { mutable.update { it.copy(selectedNotebookId = id, selectedTag = null, scope = "all", selectedIds = emptySet(), selectionMode = false) } }
    fun selectTag(tag: String) { mutable.update { it.copy(selectedTag = tag, scope = "all", selectedIds = emptySet(), selectionMode = false) } }
    fun selectScope(scope: String) { mutable.update { it.copy(scope = scope, selectedNotebookId = null, selectedTag = null, selectedIds = emptySet(), selectionMode = false) } }
    fun clearTag() { mutable.update { it.copy(selectedTag = null) } }
    fun onSearchChange(query: String) { mutable.update { it.copy(searchQuery = query, searchSubmitted = query.isNotBlank(), errorMessage = null) } }
    fun search() {
        val ui = mutable.value
        if (ui.searchQuery.isBlank()) return
        preferences.rememberFilter(SavedFilter(ui.accountId, ui.searchQuery.trim(), ui.selectedNotebookId, ui.selectedTag))
        mutable.update { it.copy(searchSubmitted = true) }
    }
    fun useFilter(filter: SavedFilter) { mutable.update { it.copy(searchQuery = filter.query, selectedNotebookId = filter.notebookId, selectedTag = filter.tag, scope = "all", searchSubmitted = true) } }
    fun saveFilter() { val s = mutable.value; preferences.rememberFilter(SavedFilter(s.accountId, s.searchQuery, s.selectedNotebookId, s.selectedTag)) }
    fun setLayout(value: String) = preferences.update { it.copy(layout = value) }
    fun setSort(value: String) = preferences.update { it.copy(sort = value) }
    fun toggleSelection(id: String) { mutable.update { it.copy(selectionMode = true, selectedIds = if (id in it.selectedIds) it.selectedIds - id else it.selectedIds + id) } }
    fun selectAll() { mutable.update { it.copy(selectionMode = true, selectedIds = it.memos.map { note -> note.id }.toSet()) } }
    fun cancelSelection() { mutable.update { it.copy(selectionMode = false, selectedIds = emptySet()) } }

    fun createMemo(onCreated: (String) -> Unit) = createWithContent("", "", onCreated)
    fun createWithContent(title: String, markdown: String, onCreated: (String) -> Unit) {
        val base = baseUrl ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true) }
        viewModelScope.launch {
            repo.createMemo(base, mutable.value.selectedNotebookId ?: "", title, markdown)
                .onSuccess { mutable.update { it.copy(busy = false) }; onCreated(it.id) }
                .onFailure { e -> mutable.update { it.copy(busy = false, errorMessage = describe(e)) } }
        }
    }
    fun togglePin(memo: MemoEntity) = execute { repo.updateMetadata(baseUrl!!, memo.id, isPinned = !memo.isPinned).getOrThrow(); "已${if (memo.isPinned) "取消置顶" else "置顶"}，等待同步" }
    fun trash(memo: MemoEntity) = execute { repo.trashMemo(baseUrl!!, memo.id).getOrThrow(); "已移到最近删除" }
    fun restore(memo: MemoEntity) = execute { repo.restoreMemo(baseUrl!!, memo.id).getOrThrow(); "已恢复笔记" }
    fun deletePermanently(memo: MemoEntity) = execute { repo.deletePermanently(baseUrl!!, memo.id).getOrThrow(); "已请求彻底删除" }
    fun batchTrash() = batch { note -> repo.trashMemo(baseUrl!!, note.id).getOrThrow() }
    fun moveNotes(ids: Set<String>, notebookId: String) = execute {
        ids.forEach { repo.updateMetadata(baseUrl!!, it, notebookId = notebookId).getOrThrow() }
        cancelSelection(); "已移动 ${ids.size} 条笔记，等待同步"
    }
    fun setTags(ids: Set<String>, tags: String) = execute {
        val values = tags.split(',', '，', '\n').map(String::trim).filter(String::isNotBlank).distinct()
        ids.forEach { repo.updateMetadata(baseUrl!!, it, tags = values).getOrThrow() }
        cancelSelection(); "已更新标签，等待同步"
    }
    private fun batch(action: suspend (MemoEntity) -> Unit) = execute {
        val notes = mutable.value.memos.filter { it.id in mutable.value.selectedIds }
        notes.forEach { action(it) }; cancelSelection(); "已处理 ${notes.size} 条笔记"
    }
    fun createNotebook(name: String, parentId: String? = null) = execute { repo.createNotebook(baseUrl!!, name, parentId).getOrThrow(); "已新建笔记本" }
    fun renameNotebook(id: String, name: String) = execute { repo.updateNotebook(baseUrl!!, id, name = name).getOrThrow(); "已重命名" }
    fun deleteNotebook(id: String) = execute { repo.deleteNotebook(baseUrl!!, id).getOrThrow(); selectNotebook(null); "已删除笔记本" }
    fun moveNotebook(id: String, direction: Int) = execute {
        val current = mutable.value.notebooks.first { it.id == id }
        val siblings = mutable.value.notebooks.filter { it.parentId == current.parentId }.sortedBy { it.sortOrder }.map { it.id }.toMutableList()
        val index = siblings.indexOf(id); val next = index + direction
        if (next in siblings.indices) { siblings[index] = siblings[next]; siblings[next] = id; repo.reorderNotebooks(baseUrl!!, siblings).getOrThrow() }
        "笔记本顺序已更新；当前使用上下移动，拖拽排序尚未接入"
    }
    fun createTag(name: String, color: Int = 0) {
        val tag = name.trim().removePrefix("#")
        if (tag.isBlank()) return
        preferences.update { it.copy(tagColors = it.tagColors + (preferences.tagKey(mutable.value.accountId, tag) to color)) }
    }
    fun renameTag(old: String, new: String) = execute {
        require(new.isNotBlank() && '\u001f' !in new) { "标签名称无效" }
        repo.renameTag(baseUrl!!, old, new).getOrThrow()
        val oldKey = preferences.tagKey(mutable.value.accountId, old)
        preferences.update { it.copy(tagColors = it.tagColors - oldKey + (preferences.tagKey(mutable.value.accountId, new) to (it.tagColors[oldKey] ?: 0))) }
        "标签已重命名"
    }
    fun deleteTag(name: String) = execute {
        repo.deleteTag(baseUrl!!, name).getOrThrow()
        preferences.update { it.copy(tagColors = it.tagColors - preferences.tagKey(mutable.value.accountId, name)) }; "标签已删除，笔记保留"
    }
    fun colorTag(name: String, color: Int) = createTag(name, color)
    fun tagColor(name: String): Int = mutable.value.preferences.tagColors[preferences.tagKey(mutable.value.accountId, name)] ?: 0
    fun message(value: String) { mutable.update { it.copy(errorMessage = value) } }
    fun clearError() { mutable.update { it.copy(errorMessage = null) } }
    private fun execute(block: suspend () -> String) {
        if (baseUrl == null || mutable.value.busy) return
        mutable.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { block() }.onSuccess { message(it) }.onFailure { message(describe(it)) }
            mutable.update { it.copy(busy = false) }
        }
    }
    private fun describe(t: Throwable): String = (t as? dev.edgeever.mobile.core.network.ApiException)?.failure?.message ?: t.message ?: "操作失败"
}
