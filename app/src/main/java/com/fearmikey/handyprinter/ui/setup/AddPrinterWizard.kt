package com.fearmikey.handyprinter.ui.setup

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.ui.common.IconBadge
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.theme.StatusColors

private enum class WizardStep(@StringRes val title: Int) {
    PREPARE(R.string.wizard_prepare_title),
    FIND(R.string.wizard_find_title),
    CONNECT(R.string.wizard_connect_title),
    CHECK(R.string.wizard_check_title),
}

/**
 * First-run / add-printer walkthrough: prepare the printer (LAN Only + Developer mode), find it,
 * log in, then verify that it accepts commands ([AddPrinterViewModel.checkControl]).
 * The printer is saved after the Connect step; leaving from the check step keeps it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddPrinterWizard(vm: AddPrinterViewModel, onDone: () -> Unit) {
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var prepared by rememberSaveable { mutableStateOf(false) }
    // The ViewModel state was reset by AddPrinterScreen's vm.open(session, null) for this opening.
    val step = WizardStep.entries[stepIndex]
    val form by vm.form.collectAsState()
    val testing by vm.testing.collectAsState()
    val savedId by vm.savedId.collectAsState()

    // Logged in and saved: continue with the control check.
    LaunchedEffect(savedId) {
        if (savedId != null && step == WizardStep.CONNECT) {
            stepIndex = WizardStep.CHECK.ordinal
            vm.checkControl()
        }
    }
    // Listen for announcements while the user prepares the printer, so the list is ready.
    LaunchedEffect(step) {
        if (step == WizardStep.PREPARE || step == WizardStep.FIND) vm.startScan() else vm.stopScan()
    }
    DisposableEffect(Unit) { onDispose { vm.stopScan() } }

    val goBack: () -> Unit = {
        when (step) {
            WizardStep.FIND, WizardStep.CONNECT -> stepIndex--
            WizardStep.PREPARE, WizardStep.CHECK -> onDone()
        }
    }
    BackHandler(onBack = goBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.action_add_printer)) },
                navigationIcon = { IconButton(onClick = goBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    // Next to the button it enables: at the end of the instructions it started off-screen.
                    if (step == WizardStep.PREPARE) PreparedCheck(prepared) { prepared = it }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (step == WizardStep.FIND || step == WizardStep.CONNECT) {
                            TextButton(onClick = goBack) { Text(stringResource(R.string.action_back)) }
                        }
                        Spacer(Modifier.weight(1f))
                        when (step) {
                            WizardStep.PREPARE -> NextButton(R.string.wizard_continue, enabled = prepared) { stepIndex++ }
                            WizardStep.FIND -> NextButton(R.string.wizard_continue, enabled = isPlausibleHost(form.host)) { stepIndex++ }
                            WizardStep.CONNECT -> Row(Modifier.width(180.dp)) {
                                SaveButton(testing, stringResource(R.string.wizard_connect), vm::save, enabled = form.accessCode.isNotBlank())
                            }
                            WizardStep.CHECK -> NextButton(R.string.wizard_finish, enabled = true, onClick = onDone)
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StepHeader(step)
            when (step) {
                WizardStep.PREPARE -> PrepareStep()
                WizardStep.FIND -> FindStep(vm, form)
                WizardStep.CONNECT -> ConnectStep(vm, form)
                WizardStep.CHECK -> CheckStep(vm)
            }
        }
    }
}

@Composable
private fun NextButton(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(label)) }
}

@Composable
private fun StepHeader(step: WizardStep) {
    val total = WizardStep.entries.size
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.wizard_step_of, step.ordinal + 1, total),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        LinearProgressIndicator(
            progress = { (step.ordinal + 1f) / total },
            modifier = Modifier.fillMaxWidth(),
            strokeCap = StrokeCap.Round,
        )
        Text(stringResource(step.title), style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun Intro(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PrepareStep() {
    Intro(R.string.wizard_prepare_intro)
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Instruction(1, R.string.wizard_prepare_lan_title, R.string.wizard_prepare_lan_body)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Instruction(2, R.string.wizard_prepare_dev_title, R.string.wizard_prepare_dev_body)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Instruction(3, R.string.wizard_prepare_note_title, R.string.wizard_prepare_note_body)
        }
    }
    Callout(Icons.Default.Info, R.string.wizard_prepare_why_title, R.string.wizard_prepare_why_body)
    PrivacyNote()
}

@Composable
private fun PreparedCheck(prepared: Boolean, onPreparedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .toggleable(value = prepared, role = Role.Checkbox, onValueChange = onPreparedChange)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = prepared, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
        Text(stringResource(R.string.wizard_prepare_confirm), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Instruction(n: Int, @StringRes title: Int, @StringRes body: Int) {
    Row(verticalAlignment = Alignment.Top) {
        StepNumber(n)
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Callout(icon: ImageVector, @StringRes title: Int, @StringRes body: Int) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.secondaryContainer).padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
private fun FindStep(vm: AddPrinterViewModel, form: PrinterForm) {
    val discovered by vm.discovered.collectAsState()
    Intro(R.string.wizard_find_intro)
    DiscoveredSection(vm, form)
    if (discovered.any { it.host == form.host && it.connectMode.equals("cloud", true) }) {
        Callout(Icons.Default.WifiOff, R.string.setup_mode_cloud, R.string.wizard_find_cloud_warning)
    }
    SectionCard(stringResource(R.string.wizard_find_manual), icon = Icons.Default.Print) {
        HostField(form, vm)
    }
}

@Composable
private fun ConnectStep(vm: AddPrinterViewModel, form: PrinterForm) {
    val error by vm.error.collectAsState()
    var more by rememberSaveable { mutableStateOf(false) }
    Intro(R.string.wizard_connect_intro)
    SectionCard(stringResource(R.string.setup_connection), icon = Icons.Default.Key) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AccessCodeField(form, vm)
            NameField(form, vm)
            TextButton(onClick = { more = !more }) {
                Text(stringResource(if (more) R.string.wizard_fewer_options else R.string.wizard_more_options))
            }
            if (more) AdvancedFields(form, vm)
        }
    }
    error?.let { ErrorBanner(it) }
}

@Composable
private fun CheckStep(vm: AddPrinterViewModel) {
    val check by vm.controlCheck.collectAsState()
    ControlCheckResult(check, vm::checkControl)
}

/**
 * Result of [AddPrinterViewModel.checkControl] with a retry button for anything but success.
 * IDLE shows as running: the walkthrough starts the check on entry.
 */
