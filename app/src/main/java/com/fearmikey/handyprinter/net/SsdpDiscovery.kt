package com.fearmikey.handyprinter.net

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException

/** A printer that announced itself on the LAN. */
data class DiscoveredPrinter(
    val serial: String,
    val host: String,
    val modelCode: String,
    val name: String,
    /** "lan" when the printer is in LAN-only mode, "cloud" otherwise. */
    val connectMode: String,
    val firmware: String,
)

/**
 * Listens for the printers' SSDP NOTIFY announcements (sent every few seconds to UDP 2021 and the
 * SSDP multicast group on 1990) and actively sends an M-SEARCH. Purely local: nothing leaves the LAN.
 */
object SsdpDiscovery {
    private const val GROUP = "239.255.255.250"
    private val PORTS = intArrayOf(2021, 1990)
    private const val SEARCH_TARGET = "urn:bambulab-com:device:3dprinter:1"
    private val IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun discover(context: Context): Flow<DiscoveredPrinter> = callbackFlow {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("handyprinter-ssdp")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        val sockets = mutableListOf<DatagramSocket>()
        val job = launch(Dispatchers.IO) {
            coroutineScope {
                for (port in PORTS) {
                    val socket = runCatching { openSocket(port) }.getOrNull() ?: continue
                    sockets += socket
                    launch {
                        val buf = ByteArray(4096)
                        while (isActive) {
                            val packet = DatagramPacket(buf, buf.size)
                            try {
                                socket.receive(packet)
                            } catch (_: SocketTimeoutException) {
                                continue
                            } catch (_: Exception) {
                                break
                            }
                            val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                            parse(text, packet.address.hostAddress ?: continue)?.let { trySend(it) }
                        }
                    }
                }
                sockets.firstOrNull()?.let { sendSearch(it) }
                awaitCancellation()
            }
        }
        awaitClose {
            job.cancel()
            sockets.forEach { runCatching { it.close() } }
            runCatching { lock?.release() }
        }
    }.flowOn(Dispatchers.IO)

    private fun openSocket(port: Int): DatagramSocket {
        val socket = if (port == 1990) {
            MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(port))
                @Suppress("DEPRECATION")
                joinGroup(InetAddress.getByName(GROUP))
            }
        } else {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(port))
            }
        }
        socket.soTimeout = 1000
        return socket
    }

    private fun sendSearch(socket: DatagramSocket) {
        val msg = "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $GROUP:1990\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 3\r\n" +
            "ST: $SEARCH_TARGET\r\n\r\n"
        val bytes = msg.toByteArray()
        runCatching {
            socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(GROUP), 1990))
        }
    }

    internal fun parse(message: String, sourceIp: String): DiscoveredPrinter? {
        val headers = message.lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf(':')
                if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
            }
            .toMap()
        val st = headers["nt"] ?: headers["st"] ?: ""
        if (!st.contains("3dprinter", ignoreCase = true) && headers["devmodel.bambu.com"] == null) return null
        val serial = headers["usn"]?.takeIf { it.isNotBlank() } ?: return null
        // The packet's source address is what actually answered; Location is just text any LAN
        // host can fill in. Use Location only when the source is unknown and it is a bare IPv4.
        val location = headers["location"].orEmpty()
        val host = sourceIp.ifBlank { location.takeIf { IPV4.matches(it) }.orEmpty() }
        if (host.isBlank()) return null
        return DiscoveredPrinter(
            serial = serial,
            host = host,
            modelCode = headers["devmodel.bambu.com"].orEmpty(),
            name = headers["devname.bambu.com"].orEmpty().ifBlank { serial },
            connectMode = headers["devconnect.bambu.com"].orEmpty(),
            firmware = headers["devversion.bambu.com"].orEmpty(),
        )
    }
}
