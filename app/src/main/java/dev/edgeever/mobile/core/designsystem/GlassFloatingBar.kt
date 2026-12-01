package dev.edgeever.mobile.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 底部悬浮操作条高度（提示词 §4：圆角药丸、不贴边全宽）。 */
internal val FloatingBarHeight = 64.dp

/** 悬浮条占位高度：首页列表底部留白按它计算，避免遮挡最后一行卡片。 */
internal val CreateButtonSize = FloatingBarHeight

/**
 * 提示词 §4 的底部悬浮操作条：附件 / 语音（红色强调）/ 新建。
 *
 * 用 Miuix 官方 [GlassFloatingToolbar]：真背景采样 + 高斯模糊 + 玻璃材质 + 边缘高光，
 * 不再是"半透明色块"。runtime shader 不可用时由组件自身回退成实色，不会消失。
 */
@Composable
internal fun GlassFloatingBar(
    backdrop: Backdrop?,
    onAttachment: () -> Unit,
    onVoice: () -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = NoteColors.isDark()
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        GlassFloatingToolbar(
            modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(0.66f),
            backdrop = backdrop,
            cornerRadius = FloatingBarHeight / 2,
            // 提高透明度让玻璃更通透；模糊已经把背后文字糊掉，不会显得脏。
            surfaceAlpha = if (dark) 0.78f else 0.72f,
            material = GlassMaterials.puredThinGlass(dark),
            shadow = top.yukonga.miuix.kmp.material.GlassShadows.Regular,
        ) {
            Row(
                Modifier.fillMaxWidth().height(FloatingBarHeight).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                BarIconButton(onClick = onAttachment) {
                    NoteIcon(NoteIcons.Link, "添加附件", Modifier.size(23.dp), size = 23.dp)
                }
                BarIconButton(onClick = onVoice) {
                    NoteIcon(
                        NoteIcons.Mic,
                        "语音笔记",
                        Modifier.size(23.dp),
                        tint = MiuixTheme.colorScheme.error,
                        size = 23.dp,
                    )
                }
                BarIconButton(onClick = onCreate) {
                    NoteIcon(NoteIcons.Add, "新建笔记", Modifier.size(24.dp), size = 24.dp)
                }
            }
        }
    }
}

/** 药丸内的图标按钮：点按反馈贴合图标本身，不铺满 48dp 触控区。 */
@Composable
private fun BarIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = noteCircleIndication(inset = 11.dp),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}
