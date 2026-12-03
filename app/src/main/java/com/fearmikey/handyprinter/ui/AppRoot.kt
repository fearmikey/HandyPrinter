package com.fearmikey.handyprinter.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.fearmikey.handyprinter.ui.files.FilesScreen
import com.fearmikey.handyprinter.ui.printer.PrinterScreen
import com.fearmikey.handyprinter.ui.settings.SettingsScreen
import com.fearmikey.handyprinter.ui.setup.AddPrinterScreen

private enum class Tab(val label: String) { PRINTER("Printer"), FILES("Files"), SETTINGS("Settings") }

/**
 * Bottom-navigation shell. Full-screen routes (add/edit printer) sit on top as a tiny back stack
 * of strings ("add", "edit:<id>") kept in saved state.
 */
@Composable
fun AppRoot() {
    var tab by rememberSaveable { mutableStateOf(Tab.PRINTER) }
    var route by rememberSaveable { mutableStateOf<String?>(null) }

    LocalNetworkPermission()

    val r = route
    if (r != null) {
        BackHandler { route = null }
        AddPrinterScreen(editId = r.removePrefix("edit:").takeIf { r.startsWith("edit:") }, onDone = { route = null })
        return
    }

    val openAdd = { route = "add" }
    val openEdit = { id: String -> route = "edit:$id" }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            Icon(
                                when (t) {
                                    Tab.PRINTER -> Icons.Default.Print
                                    Tab.FILES -> Icons.Default.Folder
                                    Tab.SETTINGS -> Icons.Default.Settings
                                },
                                null,
                            )
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(bottom = padding.calculateBottomPadding()).consumeWindowInsets(padding).fillMaxSize()) {
            when (tab) {
                Tab.PRINTER -> PrinterScreen(onAddPrinter = openAdd, onEditPrinter = openEdit)
                Tab.FILES -> FilesScreen()
                Tab.SETTINGS -> SettingsScreen(onAddPrinter = openAdd, onEditPrinter = openEdit)
            }
        }
    }
}

/**
 * Android 17 gates LAN traffic behind ACCESS_LOCAL_NETWORK (and notifications behind
 * POST_NOTIFICATIONS since 13). Ask once at start; explain and link to settings if denied.
 */
@Composable
private fun LocalNetworkPermission() {
    val context = LocalContext.current
    val wanted = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var showRationale by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (Build.VERSION.SDK_INT >= 37 && result[Manifest.permission.ACCESS_LOCAL_NETWORK] == false) showRationale = true
    }
    LaunchedEffect(Unit) {
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(context, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }
    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false },
            title = { Text("Local network access needed") },
            text = {
                Column {
                    Text(
                        "Handy Printer only talks to printers on your local network, so it needs the " +
                            "\"Nearby devices / local network\" permission. Without it the app can't find or reach any printer.",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showRationale = false
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { showRationale = false }) { Text("Not now") } },
        )
    }
}
