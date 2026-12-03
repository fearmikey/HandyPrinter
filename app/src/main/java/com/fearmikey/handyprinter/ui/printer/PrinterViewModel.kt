package com.fearmikey.handyprinter.ui.printer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.handyprinter.appContainer
import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.PrinterCommands
import com.fearmikey.handyprinter.printer.PrinterConnection
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.printer.SpeedLevel
import com.fearmikey.handyprinter.printer.Tray
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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

    val confirmActions get() = store.settings.value.confirmPrintActions

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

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

    private fun send(payload: String, okMessage: String? = null) {
        val c = connection.value ?: return
        viewModelScope.launch {
            if (!c.send(payload)) _messages.tryEmit("Not connected to the printer")
            else okMessage?.let { _messages.tryEmit(it) }
        }
    }

    fun pause() = send(PrinterCommands.pause())
    fun resume() = send(PrinterCommands.resume())
    fun stop() = send(PrinterCommands.stop())
    fun setSpeed(level: SpeedLevel) = send(PrinterCommands.speed(level))
    fun setLight(on: Boolean) = send(PrinterCommands.chamberLight(on))
    fun setNozzle(t: Int) = send(PrinterCommands.nozzleTemp(t))
    fun setBed(t: Int) = send(PrinterCommands.bedTemp(t))
    fun setChamber(t: Int) = send(PrinterCommands.chamberTemp(t))
    fun setFan(fan: Int, percent: Int) = send(PrinterCommands.fan(fan, percent))
    fun home() = send(PrinterCommands.home(), "Homing")
    fun jog(axis: Char, mm: Float) = send(PrinterCommands.jog(axis, mm, if (axis == 'Z') 600 else 3000))
    fun extrude(mm: Int) {
        if (state.value.nozzleTemp < 170) {
            _messages.tryEmit("Heat the nozzle to at least 170 °C first")
            return
        }
        send(PrinterCommands.extrude(mm))
    }
    fun sendGcode(gcode: String) = send(PrinterCommands.gcode(gcode), "G-code sent")

    fun load(tray: Tray) {
        val temp = maxOf(tray.nozzleTempMax.takeIf { it > 0 } ?: 220, 190)
        send(PrinterCommands.loadFilament(tray.globalIndex, temp), "Loading ${tray.type.ifBlank { "filament" }}")
    }

    fun unload() {
        val temp = state.value.nozzleTarget.toInt().takeIf { it >= 190 } ?: 220
        send(PrinterCommands.unloadFilament(temp), "Unloading filament")
    }

    fun setFilament(tray: Tray, type: String, color: String, min: Int, max: Int) =
        send(PrinterCommands.setFilament(tray, type, color, min, max, FilamentPresets.infoIdx(type)), "Filament updated")

    fun calibrate(bed: Boolean, vibration: Boolean, motor: Boolean) =
        send(PrinterCommands.calibration(bed, vibration, motor), "Calibration started")

    fun setTimelapse(on: Boolean) = send(PrinterCommands.timelapse(on))
    fun setRecording(on: Boolean) = send(PrinterCommands.recording(on))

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
}
