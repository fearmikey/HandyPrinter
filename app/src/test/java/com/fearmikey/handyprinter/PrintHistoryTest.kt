package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.data.history.HistoryCodec
import com.fearmikey.handyprinter.data.history.HistoryEntry
import com.fearmikey.handyprinter.data.history.HistoryList
import com.fearmikey.handyprinter.data.history.HistoryTracker
import com.fearmikey.handyprinter.data.history.JobFiles
import com.fearmikey.handyprinter.data.history.JobResult
import com.fearmikey.handyprinter.data.history.OpenJob
import com.fearmikey.handyprinter.data.history.StartHint
import com.fearmikey.handyprinter.files.ThreeMf
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Print history: job start/end detection, dedupe across reconnects and restarts, finding the job's file. */
class PrintHistoryTest {
    private fun st(state: GcodeState, key: String = "start:100", name: String = "Benchy", file: String = "Benchy.gcode.3mf", error: Long = 0, progress: Int = 0) =
        PrinterState(gcodeState = state, hasReport = true, jobKey = key, taskName = name, gcodeFile = file, printError = error, progress = progress)

    /** Feeds states one by one like the recorder does; returns the ended entries and the last open job. */
    private class Run(var open: OpenJob? = null) {
        var prev: PrinterState? = null
        val ended = mutableListOf<HistoryEntry>()
        fun feed(s: PrinterState, now: Long, lastStop: Long = 0, hint: StartHint? = null) {
            val step = HistoryTracker.step(open, prev, s, "p1", "P1S", now, lastStop, hint)
            prev = s
            open = step.open
            step.ended?.let { ended += it }
        }
    }

    @Test
    fun jobFromPrepareToFinishIsRecordedOnce() {
        val r = Run()
        r.feed(st(GcodeState.IDLE, key = "start:0", name = "", file = ""), 0)
        r.feed(st(GcodeState.PREPARE), 1_000)
        r.feed(st(GcodeState.RUNNING, progress = 40), 60_000)
        r.feed(st(GcodeState.PAUSE, progress = 40), 70_000)
        r.feed(st(GcodeState.RUNNING, progress = 41), 80_000)
        r.feed(st(GcodeState.FINISH, progress = 100), 601_000)
        r.feed(st(GcodeState.FINISH, progress = 100), 602_000) // more reports after the end
        assertEquals(1, r.ended.size)
        val e = r.ended.single()
        assertEquals(JobResult.FINISHED, e.result)
        assertEquals("Benchy", e.name)
        assertEquals(1_000L, e.startedAt)
        assertEquals(600_000L, e.durationMs)
        assertTrue(e.startSeen)
        assertNull(r.open)
    }

    @Test
    fun reconnectWithTheSameStateDoesNotRecordTwice() {
        val r = Run()
        r.feed(st(GcodeState.RUNNING), 0)
        r.feed(st(GcodeState.FINISH), 10)
        // After a reconnect the parser keeps the last state and the next full report repeats it.
        r.feed(st(GcodeState.FINISH), 20)
        r.feed(st(GcodeState.IDLE), 30)
        assertEquals(1, r.ended.size)
    }

    @Test
    fun appRestartMidPrintResumesTheOpenJob() {
        val first = Run()
        first.feed(st(GcodeState.IDLE, key = "start:0"), 0)
        first.feed(st(GcodeState.PREPARE), 1_000)
        val persisted = first.open
        assertNotNull(persisted)
        // New process: no previous state, the open job comes back from storage.
        val second = Run(persisted)
        second.feed(st(GcodeState.RUNNING, progress = 50), 300_000)
        assertEquals(persisted!!.startedAt, second.open!!.startedAt)
        second.feed(st(GcodeState.FINISH), 600_000)
        assertEquals(1, second.ended.size)
        assertEquals(1_000L, second.ended.single().startedAt)
    }

    @Test
    fun appRestartAfterTheEndClosesTheOpenJobWithItsResult() {
        val open = Run().apply { feed(st(GcodeState.IDLE, key = "start:0"), 0); feed(st(GcodeState.RUNNING), 1) }.open
        val r = Run(open)
        r.feed(st(GcodeState.FINISH), 500)
        assertEquals(JobResult.FINISHED, r.ended.single().result)
    }

