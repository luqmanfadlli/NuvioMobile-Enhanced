package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamClientResolve
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSourcePrefillSelector
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BatchDownloadsOrderingTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun installedAddonOrderBeatsDirectDebridJump() {
        val aioGroup = AddonStreamGroup(
            addonName = "AIOStreams",
            addonId = "addon:aiostreams",
            streams = listOf(
                StreamItem(
                    name = "AIO #1",
                    url = "https://cdn.example.com/aio1.mkv",
                    addonName = "AIOStreams",
                    addonId = "addon:aiostreams",
                ),
            ),
        )
        val secondAddonWithClientResolve = AddonStreamGroup(
            addonName = "Torrentio",
            addonId = "addon:torrentio",
            streams = listOf(
                StreamItem(
                    name = "Torrentio #1",
                    addonName = "Torrentio",
                    addonId = "addon:torrentio",
                    clientResolve = StreamClientResolve(
                        service = "realdebrid",
                        infoHash = "0123456789abcdef0123456789abcdef01234567",
                    ),
                ),
            ),
        )
        val ordered = StreamAutoPlaySelector.orderAddonStreams(
            groups = listOf(secondAddonWithClientResolve, aioGroup),
            installedOrder = listOf("AIOStreams", "Torrentio"),
        )
        assertEquals(listOf("AIOStreams", "Torrentio"), ordered.map { it.addonName })
    }

    @Test
    fun hlsPlaylistAndChunkRangeHelpersBehaveCorrectly() {
        assertTrue("https://cdn.example.com/master.m3u8?token=abc".isSupportedDownloadUrl(allowHls = true))
        assertFalse("https://cdn.example.com/master.m3u8?token=abc".isSupportedDownloadUrl(allowHls = false))
        assertTrue("https://cdn.example.com/master.m3u8?token=abc".isHlsDownloadUrl())
        assertFalse("https://cdn.example.com/video.mkv".isHlsDownloadUrl())

        val ranges = buildChunkRanges(startByte = 0L, totalBytes = 25L, chunkSize = 10L)
        assertEquals(listOf(0L to 9L, 10L to 19L, 20L to 24L), ranges)

        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=9000000,BANDWIDTH=1500000,RESOLUTION=1280x720
            low/index.m3u8
            #EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=4000000,BANDWIDTH=4500000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()
        assertEquals(
            "https://cdn.example.com/hls/high/index.m3u8",
            pickBestHlsMasterVariantUrl(master, "https://cdn.example.com/hls/master.m3u8"),
        )

        val media = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:10
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x00000000000000000000000000000001
            #EXTINF:4.0,
            seg0.ts
            #EXTINF:4.0,
            seg1.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = parseHlsMediaPlaylist(media, "https://cdn.example.com/hls/high/index.m3u8")
        assertEquals("https://cdn.example.com/hls/high/init.mp4", parsed.initMapUrl)
        assertEquals(2, parsed.segments.size)
        assertEquals(10L, parsed.segments[0].mediaSequence)
        assertEquals("AES-128", parsed.segments[0].encryption?.method)
    }

    @Test
    fun hlsRejectsDemuxedAudioLiveAndByterangePlaylists() {
        val demuxedMaster = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",URI="audio/index.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,AUDIO="audio"
            video/index.m3u8
        """.trimIndent()
        assertFailsWith<IOException> {
            pickBestHlsMasterVariantUrl(demuxedMaster, "https://cdn.example.com/master.m3u8")
        }

        val liveMedia = """
            #EXTM3U
            #EXTINF:4.0,
            seg0.ts
        """.trimIndent()
        assertFailsWith<IOException> {
            parseHlsMediaPlaylist(liveMedia, "https://cdn.example.com/live.m3u8")
        }

        val byteRangeMedia = """
            #EXTM3U
            #EXT-X-BYTERANGE:1000@0
            #EXTINF:4.0,
            main.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        assertFailsWith<IOException> {
            parseHlsMediaPlaylist(byteRangeMedia, "https://cdn.example.com/byterange.m3u8")
        }
    }

    @Test
    fun hlsTransferDownloadsSegmentsInOrderAndResumesWithoutDuplicating(): Unit = runBlocking {
        MockWebServer().use { server ->
            val seg0 = ByteArray(256) { 0x11 }
            val seg1 = ByteArray(256) { 0x22 }
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/master.m3u8" -> MockResponse().setBody(
                        "#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n#EXTINF:4.0,\nseg1.ts\n#EXT-X-ENDLIST\n",
                    )
                    "/seg0.ts" -> MockResponse().setBody(okio.Buffer().write(seg0))
                    "/seg1.ts" -> MockResponse().setBody(okio.Buffer().write(seg1))
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val directory = temporary.newFolder()
            val checkpointDir = temporary.newFolder()
            val partial = File(directory, "episode.mp4.part")
            partial.writeBytes(seg0 + ByteArray(64) { 0x7F })
            HlsSegmentDownloader.hlsCheckpointFileFor(checkpointDir, "episode.mp4")
                .writeText("1:256")

            val item = downloadItem(server.url("/master.m3u8").toString()).copy(fileName = "episode.mp4")
            val output = transferAndroidDownload(
                item = item,
                directory = directory,
                validator = null,
                checkpointDir = checkpointDir,
                onHeaders = { _, _ -> },
                onProgress = { _, _ -> },
            )
            val bytes = output.readBytes()
            assertEquals(512, bytes.size)
            assertTrue(bytes.copyOfRange(0, 256).contentEquals(seg0))
            assertTrue(bytes.copyOfRange(256, 512).contentEquals(seg1))
            assertFalse(HlsSegmentDownloader.hlsCheckpointFileFor(checkpointDir, "episode.mp4").exists())
        }
    }

    @Test
    fun parallelChunkDownloadSupports206AndFallsBackOnRangeRejection(): Unit = runBlocking {
        MockWebServer().use { server ->
            val payload = ByteArray(9 * 1024 * 1024) { index -> (index % 251).toByte() }
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range") ?: return MockResponse().setResponseCode(200)
                    val match = Regex("bytes=(\\d+)-(\\d*)").matchEntire(range) ?: return MockResponse().setResponseCode(400)
                    val start = match.groupValues[1].toInt()
                    val end = match.groupValues[2].toIntOrNull() ?: (payload.size - 1)
                    val slice = payload.copyOfRange(start, end + 1)
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader("Content-Range", "bytes $start-$end/${payload.size}")
                        .setBody(okio.Buffer().write(slice))
                }
            }

            val dest = File(temporary.newFolder(), "parallel.bin")
            dest.outputStream().use { out ->
                ParallelHttpDownloader.downloadRemainingChunksParallel(
                    client = OkHttpClient(),
                    sourceUrl = server.url("/file.bin").toString(),
                    headers = emptyMap(),
                    validator = null,
                    output = out,
                    startByte = 0L,
                    totalBytes = payload.size.toLong(),
                    onProgress = { _, _ -> },
                )
            }
            assertTrue(dest.readBytes().contentEquals(payload))
        }

        MockWebServer().use { server ->
            val calls = AtomicInteger(0)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return if (calls.incrementAndGet() == 1) {
                        MockResponse().setResponseCode(429)
                    } else {
                        MockResponse().setResponseCode(200)
                    }
                }
            }
            val dest = File(temporary.newFolder(), "rejected.bin")
            dest.outputStream().use { out ->
                assertFailsWith<ParallelChunkFallbackException> {
                    ParallelHttpDownloader.downloadRemainingChunksParallel(
                        client = OkHttpClient(),
                        sourceUrl = server.url("/file.bin").toString(),
                        headers = emptyMap(),
                        validator = null,
                        output = out,
                        startByte = 0L,
                        totalBytes = (8 * 1024 * 1024).toLong(),
                        onProgress = { _, _ -> },
                    )
                }
            }
        }
    }

    @Test
    fun storeBeginPreservesRotatedMirrorStateAcrossRestart() {
        val storeDir = temporary.newFolder()
        val store = AndroidDownloadStore(storeDir)
        val initial = downloadItem(url = "https://mirror1.example/file.mkv")
        val started = store.begin(initial)
        store.update(initial.fileName, started.generation) { state ->
            state.copy(
                item = state.item.copy(
                    status = DownloadStatus.Paused,
                    sourceUrl = "https://mirror2.example/file.mkv",
                    attemptedMirrorCount = 1,
                    downloadedBytes = 12_345L,
                ),
            )
        }

        val restarted = store.begin(initial.copy(status = DownloadStatus.Queued))
        assertEquals("https://mirror2.example/file.mkv", restarted.item.sourceUrl)
        assertEquals(1, restarted.item.attemptedMirrorCount)
        assertEquals(12_345L, restarted.item.downloadedBytes)
    }

    @Test
    fun batchRankingPromotesPreferredBingeGroup() {
        val streams = listOf(
            StreamItem(
                name = "Other 1080p",
                url = "https://cdn.example.com/other.mkv",
                addonName = "Addon",
                addonId = "addon:1",
                behaviorHints = StreamBehaviorHints(bingeGroup = "group-other"),
            ),
            StreamItem(
                name = "Matching 1080p",
                url = "https://cdn.example.com/match.mkv",
                addonName = "Addon",
                addonId = "addon:1",
                behaviorHints = StreamBehaviorHints(bingeGroup = "group-target"),
            ),
        )
        val ranked = StreamSourcePrefillSelector.rankForBatch(
            streams = streams,
            preferredResolution = DownloadPreferredResolution.FOLLOW_ADDON_ORDER,
            preferredBingeGroup = "group-target",
        )
        assertEquals("https://cdn.example.com/match.mkv", ranked.first().stream.url)
    }
}
