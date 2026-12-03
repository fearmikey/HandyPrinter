package com.fearmikey.handyprinter.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket

class FtpException(val code: Int, message: String) : IOException(message)

data class RemoteFile(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: String,
)

/**
 * Minimal implicit-TLS FTP client for the printer's storage (port 990, user `bblp`, password =
 * access code). Passive mode only. The server requires TLS session reuse on data connections, so
 * data sockets are wrapped with the control connection's host/port as session cache key and the
 * protocol is pinned to TLS 1.2 (session-ID resumption).
 */
class FtpsClient(
    private val host: String,
    private val accessCode: String,
    private val tls: PrinterTls,
) : PrinterStorage {
    private lateinit var control: SSLSocket
    private lateinit var ctlIn: InputStream
    private lateinit var ctlOut: OutputStream

    fun connect() {
        control = tls.connect(host, PORT, timeoutMs = 10_000, tls12Only = true)
        control.soTimeout = 30_000
        ctlIn = control.inputStream.buffered()
        ctlOut = control.outputStream
        expect(readReply(), 220)
        val user = command("USER bblp")
        if (user.code == 331) expect(command("PASS $accessCode"), 230) else expect(user, 230)
        expect(command("PBSZ 0"), 200)
        expect(command("PROT P"), 200)
        expect(command("TYPE I"), 200)
    }

    override fun list(dir: String): List<RemoteFile> {
        val bytes = ByteArrayOutputStream()
        transfer("LIST ${dir.ifEmpty { "/" }}") { data -> data.inputStream.copyTo(bytes) }
        val base = dir.trimEnd('/')
        return bytes.toString(Charsets.UTF_8.name()).lineSequence()
            .mapNotNull { parseListLine(it, base) }
            .filter { it.name != "." && it.name != ".." }
            .sortedWith(compareByDescending<RemoteFile> { it.isDirectory }.thenBy { it.name.lowercase() })
            .toList()
    }

    override fun download(path: String, out: OutputStream, onProgress: (Long) -> Unit) {
        transfer("RETR $path") { data -> copy(data.inputStream, out, onProgress) }
    }

    override fun upload(path: String, input: InputStream, onProgress: (Long) -> Unit) {
        transfer("STOR $path") { data ->
            val out = data.outputStream
            copy(input, out, onProgress)
            out.flush()
        }
    }

    override fun delete(path: String) {
        expect(command("DELE $path"), 250)
    }

    fun makeDir(path: String) {
        val r = command("MKD $path")
        if (r.code != 257 && r.code != 550) throw FtpException(r.code, r.text)
    }

    override fun close() {
        runCatching { command("QUIT") }
        runCatching { control.close() }
    }

    private fun transfer(cmd: String, block: (SSLSocket) -> Unit) {
        val pasv = command("PASV")
        expect(pasv, 227)
        val nums = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""").find(pasv.text)
            ?.groupValues?.drop(1)?.map { it.toInt() }
            ?: throw FtpException(pasv.code, "Bad PASV reply: ${pasv.text}")
        val port = nums[4] * 256 + nums[5]
        // The printer may announce 0.0.0.0 or another interface: always use the control host.
        val plain = Socket()
        plain.connect(InetSocketAddress(host, port), 10_000)
        try {
            sendLine(cmd)
            val prelim = readReply()
            if (prelim.code != 150 && prelim.code != 125) throw FtpException(prelim.code, prelim.text)
            val data = tls.wrap(plain, host, PORT, tls12Only = true)
            data.soTimeout = 60_000
            data.use {
                it.startHandshake()
                block(it)
            }
        } finally {
            runCatching { plain.close() }
        }
        val done = readReply()
        if (done.code != 226 && done.code != 250) throw FtpException(done.code, done.text)
    }

    private fun copy(input: InputStream, out: OutputStream, onProgress: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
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
