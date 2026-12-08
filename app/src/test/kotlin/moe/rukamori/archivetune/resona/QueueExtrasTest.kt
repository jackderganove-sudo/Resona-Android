package moe.rukamori.archivetune.resona

import moe.rukamori.archivetune.resona.queue.QueueExtras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueExtrasTest {
    @Test
    fun remainingIsRestOfCurrentPlusFollowing() {
        val after = QueueExtras.afterCurrentMs(listOf(200, 180, 240, 60), currentIndex = 1)
        assertEquals(300_000L, after)
        assertEquals(330_000L, QueueExtras.remainingMs(after, 180_000L, 150_000L))
        // Double speed halves what is left; position past the end counts as 0.
        assertEquals(165_000L, QueueExtras.remainingMs(after, 180_000L, 150_000L, speed = 2f))
        assertEquals(300_000L, QueueExtras.remainingMs(after, 180_000L, 999_000L))
        assertEquals(680_000L, QueueExtras.afterCurrentMs(listOf(200, 180, 240, 60), currentIndex = -1))
    }

    @Test
    fun insertIndexIsClampedAndZeroBased() {
        assertEquals(0, QueueExtras.insertIndex(1, 10))
        assertEquals(4, QueueExtras.insertIndex(5, 10))
        assertEquals(10, QueueExtras.insertIndex(11, 10))
        assertEquals(10, QueueExtras.insertIndex(99, 10))
        assertEquals(0, QueueExtras.insertIndex(0, 10))
        assertEquals(0, QueueExtras.insertIndex(1, 0))
    }

    @Test
    fun swipeNeedsAClearlyHorizontalMove() {
        assertEquals(1, QueueExtras.swipeDirection(-200f, 20f, 0f, 150f, 2000f))
        assertEquals(-1, QueueExtras.swipeDirection(200f, -20f, 0f, 150f, 2000f))
        assertEquals(0, QueueExtras.swipeDirection(-100f, 10f, 0f, 150f, 2000f))
        // Fast fling at half the distance counts.
        assertEquals(1, QueueExtras.swipeDirection(-80f, 5f, -3000f, 150f, 2000f))
        // Mostly vertical (sheet drag) never skips.
        assertEquals(0, QueueExtras.swipeDirection(-200f, 180f, -3000f, 150f, 2000f))
    }
}

class PlayPauseFadeTest {
    private var clock = 0L
    private val queue = mutableListOf<Pair<Long, () -> Unit>>()
    private val factors = mutableListOf<Float>()
    private var playWhenReady = false
    private var duration = 200L

    private val fade = PlayPauseFade(
        durationMs = { duration },
        now = { clock },
        schedule = { delay, step -> queue += (clock + delay) to step },
        setFactor = { factors += it },
    )

    private fun runFor(ms: Long) {
        val end = clock + ms
        while (true) {
            val next = queue.minByOrNull { it.first } ?: break
            if (next.first > end) break
            queue.remove(next)
            clock = next.first
            next.second()
        }
        clock = end
    }

    private fun request(play: Boolean) = fade.request(play, playing = playWhenReady) { playWhenReady = it }

    @Test
    fun pauseFadesOutThenPausesAndRestoresVolume() {
        playWhenReady = true
        request(false)
        assertTrue(playWhenReady)
        runFor(100)
        assertTrue(fade.factor in 0.2f..0.8f)
        assertTrue(playWhenReady)
        runFor(150)
        assertEquals(false, playWhenReady)
        assertEquals(1f, fade.factor)
        assertEquals(0f, factors.dropLast(1).last(), 0.001f)
    }

    @Test
    fun resumeStartsSilentAndFadesIn() {
        playWhenReady = false
        request(true)
        assertTrue(playWhenReady)
        assertEquals(0f, factors.first(), 0f)
        runFor(250)
        assertEquals(1f, fade.factor, 0f)
    }

    @Test
    fun tapDuringFadeOutTurnsBackWithoutPausing() {
        playWhenReady = true
        request(false)
        runFor(100)
        val mid = fade.factor
        request(true)
        assertTrue(playWhenReady)
        assertEquals(mid, factors.last(), 0.05f)
        runFor(300)
        assertTrue(playWhenReady)
        assertEquals(1f, fade.factor, 0f)
    }

    @Test
    fun zeroDurationIsImmediate() {
        duration = 0
        playWhenReady = true
        request(false)
        assertEquals(false, playWhenReady)
        request(true)
        assertEquals(true, playWhenReady)
        assertTrue(queue.isEmpty())
    }

    @Test
    fun pauseWhileNotPlayingIsImmediate() {
        playWhenReady = false
        fade.request(false, playing = false) { playWhenReady = it }
        assertEquals(false, playWhenReady)
        assertTrue(queue.isEmpty())
    }
}
