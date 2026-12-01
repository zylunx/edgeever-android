package dev.edgeever.mobile.feature.memo

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.edgeever.mobile.data.templates.NoteTemplates
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class MemoEditorPanel(val title: String) {
    MORE("笔记选项"), AI("AI 助手"), STYLE("文字样式与插入"), ATTACH("本地附件"), DRAW("手绘"),
    HISTORY("本机历史版本"), TEMPLATES("插入模板"), EXPORT("分享与导出"), LINK("插入链接"),
}

@Composable
internal fun EditorInput(value: String, onValueChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, minLines: Int = 1) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MiuixTheme.colorScheme.surfaceContainer).padding(14.dp)) {
        if (value.isEmpty()) Text(hint, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 15.sp)
        BasicTextField(value, onValueChange, Modifier.fillMaxWidth(), textStyle = TextStyle(color = MiuixTheme.colorScheme.onBackground, fontSize = 16.sp, lineHeight = 24.sp), minLines = minLines)
    }
}

@Composable
internal fun EditorActionRow(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 13.dp)) {
        Text(title, fontWeight = FontWeight.Medium)
        if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StylePanel(onCommand: (String) -> Unit, onInsert: (String) -> Unit, onLink: () -> Unit, onMessage: (String) -> Unit) {
    Text("选中文字后设置样式；也可直接插入结构。", fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("加粗" to "bold", "斜体" to "italic", "删除线" to "strike", "行内代码" to "inlineCode", "正文" to "paragraph", "引用" to "quote", "无序列表" to "bullet", "有序列表" to "ordered", "一级标题" to "h1", "二级标题" to "h2", "三级标题" to "h3").forEach { (label, command) ->
            Button(onClick = { onCommand(command) }) { Text(label, fontSize = 13.sp) }
        }
    }
    EditorActionRow("链接", "仅支持 http、https、mailto", onLink)
    EditorActionRow("表格", "插入可编辑 Markdown 表格") { onInsert("\n| 列一 | 列二 |\n| --- | --- |\n| 内容 | 内容 |\n") }
    EditorActionRow("代码块", "离线语法编辑") { onInsert("\n```text\n在这里输入代码\n```\n") }
    EditorActionRow("数学公式", "KaTeX 离线渲染；不支持的 LaTeX 命令会显示错误") { onInsert("\n$$\nE = mc^2\n$$\n") }
    EditorActionRow("化学方程式", "KaTeX mhchem，使用 \\ce{…}") { onInsert("\n$$\n\\ce{2H2 + O2 -> 2H2O}\n$$\n") }
    EditorActionRow("流程图 · Mermaid", "代码块和渲染结果同时保留") { onInsert("\n```mermaid\nflowchart TD\n  A[开始] --> B{判断}\n  B -->|是| C[完成]\n  B -->|否| A\n```\n") }
    EditorActionRow("思维导图", "Mermaid mindmap，可编辑层级源码") { onInsert("\n```mermaid\nmindmap\n  root((中心主题))\n    想法一\n      细节\n    想法二\n```\n") }
    EditorActionRow("时序图", "Mermaid sequenceDiagram") { onInsert("\n```mermaid\nsequenceDiagram\n  我->>笔记: 记录想法\n  笔记-->>我: 保存到本机\n```\n") }
    EditorActionRow("分隔线") { onInsert("\n\n---\n\n") }
    EditorActionRow("其他图表 / 高级排版", "查看当前能力范围") { onMessage("当前可离线渲染 KaTeX 数学/化学、Mermaid 支持的流程图/时序图/甘特图/思维图等。Draw.io、ECharts、可执行 HTML、音视频转写、完整 TeX 宏包与服务端图表暂不支持；源码会保留，不会伪造渲染结果。") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiPanel(state: MemoDetailUiState, configured: Boolean, selectedText: String, onSettings: () -> Unit, onGenerate: (String) -> Unit, onApply: (Boolean) -> Unit, onCancel: () -> Unit) {
    var prompt by remember { mutableStateOf("请润色以下内容，保持原意，直接返回 Markdown 正文。") }
    if (!configured) {
        Text("尚未配置你自己的 AI 服务。请在设置中填写兼容接口、模型和 API Key。")
        Button(onClick = onSettings) { Text("打开 AI 设置") }
        return
    }
    Text(if (selectedText.isBlank()) "将把当前正文发送到你配置的 AI 接口，需要联网。" else "将仅发送选中的 ${selectedText.codePointCount(0, selectedText.length)} 字到你配置的 AI 接口。", fontSize = 13.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("润色" to "请润色以下内容，保持原意，直接返回 Markdown 正文。", "总结" to "请总结以下内容，提取关键点，以简洁 Markdown 返回。", "续写" to "请根据以下内容继续写作，只返回新增段落的 Markdown。", "翻译" to "请把以下内容翻译成英文，保留 Markdown 结构，只返回译文。").forEach { (label, value) ->
            Button(onClick = { prompt = value }) { Text(label, fontSize = 13.sp) }
        }
    }
    EditorInput(prompt, { prompt = it }, "输入你的要求", minLines = 3)
    if (state.aiRunning) {
        Text("正在请求你的 AI 服务…")
        Button(onClick = onCancel) { Text("停止") }
    } else Button(onClick = { onGenerate(prompt) }, enabled = prompt.isNotBlank()) { Text("生成") }
    state.aiError?.let { Text(it, color = MiuixTheme.colorScheme.error) }
    state.aiResult?.let { response ->
        Text("结果预览", fontWeight = FontWeight.SemiBold)
        SelectionContainer { Text(response, modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), fontSize = 15.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onApply(false) }) { Text("插入正文") }
            if (selectedText.isNotBlank()) Button(onClick = { onApply(true) }) { Text("替换选区") }
        }
    }
}

@Composable
internal fun AttachmentPanel(compress: Boolean, onCompress: (Boolean) -> Unit, onPick: () -> Unit) {
    Text("附件仅保存在此笔记的本机目录，尚未上传到服务器。离线 HTML / Markdown 导出会嵌入可读取的本地文件。", fontSize = 14.sp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) { Text("压缩图片"); Text("最大边约 2560 像素，保留 GIF 原图", fontSize = 12.sp) }
        Switch(compress, onCompress)
    }
    Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text("从系统文件选择") }
    Text("单个附件上限 25 MB。SVG、HTML 等主动内容不在编辑器内执行；远程图片保持离线阻断。服务端附件协议确认前不会自动上传。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

@Composable
internal fun HistoryPanel(versions: List<LocalMemoVersion>, onRestore: (LocalMemoVersion) -> Unit) {
    var selected by remember(versions) { mutableStateOf<LocalMemoVersion?>(null) }
    Text("只包含此设备上保存或回溯前的快照，最多保留 40 个；不是服务端完整历史。", fontSize = 13.sp)
    if (versions.isEmpty()) Text("暂无本机历史。完成一次编辑后会自动记录。")
    selected?.let { version ->
        Text(version.title.ifBlank { "未命名笔记" }, fontWeight = FontWeight.Bold)
        SelectionContainer { Text(version.markdown.ifBlank { "（空正文）" }, modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), fontSize = 14.sp) }
        Button(onClick = { onRestore(version) }) { Text("恢复到草稿") }
        Text("恢复前会记录当前内容；点击编辑器“完成”才会提交。", fontSize = 12.sp)
    }
    versions.forEach { version ->
        EditorActionRow(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(version.createdAt)), "${version.title.ifBlank { "未命名笔记" }} · ${version.markdown.length} 字符") { selected = version }
    }
}

