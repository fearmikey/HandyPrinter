package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.net.MqttClient
import com.fearmikey.handyprinter.net.PrinterTls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Result of logging in once to verify host + access code before saving a printer. */
sealed interface ProbeResult {
    /** [serial] comes from the certificate CN; [fingerprint] is what will be pinned. */
    data class Ok(val serial: String?, val fingerprint: String?) : ProbeResult
    data class Error(val error: ConnectionError) : ProbeResult
}

object PrinterProbe {
    suspend fun probe(host: String, accessCode: String): ProbeResult = withContext(Dispatchers.IO) {
        Simulators.probe(host.trim())?.let { return@withContext it } // debug builds only
        val tls = PrinterTls(null)
        try {
            val socket = tls.connect(host.trim(), PrinterConnection.PORT, timeoutMs = 8_000)
            MqttClient(socket).use {
                it.connect("handyprinter-probe-${Random.nextInt(0, 1_000_000)}", "bblp", accessCode.trim(), 30)
            }
            ProbeResult.Ok(tls.trustManager.lastSeenCommonName, tls.trustManager.lastSeenFingerprint)
        } catch (e: Exception) {
            ProbeResult.Error(ConnectionError.from(e, host.trim(), PrinterConnection.PORT))
        }
    }
}
