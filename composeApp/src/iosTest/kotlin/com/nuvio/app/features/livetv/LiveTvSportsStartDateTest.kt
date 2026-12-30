package com.nuvio.app.features.livetv

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals

class LiveTvSportsStartDateTest {
    private fun millis(date: String) =
        LocalDateTime.parse(date).toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()

    private val now = millis("2026-12-30T12:00:00")
    private val kickOff = millis("2027-01-02T16:30:00")

    @Test
    fun aGameOnAnotherDayShowsTheDateInTheOrderOfTheRegion() {
        assertEquals("1/2 16:30", formatSportsStart(kickOff, now, "en-US"))
        assertEquals("02/01 16:30", formatSportsStart(kickOff, now, "en-GB"))
    }

    @Test
    fun aGameTodayShowsOnlyTheTime() {
        assertEquals("16:30", formatSportsStart(millis("2026-12-30T16:30:00"), now, "en-US"))
    }
}
