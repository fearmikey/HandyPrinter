package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.printer.ConnectionError
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.service.ActionResult
import com.fearmikey.handyprinter.service.MonitorLogic
import com.fearmikey.handyprinter.service.MonitoredPrinter
import com.fearmikey.handyprinter.service.NotifAction
import com.fearmikey.handyprinter.service.NotificationActionState
import com.fearmikey.handyprinter.service.OngoingContent
import com.fearmikey.handyprinter.service.PartReadyWatcher
import com.fearmikey.handyprinter.service.PrintCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ongoing-notification actions (two-step Stop) and the "bed cooled, part ready" alert. */
class NotificationActionsTest {
    private val connected = ConnectionStatus.Connected
    private fun st(state: GcodeState, light: Boolean? = false, bed: Float = 60f) =
        PrinterState(gcodeState = state, hasReport = true, jobKey = "job1", chamberLight = light, bedTemp = bed)

    @Test
    fun actionsDependOnState() {
        val a = NotificationActionState()
        assertEquals(listOf(NotifAction.PAUSE, NotifAction.LIGHT_ON, NotifAction.STOP), a.actionsFor("p", st(GcodeState.RUNNING), connected, 0))
        assertEquals(listOf(NotifAction.PAUSE, NotifAction.LIGHT_OFF, NotifAction.STOP), a.actionsFor("p", st(GcodeState.PREPARE, light = true), connected, 0))
        assertEquals(listOf(NotifAction.RESUME, NotifAction.LIGHT_ON, NotifAction.STOP), a.actionsFor("p", st(GcodeState.PAUSE), connected, 0))
        // No light in the report: no light button.
        assertEquals(listOf(NotifAction.PAUSE, NotifAction.STOP), a.actionsFor("p", st(GcodeState.RUNNING, light = null), connected, 0))
        // Not printing, stale or disconnected: no actions at all.
        assertEquals(emptyList<NotifAction>(), a.actionsFor("p", st(GcodeState.FINISH), connected, 0))
        assertEquals(emptyList<NotifAction>(), a.actionsFor("p", st(GcodeState.RUNNING), ConnectionStatus.Connecting, 0))
        assertEquals(emptyList<NotifAction>(), a.actionsFor("p", st(GcodeState.RUNNING),
            ConnectionStatus.Failed(ConnectionError.NoReports, retrying = true), 0))
        assertEquals(emptyList<NotifAction>(), a.actionsFor("p", PrinterState(gcodeState = GcodeState.RUNNING), connected, 0))
    }

    @Test
    fun firstStopTapNeverSendsAndAsksInstead() {
        val a = NotificationActionState(confirmTimeoutMs = 10_000)
        val s = st(GcodeState.RUNNING)
        assertNull(a.onAction("p", NotifAction.STOP, s, connected, 1_000))
        assertTrue(a.isConfirmingStop("p", 1_000))
        assertEquals(listOf(NotifAction.CONFIRM_STOP, NotifAction.KEEP_PRINTING), a.actionsFor("p", s, connected, 2_000))
        // Another printer is unaffected.
        assertEquals(listOf(NotifAction.PAUSE, NotifAction.LIGHT_ON, NotifAction.STOP), a.actionsFor("q", s, connected, 2_000))
        assertEquals(PrintCommand.STOP, a.onAction("p", NotifAction.CONFIRM_STOP, s, connected, 5_000))
        assertFalse(a.isConfirmingStop("p", 5_000))
        // A second Confirm (stale button) sends nothing.
        assertNull(a.onAction("p", NotifAction.CONFIRM_STOP, s, connected, 5_100))
    }

