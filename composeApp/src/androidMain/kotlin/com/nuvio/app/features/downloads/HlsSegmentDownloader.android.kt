/*
 * HLS VOD playlist parser and parallel segment downloader adapted from
 * Cloudstream's VideoDownloadManager.kt (https://github.com/recloudstream/cloudstream).
 *
 * Licensed under the GNU General Public License v3.0 (GPL-3.0).
 * See the repository LICENSE file for full license terms.
 */

package com.nuvio.app.features.downloads

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

private const val HLS_PARALLEL_CONNECTIONS = 3
private const val HLS_MAX_MASTER_DEPTH = 3
private const val HLS_SEGMENT_MAX_RETRIES = 3
private const val HLS_MAX_RAM_BUFFER_BYTES = 24L * 1024L * 1024L
private const val HLS_MAX_SEGMENT_BYTES = 32L * 1024L * 1024L
private const val HLS_DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"

internal data class HlsEncryptionKey(
    val method: String,
    val keyUri: String,
    val ivHex: String? = null,
)

internal data class HlsSegment(
    val index: Int,
    val mediaSequence: Long,
    val url: String,
    val encryption: HlsEncryptionKey? = null,
)

internal data class ParsedHlsMediaPlaylist(
    val initMapUrl: String? = null,
    val segments: List<HlsSegment>,
)

internal object HlsSegmentDownloader {

