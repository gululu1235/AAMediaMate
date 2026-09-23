package com.gululu.aamediamate.tesla

import java.net.InetSocketAddress
import java.net.Socket

/** Local-only transport diagnostics. Never authenticates, fetches music, or resolves DNS. */
internal object TeslaConnectionProbe {
    fun reachable(address: String, port: Int): Boolean {
        require(address == "127.0.0.1" || address == TeslaVirtualAddress.ADDRESS)
        return runCatching {
            Socket().use { socket ->
                socket.soTimeout = 1500
                socket.connect(InetSocketAddress(address, port), 1500)
                socket.getOutputStream().write(
                    "GET /api/clock HTTP/1.1\r\nHost: $address:$port\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII)
                )
                // Paired APIs must reject this unauthenticated probe. A redirect/other server is not success.
                val line = socket.getInputStream().bufferedReader(Charsets.US_ASCII).readLine().orEmpty()
                line.startsWith("HTTP/1.1 401 ")
            }
        }.getOrDefault(false)
    }

    fun isTargetSyn(packet: ByteArray, length: Int, port: Int): Boolean {
        if (length < 40 || length > packet.size || (packet[0].toInt() and 0xf0) != 0x40) return false
        val header = (packet[0].toInt() and 15) * 4
        if (header < 20 || header + 20 > length || packet[9].toInt() != 6) return false
        val total = u16(packet, 2)
        if (total > length || total < header + 20 || u16(packet, 6) and 0x3fff != 0) return false
        val tcpHeader = ((packet[header + 12].toInt() and 0xf0) ushr 4) * 4
        if (tcpHeader < 20 || header + tcpHeader > total) return false
        val target = listOf(100, 127, 77, 1)
        if (target.indices.any { (packet[16 + it].toInt() and 255) != target[it] }) return false
        return u16(packet, header + 2) == port && (packet[header + 13].toInt() and 0x12) == 0x02
    }

    private fun u16(bytes: ByteArray, at: Int) = ((bytes[at].toInt() and 255) shl 8) or (bytes[at + 1].toInt() and 255)
}
