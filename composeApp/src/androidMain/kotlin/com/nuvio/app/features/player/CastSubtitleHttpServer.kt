package com.nuvio.app.features.player

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The smallest HTTP/1.1 server the Cast receiver needs to fetch subtitle files from the phone.
 *
 * The receiver is a web page on the TV, so it loads side-loaded text tracks with a cross-origin
 * request: every response carries CORS headers and `OPTIONS` pre-flights are answered. Only
 * `GET`, `HEAD` and `OPTIONS` are served, each connection handles one request, and [handler]
 * decides what a path returns (null for 404). It is called on a worker thread and may block.
 */
internal class CastSubtitleHttpServer(
    private val bindAddress: InetAddress?,
    private val handler: (path: String) -> ByteArray?,
) {
    private val serverSocket = ServerSocket()
    private val workers: ExecutorService = Executors.newFixedThreadPool(WORKER_THREADS) { runnable ->
        Thread(runnable, "CastSubtitleHttp-${threadIds.incrementAndGet()}").apply { isDaemon = true }
    }
    @Volatile
    private var running = false

    val port: Int
        get() = serverSocket.localPort

    val isRunning: Boolean
        get() = running && !serverSocket.isClosed

    fun start() {
        if (running) return
        serverSocket.reuseAddress = true
        serverSocket.bind(InetSocketAddress(bindAddress, 0), BACKLOG)
        running = true
        Thread(::acceptLoop, "CastSubtitleHttp-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket.close() }
        workers.shutdownNow()
    }

    private fun acceptLoop() {
        while (running) {
            val socket = try {
                serverSocket.accept()
            } catch (_: SocketException) {
                break
            } catch (_: IOException) {
                continue
            }
            try {
                workers.execute { serve(socket) }
            } catch (_: RejectedExecutionException) {
                runCatching { socket.close() }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = SOCKET_TIMEOUT_MS
                val requestLine = readRequestHead(client.getInputStream().buffered()) ?: return
                val parts = requestLine.split(' ')
                val output = client.getOutputStream()
                if (parts.size < 2) {
                    writeResponse(output, 400, "Bad Request", null, includeBody = true)
                    return
                }
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?').substringBefore('#')
                when (method) {
                    "OPTIONS" -> writeResponse(output, 204, "No Content", null, includeBody = false)
                    "GET", "HEAD" -> {
                        val body = runCatching { handler(path) }.getOrNull()
                        if (body == null) {
                            writeResponse(output, 404, "Not Found", null, includeBody = method == "GET")
                        } else {
                            writeResponse(output, 200, "OK", body, includeBody = method == "GET")
                        }
                    }
                    else -> writeResponse(output, 405, "Method Not Allowed", null, includeBody = true)
                }
            } catch (_: IOException) {
                // The receiver went away mid-request; nothing to answer.
            }
        }
    }

    /** Reads the request head and returns its first line, or null when it is missing or too large. */
    private fun readRequestHead(input: InputStream): String? {
        val head = ByteArrayOutputStream(512)
        var previous = -1
        var beforePrevious = -1
        while (head.size() < MAX_REQUEST_HEAD_BYTES) {
            val next = input.read()
            if (next < 0) break
            head.write(next)
            // The head ends at its first blank line: "\r\n\r\n", or "\n\n" from lax clients.
            if (next == LF && (previous == LF || (previous == CR && beforePrevious == LF))) break
            beforePrevious = previous
            previous = next
        }
        val text = head.toString(Charsets.ISO_8859_1.name())
        val firstLine = text.substringBefore('\n').trimEnd('\r').trim()
        return firstLine.takeIf { it.isNotEmpty() }
    }

    private fun writeResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        body: ByteArray?,
        includeBody: Boolean,
    ) {
        val payload = body ?: if (status >= 400) reason.toByteArray(Charsets.UTF_8) else ByteArray(0)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            if (status != 204) {
                append("Content-Type: ")
                append(if (body != null) VTT_CONTENT_TYPE else "text/plain; charset=utf-8")
                append("\r\n")
                append("Content-Length: ").append(payload.size).append("\r\n")
            }
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("Access-Control-Max-Age: 600\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        if (includeBody && status != 204) output.write(payload)
        output.flush()
    }

    companion object {
        const val VTT_CONTENT_TYPE = "text/vtt; charset=utf-8"
        private const val WORKER_THREADS = 3
        private const val BACKLOG = 16
        private const val SOCKET_TIMEOUT_MS = 15_000
        private const val MAX_REQUEST_HEAD_BYTES = 16 * 1024
        private const val CR = 13 // '\r'
        private const val LF = 10 // '\n'
        private val threadIds = AtomicInteger()
    }
}