@Composable
internal fun ControlCheckResult(check: ControlCheck, onCheck: () -> Unit) {
    when (check) {
        ControlCheck.IDLE, ControlCheck.RUNNING -> SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.wizard_check_running), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.wizard_check_running_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        ControlCheck.OK -> Outcome(Icons.Default.CheckCircle, StatusColors.ok, R.string.wizard_check_ok_title, R.string.wizard_check_ok_body)
        ControlCheck.REFUSED -> {
            Outcome(Icons.Default.ErrorOutline, StatusColors.error, R.string.wizard_check_refused_title, R.string.wizard_check_refused_body)
            SectionCard(stringResource(R.string.wizard_prepare_dev_title)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Step(1, stringResource(R.string.wizard_check_refused_step_1))
                    Step(2, stringResource(R.string.wizard_check_refused_step_2))
                    Step(3, stringResource(R.string.wizard_check_refused_step_3))
                }
            }
        }
        ControlCheck.UNCONFIRMED -> Outcome(Icons.AutoMirrored.Filled.HelpOutline, StatusColors.warn, R.string.wizard_check_unconfirmed_title, R.string.wizard_check_unconfirmed_body)
        ControlCheck.BUSY -> Outcome(Icons.Default.Schedule, StatusColors.info, R.string.wizard_check_busy_title, R.string.wizard_check_busy_body)
        ControlCheck.NOT_CONNECTED -> Outcome(Icons.Default.WifiOff, StatusColors.error, R.string.wizard_check_offline_title, R.string.wizard_check_offline_body)
    }
    if (check != ControlCheck.IDLE && check != ControlCheck.RUNNING && check != ControlCheck.OK) {
        OutlinedButton(onClick = onCheck, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.wizard_check_again))
        }
    }
}

@Composable
private fun Outcome(icon: ImageVector, color: Color, @StringRes title: Int, @StringRes body: Int) {
    SectionCard {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(icon, tint = color, container = color.copy(alpha = 0.14f))
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
