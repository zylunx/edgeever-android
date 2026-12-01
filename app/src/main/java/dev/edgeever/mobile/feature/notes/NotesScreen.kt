package dev.edgeever.mobile.feature.notes

import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import dev.edgeever.mobile.core.designsystem.noteRoundedIndication
import dev.edgeever.mobile.core.designsystem.noteCircleIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.database.entity.MemoEntity
import dev.edgeever.mobile.core.designsystem.CreateButtonSize
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import dev.edgeever.mobile.core.designsystem.GlassFloatingBar
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.core.designsystem.NoteIcon
import dev.edgeever.mobile.core.designsystem.NoteIconButton
import dev.edgeever.mobile.core.designsystem.NoteIcons
import dev.edgeever.mobile.core.designsystem.NoteChoiceDialog
import dev.edgeever.mobile.core.designsystem.NoteInputDialog
import dev.edgeever.mobile.core.designsystem.NoteMessage
import dev.edgeever.mobile.core.designsystem.NoteState
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 笔记首页：大标题 + 搜索框 + 横滑筛选胶囊 + 双列/单列列表 + 三项悬浮操作条。 */
@Composable
fun NotesScreen(
    baseUrl: String,
    userId: String,
    onOpenMemo: (String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    initialTag: String? = null,
    viewModel: NotesViewModel = hiltViewModel(key = "notes:$baseUrl:$userId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(baseUrl, userId) {
        viewModel.start(baseUrl, userId)
    }
    // 从标签管理页跳回来时按该标签筛选；null 表示不改变当前筛选。
    LaunchedEffect(initialTag) {
        if (initialTag != null) viewModel.selectTag(initialTag)
    }

    val tree = remember(state.notebooks) { state.notebookTree }
    val entries = remember(tree) { tree.toNotebookEntries() }
    val bottomInset = WindowInsets.safeContent.asPaddingValues().calculateBottomPadding()
    val barBottom = bottomInset + 8.dp
    val backdrop = rememberLayerBackdrop()
    var menu by remember { mutableStateOf(false) }
    var actionTarget by remember { mutableStateOf<MemoEntity?>(null) }
    var moveTarget by remember { mutableStateOf<MemoEntity?>(null) }
    var tagTarget by remember { mutableStateOf<MemoEntity?>(null) }

    NotebookDrawer(
        entries = entries,
        selectedId = state.selectedNotebookId,
        tags = state.tags,
        selectedTag = state.selectedTag,
        totalCount = state.totalNotes,
        scope = state.scope,
        onSelect = viewModel::selectNotebook,
        onSelectTag = viewModel::selectTag,
        onSelectScope = viewModel::selectScope,
    ) { openDrawer ->
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                NotesContent(
                    state = state,
                    entries = entries,
                    bottomContentPadding = barBottom + CreateButtonSize + 20.dp,
                    onOpenDrawer = openDrawer,
                    onOpenSearch = onOpenSearch,
                    onOpenMenu = { menu = true },
                    onSelectNotebook = viewModel::selectNotebook,
                    onRefresh = { viewModel.refresh(showLoading = true) },
                    onOpenMemo = onOpenMemo,
                    onTogglePin = viewModel::togglePin,
                    onTrash = viewModel::trash,
                    onLongPress = { actionTarget = it },
                    onClearMessage = viewModel::clearError,
                    verifying = state.verifying,
                    verifyError = state.verifyError,
                    onRecheck = viewModel::recheckInstance,
                )
            }
            GlassFloatingBar(
                backdrop = backdrop,
                onAttachment = { viewModel.message("附件入口：在笔记编辑页选择「附件」添加本地文件；首页暂不做批量导入。") },
                onVoice = { viewModel.message("语音入口：在笔记编辑页的语音按钮调用系统语音识别，首页不录音。") },
                onCreate = { viewModel.createMemo(onOpenMemo) },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = barBottom),
            )
        }
    }

    // 卡片长按操作：置顶 / 移动 / 标签 / 分享 / 删除（提示词 §3.1）
    OverlayBottomSheet(show = actionTarget != null, title = actionTarget?.let { it.title?.ifBlank { "无标题笔记" } ?: "无标题笔记" }, onDismissRequest = { actionTarget = null }) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val target = actionTarget
            if (target != null) {
                MoreRow(if (target.isPinned) "取消置顶" else "置顶", "置顶笔记排在列表最前") {
                    viewModel.togglePin(target)
                    actionTarget = null
                }
                MoreRow("移动到笔记本", "选择目标笔记本后批量同步") {
                    actionTarget = null
                    moveTarget = target
                }
                MoreRow("编辑标签", "用逗号分隔多个标签") {
                    actionTarget = null
                    tagTarget = target
                }
                MoreRow("分享", "在编辑页的分享与导出里生成文件或链接") {
                    actionTarget = null
                    onOpenMemo(target.id)
                }
                MoreRow("移入废纸篓", "可在「最近删除」恢复") {
                    viewModel.trash(target)
                    actionTarget = null
                }
            }
        }
    }

    moveTarget?.let { memo ->
        val choices = state.notebooks.map { it.name }
        if (choices.isEmpty()) {
            NoteMessage("还没有笔记本；请先在侧边栏新建一个。") { moveTarget = null }
        } else {
            NoteChoiceDialog("移动到笔记本", choices, onDismiss = { moveTarget = null }) { index ->
                val notebook = state.notebooks.getOrNull(index)
                moveTarget = null
                if (notebook != null) viewModel.moveNotes(setOf(memo.id), notebook.id)
            }
        }
    }

    tagTarget?.let { memo ->
        NoteInputDialog(
            title = "编辑标签",
            initial = memo.tagsCsv.split('\u001F').filter { it.isNotBlank() }.joinToString(", "),
            label = "标签，用逗号分隔",
            summary = "留空表示清除该笔记的所有标签。",
            onDismiss = { tagTarget = null },
            onConfirm = { value ->
                tagTarget = null
                viewModel.setTags(setOf(memo.id), value)
            },
        )
    }

    NotesMoreSheet(
        show = menu,
        state = state,
        onDismiss = { menu = false },
        onOpenSettings = { menu = false; onOpenSettings() },
        onLayoutChange = viewModel::setLayout,
        onSortChange = viewModel::setSort,
        onScopeChange = viewModel::selectScope,
    )
}

