package com.fearmikey.handyprinter.data.history

import org.json.JSONArray
import org.json.JSONObject

/** How a recorded job ended. [UNKNOWN]: the app didn't see the end (it was closed or offline then). */
enum class JobResult { FINISHED, FAILED, STOPPED, UNKNOWN }

/** One finished job in the print history. */
data class HistoryEntry(
    /** `printerId|jobKey|startedAt`: the same job is never recorded twice. */
    val id: String,
    val printerId: String,
    val printerName: String,
    val name: String,
    val jobKey: String,
    /** Absolute path on the printer's storage, when known ("Print again" needs it). */
    val filePath: String?,
    val plate: Int?,
    val startedAt: Long,
    val endedAt: Long,
    /** False when the job was already running when the app first saw it: the duration is then a lower bound. */
    val startSeen: Boolean,
    val result: JobResult,
    val weightGrams: Double?,
) {
    val durationMs: Long get() = (endedAt - startedAt).coerceAtLeast(0)
}

/** The job a printer is running, persisted so a restart of the app doesn't record it twice. */
data class OpenJob(
    val printerId: String,
    val jobKey: String,
    val name: String,
    val gcodeFile: String,
    val filePath: String?,
    val plate: Int?,
    val startedAt: Long,
    val startSeen: Boolean,
    val weightGrams: Double?,
)

/** A print this app just started ([path] on storage, [plate] inside the .3mf), to name the job's file exactly. */
data class StartHint(val path: String, val plate: Int?, val at: Long)

/** JSON for the history (stored in shared preferences, which are excluded from backups). */
object HistoryCodec {
    fun entriesToJson(list: List<HistoryEntry>): String = JSONArray().apply { list.forEach { put(entryToJson(it)) } }.toString()

    fun entriesFromJson(raw: String?): List<HistoryEntry> {
        raw ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { runCatching { entryFromJson(it) }.getOrNull() } }
    }

    private fun entryToJson(e: HistoryEntry) = JSONObject()
        .put("id", e.id)
        .put("printerId", e.printerId)
        .put("printerName", e.printerName)
        .put("name", e.name)
        .put("jobKey", e.jobKey)
        .putOpt("filePath", e.filePath)
        .putOpt("plate", e.plate)
        .put("startedAt", e.startedAt)
        .put("endedAt", e.endedAt)
        .put("startSeen", e.startSeen)
        .put("result", e.result.name)
        .putOpt("weight", e.weightGrams)

    private fun entryFromJson(o: JSONObject) = HistoryEntry(
        id = o.getString("id"),
        printerId = o.getString("printerId"),
        printerName = o.optString("printerName"),
        name = o.optString("name"),
        jobKey = o.optString("jobKey"),
        filePath = o.optStringOrNull("filePath"),
        plate = if (o.has("plate")) o.optInt("plate") else null,
        startedAt = o.getLong("startedAt"),
        endedAt = o.getLong("endedAt"),
        startSeen = o.optBoolean("startSeen", true),
        result = JobResult.entries.firstOrNull { it.name == o.optString("result") } ?: JobResult.UNKNOWN,
        weightGrams = if (o.has("weight")) o.optDouble("weight").takeUnless { it.isNaN() } else null,
    )

    fun openToJson(j: OpenJob): String = JSONObject()
        .put("printerId", j.printerId)
        .put("jobKey", j.jobKey)
        .put("name", j.name)
        .put("gcodeFile", j.gcodeFile)
        .putOpt("filePath", j.filePath)
        .putOpt("plate", j.plate)
        .put("startedAt", j.startedAt)
        .put("startSeen", j.startSeen)
        .putOpt("weight", j.weightGrams)
        .toString()

    fun openFromJson(raw: String?): OpenJob? = raw?.let {
        runCatching {
            val o = JSONObject(it)
            OpenJob(
                printerId = o.getString("printerId"),
                jobKey = o.getString("jobKey"),
                name = o.optString("name"),
                gcodeFile = o.optString("gcodeFile"),
                filePath = o.optStringOrNull("filePath"),
                plate = if (o.has("plate")) o.optInt("plate") else null,
                startedAt = o.getLong("startedAt"),
                startSeen = o.optBoolean("startSeen", true),
                weightGrams = if (o.has("weight")) o.optDouble("weight").takeUnless { d -> d.isNaN() } else null,
            )
        }.getOrNull()
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null
}

/** Pure list operations on the history (newest first). */
object HistoryList {
    const val MAX_ENTRIES = 200

    /** Adds [e] at the top unless an entry with its id exists; keeps at most [max] entries. */
    fun add(list: List<HistoryEntry>, e: HistoryEntry, max: Int = MAX_ENTRIES): List<HistoryEntry> =
        if (list.any { it.id == e.id }) list else (listOf(e) + list).take(max)

    /**
     * Fills in what was learned about a job's file after it ended (the storage lookup can finish
     * after a short job): only the newest entry of that printer + job, and only missing values.
     */
    fun enrich(list: List<HistoryEntry>, printerId: String, jobKey: String, path: String?, plate: Int?, weight: Double?): List<HistoryEntry> {
        val i = list.indexOfFirst { it.printerId == printerId && it.jobKey == jobKey }
        if (i < 0) return list
        val e = list[i]
        val updated = e.copy(
            filePath = e.filePath ?: path,
            plate = e.plate ?: plate,
            weightGrams = e.weightGrams ?: weight,
        )
        return if (updated == e) list else list.toMutableList().also { it[i] = updated }
    }
}
