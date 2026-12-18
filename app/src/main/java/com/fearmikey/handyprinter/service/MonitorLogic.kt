package com.fearmikey.handyprinter.service

import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.HmsAlert
import com.fearmikey.handyprinter.printer.PrinterState

/** Something worth an event notification. */
sealed interface PrintEvent {
    data object Finished : PrintEvent
    /** [errorCode] is the formatted `print_error`, if any. */
    data class Failed(val errorCode: String?) : PrintEvent
    /** Cancelled by the user (Stop in this app, or the printer's cancel code). */
    data object Stopped : PrintEvent
    /** [stageRes] is the pause reason's stage label, if known. */
    data class Paused(val stageRes: Int?) : PrintEvent
    data class Hms(val alerts: List<HmsAlert>) : PrintEvent
}

/**
 * Turns one printer's state stream into notification events, at most once per job and state.
 * Reconnects keep the last state (see ReportParser.beginResync), and this class is the second
 * guard: a FINISH/FAILED is reported once per job, and a pause again only after the print ran in
 * between. Pure logic, no Android.
 */
class PrintEventTracker(private val userActionWindowMs: Long = USER_ACTION_WINDOW_MS) {
    private var prev: PrinterState? = null
    private val notified = mutableSetOf<String>()
    private var pauseArmed = true

    /**
     * [lastStopRequestAt] / [lastPauseRequestAt]: when this app last sent stop / pause (0 = never),
     * so a user's own Stop isn't reported as a failure and their own Pause isn't announced.
     */
    fun onState(s: PrinterState, nowMs: Long, lastStopRequestAt: Long = 0, lastPauseRequestAt: Long = 0): List<PrintEvent> {
        if (!s.hasReport) return emptyList()
        val p = prev
        prev = s
        if (p == null) {
            // First state seen (service start): don't announce what already happened.
            notified += key(s)
            if (s.gcodeState == GcodeState.PAUSE) pauseArmed = false
            return emptyList()
        }
        val events = mutableListOf<PrintEvent>()
        val st = s.gcodeState
        if (st.isActive && !p.gcodeState.isActive) notified.clear() // a new print started
        if (st == GcodeState.RUNNING || st == GcodeState.PREPARE) pauseArmed = true
        if (p.gcodeState != st) {
            when (st) {
                GcodeState.FINISH -> if (p.gcodeState.isActive && notified.add(key(s))) events += PrintEvent.Finished
                GcodeState.FAILED -> if (notified.add(key(s))) {
                    val userStop = lastStopRequestAt > 0 && nowMs - lastStopRequestAt in 0..userActionWindowMs
                    events += if (s.isUserCancel || userStop) PrintEvent.Stopped else PrintEvent.Failed(s.printErrorFormatted)
                }
                GcodeState.PAUSE -> if (pauseArmed) {
                    pauseArmed = false
                    val userPause = lastPauseRequestAt > 0 && nowMs - lastPauseRequestAt in 0..userActionWindowMs
                    if (!userPause) events += PrintEvent.Paused(s.stageLabelRes)
                }
                else -> Unit
            }
        }
        // The authorization alert follows a user action in the app, which already explains it.
        val newSerious = s.hms.filter { it.severityLevel in 1..2 && !it.isCommandRejected } - p.hms.toSet()
        if (newSerious.isNotEmpty()) events += PrintEvent.Hms(newSerious)
        return events
    }

    private fun key(s: PrinterState) = "${s.jobKey}|${s.gcodeState}"

    companion object {
        const val USER_ACTION_WINDOW_MS = 120_000L
    }
}

/** One printer as the monitor sees it. [notConnectedSinceMs] is null while connected. */
data class MonitoredPrinter(
    val id: String,
    val name: String,
    val state: PrinterState,
    val status: ConnectionStatus,
    val notConnectedSinceMs: Long?,
)

/** What the ongoing notification shows. */
sealed interface OngoingContent {
    data object Connecting : OngoingContent
    data object NoActivePrints : OngoingContent
    /** Live progress of [printer]; [more] other printers are also printing. */
    data class Printing(val printer: MonitoredPrinter, val more: Int) : OngoingContent
    /** [printer] was printing but the connection is gone; the app keeps reconnecting. */
    data class ConnectionLost(val printer: MonitoredPrinter, val more: Int) : OngoingContent
    /** [printer] finished and the monitor waits for its bed to cool ("part ready" alert). */
    data class BedCooling(val printer: MonitoredPrinter, val more: Int) : OngoingContent
}

