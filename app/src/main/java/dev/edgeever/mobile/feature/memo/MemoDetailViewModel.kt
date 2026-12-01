package dev.edgeever.mobile.feature.memo

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.edgeever.mobile.core.database.DraftDao
import dev.edgeever.mobile.core.database.entity.DraftEntity
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.data.ai.AiRepository
import dev.edgeever.mobile.data.memo.MemoRepository
import dev.edgeever.mobile.data.memo.SaveContentResult
import dev.edgeever.mobile.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class MemoDetailUiState(
    val loading: Boolean = true,
    val memo: MemoEntity? = null,
    val editing: Boolean = false,
    val draft: String = "",
    val titleDraft: String = "",
    val saving: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val conflict: ConflictInfo? = null,
    val remoteMarkdownOnConflict: String? = null,
    val hasDraft: Boolean = false,
    val draftRestored: Boolean = false,
    val fileScope: String = "",
    val versions: List<LocalMemoVersion> = emptyList(),
    val aiRunning: Boolean = false,
    val aiResult: String? = null,
    val aiError: String? = null,
)
data class ConflictInfo(val code: String, val message: String)

@HiltViewModel
class MemoDetailViewModel @Inject constructor(
    private val repo: MemoRepository,
    private val credentialStore: CredentialStore,
    private val draftDao: DraftDao,
    val preferences: AppPreferences,
    private val aiRepository: AiRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    val localFiles = MemoLocalFiles(context)
    private val _state = MutableStateFlow(MemoDetailUiState())
    val state: StateFlow<MemoDetailUiState> = _state.asStateFlow()
    private var baseUrl: String? = null
    private var accountId: String? = null
    private var memoId: String? = null
    private var observeJob: Job? = null
    private var detailJob: Job? = null
    private var draftJob: Job? = null
    private var aiJob: Job? = null
    // Frozen on beginEdit/restoration. A newer Room emission must never silently rebase a draft.
    private var editBaseRevision: Long? = null
    private var editBaseHash: String? = null

    fun start(baseUrl: String, userId: String, memoId: String) {
        val account = credentialStore.accountKeyOf(baseUrl, userId)
        if (this.memoId == memoId && accountId == account) return
        observeJob?.cancel(); detailJob?.cancel(); draftJob?.cancel(); aiJob?.cancel()
        this.baseUrl = baseUrl; this.memoId = memoId; accountId = account
        editBaseRevision = null; editBaseHash = null
        val scope = localFiles.scope(account, memoId)
        _state.value = MemoDetailUiState(fileScope = scope)
        viewModelScope.launch {
            val savedDraft = draftDao.get(account, memoId)
            val titleDraft = withContext(Dispatchers.IO) { localFiles.readTitleDraft(scope) }
            val versions = withContext(Dispatchers.IO) { localFiles.history(scope) }
            if (savedDraft != null) {
                editBaseRevision = savedDraft.baseRevision; editBaseHash = savedDraft.baseContentHash
                _state.update { it.copy(draft = savedDraft.markdown, titleDraft = titleDraft ?: it.titleDraft, hasDraft = true, draftRestored = true, editing = true, versions = versions) }
            } else _state.update { it.copy(versions = versions) }
            observeJob = viewModelScope.launch {
                var first = true
                repo.observeMemo(account, memoId).collect { entity ->
                    _state.update { s ->
                        s.copy(memo = entity, loading = false,
                            draft = if (!s.editing) entity?.contentMarkdown.orEmpty() else s.draft,
                            titleDraft = if (!s.editing) titleDraft ?: entity?.title.orEmpty() else if (s.titleDraft.isEmpty() && titleDraft == null && first) entity?.title.orEmpty() else s.titleDraft,
                        )
                    }
                    if (first && savedDraft == null && entity != null && entity.contentMarkdown.isNullOrBlank() &&
                        (entity.id.startsWith("local-") || entity.title.isNullOrBlank() || entity.title == "未命名笔记")) beginEdit()
                    first = false
                }
            }
        }
        detailJob = viewModelScope.launch {
            repo.loadMemoDetail(baseUrl, memoId).onFailure { error ->
                _state.update { it.copy(loading = false, statusMessage = if (it.memo != null) "当前使用本地内容；联网后可继续同步" else null, errorMessage = if (it.memo == null) describe(error) else null) }
            }
        }
    }

    fun beginEdit() {
        if (_state.value.editing) return
        val memo = _state.value.memo ?: return
        editBaseRevision = memo.revision; editBaseHash = memo.contentHash
        _state.update { it.copy(editing = true, draft = memo.contentMarkdown.orEmpty(), titleDraft = memo.title.orEmpty(), statusMessage = null) }
    }

    fun onTitleChange(value: String) {
        if (!_state.value.editing) beginEdit()
        _state.update { it.copy(titleDraft = value, hasDraft = true) }
        scheduleDraft()
    }
    fun onDraftChange(value: String) {
        if (_state.value.draft == value) return
        _state.update { it.copy(draft = value, hasDraft = true) }
        scheduleDraft()
    }
    private fun scheduleDraft() {
        draftJob?.cancel()
        draftJob = viewModelScope.launch { delay(800); persistDraft() }
    }
    private suspend fun persistDraft() {
        val account = accountId ?: return
        val id = memoId ?: return
        val snapshot = _state.value
        if (!snapshot.editing && !snapshot.hasDraft) return
        draftDao.upsert(DraftEntity(accountId = account, memoId = id, markdown = snapshot.draft,
            baseRevision = editBaseRevision ?: snapshot.memo?.revision ?: 0,
            baseContentHash = editBaseHash, updatedAt = System.currentTimeMillis()))
        withContext(Dispatchers.IO) { localFiles.writeTitleDraft(snapshot.fileScope, snapshot.titleDraft) }
        _state.update { it.copy(hasDraft = true) }
    }
    fun persistNow() {
        draftJob?.cancel()
        draftJob = viewModelScope.launch { persistDraft() }
    }
    fun leaveEditor(onDone: () -> Unit) {
        viewModelScope.launch { draftJob?.cancel(); persistDraft(); onDone() }
    }

    fun save() {
        if (_state.value.saving) return
        val base = baseUrl ?: return
        val id = memoId ?: return
        val account = accountId ?: return
        val snapshot = _state.value
        viewModelScope.launch {
            _state.update { it.copy(saving = true, errorMessage = null, statusMessage = null) }
            draftJob?.cancel()
            persistDraft()
            withContext(Dispatchers.IO) {
                snapshot.memo?.let { localFiles.checkpoint(snapshot.fileScope, it.title.orEmpty(), it.contentMarkdown.orEmpty()) }
                localFiles.checkpoint(snapshot.fileScope, snapshot.titleDraft, snapshot.draft)
            }
            when (val result = repo.saveContent(base, id, snapshot.draft, editBaseRevision, editBaseHash)) {
                is SaveContentResult.Success -> finishSave(base, account, id, snapshot, queued = false)
                is SaveContentResult.Queued -> finishSave(base, account, id, snapshot, queued = true)
                is SaveContentResult.Conflict -> {
                    val remote = repo.loadMemoDetail(base, id).getOrNull()
                    _state.update { it.copy(saving = false, conflict = ConflictInfo(result.failure.code, result.failure.message), remoteMarkdownOnConflict = remote?.contentMarkdown) }
                }
                is SaveContentResult.Failure -> _state.update { it.copy(saving = false, errorMessage = describeFailure(result.failure)) }
            }
        }
    }
    private suspend fun finishSave(base: String, account: String, id: String, snapshot: MemoDetailUiState, queued: Boolean) {
        val title = snapshot.titleDraft.trim().ifBlank { "未命名笔记" }
        val titleResult = if (title != snapshot.memo?.title) repo.updateMetadata(base, id, title = title) else Result.success(Unit)
        if (titleResult.isFailure) {
            _state.update { it.copy(saving = false, errorMessage = "正文已保存；标题未保存：${describe(titleResult.exceptionOrNull())}") }
            return
        }
        draftDao.delete(account, id)
        withContext(Dispatchers.IO) { localFiles.writeTitleDraft(snapshot.fileScope, null) }
        val versions = withContext(Dispatchers.IO) { localFiles.history(snapshot.fileScope) }
        editBaseRevision = null; editBaseHash = null
        _state.update { it.copy(saving = false, editing = false, conflict = null, draft = snapshot.draft, titleDraft = title, hasDraft = false,
            draftRestored = false, versions = versions, statusMessage = if (queued) "已保存在本机，等待联网同步" else "已保存") }
    }

    fun restoreVersion(version: LocalMemoVersion) {
        if (!_state.value.editing) beginEdit()
        val current = _state.value
        viewModelScope.launch(Dispatchers.IO) { localFiles.checkpoint(current.fileScope, current.titleDraft, current.draft) }
        onTitleChange(version.title)
        onDraftChange(version.markdown)
        _state.update { it.copy(statusMessage = "已恢复为可编辑草稿；点击完成保存，不会直接覆盖服务端") }
    }
    fun refreshHistory() { viewModelScope.launch { val list = withContext(Dispatchers.IO) { localFiles.history(_state.value.fileScope) }; _state.update { it.copy(versions = list) } } }
    fun keepLocalDraft() = _state.update { it.copy(conflict = null, statusMessage = "本地草稿已保留，请比较后手动合并") }
    fun useRemoteVersion() {
        val remote = _state.value.remoteMarkdownOnConflict ?: return
        viewModelScope.launch {
            val old = _state.value
            withContext(Dispatchers.IO) { localFiles.checkpoint(old.fileScope, old.titleDraft, old.draft) }
            draftDao.delete(accountId!!, memoId!!)
            withContext(Dispatchers.IO) { localFiles.writeTitleDraft(old.fileScope, null) }
            editBaseRevision = null; editBaseHash = null
            _state.update { it.copy(draft = remote, titleDraft = it.memo?.title.orEmpty(), conflict = null, editing = false, hasDraft = false, draftRestored = false) }
        }
    }
    fun cancelEdit() = persistNow()
    fun discardDraft() {
        viewModelScope.launch {
            draftJob?.cancel(); draftDao.delete(accountId ?: return@launch, memoId ?: return@launch)
            withContext(Dispatchers.IO) { localFiles.writeTitleDraft(_state.value.fileScope, null) }
            editBaseRevision = null; editBaseHash = null
            _state.update { it.copy(editing = false, draft = it.memo?.contentMarkdown.orEmpty(), titleDraft = it.memo?.title.orEmpty(), hasDraft = false, draftRestored = false, conflict = null) }
        }
    }
    fun togglePin() {
        val memo = _state.value.memo ?: return
        viewModelScope.launch { repo.updateMetadata(baseUrl ?: return@launch, memo.id, isPinned = !memo.isPinned).onFailure { showMessage(describe(it)) } }
    }
    fun rename(title: String) = onTitleChange(title)
    fun trash(onDone: () -> Unit) {
        viewModelScope.launch { repo.trashMemo(baseUrl ?: return@launch, memoId ?: return@launch).onSuccess { onDone() }.onFailure { showMessage(describe(it)) } }
    }
    fun aiConfigured(): Boolean = aiRepository.configured()
    fun generateAi(prompt: String, selectedText: String) {
        if (_state.value.aiRunning) return
        val context = selectedText.ifBlank { _state.value.draft }
        aiJob = viewModelScope.launch {
            _state.update { it.copy(aiRunning = true, aiResult = null, aiError = null) }
            aiRepository.generate(prompt, context).fold(
                onSuccess = { response -> _state.update { it.copy(aiRunning = false, aiResult = response) } },
                onFailure = { error -> _state.update { it.copy(aiRunning = false, aiError = error.message ?: "AI 请求失败") } },
            )
        }
    }
    fun clearAi() { aiJob?.cancel(); _state.update { it.copy(aiRunning = false, aiResult = null, aiError = null) } }
    fun showMessage(message: String) = _state.update { it.copy(errorMessage = message) }
    fun clearError() = _state.update { it.copy(errorMessage = null) }
    private fun describe(error: Throwable?): String = (error as? dev.edgeever.mobile.core.network.ApiException)?.failure?.let(::describeFailure) ?: error?.message ?: "操作失败，本地草稿已保留"
    private fun describeFailure(failure: ApiFailure): String = when (failure.kind) {
        dev.edgeever.mobile.core.network.ApiErrorKind.UNAUTHORIZED -> "登录已失效，草稿已保留，请重新登录"
        dev.edgeever.mobile.core.network.ApiErrorKind.EDIT_SESSION_REQUIRED -> "服务端要求编辑会话，草稿已保留"
        dev.edgeever.mobile.core.network.ApiErrorKind.NOT_FOUND -> "笔记已被删除，草稿已保留"
        else -> if (failure.httpStatus == 0) "网络连接失败，草稿已保留" else failure.message.ifBlank { failure.code }
    }
}
