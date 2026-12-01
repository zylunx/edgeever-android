package dev.edgeever.mobile.feature.memo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Small original stroke icons, independent of the Miuix icon artifact naming changes. */
@Composable
internal fun MemoIcon(name: String, label: String?, modifier: Modifier = Modifier, tint: Color = MiuixTheme.colorScheme.onBackground) {
    val vector = remember(name) {
        val data = when (name) {
            "back" -> "M15 5 L8 12 L15 19"
            "share" -> "M12 16 L12 3 M8 7 L12 3 L16 7 M5 11 L5 20 L19 20 L19 11"
            "more" -> "M5 11 L5 13 M12 11 L12 13 M19 11 L19 13"
            "undo" -> "M8 5 L3 10 L8 15 M3 10 L14 10 Q21 10 21 17"
            "redo" -> "M16 5 L21 10 L16 15 M21 10 L10 10 Q3 10 3 17"
            "done" -> "M4 12 L9 17 L20 6"
            "ai" -> "M12 2 L14.5 9.5 L22 12 L14.5 14.5 L12 22 L9.5 14.5 L2 12 L9.5 9.5 Z"
            "voice" -> "M9 5 Q9 2 12 2 Q15 2 15 5 L15 11 Q15 14 12 14 Q9 14 9 11 Z M5 10 L5 11 Q5 18 12 18 Q19 18 19 11 L19 10 M12 18 L12 22 M8 22 L16 22"
            "draw" -> "M4 17 L3 22 L8 21 L21 8 L17 4 Z M14 7 L18 11"
            "todo" -> "M3 5 L5 7 L9 3 M12 5 L21 5 M3 13 L5 15 L9 11 M12 13 L21 13 M3 21 L5 23 L9 19 M12 21 L21 21"
            "attach" -> "M8 12 L15 5 Q20 0 23 5 Q25 8 21 12 L11 22 Q6 27 2 22 Q-1 19 3 15 L14 4 M6 18 L16 8"
            "style" -> "M4 5 L20 5 M12 5 L12 21 M8 21 L16 21 M4 5 L4 9 M20 5 L20 9"
            "outline" -> "M4 5 L20 5 M4 12 L15 12 M4 19 L18 19"
            "source" -> "M8 6 L2 12 L8 18 M16 6 L22 12 L16 18 M14 3 L10 21"
            "focus" -> "M3 8 L3 3 L8 3 M16 3 L21 3 L21 8 M21 16 L21 21 L16 21 M8 21 L3 21 L3 16 M9 12 L15 12"
            else -> "M6 12 L18 12"
        }
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = PathParser().parsePathString(data).toNodes(),
            stroke = androidx.compose.ui.graphics.SolidColor(Color.Black),
            strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
    Icon(vector, label, modifier, tint)
}
