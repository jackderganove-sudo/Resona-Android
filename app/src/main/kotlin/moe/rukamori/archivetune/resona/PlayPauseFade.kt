/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.resona

import androidx.datastore.preferences.core.intPreferencesKey

/** Setting: fade length on pause/resume in ms (round 15, 0 = off, default 200). */
val PlayPauseFadeMsKey = intPreferencesKey("resona_play_pause_fade_ms")
const val DEFAULT_PLAY_PAUSE_FADE_MS = 200

/**
 * Soft fade on pause and resume (round 15). Pause: the volume ramps down
 * over [durationMs], then the player really pauses (the play button follows
 * after the fade). Resume: playback starts silent and ramps up. A tap during
 * a fade turns it around from the current level, so nothing jumps.
 *
 * Time and scheduling are passed in, so the state machine is unit-tested
 * without a Looper.
 */
class PlayPauseFade(
    private val durationMs: () -> Long,
    private val now: () -> Long,
    private val schedule: (delayMs: Long, step: () -> Unit) -> Unit,
    private val setFactor: (Float) -> Unit,
) {
    /** Current volume factor 0…1. */
    var factor = 1f
        private set

    private var target = 1f
    private var from = 1f
    private var startMs = 0L
    private var lengthMs = 0L
    private var generation = 0
    private var pendingPause: (() -> Unit)? = null

    /**
     * [playWhenReady] requested; [playing] = audio is currently running;
     * [apply] really sets the player's playWhenReady.
     */
    fun request(
        playWhenReady: Boolean,
        playing: Boolean,
        apply: (Boolean) -> Unit,
    ) {
        val duration = durationMs()
        if (playWhenReady) {
            val wasPausing = pendingPause != null
            pendingPause = null
            if (duration <= 0L || (!wasPausing && playing && factor >= 1f)) {
                stop(1f)
                apply(true)
                return
            }
            if (!wasPausing && !playing) {
                // Start silent; the ramp begins right away (ExoPlayer starts within a few ms).
                factor = 0f
                setFactor(0f)
            }
            apply(true)
            ramp(to = 1f, fullMs = duration)
        } else {
            if (duration <= 0L || !playing) {
                pendingPause = null
                stop(1f)
                apply(false)
                return
            }
            pendingPause = { apply(false) }
            ramp(to = 0f, fullMs = duration)
        }
    }

    private fun stop(value: Float) {
        generation++
        target = value
        if (factor != value) {
            factor = value
            setFactor(value)
        }
    }

    private fun ramp(to: Float, fullMs: Long) {
        generation++
        val gen = generation
        from = factor
        target = to
        startMs = now()
        // A partial fade takes the matching share of the full length.
        lengthMs = (fullMs * kotlin.math.abs(to - from)).toLong().coerceAtLeast(1L)
        tick(gen)
    }

    private fun tick(gen: Int) {
        if (gen != generation) return
        val t = ((now() - startMs).toFloat() / lengthMs).coerceIn(0f, 1f)
        val eased = t * t * (3f - 2f * t)
        factor = from + (target - from) * eased
        setFactor(factor)
        if (t >= 1f) {
            if (target == 0f) {
                val pause = pendingPause
                pendingPause = null
                pause?.invoke()
                // Paused: back to full volume for whatever plays next.
                factor = 1f
                setFactor(1f)
            }
            return
        }
        schedule(FRAME_MS) { tick(gen) }
    }

    companion object {
        const val FRAME_MS = 16L
    }
}
