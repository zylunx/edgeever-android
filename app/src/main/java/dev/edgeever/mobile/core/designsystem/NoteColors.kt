package dev.edgeever.mobile.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Semantic theme roles, shared by phone, tablet and editor chrome. */
object NoteColors {
    @Composable fun isDark(): Boolean = MiuixTheme.colorScheme.background.luminance() < 0.5f
    /** 页面底：比卡片更暗一档，让卡片浮起来（提示词 §2 要求的层次）。 */
    @Composable fun pageBackground(): Color = MiuixTheme.colorScheme.background
    /** 卡片：浅色近白 / 深色略亮的表面，与页面底区分。 */
    @Composable fun card(): Color = MiuixTheme.colorScheme.surface
    /** 页面底与卡片确实同色时的兜底：按明暗微调，保证卡片可见。 */
    @Composable fun pageBackgroundTinted(): Color =
        if (isDark()) pageBackground().lift(0.03f) else pageBackground().darken(0.035f)
    @Composable fun field(): Color = MiuixTheme.colorScheme.surfaceContainerHigh
    @Composable fun chipUnselected(): Color = MiuixTheme.colorScheme.surfaceContainer
    @Composable fun chipSelected(): Color = MiuixTheme.colorScheme.primaryContainer
    @Composable fun createIcon(): Color = MiuixTheme.colorScheme.primary
    @Composable fun onChipSelected(): Color = MiuixTheme.colorScheme.onPrimaryContainer
    @Composable fun tag(index: Int): Color = when (Math.floorMod(index, 5)) {
        0 -> MiuixTheme.colorScheme.primary
        1 -> MiuixTheme.colorScheme.secondary
        2 -> MiuixTheme.colorScheme.onTertiaryContainer
        3 -> MiuixTheme.colorScheme.error
        else -> MiuixTheme.colorScheme.onSurfaceVariantActions
    }
}

/** 向白/黑混合，用来在缺少中间色时拉开层次；不引入新配色。 */
private fun Color.lift(amount: Float): Color = lerp(this, Color.White, amount)
private fun Color.darken(amount: Float): Color = lerp(this, Color.Black, amount)
