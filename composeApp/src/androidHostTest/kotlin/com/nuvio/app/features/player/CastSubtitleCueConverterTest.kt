package com.nuvio.app.features.player

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CastSubtitleCueConverterTest {

    @Test
    fun srtBecomesWebVttWithItsStylingKept() {
        val srt = """
            1
            00:00:01,000 --> 00:00:02,500
            <i>Bond.</i> James <b>Bond</b> & co

            2
            00:00:03,000 --> 00:00:04,000
            Shaken,
            not stirred.
        """.trimIndent()

        val vtt = CastSubtitleWebVtt.build(
            CastSubtitleCueConverter.convert(srt, "https://subs.example/file.srt", stripSdh = false),
        )

        assertEquals(
            "WEBVTT\n\n" +
                "00:00:01.000 --> 00:00:02.500\n<i>Bond.</i> James <b>Bond</b> &amp; co\n\n" +
                "00:00:03.000 --> 00:00:04.000\nShaken,\nnot stirred.\n\n",
            vtt,
        )
    }

    @Test
    fun srtWithoutAnExtensionIsStillRecognised() {
        val srt = "1\n00:00:10,000 --> 00:00:11,000\nHello\n"

        val cues = CastSubtitleCueConverter.convert(srt, "https://subs.example/download/12345", stripSdh = false)

        assertEquals(listOf(CastSubtitleCue(10_000L, 11_000L, "Hello")), cues)
    }

    @Test
    fun assDialogueBecomesPlainCues() {
        val ass = """
            [Script Info]
            ScriptType: v4.00+

            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Default,Arial,20,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:05.00,0:00:07.50,Default,,0,0,0,,{\i1}Hello{\i0} there\Nfriend
        """.trimIndent()

        val cues = CastSubtitleCueConverter.convert(ass, "https://subs.example/file.ass", stripSdh = false)

        assertEquals(1, cues.size)
        assertEquals(5_000L, cues.single().startMs)
        assertEquals(7_500L, cues.single().endMs)
        assertTrue(cues.single().text.contains("Hello"), cues.single().text)
        assertTrue(cues.single().text.contains("friend"), cues.single().text)
        assertTrue(!cues.single().text.contains("{"), cues.single().text)
    }

    @Test
    fun hearingImpairedNotesAreStrippedWhenAsked() {
        val srt = """
            1
            00:00:01,000 --> 00:00:02,000
            [DOOR SLAMS]

            2
            00:00:03,000 --> 00:00:04,000
            JAMES: Where is he?
        """.trimIndent()

        val cues = CastSubtitleCueConverter.convert(srt, "https://subs.example/file.srt", stripSdh = true)

        assertEquals(listOf(CastSubtitleCue(3_000L, 4_000L, "Where is he?")), cues)
    }
}
