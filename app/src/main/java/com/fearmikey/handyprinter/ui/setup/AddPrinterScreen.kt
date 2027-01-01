package com.fearmikey.handyprinter.ui.setup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.data.CameraMode
import com.fearmikey.handyprinter.data.PrinterModel
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.ui.common.IconBadge
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.StatusChip
import com.fearmikey.handyprinter.ui.theme.StatusColors
import java.util.UUID

/** New printers go through [AddPrinterWizard]; editing an existing printer uses the single form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPrinterScreen(editId: String?, onDone: () -> Unit, vm: AddPrinterViewModel = viewModel(key = "add-printer")) {
    // New id each time the screen opens, kept across rotation. Opening the session before the
    // state is read means a re-opened screen never flashes the previous printer's values (or the
    // previous walkthrough's step / check result).
    val session = rememberSaveable { UUID.randomUUID().toString() }
    remember(session, editId) { vm.open(session, editId); true }
    val close by rememberUpdatedState(onDone)
    LaunchedEffect(vm) { vm.done.collect { close() } }
    if (editId == null) {
        AddPrinterWizard(vm, onDone)
        return
    }
    val form by vm.form.collectAsState()
    val testing by vm.testing.collectAsState()
    val error by vm.error.collectAsState()
    val check by vm.controlCheck.collectAsState()
    val certPrompt by vm.certPrompt.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setup_title_edit)) },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.setup_remove_printer)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(stringResource(R.string.setup_connection), icon = Icons.Default.Settings) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(form, vm)
                    HostField(form, vm)
                    AccessCodeField(form, vm)
                    AdvancedFields(form, vm)
                }
            }

            error?.let { ErrorBanner(it) }

            SaveButton(testing, stringResource(R.string.setup_test_and_save), vm::save)

            // Printers added before the walkthrough existed never had their control checked.
            if (check == ControlCheck.IDLE) {
                SectionCard(stringResource(R.string.wizard_check_title), icon = Icons.Default.CheckCircle) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(R.string.setup_check_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = vm::checkControl, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.setup_check_run))
                        }
                    }
                }
            } else {
                ControlCheckResult(check, vm::checkControl)
            }

            SectionCard(stringResource(R.string.setup_howto_title), icon = Icons.AutoMirrored.Filled.HelpOutline) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Step(1, stringResource(R.string.setup_step_1))
                    Step(2, stringResource(R.string.setup_step_2))
                    Step(3, stringResource(R.string.setup_step_3))
                    Step(4, stringResource(R.string.setup_step_4))
                }
                Spacer(Modifier.height(12.dp))
                PrivacyNote()
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            stringResource(R.string.setup_remove_title),
            stringResource(R.string.setup_remove_text, form.name),
            stringResource(R.string.action_remove),
            onConfirm = vm::delete, onDismiss = { confirmDelete = false }, destructive = true)
    }

    if (certPrompt != null) {
        CertChangedDialog(vm)
    }
}

/** The probe saw another certificate than the pinned one: save only when the user says so. */
@Composable
internal fun CertChangedDialog(vm: AddPrinterViewModel) {
    ConfirmDialog(
        stringResource(R.string.setup_cert_changed_title),
        stringResource(R.string.setup_warning_cert_changed),
        stringResource(R.string.setup_cert_changed_save),
        onConfirm = vm::confirmCertChange, onDismiss = vm::dismissCertChange,
        icon = Icons.Default.GppMaybe,
    )
}

