/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Round 15: lyrics editor model. Invented placeholder lines only; the same
 * cases run on the iPad (Tests/ResonaTests/LyricsEditModelTests.swift).
 */
package moe.rukamori.archivetune.resona

import moe.rukamori.archivetune.resona.editor.EditLine
import moe.rukamori.archivetune.resona.editor.EditWord
import moe.rukamori.archivetune.resona.editor.LyricsEditModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsEditModelTest {
    private val lineLrc = "[00:01.00]paper moon\n[00:03.50]quiet river"
    private val wordLrc = "[00:01.00]<00:01.00>pa<00:01.20>per <00:01.50>moon<00:02.00>\n[00:03.50]<00:03.50>quiet <00:04.00>river<00:04.60>"

    @Test
    fun loadsLineAndWordLrc() {
        val lines = LyricsEditModel.fromLyrics(lineLrc)
        assertEquals(listOf("paper moon", "quiet river"), lines.map { it.text })
        assertEquals(listOf(1000L, 3500L), lines.map { it.startMs })
        assertNull(lines[0].words)

        val words = LyricsEditModel.fromLyrics(wordLrc)
        assertEquals("paper moon", words[0].text)
        assertEquals(listOf("pa", "per ", "moon"), words[0].words!!.map { it.text })
        assertEquals(listOf(1000L, 1200L, 1500L), words[0].words!!.map { it.startMs })
        assertEquals(2000L, words[0].words!!.last().endMs)
    }

    @Test
    fun lrcRoundTrip() {
        assertEquals(lineLrc, LyricsEditModel.toLrc(LyricsEditModel.fromLyrics(lineLrc)))
        assertEquals(wordLrc, LyricsEditModel.toLrc(LyricsEditModel.fromLyrics(wordLrc)))
    }

    @Test
    fun plainTextStaysPlain() {
        val lines = LyricsEditModel.fromLyrics("paper moon\nquiet river")
        assertEquals(listOf(null, null), lines.map { it.startMs })
        assertEquals("paper moon\nquiet river", LyricsEditModel.toLrc(lines))
    }

    @Test
    fun splitAndMerge() {
        val plain = listOf(EditLine("lantern light over"))
        val split = LyricsEditModel.split(plain, 0, 1)
        assertEquals(listOf("lantern", "light over"), split.map { it.text })
        assertNull(split[1].startMs)
        assertEquals(plain, LyricsEditModel.merge(split, 0).map { it.copy(words = null) })

        val timed = LyricsEditModel.fromLyrics(wordLrc)
        val s = LyricsEditModel.split(timed, 0, 2)
        assertEquals(listOf("paper", "moon", "quiet river"), s.map { it.text })
        assertEquals(1500L, s[1].startMs)
        assertEquals(listOf("pa", "per"), s[0].words!!.map { it.text })
        val m = LyricsEditModel.merge(s, 0)
        assertEquals("paper moon", m[0].text)
        assertEquals(listOf("pa", "per ", "moon"), m[0].words!!.map { it.text })
        // Out-of-range split points change nothing.
        assertEquals(timed, LyricsEditModel.split(timed, 0, 0))
        assertEquals(timed, LyricsEditModel.split(timed, 0, 3))
    }

    @Test
    fun deleteAndInsert() {
        val lines = LyricsEditModel.fromLyrics(lineLrc)
        assertEquals(listOf("quiet river"), LyricsEditModel.delete(lines, 0).map { it.text })
        val inserted = LyricsEditModel.insertAfter(lines, 0, "new line")
        assertEquals(listOf("paper moon", "new line", "quiet river"), inserted.map { it.text })
        assertNull(inserted[1].startMs)
    }

    @Test
    fun stampLineMovesWords() {
        val lines = LyricsEditModel.fromLyrics(wordLrc)
        val moved = LyricsEditModel.stampLine(lines, 0, 1300)
        assertEquals(1300L, moved[0].startMs)
        assertEquals(listOf(1300L, 1500L, 1800L), moved[0].words!!.map { it.startMs })
        assertEquals(2300L, moved[0].words!!.last().endMs)
    }

    @Test
    fun tapWordsInRhythm() {
        var lines = listOf(EditLine("lantern light", startMs = 500))
        lines = LyricsEditModel.stampWord(lines, 0, 0, 1000)
        lines = LyricsEditModel.stampWord(lines, 0, 1, 1400)
        lines = LyricsEditModel.endLastWord(lines, 0, 1900)
        val words = lines[0].words!!
        assertEquals(1000L, lines[0].startMs)
        assertEquals(listOf(EditWord("lantern ", 1000, 1400), EditWord("light", 1400, 1900)), words)
        assertEquals("[00:01.00]<00:01.00>lantern <00:01.40>light<00:01.90>", LyricsEditModel.toLrc(lines))
    }

    @Test
    fun nudgeByTenMilliseconds() {
        val lines = LyricsEditModel.fromLyrics(wordLrc)
        assertEquals(1010L, LyricsEditModel.nudgeLine(lines, 0, LyricsEditModel.NUDGE_MS)[0].startMs)
        val w = LyricsEditModel.nudgeWord(lines, 0, 1, -LyricsEditModel.NUDGE_MS)[0].words!!
        assertEquals(1190L, w[1].startMs)
        assertEquals(1190L, w[0].endMs)
        // Never below zero.
        assertEquals(0L, LyricsEditModel.nudgeLine(listOf(EditLine("a", 5)), 0, -10)[0].startMs)
    }

    @Test
    fun setTextKeepsWordTimesWhenCountMatches() {
        val lines = LyricsEditModel.fromLyrics("[00:03.50]<00:03.50>quiet <00:04.00>river<00:04.60>")
        val same = LyricsEditModel.setText(lines, 0, "silent river")
        assertEquals(listOf(3500L, 4000L), same[0].words!!.map { it.startMs })
        assertEquals(listOf("silent ", "river"), same[0].words!!.map { it.text })
        val other = LyricsEditModel.setText(lines, 0, "a silent river")
        assertNull(other[0].words)
        assertEquals(3500L, other[0].startMs)
    }

    @Test
    fun missingTimesAreFilledBetweenNeighbours() {
        val lines = listOf(EditLine("a", 1000), EditLine("b"), EditLine("c"), EditLine("d", 4000))
        assertEquals(listOf(1000L, 2000L, 3000L, 4000L), LyricsEditModel.fillMissingTimes(lines).map { it.startMs })
        val tail = listOf(EditLine("a", 1000), EditLine("b"))
        assertEquals(listOf(1000L, 3000L), LyricsEditModel.fillMissingTimes(tail).map { it.startMs })
    }

    @Test
    fun activeLineAndWordForPreview() {
        val lines = LyricsEditModel.fromLyrics(wordLrc)
        assertEquals(-1, LyricsEditModel.activeLine(lines, 500))
        assertEquals(0, LyricsEditModel.activeLine(lines, 1600))
        assertEquals(1, LyricsEditModel.activeLine(lines, 9000))
        assertEquals(2, LyricsEditModel.activeWord(lines[0], 1600))
        assertEquals(setOf(1), LyricsEditModel.outOfOrder(listOf(EditLine("a", 2000), EditLine("b", 1000), EditLine("c", 3000))))
    }

    @Test
    fun ttmlRoundTrip() {
        val lines = LyricsEditModel.fromLyrics(wordLrc)
        val ttml = LyricsEditModel.toTtml(lines, durationMs = 10_000)
        assertTrue(ttml.contains("""<p begin="00:00:01.000" end="00:00:02.000">"""))
        assertTrue(ttml.contains("""<span begin="00:00:01.200" end="00:00:01.500">per</span> """))
        val back = LyricsEditModel.fromLyrics(ttml)
        assertEquals(lines.map { it.text }, back.map { it.text })
        assertEquals(lines.map { it.startMs }, back.map { it.startMs })
        assertEquals(lines[0].words!!.map { it.startMs }, back[0].words!!.map { it.startMs })

        val lineOnly = LyricsEditModel.toTtml(LyricsEditModel.fromLyrics(lineLrc), durationMs = 10_000)
        assertEquals(listOf(1000L, 3500L), LyricsEditModel.fromLyrics(lineOnly).map { it.startMs })
        val escaped = LyricsEditModel.toTtml(listOf(EditLine("salt & <sea>", 0)))
        assertTrue(escaped.contains("salt &amp; &lt;sea&gt;"))
    }
}