@Composable
private fun NotesContent(
    state: NotesUiState,
    entries: List<NotebookEntry>,
    bottomContentPadding: Dp,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMenu: () -> Unit,
    onSelectNotebook: (String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenMemo: (String) -> Unit,
    onTogglePin: (MemoEntity) -> Unit,
    onTrash: (MemoEntity) -> Unit,
    onLongPress: (MemoEntity) -> Unit,
    onClearMessage: () -> Unit,
    verifying: Boolean,
    verifyError: String?,
    onRecheck: () -> Unit,
) {
    val pageBg = NoteColors.pageBackground()
    val memos = state.memos
    val gridState = rememberLazyStaggeredGridState()
    val listState = rememberLazyListState()

    /*
     * 头部折叠进度直接由滚动偏移实时推导（0 = 顶部展开，1 = 完全折叠）。
     *
     * 关键：这里不能再用 Animatable/tween 包一层动画。
     * 加动画会让头部滞后于手指，向上滚时看起来像"方向反了"。
     * 直接读 firstVisibleItemScrollOffset，头部就与手指同速、同步移动：
     *   手指向下滑 -> offset 增大 -> 头部同步向上收起
     *   手指向上滑 -> offset 减小 -> 头部同步回落
     *
     * 阈值取搜索区高度：滚过一个搜索栏的距离，头部正好收完。
     */
    val density = LocalDensity.current
    val thresholdPx = with(density) { 64.dp.toPx() }
    val offsetPx = if (state.preferences.layout == "list") {
        if (listState.firstVisibleItemIndex > 0) thresholdPx
        else listState.firstVisibleItemScrollOffset.toFloat()
    } else {
        if (gridState.firstVisibleItemIndex > 0) thresholdPx
        else gridState.firstVisibleItemScrollOffset.toFloat()
    }
    // 不做 clamp 之外的任何平滑，保证与手指严格同步
    val collapseValue = (offsetPx / thresholdPx).coerceIn(0f, 1f)

    Column(
        Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding(),
    ) {
        /*
         * 头部用普通 Column 布局，不再做绝对定位位移计算。
         *
         * 展开态 (c=0)                  折叠态 (c=1)
         * ┌─────────────────────┐       ┌─────────────────────┐
         * │            [圈][⋯]  │       │ 笔记        [圈][⋯] │  ← 小字淡入
         * │ 笔记（大字，淡出）    │       ├─────────────────────┤
         * │ [搜索栏             ]│       │ 筛选行 / 列表…       │
         * └─────────────────────┘       └─────────────────────┘
         *
         * 三个变化：
         *   1. 搜索栏位置不动，只让容器高度收缩、内部底对齐，
         *      于是"搜索栏的上沿先被裁掉"，而不是整条往上滑很长一段
         *   2. 大字标题原地淡出
         *   3. 小字标题在右上角按钮那一行淡入（与状态圈同高）
         *
         * c 直接来自滚动偏移，无补间动画，因此与手指严格同步、上下对称。
         */
        val c = collapseValue
        val rowH = 48.dp
        val searchH = 52.dp
        val gapH = 12.dp

        Column(Modifier.fillMaxWidth()) {
            // 第 1 行：小字标题（淡入）+ 右上角功能按钮（固定不动）
            Row(
                Modifier.fillMaxWidth().height(rowH).padding(start = EdgeEverSpacing.page.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "笔记",
                    Modifier.weight(1f).graphicsLayer { alpha = c },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onBackground,
                )
                SyncStatusBadge(verifying = verifying, verifyError = verifyError, onClick = onRecheck)
                NoteIconButton(onClick = onOpenMenu) {
                    NoteIcon(NoteIcons.More, "更多", Modifier.size(22.dp), size = 22.dp)
                }
            }

            // 第 2 行：大字标题，原地淡出；高度同步收缩，折叠后不留空白
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(rowH * (1f - c))
                    .clipToBounds(),
            ) {
                Text(
                    "笔记",
                    Modifier.padding(start = EdgeEverSpacing.page.dp),
                    fontSize = 30.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 1f - c),
                )
            }

            // 搜索栏：位置不变，外层高度收缩 + 内容底对齐 => 上沿被裁掉直至消失
            Box(
                Modifier
                    .fillMaxWidth()
                    .height((gapH + searchH) * (1f - c))
                    .clipToBounds(),
            ) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = EdgeEverSpacing.page.dp)
                        .padding(bottom = 0.dp)
                        .height(searchH)
                        .clip(CircleShape)
                        .background(NoteColors.field())
                        .clickable(
                            role = Role.Button,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = noteCircleIndication(inset = 0.dp),
                            onClick = onOpenSearch,
                        )
                        .padding(horizontal = EdgeEverSpacing.m.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    NoteIcon(NoteIcons.Search, null, Modifier.size(19.dp), tint = tint, size = 19.dp)
                    Text("搜索", color = tint, fontSize = 15.sp)
                }
            }
        }

        // 筛选行：跟随头部收缩上移，最终占据搜索栏原来的位置
        NotebookChips(
            entries = entries,
            selectedId = state.selectedNotebookId,
            selectedTag = state.selectedTag,
            scope = state.scope,
            onSelect = onSelectNotebook,
            onSelectScope = { scope -> if (scope == null) onSelectNotebook(null) else Unit },
            onOpenDrawer = onOpenDrawer,
        )

        NoteMessage(state.errorMessage, onDismiss = onClearMessage)

        when {
            state.loading && memos.isEmpty() -> NoteState(
                title = "正在读取本机笔记",
                description = "首次同步会补齐正文，之后断网也能打开。",
                action = "重新同步",
                onAction = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            memos.isEmpty() -> NoteState(
                title = if (state.scope == "trash") "最近删除是空的" else "还没有笔记",
                description = if (state.selectedTag != null) "没有带 #${state.selectedTag} 的笔记。" else "点下方加号新建一条，或从侧边栏切换笔记本。",
                action = "刷新",
                onAction = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> PullToRefresh(
                isRefreshing = state.bootstrap.running,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                color = MiuixTheme.colorScheme.primary,
                refreshTexts = listOf("下拉手动同步", "松开开始同步", "正在同步…", "同步完成"),
            ) {
                if (state.preferences.layout == "list") {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = bottomContentPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(memos, key = { it.id }) { memo ->
                        MemoListRow(
                            memo = memo,
                            onClick = { onOpenMemo(memo.id) },
                            onTogglePin = { onTogglePin(memo) },
                            onTrash = { onTrash(memo) },
                            onLongPress = { onLongPress(memo) },
                        )
                    }
                }
            } else {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = bottomContentPadding,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalItemSpacing = 18.dp,
                ) {
                    items(memos, key = { it.id }) { memo ->
                        MemoCard(
                            memo = memo,
                            onClick = { onOpenMemo(memo.id) },
                            onTogglePin = { onTogglePin(memo) },
                            onTrash = { onTrash(memo) },
                            onLongPress = { onLongPress(memo) },
                        )
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun MemoCard(
    memo: MemoEntity,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onTrash: () -> Unit,
    onLongPress: () -> Unit,
) {
    val title = memo.title?.takeIf { it.isNotBlank() } ?: "无标题笔记"
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Box {
        Card(
            modifier = Modifier.fillMaxWidth().border(1.dp, NoteColors.cardBorder(), RoundedCornerShape(16.dp)),
            colors = CardDefaults.defaultColors(color = NoteColors.card()),
            insideMargin = PaddingValues(horizontal = 17.dp, vertical = 16.dp),
            onClick = onClick,
            onLongPress = onLongPress,
        ) {
        // 卡片默认只展示标题、预览、底部时间；置顶时时间位换成「置顶 + 高亮图钉」。
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (memo.excerpt.isNotBlank()) {
                Text(
                    memo.excerpt,
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = secondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MemoCardFooter(
                updatedAt = memo.updatedAt,
                pinned = memo.isPinned,
                remoteMissing = memo.remoteMissing,
                secondary = secondary,
            )
        }
        }
    }
}

/**
 * 右上角同步状态指示：替代原来的独立"检查实例状态"页与列表上方的"同步中…"文字行。
 *
 * 四种可见状态：
 *   校验中        转圈
 *   校验失败      ！(灰)    点击可重试
 *   有待上传内容  向上箭头(暖黄)
 *   一切正常      对勾(次要色)
 */
@Composable
private fun SyncStatusBadge(verifying: Boolean, verifyError: String?, onClick: () -> Unit) {
    val tint = when {
        verifyError != null -> MiuixTheme.colorScheme.error
        verifying -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = noteCircleIndication(inset = 9.dp),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            verifying -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                    foregroundColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    backgroundColor = Color.Transparent,
                ),
            )
            verifyError != null -> Text(
                "!",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = tint,
            )
            else -> Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)),
            )
        }
    }
}

