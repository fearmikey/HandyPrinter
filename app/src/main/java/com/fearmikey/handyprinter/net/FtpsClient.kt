package com.fearmikey.handyprinter.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CancellationException

class FtpException(val code: Int, message: String) : IOException(message)

/** A transfer stopped by [PrinterStorage.abort] (the coroutine was cancelled). */
class TransferAbortedException : CancellationException("Transfer cancelled")

data class RemoteFile(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: String,
)

/**
 * Minimal implicit-TLS FTP client for the printer's storage (port 990, user `bblp`, password =
 * access code). Passive mode only. Data channels resume the control channel's TLS session
 * (vsftpd-style servers reject them otherwise): control and data both go through
 * [PrinterTls.wrapResuming] (SSLEngine keyed on the control host and port), with TLS 1.2
 * (session-ID resumption).
 */
class FtpsClient(
    private val host: String,
    private val accessCode: String,
    private val tls: PrinterTls,
) : PrinterStorage {
    private lateinit var controlPlain: Socket
    private lateinit var control: EngineTlsChannel
    private lateinit var ctlIn: InputStream
    private lateinit var ctlOut: OutputStream
    @Volatile private var dataSocket: Socket? = null
    @Volatile private var aborted = false

    /** Whether the last data connection resumed the control session (diagnostics, tests). */
    @Volatile var lastDataSessionResumed: Boolean? = null
        private set

    fun connect() {
        // Control and data channels both go through SSLEngine: on Android, Conscrypt binds an
        // engine to a different native context than an SSLSocket, and BoringSSL refuses to resume
        // a socket's session in an engine (ATTEMPT_TO_REUSE_SESSION_IN_DIFFERENT_CONTEXT).
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, PORT), 10_000)
            plain.tcpNoDelay = true
            plain.soTimeout = 10_000
            control = tls.wrapResuming(plain, host, PORT, tls12Only = true)
            control.handshake()
        } catch (e: Exception) {
            runCatching { plain.close() }
            throw e
        }
        controlPlain = plain
        plain.soTimeout = 30_000
        ctlIn = control.input.buffered()
        ctlOut = control.output
        expect(readReply(), 220)
        val user = command("USER bblp")
        if (user.code == 331) expect(command("PASS $accessCode"), 230) else expect(user, 230)
        expect(command("PBSZ 0"), 200)
        expect(command("PROT P"), 200)
        expect(command("TYPE I"), 200)
    }

    override fun list(dir: String): List<RemoteFile> {
        val bytes = ByteArrayOutputStream()
        transfer("LIST", dir.ifEmpty { "/" }) { input, _ -> input.copyTo(bytes) }
        val base = dir.trimEnd('/')
        return bytes.toString(Charsets.UTF_8.name()).lineSequence()
            .mapNotNull { parseListLine(it, base) }
            .filter { it.name != "." && it.name != ".." }
            .sortedWith(compareByDescending<RemoteFile> { it.isDirectory }.thenBy { it.name.lowercase() })
            .toList()
    }

    override fun download(path: String, out: OutputStream, onProgress: (Long) -> Unit) {
        transfer("RETR", path) { input, _ -> copy(input, out, onProgress) }
    }

    override fun upload(path: String, input: InputStream, onProgress: (Long) -> Unit) {
        try {
            transfer("STOR", path) { _, out ->
                copy(input, out, onProgress)
                out.flush()
            }
        } catch (e: CancellationException) {
            // Don't leave a truncated file on the printer.
            runCatching { command("DELE ${checkPath(path)}") }
            throw e
        }
    }

    override fun delete(path: String) {
        expect(command("DELE ${checkPath(path)}"), 250)
    }

    fun makeDir(path: String) {
        val r = command("MKD ${checkPath(path)}")
        if (r.code != 257 && r.code != 550) throw FtpException(r.code, r.text)
    }

    /** Stops a running transfer from another thread: closes the data connection. */
    override fun abort() {
        aborted = true
        dataSocket?.let { runCatching { it.close() } }
    }

    override fun close() {
        runCatching { command("QUIT") }
        runCatching { control.close() }
    }

    private fun transfer(verb: String, arg: String, block: (InputStream, OutputStream) -> Unit) {
        val cmd = "$verb ${checkPath(arg)}"
        aborted = false
        val pasv = command("PASV")
        expect(pasv, 227)
        val nums = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""").find(pasv.text)
            ?.groupValues?.drop(1)?.map { it.toInt() }
            ?: throw FtpException(pasv.code, "Bad PASV reply: ${pasv.text}")
        val port = nums[4] * 256 + nums[5]
        // The printer may announce 0.0.0.0 or another interface: always use the control host.
        val plain = Socket()
        dataSocket = plain
        try {
            plain.connect(InetSocketAddress(host, port), 10_000)
            if (aborted) throw TransferAbortedException()
            sendLine(cmd)
            val prelim = readReply()
            if (prelim.code != 150 && prelim.code != 125) throw FtpException(prelim.code, prelim.text)
            plain.soTimeout = 60_000
            val data = tls.wrapResuming(plain, host, PORT, tls12Only = true)
            try {
                data.handshake()
                lastDataSessionResumed = data.session.id?.contentEquals(control.session.id)
                block(data.input, data.output)
            } finally {
                data.close()
            }
        } catch (e: Exception) {
            if (aborted || e is CancellationException) {
                resyncAfterAbort()
                throw if (e is CancellationException) e else TransferAbortedException()
            }
            throw e
        } finally {
            dataSocket = null
            runCatching { plain.close() }
        }
        val done = readReply()
        if (done.code != 226 && done.code != 250) throw FtpException(done.code, done.text)
    }

    /**
     * After an aborted transfer the server still sends the transfer's final reply (426/226), and
     * possibly one for ABOR. Send ABOR + NOOP and skip replies until the NOOP's 200, so the control
     * connection is usable again (e.g. to delete a partial upload).
     */
    private fun resyncAfterAbort() {
        runCatching {
            val old = controlPlain.soTimeout
            controlPlain.soTimeout = 5_000
            try {
                sendLine("ABOR")
                sendLine("NOOP")
                var guard = 0
                while (guard++ < 6) {
                    if (readReply().code == 200) break
                }
            } finally {
                controlPlain.soTimeout = old
            }
        }
    }

    private fun copy(input: InputStream, out: OutputStream, onProgress: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (aborted) throw TransferAbortedException()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            onProgress(total)
        }
    }

    private data class Reply(val code: Int, val text: String)

    private fun command(line: String): Reply {
        sendLine(line)
        return readReply()
    }

    private fun sendLine(line: String) {
        // Defense in depth: a CR/LF would start a second command.
        require(line.none { it == '\r' || it == '\n' }) { "Line break in FTP command" }
        ctlOut.write("$line\r\n".toByteArray(Charsets.UTF_8))
        ctlOut.flush()
    }

    private fun readLine(): String {
        val sb = ByteArrayOutputStream()
        while (true) {
            val b = ctlIn.read()
            if (b < 0) throw IOException("FTP control connection closed")
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.write(b)
        }
        return sb.toString(Charsets.UTF_8.name())
    }

    private fun readReply(): Reply {
        val first = readLine()
        if (first.length < 3) throw IOException("Bad FTP reply: $first")
        val code = first.substring(0, 3).toIntOrNull() ?: throw IOException("Bad FTP reply: $first")
        val text = StringBuilder(first)
        if (first.length > 3 && first[3] == '-') {
            while (true) {
                val l = readLine()
                text.append('\n').append(l)
                if (l.startsWith("$code ")) break
            }
        }
        return Reply(code, text.toString())
    }

    private fun expect(r: Reply, vararg codes: Int) {
        if (r.code !in codes) {
            if (r.code == 530) throw FtpException(r.code, "Login rejected: check the access code")
            throw FtpException(r.code, r.text)
        }
    }

    companion object {
        const val PORT = 990

        private val listRegex = Regex(
            """^([\-dlrwxsStT]{10})\S*\s+\d+\s+\S+\s+\S+\s+(\d+)\s+(\w{3}\s+\d{1,2}\s+[\d:]{4,5})\s(.+)$"""
        )

        /**
         * Rejects remote paths with control characters (CR/LF would inject FTP commands, e.g. a
         * file name from a share intent). Returns the path unchanged when it's safe.
         */
        fun checkPath(path: String): String {
            if (path.any { it.code < 0x20 || it.code == 0x7F }) {
                throw FtpException(501, "Invalid character in file name")
            }
            return path
        }

        /** Parses a Unix `ls -l` style LIST line. */
        internal fun parseListLine(line: String, base: String): RemoteFile? {
            val m = listRegex.find(line.trimEnd()) ?: return null
            val (perms, size, date, rawName) = m.destructured
            val isLink = perms.startsWith('l')
            val name = if (isLink) rawName.substringBefore(" -> ") else rawName
            return RemoteFile(
                name = name,
                path = "$base/$name",
                isDirectory = perms.startsWith('d'),
                size = size.toLongOrNull() ?: 0,
                modified = date.replace(Regex("\\s+"), " "),
            )
        }
    }
}
