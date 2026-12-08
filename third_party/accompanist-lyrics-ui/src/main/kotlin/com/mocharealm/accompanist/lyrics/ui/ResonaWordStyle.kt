// Resona round 15 (not part of upstream Accompanist Lyrics UI): selectable
// word animation styles. Effects are chosen when a line is prepared; the
// curves below are evaluated in the draw phase only.
package com.mocharealm.accompanist.lyrics.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mocharealm.accompanist.lyrics.ui.profile.ProfileGroupEffects
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Word styles (same names and curves as the iPad's `LyricsWordStyle`). */
enum class ResonaWordStyle {
    /** Soft, feathered fill edge; no glow, no movement (default). */
    FILL,

    /** Each syllable flashes and settles to calm white; no afterglow, ends with the line. */
    GLOW,

    /** Each syllable hops up once when it starts. */
    BOUNCE,

    /** A crest runs along the line with the singing. */
    WAVE,

    /** Whole line only (handled by the app: lines are given without word timings). */
    OFF,
}

object ResonaWordStyles {
    /** Read in the draw phase: changing it only redraws. */
    var style by mutableStateOf(ResonaWordStyle.FILL)

    /** Glow: rise time and decay constant (ms). */
    const val GLOW_ATTACK_MS = 80f
    const val GLOW_DECAY_MS = 220f

    /** Bounce: one hop of this length (ms), height as a share of the text height. */
    const val BOUNCE_MS = 420f
    const val BOUNCE_HEIGHT = 0.10f

    /** Wave: crest delay and width (ms), height as a share of the text height. */
    const val WAVE_PEAK_MS = 140f
    const val WAVE_WIDTH_MS = 190f
    const val WAVE_HEIGHT = 0.08f

    /** Movement window per unit; must cover the bounce and the wave tail (library: 700 ms). */
    const val MOTION_WINDOW_MS = 700f

    internal fun adjust(
        effects: ProfileGroupEffects,
        accompaniment: Boolean,
        style: ResonaWordStyle = this.style,
    ): ProfileGroupEffects =
        when (style) {
            ResonaWordStyle.FILL, ResonaWordStyle.OFF -> ProfileGroupEffects(scale = false, glow = false, lift = false)
            // Per-unit glow (each syllable flashes on its own clock).
            ResonaWordStyle.GLOW -> ProfileGroupEffects(scale = false, glow = !accompaniment, lift = false)
            ResonaWordStyle.BOUNCE, ResonaWordStyle.WAVE -> ProfileGroupEffects(scale = false, glow = false, lift = true)
        }

    /**
     * Glow intensity 0…1 for a unit sung from [startMs] to [endMs] at [timeMs]:
     * linear rise over [GLOW_ATTACK_MS], then exponential decay; exactly 0
     * from the unit's end on (no afterglow).
     */
    fun glow(timeMs: Float, startMs: Float, endMs: Float): Float {
        val t = timeMs - startMs
        if (t <= 0f || timeMs >= endMs) return 0f
        if (t < GLOW_ATTACK_MS) return t / GLOW_ATTACK_MS
        val decay = exp(-(t - GLOW_ATTACK_MS) / GLOW_DECAY_MS)
        // Fade the tail to zero over the last 60 ms before the end.
        val tail = ((endMs - timeMs) / 60f).coerceIn(0f, 1f)
        return decay * tail
    }

    /** Upward offset as a share of the text height (0 = baseline), [t] ms after the unit starts. */
    fun lift(style: ResonaWordStyle, t: Float): Float =
        when (style) {
            ResonaWordStyle.BOUNCE ->
                if (t <= 0f || t >= BOUNCE_MS) 0f
                else {
                    val u = t / BOUNCE_MS
                    // Quick hop with a softened landing.
                    BOUNCE_HEIGHT * sin(PI * u).toFloat() * (1f - 0.35f * u)
                }
            ResonaWordStyle.WAVE ->
                if (t <= 0f || t >= MOTION_WINDOW_MS) 0f
                else {
                    val x = (t - WAVE_PEAK_MS) / WAVE_WIDTH_MS
                    val crest = exp(-x * x)
                    // Starts at 0 when the unit starts.
                    val onset = (t / WAVE_PEAK_MS).coerceAtMost(1f)
                    WAVE_HEIGHT * crest * onset
                }
            else -> 0f
        }
}
