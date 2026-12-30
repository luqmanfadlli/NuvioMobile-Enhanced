package com.nuvio.app.features.player.seekpreview

import androidx.compose.ui.graphics.ImageBitmap
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.MinSeekPreviewMakers
import com.nuvio.app.features.player.MaxSeekPreviewMakers
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.TimeSource

/** Seek-bar pictures every 10 seconds. */
internal const val FullSetStepS = 10

/** Pictures are made this wide: the preview's 256 points on a 3x iPhone screen. */
internal const val FullSetWidthPx = 768


/** Picture-makers for 4K / HDR files (each picture is far heavier), and before the size is known. */

/** Once there's a picture every minute across the whole bar, fill the rest gently. */
private const val MaxDecodedInMemory = 30
private const val WorkerGiveUpAfterFailures = 6
private const val MaxTotalBytes = 1_500L * 1024 * 1024
private const val NoLinkKeepMs = 24L * 60 * 60 * 1000
private const val PausePollMs = 700L
private const val ProgressLogEvery = 20

/** How far the playhead must move before the order is re-planned around it. */
private const val RefocusAfterS = 60

/** How far the finger must move on the bar before the pictures are made around it instead. */
private const val FingerRefocusAfterS = 30

/** At most one re-plan for the finger per this long (dragging back and forth re-planned ~30×/s). */
private const val FingerRefocusEveryMs = 1000L

/** Workers start in pairs this far apart, so the video itself gets going first. */
private const val WorkerStartStaggerMs = 1500L

/** A saved picture further than this from the finger isn't shown (the loading circle instead). */
private const val MaxShownDistanceS = 300

/** The background grid while watching (one picture every 30 s across the movie)... */
private const val BaseStepS = 30

/** ...plus every 10 s this far each way around where you're playing or dragging. */
private const val FineAroundS = 60

/** With nothing to do, a picture-maker checks again this often, and hangs up after this long idle. */
private const val IdlePollMs = 1_000L
private const val IdleHangUpMs = 20_000L

/** The video plays smoothly this long before the picture-makers start (heavy files stuttered at start). */
private const val SettleBeforeStartMs = 10_000L
private const val Workers = MaxSeekPreviewMakers
private const val Tag = "Player/SeekPreview/Full"
private const val BufferingReason = "the video is buffering"
private const val SettlingReason = "letting the video settle first"

/** One log line per picture (timings, size, which worker): Settings > Playback > "Detailed seek-bar logs". */
internal val SeekPreviewDetailedLogs: Boolean
    get() = PlayerSettingsRepository.uiState.value.seekPreviewDetailedLogsEnabled

