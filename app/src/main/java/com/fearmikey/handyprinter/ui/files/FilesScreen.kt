package com.fearmikey.handyprinter.ui.files

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import com.fearmikey.handyprinter.ui.common.PlatePreview
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.files.ProjectInfo
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.printer.HmsText
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.Tray
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.EmptyState
import com.fearmikey.handyprinter.ui.common.IconBadge
import com.fearmikey.handyprinter.ui.common.formatBytes
import com.fearmikey.handyprinter.ui.common.formatMinutes
import com.fearmikey.handyprinter.ui.common.parseRgba
import com.fearmikey.handyprinter.ui.history.HistoryScreen
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(vm: FilesViewModel = viewModel(), onAddPrinter: () -> Unit = {}) {
    val printer by vm.printer.collectAsState()
    val dir by vm.dir.collectAsState()
    val files by vm.files.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val transfer by vm.transfer.collectAsState()
    val printRequest by vm.printRequest.collectAsState()
    val state by vm.printerState.collectAsState()
    val overwrite by vm.overwrite.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    // Collected above the history overlay too: "Print again" reports a missing file right after closing it.
    LaunchedEffect(vm) { vm.messages.collectLatest { snackbar.showSnackbar(it) } }

    if (showHistory) {
        // Over the file list; Back returns to it. "Print again" closes it and opens the print sheet here.
        BackHandler { showHistory = false }
        HistoryScreen(
            onBack = { showHistory = false },
            onPrintAgain = { e -> showHistory = false; vm.printAgain(e) },
        )
        return
    }

    // System Back inside a folder goes up one level (at the top, AppRoot's handler returns to the Printer tab).
    BackHandler(enabled = printer != null && dir != "/") { vm.up() }

    var pendingDownload by remember { mutableStateOf<RemoteFile?>(null) }
    var confirmDelete by remember { mutableStateOf<RemoteFile?>(null) }
    var printAfterUpload by remember { mutableStateOf(false) }
    var showUploadOptions by remember { mutableStateOf(false) }
    var showFindModels by remember { mutableStateOf(false) }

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
                        Text(stringResource(R.string.files_title))
                        Text(
                            printer?.name ?: stringResource(R.string.no_printer),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (dir != "/") IconButton(onClick = vm::up) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.files_up)) }
                },
                actions = {
                    IconButton(onClick = { showHistory = true }) { Icon(Icons.Default.History, stringResource(R.string.history_title)) }
                    IconButton(onClick = { showFindModels = true }) { Icon(Icons.Default.TravelExplore, stringResource(R.string.find_models_title)) }
                    if (printer != null) IconButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, stringResource(R.string.action_refresh)) }
                },
            )
        },
        floatingActionButton = {
            if (printer != null) {
                ExtendedFloatingActionButton(
                    onClick = { showUploadOptions = true },
                    // The button hides its text from screen readers, so the icon carries the name.
                    icon = { Icon(Icons.Default.Upload, stringResource(R.string.action_upload)) },
                    text = { Text(stringResource(R.string.action_upload)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (printer == null) {
                EmptyState(
                    icon = Icons.Default.FolderOpen,
                    title = stringResource(R.string.files_no_printer_title),
                    message = stringResource(R.string.files_no_printer_message),
                ) {
                    Button(onClick = onAddPrinter, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_add_printer))
                    }
                }
                return@Column
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilesViewModel.QUICK_DIRS.forEach { (path, label) ->
                    FilterChip(selected = dir == path, onClick = { vm.open(path) }, label = { Text(stringResource(label)) })
                }
            }
            Breadcrumbs(dir, onOpen = vm::open)
            AnimatedVisibility(transfer != null) {
                transfer?.let { t -> TransferCard(t.label, t.bytes, t.total, onCancel = vm::cancelTransfer) }
            }
            PullToRefreshBox(isRefreshing = loading, onRefresh = vm::refresh, modifier = Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    error?.let { e ->
                        item { ErrorCard(e, onRetry = vm::refresh) }
                    }
                    if (!loading && error == null && files.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Default.FolderOpen,
                                title = stringResource(R.string.files_empty_title),
                                message = stringResource(R.string.files_empty_message),
                                modifier = Modifier.fillParentMaxSize(),
                            )
                        }
                    }
                    items(files, key = { it.path }) { f ->
                        FileRow(
                            f,
                            onOpen = { if (f.isDirectory) vm.open(f.path) else if (isPrintable(f)) vm.preparePrint(f) },
                            onPrint = { vm.preparePrint(f) },
                            onDownload = { pendingDownload = f; createDoc.launch(f.name) },
                            onDelete = { confirmDelete = f },
                        )
                    }
                }
            }
        }
    }

    if (showUploadOptions) {
        AlertDialog(
            onDismissRequest = { showUploadOptions = false },
            icon = { Icon(Icons.Default.Upload, null) },
            title = {
                val storage = stringResource(R.string.files_dir_storage)
                Text(stringResource(R.string.files_upload_title, dir.trimEnd('/').substringAfterLast('/').ifEmpty { storage }))
            },
            text = {
                Column {
                    Text(stringResource(R.string.files_upload_message))
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .clickable { printAfterUpload = !printAfterUpload },
                    ) {
                        Checkbox(checked = printAfterUpload, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                        Text(stringResource(R.string.files_upload_print_after))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showUploadOptions = false
                    openDoc.launch(arrayOf("*/*"))
                }) { Text(stringResource(R.string.files_upload_choose_file)) }
            },
            dismissButton = { TextButton(onClick = { showUploadOptions = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    confirmDelete?.let { f ->
        ConfirmDialog(
            stringResource(R.string.files_delete_title, f.name),
            stringResource(R.string.files_delete_message),
            stringResource(R.string.action_delete),
            onConfirm = { vm.delete(f) }, onDismiss = { confirmDelete = null }, icon = Icons.Default.Delete, destructive = true)
    }

    overwrite?.let { u ->
        ConfirmDialog(
            stringResource(R.string.files_overwrite_title, u.name),
            stringResource(R.string.files_overwrite_message),
            stringResource(R.string.files_overwrite_confirm),
            onConfirm = vm::confirmOverwrite, onDismiss = vm::cancelOverwrite, icon = Icons.Default.Upload, destructive = true,
        )
    }

    if (showFindModels) FindModelsDialog(onDismiss = { showFindModels = false })

    printRequest?.let { req -> PrintSheet(req, state, vm) }
}

/** Tappable path: Storage › model › sub. */
@Composable
private fun Breadcrumbs(dir: String, onOpen: (String) -> Unit) {
    val parts = dir.trim('/').split('/').filter { it.isNotEmpty() }
    val crumbs = listOf("/" to stringResource(R.string.files_dir_storage)) + parts.indices.map { i -> "/" + parts.take(i + 1).joinToString("/") to parts[i] }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { i, (path, label) ->
            val last = i == crumbs.lastIndex
            if (i > 0) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = { onOpen(path) },
                enabled = !last,
                contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.textButtonColors(disabledContentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

@Composable
private fun TransferCard(label: String, bytes: Long, total: Long, onCancel: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (total > 0) {
                    Text(
                        stringResource(R.string.files_transfer_percent, (bytes * 100 / total).coerceIn(0, 100).toInt()),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, stringResource(R.string.action_cancel), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { (bytes.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    strokeCap = StrokeCap.Round,
                )
                Text(
                    stringResource(R.string.files_transfer_progress, formatBytes(bytes), formatBytes(total)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CloudOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.files_storage_unavailable), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(start = 36.dp, top = 4.dp, end = 8.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(
                    onClick = onRetry,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) { Text(stringResource(R.string.action_retry)) }
            }
        }
    }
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
    val scheme = MaterialTheme.colorScheme
    data class Kind(val icon: ImageVector, val tint: Color, val container: Color)
    val kind = when {
        f.isDirectory -> Kind(Icons.Default.Folder, scheme.onSecondaryContainer, scheme.secondaryContainer)
        f.name.endsWith(".3mf", true) -> Kind(Icons.Default.ViewInAr, scheme.onPrimaryContainer, scheme.primaryContainer)
        f.name.endsWith(".gcode", true) -> Kind(Icons.Default.Description, scheme.onPrimaryContainer, scheme.primaryContainer)
        f.name.endsWith(".mp4", true) || f.name.endsWith(".avi", true) ->
            Kind(Icons.Default.Movie, scheme.onTertiaryContainer, scheme.tertiaryContainer)
        else -> Kind(Icons.AutoMirrored.Filled.InsertDriveFile, scheme.onSurfaceVariant, scheme.surfaceContainerHighest)
    }
    ListItem(
        modifier = Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(kind.icon, size = 40.dp, tint = kind.tint, container = kind.container) },
        headlineContent = { Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            if (!f.isDirectory) Text(stringResource(R.string.files_row_details, formatBytes(f.size), f.modified))
        },
        trailingContent = {
            if (f.isDirectory) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isPrintable(f)) {
                        FilledTonalIconButton(onClick = onPrint) { Icon(Icons.Default.Print, stringResource(R.string.files_print_file, f.name)) }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.action_more_options)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_download)) },
                                leadingIcon = { Icon(Icons.Default.Download, null) },
                                onClick = { menu = false; onDownload() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; onDelete() },
                            )
                        }
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrintSheet(req: PrintRequest, state: PrinterState, vm: FilesViewModel) {
    val project = req.project
    // "Print again" preselects the plate printed last time, if the file still has it.
    var plate by remember(project) {
        mutableIntStateOf(project?.plates?.firstOrNull { it.index == req.plate }?.index ?: project?.plates?.firstOrNull()?.index ?: 1)
    }
    val hasAms = state.ams.units.isNotEmpty()
    // Keyed on hasAms too: if the printer's report arrives after the sheet opens, re-suggest.
    var useAms by remember(project, hasAms) { mutableStateOf(hasAms) }
    var bedLeveling by remember { mutableStateOf(true) }
    var flowCali by remember { mutableStateOf(false) }
    var vibrationCali by remember { mutableStateOf(false) }
    var timelapse by remember { mutableStateOf(false) }
    val mapping: SnapshotStateList<Int> = remember(project, plate, hasAms) {
        (project?.let { vm.suggestMapping(it, plate, state) } ?: emptyList()).toMutableStateList()
    }
    val busy = state.gcodeState.isActive
    val unsliced = project?.sliced == false
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(onDismissRequest = vm::dismissPrint, sheetState = sheet) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(req.file.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                req.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.print_sheet_reading))
                }
                req.error != null -> SheetWarning(stringResource(R.string.print_sheet_read_error, req.error))
            }
            if (busy) SheetWarning(stringResource(R.string.print_sheet_busy))
            if (unsliced) {
                SheetWarning(stringResource(R.string.print_sheet_unsliced))
            }
            if (project != null) ProjectSection(project, plate, { plate = it }, state, useAms, mapping)
            if (!req.file.name.endsWith(".gcode", true)) {
                Text(stringResource(R.string.print_sheet_options), style = MaterialTheme.typography.titleSmall)
                Column(
                    Modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    if (hasAms) OptionRow(stringResource(R.string.print_sheet_use_ams), useAms) { useAms = it }
                    OptionRow(stringResource(R.string.print_sheet_bed_leveling), bedLeveling) { bedLeveling = it }
                    OptionRow(stringResource(R.string.print_sheet_flow_calibration), flowCali) { flowCali = it }
                    OptionRow(stringResource(R.string.print_sheet_vibration_calibration), vibrationCali) { vibrationCali = it }
                    OptionRow(stringResource(R.string.print_sheet_timelapse), timelapse) { timelapse = it }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                OutlinedButton(onClick = vm::dismissPrint, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    enabled = !req.loading && !busy && !unsliced,
                    onClick = {
                        vm.startPrint(req.file, plate, useAms, mapping.toList(), bedLeveling, flowCali, vibrationCali, timelapse)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Print, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_print))
                }
            }
        }
    }
}

