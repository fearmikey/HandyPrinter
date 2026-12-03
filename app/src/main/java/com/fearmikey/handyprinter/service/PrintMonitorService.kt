package com.fearmikey.handyprinter.service

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.printer.PrinterState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps LAN sessions open while prints run so progress and finished / failed / paused / error
 * notifications work with the app in the background (the official app relies on the vendor
 * cloud for push; this does the same locally). Stops itself once nothing is printing.
 */
class PrintMonitorService : LifecycleService() {
    private val acquired = mutableSetOf<String>()
    private val lastStates = mutableMapOf<String, PrinterState>()
    private var monitorJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        startInForeground(buildOngoing("Connecting to printers…", null))
        if (monitorJob == null) monitorJob = lifecycleScope.launch { monitor() }
        return START_NOT_STICKY
    }

    private fun startInForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else 0
        ServiceCompat.startForeground(this, Notifications.ID_MONITOR, n, type)
    }

    private suspend fun monitor() {
        val container = appContainer
        val printers = container.store.printers.value
        if (printers.isEmpty()) {
            stopSelf()
            return
        }
        val conns: List<PrinterConnection> = printers.mapNotNull { cfg ->
            container.connections.acquire(cfg.id)?.also { acquired += cfg.id }
        }
        var stopTimer: Job? = null
        combine(conns.map { c -> c.state }) { states -> states.toList() }
            .collect { states ->
                conns.zip(states).forEach { (c, s) -> onState(c, s) }
                val active = conns.zip(states).filter { (_, s) -> s.gcodeState.isActive }
                updateOngoing(active.map { it.first.config.name to it.second })

                if (!container.store.settings.value.backgroundMonitor) stopSelf()
                val anyReport = states.any { it.hasReport }
                if (anyReport && active.isEmpty()) {
                    if (stopTimer == null) stopTimer = lifecycleScope.launch {
                        delay(IDLE_STOP_MS)
                        if (conns.none { it.state.value.gcodeState.isActive }) stopSelf()
                    }
                } else {
                    stopTimer?.cancel()
                    stopTimer = null
                }
            }
    }

    private fun onState(c: PrinterConnection, s: PrinterState) {
        if (!s.hasReport) return
        val id = c.config.id
        val prev = lastStates.put(id, s) ?: return
        val settings = appContainer.store.settings.value
        val name = c.config.name
        val notifId = 1000 + (id.hashCode() and 0xFFFF)
        val task = s.taskName.ifBlank { "Print" }
        if (prev.gcodeState != s.gcodeState) {
            when (s.gcodeState) {
                GcodeState.FINISH -> if (settings.notifyOnFinish && prev.gcodeState.isActive)
                    Notifications.postEvent(this, notifId, "$name: print finished", "$task completed.")
                GcodeState.FAILED -> if (settings.notifyOnError)
                    Notifications.postEvent(this, notifId, "$name: print failed",
                        listOfNotNull(task, s.printErrorFormatted?.let { "Error $it" }).joinToString(" · "))
                GcodeState.PAUSE -> if (settings.notifyOnError)
                    Notifications.postEvent(this, notifId, "$name: print paused",
                        s.stageLabel ?: "$task was paused.")
                else -> Unit
            }
        }
        val newSerious = s.hms.filter { (it.code shr 16) in 1..2 } - prev.hms.toSet()
        if (settings.notifyOnError && newSerious.isNotEmpty()) {
            Notifications.postEvent(
                this, notifId + 1, "$name: printer alert",
                newSerious.joinToString("\n") { "${it.severity} · ${it.module} · HMS ${it.formatted}" },
            )
        }
    }

    private fun updateOngoing(active: List<Pair<String, PrinterState>>) {
        val n = if (active.isEmpty()) {
            buildOngoing("No active prints", null)
        } else {
            val (name, s) = active.first()
            val more = if (active.size > 1) " (+${active.size - 1} more)" else ""
            val eta = if (s.remainingMinutes > 0) " · ${formatMinutes(s.remainingMinutes)} left" else ""
            buildOngoing("$name: ${s.gcodeState.label} ${s.progress}%$eta$more", s.progress)
        }
        if (Notifications.canPost(this)) {
            try {
                NotificationManagerCompat.from(this).notify(Notifications.ID_MONITOR, n)
            } catch (_: SecurityException) {
            }
        }
    }

    private fun buildOngoing(text: String, progress: Int?): Notification =
        NotificationCompat.Builder(this, Notifications.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_printer)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifications.openAppIntent(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (progress != null) setProgress(100, progress, false) }
            .build()

    override fun onDestroy() {
        acquired.forEach { appContainer.connections.release(it) }
        acquired.clear()
        super.onDestroy()
    }

    companion object {
        private const val IDLE_STOP_MS = 60_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PrintMonitorService::class.java))
        }
    }
}

fun formatMinutes(min: Int): String {
    val h = min / 60
    val m = min % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
