package dev.edgeever.mobile.core.designsystem

import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.IconButton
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
 * 半透明柔光玻璃 + 适度模糊 + 极轻投影；左右留统一外边距，底部安全区由宿主负责。
 * 不依赖 runtime shader，因此在任何设备上都稳定可见。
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
    val surface = MiuixTheme.colorScheme.surface
    val glass = surface.copy(alpha = if (dark) 0.86f else 0.80f)
    val base = if (backdrop != null) {
        Modifier.drawBackdrop(backdrop, shape = { CircleShape }, effects = { blur(20.dp.toPx()) })
    } else {
        Modifier
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth(0.66f)
                .height(FloatingBarHeight)
                .shadow(3.dp, CircleShape, clip = false)
                .then(base)
                .clip(CircleShape)
                .background(glass, CircleShape)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            IconButton(onClick = onAttachment, modifier = Modifier.size(48.dp)) {
                NoteIcon(NoteIcons.Link, "添加附件", Modifier.size(23.dp), size = 23.dp)
            }
            IconButton(onClick = onVoice, modifier = Modifier.size(48.dp)) {
                NoteIcon(
                    NoteIcons.Mic,
                    "语音笔记",
                    Modifier.size(23.dp),
                    tint = MiuixTheme.colorScheme.error,
                    size = 23.dp,
                )
            }
            IconButton(
                onClick = onCreate,
                modifier = Modifier.size(48.dp).clip(CircleShape).background(NoteColors.chipSelected()),
            ) {
                NoteIcon(
                    NoteIcons.Add,
                    "新建笔记",
                    Modifier.size(24.dp),
                    tint = NoteColors.onChipSelected(),
                    size = 24.dp,
                )
            }
        }
    }
}
