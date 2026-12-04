package com.nuvio.app.features.streams

import com.nuvio.app.features.downloads.DownloadPreferredResolution
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamSourcePrefillSelectorTest {
    private fun stream(name: String, size: Long? = null, bingeGroup: String? = null) = StreamItem(
        name = name,
        url = "https://example.test/${name.replace(' ', '-')}.mkv",
        addonName = "Test",
        addonId = "test",
        behaviorHints = StreamBehaviorHints(videoSize = size, bingeGroup = bingeGroup),
    )

    @Test fun `default remains 1080p and follow addon order preserves AIOStreams top-to-bottom order`() {
        assertEquals(DownloadPreferredResolution.P1080, DownloadPreferredResolution.DEFAULT)
        val streams = listOf(
            stream("2160p Remux Top", 80_000_000),
            stream("1080p BluRay Second", 45_000_000),
            stream("720p Small", 8_000_000),
        )
        assertEquals(
            "2160p Remux Top",
            StreamSourcePrefillSelector.selectForBatch(streams, DownloadPreferredResolution.FOLLOW_ADDON_ORDER)?.stream?.name,
        )
        val lowerFirst = listOf(
            stream("720p Top Ranked", 10_000_000),
            stream("2160p Second Ranked", 90_000_000),
        )
        assertEquals(
            "720p Top Ranked",
            StreamSourcePrefillSelector.selectForBatch(lowerFirst, DownloadPreferredResolution.FOLLOW_ADDON_ORDER)?.stream?.name,
        )
    }

    @Test fun `explicit resolution acts as cap preserving top-to-bottom order at or below cap`() {
        val streams = listOf(
            stream("2160p Remux Top", 80_000_000),
            stream("1080p BluRay Second", 45_000_000),
            stream("1080p WEBRip Smallest Bottom", 12_000_000),
            stream("720p Small", 8_000_000),
        )
        assertEquals(
            "1080p BluRay Second",
            StreamSourcePrefillSelector.selectForBatch(streams, DownloadPreferredResolution.P1080)?.stream?.name,
        )
    }

    @Test fun `falls back to smallest higher resolution when nothing exists at or below cap`() {
        val streams = listOf(
            stream("2160p Top", 70_000_000),
            stream("1080p Top", 30_000_000),
            stream("1080p Bottom", 25_000_000),
        )
        assertEquals(
            "1080p Top",
            StreamSourcePrefillSelector.selectForBatch(streams, DownloadPreferredResolution.P720)?.stream?.name,
        )
    }

    @Test fun `unknown resolution preserves top-to-bottom order`() {
        val streams = listOf(stream("WEB-DL Top", 35_000_000), stream("BluRay Bottom", 20_000_000))
        assertEquals("WEB-DL Top", StreamSourcePrefillSelector.selectForBatch(streams)?.stream?.name)
    }

    @Test fun `matches preferred bingeGroup across batch episodes`() {
        val streams = listOf(
            stream("1080p GroupA", 40_000_000, bingeGroup = "aiostreams-a"),
            stream("1080p GroupB", 42_000_000, bingeGroup = "aiostreams-b"),
        )
        assertEquals(
            "1080p GroupB",
            StreamSourcePrefillSelector.selectForBatch(
                streams = streams,
                preferredResolution = DownloadPreferredResolution.P1080,
                preferredBingeGroup = "aiostreams-b",
            )?.stream?.name,
        )
    }

    @Test fun `skips a torrent when debrid cannot resolve it`() {
        // No debrid is configured in tests, so the torrent has no way to become a download.
        val torrent = StreamItem(
            name = "1080p torrent",
            infoHash = "0123456789abcdef0123456789abcdef01234567",
            addonName = "Test",
            addonId = "addon:test",
            behaviorHints = StreamBehaviorHints(videoSize = 20_000_000),
        )
        val streams = listOf(torrent, stream("1080p direct", 40_000_000))
        assertEquals("1080p direct", StreamSourcePrefillSelector.selectForBatch(streams, DownloadPreferredResolution.P1080)?.stream?.name)
    }
}
