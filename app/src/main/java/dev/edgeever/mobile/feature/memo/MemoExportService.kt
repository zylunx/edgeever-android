package dev.edgeever.mobile.feature.memo

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Uses the Storage Access Framework and Android printing; no storage permission/provider needed. */
class MemoExportService(private val context: Context, private val files: MemoLocalFiles) {
    suspend fun markdown(scope: String, title: String, content: String): ByteArray = withContext(Dispatchers.IO) {
        val portable = files.portableContent(scope, content)
        ("# ${title.ifBlank { "未命名笔记" }}\n\n" + portable).toByteArray()
    }
    suspend fun html(scope: String, title: String, body: String): String = withContext(Dispatchers.IO) {
        var css = context.assets.open("editor/editor.css").bufferedReader().use { it.readText() }
        css = Regex("url\\((?:[\"']?)(?:\\./)?(fonts/[^)\"']+)(?:[\"']?)\\)").replace(css) { match ->
            val path = match.groupValues[1]
            val bytes = runCatching { context.assets.open("editor/$path").use { it.readBytes() } }.getOrNull()
            if (bytes == null) "url()" else "url(data:font/woff2;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)})"
        }
        val safeTitle = escapeHtml(title.ifBlank { "未命名笔记" })
        val portable = files.portableContent(scope, body)
        """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:;"><title>$safeTitle</title><style>$css
            body{margin:0 auto;padding:32px 24px;max-width:820px;font:17px/1.7 system-ui,sans-serif;color:#202124;background:#fff;overflow-wrap:anywhere}h1{line-height:1.25}pre{white-space:pre-wrap;overflow-wrap:anywhere;background:#f3f4f6;padding:16px;border-radius:12px}img,svg{max-width:100%;height:auto}table{border-collapse:collapse;width:100%}td,th{border:1px solid #d4d4d8;padding:8px}.edgeever-diagram{break-inside:avoid}.katex-display{overflow-x:auto}a{color:#3154bd}@media print{body{padding:0;font-size:12pt}pre,blockquote{break-inside:avoid}}
            </style></head><body><h1>$safeTitle</h1><article>$portable</article></body></html>""".trimIndent()
    }
    suspend fun write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("系统没有提供可写文件")
    }
    fun share(uri: Uri, mime: String, title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, title)
            clipData = ClipData.newUri(context.contentResolver, title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享笔记"))
    }
    fun printPdf(title: String, html: String, onError: (String) -> Unit) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (manager == null) { onError("此设备未提供 Android 打印服务，暂不能导出 PDF；可先导出离线 HTML"); return }
        val view = WebView(context)
        view.settings.javaScriptEnabled = false
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.blockNetworkLoads = true
        view.webViewClient = object : WebViewClient() {
            var submitted = false
            override fun onPageFinished(webView: WebView, url: String?) {
                if (submitted) return
                submitted = true
                runCatching {
                    manager.print(title.ifBlank { "未命名笔记" }, webView.createPrintDocumentAdapter(title), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
                }.onFailure { onError("打印服务启动失败：${it.message}"); webView.destroy() }
                // Android's print adapter keeps this WebView alive for the duration of the print job.
            }
        }
        view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
    companion object {
        fun safeFilename(title: String): String = title.ifBlank { "未命名笔记" }.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_").take(80)
        private fun escapeHtml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}
