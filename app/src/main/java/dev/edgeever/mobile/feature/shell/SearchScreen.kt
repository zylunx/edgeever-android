package dev.edgeever.mobile.feature.shell

import dev.edgeever.mobile.core.designsystem.noteRoundedIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.core.designsystem.NoteIcon
import dev.edgeever.mobile.core.designsystem.NoteIcons
import dev.edgeever.mobile.core.designsystem.NoteState
import dev.edgeever.mobile.data.preferences.SavedFilter
import dev.edgeever.mobile.feature.notes.NotesViewModel
import dev.edgeever.mobile.feature.notes.shortTime
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 搜索页（提示词 §3.5）。
 *
 * 全文检索走本机镜像（已同步正文），因此断网也能搜；
 * 过滤条件支持笔记本、标签与历史筛选条件，空结果给出引导操作。
 */
@Composable
fun SearchScreen(
    baseUrl: String,
    userId: String,
    onOpenMemo: (String) -> Unit,
    bottomContentPadding: Dp = 0.dp,
    onBack: () -> Unit = {},
    onOpenTags: () -> Unit = {},
    viewModel: NotesViewModel = hiltViewModel(key = "search:$baseUrl:$userId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showHistory by remember { mutableStateOf(false) }

    LaunchedEffect(baseUrl, userId) {
        viewModel.start(baseUrl, userId, searchOnly = true)
    }

    val results = state.memos
    Column(
        Modifier.fillMaxSize().background(NoteColors.pageBackground()).statusBarsPadding(),
    ) {
        SmallTopAppBar(
            color = NoteColors.pageBackground(),
            defaultWindowInsetsPadding = false,
            title = "搜索",
            navigationIcon = { ShellBackAction(onClick = onBack) },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = EdgeEverSpacing.page.dp, vertical = EdgeEverSpacing.s.dp)
                .clip(CircleShape).background(NoteColors.field()).heightIn(min = 48.dp)
                .padding(horizontal = EdgeEverSpacing.m.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
            NoteIcon(NoteIcons.Search, null, Modifier.size(19.dp), tint = tint, size = 19.dp)
            Box(Modifier.weight(1f)) {
                if (state.searchQuery.isEmpty()) {
                    Text("搜索标题、正文、标签", fontSize = 15.sp, color = tint)
                }
                BasicTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = MiuixTheme.colorScheme.onBackground),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.search() }),
                )
            }
            if (state.searchQuery.isNotEmpty()) {
                Text("清除", Modifier.clickable { viewModel.onSearchChange("") }, fontSize = 13.sp, color = tint)
            }
        }

        // 过滤条件：笔记本、标签、历史条件
        LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = EdgeEverSpacing.page.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                FilterChip(
                    label = if (state.selectedNotebookId == null) "全部笔记本" else {
                        state.notebooks.firstOrNull { it.id == state.selectedNotebookId }?.name ?: "笔记本"
                    },
                    selected = state.selectedNotebookId != null,
                    onClick = {
                        val next = state.notebooks.filter { it.id != state.selectedNotebookId }.firstOrNull()
                        viewModel.selectNotebook(next?.id)
                    },
                )
            }
            item {
                FilterChip(
                    label = state.selectedTag?.let { "#$it" } ?: "标签",
                    selected = state.selectedTag != null,
                    onClick = {
                        if (state.tags.isEmpty()) onOpenTags()
                        else {
                            val index = state.tags.indexOfFirst { it.name == state.selectedTag }
                            val next = state.tags.getOrNull(index + 1)
                            if (next == null) viewModel.clearTag() else viewModel.selectTag(next.name)
                        }
                    },
                )
            }
            item {
                FilterChip("历史条件", showHistory, onClick = { showHistory = !showHistory })
            }
        }

        if (showHistory) {
            val history = state.filterHistory
            Column(Modifier.fillMaxWidth().padding(horizontal = EdgeEverSpacing.page.dp, vertical = 6.dp)) {
                if (history.isEmpty()) {
                    Text("还没有历史筛选条件；搜索一次后会自动记住。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                history.take(8).forEach { filter: SavedFilter ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            viewModel.useFilter(filter)
                            showHistory = false
                        }.padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(filter.label, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("套用", fontSize = 12.sp, color = NoteColors.createIcon())
                    }
                }
            }
        }

        state.errorMessage?.let { message ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = EdgeEverSpacing.page.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(message, Modifier.weight(1f), fontSize = 12.sp, color = MiuixTheme.colorScheme.error)
                Text("知道了", Modifier.clickable { viewModel.clearError() }, fontSize = 12.sp)
            }
        }

        when {
            state.loading -> NoteState("正在准备检索", "检索基于本机镜像，断网也能用。", "刷新", { viewModel.refresh(true) }, Modifier.fillMaxSize())
            state.searchQuery.isBlank() -> NoteState(
                title = "输入关键词开始搜索",
                description = "可搜标题、正文与标签；也可以用上面的条件先筛选。",
                action = "管理标签",
                onAction = onOpenTags,
                modifier = Modifier.fillMaxSize(),
            )
            results.isEmpty() -> NoteState(
                title = "没有匹配的笔记",
                description = "换个关键词，或清除标签 / 笔记本筛选后再试。",
                action = "清除筛选",
                onAction = {
                    viewModel.selectNotebook(null)
                    viewModel.clearTag()
                    viewModel.onSearchChange("")
                },
                modifier = Modifier.fillMaxSize(),
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = EdgeEverSpacing.page.dp,
                    end = EdgeEverSpacing.page.dp,
                    bottom = bottomContentPadding + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(EdgeEverSpacing.gap.dp),
            ) {
                items(results, key = { it.id }) { memo ->
                    SearchResultRow(memo) { onOpenMemo(memo.id) }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) NoteColors.chipSelected() else NoteColors.chipUnselected())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 50.dp),
                onClick = onClick,
            )
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun SearchResultRow(memo: MemoEntity, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(NoteColors.card())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 18.dp),
                onClick = onClick,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            memo.title?.takeIf { it.isNotBlank() } ?: "无标题笔记",
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (memo.excerpt.isNotBlank()) {
            Text(
                memo.excerpt,
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (memo.tagsCsv.isNotBlank()) {
                Text(
                    memo.tagsCsv.split('\u001F').joinToString("  ") { "#$it" },
                    fontSize = 11.sp,
                    color = NoteColors.tag(0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(memo.updatedAt.shortTime(), fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}
