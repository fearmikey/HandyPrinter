package com.fearmikey.handyprinter.printer

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.net.FtpException
import com.fearmikey.handyprinter.net.MqttAuthException
import com.fearmikey.handyprinter.net.MqttPacketTooLargeException
import com.fearmikey.handyprinter.net.MqttSubscribeException
import com.fearmikey.handyprinter.net.findCertificateMismatch
import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Why logging in to a printer failed (setup probe, the live MQTT session or FTPS). Kept as data so
 * the UI turns it into localized text; only [Other] carries raw (untranslated) exception text.
 */
sealed interface ConnectionError {
    /** The broker refused CONNECT with this MQTT return code (4 = bad access code, 5 = not authorized). */
    data class Refused(val code: Int) : ConnectionError
    data class NoAnswer(val host: String, val port: Int) : ConnectionError
    data class UnknownHost(val host: String) : ConnectionError
    /** TCP connection refused: nothing listens on that port (printer booting, LAN mode off, wrong IP). */
    data class ConnectionRefused(val host: String, val port: Int) : ConnectionError
    /** The printer closed or reset the connection. */
    data object Closed : ConnectionError
    /** TLS handshake failed for a reason other than a changed certificate. */
    data object TlsFailed : ConnectionError
    /** The printer presented a certificate other than the pinned one. */
    data object CertificateChanged : ConnectionError
    /** Connected, but no status report arrived in time (watchdog). */
    data object NoReports : ConnectionError
    /** The broker rejected the report subscription: the serial number is probably wrong. */
    data class SubscribeRejected(val serial: String) : ConnectionError
    /** The printer sent a packet larger than the client accepts. */
    data object PacketTooLarge : ConnectionError
    /** FTP login refused (code 530). */
    data object FtpLoginRejected : ConnectionError
    data class Other(val detail: String) : ConnectionError

    @get:StringRes
    val textRes: Int
        get() = when (this) {
            is Refused -> when (code) {
                4 -> R.string.conn_error_wrong_code
                5 -> R.string.conn_error_not_authorized
                else -> R.string.conn_error_refused
            }
            is NoAnswer -> R.string.conn_error_no_answer
            is UnknownHost -> R.string.conn_error_unknown_host
            is ConnectionRefused -> R.string.conn_error_connection_refused
            Closed -> R.string.conn_error_closed
            TlsFailed -> R.string.conn_error_tls
            CertificateChanged -> R.string.conn_error_cert_changed
            NoReports -> R.string.conn_error_no_reports
            is SubscribeRejected -> R.string.conn_error_subscribe_rejected
            PacketTooLarge -> R.string.conn_error_packet_too_large
            FtpLoginRejected -> R.string.conn_error_ftp_login
            is Other -> R.string.conn_error_other
        }

    /** Format arguments for [textRes]. */
    val textArgs: Array<Any>
        get() = when (this) {
            is Refused -> arrayOf(code)
            is NoAnswer -> arrayOf(host, port)
            is UnknownHost -> arrayOf(host)
            is ConnectionRefused -> arrayOf(host, port)
            is SubscribeRejected -> arrayOf(serial)
            is Other -> arrayOf(detail)
            else -> emptyArray()
        }

    fun describe(context: Context): String = context.getString(textRes, *textArgs)

    companion object {
        fun from(e: Throwable, host: String, port: Int): ConnectionError {
            if (e.findCertificateMismatch() != null) return CertificateChanged
            return when (e) {
                is MqttAuthException -> Refused(e.code)
                is MqttSubscribeException -> SubscribeRejected(e.topic.removePrefix("device/").substringBefore('/'))
                is MqttPacketTooLargeException -> PacketTooLarge
                is FtpException -> if (e.code == 530) FtpLoginRejected else Other(e.message ?: "FTP ${e.code}")
                is SocketTimeoutException -> NoAnswer(host, port)
                is NoRouteToHostException -> NoAnswer(host, port)
                is UnknownHostException -> UnknownHost(host)
                is ConnectException ->
                    if (e.message?.contains("ETIMEDOUT") == true || e.message?.contains("EHOSTUNREACH") == true) NoAnswer(host, port)
                    else ConnectionRefused(host, port)
                is EOFException -> Closed
                is SSLException -> if (e.cause is EOFException || e.message?.contains("closed", true) == true) Closed else TlsFailed
                is SocketException -> Closed
                // EngineTlsChannel and FtpsClient report a dropped connection as a plain IOException.
                is java.io.IOException -> if (e.message?.contains("closed", ignoreCase = true) == true) Closed
                    else Other(e.message ?: e.javaClass.simpleName)
                else -> Other(e.message ?: e.javaClass.simpleName)
            }
        }
    }
}

@Composable
fun ConnectionError.displayText(): String = stringResource(textRes, *textArgs)
