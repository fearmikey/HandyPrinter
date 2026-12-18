package com.fearmikey.handyprinter.ui.printer

import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.ConnectionError
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.printer.displayText
import com.fearmikey.handyprinter.ui.common.EmptyState
import com.fearmikey.handyprinter.ui.theme.StatusColors
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterScreen(
    onAddPrinter: () -> Unit,
    onEditPrinter: (String) -> Unit,
    onOpenSettings: () -> Unit,
    vm: PrinterViewModel = viewModel(),
) {
    val printers by vm.printers.collectAsState()
    val selected by vm.selected.collectAsState()
    val connection by vm.connection.collectAsState()
    val status by vm.status.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var fullscreen by remember { mutableStateOf(false) }
    val settings by vm.settings.collectAsState()
    val cameraHidden = settings.cameraHidden

    // collectLatest: a new confirmation replaces the one on screen instead of queueing behind it.
    // Refusals stay longer and can be dismissed: they explain what to change on the printer.
    LaunchedEffect(vm) {
        merge(
            vm.messages.map { it to false },
            vm.rejectionMessages.map { it to true },
        ).collectLatest { (text, rejected) ->
            if (rejected) snackbar.showSnackbar(text, withDismissAction = true, duration = SnackbarDuration.Long)
            else snackbar.showSnackbar(text)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    PrinterPicker(printers, selected, status, onSelect = vm::select, onAdd = onAddPrinter)
                },
                actions = {
                    if (selected != null) {
                        IconButton(onClick = { vm.setCameraHidden(!cameraHidden) }) {
                            Icon(
                                if (cameraHidden) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                stringResource(if (cameraHidden) R.string.printer_show_camera else R.string.printer_hide_camera),
                            )
                        }
                        IconButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, stringResource(R.string.printer_refresh_status)) }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val conn = connection
        val cfg = selected
        if (cfg == null || conn == null) {
            NoPrinters(onAddPrinter, Modifier.padding(padding))
            return@Scaffold
        }
        val pager = rememberPagerState { 3 }
        val scope = rememberCoroutineScope()
        val camera = @Composable { modifier: Modifier ->
            if (fullscreen) {
                // Not composed while the full-screen view runs: P1/A1 cameras serve one stream at a time,
                // and the inline player would otherwise keep a second connection open.
                Box(modifier.background(Color.Black))
            } else {
                CameraView(
                    connection = conn,
                    connected = !status.isStale,
                    modifier = modifier,
                    onFullscreen = { fullscreen = true },
                )
            }
        }
        val tabs = @Composable { modifier: Modifier ->
            Column(modifier) {
                PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                    listOf(
                        stringResource(R.string.printer_tab_print),
                        stringResource(R.string.printer_tab_control),
                        stringResource(R.string.printer_tab_filament),
                    ).forEachIndexed { i, label ->
                        Tab(
                            selected = pager.currentPage == i,
                            onClick = { scope.launch { pager.animateScrollToPage(i) } },
                            text = { Text(label, style = MaterialTheme.typography.titleSmall) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Swipe between Print / Control / Filament; each page keeps its own scroll position.
                HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (page) {
                            0 -> PrintTab(vm, cfg, onEditPresets = onOpenSettings)
                            1 -> ControlTab(vm, cfg)
                            else -> FilamentTab(vm)
                        }
                    }
                }
            }
        }
        Column(Modifier.padding(padding).fillMaxSize()) {
            StatusBanner(status, onRetry = vm::retry, onEdit = { onEditPrinter(cfg.id) }, onTrust = vm::trustNewCertificate)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                if (cameraHidden) {
                    // Hidden camera: not composed at all, so the stream stops and the tabs get the full height.
                    tabs(Modifier.fillMaxSize())
                } else if (maxWidth >= 600.dp && maxWidth > maxHeight) {
                    // Landscape / wide: a full-width 16:9 camera would be taller than the window and push
                    // the tabs off-screen, so put the camera beside the tabs, letterboxed in its pane.
                    Row(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.weight(0.55f).fillMaxHeight().padding(12.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            camera(Modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large))
                        }
                        tabs(Modifier.weight(0.45f).fillMaxHeight())
                    }
                } else {
                    val cameraMaxHeight = maxHeight * 0.45f
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp), contentAlignment = Alignment.Center) {
                            camera(
                                Modifier.fillMaxWidth().heightIn(max = cameraMaxHeight).aspectRatio(16f / 9f)
                                    .clip(MaterialTheme.shapes.large),
                            )
                        }
                        tabs(Modifier.weight(1f))
                    }
                }
            }
        }
        if (fullscreen) FullscreenCamera(conn, !status.isStale) { fullscreen = false }
    }
}

