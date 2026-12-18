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
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterCommands
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.ui.common.formatMinutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Keeps LAN sessions open while prints run so progress and finished / failed / paused / error
 * notifications work with the app in the background (the official app relies on the vendor
 * cloud for push; this does the same locally). Shows when a printing printer's connection is
 * lost, offers Pause / Resume, Light and a two-step Stop on the ongoing notification, waits for
 * the bed to cool after a finished print ("part ready"), and stops itself once nothing is
 * printing or cooling, or the printers stayed unreachable for [MonitorLogic.LOST_TIMEOUT_MS].
 */
class PrintMonitorService : LifecycleService() {
    private val acquired = mutableSetOf<String>()
    private val trackers = mutableMapOf<String, PrintEventTracker>()
    private val notConnectedSince = mutableMapOf<String, Long>()
    private val lastStatus = mutableMapOf<String, ConnectionStatus>()
    private val throttle = OngoingThrottle()
    private var pendingPost: Job? = null
    private var monitorJob: Job? = null
    private var stopTimer: Job? = null
    private val actionState = NotificationActionState()
    private val partReady = mutableMapOf<String, PartReadyWatcher>()
    /** Last content shown, redrawn after a button tap or when a confirmation / result expires. */
    private var lastContent: OngoingContent? = null
    private var deadlineJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (monitorJob == null) {
            startInForeground(buildOngoing(getString(R.string.notif_monitoring_title), getString(R.string.notif_connecting), null))
            monitorJob = lifecycleScope.launch { monitor() }
            lifecycleScope.launch { actionTaps.collect { (id, action) -> onAction(id, action) } }
            lifecycleScope.launch {
                appContainer.store.settings.map { it.backgroundMonitor }.distinctUntilChanged().collect { on ->
                    if (!on) stopSelf()
                }
            }
        } else {
            // Already running: keep the current content instead of flashing "Connecting…".
            startInForeground(lastBuilt ?: buildOngoing(getString(R.string.notif_monitoring_title), getString(R.string.notif_connecting), null))
        }
        return START_NOT_STICKY
    }

    private var lastBuilt: Notification? = null

    private fun startInForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else 0
        ServiceCompat.startForeground(this, Notifications.ID_MONITOR, n, type)
    }

    /** Acquires the configured printers (re-evaluated when printers are added or removed). */
    private fun syncAcquired(printers: List<PrinterConfig>): List<PrinterConnection> {
        val container = appContainer
        val ids = printers.map { it.id }.toSet()
        (acquired - ids).forEach { id ->
            container.connections.release(id)
            acquired -= id
            trackers -= id
            partReady -= id
            notConnectedSince -= id
            lastStatus -= id
        }
        return printers.mapNotNull { cfg ->
            if (cfg.id in acquired) container.connections.get(cfg.id)
            else container.connections.acquire(cfg.id)?.also { acquired += cfg.id }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun monitor() {
        val container = appContainer
        val ticker = flow {
            while (true) {
                emit(Unit)
                delay(TICK_MS)
            }
        }
        container.store.printers
            .map { list -> list.map { it.id to it } }
            .distinctUntilChanged { a, b -> a.map { it.first } == b.map { it.first } }
            .flatMapLatest { pairs ->
                val conns = syncAcquired(pairs.map { it.second })
                if (conns.isEmpty()) flowOf(emptyList())
                else combine(conns.map { c -> combine(c.state, c.status) { s, st -> Triple(c, s, st) } }) { it.toList() }
                    .let { snapshots -> combine(snapshots, ticker) { s, _ -> s } }
            }
            .collect { snapshots -> onSnapshots(snapshots) }
    }

    private fun onSnapshots(snapshots: List<Triple<PrinterConnection, PrinterState, ConnectionStatus>>) {
        val now = System.currentTimeMillis()
        val monitored = snapshots.map { (c, s, st) ->
            val id = c.config.id
            if (st == ConnectionStatus.Connected) notConnectedSince -= id
            else notConnectedSince.getOrPut(id) { now }
            onStatus(c, s, st)
            onState(c, s, now)
            onPartReady(c, s, st, now)
            MonitoredPrinter(id, c.config.name, s, st, notConnectedSince[id])
        }
        val cooling = partReady.filterValues { it.isWatching }.keys
        val summary = MonitorLogic.summarize(monitored, now, coolingIds = cooling)
        lastContent = summary.content
        updateOngoing(summary.content)

        if (snapshots.isEmpty() || !summary.keepRunning) {
            if (stopTimer == null) stopTimer = lifecycleScope.launch {
                delay(IDLE_STOP_MS)
                stopSelf()
            }
        } else {
            stopTimer?.cancel()
            stopTimer = null
        }
    }

    /** One alert when a printer that was printing needs the user (code / certificate / serial). */
    private fun onStatus(c: PrinterConnection, s: PrinterState, st: ConnectionStatus) {
        val id = c.config.id
        val prev = lastStatus.put(id, st)
        if (prev == null || prev == st || !MonitorLogic.needsUser(st) || MonitorLogic.needsUser(prev)) return
        if (!s.gcodeState.isActive || !appContainer.store.settings.value.notifyOnError) return
        Notifications.postEvent(
            this, notifId(id) + 2, getString(R.string.notif_needs_attention_title, c.config.name),
            getString(R.string.notif_needs_attention_text),
        )
    }

    private fun onState(c: PrinterConnection, s: PrinterState, now: Long) {
        val id = c.config.id
        val tracker = trackers.getOrPut(id) { PrintEventTracker() }
        val events = tracker.onState(s, now, c.lastStopRequestAt, c.lastPauseRequestAt)
        if (events.isEmpty()) return
        val settings = appContainer.store.settings.value
        val name = c.config.name
        val notifId = notifId(id)
        val task = s.taskName.ifBlank { getString(R.string.notif_task_default) }
        for (e in events) when (e) {
            PrintEvent.Finished -> if (settings.notifyOnFinish)
                Notifications.postEvent(this, notifId, getString(R.string.notif_finished_title, name), getString(R.string.notif_finished_text, task))
            is PrintEvent.Failed -> if (settings.notifyOnError)
                Notifications.postEvent(this, notifId, getString(R.string.notif_failed_title, name),
                    listOfNotNull(task, e.errorCode?.let { getString(R.string.notif_error_code, it) }).joinToString(" · "))
            PrintEvent.Stopped -> if (settings.notifyOnError)
                Notifications.postEvent(this, notifId, getString(R.string.notif_stopped_title, name), getString(R.string.notif_stopped_text, task))
            is PrintEvent.Paused -> if (settings.notifyOnError)
                Notifications.postEvent(this, notifId, getString(R.string.notif_paused_title, name),
                    e.stageRes?.let { getString(it) } ?: getString(R.string.notif_paused_text, task))
            is PrintEvent.Hms -> if (settings.notifyOnError)
                Notifications.postEvent(
                    this, notifId + 1, getString(R.string.notif_alert_title, name),
                    e.alerts.joinToString("\n") { getString(R.string.notif_hms_line, getString(it.severityRes), getString(it.moduleRes), it.formatted) },
                )
        }
    }

    private fun notifId(id: String) = 1000 + (id.hashCode() and 0xFFFF) * 4

    /** "Bed cooled, part ready": one alert per finished print once the bed is at the threshold. */
    private fun onPartReady(c: PrinterConnection, s: PrinterState, st: ConnectionStatus, now: Long) {
        val id = c.config.id
        val settings = appContainer.store.settings.value
        val enabled = settings.notifyPartReady && Notifications.canPost(this)
        val watcher = partReady.getOrPut(id) { PartReadyWatcher() }
        if (!watcher.onState(s, st == ConnectionStatus.Connected, now, enabled, settings.partReadyTempC)) return
        val task = s.taskName.ifBlank { getString(R.string.notif_task_default) }
        Notifications.postEvent(
            this, notifId(id) + 3, getString(R.string.notif_part_ready_title, c.config.name),
            getString(R.string.notif_part_ready_text, s.bedTemp.roundToInt(), task),
        )
    }

    /**
     * A tap on a notification button. Commands go through the connection this service already
     * holds (acquired in [syncAcquired]); nothing is sent while it is stale, and Stop needs a
     * second tap on "Confirm stop" (see [NotificationActionState]). The next report shows the
     * real state; the notification only says that the command went out.
     */
    private fun onAction(printerId: String, action: NotifAction) {
        if (printerId !in acquired) return
        val c = appContainer.connections.get(printerId) ?: return
        val cmd = actionState.onAction(printerId, action, c.state.value, c.status.value, System.currentTimeMillis())
        if (cmd != null) lifecycleScope.launch {
            // PrinterConnection.send records lastStopRequestAt / lastPauseRequestAt, so the
            // resulting FAILED / PAUSE is reported as "stopped" / not announced.
            val sent = c.send(
                when (cmd) {
                    PrintCommand.PAUSE -> PrinterCommands.pause()
                    PrintCommand.RESUME -> PrinterCommands.resume()
                    PrintCommand.LIGHT_ON -> PrinterCommands.chamberLight(true)
                    PrintCommand.LIGHT_OFF -> PrinterCommands.chamberLight(false)
                    PrintCommand.STOP -> PrinterCommands.stop()
                }
            )
            actionState.onSent(printerId, cmd, sent, System.currentTimeMillis())
            redraw()
        }
        redraw()
    }

    private fun redraw() {
        lastContent?.let { updateOngoing(it) }
    }

    /** Redraws when a pending Stop confirmation or a shown result expires. */
    private fun scheduleDeadline(now: Long) {
        deadlineJob?.cancel()
        val at = actionState.nextDeadline(now) ?: return
        deadlineJob = lifecycleScope.launch {
            delay(at - now + 50)
            redraw()
        }
    }

    private fun resultRes(r: ActionResult) = when (r) {
        ActionResult.PAUSE_SENT -> R.string.notif_result_pause_sent
        ActionResult.RESUME_SENT -> R.string.notif_result_resume_sent
        ActionResult.LIGHT_ON -> R.string.notif_result_light_on
        ActionResult.LIGHT_OFF -> R.string.notif_result_light_off
        ActionResult.STOP_SENT -> R.string.notif_result_stop_sent
        ActionResult.NOT_SENT -> R.string.notif_result_not_sent
    }

    private fun actionLabel(a: NotifAction) = getString(
        when (a) {
            NotifAction.PAUSE -> R.string.notif_action_pause
            NotifAction.RESUME -> R.string.notif_action_resume
            NotifAction.LIGHT_ON -> R.string.notif_action_light_on
            NotifAction.LIGHT_OFF -> R.string.notif_action_light_off
            NotifAction.STOP -> R.string.notif_action_stop
            NotifAction.CONFIRM_STOP -> R.string.notif_action_confirm_stop
            NotifAction.KEEP_PRINTING -> R.string.notif_action_keep_printing
        }
    )

    private fun render(content: OngoingContent, now: Long): OngoingThrottle.Rendered = when (content) {
        OngoingContent.Connecting -> OngoingThrottle.Rendered("connecting", getString(R.string.notif_monitoring_title), getString(R.string.notif_connecting), null)
        OngoingContent.NoActivePrints -> OngoingThrottle.Rendered("idle", getString(R.string.notif_monitoring_title), getString(R.string.notif_no_active_prints), null)
        is OngoingContent.Printing -> {
            val p = content.printer
            val s = p.state
            val more = if (content.more > 0) " " + resources.getQuantityString(R.plurals.notif_more_prints, content.more, content.more) else ""
            val eta = if (s.remainingMinutes > 0) getString(R.string.notif_time_left, formatMinutes(resources, s.remainingMinutes)) else null
            val detail = listOfNotNull(s.taskName.ifBlank { null }, eta).joinToString(" · ")
            val actions = actionState.actionsFor(p.id, s, p.status, now)
            val confirming = NotifAction.CONFIRM_STOP in actions
            val note = if (confirming) getString(R.string.notif_stop_confirm_text)
            else actionState.feedback(p.id, now)?.let { getString(resultRes(it)) }
            val text = when {
                confirming -> note!!
                note != null -> listOf(note, detail).filter { it.isNotEmpty() }.joinToString(" · ") + more
                else -> detail + more
            }
            OngoingThrottle.Rendered(
                "printing:${p.id}", getString(R.string.notif_ongoing_title, p.name, getString(s.gcodeState.labelRes), s.progress),
                text, s.progress, actions, p.id, note,
            )
        }
        is OngoingContent.ConnectionLost -> {
            val p = content.printer
            val more = if (content.more > 0) " " + resources.getQuantityString(R.plurals.notif_more_prints, content.more, content.more) else ""
            OngoingThrottle.Rendered(
                "lost:${p.id}", getString(R.string.notif_connection_lost_title, p.name, p.state.progress),
                getString(R.string.notif_connection_lost_text) + more, null,
            )
        }
        is OngoingContent.BedCooling -> {
            val p = content.printer
            val more = if (content.more > 0) " " + resources.getQuantityString(R.plurals.notif_more_prints, content.more, content.more) else ""
            OngoingThrottle.Rendered(
                "cooling:${p.id}", getString(R.string.notif_cooling_title, p.name),
                // Rounded up, so "Bed 36 °C · alert at 35 °C" never reads as already there.
                getString(R.string.notif_cooling_text, ceil(p.state.bedTemp).toInt(), appContainer.store.settings.value.partReadyTempC) + more, null,
            )
        }
    }

    private fun updateOngoing(content: OngoingContent) {
        val now = System.currentTimeMillis()
        val r = render(content, now)
        scheduleDeadline(now)
        when (val wait = throttle.decide(r, now)) {
            -1L -> return
            0L -> {
                pendingPost?.cancel()
                pendingPost = null
                post(r, now)
            }
            else -> {
                pendingPost?.cancel()
                pendingPost = lifecycleScope.launch {
                    delay(wait)
                    post(r, System.currentTimeMillis())
                }
            }
        }
    }

    private fun post(r: OngoingThrottle.Rendered, now: Long) {
        throttle.posted(r, now)
        val n = buildOngoing(r.title, r.text, r.progress, r.actionsFor, r.actions)
        lastBuilt = n
        if (Notifications.canPost(this)) {
            try {
                NotificationManagerCompat.from(this).notify(Notifications.ID_MONITOR, n)
            } catch (_: SecurityException) {
            }
        }
    }

    // The status goes in the title: collapsed notifications with a progress bar can drop the
    // content text, and the app name is already shown in the header.
    private fun buildOngoing(
        title: String,
        text: String,
        progress: Int?,
        printerId: String? = null,
        actions: List<NotifAction> = emptyList(),
    ): Notification =
        NotificationCompat.Builder(this, Notifications.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_printer)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifications.openAppIntent(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply { if (progress != null) setProgress(100, progress, false) }
            .apply {
                if (printerId != null) actions.forEach { a ->
                    addAction(0, actionLabel(a), Notifications.actionIntent(this@PrintMonitorService, printerId, a))
                }
            }
            .build()

    override fun onDestroy() {
        acquired.forEach { appContainer.connections.release(it) }
        acquired.clear()
        super.onDestroy()
    }

    companion object {
        private const val IDLE_STOP_MS = 60_000L
        private const val TICK_MS = 10_000L

        /**
         * Notification button taps, from [NotificationActionReceiver] to the running service.
         * No replay: a tap while no service collects (not running) is dropped.
         */
        private val actionTaps = MutableSharedFlow<Pair<String, NotifAction>>(extraBufferCapacity = 16)

        fun onNotificationAction(printerId: String, action: NotifAction) {
            actionTaps.tryEmit(printerId to action)
        }

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PrintMonitorService::class.java))
        }
    }
}
