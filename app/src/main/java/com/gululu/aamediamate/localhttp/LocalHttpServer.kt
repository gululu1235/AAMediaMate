package com.gululu.aamediamate.localhttp

import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Paired, read-only HTTP endpoint. Browser authorities are independent of the bind address. */
internal class LocalHttpServer(
    private val address: String,
    private val portNumber: Int,
    private val pairing: LocalHttpPairing,
    private val content: () -> LocalHttpContent,
    private val asset: (String) -> ByteArray,
    private val now: () -> Long,
    private val streamsAvailable: Semaphore,
    private val onClientsChanged: () -> Unit,
    private val onConnectionEvent: (String, String) -> Unit = { _, _ -> }
) : NanoHTTPD(address, portNumber) {
    private val streams = ConcurrentHashMap.newKeySet<EventStream>()
    private val runner = LimitedRunner()
    private val connectionAddress = ThreadLocal<String>()
    val clientCount: Int get() = streams.size

    init {
        setAsyncRunner(runner)
        setServerSocketFactory {
            object : ServerSocket() {
                override fun accept(): Socket = super.accept().also { socket ->
                    val peer = socket.inetAddress.hostAddress.orEmpty()
                    if (socket.inetAddress.isLoopbackAddress.not() && peer != socket.localAddress.hostAddress) {
                        onConnectionEvent("Local HTTP TCP connection accepted", socket.localAddress.hostAddress.orEmpty())
                    }
                }
            }
        }
    }

    override fun createClientHandler(socket: Socket, inputStream: InputStream): ClientHandler =
        object : ClientHandler(inputStream, socket) {
            override fun run() {
                connectionAddress.set(socket.localAddress.hostAddress.orEmpty())
                try { super.run() } finally { connectionAddress.remove() }
            }
        }

    private fun connectionEvent(event: String) = onConnectionEvent(event, connectionAddress.get() ?: address)

    // NanoHTTPD's gzip encoder buffers until the response ends; SSE never ends.
    override fun useGzipWhenAccepted(response: Response): Boolean =
        response.mimeType != "text/event-stream" && super.useGzipWhenAccepted(response)

    override fun serve(session: IHTTPSession): Response = try {
        serveChecked(session).apply {
            addHeader("Cache-Control", if (mimeType == "font/otf") "private, max-age=86400" else "no-store")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("Referrer-Policy", "no-referrer")
            addHeader("Content-Security-Policy", "default-src 'self'; img-src 'self'; style-src 'self'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
        }
    } catch (_: Exception) { text(Response.Status.BAD_REQUEST, "Invalid request") }

    private fun serveChecked(session: IHTTPSession): Response {
        val expectedOrigin = httpOrigin(session.headers["host"])
            ?: return text(Response.Status.FORBIDDEN, "Invalid host")
        val origin = session.headers["origin"]
        if (origin != null && origin != expectedOrigin) return text(Response.Status.FORBIDDEN, "Invalid origin")
        if (session.method != Method.GET && session.method != Method.POST) return text(Response.Status.METHOD_NOT_ALLOWED, "GET or POST required")
        val path = session.uri
        if (session.method == Method.GET && path in ASSETS) {
            if (path == "/") connectionEvent("Local HTTP page requested")
            val (name, mime) = ASSETS.getValue(path)
            return bytes(Response.Status.OK, mime, asset(name))
        }
        if (path == "/api/pair" && session.method == Method.POST) {
            if (origin == null || session.headers.containsKey("transfer-encoding")) return text(Response.Status.FORBIDDEN, "Same-origin pairing required")
            val length = session.headers["content-length"]?.toIntOrNull()
            if (length == null || length !in 1..128 || session.headers["content-type"]?.startsWith("application/x-www-form-urlencoded") != true) {
                return text(Response.Status.BAD_REQUEST, "Invalid pairing body")
            }
            session.parseBody(mutableMapOf())
            val token = pairing.pair(
                session.parameters["code"]?.singleOrNull().orEmpty(),
                session.headers["user-agent"]
            ) ?: return text(Response.Status.FORBIDDEN, "Pairing code expired or incorrect; reset it on the phone")
            connectionEvent("Local HTTP browser paired")
            return json("{\"paired\":true}").apply {
                addHeader("Set-Cookie", "local_http_session=$token; Path=/; HttpOnly; SameSite=Strict; Max-Age=31536000")
            }
        }
        val token = session.headers["cookie"]?.split(';')?.map { it.trim() }
            ?.firstOrNull { it.startsWith("local_http_session=") }?.substringAfter('=')
        if (!pairing.accepts(token)) return text(Response.Status.UNAUTHORIZED, "Pair on the phone first")
        if (session.method != Method.GET) return text(Response.Status.METHOD_NOT_ALLOWED, "Read-only endpoint")
        val current = content()
        return when (path) {
            "/api/state" -> json(current.state)
            "/api/clock" -> json("{\"elapsedMs\":${now()}}")
            "/api/events" -> {
                if (!streamsAvailable.tryAcquire()) return text(Response.Status.SERVICE_UNAVAILABLE, "Too many viewers")
                val stream = EventStream(token!!, connectionAddress.get() ?: address)
                streams.add(stream)
                stream.offer(current.state)
                onClientsChanged()
                connectionEvent("Local HTTP event stream opened")
                object : Response(Response.Status.OK, "text/event-stream", stream, -1) {
                    override fun send(outputStream: OutputStream) {
                        // NanoHTTPD skips closing data when a socket write fails.
                        try { super.send(outputStream) } finally { stream.close() }
                    }
                }.apply {
                    addHeader("X-Accel-Buffering", "no")
                    setKeepAlive(false)
                }
            }
            "/api/lyrics/${current.trackId}/${current.lyricsRevision}" -> json(current.lyrics)
            "/api/artwork/${current.artworkRevision}" -> {
                val data = current.artwork ?: return text(Response.Status.NOT_FOUND, "No artwork")
                val etag = "\"${current.artworkRevision}\""
                if (session.headers["if-none-match"] == etag) text(Response.Status.NOT_MODIFIED, "")
                else bytes(Response.Status.OK, "image/jpeg", data).apply { addHeader("ETag", etag) }
            }
            else -> text(Response.Status.NOT_FOUND, "Not found")
        }
    }

    // Parse syntax only: no DNS lookup, host allowlist, or comparison with the listening port.
    private fun httpOrigin(host: String?): String? {
        if (host.isNullOrEmpty()) return null
        return runCatching {
            val parsed = URI("http://$host")
            val name = parsed.host ?: return null
            val port = parsed.port
            if (port != -1 && port !in 1..65535) return null
            val authority = name + if (port == -1) "" else ":$port"
            if (host != authority) return null
            "http://${name.lowercase(Locale.ROOT)}" + if (port == -1 || port == 80) "" else ":$port"
        }.getOrNull()
    }

    fun publish(state: String) { streams.forEach { it.offer(state) } }
    fun disconnectViewers() { streams.toList().forEach { it.close() } }
    fun disconnectRevokedViewers() { streams.toList().forEach { if (!it.isAuthorized()) it.close() } }
    override fun stop() { disconnectViewers(); super.stop(); runner.shutdown() }

    private fun text(status: Response.Status, body: String) = newFixedLengthResponse(status, "text/plain; charset=utf-8", body)
    private fun json(body: String) = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", body)
    private fun bytes(status: Response.Status, mime: String, data: ByteArray) = newFixedLengthResponse(status, mime, ByteArrayInputStream(data), data.size.toLong())

    private inner class EventStream(private val token: String, private val localAddress: String) : InputStream() {
        private val pending = ArrayBlockingQueue<String>(1)
        private val closed = AtomicBoolean(false)
        private var frame = ByteArray(0)
        private var offset = 0

        fun isAuthorized(): Boolean = pairing.accepts(token)
        @Synchronized fun offer(state: String) { pending.poll(); pending.offer(state) }
        override fun read(): Int {
            val byte = ByteArray(1)
            return if (read(byte, 0, 1) < 0) -1 else byte[0].toInt() and 255
        }
        override fun read(buffer: ByteArray, start: Int, length: Int): Int {
            if (length == 0) return 0
            if (closed.get() || !pairing.accepts(token)) { close(); return -1 }
            if (offset >= frame.size) {
                val state = try { pending.poll(2, TimeUnit.SECONDS) } catch (_: InterruptedException) { close(); return -1 }
                if (closed.get() || !pairing.accepts(token)) { close(); return -1 }
                frame = (if (state == null) "event: heartbeat\ndata: {}\n\n" else "data: $state\n\n").toByteArray(Charsets.UTF_8)
                offset = 0
            }
            val count = minOf(length, frame.size - offset)
            frame.copyInto(buffer, start, offset, offset + count)
            offset += count
            return count
        }
        override fun close() {
            if (closed.compareAndSet(false, true)) {
                pending.offer("")
                streams.remove(this)
                streamsAvailable.release()
                onClientsChanged()
                onConnectionEvent("Local HTTP event stream closed", localAddress)
            }
        }
    }

    private class LimitedRunner : AsyncRunner {
        private val active = ConcurrentHashMap.newKeySet<ClientHandler>()
        private val capacity = Semaphore(12)
        private val executor = Executors.newFixedThreadPool(12) { task -> Thread(task, "LocalHttpServer").apply { isDaemon = true } }
        override fun exec(clientHandler: ClientHandler) {
            if (!capacity.tryAcquire()) { clientHandler.close(); return }
            active.add(clientHandler)
            try { executor.execute { try { clientHandler.run() } finally { if (active.remove(clientHandler)) capacity.release() } } }
            catch (_: java.util.concurrent.RejectedExecutionException) { clientHandler.close(); if (active.remove(clientHandler)) capacity.release() }
        }
        override fun closed(clientHandler: ClientHandler) { /* Capacity is released when the worker exits. */ }
        override fun closeAll() { active.toList().forEach { it.close() } }
        fun shutdown() { executor.shutdownNow() }
    }

    companion object {
        private val ASSETS = mapOf(
            "/" to ("index.html" to "text/html; charset=utf-8"),
            "/app.js" to ("app.js" to "text/javascript; charset=utf-8"),
            "/timeline.js" to ("timeline.js" to "text/javascript; charset=utf-8"),
            "/style.css" to ("style.css" to "text/css; charset=utf-8"),
            "/fonts/NotoSansCJKsc-Regular.otf" to ("fonts/NotoSansCJKsc-Regular.otf" to "font/otf"),
            "/fonts/OFL.txt" to ("fonts/OFL.txt" to "text/plain; charset=utf-8")
        )
    }
}
