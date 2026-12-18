package com.fearmikey.handyprinter.data.history

import com.fearmikey.handyprinter.data.PrinterStore
import com.fearmikey.handyprinter.printer.ConnectionManager
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.printer.PrinterState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Records the print history for every printer while its connection runs (Printer tab, Files tab
 * or the background monitor hold it): only live states count ([ConnectionStatus.Connected]), so
 * a reconnect's last known state never looks like a job ending. The job logic is [HistoryTracker].
 */
class HistoryRecorder(
    private val connections: ConnectionManager,
    private val printers: PrinterStore,
    private val history: PrintHistoryStore,
    private val jobInfo: JobInfoRepository,
    private val scope: CoroutineScope,
) {
    private val watchers = mutableMapOf<String, Pair<PrinterConnection, Job>>()

    fun start() {
        scope.launch {
            connections.all.collect { all ->
                synchronized(watchers) {
                    (watchers.keys - all.keys).forEach { id -> watchers.remove(id)?.second?.cancel() }
                    all.forEach { (id, conn) ->
                        if (watchers[id]?.first !== conn) {
                            watchers[id]?.second?.cancel()
                            watchers[id] = conn to scope.launch { watch(id, conn) }
                        }
                    }
                }
            }
        }
        // A file found after the job started (storage lookup) fills in the open job / new entry.
        scope.launch {
            jobInfo.current.collect { map ->
                map.forEach { (id, info) -> history.enrich(id, info.jobKey, info.path, info.plate, info.weightGrams) }
            }
        }
    }

    private suspend fun watch(id: String, conn: PrinterConnection) {
        var prev: PrinterState? = null
        combine(conn.state, conn.status) { s, st -> s to st }.collect { (s, st) ->
            if (st != ConnectionStatus.Connected || s === prev) return@collect
            val open = history.openJob(id)
            val step = HistoryTracker.step(
                open, prev, s, id, printers.get(id)?.name.orEmpty(),
                System.currentTimeMillis(), conn.lastStopRequestAt, history.hint(id),
            )
            prev = s
            step.ended?.let { history.add(it) }
            history.setOpen(id, step.open)
            val started = step.open
            if (started != null && started.jobKey != open?.jobKey && (started.filePath == null || started.plate == null)) {
                // Folder listings only (no download): enough for "Print again".
                jobInfo.request(id, s, withThumbnail = false)
            }
        }
    }
}
