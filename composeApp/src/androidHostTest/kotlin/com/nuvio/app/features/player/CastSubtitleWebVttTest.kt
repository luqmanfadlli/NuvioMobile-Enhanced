package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CastSubtitleWebVttTest {

    @Test
    fun timestampsUseWebVttFormatAndKeepCountingHours() {
        assertEquals("00:00:00.000", CastSubtitleWebVtt.timestamp(0L))
        assertEquals("01:02:03.004", CastSubtitleWebVtt.timestamp(3_723_004L))
        assertEquals("100:00:00.000", CastSubtitleWebVtt.timestamp(360_000_000L))
        assertEquals("00:00:00.000", CastSubtitleWebVtt.timestamp(-5L))
    }

    @Test
    fun buildWritesCuesInStartOrder() {
        val vtt = CastSubtitleWebVtt.build(
            listOf(
                CastSubtitleCue(5_000L, 6_000L, "Second"),
                CastSubtitleCue(1_000L, 2_500L, "First\nline two"),
            ),
        )

        assertEquals(
            "WEBVTT\n\n" +
                "00:00:01.000 --> 00:00:02.500\nFirst\nline two\n\n" +
                "00:00:05.000 --> 00:00:06.000\nSecond\n\n",
            vtt,
        )
    }

    @Test
    fun positiveDelayShowsLinesLater() {
        val vtt = CastSubtitleWebVtt.build(listOf(CastSubtitleCue(1_000L, 2_000L, "Hi")), offsetMs = 1_500L)

        assertEquals("WEBVTT\n\n00:00:02.500 --> 00:00:03.500\nHi\n\n", vtt)
    }

    @Test
    fun negativeDelayDropsLinesBeforeTheStartAndClampsOverlappingOnes() {
        val vtt = CastSubtitleWebVtt.build(
            listOf(
                CastSubtitleCue(500L, 900L, "Gone"),
                CastSubtitleCue(800L, 3_000L, "Clamped"),
            ),
            offsetMs = -1_000L,
        )

        assertEquals("WEBVTT\n\n00:00:00.000 --> 00:00:02.000\nClamped\n\n", vtt)
    }

    @Test
    fun blankLinesAndArrowsCannotBreakTheCueStructure() {
        val vtt = CastSubtitleWebVtt.build(
            listOf(
                CastSubtitleCue(0L, 1_000L, "Top\r\n\r\n  \nBottom --> end"),
                CastSubtitleCue(2_000L, 3_000L, " \n "),
            ),
        )

        assertEquals("WEBVTT\n\n00:00:00.000 --> 00:00:01.000\nTop\nBottom --&gt; end\n\n", vtt)
    }

    @Test
    fun emptyInputIsStillAValidFile() {
        assertEquals("WEBVTT\n\n", CastSubtitleWebVtt.build(emptyList()))
    }

    @Test
    fun escapeHandlesMarkupCharacters() {
        assertEquals("Tom &amp; Jerry &lt;3 &gt;", CastSubtitleWebVtt.escape("Tom & Jerry <3 >"))
        assertEquals("plain", CastSubtitleWebVtt.escape("plain"))
    }

    @Test
    fun variantRoundTripsThroughItsPathSegment() {
        val variants = listOf(
            CastSubtitleVariant(delayMs = 0, retimeGeneration = 0L, stripSdh = false),
            CastSubtitleVariant(delayMs = -12_300, retimeGeneration = 7L, stripSdh = true),
            CastSubtitleVariant(delayMs = 60_000, retimeGeneration = 123_456L, stripSdh = false),
        )

        for (variant in variants) {
            assertEquals(variant, CastSubtitleVariant.parse(variant.pathSegment))
        }
        assertEquals("d-12300-r7-s1", variants[1].pathSegment)
    }

    @Test
    fun variantRejectsAnythingElse() {
        assertNull(CastSubtitleVariant.parse(""))
        assertNull(CastSubtitleVariant.parse("d1-r1"))
        assertNull(CastSubtitleVariant.parse("d1-r1-s2"))
        assertNull(CastSubtitleVariant.parse("../d1-r1-s1"))
        assertNull(CastSubtitleVariant.parse("dx-r1-s1"))
    }
}
