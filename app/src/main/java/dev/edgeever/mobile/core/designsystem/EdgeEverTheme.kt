package dev.edgeever.mobile.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Design System 入口（TECH_STACK.md §4）。
 *
 * 页面不直接依赖 MIUix 细节 API；主题、颜色、字体、间距都在这里收口，
 * 升级 MIUix 或组件缺失时只改本包。
 */
@Composable
fun EdgeEverTheme(
    darkMode: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val mode = when (darkMode) {
        true -> ColorSchemeMode.Dark
        false -> ColorSchemeMode.Light
        null -> ColorSchemeMode.System
    }
    val controller = remember(mode) { ThemeController(mode) }
    MiuixTheme(controller = controller, content = content)
}

/** 间距与圆角 token，避免页面里散落魔法数字。 */
object EdgeEverSpacing {
    val xs = 4
    val s = 8
    val m = 16
    val l = 24
    val xl = 32
}
