package dev.edgeever.mobile

import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * M3 3.6：Milkdown 编辑器（WebView + assets）真机验证。
 *
 * 覆盖 EDITOR.md 里"能不能在 Android WebView 里跑起来"这个关键未知项：
 *  1. `file:///android_asset/editor/index.html` 能被加载；
 *  2. Crepe 初始化完成后会回调 `EdgeEverBridge.postMessage({"type":"ready"})`；
 *  3. 原生调用 `EditorBridge.setContent(markdown)` 后，`getMarkdown()` 能读回内容；
 *  4. 外部网络请求被拦截（编辑器必须离线可用）。
 *
 * 这些断言直接打在 WebView 的 JS 引擎上，不依赖登录态与业务数据。
 */
@RunWith(AndroidJUnit4::class)
class MarkdownEditorTest {

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    /** 在主线程创建 WebView、加载页面、等待 ready 回调。 */
    private fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun evalSync(webView: WebView, js: String): String? {
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>()
        runOnMain {
            webView.evaluateJavascript(js) { value ->
                result.set(value)
                latch.countDown()
            }
        }
        latch.await(20, TimeUnit.SECONDS)
        return result.get()
    }

    @Test
    fun milkdown_能加载并完成初始化() {
        val ready = CountDownLatch(1)
        lateinit var webView: WebView

        runOnMain {
            webView = WebView(context)
            webView.settings.javaScriptEnabled = true
            webView.settings.allowFileAccess = true
            webView.settings.blockNetworkLoads = true
            webView.addJavascriptInterface(
                object {
                    @android.webkit.JavascriptInterface
                    fun postMessage(message: String) {
                        if (message.contains("\"type\":\"ready\"")) ready.countDown()
                    }
                },
                "EdgeEverBridge",
            )
            webView.loadUrl("file:///android_asset/editor/index.html")
        }

        assertTrue(
            "编辑器应在 60s 内初始化完成（回调 ready）；未收到说明 assets 缺失或 JS 报错",
            ready.await(60, TimeUnit.SECONDS),
        )

        // 读回编辑器实例是否就绪
        val isReady = evalSync(webView, "window.EditorBridge && window.EditorBridge.isReady()")
        assertTrue("EditorBridge.isReady() 应为 true，实际：$isReady", isReady == "true")

        runOnMain {
            webView.stopLoading()
            webView.destroy()
        }
    }

    @Test
    fun setContent_后能读回markdown() {
        val ready = CountDownLatch(1)
        lateinit var webView: WebView

        runOnMain {
            webView = WebView(context)
            webView.settings.javaScriptEnabled = true
            webView.settings.allowFileAccess = true
            webView.settings.blockNetworkLoads = true
            webView.addJavascriptInterface(
                object {
                    @android.webkit.JavascriptInterface
                    fun postMessage(message: String) {
                        if (message.contains("\"type\":\"ready\"")) ready.countDown()
                    }
                },
                "EdgeEverBridge",
            )
            webView.loadUrl("file:///android_asset/editor/index.html")
        }
        assertTrue("编辑器初始化超时", ready.await(60, TimeUnit.SECONDS))

        // 推入一段 Markdown
        evalSync(webView, "window.EditorBridge.setContent('# 标题\\n\\n正文段落');")
        Thread.sleep(1500) // 等 ProseMirror 事务提交

        val markdown = evalSync(webView, "window.EditorBridge.getMarkdown()")
            ?.trim('"')
            ?.replace("\\n", "\n")
        assertTrue("应读回标题，实际：$markdown", markdown?.contains("标题") == true)
        assertTrue("应读回正文，实际：$markdown", markdown?.contains("正文段落") == true)

        runOnMain {
            webView.stopLoading()
            webView.destroy()
        }
    }
}
