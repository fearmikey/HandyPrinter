package com.fearmikey.handyprinter

import android.app.UiModeManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.viewModels
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fearmikey.handyprinter.data.ThemeMode
import com.fearmikey.handyprinter.service.PrintMonitorService
import com.fearmikey.handyprinter.ui.AppRoot
import com.fearmikey.handyprinter.ui.send.SendFileViewModel
import com.fearmikey.handyprinter.ui.theme.HandyPrinterTheme
import com.fearmikey.handyprinter.ui.theme.isDark
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    // Same instance AppRoot gets from viewModel(): receives files opened with / shared to the app.
    private val sendVm: SendFileViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sendVm.handle(intent)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        // Must run before super.onCreate: swaps Theme.HandyPrinter.Starting for the app theme.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only on a fresh start: after recreation the ViewModel still holds the file. A launch from
        // Recents redelivers the original share intent, whose URI grant has usually expired: ignore it.
        // A launch to send a shared / opened file defers the "What's new" dialog to the next normal launch.
        val launchedForShare = savedInstanceState == null && !isFromHistory(intent) && sendVm.handle(intent)
        setContent {
            val settings by appContainer.store.settings.collectAsState()
            val dark = settings.themeMode.isDark()
            // Tell the system the app's own theme, so the cold-start splash matches it (Android 12+).
            LaunchedEffect(settings.themeMode) { applySplashNightMode(settings.themeMode) }
            // System bar icons follow the app's mode (which may differ from the system's).
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            HandyPrinterTheme(darkTheme = dark, dynamicColor = settings.dynamicColor, pureBlack = settings.pureBlack) {
                AppRoot(launchedForShare = launchedForShare)
            }
        }

        // While the app is visible, start the monitor service as soon as any printer is printing,
        // so progress and finish/error notifications keep working after the app is backgrounded.
        // (A connectedDevice foreground service may only be started from the foreground.)
        val container = appContainer
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.connections.all
                    .flatMapLatest { map ->
                        if (map.isEmpty()) flowOf(false)
                        else combine(map.values.map { it.state }) { arr -> arr.any { it.gcodeState.isActive } }
                    }
                    .combine(container.store.settings) { active, s -> active && s.backgroundMonitor }
                    .distinctUntilChanged()
                    .collect { if (it) PrintMonitorService.start(this@MainActivity) }
            }
        }
    }

    private fun applySplashNightMode(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < 31) return
        val ui = getSystemService(UiModeManager::class.java) ?: return
        val night = when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        }
        // Setting it changes the configuration (and recreates the activity), so only when it changed.
        val prefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
        if (prefs.getInt(KEY_SPLASH_NIGHT, UiModeManager.MODE_NIGHT_AUTO) == night) return
        prefs.edit { putInt(KEY_SPLASH_NIGHT, night) }
        ui.setApplicationNightMode(night)
    }

    private companion object {
        const val UI_PREFS = "ui"
        const val KEY_SPLASH_NIGHT = "splash_night_mode"
        fun isFromHistory(intent: Intent?) =
            intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

        // Same scrims androidx.activity uses for 3-button navigation by default.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
