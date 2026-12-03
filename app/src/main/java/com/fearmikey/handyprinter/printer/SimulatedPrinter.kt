package com.fearmikey.handyprinter.printer

import android.graphics.Bitmap
import com.fearmikey.handyprinter.net.PrinterStorage

/**
 * A fake printer for exercising the app without hardware. Only debug builds provide an
 * implementation (`src/debug/.../Simulators.kt`); the release [Simulators] always returns null,
 * so release builds never create one.
 *
 * It sits below [PrinterConnection]: reports go through the real [ReportParser] and commands are
 * the real [PrinterCommands] JSON, so everything above the transport is exercised as-is.
 */
interface SimulatedPrinter {
    /** Runs the printer until cancelled, publishing `device/<serial>/report` payloads. */
    suspend fun run(publish: (String) -> Unit)

    /** Receives a `device/<serial>/request` payload. */
    fun request(payload: String)

    fun storage(): PrinterStorage

    /** One frame of the simulated chamber camera. */
    fun cameraFrame(): Bitmap

    /** Test events (id to label) offered as buttons in Settings, e.g. filament runout. */
    val events: List<Pair<String, String>>

    fun trigger(eventId: String)
}
