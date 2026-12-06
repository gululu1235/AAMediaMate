package com.gululu.aamediamate.localhttp

import java.net.InetSocketAddress
import java.net.Socket

/** Local-only transport diagnostics. Never authenticates, fetches music, or resolves DNS. */
internal object LocalHttpConnectionProbe {
    fun reachable(address: String, port: Int): Boolean {
        require(address == "127.0.0.1")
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

}
