package com.fearmikey.handyprinter.printer

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fearmikey.handyprinter.R
import com.fearmikey.handyprinter.net.MqttAuthException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Why logging in to a printer failed (setup probe or the live MQTT session). Kept as data so the
 * UI turns it into localized text; only [Other] carries raw (untranslated) exception text.
 */
sealed interface ConnectionError {
    /** The broker refused CONNECT with this MQTT return code (4 = bad access code, 5 = not authorized). */
    data class Refused(val code: Int) : ConnectionError
    data class NoAnswer(val host: String, val port: Int) : ConnectionError
    data class UnknownHost(val host: String) : ConnectionError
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
            is Other -> R.string.conn_error_other
        }

    /** Format arguments for [textRes]. */
    val textArgs: Array<Any>
        get() = when (this) {
            is Refused -> arrayOf(code)
            is NoAnswer -> arrayOf(host, port)
            is UnknownHost -> arrayOf(host)
            is Other -> arrayOf(detail)
        }

    fun describe(context: Context): String = context.getString(textRes, *textArgs)

    companion object {
        fun from(e: Throwable, host: String, port: Int): ConnectionError = when (e) {
            is MqttAuthException -> Refused(e.code)
            is SocketTimeoutException -> NoAnswer(host, port)
            is UnknownHostException -> UnknownHost(host)
            else -> Other(e.message ?: e.javaClass.simpleName)
        }
    }
}

@Composable
fun ConnectionError.displayText(): String = stringResource(textRes, *textArgs)
