package com.fearmikey.handyprinter.data.history

import android.annotation.SuppressLint
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState

/**
 * Turns one printer's live state stream into print-history records. Pure logic, no Android: the
 * caller keeps the previous state and the [OpenJob] (persisted, so an app restart mid-print
 * resumes the same job instead of recording it twice).
 *
 * Reconnects keep the last state (ReportParser.beginResync), so they produce no transitions; a
 * FINISH/FAILED closes the open job once, and an end seen without an open job (the job ran while
 * the app was closed and wasn't seen starting) is not recorded.
 */
object HistoryTracker {
    /** Same window as the notifications use to call a FAILED end after the user's Stop "stopped". */
    const val USER_STOP_WINDOW_MS = 120_000L
    /** How long after "Print" in this app a starting job is matched to that file. */
    const val HINT_WINDOW_MS = 10 * 60_000L

    data class Step(val open: OpenJob?, val ended: HistoryEntry?)

    fun step(
        open: OpenJob?,
        prev: PrinterState?,
        s: PrinterState,
        printerId: String,
        printerName: String,
        now: Long,
        lastStopRequestAt: Long = 0,
        hint: StartHint? = null,
    ): Step {
        if (!s.hasReport) return Step(open, null)
        val st = s.gcodeState
        val prevActive = prev?.gcodeState?.isActive == true
        val userStop = lastStopRequestAt > 0 && now - lastStopRequestAt in 0..USER_STOP_WINDOW_MS
        return when {
            st.isActive -> {
                if (open == null) return Step(newJob(prev, s, printerId, now, hint), null)
                // While the print runs, a changing job key (ids filled in after PREPARE) is the same
                // job as long as the name stays; a different name means a new job started while
                // the app wasn't looking.
                val sameName = open.name == s.taskName || s.taskName.isBlank() || open.name.isBlank()
                val same = open.jobKey == s.jobKey ||
                    (prevActive && sameName) ||
                    (prev == null && open.name == s.taskName && open.gcodeFile == s.gcodeFile)
                if (same) {
                    val updated = open.copy(
                        jobKey = s.jobKey,
                        name = s.taskName.ifBlank { open.name },
                        gcodeFile = s.gcodeFile.ifBlank { open.gcodeFile },
                    )
                    Step(updated, null)
                } else {
                    Step(newJob(prev, s, printerId, now, hint), close(open, JobResult.UNKNOWN, now, printerName))
                }
            }
            st == GcodeState.FINISH || st == GcodeState.FAILED -> {
                open ?: return Step(null, null)
                val sameName = open.name == s.taskName || s.taskName.isBlank() || open.name.isBlank()
                val sameJob = open.jobKey == s.jobKey || (prevActive && sameName)
                val result = when {
                    !sameJob -> JobResult.UNKNOWN
                    st == GcodeState.FINISH -> JobResult.FINISHED
                    s.isUserCancel || userStop -> JobResult.STOPPED
                    else -> JobResult.FAILED
                }
                Step(null, close(open, result, now, printerName))
            }
            st == GcodeState.IDLE -> {
                open ?: return Step(null, null)
                // Back to idle without a FINISH/FAILED we saw: only a recent Stop explains it.
                Step(null, close(open, if (prevActive && userStop) JobResult.STOPPED else JobResult.UNKNOWN, now, printerName))
            }
            else -> Step(open, null)
        }
    }

    /** True when [hint] (a print this app just started) is the job [s] reports. */
    fun hintMatches(hint: StartHint, s: PrinterState, now: Long): Boolean {
        if (now - hint.at !in 0..HINT_WINDOW_MS) return false
        val file = hint.path.substringAfterLast('/')
        val reported = s.gcodeFile.substringAfterLast('/')
        return s.taskName.equals(JobFiles.stem(file), ignoreCase = true) ||
            reported.equals(file, ignoreCase = true) ||
            (s.taskName.isBlank() && s.gcodeFile.isBlank())
    }

