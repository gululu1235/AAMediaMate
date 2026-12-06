package com.gululu.aamediamate.localhttp

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.Semaphore

class LocalHttpServerTest {
    private lateinit var server: LocalHttpServer
    private lateinit var pairing: LocalHttpPairing
    private var port = 0
    private lateinit var base: String

    @Before fun start() {
        port = ServerSocket(0).use { it.localPort }
        base = "http://127.0.0.1:$port"
        pairing = LocalHttpPairing({ System.nanoTime() / 1000000 })
        server = LocalHttpServer("0.0.0.0", port, pairing,
            { LocalHttpContent("{\"sequence\":1}", "track", 1, "[]", 2, byteArrayOf(1, 2)) },
            { "<!doctype html>".toByteArray() }, { 1234 }, Semaphore(2), {})
        server.start(2000, true)
    }

    @After fun stop() { server.stop() }

    @Test fun `local probe verifies a live server without pairing or opening a stream`() {
        assertTrue(LocalHttpConnectionProbe.reachable("127.0.0.1", port))
        assertEquals(0, server.clientCount)
        assertNotNull(pairing.pair(pairing.code))
        server.stop()
        assertFalse(LocalHttpConnectionProbe.reachable("127.0.0.1", port))
    }

    private fun get(path: String, token: String? = null): HttpURLConnection = (URL(base + path).openConnection() as HttpURLConnection).apply {
        connectTimeout = 2000; readTimeout = 2000
        token?.let { setRequestProperty("Cookie", "local_http_session=$it") }
    }

    @Test fun `all media routes require pairing while static page is accessible`() {
        get("/").let { assertEquals(200, it.responseCode); assertNotNull(it.getHeaderField("Content-Security-Policy")); it.disconnect() }
        listOf("/api/state", "/api/events", "/api/clock", "/api/lyrics/track/1", "/api/artwork/2").forEach { path ->
            get(path).let { assertEquals(path, 401, it.responseCode); it.disconnect() }
        }
    }

    @Test fun `paired client receives snapshots and live SSE frames`() {
        val token = pairing.pair(pairing.code)!!
        get("/api/state", token).let { assertEquals("{\"sequence\":1}", it.inputStream.bufferedReader().readText()); it.disconnect() }
        val events = get("/api/events", token)
        // Browsers advertise compression, unlike HttpURLConnection's default request.
        events.setRequestProperty("Accept-Encoding", "gzip, deflate, br")
        assertEquals(200, events.responseCode)
        assertNull(events.getHeaderField("Content-Encoding"))
        val reader = events.inputStream.bufferedReader()
        assertEquals("data: {\"sequence\":1}", reader.readLine())
        assertEquals("", reader.readLine())
        server.publish("{\"sequence\":2}")
        assertEquals("data: {\"sequence\":2}", reader.readLine())
        server.disconnectViewers()
        assertEquals(0, server.clientCount)
        events.disconnect()
        pairing.reset()
        get("/api/state", token).let { assertEquals(401, it.responseCode); it.disconnect() }
    }

    @Test fun `cross origin pairing is rejected`() {
        get("/api/pair").let {
            it.requestMethod = "POST"
            it.setRequestProperty("Origin", "http://unrelated.invalid")
            it.doOutput = true
            it.outputStream.use { output -> output.write("code=${pairing.code}".toByteArray()) }
            assertEquals(403, it.responseCode)
            it.disconnect()
        }
    }

    @Test fun `idle stream sends heartbeat before browser stale threshold`() {
        val token = pairing.pair(pairing.code)!!
        val events = get("/api/events", token).apply { readTimeout = 4500 }
        try {
            val reader = events.inputStream.bufferedReader()
            assertEquals("data: {\"sequence\":1}", reader.readLine())
            assertEquals("", reader.readLine())
            assertEquals("event: heartbeat", reader.readLine())
            assertEquals("data: {}", reader.readLine())
        } finally { events.disconnect() }
    }

