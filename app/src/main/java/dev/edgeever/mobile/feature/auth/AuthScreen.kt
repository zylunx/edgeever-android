package dev.edgeever.mobile.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.data.auth.SessionState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar

/**
 * 登录页（M1）。
 *
 * 四种状态对应 ROADMAP M1 验收项：免登录 / 未登录 / 已登录 / MFA。
 */
/** 登录成功后交给上层的最小会话信息。 */
data class SessionGate(
    val baseUrl: String,
    val userId: String,
    val username: String,
    /** 进入主界面时是否仍在后台校验实例状态。 */
    val verifying: Boolean = false,
    /** 最近一次校验失败原因；为空表示没有问题。 */
    val verifyError: String? = null,
    /** 右上角状态圈点击时重新校验实例。 */
    val onRecheck: () -> Unit = {},
)

@Composable
fun AuthScreen(
    onLoggedIn: (SessionGate) -> Unit,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (state.phase == AuthUiState.Phase.Idle) viewModel.bootstrap()
    }

    // 已登录（含免登录实例）后把会话交给上层，由上层决定进入笔记页
    LaunchedEffect(state.phase, state.session) {
        if (state.phase != AuthUiState.Phase.LoggedIn) return@LaunchedEffect
        when (val s = state.session) {
            is SessionState.Authenticated -> onLoggedIn(
                SessionGate(s.credential.baseUrl, s.credential.userId, s.credential.username, state.verifying, state.verifyError, { viewModel.verifyInBackground(s.credential.baseUrl) })
            )
            is SessionState.MfaRebindRequired -> onLoggedIn(
                SessionGate(s.credential.baseUrl, s.credential.userId, s.credential.username, state.verifying, state.verifyError, { viewModel.verifyInBackground(s.credential.baseUrl) })
            )
            is SessionState.Offline -> onLoggedIn(
                SessionGate(s.credential.baseUrl, s.credential.userId, s.credential.username, state.verifying, state.verifyError, { viewModel.verifyInBackground(s.credential.baseUrl) })
            )
            SessionState.OpenInstance -> {
                val normalized = when (
                    val r = dev.edgeever.mobile.core.network.BaseUrlNormalizer.normalize(state.baseUrlInput)
                ) {
                    is dev.edgeever.mobile.core.network.BaseUrlNormalizer.Result.Ok -> r.normalized
                    else -> null
                }
                if (normalized != null) {
                    onLoggedIn(SessionGate(normalized, "anonymous", "anonymous"))
                }
            }
            else -> Unit
        }
    }

    // 全屏铺主题背景，让登录页也覆盖手势导航区（官方原则：提示线背景色=页面背景色）
    Box(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background),
    ) {
    Scaffold(
        // 同详情页：默认 surface 会盖掉页面背景，显式统一成 background
        containerColor = MiuixTheme.colorScheme.background,
        topBar = { TopAppBar(title = "EdgeEver") },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(EdgeEverSpacing.m.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(EdgeEverSpacing.m.dp),
        ) {
            state.healthInfo?.let {
                Text(it, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }

            when (state.phase) {
                // 不再显示独立的"检查实例状态"页：有本地凭据时直接进主界面，
                // 校验进度交给首页右上角状态圈；这里只在没有凭据时展示登录表单。
                AuthUiState.Phase.MfaRequired -> MfaSection(state, viewModel)
                AuthUiState.Phase.LoggedIn -> LoggedInSection(state, viewModel)
                else -> LoginSection(state, viewModel)
            }

            state.errorMessage?.let { msg ->
                Card {
                    Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                        Text("⚠ $msg")
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun LoginSection(state: AuthUiState, vm: AuthViewModel) {
    Card {
        Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
            Text("连接到 EdgeEver 实例")
            Spacer(Modifier.height(EdgeEverSpacing.m.dp))

            TextField(
                value = state.baseUrlInput,
                onValueChange = vm::onBaseUrlChange,
                label = "实例地址（如 https://notes.example.com）",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Spacer(Modifier.height(EdgeEverSpacing.m.dp))

            TextField(
                value = state.username,
                onValueChange = vm::onUsernameChange,
                label = "账号",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(Modifier.height(EdgeEverSpacing.m.dp))

            TextField(
                value = state.password,
                onValueChange = vm::onPasswordChange,
                label = "密码",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Spacer(Modifier.height(EdgeEverSpacing.l.dp))

            Button(
                onClick = vm::login,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
            ) {
                Text(if (state.busy) "登录中…" else "登录")
            }
        }
    }
}

@Composable
private fun MfaSection(state: AuthUiState, vm: AuthViewModel) {
    Card {
        Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
            Text("两步验证")
            Spacer(Modifier.height(EdgeEverSpacing.s.dp))
            Text("该账号启用了 TOTP，请输入验证器中的 6 位验证码。")

            Spacer(Modifier.height(EdgeEverSpacing.m.dp))
            if (state.useRecoveryCode) {
                TextField(
                    value = state.mfaRecoveryCode,
                    onValueChange = vm::onRecoveryCodeChange,
                    label = "恢复码",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            } else {
                TextField(
                    value = state.mfaCode,
                    onValueChange = vm::onMfaCodeChange,
                    label = "验证码",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
            }

            Spacer(Modifier.height(EdgeEverSpacing.l.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(EdgeEverSpacing.s.dp)) {
                Button(onClick = vm::submitMfa, enabled = !state.busy) {
                    Text(if (state.busy) "验证中…" else "验证")
                }
                TextButton(
                    text = if (state.useRecoveryCode) "改用验证码" else "改用恢复码",
                    onClick = vm::onToggleRecoveryCode,
                )
            }
        }
    }
}

@Composable
private fun LoggedInSection(state: AuthUiState, vm: AuthViewModel) {
    val session = state.session
    Card {
        Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
            when (session) {
                is SessionState.Authenticated -> {
                    Text("已登录")
                    Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                    Text("账号：${session.credential.username}")
                    session.credential.displayName?.let { Text("昵称：$it") }
                    Text("角色：${session.credential.role}")
                    Text("实例：${session.credential.baseUrl}")
                }
                is SessionState.MfaRebindRequired -> {
                    Text("已登录，但需要重新绑定 TOTP")
                    Text("账号：${session.credential.username}")
                }
                SessionState.OpenInstance -> {
                    Text("该实例未启用认证，可直接使用")
                }
                else -> Text("已登录")
            }
            Spacer(Modifier.height(EdgeEverSpacing.l.dp))
            Button(onClick = vm::logout, enabled = !state.busy) {
                Text("退出登录")
            }
        }
    }
}