/**
 * The movie's seek-bar pictures, made in the background and kept on the
 * phone as long as the app remembers the link for this movie/episode ("Reuse last link"), otherwise 24 h.
 *
 * While you watch: every 10 s for a minute around where you're playing, a whole-bar pass (every
 * 5 minutes, then every minute) by 1-2 "sweeper" picture-makers, then every 30 s. Every 10 s around
 * your finger when you drag. Up to 6 picture-makers (3 for 4K/HDR), 2 once the bar is covered unless
 * you're dragging, half when warm, 1 when hot; they wait (and hang up) when there's nothing to do.
 * Key frames only, decoded on the video chip. Pauses while the video buffers, in the background, in
 * Low Power Mode, below 20% battery, when very hot, and on mobile data unless "Seek-bar previews on
 * mobile data" is on (while paused, the picture under the finger is still made, as before). Files on
 * the phone are always allowed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class SeekPreviewFullSet(
    private val url: String,
    private val headers: Map<String, String>,
    private val contentKey: String?,
    private val scope: CoroutineScope,
    private val isScrubbing: () -> Boolean,
    private val isBuffering: () -> Boolean,
) {
    private val local = url.startsWith("file:") || url.startsWith("/")
    private val urlKey = url.substringBefore('?').substringBefore('#')
    private val linkKey: String = contentKey?.let { key -> rememberedLink(key)?.let(::linkIdentity) }.orEmpty()
    val setId: String = hash64("${contentKey.orEmpty()}|$urlKey|$linkKey")

    private val available = HashSet<Int>()
    private val decoded = LinkedHashMap<Int, ImageBitmap>()
    private val decodeDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val workDispatcher = Dispatchers.IO.limitedParallelism(Workers)
    private val queueLock = Mutex()
    private var queue: Iterator<Int> = emptyList<Int>().iterator()
    private var durationS = 0
    private var planAnchorS = 0
    private val inFlight = HashSet<Int>()

    @Volatile
    private var wantedAnchorS = -1
    private var job: Job? = null
    private var made = 0
    private var skippedErrors = 0
    private var started = TimeSource.Monotonic.markNow()
    private var lastPause: String? = null
    private var describedVideo = false

    // The whole-bar pass (every 5 min, then every minute) handled by the "sweeper" workers.
    private var sweepQueue: Iterator<Int> = emptyList<Int>().iterator()
    @Volatile
    private var covered = false
    @Volatile
    private var heavyVideo: Boolean? = null
    private var lastLimitNote: String? = null
    private var lastThermal = -1
    private var caughtUpLogged = false
    private var aliveWorkers = 0
    private val failedSeconds = HashSet<Int>()
    private var pictureMsTotal = 0L
    private val verbose: Boolean get() = SeekPreviewDetailedLogs
    private var smoothSince: TimeSource.Monotonic.ValueTimeMark? = null
    private var settled = false

    @Volatile
    var appActive = true

    @Volatile
    private var closed = false

    /** Seconds with a picture on the phone. */
    val count: Int get() = available.size

    fun start(durationMs: Long, anchorMs: Long) {
        if (job != null || durationMs <= 0L) return
        durationS = (durationMs / 1000L).toInt()
        loadExisting()
        scope.launch(Dispatchers.IO) { cleanUp(keep = setId) }
        // A resume jump can arrive before the length is known; start there if so.
        planAnchorS = wantedAnchorS.takeIf { it >= 0 } ?: (anchorMs / 1000L).toInt()
        val plan = plan(durationS, planAnchorS)
        queue = plan.filter { it !in available }.iterator()
        val sweep = sweepPlan(durationS, planAnchorS).filter { it !in available }
        sweepQueue = sweep.iterator()
        covered = sweep.isEmpty()
        writeMeta(durationS)
        started = TimeSource.Monotonic.markNow()
        InAppLogger.info(
            Tag,
            "set $setId: ${available.size} pictures already on the phone (${baseLine()}), " +
                "${if (local) "file on the phone" else if (linkKey.isNotEmpty()) "kept while the link is remembered" else "no remembered link, kept 24 h"}; " +
                "up to ${PlayerSettingsRepository.uiState.value.seekPreviewMakers} picture-makers at ${FullSetWidthPx}px (they wait when there's nothing to do); " +
                "whole-bar pass ${if (covered) "already done" else "${sweep.size} pictures to go"}; " +
                "detailed logs ${if (verbose) "on" else "off"}",
        )
        aliveWorkers = Workers
        job = scope.launch {
            repeat(Workers) { index ->
                launch {
                    val wait = (index / 2) * WorkerStartStaggerMs
                    if (wait > 0) delay(wait)
                    worker(index + 1)
                }
            }
        }
    }

    fun stop() {
        closed = true
        job?.cancel()
        job = null
    }

    /**
     * Where the video is playing now. When it has moved a minute or more from where the order was
     * planned (resume, a jump, or just watching on), the next pictures are made around here first.
     */
    fun focus(positionMs: Long) {
        // While dragging, the finger decides; the paused playhead mustn't pull the order back.
        if (isScrubbing()) return
        refocus(positionMs, RefocusAfterS, "playing")
    }

    /** Where the finger is on the bar while dragging: that part jumps the queue. */
    fun focusFinger(positionMs: Long) {
        if (lastFingerRefocus.elapsedNow().inWholeMilliseconds < FingerRefocusEveryMs) return
        if (refocus(positionMs, FingerRefocusAfterS, "finger")) lastFingerRefocus = TimeSource.Monotonic.markNow()
    }

    private var lastFingerRefocus = TimeSource.Monotonic.markNow().minus(kotlin.time.Duration.parse("10s"))

    private fun refocus(positionMs: Long, thresholdS: Int, why: String): Boolean {
        if (closed) return false
        val second = (positionMs / 1000L).toInt()
        val current = if (wantedAnchorS >= 0) wantedAnchorS else planAnchorS
        if (abs(second - current) < thresholdS) return false
        wantedAnchorS = second
        if (verbose) InAppLogger.debug(Tag, "$why at ${second}s: making pictures around there first (${available.size} saved)")
        return true
    }

    /** True when [second] (a multiple of 10) has a picture on the phone. */
    fun has(second: Int): Boolean = second in available

    /** The closest second with a picture to [positionMs] (within [withinS], 5 minutes by default), or null. */
    fun nearestSecond(positionMs: Long, withinS: Int = MaxShownDistanceS): Int? {
        if (available.isEmpty()) return null
        val snapped = ((positionMs / 1000L + FullSetStepS / 2) / FullSetStepS * FullSetStepS).toInt()
        for (step in 0..(withinS / FullSetStepS)) {
            val up = snapped + step * FullSetStepS
            if (up in available) return up
            val down = snapped - step * FullSetStepS
            if (down >= 0 && down in available) return down
        }
        return null
    }

    /** The picture for [second], from memory or read from the phone (null if missing). */
    @OptIn(ExperimentalResourceApi::class)
    suspend fun bitmap(second: Int): ImageBitmap? {
        decoded.remove(second)?.let { decoded[second] = it; return it }
        val bitmap = withContext(decodeDispatcher) {
            val bytes = SeekPreviewDisk.read(setId, "$second.jpg") ?: return@withContext null
            runCatching { bytes.decodeToImageBitmap() }.getOrNull()
        } ?: return null
        decoded[second] = bitmap
        while (decoded.size > MaxDecodedInMemory) decoded.remove(decoded.keys.first())
        return bitmap
    }

    /**
     * True while the background picture-makers are running and able to work, so the separate
     * "exact picture under the finger" reader can stay off (one connection and decoder fewer).
     */
    fun servesFinger(): Boolean =
        job?.isActive == true && !closed && aliveWorkers > 0 && blockedReason() == null

    private suspend fun worker(number: Int) {
        var source: SeekPreviewFrameSource? = null
        var failures = 0
        var idleSince: TimeSource.Monotonic.ValueTimeMark? = null
        try {
            while (scope.isActive && !closed) {
                val reason = pauseReason()
                if (reason != null) {
                    val open = source
                    if (open != null && reason != BufferingReason && reason != SettlingReason) {
                        closeSource(open)
                        source = null
                    }
                    if (reason != lastPause) {
                        lastPause = reason
                        InAppLogger.info(Tag, "paused: $reason (${available.size} saved)")
                    }
                    delay(PausePollMs)
                    continue
                }
                if (lastPause != null) {
                    InAppLogger.info(Tag, "carrying on (${available.size} saved)")
                    lastPause = null
                }
                // Fewer picture-makers for 4K/HDR, once the bar is covered, and when the phone is warm.
                val limit = workerLimit()
                if (number > limit) {
                    source?.let { open ->
                        closeSource(open)
                        source = null
                    }
                    delay(PausePollMs)
                    continue
                }
                val sweeper = !covered && (number == 1 || (number == 2 && limit >= 5))
                val second = queueLock.withLock {
                    if (sweeper) {
                        var next: Int? = null
                        while (next == null && sweepQueue.hasNext()) {
                            val candidate = sweepQueue.next()
                            if (isWanted(candidate)) next = candidate
                        }
                        if (next != null) {
                            inFlight += next
                            return@withLock next
                        }
                        if (!covered) {
                            covered = true
                            InAppLogger.info(
                                Tag,
                                "whole bar covered (a picture every minute) after ${started.elapsedNow().inWholeSeconds} s; " +
                                    "${available.size} saved",
                            )
                        }
                    }
                    val wanted = wantedAnchorS
                    if (wanted >= 0 && wanted != planAnchorS) {
                        planAnchorS = wanted
                        queue = plan(durationS, wanted).filter { isWanted(it) }.iterator()
                    }
                    var next: Int? = null
                    while (next == null && queue.hasNext()) {
                        val candidate = queue.next()
                        if (isWanted(candidate)) next = candidate
                    }
                    next?.also { inFlight += it }
                }
                if (second == null) {
                    // Nothing to do; wait (a drag or watching on can add close-ups) instead of
                    // stopping, and hang up the connection after a while so it costs nothing.
                    if (!caughtUpLogged && inFlight.isEmpty()) {
                        caughtUpLogged = true
                        InAppLogger.info(
                            Tag,
                            "caught up after ${started.elapsedNow().inWholeSeconds} s: ${baseLine()}, " +
                                "${available.size} saved in all${averageNote()}; waiting for drags",
                        )
                    }
                    val idle = idleSince ?: TimeSource.Monotonic.markNow().also { idleSince = it }
                    val open = source
                    if (open != null && idle.elapsedNow().inWholeMilliseconds >= IdleHangUpMs) {
                        closeSource(open)
                        source = null
                        if (verbose) InAppLogger.debug(Tag, "worker $number hung up (idle)")
                    }
                    delay(IdlePollMs)
                    continue
                }
                idleSince = null
                caughtUpLogged = false
                val mark = TimeSource.Monotonic.markNow()
                val result = try {
                    withContext(workDispatcher) {
                        val active = source ?: openSeekPreviewFrameSource(url, headers).also { source = it }
                            ?: throw IllegalStateException("no frame source for this stream")
                        val jpeg = active.frameJpeg(second * 1000L, FullSetWidthPx)
                        jpeg to active.lastTimings()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    queueLock.withLock {
                        inFlight -= second
                        failedSeconds += second
                    }
                    failures++
                    skippedErrors++
                    InAppLogger.warn(
                        Tag,
                        "worker $number: ${second}s failed after ${mark.elapsedNow().inWholeMilliseconds} ms: ${error.message}" +
                            (source?.lastTimings()?.let { " [$it]" } ?: ""),
                    )
                    if (failures >= WorkerGiveUpAfterFailures) {
                        InAppLogger.warn(Tag, "worker $number stopped after $failures failures in a row (stream may not allow jumping)")
                        return
                    }
                    continue
                }
                val bytes = result.first
                queueLock.withLock { inFlight -= second }
                if (bytes == null) {
                    InAppLogger.warn(Tag, "worker $number: this platform can't save pictures, stopping")
                    return
                }
                failures = 0
                val tookMs = mark.elapsedNow().inWholeMilliseconds
                if (!describedVideo) {
                    describedVideo = true
                    val description = source?.describe()
                    heavyVideo = isHeavyVideo(description)
                    InAppLogger.info(
                        Tag,
                        "video: ${description ?: "unknown"}; first picture ${bytes.size / 1024} KB in $tookMs ms" +
                            (result.second?.let { " [$it]" } ?: "") + "; " +
                            if (heavyVideo == true) "4K/HDR, so fewer picture-makers" else "up to ${PlayerSettingsRepository.uiState.value.seekPreviewMakers} picture-makers",
                    )
                }
                if (!SeekPreviewDisk.write(setId, "$second.jpg", bytes)) {
                    InAppLogger.warn(Tag, "worker $number: couldn't save ${second}s (phone storage?)")
                    continue
                }
                available += second
                made++
                pictureMsTotal += tookMs
                if (verbose) {
                    InAppLogger.debug(
                        Tag,
                        "worker $number${if (sweeper) " (whole bar)" else ""}: ${second}s in $tookMs ms, ${bytes.size / 1024} KB" +
                            (result.second?.let { " [$it]" } ?: ""),
                    )
                }
                logProgress()
            }
        } finally {
            aliveWorkers--
            source?.let { closeSource(it) }
        }
    }

    /** Hangs up a picture-maker's connection, even while its coroutine is being cancelled. */
    private suspend fun closeSource(active: SeekPreviewFrameSource) {
        runCatching { active.cancel() }
        runCatching { withContext(NonCancellable + workDispatcher) { active.close() } }
    }

    /** Not saved yet, not being made right now, and hasn't failed before. */
    private fun isWanted(second: Int): Boolean =
        second !in available && second !in inFlight && second !in failedSeconds

    private fun baseLine(): String {
        val grid = baseGrid(durationS)
        return "every 30 s: ${grid.count { it in available }}/${grid.size}"
    }

    private fun averageNote(): String =
        if (made > 0) ", ${pictureMsTotal / made} ms per picture on average" else ""

    private fun logProgress() {
        if (made % ProgressLogEvery == 0) {
            InAppLogger.info(
                Tag,
                "progress: ${available.size} saved (${baseLine()}), ${started.elapsedNow().inWholeSeconds} s" +
                    "${averageNote()}, centred on ${planAnchorS}s",
            )
        }
    }

    /** Why all picture-makers should wait right now, or null to carry on (warmth is in [workerLimit]). */
    private fun pauseReason(): String? {
        if (isBuffering()) {
            if (!settled) smoothSince = null // the 10 s of smooth playback start again after buffering
            return BufferingReason
        }
        return settleReason() ?: blockedReason()
    }

    /**
     * At the start, wait until the video has played smoothly for 10 s, so the picture-makers
     * don't compete with a heavy file (4K/HDR, TrueHD) while it starts (audio underruns were logged).
     * Dragging the bar skips the wait: then you want pictures now.
     */
    private fun settleReason(): String? {
        if (settled) return null
        if (isScrubbing()) {
            settled = true
            InAppLogger.info(Tag, "starting early: you're dragging the bar")
            return null
        }
        val since = smoothSince ?: TimeSource.Monotonic.markNow().also { smoothSince = it }
        if (since.elapsedNow().inWholeMilliseconds >= SettleBeforeStartMs) {
            settled = true
            InAppLogger.info(Tag, "video played smoothly for ${SettleBeforeStartMs / 1000} s: starting the picture-makers")
            return null
        }
        return SettlingReason
    }

    /** Reasons the picture-makers stay off for a while (not just a moment of buffering). */
    private fun blockedReason(): String? = when {
        !appActive -> "app in the background"
        SeekPreviewMemoryPressure.isActive() -> "memory is low"
        seekPreviewLowPowerMode() -> "Low Power Mode"
        seekPreviewBatteryLow() -> "battery below 20% (not charging)"
        seekPreviewThermalLevel() >= 3 -> "the phone is very hot"
        !local && !seekPreviewOnWifiOrCable() && !PlayerSettingsRepository.uiState.value.seekPreviewMobileDataEnabled ->
            "on mobile data (\"Seek-bar previews on mobile data\" is off)"
        else -> null
    }

    /**
     * How many picture-makers may work right now: the chosen number for 1080p, half of it for 4K/HDR or while the size is unknown;
     * half once the whole bar has a picture every minute (unless you're dragging); half when the phone
     * is warm, 1 when hot. Logs each change with the reason.
     */
    private fun workerLimit(): Int {
        val thermal = seekPreviewThermalLevel()
        if (thermal != lastThermal) {
            if (lastThermal >= 0) InAppLogger.info(Tag, "phone is now ${thermalName(thermal)} (was ${thermalName(lastThermal)})")
            else InAppLogger.info(Tag, "phone temperature: ${thermalName(thermal)}")
            lastThermal = thermal
        }
        val chosen = PlayerSettingsRepository.uiState.value.seekPreviewMakers
            .coerceIn(MinSeekPreviewMakers, MaxSeekPreviewMakers)
        val reduced = ((chosen + 1) / 2).coerceAtLeast(1)
        var limit = when (heavyVideo) {
            true, null -> reduced
            false -> chosen
        }
        val reasons = mutableListOf(
            when (heavyVideo) {
                true -> "4K/HDR video"
                false -> "1080p or smaller"
                null -> "video size not known yet"
            },
        )
        if (covered && !isScrubbing() && limit > reduced) {
            limit = reduced
            reasons += "bar already covered, filling gaps gently"
        }
        when {
            thermal >= 2 -> { limit = 1; reasons += "phone is hot" }
            thermal == 1 -> { limit = (limit + 1) / 2; reasons += "phone is warm" }
        }
        val note = "$limit picture-makers (${reasons.joinToString(", ")})"
        if (note != lastLimitNote) {
            lastLimitNote = note
            InAppLogger.info(Tag, "using $note")
        }
        return limit
    }

    private fun isHeavyVideo(description: String?): Boolean? {
        description ?: return null
        val width = Regex("(\\d+)x(\\d+)").find(description)?.groupValues?.get(1)?.toIntOrNull()
        return (width != null && width > 2000) ||
            description.contains("HDR") || description.contains("HLG") || description.contains("Dolby Vision")
    }

    /** The whole-bar pass: every 5 minutes, then every minute, each from where you are outward. */
    private fun sweepPlan(durationS: Int, anchorS: Int): List<Int> {
        val last = (durationS - 2).coerceAtLeast(0)
        val grid = (0..last step FullSetStepS).toList()
        val ordered = LinkedHashSet<Int>()
        grid.filter { it % 300 == 0 }.sortedBy { abs(it - anchorS) }.forEach { ordered += it }
        grid.filter { it % 60 == 0 }.sortedBy { abs(it - anchorS) }.forEach { ordered += it }
        return ordered.toList()
    }

    /**
     * Every 10 s for a minute each way around [anchorS] (where you're playing or dragging), then
     * the 30-s background grid: every 5 minutes, every minute, every 30 s, each outward from [anchorS].
     * 10-s pictures elsewhere are only made when you drag there (a third of the work of a full 10-s set).
     */
    private fun plan(durationS: Int, anchorS: Int): List<Int> {
        val grid = fullGrid(durationS)
        val anchor = (anchorS / FullSetStepS) * FullSetStepS
        val ordered = LinkedHashSet<Int>()
        fun add(list: List<Int>) = list.sortedBy { abs(it - anchor) }.forEach { ordered += it }
        add(grid.filter { abs(it - anchor) <= FineAroundS })
        add(grid.filter { it % 300 == 0 })
        add(grid.filter { it % 60 == 0 })
        add(grid.filter { it % BaseStepS == 0 })
        return ordered.toList()
    }

    private fun fullGrid(durationS: Int): List<Int> =
        (0..(durationS - 2).coerceAtLeast(0) step FullSetStepS).toList()

    private fun baseGrid(durationS: Int): List<Int> = fullGrid(durationS).filter { it % BaseStepS == 0 }

    private fun loadExisting() {
        SeekPreviewDisk.list(setId).forEach { name ->
            name.removeSuffix(".jpg").takeIf { it != name }?.toIntOrNull()?.let { available += it }
        }
    }

    private fun writeMeta(durationS: Int) {
        if (SeekPreviewDisk.read(setId, "meta.txt") != null) return
        val text = "content=${contentKey.orEmpty()}\nlink=$linkKey\nlocal=$local\ncreated=${nowMs()}\nduration=$durationS\n"
        SeekPreviewDisk.write(setId, "meta.txt", text.encodeToByteArray())
    }

    companion object {
        private var cleanedThisRun = false

        private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

        private fun rememberedLink(contentKey: String): com.nuvio.app.features.streams.CachedStreamLink? {
            val settings = PlayerSettingsRepository.uiState.value
            if (!settings.streamReuseLastLinkEnabled) return null
            return StreamLinkCacheRepository.getValid(contentKey, settings.streamReuseLastLinkCacheHours * 60L * 60L * 1000L)
        }

        private fun linkIdentity(link: com.nuvio.app.features.streams.CachedStreamLink): String =
            hash64("${link.url.substringBefore('?')}|${link.filename.orEmpty()}|${link.videoSize ?: 0}|${link.infoHash.orEmpty()}|${link.cachedAtMs}")

        /**
         * Deletes sets the app no longer remembers the link for (expired, or replaced by another
         * link), sets without a remembered link after 24 h, then the oldest ones past 1.5 GB.
         */
        fun cleanUp(keep: String?) {
            if (cleanedThisRun) return
            cleanedThisRun = true
            val now = nowMs()
            val kept = mutableListOf<Pair<String, Long>>()
            var deleted = 0
            for (set in SeekPreviewDisk.listSets()) {
                if (set == keep) continue
                val meta = SeekPreviewDisk.read(set, "meta.txt")?.decodeToString()
                    ?.lines()?.filter { '=' in it }?.associate { it.substringBefore('=') to it.substringAfter('=') }
                val created = meta?.get("created")?.toLongOrNull() ?: 0L
                val content = meta?.get("content").orEmpty()
                val link = meta?.get("link").orEmpty()
                val stillValid = when {
                    meta == null -> false
                    link.isNotEmpty() && content.isNotEmpty() ->
                        rememberedLink(content)?.let(::linkIdentity) == link
                    else -> now - created < NoLinkKeepMs
                }
                if (stillValid) kept += set to created else {
                    SeekPreviewDisk.delete(set)
                    deleted++
                }
            }
            var total = kept.sumOf { SeekPreviewDisk.sizeBytes(it.first) }
            for ((set, _) in kept.sortedBy { it.second }) {
                if (total <= MaxTotalBytes) break
                val size = SeekPreviewDisk.sizeBytes(set)
                SeekPreviewDisk.delete(set)
                total -= size
                deleted++
            }
            InAppLogger.info(Tag, "clean-up: ${kept.size} sets kept (${total / 1024 / 1024} MB), $deleted removed")
        }

        /** Settings button: removes every saved set. */
        fun clearAll(): Int {
            val sets = SeekPreviewDisk.listSets()
            sets.forEach(SeekPreviewDisk::delete)
            InAppLogger.info(Tag, "cleared all seek-bar pictures (${sets.size} sets)")
            return sets.size
        }

        private fun hash64(text: String): String {
            var hash = -0x340d631b7bdddcdbL // FNV-1a 64-bit offset basis
            for (char in text) {
                hash = hash xor char.code.toLong()
                hash *= 0x100000001b3L
            }
            return hash.toULong().toString(16)
        }
    }
}
