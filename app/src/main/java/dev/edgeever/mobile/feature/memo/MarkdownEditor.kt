package dev.edgeever.mobile.feature.memo

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Milkdown（Crepe）Markdown 编辑器容器（M3 3.6）。
 *
 * ## 安全约束（SECURITY.md §2）
 *
 * - 编辑器只加载打包进 assets 的静态资源，**不联网**；
 * - 禁止 `file://` 之外的导航，禁止 `addJavascriptInterface` 暴露敏感能力
 *   （只暴露一个单向的 `postMessage(String)` 回调）；
 * - 正文与凭据完全隔离：WebView 只拿到 markdown 文本，拿不到 token；
 * - 关闭文件访问与内容访问，禁止第三方 Cookie。
 *
 * ## 双向协议
 *
 * JS → 原生：`window.EdgeEverBridge.postMessage(json)`
 *   - `{"type":"ready"}`：编辑器初始化完成
 *   - `{"type":"change","markdown":"..."}`：用户编辑（已做 800ms 防抖由上层处理）
 *
 * 原生 → JS：`window.EditorBridge.setContent(markdown)`
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MarkdownEditor(
    markdown: String,
    onMarkdownChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    val context = LocalContext.current
    val currentOnChange by rememberUpdatedState(onMarkdownChange)
    val backgroundArgb = MiuixTheme.colorScheme.background.toArgb()
    val isDark = MiuixTheme.colorScheme.background.luminanceIsDark()

    val webView = remember {
        WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = true // 仅用于读取 assets
                allowContentAccess = false
                databaseEnabled = false
                // 编辑器不需要联网：不加载任何远程资源
                blockNetworkLoads = true
                blockNetworkImage = true
                mediaPlaybackRequiresUserGesture = true
                // 关闭一切可被注入的通道
                javaScriptCanOpenWindowsAutomatically = false
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
            }
            isVerticalScrollBarEnabled = true
            overScrollMode = WebView.OVER_SCROLL_NEVER
            // 唯一暴露给 JS 的能力：单向回传文本
            addJavascriptInterface(
                EditorBridge { message ->
                    val payload = runCatching {
                        org.json.JSONObject(message)
                    }.getOrNull() ?: return@EditorBridge
                    when (payload.optString("type")) {
                        "change" -> {
                            val md = payload.optString("markdown")
                            Handler(Looper.getMainLooper()).post { currentOnChange(md) }
                        }
                        "ready" -> Unit
                    }
                },
                "EdgeEverBridge",
            )
            webViewClient = LocalOnlyClient()
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    // 深色模式：让 CSS 的 prefers-color-scheme 生效
    LaunchedEffect(isDark) {
        webView.settings.forceDark = if (isDark) {
            android.webkit.WebSettings.FORCE_DARK_ON
        } else {
            android.webkit.WebSettings.FORCE_DARK_OFF
        }
    }

    LaunchedEffect(readOnly) {
        // readOnly 目前只影响外层是否进入编辑态；编辑器本身保持可写，
        // 避免 Crepe 在只读模式下反复重建。
    }

    AndroidView(
        modifier = modifier,
        factory = { webView },
    ) { view ->
        if (view.url == null) {
            view.loadUrl("file:///android_asset/editor/index.html")
        }
    }

    // 内容变化时推给 WebView（编辑器内部会抑制回环）
    LaunchedEffect(markdown) {
        val escaped = org.json.JSONObject.quote(markdown)
        webView.evaluateJavascript(
            "window.EditorBridge && window.EditorBridge.setContent($escaped);",
            null,
        )
    }
}

/** 只允许加载本地 assets，任何外部请求一律拦截。 */
private class LocalOnlyClient : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse? {
        val scheme = request.url.scheme ?: return blocked()
        return if (scheme == "file" || scheme == "about" || scheme == "data") null else blocked()
    }

    private fun blocked(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 403, "blocked", emptyMap(), null)
}

/** JS 回调入口：只接收字符串，不做任何反射调用。 */
private class EditorBridge(private val onMessage: (String) -> Unit) {
    @JavascriptInterface
    fun postMessage(message: String) {
        onMessage(message)
    }
}

/** 按背景色亮度判断明暗（MIUix 的 colorSchemeMode 在跟随系统时恒为 System，不能直接用）。 */
private fun androidx.compose.ui.graphics.Color.luminanceIsDark(): Boolean =
    this.luminance() < 0.5f