/** 卡片底部一行：普通笔记显示更新时间，置顶笔记显示「置顶」+ 暖黄图钉。 */
@Composable
private fun MemoCardFooter(
    updatedAt: String,
    pinned: Boolean,
    remoteMissing: Boolean,
    secondary: androidx.compose.ui.graphics.Color,
) {
    if (remoteMissing) {
        // 服务端已删除，仅本机保留在最近删除
        Text("仅本机", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.error)
    } else if (pinned) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("置顶", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = NoteColors.createIcon())
            NoteIcon(
                NoteIcons.Pin,
                "已置顶",
                Modifier.size(13.dp),
                tint = NoteColors.createIcon(),
                size = 13.dp,
            )
        }
    } else {
        Text(updatedAt.shortTime(), fontSize = 11.sp, color = secondary)
    }
}

@Composable
private fun MemoListRow(
    memo: MemoEntity,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onTrash: () -> Unit,
    onLongPress: () -> Unit,
) {
    val title = memo.title?.takeIf { it.isNotBlank() } ?: "无标题笔记"
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Card(
        modifier = Modifier.fillMaxWidth().border(1.dp, NoteColors.cardBorder(), RoundedCornerShape(16.dp)),
        colors = CardDefaults.defaultColors(color = NoteColors.card()),
        insideMargin = PaddingValues(horizontal = 17.dp, vertical = 16.dp),
        onClick = onClick,
        onLongPress = onLongPress,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (memo.excerpt.isNotBlank()) {
                    Text(memo.excerpt, fontSize = 13.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (memo.remoteMissing) {
                Text("仅本机", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.error)
            } else if (memo.isPinned) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("置顶", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = NoteColors.createIcon())
                    NoteIcon(NoteIcons.Pin, "已置顶", Modifier.size(13.dp), tint = NoteColors.createIcon(), size = 13.dp)
                }
            } else {
                Text(memo.updatedAt.shortTime(), fontSize = 11.sp, color = secondary)
            }
        }
    }
}