@Composable
private fun SheetWarning(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.errorContainer)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
    }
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
        PlatePreview(it, 220.dp, MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceContainerHigh, Modifier.fillMaxWidth())
    }
    if (project.plates.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            project.plates.forEach { pl ->
                FilterChip(selected = pl.index == plate, onClick = { onPlate(pl.index) }, label = { Text(stringResource(R.string.print_sheet_plate, pl.index)) })
            }
        }
    }
    if (p != null && (p.predictionSeconds > 0 || p.weightGrams > 0)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            p.predictionSeconds.takeIf { it > 0 }?.let { StatPill(Icons.Default.Schedule, stringResource(R.string.print_sheet_duration, formatMinutes(it / 60))) }
            p.weightGrams.takeIf { it > 0 }?.let { StatPill(Icons.Default.Scale, stringResource(R.string.print_sheet_weight, it)) }
        }
    }
    if (useAms && p != null && p.filaments.isNotEmpty()) {
        Text(stringResource(R.string.print_sheet_filament_mapping), style = MaterialTheme.typography.titleSmall)
        val trays = state.ams.units.flatMap { it.trays }.filterNot { it.isEmpty } +
            listOfNotNull(state.ams.external?.takeUnless { it.isEmpty })
        Column(
            Modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            p.filaments.forEach { f ->
                val idx = f.id - 1
                if (idx !in mapping.indices) return@forEach
                MappingRow(f.type, f.color, mapping[idx], trays) { mapping[idx] = it }
            }
        }
    }
}

