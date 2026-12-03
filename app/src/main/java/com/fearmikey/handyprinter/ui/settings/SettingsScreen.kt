package com.fearmikey.handyprinter.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.AppSettings
import com.fearmikey.handyprinter.ui.common.SectionCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onAddPrinter: () -> Unit, onEditPrinter: (String) -> Unit) {
    val context = LocalContext.current
    val store = context.appContainer.store
    val printers by store.printers.collectAsState()
    val settings by store.settings.collectAsState()
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard("Printers") {
                printers.forEach { p ->
                    ListItem(
                        modifier = Modifier.clickable { onEditPrinter(p.id) },
                        leadingContent = { Icon(Icons.Default.Print, null) },
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${p.model.displayName} · ${p.host}") },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    )
                }
                ListItem(
                    modifier = Modifier.clickable(onClick = onAddPrinter),
                    leadingContent = { Icon(Icons.Default.Add, null) },
                    headlineContent = { Text("Add printer") },
                )
            }

            SectionCard("Notifications") {
                SettingSwitch(
                    "Monitor prints in the background",
                    "Keeps a local connection while a print runs (shown as an ongoing notification).",
                    settings.backgroundMonitor,
                ) { v -> store.updateSettings { it.copy(backgroundMonitor = v) } }
                SettingSwitch("Print finished", null, settings.notifyOnFinish) { v ->
                    store.updateSettings { it.copy(notifyOnFinish = v) }
                }
                SettingSwitch("Failures, pauses and printer alerts", null, settings.notifyOnError) { v ->
                    store.updateSettings { it.copy(notifyOnError = v) }
                }
            }

            SectionCard("Controls") {
                SettingSwitch("Confirm pause and stop", null, settings.confirmPrintActions) { v ->
                    store.updateSettings { s: AppSettings -> s.copy(confirmPrintActions = v) }
                }
            }

            SectionCard("About") {
                Text("Handy Printer $version", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Free software (GPL-3.0-or-later) for monitoring and controlling 3D printers over your local " +
                        "network. No account, no cloud relay, no analytics: the app only ever talks to the printers " +
                        "you add.\n\nIndependent project, not affiliated with or endorsed by the printer manufacturer. " +
                        "Product names are used only to describe compatibility.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Source: github.com/fearmikey/HandyPrinter",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