@Composable
internal fun TemplatesPanel(onInsert: (String) -> Unit) {
    Text("模板插入到光标处，保留现有内容。", fontSize = 13.sp)
    NoteTemplates.builtIn.forEach { template -> EditorActionRow(template.title, template.description) { onInsert("\n${template.markdown}\n") } }
}

private data class InkStroke(val points: List<Offset>, val color: Color)
@Composable
internal fun DrawingPanel(onSave: (ByteArray) -> Unit) {
    var strokes by remember { mutableStateOf(emptyList<InkStroke>()) }
    var color by remember { mutableStateOf(Color(0xff25252a)) }
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    Text("在画布上书写，插入后作为本地 PNG 图片保存。", fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        listOf(Color(0xff25252a), Color(0xffd15d39), Color(0xff3b65cd), Color(0xff398466)).forEach { choice ->
            Box(Modifier.size(if (color == choice) 32.dp else 28.dp).clip(CircleShape).background(choice).clickable { color = choice })
        }
    }
    Canvas(Modifier.fillMaxWidth().height(270.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).onSizeChanged { size = it }.pointerInput(color) {
        detectDragGestures(
            onDragStart = { offset -> strokes = strokes + InkStroke(listOf(offset), color) },
            onDrag = { change, _ -> change.consume(); if (strokes.isNotEmpty()) strokes = strokes.dropLast(1) + strokes.last().copy(points = strokes.last().points + change.position) },
        )
    }) {
        strokes.forEach { stroke ->
            if (stroke.points.size == 1) drawCircle(stroke.color, 2.5f, stroke.points.first())
            stroke.points.zipWithNext().forEach { (from, to) -> drawLine(stroke.color, from, to, strokeWidth = 5f, cap = StrokeCap.Round) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { strokes = strokes.dropLast(1) }, enabled = strokes.isNotEmpty()) { Text("撤销一笔") }
        Button(onClick = { strokes = emptyList() }, enabled = strokes.isNotEmpty()) { Text("清空") }
        Button(onClick = {
            val bitmap = Bitmap.createBitmap(1400, (1400f * size.height / size.width.coerceAtLeast(1)).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.scale(1400f / size.width.coerceAtLeast(1), 1400f / size.width.coerceAtLeast(1))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; style = Paint.Style.STROKE }
            strokes.forEach { stroke -> paint.color = stroke.color.toArgb(); stroke.points.zipWithNext().forEach { (a, b) -> canvas.drawLine(a.x, a.y, b.x, b.y, paint) } }
            val output = ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle()
            onSave(output.toByteArray())
        }, enabled = strokes.isNotEmpty()) { Text("插入") }
    }
}
