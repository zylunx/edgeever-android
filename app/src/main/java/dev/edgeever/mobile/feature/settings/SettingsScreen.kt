package dev.edgeever.mobile.feature.settings

import dev.edgeever.mobile.core.designsystem.noteRoundedIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.core.designsystem.NoteChoiceDialog
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.core.designsystem.NoteConfirmDialog
import dev.edgeever.mobile.core.designsystem.NoteInputDialog
import dev.edgeever.mobile.core.designsystem.NoteMessage
import dev.edgeever.mobile.feature.shell.ShellBackAction
import dev.edgeever.mobile.feature.shell.TagsScreen
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class SettingsPage { Main, Tags, Ai, Appearance, Backup }

/**
 * 我的 / 设置页（提示词 §3.7）：小米笔记式分组列表。
 *
 * 分组之间留白，条目本身不包成大卡片；右侧是说明文字或箭头。
 * 组一账号与同步、组二外观与排版、组三笔记管理、组四高级与关于。
 */
@Composable
fun SettingsScreen(
    baseUrl: String,
    userId: String,
    username: String,
    onLogout: () -> Unit,
    bottomContentPadding: Dp = 0.dp,
    onBack: () -> Unit = {},
    onOpenTag: (String) -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val preferences by viewModel.preferences.state.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(SettingsPage.Main) }
    var editingAi by remember { mutableStateOf(false) }
    var aiEndpoint by remember { mutableStateOf(preferences.aiEndpoint) }
    var aiModel by remember { mutableStateOf(preferences.aiModel) }
    var aiKey by remember { mutableStateOf("") }
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffectOnce(baseUrl, userId) { viewModel.attach(baseUrl, userId, username) }

    when (page) {
        SettingsPage.Tags -> {
            TagsScreen(
                baseUrl = baseUrl,
                userId = userId,
                onBack = { page = SettingsPage.Main },
                onOpenTag = { tag -> page = SettingsPage.Main; onOpenTag(tag) },
            )
            return
        }
        else -> Unit
    }

    Column(
        Modifier.fillMaxSize().background(NoteColors.pageBackground()).statusBarsPadding(),
    ) {
        SmallTopAppBar(
            color = NoteColors.pageBackground(),
            defaultWindowInsetsPadding = false,
            title = "我的",
            navigationIcon = { ShellBackAction(onClick = onBack) },
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(bottom = bottomContentPadding + 24.dp),
        ) {
            NoteMessage(status.message, viewModel::clearMessage)

            // 组一 · 账号与同步
            SettingsGroup("账号与同步") {
                SettingsRow("实例地址", baseUrl, onClick = { viewModel.showMessage("实例地址在登录时填写；切换实例请退出登录后重新连接。") })
                SettingsRow("登录状态", if (status.loggedIn) "已登录 · $username" else "未登录", onClick = { if (status.loggedIn) confirmLogout = true })
                SettingsRow("云同步状态", status.syncText, onClick = { viewModel.syncNow() })
                SettingsRow("本地离线缓存", status.cacheText, onClick = { viewModel.showMessage("正文与摘要整库落地到本机数据库；断网时可读，写入先进本机待同步队列。") })
                SettingsRow("附件存储用量", status.attachmentText, onClick = { viewModel.showMessage("仅统计本机附件。服务端附件上传协议尚未确认，当前不会自动上传。") })
            }

            // 组二 · 外观与排版
            SettingsGroup("外观与排版") {
                SettingsRow(
                    "主题配色",
                    when (preferences.themeMode) { "light" -> "浅色"; "dark" -> "深色"; else -> "跟随系统" },
                    onClick = { editingAi = false; page = SettingsPage.Appearance },
                )
                SettingsRow("字号", "${preferences.fontSize.toInt()} sp", onClick = { page = SettingsPage.Appearance })
                SettingsRow("行距", String.format("%.2f", preferences.lineHeight), onClick = { page = SettingsPage.Appearance })
                SettingsRow(
                    "列表布局",
                    if (preferences.layout == "list") "单列列表" else "双列卡片",
                    onClick = { viewModel.setLayout(if (preferences.layout == "list") "grid" else "list") },
                )
                SettingsRow(
                    "排序方式",
                    when (preferences.sort) { "created" -> "创建时间"; "title" -> "标题"; else -> "更新时间" },
                    onClick = {
                        viewModel.setSort(
                            when (preferences.sort) {
                                "updated" -> "created"
                                "created" -> "title"
                                else -> "updated"
                            },
                        )
                    },
                )
            }

            // 组三 · 笔记管理
            SettingsGroup("笔记管理") {
                SettingsRow("标签管理", "颜色、重命名与删除", onClick = { page = SettingsPage.Tags })
                SettingsRow("回收站", status.trashText, onClick = { onOpenTag("") })
                SettingsRow("版本历史", "本机快照，最多 40 个", onClick = { viewModel.showMessage("版本历史在笔记编辑页的更多菜单里查看与恢复；这里是本机快照，不是服务端历史。") })
                SettingsRow("模板", "在编辑页插入", onClick = { viewModel.showMessage("打开笔记 → 底部工具或更多菜单 → 模板，可将模板插入光标处。") })
                SettingsRow("分享与导出", "Markdown / HTML / PDF", onClick = { viewModel.showMessage("导出在笔记编辑页右上角分享按钮内；公开链接需要尚未确认的服务端分享协议。") })
                SettingsRow("备份 / 迁移", "整库导出尚未接入", onClick = { page = SettingsPage.Backup })
            }

            // 组四 · 高级与关于
            SettingsGroup("高级与关于") {
                SettingsRow("AI 助手（BYOK）", if (status.aiConfigured) "已配置 ${preferences.aiModel}" else "未配置", onClick = { page = SettingsPage.Ai })
                SettingsRow("API Token", "服务端接口令牌管理", onClick = { viewModel.showMessage("服务端已确认的 Token 接口只有会话管理；创建 API Token 需要服务端管理端，移动端暂未接入。") })
                SettingsRow("MCP Token", "供 AI 客户端连接", onClick = { viewModel.showMessage("MCP Token 在服务端管理端创建；移动端只读展示尚未接入。") })
                SettingsRow("服务端鉴权", "authMode 与 2FA", onClick = { viewModel.showMessage("实例鉴权模式与 2FA 由服务端配置；本客户端已支持登录时的 TOTP 二次验证。") })
                SettingsRow("成员账号管理", "归服务端管理端", onClick = { viewModel.showMessage("成员账号、权限与公开表单管理属于服务端 Web 管理端，移动端不做。") })
                SettingsRow("关于", "EdgeEver for Android 0.2.0", onClick = { viewModel.showMessage("非官方第三方客户端；复用你自己的 EdgeEver 实例 REST API，不上传任何账号数据。") })
            }

            Box(Modifier.fillMaxWidth().padding(horizontal = EdgeEverSpacing.page.dp, vertical = EdgeEverSpacing.m.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NoteColors.card())
                        .clickable { confirmLogout = true }.heightIn(min = 52.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("退出登录", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.error)
                }
            }
        }
    }

    if (page == SettingsPage.Appearance) {
        OverlayBottomSheet(show = true, title = "外观与排版", onDismissRequest = { page = SettingsPage.Main }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("主题配色", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (value, label) ->
                        ChoicePill(label, preferences.themeMode == value) { viewModel.setTheme(value) }
                    }
                }
                Text("正文字号 ${preferences.fontSize.toInt()} sp", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Slider(
                    value = preferences.fontSize,
                    onValueChange = { viewModel.setFontSize(it) },
                    valueRange = 14f..24f,
                    steps = 9,
                )
                Text("行距 ${String.format("%.2f", preferences.lineHeight)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Slider(
                    value = preferences.lineHeight,
                    onValueChange = { viewModel.setLineHeight(it) },
                    valueRange = 1.2f..2.2f,
                    steps = 9,
                )
                Text("列表布局", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoicePill("双列卡片", preferences.layout != "list") { viewModel.setLayout("grid") }
                    ChoicePill("单列列表", preferences.layout == "list") { viewModel.setLayout("list") }
                }
            }
        }
    }

    if (page == SettingsPage.Ai) {
        OverlayBottomSheet(show = true, title = "AI 助手（BYOK）", onDismissRequest = { page = SettingsPage.Main }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("使用你自己的 OpenAI 兼容接口，Key 用 Android Keystore 加密后只存本机，不经过本应用服务器。", fontSize = 13.sp)
                AiField("接口地址", aiEndpoint) { aiEndpoint = it }
                AiField("模型名称", aiModel) { aiModel = it }
                AiField(if (status.aiConfigured) "API Key（已保存，留空则不修改）" else "API Key", aiKey) { aiKey = it }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("保存") {
                        viewModel.saveAi(aiEndpoint, aiModel, aiKey.ifBlank { null })
                        aiKey = ""
                        editingAi = false
                    }
                    PillButton("清除配置") { viewModel.saveAi("", "", ""); aiEndpoint = ""; aiModel = ""; aiKey = "" }
                }
                Text("仅 https（本机 localhost 可用 http）。请求超时 90 秒，响应限 2 MB。", fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }

    if (page == SettingsPage.Backup) {
        OverlayBottomSheet(show = true, title = "备份与迁移", onDismissRequest = { page = SettingsPage.Main }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("当前可用的迁移方式：", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("· 整库数据由服务端持有，换机重新登录会自动全量同步。", fontSize = 13.sp)
                Text("· 单篇笔记可在编辑页导出 Markdown / 离线 HTML / PDF。", fontSize = 13.sp)
                Text("· 本机草稿与附件只在当前设备，卸载会清除。", fontSize = 13.sp)
                Text("整库打包导出与导入尚未实现，需要先确认服务端批量导出协议。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }

    if (confirmLogout) {
        NoteConfirmDialog(
            title = "退出登录？",
            summary = "会撤销服务端会话。本机缓存的笔记与草稿保留，下次登录继续可用。",
            action = "退出登录",
            onDismiss = { confirmLogout = false },
            onConfirm = { confirmLogout = false; onLogout() },
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = EdgeEverSpacing.m.dp)) {
        Text(
            title,
            Modifier.padding(start = EdgeEverSpacing.page.dp + 4.dp, bottom = 6.dp),
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = EdgeEverSpacing.page.dp)
                .clip(RoundedCornerShape(18.dp)).background(NoteColors.card()),
            content = content,
        )
    }
}

@Composable
private fun SettingsRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 18.dp),
                onClick = onClick,
            )
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp)
        Text(
            value,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        Text("›", fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun ChoicePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) NoteColors.chipSelected() else NoteColors.chipUnselected())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 50.dp),
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(NoteColors.chipSelected())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 50.dp),
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AiField(label: String, value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (value.isEmpty()) Text("", fontSize = 15.sp)
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 15.sp,
                    color = MiuixTheme.colorScheme.onBackground,
                ),
            )
        }
    }
}

@Composable
private fun LaunchedEffectOnce(key1: Any, key2: Any, block: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(key1, key2) { block() }
}
