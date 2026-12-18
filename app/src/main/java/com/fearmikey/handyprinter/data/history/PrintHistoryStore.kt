package com.fearmikey.handyprinter.data.history

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * The print history ([HistoryList.MAX_ENTRIES] newest jobs) and each printer's running job, in
 * app-private shared preferences `print_history` (shared preferences are excluded from backups and
 * device transfer, see `data_extraction_rules.xml`).
 */
class PrintHistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("print_history", Context.MODE_PRIVATE)

    private val _entries = MutableStateFlow(HistoryCodec.entriesFromJson(prefs.getString(KEY_ENTRIES, null)))
    /** Newest first. */
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    private val open = ConcurrentHashMap<String, OpenJob>().apply {
        prefs.all.keys.filter { it.startsWith(OPEN_PREFIX) }.forEach { k ->
            HistoryCodec.openFromJson(prefs.getString(k, null))?.let { put(k.removePrefix(OPEN_PREFIX), it) }
        }
    }
    // In memory only: a hint is used within minutes of starting a print.
    private val hints = ConcurrentHashMap<String, StartHint>()

    @Synchronized
    fun add(e: HistoryEntry) = save(HistoryList.add(_entries.value, e))

    @Synchronized
    fun delete(id: String) = save(_entries.value.filterNot { it.id == id })

    @Synchronized
    fun clear() = save(emptyList())

    fun openJob(printerId: String): OpenJob? = open[printerId]

    @Synchronized
    fun setOpen(printerId: String, job: OpenJob?) {
        if (open[printerId] == job) return
        if (job == null) open.remove(printerId) else open[printerId] = job
        prefs.edit {
            if (job == null) remove(OPEN_PREFIX + printerId) else putString(OPEN_PREFIX + printerId, HistoryCodec.openToJson(job))
        }
    }

    /** Called when this app starts a print, so the job is linked to the exact file and plate. */
    fun noteStarted(printerId: String, path: String, plate: Int?, now: Long = System.currentTimeMillis()) {
        hints[printerId] = StartHint(path, plate, now)
    }

    fun hint(printerId: String): StartHint? = hints[printerId]

    /** Adds what the storage lookup found to the running job and to a just-recorded entry of it. */
    @Synchronized
    fun enrich(printerId: String, jobKey: String, path: String?, plate: Int?, weight: Double?) {
        open[printerId]?.takeIf { it.jobKey == jobKey }?.let { j ->
            setOpen(printerId, j.copy(filePath = j.filePath ?: path, plate = j.plate ?: plate, weightGrams = j.weightGrams ?: weight))
        }
        val updated = HistoryList.enrich(_entries.value, printerId, jobKey, path, plate, weight)
        if (updated !== _entries.value) save(updated)
    }

    private fun save(list: List<HistoryEntry>) {
        _entries.value = list
        prefs.edit { putString(KEY_ENTRIES, HistoryCodec.entriesToJson(list)) }
    }

    private companion object {
        const val KEY_ENTRIES = "entries_json"
        const val OPEN_PREFIX = "open_"
    }
}
