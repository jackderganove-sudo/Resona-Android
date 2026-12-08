package moe.rukamori.archivetune.resona

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class BassPulseTest {
    private val rate = 48_000

    /** Feeds [seconds] of a sine at [hz] with [amplitude], stamped in real time from [startMs]. */
    private fun BassEnvelope.sine(hz: Double, amplitude: Double, seconds: Double, startMs: Long = 1_000L): Long {
        val frames = (rate * seconds).toInt()
        for (i in 0 until frames) {
            val sample = (amplitude * sin(2 * PI * hz * i / rate)).toFloat()
            feed(sample, rate, startMs + i * 1000L / rate)
        }
        return startMs + frames * 1000L / rate
    }

    @Test
    fun kickAfterQuietPartPulses() {
        val env = BassEnvelope()
        var t = env.sine(60.0, 0.05, 2.0)
        t = env.sine(60.0, 0.8, 0.1, t)
        assertTrue(env.levelAt(t, 0) > 0.8f)
    }

    @Test
    fun steadyBassSettlesBelowFullPulse() {
        val env = BassEnvelope()
        val t = env.sine(60.0, 0.5, 3.0)
        // Constant level = adaptive peak, so relative level 1 → still full pulse; but…
        val steady = env.levelAt(t, 0)
        // …a quieter steady bass after a loud one fades out completely.
        val t2 = env.sine(60.0, 0.15, 1.0, t)
        assertTrue(steady > 0.9f)
        assertEquals(0f, env.levelAt(t2, 0), 0.01f)
    }

    @Test
    fun highFrequenciesBarelyCount() {
        val env = BassEnvelope()
        var t = env.sine(60.0, 0.6, 1.0)
        t = env.sine(60.0, 0.0, 1.0, t)
        t = env.sine(3_000.0, 0.8, 0.2, t)
        assertTrue(env.levelAt(t, 0) < 0.05f)
    }

    @Test
    fun releaseFadesOverAFewHundredMilliseconds() {
        val env = BassEnvelope()
        var t = env.sine(60.0, 0.05, 1.0)
        t = env.sine(60.0, 0.8, 0.1, t)
        val atKick = env.levelAt(t, 0)
        t = env.sine(60.0, 0.0, 0.18, t)
        val later = env.levelAt(t, 0)
        assertTrue(later < atKick * 0.5f)
        assertTrue(later > 0.05f)
    }

    @Test
    fun latencyReadsOlderValueAndStaleIsZero() {
        val env = BassEnvelope()
        var t = env.sine(60.0, 0.05, 1.0)
        t = env.sine(60.0, 0.8, 0.1, t)
        val kickEnd = t
        t = env.sine(60.0, 0.0, 0.7, t)
        // 700 ms later the silent part is current, the kick is what was heard 700 ms ago.
        assertTrue(env.levelAt(t, 0) < 0.05f)
        assertTrue(env.levelAt(t, t - kickEnd) > 0.8f)
        // Nothing fed for a second: stale → 0.
        assertEquals(0f, env.levelAt(t + 1_000, 0), 0f)
    }

    @Test
    fun resetClearsHistory() {
        val env = BassEnvelope()
        val t = env.sine(60.0, 0.8, 0.5)
        env.reset()
        assertEquals(0f, env.levelAt(t, 0), 0f)
    }

    @Test
    fun boxBlurKeepsAverageAndSmooths() {
        val w = 8
        val pixels = IntArray(w * w) { if (it % w < 4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        BlurredCoverCache.boxBlur(pixels, w, w, 1)
        val row = (0 until w).map { pixels[it] and 0xFF }
        assertEquals(0, row[0])
        assertEquals(255, row[7])
        assertTrue(row[3] in 1..254 && row[4] in 1..254)
    }
}
