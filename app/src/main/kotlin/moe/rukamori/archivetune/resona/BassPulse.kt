/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.resona

import androidx.datastore.preferences.core.booleanPreferencesKey
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/** Setting: the player background pulses with the bass (round 15, off by default). */
val ResonaBassPulseKey = booleanPreferencesKey("resona_bass_pulse")

/**
 * Bass level of the app's own playback (never the microphone). The player's
 * audio processor feeds the mono mix through a two-stage 150 Hz low-pass;
 * every ~10 ms the RMS of that band becomes one value. Values are kept with
 * their time so the screen can read them [latencyMs] later — the audio
 * processor runs ahead of the speaker by about the AudioTrack buffer.
 *
 * The level is relative: an adaptive peak (decays over a few seconds) maps
 * the band to 0…1, and only the part above [KNEE] counts, so quiet bass
 * lines don't pulse but kicks do. Fast attack, ~180 ms release.
 *
 * Pure Kotlin (times passed in), so it is unit-testable.
 */
class BassEnvelope(
    private val cutoffHz: Double = 150.0,
    private val chunkMs: Double = 10.0,
    private val ringSize: Int = 128,
) {
    private var sampleRate = 0
    private var alpha = 0.0
    private var lp1 = 0.0
    private var lp2 = 0.0
    private var chunkFrames = 0
    private var frames = 0
    private var sumSquares = 0.0
    private var peak = PEAK_FLOOR
    private var envelope = 0.0

    private val times = LongArray(ringSize)
    private val values = FloatArray(ringSize)

    @Volatile
    private var writeIndex = 0

    private fun configure(rate: Int) {
        sampleRate = rate
        alpha = 1.0 - exp(-2.0 * PI * cutoffHz / rate)
        chunkFrames = max(1, (rate * chunkMs / 1000.0).toInt())
        frames = 0
        sumSquares = 0.0
    }

    /**
     * One mono frame ([sample] in −1…1). [nowMs] is the time the chunk is
     * stamped with when it completes.
     */
    fun feed(sample: Float, rate: Int, nowMs: Long) {
        if (rate <= 0) return
        if (rate != sampleRate) configure(rate)
        lp1 += alpha * (sample - lp1)
        lp2 += alpha * (lp1 - lp2)
        sumSquares += lp2 * lp2
        if (++frames >= chunkFrames) {
            push(sqrt(sumSquares / frames), nowMs)
            frames = 0
            sumSquares = 0.0
        }
    }

    private fun push(rms: Double, nowMs: Long) {
        val chunkSeconds = chunkMs / 1000.0
        peak = max(max(rms, PEAK_FLOOR), peak * exp(-chunkSeconds / PEAK_DECAY_SECONDS))
        val relative = rms / peak
        val target = ((relative - KNEE) / (1.0 - KNEE)).coerceIn(0.0, 1.0)
        envelope =
            if (target > envelope) {
                target
            } else {
                envelope * exp(-chunkSeconds / RELEASE_SECONDS)
            }
        val next = (writeIndex + 1) % ringSize
        times[next] = nowMs
        values[next] = envelope.toFloat()
        writeIndex = next
    }

    /** Level the listener hears at [nowMs] (value stamped at nowMs − latency), 0 when stale. */
    fun levelAt(nowMs: Long, latencyMs: Long): Float {
        val target = nowMs - latencyMs
        var index = writeIndex
        repeat(ringSize) {
            val t = times[index]
            if (t == 0L) return 0f
            if (t <= target) return if (target - t > STALE_MS) 0f else values[index]
            index = (index - 1 + ringSize) % ringSize
        }
        return 0f
    }

    fun reset() {
        lp1 = 0.0
        lp2 = 0.0
        frames = 0
        sumSquares = 0.0
        peak = PEAK_FLOOR
        envelope = 0.0
        times.fill(0L)
        values.fill(0f)
    }

    companion object {
        const val KNEE = 0.55
        const val PEAK_FLOOR = 0.02
        const val PEAK_DECAY_SECONDS = 4.0
        const val RELEASE_SECONDS = 0.18
        const val STALE_MS = 250L
    }
}

/**
 * Hub between the audio processors (one per ExoPlayer, two while a
 * crossfade runs) and the background. Processors only do the extra work
 * while a visible, moving background holds a [acquire] lease.
 */
object ResonaBassMeter {
    /** Roughly the AudioTrack buffer ExoPlayer keeps filled (~250 ms for PCM). */
    const val LATENCY_MS = 250L

    private val users = AtomicInteger(0)
    // Weak: a released player's processor (and its envelope) can be collected.
    private val envelopes = CopyOnWriteArrayList<WeakReference<BassEnvelope>>()

    val enabled: Boolean get() = users.get() > 0

    fun register(envelope: BassEnvelope) {
        envelopes.removeAll { it.get() == null }
        envelopes += WeakReference(envelope)
    }

    fun acquire() {
        users.incrementAndGet()
    }

    fun release() {
        if (users.decrementAndGet() <= 0) {
            users.set(0)
            envelopes.forEach { it.get()?.reset() }
        }
    }

    /** Loudest bass of all players, as heard now. */
    fun level(nowMs: Long): Float {
        var best = 0f
        for (ref in envelopes) best = max(best, ref.get()?.levelAt(nowMs, LATENCY_MS) ?: 0f)
        return best
    }
}
