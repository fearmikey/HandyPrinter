package com.fearmikey.handyprinter.ui.common

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.fearmikey.handyprinter.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null || action != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        IconBadge(icon, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    action?.invoke()
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

/** An icon on a tinted circle, used as a section / list leading graphic. */
@Composable
fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    container: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
) {
    Box(
        modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = tint)
    }
}

/** Small pill with a colored dot, for printer / job states. */
@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/** Centered illustration + text + optional action for empty / first-run screens. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconBadge(
            icon,
            size = 112.dp,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            container = MaterialTheme.colorScheme.primaryContainer,
        )
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            action()
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String = stringResource(R.string.action_ok),
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: ImageVector? = null,
    /** Irreversible action (stop, delete): confirm button in the error color. */
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = icon?.let { { Icon(it, null, tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary) } },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(); onDismiss() },
                colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                else ButtonDefaults.textButtonColors(),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The typed value if it is a number inside [range], else null (out of range is shown, never clamped silently). */
fun parseInRange(text: String, range: IntRange): Int? = text.trim().toIntOrNull()?.takeIf { it in range }

/** Number entry with a slider, used for temperatures and fan speeds. */
@Composable
fun ValueDialog(
    title: String,
    initial: Int,
    range: IntRange,
    step: Int,
    unit: String,
    onConfirm: (Int) -> Unit,
    /** One-tap values (label to value) shown as chips above the field. */
    presets: List<Pair<String, Int>> = emptyList(),
    onDismiss: () -> Unit,
) {
    var value by remember { mutableFloatStateOf(initial.coerceIn(range).toFloat()) }
    var text by remember { mutableStateOf(initial.coerceIn(range).toString()) }
    val typed = parseInRange(text, range)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (presets.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { (label, v) ->
                            val c = v.coerceIn(range)
                            FilterChip(
                                selected = text.toIntOrNull() == c,
                                onClick = { value = c.toFloat(); text = c.toString() },
                                label = { Text(stringResource(R.string.common_preset_value, label, c, unit)) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { s ->
                        text = s.filter { it.isDigit() }.take(3)
                        parseInRange(text, range)?.let { value = it.toFloat() }
                    },
                    suffix = { Text(unit) },
                    isError = typed == null,
                    supportingText = { Text(stringResource(R.string.common_allowed_range, range.first, range.last, unit)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                val steps = ((range.last - range.first) / step - 1).coerceAtLeast(0)
                Slider(
                    value = value,
                    onValueChange = {
                        value = it
                        text = it.roundToInt().toString()
                    },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    steps = steps,
                )
                Row {
                    TextButton(onClick = { value = range.first.toFloat(); text = range.first.toString() }) {
                        Text(stringResource(if (range.first == 0) R.string.value_off else R.string.value_min))
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { value = range.last.toFloat(); text = range.last.toString() }) { Text(stringResource(R.string.value_max)) }
                }
            }
        },
        confirmButton = {
            // Disabled while the field is empty or out of range: typing 999 must not quietly send the maximum.
            TextButton(enabled = typed != null, onClick = {
                typed?.let(onConfirm)
                onDismiss()
            }) { Text(stringResource(R.string.action_set)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** File size with a binary-scaled unit from string resources ("1.5 MB"). */
fun formatBytes(res: Resources, bytes: Long): String = when {
    bytes >= 1L shl 30 -> res.getString(R.string.unit_gigabytes, bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> res.getString(R.string.unit_megabytes, bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> res.getString(R.string.unit_kilobytes, bytes / (1L shl 10).toDouble())
    else -> res.getString(R.string.unit_bytes, bytes)
}

@Composable
fun formatBytes(bytes: Long): String = formatBytes(LocalResources.current, bytes)

/** Duration as hours + minutes ("1h 5m") or minutes only ("42m"). */
fun formatMinutes(res: Resources, min: Int): String {
    val h = min / 60
    val m = min % 60
    return if (h > 0) res.getString(R.string.duration_hours_minutes, h, m) else res.getString(R.string.duration_minutes, m)
}

@Composable
fun formatMinutes(min: Int): String = formatMinutes(LocalResources.current, min)

/** Parses a printer color string (RRGGBBAA or RRGGBB) to an ARGB int. */
fun parseRgba(hex: String): Int {
    val h = hex.removePrefix("#")
    return runCatching {
        when (h.length) {
            8 -> {
                val rgb = h.substring(0, 6).toLong(16)
                val a = h.substring(6, 8).toLong(16)
                ((a shl 24) or rgb).toInt()
            }
            6 -> (0xFF000000 or h.toLong(16)).toInt()
            else -> 0xFF888888.toInt()
        }
    }.getOrDefault(0xFF888888.toInt())
}
