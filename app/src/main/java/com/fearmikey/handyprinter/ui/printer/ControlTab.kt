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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VerticalAlignBottom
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.ValueDialog

/**
 * What the Control tab allows. Moving and homing are locked during a job (running or paused) so
 * the print lines up when it resumes; extruding/retracting and heater targets are allowed while
 * paused for a filament swap. The G-code console stays locked during a job (it can move axes).
 */
internal data class ControlRules(val motion: Boolean, val extrude: Boolean, val temperatures: Boolean, val gcode: Boolean)

internal fun controlRules(state: GcodeState, connected: Boolean): ControlRules {
    val idle = !state.isActive
    val paused = state == GcodeState.PAUSE
    return ControlRules(
        motion = connected && idle,
        extrude = connected && (idle || paused),
        temperatures = connected && (idle || paused),
        gcode = connected && idle,
    )
}

@Composable
fun ControlTab(vm: PrinterViewModel, cfg: PrinterConfig) {
    val s by vm.state.collectAsState()
    val connected by vm.connected.collectAsState()
    val rules = controlRules(s.gcodeState, connected)
    // Motion and G-code are locked while printing or paused, and while the printer can't be reached.
    val busy = !rules.motion
    var step by remember { mutableFloatStateOf(10f) }
    var showCalibration by remember { mutableStateOf(false) }
    var editingTemp by remember { mutableStateOf<String?>(null) }

    if (!connected) OfflineNotice(vm)
    if (s.gcodeState.isActive) {
        Text(
            stringResource(if (s.gcodeState == GcodeState.PAUSE) R.string.control_paused_hint else R.string.control_busy_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SectionCard(stringResource(R.string.control_axes), icon = Icons.Default.OpenWith) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val steps = listOf(1f, 10f, 50f)
            steps.forEachIndexed { i, v ->
                SegmentedButton(
                    selected = step == v,
                    onClick = { step = v },
                    shape = SegmentedButtonDefaults.itemShape(i, steps.size),
                    label = { Text(stringResource(R.string.control_step_mm, v.toInt())) },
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
                    val haptics = LocalHapticFeedback.current
                    FilledTonalIconButton(
                        onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); vm.home() },
                        enabled = !busy,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(Icons.Default.Home, stringResource(R.string.control_home_all))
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
                Text(stringResource(R.string.control_bed), style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    SectionCard(stringResource(R.string.control_extruder), icon = Icons.Default.VerticalAlignBottom) {
        Text(
            stringResource(R.string.control_extruder_hint, s.nozzleTemp.toInt()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.extrude(-10) }, enabled = rules.extrude, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.control_retract_10))
            }
            FilledTonalButton(onClick = { vm.extrude(10) }, enabled = rules.extrude, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.control_extrude_10))
            }
        }
        Spacer(Modifier.height(8.dp))
        // Heater targets next to the extruder buttons, so a filament swap needs no tab change.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editingTemp = "nozzle" }, enabled = rules.temperatures, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.control_set_nozzle, s.nozzleTarget.toInt()), maxLines = 1)
            }
            OutlinedButton(onClick = { editingTemp = "bed" }, enabled = rules.temperatures, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.control_set_bed, s.bedTarget.toInt()), maxLines = 1)
            }
        }
    }

    SectionCard(stringResource(R.string.control_camera_recording), icon = Icons.Default.Videocam) {
        SwitchRow(stringResource(R.string.control_timelapse), s.timelapse == true, enabled = connected && s.timelapse != null, vm::setTimelapse)
        SwitchRow(stringResource(R.string.control_record_storage), s.recording == true, enabled = connected && s.recording != null, vm::setRecording)
        if (s.timelapse == null || s.recording == null) {
            Text(
                stringResource(R.string.control_greyed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    SectionCard(stringResource(R.string.control_maintenance), icon = Icons.Default.Build) {
        FilledTonalButton(onClick = { showCalibration = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Tune, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.control_calibration_button))
        }
        Spacer(Modifier.height(12.dp))
        GcodeConsole(enabled = rules.gcode, onSend = vm::sendGcode)
    }

    SectionCard(stringResource(R.string.control_printer_info), icon = Icons.Default.Info) {
        InfoLine(stringResource(R.string.control_info_model), cfg.model.displayName)
        InfoLine(stringResource(R.string.control_info_serial), cfg.serial.ifBlank { stringResource(R.string.control_unknown) })
        InfoLine(stringResource(R.string.control_info_ip), cfg.host)
        if (s.firmware.isNotBlank()) InfoLine(stringResource(R.string.control_info_firmware), s.firmware)
        if (s.nozzleDiameter.isNotBlank()) {
            InfoLine(
                stringResource(R.string.control_info_nozzle),
                stringResource(R.string.control_nozzle_value, s.nozzleDiameter, s.nozzleType.replace('_', ' ')),
            )
        }
        if (s.wifiSignal.isNotBlank()) InfoLine(stringResource(R.string.control_info_wifi), s.wifiSignal)
        s.sdCard?.let {
            InfoLine(
                stringResource(R.string.control_info_storage),
                stringResource(if (it) R.string.control_storage_inserted else R.string.control_storage_not_inserted),
            )
        }
    }

    if (showCalibration) CalibrationDialog(onStart = vm::calibrate, onDismiss = { showCalibration = false })
    when (editingTemp) {
        "nozzle" -> ValueDialog(stringResource(R.string.print_nozzle_target), s.nozzleTarget.toInt(), 0..300, 5, "°C",
            vm::setNozzle) { editingTemp = null }
        "bed" -> ValueDialog(stringResource(R.string.print_bed_target), s.bedTarget.toInt(), 0..120, 5, "°C",
            vm::setBed) { editingTemp = null }
    }
}

@Composable
private fun JogButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    IconButton(
        onClick = { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); onClick() },
        enabled = enabled,
        modifier = Modifier.size(56.dp),
    ) {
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
        label = { Text(stringResource(R.string.control_send_gcode)) },
        placeholder = { Text(stringResource(R.string.control_gcode_placeholder)) },
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = {
            IconButton(onClick = { onSend(text.trim()); text = "" }, enabled = enabled && text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.control_send))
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
        title = { Text(stringResource(R.string.control_calibration)) },
        text = {
            Column {
                Text(stringResource(R.string.control_calibration_hint), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                CheckRow(stringResource(R.string.control_cal_bed), bed) { bed = it }
                CheckRow(stringResource(R.string.control_cal_vibration), vibration) { vibration = it }
                CheckRow(stringResource(R.string.control_cal_motor), motor) { motor = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(bed, vibration, motor); onDismiss() }, enabled = bed || vibration || motor) {
                Text(stringResource(R.string.control_start))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label)
    }
}
