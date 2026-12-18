package com.fearmikey.handyprinter.net

import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Thrown by [PinnedTrustManager] when the printer presents a certificate other than the pinned one
 * (factory reset, mainboard swap, or someone else answering on that IP).
 */
class CertificateMismatchException(val seenFingerprint: String) :
    CertificateException("Printer certificate changed (now $seenFingerprint)")

/**
 * Trust-on-first-use for the printer's self-issued TLS certificate.
 *
 * The printers present a certificate issued by the vendor's private CA whose CN is the serial
 * number, not the IP, so neither the system trust store nor hostname verification apply on a LAN.
 * Instead the SHA-256 of the leaf certificate is pinned after the first connection that
 * authenticated successfully with the access code; later connections must present the same one.
 */
class PinnedTrustManager(private val pinnedFingerprint: String?) : X509TrustManager {
    @Volatile var lastSeenFingerprint: String? = null
        private set
    @Volatile var lastSeenCommonName: String? = null
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("Empty certificate chain")
        val fp = sha256Hex(leaf.encoded)
        lastSeenFingerprint = fp
        lastSeenCommonName = commonName(leaf)
        if (pinnedFingerprint != null && !pinnedFingerprint.equals(fp, ignoreCase = true)) {
            throw CertificateMismatchException(fp)
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not accepted")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun commonName(cert: X509Certificate): String? =
            cert.subjectX500Principal.name.split(',')
                .map { it.trim() }
                .firstOrNull { it.startsWith("CN=", ignoreCase = true) }
                ?.substring(3)
    }
}

/**
 * A TLS context pinned to one printer's certificate. Each connection builds its own (the MQTT
 * session, every FTPS operation and every camera stream); they are not shared across connections.
 * Within an FTPS operation the control and data channels share
 * one, and the data channels go through [wrapResuming] so they resume the control channel's TLS
 * session (the printer's FTP server may require session reuse).
 */
class PrinterTls(pinnedFingerprint: String?) {
    val trustManager = PinnedTrustManager(pinnedFingerprint)
    val context: SSLContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(trustManager), null)
    }

    /**
     * Opens a TCP connection with a timeout, then layers TLS on top. [sessionPort] is the port used
     * as the TLS session cache key (pass the FTPS control port for data connections to resume).
     */
    fun connect(
        host: String,
        port: Int,
        timeoutMs: Int = 8000,
        sessionPort: Int = port,
        tls12Only: Boolean = false,
    ): SSLSocket {
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, port), timeoutMs)
            plain.tcpNoDelay = true
            return wrap(plain, host, sessionPort, tls12Only).also {
                it.soTimeout = timeoutMs
                it.startHandshake()
            }
        } catch (e: Exception) {
            runCatching { plain.close() }
            throw e
        }
    }

    /** Wraps an already connected socket without starting the handshake. */
    fun wrap(plain: Socket, host: String, sessionPort: Int, tls12Only: Boolean = false): SSLSocket {
        val s = context.socketFactory.createSocket(plain, host, sessionPort, true) as SSLSocket
        s.useClientMode = true
        if (tls12Only && s.supportedProtocols.contains("TLSv1.2")) {
            s.enabledProtocols = arrayOf("TLSv1.2")
        }
        return s
    }

    /**
     * Wraps an already connected socket through an [javax.net.ssl.SSLEngine] keyed on
     * [host]:[sessionPort], so it resumes the session of an earlier connection to that host/port
     * (FTPS data channels). See [EngineTlsChannel] for why [wrap] can't do this on Android.
     */
    fun wrapResuming(plain: Socket, host: String, sessionPort: Int, tls12Only: Boolean = false): EngineTlsChannel {
        val engine = context.createSSLEngine(host, sessionPort)
        engine.useClientMode = true
        if (tls12Only && engine.supportedProtocols.contains("TLSv1.2")) {
            engine.enabledProtocols = arrayOf("TLSv1.2")
        }
        return EngineTlsChannel(plain, engine)
    }
}

/** Walks the cause chain for a [CertificateMismatchException]. */
fun Throwable.findCertificateMismatch(): CertificateMismatchException? {
    var t: Throwable? = this
    var depth = 0
    while (t != null && depth < 10) {
        if (t is CertificateMismatchException) return t
        t = t.cause
        depth++
    }
    return null
}
