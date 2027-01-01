package com.fearmikey.handyprinter.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.printer.AmsUnit
import com.fearmikey.handyprinter.printer.HmsText
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.Tray
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.parseRgba
import com.fearmikey.handyprinter.ui.theme.StatusColors

@Composable
fun FilamentTab(vm: PrinterViewModel) {
    val s by vm.state.collectAsState()
    val connected by vm.connected.collectAsState()
    var selectedTray by remember { mutableStateOf<Tray?>(null) }
    var editTray by remember { mutableStateOf<Tray?>(null) }

    if (!connected) OfflineNotice(vm)
    if (s.ams.units.isEmpty()) {
        SectionCard("AMS", icon = Icons.Default.Inventory2) {
            Text(
                stringResource(R.string.filament_no_ams),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    s.ams.units.forEach { unit -> AmsUnitCard(unit, s) { selectedTray = it } }

    val external = s.ams.external ?: Tray(Tray.EXTERNAL_AMS_ID, 0, "", "00000000", "", -1, 0, 0, "")
    SectionCard(stringResource(R.string.filament_external_spool), icon = Icons.Default.Album) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpoolTile(
                external,
                loaded = s.ams.trayNow == Tray.EXTERNAL_TRAY_INDEX,
                label = stringResource(R.string.filament_ext_label),
                modifier = Modifier.width(96.dp),
            ) { selectedTray = external }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    external.type.ifBlank { stringResource(R.string.filament_not_set) },
                    style = MaterialTheme.typography.titleMedium,
                )
                external.subBrand.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (external.nozzleTempMax > 0) {
                    Text(
                        stringResource(R.string.filament_nozzle_range, external.nozzleTempMin, external.nozzleTempMax),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { editTray = external }, enabled = connected, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.filament_edit))
                }
            }
        }
    }

    OutlinedButton(
        onClick = vm::unload,
        enabled = !s.gcodeState.isActive && connected,
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Icon(Icons.Default.Eject, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.filament_unload_current))
    }
    if (s.gcodeState.isActive) {
        Text(
            stringResource(R.string.filament_load_busy_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    selectedTray?.let { tray ->
        TrayDialog(
            tray = tray,
            state = s,
            connected = connected,
            onLoad = { vm.load(tray) },
            onEdit = { editTray = tray },
            onDismiss = { selectedTray = null },
        )
    }
    editTray?.let { tray ->
        FilamentEditDialog(tray, onSave = { type, color -> vm.setFilament(tray, type, color) }) {
            editTray = null
        }
    }
}

@Composable
private fun AmsUnitCard(unit: AmsUnit, s: PrinterState, onTray: (Tray) -> Unit) {
    SectionCard(title = stringResource(R.string.ams_unit, HmsText.amsLetter(unit.id)), icon = Icons.Default.Inventory2) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            val humidity = unit.humidityPercent?.let { "$it%" } ?: unit.humidityLevel?.let { stringResource(R.string.filament_humidity_level, it) }
            if (humidity != null) {
                // Only the percentage is colored: the meaning of the 1..5 level differs between firmwares.
                val color = when (unit.humidityPercent) {
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                    in 0..34 -> StatusColors.ok
                    in 35..54 -> StatusColors.warn
                    else -> StatusColors.error
                }
                ClimatePill(Icons.Default.WaterDrop, stringResource(R.string.filament_humidity, humidity), color)
            }
            unit.temperature?.takeIf { it > 0 }?.let {
                ClimatePill(Icons.Default.DeviceThermostat, "%.0f °C".format(it), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            (0 until 4).forEach { i ->
                val tray = unit.trays.firstOrNull { it.trayId == i }
                    ?: Tray(unit.id, i, "", "00000000", "", -1, 0, 0, "")
                SpoolTile(
                    tray,
                    loaded = s.ams.trayNow == tray.globalIndex,
                    label = "${i + 1}",
                    modifier = Modifier.weight(1f),
                ) { onTray(tray) }
            }
        }
    }
}

@Composable
private fun ClimatePill(icon: ImageVector, text: String, color: Color) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Filament color drawn as a spool: colored reel with a hub in the middle. */
@Composable
private fun SpoolGraphic(tray: Tray, size: Dp) {
    val color = Color(parseRgba(tray.color))
    if (tray.isEmpty) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("–", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // Hub; its ring shows on both light and dark filament.
        val ring = if (color.luminance() > 0.5f) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.35f)
        Box(
            Modifier
                .size(size * 0.34f)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(2.dp, ring, CircleShape),
        )
    }
}

@Composable
private fun SpoolTile(tray: Tray, loaded: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val description = buildList {
        add(stringResource(R.string.filament_desc_slot, label))
        add(if (tray.isEmpty) stringResource(R.string.filament_desc_empty) else tray.type)
        if (!tray.isEmpty && tray.remain >= 0) add(stringResource(R.string.filament_desc_remaining, tray.remain))
        if (loaded) add(stringResource(R.string.filament_desc_in_use))
    }.joinToString(", ")
    val optionsLabel = stringResource(R.string.filament_options)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(shape)
            .background(
                if (loaded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            .border(
                if (loaded) 2.dp else 0.dp,
                if (loaded) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape,
            )
            .clickable(role = Role.Button, onClickLabel = optionsLabel, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 6.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (loaded) {
                Spacer(Modifier.width(4.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
        Spacer(Modifier.height(8.dp))
        SpoolGraphic(tray, 48.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            if (tray.isEmpty) stringResource(R.string.filament_empty) else tray.type,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (tray.isEmpty) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        RemainBar(tray, Modifier.fillMaxWidth().padding(horizontal = 6.dp))
        Text(
            when {
                loaded -> stringResource(R.string.filament_in_use)
                !tray.isEmpty && tray.remain >= 0 -> "${tray.remain}%"
                else -> " "
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (loaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Remaining filament bar; a blank track when the amount is unknown (non-RFID spools). */
@Composable
private fun RemainBar(tray: Tray, modifier: Modifier) {
    val known = !tray.isEmpty && tray.remain >= 0
    LinearProgressIndicator(
        progress = { if (known) tray.remain / 100f else 0f },
        modifier = modifier.height(4.dp),
        color = if (known && tray.remain < 15) StatusColors.warn else MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        strokeCap = StrokeCap.Round,
        drawStopIndicator = {},
    )
}

@Composable
private fun TrayDialog(tray: Tray, state: PrinterState, connected: Boolean, onLoad: () -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val name = if (tray.amsId == Tray.EXTERNAL_AMS_ID) {
        stringResource(R.string.filament_external_spool)
    } else {
        stringResource(R.string.ams_slot, HmsText.amsLetter(tray.amsId), tray.trayId + 1)
    }
    val loaded = state.ams.trayNow == tray.globalIndex
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { SpoolGraphic(tray, 56.dp) },
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (tray.isEmpty) {
                    Text(stringResource(R.string.filament_no_info), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    DetailRow(stringResource(R.string.filament_material), tray.type + tray.subBrand.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
                    DetailRow(stringResource(R.string.filament_color), "#${tray.color.take(6)}")
                    if (tray.nozzleTempMax > 0) DetailRow(stringResource(R.string.filament_nozzle), "${tray.nozzleTempMin}–${tray.nozzleTempMax} °C")
                    if (tray.remain >= 0) {
                        DetailRow(stringResource(R.string.filament_remaining), "${tray.remain}%")
                        RemainBar(tray, Modifier.fillMaxWidth())
                    }
                    if (loaded) DetailRow(stringResource(R.string.filament_status), stringResource(R.string.filament_loaded_toolhead))
                }
                if (state.gcodeState.isActive) {
                    Text(
                        stringResource(R.string.filament_loading_busy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onLoad(); onDismiss() }, enabled = connected && !state.gcodeState.isActive && !tray.isEmpty && !loaded) {
                Icon(Icons.AutoMirrored.Filled.Login, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.filament_load))
            }
        },
        dismissButton = {
            TextButton(onClick = { onEdit(); onDismiss() }, enabled = connected) { Text(stringResource(R.string.filament_edit)) }
        },
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

private val swatches = listOf(
    "FFFFFFFF", "000000FF", "808080FF", "C12E1FFF", "F7D959FF", "1F8E3DFF",
    "0A4CB3FF", "8A3FC7FF", "F28C28FF", "F5B6CDFF", "7A4B2AFF", "00AE42FF",
)

@Composable
private fun FilamentEditDialog(tray: Tray, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var type by remember { mutableStateOf(tray.type.ifBlank { "PLA" }) }
    var color by remember { mutableStateOf(tray.color.takeIf { it != "00000000" } ?: "FFFFFFFF") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { SpoolGraphic(tray.copy(type = type, color = color), 56.dp) },
        title = { Text(stringResource(R.string.filament_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.filament_material), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilamentPresets.choicesFor(tray.type).forEach { t ->
                        val selected = type.equals(t, true)
                        FilterChip(
                            selected = selected,
                            onClick = { type = t },
                            label = { Text(t) },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Default.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                            } else null,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.filament_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.forEach { sw ->
                        val c = Color(parseRgba(sw))
                        val selected = sw == color
                        val chooseLabel = stringResource(R.string.filament_choose_color, sw.take(6))
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    if (selected) 3.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape,
                                )
                                .clickable(role = Role.RadioButton, onClickLabel = chooseLabel) { color = sw },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Default.Check, null, Modifier.size(20.dp),
                                    tint = if (c.luminance() > 0.5f) Color.Black else Color.White,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(type, color)
                onDismiss()
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
