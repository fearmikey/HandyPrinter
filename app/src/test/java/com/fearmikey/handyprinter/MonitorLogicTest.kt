package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.printer.ConnectionError
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.HmsAlert
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.service.MonitorLogic
import com.fearmikey.handyprinter.service.MonitoredPrinter
import com.fearmikey.handyprinter.service.OngoingContent
import com.fearmikey.handyprinter.service.OngoingThrottle
import com.fearmikey.handyprinter.service.PrintEvent
import com.fearmikey.handyprinter.service.PrintEventTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Background monitor: which notifications fire, what the ongoing notification shows, when it stops. */
class MonitorLogicTest {
    private fun st(state: GcodeState, job: String = "job1", error: Long = 0, hms: List<HmsAlert> = emptyList()) =
        PrinterState(gcodeState = state, hasReport = true, jobKey = job, taskName = "Benchy", printError = error, hms = hms)

    @Test
    fun pauseAndFailureNotifyOncePerJobAcrossReconnects() {
        val t = PrintEventTracker()
        assertEquals(emptyList<PrintEvent>(), t.onState(st(GcodeState.RUNNING), 0))
        assertEquals(listOf<PrintEvent>(PrintEvent.Paused(null)), t.onState(st(GcodeState.PAUSE), 1))
        // A reconnect that briefly yields another state and then PAUSE again: no second alert.
        assertTrue(t.onState(st(GcodeState.IDLE), 2).isEmpty())
        assertTrue(t.onState(st(GcodeState.PAUSE), 3).isEmpty())
        // Resumed and paused again (e.g. second runout): that is a new alert.
        assertTrue(t.onState(st(GcodeState.RUNNING), 4).isEmpty())
        assertEquals(listOf<PrintEvent>(PrintEvent.Paused(null)), t.onState(st(GcodeState.PAUSE), 5))
        assertEquals(listOf<PrintEvent>(PrintEvent.Failed("0700_8010")), t.onState(st(GcodeState.FAILED, error = 0x07008010), 6))
        assertTrue(t.onState(st(GcodeState.IDLE), 7).isEmpty())
        assertTrue(t.onState(st(GcodeState.FAILED, error = 0x07008010), 8).isEmpty())
        // A new print re-arms everything.
        assertTrue(t.onState(st(GcodeState.PREPARE, job = "job2"), 9).isEmpty())
        assertEquals(listOf<PrintEvent>(PrintEvent.Finished), t.onState(st(GcodeState.FINISH, job = "job2"), 10))
    }

    @Test
    fun userStopIsNotAFailure() {
        val t = PrintEventTracker()
        t.onState(st(GcodeState.RUNNING), 0)
        // The printer's cancel code, even without a stop from this app (stopped on the printer).
        assertEquals(listOf<PrintEvent>(PrintEvent.Stopped), t.onState(st(GcodeState.FAILED, error = PrinterState.PRINT_ERROR_CANCELLED), 1))

        val t2 = PrintEventTracker()
        t2.onState(st(GcodeState.RUNNING), 0)
        assertEquals(listOf<PrintEvent>(PrintEvent.Stopped), t2.onState(st(GcodeState.FAILED), 10_000, lastStopRequestAt = 5_000))
        val t3 = PrintEventTracker()
        t3.onState(st(GcodeState.RUNNING), 0)
        assertEquals(listOf<PrintEvent>(PrintEvent.Failed(null)), t3.onState(st(GcodeState.FAILED), 500_000, lastStopRequestAt = 5_000))
    }

    @Test
    fun ownPauseIsNotAnnouncedAndFirstStateIsSilent() {
        val t = PrintEventTracker()
        assertTrue(t.onState(st(GcodeState.FAILED), 0).isEmpty()) // service started after the failure
        t.onState(st(GcodeState.RUNNING, job = "j2"), 1)
        assertTrue(t.onState(st(GcodeState.PAUSE, job = "j2"), 2_000, lastPauseRequestAt = 1_500).isEmpty())
        assertTrue(t.onState(PrinterState(), 3_000).isEmpty()) // no report yet: ignored
    }

