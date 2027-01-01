package com.fearmikey.handyprinter.ui.printer

import androidx.compose.animation.core.animateFloatAsState
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.ErrorDescription
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.HmsText
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.SpeedLevel
import com.fearmikey.handyprinter.ui.common.formatMinutes
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.IconBadge
import com.fearmikey.handyprinter.ui.common.PlatePreview
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.StatusChip
import com.fearmikey.handyprinter.ui.common.ValueDialog
import com.fearmikey.handyprinter.ui.theme.StatusColors
import java.text.DateFormat
import java.util.Date

@Composable
fun PrintTab(vm: PrinterViewModel, cfg: PrinterConfig, onEditPresets: () -> Unit) {
    val s by vm.state.collectAsState()
    val connected by vm.connected.collectAsState()
    val stopRequestedFor by vm.stopRequestedFor.collectAsState()
    val stopped = printEndedByUser(s, stopRequestedFor)
    val thumbnail by vm.jobThumbnail.collectAsState()
    if (!connected) OfflineNotice(vm)
    if ((s.printErrorFormatted != null && !stopped) || s.hms.isNotEmpty()) AlertsCard(s, showPrintError = !stopped)
    JobCard(vm, s, connected, stopped, thumbnail)
    TemperatureCard(vm, s, cfg, connected, onEditPresets)
    FansCard(vm, s, cfg, connected)
    SpeedLightCard(vm, s, connected)
}

/** "Done at" is now + remaining: while paused or disconnected it would just drift later, so hide it then. */
internal fun showDoneAt(state: GcodeState, remainingMinutes: Int, connected: Boolean): Boolean =
    connected && remainingMinutes > 0 && state.isActive && state != GcodeState.PAUSE

/**
 * A FAILED job the user ended: the printer's "cancelled" print error ([PrinterState.isUserCancel]),
 * or Stop pressed in this app for this job ([stopRequestedFor] = its [PrinterState.jobKey]).
 * Shown as a neutral "Stopped" instead of a red failure.
 */
internal fun printEndedByUser(s: PrinterState, stopRequestedFor: String?): Boolean =
    s.gcodeState == GcodeState.FAILED && (s.isUserCancel || (stopRequestedFor != null && stopRequestedFor == s.jobKey))

internal enum class JobAction { PAUSE, STOP }

/** False once the printer paused or ended the job by itself: an open "Pause print?" / "Stop print?" then has nothing to ask. */
internal fun jobActionApplies(action: JobAction, state: GcodeState): Boolean = when (action) {
    JobAction.PAUSE -> state.isActive && state != GcodeState.PAUSE
    JobAction.STOP -> state.isActive
}

/** Age of the last status report in a readable unit. */
internal data class LastUpdate(val value: Long, val unit: Unit) {
    enum class Unit { SECONDS, MINUTES, HOURS }
}

/** Age of [lastReportAt] (wall-clock ms) at [now], or null when no report arrived yet. */
internal fun lastUpdateAge(lastReportAt: Long, now: Long): LastUpdate? {
    if (lastReportAt <= 0L) return null
    val s = ((now - lastReportAt) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> LastUpdate(s, LastUpdate.Unit.SECONDS)
        s < 3600 -> LastUpdate(s / 60, LastUpdate.Unit.MINUTES)
        else -> LastUpdate(s / 3600, LastUpdate.Unit.HOURS)
    }
}

