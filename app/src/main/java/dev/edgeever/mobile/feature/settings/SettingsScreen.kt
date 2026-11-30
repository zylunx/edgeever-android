package dev.edgeever.mobile.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.feature.shell.ShellBackAction
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.SmallTopAppBar

/**
 * 设置页（M3 3.1 骨架）。
 *
 * M3 只展示实例与账号信息 + 退出登录。
 * M6 会在这里加：API Token 管理、会话管理、导出/备份、AI 配置。
 */
@Composable
fun SettingsScreen(
    baseUrl: String,
    username: String,
    onLogout: () -> Unit,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onBack: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(NoteColors.pageBackground())
            .statusBarsPadding(),
    ) {
        SmallTopAppBar(
            color = NoteColors.pageBackground(),
            defaultWindowInsetsPadding = false,
            title = "设置",
            navigationIcon = { ShellBackAction(onClick = onBack) },
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(EdgeEverSpacing.m.dp)
                .padding(bottom = bottomContentPadding),
            verticalArrangement = Arrangement.spacedBy(EdgeEverSpacing.m.dp),
        ) {
            Card(colors = CardDefaults.defaultColors(color = NoteColors.card())) {
                Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                    Text("账号", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                    Text("用户名：$username")
                    Text("实例：$baseUrl")
                }
            }

            Card(colors = CardDefaults.defaultColors(color = NoteColors.card())) {
                Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                    Text("关于", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                    Text("EdgeEver 安卓客户端")
                    Text("版本 0.1.0（M3 开发中）")
                    Text("包名 dev.edgeever.mobile")
                }
            }

            Card(colors = CardDefaults.defaultColors(color = NoteColors.card())) {
                Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                    Text("数据", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                    Text("本地镜像：已启用")
                    Text("凭据：Android Keystore + AES-GCM 加密")
                }
            }

            Spacer(Modifier.height(EdgeEverSpacing.s.dp))
            Button(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Text("退出登录")
            }
        }
    }
}
