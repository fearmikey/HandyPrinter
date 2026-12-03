package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.data.PrinterStore
import com.fearmikey.handyprinter.net.FtpsClient
import com.fearmikey.handyprinter.net.MqttAuthException
import com.fearmikey.handyprinter.net.MqttClient
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.net.PrinterTls
import com.fearmikey.handyprinter.net.findCertificateMismatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data object Connecting : ConnectionStatus
    data object Connected : ConnectionStatus
    data class Failed(val error: ConnectionError, val retrying: Boolean) : ConnectionStatus
    data class AuthFailed(val error: ConnectionError) : ConnectionStatus
    data class CertificateChanged(val newFingerprint: String) : ConnectionStatus
}

/**
 * The MQTT session with one printer (TLS port 8883, user `bblp`, password = access code).
 * Started/stopped by [ConnectionManager] through reference counting; reconnects with backoff
 * except on authentication or certificate errors, which need the user.
 */
class PrinterConnection(
    initial: PrinterConfig,
    private val store: PrinterStore,
    private val scope: CoroutineScope,
) {
    @Volatile var config: PrinterConfig = initial
        private set

    private val _state = MutableStateFlow(PrinterState())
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

    private var job: Job? = null
    @Volatile private var client: MqttClient? = null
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

    fun start() {
        if (isRunning) return
        job = scope.launch(Dispatchers.IO) { runLoop() }
    }

    fun stop() {
        job?.cancel()
        job = null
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
        simulator?.let { sim ->
            if (!simConnected) return@withContext false
            sim.request(payload)
            return@withContext true
        }
        val c = client ?: return@withContext false
        runCatching { c.publish("device/${config.serial}/request", payload.toByteArray()) }.isSuccess
    }

    fun refresh() {
        scope.launch { send(PrinterCommands.pushAll()) }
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

    private fun publish(new: PrinterState) {
        val old = _state.value
        _state.value = new
        // Only a newly raised alert counts; one already present when the report starts is old news.
        if (old.hasReport && new.hms.any { it.isCommandRejected } && old.hms.none { it.isCommandRejected }) {
            reportRejection(CommandRejection(command = null, reason = null, needsDeveloperMode = true))
        }
    }

    /** Same session flow as [runLoop] (connect, get_version + pushall, read reports), no network. */
    private suspend fun runSimulated(sim: SimulatedPrinter) {
        _status.value = ConnectionStatus.Connecting
        delay(600)
        parser.reset()
        simConnected = true
        _status.value = ConnectionStatus.Connected
        try {
            sim.request(PrinterCommands.getVersion())
            sim.request(PrinterCommands.pushAll())
            sim.run { payload -> parser.onMessage(payload)?.let(::publish) }
        } finally {
            simConnected = false
        }
    }

    private suspend fun runLoop() {
        simulator?.let { runSimulated(it); return }
        var backoffMs = 2_000L
        while (currentCoroutineContext().isActive) {
            _status.value = ConnectionStatus.Connecting
            val cfg = config
            val tls = PrinterTls(cfg.certFingerprint)
            var c: MqttClient? = null
            try {
                val socket = tls.connect(cfg.host, PORT, timeoutMs = 10_000)
                socket.soTimeout = 60_000
                c = MqttClient(socket)
                c.connect("handyprinter-${Random.nextInt(0, Int.MAX_VALUE)}", "bblp", cfg.accessCode, KEEPALIVE_S)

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

                client = c
                c.subscribe("device/$serial/report")
                _status.value = ConnectionStatus.Connected
                backoffMs = 2_000L
                parser.reset()
                c.publish("device/$serial/request", PrinterCommands.getVersion().toByteArray())
                c.publish("device/$serial/request", PrinterCommands.pushAll().toByteArray())

                val pinger = scope.launch(Dispatchers.IO) {
                    while (isActive) {
                        delay(KEEPALIVE_S * 500L)
                        runCatching { c.ping() }
                    }
                }
                try {
                    c.readLoop { _, payload ->
                        parser.onMessage(payload.toString(Charsets.UTF_8))?.let(::publish)
                    }
                } finally {
                    pinger.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) break
                val mismatch = e.findCertificateMismatch()
                when {
                    mismatch != null -> {
                        _status.value = ConnectionStatus.CertificateChanged(mismatch.seenFingerprint)
                        return
                    }
                    e is MqttAuthException -> {
                        _status.value = ConnectionStatus.AuthFailed(ConnectionError.from(e, cfg.host, PORT))
                        return
                    }
                    else -> {
                        _status.value = ConnectionStatus.Failed(ConnectionError.from(e, cfg.host, PORT), retrying = true)
                    }
                }
            } finally {
                client = null
                c?.close()
            }
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
        }
    }

    companion object {
        const val PORT = 8883
        const val KEEPALIVE_S = 30
        private const val REJECTION_DEBOUNCE_NS = 3_000_000_000L
    }
}
