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
}
