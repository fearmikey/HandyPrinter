package com.fearmikey.handyprinter.ui.printer

import android.app.Application
import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.AppSettings
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.data.TempPreset
import com.fearmikey.handyprinter.data.history.JobInfoRepository
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterCommands
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.data.PrinterModel
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.SpeedLevel
import com.fearmikey.handyprinter.printer.Tray
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Drives the printer (device) screen for the selected printer: holds a reference on its LAN
 * connection while the screen exists and turns UI actions into MQTT requests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer
    private val store = container.store
    private var heldId: String? = null

    val printers: StateFlow<List<PrinterConfig>> = store.printers

    val selected: StateFlow<PrinterConfig?> = combine(store.printers, store.selectedId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val connection: StateFlow<PrinterConnection?> = selected
        .map { it?.id }
        .map { id -> hold(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<PrinterState> = connection
        .flatMapLatest { it?.state ?: flowOf(PrinterState()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PrinterState())

    val status: StateFlow<ConnectionStatus> = connection
        .flatMapLatest { it?.status ?: flowOf(ConnectionStatus.Disconnected) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ConnectionStatus.Disconnected)

    /**
     * True while the state on screen is live ([ConnectionStatus.isStale] false). While false the
     * screen shows the last known state, marked as such, with the controls disabled.
     */
    val connected: StateFlow<Boolean> = status
        .map { !it.isStale }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Wall-clock time (ms) of the last status report; 0 = none yet. For "Last update 2 min ago". */
    val lastReportAt: StateFlow<Long> = connection
        .flatMapLatest { it?.lastReportAt ?: flowOf(0L) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    private val _stopRequestedFor = MutableStateFlow<String?>(null)
    /**
     * [PrinterState.jobKey] of the job the user stopped from this screen, so its FAILED end is
     * shown as "Stopped" even when the firmware reports an error code other than "cancelled".
     */
    val stopRequestedFor: StateFlow<String?> = _stopRequestedFor

    val confirmActions get() = store.settings.value.confirmPrintActions

    val settings: StateFlow<AppSettings> = store.settings

    fun setCameraHidden(hidden: Boolean) = store.updateSettings { it.copy(cameraHidden = hidden) }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    /**
     * Plate thumbnail of the job on the job card, read from its .3mf on the printer's storage
     * (looked up once per job, cached); null while unknown, for .gcode jobs and when idle.
     */
    val jobThumbnail: StateFlow<Bitmap?> = combine(selected, state, container.jobInfo.current) { cfg, s, map ->
        if (cfg == null || !JobInfoRepository.hasJob(s)) null
        else map[cfg.id]?.takeIf { it.jobKey == s.jobKey }?.thumbnail
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            combine(selected, state, connected) { cfg, s, live -> Triple(cfg, s, live) }.collect { (cfg, s, live) ->
                // A no-op after the first call for a job: reports every second don't refetch.
                if (cfg != null && live) container.jobInfo.request(cfg.id, s, withThumbnail = true)
            }
        }
    }

    /**
     * Commands the printer refused, as text. Sending only proves the MQTT publish went out, so
     * this follows (and on screen replaces) the confirmation from [messages].
     */
    val rejectionMessages = connection
        .flatMapLatest { it?.rejections ?: emptyFlow() }
        .map { r ->
            when {
                r.needsDeveloperMode || state.value.hms.any { it.isCommandRejected } -> str(R.string.printer_msg_rejected_dev_mode)
                r.reason != null -> str(R.string.printer_msg_rejected_reason, r.reason)
                else -> str(R.string.printer_msg_rejected)
            }
        }

    private fun hold(id: String?): PrinterConnection? {
        if (id == heldId) return id?.let { container.connections.get(it) }
        heldId?.let { container.connections.release(it) }
        heldId = id
        return id?.let { container.connections.acquire(it) }
    }

    fun select(id: String) = store.select(id)

    fun retry() = connection.value?.restart()

    fun refresh() = connection.value?.refresh()

    fun trustNewCertificate(fp: String) = connection.value?.trustNewCertificate(fp)

    private fun str(@StringRes id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    private fun send(payload: String, okMessage: String? = null) {
        val c = connection.value ?: return
        viewModelScope.launch {
            if (!c.send(payload)) _messages.tryEmit(str(R.string.not_connected))
            else okMessage?.let { _messages.tryEmit(it) }
        }
    }

    // Every command confirms that it was sent; the printer's next report then shows the new state.
    fun pause() = send(PrinterCommands.pause(), str(R.string.printer_msg_pausing))
    fun resume() = send(PrinterCommands.resume(), str(R.string.printer_msg_resuming))
    fun stop() {
        _stopRequestedFor.value = state.value.jobKey
        send(PrinterCommands.stop(), str(R.string.printer_msg_stopping))
    }
    fun setSpeed(level: SpeedLevel) = send(PrinterCommands.speed(level), str(R.string.printer_msg_speed_set, str(level.labelRes), level.percent))
    fun setLight(on: Boolean) = send(PrinterCommands.chamberLight(on), str(if (on) R.string.printer_msg_light_on else R.string.printer_msg_light_off))
    // Targets are capped to what the selected model supports (e.g. P1S bed 100 °C).
    private val model get() = selected.value?.model ?: PrinterModel.UNKNOWN
    private fun nozzleCap(t: Int) = t.coerceIn(0, model.maxNozzle)
    private fun bedCap(t: Int) = t.coerceIn(0, model.maxBed)

    fun setNozzle(t: Int) = nozzleCap(t).let { send(PrinterCommands.nozzleTemp(it), tempMessage(R.string.printer_msg_nozzle_target, R.string.printer_msg_nozzle_off, it)) }
    fun setBed(t: Int) = bedCap(t).let { send(PrinterCommands.bedTemp(it), tempMessage(R.string.printer_msg_bed_target, R.string.printer_msg_bed_off, it)) }
    fun setChamber(t: Int) = send(PrinterCommands.chamberTemp(t), tempMessage(R.string.printer_msg_chamber_target, R.string.printer_msg_chamber_off, t))
    fun setFan(fan: Int, percent: Int) {
        val name = str(when (fan) { 1 -> R.string.printer_fan_part; 2 -> R.string.printer_fan_aux; else -> R.string.printer_fan_chamber })
        send(PrinterCommands.fan(fan, percent), if (percent > 0) str(R.string.printer_msg_fan_set, name, percent) else str(R.string.printer_msg_fan_off, name))
    }

    /** Sets nozzle and bed together from a preset. */
    fun preheat(p: TempPreset) {
        val c = connection.value ?: return
        val nozzle = nozzleCap(p.nozzle)
        val bed = bedCap(p.bed)
        viewModelScope.launch {
            val ok = c.send(PrinterCommands.nozzleTemp(nozzle)) && c.send(PrinterCommands.bedTemp(bed))
            _messages.tryEmit(if (ok) str(R.string.printer_msg_preheating, p.name, nozzle, bed) else str(R.string.not_connected))
        }
    }

    fun coolDown() {
        val c = connection.value ?: return
        viewModelScope.launch {
            val ok = c.send(PrinterCommands.nozzleTemp(0)) && c.send(PrinterCommands.bedTemp(0))
            _messages.tryEmit(str(if (ok) R.string.printer_msg_heaters_off else R.string.not_connected))
        }
    }

    private fun tempMessage(@StringRes target: Int, @StringRes off: Int, t: Int) = if (t > 0) str(target, t) else str(off)
    fun home() = send(PrinterCommands.home(), str(R.string.printer_msg_homing))
    fun jog(axis: Char, mm: Float) = send(
        PrinterCommands.jog(axis, mm, if (axis == 'Z') 600 else 3000),
        str(R.string.printer_msg_jog, "$axis", (if (mm > 0) "+" else "") + mm.toBigDecimal().stripTrailingZeros().toPlainString()),
    )
    fun extrude(mm: Int) {
        if (state.value.nozzleTemp < 170) {
            _messages.tryEmit(str(R.string.printer_msg_heat_first))
            return
        }
        send(PrinterCommands.extrude(mm), str(if (mm > 0) R.string.printer_msg_extruding else R.string.printer_msg_retracting, kotlin.math.abs(mm)))
    }
    fun sendGcode(gcode: String) = send(PrinterCommands.gcode(gcode), str(R.string.printer_msg_gcode_sent))

    fun load(tray: Tray) {
        val temp = maxOf(tray.nozzleTempMax.takeIf { it > 0 } ?: 220, 190)
        send(PrinterCommands.loadFilament(tray.globalIndex, temp), str(R.string.printer_msg_loading, tray.type.ifBlank { str(R.string.printer_msg_filament_default) }))
    }

    fun unload() {
        val temp = state.value.nozzleTarget.toInt().takeIf { it >= 190 } ?: 220
        send(PrinterCommands.unloadFilament(temp), str(R.string.printer_msg_unloading))
    }

    fun setFilament(tray: Tray, type: String, color: String) {
        val s = FilamentPresets.settingsFor(tray, type)
        send(PrinterCommands.setFilament(tray, type, color, s.min, s.max, s.idx), str(R.string.printer_msg_filament_updated))
    }

    fun calibrate(bed: Boolean, vibration: Boolean, motor: Boolean) =
        send(PrinterCommands.calibration(bed, vibration, motor), str(R.string.printer_msg_calibration_started))

    fun setTimelapse(on: Boolean) = send(PrinterCommands.timelapse(on), str(if (on) R.string.printer_msg_timelapse_on else R.string.printer_msg_timelapse_off))
    fun setRecording(on: Boolean) = send(PrinterCommands.recording(on), str(if (on) R.string.printer_msg_recording_on else R.string.printer_msg_recording_off))

    override fun onCleared() {
        heldId?.let { container.connections.release(it) }
        heldId = null
    }
}

/** Generic filament presets (vendor-neutral `GFx99` generic profiles). */
object FilamentPresets {
    data class Preset(val type: String, val min: Int, val max: Int, val idx: String)

    val all = listOf(
        Preset("PLA", 190, 230, "GFL99"),
        Preset("PETG", 220, 260, "GFG99"),
        Preset("ABS", 240, 270, "GFB99"),
        Preset("ASA", 240, 270, "GFB98"),
        Preset("TPU", 200, 240, "GFU99"),
        Preset("PC", 260, 280, "GFC99"),
        Preset("PA", 260, 290, "GFN99"),
        Preset("PVA", 190, 230, "GFS99"),
    )

    fun infoIdx(type: String) = all.firstOrNull { it.type.equals(type, true) }?.idx ?: "GFL99"

    /**
     * Material chips for the edit dialog: the presets plus the tray's own type when the printer
     * reports one that isn't a preset (PLA-CF, PETG-HF, Support...), so it can stay selected.
     */
    fun choicesFor(trayType: String): List<String> {
        val types = all.map { it.type }
        val current = trayType.trim()
        return if (current.isEmpty() || types.any { it.equals(current, true) }) types else listOf(current) + types
    }

    /**
     * Temperatures and `tray_info_idx` to send when a tray is saved as [type]. Keeping the tray's
     * type keeps its own profile (vendor idx and temperatures), so changing only the color doesn't
     * reset e.g. "PLA Basic" to generic PLA; a preset type uses the generic preset; an unknown type
     * falls back to the tray's values, then to generic PLA.
     */
    fun settingsFor(tray: Tray, type: String): Preset {
        val sameType = tray.type.isNotBlank() && tray.type.equals(type, true)
        val trayTemps = tray.nozzleTempMin > 0 && tray.nozzleTempMax >= tray.nozzleTempMin
        if (sameType && trayTemps && tray.infoIdx.isNotBlank()) {
            return Preset(type, tray.nozzleTempMin, tray.nozzleTempMax, tray.infoIdx)
        }
        all.firstOrNull { it.type.equals(type, true) }?.let { return it }
        val pla = all.first()
        return Preset(
            type,
            if (trayTemps) tray.nozzleTempMin else pla.min,
            if (trayTemps) tray.nozzleTempMax else pla.max,
            tray.infoIdx.takeIf { sameType && it.isNotBlank() } ?: pla.idx,
        )
    }
}
