package dev.edgeever.mobile.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun NoteRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: String = "›",
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(CardDefaults.CornerRadius)).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (trailing.isNotEmpty()) Text(trailing, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
fun NoteChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp), contentAlignment = Alignment.Center,
    ) {
        Text(
            label, Modifier.background(if (selected) NoteColors.chipSelected() else NoteColors.chipUnselected(), CircleShape)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 14.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) NoteColors.onChipSelected() else MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun NoteState(title: String, description: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Card(colors = CardDefaults.defaultColors(color = NoteColors.card().copy(alpha = 0.88f))) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("◇", fontSize = 28.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(description, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Button(onClick = onAction) { Text(action) }
            }
        }
    }
}

@Composable
fun NoteMessage(message: String?, onDismiss: () -> Unit) {
    if (message == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(NoteColors.card())
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            message,
            Modifier.weight(1f),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            maxLines = 3,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        TextButton(onClick = onDismiss, text = "知道了", minWidth = 64.dp, minHeight = 36.dp)
    }
}

@Composable
fun NoteInputDialog(
    title: String,
    initial: String = "",
    label: String = "名称",
    summary: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(title, initial) { mutableStateOf(initial) }
    OverlayDialog(show = true, title = title, summary = summary, onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(value = value, onValueChange = { value = it }, label = label)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank(), modifier = Modifier.weight(1f)) { Text("确定") }
            }
        }
    }
}

@Composable
fun NoteConfirmDialog(title: String, summary: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    OverlayDialog(show = true, title = title, summary = summary, onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(onClick = onConfirm, modifier = Modifier.weight(1f)) { Text(action) }
        }
    }
}

@Composable
fun NoteChoiceDialog(title: String, choices: List<String>, onDismiss: () -> Unit, onChoose: (Int) -> Unit) {
    OverlayDialog(show = true, title = title, onDismissRequest = onDismiss) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            choices.forEachIndexed { index, choice -> NoteRow(choice, trailing = "") { onChoose(index) } }
        }
    }
}
