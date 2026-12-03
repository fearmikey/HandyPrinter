package com.fearmikey.handyprinter.ui.files

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.files.ProjectInfo
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.Tray
import com.fearmikey.handyprinter.service.formatMinutes
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.formatBytes
import com.fearmikey.handyprinter.ui.common.parseRgba

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(vm: FilesViewModel = viewModel()) {
    val printer by vm.printer.collectAsState()
    val dir by vm.dir.collectAsState()
    val files by vm.files.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val transfer by vm.transfer.collectAsState()
    val printRequest by vm.printRequest.collectAsState()
    val state by vm.printerState.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var pendingDownload by remember { mutableStateOf<RemoteFile?>(null) }
    var confirmDelete by remember { mutableStateOf<RemoteFile?>(null) }
    var printAfterUpload by remember { mutableStateOf(false) }
    var showUploadOptions by remember { mutableStateOf(false) }

    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f = pendingDownload
        if (uri != null && f != null) vm.download(f, uri)
        pendingDownload = null
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.upload(uri, printAfterUpload)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Printer storage")
                        Text(
                            printer?.name ?: "No printer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (dir != "/") IconButton(onClick = vm::up) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up") }
                },
                actions = { IconButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, "Refresh") } },
            )
        },
        floatingActionButton = {
            if (printer != null) {
                ExtendedFloatingActionButton(
                    onClick = { showUploadOptions = true },
                    icon = { Icon(Icons.Default.Upload, null) },
                    text = { Text("Upload") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (printer == null) {
                Text("Add a printer first.", Modifier.padding(24.dp))
                return@Column
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilesViewModel.QUICK_DIRS.forEach { (path, label) ->
                    FilterChip(selected = dir == path, onClick = { vm.open(path) }, label = { Text(label) })
                }
            }
            Text(
                dir,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            transfer?.let { t ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(t.label, style = MaterialTheme.typography.bodySmall)
                    if (t.total > 0) LinearProgressIndicator(progress = { (t.bytes.toFloat() / t.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            PullToRefreshBox(isRefreshing = loading, onRefresh = vm::refresh, modifier = Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize()) {
                    error?.let { e ->
                        item {
                            Text(
                                "Storage unavailable: $e",
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    if (!loading && error == null && files.isEmpty()) {
                        item { Text("This folder is empty.", Modifier.padding(16.dp)) }
                    }
                    items(files, key = { it.path }) { f ->
                        FileRow(
                            f,
                            onOpen = { if (f.isDirectory) vm.open(f.path) else if (isPrintable(f)) vm.preparePrint(f) },
                            onPrint = { vm.preparePrint(f) },
                            onDownload = { pendingDownload = f; createDoc.launch(f.name) },
                            onDelete = { confirmDelete = f },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (showUploadOptions) {
        AlertDialog(
            onDismissRequest = { showUploadOptions = false },
            title = { Text("Upload to $dir") },
            text = {
                Column {
                    Text("Pick a sliced .3mf or .gcode file. It is sent straight to the printer over your network.")
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = printAfterUpload, onCheckedChange = { printAfterUpload = it })
                        Text("Print after upload")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showUploadOptions = false
                    openDoc.launch(arrayOf("*/*"))
                }) { Text("Choose file") }
            },
            dismissButton = { TextButton(onClick = { showUploadOptions = false }) { Text("Cancel") } },
        )
    }

    confirmDelete?.let { f ->
        ConfirmDialog("Delete ${f.name}?", "The file is removed from the printer's storage.", "Delete",
            onConfirm = { vm.delete(f) }, onDismiss = { confirmDelete = null })
    }

    printRequest?.let { req -> PrintDialog(req, state, vm) }
}

private fun isPrintable(f: RemoteFile) =
    !f.isDirectory && (f.name.endsWith(".3mf", true) || f.name.endsWith(".gcode", true))

@Composable
private fun FileRow(
    f: RemoteFile,
    onOpen: () -> Unit,
    onPrint: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val icon = when {
        f.isDirectory -> Icons.Default.Folder
        f.name.endsWith(".3mf", true) -> Icons.Default.ViewInAr
        f.name.endsWith(".mp4", true) || f.name.endsWith(".avi", true) -> Icons.Default.Movie
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onOpen),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            if (!f.isDirectory) Text("${formatBytes(f.size)} · ${f.modified}")
        },
        trailingContent = {
            if (!f.isDirectory) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (isPrintable(f)) DropdownMenuItem(
                            text = { Text("Print") },
                            leadingIcon = { Icon(Icons.Default.Print, null) },
                            onClick = { menu = false; onPrint() },
                        )
                        DropdownMenuItem(
                            text = { Text("Download") },
                            leadingIcon = { Icon(Icons.Default.Download, null) },
                            onClick = { menu = false; onDownload() },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun PrintDialog(req: PrintRequest, state: PrinterState, vm: FilesViewModel) {
    val project = req.project
    var plate by remember(project) { mutableIntStateOf(project?.plates?.firstOrNull()?.index ?: 1) }
    val hasAms = state.ams.units.isNotEmpty()
    var useAms by remember(project) { mutableStateOf(hasAms) }
    var bedLeveling by remember { mutableStateOf(true) }
    var flowCali by remember { mutableStateOf(false) }
    var vibrationCali by remember { mutableStateOf(false) }
    var timelapse by remember { mutableStateOf(false) }
    val mapping: SnapshotStateList<Int> = remember(project, plate) {
        (project?.let { vm.suggestMapping(it, plate, state) } ?: emptyList()).toMutableStateList()
    }
    val busy = state.gcodeState.isActive

    AlertDialog(
        onDismissRequest = vm::dismissPrint,
        title = { Text(req.file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    req.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Reading project…")
                    }
                    req.error != null -> Text("Couldn't read the project: ${req.error}", color = MaterialTheme.colorScheme.error)
                }
                if (busy) Text("The printer is busy with another job.", color = MaterialTheme.colorScheme.error)
                if (project != null) ProjectSection(project, plate, { plate = it }, state, useAms, mapping)
                if (!req.file.name.endsWith(".gcode", true)) {
                    if (hasAms) OptionRow("Use AMS", useAms) { useAms = it }
                    OptionRow("Bed leveling", bedLeveling) { bedLeveling = it }
                    OptionRow("Flow calibration", flowCali) { flowCali = it }
                    OptionRow("Vibration calibration", vibrationCali) { vibrationCali = it }
                    OptionRow("Timelapse", timelapse) { timelapse = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !req.loading && !busy,
                onClick = {
                    vm.startPrint(req.file, plate, useAms, mapping.toList(), bedLeveling, flowCali, vibrationCali, timelapse)
                },
            ) { Text("Print") }
        },
        dismissButton = { TextButton(onClick = vm::dismissPrint) { Text("Cancel") } },
    )
}

@Composable
private fun ProjectSection(
    project: ProjectInfo,
    plate: Int,
    onPlate: (Int) -> Unit,
    state: PrinterState,
    useAms: Boolean,
    mapping: SnapshotStateList<Int>,
) {
    val p = project.plates.firstOrNull { it.index == plate }
    p?.thumbnail?.let {
        Image(
            it.asImageBitmap(), "Plate preview",
            Modifier.fillMaxWidth().height(160.dp).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
    }
    if (project.plates.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            project.plates.forEach { pl ->
                FilterChip(selected = pl.index == plate, onClick = { onPlate(pl.index) }, label = { Text("Plate ${pl.index}") })
            }
        }
    }
    if (p != null && (p.predictionSeconds > 0 || p.weightGrams > 0)) {
        Text(
            listOfNotNull(
                p.predictionSeconds.takeIf { it > 0 }?.let { "≈ ${formatMinutes(it / 60)}" },
                p.weightGrams.takeIf { it > 0 }?.let { "%.1f g".format(it) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (useAms && p != null && p.filaments.isNotEmpty()) {
        Text("Filament mapping", style = MaterialTheme.typography.titleSmall)
        val trays = state.ams.units.flatMap { it.trays }.filterNot { it.isEmpty } +
            listOfNotNull(state.ams.external?.takeUnless { it.isEmpty })
        p.filaments.forEach { f ->
            val idx = f.id - 1
            if (idx !in mapping.indices) return@forEach
            MappingRow(f.type, f.color, mapping[idx], trays) { mapping[idx] = it }
        }
    }
}

@Composable
private fun MappingRow(type: String, color: String, selected: Int, trays: List<Tray>, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Swatch(color)
        Spacer(Modifier.width(6.dp))
        Text(type, Modifier.width(56.dp), style = MaterialTheme.typography.bodyMedium)
        Text("→", Modifier.padding(horizontal = 6.dp))
        Box {
            val current = trays.firstOrNull { it.globalIndex == selected }
            TextButton(onClick = { open = true }) {
                current?.let { Swatch(it.color); Spacer(Modifier.width(6.dp)) }
                Text(current?.let { trayLabel(it) } ?: "Choose")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                trays.forEach { t ->
                    DropdownMenuItem(
                        text = { Text("${trayLabel(t)} · ${t.type}") },
                        leadingIcon = { Swatch(t.color) },
                        onClick = { onSelect(t.globalIndex); open = false },
                    )
                }
            }
        }
    }
}

private fun trayLabel(t: Tray) =
    if (t.amsId == Tray.EXTERNAL_AMS_ID) "External" else "AMS ${t.amsId + 1}-${'A' + t.trayId}"

@Composable
private fun Swatch(hex: String) {
    Box(Modifier.size(16.dp).clip(CircleShape).background(Color(parseRgba(hex.removePrefix("#").let { if (it.length == 6) it + "FF" else it }))))
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
