package com.fearmikey.handyprinter.ui.history

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.data.history.HistoryEntry
import com.fearmikey.handyprinter.data.history.JobResult
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.EmptyState
import com.fearmikey.handyprinter.ui.common.IconBadge
import com.fearmikey.handyprinter.ui.common.StatusChip
import com.fearmikey.handyprinter.ui.common.formatMinutes
import com.fearmikey.handyprinter.ui.theme.StatusColors
import java.text.DateFormat
import java.util.Date

/**
 * Jobs seen on the user's printers, newest first (opened from the Files tab). "Print again" hands
 * the entry back to the Files tab, which opens the print sheet if the file is still on the printer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(onBack: () -> Unit, onPrintAgain: (HistoryEntry) -> Unit, vm: HistoryViewModel = viewModel()) {
    val entries by vm.entries.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    if (entries.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Default.DeleteSweep, stringResource(R.string.history_clear)) }
                    }
                },
            )
        },
    ) { padding ->
        if (entries.isEmpty()) {
            EmptyState(
                icon = Icons.Default.History,
                title = stringResource(R.string.history_empty_title),
                message = stringResource(R.string.history_empty_message),
                modifier = Modifier.padding(padding).fillMaxSize(),
            )
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(entries, key = { it.id }) { e ->
                    HistoryRow(e, vm, onPrintAgain = { onPrintAgain(e) }, onDelete = { vm.delete(e) })
                }
            }
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            stringResource(R.string.history_clear_title),
            stringResource(R.string.history_clear_text),
            stringResource(R.string.history_clear),
            onConfirm = vm::clear, onDismiss = { confirmClear = false }, icon = Icons.Default.DeleteSweep, destructive = true,
        )
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, vm: HistoryViewModel, onPrintAgain: () -> Unit, onDelete: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, e.id, e.plate, e.filePath) { value = vm.thumbnail(e) }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val t = thumb
                if (t != null) {
                    Image(
                        t.asImageBitmap(), stringResource(R.string.print_job_preview),
                        Modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    IconBadge(Icons.Default.ViewInAr, size = 56.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        e.name.ifBlank { stringResource(R.string.print_job) },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    ResultChip(e.result)
                    Text(
                        historyDetails(e),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    e.printerName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, stringResource(R.string.history_delete, e.name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(onClick = onPrintAgain, enabled = e.filePath != null) {
                    Icon(Icons.Default.Replay, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.history_print_again))
                }
            }
        }
    }
}

@Composable
private fun ResultChip(r: JobResult) {
    val (label, color) = when (r) {
        JobResult.FINISHED -> R.string.gcode_state_finish to StatusColors.ok
        JobResult.FAILED -> R.string.gcode_state_failed to StatusColors.error
        JobResult.STOPPED -> R.string.gcode_state_stopped to MaterialTheme.colorScheme.onSurfaceVariant
        JobResult.UNKNOWN -> R.string.history_result_unknown to MaterialTheme.colorScheme.onSurfaceVariant
    }
    StatusChip(stringResource(label), color)
}

/** "Dec 17, 2026 3:40 PM · 1 h 12 min · 41.8 g" (duration "≥ …" when the start wasn't seen). */
@Composable
private fun historyDetails(e: HistoryEntry): String {
    val parts = mutableListOf(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.startedAt)))
    val minutes = (e.durationMs / 60_000).toInt()
    val duration = formatMinutes(minutes)
    parts += if (e.startSeen) duration else stringResource(R.string.history_duration_at_least, duration)
    e.weightGrams?.let { parts += stringResource(R.string.print_sheet_weight, it) }
    return parts.joinToString(" · ")
}
