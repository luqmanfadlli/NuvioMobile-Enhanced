package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmartStreamRankingTest {
    private val movieSeconds = 145 * 60

    private fun device(memoryMb: Int = 7_680, onWifi: Boolean = true) = SmartDeviceProfile(
        screen = SmartScreenInfo(
            longSidePx = 2_622,
            shortSidePx = 1_206,
            hdrFormats = SmartHdr.entries.toSet(),
            hevcHardware = true,
            av1Hardware = true,
            decodes4k = true,
            externalDisplay = false,
            isTablet = false,
        ),
        onWifi = onWifi,
        memoryMb = memoryMb,
    )

    private fun stream(
        gb: Double?,
        resolution: SmartResolution? = SmartResolution.UHD4K,
        hdr: SmartHdr? = null,
        codec: SmartCodec? = SmartCodec.HEVC,
        audio: Set<SmartAudio> = emptySet(),
        source: SmartSource? = null,
        instant: SmartInstant = SmartInstant.YES,
        languages: Set<String> = emptySet(),
    ) = SmartStreamInfo(
        resolution = resolution,
        hdr = hdr,
        codec = codec,
        audio = audio,
        source = source,
        sizeBytes = gb?.let { (it * 1_000_000_000).toLong() },
        instant = instant,
        isLowQuality = false,
        languages = SmartStreamLanguages(languages, multiAudio = false),
    )

    private val lossless = setOf(SmartAudio.DTS_TRUEHD)
    private val remuxAtmos = stream(95.1, hdr = SmartHdr.DOLBY_VISION, audio = lossless + SmartAudio.ATMOS, source = SmartSource.REMUX)
    private val remux = stream(95.1, hdr = SmartHdr.DOLBY_VISION, audio = lossless, source = SmartSource.REMUX)
    private val hdr10 = stream(34.4, hdr = SmartHdr.HDR10, audio = lossless, source = SmartSource.BLURAY)
    private val unknown = stream(28.6)
    private val compressed = stream(5.54, hdr = SmartHdr.DOLBY_VISION, audio = setOf(SmartAudio.DOLBY_DIGITAL), source = SmartSource.WEBDL)
    private val reported = listOf(remuxAtmos, remux, hdr10, unknown, unknown, compressed)

    private fun best(
        streams: List<SmartStreamInfo>,
        profile: SmartQualityProfile,
        device: SmartDeviceProfile = device(),
        limit: SmartResolutionLimit = SmartResolutionLimit.AUTO,
        languages: List<String> = emptyList(),
        runtimeSeconds: Int = movieSeconds,
    ): SmartStreamInfo {
        val target = SmartStreamRanking
            .target(device, SmartStreamSettings(qualityProfile = profile, resolutionLimit = limit))
            .copy(languages = languages)
        return streams.maxBy { SmartStreamRanking.score(it, device, target, runtimeSeconds) }
    }

    @Test
    fun everyProfilePicksItsOwnStreamFromTheReportedList() {
        assertEquals(compressed, best(reported, SmartQualityProfile.EFFICIENCY))
        assertEquals(hdr10, best(reported, SmartQualityProfile.BALANCED))
        assertEquals(remuxAtmos, best(reported, SmartQualityProfile.MAXIMUM))
        assertEquals(hdr10, best(reported, SmartQualityProfile.BALANCED, runtimeSeconds = 120 * 60))
    }

    @Test
    fun balancedPrefersAGoodWebReleaseOverBothExtremes() {
        val web = stream(16.0, hdr = SmartHdr.DOLBY_VISION, audio = setOf(SmartAudio.DOLBY_DIGITAL), source = SmartSource.WEBDL)
        assertEquals(web, best(reported + web, SmartQualityProfile.BALANCED))
    }

    @Test
    fun savingMobileDataIgnoresTheProfile() {
        val mobile = device(onWifi = false)
        assertEquals(compressed, best(reported, SmartQualityProfile.MAXIMUM, device = mobile))
    }

    @Test
    fun maximumStaysAwayFromHeavyFilesOnLimitedMemory() {
        val web = stream(16.0, hdr = SmartHdr.DOLBY_VISION, audio = setOf(SmartAudio.DOLBY_DIGITAL), source = SmartSource.WEBDL)
        assertEquals(web, best(reported + web, SmartQualityProfile.MAXIMUM, device = device(memoryMb = 4_096)))
    }

    @Test
    fun instantLanguageAndResolutionLimitStayAheadOfTheProfile() {
        SmartQualityProfile.entries.forEach { profile ->
            val instant = compressed.copy(sizeBytes = 16_000_000_000)
            assertEquals(instant, best(listOf(remuxAtmos.copy(instant = SmartInstant.NO), instant), profile))

            val spoken = instant.copy(languages = SmartStreamLanguages(setOf("id"), multiAudio = false))
            val foreign = remuxAtmos.copy(languages = SmartStreamLanguages(setOf("en"), multiAudio = false))
            assertEquals(spoken, best(listOf(foreign, spoken), profile, languages = listOf("id")))

            val fullHd = stream(8.0, resolution = SmartResolution.FHD1080, codec = SmartCodec.H264, source = SmartSource.WEBDL)
            assertEquals(fullHd, best(listOf(remuxAtmos, fullHd), profile, limit = SmartResolutionLimit.P1080))
        }
    }

    @Test
    fun theProfileIsSavedAndOlderSettingsStayBalanced() {
        val saved = SmartStreamSettingsRepository.encode(SmartStreamSettings(qualityProfile = SmartQualityProfile.MAXIMUM))
        assertEquals(SmartQualityProfile.MAXIMUM, SmartStreamSettingsRepository.decode(saved).qualityProfile)
        assertEquals(SmartQualityProfile.BALANCED, SmartStreamSettingsRepository.decode("sort=BEST_MATCH;mobile=SAVE_DATA").qualityProfile)
        assertTrue(SmartStreamSettingsRepository.decode(null).qualityProfile == SmartQualityProfile.BALANCED)
    }

    @Test
    fun downloadCountsAreNotReadAsResolution() {
        assertEquals(SmartResolution.FHD1080, SmartStreamQuality.resolutionOf("1080p BluRay · ⇩ 3.4K"))
        assertEquals(SmartResolution.HD720, SmartStreamQuality.resolutionOf("720p · 👤 4K"))
        assertEquals(null, SmartStreamQuality.resolutionOf("70% match · ⇩ 14,4K"))
        listOf("Movie.1942.4K.x265", "Show.S01E05.4K.WEB-DL", "4K HDR", "⚡ 4K", "Film 2160p ⇩ 3.4K").forEach {
            assertEquals(SmartResolution.UHD4K, SmartStreamQuality.resolutionOf(it), it)
        }
    }

    @Test
    fun playBestIsTheFirstPlayableStreamOfTheListShown() {
        fun item(name: String, addon: String, url: String? = "https://example.com/$name") =
            StreamItem(name = name, url = url, addonName = addon, addonId = addon)
        val big = item("Film 2160p HEVC Remux instant 90 GB", "a")
        val web = item("Film 1080p WEB-DL H264 instant 6 GB", "a")
        val cam = item("Film 1080p HDCAM instant 2 GB", "b")
        val small = item("Film 720p WEB-DL H264 instant 2 GB", "b")
        val broken = item("Film 2160p HEVC WEB-DL instant 16 GB", "b", url = null)
        val state = StreamsUiState(
            groups = listOf(
                AddonStreamGroup(addonName = "a", addonId = "a", streams = listOf(big, web)),
                AddonStreamGroup(addonName = "b", addonId = "b", streams = listOf(broken, cam, small)),
            ),
        )
        fun result(shown: StreamsUiState, filters: SmartStreamFilters) = SmartStreamRanking.compute(
            listState = shown,
            settings = SmartStreamSettings(filters = filters),
            device = device(),
            debridEnabled = false,
            runtimeSeconds = movieSeconds,
        )
        val everything = SmartStreamFilters(hideLowQuality = false)
        listOf(
            result(state, everything),
            result(state, SmartStreamFilters(maxSizeGb = 10)),
            result(state.copy(selectedFilter = "b"), everything),
        ).forEach { assertEquals(it.sortedStreams?.first(), it.best?.stream) }
        assertEquals(web, result(state, SmartStreamFilters(maxSizeGb = 10)).best?.stream)
        assertEquals(small, result(state.copy(selectedFilter = "b"), everything).best?.stream)
        assertEquals(broken, result(state, everything).sortedStreams?.last())
    }
}
