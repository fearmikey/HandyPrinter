package com.fearmikey.handyprinter.service

import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState

/** A button on the ongoing print notification. */
enum class NotifAction { PAUSE, RESUME, LIGHT_ON, LIGHT_OFF, STOP, CONFIRM_STOP, KEEP_PRINTING }

/** A command a notification action sends (always one PrinterCommands already has). */
enum class PrintCommand { PAUSE, RESUME, LIGHT_ON, LIGHT_OFF, STOP }

/** Short result shown in the notification text for a few seconds after an action. */
enum class ActionResult { PAUSE_SENT, RESUME_SENT, LIGHT_ON, LIGHT_OFF, STOP_SENT, NOT_SENT }

/**
 * Which actions the ongoing notification offers for a printer, and the two-step Stop: the first
 * Stop tap only asks ("Confirm stop" / "Keep printing"); the stop command is sent only on Confirm
 * within [confirmTimeoutMs], otherwise the normal actions come back. Pure logic, no Android.
 */
class NotificationActionState(
    private val confirmTimeoutMs: Long = CONFIRM_TIMEOUT_MS,
    private val feedbackMs: Long = FEEDBACK_MS,
) {
    private val confirmUntil = mutableMapOf<String, Long>()
    private val feedback = mutableMapOf<String, Pair<ActionResult, Long>>()

    /** Live, connected and printing: the only case where commands make sense. */
    private fun controllable(state: PrinterState, status: ConnectionStatus) =
        status == ConnectionStatus.Connected && state.hasReport && state.gcodeState.isActive

    fun isConfirmingStop(printerId: String, nowMs: Long): Boolean {
        val until = confirmUntil[printerId] ?: return false
        if (nowMs < until) return true
        confirmUntil -= printerId
        return false
    }

    /** The buttons to show, in order (at most three; Android shows three actions). */
    fun actionsFor(printerId: String, state: PrinterState, status: ConnectionStatus, nowMs: Long): List<NotifAction> {
        if (!controllable(state, status)) {
            confirmUntil -= printerId
            return emptyList()
        }
        if (isConfirmingStop(printerId, nowMs)) return listOf(NotifAction.CONFIRM_STOP, NotifAction.KEEP_PRINTING)
        val pauseResume = when (state.gcodeState) {
            GcodeState.RUNNING, GcodeState.PREPARE -> NotifAction.PAUSE
            GcodeState.PAUSE -> NotifAction.RESUME
            else -> null
        }
        val light = when (state.chamberLight) {
            true -> NotifAction.LIGHT_OFF
            false -> NotifAction.LIGHT_ON
            null -> null // the printer doesn't report a light
        }
        return listOfNotNull(pauseResume, light, NotifAction.STOP)
    }

    /**
     * Handles a tap. Returns the command to send, or null when nothing is sent (first Stop tap,
     * Keep printing, an expired confirmation, or a tap that no longer fits the printer's state).
     */
    fun onAction(printerId: String, action: NotifAction, state: PrinterState, status: ConnectionStatus, nowMs: Long): PrintCommand? {
        if (!controllable(state, status)) {
            confirmUntil -= printerId
            return null
        }
        val confirming = isConfirmingStop(printerId, nowMs)
        if (action != NotifAction.STOP) confirmUntil -= printerId
        return when (action) {
            NotifAction.STOP -> {
                confirmUntil[printerId] = nowMs + confirmTimeoutMs
                null
            }
            NotifAction.CONFIRM_STOP -> if (confirming) PrintCommand.STOP else null
            NotifAction.KEEP_PRINTING -> null
            NotifAction.PAUSE -> if (state.gcodeState == GcodeState.RUNNING || state.gcodeState == GcodeState.PREPARE) PrintCommand.PAUSE else null
            NotifAction.RESUME -> if (state.gcodeState == GcodeState.PAUSE) PrintCommand.RESUME else null
            NotifAction.LIGHT_ON -> PrintCommand.LIGHT_ON
            NotifAction.LIGHT_OFF -> PrintCommand.LIGHT_OFF
        }
    }

    /** Records what happened to a sent command, shown by [feedback] for [feedbackMs]. */
    fun onSent(printerId: String, command: PrintCommand, sent: Boolean, nowMs: Long) {
        val r = if (!sent) ActionResult.NOT_SENT else when (command) {
            PrintCommand.PAUSE -> ActionResult.PAUSE_SENT
            PrintCommand.RESUME -> ActionResult.RESUME_SENT
            PrintCommand.LIGHT_ON -> ActionResult.LIGHT_ON
            PrintCommand.LIGHT_OFF -> ActionResult.LIGHT_OFF
            PrintCommand.STOP -> ActionResult.STOP_SENT
        }
        feedback[printerId] = r to nowMs + feedbackMs
    }

    fun feedback(printerId: String, nowMs: Long): ActionResult? {
        val (r, until) = feedback[printerId] ?: return null
        if (nowMs < until) return r
        feedback -= printerId
        return null
    }

    /** The next time the notification must be redrawn (a confirmation or result expires), or null. */
    fun nextDeadline(nowMs: Long): Long? =
        (confirmUntil.values + feedback.values.map { it.second }).filter { it > nowMs }.minOrNull()

    companion object {
        const val CONFIRM_TIMEOUT_MS = 10_000L
        const val FEEDBACK_MS = 6_000L
    }
}

/**
 * "Bed cooled, part ready": after a print finishes with the bed above the threshold, watches the
 * bed temperature and fires once when it is at or below it. Gives up after [giveUpMs] or when a
 * new print starts. If the bed is already at or below the threshold when the print finishes
 * (e.g. PLA on a cool plate), there is nothing to wait for and no alert is posted: the
 * "print finished" notification already covers it. Pure logic, no Android.
 */
class PartReadyWatcher(private val giveUpMs: Long = GIVE_UP_MS) {
    private var prev: GcodeState? = null
    private var since: Long? = null

    val isWatching get() = since != null

    /** Returns true exactly when the "part ready" notification should be posted. */
    fun onState(s: PrinterState, connected: Boolean, nowMs: Long, enabled: Boolean, thresholdC: Int): Boolean {
        if (!s.hasReport) return false
        val p = prev
        prev = s.gcodeState
        if (p != null && p.isActive && s.gcodeState == GcodeState.FINISH && enabled && connected && s.bedTemp > thresholdC) {
            since = nowMs
            return false
        }
        val start = since ?: return false
        when {
            !enabled || s.gcodeState.isActive || nowMs - start > giveUpMs -> since = null
            connected && s.bedTemp <= thresholdC -> {
                since = null
                return true
            }
        }
        return false
    }

    companion object {
        const val GIVE_UP_MS = 45 * 60_000L
    }
}