    @Test
    fun keepPrintingAndTimeoutRestoreTheNormalActions() {
        val a = NotificationActionState(confirmTimeoutMs = 10_000)
        val s = st(GcodeState.RUNNING)
        a.onAction("p", NotifAction.STOP, s, connected, 0)
        assertNull(a.onAction("p", NotifAction.KEEP_PRINTING, s, connected, 3_000))
        assertEquals(listOf(NotifAction.PAUSE, NotifAction.LIGHT_ON, NotifAction.STOP), a.actionsFor("p", s, connected, 3_000))

        a.onAction("p", NotifAction.STOP, s, connected, 20_000)
        assertEquals(30_000L, a.nextDeadline(20_000))
        assertTrue(a.isConfirmingStop("p", 29_999))
        assertFalse(a.isConfirmingStop("p", 30_000))
        assertEquals(listOf(NotifAction.PAUSE, NotifAction.LIGHT_ON, NotifAction.STOP), a.actionsFor("p", s, connected, 30_000))
        // Confirm after the timeout sends nothing.
        assertNull(a.onAction("p", NotifAction.CONFIRM_STOP, s, connected, 31_000))
    }

    @Test
    fun confirmationDroppedWhenConnectionGoesOrPrintEnds() {
        val a = NotificationActionState()
        a.onAction("p", NotifAction.STOP, st(GcodeState.RUNNING), connected, 0)
        assertEquals(emptyList<NotifAction>(), a.actionsFor("p", st(GcodeState.RUNNING), ConnectionStatus.Connecting, 1_000))
        assertNull(a.onAction("p", NotifAction.CONFIRM_STOP, st(GcodeState.RUNNING), connected, 2_000))
        a.onAction("p", NotifAction.STOP, st(GcodeState.RUNNING), connected, 3_000)
        assertNull(a.onAction("p", NotifAction.CONFIRM_STOP, st(GcodeState.FINISH), connected, 4_000))
    }

    @Test
    fun commandsMatchStateAndResultsExpire() {
        val a = NotificationActionState(feedbackMs = 6_000)
        assertEquals(PrintCommand.PAUSE, a.onAction("p", NotifAction.PAUSE, st(GcodeState.RUNNING), connected, 0))
        // Pause on an already paused print (stale button) sends nothing; Resume does.
        assertNull(a.onAction("p", NotifAction.PAUSE, st(GcodeState.PAUSE), connected, 0))
        assertEquals(PrintCommand.RESUME, a.onAction("p", NotifAction.RESUME, st(GcodeState.PAUSE), connected, 0))
        assertNull(a.onAction("p", NotifAction.RESUME, st(GcodeState.RUNNING), connected, 0))
        assertEquals(PrintCommand.LIGHT_ON, a.onAction("p", NotifAction.LIGHT_ON, st(GcodeState.RUNNING), connected, 0))
        assertNull(a.onAction("p", NotifAction.LIGHT_ON, st(GcodeState.RUNNING), ConnectionStatus.Disconnected, 0))

        a.onSent("p", PrintCommand.PAUSE, sent = true, nowMs = 1_000)
        assertEquals(ActionResult.PAUSE_SENT, a.feedback("p", 6_999))
        assertEquals(7_000L, a.nextDeadline(1_000))
        assertNull(a.feedback("p", 7_000))
        a.onSent("p", PrintCommand.STOP, sent = false, nowMs = 8_000)
        assertEquals(ActionResult.NOT_SENT, a.feedback("p", 8_000))
        a.onSent("p", PrintCommand.STOP, sent = true, nowMs = 9_000)
        assertEquals(ActionResult.STOP_SENT, a.feedback("p", 9_000))
    }

    @Test
    fun actionOrNoteChangesPostAtOnce() {
        val th = com.fearmikey.handyprinter.service.OngoingThrottle(minIntervalMs = 5_000)
        val a = com.fearmikey.handyprinter.service.OngoingThrottle.Rendered(
            "printing:p", "P1S: Printing 37%", "Benchy", 37, listOf(NotifAction.PAUSE, NotifAction.STOP), "p",
        )
        th.posted(a, 0)
        assertEquals(0L, th.decide(a.copy(actions = listOf(NotifAction.CONFIRM_STOP, NotifAction.KEEP_PRINTING)), 1_000))
        assertEquals(0L, th.decide(a.copy(note = "Pause sent"), 1_000))
    }

