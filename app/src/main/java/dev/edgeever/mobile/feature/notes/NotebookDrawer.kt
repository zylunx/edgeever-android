package dev.edgeever.mobile.feature.notes

import dev.edgeever.mobile.core.designsystem.noteCircleIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.edgeever.mobile.core.designsystem.NoteColors
import dev.edgeever.mobile.data.memo.NotebookNode
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import dev.edgeever.mobile.core.designsystem.NoteIcon
import dev.edgeever.mobile.core.designsystem.noteRoundedIndication
import dev.edgeever.mobile.core.designsystem.NoteIconButton
import dev.edgeever.mobile.core.designsystem.NoteIcons
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 未分类笔记所在的笔记本名（服务端默认创建）。 */
private const val WAITING_NOTEBOOK = "等待分类"

internal data class NotebookEntry(
    val id: String,
    val name: String,
    val depth: Int,
    val parentId: String?,
    val memoCount: Int,
    val hasChildren: Boolean,
)

internal fun List<NotebookNode>.toNotebookEntries(): List<NotebookEntry> = buildList {
    fun append(nodes: List<NotebookNode>, parentId: String?, depth: Int) {
        for (node in nodes) {
            add(
                NotebookEntry(
                    id = node.entity.id,
                    name = node.entity.name,
                    depth = depth,
                    parentId = parentId,
                    memoCount = node.entity.memoCount,
                    hasChildren = node.children.isNotEmpty(),
                ),
            )
            append(node.children, node.entity.id, depth + 1)
        }
    }
    append(this@toNotebookEntries, null, 0)
}

/** 默认折叠：只有展开过的父节点，其子节点才出现在可见列表里。 */
private fun List<NotebookEntry>.visibleEntries(expanded: Set<String>): List<NotebookEntry> {
    val visibleOpen = mutableSetOf<String>()
    return filter { entry ->
        val visible = entry.parentId == null || entry.parentId in visibleOpen
        if (visible && entry.id in expanded) visibleOpen.add(entry.id)
        visible
    }
}

/**
 * 首页顶部的快速筛选行。
 *
 * 最左侧是固定的「笔记本」入口（文件夹图标），点它打开分类抽屉；
 * 右侧是横滑的顶层分类，与小米笔记的形态一致。
 */
@Composable
internal fun NotebookChips(
    entries: List<NotebookEntry>,
    selectedId: String?,
    selectedTag: String?,
    scope: String,
    onSelect: (String?) -> Unit,
    onSelectScope: (String?) -> Unit,
    onOpenDrawer: () -> Unit,
) {
    // 「等待分类」就是未分类笔记所在的笔记本，排在最前；其余保持原顺序。
    val quickFilters = remember(entries, selectedId) {
        entries.filter { it.depth == 0 || it.id == selectedId }
            .sortedBy { if (it.name == WAITING_NOTEBOOK) 0 else 1 }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedId, selectedTag, quickFilters) {
        val index = if (selectedTag != null) 0 else quickFilters.indexOfFirst { it.id == selectedId }
        if (index < 0) return@LaunchedEffect
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null || item.offset < layout.viewportStartOffset ||
            item.offset + item.size > layout.viewportEndOffset
        ) {
            listState.scrollToItem(index)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = noteCircleIndication(inset = 6.dp),
                    onClick = onOpenDrawer,
                )
                .semantics { contentDescription = "笔记本分类" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(36.dp).background(NoteColors.chipUnselected(), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                NoteIcon(NoteIcons.Folder, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface, size = 20.dp)
            }
        }
        NoteChip("全部", selectedId == null && selectedTag == null && scope == "all") { onSelect(null) }
        LazyRow(
            modifier = Modifier.weight(1f),
            state = listState,
            contentPadding = PaddingValues(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selectedTag != null) item(key = "selected-tag") {
                NoteChip("# $selectedTag", true, onClick = onOpenDrawer)
            }
            items(quickFilters, key = { "notebook:${it.id}" }) { entry ->
                NoteChip(entry.name, entry.id == selectedId) { onSelect(entry.id) }
            }
        }
    }
}

/**
 * 筛选胶囊。
 *
 * 触控高度补到 48dp，但点按反馈只画在可视胶囊上：
 * 若把 selectable 挂在外层 48dp 盒子上，Miuix 的矩形 indication 会铺满整块触控区，
 * 胶囊上下就会露出多出来的底色。
 */
