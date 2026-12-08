/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.resona.queue

import androidx.datastore.preferences.core.booleanPreferencesKey

/** Setting: swipe left/right anywhere in the player for next/previous (round 15, on). */
val PlayerSwipeAnywhereKey = booleanPreferencesKey("resona_player_swipe_anywhere")

/** Round 15 queue extras — pure helpers, same rules as the iPad's QueueExtras. */
object QueueExtras {
    /** Durations (ms) of the songs after the current one. */
    fun afterCurrentMs(durationsSec: List<Int>, currentIndex: Int): Long {
        if (currentIndex < 0) return durationsSec.sumOf { it.coerceAtLeast(0).toLong() } * 1000L
        return durationsSec.drop(currentIndex + 1).sumOf { it.coerceAtLeast(0).toLong() } * 1000L
    }

    /** What is left: rest of the current song + everything after it (speed-aware). */
    fun remainingMs(afterCurrentMs: Long, currentDurationMs: Long, positionMs: Long, speed: Float = 1f): Long {
        val rest = (currentDurationMs - positionMs).coerceAtLeast(0L) + afterCurrentMs.coerceAtLeast(0L)
        val s = if (speed.isFinite() && speed > 0f) speed else 1f
        return (rest / s).toLong()
    }

    /**
     * Index for "insert at position N" (N counted from 1 in the visible queue):
     * clamped to 1…size+1, returned 0-based for Player.addMediaItem(index, …).
     */
    fun insertIndex(position: Int, queueSize: Int): Int = position.coerceIn(1, queueSize + 1) - 1

    /**
     * Horizontal swipe in the player: +1 = next, −1 = previous, 0 = nothing.
     * Needs [minDistancePx] and to be clearly more horizontal than vertical
     * (so sheet drags and scrolling stay untouched); a fast fling counts at
     * half the distance.
     */
    fun swipeDirection(dx: Float, dy: Float, velocityX: Float, minDistancePx: Float, flingVelocityPx: Float): Int {
        if (kotlin.math.abs(dx) < kotlin.math.abs(dy) * 1.5f) return 0
        val far = kotlin.math.abs(dx) >= minDistancePx
        val fling = kotlin.math.abs(dx) >= minDistancePx / 2 && kotlin.math.abs(velocityX) >= flingVelocityPx
        if (!far && !fling) return 0
        return if (dx < 0) 1 else -1
    }
}
