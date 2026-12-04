/*
 * Parallel chunked HTTP range downloader adapted from Cloudstream's
 * VideoDownloadManager.kt (https://github.com/recloudstream/cloudstream).
 *
 * Licensed under the GNU General Public License v3.0 (GPL-3.0).
 * See the repository LICENSE file for full license terms.
 */

package com.nuvio.app.features.downloads

import java.io.EOFException
import java.io.FileOutputStream
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal const val HTTP_PARALLEL_CONNECTIONS = 3
internal const val HTTP_CHUNK_SIZE_BYTES = 4L * 1024L * 1024L
internal const val HTTP_MIN_PARALLEL_FILE_SIZE = 12L * 1024L * 1024L
private const val HTTP_MAX_RAM_BUFFER_BYTES = 16L * 1024L * 1024L
private const val HTTP_CHUNK_MAX_RETRIES = 3
private const val HTTP_READ_BUFFER_SIZE = 64 * 1024

internal class ParallelChunkFallbackException(
    val writtenBytes: Long,
    cause: Throwable,
) : IOException("Parallel chunk download rejected by server", cause)

private class ChunkRangeRejectedException(cause: Throwable) : IOException("Chunk range rejected", cause)

internal object ParallelHttpDownloader {

    /**
     * Downloads remaining byte ranges `[startByte, totalBytes)` in parallel using 3 workers
     * and 4 MiB chunks with a 16 MiB reorder-buffer cap, writing ordered chunks to [output].
     * Throws [ParallelChunkFallbackException] when a hoster rejects parallel ranges
     * (200/403/416/429 or invalid Content-Range) so the caller can finish sequentially.
     */
    suspend fun downloadRemainingChunksParallel(
        client: OkHttpClient,
        sourceUrl: String,
        headers: Map<String, String>,
        validator: String?,
        output: FileOutputStream,
        startByte: Long,
        totalBytes: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Long {
        val chunks = buildChunkRanges(
            startByte = startByte,
            totalBytes = totalBytes,
            chunkSize = HTTP_CHUNK_SIZE_BYTES,
        )
        if (chunks.isEmpty()) return startByte

        val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        val nextChunkIndex = AtomicInteger(0)
        val writtenAtomic = AtomicLong(startByte)
        val bufferedBytesAtomic = AtomicLong(0L)
        val pendingChunks = HashMap<Long, ByteArray>()
        val writeMutex = Mutex()
        var nextExpectedStart = startByte

        try {
            coroutineScope {
                val workerCount = HTTP_PARALLEL_CONNECTIONS.coerceAtMost(chunks.size.coerceAtLeast(1))
                val workers = (0 until workerCount).map {
                    async(Dispatchers.IO) {
                        while (true) {
                            ensureActive()
                            while (bufferedBytesAtomic.get() > HTTP_MAX_RAM_BUFFER_BYTES) {
                                ensureActive()
                                delay(100L)
                            }
                            val index = nextChunkIndex.getAndIncrement()
                            if (index >= chunks.size) break
                            val (chunkStart, chunkEnd) = chunks[index]
                            val bytes = fetchChunkWithRetries(
                                client = client,
                                sourceUrl = sourceUrl,
                                headers = headers,
                                validator = validator,
                                chunkStart = chunkStart,
                                chunkEnd = chunkEnd,
                                expectedTotalBytes = totalBytes,
                                activeCalls = activeCalls,
                            )

                            var flushedEnd: Long? = null
                            writeMutex.withLock {
                                if (chunkStart == nextExpectedStart) {
                                    output.write(bytes)
                                    nextExpectedStart += bytes.size.toLong()
                                    while (true) {
                                        val queued = pendingChunks.remove(nextExpectedStart) ?: break
                                        bufferedBytesAtomic.addAndGet(-queued.size.toLong())
                                        output.write(queued)
                                        nextExpectedStart += queued.size.toLong()
                                    }
                                    writtenAtomic.set(nextExpectedStart)
                                    flushedEnd = nextExpectedStart
                                } else {
                                    pendingChunks[chunkStart] = bytes
                                    bufferedBytesAtomic.addAndGet(bytes.size.toLong())
                                }
                            }
                            flushedEnd?.let { onProgress(it, totalBytes) }
                        }
                    }
                }
                workers.awaitAll()
            }
            writeMutex.withLock {
                while (true) {
                    val queued = pendingChunks.remove(nextExpectedStart) ?: break
                    bufferedBytesAtomic.addAndGet(-queued.size.toLong())
                    output.write(queued)
                    nextExpectedStart += queued.size.toLong()
                }
                writtenAtomic.set(nextExpectedStart)
            }
        } catch (rejected: ChunkRangeRejectedException) {
            throw ParallelChunkFallbackException(writtenAtomic.get(), rejected.cause ?: rejected)
        } finally {
            activeCalls.forEach { runCatching { it.cancel() } }
            activeCalls.clear()
        }

        if (nextExpectedStart < totalBytes) {
            throw EOFException("Chunked download incomplete at $nextExpectedStart / $totalBytes bytes")
        }
        onProgress(totalBytes, totalBytes)
        return totalBytes
    }

    private suspend fun fetchChunkWithRetries(
        client: OkHttpClient,
        sourceUrl: String,
        headers: Map<String, String>,
        validator: String?,
        chunkStart: Long,
        chunkEnd: Long,
        expectedTotalBytes: Long,
        activeCalls: MutableSet<Call>,
    ): ByteArray {
        val expectedLength = (chunkEnd - chunkStart + 1L).toInt()
        val chunkBytes = ByteArray(expectedLength)
        var offsetInChunk = 0
        var currentStart = chunkStart
        var attempt = 0
        var lastError: Exception? = null

        while (currentStart <= chunkEnd && attempt < HTTP_CHUNK_MAX_RETRIES) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder().url(sourceUrl).apply {
                headers.forEach { (key, value) ->
                    if (!key.equals("Range", true) && !key.equals("If-Range", true) &&
                        !key.equals("Accept-Encoding", true)) {
                        runCatching { header(key, value) }
                    }
                }
                header("Accept-Encoding", "identity")
                header("Range", "bytes=$currentStart-$chunkEnd")
                validator?.let { header("If-Range", it) }
            }.get().build()

            val call = client.newCall(request)
            try {
                call.useCancellable(activeCalls) { response ->
                    if (response.code != 206) {
                        val statusError = DownloadHttpException(response.code)
                        if (response.code == 200 || response.code == 403 || response.code == 416 || response.code == 429) {
                            throw ChunkRangeRejectedException(statusError)
                        }
                        throw statusError
                    }
                    val range = response.header("Content-Range")?.let(::parseDownloadContentRange)
                    if (range == null || range.first != currentStart ||
                        (range.second != null && range.second != expectedTotalBytes)) {
                        throw ChunkRangeRejectedException(
                            IOException("Server returned mismatched chunk range: ${response.header("Content-Range")} expected start $currentStart"),
                        )
                    }
                    val body = response.body
                    val buffer = ByteArray(HTTP_READ_BUFFER_SIZE)
                    body.byteStream().use { input ->
                        while (currentStart <= chunkEnd && offsetInChunk < expectedLength) {
                            currentCoroutineContext().ensureActive()
                            val remaining = minOf(
                                (chunkEnd - currentStart + 1L),
                                (expectedLength - offsetInChunk).toLong(),
                                buffer.size.toLong(),
                            ).toInt()
                            val read = input.read(buffer, 0, remaining)
                            if (read <= 0) break
                            System.arraycopy(buffer, 0, chunkBytes, offsetInChunk, read)
                            offsetInChunk += read
                            currentStart += read.toLong()
                        }
                    }
                }
                if (currentStart > chunkEnd && offsetInChunk == expectedLength) {
                    return chunkBytes
                }
                attempt++
                lastError = EOFException("Short chunk read at byte $currentStart / $chunkEnd")
            } catch (error: CancellationException) {
                throw error
            } catch (rejected: ChunkRangeRejectedException) {
                throw rejected
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                lastError = error
                if (error is DownloadHttpException && error.statusCode in 400..499 && error.statusCode != 408 && error.statusCode != 429) {
                    throw error
                }
                attempt++
                if (attempt < HTTP_CHUNK_MAX_RETRIES) {
                    delay(750L * attempt)
                }
            }
        }
        throw lastError ?: EOFException("Failed downloading chunk $chunkStart-$chunkEnd")
    }
}

