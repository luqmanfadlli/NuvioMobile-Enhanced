package com.nuvio.app.features.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import com.nuvio.app.features.autosync.AutoSyncDetails
import com.nuvio.app.features.autosync.AutoSyncSegment
import com.nuvio.app.features.autosync.AutoSyncTimelineTimeMapper
import com.nuvio.app.features.autosync.AutoSyncVia
import com.nuvio.app.features.autosync.AutomaticSubtitleSync
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecondSubtitleTest {
    private fun cue(start: Long, end: Long, text: String = "line $start") = SubtitleSyncCue(start, end, text)

    private fun addon(url: String, language: String, name: String = "Subs") =
        AddonSubtitle(id = url, url = url, language = language, display = language, addonName = name)

    private fun track(id: String, language: String, label: String = language, forced: Boolean = false) =
        SubtitleTrack(index = id.toInt(), id = id, label = label, language = language, isForced = forced)

    private fun movie(seed: Int): List<SubtitleSyncCue> {
        val random = Random(seed)
        var time = 20_000L
        return List(500) {
            time += random.nextLong(1_200, 14_000)
            val start = time
            time += random.nextLong(900, 4_500)
            cue(start, time, "line $it")
        }
    }

    @Test
    fun showsTheLinesAtThePosition() {
        val cues = listOf(cue(0, 100, "sign"), cue(1_000, 3_000, "a"), cue(2_000, 4_000, "b"), cue(2_000, 4_000, "b"))
        assertEquals("", shownSecondSubtitleText(cues, 500))
        assertEquals("a", shownSecondSubtitleText(cues, 1_000))
        assertEquals("a\nb", shownSecondSubtitleText(cues, 2_500))
        assertEquals("b", shownSecondSubtitleText(cues, 3_000))
        assertEquals("", shownSecondSubtitleText(cues, 4_000))
        assertEquals("", shownSecondSubtitleText(emptyList(), 4_000))
    }

    @Test
    fun followsTheMainSubtitlesOwnCorrection() {
        val details = AutoSyncDetails(
            url = "u",
            via = AutoSyncVia.EMBEDDED,
            segments = listOf(AutoSyncSegment(0, 1.0, 2_000.0), AutoSyncSegment(60_000, 1.0, 5_000.0)),
        )
        assertEquals(listOf(12_000L, 65_000L), details.retime(listOf(cue(10_000, 11_000), cue(60_000, 61_000))).map { it.startTimeMs })
        assertEquals(10_000L, details.copy(applied = false).retime(listOf(cue(10_000, 11_000))).single().startTimeMs)
    }

    @Test
    fun matchesAnotherTranslationToTheMainSubtitle() = runTest {
        val main = movie(7)
        val second = main.flatMapIndexed { index, line ->
            val middle = (line.startTimeMs + line.endTimeMs) / 2
            when {
                index % 17 == 0 -> emptyList()
                index % 9 == 0 -> listOf(cue(line.startTimeMs, middle), cue(middle, line.endTimeMs))
                else -> listOf(line)
            }
        }.map { it.copy(startTimeMs = it.startTimeMs + 7_300, endTimeMs = it.endTimeMs + 7_300) }
        val timeline = assertNotNull(AutomaticSubtitleSync.alignToReference(main, second))
        val matched = AutoSyncTimelineTimeMapper(timeline).retime(second)
        val starts = main.map { it.startTimeMs }
        val close = matched.count { line -> starts.any { abs(it - line.startTimeMs) <= 300 } }
        assertTrue(close >= matched.size * 0.85, "$close of ${matched.size}")
    }

    @Test
    fun linesStartAndEndWithTheMainOnes() {
        val main = listOf(cue(1_000, 3_000), cue(5_000, 9_000), cue(20_000, 22_000))
        val second = listOf(cue(1_180, 2_750), cue(4_900, 6_900), cue(7_000, 9_300), cue(12_000, 13_000), cue(21_000, 21_500))
        val snapped = snapToMainSubtitle(second, main).map { it.startTimeMs to it.endTimeMs }
        assertEquals(
            listOf(1_000L to 3_000L, 5_000L to 6_900L, 7_000L to 9_000L, 12_000L to 13_000L, 21_000L to 22_000L),
            snapped,
        )
        val estimated = snapToMainSubtitle(second.take(1), main, setOf(1_000L)).single()
        assertEquals(1_000L to 2_750L, estimated.startTimeMs to estimated.endTimeMs)
    }

    @Test
    fun learnsTheTimingFromTheLinesShown() {
        repeat(40) { seed ->
            val random = Random(seed + 100)
            val main = movie(seed)
            val second = main.map { it.copy(startTimeMs = it.startTimeMs + 7_300 + random.nextLong(-120, 120)) }
            val from = random.nextInt(0, 400)
            val lines = ShownLines()
            main.subList(from, from + 10).forEach { assertTrue(lines.add(it.startTimeMs)) }
            val timing = assertNotNull(matchShownLines(lines.recent, second), "seed $seed")
            assertTrue(abs(timing.shiftMs + 7_300) <= 150, "seed $seed ${timing.shiftMs}")
        }
    }

    @Test
    fun doesNotLearnFromAnUnrelatedSubtitle() {
        val wrong = (0 until 60).count { seed ->
            val lines = ShownLines()
            movie(seed).subList(50, 66).forEach { lines.add(it.startTimeMs) }
            matchShownLines(lines.recent, movie(seed + 1_000)) != null
        }
        assertEquals(0, wrong)
    }

    @Test
    fun learnsAnotherPlaybackSpeed() {
        val main = movie(3)
        val second = main.map { it.copy(startTimeMs = (it.startTimeMs * 23.976 / 25.0).toLong()) }
        val timing = assertNotNull(matchShownLines(main.subList(10, 26).map { it.startTimeMs }, second))
        assertEquals(25.0 / 23.976, timing.scale)
    }

    @Test
    fun aLineIsCountedOnce() {
        val lines = ShownLines()
        assertTrue(lines.add(1_000))
        assertEquals(false, lines.add(1_010))
        assertTrue(lines.add(5_000))
        assertTrue(lines.add(1_000))
        assertEquals(listOf(5_000L, 1_000L), lines.recent)
    }

    @Test
    fun leavesAnUnrelatedSubtitleAlone() = runTest {
        assertNull(AutomaticSubtitleSync.alignToReference(movie(1), movie(2)))
    }

    @Test
    fun restoresTheChoiceInTheNextEpisode() {
        val fromAddon = PersistedPlayerTrackPreference(
            secondSubtitleType = PersistedSubtitleSelectionType.ADDON,
            secondSubtitleLanguage = "ja",
            secondSubtitleName = "ja",
            secondSubtitleAddonName = "Subs",
            secondSubtitleUrl = "https://a/1",
        )
        val own = addon("https://a/2", "ja")
        val other = addon("https://b/2", "ja", "Other")
        val tracks = listOf(track("1", "ja", forced = true), track("2", "ja"))
        assertEquals(SecondSubtitle.Addon(own), findSecondSubtitle(fromAddon, listOf(other, own), tracks, true))
        assertNull(findSecondSubtitle(fromAddon, listOf(other), tracks, true))
        assertEquals(SecondSubtitle.Addon(other), findSecondSubtitle(fromAddon, listOf(other), tracks, false))
        assertEquals(SecondSubtitle.BuiltIn("2"), findSecondSubtitle(fromAddon, emptyList(), tracks, false))
        val fromVideo = fromAddon.copy(secondSubtitleType = PersistedSubtitleSelectionType.INTERNAL)
        assertEquals(SecondSubtitle.BuiltIn("2"), findSecondSubtitle(fromVideo, listOf(own), tracks.drop(1), true))
        assertNull(findSecondSubtitle(fromVideo, listOf(own), emptyList(), true))
        assertEquals(SecondSubtitle.Addon(own), findSecondSubtitle(fromVideo, listOf(own), emptyList(), false))
        assertNull(findSecondSubtitle(fromAddon, listOf(addon("https://a/3", "en")), listOf(track("1", "en")), false))
    }

    @Test
    fun imageSubtitlesCannotBeSecond() {
        assertEquals(false, track("1", "en").copy(formatBadge = SubtitleFormatBadge.PGS).canBeSecondSubtitle())
        assertTrue(track("1", "en").copy(formatBadge = SubtitleFormatBadge.ASS).canBeSecondSubtitle())
    }

    @Test
    fun shortLinesAreJoinedButDialogueIsNot() {
        val text = buildAnnotatedString {
            append("I told you\n")
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("not to go.") }
        }
        val joined = assertNotNull(joinedSubtitleLines(text))
        assertEquals("I told you not to go.", joined.text)
        assertEquals("not to go.", joined.spanStyles.single().let { joined.text.substring(it.start, it.end) })
        assertNull(joinedSubtitleLines(AnnotatedString("One line")))
        assertNull(joinedSubtitleLines(AnnotatedString("- Where is he?\n- Outside.")))
        assertNull(joinedSubtitleLines(AnnotatedString("Look!\n\u2013 What?")))
    }

    @Test
    fun positionIsKeptOnTheDeviceOnly() {
        val style = SubtitleStyleState(secondStacked = false, drawnByApp = true)
        val saved = assertNotNull(decodeSubtitleDevicePreferences(encodeSubtitleDevicePreferences(style)))
        assertEquals(false, saved.secondStacked)
        assertEquals(false, saved.drawnByApp)
        assertEquals(false, style.resetAppearance().secondStacked)
    }

    @Test
    fun colorsAreSeparateUnlessTheyFollowTheMainOnes() {
        val main = SubtitleStyleState(textColor = Color.Yellow.copy(alpha = 0.5f), outlineColor = Color.Blue)
        val separate = main.forSecondSubtitle()
        assertEquals(SecondSubtitleTextColor.copy(alpha = 0.5f), separate.textColor)
        assertEquals(SecondSubtitleOutlineColor, separate.outlineColor)

        val following = main.copy(secondTextColor = null, secondOutlineColor = null)
        assertEquals(main.textColor, following.forSecondSubtitle().textColor)
        assertEquals(main.outlineColor, following.forSecondSubtitle().outlineColor)

        val saved = assertNotNull(decodeSubtitleDevicePreferences(encodeSubtitleDevicePreferences(following)))
        assertNull(saved.secondTextColor)
        assertNull(saved.secondOutlineColor)
        val older = assertNotNull(decodeSubtitleDevicePreferences("{\"version\":1}"))
        assertEquals(SecondSubtitleTextColor, older.secondTextColor)
        assertEquals(SecondSubtitleOutlineColor, older.secondOutlineColor)
    }
}
