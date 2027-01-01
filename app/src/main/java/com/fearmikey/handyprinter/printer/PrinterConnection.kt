package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.data.PrinterStore
import com.fearmikey.handyprinter.net.FtpsClient
import com.fearmikey.handyprinter.net.MqttAuthException
import com.fearmikey.handyprinter.net.MqttClient
import com.fearmikey.handyprinter.net.MqttSubscribeException
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.net.PrinterTls
import com.fearmikey.handyprinter.net.findCertificateMismatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data object Connecting : ConnectionStatus
    data object Connected : ConnectionStatus
    /** [retrying] false: the user has to act (e.g. wrong serial); no automatic reconnects. */
    data class Failed(val error: ConnectionError, val retrying: Boolean) : ConnectionStatus
    data class AuthFailed(val error: ConnectionError) : ConnectionStatus
    data class CertificateChanged(val newFingerprint: String) : ConnectionStatus

    /**
     * True when the [PrinterState] shown for this printer is not live: everything except
     * [Connected]. The last known state is kept through disconnects, so screens should grey it out
     * (and hide countdowns / disable print controls) while this is true.
     */
    val isStale: Boolean get() = this != Connected

    /**
     * True when "refresh" has to open a new session: there is none to ask for a report, or it is
     * waiting to retry. Not while [Connecting], so tapping again doesn't restart an attempt.
     */
    val refreshReconnects: Boolean get() = this != Connected && this != Connecting
}

/**
 * The MQTT session with one printer (TLS port 8883, user `bblp`, password = access code).
 * Started/stopped by [ConnectionManager] through reference counting; reconnects with backoff
 * except on authentication, certificate or subscription errors, which need the user.
 */
