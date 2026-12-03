package com.fearmikey.handyprinter.ui.printer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Button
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.ui.theme.StatusColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterScreen(
    onAddPrinter: () -> Unit,
    onEditPrinter: (String) -> Unit,
    vm: PrinterViewModel = viewModel(),
) {
    val printers by vm.printers.collectAsState()
    val selected by vm.selected.collectAsState()
    val connection by vm.connection.collectAsState()
    val status by vm.status.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var fullscreen by remember { mutableStateOf(false) }

    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    PrinterPicker(printers, selected, status, onSelect = vm::select, onAdd = onAddPrinter)
                },
                actions = {
                    if (selected != null) {
                        IconButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, "Refresh status") }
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
        Column(Modifier.padding(padding).fillMaxSize()) {
            StatusBanner(status, onRetry = vm::retry, onEdit = { onEditPrinter(cfg.id) }, onTrust = vm::trustNewCertificate)
            CameraView(
                connection = conn,
                connected = status == ConnectionStatus.Connected,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                onFullscreen = { fullscreen = true },
            )
            var tab by rememberSaveable { mutableStateOf(0) }
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("Print", "Control", "Filament").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> PrintTab(vm, cfg)
                    1 -> ControlTab(vm, cfg)
                    else -> FilamentTab(vm)
                }
            }
        }
        if (fullscreen) FullscreenCamera(conn, status == ConnectionStatus.Connected) { fullscreen = false }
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
                        selected?.name ?: "No printer",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (selected != null) {
                        Text(
                            "${selected.model.displayName} · ${statusText(status)}",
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
                text = { Text("Add printer") },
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
        is ConnectionStatus.Failed -> StatusColors.warn
        ConnectionStatus.Disconnected -> StatusColors.idle
        else -> StatusColors.error
    }
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

fun statusText(status: ConnectionStatus) = when (status) {
    ConnectionStatus.Connected -> "Connected (LAN)"
    ConnectionStatus.Connecting -> "Connecting…"
    ConnectionStatus.Disconnected -> "Offline"
    is ConnectionStatus.Failed -> "Reconnecting"
    is ConnectionStatus.AuthFailed -> "Access denied"
    is ConnectionStatus.CertificateChanged -> "Certificate changed"
}

@Composable
private fun StatusBanner(
    status: ConnectionStatus,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    onTrust: (String) -> Unit,
) {
    val (text, actions) = when (status) {
        is ConnectionStatus.Failed -> "Can't reach the printer: ${status.message}" to
            listOf("Retry now" to onRetry)
        is ConnectionStatus.AuthFailed -> "${status.message}. The access code changes when LAN mode is toggled on the printer." to
            listOf("Edit printer" to onEdit, "Retry" to onRetry)
        is ConnectionStatus.CertificateChanged ->
            "The printer presented a different TLS certificate than the one pinned on first connection " +
                "(expected after a factory reset or mainboard swap). New fingerprint:\n${status.newFingerprint.chunked(4).joinToString(" ")}" to
                listOf("Trust new certificate" to { onTrust(status.newFingerprint) })
        else -> return
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                actions.forEach { (label, action) -> TextButton(onClick = action) { Text(label) } }
            }
        }
    }
}

@Composable
private fun NoPrinters(onAdd: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Print, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.padding(8.dp))
        Text("No printer yet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.padding(4.dp))
        Text(
            "Handy Printer talks to your printer directly over your local network: no account, " +
                "no cloud. Enable LAN Only mode on the printer, then add it here.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.padding(12.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add printer")
        }
    }
}

@Composable
private fun FullscreenCamera(connection: PrinterConnection, connected: Boolean, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CameraView(connection, connected, Modifier.fillMaxSize().align(Alignment.Center))
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Default.Close, "Close", tint = Color.White)
            }
        }
    }
}
