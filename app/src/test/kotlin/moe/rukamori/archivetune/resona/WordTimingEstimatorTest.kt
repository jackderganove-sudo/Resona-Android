/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Round 15: estimated word timing. Invented placeholder words only; the same
 * cases run on the iPad (Tests/ResonaTests/WordTimingEstimatorTests.swift).
 */
package moe.rukamori.archivetune.resona

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTimingEstimatorTest {
    private val eps = 1e-6

    private fun assertWord(word: WordTimingEstimator.Word, start: Double, end: Double) {
        assertEquals("start of '${word.text}'", start, word.start, 1e-3)
        assertEquals("end of '${word.text}'", end, word.end, 1e-3)
    }

    @Test
    fun syllablesWeightWords() {
        val words = WordTimingEstimator.estimate("lantern light", start = 10.0, nextStart = 20.0)
        assertEquals(2, words.size)
        // 3 syllables at the natural pace (0.28 s * 1.25).
        assertWord(words[0], 10.0, 10.7)
        assertWord(words[1], 10.7, 11.05)
    }

    @Test
    fun punctuationAddsPause() {
        val words = WordTimingEstimator.estimate("rain, falls", start = 10.0, nextStart = 11.0)
        assertWord(words[0], 10.0, 10.35)
        assertWord(words[1], 10.525, 10.875)
    }

    @Test
    fun explicitEndIsFilledExactly() {
        val words = WordTimingEstimator.estimate("lantern light", start = 10.0, end = 12.0)
        assertWord(words[0], 10.0, 11.3333)
        assertWord(words[1], 11.3333, 12.0)
    }

    @Test
    fun shortGapCompresses() {
        val words = WordTimingEstimator.estimate("lantern light", start = 10.0, nextStart = 10.5)
        assertEquals(10.46, words.last().end, eps)
        assertEquals(10.3067, words[0].end, 1e-3)
    }

    @Test
    fun cjkCharactersAreOwnWords() {
        val words = WordTimingEstimator.estimate("灯火通明", start = 0.0, nextStart = 10.0)
        assertEquals(4, words.size)
        words.forEachIndexed { i, w -> assertWord(w, i * 0.35, (i + 1) * 0.35) }
    }

    @Test
    fun syllableCounts() {
        assertEquals(2.0, WordTimingEstimator.syllables("Liebe"), eps)
        assertEquals(3.0, WordTimingEstimator.syllables("Sonnenschein"), eps)
        assertEquals(2.0, WordTimingEstimator.syllables("2026"), eps)
        assertEquals(0.0, WordTimingEstimator.syllables("—"), eps)
        assertEquals(1.0, WordTimingEstimator.syllables("rhythm"), eps)
    }

    @Test
    fun tokenizeKeepsText() {
        val text = "Hello 世界, test"
        val tokens = WordTimingEstimator.tokenize(text)
        assertEquals(listOf("Hello ", "世", "界, ", "test"), tokens)
        assertEquals(text, tokens.joinToString(""))
        assertTrue(WordTimingEstimator.tokenize("").isEmpty())
        assertTrue(WordTimingEstimator.estimate("", start = 1.0).isEmpty())
    }

    @Test
    fun wordsAreMonotonic() {
        val words = WordTimingEstimator.estimate("over the hills, far — away again.", start = 5.0, nextStart = 9.0)
        var t = 5.0
        for (w in words) {
            assertTrue(w.start >= t - eps)
            assertTrue(w.end >= w.start)
            t = w.end
        }
        assertTrue(words.last().end <= 5.0 + 4.0 * 0.92 + eps)
    }
}
