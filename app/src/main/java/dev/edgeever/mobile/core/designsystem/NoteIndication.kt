package dev.edgeever.mobile.core.designsystem

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 点按反馈：只覆盖元素自身范围的圆角叠加。
 *
 * Miuix 自带的 `MiuixIndication` 用 `drawRect` 铺满整个可点击区域，
 * 给图标套 44dp 触控区时色块会明显超出图形。这里改成按圆角裁剪的叠加层，
 * 并支持指定内缩，让反馈贴合图标/文字本身。
 *
 * @param cornerRadius 叠加层圆角；给到尺寸一半即为圆形。
 * @param inset 叠加层相对可点击区域的内缩，用于让反馈小于触控区。
 */
class NoteIndication(
    private val color: Color,
    private val pressAlpha: Float = 1f,
    private val cornerRadius: Dp = 12.dp,
    private val inset: Dp = 0.dp,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        NoteIndicationNode(interactionSource, color, pressAlpha, cornerRadius, inset)

    override fun equals(other: Any?): Boolean =
        other is NoteIndication && other.color == color && other.pressAlpha == pressAlpha &&
            other.cornerRadius == cornerRadius && other.inset == inset

    override fun hashCode(): Int {
        var result = color.hashCode()
        result = 31 * result + pressAlpha.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + inset.hashCode()
        return result
    }

    private class NoteIndicationNode(
        private val interactionSource: InteractionSource,
        private val color: Color,
        private val pressAlpha: Float,
        private val cornerRadius: Dp,
        private val inset: Dp,
    ) : Modifier.Node(), DrawModifierNode {
        private var pressed by mutableStateOf(false)

        override fun onAttach() {
            coroutineScope.launch {
                interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> pressed = true
                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            if (pressed && pressAlpha > 0f) {
                val insetPx = inset.toPx()
                val radiusPx = cornerRadius.toPx()
                val width = (size.width - insetPx * 2).coerceAtLeast(0f)
                val height = (size.height - insetPx * 2).coerceAtLeast(0f)
                if (width > 0f && height > 0f) {
                    clipRect(insetPx, insetPx, insetPx + width, insetPx + height) {
                        drawRoundRect(
                            color = color.copy(alpha = color.alpha * pressAlpha),
                            topLeft = androidx.compose.ui.geometry.Offset(insetPx, insetPx),
                            size = Size(width, height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                radiusPx.coerceAtMost(width / 2f),
                                radiusPx.coerceAtMost(height / 2f),
                            ),
                        )
                    }
                }
            }
            drawContent()
        }
    }
}

/** 圆形点按反馈，内缩到图标本身大小；用于各种图标按钮。 */
@Composable
fun noteCircleIndication(inset: Dp = 6.dp): NoteIndication {
    val color = NoteColors.pressOverlay()
    return remember(color, inset) {
        NoteIndication(color = color, cornerRadius = 100.dp, inset = inset)
    }
}

/** 圆角点按反馈，用于文字胶囊、列表行。 */
@Composable
fun noteRoundedIndication(cornerRadius: Dp = 12.dp, inset: Dp = 0.dp): NoteIndication {
    val color = NoteColors.pressOverlay()
    return remember(color, cornerRadius, inset) {
        NoteIndication(color = color, cornerRadius = cornerRadius, inset = inset)
    }
}

/**
 * 标准图标按钮：44dp 触控区，点按反馈内缩成贴合图标的圆形。
 *
 * Miuix 的 IconButton 没暴露 indication，且默认反馈是铺满触控区的矩形，
 * 所以这里直接基于 clickable 自绘，保证明暗两种模式下反馈都不溢出图形。
 */
@Composable
fun NoteIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = noteCircleIndication(inset = 9.dp),
                onClick = onClick,
            ),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { content() }
}