class PrinterConnection(
    initial: PrinterConfig,
    private val store: PrinterStore,
    private val scope: CoroutineScope,
) {
    @Volatile var config: PrinterConfig = initial
        private set

    private val _state = MutableStateFlow(PrinterState())
    /** Last known printer state. Kept across disconnects; check [status]`.isStale`. */
    val state: StateFlow<PrinterState> = _state.asStateFlow()

    private val _status = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
    val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _acks = MutableSharedFlow<CommandAck>(extraBufferCapacity = 16)

    /** Every command acknowledgement the printer sends (match a request by sequence id). */
    val acks: SharedFlow<CommandAck> = _acks.asSharedFlow()

    private val _rejections = MutableSharedFlow<CommandRejection>(extraBufferCapacity = 4)

    /** Requests the printer refused (failed acknowledgement or the authorization HMS alert). */
    val rejections: SharedFlow<CommandRejection> = _rejections.asSharedFlow()
    @Volatile private var lastRejectionNanos = 0L

    private val _lastReportAt = MutableStateFlow(0L)
    /** Wall-clock time (ms) the last status report was applied; 0 = none yet. */
    val lastReportAt: StateFlow<Long> = _lastReportAt.asStateFlow()

    /** Wall-clock time (ms) the app last sent a stop / pause request to this printer; 0 = never. */
    @Volatile var lastStopRequestAt: Long = 0L
        private set
    @Volatile var lastPauseRequestAt: Long = 0L
        private set

    private var job: Job? = null
    @Volatile private var client: MqttClient? = null
    /** Socket of the session being set up (before [client] is set), so [stop] can abort it. */
    @Volatile private var pendingSocket: Socket? = null
    /** Bumped by every [stop]; a session only touches shared state while its generation is current. */
    private val generation = AtomicInteger()
    private val parser = ReportParser(::onAck)

    val isRunning get() = job?.isActive == true

    /** Debug builds only: the simulated printer behind this connection, else null. */
    val simulator: SimulatedPrinter? by lazy { Simulators.forConfig(initial) }
    @Volatile private var simConnected = false

    /** A TLS context pinned to this printer's certificate, for FTPS and camera connections. */
    fun newTls() = PrinterTls(config.certFingerprint)

    /**
     * Opens the printer's storage (connected FTPS, or the simulator's in-memory storage).
     * Blocking: call on Dispatchers.IO and close it when done.
     */
    fun openStorage(): PrinterStorage {
        simulator?.let { return it.storage() }
        val cfg = config
        val ftp = FtpsClient(cfg.host, cfg.accessCode, newTls())
        try {
            ftp.connect()
        } catch (e: Exception) {
            runCatching { ftp.close() }
            throw e
        }
        return ftp
    }

    @Synchronized
    fun start() {
        if (isRunning) return
        val gen = generation.get()
        job = scope.launch(Dispatchers.IO) { runLoop(gen) }
    }

    @Synchronized
    fun stop() {
        generation.incrementAndGet()
        job?.cancel()
        job = null
        // Blocking reads don't see cancellation: closing the sockets ends them.
        pendingSocket?.let { runCatching { it.close() } }
        pendingSocket = null
        client?.close()
        client = null
        _status.value = ConnectionStatus.Disconnected
    }

    fun restart() {
        stop()
        start()
    }

    /** Called when the stored config changes; reconnects if connection-relevant fields changed. */
    fun onConfigChanged(new: PrinterConfig) {
        val old = config
        config = new
        if (old.host != new.host || (old.serial.isNotBlank() && old.serial != new.serial)) {
            // Possibly another printer: don't show the old one's state.
            synchronized(parser) { parser.reset() }
            _state.value = PrinterState()
            _lastReportAt.value = 0L
        }
        if (isRunning && (old.host != new.host || old.accessCode != new.accessCode ||
                old.serial != new.serial || old.certFingerprint != new.certFingerprint)
        ) restart()
    }

    fun trustNewCertificate(fingerprint: String) {
        store.update(config.id) { it.copy(certFingerprint = fingerprint) }
        // onConfigChanged restarts the session once the store propagates; make sure it runs.
        config = config.copy(certFingerprint = fingerprint)
        restart()
    }

    /** Publishes a request payload; false when not connected. */
    suspend fun send(payload: String): Boolean = withContext(Dispatchers.IO) {
        noteUserCommand(payload)
        simulator?.let { sim ->
            if (!simConnected) return@withContext false
            sim.request(payload)
            return@withContext true
        }
        val c = client ?: return@withContext false
        runCatching { c.publish("device/${config.serial}/request", payload.toByteArray()) }.isSuccess
    }

    private fun noteUserCommand(payload: String) {
        val cmd = runCatching { JSONObject(payload).optJSONObject("print")?.optString("command") }.getOrNull()
        when (cmd) {
            "stop" -> lastStopRequestAt = System.currentTimeMillis()
            "pause" -> lastPauseRequestAt = System.currentTimeMillis()
        }
    }

    /**
     * Asks for a full report, or reconnects when there is no session. After a certificate change that
     * tries the pinned certificate again; it never trusts the new one ([trustNewCertificate] does).
     */
    fun refresh() {
        if (status.value.refreshReconnects) {
            restart()
            return
        }
        scope.launch { send(PrinterCommands.pushAll()) }
    }

    private fun setStatus(gen: Int, s: ConnectionStatus) {
        if (gen == generation.get()) _status.value = s
    }

    private fun onReport(gen: Int, payload: ByteArray): Boolean {
        if (gen != generation.get()) return false
        val s = synchronized(parser) { parser.onMessage(payload.toString(Charsets.UTF_8)) } ?: return false
        if (gen != generation.get()) return false
        publish(s)
        _lastReportAt.value = System.currentTimeMillis()
        return true
    }

    private fun onAck(ack: CommandAck) {
        _acks.tryEmit(ack)
        if (!ack.ok) reportRejection(CommandRejection(ack.command, ack.reason, ack.needsDeveloperMode))
    }

    /** One action can send several commands (preheat = nozzle + bed): report them once. */
    private fun reportRejection(r: CommandRejection) {
        val now = System.nanoTime()
        if (lastRejectionNanos != 0L && now - lastRejectionNanos < REJECTION_DEBOUNCE_NS) return
        lastRejectionNanos = now
        _rejections.tryEmit(r)
    }

    /** Applies a report; a newly raised authorization alert also counts as a refused command. */
    private fun publish(new: PrinterState) {
        val old = _state.value
        _state.value = new
        // Only a newly raised alert counts; one already present when the report starts is old news.
        if (old.hasReport && new.hms.any { it.isCommandRejected } && old.hms.none { it.isCommandRejected }) {
            reportRejection(CommandRejection(command = null, reason = null, needsDeveloperMode = true))
        }
    }

    /** Same session flow as [runLoop] (connect, get_version + pushall, read reports), no network. */
    private suspend fun runSimulated(sim: SimulatedPrinter, gen: Int) {
        setStatus(gen, ConnectionStatus.Connecting)
        delay(600)
        synchronized(parser) { parser.beginResync() }
        simConnected = true
        setStatus(gen, ConnectionStatus.Connected)
        try {
            sim.request(PrinterCommands.getVersion())
            sim.request(PrinterCommands.pushAll())
            sim.run { payload -> onReport(gen, payload.toByteArray()) }
        } finally {
            simConnected = false
        }
    }

    private suspend fun runLoop(gen: Int) {
        simulator?.let { runSimulated(it, gen); return }
        var backoffMs = MIN_BACKOFF_MS
        while (currentCoroutineContext().isActive && gen == generation.get()) {
            setStatus(gen, ConnectionStatus.Connecting)
            val cfg = config
            val tls = PrinterTls(cfg.certFingerprint)
            var c: MqttClient? = null
            var sock: Socket? = null
            val gotReport = AtomicBoolean(false)
            val watchdogFired = AtomicBoolean(false)
            try {
                val socket = tls.connect(cfg.host, PORT, timeoutMs = 10_000)
                sock = socket
                pendingSocket = socket
                // stop() may have run before pendingSocket was set.
                currentCoroutineContext().ensureActive()
                if (gen != generation.get()) throw CancellationException("stopped")
                socket.soTimeout = 15_000
                c = MqttClient(socket)
                c.connect("handyprinter-${Random.nextInt(0, Int.MAX_VALUE)}", "bblp", cfg.accessCode, KEEPALIVE_S)
                currentCoroutineContext().ensureActive()

                // Logged in with the access code: pin the certificate (trust on first use) and
                // learn the serial from the certificate CN if the user did not enter it.
                val seenFp = tls.trustManager.lastSeenFingerprint
                val cn = tls.trustManager.lastSeenCommonName
                var serial = cfg.serial
                if (serial.isBlank() && !cn.isNullOrBlank()) serial = cn
                if (cfg.certFingerprint == null || serial != cfg.serial) {
                    val updated = cfg.copy(certFingerprint = cfg.certFingerprint ?: seenFp, serial = serial)
                    config = updated
                    store.upsert(updated)
                }

                val reportTopic = "device/$serial/report"
                val onMessage: (String, ByteArray) -> Unit = { topic, payload ->
                    // A real broker only forwards subscribed topics; don't trust that.
                    if (topic == reportTopic && onReport(gen, payload) && !gotReport.getAndSet(true)) {
                        // "Connected" means live data: only once the printer actually reports.
                        setStatus(gen, ConnectionStatus.Connected)
                    }
                }
                c.subscribe(reportTopic, onMessage)
                socket.soTimeout = 60_000
                synchronized(this) {
                    if (gen != generation.get()) throw CancellationException("stopped")
                    client = c
                    pendingSocket = null
                }
                synchronized(parser) { parser.beginResync() }
                if (gotReport.get()) setStatus(gen, ConnectionStatus.Connected)
                c.publish("device/$serial/request", PrinterCommands.getVersion().toByteArray())
                c.publish("device/$serial/request", PrinterCommands.pushAll().toByteArray())

                val watchdog = ReportWatchdog()
                watchdog.reset(System.nanoTime() / 1_000_000)
                coroutineScope {
                    launch {
                        while (isActive) {
                            delay(KEEPALIVE_S * 500L)
                            runCatching { c.ping() }
                        }
                    }
                    launch {
                        var seenReportAt = _lastReportAt.value
                        while (isActive) {
                            delay(WATCHDOG_TICK_MS)
                            val now = System.nanoTime() / 1_000_000
                            if (_lastReportAt.value != seenReportAt && gotReport.get()) {
                                seenReportAt = _lastReportAt.value
                                watchdog.reset(now)
                            }
                            val watching = !gotReport.get() || _state.value.gcodeState.isActive
                            when (watchdog.check(now, watching)) {
                                ReportWatchdog.Action.PUSHALL ->
                                    runCatching { c.publish("device/$serial/request", PrinterCommands.pushAll().toByteArray()) }
                                ReportWatchdog.Action.RECONNECT -> {
                                    watchdogFired.set(true)
                                    c.close()
                                }
                                ReportWatchdog.Action.NONE -> Unit
                            }
                        }
                    }
                    try {
                        c.readLoop(onMessage)
                    } finally {
                        coroutineContext.cancelChildren()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive || gen != generation.get()) break
                val mismatch = e.findCertificateMismatch()
                when {
                    mismatch != null -> {
                        setStatus(gen, ConnectionStatus.CertificateChanged(mismatch.seenFingerprint))
                        return
                    }
                    e is MqttAuthException -> {
                        setStatus(gen, ConnectionStatus.AuthFailed(ConnectionError.from(e, cfg.host, PORT)))
                        return
                    }
                    e is MqttSubscribeException -> {
                        setStatus(gen, ConnectionStatus.Failed(ConnectionError.from(e, cfg.host, PORT), retrying = false))
                        return
                    }
                    watchdogFired.get() -> setStatus(gen, ConnectionStatus.Failed(ConnectionError.NoReports, retrying = true))
                    else -> setStatus(gen, ConnectionStatus.Failed(ConnectionError.from(e, cfg.host, PORT), retrying = true))
                }
            } finally {
                synchronized(this) {
                    if (client === c) client = null
                    if (pendingSocket === sock) pendingSocket = null
                }
                c?.close() ?: sock?.let { runCatching { it.close() } }
            }
            // Only a session that delivered reports counts as healthy: a printer that accepts and
            // then drops every session is not hit every 2 s.
            if (gotReport.get()) backoffMs = MIN_BACKOFF_MS
            delay(backoffMs + Random.nextLong(0, backoffMs / 5 + 1))
            if (!gotReport.get()) backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    companion object {
        const val PORT = 8883
        const val KEEPALIVE_S = 30
        private const val MIN_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val WATCHDOG_TICK_MS = 5_000L
        private const val REJECTION_DEBOUNCE_NS = 3_000_000_000L
    }
}
