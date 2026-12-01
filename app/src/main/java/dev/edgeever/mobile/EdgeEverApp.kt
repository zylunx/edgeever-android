package dev.edgeever.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.edgeever.mobile.feature.auth.AuthScreen
import dev.edgeever.mobile.feature.auth.SessionGate
import dev.edgeever.mobile.feature.shell.MainShell

/**
 * 应用根（单 Activity）。
 *
 * 未登录 → AuthScreen；已登录 → MainShell（底部导航 + 各标签页）。
 */
@Composable
fun EdgeEverApp() {
    var gate by remember { mutableStateOf<SessionGate?>(null) }

    val session = gate
    if (session == null) {
        AuthScreen(onLoggedIn = { gate = it })
        return
    }

    MainShell(
        baseUrl = session.baseUrl,
        userId = session.userId,
        username = session.username,
        onLogout = { gate = null },
        verifying = session.verifying,
        verifyError = session.verifyError,
        onRecheck = session.onRecheck,
    )
}