    @Test
    fun newSeriousHmsOnly() {
        val t = PrintEventTracker()
        val fatal = HmsAlert(0x0300_0100L, 0x0001_0007L)
        val info = HmsAlert(0x0700_0100L, 0x0004_0001L)
        t.onState(st(GcodeState.RUNNING), 0)
        assertEquals(listOf<PrintEvent>(PrintEvent.Hms(listOf(fatal))), t.onState(st(GcodeState.RUNNING, hms = listOf(fatal, info)), 1))
        assertTrue(t.onState(st(GcodeState.RUNNING, hms = listOf(fatal, info)), 2).isEmpty())
    }

    @Test
    fun authorizationAlertIsNotNotified() {
        // 0500_0500_0001_0007 is severity 1 (fatal) but follows a refused command from the app,
        // which the printer screen already reports.
        val t = PrintEventTracker()
        val auth = HmsAlert(0x0500_0500L, 0x0001_0007L)
        val fatal = HmsAlert(0x0300_0100L, 0x0001_0007L)
        t.onState(st(GcodeState.IDLE), 0)
        assertTrue(t.onState(st(GcodeState.IDLE, hms = listOf(auth)), 1).isEmpty())
        assertEquals(listOf<PrintEvent>(PrintEvent.Hms(listOf(fatal))), t.onState(st(GcodeState.IDLE, hms = listOf(auth, fatal)), 2))
    }

    private fun printer(state: GcodeState, status: ConnectionStatus, since: Long? = null, hasReport: Boolean = true) =
        MonitoredPrinter("p1", "P1S", PrinterState(gcodeState = state, hasReport = hasReport, progress = 37), status, since)

    @Test
    fun ongoingShowsLostConnectionAndStopsAfterTimeout() {
        val live = MonitorLogic.summarize(listOf(printer(GcodeState.RUNNING, ConnectionStatus.Connected)), 0)
        assertTrue(live.content is OngoingContent.Printing)
        assertTrue(live.keepRunning)

        val failed = ConnectionStatus.Failed(ConnectionError.NoReports, retrying = true)
        // A reconnect of a few seconds keeps showing progress.
        val blip = MonitorLogic.summarize(listOf(printer(GcodeState.RUNNING, failed, since = 0)), 5_000)
        assertTrue(blip.content is OngoingContent.Printing)
        val lost = MonitorLogic.summarize(listOf(printer(GcodeState.RUNNING, failed, since = 0)), 60_000)
        assertTrue(lost.content is OngoingContent.ConnectionLost)
        assertTrue(lost.keepRunning)

        val gone = MonitorLogic.summarize(listOf(printer(GcodeState.RUNNING, failed, since = 0)), MonitorLogic.LOST_TIMEOUT_MS)
        assertEquals(OngoingContent.NoActivePrints, gone.content)
        assertFalse(gone.keepRunning)

        // Needs the user (cert changed / wrong code): no reconnects, so don't keep running.
        val cert = MonitorLogic.summarize(listOf(printer(GcodeState.RUNNING, ConnectionStatus.CertificateChanged("ab"), since = 0)), 1_000)
        assertFalse(cert.keepRunning)

        // Never answered: "Connecting…" until the timeout.
        val pending = MonitorLogic.summarize(listOf(printer(GcodeState.IDLE, ConnectionStatus.Connecting, since = 0, hasReport = false)), 1_000)
        assertEquals(OngoingContent.Connecting, pending.content)
        assertTrue(pending.keepRunning)

        val idle = MonitorLogic.summarize(listOf(printer(GcodeState.FINISH, ConnectionStatus.Connected)), 1_000)
        assertFalse(idle.keepRunning)
    }

    @Test
    fun ongoingUpdatesAreThrottled() {
        val th = OngoingThrottle(minIntervalMs = 5_000)
        val a = OngoingThrottle.Rendered("printing:p1", "P1S: Printing 37%", "Benchy · 1h 35m left", 37)
        assertEquals(0L, th.decide(a, 0))
        th.posted(a, 0)
        assertEquals(-1L, th.decide(a, 1_000))
        val eta = a.copy(text = "Benchy · 1h 34m left")
        assertEquals(4_000L, th.decide(eta, 1_000))
        assertEquals(0L, th.decide(eta, 5_000))
        assertEquals(0L, th.decide(a.copy(progress = 38, title = "P1S: Printing 38%"), 1_000))
        assertEquals(0L, th.decide(a.copy(kind = "lost:p1", progress = null), 1_000))
    }
}
