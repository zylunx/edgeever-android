package dev.edgeever.mobile.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 底部悬浮操作条高度（提示词 §4：圆角药丸、不贴边全宽）。 */
internal val FloatingBarHeight = 64.dp

/** 悬浮条占位高度：首页列表底部留白按它计算，避免遮挡最后一行卡片。 */
internal val CreateButtonSize = FloatingBarHeight

/**
 * 提示词 §4 的底部悬浮操作条：附件 / 语音（红色强调）/ 新建。
 *
 * 半透明柔光玻璃 + 模糊 + 极轻投影；左右留统一外边距，底部安全区由宿主负责。
 * 底色取比卡片再亮一档并加细描边，明暗两种模式下都能从背景里浮出来。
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
    val glass = NoteColors.card().let { if (dark) lerp(it, Color.White, 0.10f) else it }
    val border = NoteColors.cardBorder()
    // 不做背景采样：悬浮条下面的卡片文字会透出来，显得脏。改用实色 + 投影。
    val blurModifier = Modifier
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth(0.66f)
                .height(FloatingBarHeight)
                .shadow(6.dp, CircleShape, clip = false)
                .then(blurModifier)
                .clip(CircleShape)
                .background(glass, CircleShape)
                .border(1.dp, border, CircleShape)
                .padding(horizontal = 10.dp),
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
