package dev.edgeever.mobile.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Mic
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.LocalContentColor

/**
 * 单一图标入口。
 *
 * Miuix 0.9.5 起旧 `miuix-icons` 的 `MiuixIcons.xxx` 改为可变字重符号
 * `MiuixIcons.Symbol.xxx`（VariableSymbol），需经 rememberSymbolPainter 渲染。
 * 页面统一从这里取图标，避免各自拼 painter。
 */
internal object NoteIcons {
    val Back get() = MiuixIcons.Symbol.Back
    val Search get() = MiuixIcons.Symbol.Search
    val Settings get() = MiuixIcons.Symbol.Settings
    val Refresh get() = MiuixIcons.Symbol.Refresh
    val Pin get() = MiuixIcons.Symbol.Pin
    val Folder get() = MiuixIcons.Symbol.Folder
    val Close get() = MiuixIcons.Symbol.Close1
    val ExpandLess get() = MiuixIcons.Symbol.ExpandLess
    val ExpandMore get() = MiuixIcons.Symbol.ExpandMore1
    val Add get() = MiuixIcons.Symbol.Add
    val Link get() = MiuixIcons.Symbol.Link
    val Mic get() = MiuixIcons.Symbol.Mic
    val More get() = MiuixIcons.Symbol.More
    val Delete get() = MiuixIcons.Symbol.Delete
}

/**
 * 用 Miuix 符号渲染图标；[size] 是符号基准尺寸，布局尺寸仍由 modifier 决定。
 *
 * tint 默认取主题的 LocalContentColor：`Color.Unspecified` 会让符号退回黑色，
 * 在深色模式下几乎看不见，所以这里不给 Unspecified 的机会。
 */
@Composable
fun NoteIcon(
    symbol: VariableSymbol,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 24.dp,
) {
    Icon(
        painter = rememberSymbolPainter(symbol, defaultSize = size),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint,
    )
}
