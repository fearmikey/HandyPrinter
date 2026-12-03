package com.fearmikey.handyprinter.ui.printer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.SpeedLevel
import com.fearmikey.handyprinter.service.formatMinutes
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.ValueDialog
import com.fearmikey.handyprinter.ui.theme.StatusColors
import java.text.DateFormat
import java.util.Date

@Composable
fun PrintTab(vm: PrinterViewModel, cfg: PrinterConfig) {
    val s by vm.state.collectAsState()
    if (s.printErrorFormatted != null || s.hms.isNotEmpty()) AlertsCard(s)
    JobCard(vm, s)
    TemperatureCard(vm, s, cfg)
    FansCard(vm, s, cfg)
    SpeedLightCard(vm, s)
}

@Composable
private fun JobCard(vm: PrinterViewModel, s: PrinterState) {
    var confirm by remember { mutableStateOf<String?>(null) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ViewInAr, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.taskName.ifBlank { if (s.gcodeState.isActive) "Print job" else "No active print" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = buildList {
                    add(s.gcodeState.label)
                    if (s.gcodeState.isActive) s.stageLabel?.takeIf { it != "Printing" }?.let { add(it) }
                }.joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = stateColor(s.gcodeState))
            }
            if (s.gcodeState.isActive || s.gcodeState == GcodeState.FINISH) {
                Text("${s.progress}%", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        }
        if (s.gcodeState.isActive || s.gcodeState == GcodeState.FINISH) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = { s.progress / 100f }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row {
                Text(
                    if (s.totalLayers > 0) "Layer ${s.layer} / ${s.totalLayers}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                if (s.gcodeState.isActive && s.remainingMinutes > 0) {
                    val eta = DateFormat.getTimeInstance(DateFormat.SHORT)
                        .format(Date(System.currentTimeMillis() + s.remainingMinutes * 60_000L))
                    Text("${formatMinutes(s.remainingMinutes)} left · done ~$eta", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (s.gcodeState.isActive) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.gcodeState == GcodeState.PAUSE) {
                    FilledTonalButton(onClick = vm::resume, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Resume")
                    }
                } else {
                    FilledTonalButton(
                        onClick = { if (vm.confirmActions) confirm = "pause" else vm.pause() },
                        modifier = Modifier.weight(1f),
                    ) { Icon(Icons.Default.Pause, null); Spacer(Modifier.width(4.dp)); Text("Pause") }
                }
                OutlinedButton(
                    onClick = { if (vm.confirmActions) confirm = "stop" else vm.stop() },
                    modifier = Modifier.weight(1f),
                ) { Icon(Icons.Default.Stop, null); Spacer(Modifier.width(4.dp)); Text("Stop") }
            }
        }
    }
    when (confirm) {
        "pause" -> ConfirmDialog("Pause print?", "The printer parks the toolhead and keeps heating.", "Pause",
            onConfirm = vm::pause, onDismiss = { confirm = null })
        "stop" -> ConfirmDialog("Stop print?", "The current print will be cancelled. This can't be undone.", "Stop",
            onConfirm = vm::stop, onDismiss = { confirm = null })
    }
}

