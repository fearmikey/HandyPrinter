package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.data.PrinterConfig

/**
 * Release builds have no printer simulator: everything here is a no-op. The debug source set
 * (`src/debug/.../Simulators.kt`) provides the real one with the same API.
 */
@Suppress("UNUSED_PARAMETER")
object Simulators {
    fun forConfig(config: PrinterConfig): SimulatedPrinter? = null

    fun probe(host: String): ProbeResult? = null

    fun sampleConfig(): PrinterConfig? = null
}