    @Test
    fun finishedJobSeenOnlyAfterTheFactIsNotRecorded() {
        val r = Run()
        r.feed(st(GcodeState.FINISH), 0)
        r.feed(st(GcodeState.IDLE), 1)
        assertTrue(r.ended.isEmpty())
    }

    @Test
    fun jobAlreadyRunningAtFirstSightIsMarkedAsPartial() {
        val r = Run()
        r.feed(st(GcodeState.RUNNING, progress = 30), 0)
        r.feed(st(GcodeState.FINISH), 100)
        assertEquals(false, r.ended.single().startSeen)
    }

    @Test
    fun stopAndFailureAreToldApart() {
        val stoppedByCode = Run().apply {
            feed(st(GcodeState.RUNNING), 0); feed(st(GcodeState.FAILED, error = PrinterState.PRINT_ERROR_CANCELLED), 10)
        }
        assertEquals(JobResult.STOPPED, stoppedByCode.ended.single().result)
        val stoppedFromApp = Run().apply {
            feed(st(GcodeState.RUNNING), 0); feed(st(GcodeState.FAILED, error = 0x0500_4001), 10_000, lastStop = 9_000)
        }
        assertEquals(JobResult.STOPPED, stoppedFromApp.ended.single().result)
        val failed = Run().apply {
            feed(st(GcodeState.RUNNING), 0); feed(st(GcodeState.FAILED, error = 0x0C00_4001), 10_000)
        }
        assertEquals(JobResult.FAILED, failed.ended.single().result)
    }

    @Test
    fun aNewJobWhileAnotherIsOpenClosesTheOldOneAsUnknown() {
        val open = OpenJob("p1", "start:1", "Old", "Old.3mf", null, null, 0, true, null)
        val r = Run(open)
        r.feed(st(GcodeState.RUNNING, key = "start:2", name = "New", file = "New.3mf"), 1_000)
        assertEquals(JobResult.UNKNOWN, r.ended.single().result)
        assertEquals("Old", r.ended.single().name)
        assertEquals("New", r.open!!.name)
    }

    @Test
    fun aJobKeyChangeMidPrintIsTheSameJob() {
        val r = Run()
        r.feed(st(GcodeState.IDLE, key = "start:0"), 0)
        r.feed(st(GcodeState.PREPARE, key = "name:Benchy|Benchy.gcode.3mf"), 1)
        r.feed(st(GcodeState.RUNNING, key = "start:555"), 2)
        r.feed(st(GcodeState.FINISH, key = "start:555"), 3)
        assertEquals(1, r.ended.size)
        assertEquals(JobResult.FINISHED, r.ended.single().result)
    }

    @Test
    fun theSameFileTwiceInARowIsTwoJobs() {
        val r = Run()
        val key = "name:Benchy|Benchy.gcode.3mf"
        r.feed(st(GcodeState.IDLE, key = key), 0)
        r.feed(st(GcodeState.RUNNING, key = key), 1)
        r.feed(st(GcodeState.FINISH, key = key), 2)
        r.feed(st(GcodeState.PREPARE, key = key), 3)
        r.feed(st(GcodeState.FINISH, key = key), 4)
        assertEquals(2, r.ended.size)
        assertTrue(r.ended[0].id != r.ended[1].id)
    }

    @Test
    fun startHintFromThisAppNamesTheFileAndPlate() {
        val r = Run()
        val hint = StartHint("/cache/Phone_Stand.3mf", 2, 1_000)
        r.feed(st(GcodeState.IDLE, key = "start:0"), 0)
        r.feed(st(GcodeState.PREPARE, name = "Phone_Stand", file = "Phone_Stand.3mf"), 2_000, hint = hint)
        assertEquals("/cache/Phone_Stand.3mf", r.open!!.filePath)
        assertEquals(2, r.open!!.plate)
        // A stale or unrelated hint is ignored.
        val other = Run()
        other.feed(st(GcodeState.PREPARE, name = "Benchy"), 2_000, hint = hint)
        assertNull(other.open!!.filePath)
    }

