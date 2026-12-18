package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.net.FtpException
import com.fearmikey.handyprinter.net.FtpsClient
import com.fearmikey.handyprinter.net.PrinterStorage
import com.fearmikey.handyprinter.net.PrinterTls
import com.fearmikey.handyprinter.net.RemoteFile
import com.fearmikey.handyprinter.net.uploadCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

class FtpsTest {
    @Test
    fun remotePathsWithControlCharactersAreRejected() {
        assertEquals("/cache/my part & v2.3mf", FtpsClient.checkPath("/cache/my part & v2.3mf"))
        for (bad in listOf("/cache/x.3mf\r\nDELE /cache/y.3mf", "/a\nb", "/a\u0000b", "/a\u007Fb")) {
            try {
                FtpsClient.checkPath(bad)
                fail("accepted ${bad.replace("\r", "\\r").replace("\n", "\\n")}")
            } catch (e: FtpException) {
                assertEquals(501, e.code)
            }
        }
    }

    /** Blocks in upload until aborted, like a stalled FTPS data connection. */
    private class StallingStorage : PrinterStorage {
        val started = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        override fun list(dir: String) = emptyList<RemoteFile>()
        override fun download(path: String, out: OutputStream, onProgress: (Long) -> Unit) = Unit
        override fun upload(path: String, input: InputStream, onProgress: (Long) -> Unit) {
            onProgress(1)
            started.countDown()
            if (!aborted.await(5, TimeUnit.SECONDS)) error("not aborted")
            throw CancellationException("aborted")
        }
        override fun delete(path: String) = Unit
        override fun abort() = aborted.countDown()
        override fun close() = Unit
    }

    @Test
    fun cancellingTheCoroutineAbortsABlockedTransfer() = runBlocking {
        val storage = StallingStorage()
        val job = async(Dispatchers.Default) { storage.uploadCancellable("/cache/x.3mf", "abc".byteInputStream()) }
        assertTrue(storage.started.await(5, TimeUnit.SECONDS))
        job.cancel()
        withTimeout(5_000) {
            try {
                job.await()
                fail("expected cancellation")
            } catch (_: CancellationException) {
            }
        }
        assertEquals(0L, storage.aborted.count)
    }

    /**
     * The FTPS data channel goes through [PrinterTls.wrapResuming] keyed on the control port and
     * must resume the control channel's TLS 1.2 session (servers with require_ssl_reuse refuse it
     * otherwise). Self-signed server cert from the JDK's keytool; skipped if keytool is missing.
     */
    @Test
    fun dataChannelResumesControlSession() {
        val keytool = File(System.getProperty("java.home"), "bin/keytool")
        assumeTrue(keytool.exists())
        val ks = File.createTempFile("hp-test", ".p12").apply { delete(); deleteOnExit() }
        val p = ProcessBuilder(
            keytool.path, "-genkeypair", "-alias", "s", "-keyalg", "EC", "-groupname", "secp256r1",
            "-dname", "CN=01P00A000000001", "-validity", "2", "-storetype", "PKCS12",
            "-keystore", ks.path, "-storepass", "changeit", "-keypass", "changeit",
        ).redirectErrorStream(true).start()
        assumeTrue(p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0)
        val store = KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, "changeit".toCharArray()) } }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "changeit".toCharArray()) }
        val serverCtx = SSLContext.getInstance("TLSv1.2").apply { init(kmf.keyManagers, null, null) }

        val control = ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())
        val data = ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())
        val serverIds = arrayOfNulls<ByteArray>(2)
        val received = java.io.ByteArrayOutputStream()
        val server = thread {
            fun accept(ss: ServerSocket): SSLSocket {
                val plain = ss.accept()
                return (serverCtx.socketFactory.createSocket(plain, null, plain.port, true) as SSLSocket).apply {
                    useClientMode = false
                    enabledProtocols = arrayOf("TLSv1.2")
                    startHandshake()
                }
            }
            val c = accept(control)
            serverIds[0] = c.session.id
            c.outputStream.write("220 ready\r\n".toByteArray()); c.outputStream.flush()
            val d = accept(data)
            serverIds[1] = d.session.id
            d.inputStream.copyTo(received)
            d.close()
            c.close()
        }

        val tls = PrinterTls(null)
        val host = "127.0.0.1"
        val ctlPlain = Socket().apply { connect(InetSocketAddress(host, control.localPort), 5_000) }
        val ctl = tls.wrapResuming(ctlPlain, host, control.localPort, tls12Only = true)
        ctl.handshake()
        assertEquals('2'.code, ctl.input.read())
        val plain = Socket().apply { connect(InetSocketAddress(host, data.localPort), 5_000) }
        val ch = tls.wrapResuming(plain, host, control.localPort, tls12Only = true)
        ch.handshake()
        ch.output.write("payload".toByteArray())
        ch.output.flush()
        // close_notify + close ends the upload (FTP signals end of data by closing the channel).
        ch.close()
        server.join(10_000)
        ctl.close()
        control.close(); data.close()

        assertArrayEquals("payload".toByteArray(), received.toByteArray())
        assertArrayEquals("data channel did not resume the control session", serverIds[0], serverIds[1])
        assertArrayEquals(ctl.session.id, ch.session.id)
    }
}
