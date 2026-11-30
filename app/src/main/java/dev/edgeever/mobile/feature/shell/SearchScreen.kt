package dev.edgeever.mobile.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.feature.notes.NotesViewModel
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.SmallTopAppBar

/**
 * 搜索页（M3 3.1）。
 *
 * 复用 NotesViewModel：搜索即 `GET /api/v1/memos?q=`（API.md §2.1，FTS5 全文索引）。
 * REST 没有日期过滤（只有 MCP 有），所以这里只做关键词搜索。
 */
@Composable
fun SearchScreen(
    baseUrl: String,
    userId: String,
    onOpenMemo: (String) -> Unit,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onBack: () -> Unit = {},
    viewModel: NotesViewModel = hiltViewModel(key = "search:$baseUrl:$userId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(baseUrl, userId) {
        viewModel.start(baseUrl, userId, searchOnly = true)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(NoteColors.pageBackground())
            .statusBarsPadding(),
    ) {
        SmallTopAppBar(
            color = NoteColors.pageBackground(),
            defaultWindowInsetsPadding = false,
            title = "搜索",
            navigationIcon = { ShellBackAction(onClick = onBack) },
        )
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(EdgeEverSpacing.m.dp),
                horizontalArrangement = Arrangement.spacedBy(EdgeEverSpacing.s.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchChange,
                    label = "搜索标题、正文、标签",
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                Button(onClick = viewModel::search, enabled = state.searchQuery.isNotBlank()) { Text("搜索") }
            }

            state.errorMessage?.let { msg ->
                Card(Modifier.padding(horizontal = EdgeEverSpacing.m.dp), colors = CardDefaults.defaultColors(color = NoteColors.card())) {
                    Row(
                        Modifier.padding(EdgeEverSpacing.m.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("⚠ $msg", modifier = Modifier.weight(1f))
                        Button(onClick = viewModel::clearError) { Text("知道了") }
                    }
                }
            }

            when {
                state.loading -> Text("加载中…", Modifier.padding(EdgeEverSpacing.m.dp))
                state.memos.isEmpty() -> Text(
                    if (state.errorMessage != null) "搜索未完成" else if (state.searchSubmitted) "没有找到匹配的笔记" else "输入关键词开始搜索",
                    Modifier.padding(EdgeEverSpacing.m.dp),
                )
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        bottom = bottomContentPadding,
                    ),
                ) {
                    items(state.memos, key = { it.id }) { memo ->
                        SearchResultRow(memo) { onOpenMemo(memo.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(memo: MemoEntity, onClick: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = EdgeEverSpacing.m.dp, vertical = EdgeEverSpacing.xs.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.defaultColors(color = NoteColors.card()),
    ) {
        Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
            Text(
                text = memo.title?.takeIf { it.isNotBlank() } ?: "无标题笔记",
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (memo.excerpt.isNotBlank()) {
                Spacer(Modifier.height(EdgeEverSpacing.xs.dp))
                Text(memo.excerpt, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (memo.tagsCsv.isNotBlank()) {
                Spacer(Modifier.height(EdgeEverSpacing.xs.dp))
                Text(
                    memo.tagsCsv.replace("\u001F", " · "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