internal suspend fun <T> Call.useCancellable(
    activeCalls: MutableSet<Call>,
    block: suspend (Response) -> T,
): T = coroutineScope {
    activeCalls.add(this@useCancellable)
    val completedNormally = AtomicBoolean(false)
    val cancelWatcher = launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
        try {
            awaitCancellation()
        } finally {
            if (!completedNormally.get()) {
                runCatching { cancel() }
            }
        }
    }
    try {
        currentCoroutineContext().ensureActive()
        executeCancellable().use { response ->
            block(response)
        }.also {
            completedNormally.set(true)
        }
    } finally {
        cancelWatcher.cancel()
        activeCalls.remove(this@useCancellable)
    }
}

internal suspend fun Call.executeCancellable(): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            runCatching { cancel() }
        }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isActive) {
                        continuation.resume(response) { _, value, _ ->
                            runCatching { value.close() }
                        }
                    } else {
                        runCatching { response.close() }
                    }
                }
            },
        )
    }

internal fun buildChunkRanges(
    startByte: Long,
    totalBytes: Long,
    chunkSize: Long = HTTP_CHUNK_SIZE_BYTES,
): List<Pair<Long, Long>> {
    if (totalBytes <= 0L || startByte >= totalBytes) return emptyList()
    val safeChunkSize = chunkSize.coerceAtLeast(1L)
    val ranges = mutableListOf<Pair<Long, Long>>()
    var cursor = startByte
    while (cursor < totalBytes) {
        val end = (cursor + safeChunkSize - 1L).coerceAtMost(totalBytes - 1L)
        ranges.add(cursor to end)
        cursor = end + 1L
    }
    return ranges
}
