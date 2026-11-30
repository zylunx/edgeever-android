package dev.edgeever.mobile.feature.memo

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField

/**
 * 笔记详情 / 编辑页（M2）。
 *
 * 布局要点（真机实测调整）：
 *  - 标题用 SmallTopAppBar：长标题在 TopAppBar 里会撑成三行，挤占正文；
 *  - 操作按钮固定在 bottomBar：正文再长也不会把按钮挤出屏幕。
 *
 * M2 用原生 TextField 编辑 Markdown；Milkdown WebView 编辑器在 M3 接入
 * （EDITOR.md 要求的 5 项验证已完成，见 docs/API_VERIFIED.md）。
 */
@Composable
fun MemoDetailScreen(
    baseUrl: String,
    userId: String,
    memoId: String,
    onBack: () -> Unit,
    viewModel: MemoDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(baseUrl, userId, memoId) {
        viewModel.start(baseUrl, userId, memoId)
    }

    val memo = state.memo
    val title = memo?.title?.takeIf { it.isNotBlank() } ?: "笔记"

    // 全屏铺主题背景，让内容（含手势导航区）与页面同色；
    // 依据小米官方《全面屏手势提示线适配说明》：提示线背景色应与页面背景一致。
    Box(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background),
    ) {
        Scaffold(
        // 关键：Scaffold 默认 containerColor = colorScheme.surface（浅色下是纯白），
        // 会盖住外层 Box 绘制的 background，导致详情页比列表页"更白"。
        // 统一成 background，保证任何页面铺到屏幕最底边的都是同一个页面背景色。
        containerColor = MiuixTheme.colorScheme.background,
        topBar = {
            SmallTopAppBar(
                title = title,
                navigationIcon = {
                    Button(onClick = onBack) { Text("返回") }
                },
            )
        },
        bottomBar = {
            if (memo != null && !state.editing) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        // 底部按钮要避开手势区：Scaffold 有 bottomBar 时不再自动加底部 inset，
                        // 必须自己补 navigationBarsPadding，否则按钮会被小白条压住。
                        .navigationBarsPadding()
                        .padding(EdgeEverSpacing.m.dp),
                    horizontalArrangement = Arrangement.spacedBy(EdgeEverSpacing.s.dp),
                ) {
                    Button(onClick = viewModel::beginEdit, modifier = Modifier.weight(1f)) {
                        Text("编辑")
                    }
                    Button(onClick = viewModel::togglePin, modifier = Modifier.weight(1f)) {
                        Text(if (memo.isPinned) "取消置顶" else "置顶")
                    }
                    Button(
                        onClick = { viewModel.trash(onBack) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("删除")
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(EdgeEverSpacing.m.dp),
            verticalArrangement = Arrangement.spacedBy(EdgeEverSpacing.m.dp),
        ) {
            state.errorMessage?.let { msg ->
                Card {
                    Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                        Text("⚠ $msg")
                        Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                        Button(onClick = viewModel::clearError) { Text("知道了") }
                    }
                }
            }

            state.conflict?.let { conflict ->
                Card {
                    Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                        Text("内容冲突", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                        Text("服务端拒绝了这次保存（${conflict.code}）。")
                        Text("本地草稿已保留，不会被覆盖。")
                        Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(EdgeEverSpacing.s.dp)) {
                            Button(onClick = viewModel::keepLocalDraft) { Text("保留本地") }
                            Button(onClick = viewModel::useRemoteVersion) { Text("采用远端") }
                        }
                        state.remoteMarkdownOnConflict?.let { remote ->
                            Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                            Text("远端版本预览：", fontWeight = FontWeight.SemiBold)
                            Text(remote.take(500))
                        }
                    }
                }
            }

            when {
                state.loading && memo == null -> Text("加载中…")
                memo == null -> Text("笔记不存在")
                state.editing -> {
                    // Milkdown（Crepe）所见即所得编辑器，替换原来的纯文本 TextField。
                    // 正文仍然是 Markdown：编辑器输出的 markdown 直接进 draft，
                    // 保存路径不变（只写 contentMarkdown，绝不双写 JSON）。
                    Column(Modifier.fillMaxWidth()) {
                        MarkdownEditor(
                            markdown = state.draft,
                            onMarkdownChange = viewModel::onDraftChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 420.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainerHighest),
                        )
                        Spacer(Modifier.height(EdgeEverSpacing.m.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(EdgeEverSpacing.s.dp)) {
                            Button(onClick = viewModel::save, enabled = !state.saving) {
                                Text(if (state.saving) "保存中…" else "保存")
                            }
                            Button(onClick = viewModel::cancelEdit) { Text("取消") }
                        }
                    }
                }
                else -> {
                    Card {
                        Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = memo.title?.takeIf { it.isNotBlank() } ?: "无标题笔记",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("r${memo.revision}")
                            }
                            Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                            Text(memo.contentMarkdown?.takeIf { it.isNotBlank() } ?: "（空笔记）")
                        }
                    }
                }
            }
        }
    }
    }
}
