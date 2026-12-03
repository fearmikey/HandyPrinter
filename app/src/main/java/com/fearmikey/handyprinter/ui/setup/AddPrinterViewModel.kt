package com.fearmikey.handyprinter.ui.setup

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.CameraMode
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.net.DiscoveredPrinter
import com.fearmikey.handyprinter.net.SsdpDiscovery
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterCommands
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.printer.PrinterProbe
import com.fearmikey.handyprinter.printer.ProbeResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID

data class PrinterForm(
    val name: String = "",
    val host: String = "",
    val accessCode: String = "",
    val serial: String = "",
    val modelCode: String = "",
    val cameraMode: CameraMode = CameraMode.AUTO,
)

/** Outcome of the walkthrough's "does the printer accept commands?" check. */
enum class ControlCheck { IDLE, RUNNING, OK, REFUSED, UNCONFIRMED, BUSY, NOT_CONNECTED }

class AddPrinterViewModel(app: Application) : AndroidViewModel(app) {
    private val store = app.appContainer.store
    private val connections = app.appContainer.connections
    private var editingId: String? = null
    private var pinnedFingerprint: String? = null

    private val _form = MutableStateFlow(PrinterForm())
    val form: StateFlow<PrinterForm> = _form.asStateFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discovered: StateFlow<List<DiscoveredPrinter>> = _discovered.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    /** Id of the printer once saved (the walkthrough continues with the control check). */
    private val _savedId = MutableStateFlow<String?>(null)
    val savedId: StateFlow<String?> = _savedId.asStateFlow()

    private val _controlCheck = MutableStateFlow(ControlCheck.IDLE)
    val controlCheck: StateFlow<ControlCheck> = _controlCheck.asStateFlow()
    private var checkJob: Job? = null

    private var scanJob: Job? = null

    fun load(editId: String?) {
        if (checkJob?.isActive != true) _controlCheck.value = ControlCheck.IDLE
        if (editId == editingId && editId != null) return
        editingId = editId
        val existing = editId?.let { store.get(it) }
        if (existing != null) {
            pinnedFingerprint = existing.certFingerprint
            _form.value = PrinterForm(
                existing.name, existing.host, existing.accessCode, existing.serial, existing.modelCode, existing.cameraMode,
            )
        }
    }

    val isEditing get() = editingId != null

    /**
     * This ViewModel is activity-scoped (the add/edit routes have no ViewModelStore of their own),
     * so a new walkthrough must start from a clean slate.
     */
    fun startNew() {
        checkJob?.cancel()
        editingId = null
        pinnedFingerprint = null
        _form.value = PrinterForm()
        _error.value = null
        _saved.value = false
        _savedId.value = null
        _controlCheck.value = ControlCheck.IDLE
    }

    /** [saved] is a one-shot signal; the screen consumes it so reopening doesn't close at once. */
    fun consumeSaved() {
        _saved.value = false
    }

    fun update(transform: (PrinterForm) -> PrinterForm) {
        _form.value = transform(_form.value)
        _error.value = null
    }

