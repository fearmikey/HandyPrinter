package com.fearmikey.handyprinter.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.History
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.fearmikey.handyprinter.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fearmikey.handyprinter.appContainer
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.fearmikey.handyprinter.data.AppSettings
import com.fearmikey.handyprinter.data.TempPreset
import com.fearmikey.handyprinter.data.ThemeMode
import com.fearmikey.handyprinter.ui.common.ConfirmDialog
import com.fearmikey.handyprinter.printer.Simulators
import com.fearmikey.handyprinter.ui.common.IconBadge
import com.fearmikey.handyprinter.ui.common.SectionCard
import com.fearmikey.handyprinter.ui.common.AppVersion
import com.fearmikey.handyprinter.ui.common.WhatsNewDialog
import com.fearmikey.handyprinter.ui.theme.supportsDynamicColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onAddPrinter: () -> Unit,
    onEditPrinter: (String) -> Unit,
    /** Opened from "Edit presets": scroll the presets section into view once. */
    scrollToPresets: Boolean = false,
    onScrolledToPresets: () -> Unit = {},
) {
    val context = LocalContext.current
    val store = context.appContainer.store
    val printers by store.printers.collectAsState()
    val settings by store.settings.collectAsState()
    val appVersion = remember(context) { AppVersion.of(context) }
    val version = appVersion.name
    var showWhatsNew by remember { mutableStateOf(false) }
    if (showWhatsNew) {
        WhatsNewDialog(version, onDismiss = {
            showWhatsNew = false
            if (appVersion.code > 0) store.markWhatsNewSeen(appVersion.code)
        })
    }
    val snackbar = remember { SnackbarHostState() }
    val scroll = rememberScrollState()
    var presetsTop by remember { mutableIntStateOf(-1) }
    LaunchedEffect(scrollToPresets, presetsTop) {
        if (scrollToPresets && presetsTop >= 0) {
            scroll.animateScrollTo(presetsTop)
            onScrolledToPresets()
        }
    }
    // Re-read on every resume: the user may have just changed it in system settings.
    var notificationsOn by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(scroll).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val listColors = ListItemDefaults.colors(containerColor = Color.Transparent)
            SectionCard(stringResource(R.string.settings_printers), icon = Icons.Default.Print) {
                printers.forEach { p ->
                    ListItem(
                        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { onEditPrinter(p.id) },
                        colors = listColors,
                        leadingContent = { IconBadge(Icons.Default.Print, size = 36.dp) },
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text(stringResource(R.string.settings_printer_summary, p.model.displayName, p.host)) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    )
                }
                ListItem(
                    modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onAddPrinter),
                    colors = listColors,
                    leadingContent = {
                        IconBadge(
                            Icons.Default.Add, size = 36.dp,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.action_add_printer), color = MaterialTheme.colorScheme.primary) },
                )
                // Debug builds only: the release Simulators returns null, so this is never shown there.
                if (remember { Simulators.sampleConfig() } != null) {
                    ListItem(
                        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable {
                            Simulators.sampleConfig()?.let { store.upsert(it); store.select(it.id) }
                        },
                        colors = listColors,
                        leadingContent = { Icon(Icons.Default.BugReport, null) },
                        headlineContent = { Text("Add simulated P1S (debug)") },
                        supportingContent = { Text("In-app fake printer, no network traffic") },
                    )
                }
                printers.forEach { p ->
                    val sim = context.appContainer.connections.get(p.id)?.simulator ?: return@forEach
                    Text("${p.name}: test events", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        sim.events.forEach { (id, label) ->
                            SuggestionChip(onClick = { sim.trigger(id) }, label = { Text(label) })
                        }
                    }
                }
            }

            SectionCard(stringResource(R.string.settings_appearance), icon = Icons.Default.Palette) {
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val modes = listOf(
                    Triple(ThemeMode.SYSTEM, R.string.settings_theme_system, Icons.Default.BrightnessAuto),
                    Triple(ThemeMode.LIGHT, R.string.settings_theme_light, Icons.Default.LightMode),
                    Triple(ThemeMode.DARK, R.string.settings_theme_dark, Icons.Default.DarkMode),
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
                    modes.forEachIndexed { i, (mode, label, icon) ->
                        SegmentedButton(
                            selected = settings.themeMode == mode,
                            onClick = { store.updateSettings { it.copy(themeMode = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                            icon = { SegmentedButtonDefaults.Icon(settings.themeMode == mode) { Icon(icon, null, Modifier.size(SegmentedButtonDefaults.IconSize)) } },
                            label = { Text(stringResource(label), maxLines = 1) },
                        )
                    }
                }
                if (supportsDynamicColor) {
                    SettingSwitch(
                        stringResource(R.string.settings_dynamic_color),
                        stringResource(R.string.settings_dynamic_color_desc),
                        settings.dynamicColor,
                    ) { v -> store.updateSettings { it.copy(dynamicColor = v) } }
                }
                SettingSwitch(
                    stringResource(R.string.settings_pure_black),
                    stringResource(R.string.settings_pure_black_desc),
                    settings.pureBlack,
                    enabled = settings.themeMode != ThemeMode.LIGHT,
                ) { v -> store.updateSettings { it.copy(pureBlack = v) } }
            }

            SectionCard(stringResource(R.string.settings_notifications), icon = Icons.Default.Notifications) {
                if (!notificationsOn) NotificationsOffHint()
                SettingSwitch(
                    stringResource(R.string.settings_background_monitor),
                    stringResource(R.string.settings_background_monitor_desc),
                    settings.backgroundMonitor,
                ) { v -> store.updateSettings { it.copy(backgroundMonitor = v) } }
                // Only the background monitor posts these, and only if Android lets the app notify:
                // otherwise show them off and disabled instead of "on" switches that do nothing.
                val alertsPossible = notificationsOn && settings.backgroundMonitor
                val alertsHint = if (notificationsOn && !settings.backgroundMonitor) stringResource(R.string.settings_notify_needs_monitor) else null
                SettingSwitch(stringResource(R.string.settings_notify_finish), alertsHint, settings.notifyOnFinish && alertsPossible, enabled = alertsPossible) { v ->
                    store.updateSettings { it.copy(notifyOnFinish = v) }
                }
                SettingSwitch(stringResource(R.string.settings_notify_error), alertsHint, settings.notifyOnError && alertsPossible, enabled = alertsPossible) { v ->
                    store.updateSettings { it.copy(notifyOnError = v) }
                }
                PartReadySetting(
                    on = settings.notifyPartReady && alertsPossible,
                    tempC = settings.partReadyTempC,
                    enabled = alertsPossible,
                    hint = alertsHint,
                    onToggle = { v -> store.updateSettings { it.copy(notifyPartReady = v) } },
                    onTemp = { t -> store.updateSettings { it.copy(partReadyTempC = t) } },
                )
            }

            SectionCard(stringResource(R.string.settings_controls), icon = Icons.Default.Tune) {
                SettingSwitch(stringResource(R.string.settings_confirm_print_actions), null, settings.confirmPrintActions) { v ->
                    store.updateSettings { s: AppSettings -> s.copy(confirmPrintActions = v) }
                }
            }

            val deletedLabel = stringResource(R.string.settings_preset_deleted)
            val undoLabel = stringResource(R.string.action_undo)
            val scope = rememberCoroutineScope()
            TempPresetsSection(
                presets = settings.tempPresets,
                onChange = { list -> store.updateSettings { it.copy(tempPresets = list) } },
                onDeleted = { before, name ->
                    scope.launch {
                        val r = snackbar.showSnackbar(deletedLabel.format(name), undoLabel, duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) store.updateSettings { it.copy(tempPresets = before) }
                    }
                },
                modifier = Modifier.onGloballyPositioned { presetsTop = it.positionInParent().y.toInt() },
            )

            PrintHistorySection()

            SectionCard(stringResource(R.string.settings_about), icon = Icons.Default.Info) {
                Text(stringResource(R.string.settings_about_version, version), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.settings_about_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.settings_about_source),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                ListItem(
                    modifier = Modifier.padding(top = 4.dp).clip(MaterialTheme.shapes.medium).clickable { showWhatsNew = true },
                    colors = listColors,
                    leadingContent = { Icon(Icons.Default.NewReleases, null) },
                    headlineContent = { Text(stringResource(R.string.settings_whats_new)) },
                    supportingContent = { Text(stringResource(R.string.settings_whats_new_desc, version)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                )
            }
        }
    }
}

/** Print history: how many jobs are kept, and Clear history (the list itself opens from the Files tab). */
@Composable
private fun PrintHistorySection() {
    val history = LocalContext.current.appContainer.history
    val entries by history.entries.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    SectionCard(stringResource(R.string.settings_print_history), icon = Icons.Default.History) {
        Text(
            pluralStringResource(R.plurals.settings_print_history_count, entries.size, entries.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { confirm = true }, enabled = entries.isNotEmpty()) { Text(stringResource(R.string.history_clear)) }
    }
    if (confirm) {
        ConfirmDialog(
            stringResource(R.string.history_clear_title),
            stringResource(R.string.history_clear_text),
            stringResource(R.string.history_clear),
            onConfirm = history::clear, onDismiss = { confirm = false }, icon = Icons.Default.History, destructive = true,
        )
    }
}

/** Editable preheat presets (shown as chips on the Print tab and in the temperature dialogs). */
@Composable
private fun TempPresetsSection(
    presets: List<TempPreset>,
    onChange: (List<TempPreset>) -> Unit,
    onDeleted: (before: List<TempPreset>, name: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Index being edited; -1 = adding a new preset.
    var editing by remember { mutableStateOf<Int?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    SectionCard(
        stringResource(R.string.settings_temp_presets),
        modifier = modifier,
        icon = Icons.Default.LocalFireDepartment,
        action = { TextButton(onClick = { confirmReset = true }) { Text(stringResource(R.string.action_reset)) } },
    ) {
        Text(
            stringResource(R.string.settings_temp_presets_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        val listColors = ListItemDefaults.colors(containerColor = Color.Transparent)
        val editLabel = stringResource(R.string.settings_preset_edit)
        presets.forEachIndexed { i, p ->
            ListItem(
                modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = editLabel) { editing = i },
                colors = listColors,
                headlineContent = { Text(p.name) },
                supportingContent = { Text(stringResource(R.string.settings_preset_summary, p.nozzle, p.bed)) },
                trailingContent = {
                    IconButton(onClick = { onChange(presets.filterIndexed { j, _ -> j != i }); onDeleted(presets, p.name) }) {
                        Icon(Icons.Default.Delete, stringResource(R.string.settings_preset_delete, p.name))
                    }
                },
            )
        }
        if (presets.size < TempPreset.MAX_PRESETS) {
            ListItem(
                modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { editing = -1 },
                colors = listColors,
                leadingContent = { Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary) },
                headlineContent = { Text(stringResource(R.string.settings_preset_add), color = MaterialTheme.colorScheme.primary) },
            )
        }
    }
    editing?.let { i ->
        PresetDialog(
            initial = presets.getOrNull(i),
            onSave = { p -> onChange(if (i < 0) presets + p else presets.mapIndexed { j, old -> if (j == i) p else old }) },
            onDismiss = { editing = null },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            stringResource(R.string.settings_presets_reset_title),
            stringResource(R.string.settings_presets_reset_text),
            stringResource(R.string.action_reset),
            onConfirm = { onChange(TempPreset.DEFAULTS) },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun PresetDialog(initial: TempPreset?, onSave: (TempPreset) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var nozzle by remember { mutableStateOf(initial?.nozzle?.toString() ?: "") }
    var bed by remember { mutableStateOf(initial?.bed?.toString() ?: "") }
    val nozzleValue = nozzle.toIntOrNull()?.takeIf { it in TempPreset.NOZZLE_RANGE }
    val bedValue = bed.toIntOrNull()?.takeIf { it in TempPreset.BED_RANGE }
    val valid = name.isNotBlank() && nozzleValue != null && bedValue != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.settings_preset_new else R.string.settings_preset_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(16) },
                    label = { Text(stringResource(R.string.settings_preset_name)) },
                    placeholder = { Text(stringResource(R.string.settings_preset_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = nozzle,
                    onValueChange = { s -> nozzle = s.filter { it.isDigit() }.take(3) },
                    label = { Text(stringResource(R.string.settings_preset_nozzle)) },
                    suffix = { Text(stringResource(R.string.settings_unit_celsius)) },
                    isError = nozzle.isNotEmpty() && nozzleValue == null,
                    supportingText = { Text(stringResource(R.string.settings_temp_range, TempPreset.NOZZLE_RANGE.first, TempPreset.NOZZLE_RANGE.last)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bed,
                    onValueChange = { s -> bed = s.filter { it.isDigit() }.take(3) },
                    label = { Text(stringResource(R.string.settings_preset_bed)) },
                    suffix = { Text(stringResource(R.string.settings_unit_celsius)) },
                    isError = bed.isNotEmpty() && bedValue == null,
                    supportingText = { Text(stringResource(R.string.settings_temp_range, TempPreset.BED_RANGE.first, TempPreset.BED_RANGE.last)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSave(TempPreset(name.trim(), nozzleValue!!, bedValue!!)); onDismiss() },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** "Part ready" alert: on/off plus the bed temperature it waits for (slider, saved on release). */
@Composable
private fun PartReadySetting(
    on: Boolean,
    tempC: Int,
    enabled: Boolean,
    hint: String?,
    onToggle: (Boolean) -> Unit,
    onTemp: (Int) -> Unit,
) {
    SettingSwitch(
        stringResource(R.string.settings_notify_part_ready),
        hint ?: stringResource(R.string.settings_notify_part_ready_desc, tempC),
        on,
        enabled = enabled,
        onChange = onToggle,
    )
    if (!on) return
    var value by remember(tempC) { mutableFloatStateOf(tempC.toFloat()) }
    val range = AppSettings.PART_READY_RANGE
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text(
            stringResource(R.string.settings_part_ready_temp, value.roundToInt()),
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onTemp(value.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
        )
    }
}

/** Notifications are blocked for the app: say so, with a shortcut to the app's notification settings. */
@Composable
private fun NotificationsOffHint() {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.errorContainer).padding(start = 12.dp, end = 4.dp, top = 12.dp),
    ) {
        Text(
            stringResource(R.string.settings_notifications_off),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        TextButton(
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            },
            modifier = Modifier.align(Alignment.End),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
        ) { Text(stringResource(R.string.permission_open_settings)) }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    // Whole row is one toggle so the label is read with the switch and is tappable.
    val textAlpha = if (enabled) 1f else 0.38f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.medium)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp, horizontal = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha),
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
