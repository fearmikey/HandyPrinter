package com.fearmikey.handyprinter.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null || action != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    action?.invoke()
                }
                Spacer(Modifier.padding(top = 8.dp))
            }
            content()
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String = "OK",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Number entry with a slider, used for temperatures and fan speeds. */
@Composable
fun ValueDialog(
    title: String,
    initial: Int,
    range: IntRange,
    step: Int,
    unit: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableFloatStateOf(initial.coerceIn(range).toFloat()) }
    var text by remember { mutableStateOf(initial.coerceIn(range).toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { s ->
                        text = s.filter { it.isDigit() }.take(3)
                        text.toIntOrNull()?.let { value = it.coerceIn(range).toFloat() }
                    },
                    suffix = { Text(unit) },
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
                        Text(if (range.first == 0) "Off" else "Min")
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { value = range.last.toFloat(); text = range.last.toString() }) { Text("Max") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm((text.toIntOrNull() ?: value.roundToInt()).coerceIn(range))
                onDismiss()
            }) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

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
