package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmartDownloadsTest {

    @Test
    fun watchedThresholdAndNextEpisodeResolution() {
        assertFalse(isSmartDownloadWatched(positionMs = 89_000L, durationMs = 100_000L, isEnded = false))
        assertTrue(isSmartDownloadWatched(positionMs = 90_000L, durationMs = 100_000L, isEnded = false))
        assertTrue(isSmartDownloadWatched(positionMs = 10_000L, durationMs = 100_000L, isEnded = true))
        assertFalse(isSmartDownloadWatched(positionMs = 5_000L, durationMs = 5_000L, isEnded = true))
        assertFalse(isSmartDownloadWatched(positionMs = 0L, durationMs = 0L, isEnded = true))

        val videos = listOf(
            MetaVideo(id = "s0e1", title = "Special", season = 0, episode = 1),
            MetaVideo(id = "s1e1", title = "Ep 1", season = 1, episode = 1),
            MetaVideo(id = "s1e2", title = "Ep 2", season = 1, episode = 2, released = "2020-01-01"),
            MetaVideo(id = "s1e3", title = "Ep 3", season = 1, episode = 3, released = "2020-01-02"),
            MetaVideo(id = "s1e4", title = "Ep 4 Unaired", season = 1, episode = 4, released = "2099-01-01"),
            MetaVideo(id = "s2e1", title = "S2 Ep 1", season = 2, episode = 1, released = "2021-01-01"),
        )
        assertEquals("s1e2", assertNotNull(findNextEpisodeForSmartDownload(videos, 1, 1)).id)
        assertEquals(
            "s2e1",
            assertNotNull(
                findNextEpisodeForSmartDownload(
                    videos = videos,
                    currentSeason = 1,
                    currentEpisode = 1,
                    isAlreadyDownloaded = { season, episode -> season == 1 && episode in 2..3 },
                ),
            ).id,
        )
        assertEquals("s2e1", assertNotNull(findNextEpisodeForSmartDownload(videos, 1, 3)).id)
        assertNull(findNextEpisodeForSmartDownload(videos, 2, 1))
        assertNull(findNextEpisodeForSmartDownload(videos, 0, 1))
    }

    @Test
    fun configurableTriggerDecoupledFromWatchedDelete() {
        assertFalse(SmartDownloadsSettings().autoDeleteWatched)
        assertFalse(SmartDownloadsSettings().autoDownloadNext)
        assertEquals(25, SmartDownloadsSettings().autoDownloadTriggerPercent)
        assertEquals(listOf(5, 10, 25, 50, 75, 90), SmartDownloadsSettings.TRIGGER_PERCENT_OPTIONS)
        assertEquals(5, SmartDownloadsSettings.normalizeTriggerPercent(1))
        assertEquals(25, SmartDownloadsSettings.normalizeTriggerPercent(25))
        assertEquals(50, SmartDownloadsSettings.normalizeTriggerPercent(48))
        assertEquals(90, SmartDownloadsSettings.normalizeTriggerPercent(100))

        val durationMs = 1_200_000L
        assertTrue(shouldTriggerSmartAutoDownload(60_000L, durationMs, isEnded = false, triggerPercent = 5))
        assertFalse(shouldTriggerSmartAutoDownload(60_000L, durationMs, isEnded = false, triggerPercent = 25))
        assertFalse(isSmartDownloadWatched(60_000L, durationMs, isEnded = false))

        assertTrue(shouldTriggerSmartAutoDownload(300_000L, durationMs, isEnded = false, triggerPercent = 25))
        assertFalse(shouldTriggerSmartAutoDownload(300_000L, durationMs, isEnded = false, triggerPercent = 50))
        assertFalse(isSmartDownloadWatched(300_000L, durationMs, isEnded = false))

        assertFalse(shouldTriggerSmartAutoDownload(10_000L, 10_000L, isEnded = true, triggerPercent = 5))
        assertFalse(shouldTriggerSmartAutoDownload(0L, 0L, isEnded = true, triggerPercent = 5))
        assertTrue(shouldTriggerSmartAutoDownload(10_000L, durationMs, isEnded = true, triggerPercent = 90))
    }

    @Test
    fun localDownloadSourceGatingAndInMemoryLookup() {
        assertTrue(isLocalDownloadSourceUrl("file:///storage/emulated/0/ep1.mkv"))
        assertTrue(isLocalDownloadSourceUrl("content://com.android.externalstorage.documents/document/ep1.mkv"))
        assertFalse(isLocalDownloadSourceUrl("https://cdn.example.com/ep1.mkv"))
        assertFalse(isLocalDownloadSourceUrl("http://127.0.0.1:8080/stream.mkv"))

        val completed = DownloadItem(
            id = "dl-1",
            contentType = "series",
            parentMetaId = "tt123",
            parentMetaType = "series",
            videoId = "tt123:1:1",
            title = "Show",
            seasonNumber = 1,
            episodeNumber = 1,
            streamTitle = "1080p",
            providerName = "Addon",
            sourceUrl = "https://cdn.example.com/ep1.mkv",
            localFileUri = "file:///downloads/ep1.mkv",
            fileName = "ep1.mkv",
            status = DownloadStatus.Completed,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val downloading = completed.copy(id = "dl-2", status = DownloadStatus.Downloading)

        assertNull(
            findCompletedDownloadInMemory(
                items = listOf(completed),
                sourceUrl = "https://cdn.example.com/ep1.mkv",
                parentMetaId = "tt123",
                season = 1,
                episode = 1,
                videoId = "tt123:1:1",
            ),
        )
        assertNull(
            findCompletedDownloadInMemory(
                items = listOf(downloading),
                sourceUrl = "file:///downloads/ep1.mkv",
                parentMetaId = "tt123",
                season = 1,
                episode = 1,
                videoId = "tt123:1:1",
            ),
        )
        assertEquals(
            "dl-1",
            assertNotNull(
                findCompletedDownloadInMemory(
                    items = listOf(completed),
                    sourceUrl = "file:///downloads/ep1.mkv",
                    parentMetaId = "tt123",
                    season = 1,
                    episode = 1,
                    videoId = "tt123:1:1",
                ),
            ).id,
        )
    }

    @Test
    fun fallbackNextEpisodeRejectsSpecialsEarlierShuffleAndUnaired() {
        val special = NextEpisodeInfo(
            videoId = "tt123:0:2",
            season = 0,
            episode = 2,
            title = "OVA 2",
            hasAired = true,
        )
        val shuffledEarlier = NextEpisodeInfo(
            videoId = "tt123:1:1",
            season = 1,
            episode = 1,
            title = "Ep 1",
            hasAired = true,
        )
        val unaired = NextEpisodeInfo(
            videoId = "tt123:1:4",
            season = 1,
            episode = 4,
            title = "Ep 4",
            hasAired = false,
        )
        val validNext = NextEpisodeInfo(
            videoId = "tt123:1:4",
            season = 1,
            episode = 4,
            title = "Ep 4",
            hasAired = true,
        )

        assertNull(filterSmartFallbackNextEpisode(special, currentSeason = 0, currentEpisode = 1))
        assertNull(filterSmartFallbackNextEpisode(special, currentSeason = 1, currentEpisode = 1))
        assertNull(filterSmartFallbackNextEpisode(shuffledEarlier, currentSeason = 1, currentEpisode = 3))
        assertNull(filterSmartFallbackNextEpisode(unaired, currentSeason = 1, currentEpisode = 3))
        assertEquals("tt123:1:4", assertNotNull(filterSmartFallbackNextEpisode(validNext, currentSeason = 1, currentEpisode = 3)).id)
    }

    @Test
    fun pendingDeletionTrackerRespectsScrubBackToggleOffAndCrossEpisodeEnter() {
        val tracker = SmartPendingDeletionTracker()

        tracker.markWatched("ep1")
        tracker.unmarkWatched("ep1")
        assertTrue(tracker.isEmpty())

        tracker.markWatched("ep1")
        assertEquals(emptyList(), tracker.drainAll(autoDeleteEnabled = false))
        assertTrue(tracker.isEmpty())

        tracker.markWatched("ep1")
        assertEquals(emptyList(), tracker.drainExcept(keepDownloadId = "ep1", autoDeleteEnabled = true))
        assertEquals(1, tracker.size())

        assertEquals(listOf("ep1"), tracker.drainExcept(keepDownloadId = "ep2", autoDeleteEnabled = true))
        assertTrue(tracker.isEmpty())
    }

    @Test
    fun retryTrackerAllowsRetryAfterTransientFailureAndLocksOnTerminalOutcomes() {
        val tracker = SmartNextAttemptTracker(retryCooldownMs = 60_000L)
        val key = "dl1|tt123|1|1"

        assertTrue(tracker.tryStart(key, nowMs = 1_000L))
        assertTrue(tracker.isInFlight(key))
        assertFalse(tracker.tryStart(key, nowMs = 2_000L))

        tracker.finish(key, SmartNextAttemptOutcome.TRANSIENT_FAILURE, nowMs = 5_000L)
        assertFalse(tracker.isInFlight(key))
        assertFalse(tracker.isQueued(key))

        assertFalse(tracker.tryStart(key, nowMs = 10_000L, bypassCooldown = false))
        assertTrue(tracker.tryStart(key, nowMs = 10_000L, bypassCooldown = true))

        tracker.finish(key, SmartNextAttemptOutcome.DEFERRED_OFFLINE, nowMs = 12_000L)
        assertFalse(tracker.isQueued(key))
        assertTrue(tracker.tryStart(key, nowMs = 13_000L, bypassCooldown = false))

        tracker.finish(key, SmartNextAttemptOutcome.TRANSIENT_FAILURE, nowMs = 20_000L)
        assertTrue(tracker.tryStart(key, nowMs = 80_000L, bypassCooldown = false))

        tracker.finish(key, SmartNextAttemptOutcome.QUEUED, nowMs = 85_000L)
        assertTrue(tracker.isQueued(key))
        assertFalse(tracker.tryStart(key, nowMs = 200_000L, bypassCooldown = true))

        val key2 = "dl2|tt123|1|2"
        assertTrue(tracker.tryStart(key2, nowMs = 1_000L))
        tracker.finish(key2, SmartNextAttemptOutcome.ALREADY_DOWNLOADED, nowMs = 2_000L)
        assertTrue(tracker.isQueued(key2))
        assertFalse(tracker.tryStart(key2, nowMs = 100_000L, bypassCooldown = true))

        val finaleKey = "dl3|tt123|2|12"
        assertTrue(tracker.tryStart(finaleKey, nowMs = 1_000L))
        tracker.finish(finaleKey, SmartNextAttemptOutcome.NO_NEXT_EPISODE, nowMs = 2_000L)
        assertTrue(tracker.isQueued(finaleKey))
        assertFalse(tracker.tryStart(finaleKey, nowMs = 200_000L, bypassCooldown = true))
    }

    @Test
    fun candidateRankingPromotesPreferredBingeGroupAndPreservesFallback() {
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
        val ranked = rankSmartDownloadCandidates(
            streams = streams,
            preferredResolution = DownloadPreferredResolution.P1080,
            preferredBingeGroup = "group-target",
        )
        assertEquals(2, ranked.size)
        assertEquals("https://cdn.example.com/match.mkv", ranked[0].url)
        assertEquals("https://cdn.example.com/other.mkv", ranked[1].url)
    }
}
