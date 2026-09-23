package com.gululu.aamediamate.tesla

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.Semaphore

class TeslaWebServerTest {
    private lateinit var server: TeslaWebServer
    private lateinit var pairing: TeslaPairing
    private var port = 0
    private lateinit var base: String

    @Before fun start() {
        port = ServerSocket(0).use { it.localPort }
        base = "http://127.0.0.1:$port"
        pairing = TeslaPairing { System.nanoTime() / 1000000 }
        server = TeslaWebServer("127.0.0.1", port, pairing,
            { TeslaWebContent("{\"sequence\":1}", "track", 1, "[]", 2, byteArrayOf(1, 2)) },
            { "<!doctype html>".toByteArray() }, { 1234 }, Semaphore(2), {})
        server.start(2000, true)
    }

    @After fun stop() { server.stop() }

    @Test fun `local probe verifies a live server without pairing or opening a stream`() {
        assertTrue(TeslaConnectionProbe.reachable("127.0.0.1", port))
        assertEquals(0, server.clientCount)
        assertNotNull(pairing.pair(pairing.code))
        server.stop()
        assertFalse(TeslaConnectionProbe.reachable("127.0.0.1", port))
    }

    private fun get(path: String, token: String? = null): HttpURLConnection = (URL(base + path).openConnection() as HttpURLConnection).apply {
        connectTimeout = 2000; readTimeout = 2000
        token?.let { setRequestProperty("Cookie", "tesla_session=$it") }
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
                socket.getOutputStream().write(("GET /api/events HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nCookie: tesla_session=$token\r\n\r\n").toByteArray())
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

    @Test fun `pairing sets HttpOnly same site cookie and stale resources return not found`() {
        // HttpURLConnection suppresses Origin by default; a raw socket exercises the real browser request.
        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 2000
            val body = "code=${pairing.code}"
            socket.getOutputStream().write(("POST /api/pair HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: $base\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
            val response = socket.getInputStream().bufferedReader().readText()
            assertTrue(response, response.startsWith("HTTP/1.1 200"))
            assertTrue(response, response.contains("HttpOnly; SameSite=Strict"))
        }
        pairing.reset()
        val token = pairing.pair(pairing.code)!!
        get("/api/lyrics/old/1", token).let { assertEquals(404, it.responseCode); it.disconnect() }
    }
}
