package com.nuvio.app.features.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.autosync.AutoSyncSubtitleTextRetimer
import com.nuvio.app.features.autosync.AutomaticSubtitleSync
import com.nuvio.app.features.autosync.SubtitleCharsetDetector
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors

/** A subtitle the Cast receiver may load: where the app reads it from, and how. */
internal data class CastSubtitleSource(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val language: String? = null,
)

/**
 * Everything besides the source that changes the receiver's copy of a subtitle. It is part of the
 * subtitle's URL, so a change gives the receiver a new file to load.
 */
internal data class CastSubtitleVariant(
    val delayMs: Int,
    val retimeGeneration: Long,
    val stripSdh: Boolean,
) {
    val pathSegment: String
        get() = "d$delayMs-r$retimeGeneration-s${if (stripSdh) 1 else 0}"

    companion object {
        private val pattern = Regex("""^d(-?\d{1,6})-r(\d{1,18})-s([01])$""")

        fun parse(segment: String): CastSubtitleVariant? {
            val match = pattern.matchEntire(segment) ?: return null
            return CastSubtitleVariant(
                delayMs = match.groupValues[1].toIntOrNull() ?: return null,
                retimeGeneration = match.groupValues[2].toLongOrNull() ?: return null,
                stripSdh = match.groupValues[3] == "1",
            )
        }
    }
}

/**
 * Serves the subtitles picked in the player to a Cast device over the local network.
 *
 * The Default Media Receiver only shows side-loaded subtitles as WebVTT, fetched cross-origin from
 * the TV, while add-ons mostly serve SRT without CORS headers (sometimes needing request headers
 * too). So the phone fetches the subtitle itself, converts it to WebVTT with the user's delay and
 * AutoSync timing applied, and serves it on its LAN address.
 *
 * Only subtitles registered through [urlFor] are served, under a random per-start token, so the
 * server is not an open proxy for other devices on the network. It runs for one owner (a player's
 * cast bridge) at a time and stops with it.
 */
internal object CastSubtitleServer {
    private const val TAG = "Player/CastSubtitles"
    private const val CAST_CONTROL_PORT = 8009
    private const val TOKEN_BYTES = 16
    private const val MAX_LOCAL_SUBTITLE_BYTES = 8 * 1024 * 1024
    private const val DOWNLOAD_TIMEOUT_MS = 45_000L
    private const val BODY_CACHE_ENTRIES = 4
    private const val FILE_CACHE_ENTRIES = 6
    private val emptyVtt = "WEBVTT\n\n".toByteArray(Charsets.UTF_8)