    @Test
    fun partReadyFiresOnceWhenBedCools() {
        val w = PartReadyWatcher(giveUpMs = 45 * 60_000L)
        fun on(state: GcodeState, bed: Float, t: Long, connected: Boolean = true, enabled: Boolean = true) =
            w.onState(st(state, bed = bed), connected, t, enabled, 35)
        assertFalse(on(GcodeState.RUNNING, 60f, 0))
        assertFalse(on(GcodeState.FINISH, 58f, 1_000))
        assertTrue(w.isWatching)
        assertFalse(on(GcodeState.FINISH, 45f, 60_000))
        // Stale (disconnected) state doesn't count.
        assertFalse(on(GcodeState.FINISH, 30f, 70_000, connected = false))
        assertFalse(on(GcodeState.FINISH, 35.5f, 80_000))
        assertTrue(on(GcodeState.FINISH, 35f, 90_000))
        assertFalse(w.isWatching)
        assertFalse(on(GcodeState.FINISH, 30f, 100_000))
        assertFalse(on(GcodeState.IDLE, 25f, 110_000))
    }

    @Test
    fun partReadyGivesUpOnNewPrintTimeoutColdBedOrDisabled() {
        // New print starts while cooling.
        val a = PartReadyWatcher()
        a.onState(st(GcodeState.RUNNING), true, 0, true, 35)
        a.onState(st(GcodeState.FINISH, bed = 55f), true, 1, true, 35)
        assertFalse(a.onState(st(GcodeState.PREPARE, bed = 50f), true, 2, true, 35))
        assertFalse(a.isWatching)
        assertFalse(a.onState(st(GcodeState.PREPARE, bed = 20f), true, 3, true, 35))

        // Gives up after the timeout.
        val b = PartReadyWatcher(giveUpMs = 1_000)
        b.onState(st(GcodeState.RUNNING), true, 0, true, 35)
        b.onState(st(GcodeState.FINISH, bed = 55f), true, 10, true, 35)
        assertFalse(b.onState(st(GcodeState.FINISH, bed = 50f), true, 2_000, true, 35))
        assertFalse(b.isWatching)
        assertFalse(b.onState(st(GcodeState.FINISH, bed = 20f), true, 2_100, true, 35))

        // Bed never got hot (cool-plate PLA): nothing to wait for, no alert.
        val c = PartReadyWatcher()
        c.onState(st(GcodeState.RUNNING, bed = 30f), true, 0, true, 35)
        assertFalse(c.onState(st(GcodeState.FINISH, bed = 30f), true, 1, true, 35))
        assertFalse(c.isWatching)

        // Turned off: no watching, and switching it off mid-wait cancels.
        val d = PartReadyWatcher()
        d.onState(st(GcodeState.RUNNING), true, 0, false, 35)
        assertFalse(d.onState(st(GcodeState.FINISH, bed = 55f), true, 1, false, 35))
        assertFalse(d.isWatching)
        val e = PartReadyWatcher()
        e.onState(st(GcodeState.RUNNING), true, 0, true, 35)
        e.onState(st(GcodeState.FINISH, bed = 55f), true, 1, true, 35)
        assertFalse(e.onState(st(GcodeState.FINISH, bed = 20f), true, 2, false, 35))
        assertFalse(e.isWatching)

        // Service started after the print already finished: no alert for the past.
        val f = PartReadyWatcher()
        assertFalse(f.onState(st(GcodeState.FINISH, bed = 55f), true, 0, true, 35))
        assertFalse(f.isWatching)
    }

    @Test
    fun coolingPrinterKeepsTheMonitorRunning() {
        val p = MonitoredPrinter("p", "P1S", st(GcodeState.FINISH, bed = 50f), connected, null)
        val idle = MonitorLogic.summarize(listOf(p), 0)
        assertEquals(OngoingContent.NoActivePrints, idle.content)
        assertFalse(idle.keepRunning)
        val cooling = MonitorLogic.summarize(listOf(p), 0, coolingIds = setOf("p"))
        assertEquals(OngoingContent.BedCooling(p, 0), cooling.content)
        assertTrue(cooling.keepRunning)
        // A live print wins over a cooling printer in the notification.
        val q = MonitoredPrinter("q", "X1", st(GcodeState.RUNNING), connected, null)
        assertEquals(OngoingContent.Printing(q, 0), MonitorLogic.summarize(listOf(p, q), 0, coolingIds = setOf("p")).content)
    }
}