/** 「2026-12-01T08:00:00Z」这类 ISO 时间只显示到分钟，解析失败就原样截断。 */
internal fun String.shortTime(): String = runCatching {
    if (length >= 16) "${substring(5, 10).replace('-', '/')} ${substring(11, 16)}" else this
}.getOrDefault(this)

@Composable
private fun NotesMoreSheet(
    show: Boolean,
    state: NotesUiState,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onLayoutChange: (String) -> Unit,
    onSortChange: (String) -> Unit,
    onScopeChange: (String) -> Unit,
) {
    OverlayBottomSheet(show = show, title = "更多", onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MoreRow(
                "切换视图",
                if (state.preferences.layout == "list") "列表视图" else "卡片视图",
                onClick = { onLayoutChange(if (state.preferences.layout == "list") "grid" else "list") },
            )
            MoreRow(
                "排序方式",
                when (state.preferences.sort) {
                    "created" -> "创建时间"
                    "title" -> "标题"
                    else -> "更新时间"
                },
                onClick = {
                    onSortChange(
                        when (state.preferences.sort) {
                            "updated" -> "created"
                            "created" -> "title"
                            else -> "updated"
                        },
                    )
                },
            )
            MoreRow(
                "筛选",
                if (state.scope == "uncategorized") "等待分类" else "全部笔记",
                onClick = {
                    onScopeChange(if (state.scope == "uncategorized") "all" else "uncategorized")
                    onDismiss()
                },
            )
            MoreRow("设置", "外观、账号与同步", onClick = onOpenSettings)
        }
    }
}

@Composable
private fun MoreRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 14.dp),
                onClick = onClick,
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Text("›", fontSize = 18.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
