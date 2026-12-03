package com.fearmikey.handyprinter.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.ui.common.SectionCard

@Composable
fun ControlTab(vm: PrinterViewModel, cfg: PrinterConfig) {
    val s by vm.state.collectAsState()
    val busy = s.gcodeState.isActive
    var step by remember { mutableFloatStateOf(10f) }
    var showCalibration by remember { mutableStateOf(false) }

    if (busy) {
        Text(
            "Motion controls are disabled while a print is running.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SectionCard("Axes") {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val steps = listOf(1f, 10f, 50f)
            steps.forEachIndexed { i, v ->
                SegmentedButton(
                    selected = step == v,
                    onClick = { step = v },
                    shape = SegmentedButtonDefaults.itemShape(i, steps.size),
                    label = { Text("${v.toInt()} mm") },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()) {
            // XY pad (Y+ moves the bed/toolhead away from the front)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                JogButton(Icons.Default.KeyboardArrowUp, "Y+", !busy) { vm.jog('Y', step) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    JogButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "X-", !busy) { vm.jog('X', -step) }
                    FilledTonalIconButton(onClick = vm::home, enabled = !busy, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Default.Home, "Home all axes")
                    }
                    JogButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "X+", !busy) { vm.jog('X', step) }
                }
                JogButton(Icons.Default.KeyboardArrowDown, "Y-", !busy) { vm.jog('Y', -step) }
                Text("X / Y", style = MaterialTheme.typography.labelMedium)
            }
            // Z: on bed-slinger/CoreXY printers Z+ lowers the bed (moves it away from the nozzle).
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                JogButton(Icons.Default.KeyboardArrowUp, "Z-", !busy) { vm.jog('Z', -step.coerceAtMost(10f)) }
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { Text("Z") }
                JogButton(Icons.Default.KeyboardArrowDown, "Z+", !busy) { vm.jog('Z', step.coerceAtMost(10f)) }
                Text("Bed", style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    SectionCard("Extruder") {
        Text(
            "Nozzle ${s.nozzleTemp.toInt()} °C. Extruding needs at least 170 °C.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.extrude(-10) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text("Retract 10 mm")
            }
            FilledTonalButton(onClick = { vm.extrude(10) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text("Extrude 10 mm")
            }
        }
    }

    SectionCard("Camera & recording") {
        SwitchRow("Timelapse", s.timelapse == true, enabled = s.timelapse != null, vm::setTimelapse)
        SwitchRow("Record to storage", s.recording == true, enabled = s.recording != null, vm::setRecording)
    }

    SectionCard("Maintenance") {
        FilledTonalButton(onClick = { showCalibration = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Tune, null)
            Spacer(Modifier.width(8.dp))
            Text("Calibration…")
        }
        Spacer(Modifier.height(12.dp))
        GcodeConsole(enabled = !busy, onSend = vm::sendGcode)
    }

    SectionCard("Printer info") {
        InfoLine("Model", cfg.model.displayName)
        InfoLine("Serial", cfg.serial.ifBlank { "unknown" })
        InfoLine("IP address", cfg.host)
        if (s.firmware.isNotBlank()) InfoLine("Firmware", s.firmware)
        if (s.nozzleDiameter.isNotBlank()) InfoLine("Nozzle", "${s.nozzleDiameter} mm ${s.nozzleType.replace('_', ' ')}")
        if (s.wifiSignal.isNotBlank()) InfoLine("Wi-Fi signal", s.wifiSignal)
        s.sdCard?.let { InfoLine("Storage", if (it) "Inserted" else "Not inserted") }
    }

    if (showCalibration) CalibrationDialog(onStart = vm::calibrate, onDismiss = { showCalibration = false })
}

@Composable
private fun JogButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) {
        Icon(icon, label, Modifier.size(36.dp))
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun GcodeConsole(enabled: Boolean, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("Send G-code") },
        placeholder = { Text("e.g. M106 P1 S255") },
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = {
            IconButton(onClick = { onSend(text.trim()); text = "" }, enabled = enabled && text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send")
            }
        },
    )
}

@Composable
private fun CalibrationDialog(onStart: (Boolean, Boolean, Boolean) -> Unit, onDismiss: () -> Unit) {
    var bed by remember { mutableStateOf(true) }
    var vibration by remember { mutableStateOf(true) }
    var motor by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Calibration") },
        text = {
            Column {
                Text("Clear the build plate before starting.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                CheckRow("Bed leveling", bed) { bed = it }
                CheckRow("Vibration compensation", vibration) { vibration = it }
                CheckRow("Motor noise cancellation", motor) { motor = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(bed, vibration, motor); onDismiss() }, enabled = bed || vibration || motor) {
                Text("Start")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label)
    }
}
