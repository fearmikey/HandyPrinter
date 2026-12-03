package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.sim.SimulatedP1S
import java.util.UUID

/**
 * Debug-only printer simulator registry. A printer whose host is [HOST] is backed by an
 * in-process [SimulatedP1S] instead of the network. `.invalid` is a reserved TLD, so the host can
 * never resolve to a real machine. One simulator per printer id lives for the process lifetime
 * (state and uploaded files survive reconnects and tab switches).
 */
object Simulators {
    const val HOST = "simulator.invalid"
    private const val SERIAL = "01P00SIM0000001" // 01P prefix = P1S
    private const val FINGERPRINT = "simulated"

    private val instances = mutableMapOf<String, SimulatedP1S>()

    fun forConfig(config: PrinterConfig): SimulatedPrinter? {
        if (!config.host.equals(HOST, ignoreCase = true)) return null
        return synchronized(instances) { instances.getOrPut(config.id) { SimulatedP1S() } }
    }

    fun probe(host: String): ProbeResult? =
        if (host.equals(HOST, ignoreCase = true)) ProbeResult.Ok(SERIAL, FINGERPRINT) else null

    /** Nullable to match the release stub's signature. */
    fun sampleConfig(): PrinterConfig? = PrinterConfig(
        id = UUID.randomUUID().toString(),
        name = "Simulated P1S",
        host = HOST,
        serial = SERIAL,
        accessCode = "12345678",
        modelCode = "C12",
        certFingerprint = FINGERPRINT,
    )
}
