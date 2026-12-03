package com.fearmikey.handyprinter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fearmikey.handyprinter.service.PrintMonitorService
import com.fearmikey.handyprinter.ui.AppRoot
import com.fearmikey.handyprinter.ui.theme.HandyPrinterTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HandyPrinterTheme {
                AppRoot()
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
}