/** Shown at the top of each printer page while the printer is unreachable. */
@Composable
fun OfflineNotice(vm: PrinterViewModel) {
    val lastReportAt by vm.lastReportAt.collectAsState()
    // Ticks once a second while shown, for "Last update 12 s ago".
    val now by produceState(System.currentTimeMillis(), lastReportAt) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    val age = lastUpdateAge(lastReportAt, now)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                stringResource(R.string.print_offline_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (age != null) {
                val res = when (age.unit) {
                    LastUpdate.Unit.SECONDS -> R.string.print_last_update_seconds
                    LastUpdate.Unit.MINUTES -> R.string.print_last_update_minutes
                    LastUpdate.Unit.HOURS -> R.string.print_last_update_hours
                }
                Text(
                    stringResource(res, age.value.toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobCard(vm: PrinterViewModel, s: PrinterState, connected: Boolean, stopped: Boolean, thumbnail: Bitmap?) {
    var confirm by remember { mutableStateOf<JobAction?>(null) }
    LaunchedEffect(s.gcodeState) {
        if (confirm?.let { jobActionApplies(it, s.gcodeState) } == false) confirm = null
    }
    val haptics = LocalHapticFeedback.current
    val showProgress = s.gcodeState.isActive || s.gcodeState == GcodeState.FINISH
    // Disconnected: the values are the last report, greyed out and labelled as such.
    SectionCard(modifier = Modifier.alpha(if (connected || !s.hasReport) 1f else 0.6f)) {
        if (!connected && s.hasReport) {
            StatusChip(stringResource(R.string.print_last_known), MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showProgress) {
                ProgressRing(s.progress, stateColor(s.gcodeState))
            } else {
                IconBadge(Icons.Default.ViewInAr, size = 64.dp)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    s.taskName.ifBlank { stringResource(if (s.gcodeState.isActive) R.string.print_job else R.string.print_no_active) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (stopped) StatusChip(stringResource(R.string.gcode_state_stopped), MaterialTheme.colorScheme.onSurfaceVariant)
                else StatusChip(stringResource(s.gcodeState.labelRes), stateColor(s.gcodeState))
                if (s.gcodeState.isActive && s.stageId != 0) {
                    s.stageLabelRes?.let {
                        Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // The running plate's preview from the job's .3mf (P1 printers send no picture over MQTT).
            // Filament-tinted background; tap for the full-screen zoom viewer.
            thumbnail?.let {
                Spacer(Modifier.width(12.dp))
                PlatePreview(
                    it, 72.dp, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerHigh,
                    Modifier.width(72.dp), contentDescription = stringResource(R.string.print_job_preview), zoomBadge = false,
                )
            }
        }
        if (showProgress) {
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { s.progress / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = stateColor(s.gcodeState),
                strokeCap = StrokeCap.Round,
            )
            Spacer(Modifier.height(12.dp))
            // Tiles wrap to a second row on narrow phones instead of clipping "11:09 PM" or "52 / 3".
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tile = Modifier.widthIn(min = 132.dp).weight(1f)
                if (s.totalLayers > 0) {
                    JobStat(Icons.Default.Layers, stringResource(R.string.print_layer), "${s.layer} / ${s.totalLayers}", tile)
                }
                if (s.gcodeState.isActive && s.remainingMinutes > 0) {
                    JobStat(Icons.Default.Schedule, stringResource(R.string.print_remaining), formatMinutes(s.remainingMinutes), tile)
                }
                if (showDoneAt(s.gcodeState, s.remainingMinutes, connected)) {
                    val eta = DateFormat.getTimeInstance(DateFormat.SHORT)
                        .format(Date(System.currentTimeMillis() + s.remainingMinutes * 60_000L))
                    JobStat(Icons.Default.Flag, stringResource(R.string.print_done_at), eta, tile)
                }
            }
        }
        if (s.gcodeState.isActive) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.gcodeState == GcodeState.PAUSE) {
                    FilledTonalButton(
                        onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); vm.resume() },
                        enabled = connected,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.print_resume))
                    }
                } else {
                    FilledTonalButton(
                        onClick = {
                            if (vm.confirmActions) confirm = JobAction.PAUSE
                            else { haptics.performHapticFeedback(HapticFeedbackType.Confirm); vm.pause() }
                        },
                        enabled = connected,
                        modifier = Modifier.weight(1f),
                    ) { Icon(Icons.Default.Pause, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.print_pause)) }
                }
                OutlinedButton(
                    onClick = {
                        if (vm.confirmActions) confirm = JobAction.STOP
                        else { haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.stop() }
                    },
                    enabled = connected,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = if (connected) 0.6f else 0.2f)),
                ) { Icon(Icons.Default.Stop, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.print_stop)) }
            }
        }
    }
    when (confirm) {
        JobAction.PAUSE -> ConfirmDialog(stringResource(R.string.print_pause_confirm_title), stringResource(R.string.print_pause_confirm_text), stringResource(R.string.print_pause),
            onConfirm = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); vm.pause() },
            onDismiss = { confirm = null }, icon = Icons.Default.Pause)
        JobAction.STOP -> ConfirmDialog(stringResource(R.string.print_stop_confirm_title), stringResource(R.string.print_stop_confirm_text), stringResource(R.string.print_stop),
            onConfirm = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.stop() },
            onDismiss = { confirm = null }, icon = Icons.Default.Stop, destructive = true)
        null -> Unit
    }
}

