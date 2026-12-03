package com.fearmikey.handyprinter.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import com.fearmikey.handyprinter.R
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fearmikey.handyprinter.ui.files.FilesScreen
import com.fearmikey.handyprinter.ui.files.FilesViewModel
import com.fearmikey.handyprinter.ui.printer.PrinterScreen
import com.fearmikey.handyprinter.ui.send.SendFileViewModel
import com.fearmikey.handyprinter.ui.send.SendToPrinterScreen
import com.fearmikey.handyprinter.ui.settings.SettingsScreen
import com.fearmikey.handyprinter.ui.setup.AddPrinterScreen

private enum class Tab(@StringRes val label: Int) {
    PRINTER(R.string.nav_printer), FILES(R.string.nav_files), SETTINGS(R.string.nav_settings)
}

/**
 * Bottom-navigation shell. Full-screen routes (add/edit printer) sit on top as a tiny back stack
 * of strings ("add", "edit:<id>") kept in saved state. A file opened with / shared to the app
 * ([SendFileViewModel.files]) shows the send-to-printer screen above the tabs.
 */
@Composable
fun AppRoot(
    sendVm: SendFileViewModel = viewModel(),
    filesVm: FilesViewModel = viewModel(),
) {
    var tab by rememberSaveable { mutableStateOf(Tab.PRINTER) }
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    val incoming by sendVm.files.collectAsState()

    LocalNetworkPermission()

    LaunchedEffect(sendVm) {
        sendVm.uploaded.collect { u ->
            filesVm.reveal(u.printerId, u.dir, u.file, u.project, u.print)
            tab = Tab.FILES
        }
    }

    val openAdd = { route = "add" }
    val openEdit = { id: String -> route = "edit:$id" }

    // Full-screen routes slide in over the tabs and back out again.
    val screen = route ?: if (incoming.isNotEmpty()) SEND else MAIN
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val forward = targetState != MAIN
            (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { w -> if (forward) w / 6 else -w / 6 })
                .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { w -> if (forward) -w / 6 else w / 6 })
        },
        label = "route",
    ) { s ->
        when {
            s == MAIN -> MainTabs(tab, { tab = it }, filesVm, openAdd, openEdit)
            s == SEND -> {
                BackHandler { sendVm.dismiss() }
                SendToPrinterScreen(sendVm, onAddPrinter = openAdd)
            }
            else -> {
                BackHandler { route = null }
                AddPrinterScreen(editId = s.removePrefix("edit:").takeIf { s.startsWith("edit:") }, onDone = { route = null })
            }
        }
    }
}

private const val MAIN = "main"
private const val SEND = "send"

@Composable
private fun MainTabs(
    tab: Tab,
    onTab: (Tab) -> Unit,
    filesVm: FilesViewModel,
    openAdd: () -> Unit,
    openEdit: (String) -> Unit,
) {
    val icon = @Composable { t: Tab ->
        Icon(
            when (t) {
                Tab.PRINTER -> Icons.Default.Print
                Tab.FILES -> Icons.Default.Folder
                Tab.SETTINGS -> Icons.Default.Settings
            },
            null,
        )
    }
    val content = @Composable {
        when (tab) {
            Tab.PRINTER -> PrinterScreen(onAddPrinter = openAdd, onEditPrinter = openEdit, onOpenSettings = { onTab(Tab.SETTINGS) })
            Tab.FILES -> FilesScreen(filesVm, onAddPrinter = openAdd)
            Tab.SETTINGS -> SettingsScreen(onAddPrinter = openAdd, onEditPrinter = openEdit)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            // Wide landscape (tablets, phones on their side): a side rail instead of a stretched bottom bar.
            Row(Modifier.fillMaxSize()) {
                NavigationRail(Modifier.fillMaxHeight()) {
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t,
                            onClick = { onTab(t) },
                            icon = { icon(t) },
                            label = { Text(stringResource(t.label)) },
                        )
                    }
                }
                // The rail covers the start inset; pad the content for the bottom/end system bars only.
                val railSide = WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
                val navBars = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .consumeWindowInsets(railSide)
                        .windowInsetsPadding(navBars),
                ) { content() }
            }
        } else {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { onTab(t) },
                                icon = { icon(t) },
                                label = { Text(stringResource(t.label)) },
                            )
                        }
                    }
                },
            ) { padding ->
                // Apply and consume only the bottom (nav bar) inset; each tab's own TopAppBar handles the status bar.
                val bottomOnly = PaddingValues(bottom = padding.calculateBottomPadding())
                Box(Modifier.padding(bottomOnly).consumeWindowInsets(bottomOnly).fillMaxSize()) { content() }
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
            title = { Text(stringResource(R.string.permission_local_network_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.permission_local_network_body))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showRationale = false
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text(stringResource(R.string.permission_open_settings)) }
            },
            dismissButton = { TextButton(onClick = { showRationale = false }) { Text(stringResource(R.string.permission_not_now)) } },
        )
    }
}