    fun startScan() {
        if (scanJob?.isActive == true) return
        _scanning.value = true
        scanJob = viewModelScope.launch {
            SsdpDiscovery.discover(getApplication())
                .catch { _error.value = str(R.string.setup_error_discovery, it.message.toString()) }
                .collect { p ->
                    _discovered.value = (_discovered.value.filterNot { it.serial == p.serial } + p).sortedBy { it.name }
                }
            _scanning.value = false
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        _scanning.value = false
    }

    fun pick(p: DiscoveredPrinter) = update {
        it.copy(
            name = it.name.ifBlank { p.name },
            host = p.host,
            serial = p.serial,
            modelCode = p.modelCode,
        )
    }

    fun save() {
        val f = _form.value
        if (f.host.isBlank()) { _error.value = str(R.string.setup_error_no_host); return }
        if (f.accessCode.isBlank()) { _error.value = str(R.string.setup_error_no_code); return }
        _testing.value = true
        viewModelScope.launch {
            val result = PrinterProbe.probe(f.host, f.accessCode)
            _testing.value = false
            when (result) {
                is ProbeResult.Error -> _error.value = result.error.describe(getApplication())
                is ProbeResult.Ok -> {
                    val serial = f.serial.trim().ifBlank { result.serial.orEmpty() }
                    // A changed host may legitimately present the same printer; keep the pin only if it matches.
                    val pin = if (pinnedFingerprint == null || pinnedFingerprint == result.fingerprint) result.fingerprint
                    else pinnedFingerprint
                    if (pinnedFingerprint != null && result.fingerprint != pinnedFingerprint) {
                        _error.value = str(R.string.setup_warning_cert_changed)
                    }
                    val cfg = PrinterConfig(
                        id = editingId ?: UUID.randomUUID().toString(),
                        name = f.name.trim().ifBlank { serial.ifBlank { f.host } },
                        host = f.host.trim(),
                        serial = serial,
                        accessCode = f.accessCode.trim(),
                        modelCode = f.modelCode,
                        cameraMode = f.cameraMode,
                        certFingerprint = pin,
                    )
                    store.upsert(cfg)
                    if (editingId == null) store.select(cfg.id)
                    _savedId.value = cfg.id
                    _saved.value = true
                }
            }
        }
    }

    /**
     * Sends a harmless G-code (M400: wait for moves to finish) and waits for the printer's
     * acknowledgement. Firmware with authorization control refuses it unless Developer mode is on.
     */
    fun checkControl() {
        // The walkthrough checks the printer it just saved; the edit screen the one being edited.
        val id = _savedId.value ?: editingId ?: return
        if (checkJob?.isActive == true) return
        _controlCheck.value = ControlCheck.RUNNING
        checkJob = viewModelScope.launch {
            val conn = connections.acquire(id)
            if (conn == null) {
                _controlCheck.value = ControlCheck.NOT_CONNECTED
                return@launch
            }
            try {
                _controlCheck.value = runControlCheck(conn)
            } finally {
                connections.release(id)
            }
        }
    }

    private suspend fun runControlCheck(conn: PrinterConnection): ControlCheck {
        val status = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            conn.status.first { it is ConnectionStatus.Connected || it is ConnectionStatus.AuthFailed || it is ConnectionStatus.CertificateChanged }
        }
        if (status !is ConnectionStatus.Connected) return ControlCheck.NOT_CONNECTED
        withTimeoutOrNull(REPORT_TIMEOUT_MS) { conn.state.first { it.hasReport } }
        if (conn.state.value.gcodeState.isActive) return ControlCheck.BUSY

        val payload = PrinterCommands.gcode("M400")
        val seq = JSONObject(payload).getJSONObject("print").getString("sequence_id")
        val alertBefore = conn.state.value.hms.any { it.isCommandRejected }
        val accepted: Boolean? = coroutineScope {
            // Subscribe before sending so a fast reply can't be missed.
            val ack = async(start = CoroutineStart.UNDISPATCHED) { conn.acks.first { it.sequenceId == seq } }
            val alert = async { conn.state.first { !alertBefore && it.hms.any { h -> h.isCommandRejected } } }
            try {
                if (!conn.send(payload)) return@coroutineScope null
                withTimeoutOrNull(ACK_TIMEOUT_MS) {
                    select {
                        ack.onAwait { it.ok }
                        alert.onAwait { false }
                    }
                } ?: return@coroutineScope (if (conn.state.value.hms.any { it.isCommandRejected }) false else null)
            } finally {
                ack.cancel()
                alert.cancel()
            }
        }
        return when (accepted) {
            true -> ControlCheck.OK
            false -> ControlCheck.REFUSED
            null -> if (conn.status.value is ConnectionStatus.Connected) ControlCheck.UNCONFIRMED else ControlCheck.NOT_CONNECTED
        }
    }

    fun delete() {
        editingId?.let { store.remove(it) }
        _saved.value = true
    }

    private fun str(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    override fun onCleared() {
        scanJob?.cancel()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val REPORT_TIMEOUT_MS = 6_000L
        const val ACK_TIMEOUT_MS = 8_000L
    }
}
