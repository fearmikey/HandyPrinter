package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.data.PrinterStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Owns one [PrinterConnection] per configured printer. Screens and the monitor service
 * [acquire]/[release] connections; a connection with no users disconnects after a short grace
 * period so configuration changes and tab switches don't drop the session.
 */
class ConnectionManager(
    private val store: PrinterStore,
    private val scope: CoroutineScope,
) {
    private val connections = mutableMapOf<String, PrinterConnection>()
    private val users = mutableMapOf<String, Int>()
    private val stopJobs = mutableMapOf<String, Job>()

    private val _all = MutableStateFlow<Map<String, PrinterConnection>>(emptyMap())
    /** Every printer's connection object (connected or not), keyed by printer id. */
    val all: StateFlow<Map<String, PrinterConnection>> = _all.asStateFlow()

    init {
        scope.launch {
            store.printers.collect { list ->
                synchronized(this@ConnectionManager) {
                    val ids = list.map { it.id }.toSet()
                    (connections.keys - ids).forEach { id ->
                        connections.remove(id)?.stop()
                        users.remove(id)
                        stopJobs.remove(id)?.cancel()
                    }
                    list.forEach { cfg ->
                        val existing = connections[cfg.id]
                        if (existing == null) connections[cfg.id] = PrinterConnection(cfg, store, scope)
                        else if (existing.config != cfg) existing.onConfigChanged(cfg)
                    }
                    _all.value = connections.toMap()
                }
            }
        }
    }

    fun get(id: String): PrinterConnection? = synchronized(this) {
        connections[id] ?: store.get(id)?.let { cfg ->
            PrinterConnection(cfg, store, scope).also {
                connections[id] = it
                _all.value = connections.toMap()
            }
        }
    }

    fun acquire(id: String): PrinterConnection? = synchronized(this) {
        val c = get(id) ?: return null
        stopJobs.remove(id)?.cancel()
        users[id] = (users[id] ?: 0) + 1
        c.start()
        c
    }

    fun release(id: String) = synchronized(this) {
        val n = (users[id] ?: 0) - 1
        if (n > 0) {
            users[id] = n
            return@synchronized
        }
        users.remove(id)
        stopJobs[id] = scope.launch {
            delay(STOP_GRACE_MS)
            synchronized(this@ConnectionManager) {
                if ((users[id] ?: 0) == 0) connections[id]?.stop()
                stopJobs.remove(id)
            }
        }
    }

    private companion object {
        const val STOP_GRACE_MS = 8_000L
    }
}
