package com.fearmikey.handyprinter.ui.setup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.data.CameraMode
import com.fearmikey.handyprinter.data.PrinterModel
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.SectionCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPrinterScreen(editId: String?, onDone: () -> Unit, vm: AddPrinterViewModel = viewModel(key = "add-$editId")) {
    LaunchedEffect(editId) { vm.load(editId) }
    val form by vm.form.collectAsState()
    val discovered by vm.discovered.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val testing by vm.testing.collectAsState()
    val error by vm.error.collectAsState()
    val saved by vm.saved.collectAsState()
    var showCode by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(saved) { if (saved) onDone() }
    DisposableEffect(Unit) {
        if (editId == null) vm.startScan()
        onDispose { vm.stopScan() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (editId == null) "Add printer" else "Edit printer") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (editId != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Remove printer") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (editId == null) {
                SectionCard(
                    "Printers on this network",
                    action = {
                        if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else OutlinedButton(onClick = vm::startScan) { Text("Scan") }
                    },
                ) {
                    if (discovered.isEmpty()) {
                        Text(
                            if (scanning) "Listening for printer announcements… Printers announce themselves every few seconds."
                            else "No printers found. You can still enter the IP address below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    discovered.forEach { p ->
                        ListItem(
                            modifier = Modifier.clickable { vm.pick(p) },
                            leadingContent = { Icon(Icons.Default.Print, null) },
                            headlineContent = { Text(p.name) },
                            supportingContent = {
                                val mode = when (p.connectMode.lowercase()) {
                                    "lan" -> "LAN only mode"
                                    "cloud" -> "cloud mode: enable LAN only mode for full control"
                                    else -> p.connectMode
                                }
                                Text("${PrinterModel.fromCode(p.modelCode).displayName} · ${p.host} · $mode")
                            },
                        )
                    }
                }
            }

            SectionCard("Connection") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = form.name, onValueChange = { v -> vm.update { it.copy(name = v) } },
                        label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = form.host, onValueChange = { v -> vm.update { it.copy(host = v.trim()) } },
                        label = { Text("IP address") }, placeholder = { Text("192.168.1.50") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        value = form.accessCode, onValueChange = { v -> vm.update { it.copy(accessCode = v.trim()) } },
                        label = { Text("Access code") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (showCode) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showCode = !showCode }) {
                                Icon(if (showCode) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Show code")
                            }
                        },
                    )
                    OutlinedTextField(
                        value = form.serial, onValueChange = { v -> vm.update { it.copy(serial = v.trim().uppercase()) } },
                        label = { Text("Serial number (optional)") },
                        supportingText = { Text("Read from the printer's certificate if left empty") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    ModelPicker(form.modelCode, form.serial) { code -> vm.update { it.copy(modelCode = code) } }
                    CameraPicker(form.cameraMode) { m -> vm.update { it.copy(cameraMode = m) } }
                }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Button(onClick = vm::save, enabled = !testing, modifier = Modifier.fillMaxWidth()) {
                if (testing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Testing connection…")
                } else Text("Test connection & save")
            }

            SectionCard("How to enable LAN access") {
                Text(
                    "1. On the printer's screen open Settings → Network (WLAN).\n" +
                        "2. Turn on LAN Only mode. The printer then stops using the vendor cloud.\n" +
                        "3. Note the IP address and the access code shown there.\n" +
                        "4. Newer firmware also has a Developer mode toggle next to LAN Only mode; " +
                        "turn it on so third-party apps may control the printer.\n\n" +
                        "Everything stays on your network: status over MQTT (port 8883), files over FTPS (990), " +
                        "camera on 322 or 6000, all TLS-encrypted. The printer's certificate is pinned on first connect.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog("Remove printer?", "${form.name} and its access code are removed from this device.", "Remove",
            onConfirm = vm::delete, onDismiss = { confirmDelete = false })
    }
}

@Composable
private fun ModelPicker(modelCode: String, serial: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val model = PrinterModel.fromCode(modelCode).takeIf { it != PrinterModel.UNKNOWN } ?: PrinterModel.fromSerial(serial)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Model: ${if (model == PrinterModel.UNKNOWN) "auto-detect" else model.displayName}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PrinterModel.entries.forEach { m ->
                DropdownMenuItem(
                    text = { Text(if (m == PrinterModel.UNKNOWN) "Other / auto-detect" else m.displayName) },
                    onClick = { onPick(m.codes.firstOrNull().orEmpty()); open = false },
                )
            }
        }
    }
}

@Composable
private fun CameraPicker(mode: CameraMode, onPick: (CameraMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Camera: ${mode.label}") }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CameraMode.entries.forEach { m ->
                DropdownMenuItem(text = { Text(m.label) }, onClick = { onPick(m); open = false })
            }
        }
    }
}
