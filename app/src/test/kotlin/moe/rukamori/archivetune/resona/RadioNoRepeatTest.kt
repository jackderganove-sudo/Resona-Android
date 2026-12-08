/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Round 15: radio without repeats. Same cases as the iPad's RadioNoRepeatTests.swift.
 */
package moe.rukamori.archivetune.resona

import moe.rukamori.archivetune.resona.radio.RadioNoRepeat
import moe.rukamori.archivetune.resona.radio.RadioNoRepeat.Config
import moe.rukamori.archivetune.resona.radio.RadioNoRepeat.Play
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioNoRepeatTest {
    private val hour = 3_600_000L
    private val now = 100 * hour

    @Test
    fun blocksRecentHoursAndLastSongs() {
        val history = listOf(
            Play("old", now - 10 * hour),
            Play("a", now - 2 * hour),
            Play("b", now - 4 * hour),
        )
        // 3 h window: only "a"; last 2 songs: "a" and "b".
        assertEquals(setOf("a", "b"), RadioNoRepeat.blocked(history, now, Config(hours = 3, songs = 2)))
        assertEquals(setOf("a"), RadioNoRepeat.blocked(history, now, Config(hours = 3, songs = 0)))
        assertEquals(setOf("a", "b", "old"), RadioNoRepeat.blocked(history, now, Config(hours = 0, songs = 50)))
        assertTrue(RadioNoRepeat.blocked(history, now, Config(enabled = false)).isEmpty())
    }

    @Test
    fun lastSongsCountDistinctSongs() {
        val history = listOf(Play("x", now - 9 * hour), Play("y", now - 8 * hour), Play("y", now - 7 * hour), Play("z", now - 6 * hour))
        assertEquals(setOf("z", "y"), RadioNoRepeat.blocked(history, now, Config(hours = 0, songs = 2)))
    }

    @Test
    fun freshFiltersBlockedQueuedAndDuplicates() {
        val candidates = listOf("seed", "a", "b", "c", "b", "d")
        val fresh = RadioNoRepeat.fresh(candidates, { it }, blocked = setOf("seed", "a"), alreadyQueued = setOf("c"), keep = setOf("seed"))
        assertEquals(listOf("seed", "b", "d"), fresh)
    }

    @Test
    fun interleaveTakesTurns() {
        val merged = RadioNoRepeat.interleave(listOf(listOf("a1", "a2", "x"), listOf("b1", "x", "b3"), listOf("c1")), { it })
        assertEquals(listOf("a1", "b1", "c1", "a2", "x", "b3"), merged)
    }

    @Test
    fun seedsAlternate() {
        val seeds = RadioNoRepeat.seeds("seed", listOf("p1", "p2", "p3", "seed"))
        assertEquals(listOf("seed", "p3", "p2"), seeds)
        assertEquals(listOf("seed", "p3", "p2", "seed"), (0..3).map { RadioNoRepeat.seedFor(seeds, it) })
        assertNull(RadioNoRepeat.seedFor(emptyList(), 0))
    }
}
