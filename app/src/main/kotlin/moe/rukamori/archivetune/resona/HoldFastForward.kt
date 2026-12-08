/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.resona

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.utils.rememberPreference

/** Setting: holding "next" plays at double speed while held (round 15, on by default). */
val HoldNextFastForwardKey = booleanPreferencesKey("resona_hold_next_fast_forward")

/**
 * Double speed while the next button is held. A short tap still skips
 * (the button's own click); after a long press the release is consumed in
 * the Initial pass, so the button sees no click and does not skip.
 */
object ResonaHoldSpeed {
    const val FACTOR = 2f
    private var saved: PlaybackParameters? = null

    fun start(player: Player) {
        if (saved != null) return
        val current = player.playbackParameters
        saved = current
        player.playbackParameters = PlaybackParameters(current.speed * FACTOR, current.pitch)
    }

    fun stop(player: Player) {
        val previous = saved ?: return
        saved = null
        player.playbackParameters = previous
    }
}

fun Modifier.resonaHoldFastForward(): Modifier =
    composed {
        val connection = LocalPlayerConnection.current
        val haptic = LocalHapticFeedback.current
        val enabled by rememberPreference(HoldNextFastForwardKey, true)
        if (!enabled || connection == null) return@composed this
        pointerInput(connection) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var released = false
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    waitForUpOrCancellation(PointerEventPass.Initial)
                    released = true
                }
                if (released) return@awaitEachGesture
                val player = connection.player
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                ResonaHoldSpeed.start(player)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                    }
                } finally {
                    ResonaHoldSpeed.stop(player)
                }
            }
        }
    }
