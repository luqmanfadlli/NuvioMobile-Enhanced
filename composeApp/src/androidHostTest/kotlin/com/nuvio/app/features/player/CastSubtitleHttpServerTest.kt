package com.nuvio.app.features.player

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CastSubtitleHttpServerTest {
    private val body = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHéllo\n\n".toByteArray(Charsets.UTF_8)
    private val requestedPaths = mutableListOf<String>()
    private lateinit var server: CastSubtitleHttpServer

    @BeforeTest
    fun startServer() {
        server = CastSubtitleHttpServer(InetAddress.getLoopbackAddress()) { path ->
            synchronized(requestedPaths) { requestedPaths += path }
            if (path == "/token/1/d0-r0-s0.vtt") body else null
        }
        server.start()
    }

    @AfterTest
    fun stopServer() {
        server.stop()
    }

    private fun open(path: String, method: String = "GET"): HttpURLConnection =
        (URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Origin", "https://www.gstatic.com")
            connectTimeout = 5_000
            readTimeout = 5_000
        }

    @Test
    fun getServesTheFileWithCorsHeaders() {
        val connection = open("/token/1/d0-r0-s0.vtt?cache=1")

        assertEquals(200, connection.responseCode)
        assertEquals("text/vtt; charset=utf-8", connection.getHeaderField("Content-Type"))
        assertEquals("*", connection.getHeaderField("Access-Control-Allow-Origin"))
        assertEquals(body.size.toString(), connection.getHeaderField("Content-Length"))
        assertEquals(body.toList(), connection.inputStream.use { it.readBytes() }.toList())
        assertEquals(listOf("/token/1/d0-r0-s0.vtt"), synchronized(requestedPaths) { requestedPaths.toList() })
    }

    @Test
    fun headAnswersWithoutABody() {
        val connection = open("/token/1/d0-r0-s0.vtt", method = "HEAD")

        assertEquals(200, connection.responseCode)
        assertEquals(body.size.toString(), connection.getHeaderField("Content-Length"))
        assertEquals(0, connection.inputStream.use { it.readBytes() }.size)
    }

    @Test
    fun preflightIsAllowed() {
        val connection = open("/token/1/d0-r0-s0.vtt", method = "OPTIONS")

        assertEquals(204, connection.responseCode)
        assertEquals("*", connection.getHeaderField("Access-Control-Allow-Origin"))
        assertTrue(connection.getHeaderField("Access-Control-Allow-Methods").contains("GET"))
    }

    @Test
    fun unknownPathsAreNotFound() {
        val connection = open("/wrong/1/d0-r0-s0.vtt")

        assertEquals(404, connection.responseCode)
        assertEquals("*", connection.getHeaderField("Access-Control-Allow-Origin"))
    }

    @Test
    fun otherMethodsAreRejected() {
        val connection = open("/token/1/d0-r0-s0.vtt", method = "POST")

        assertEquals(405, connection.responseCode)
    }

    @Test
    fun requestsEndingInBareNewlinesAreServed() {
        Socket(InetAddress.getLoopbackAddress(), server.port).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().write("GET /token/1/d0-r0-s0.vtt HTTP/1.0\n\n".toByteArray(Charsets.ISO_8859_1))
            val response = socket.getInputStream().readBytes().toString(Charsets.UTF_8)

            assertTrue(response.startsWith("HTTP/1.1 200 OK\r\n"), response)
            assertTrue(response.endsWith(body.toString(Charsets.UTF_8)), response)
        }
    }
}
