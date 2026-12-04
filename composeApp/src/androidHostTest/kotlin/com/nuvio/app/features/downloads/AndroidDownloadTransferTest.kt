package com.nuvio.app.features.downloads

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidDownloadTransferTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun resumesPartialFileWithRangeAndValidator(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-10/11")
                .setHeader("ETag", "\"version-1\"").setBody(" world"))
            val directory = temporary.newFolder()
            File(directory, "video.mkv.part").writeText("hello")

            val output = transferAndroidDownload(downloadItem(server.url("/video").toString()), directory,
                "\"version-1\"", onHeaders = { _, _ -> }, onProgress = { _, _ -> })

            assertEquals("hello world", output.readText())
            val request = server.takeRequest()
            assertEquals("bytes=5-", request.getHeader("Range"))
            assertEquals("\"version-1\"", request.getHeader("If-Range"))
            assertEquals("identity", request.getHeader("Accept-Encoding"))
            assertEquals("Bearer test", request.getHeader("Authorization"))
        }
    }

    @Test
    fun ignoredRangeRestartsInsteadOfAppending(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("new file"))
            val directory = temporary.newFolder()
            File(directory, "video.mkv.part").writeText("old prefix")
            val output = transferAndroidDownload(downloadItem(server.url("/video").toString()), directory,
                null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            assertEquals("new file", output.readText())
        }
    }

    @Test
    fun unsatisfiedRangeRetriesFromZero(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(416))
            server.enqueue(MockResponse().setBody("replacement"))
            val directory = temporary.newFolder()
            File(directory, "video.mkv.part").writeText("old prefix")
            val output = transferAndroidDownload(downloadItem(server.url("/video").toString()), directory,
                null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            assertEquals("replacement", output.readText())
            assertEquals("bytes=10-", server.takeRequest().getHeader("Range"))
            assertNull(server.takeRequest().getHeader("Range"))
        }
    }

    @Test
    fun mismatchedRangeDoesNotCorruptThePartialFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 2-4/5").setBody("bad"))
            val directory = temporary.newFolder()
            val partial = File(directory, "video.mkv.part").apply { writeText("hello") }
            assertFailsWith<IOException> {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), directory,
                    null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            }
            assertEquals("hello", partial.readText())
        }
    }

    @Test
    fun truncatedResponseNeverBecomesCompletedFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdefghij").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            val directory = temporary.newFolder()
            assertFailsWith<IOException> {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), directory,
                    null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            }
            assertFalse(File(directory, "video.mkv").exists())
            assertTrue(File(directory, "video.mkv.part").length() < 10)
        }
    }

    @Test
    fun cancellationClosesBlockedSocketPromptlyAndKeepsPartialBytes(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdefghij").throttleBody(1, 10, TimeUnit.SECONDS))
            val directory = temporary.newFolder()
            val task = async(Dispatchers.Default) {
                transferAndroidDownload(downloadItem(server.url("/video").toString()), directory,
                    null, onHeaders = { _, _ -> }, onProgress = { _, _ -> })
            }
            withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) }
            withTimeout(5_000) {
                while (File(directory, "video.mkv.part").length() == 0L) delay(10)
            }
            withTimeout(2_000) { task.cancelAndJoin() }
            assertEquals(1L, File(directory, "video.mkv.part").length())
            assertFalse(File(directory, "video.mkv").exists())
        }
    }

    @Test
    fun retryPolicyDistinguishesTransientAndPermanentFailures() {
        assertTrue(shouldRetryAndroidDownload(IOException("connection lost"), 0))
        assertTrue(shouldRetryAndroidDownload(DownloadHttpException(503), 0))
        assertTrue(shouldRetryAndroidDownload(DownloadHttpException(429), 0))
        assertFalse(shouldRetryAndroidDownload(DownloadHttpException(403), 0))
        assertFalse(shouldRetryAndroidDownload(IOException("connection lost"), 4))
    }

    @Test
    fun hlsCancellationAbortsHangingSegmentHeadersPromptly(): Unit = runBlocking {
        MockWebServer().use { server ->
            val segmentRequested = CompletableDeferred<Unit>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/master.m3u8" -> MockResponse().setBody(
                        "#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n#EXT-X-ENDLIST\n",
                    )
                    "/seg0.ts" -> {
                        segmentRequested.complete(Unit)
                        MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val directory = temporary.newFolder()
            val item = downloadItem(server.url("/master.m3u8").toString()).copy(fileName = "episode.mp4")
            val task = async(Dispatchers.Default) {
                transferAndroidDownload(
                    item = item,
                    directory = directory,
                    validator = null,
                    onHeaders = { _, _ -> },
                    onProgress = { _, _ -> },
                )
            }
            withTimeout(5_000) { segmentRequested.await() }
            withTimeout(2_000) { task.cancelAndJoin() }
            assertFalse(File(directory, "episode.mp4").exists())
        }
    }

    @Test
    fun parallelHttpCancellationAbortsStalledMidBodyChunkPromptly(): Unit = runBlocking {
        MockWebServer().use { server ->
            val chunkRequested = CompletableDeferred<Unit>()
            val totalBytes = 4096L
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    chunkRequested.complete(Unit)
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader("Content-Range", "bytes 0-${totalBytes - 1}/$totalBytes")
                        .setBody("a".repeat(totalBytes.toInt()))
                        .throttleBody(1, 30, TimeUnit.SECONDS)
                }
            }
            val partial = File(temporary.newFolder(), "chunked.mkv.part")
            val task = async(Dispatchers.Default) {
                FileOutputStream(partial).use { output ->
                    ParallelHttpDownloader.downloadRemainingChunksParallel(
                        client = downloadHttpClient,
                        sourceUrl = server.url("/video.mkv").toString(),
                        headers = emptyMap(),
                        validator = null,
                        output = output,
                        startByte = 0L,
                        totalBytes = totalBytes,
                        onProgress = { _, _ -> },
                    )
                }
            }
            withTimeout(5_000) { chunkRequested.await() }
            delay(150)
            withTimeout(3_000) { task.cancelAndJoin() }
        }
    }

    @Test
    fun hlsCancellationAbortsStalledMidBodySegmentPromptly(): Unit = runBlocking {
        MockWebServer().use { server ->
            val segmentRequested = CompletableDeferred<Unit>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/master.m3u8" -> MockResponse().setBody(
                        "#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n#EXT-X-ENDLIST\n",
                    )
                    "/seg0.ts" -> {
                        segmentRequested.complete(Unit)
                        MockResponse()
                            .setBody("x".repeat(4096))
                            .throttleBody(1, 30, TimeUnit.SECONDS)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val directory = temporary.newFolder()
            val item = downloadItem(server.url("/master.m3u8").toString()).copy(fileName = "episode-midbody.mp4")
            val task = async(Dispatchers.Default) {
                transferAndroidDownload(
                    item = item,
                    directory = directory,
                    validator = null,
                    onHeaders = { _, _ -> },
                    onProgress = { _, _ -> },
                )
            }
            withTimeout(5_000) { segmentRequested.await() }
            delay(150)
            withTimeout(3_000) { task.cancelAndJoin() }
            assertFalse(File(directory, "episode-midbody.mp4").exists())
        }
    }
}

internal fun downloadItem(url: String = "https://example.com/video.mkv", id: String = "test-download") = DownloadItem(
    id = id,
    contentType = "movie",
    parentMetaId = "test-movie",
    parentMetaType = "movie",
    videoId = "test-movie",
    title = "Download test",
    streamTitle = "Test video",
    providerName = "Test",
    sourceUrl = url,
    sourceHeaders = mapOf("Authorization" to "Bearer test"),
    fileName = "video.mkv",
    status = DownloadStatus.Downloading,
    createdAtEpochMs = 1L,
    updatedAtEpochMs = 1L,
)
