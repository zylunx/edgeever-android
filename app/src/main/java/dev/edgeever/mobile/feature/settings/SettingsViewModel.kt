package dev.edgeever.mobile.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.edgeever.mobile.core.database.DraftDao
import dev.edgeever.mobile.core.database.MemoDao
import dev.edgeever.mobile.core.database.PendingOperationDao
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.data.ai.AiRepository
import dev.edgeever.mobile.data.memo.MemoRepository
import dev.edgeever.mobile.data.preferences.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class SettingsStatus(
    val loggedIn: Boolean = false,
    val syncText: String = "读取中…",
    val cacheText: String = "读取中…",
    val trashText: String = "查看",
    val attachmentText: String = "计算中…",
    val aiConfigured: Boolean = false,
    val message: String? = null,
)

/**
 * 设置页状态。
 *
 * 这里只做只读汇总与本机偏好写入；网络动作都委托给已有 Repository，
 * 不新造未确认的服务端接口。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    val preferences: AppPreferences,
    private val credentialStore: CredentialStore,
    private val repo: MemoRepository,
    private val memoDao: MemoDao,
    private val pendingDao: PendingOperationDao,
    private val draftDao: DraftDao,
    private val aiRepository: AiRepository,
) : ViewModel() {

    private val mutable = MutableStateFlow(SettingsStatus())
    val status: StateFlow<SettingsStatus> = mutable.asStateFlow()
    private var baseUrl: String? = null
    private var account: String? = null

    fun attach(baseUrl: String, userId: String, username: String) {
        if (this.baseUrl == baseUrl && account != null) return
        this.baseUrl = baseUrl
        val key = credentialStore.accountKeyOf(baseUrl, userId)
        account = key
        mutable.update {
            it.copy(
                loggedIn = true,
                aiConfigured = aiRepository.configured(),
            )
        }
        viewModelScope.launch {
            val memos = runCatching { memoDao.countByAccount(key) }.getOrDefault(0)
            val trash = runCatching { memoDao.countDeleted(key) }.getOrDefault(0)
            val pending = runCatching { pendingDao.countPending(key) }.getOrDefault(0)
            val drafts = runCatching { draftDao.count(key) }.getOrDefault(0)
            val attachments = withContext(Dispatchers.IO) { directorySize() }
            mutable.update {
                it.copy(
                    syncText = if (pending > 0) "$pending 项待上传" else "已同步",
                    cacheText = "$memos 篇笔记 · $drafts 条草稿",
                    trashText = if (trash > 0) "$trash 条" else "空",
                    attachmentText = formatSize(attachments),
                    aiConfigured = aiRepository.configured(),
                )
            }
        }
    }

    fun syncNow() {
        val base = baseUrl ?: return
        mutable.update { it.copy(syncText = "同步中…") }
        viewModelScope.launch {
            val result = repo.refreshMemos(base, trash = true)
            mutable.update {
                it.copy(
                    syncText = if (result.isSuccess) "已同步" else "同步失败，本地内容仍可用",
                    message = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun setTheme(value: String) = preferences.update { it.copy(themeMode = value) }
    fun setFontSize(value: Float) = preferences.update { it.copy(fontSize = value) }
    fun setLineHeight(value: Float) = preferences.update { it.copy(lineHeight = value) }
    fun setLayout(value: String) = preferences.update { it.copy(layout = value) }
    fun setSort(value: String) = preferences.update { it.copy(sort = value) }

    fun saveAi(endpoint: String, model: String, key: String?) {
        preferences.update { it.copy(aiEndpoint = endpoint.trim(), aiModel = model.trim()) }
        if (key != null) preferences.setAiKey(key)
        val configured = aiRepository.configured()
        mutable.update {
            it.copy(
                aiConfigured = configured,
                message = if (configured) "AI 配置已保存" else "AI 配置已更新，但尚未完整（需要模型名与 API Key）",
            )
        }
    }

    fun showMessage(text: String) = mutable.update { it.copy(message = text) }
    fun clearMessage() = mutable.update { it.copy(message = null) }

    private fun directorySize(): Long {
        val dir = File(preferences.attachmentRoot())
        if (!dir.exists()) return 0
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes <= 0 -> "0 B"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
    }
}