    @Test fun `aborted streams release viewer slots for repeated reconnects`() {
        val token = pairing.pair(pairing.code)!!
        repeat(4) {
            java.net.Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 2000
                socket.getOutputStream().write(("GET /api/events HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nCookie: local_http_session=$token\r\n\r\n").toByteArray())
                val reader = socket.getInputStream().bufferedReader()
                assertTrue(reader.readLine().contains("200"))
                while (reader.readLine() != "data: {\"sequence\":1}") { /* Read through headers and chunk size. */ }
                socket.setSoLinger(true, 0)
            }
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4)
            while (server.clientCount != 0 && System.nanoTime() < deadline) {
                server.publish("{\"sequence\":2}")
                Thread.sleep(20)
            }
            assertEquals("Aborted stream must release its viewer slot", 0, server.clientCount)
        }
    }

    @Test fun `pairing sets long lived HttpOnly same site cookie and stale resources return not found`() {
        // HttpURLConnection suppresses Origin by default; a raw socket exercises the real browser request.
        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 2000
            val body = "code=${pairing.code}"
            socket.getOutputStream().write(("POST /api/pair HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: $base\r\nUser-Agent: Mozilla/5.0 Tesla/2026\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
            val response = socket.getInputStream().bufferedReader().readText()
            assertTrue(response, response.startsWith("HTTP/1.1 200"))
            assertTrue(response, response.contains("HttpOnly; SameSite=Strict; Max-Age=31536000"))
        }
        assertEquals("Tesla Browser", pairing.rememberedDevices().single().name)
        pairing.reset()
        val token = pairing.pair(pairing.code)!!
        get("/api/lyrics/old/1", token).let { assertEquals(404, it.responseCode); it.disconnect() }
    }

    @Test fun `disconnectRevokedViewers closes only forgotten device stream`() {
        val tokenA = pairing.pair(pairing.code, "Mozilla/5.0 Tesla/2026")!!
        pairing.refreshCode()
        val tokenB = pairing.pair(pairing.code, "Mozilla/5.0 Chrome/130.0")!!
        val streamA = get("/api/events", tokenA)
        val streamB = get("/api/events", tokenB)
        try {
            val readerA = streamA.inputStream.bufferedReader()
            val readerB = streamB.inputStream.bufferedReader()
            assertEquals("data: {\"sequence\":1}", readerA.readLine())
            assertEquals("data: {\"sequence\":1}", readerB.readLine())
            assertEquals(2, server.clientCount)

            val deviceA = pairing.rememberedDevices().first { it.name == "Tesla Browser" }
            assertTrue(pairing.forgetDevice(deviceA.id))
            server.disconnectRevokedViewers()
            assertEquals(1, server.clientCount)

            server.publish("{\"sequence\":2}")
            assertEquals("", readerB.readLine())
            assertEquals("data: {\"sequence\":2}", readerB.readLine())
        } finally {
            streamA.disconnect()
            streamB.disconnect()
        }
    }

    // Connect to the real listener but retain the browser's authority, as router DNAT does.
    private fun routerRequest(
        path: String,
        host: String? = "198.51.100.10:$port",
        origin: String? = null,
        cookie: String? = null,
        body: String? = null
    ): String = java.net.Socket("127.0.0.1", port).use { socket ->
        socket.soTimeout = 2000
        val request = buildString {
            append("${if (body == null) "GET" else "POST"} $path HTTP/1.1\r\n")
            host?.let { append("Host: $it\r\n") }
            append("Connection: close\r\n")
            origin?.let { append("Origin: $it\r\n") }
            cookie?.let { append("Cookie: $it\r\n") }
            body?.let {
                append("Content-Type: application/x-www-form-urlencoded\r\n")
                append("Content-Length: ${it.toByteArray(Charsets.UTF_8).size}\r\n")
            }
            append("\r\n")
            body?.let { append(it) }
        }
        socket.getOutputStream().write(request.toByteArray(Charsets.UTF_8))
        socket.getInputStream().bufferedReader().readText()
    }

    @Test fun `router entry serves static assets but requires pairing for every media route`() {
        assertRouterAccess("198.51.100.10:$port")
    }

    @Test fun `local hostname serves static assets but requires pairing for every media route`() {
        assertRouterAccess("phone.abc:$port")
    }

    private fun assertRouterAccess(authority: String) {
        listOf("/", "/app.js", "/timeline.js", "/style.css", "/fonts/NotoSansCJKsc-Regular.otf", "/fonts/OFL.txt").forEach { path ->
            val response = routerRequest(path, host = authority)
            assertTrue(response, response.startsWith("HTTP/1.1 200"))
            assertTrue(response, response.contains("connect-src 'self'"))
            assertTrue(response, response.contains("form-action 'self'"))
        }
        listOf("/api/state", "/api/events", "/api/clock", "/api/lyrics/track/1", "/api/artwork/2").forEach { path ->
            val response = routerRequest(path, host = authority)
            assertTrue(response, response.startsWith("HTTP/1.1 401"))
        }
        assertTrue(routerRequest("/api/state", host = authority, cookie = "local_http_session=invalid").startsWith("HTTP/1.1 401"))
    }

    @Test fun `router entry pairs with a host only cookie and streams authenticated media`() {
        assertRouterPairingAndMedia("198.51.100.10:$port")
    }

    @Test fun `local hostname pairs with a host only cookie and streams authenticated media`() {
        assertRouterPairingAndMedia("phone.abc:$port")
    }

    @Test fun `custom router hostname and translated port support paired media`() {
        val authority = "my-music.example:${if (port == 8080) 8081 else 8080}"
        assertRouterAccess(authority)
        assertRouterPairingAndMedia(authority)
    }

    @Test fun `default external HTTP port supports paired media without an explicit port`() {
        assertRouterPairingAndMedia("music.home.arpa")
    }

    @Test fun `explicit default port and hostname case use the browser serialized origin`() {
        assertRouterPairingAndMedia("Music.Home.Arpa:80", "http://music.home.arpa")
    }

    private fun assertRouterPairingAndMedia(authority: String, origin: String = "http://$authority") {
        val response = routerRequest("/api/pair", host = authority, origin = origin, body = "code=${pairing.code}")
        assertTrue(response, response.startsWith("HTTP/1.1 200"))
        val setCookie = response.lineSequence().first { it.startsWith("Set-Cookie:", ignoreCase = true) }
        assertTrue(setCookie, setCookie.contains("Path=/; HttpOnly; SameSite=Strict"))
        assertFalse(setCookie, setCookie.contains("Domain=", ignoreCase = true))
        val cookie = setCookie.substringAfter(':').trim().substringBefore(';')
        mapOf("/api/state" to "{\"sequence\":1}", "/api/clock" to "{\"elapsedMs\":1234}",
            "/api/lyrics/track/1" to "[]").forEach { (path, expected) ->
            val resource = routerRequest(path, host = authority, origin = origin, cookie = cookie)
            assertTrue(resource, resource.startsWith("HTTP/1.1 200"))
            assertEquals(expected, resource.substringAfter("\r\n\r\n"))
        }
        val artwork = routerRequest("/api/artwork/2", host = authority, origin = origin, cookie = cookie)
        assertTrue(artwork, artwork.startsWith("HTTP/1.1 200"))
        assertEquals("\u0001\u0002", artwork.substringAfter("\r\n\r\n"))

        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3000
            socket.getOutputStream().write(("GET /api/events HTTP/1.1\r\nHost: $authority\r\n" +
                "Origin: $origin\r\nCookie: $cookie\r\nAccept-Encoding: gzip\r\n\r\n").toByteArray())
            val reader = socket.getInputStream().bufferedReader()
            assertTrue(reader.readLine().startsWith("HTTP/1.1 200"))
            val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
            assertTrue(headers.any { it.contains("text/event-stream") })
            assertFalse(headers.any { it.startsWith("Content-Encoding:", ignoreCase = true) })
            fun nextData(): String? = generateSequence { reader.readLine() }.firstOrNull { it.startsWith("data:") }
            assertEquals("data: {\"sequence\":1}", nextData())
            server.publish("{\"sequence\":2}")
            assertEquals("data: {\"sequence\":2}", nextData())
            server.disconnectViewers()
        }
        pairing.reset()
        assertTrue(routerRequest("/api/state", host = authority, cookie = cookie).startsWith("HTTP/1.1 401"))
    }

    @Test fun `router entry rejects malformed authorities but accepts arbitrary hosts and ports`() {
        listOf(null, "", "phone.abc:0", "phone.abc:65536", "phone.abc:-1", "phone.abc:",
            "phone.abc:abc", "phone.abc:80,other.example:80", "198.51.100.10:0$port", "198.51.100.10:$port/",
            "198.51.100.10:$port?x", "198.51.100.10:$port#x", "user@198.51.100.10:$port",
            "phone.abc:$port?x",
            "phone.abc:$port#x", "user@phone.abc:$port").forEach { host ->
            val response = routerRequest("/", host = host)
            assertTrue(response, response.startsWith("HTTP/1.1 403"))
            assertTrue(response, response.endsWith("Invalid host"))
        }
        listOf("127.0.0.1:$port", "localhost:$port", "127-0-0-1.sslip.io:$port", "tesla.lan:$port",
            "other.lan:8080", "198.51.100.11:80", "phone.abc", "unregistered.invalid:12345").forEach { host ->
            assertTrue(routerRequest("/", host = host).startsWith("HTTP/1.1 200"))
        }
    }

    @Test fun `router entry rejects missing or mismatched pairing origins and invalid codes`() {
        val origins = listOf(null, "http://unrelated.invalid", base, "https://198.51.100.10:$port",
            "http://198.51.100.10:${port + 1}", "null")
        origins.forEach { origin ->
            val response = routerRequest("/api/pair", origin = origin, body = "code=${pairing.code}")
            assertTrue(response, response.startsWith("HTTP/1.1 403"))
            assertFalse(response, response.contains("Set-Cookie:", ignoreCase = true))
        }
        val denied = routerRequest("/api/pair", origin = "http://198.51.100.10:$port", body = "code=wrong")
        assertTrue(denied, denied.startsWith("HTTP/1.1 403"))
        val cookie = "local_http_session=${pairing.pair(pairing.code)!!}"
        val crossOrigin = routerRequest("/api/state", origin = base, cookie = cookie)
        assertTrue(crossOrigin, crossOrigin.startsWith("HTTP/1.1 403"))
    }

    @Test fun `allowed router aliases cannot substitute each others origin`() {
        val cookie = "local_http_session=${pairing.pair(pairing.code)!!}"
        pairing.refreshCode()
        listOf("phone.abc" to "198.51.100.10", "198.51.100.10" to "phone.abc").forEach { (host, other) ->
            val origins = listOf("http://$other:$port", base, "https://$host:$port",
                "http://$host:${port + 1}", "http://unrelated.invalid", "null")
            origins.forEach { origin ->
                val response = routerRequest("/api/pair", host = "$host:$port", origin = origin, body = "code=${pairing.code}")
                assertTrue(response, response.startsWith("HTTP/1.1 403"))
                assertFalse(response, response.contains("Set-Cookie:", ignoreCase = true))
                listOf("/api/state", "/api/events", "/api/lyrics/track/1", "/api/artwork/2").forEach { path ->
                    val resource = routerRequest(path, host = "$host:$port", origin = origin, cookie = cookie)
                    assertTrue(resource, resource.startsWith("HTTP/1.1 403"))
                    assertTrue(resource, resource.endsWith("Invalid origin"))
                }
            }
            val missingOrigin = routerRequest("/api/pair", host = "$host:$port", body = "code=${pairing.code}")
            assertTrue(missingOrigin, missingOrigin.startsWith("HTTP/1.1 403"))
        }
    }
}