    @Test
    fun historyListDedupesCapsAndEnriches() {
        fun e(i: Int) = HistoryEntry("id$i", "p1", "P1S", "Job $i", "k$i", null, null, i.toLong(), i + 1L, true, JobResult.FINISHED, null)
        var list = emptyList<HistoryEntry>()
        repeat(5) { list = HistoryList.add(list, e(it), max = 3) }
        assertEquals(listOf("id4", "id3", "id2"), list.map { it.id })
        assertEquals(list, HistoryList.add(list, e(4), max = 3))
        list = HistoryList.enrich(list, "p1", "k3", "/cache/x.3mf", 1, 12.5)
        assertEquals("/cache/x.3mf", list[1].filePath)
        assertEquals(12.5, list[1].weightGrams!!, 0.001)
        // Known values are not overwritten.
        list = HistoryList.enrich(list, "p1", "k3", "/other.3mf", 2, 1.0)
        assertEquals("/cache/x.3mf", list[1].filePath)
    }

    @Test
    fun historyRoundTripsThroughJson() {
        val e = HistoryEntry("p1|k|1", "p1", "P1S", "Cube", "k", "/cache/Cube.3mf", 1, 1, 61_000, false, JobResult.STOPPED, 12.4)
        val f = e.copy(id = "p1|k|2", filePath = null, plate = null, weightGrams = null, result = JobResult.UNKNOWN)
        assertEquals(listOf(e, f), HistoryCodec.entriesFromJson(HistoryCodec.entriesToJson(listOf(e, f))))
        assertEquals(emptyList<HistoryEntry>(), HistoryCodec.entriesFromJson("not json"))
        val open = OpenJob("p1", "k", "Cube", "Cube.3mf", null, 2, 5, true, null)
        assertEquals(open, HistoryCodec.openFromJson(HistoryCodec.openToJson(open)))
    }

    @Test
    fun jobFileCandidatesFromReportFields() {
        // P1 LAN print: gcode_file is the project's file name.
        assertEquals("Cube.gcode.3mf", JobFiles.candidateNames("Cube", "Cube.gcode.3mf").first())
        // X1 style: the plate G-code inside the project; the project is found by the task name.
        assertEquals(listOf("Box.gcode.3mf", "Box.3mf"), JobFiles.candidateNames("Box", "/data/Metadata/plate_1.gcode"))
        assertEquals(1, JobFiles.plateFromGcodeFile("/data/Metadata/plate_1.gcode"))
        assertEquals(3, JobFiles.plateFromGcodeFile("Metadata/plate_3.gcode"))
        assertNull(JobFiles.plateFromGcodeFile("Cube.gcode.3mf"))
        assertEquals("/cache/Cube.3mf", JobFiles.directPath("/cache/Cube.3mf"))
        assertEquals("/model/Clip.gcode", JobFiles.directPath("/sdcard/model/Clip.gcode"))
        assertNull(JobFiles.directPath("/data/Metadata/plate_1.gcode"))
        assertNull(JobFiles.directPath("Cube.3mf"))
        val listing = listOf(
            RemoteFile("cube.3MF", "/cache/cube.3MF", false, 10, ""),
            RemoteFile("Cube.gcode.3mf", "/Cube.gcode.3mf", true, 0, ""),
        )
        assertEquals("/cache/cube.3MF", JobFiles.match(JobFiles.candidateNames("Cube", ""), listing)?.path)
        assertNull(JobFiles.match(listOf("Other.3mf"), listing))
    }

    @Test
    fun runningPlateIsOnlyGuessedWhenUnambiguous() {
        assertEquals(2, ThreeMf.choosePlate(2, setOf(1, 2), listOf(1, 2)))
        assertEquals(1, ThreeMf.choosePlate(null, setOf(1), listOf(1, 2)))
        assertEquals(4, ThreeMf.choosePlate(null, emptySet(), listOf(4)))
        assertNull(ThreeMf.choosePlate(null, setOf(1, 2), listOf(1, 2)))
        // A hint for a plate the file doesn't have isn't trusted.
        assertNull(ThreeMf.choosePlate(5, setOf(1, 2), listOf(1, 2)))
    }
}
