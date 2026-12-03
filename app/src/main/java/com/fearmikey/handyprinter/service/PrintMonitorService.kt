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
import com.fearmikey.handyprinter.ui.common.formatMinutes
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
        startInForeground(buildOngoing(getString(R.string.notif_monitoring_title), getString(R.string.notif_connecting), null))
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
        val task = s.taskName.ifBlank { getString(R.string.notif_task_default) }
        if (prev.gcodeState != s.gcodeState) {
            when (s.gcodeState) {
                GcodeState.FINISH -> if (settings.notifyOnFinish && prev.gcodeState.isActive)
                    Notifications.postEvent(this, notifId, getString(R.string.notif_finished_title, name), getString(R.string.notif_finished_text, task))
                GcodeState.FAILED -> if (settings.notifyOnError)
                    Notifications.postEvent(this, notifId, getString(R.string.notif_failed_title, name),
                        listOfNotNull(task, s.printErrorFormatted?.let { getString(R.string.notif_error_code, it) }).joinToString(" · "))
                GcodeState.PAUSE -> if (settings.notifyOnError)
                    Notifications.postEvent(this, notifId, getString(R.string.notif_paused_title, name),
                        s.stageLabelRes?.let { getString(it) } ?: getString(R.string.notif_paused_text, task))
                else -> Unit
            }
        }
        // The authorization alert follows a user action in the app, which already explains it.
        val newSerious = s.hms.filter { (it.code shr 16) in 1..2 && !it.isCommandRejected } - prev.hms.toSet()
        if (settings.notifyOnError && newSerious.isNotEmpty()) {
            Notifications.postEvent(
                this, notifId + 1, getString(R.string.notif_alert_title, name),
                newSerious.joinToString("\n") { getString(R.string.notif_hms_line, it.severity, it.module, it.formatted) },
            )
        }
    }

    private fun updateOngoing(active: List<Pair<String, PrinterState>>) {
        val n = if (active.isEmpty()) {
            buildOngoing(getString(R.string.notif_monitoring_title), getString(R.string.notif_no_active_prints), null)
        } else {
            val (name, s) = active.first()
            val more = if (active.size > 1) {
                " " + resources.getQuantityString(R.plurals.notif_more_prints, active.size - 1, active.size - 1)
            } else ""
            val eta = if (s.remainingMinutes > 0) getString(R.string.notif_time_left, formatMinutes(resources, s.remainingMinutes)) else null
            val detail = listOfNotNull(s.taskName.ifBlank { null }, eta).joinToString(" · ")
            buildOngoing(getString(R.string.notif_ongoing_title, name, getString(s.gcodeState.labelRes), s.progress), detail + more, s.progress)
        }
        if (Notifications.canPost(this)) {
            try {
                NotificationManagerCompat.from(this).notify(Notifications.ID_MONITOR, n)
            } catch (_: SecurityException) {
            }
        }
    }

    // The status goes in the title: collapsed notifications with a progress bar can drop the
    // content text, and the app name is already shown in the header.
    private fun buildOngoing(title: String, text: String, progress: Int?): Notification =
        NotificationCompat.Builder(this, Notifications.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_printer)
            .setContentTitle(title)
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