    private fun newJob(prev: PrinterState?, s: PrinterState, printerId: String, now: Long, hint: StartHint?): OpenJob {
        val fromHint = hint?.takeIf { hintMatches(it, s, now) }
        // Seen starting: a transition from a non-active state, or first seen while still preparing.
        val startSeen = (prev != null && !prev.gcodeState.isActive) || (s.gcodeState == GcodeState.PREPARE && s.progress == 0)
        return OpenJob(
            printerId = printerId,
            jobKey = s.jobKey,
            name = s.taskName.ifBlank { JobFiles.stem(s.gcodeFile.substringAfterLast('/')) },
            gcodeFile = s.gcodeFile,
            filePath = fromHint?.path ?: JobFiles.directPath(s.gcodeFile),
            plate = fromHint?.plate ?: JobFiles.plateFromGcodeFile(s.gcodeFile),
            startedAt = now,
            startSeen = startSeen,
            weightGrams = null,
        )
    }

    private fun close(open: OpenJob, result: JobResult, now: Long, printerName: String) = HistoryEntry(
        id = "${open.printerId}|${open.jobKey}|${open.startedAt}",
        printerId = open.printerId,
        printerName = printerName,
        name = open.name,
        jobKey = open.jobKey,
        filePath = open.filePath,
        plate = open.plate,
        startedAt = open.startedAt,
        endedAt = now,
        startSeen = open.startSeen,
        result = result,
        weightGrams = open.weightGrams,
    )
}

/**
 * Finding the running job's file on the printer's storage from the report fields. Known shapes
 * (from LAN-mode P1/X1 reports): `gcode_file` is the project's file name ("Cube.gcode.3mf") or
 * the plate G-code inside it ("/data/Metadata/plate_1.gcode"), `subtask_name` is the project name
 * without extension; the file sits in `/`, `/cache` or `/model`.
 */
object JobFiles {
    val SEARCH_DIRS = listOf("/", "/cache", "/model")
    private val PLATE = Regex("""(?:^|/)plate_(\d+)\.gcode$""", RegexOption.IGNORE_CASE)

    /** The plate number when `gcode_file` names a plate's G-code inside a project. */
    fun plateFromGcodeFile(gcodeFile: String): Int? =
        PLATE.find(gcodeFile.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

    /** File name without `.gcode.3mf` / `.3mf` / `.gcode`. */
    fun stem(name: String): String {
        val lower = name.lowercase()
        for (ext in listOf(".gcode.3mf", ".3mf", ".gcode")) if (lower.endsWith(ext)) return name.dropLast(ext.length)
        return name
    }

    /**
     * The storage path when `gcode_file` already is one ("/cache/Cube.3mf", "ftp:///model/x.gcode",
     * "/sdcard/model/x.gcode"); null for bare names and for the printer's internal paths (/data/...).
     * These are paths on the printer's SD card, not on this phone (hence the SdCardPath suppression).
     */
    @SuppressLint("SdCardPath")
    fun directPath(gcodeFile: String): String? {
        var p = gcodeFile.trim().removePrefix("ftp://").removePrefix("file://")
        for (root in listOf("/mnt/sdcard", "/sdcard")) if (p.startsWith("$root/")) p = p.removePrefix(root)
        if (!p.startsWith("/") || p.startsWith("/data/") || plateFromGcodeFile(p) != null) return null
        val lower = p.lowercase()
        return p.takeIf { lower.endsWith(".3mf") || lower.endsWith(".gcode") }
    }

    /** File names that may hold the job, best first. */
    fun candidateNames(taskName: String, gcodeFile: String): List<String> {
        val out = LinkedHashSet<String>()
        val base = gcodeFile.trim().substringAfterLast('/')
        val isPlateGcode = plateFromGcodeFile(gcodeFile) != null
        if (base.endsWith(".3mf", true)) out += base
        val name = taskName.trim()
        if (name.isNotEmpty() && !name.contains('/')) {
            if (name.endsWith(".3mf", true)) out += name
            else {
                out += "$name.gcode.3mf"
                out += "$name.3mf"
            }
        }
        if (base.isNotEmpty() && !isPlateGcode && !base.endsWith(".3mf", true)) {
            if (base.endsWith(".gcode", true)) out += base
            out += "${stem(base)}.gcode.3mf"
            out += "${stem(base)}.3mf"
        }
        return out.toList()
    }

    /** The first candidate found in [listing] (files of the searched folders), names compared case-insensitively. */
    fun match(candidates: List<String>, listing: List<RemoteFile>): RemoteFile? {
        for (c in candidates) listing.firstOrNull { !it.isDirectory && it.name.equals(c, ignoreCase = true) }?.let { return it }
        return null
    }
}
