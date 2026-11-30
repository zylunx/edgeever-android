package dev.edgeever.mobile.core.designsystem

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShape

internal val CreateButtonSize = 56.dp

/** A single action, not a navigation bar. */
@Composable
internal fun GlassCreateButton(
    backdrop: Backdrop,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = NoteColors.isDark()
    GlassIconButton(
        onClick = onClick,
        modifier = modifier,
        backdrop = backdrop,
        size = CreateButtonSize,
        shape = GlassShape(cornerRadius = CreateButtonSize / 2, smoothing = 0.6f),
        material = if (dark) GlassMaterials.PuredThinGlassDark else GlassMaterials.PuredThinGlassLight,
    ) {
        Icon(MiuixIcons.Add, "新建笔记", Modifier.size(24.dp), tint = NoteColors.createIcon())
    }
}
