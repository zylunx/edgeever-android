package dev.edgeever.mobile.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import dev.edgeever.mobile.core.designsystem.NoteRow
import dev.edgeever.mobile.core.designsystem.NoteState
import dev.edgeever.mobile.feature.notes.NotesViewModel
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 标签管理页（提示词 §3.4）：名称、颜色、关联笔记数，支持新建 / 重命名 / 改色 / 删除。
 *
 * 颜色是本机偏好（服务端标签接口没有颜色字段），按账户隔离保存在 AppPreferences。
 * 点击某个标签会回到首页并按该标签筛选。
 */
@Composable
fun TagsScreen(
    baseUrl: String,
    userId: String,
    onBack: () -> Unit,
    onOpenTag: (String) -> Unit,
    viewModel: NotesViewModel = hiltViewModel(key = "tags:$baseUrl:$userId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var recoloring by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().background(NoteColors.pageBackground()).statusBarsPadding(),
    ) {
        SmallTopAppBar(
            color = NoteColors.pageBackground(),
            defaultWindowInsetsPadding = false,
            title = "标签",
            navigationIcon = { ShellBackAction(onClick = onBack) },
            actions = { Button(onClick = { creating = true }) { Text("新建", fontSize = 13.sp) } },
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = EdgeEverSpacing.page.dp)) {
            Text(
                "颜色只保存在本机，用于卡片上的标签色点；笔记数与服务端同步。",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        NoteMessage(state.errorMessage, viewModel::clearError)
        when {
            state.loading -> NoteState("正在读取标签", "标签来自本机镜像，离线也能管理颜色。", "刷新", { viewModel.refresh(true) }, Modifier.fillMaxSize())
            state.tags.isEmpty() -> NoteState(
                title = "还没有标签",
                description = "在笔记里写入标签，或在这里新建一个空标签。",
                action = "新建标签",
                onAction = { creating = true },
                modifier = Modifier.fillMaxSize(),
            )
            else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = EdgeEverSpacing.page.dp)) {
                items(state.tags, key = { it.name }) { tag ->
                    val colorIndex = viewModel.tagColor(tag.name)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp))
                            .background(NoteColors.card()).clickable { onOpenTag(tag.name) }
                            .heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(14.dp).clip(CircleShape).background(NoteColors.tag(colorIndex)),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("#${tag.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("${tag.memoCount} 条笔记", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        Text("改色", Modifier.clickable { recoloring = tag.name }.padding(8.dp), fontSize = 12.sp)
                        Text("重命名", Modifier.clickable { renaming = tag.name }.padding(8.dp), fontSize = 12.sp)
                        Text(
                            "删除",
                            Modifier.clickable { deleting = tag.name }.padding(8.dp),
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    if (creating) {
        NoteInputDialog(
            title = "新建标签",
            label = "标签名称",
            summary = "空标签也会保存颜色；服务端只为已有笔记维护标签。",
            onDismiss = { creating = false },
            onConfirm = { name -> creating = false; viewModel.createTag(name) },
        )
    }
    renaming?.let { old ->
        NoteInputDialog(
            title = "重命名标签",
            initial = old,
            onDismiss = { renaming = null },
            onConfirm = { name -> renaming = null; if (name.isNotBlank() && name != old) viewModel.renameTag(old, name) },
        )
    }
    recoloring?.let { name ->
        val labels = listOf("暖黄", "青绿", "靛蓝", "玫红", "雾灰")
        NoteChoiceDialog("标签颜色", labels, onDismiss = { recoloring = null }) { index ->
            recoloring = null
            viewModel.colorTag(name, index)
        }
    }
    deleting?.let { name ->
        NoteConfirmDialog(
            title = "删除标签 #$name？",
            summary = "会从所有笔记上移除这个标签，笔记本身保留。",
            action = "删除标签",
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; viewModel.deleteTag(name) },
        )
    }
}