@Composable
private fun ProgressRing(percent: Int, color: androidx.compose.ui.graphics.Color) {
    val animated by animateFloatAsState(percent / 100f, label = "progress")
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { animated },
            modifier = Modifier.size(64.dp),
            color = color,
            strokeWidth = 6.dp,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
        )
        Text("$percent%", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun JobStat(icon: ImageVector, label: String, value: String, modifier: Modifier) {
    Row(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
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
private fun AlertsCard(s: PrinterState, showPrintError: Boolean) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.print_alerts_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            s.printErrorFormatted?.takeIf { showPrintError }?.let {
                Text(stringResource(R.string.print_error, it), color = MaterialTheme.colorScheme.onErrorContainer)
                HmsText.describePrintError(s.printError)?.let { d -> AlertDescription(d) }
            }
            s.hms.forEach {
                Text(
                    stringResource(R.string.print_hms_line, stringResource(it.severityRes), stringResource(it.moduleRes), it.formatted),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                )
                HmsText.describe(it)?.let { d -> AlertDescription(d) }
            }
            // Only when a code isn't fully explained here: the authorization alert has its own steps.
            if ((showPrintError && s.printErrorFormatted != null) || s.hms.any { !it.isCommandRejected }) {
                Text(
                    stringResource(R.string.print_alerts_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

/** Plain-language meaning under an alert code, prefixed with the AMS slot when the code names one. */
@Composable
private fun AlertDescription(d: ErrorDescription) {
    val text = stringResource(d.textRes)
    val unit = d.amsUnit
    val where = when {
        unit != null && d.amsSlot != null -> stringResource(R.string.ams_slot, HmsText.amsLetter(unit), d.amsSlot + 1)
        unit != null -> stringResource(R.string.ams_unit, HmsText.amsLetter(unit))
        else -> null
    }
    Text(
        if (where != null) stringResource(R.string.hms_where_text, where, text) else text,
        color = MaterialTheme.colorScheme.onErrorContainer,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 12.dp),
    )
}

private enum class TempTarget { NOZZLE, BED, CHAMBER }

@Composable
private fun TemperatureCard(vm: PrinterViewModel, s: PrinterState, cfg: PrinterConfig, connected: Boolean, onEditPresets: () -> Unit) {
    var editing by remember { mutableStateOf<TempTarget?>(null) }
    val settings by vm.settings.collectAsState()
    val presets = settings.tempPresets
    SectionCard(stringResource(R.string.print_temperatures), icon = Icons.Default.Thermostat) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TempTile(stringResource(R.string.print_nozzle), s.nozzleTemp, s.nozzleTarget, Modifier.weight(1f),
                onClick = if (connected) ({ editing = TempTarget.NOZZLE }) else null)
            TempTile(stringResource(R.string.print_bed), s.bedTemp, s.bedTarget, Modifier.weight(1f),
                onClick = if (connected) ({ editing = TempTarget.BED }) else null)
            val chamberSettable = connected && cfg.model.chamberSensor && s.chamberTarget != null
            if (s.chamberTemp != null || cfg.model.chamberSensor) {
                TempTile(stringResource(R.string.print_chamber), s.chamberTemp ?: 0f, s.chamberTarget ?: 0f, Modifier.weight(1f),
                    onClick = if (chamberSettable) ({ editing = TempTarget.CHAMBER }) else null)
            }
        }
        if (s.nozzles.size > 1) {
            Spacer(Modifier.height(8.dp))
            Text(
                s.nozzles.map {
                    stringResource(R.string.print_nozzle_n, it.index + 1, it.temp.toInt(), it.target.toInt())
                }.joinToString("   "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(12.dp))
        // One tap heats nozzle + bed for a material; disabled mid-print so a job can't be ruined by a stray tap.
        val idle = !s.gcodeState.isActive
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.print_preheat), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onEditPresets) { Text(stringResource(R.string.print_edit_presets)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Cool down first: after a preheat it must not hide off-screen behind the preset chips.
            if (s.nozzleTarget > 0 || s.bedTarget > 0) {
                AssistChip(
                    onClick = vm::coolDown,
                    enabled = idle && connected,
                    label = { Text(stringResource(R.string.print_cool_down)) },
                    leadingIcon = { Icon(Icons.Default.AcUnit, null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
            presets.forEach { p ->
                AssistChip(
                    onClick = { vm.preheat(p) },
                    enabled = idle && connected,
                    // Capped to the model's limits, as sent (PrinterViewModel.preheat).
                    label = { Text(stringResource(R.string.print_preset_chip, p.name, p.nozzle.coerceAtMost(cfg.model.maxNozzle), p.bed.coerceAtMost(cfg.model.maxBed))) },
                    leadingIcon = { Icon(Icons.Default.LocalFireDepartment, null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
        }
        if (!idle) {
            Text(
                stringResource(R.string.print_presets_busy_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    when (editing) {
        // Ranges follow the model's limits; presets above them are capped in the chips and when sent.
        TempTarget.NOZZLE -> ValueDialog(stringResource(R.string.print_nozzle_target), s.nozzleTarget.toInt(), 0..cfg.model.maxNozzle, 5, "°C",
            vm::setNozzle, presets = presets.map { it.name to it.nozzle }, onDismiss = { editing = null })
        TempTarget.BED -> ValueDialog(stringResource(R.string.print_bed_target), s.bedTarget.toInt(), 0..cfg.model.maxBed, 5, "°C",
            vm::setBed, presets = presets.map { it.name to it.bed }, onDismiss = { editing = null })
        TempTarget.CHAMBER -> ValueDialog(stringResource(R.string.print_chamber_target), (s.chamberTarget ?: 0f).toInt(), 0..65, 5, "°C",
            vm::setChamber) { editing = null }
        null -> Unit
    }
}

@Composable
private fun TempTile(label: String, temp: Float, target: Float, modifier: Modifier, onClick: (() -> Unit)?) {
    val heating = target > 0 && temp < target - 2
    val accent = when {
        heating -> StatusColors.heating
        target > 0 -> StatusColors.ok
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val clickLabel = stringResource(R.string.print_set_target, label)
    Card(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DeviceThermostat, null, Modifier.size(16.dp), tint = accent)
                Spacer(Modifier.width(2.dp))
                Text(
                    label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text("${temp.toInt()}°", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (target > 0) "→ ${target.toInt()}°" else stringResource(R.string.value_off),
                style = MaterialTheme.typography.bodySmall,
                color = if (target > 0) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val fraction = if (target > 0) (temp / target).coerceIn(0f, 1f) else 0f
            val animated by animateFloatAsState(fraction, label = "heat")
            LinearProgressIndicator(
                progress = { animated },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = accent,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun FansCard(vm: PrinterViewModel, s: PrinterState, cfg: PrinterConfig, connected: Boolean) {
    var editing by remember { mutableStateOf<Int?>(null) }
    SectionCard(stringResource(R.string.print_fans), icon = Icons.Default.Air) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FanTile(stringResource(R.string.print_fan_part), s.partFan, Modifier.weight(1f), connected) { editing = 1 }
            FanTile(stringResource(R.string.print_fan_aux), s.auxFan, Modifier.weight(1f), connected) { editing = 2 }
            if (cfg.model.enclosed) FanTile(stringResource(R.string.print_chamber), s.chamberFan, Modifier.weight(1f), connected) { editing = 3 }
        }
    }
    editing?.let { fan ->
        val current = when (fan) { 1 -> s.partFan; 2 -> s.auxFan; else -> s.chamberFan }
        val name = stringResource(
            when (fan) { 1 -> R.string.print_fan_part_cooling; 2 -> R.string.print_fan_auxiliary; else -> R.string.printer_fan_chamber },
        )
        ValueDialog(name, current, 0..100, 10, "%", { vm.setFan(fan, it) }) { editing = null }
    }
}

@Composable
private fun FanTile(label: String, percent: Int, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) =
    InfoTile(Icons.Default.Air, label, if (percent > 0) "$percent%" else stringResource(R.string.value_off), modifier, enabled, onClick)

@Composable
private fun InfoTile(icon: ImageVector, label: String, value: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val clickLabel = stringResource(R.string.print_set_value, label)
    Card(
        modifier = modifier.clickable(enabled = enabled, onClickLabel = clickLabel, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                // "Chamber" wrapped to "Chambe / r" on phones; one line with an ellipsis keeps the tiles even.
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SpeedLightCard(vm: PrinterViewModel, s: PrinterState, connected: Boolean) {
    SectionCard(stringResource(R.string.print_speed), icon = Icons.Default.Speed, action = {
        Text("${s.speed.percent}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SpeedLevel.entries.forEachIndexed { i, level ->
                SegmentedButton(
                    selected = s.speed == level,
                    onClick = { vm.setSpeed(level) },
                    shape = SegmentedButtonDefaults.itemShape(i, SpeedLevel.entries.size),
                    enabled = s.gcodeState.isActive && connected,
                    label = { Text(stringResource(level.labelRes), maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        if (!s.gcodeState.isActive) {
            Text(
                stringResource(R.string.print_speed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val on = s.chamberLight == true
            IconBadge(
                if (on) Icons.Default.Lightbulb else Icons.Outlined.Lightbulb,
                size = 32.dp,
                tint = if (on) StatusColors.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                container = if (on) StatusColors.warn.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.print_chamber_light), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = vm::setLight, enabled = connected)
        }
    }
}