private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$""")
private val HOSTNAME = Regex("""^(?=.{1,253}$)([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)(\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*$""")

/** Loose check for the IP field: a valid IPv4 address, or a host name that isn't a malformed IP. */
internal fun isPlausibleHost(h: String): Boolean =
    IPV4.matches(h) || (HOSTNAME.matches(h) && !h.all { it.isDigit() || it == '.' })

/** Printers announcing themselves on this network; tapping one fills host, serial and model. */
@Composable
internal fun DiscoveredSection(vm: AddPrinterViewModel, form: PrinterForm) {
    val discovered by vm.discovered.collectAsState()
    val scanning by vm.scanning.collectAsState()
    SectionCard(
        stringResource(R.string.setup_discovered_title),
        icon = Icons.Default.Wifi,
        action = {
            if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else OutlinedButton(onClick = vm::startScan) { Text(stringResource(R.string.setup_scan)) }
        },
    ) {
        if (discovered.isEmpty()) {
            Text(
                stringResource(if (scanning) R.string.setup_scanning else R.string.setup_none_found),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            discovered.forEach { p ->
                DiscoveredCard(
                    name = p.name,
                    model = PrinterModel.fromCode(p.modelCode).displayName,
                    host = p.host,
                    mode = p.connectMode,
                    selected = form.host == p.host,
                ) { vm.pick(p) }
            }
        }
    }
}

@Composable
internal fun NameField(form: PrinterForm, vm: AddPrinterViewModel) {
    OutlinedTextField(
        value = form.name, onValueChange = { v -> vm.update { it.copy(name = v) } },
        label = { Text(stringResource(R.string.setup_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun HostField(form: PrinterForm, vm: AddPrinterViewModel) {
    val hostInvalid = form.host.isNotEmpty() && !isPlausibleHost(form.host)
    OutlinedTextField(
        value = form.host, onValueChange = { v -> vm.update { it.copy(host = v.trim()) } },
        label = { Text(stringResource(R.string.setup_ip)) }, placeholder = { Text(stringResource(R.string.setup_ip_placeholder)) },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
        isError = hostInvalid,
        supportingText = {
            Text(stringResource(if (hostInvalid) R.string.setup_ip_invalid else R.string.setup_ip_hint))
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
}

@Composable
internal fun AccessCodeField(form: PrinterForm, vm: AddPrinterViewModel) {
    var showCode by remember { mutableStateOf(false) }
    // Access codes are 8 characters on current firmware; only hint, don't block, in case that changes.
    val codeLen = form.accessCode.length
    OutlinedTextField(
        value = form.accessCode, onValueChange = { v -> vm.update { it.copy(accessCode = v.trim()) } },
        label = { Text(stringResource(R.string.setup_access_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        supportingText = {
            Row {
                Text(
                    stringResource(if (codeLen in 1..7 || codeLen > 8) R.string.setup_access_code_length else R.string.setup_access_code_hint),
                    modifier = Modifier.weight(1f),
                )
                Text(stringResource(R.string.setup_access_code_counter, codeLen))
            }
        },
        visualTransformation = if (showCode) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { showCode = !showCode }) {
                Icon(if (showCode) Icons.Default.VisibilityOff else Icons.Default.Visibility, stringResource(R.string.setup_show_code))
            }
        },
    )
}

/** Serial, model and camera: usually detected, so the walkthrough tucks them away. */
@Composable
internal fun AdvancedFields(form: PrinterForm, vm: AddPrinterViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = form.serial, onValueChange = { v -> vm.update { it.copy(serial = v.trim().uppercase()) } },
            label = { Text(stringResource(R.string.setup_serial)) },
            supportingText = { Text(stringResource(R.string.setup_serial_hint)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        ModelPicker(form.modelCode, form.serial) { code -> vm.update { it.copy(modelCode = code) } }
        CameraPicker(form.cameraMode) { m -> vm.update { it.copy(cameraMode = m) } }
    }
}

/**
 * Why saving failed. It sits below the fields, where the keyboard used to cover it (the button then
 * seemed to do nothing), so showing it closes the keyboard and scrolls it into view.
 */
@Composable
internal fun ErrorBanner(text: String) {
    val keyboard = LocalSoftwareKeyboardController.current
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(text) {
        keyboard?.hide()
        requester.bringIntoView()
    }
    Row(
        Modifier.fillMaxWidth().bringIntoViewRequester(requester)
            .semantics { liveRegion = LiveRegionMode.Polite }.clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.errorContainer).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
        Spacer(Modifier.width(12.dp))
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun SaveButton(testing: Boolean, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled && !testing, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        if (testing) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_testing))
        } else Text(label)
    }
}

@Composable
internal fun PrivacyNote() {
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Default.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.setup_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiscoveredCard(name: String, model: String, host: String, mode: String, selected: Boolean, onPick: () -> Unit) {
    val lan = mode.equals("lan", true)
    val cloud = mode.equals("cloud", true)
    OutlinedCard(
        onClick = onPick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Default.Print)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.setup_discovered_summary, model, host), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    lan -> StatusChip(stringResource(R.string.setup_mode_lan), StatusColors.ok)
                    cloud -> StatusChip(stringResource(R.string.setup_mode_cloud), StatusColors.warn)
                    mode.isNotBlank() -> StatusChip(mode, StatusColors.idle)
                }
            }
            if (selected) Icon(Icons.Default.CheckCircle, stringResource(R.string.setup_selected), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        StepNumber(n)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
internal fun StepNumber(n: Int) {
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun ModelPicker(modelCode: String, serial: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val model = PrinterModel.fromCode(modelCode).takeIf { it != PrinterModel.UNKNOWN } ?: PrinterModel.fromSerial(serial)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.setup_model, if (model == PrinterModel.UNKNOWN) stringResource(R.string.setup_model_auto) else model.displayName))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PrinterModel.entries.forEach { m ->
                DropdownMenuItem(
                    text = { Text(if (m == PrinterModel.UNKNOWN) stringResource(R.string.setup_model_other) else m.displayName) },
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
            Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.setup_camera, stringResource(mode.labelRes))) }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CameraMode.entries.forEach { m ->
                DropdownMenuItem(text = { Text(stringResource(m.labelRes)) }, onClick = { onPick(m); open = false })
            }
        }
    }
}
