package dev.edgeever.mobile.feature.memo

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.edgeever.mobile.core.designsystem.noteCircleIndication
import dev.edgeever.mobile.core.designsystem.noteRoundedIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.edgeever.mobile.core.designsystem.NoteColors
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 笔记编辑页：正文全部走 Milkdown（Crepe）所见即所得，不提供 Markdown 源码模式。
 *
 * 编辑器负责内容与序列化，原生只提供外壳：标题、时间与字数、底部悬浮工具药丸、
 * AI 输入胶囊、大纲与专注模式。所有格式指令都通过 JS 桥发给编辑器。
 */
@Composable
fun MemoDetailScreen(
    baseUrl: String,
    userId: String,
    memoId: String,
    onBack: () -> Unit,
    viewModel: MemoDetailViewModel = hiltViewModel(),
    onOpenSettings: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(memoId) { MarkdownEditorController() }
    val exporter = remember(context) { MemoExportService(context, viewModel.localFiles) }
    var panel by remember(memoId) { mutableStateOf<MemoEditorPanel?>(null) }
    var compressImages by remember { mutableStateOf(true) }
    var deleteRequested by remember { mutableStateOf(false) }
    var linkUrl by remember { mutableStateOf("") }
    var linkLabel by remember { mutableStateOf("") }
    var aiBaseDocument by remember { mutableStateOf("") }
    var pendingExport by remember { mutableStateOf<PendingMemoExport?>(null) }
    var exportBusy by remember { mutableStateOf(false) }
    val memo = state.memo
    val title = state.titleDraft.ifBlank { memo?.title.orEmpty() }.ifBlank { "未命名笔记" }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(baseUrl, userId, memoId) { viewModel.start(baseUrl, userId, memoId) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) viewModel.persistNow() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); viewModel.persistNow() }
    }

    fun ensureEditing() {
        if (!state.editing) viewModel.beginEdit()
    }

    /** 所有插入都交给所见即所得编辑器；编辑器未就绪时明确告知，不再退回源码。 */
    fun insertMarkdown(markdown: String) {
        ensureEditing()
        if (controller.ready) {
            controller.webView?.evaluateJavascript("window.EditorBridge.setReadOnly(false);", null)
            controller.insertMarkdown(markdown)
        } else {
            viewModel.showMessage("编辑器正在加载，请稍候再插入内容。")
        }
    }

    fun openAi() {
        ensureEditing()
        aiBaseDocument = state.draft
        viewModel.clearAi()
        panel = MemoEditorPanel.AI
    }

    fun saveAndFinish() {
        controller.readMarkdown(state.draft) { current -> viewModel.onDraftChange(current); viewModel.save() }
    }

    fun leave() {
        if (!state.editing) onBack()
        else controller.readMarkdown(state.draft) { current -> viewModel.onDraftChange(current); viewModel.leaveEditor(onBack) }
    }

    BackHandler(enabled = panel == null) { leave() }

    val markdownDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val request = pendingExport
        pendingExport = null
        if (uri != null && request != null) scope.launch {
            exportBusy = true
            runCatching { exporter.write(uri, request.bytes); if (request.share) exporter.share(uri, request.mime, title) }
                .onSuccess { if (!request.share) viewModel.showMessage("Markdown 已导出到所选位置。") }
                .onFailure { viewModel.showMessage("导出失败：${it.message}") }
            exportBusy = false
        }
    }
    val htmlDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        val request = pendingExport
        pendingExport = null
        if (uri != null && request != null) scope.launch {
            exportBusy = true
            runCatching { exporter.write(uri, request.bytes); if (request.share) exporter.share(uri, request.mime, title) }
                .onSuccess { if (!request.share) viewModel.showMessage("离线 HTML 已导出，已嵌入本地资源。") }
                .onFailure { viewModel.showMessage("导出失败：${it.message}") }
            exportBusy = false
        }
    }

    fun export(format: String, share: Boolean) {
        if (exportBusy) return
        panel = null
        exportBusy = true
        val filename = MemoExportService.safeFilename(title)
        if (format == "markdown") {
            scope.launch {
                runCatching { exporter.markdown(state.fileScope, title, state.draft) }
                    .onSuccess { bytes -> pendingExport = PendingMemoExport(bytes, "text/markdown", share); markdownDocument.launch("$filename.md") }
                    .onFailure { viewModel.showMessage("导出失败：${it.message}") }
                exportBusy = false
            }
        } else {
            if (!controller.ready) { exportBusy = false; viewModel.showMessage("正文渲染器尚未就绪，暂不能生成 HTML / PDF。你仍可导出 Markdown。"); return }
            controller.exportHtml { body ->
                scope.launch {
                    runCatching { exporter.html(state.fileScope, title, body) }.onSuccess { html ->
                        if (format == "pdf") exporter.printPdf(title, html, viewModel::showMessage)
                        else { pendingExport = PendingMemoExport(html.toByteArray(), "text/html", share); htmlDocument.launch("$filename.html") }
                    }.onFailure { viewModel.showMessage("导出失败：${it.message}") }
                    exportBusy = false
                }
            }
        }
    }

    val attachments = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { viewModel.localFiles.importAttachment(state.fileScope, uri, compressImages) }
                .onSuccess { file -> insertMarkdown(file.markdown()); panel = null; viewModel.showMessage("已添加本地附件，尚未上传服务器。") }
                .onFailure { viewModel.showMessage("附件导入失败：${it.message}") }
        }
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) insertMarkdown(text) else viewModel.showMessage("语音服务没有返回识别文字。")
        }
    }

    fun launchVoice() {
        ensureEditing()
        try {
            voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "语音转文字；是否离线由系统识别服务决定")
            })
        } catch (_: ActivityNotFoundException) {
            viewModel.showMessage("此设备没有可用的系统语音识别服务。请安装支持语音识别的服务；当前不会录音或伪造转写。")
        }
    }

    /** 文字样式直接下发给 Milkdown 的命令，所见即所得，不拼 Markdown 字符串。 */
    fun style(command: String) {
        ensureEditing()
        if (!controller.ready) { viewModel.showMessage("编辑器正在加载，请稍候。"); return }
        controller.webView?.evaluateJavascript("window.EditorBridge.setReadOnly(false);", null)
        if (command.startsWith("h") && command.length == 2) {
            controller.command("heading", "level" to command.takeLast(1).toInt())
        } else {
            controller.command(command)
        }
    }

    Scaffold(containerColor = MiuixTheme.colorScheme.background, topBar = {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorIconButton("back", "返回并保留草稿", onClick = ::leave)
            Text(
                if (state.editing) "编辑笔记" else "笔记",
                Modifier.weight(1f).padding(start = 8.dp),
                fontSize = 15.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (state.editing) {
                EditorIconButton("undo", "撤销", enabled = controller.selection.canUndo) { controller.command("undo") }
                EditorIconButton("redo", "重做", enabled = controller.selection.canRedo) { controller.command("redo") }
                Button(onClick = ::saveAndFinish, enabled = !state.saving && memo != null) {
                    Text(if (state.saving) "保存中" else "完成", fontSize = 14.sp)
                }
            } else {
                EditorIconButton("share", "分享与导出", enabled = memo != null && !exportBusy) { panel = MemoEditorPanel.EXPORT }
                EditorIconButton("more", "更多笔记操作", enabled = memo != null) { panel = MemoEditorPanel.MORE }
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                when {
                    state.loading && memo == null -> Text("正在读取本机笔记…", Modifier.padding(24.dp))
                    memo == null -> Text("未找到笔记；请返回后重试。", Modifier.padding(24.dp))
                    else -> {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.editing) {
                                BasicTextField(
                                    state.titleDraft,
                                    viewModel::onTitleChange,
                                    Modifier.fillMaxWidth(),
                                    textStyle = TextStyle(fontSize = 29.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onBackground),
                                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                                    singleLine = false,
                                    decorationBox = { field ->
                                        Box {
                                            if (state.titleDraft.isBlank()) {
                                                Text("未命名笔记", fontSize = 29.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            }
                                            field()
                                        }
                                    },
                                )
                            } else {
                                Text(title, Modifier.fillMaxWidth().clickable { viewModel.beginEdit() }, fontSize = 29.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                            }
                            if (!preferences.focusMode) {
                                Text(
                                    "创建 ${formatMemoTime(memo.createdAt)} · 修改 ${formatMemoTime(memo.updatedAt)} ｜ ${state.draft.codePointCount(0, state.draft.length)} 字",
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                                val pendingSync = memo.syncState != "SYNCED"
                                Text(
                                    if (pendingSync) "等待同步" else "已同步",
                                    fontSize = 11.sp,
                                    color = if (pendingSync) NoteColors.createIcon() else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.weight(1f),
                                )
                                EditorMiniAction("outline", if (preferences.outlineCollapsed) "大纲" else "收起") {
                                    viewModel.preferences.update { it.copy(outlineCollapsed = !it.outlineCollapsed) }
                                }
                                EditorMiniAction("focus", if (preferences.focusMode) "退出专注" else "专注") {
                                    viewModel.preferences.update { it.copy(focusMode = !it.focusMode) }
                                }
                            }
                            state.statusMessage?.let { Text(it, fontSize = 11.sp, color = MiuixTheme.colorScheme.primary) }
                            if (state.draftRestored) {
                                Text("已恢复本机草稿。完成后保存，返回会继续保留。", fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
                            }
                        }
                        if (!preferences.outlineCollapsed && !preferences.focusMode) {
                            Column(
                                Modifier.fillMaxWidth().heightIn(max = 160.dp)
                                    .background(MiuixTheme.colorScheme.surfaceContainer)
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                Text("文档大纲", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                if (controller.selection.headings.isEmpty()) {
                                    Text("暂无标题，用「文字样式」里的标题命令添加。", fontSize = 12.sp)
                                }
                                controller.selection.headings.forEach { heading ->
                                    Text(
                                        heading.text.ifBlank { "未命名标题" },
                                        Modifier.fillMaxWidth()
                                            .clickable { controller.command("scrollToHeading", "position" to heading.position) }
                                            .padding(start = ((heading.level - 1).coerceAtLeast(0) * 12).dp, top = 7.dp, bottom = 7.dp),
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = if (preferences.focusMode) 0.dp else 132.dp)) {
                            MarkdownEditor(
                                state.draft,
                                viewModel::onDraftChange,
                                Modifier.fillMaxSize(),
                                readOnly = !state.editing,
                                controller = controller,
                                localFiles = viewModel.localFiles,
                                fileScope = state.fileScope,
                                fontSize = preferences.fontSize,
                                lineHeight = preferences.lineHeight,
                                focusMode = preferences.focusMode,
                                onError = { exportBusy = false; viewModel.showMessage(it) },
                                onRequestEdit = { viewModel.beginEdit() },
                                onOpenLink = { url ->
                                    if (url.startsWith("${MemoLocalFiles.LOCAL_ORIGIN}/attachments/")) {
                                        viewModel.showMessage("这是本机附件。可通过「分享与导出」把附件嵌入离线文档；服务端附件尚未上传。")
                                    } else if (url.startsWith("https://") || url.startsWith("http://") || url.startsWith("mailto:")) {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            .onFailure { viewModel.showMessage("设备没有可打开此链接的应用。") }
                                    }
                                },
                            )
                            // 空笔记时给出「开始书写或 创建思维笔记」，与小米笔记一致；有内容后自动隐藏。
                            if (state.draft.isBlank() && state.editing) {
                                Row(
                                    Modifier.align(Alignment.TopStart).padding(horizontal = 24.dp, vertical = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("开始书写或", fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    Box(
                                        Modifier.clip(CircleShape)
                                            .background(NoteColors.chipSelected())
                                            .clickable {
                                                insertMarkdown("\n```mermaid\nmindmap\n  中心主题\n    分支一\n    分支二\n```\n")
                                                viewModel.showMessage("已插入思维导图骨架。节点拖拽编排与独立思维笔记视图受移动端 Mermaid 渲染能力限制，暂未提供。")
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    ) {
                                        Text("创建思维笔记", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NoteColors.onChipSelected())
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // 底部悬浮工具药丸：顺序固定（AI、语音、手绘、待办、附件、文字样式），与 AI 输入胶囊分开。
            if (memo != null && !preferences.focusMode) {
                EditorToolPill(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onAi = ::openAi,
                    onVoice = ::launchVoice,
                    onDraw = { ensureEditing(); panel = MemoEditorPanel.DRAW },
                    onTodo = { insertMarkdown("\n- [ ] 待办事项\n") },
                    onAttach = { ensureEditing(); panel = MemoEditorPanel.ATTACH },
                    onStyle = { ensureEditing(); panel = MemoEditorPanel.STYLE },
                    onAiPrompt = { prompt ->
                        ensureEditing()
                        openAi()
                        aiBaseDocument = state.draft
                        viewModel.generateAi(prompt, controller.selection.selectedText)
                    },
                )
            }
        }
    }

    OverlayBottomSheet(show = panel != null, title = panel?.title, onDismissRequest = { panel = null }, enableNestedScroll = panel != MemoEditorPanel.DRAW) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 610.dp)
                .then(if (panel == MemoEditorPanel.DRAW) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (panel) {
                MemoEditorPanel.STYLE -> StylePanel(::style, { insertMarkdown(it); panel = null }, { panel = MemoEditorPanel.LINK }, viewModel::showMessage)
                MemoEditorPanel.LINK -> {
                    EditorInput(linkLabel, { linkLabel = it }, "链接文字（可选）")
                    EditorInput(linkUrl, { linkUrl = it }, "https://…")
                    Button(onClick = {
                        if (!Regex("^(https?://|mailto:).+", RegexOption.IGNORE_CASE).matches(linkUrl)) {
                            viewModel.showMessage("请输入 http、https 或 mailto 链接。")
                        } else {
                            insertMarkdown("[${linkLabel.ifBlank { linkUrl }.replace("]", "\\]")}](${linkUrl.replace(")", "%29")})")
                            panel = null
                        }
                    }) { Text("插入链接") }
                }
                MemoEditorPanel.AI -> AiPanel(
                    state,
                    viewModel.aiConfigured(),
                    controller.selection.selectedText,
                    onSettings = {
                        panel = null
                        if (onOpenSettings != null) onOpenSettings() else viewModel.showMessage("请返回主界面打开设置，配置 BYOK 模型。")
                    },
                    onGenerate = { prompt -> viewModel.generateAi(prompt, controller.selection.selectedText) },
                    onApply = { replace ->
                        val result = state.aiResult
                        if (result != null) {
                            if (replace && state.draft != aiBaseDocument) {
                                viewModel.showMessage("正文已发生变化，为保护内容，请重新选择文字后生成。")
                            } else {
                                ensureEditing()
                                if (replace) {
                                    controller.webView?.evaluateJavascript("window.EditorBridge.setReadOnly(false);", null)
                                    controller.command("select", "from" to controller.selection.from, "to" to controller.selection.to)
                                }
                                insertMarkdown(result)
                                panel = null
                                viewModel.clearAi()
                            }
                        }
                    },
                    onCancel = viewModel::clearAi,
                )
                MemoEditorPanel.ATTACH -> AttachmentPanel(compressImages, { compressImages = it }) { attachments.launch(arrayOf("*/*")) }
                MemoEditorPanel.DRAW -> DrawingPanel { png ->
                    scope.launch {
                        runCatching { viewModel.localFiles.saveDrawing(state.fileScope, png) }
                            .onSuccess { insertMarkdown(it.markdown()); panel = null }
                            .onFailure { viewModel.showMessage("手绘保存失败：${it.message}") }
                    }
                }
                MemoEditorPanel.HISTORY -> HistoryPanel(state.versions) { viewModel.restoreVersion(it); panel = null }
                MemoEditorPanel.TEMPLATES -> TemplatesPanel { insertMarkdown(it); panel = null }
                MemoEditorPanel.EXPORT -> {
                    Text("文件由 Android 系统选择保存位置；分享文件会先保存，再打开系统分享面板。HTML 嵌入本地图表、字体和可读取附件，可离线阅读。", fontSize = 13.sp)
                    EditorActionRow("分享 Markdown 文件", "嵌入本地图片 / 附件数据") { export("markdown", true) }
                    EditorActionRow("分享离线 HTML 文件", "保留公式与 Mermaid 图表") { export("html", true) }
                    EditorActionRow("导出 Markdown (.md)") { export("markdown", false) }
                    EditorActionRow("导出离线 HTML (.html)") { export("html", false) }
                    EditorActionRow("导出 PDF", "使用 Android 打印服务，选择「另存为 PDF」") { export("pdf", false) }
                    EditorActionRow("Word / 图片 / 公开分享链接", "查看支持情况") {
                        viewModel.showMessage("当前支持 Markdown、离线 HTML 与 Android 打印 PDF。Word、长图导出暂未实现；公开链接需要尚未确认的服务端分享协议，不会生成假链接。")
                    }
                }
                MemoEditorPanel.MORE -> {
                    EditorActionRow(if (state.editing) "继续编辑" else "编辑笔记") { viewModel.beginEdit(); panel = null }
                    EditorActionRow(if (memo?.isPinned == true) "取消置顶" else "置顶笔记") { viewModel.togglePin(); panel = null }
                    EditorActionRow("模板", "插入到当前光标") { panel = MemoEditorPanel.TEMPLATES }
                    EditorActionRow("本机历史", "查看、预览并恢复草稿") { viewModel.refreshHistory(); panel = MemoEditorPanel.HISTORY }
                    EditorActionRow("分享与导出") { panel = MemoEditorPanel.EXPORT }
                    EditorActionRow("AI 与阅读设置") {
                        panel = null
                        if (onOpenSettings != null) onOpenSettings() else viewModel.showMessage("请返回主界面打开设置。")
                    }
                    EditorActionRow("移入废纸篓") { panel = null; deleteRequested = true }
                }
                null -> Unit
            }
        }
    }
    OverlayDialog(show = state.errorMessage != null, title = "提示", summary = state.errorMessage, onDismissRequest = viewModel::clearError) {
        Button(onClick = viewModel::clearError, modifier = Modifier.fillMaxWidth()) { Text("知道了") }
    }
    OverlayDialog(
        show = state.conflict != null,
        title = "笔记存在内容冲突",
        summary = "本地草稿已保留，不会自动覆盖远端。你可以继续编辑合并，或明确采用远端版本。",
        onDismissRequest = viewModel::keepLocalDraft,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            state.remoteMarkdownOnConflict?.let { Text("远端预览：${it.take(600)}", fontSize = 13.sp) }
            Button(onClick = viewModel::keepLocalDraft) { Text("保留本地草稿") }
            Button(onClick = viewModel::useRemoteVersion, enabled = state.remoteMarkdownOnConflict != null) { Text("采用远端版本") }
        }
    }
    OverlayDialog(show = deleteRequested, title = "移入废纸篓？", summary = "笔记会移入废纸篓。本机编辑历史将保留。", onDismissRequest = { deleteRequested = false }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { deleteRequested = false }) { Text("取消") }
            Button(onClick = { deleteRequested = false; viewModel.trash(onBack) }) { Text("移入废纸篓") }
        }
    }
}

/** 底部悬浮药丸：六个工具等距排列，浮在正文之上但不贴边全宽。 */
@Composable
private fun EditorToolPill(
    modifier: Modifier = Modifier,
    onAi: () -> Unit,
    onVoice: () -> Unit,
    onDraw: () -> Unit,
    onTodo: () -> Unit,
    onAttach: () -> Unit,
    onStyle: () -> Unit,
    onAiPrompt: (String) -> Unit,
) {
    Column(
        modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AiPromptCapsule(onSubmit = onAiPrompt)
        Row(
            Modifier.fillMaxWidth()
                .shadow(3.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                Triple("ai", "AI", onAi),
                Triple("voice", "语音", onVoice),
                Triple("draw", "手绘", onDraw),
                Triple("todo", "待办", onTodo),
                Triple("attach", "附件", onAttach),
                Triple("style", "样式", onStyle),
            ).forEach { (icon, label, action) ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = action).padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MemoIcon(icon, label, Modifier.size(22.dp))
                    Text(label, fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
    }
}

/** AI 输入胶囊：星标 + 占位「总结、润色、对话…」，输入后作用于选区或整篇。 */
@Composable
private fun AiPromptCapsule(onSubmit: (String) -> Unit) {
    var prompt by remember { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth()
            .shadow(2.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MemoIcon("ai", null, Modifier.size(16.dp), MiuixTheme.colorScheme.primary)
        Box(Modifier.weight(1f)) {
            if (prompt.isEmpty()) {
                Text("总结、润色、对话…", fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            BasicTextField(
                prompt,
                { prompt = it },
                Modifier.fillMaxWidth(),
                textStyle = TextStyle(fontSize = 14.sp, color = MiuixTheme.colorScheme.onBackground),
                singleLine = true,
            )
        }
        Box(
            Modifier.clip(CircleShape)
                .background(if (prompt.isBlank()) MiuixTheme.colorScheme.surfaceContainerHigh else NoteColors.chipSelected())
                .clickable(enabled = prompt.isNotBlank()) {
                    val value = prompt.trim()
                    prompt = ""
                    onSubmit(value)
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text("发送", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EditorIconButton(icon: String, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = noteCircleIndication(inset = 8.dp),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        MemoIcon(icon, label, Modifier.size(23.dp), MiuixTheme.colorScheme.onBackground.copy(alpha = if (enabled) 1f else .28f))
    }
}

@Composable
private fun EditorMiniAction(icon: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = noteRoundedIndication(cornerRadius = 10.dp),
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MemoIcon(icon, label, Modifier.size(14.dp), MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Text(label, fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

private data class PendingMemoExport(val bytes: ByteArray, val mime: String, val share: Boolean)

private fun formatMemoTime(value: String): String = runCatching {
    DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm").withZone(ZoneId.systemDefault()).format(Instant.parse(value))
}.getOrDefault(value.take(16).replace('T', ' '))
