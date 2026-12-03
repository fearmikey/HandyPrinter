package com.fearmikey.handyprinter.ui.send

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.ui.common.formatBytes
import com.fearmikey.handyprinter.ui.common.formatMinutes

/** Full-screen route shown when .3mf / .gcode files are opened with or shared to Handy Printer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendToPrinterScreen(vm: SendFileViewModel, onAddPrinter: () -> Unit) {
    val files by vm.files.collectAsState()
    val truncated by vm.truncated.collectAsState()
    val printers by vm.printers.collectAsState()
    val selectedId by vm.selectedId.collectAsState()
    val transfer by vm.transfer.collectAsState()
    if (files.isEmpty()) return

    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var dir by rememberSaveable { mutableStateOf("/") }
    val printerId = chosen?.takeIf { id -> printers.any { it.id == id } }
        ?: selectedId?.takeIf { id -> printers.any { it.id == id } }
        ?: printers.firstOrNull()?.id
    val busy = transfer != null
    val multi = files.size > 1
    val loading = files.any { it.loading }
    val sendable = files.filter { it.isReady }
    val ready = sendable.isNotEmpty() && !loading && printerId != null && !busy
    val canPrint = ready && sendable.size == 1 && !sendable.single().needsSlicing

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.send_title)) },
                navigationIcon = { IconButton(onClick = vm::dismiss) { Icon(Icons.Default.Close, stringResource(R.string.action_close)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (truncated) {
                Text(
                    pluralStringResource(R.plurals.send_truncated, SendFileViewModel.MAX_FILES, SendFileViewModel.MAX_FILES),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            files.forEach { f ->
                FileCard(f, onRemove = if (multi && !busy) ({ vm.remove(f.key) }) else null)
            }

            // Nothing in the batch can be sent: just offer to close.
            if (!loading && sendable.isEmpty() && files.all { it.error != null }) {
                OutlinedButton(onClick = vm::dismiss) { Text(stringResource(R.string.action_close)) }
                return@Column
            }

            Text(stringResource(R.string.send_printer), style = MaterialTheme.typography.titleSmall)
            if (printers.isEmpty()) {
                Text(stringResource(R.string.send_add_printer_first))
                OutlinedButton(onClick = onAddPrinter) { Text(stringResource(R.string.action_add_printer)) }
            } else {
                Column(Modifier.selectableGroup()) {
                    printers.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected = p.id == printerId, enabled = !busy, role = Role.RadioButton) { chosen = p.id }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = p.id == printerId, onClick = null, enabled = !busy)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(p.name)
                                Text(p.host, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            Text(stringResource(R.string.send_folder), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SendFileViewModel.TARGET_DIRS.forEach { (path, label) ->
                    FilterChip(selected = dir == path, enabled = !busy, onClick = { dir = path }, label = { Text(stringResource(label)) })
                }
            }

            transfer?.let { t ->
                Column {
                    Text(t.label, style = MaterialTheme.typography.bodySmall)
                    if (t.total > 0) LinearProgressIndicator(
                        progress = { (t.bytes.toFloat() / t.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    ) else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }

            Text(
                stringResource(R.string.send_lan_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (sendable.size > 1) {
                Text(
                    stringResource(R.string.send_print_single_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    enabled = ready,
                    onClick = { printerId?.let { vm.send(it, dir, print = false) } },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (sendable.size > 1) pluralStringResource(R.plurals.send_upload_count, sendable.size, sendable.size)
                        else stringResource(R.string.action_upload),
                    )
                }
                Button(
                    enabled = canPrint,
                    onClick = { printerId?.let { vm.send(it, dir, print = true) } },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.send_upload_and_print)) }
            }
        }
    }
}

@Composable
private fun FileCard(file: IncomingFile, onRemove: (() -> Unit)?) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Close, stringResource(R.string.send_remove_file, file.name))
                    }
                }
            }
            if (file.loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.send_reading_file))
                }
                return@Column
            }
            file.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            val plates = file.project?.plates.orEmpty()
            plates.firstOrNull { it.thumbnail != null }?.thumbnail?.let {
                Image(
                    it.asImageBitmap(), stringResource(R.string.print_sheet_plate_preview),
                    Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
            val seconds = plates.sumOf { it.predictionSeconds }
            val grams = plates.sumOf { it.weightGrams }
            Text(
                listOfNotNull(
                    file.size.takeIf { it > 0 }?.let { formatBytes(it) },
                    plates.size.takeIf { it > 1 }?.let { pluralStringResource(R.plurals.send_plates, it, it) },
                    seconds.takeIf { it > 0 }?.let { stringResource(R.string.print_sheet_duration, formatMinutes(it / 60)) },
                    grams.takeIf { it > 0 }?.let { stringResource(R.string.print_sheet_weight, it) },
                    if (file.isGcode) stringResource(R.string.send_gcode) else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (file.needsSlicing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.send_needs_slicing),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            file.sendError?.let {
                Text(stringResource(R.string.files_msg_upload_failed, it), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
