/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * AMLL TTML DB matching (round 15). Only invented titles, artists and
 * placeholder text; same cases as the iPad's AMLLMatchingTests.swift.
 */

package moe.rukamori.archivetune.resona

import moe.rukamori.archivetune.resona.amll.AmllMatching
import moe.rukamori.archivetune.resona.amll.AmllQuery
import moe.rukamori.archivetune.constants.PreferredLyricsProvider
import moe.rukamori.archivetune.constants.deserializeLyricsProviderOrder
import moe.rukamori.archivetune.lyrics.LyricsUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmllMatchingTest {
    private val index =
        listOf(
            """{"metadata":[["musicName",["Paper Lanterns","Kami no Chouchin"]],["artists",["Mira Vale"]],["album",["Night Market"]],["ncmMusicId",["101"]],["isrc",["XXA000000001"]],["ttmlAuthorGithubLogin",["placeholder-author"]]],"rawLyricFile":"1700000000000-1-aaaa.ttml"}""",
            """{"metadata":[["musicName",["Paper Lanterns"]],["artists",["Mira Vale"]],["ncmMusicId",["101"]]],"rawLyricFile":"1600000000000-1-bbbb.ttml"}""",
            """{"metadata":[["musicName",["Paper Lanterns (Live)"]],["artists",["Mira Vale"]],["ncmMusicId",["102"]]],"rawLyricFile":"1700000000001-1-cccc.ttml"}""",
            """{"metadata":[["musicName",["River Of Glass"]],["artists",["Tomo Reed","Ana Quill"]],["spotifyId",["sp000000000000000000ab"]]],"rawLyricFile":"1700000000002-1-dddd.ttml"}""",
            """not json""",
            """{"metadata":[["artists",["Nobody"]]],"rawLyricFile":"1700000000003-1-eeee.ttml"}""",
        ).joinToString("\n")

    private val entries = AmllMatching.parseIndex(index)

    @Test
    fun parsesIndexAndSkipsBrokenLines() {
        assertEquals(4, entries.size)
        val first = entries.first()
        assertEquals(listOf("Paper Lanterns", "Kami no Chouchin"), first.titles)
        assertEquals(listOf("XXA000000001"), first.ids["isrc"])
        assertEquals("placeholder-author", first.author)
        assertNull(entries[1].author)
    }

    @Test
    fun exactTitleAndArtistMatchNewestFileFirst() {
        val result = AmllMatching.match(entries, AmllQuery("Paper Lanterns", "Mira Vale"))
        // Two revisions of song 101: only the newer one; the live recording is a different song.
        assertEquals(listOf("1700000000000-1-aaaa.ttml"), result.map { it.file })
    }

    @Test
    fun alternativeTitleAndFeaturingMatch() {
        assertEquals(1, AmllMatching.match(entries, AmllQuery("Kami no Chouchin", "Mira Vale")).size)
        val feat = AmllMatching.match(entries, AmllQuery("Paper Lanterns (feat. Someone Else)", "Mira Vale & Someone Else"))
        assertEquals("1700000000000-1-aaaa.ttml", feat.first().file)
        assertEquals(1, AmllMatching.match(entries, AmllQuery("River of Glass", "Ana Quill")).size)
    }

    @Test
    fun versionWordsMustAgree() {
        val live = AmllMatching.match(entries, AmllQuery("Paper Lanterns (Live)", "Mira Vale"))
        assertEquals(listOf("1700000000001-1-cccc.ttml"), live.map { it.file })
        assertTrue(AmllMatching.match(entries, AmllQuery("Paper Lanterns (Slowed + Reverb)", "Mira Vale")).isEmpty())
        assertTrue(AmllMatching.match(entries, AmllQuery("Paper Lanterns - Radio Edit", "Mira Vale")).isEmpty())
    }

    @Test
    fun wrongArtistDoesNotMatchButPlatformIdDoes() {
        assertTrue(AmllMatching.match(entries, AmllQuery("Paper Lanterns", "Other Band")).isEmpty())
        val byIsrc = AmllMatching.match(entries, AmllQuery("Unknown Title", "Other Band", isrc = "xxa000000001"))
        assertEquals("1700000000000-1-aaaa.ttml", byIsrc.single().file)
        val bySpotify = AmllMatching.match(entries, AmllQuery("", "", spotifyId = "sp000000000000000000ab"))
        assertEquals("1700000000002-1-dddd.ttml", bySpotify.single().file)
    }

    @Test
    fun parsesTimes() {
        assertEquals(255.29, AmllMatching.parseTime("4:15.290")!!, 1e-6)
        assertEquals(3723.5, AmllMatching.parseTime("1:02:03.5")!!, 1e-6)
        assertEquals(12.5, AmllMatching.parseTime("12.5s")!!, 1e-6)
        assertNull(AmllMatching.parseTime("abc"))
    }

    @Test
    fun durationCheck() {
        assertTrue(AmllMatching.fitsDuration(SYLLABLE_TTML, 30.0))
        assertTrue(AmllMatching.fitsDuration(SYLLABLE_TTML, 0.0))
        // The body ends at 30 s (end of the last line, AMLL style): a longer song fits, a 25 s one not.
        assertTrue(AmllMatching.fitsDuration(SYLLABLE_TTML, 45.0))
        assertFalse(AmllMatching.fitsDuration(SYLLABLE_TTML, 25.0))
        // Timestamps (up to 9 s) run past an 5 s song.
        val noBody = SYLLABLE_TTML.replace(""" dur="0:30.000"""", "")
        assertFalse(AmllMatching.fitsDuration(noBody, 5.0))
        assertTrue(AmllMatching.fitsDuration(noBody, 20.0))
    }

    @Test
    fun syllableQualityDetection() {
        assertTrue(LyricsUtils.hasSyllableSyncedLyrics(SYLLABLE_TTML))
        assertTrue(LyricsUtils.hasWordSyncedLyrics(WORD_TTML))
        assertFalse(LyricsUtils.hasSyllableSyncedLyrics(WORD_TTML))
        val enhancedLrc = "[00:01.00]<00:01.00>lan<00:01.30>tern <00:01.60>li<00:01.90>ght <00:02.20>fol<00:02.40>low<00:02.80>"
        assertTrue(LyricsUtils.hasSyllableSyncedLyrics(enhancedLrc))
        val wordLrc = "[00:01.00]<00:01.00>lantern <00:01.60>light <00:02.20>follow <00:02.80>"
        assertFalse(LyricsUtils.hasSyllableSyncedLyrics(wordLrc))
    }

    @Test
    fun parsesAmllStyleTtmlWithoutTranslationInText() {
        val lines = LyricsUtils.parseTtml(SYLLABLE_TTML)
        assertEquals(2, lines.size)
        assertEquals("lantern light", lines[0].text.trim())
        assertFalse(lines.any { it.text.contains("Laternenlicht") })
    }

    @Test
    fun savedProviderOrderGetsAmllFirst() {
        val order = deserializeLyricsProviderOrder("BETTER_LYRICS,LRCLIB")
        assertEquals(PreferredLyricsProvider.AMLL, order.first())
        assertEquals(PreferredLyricsProvider.BETTER_LYRICS, order[1])
        assertEquals(PreferredLyricsProvider.AMLL, deserializeLyricsProviderOrder(null).first())
        val userMoved = deserializeLyricsProviderOrder("LRCLIB,AMLL")
        assertEquals(PreferredLyricsProvider.LRCLIB, userMoved.first())
    }

    private companion object {
        // Invented placeholder text, AMLL layout (syllable spans, translation span, body length).
        val SYLLABLE_TTML =
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:amll="http://www.example.com/ns/amll" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word"><head><metadata><ttm:agent type="person" xml:id="v1"/><amll:meta key="musicName" value="Paper Lanterns"/></metadata></head>""" +
                """<body dur="0:30.000"><div begin="1.000" end="9.000">""" +
                """<p begin="1.000" end="4.000" ttm:agent="v1"><span begin="1.000" end="1.300">lan</span><span begin="1.300" end="1.700">tern</span> <span begin="1.700" end="2.100">li</span><span begin="2.100" end="4.000">ght</span><span ttm:role="x-translation" xml:lang="de">Laternenlicht</span></p>""" +
                """<p begin="5.000" end="9.000" ttm:agent="v1"><span begin="5.000" end="5.400">fol</span><span begin="5.400" end="6.000">low</span> <span begin="6.000" end="6.500">ri</span><span begin="6.500" end="9.000">ver</span></p>""" +
                """</div></body></tt>"""

        val WORD_TTML =
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div>""" +
                """<p begin="1.000" end="4.000"><span begin="1.000" end="1.700">lantern</span> <span begin="1.700" end="4.000">light</span></p>""" +
                """<p begin="5.000" end="9.000"><span begin="5.000" end="6.000">follow</span> <span begin="6.000" end="9.000">river</span></p>""" +
                """</div></body></tt>"""
    }
}