@Composable
private fun stateColor(st: GcodeState) = when (st) {
    GcodeState.RUNNING, GcodeState.PREPARE, GcodeState.SLICING -> MaterialTheme.colorScheme.primary
    GcodeState.PAUSE -> StatusColors.warn
    GcodeState.FAILED -> StatusColors.error
    GcodeState.FINISH -> StatusColors.ok
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun AlertsCard(s: PrinterState) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(8.dp))
                Text("Printer alerts", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            s.printErrorFormatted?.let {
                Text("Print error $it", color = MaterialTheme.colorScheme.onErrorContainer)
            }
            s.hms.forEach {
                Text(
                    "${it.severity} · ${it.module} · HMS ${it.formatted}",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                "Look the code up on the printer's screen or in the printer wiki for details.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

private enum class TempTarget { NOZZLE, BED, CHAMBER }

@Composable
private fun TemperatureCard(vm: PrinterViewModel, s: PrinterState, cfg: PrinterConfig) {
    var editing by remember { mutableStateOf<TempTarget?>(null) }
    SectionCard("Temperatures") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TempTile("Nozzle", s.nozzleTemp, s.nozzleTarget, Modifier.weight(1f)) { editing = TempTarget.NOZZLE }
            TempTile("Bed", s.bedTemp, s.bedTarget, Modifier.weight(1f)) { editing = TempTarget.BED }
            val chamberSettable = cfg.model.chamberSensor && s.chamberTarget != null
            if (s.chamberTemp != null || cfg.model.chamberSensor) {
                TempTile("Chamber", s.chamberTemp ?: 0f, s.chamberTarget ?: 0f, Modifier.weight(1f),
                    onClick = if (chamberSettable) ({ editing = TempTarget.CHAMBER }) else null)
            }
        }
        if (s.nozzles.size > 1) {
            Spacer(Modifier.height(8.dp))
            Text(
                s.nozzles.joinToString("   ") { "Nozzle ${it.index + 1}: ${it.temp.toInt()}/${it.target.toInt()} °C" },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    when (editing) {
        TempTarget.NOZZLE -> ValueDialog("Nozzle target", s.nozzleTarget.toInt(), 0..300, 5, "°C",
            vm::setNozzle) { editing = null }
        TempTarget.BED -> ValueDialog("Bed target", s.bedTarget.toInt(), 0..120, 5, "°C",
            vm::setBed) { editing = null }
        TempTarget.CHAMBER -> ValueDialog("Chamber target", (s.chamberTarget ?: 0f).toInt(), 0..65, 5, "°C",
            vm::setChamber) { editing = null }
        null -> Unit
    }
}

@Composable
private fun TempTile(label: String, temp: Float, target: Float, modifier: Modifier, onClick: (() -> Unit)?) {
    Card(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.DeviceThermostat, null, Modifier.size(16.dp),
                    tint = if (target > 0 && temp < target - 2) StatusColors.heating else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
            Text("${temp.toInt()}°", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (target > 0) "→ ${target.toInt()}°" else "off",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FansCard(vm: PrinterViewModel, s: PrinterState, cfg: PrinterConfig) {
    var editing by remember { mutableStateOf<Int?>(null) }
    SectionCard("Fans") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FanTile("Part", s.partFan, Modifier.weight(1f)) { editing = 1 }
            FanTile("Aux", s.auxFan, Modifier.weight(1f)) { editing = 2 }
            if (cfg.model.enclosed) FanTile("Chamber", s.chamberFan, Modifier.weight(1f)) { editing = 3 }
        }
    }
    editing?.let { fan ->
        val current = when (fan) { 1 -> s.partFan; 2 -> s.auxFan; else -> s.chamberFan }
        val name = when (fan) { 1 -> "Part cooling fan"; 2 -> "Auxiliary fan"; else -> "Chamber fan" }
        ValueDialog(name, current, 0..100, 10, "%", { vm.setFan(fan, it) }) { editing = null }
    }
}

@Composable
private fun FanTile(label: String, percent: Int, modifier: Modifier, onClick: () -> Unit) =
    InfoTile(Icons.Default.Air, label, if (percent > 0) "$percent%" else "Off", modifier, onClick)

@Composable
private fun InfoTile(icon: ImageVector, label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SpeedLightCard(vm: PrinterViewModel, s: PrinterState) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Speed, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text("Print speed", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("${s.speed.percent}%", style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SpeedLevel.entries.forEachIndexed { i, level ->
                SegmentedButton(
                    selected = s.speed == level,
                    onClick = { vm.setSpeed(level) },
                    shape = SegmentedButtonDefaults.itemShape(i, SpeedLevel.entries.size),
                    enabled = s.gcodeState.isActive,
                    label = { Text(level.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val on = s.chamberLight == true
            Icon(if (on) Icons.Default.Lightbulb else Icons.Outlined.Lightbulb, null,
                tint = if (on) StatusColors.warn else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text("Chamber light", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = vm::setLight)
        }
    }
}