@Composable
private fun PrinterPicker(
    printers: List<PrinterConfig>,
    selected: PrinterConfig?,
    status: ConnectionStatus,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(MaterialTheme.shapes.small),
        ) {
            TextButton(onClick = { open = true }) {
                StatusDot(status)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        selected?.name ?: stringResource(R.string.no_printer),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (selected != null) {
                        Text(
                            stringResource(R.string.printer_model_status, selected.model.displayName, statusText(status)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(Icons.Default.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            printers.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.name) },
                    leadingIcon = { Icon(Icons.Default.Print, null) },
                    trailingIcon = { if (p.id == selected?.id) Icon(Icons.Default.Check, null) },
                    onClick = { onSelect(p.id); open = false },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_add_printer)) },
                leadingIcon = { Icon(Icons.Default.Add, null) },
                onClick = { open = false; onAdd() },
            )
        }
    }
}

@Composable
fun StatusDot(status: ConnectionStatus) {
    val color = when (status) {
        ConnectionStatus.Connected -> StatusColors.ok
        ConnectionStatus.Connecting -> StatusColors.warn
        is ConnectionStatus.Failed -> if (status.retrying) StatusColors.warn else StatusColors.error
        ConnectionStatus.Disconnected -> StatusColors.idle
        else -> StatusColors.error
    }
    // Pulse while the connection is still being (re)established.
    val pulsing = status == ConnectionStatus.Connecting || (status is ConnectionStatus.Failed && status.retrying)
    val alpha = if (pulsing) {
        val t = rememberInfiniteTransition(label = "statusPulse")
        t.animateFloat(1f, 0.3f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "alpha").value
    } else 1f
    Box(Modifier.size(10.dp).alpha(alpha).clip(CircleShape).background(color))
}

/**
 * Short status label. A [ConnectionStatus.Failed] that doesn't retry (wrong serial) needs the
 * user, so it must not say "Reconnecting".
 */
@StringRes
internal fun statusLabelRes(status: ConnectionStatus): Int = when (status) {
    ConnectionStatus.Connected -> R.string.printer_status_connected
    ConnectionStatus.Connecting -> R.string.printer_status_connecting
    ConnectionStatus.Disconnected -> R.string.printer_status_offline
    is ConnectionStatus.Failed -> when {
        status.retrying -> R.string.printer_status_reconnecting
        status.error is ConnectionError.SubscribeRejected -> R.string.printer_status_serial_rejected
        else -> R.string.printer_status_failed
    }
    is ConnectionStatus.AuthFailed -> R.string.printer_status_access_denied
    is ConnectionStatus.CertificateChanged -> R.string.printer_status_certificate_changed
}

@Composable
fun statusText(status: ConnectionStatus) = stringResource(statusLabelRes(status))

private class Banner(val icon: ImageVector, val title: String, val text: String, val actions: List<Pair<String, () -> Unit>>)

@Composable
private fun StatusBanner(
    status: ConnectionStatus,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    onTrust: (String) -> Unit,
) {
    val b = when (status) {
        is ConnectionStatus.Failed -> if (status.retrying) {
            Banner(Icons.Default.WifiOff, stringResource(R.string.printer_banner_unreachable_title), status.error.displayText(),
                listOf(stringResource(R.string.printer_banner_retry_now) to onRetry))
        } else {
            // No automatic retries (e.g. the printer rejected the serial): the user has to fix the printer entry.
            Banner(Icons.Default.WifiOff, stringResource(R.string.printer_banner_failed_title), status.error.displayText(),
                listOf(stringResource(R.string.printer_banner_edit_printer) to onEdit, stringResource(R.string.action_retry) to onRetry))
        }
        is ConnectionStatus.AuthFailed -> Banner(Icons.Default.Lock, stringResource(R.string.printer_status_access_denied),
            stringResource(R.string.printer_banner_auth_text, status.error.displayText()),
            listOf(stringResource(R.string.printer_banner_edit_printer) to onEdit, stringResource(R.string.action_retry) to onRetry))
        is ConnectionStatus.CertificateChanged -> Banner(Icons.Default.GppMaybe, stringResource(R.string.printer_status_certificate_changed),
            stringResource(R.string.printer_banner_cert_text, status.newFingerprint.chunked(4).joinToString(" ")),
            listOf(stringResource(R.string.printer_banner_trust_cert) to { onTrust(status.newFingerprint) }))
        else -> return
    }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(b.icon, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(12.dp))
                Text(b.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                b.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(start = 36.dp, end = 8.dp),
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                b.actions.forEach { (label, action) ->
                    TextButton(
                        onClick = action,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                    ) { Text(label) }
                }
            }
        }
    }
}

@Composable
private fun NoPrinters(onAdd: () -> Unit, modifier: Modifier) {
    EmptyState(
        icon = Icons.Default.Print,
        title = stringResource(R.string.printer_empty_title),
        message = stringResource(R.string.printer_empty_message),
        modifier = modifier,
    ) {
        Button(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_add_printer))
        }
    }
}

@Composable
private fun FullscreenCamera(connection: PrinterConnection, connected: Boolean, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CameraView(connection, connected, Modifier.fillMaxSize().align(Alignment.Center))
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.action_close), tint = Color.White)
            }
        }
    }
}
