package dev.edgeever.mobile.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.network.BaseUrlNormalizer
import dev.edgeever.mobile.data.auth.AuthRepository
import dev.edgeever.mobile.data.auth.LoginOutcome
import dev.edgeever.mobile.data.auth.SessionState
import java.util.UUID
import javax.inject.Inject

data class AuthUiState(
    val baseUrlInput: String = DEFAULT_BASE_URL,
    val username: String = "",
    val password: String = "",
    val mfaCode: String = "",
    val mfaRecoveryCode: String = "",
    val useRecoveryCode: Boolean = false,
    val phase: Phase = Phase.Idle,
    val session: SessionState? = null,
    val errorMessage: String? = null,
    val challengeToken: String? = null,
    val mfaMethods: List<String> = emptyList(),
    val busy: Boolean = false,
    val healthInfo: String? = null,
    /** 后台校验实例状态中；首页右上角用它显示转圈。 */
    val verifying: Boolean = false,
    /** 最近一次校验失败的原因（离线/服务端不可用），成功时清空。 */
    val verifyError: String? = null,
) {
    enum class Phase { Idle, Checking, NeedLogin, MfaRequired, LoggedIn }

    companion object {
        /** 留空：实例地址由用户填写，避免把某个私有部署写死进开源代码。 */
        const val DEFAULT_BASE_URL = ""
    }
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val repo: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    /** 稳定的设备标识，用于多设备会话管理（API.md §1.1 deviceId 16–160 字符）。 */
    private val deviceId: String by lazy {
        "android-" + UUID.randomUUID().toString().replace("-", "").take(24)
    }

    fun onBaseUrlChange(v: String) = _state.update { it.copy(baseUrlInput = v, errorMessage = null) }
    fun onUsernameChange(v: String) = _state.update { it.copy(username = v, errorMessage = null) }
    fun onPasswordChange(v: String) = _state.update { it.copy(password = v, errorMessage = null) }
    fun onMfaCodeChange(v: String) = _state.update { it.copy(mfaCode = v, errorMessage = null) }
    fun onRecoveryCodeChange(v: String) = _state.update { it.copy(mfaRecoveryCode = v, errorMessage = null) }
    fun onToggleRecoveryCode() = _state.update { it.copy(useRecoveryCode = !it.useRecoveryCode) }

    private fun normalizedBaseUrl(): String? =
        when (val r = BaseUrlNormalizer.normalize(_state.value.baseUrlInput)) {
            is BaseUrlNormalizer.Result.Ok -> r.normalized
            is BaseUrlNormalizer.Result.Invalid -> null
        }

    /** 启动时判定会话状态，不信任本地 token（ARCHITECTURE §4.2）。 */
    fun bootstrap() {
        if (_state.value.baseUrlInput.isBlank()) {
            // 冷启动没有实例地址输入时，先用上次登录保存的凭据恢复实例地址；
            // 只有确实没有任何本地凭据时才停在登录页。
            viewModelScope.launch {
                val remembered = repo.rememberedCredential()
                if (remembered == null) {
                    _state.update { it.copy(phase = AuthUiState.Phase.NeedLogin) }
                    return@launch
                }
                // 有本地凭据就先进主界面，实例校验交给后台，避免启动时卡在检查页。
                _state.update {
                    it.copy(
                        baseUrlInput = remembered.baseUrl,
                        username = remembered.username,
                        session = SessionState.Offline(remembered, "正在校验实例状态"),
                        phase = AuthUiState.Phase.LoggedIn,
                    )
                }
                verifyInBackground(remembered.baseUrl)
            }
            return
        }
        val baseUrl = normalizedBaseUrl() ?: run {
            _state.update { it.copy(errorMessage = "Base URL 不合法", phase = AuthUiState.Phase.NeedLogin) }
            return
        }
        viewModelScope.launch { bootstrapWith(baseUrl) }
    }

    /**
     * 后台校验实例状态。
     *
     * 与 [bootstrapWith] 的区别：不进入 Checking 阶段、不清空当前界面，
     * 结果通过 [AuthUiState.verifying] / [AuthUiState.verifyError] 暴露给首页右上角的状态圈。
     * 只有服务端明确判定登录失效时，才退回登录页。
     */
    fun verifyInBackground(baseUrl: String) {
        if (_state.value.verifying) return
        viewModelScope.launch {
            _state.update { it.copy(verifying = true, verifyError = null) }
            val session = repo.checkSession(baseUrl)
            val failed = session is SessionState.NotAuthenticated || session is SessionState.Expired
            _state.update {
                it.copy(
                    verifying = false,
                    verifyError = if (session is SessionState.Offline) session.reason else null,
                    session = if (failed) session else it.session,
                    phase = if (failed) AuthUiState.Phase.NeedLogin else it.phase,
                )
            }
        }
    }

    private suspend fun bootstrapWith(baseUrl: String) {
        _state.update { it.copy(phase = AuthUiState.Phase.Checking, busy = true, errorMessage = null) }

        val health = repo.health(baseUrl).getOrNull()
        val healthText = health?.let {
            "实例 ${it.name ?: "edgeever"} · authMode=${it.authMode ?: "?"} · build=${it.build?.take(8) ?: "?"}"
        }

        val session = repo.checkSession(baseUrl)
        _state.update {
            it.copy(
                busy = false,
                healthInfo = healthText,
                session = session,
                phase = when (session) {
                    is SessionState.Authenticated -> AuthUiState.Phase.LoggedIn
                    is SessionState.MfaRebindRequired -> AuthUiState.Phase.LoggedIn
                    // 断网或实例暂时不可用时继续进入本机镜像，而不是把用户踢回登录页。
                    is SessionState.Offline -> AuthUiState.Phase.LoggedIn
                    SessionState.OpenInstance -> AuthUiState.Phase.LoggedIn
                    SessionState.NotAuthenticated, SessionState.Expired -> AuthUiState.Phase.NeedLogin
                },
            )
        }
    }

    fun login() {
        val baseUrl = normalizedBaseUrl() ?: run {
            _state.update { it.copy(errorMessage = "Base URL 不合法") }
            return
        }
        val s = _state.value
        if (s.username.isBlank() || s.password.isBlank()) {
            _state.update { it.copy(errorMessage = "请填写账号和密码") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true, errorMessage = null) }
            when (val outcome = repo.login(baseUrl, s.username, s.password, deviceId)) {
                is LoginOutcome.Success -> _state.update {
                    it.copy(
                        busy = false,
                        phase = AuthUiState.Phase.LoggedIn,
                        session = SessionState.Authenticated(outcome.credential),
                        password = "",
                        errorMessage = null,
                    )
                }
                is LoginOutcome.MfaRequired -> _state.update {
                    it.copy(
                        busy = false,
                        phase = AuthUiState.Phase.MfaRequired,
                        challengeToken = outcome.challengeToken,
                        mfaMethods = outcome.methods,
                        password = "",
                        errorMessage = null,
                    )
                }
                is LoginOutcome.Failure -> _state.update {
                    it.copy(busy = false, errorMessage = describe(outcome.failure))
                }
            }
        }
    }

    fun submitMfa() {
        val baseUrl = normalizedBaseUrl() ?: return
        val s = _state.value
        val challenge = s.challengeToken ?: return
        val code = if (s.useRecoveryCode) null else s.mfaCode.trim()
        val recovery = if (s.useRecoveryCode) s.mfaRecoveryCode.trim() else null
        if (code.isNullOrEmpty() && recovery.isNullOrEmpty()) {
            _state.update { it.copy(errorMessage = if (s.useRecoveryCode) "请输入恢复码" else "请输入验证码") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true, errorMessage = null) }
            when (val outcome = repo.loginMfa(baseUrl, challenge, code, recovery, deviceId)) {
                is LoginOutcome.Success -> _state.update {
                    it.copy(
                        busy = false,
                        phase = AuthUiState.Phase.LoggedIn,
                        session = SessionState.Authenticated(outcome.credential),
                        mfaCode = "",
                        mfaRecoveryCode = "",
                        errorMessage = null,
                    )
                }
                is LoginOutcome.MfaRequired -> _state.update {
                    it.copy(busy = false, errorMessage = "服务端仍要求二次验证")
                }
                is LoginOutcome.Failure -> _state.update {
                    it.copy(busy = false, errorMessage = describe(outcome.failure))
                }
            }
        }
    }

    fun logout() {
        val s = _state.value
        val baseUrl = normalizedBaseUrl() ?: return
        val userId = when (val session = s.session) {
            is SessionState.Authenticated -> session.credential.userId
            is SessionState.MfaRebindRequired -> session.credential.userId
            is SessionState.Offline -> session.credential.userId
            else -> return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            repo.logout(baseUrl, userId)
            _state.update {
                it.copy(
                    busy = false,
                    phase = AuthUiState.Phase.NeedLogin,
                    session = null,
                    password = "",
                    errorMessage = null,
                )
            }
        }
    }

    /** 把 API 失败翻译成用户能懂的话，且不泄露服务端细节。 */
    private fun describe(f: ApiFailure): String = when (f.kind) {
        dev.edgeever.mobile.core.network.ApiErrorKind.UNAUTHORIZED -> "账号或密码不正确"
        dev.edgeever.mobile.core.network.ApiErrorKind.MFA_REQUIRED -> "该账号启用了两步验证"
        dev.edgeever.mobile.core.network.ApiErrorKind.AUTH_NOT_CONFIGURED -> "实例尚未配置密码登录"
        dev.edgeever.mobile.core.network.ApiErrorKind.RATE_LIMITED -> "尝试过于频繁，请稍后再试"
        dev.edgeever.mobile.core.network.ApiErrorKind.SERVER_ERROR -> "服务端暂时不可用（${f.httpStatus}）"
        dev.edgeever.mobile.core.network.ApiErrorKind.NOT_FOUND -> "接口不存在，请确认实例地址"
        else -> if (f.httpStatus == 0) "网络连接失败，请检查网络" else "${f.message.ifBlank { f.code }}"
    }
}
