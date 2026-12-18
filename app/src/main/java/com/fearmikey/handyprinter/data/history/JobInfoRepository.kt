package com.fearmikey.handyprinter.data.history

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import com.fearmikey.handyprinter.files.ThreeMf
import com.fearmikey.handyprinter.net.FtpException
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.net.downloadCancellable
import com.fearmikey.handyprinter.printer.ConnectionManager
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

/** What is known about a printer's current job file. [thumbnail] is the running plate's preview. */
data class JobInfo(
    val jobKey: String,
    val path: String?,
    val plate: Int?,
    val weightGrams: Double?,
    val thumbnail: Bitmap?,
)

/**
 * Finds the running job's file on the printer's storage and reads its plate thumbnail and weight.
 * P1 printers send no picture over MQTT, so the job's .3mf is fetched over FTPS (plain RETR of the
 * whole file into the cache, then the plate PNG is read from the zip). Results are cached per
 * printer + file + plate in memory and in a small size-capped folder in cacheDir, and each job is
 * looked up at most once per process: reports arriving every second never trigger new transfers.
 */
class JobInfoRepository(
    context: Context,
    private val connections: ConnectionManager,
    private val history: PrintHistoryStore,
    private val scope: CoroutineScope,
) {
    private val cacheDir = File(context.cacheDir, "job_thumbs")
    private val tempDir = context.cacheDir
    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private val _current = MutableStateFlow<Map<String, JobInfo>>(emptyMap())
    /** Per printer id: the last looked-up job. Check [JobInfo.jobKey] against the live state. */
    val current: StateFlow<Map<String, JobInfo>> = _current.asStateFlow()

    private class Attempt(val jobKey: String, val withThumbnail: Boolean, val job: Job)
    private val attempts = mutableMapOf<String, Attempt>()

    /**
     * Looks up [s]'s job file (once per job). With [withThumbnail] (the Print tab is showing it),
     * also fetches the plate thumbnail; without it (history recorder) only folder listings are
     * used, never a download.
     */
    fun request(printerId: String, s: PrinterState, withThumbnail: Boolean) {
        if (!hasJob(s)) return
        synchronized(attempts) {
            val a = attempts[printerId]
            if (a != null && a.jobKey == s.jobKey && (a.withThumbnail || !withThumbnail)) return
            // A different job (or an upgrade to a thumbnail): stop the old transfer.
            a?.job?.cancel()
            attempts[printerId] = Attempt(s.jobKey, withThumbnail, scope.launch(Dispatchers.IO) { lookUp(printerId, s, withThumbnail) })
        }
    }

    /** A cached thumbnail for a history entry, or null. Blocking disk read: call off the main thread. */
    fun cachedThumbnail(printerId: String, path: String?, plate: Int?): Bitmap? {
        if (path == null || plate == null) return null
        val key = thumbKey(printerId, path, plate)
        memory.get(key)?.let { return it }
        val f = File(cacheDir, hash(key) + ".png")
        if (!f.isFile) return null
        return runCatching { ThreeMf.decodeThumbnail(f.readBytes()) }.getOrNull()?.also {
            f.setLastModified(System.currentTimeMillis())
            memory.put(key, it)
        }
    }

    private suspend fun lookUp(printerId: String, s: PrinterState, withThumbnail: Boolean) {
        val conn = connections.get(printerId) ?: return
        val open = history.openJob(printerId)?.takeIf { it.jobKey == s.jobKey }
        val hint = history.hint(printerId)?.takeIf { HistoryTracker.hintMatches(it, s, System.currentTimeMillis()) }
        var path = open?.filePath ?: hint?.path ?: JobFiles.directPath(s.gcodeFile)
        val plateHint = open?.plate ?: hint?.plate ?: JobFiles.plateFromGcodeFile(s.gcodeFile)
        var size = -1L
        var storage: PrinterStorage? = null
        var retry = false
        fun publish(plate: Int?, weight: Double?, bmp: Bitmap?) =
            _current.update { it + (printerId to JobInfo(s.jobKey, path, plate, weight, bmp)) }
        try {
            if (path == null) {
                storage = conn.openStorage()
                val found = find(storage, JobFiles.candidateNames(s.taskName, s.gcodeFile)) ?: run {
                    publish(plateHint, null, null)
                    return
                }
                path = found.path
                size = found.size
            }
            val p: String = path
            if (!withThumbnail || !p.endsWith(".3mf", ignoreCase = true)) {
                publish(plateHint, null, null)
                return
            }
            cached(printerId, p, plateHint)?.let { (plate, weight, bmp) ->
                publish(plate, weight, bmp)
                return
            }
            if (size > MAX_PROJECT_BYTES) {
                publish(plateHint, null, null)
                return
            }
            val st = storage ?: conn.openStorage().also { storage = it }
            val temp = File.createTempFile("job", ".3mf", tempDir)
            try {
                temp.outputStream().use { out -> st.downloadCancellable(p, CappedOutputStream(out, MAX_PROJECT_BYTES)) }
                val jp = ThreeMf.readJobPlate(temp, plateHint)
                val bmp = jp.png?.let { ThreeMf.decodeThumbnail(it) }
                if (jp.plate != null) store(printerId, p, plateHint, jp, bmp)
                publish(jp.plate ?: plateHint, jp.weightGrams, bmp)
            } finally {
                withContext(NonCancellable) { temp.delete() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not found, .gcode-only, unreadable, printer away: the card just shows no picture.
            Log.i(TAG, "No job thumbnail: ${e.javaClass.simpleName}: ${e.message}")
            publish(plateHint, null, null)
            // Network trouble may pass: allow one more lookup of this job later (not on every
            // report). A missing file (550) or an oversized project won't change.
            retry = e is IOException && e !is FtpException && e !is TooLargeException
        } finally {
            storage?.let { st -> withContext(NonCancellable) { runCatching { st.close() } } }
        }
        if (retry) {
            delay(RETRY_MS)
            synchronized(attempts) { if (attempts[printerId]?.jobKey == s.jobKey) attempts.remove(printerId) }
        }
    }

    private fun find(storage: PrinterStorage, candidates: List<String>): RemoteFile? {
        if (candidates.isEmpty()) return null
        for (dir in JobFiles.SEARCH_DIRS) {
            val listing = runCatching { storage.list(dir) }.getOrNull() ?: continue
            JobFiles.match(candidates, listing)?.let { return it }
        }
        return null
    }

    /** Memory or disk hit for [path] with [plateHint] (null: the plate the file itself named). */
    private fun cached(printerId: String, path: String, plateHint: Int?): Triple<Int, Double?, Bitmap?>? {
        val meta = File(cacheDir, hash(metaKey(printerId, path, plateHint)) + ".json")
        if (!meta.isFile) return null
        val o = runCatching { JSONObject(meta.readText()) }.getOrNull() ?: return null
        val plate = o.optInt("plate", -1).takeIf { it > 0 } ?: return null
        val weight = if (o.has("weight")) o.optDouble("weight").takeUnless { it.isNaN() } else null
        meta.setLastModified(System.currentTimeMillis())
        return Triple(plate, weight, cachedThumbnail(printerId, path, plate))
    }

    private fun store(printerId: String, path: String, plateHint: Int?, jp: ThreeMf.JobPlate, bmp: Bitmap?) {
        val plate = jp.plate ?: return
        runCatching {
            cacheDir.mkdirs()
            jp.png?.let { File(cacheDir, hash(thumbKey(printerId, path, plate)) + ".png").writeBytes(it) }
            val meta = JSONObject().put("plate", plate).putOpt("weight", jp.weightGrams)
            File(cacheDir, hash(metaKey(printerId, path, plateHint)) + ".json").writeText(meta.toString())
            bmp?.let { memory.put(thumbKey(printerId, path, plate), it) }
            trim()
        }.onFailure { Log.i(TAG, "Thumbnail cache write failed: ${it.message}") }
    }

    /** Keeps the disk cache under [MAX_CACHE_BYTES] / [MAX_CACHE_FILES], oldest used first out. */
    private fun trim() {
        val files = cacheDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEachIndexed { i, f ->
            total += f.length()
            if (i >= MAX_CACHE_FILES || total > MAX_CACHE_BYTES) f.delete()
        }
    }

    private fun thumbKey(printerId: String, path: String, plate: Int) = "$printerId|$path|$plate"
    private fun metaKey(printerId: String, path: String, plateHint: Int?) = "$printerId|$path|${plateHint ?: "auto"}|meta"

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    private class TooLargeException : IOException("Project too large for a thumbnail")

    /** Stops a transfer that runs away (a huge or endless file). */
    private class CappedOutputStream(out: OutputStream, private val max: Long) : FilterOutputStream(out) {
        private var n = 0L
        override fun write(b: ByteArray, off: Int, len: Int) {
            n += len
            if (n > max) throw TooLargeException()
            out.write(b, off, len)
        }
        override fun write(b: Int) {
            if (++n > max) throw TooLargeException()
            out.write(b)
        }
    }

    companion object {
        private const val TAG = "JobInfo"
        private const val MEMORY_BYTES = 12 * 1024 * 1024
        /** A failed lookup (printer away, connection dropped) is tried again after this long. */
        private const val RETRY_MS = 60_000L
        private const val MAX_CACHE_FILES = 120
        private const val MAX_CACHE_BYTES = 8L * 1024 * 1024
        /** Larger projects are not downloaded just for a picture. */
        const val MAX_PROJECT_BYTES = 64L * 1024 * 1024

        /** True when [s] shows a job (running or just ended) whose file can be looked up. */
        fun hasJob(s: PrinterState): Boolean =
            s.hasReport && (s.gcodeState.isActive || s.gcodeState == GcodeState.FINISH || s.gcodeState == GcodeState.FAILED) &&
                (s.taskName.isNotBlank() || s.gcodeFile.isNotBlank())
    }
}