data class MonitorSummary(val content: OngoingContent, val keepRunning: Boolean)

object MonitorLogic {
    /** How long a printer that went away mid-print (or never answered) keeps the service alive. */
    const val LOST_TIMEOUT_MS = 10 * 60_000L
    /** How long a printing printer may be reconnecting before the notification says so. */
    const val LOST_GRACE_MS = 15_000L

    /** True when the session needs the user and won't reconnect by itself. */
    fun needsUser(status: ConnectionStatus) = status is ConnectionStatus.AuthFailed ||
        status is ConnectionStatus.CertificateChanged ||
        (status is ConnectionStatus.Failed && !status.retrying)

    fun summarize(
        printers: List<MonitoredPrinter>,
        nowMs: Long,
        lostTimeoutMs: Long = LOST_TIMEOUT_MS,
        graceMs: Long = LOST_GRACE_MS,
        /** Printers whose bed the monitor watches after a finished print (see PartReadyWatcher). */
        coolingIds: Set<String> = emptySet(),
    ): MonitorSummary {
        fun withinTimeout(p: MonitoredPrinter) = p.notConnectedSinceMs == null || nowMs - p.notConnectedSinceMs < lostTimeoutMs
        // A quick reconnect (a few seconds) shouldn't flash "connection lost".
        fun inGrace(p: MonitoredPrinter) = p.notConnectedSinceMs != null && nowMs - p.notConnectedSinceMs < graceMs &&
            !needsUser(p.status)
        val live = printers.filter {
            (it.status == ConnectionStatus.Connected || inGrace(it)) && it.state.hasReport && it.state.gcodeState.isActive
        }
        val lost = printers.filter {
            it !in live && it.status != ConnectionStatus.Connected && !needsUser(it.status) &&
                it.state.hasReport && it.state.gcodeState.isActive && withinTimeout(it)
        }
        val pending = printers.filter {
            it.status != ConnectionStatus.Connected && !needsUser(it.status) && !it.state.hasReport && withinTimeout(it)
        }
        val cooling = printers.filter { it.id in coolingIds && it.state.hasReport }
        val content = when {
            live.isNotEmpty() -> OngoingContent.Printing(live.first(), live.size - 1 + lost.size)
            lost.isNotEmpty() -> OngoingContent.ConnectionLost(lost.first(), lost.size - 1)
            pending.isNotEmpty() -> OngoingContent.Connecting
            cooling.isNotEmpty() -> OngoingContent.BedCooling(cooling.first(), cooling.size - 1)
            else -> OngoingContent.NoActivePrints
        }
        return MonitorSummary(
            content,
            keepRunning = live.isNotEmpty() || lost.isNotEmpty() || pending.isNotEmpty() || cooling.isNotEmpty(),
        )
    }
}

/**
 * Rate-limits ongoing-notification updates: P1 printers push about once a second while printing.
 * An update goes out at once when the kind of content or the percentage changes, otherwise at
 * most every [minIntervalMs]. Identical content is never re-posted.
 */
class OngoingThrottle(private val minIntervalMs: Long = MIN_INTERVAL_MS) {
    /**
     * [actions] are the notification buttons (for printer [actionsFor]); [note] is a short action
     * result or the Stop confirmation question. A change in either is posted at once: the user
     * just tapped something and waits for the answer.
     */
    data class Rendered(
        val kind: String,
        val title: String,
        val text: String,
        val progress: Int?,
        val actions: List<NotifAction> = emptyList(),
        val actionsFor: String? = null,
        val note: String? = null,
    )

    private var last: Rendered? = null
    private var lastAtMs = Long.MIN_VALUE / 2

    /** Returns 0 to post now, -1 to skip (unchanged), or the delay after which to post. */
    fun decide(r: Rendered, nowMs: Long): Long {
        val l = last
        if (l == r) return -1
        if (l == null || l.kind != r.kind || l.progress != r.progress || l.actions != r.actions || l.note != r.note) return 0
        val wait = lastAtMs + minIntervalMs - nowMs
        return if (wait <= 0) 0 else wait
    }

    fun posted(r: Rendered, nowMs: Long) {
        last = r
        lastAtMs = nowMs
    }

    companion object {
        const val MIN_INTERVAL_MS = 5_000L
    }
}
