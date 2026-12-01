package dev.edgeever.mobile.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

/** The only seed color. All surfaces and controls resolve semantic Miuix palette roles. */
private val NotesWarmYellow = Color(0xFFFFC629)

@Composable
fun EdgeEverTheme(darkMode: Boolean? = null, content: @Composable () -> Unit) {
    val mode = when (darkMode) {
        true -> ColorSchemeMode.MonetDark
        false -> ColorSchemeMode.MonetLight
        null -> ColorSchemeMode.MonetSystem
    }
    val controller = remember(mode) {
        ThemeController(colorSchemeMode = mode, keyColor = NotesWarmYellow, paletteStyle = ThemePaletteStyle.TonalSpot)
    }
    MiuixTheme(controller = controller, content = content)
}

object EdgeEverSpacing {
    const val xs = 4
    const val s = 8
    const val m = 16
    const val l = 24
    const val xl = 32
    const val page = 16
    const val gap = 12
}
