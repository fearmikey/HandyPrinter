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
import com.fearmikey.handyprinter.printer.PrinterProbe
import com.fearmikey.handyprinter.printer.ProbeResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class PrinterForm(
    val name: String = "",
    val host: String = "",
    val accessCode: String = "",
    val serial: String = "",
    val modelCode: String = "",
    val cameraMode: CameraMode = CameraMode.AUTO,
)

/** Outcome of comparing the certificate a probe saw with the pinned one. */
internal sealed interface PinCheck {
    /** Nothing pinned yet, or the same certificate: pin [pin]. */
    data class Ok(val pin: String?) : PinCheck

    /** The printer presented another certificate: keep [pinned] unless the user trusts the new one later. */
    data class Changed(val pinned: String, val seen: String?) : PinCheck
}

internal fun checkPin(pinned: String?, seen: String?): PinCheck =
    if (pinned == null || pinned == seen) PinCheck.Ok(seen) else PinCheck.Changed(pinned, seen)

/**
 * Renaming a printer or changing its camera/model needs no live probe: the host and access code
 * are unchanged and its certificate is already pinned. So a printer that is off can still be renamed.
 */
internal fun canSaveWithoutProbe(existing: PrinterConfig?, form: PrinterForm): Boolean =
    existing != null && existing.certFingerprint != null &&
        existing.host == form.host.trim() && existing.accessCode == form.accessCode.trim()

/**
 * Add / edit printer form. The ViewModel is Activity-scoped (the app has no navigation library),
 * so each opening of the screen starts a new [open] session that resets every field; "done" is a
 * one-shot event, so a finished session can't close the next one.
 */
class AddPrinterViewModel(app: Application) : AndroidViewModel(app) {
    private val store = app.appContainer.store
    private var session: String? = null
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

    /** Set when the probe saw a different certificate: the save waits for the user's decision. */
    private val _certPrompt = MutableStateFlow<PrinterConfig?>(null)
    val certPrompt: StateFlow<PrinterConfig?> = _certPrompt.asStateFlow()

    private val _done = Channel<Unit>(Channel.CONFLATED)
    /** Fires once when the printer was saved or removed and the screen should close. */
    val done: Flow<Unit> = _done.receiveAsFlow()

    private var scanJob: Job? = null
    private var saveJob: Job? = null

    /**
     * Starts a screen session. [sessionId] survives rotation (rememberSaveable) but is new each
     * time the screen opens: same id = keep the half-typed form, new id = fresh state.
     */
    fun open(sessionId: String, editId: String?) {
        if (sessionId == session) return
        session = sessionId
        saveJob?.cancel()
        while (_done.tryReceive().isSuccess) { /* drop a leftover event from the last session */ }
        editingId = editId
        _testing.value = false
        _error.value = null
        _certPrompt.value = null
        val existing = editId?.let { store.get(it) }
        pinnedFingerprint = existing?.certFingerprint
        _form.value = if (existing != null) {
            PrinterForm(existing.name, existing.host, existing.accessCode, existing.serial, existing.modelCode, existing.cameraMode)
        } else {
            PrinterForm()
        }
    }

    val isEditing get() = editingId != null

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
        if (!isPlausibleHost(f.host.trim())) { _error.value = str(R.string.setup_ip_invalid); return }
        if (f.accessCode.isBlank()) { _error.value = str(R.string.setup_error_no_code); return }
        val existing = editingId?.let { store.get(it) }
        if (canSaveWithoutProbe(existing, f)) {
            commit(config(f, f.serial.trim().ifBlank { existing!!.serial }, existing!!.certFingerprint))
            return
        }
        _testing.value = true
        saveJob = viewModelScope.launch {
            val result = PrinterProbe.probe(f.host, f.accessCode)
            _testing.value = false
            when (result) {
                is ProbeResult.Error -> _error.value = result.error.describe(getApplication())
                is ProbeResult.Ok -> {
                    val serial = f.serial.trim().ifBlank { result.serial.orEmpty() }
                    when (val pin = checkPin(pinnedFingerprint, result.fingerprint)) {
                        is PinCheck.Ok -> commit(config(f, serial, pin.pin))
                        // Don't save behind the user's back: show the warning and let them decide.
                        is PinCheck.Changed -> _certPrompt.value = config(f, serial, pin.pinned)
                    }
                }
            }
        }
    }

    /** The user saw the certificate warning and saves anyway (the old pin stays; the Printer tab offers to trust the new one). */
    fun confirmCertChange() {
        val cfg = _certPrompt.value ?: return
        _certPrompt.value = null
        commit(cfg)
    }

    fun dismissCertChange() {
        _certPrompt.value = null
    }

    private fun config(f: PrinterForm, serial: String, pin: String?) = PrinterConfig(
        id = editingId ?: UUID.randomUUID().toString(),
        name = f.name.trim().ifBlank { serial.ifBlank { f.host } },
        host = f.host.trim(),
        serial = serial,
        accessCode = f.accessCode.trim(),
        modelCode = f.modelCode,
        cameraMode = f.cameraMode,
        certFingerprint = pin,
    )

    private fun commit(cfg: PrinterConfig) {
        store.upsert(cfg)
        if (editingId == null) store.select(cfg.id)
        _done.trySend(Unit)
    }

    fun delete() {
        editingId?.let { store.remove(it) }
        _done.trySend(Unit)
    }

    private fun str(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    override fun onCleared() {
        scanJob?.cancel()
        saveJob?.cancel()
    }
}
