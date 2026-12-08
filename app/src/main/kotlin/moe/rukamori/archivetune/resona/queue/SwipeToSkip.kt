/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.resona.queue

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.utils.rememberPreference

/**
 * Swipe left/right anywhere in the expanded player for next/previous
 * (round 15, can be switched off). Listens in the Main pass without
 * consuming: anything a child handles itself (seek bar, cover pager, lyrics,
 * buttons) consumes first and the swipe is dropped; vertical sheet drags
 * stay untouched because only clearly horizontal swipes count.
 */
fun Modifier.resonaSwipeToSkip(active: Boolean): Modifier =
    composed {
        val connection = LocalPlayerConnection.current
        val haptic = LocalHapticFeedback.current
        val enabled by rememberPreference(PlayerSwipeAnywhereKey, true)
        if (!enabled || !active || connection == null) return@composed this
        pointerInput(connection) {
            val minDistance = 72.dp.toPx()
            val flingVelocity = 900.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var last = down.position
                var dropped = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.size > 1) dropped = true
                    if (change.isConsumed) dropped = true
                    tracker.addPosition(change.uptimeMillis, change.position)
                    last = change.position
                    if (!change.pressed) break
                }
                if (dropped) return@awaitEachGesture
                val dx = last.x - down.position.x
                val dy = last.y - down.position.y
                when (QueueExtras.swipeDirection(dx, dy, tracker.calculateVelocity().x, minDistance, flingVelocity)) {
                    1 -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        connection.seekToNext()
                    }
                    -1 -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        connection.seekToPrevious()
                    }
                }
            }
        }
    }
