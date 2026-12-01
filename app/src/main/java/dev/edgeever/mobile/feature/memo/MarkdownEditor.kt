package dev.edgeever.mobile.feature.memo

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import org.json.JSONTokener
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayInputStream

/** UI-thread-only bridge. The WebView receives document content, never credentials. */
class MarkdownEditorController {
    internal var webView: WebView? = null
    var ready by mutableStateOf(false)
        internal set
    var selection by mutableStateOf(EditorSelection())
        internal set
    internal var exportCallback: ((String) -> Unit)? = null
    internal var exportRequest = 0
    internal var lastObservedMarkdown: String? = null

    fun command(name: String, vararg arguments: Pair<String, Any>) {
        val payload = JSONObject().put("name", name)
        arguments.forEach { (key, value) -> payload.put(key, value) }
        webView?.evaluateJavascript("window.EditorBridge?.dispatch($payload);", null)
    }

    fun insertMarkdown(markdown: String) = command("insertMarkdown", "markdown" to markdown)
    fun insertText(text: String) = command("insertText", "text" to text)
    fun exportHtml(onResult: (String) -> Unit) {
        exportCallback = onResult
        command("export", "requestId" to ++exportRequest)
    }
    fun readMarkdown(fallback: String, onResult: (String) -> Unit) {
        val view = webView
        if (view == null || !ready) { onResult(fallback); return }
        view.evaluateJavascript("window.EditorBridge.getMarkdown();") { encoded ->
            onResult(runCatching { JSONTokener(encoded).nextValue() as? String }.getOrNull() ?: fallback)
        }
    }
}

data class EditorHeading(val position: Int, val level: Int, val text: String)
data class EditorSelection(
    val from: Int = 0,
    val to: Int = 0,
    val selectedText: String = "",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val headings: List<EditorHeading> = emptyList(),
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MarkdownEditor(
    markdown: String,
    onMarkdownChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    controller: MarkdownEditorController = remember { MarkdownEditorController() },
    localFiles: MemoLocalFiles? = null,
    fileScope: String = "",
    fontSize: Float = 17f,
    lineHeight: Float = 1.65f,
    focusMode: Boolean = false,
    onError: (String) -> Unit = {},
    onRequestEdit: () -> Unit = {},
    onOpenLink: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val currentMarkdown by rememberUpdatedState(markdown)
    val currentReadOnly by rememberUpdatedState(readOnly)
    val currentOnChange by rememberUpdatedState(onMarkdownChange)
    val currentOnError by rememberUpdatedState(onError)
    val currentOnEdit by rememberUpdatedState(onRequestEdit)
    val currentOpenLink by rememberUpdatedState(onOpenLink)
    val dark = MiuixTheme.colorScheme.background.luminance() < .5f
    val configuration = JSONObject().put("dark", dark).put("fontSize", fontSize).put("lineHeight", lineHeight).put("focus", focusMode).toString()
    val currentConfiguration by rememberUpdatedState(configuration)
    val handler = remember { Handler(Looper.getMainLooper()) }
    val webView = remember(fileScope) {
        WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = true
                blockNetworkImage = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                mediaPlaybackRequiresUserGesture = true
                setSupportMultipleWindows(false)
                setSupportZoom(false)
                builtInZoomControls = false
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            isVerticalScrollBarEnabled = true
            overScrollMode = WebView.OVER_SCROLL_NEVER
            val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(event: MotionEvent): Boolean {
                    if (currentReadOnly) currentOnEdit()
                    return false
                }
            })
            setOnTouchListener { _, event -> gestureDetector.onTouchEvent(event); false }
            addJavascriptInterface(NativeEditorBridge { message ->
                if (message.length > 16 * 1024 * 1024) return@NativeEditorBridge
                val payload = runCatching { JSONObject(message) }.getOrNull() ?: return@NativeEditorBridge
                handler.post {
                    when (payload.optString("type")) {
                        "ready" -> {
                            controller.ready = true
                            controller.lastObservedMarkdown = currentMarkdown
                            evaluateJavascript("window.EditorBridge.setContent(${JSONObject.quote(currentMarkdown)});window.EditorBridge.setReadOnly($currentReadOnly);window.EditorBridge.configure($currentConfiguration);", null)
                        }
                        "change" -> {
                            val value = payload.optString("markdown")
                            controller.lastObservedMarkdown = value
                            currentOnChange(value)
                        }
                        "selection" -> {
                            val headings = payload.optJSONArray("headings")
                            controller.selection = EditorSelection(
                                from = payload.optInt("from"), to = payload.optInt("to"),
                                selectedText = payload.optString("selectedText"),
                                canUndo = payload.optBoolean("canUndo"), canRedo = payload.optBoolean("canRedo"),
                                headings = if (headings == null) emptyList() else (0 until headings.length()).map { i ->
                                    val item = headings.getJSONObject(i)
                                    EditorHeading(item.optInt("position"), item.optInt("level", 1), item.optString("text"))
                                },
                            )
                        }
                        "export" -> if (payload.optInt("requestId") == controller.exportRequest) {
                            controller.exportCallback?.invoke(payload.optString("html"))
                            controller.exportCallback = null
                        }
                        "error" -> currentOnError(payload.optString("message", "编辑器操作失败"))
                    }
                }
            }, "EdgeEverBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.isForMainFrame && request.hasGesture()) handler.post { currentOpenLink(request.url.toString()) }
                    return true
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val uri = request.url
                    if (uri.scheme != "https" || uri.host != "editor.edgeever.local") return blocked()
                    val segments = uri.pathSegments
                    if (segments.size == 3 && segments[0] == "attachments" && localFiles != null) {
                        val file = localFiles.resolveAttachment(fileScope, segments[1], segments[2]) ?: return blocked()
                        return WebResourceResponse(file.second, null, file.first.inputStream())
                    }
                    val path = segments.joinToString("/")
                    if (path.contains("..") || !path.matches(Regex("[a-zA-Z0-9_./-]+"))) return blocked()
                    val mime = when {
                        path.endsWith(".html") -> "text/html"
                        path.endsWith(".js") -> "application/javascript"
                        path.endsWith(".css") -> "text/css"
                        path.endsWith(".woff2") -> "font/woff2"
                        path.endsWith(".woff") -> "font/woff"
                        path.endsWith(".ttf") -> "font/ttf"
                        else -> return blocked()
                    }
                    return runCatching {
                        WebResourceResponse(mime, if (mime.startsWith("font/")) null else "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"), context.assets.open("editor/$path"))
                    }.getOrElse { blocked() }
                }
            }
        }
    }
    DisposableEffect(webView) {
        controller.webView = webView
        onDispose {
            controller.ready = false
            controller.webView = null
            controller.exportCallback = null
            webView.removeJavascriptInterface("EdgeEverBridge")
            webView.stopLoading()
            webView.destroy()
        }
    }
    AndroidView(modifier = modifier, factory = { webView }, update = { view ->
        if (view.url == null) view.loadUrl("${MemoLocalFiles.LOCAL_ORIGIN}/index.html")
        else if (controller.ready) {
            val contentUpdate = if (controller.lastObservedMarkdown != markdown) {
                controller.lastObservedMarkdown = markdown
                "window.EditorBridge.setContent(${JSONObject.quote(markdown)});"
            } else ""
            view.evaluateJavascript("${contentUpdate}window.EditorBridge.setReadOnly($readOnly);window.EditorBridge.configure($configuration);", null)
        }
    })
}

private class NativeEditorBridge(private val onMessage: (String) -> Unit) {
    @JavascriptInterface fun postMessage(message: String) = onMessage(message)
}
private fun blocked() = WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