    suspend fun download(
        item: DownloadItem,
        sink: DownloadSink,
        client: OkHttpClient,
        checkpointDir: File? = null,
        onHeaders: (totalBytes: Long?, validator: String?) -> Unit,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Unit = coroutineScope {
        val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        val originHost = item.sourceUrl.toHttpUrlOrNull()?.host?.lowercase()
        val transfer = async(Dispatchers.IO) {
            val mediaPlaylist = resolveMediaPlaylist(
                client = client,
                playlistUrl = item.sourceUrl,
                headers = item.sourceHeaders,
                originHost = originHost,
                activeCalls = activeCalls,
                depth = 0,
            )
            val segments = mediaPlaylist.segments
            if (segments.isEmpty()) {
                throw IOException("HLS playlist contained no playable segments")
            }

            val partialFile = (sink as? FileDownloadSink)?.file
            val checkpointFile = when {
                checkpointDir != null -> hlsCheckpointFileFor(checkpointDir, item.fileName)
                partialFile != null -> hlsIndexFileFor(partialFile)
                else -> null
            }
            val existingLength = sink.length()
            val savedCheckpoint = checkpointFile?.let(::readCheckpoint)
            val canResume = savedCheckpoint != null &&
                savedCheckpoint.first in 1..segments.size &&
                savedCheckpoint.second > 0L &&
                existingLength >= savedCheckpoint.second
            val startSegmentIndex = if (canResume) savedCheckpoint.first else {
                checkpointFile?.delete()
                0
            }
            val startingBytes = if (canResume) savedCheckpoint.second else 0L

            val keyCache = ConcurrentHashMap<String, ByteArray>()
            val writtenBytesAtomic = AtomicLong(startingBytes)
            val bufferedBytesAtomic = AtomicLong(0L)
            val completedSegmentsAtomic = AtomicInteger(startSegmentIndex)
            val nextSegmentAtomic = AtomicInteger(startSegmentIndex)
            val pendingSegments = HashMap<Int, ByteArray>()
            val writeMutex = Mutex()
            var nextExpectedSegment = startSegmentIndex

            onHeaders(null, null)

            fun publishHlsProgress() {
                val written = writtenBytesAtomic.get()
                if (written <= 0L) return
                val done = completedSegmentsAtomic.get().coerceAtLeast(1)
                val estimatedTotal = if (done >= segments.size) {
                    written
                } else {
                    ((written.toDouble() / done.toDouble()) * segments.size.toDouble()).toLong().coerceAtLeast(written)
                }
                onProgress(written, estimatedTotal)
            }

            sink.open(append = canResume).use { output ->
                if (canResume) {
                    runCatching {
                        output.channel.truncate(startingBytes)
                        output.channel.position(startingBytes)
                    }
                }
                if (startSegmentIndex == 0 && !mediaPlaylist.initMapUrl.isNullOrBlank()) {
                    val initBytes = fetchBytesWithRetries(
                        client = client,
                        url = mediaPlaylist.initMapUrl,
                        headers = item.sourceHeaders,
                        originHost = originHost,
                        activeCalls = activeCalls,
                        rejectAsciiErrorBody = false,
                    )
                    output.write(initBytes)
                    writtenBytesAtomic.addAndGet(initBytes.size.toLong())
                }

                val workerCount = HLS_PARALLEL_CONNECTIONS.coerceAtMost((segments.size - startSegmentIndex).coerceAtLeast(1))
                val workers = (0 until workerCount).map {
                    async(Dispatchers.IO) {
                        while (true) {
                            ensureActive()
                            while (bufferedBytesAtomic.get() > HLS_MAX_RAM_BUFFER_BYTES) {
                                ensureActive()
                                delay(100L)
                            }
                            val segIdx = nextSegmentAtomic.getAndIncrement()
                            if (segIdx >= segments.size) break
                            val segment = segments[segIdx]
                            val rawBytes = fetchBytesWithRetries(
                                client = client,
                                url = segment.url,
                                headers = item.sourceHeaders,
                                originHost = originHost,
                                activeCalls = activeCalls,
                                rejectAsciiErrorBody = true,
                            )
                            val decryptedBytes = decryptSegmentIfNeeded(
                                client = client,
                                segment = segment,
                                payload = rawBytes,
                                headers = item.sourceHeaders,
                                originHost = originHost,
                                keyCache = keyCache,
                                activeCalls = activeCalls,
                            )

                            var advanced = false
                            writeMutex.withLock {
                                if (segIdx == nextExpectedSegment) {
                                    output.write(decryptedBytes)
                                    val newWritten = writtenBytesAtomic.addAndGet(decryptedBytes.size.toLong())
                                    nextExpectedSegment++
                                    var finalWritten = newWritten
                                    while (true) {
                                        val queued = pendingSegments.remove(nextExpectedSegment) ?: break
                                        bufferedBytesAtomic.addAndGet(-queued.size.toLong())
                                        output.write(queued)
                                        finalWritten = writtenBytesAtomic.addAndGet(queued.size.toLong())
                                        nextExpectedSegment++
                                    }
                                    completedSegmentsAtomic.set(nextExpectedSegment)
                                    output.flush()
                                    checkpointFile?.let { writeCheckpoint(it, nextExpectedSegment, finalWritten) }
                                    advanced = true
                                } else {
                                    pendingSegments[segIdx] = decryptedBytes
                                    bufferedBytesAtomic.addAndGet(decryptedBytes.size.toLong())
                                }
                            }
                            if (advanced) publishHlsProgress()
                        }
                    }
                }
                workers.awaitAll()
                writeMutex.withLock {
                    while (true) {
                        val queued = pendingSegments.remove(nextExpectedSegment) ?: break
                        bufferedBytesAtomic.addAndGet(-queued.size.toLong())
                        output.write(queued)
                        writtenBytesAtomic.addAndGet(queued.size.toLong())
                        nextExpectedSegment++
                    }
                    completedSegmentsAtomic.set(nextExpectedSegment)
                }
                output.fd.sync()
            }

            if (nextExpectedSegment < segments.size) {
                throw IOException("HLS download incomplete: $nextExpectedSegment / ${segments.size} segments")
            }

            checkpointFile?.delete()
            val finalSize = writtenBytesAtomic.get()
            onHeaders(finalSize, null)
            onProgress(finalSize, finalSize)
        }
        try {
            transfer.await()
        } finally {
            activeCalls.forEach { runCatching { it.cancel() } }
            activeCalls.clear()
        }
    }

    fun hlsIndexFileFor(partialFile: File): File =
        File(partialFile.parentFile, "${partialFile.name}.hls.idx")

    fun hlsCheckpointFileFor(checkpointDir: File, fileName: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(fileName.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(checkpointDir, "$key.hls.idx")
    }

    private fun readCheckpoint(file: File): Pair<Int, Long>? = runCatching {
        if (!file.isFile) return@runCatching null
        val text = file.readText().trim()
        val parts = text.split(':')
        if (parts.size != 2) return@runCatching null
        val segmentIndex = parts[0].toIntOrNull() ?: return@runCatching null
        val bytesWritten = parts[1].toLongOrNull() ?: return@runCatching null
        segmentIndex to bytesWritten
    }.getOrNull()

    private fun writeCheckpoint(file: File, segmentIndex: Int, bytesWritten: Long) {
        runCatching {
            val dir = file.parentFile
            if (dir != null) dir.mkdirs()
            val tmp = File(dir ?: File("."), "${file.name}.tmp")
            tmp.writeText("$segmentIndex:$bytesWritten")
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private suspend fun resolveMediaPlaylist(
        client: OkHttpClient,
        playlistUrl: String,
        headers: Map<String, String>,
        originHost: String?,
        activeCalls: MutableSet<Call>,
        depth: Int,
    ): ParsedHlsMediaPlaylist {
        if (depth > HLS_MAX_MASTER_DEPTH) {
            throw IOException("HLS master playlist nesting exceeded max depth ($HLS_MAX_MASTER_DEPTH)")
        }
        val text = fetchText(client, playlistUrl, headers, originHost, activeCalls)
        val variantUrl = pickBestHlsMasterVariantUrl(text, playlistUrl)
        if (variantUrl != null) {
            return resolveMediaPlaylist(
                client = client,
                playlistUrl = variantUrl,
                headers = headers,
                originHost = originHost,
                activeCalls = activeCalls,
                depth = depth + 1,
            )
        }
        return parseHlsMediaPlaylist(text, playlistUrl)
    }

    private suspend fun decryptSegmentIfNeeded(
        client: OkHttpClient,
        segment: HlsSegment,
        payload: ByteArray,
        headers: Map<String, String>,
        originHost: String?,
        keyCache: ConcurrentHashMap<String, ByteArray>,
        activeCalls: MutableSet<Call>,
    ): ByteArray {
        val encryption = segment.encryption ?: return payload
        if (!encryption.method.equals("AES-128", ignoreCase = true)) {
            if (encryption.method.equals("NONE", ignoreCase = true)) return payload
            throw IOException("Unsupported HLS encryption method: ${encryption.method}")
        }
        val keyBytes = keyCache[encryption.keyUri] ?: fetchBytesWithRetries(
            client = client,
            url = encryption.keyUri,
            headers = headers,
            originHost = originHost,
            activeCalls = activeCalls,
            rejectAsciiErrorBody = false,
        ).also { keyCache[encryption.keyUri] = it }

        val ivBytes = buildHlsAesIv(encryption.ivHex, segment.mediaSequence)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(payload)
    }

    private suspend fun fetchText(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        originHost: String?,
        activeCalls: MutableSet<Call>,
    ): String = fetchBytesWithRetries(
        client = client,
        url = url,
        headers = headers,
        originHost = originHost,
        activeCalls = activeCalls,
        rejectAsciiErrorBody = false,
    ).toString(Charsets.UTF_8)

    private suspend fun fetchBytesWithRetries(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        originHost: String?,
        activeCalls: MutableSet<Call>,
        rejectAsciiErrorBody: Boolean,
    ): ByteArray {
        val targetHost = url.toHttpUrlOrNull()?.host?.lowercase()
        val sameOrigin = originHost == null || targetHost == null || targetHost == originHost
        var lastError: Exception? = null
        repeat(HLS_SEGMENT_MAX_RETRIES) { attempt ->
            currentCoroutineContext().ensureActive()
            val request = Request.Builder().url(url).apply {
                var hasUserAgent = false
                headers.forEach { (key, value) ->
                    val skipRange = key.equals("Range", true) || key.equals("Accept-Encoding", true)
                    val skipCrossOrigin = !sameOrigin && (
                        key.equals("Host", true) ||
                            key.equals("Authorization", true) ||
                            key.equals("Cookie", true)
                        )
                    if (!skipRange && !skipCrossOrigin) {
                        if (key.equals("User-Agent", true)) hasUserAgent = true
                        runCatching { header(key, value) }
                    }
                }
                if (!hasUserAgent) header("User-Agent", HLS_DEFAULT_USER_AGENT)
            }.get().build()
            val call = client.newCall(request)
            try {
                return call.useCancellable(activeCalls) { response ->
                    if (!response.isSuccessful) {
                        throw DownloadHttpException(response.code)
                    }
                    val body = response.body
                    val contentLength = body.contentLength()
                    if (contentLength > HLS_MAX_SEGMENT_BYTES) {
                        throw IOException("HLS segment exceeds max supported size ($contentLength bytes)")
                    }
                    val buffer = ByteArrayOutputStream(contentLength.takeIf { it in 1..HLS_MAX_SEGMENT_BYTES }?.toInt() ?: 65_536)
                    val chunk = ByteArray(64 * 1024)
                    var total = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(chunk)
                            if (read <= 0) break
                            total += read.toLong()
                            if (total > HLS_MAX_SEGMENT_BYTES) {
                                throw IOException("HLS segment exceeded max supported size ($HLS_MAX_SEGMENT_BYTES bytes)")
                            }
                            buffer.write(chunk, 0, read)
                        }
                    }
                    val bytes = buffer.toByteArray()
                    if (bytes.isEmpty()) {
                        throw IOException("Empty HLS response from $url")
                    }
                    if (rejectAsciiErrorBody && bytes.size < 128 && bytes.all { b -> b in 9..126 }) {
                        throw IOException("Rejected tiny ASCII error body for HLS segment")
                    }
                    bytes
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                lastError = error
                if (error is DownloadHttpException && error.statusCode in 400..499 && error.statusCode != 408 && error.statusCode != 429) {
                    throw error
                }
                if (attempt < HLS_SEGMENT_MAX_RETRIES - 1) {
                    delay(1_000L * (attempt + 1))
                }
            }
        }
        throw lastError ?: IOException("Failed to fetch HLS resource: $url")
    }
}

internal fun pickBestHlsMasterVariantUrl(playlistText: String, baseUrl: String): String? {
    val lines = playlistText.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    if (lines.none { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }) {
        return null
    }

    val externalAudioGroups = lines
        .filter { it.startsWith("#EXT-X-MEDIA:", ignoreCase = true) }
        .filter { it.contains("TYPE=AUDIO", ignoreCase = true) && it.contains("URI=", ignoreCase = true) }
        .mapNotNull { Regex("GROUP-ID=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(it)?.groupValues?.getOrNull(1) }
        .toSet()

    data class Variant(val url: String, val bandwidth: Long, val height: Int, val hasExternalAudio: Boolean)

    val variants = mutableListOf<Variant>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
            val attrs = line.substringAfter(':')
            val bandwidth = Regex("(?<![A-Z-])BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val height = Regex("RESOLUTION=\\d+x(\\d+)", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val audioGroup = Regex("AUDIO=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.getOrNull(1)
            val hasExternalAudio = audioGroup != null && (externalAudioGroups.isEmpty() || audioGroup in externalAudioGroups)

            var nextIdx = i + 1
            while (nextIdx < lines.size && lines[nextIdx].startsWith("#")) {
                nextIdx++
            }
            if (nextIdx < lines.size) {
                val resolvedUrl = resolveRelativeHlsUrl(baseUrl, lines[nextIdx])
                variants.add(Variant(resolvedUrl, bandwidth, height, hasExternalAudio))
                i = nextIdx + 1
                continue
            }
        }
        i++
    }
    if (variants.isEmpty()) return null
    val standalone = variants.filterNot { it.hasExternalAudio }
    if (standalone.isEmpty()) {
        throw IOException("HLS stream uses separate audio tracks and cannot be downloaded as a single file")
    }
    return standalone
        .sortedWith(compareByDescending<Variant> { it.height }.thenByDescending { it.bandwidth })
        .first()
        .url
}

internal fun parseHlsMediaPlaylist(playlistText: String, baseUrl: String): ParsedHlsMediaPlaylist {
    val lines = playlistText.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    if (lines.any { it.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) || (it.startsWith("#EXT-X-MAP:", ignoreCase = true) && it.contains("BYTERANGE=", ignoreCase = true)) }) {
        throw IOException("Byte-range HLS playlists are not supported for download")
    }
    if (lines.none { it.equals("#EXT-X-ENDLIST", ignoreCase = true) }) {
        throw IOException("Live HLS streams cannot be downloaded")
    }

    var mediaSequence = 0L
    var currentKey: HlsEncryptionKey? = null
    var initMapUrl: String? = null
    val segments = mutableListOf<HlsSegment>()

    var expectSegmentUrl = false
    for (line in lines) {
        when {
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
            }
            line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                val uri = Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.getOrNull(1)
                if (!uri.isNullOrBlank() && initMapUrl == null) {
                    initMapUrl = resolveRelativeHlsUrl(baseUrl, uri)
                }
            }
            line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                val attrs = line.substringAfter(':')
                val method = Regex("METHOD=([^,\\s]+)", RegexOption.IGNORE_CASE)
                    .find(attrs)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (method.equals("NONE", ignoreCase = true)) {
                    currentKey = null
                } else if (method.equals("AES-128", ignoreCase = true)) {
                    val uri = Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
                        .find(attrs)?.groupValues?.getOrNull(1)
                    val iv = Regex("IV=0x([0-9a-fA-F]+)", RegexOption.IGNORE_CASE)
                        .find(attrs)?.groupValues?.getOrNull(1)
                    if (!uri.isNullOrBlank()) {
                        currentKey = HlsEncryptionKey(
                            method = method,
                            keyUri = resolveRelativeHlsUrl(baseUrl, uri),
                            ivHex = iv,
                        )
                    }
                }
            }
            line.startsWith("#EXTINF:", ignoreCase = true) -> {
                expectSegmentUrl = true
            }
            !line.startsWith("#") && expectSegmentUrl -> {
                val segIndex = segments.size
                segments.add(
                    HlsSegment(
                        index = segIndex,
                        mediaSequence = mediaSequence + segIndex.toLong(),
                        url = resolveRelativeHlsUrl(baseUrl, line),
                        encryption = currentKey,
                    ),
                )
                expectSegmentUrl = false
            }
        }
    }
    return ParsedHlsMediaPlaylist(initMapUrl = initMapUrl, segments = segments)
}

internal fun resolveRelativeHlsUrl(baseUrl: String, relativeOrAbsolute: String): String {
    val trimmed = relativeOrAbsolute.trim()
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return trimmed
    }
    return baseUrl.toHttpUrlOrNull()?.resolve(trimmed)?.toString() ?: trimmed
}

internal fun buildHlsAesIv(ivHex: String?, mediaSequence: Long): ByteArray {
    if (!ivHex.isNullOrBlank()) {
        val clean = ivHex.trim().removePrefix("0x").removePrefix("0X").padStart(32, '0').takeLast(32)
        return ByteArray(16) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
    val buffer = ByteBuffer.allocate(16)
    buffer.putLong(0L)
    buffer.putLong(mediaSequence)
    return buffer.array()
}
