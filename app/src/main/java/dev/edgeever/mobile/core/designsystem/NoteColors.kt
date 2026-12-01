package dev.edgeever.mobile.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 语义色。所有页面只从这里取色，明暗两套层次都由这里保证。
 *
 * 关键约束：Miuix 的 Monet 深色方案里 `background` 与 `surface` 极其接近，
 * 直接用会让卡片和页面底融成一片。所以这里显式拉开三档：
 * 页面底 < 卡片 < 输入框/浮层。
 */
object NoteColors {
    @Composable fun isDark(): Boolean = MiuixTheme.colorScheme.background.luminance() < 0.5f

    /** 页面底：深色下压暗、浅色下压灰，保证卡片一定浮起来。 */
    @Composable fun pageBackground(): Color {
        val base = MiuixTheme.colorScheme.background
        // 深色不要压成纯黑：留一点底色，卡片才有"浮在纸上"的感觉而不是贴在黑洞里。
        return if (isDark()) lerp(base, Color.Black, 0.22f) else lerp(base, Color.Black, 0.03f)
    }

    /** 卡片：比页面底亮一档，深色下额外提亮，避免与背景同色。 */
    @Composable fun card(): Color {
        val surface = MiuixTheme.colorScheme.surface
        return if (isDark()) lerp(surface, Color.White, 0.08f) else surface
    }

    /** 输入框 / 搜索框：再亮一档，和卡片区分开。 */
    @Composable fun field(): Color {
        val surface = MiuixTheme.colorScheme.surfaceContainerHigh
        return if (isDark()) lerp(surface, Color.White, 0.06f) else surface
    }

    /** 未选中胶囊。 */
    @Composable fun chipUnselected(): Color = field()

    @Composable fun chipSelected(): Color = MiuixTheme.colorScheme.primaryContainer
    @Composable fun createIcon(): Color = MiuixTheme.colorScheme.primary
    @Composable fun onChipSelected(): Color = MiuixTheme.colorScheme.onPrimaryContainer

    /** 卡片描边：深色下必须有，否则低对比度的卡片边缘会消失。 */
    @Composable fun cardBorder(): Color =
        if (isDark()) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.045f)

    /** 点按反馈：圆形柔和叠加，明暗都清晰但不刺眼。 */
    @Composable fun pressOverlay(): Color =
        MiuixTheme.colorScheme.onBackground.copy(alpha = if (isDark()) 0.12f else 0.07f)

    @Composable fun tag(index: Int): Color = when (Math.floorMod(index, 5)) {
        0 -> MiuixTheme.colorScheme.primary
        1 -> MiuixTheme.colorScheme.secondary
        2 -> MiuixTheme.colorScheme.onTertiaryContainer
        3 -> MiuixTheme.colorScheme.error
        else -> MiuixTheme.colorScheme.onSurfaceVariantActions
    }
}
