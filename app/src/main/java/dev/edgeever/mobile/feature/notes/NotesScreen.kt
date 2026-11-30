package dev.edgeever.mobile.feature.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import top.yukonga.miuix.kmp.basic.Button
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.core.designsystem.CreateButtonSize
import dev.edgeever.mobile.core.designsystem.GlassCreateButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Pin
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 笔记首页：灰底、双列预览卡片和横滑笔记本标签。 */
@Composable
fun NotesScreen(
    baseUrl: String,
    userId: String,
    onOpenMemo: (String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: NotesViewModel = hiltViewModel(key = "notes:$baseUrl:$userId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(baseUrl, userId) {
        viewModel.start(baseUrl, userId)
    }

    val tree = remember(state.notebooks) { state.notebookTree }
    val entries = remember(tree) { tree.toNotebookEntries() }
    val buttonBottom = WindowInsets.safeContent.asPaddingValues().calculateBottomPadding() + 8.dp
    val backdrop = rememberLayerBackdrop()
    NotebookDrawer(
        entries = entries,
        selectedId = state.selectedNotebookId,
        tags = state.tags,
        selectedTag = state.selectedTag,
        totalCount = state.totalNotes,
        onSelect = viewModel::selectNotebook,
        onSelectTag = viewModel::selectTag,
    ) { openDrawer ->
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                NotesContent(
                    state = state,
                    entries = entries,
                    bottomContentPadding = buttonBottom + CreateButtonSize + 12.dp,
                    onOpenDrawer = openDrawer,
                    onOpenSearch = onOpenSearch,
                    onOpenSettings = onOpenSettings,
                    onSelectNotebook = viewModel::selectNotebook,
                    onRefresh = { viewModel.refresh(showLoading = true) },
                    onClearError = viewModel::clearError,
                    onOpenMemo = onOpenMemo,
                    onTogglePin = viewModel::togglePin,
                    onTrash = viewModel::trash,
                )
            }
            GlassCreateButton(
                backdrop = backdrop,
                onClick = { viewModel.createMemo(onOpenMemo) },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = buttonBottom),
            )
        }
    }
}

@Composable
private fun NotesContent(
    state: NotesUiState,
    entries: List<NotebookEntry>,
    bottomContentPadding: Dp,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectNotebook: (String?) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onOpenMemo: (String) -> Unit,
    onTogglePin: (MemoEntity) -> Unit,
    onTrash: (MemoEntity) -> Unit,
) {
    val pageBg = NoteColors.pageBackground()

    Column(
        Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding(),
    ) {
        SmallTopAppBar(
            title = "笔记",
            color = pageBg,
            defaultWindowInsetsPadding = false,
            actions = {
                IconButton(onClick = onOpenSettings) {
                    Icon(MiuixIcons.Settings, "设置", Modifier.size(22.dp))
                }
            },
        )

        // 搜索入口：小米笔记是一个灰底圆角搜索框（229 灰 / 深色 36）
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = EdgeEverSpacing.s.dp)
                .clip(CircleShape)
                .background(NoteColors.field())
                .clickable(role = Role.Button, onClick = onOpenSearch)
                .heightIn(min = 48.dp)
                .padding(horizontal = EdgeEverSpacing.m.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
            Icon(MiuixIcons.Search, null, Modifier.size(20.dp), tint = tint)
            Text("搜索笔记", color = tint)
        }

        // 笔记本 chip 行：白色胶囊，选中项用小米蓝
        NotebookChips(
            entries = entries,
            selectedId = state.selectedNotebookId,
            selectedTag = state.selectedTag,
            onSelect = onSelectNotebook,
            onOpenDrawer = onOpenDrawer,
        )

        state.errorMessage?.let { msg ->
            Card(Modifier.padding(horizontal = EdgeEverSpacing.m.dp)) {
                Row(
                    Modifier.padding(EdgeEverSpacing.m.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("⚠ $msg", modifier = Modifier.weight(1f))
                    Text(
                        "知道了",
                        modifier = Modifier.clickable(onClick = onClearError),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = EdgeEverSpacing.m.dp, vertical = EdgeEverSpacing.xs.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 同步状态优先显示：bootstrap 期间告诉用户正在补齐正文，
            // 否则只有摘要、断网打开笔记会是空的
            Text(
                text = when {
                    state.bootstrap.running && state.bootstrap.pendingDetails > 0 ->
                        "同步中 ${state.bootstrap.cachedDetails}/${state.bootstrap.pendingDetails}"
                    state.bootstrap.running -> "同步中…"
                    else -> "${state.memos.size} 条笔记"
                },
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            IconButton(onClick = onRefresh) {
                Icon(MiuixIcons.Refresh, contentDescription = "刷新", modifier = Modifier.size(20.dp))
            }
        }

        when {
            state.loading -> Text("加载中…", Modifier.padding(EdgeEverSpacing.m.dp))
            state.memos.isEmpty() -> Text(if (state.selectedTag == null) "还没有笔记" else "没有带此标签的笔记", Modifier.padding(EdgeEverSpacing.m.dp))
            else -> LazyVerticalStaggeredGrid(
                // 双列瀑布流：对齐小米笔记
                columns = StaggeredGridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = bottomContentPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalItemSpacing = 12.dp,
            ) {
                items(state.memos, key = { it.id }) { memo ->
                    MemoCard(
                        memo = memo,
                        onClick = { onOpenMemo(memo.id) },
                        onTogglePin = { onTogglePin(memo) },
                        onTrash = { onTrash(memo) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoCard(memo: MemoEntity, onClick: () -> Unit, onTogglePin: () -> Unit, onTrash: () -> Unit) {
    var showActions by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    val title = memo.title?.takeIf { it.isNotBlank() } ?: "无标题笔记"
    val cardColor = NoteColors.card()
    val textColor = MiuixTheme.colorScheme.onSurface
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Box {
        Card(
            modifier = Modifier.fillMaxWidth().combinedClickable(
                onClick = onClick,
                onLongClick = { showActions = true },
                onLongClickLabel = "笔记操作",
            ),
            colors = CardDefaults.defaultColors(color = cardColor),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (memo.isPinned) Icon(MiuixIcons.Pin, "已置顶", Modifier.size(16.dp), tint = secondary)
                Text(title, color = textColor, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (memo.excerpt.isNotBlank()) {
                    Text(memo.excerpt, color = secondary, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
                if (memo.tagsCsv.isNotBlank()) {
                    Text(memo.tagsCsv.replace("\u001F", " · "), color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        DropdownMenu(expanded = showActions, onDismissRequest = { showActions = false }, containerColor = cardColor) {
            DropdownMenuItem(
                text = { Text(if (memo.isPinned) "取消置顶" else "置顶", color = textColor) },
                onClick = { showActions = false; onTogglePin() },
            )
            DropdownMenuItem(
                text = { Text("移到回收站", color = textColor) },
                onClick = { showActions = false; confirmTrash = true },
            )
        }
    }
    if (confirmTrash) {
        AlertDialog(
            onDismissRequest = { confirmTrash = false },
            containerColor = cardColor,
            title = { Text("移到回收站？", color = textColor) },
            text = { Text(title, color = secondary) },
            confirmButton = { Button(onClick = { confirmTrash = false; onTrash() }) { Text("移到回收站") } },
            dismissButton = { Button(onClick = { confirmTrash = false }) { Text("取消") } },
        )
    }
}
