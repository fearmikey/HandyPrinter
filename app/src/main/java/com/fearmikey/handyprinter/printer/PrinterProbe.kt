package com.fearmikey.handyprinter.printer

import com.fearmikey.handyprinter.net.MqttAuthException
import com.fearmikey.handyprinter.net.MqttClient
import com.fearmikey.handyprinter.net.PrinterTls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.random.Random

/** Result of logging in once to verify host + access code before saving a printer. */
sealed interface ProbeResult {
    /** [serial] comes from the certificate CN; [fingerprint] is what will be pinned. */
    data class Ok(val serial: String?, val fingerprint: String?) : ProbeResult
    data class Error(val message: String) : ProbeResult
}

object PrinterProbe {
    suspend fun probe(host: String, accessCode: String): ProbeResult = withContext(Dispatchers.IO) {
        val tls = PrinterTls(null)
        try {
            val socket = tls.connect(host.trim(), PrinterConnection.PORT, timeoutMs = 8_000)
            MqttClient(socket).use {
                it.connect("handyprinter-probe-${Random.nextInt(0, 1_000_000)}", "bblp", accessCode.trim(), 30)
            }
            ProbeResult.Ok(tls.trustManager.lastSeenCommonName, tls.trustManager.lastSeenFingerprint)
        } catch (e: MqttAuthException) {
            ProbeResult.Error(e.message ?: "Authentication failed")
        } catch (_: SocketTimeoutException) {
            ProbeResult.Error("No answer from $host on port ${PrinterConnection.PORT}. Is the printer on and on the same network?")
        } catch (_: UnknownHostException) {
            ProbeResult.Error("Unknown host $host")
        } catch (e: Exception) {
            ProbeResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }
}