@Composable
private fun NoteChip(label: String, isSelected: Boolean, onClick: () -> Unit) {
    val accent = NoteColors.createIcon()
    val background = if (isSelected) accent.copy(alpha = 0.14f) else NoteColors.chipUnselected()
    val foreground = if (isSelected) accent else MiuixTheme.colorScheme.onSurface
    Box(Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .widthIn(max = 152.dp)
                .clip(CircleShape)
                .background(background)
                .selectable(
                    selected = isSelected,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = noteRoundedIndication(cornerRadius = 50.dp),
                    role = Role.Tab,
                    onClick = onClick,
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                color = foreground,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private enum class DrawerTab(val label: String) { Categories("分类"), Tags("标签") }

@Composable
internal fun NotebookDrawer(
    entries: List<NotebookEntry>,
    selectedId: String?,
    tags: List<NoteTag>,
    selectedTag: String?,
    totalCount: Int?,
    scope: String,
    onSelect: (String?) -> Unit,
    onSelectTag: (String) -> Unit,
    onSelectScope: (String) -> Unit,
    content: @Composable (() -> Unit) -> Unit,
) {
    val drawer = remember { DrawerState(DrawerValue.Closed) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var tab by remember { mutableStateOf(DrawerTab.Categories) }
    val visible = remember(entries, expanded) { entries.visibleEntries(expanded) }
    val coroutineScope = rememberCoroutineScope()
    val close: () -> Unit = { coroutineScope.launch { drawer.close() } }
    BackHandler(enabled = drawer.isOpen || drawer.targetValue == DrawerValue.Open, onBack = close)

    val dark = NoteColors.isDark()
    val panel = if (dark) Color(0xFF191817) else Color(0xFFFCF7F0)
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val rowHighlight = if (dark) Color(0xFF372D22) else Color(0xFFF7E9D2)
    val categoryScroll = rememberLazyListState()
    val tagScroll = rememberLazyListState()

    BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight()) {
        val sheetWidth = (maxWidth * 0.80f).coerceAtMost(340.dp)
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen,
            scrimColor = Color.Black.copy(alpha = if (dark) 0.56f else 0.48f),
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(sheetWidth),
                    drawerShape = RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp),
                    drawerContainerColor = panel,
                    drawerContentColor = MiuixTheme.colorScheme.onSurface,
                    drawerTonalElevation = 0.dp,
                ) {
                    Column(Modifier.fillMaxHeight()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DrawerTabs(tab, dark) { tab = it }
                            NoteIconButton(onClick = close) {
                                NoteIcon(NoteIcons.Close, "关闭侧边栏", Modifier.size(18.dp), tint = muted, size = 18.dp)
                            }
                        }
                        when (tab) {
                            DrawerTab.Categories -> LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                                state = categoryScroll,
                                contentPadding = PaddingValues(start = 16.dp, end = 14.dp, bottom = 12.dp),
                            ) {
                                item(key = "all-categories") {
                                    DrawerSection("全部分类", totalCount, selectedId == null && selectedTag == null) {
                                        onSelect(null)
                                        close()
                                    }
                                }
                                item(key = "trash") {
                                    DrawerRow(
                                        label = "最近删除",
                                        depth = 0,
                                        badge = drawerBadge("trash", dark),
                                        icon = NoteIcons.Delete,
                                        isSelected = scope == "trash",
                                        highlight = rowHighlight,
                                        onClick = { onSelectScope("trash"); close() },
                                    )
                                }
                                items(visible, key = { "category:${it.id}" }) { entry ->
                                    val isExpanded = entry.id in expanded
                                    DrawerRow(
                                        label = entry.name,
                                        depth = entry.depth,
                                        badge = drawerBadge(entry.id, dark),
                                        icon = NoteIcons.Folder,
                                        count = entry.memoCount,
                                        isSelected = entry.id == selectedId,
                                        highlight = rowHighlight,
                                        isExpanded = isExpanded,
                                        onToggle = if (!entry.hasChildren) null else {{
                                            expanded = if (isExpanded) expanded - entry.id else expanded + entry.id
                                        }},
                                        onClick = { onSelect(entry.id); close() },
                                    )
                                }
                            }
                            DrawerTab.Tags -> LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                                state = tagScroll,
                                contentPadding = PaddingValues(start = 16.dp, end = 14.dp, bottom = 12.dp),
                            ) {
                                item(key = "all-tags") {
                                    DrawerSection("全部标签", tags.size)
                                }
                                if (tags.isEmpty()) item {
                                    Text("还没有标签", Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                                        fontSize = 14.sp, color = muted)
                                }
                                items(tags, key = { "tag:${it.name}" }) { tag ->
                                    DrawerRow(
                                        label = tag.name,
                                        depth = 0,
                                        badge = drawerBadge(tag.name, dark),
                                        count = tag.memoCount,
                                        isSelected = tag.name == selectedTag,
                                        highlight = rowHighlight,
                                        onClick = { onSelectTag(tag.name); close() },
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) {
            content {
                if (drawer.targetValue == DrawerValue.Closed) {
                    expanded = emptySet()
                    tab = if (selectedTag == null) DrawerTab.Categories else DrawerTab.Tags
                    categoryScroll.requestScrollToItem(0)
                    coroutineScope.launch { drawer.open() }
                }
            }
        }
    }
}

@Composable
private fun DrawerTabs(selected: DrawerTab, dark: Boolean, onSelect: (DrawerTab) -> Unit) {
    val track = if (dark) Color(0xFF292521) else Color(0xFFF2EBE2)
    val indicator = if (dark) Color(0xFF594326) else Color(0xFFF3DDB6)
    val selectedText = if (dark) Color(0xFFFFE3B6) else Color(0xFF493921)
    Row(Modifier.clip(CircleShape).background(track).padding(3.dp).selectableGroup()) {
        for (tab in DrawerTab.entries) {
            val active = tab == selected
            Box(
                Modifier.clip(CircleShape).background(if (active) indicator else Color.Transparent)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(tab) })
                    .heightIn(min = 36.dp).widthIn(min = 58.dp).padding(horizontal = 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(tab.label, fontSize = 15.sp, color = if (active) selectedText else MiuixTheme.colorScheme.onSurface,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun DrawerSection(label: String, count: Int?, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val color = if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick == null) Modifier else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick))
            .heightIn(min = 44.dp).padding(start = 5.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).semantics { heading() }, fontSize = 14.sp, color = color, fontWeight = FontWeight.SemiBold)
        if (count != null) Text(count.toString(), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

private data class DrawerBadge(val background: Color, val foreground: Color)
private val badgeColors = listOf(0xFF167D80, 0xFFAD4D52, 0xFF6751B0, 0xFF2B6EAC, 0xFF906022, 0xFF775678)
private val darkBadgeColors = listOf(0xFF77D1D1, 0xFFFFA4A5, 0xFFC5B0FF, 0xFF96C9FF, 0xFFEEC184, 0xFFE2A9E0)

private fun drawerBadge(key: String, dark: Boolean): DrawerBadge {
    val index = (key.hashCode() and Int.MAX_VALUE) % badgeColors.size
    val ink = Color((if (dark) darkBadgeColors else badgeColors)[index])
    val panel = if (dark) Color(0xFF191817) else Color(0xFFFCF7F0)
    return DrawerBadge(ink.copy(alpha = if (dark) 0.18f else 0.13f).compositeOver(panel), ink)
}

@Composable
private fun DrawerRow(
    label: String,
    depth: Int,
    badge: DrawerBadge,
    isSelected: Boolean,
    highlight: Color,
    icon: VariableSymbol? = null,
    count: Int? = null,
    isExpanded: Boolean = false,
    onToggle: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp * depth.coerceAtMost(4))
            .clip(RoundedCornerShape(14.dp)).background(if (isSelected) highlight else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .selectable(
                    selected = isSelected,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = noteRoundedIndication(cornerRadius = 14.dp),
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .heightIn(min = 50.dp).padding(start = 6.dp, end = if (onToggle == null) 12.dp else 0.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).background(badge.background, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                if (icon == null) Text("#", fontSize = 17.sp, color = badge.foreground, fontWeight = FontWeight.SemiBold)
                else NoteIcon(icon, null, Modifier.size(19.dp), tint = badge.foreground, size = 19.dp)
            }
            Text(label, Modifier.weight(1f), fontSize = 15.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (count != null) Text(count.toString(), fontSize = 12.sp, color = muted)
        }
        if (onToggle != null) {
            Box(
                Modifier.size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = noteCircleIndication(inset = 10.dp),
                        onClick = onToggle,
                    )
                    .semantics {
                    contentDescription = if (isExpanded) "折叠 $label" else "展开 $label"
                    stateDescription = if (isExpanded) "已展开" else "已折叠"
                },
                contentAlignment = Alignment.Center,
            ) {
                NoteIcon(
                    if (isExpanded) NoteIcons.ExpandLess else NoteIcons.ExpandMore,
                    null,
                    Modifier.size(18.dp),
                    tint = muted,
                    size = 18.dp,
                )
            }
        }
    }
}
