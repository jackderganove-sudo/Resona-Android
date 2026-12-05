/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answer shapes seen from models (round 13). Song and artist names are made up. */
class AiMixResponseParserTest {
    private val clean =
        """{"mixes":[{"title":"Neon Harbor Mix","description":"Night drive","songs":[3,1],""" +
            """"recommendations":[{"title":"Paper Lanterns","artist":"The Velvet Tides"}]},""" +
            """{"title":"Morning Moss Mix","description":"Soft","songs":[2],"recommendations":[]}]}"""

    @Test
    fun cleanJson() {
        val mixes = AiMixResponseParser.parse(clean)
        assertEquals(2, mixes.size)
        assertEquals("Neon Harbor Mix", mixes[0].title)
        assertEquals(listOf(3, 1, null), mixes[0].tracks.map { it.candidateNumber })
        assertEquals(ParsedMixTrack(title = "Paper Lanterns", artist = "The Velvet Tides"), mixes[0].tracks[2])
        assertEquals(listOf(2), mixes[1].tracks.map { it.candidateNumber })
    }

    @Test
    fun markdownCodeBlockWithText() {
        val answer = "Here are your mixes:\n\n```json\n$clean\n```\nEnjoy!"
        assertEquals(2, AiMixResponseParser.parse(answer).size)
    }

    @Test
    fun reasoningBlockBeforeTheAnswer() {
        val answer = "<think>The user likes {loud} music, maybe [three] mixes.</think>\n$clean"
        val mixes = AiMixResponseParser.parse(answer)
        assertEquals(2, mixes.size)
        assertEquals("Morning Moss Mix", mixes[1].title)
    }

    @Test
    fun cutOffAtTheTokenLimitKeepsTheCompleteMixes() {
        val answer = """{"mixes":[{"title":"Neon Harbor Mix","songs":[3,1]},{"title":"Morning Moss Mix","songs":[2,4],"recommendations":[{"title":"Glass Orch"""
        val mixes = AiMixResponseParser.parse(answer)
        assertEquals(listOf("Neon Harbor Mix"), mixes.map { it.title })
        assertEquals(listOf(3, 1), mixes.single().tracks.map { it.candidateNumber })
    }

    @Test
    fun oldFormatWithIdsAndOtherKeys() {
        val answer = """{"playlists":[{"name":"Dust Road Mix","desc":"Desert rock","songIds":["aBcDeFgHiJk","Zz9_-Yy8Xx7"],""" +
            """"suggestions":["Copper Sky - Lonely Mesa", {"song":"Iron Bloom","artists":["Rust Choir"]}]}]}"""
        val mix = AiMixResponseParser.parse(answer).single()
        assertEquals("Dust Road Mix", mix.title)
        assertEquals("Desert rock", mix.description)
        assertEquals(listOf("aBcDeFgHiJk", "Zz9_-Yy8Xx7"), mix.tracks.mapNotNull { it.videoId })
        assertEquals(ParsedMixTrack(title = "Copper Sky", artist = "Lonely Mesa"), mix.tracks[2])
        assertEquals(ParsedMixTrack(title = "Iron Bloom", artist = "Rust Choir"), mix.tracks[3])
    }

    @Test
    fun topLevelArrayOfMixesAndNumbersAsStrings() {
        val answer = """[{"title":"Rain Window Mix","tracks":["5","#2",{"n":7}]}]"""
        val mix = AiMixResponseParser.parse(answer).single()
        assertEquals(listOf(5, 2, 7), mix.tracks.map { it.candidateNumber })
    }

    @Test
    fun plainTextListAsLastResort() {
        val answer =
            """
            Sure! Two mixes for you.

            **Neon Harbor Mix**
            1. Paper Lanterns - The Velvet Tides
            2. "Static Bloom" by Ghost Atlas

            Morning Moss Mix:
            - Quiet Fern – Lumen Hollow
            - #4
            """.trimIndent()
        val mixes = AiMixResponseParser.parse(answer)
        assertEquals(listOf("Neon Harbor Mix", "Morning Moss Mix"), mixes.map { it.title })
        assertEquals(ParsedMixTrack(title = "Paper Lanterns", artist = "The Velvet Tides"), mixes[0].tracks[0])
        assertEquals(ParsedMixTrack(title = "Static Bloom", artist = "Ghost Atlas"), mixes[0].tracks[1])
        assertEquals(ParsedMixTrack(title = "Quiet Fern", artist = "Lumen Hollow"), mixes[1].tracks[0])
        assertEquals(4, mixes[1].tracks[1].candidateNumber)
    }

    @Test
    fun nothingRecognizable() {
        assertTrue(AiMixResponseParser.parse("I can't help with that.").isEmpty())
        assertTrue(AiMixResponseParser.parse("{\"error\":\"rate limited\"}").isEmpty())
        assertTrue(AiMixResponseParser.parse("").isEmpty())
    }
}
