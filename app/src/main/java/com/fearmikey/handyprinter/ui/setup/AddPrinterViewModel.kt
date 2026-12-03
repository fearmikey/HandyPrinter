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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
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

class AddPrinterViewModel(app: Application) : AndroidViewModel(app) {
    private val store = app.appContainer.store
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

    private var scanJob: Job? = null

    fun load(editId: String?) {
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
                    _saved.value = true
                }
            }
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
}