    private val lock = Any()
    private val loadLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val starter = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "CastSubtitleServer").apply { isDaemon = true }
    }
    private val random = SecureRandom()

    private var owner: Any? = null
    private var appContext: Context? = null
    private var server: CastSubtitleHttpServer? = null
    private var baseUrl: String? = null
    private var token: String = ""
    private var starting = false
    private var unavailable = false
    private var failureListener: ((CastSubtitleSource) -> Unit)? = null
    private var nextId = 1L
    private val sourcesById = HashMap<String, CastSubtitleSource>()
    private val idsByUrl = HashMap<String, String>()
    private val bodies = lruMap<String, String>(BODY_CACHE_ENTRIES)
    private val files = lruMap<String, ByteArray>(FILE_CACHE_ENTRIES)

    /** True once [owner]'s server is listening, so [urlFor] can give addresses. */
    fun isReady(owner: Any): Boolean = synchronized(lock) { this.owner === owner && baseUrl != null }

    /** True when the server could not start for [owner], for example with no usable local address. */
    fun isUnavailable(owner: Any): Boolean = synchronized(lock) { this.owner === owner && unavailable }

    /**
     * Starts the server for [owner] on the address that reaches [castDevice]. The network work runs
     * off the main thread; [onDone] runs on the main thread once the server is ready or has failed.
     * [onFailure] is told, on the main thread, when a subtitle could not be loaded for the TV.
     */
    fun start(
        context: Context,
        owner: Any,
        castDevice: InetAddress?,
        onFailure: (CastSubtitleSource) -> Unit,
        onDone: () -> Unit,
    ) {
        val applicationContext = context.applicationContext
        synchronized(lock) {
            if (this.owner === owner && (baseUrl != null || starting || unavailable)) return
            if (this.owner !== owner) shutdownLocked()
            this.owner = owner
            appContext = applicationContext
            failureListener = onFailure
            starting = true
            unavailable = false
        }
        starter.execute {
            val address = localAddressFor(applicationContext, castDevice)
            val started = address?.let { bindAddress ->
                runCatching {
                    CastSubtitleHttpServer(bindAddress, ::handle).also { it.start() }
                }.onFailure { error ->
                    InAppLogger.warn(TAG, "server start failed: ${error.message}")
                }.getOrNull()
            }
            synchronized(lock) {
                if (this.owner !== owner) {
                    started?.stop()
                    return@execute
                }
                starting = false
                if (address == null || started == null) {
                    unavailable = true
                    InAppLogger.warn(TAG, "no local network address to serve subtitles from")
                } else {
                    server = started
                    token = newToken()
                    baseUrl = "http://${address.hostAddress}:${started.port}/$token"
                    InAppLogger.info(TAG, "serving subtitles on port ${started.port}")
                }
            }
            mainHandler.post(onDone)
        }
    }

    /** The receiver's address for [source] with [variant] applied, or null while [owner]'s server is not ready. */
    fun urlFor(owner: Any, source: CastSubtitleSource, variant: CastSubtitleVariant): String? =
        synchronized(lock) {
            if (this.owner !== owner) return null
            val base = baseUrl ?: return null
            val id = idsByUrl.getOrPut(source.url) { (nextId++).toString() }
            sourcesById[id] = source
            "$base/$id/${variant.pathSegment}.vtt"
        }

    fun stop(owner: Any) {
        synchronized(lock) {
            if (this.owner !== owner) return
            shutdownLocked()
            this.owner = null
        }
    }

    private fun shutdownLocked() {
        server?.stop()
        server = null
        baseUrl = null
        token = ""
        starting = false
        unavailable = false
        failureListener = null
        appContext = null
        sourcesById.clear()
        idsByUrl.clear()
        bodies.clear()
        files.clear()
    }

    private fun handle(path: String): ByteArray? {
        val parts = path.trim('/').split('/')
        if (parts.size != 3) return null
        val (pathToken, id, fileName) = parts
        if (!fileName.endsWith(".vtt")) return null
        val variant = CastSubtitleVariant.parse(fileName.removeSuffix(".vtt")) ?: return null
        val (source, context) = synchronized(lock) {
            if (token.isEmpty() || !constantTimeEquals(pathToken, token)) return null
            val registered = sourcesById[id] ?: return null
            registered to (appContext ?: return null)
        }

        val retime = CastSubtitleRetimes.snapshotFor(source.url)
        val cacheKey = "${source.url}\n${variant.pathSegment}\n${retime?.second ?: 0L}"
        synchronized(lock) { files[cacheKey] }?.let { return it }

        val body = try {
            bodyFor(context, source)
        } catch (error: Exception) {
            InAppLogger.warn(TAG, "subtitle load failed url=${InAppLogger.redactUrl(source.url)}: ${error.message}")
            notifyFailure(source)
            // A valid empty file keeps playback going; a failed text track can stop it on some receivers.
            return emptyVtt
        }
        val timed = retime?.let { (timeline, _) ->
            runCatching { AutoSyncSubtitleTextRetimer.retime(body, timeline) }.getOrNull()
        } ?: body
        val cues = runCatching { CastSubtitleCueConverter.convert(timed, source.url, variant.stripSdh) }
            .getOrElse { emptyList() }
        if (cues.isEmpty()) {
            InAppLogger.warn(TAG, "no subtitle lines in url=${InAppLogger.redactUrl(source.url)}")
            notifyFailure(source)
            return emptyVtt
        }
        val bytes = CastSubtitleWebVtt.build(cues, variant.delayMs.toLong()).toByteArray(Charsets.UTF_8)
        synchronized(lock) {
            if (token.isNotEmpty()) files[cacheKey] = bytes
        }
        InAppLogger.info(TAG, "served lines=${cues.size} bytes=${bytes.size} variant=${variant.pathSegment}")
        return bytes
    }

    private fun bodyFor(context: Context, source: CastSubtitleSource): String = synchronized(loadLock) {
        synchronized(lock) { bodies[source.url] }?.let { return it }
        val url = source.url.trim()
        val body = if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
            runBlocking {
                withTimeout(DOWNLOAD_TIMEOUT_MS) {
                    AutomaticSubtitleSync.downloadSubtitleBody(
                        url = url,
                        headers = sanitizePlaybackHeaders(source.headers),
                        languageHint = source.language,
                    )
                }
            }
        } else {
            readLocal(context, source)
        }
        synchronized(lock) { bodies[source.url] = body }
        body
    }

    private fun readLocal(context: Context, source: CastSubtitleSource): String {
        val url = source.url.trim()
        val stream: InputStream = when {
            url.startsWith("content:", ignoreCase = true) || url.startsWith("android.resource:", ignoreCase = true) ->
                context.contentResolver.openInputStream(Uri.parse(url)) ?: error("subtitle could not be opened")
            url.startsWith("file:", ignoreCase = true) ->
                File(Uri.parse(url).path ?: error("subtitle has no path")).inputStream()
            url.startsWith("/") -> File(url).inputStream()
            else -> error("unsupported subtitle location")
        }
        val bytes = stream.use { it.readLimited(MAX_LOCAL_SUBTITLE_BYTES) }
        return SubtitleCharsetDetector.decode(bytes, languageHint = source.language)
    }

    private fun InputStream.readLimited(maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > maxBytes) error("subtitle file is too large")
        }
        return out.toByteArray()
    }

    private fun notifyFailure(source: CastSubtitleSource) {
        val listener = synchronized(lock) { failureListener } ?: return
        mainHandler.post { listener(source) }
    }

    /** The phone's address on the network the Cast device is on. */
    private fun localAddressFor(context: Context, castDevice: InetAddress?): Inet4Address? {
        // Asking the OS for the route to the Cast device picks the right interface even on a
        // hotspot or with several networks up. A UDP connect sends nothing.
        if (castDevice != null) {
            runCatching {
                DatagramSocket().use { socket ->
                    socket.connect(castDevice, CAST_CONTROL_PORT)
                    socket.localAddress as? Inet4Address
                }
            }.getOrNull()?.takeIf { it.isUsableLanAddress() }?.let { return it }
        }
        return localNetworkAddress(context) ?: interfaceAddress()
    }

    @Suppress("DEPRECATION")
    private fun localNetworkAddress(context: Context): Inet4Address? = runCatching {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
        connectivity.allNetworks.asSequence()
            .filter { network ->
                val capabilities = connectivity.getNetworkCapabilities(network) ?: return@filter false
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            }
            .flatMap { network -> connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().asSequence() }
            .map { it.address }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isUsableLanAddress() }
    }.getOrNull()

    private fun interfaceAddress(): Inet4Address? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { networkInterface ->
                val name = networkInterface.name.lowercase()
                if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap") || name.startsWith("swlan")) 0 else 1
            }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isUsableLanAddress() && it.isSiteLocalAddress }
    }.getOrNull()

    private fun Inet4Address.isUsableLanAddress(): Boolean =
        !isAnyLocalAddress && !isLoopbackAddress && !isLinkLocalAddress && !isMulticastAddress

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return bytes.joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    private fun constantTimeEquals(first: String, second: String): Boolean =
        MessageDigest.isEqual(first.toByteArray(Charsets.UTF_8), second.toByteArray(Charsets.UTF_8))

    private fun <K, V> lruMap(maxEntries: Int): MutableMap<K, V> =
        object : LinkedHashMap<K, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxEntries
        }
}
