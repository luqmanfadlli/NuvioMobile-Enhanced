package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class PlayerSleepTimerTest {
    @Test
    fun remainingTimeRoundsUpToWholeMinutes() {
        assertEquals(15, remainingSleepTimerMinutes(15.minutes))
        assertEquals(15, remainingSleepTimerMinutes(14.minutes + 1.seconds))
        assertEquals(1, remainingSleepTimerMinutes(1.seconds))
        assertEquals(0, remainingSleepTimerMinutes(Duration.ZERO))
        assertEquals(0, remainingSleepTimerMinutes(-5.seconds))
    }

    @Test
    fun endOfEpisodeIsClearedOnlyAfterTheEpisodeFinished() {
        assertNull(sleepTimerAfterEpisodeSwitch(PlayerSleepTimer.EndOfEpisode, previousEpisodeFinished = true))
        assertEquals(
            PlayerSleepTimer.EndOfEpisode,
            sleepTimerAfterEpisodeSwitch(PlayerSleepTimer.EndOfEpisode, previousEpisodeFinished = false),
        )
    }

    @Test
    fun minuteTimerSurvivesEpisodeSwitches() {
        val timer = PlayerSleepTimer.After(30)
        assertEquals(timer, sleepTimerAfterEpisodeSwitch(timer, previousEpisodeFinished = true))
    }

    @Test
    fun savedToolbarLayoutsGetTheButtonBehindTheArrow() {
        val decoded = PlayerToolbarLayout.decode("speed:v,subtitles:v;v2;align=left")
        assertTrue(PlayerToolbarButton.SLEEP_TIMER in decoded.overflowButtons)
    }
}
