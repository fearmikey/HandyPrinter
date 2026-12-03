package com.fearmikey.handyprinter.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.printer.AmsUnit
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.Tray
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.parseRgba

@Composable
fun FilamentTab(vm: PrinterViewModel) {
    val s by vm.state.collectAsState()
    var selectedTray by remember { mutableStateOf<Tray?>(null) }
    var editTray by remember { mutableStateOf<Tray?>(null) }

    if (s.ams.units.isEmpty()) {
        SectionCard("AMS") {
            Text(
                "No AMS detected. The external spool can still be configured below.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    s.ams.units.forEach { unit -> AmsUnitCard(unit, s) { selectedTray = it } }

    val external = s.ams.external ?: Tray(Tray.EXTERNAL_AMS_ID, 0, "", "00000000", "", -1, 0, 0, "")
    SectionCard("External spool") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TraySlot(external, loaded = s.ams.trayNow == Tray.EXTERNAL_TRAY_INDEX, label = "Ext") { selectedTray = external }
            Spacer(Modifier.width(16.dp))
            Text(
                external.type.ifBlank { "Not set" } + external.subBrand.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }

    SectionCard {
        OutlinedButton(
            onClick = vm::unload,
            enabled = !s.gcodeState.isActive,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Eject, null)
            Spacer(Modifier.width(8.dp))
            Text("Unload current filament")
        }
    }

    selectedTray?.let { tray ->
        TrayDialog(
            tray = tray,
            state = s,
            onLoad = { vm.load(tray) },
            onEdit = { editTray = tray },
            onDismiss = { selectedTray = null },
        )
    }
    editTray?.let { tray ->
        FilamentEditDialog(tray, onSave = { type, color, min, max -> vm.setFilament(tray, type, color, min, max) }) {
            editTray = null
        }
    }
}

@Composable
private fun AmsUnitCard(unit: AmsUnit, s: PrinterState, onTray: (Tray) -> Unit) {
    SectionCard(
        title = "AMS ${unit.id + 1}",
        action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.WaterDrop, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                val humidity = unit.humidityPercent?.let { "$it%" } ?: unit.humidityLevel?.let { "level $it/5" } ?: "–"
                val temp = unit.temperature?.takeIf { it > 0 }?.let { " · ${"%.0f".format(it)} °C" }.orEmpty()
                Text("$humidity$temp", style = MaterialTheme.typography.labelMedium)
            }
        },
    ) {
        Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
            (0 until 4).forEach { i ->
                val tray = unit.trays.firstOrNull { it.trayId == i }
                    ?: Tray(unit.id, i, "", "00000000", "", -1, 0, 0, "")
                TraySlot(tray, loaded = s.ams.trayNow == tray.globalIndex, label = "${'A' + i}") { onTray(tray) }
            }
        }
    }
}

@Composable
private fun TraySlot(tray: Tray, loaded: Boolean, label: String, onClick: () -> Unit) {
    val color = Color(parseRgba(tray.color))
    val onColor = if (color.luminance() > 0.5f || color.alpha < 0.3f) Color.Black else Color.White
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(6.dp),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (tray.isEmpty) MaterialTheme.colorScheme.surfaceContainerHighest else color)
                .border(
                    if (loaded) 3.dp else 1.dp,
                    if (loaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (tray.isEmpty) "–" else tray.type,
                color = if (tray.isEmpty) MaterialTheme.colorScheme.onSurfaceVariant else onColor,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(
            if (tray.remain >= 0 && !tray.isEmpty) "${tray.remain}%" else " ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TrayDialog(tray: Tray, state: PrinterState, onLoad: () -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val name = if (tray.amsId == Tray.EXTERNAL_AMS_ID) "External spool" else "AMS ${tray.amsId + 1} · slot ${'A' + tray.trayId}"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (tray.isEmpty) Text("No filament information.")
                else {
                    Text("${tray.type}${tray.subBrand.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}")
                    Text("Color #${tray.color.take(6)}")
                    if (tray.nozzleTempMax > 0) Text("Nozzle ${tray.nozzleTempMin}–${tray.nozzleTempMax} °C")
                    if (tray.remain >= 0) Text("Remaining ${tray.remain}%")
                }
                if (state.gcodeState.isActive) {
                    Spacer(Modifier.height(8.dp))
                    Text("Loading is unavailable while printing.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onLoad(); onDismiss() }, enabled = !state.gcodeState.isActive && !tray.isEmpty) {
                Text("Load")
            }
        },
        dismissButton = {
            TextButton(onClick = { onEdit(); onDismiss() }) { Text("Edit filament") }
        },
    )
}

private val swatches = listOf(
    "FFFFFFFF", "000000FF", "808080FF", "C12E1FFF", "F7D959FF", "1F8E3DFF",
    "0A4CB3FF", "8A3FC7FF", "F28C28FF", "F5B6CDFF", "7A4B2AFF", "00AE42FF",
)

@Composable
private fun FilamentEditDialog(tray: Tray, onSave: (String, String, Int, Int) -> Unit, onDismiss: () -> Unit) {
    var type by remember { mutableStateOf(tray.type.ifBlank { "PLA" }) }
    var color by remember { mutableStateOf(tray.color.takeIf { it != "00000000" } ?: "FFFFFFFF") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit filament") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Material", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilamentPresets.all.forEach { p ->
                        FilterChip(selected = type == p.type, onClick = { type = p.type }, label = { Text(p.type) })
                    }
                }
                Text("Color", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    swatches.forEach { sw ->
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(parseRgba(sw)))
                                .border(
                                    if (sw == color) 3.dp else 1.dp,
                                    if (sw == color) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    CircleShape,
                                )
                                .clickable { color = sw },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val p = FilamentPresets.all.first { it.type == type }
                onSave(type, color, p.min, p.max)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