@Composable
private fun StatPill(icon: ImageVector, text: String) {
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun MappingRow(type: String, color: String, selected: Int, trays: List<Tray>, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Swatch(color, 22)
        Spacer(Modifier.width(8.dp))
        Text(type, Modifier.width(64.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 8.dp).size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(Modifier.weight(1f)) {
            val current = trays.firstOrNull { it.globalIndex == selected }
            OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), modifier = Modifier.fillMaxWidth()) {
                current?.let { Swatch(it.color, 18); Spacer(Modifier.width(8.dp)) }
                Text(
                    current?.let { stringResource(R.string.print_sheet_tray_with_type, trayLabel(it), it.type) }
                        ?: stringResource(R.string.print_sheet_choose_slot),
                    // Two lines: "AMS A, slot 1 · PETG" must not lose the material on a narrow phone.
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                trays.forEach { t ->
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.print_sheet_tray_with_type, trayLabel(t), t.type)) },
                        leadingIcon = { Swatch(t.color, 18) },
                        onClick = { onSelect(t.globalIndex); open = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun trayLabel(t: Tray): String =
    if (t.amsId == Tray.EXTERNAL_AMS_ID) stringResource(R.string.print_sheet_tray_external)
    else stringResource(R.string.ams_slot, HmsText.amsLetter(t.amsId), t.trayId + 1)

@Composable
private fun Swatch(hex: String, sizeDp: Int = 16) {
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape)
            .background(Color(parseRgba(hex.removePrefix("#").let { if (it.length == 6) it + "FF" else it })))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
