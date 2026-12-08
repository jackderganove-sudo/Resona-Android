/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.resona.queue

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.component.TextFieldDialog

/** "Insert at position N" (round 15): N from 1 to queue size + 1. */
@Composable
fun InsertAtPositionDialog(
    queueSize: Int,
    onDismiss: () -> Unit,
    onInsert: (position: Int) -> Unit,
) {
    val last = queueSize + 1
    TextFieldDialog(
        title = { Text(stringResource(R.string.resona_insert_at_position)) },
        placeholder = { Text(stringResource(R.string.resona_insert_at_position_hint, last)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        isInputValid = { text -> text.toIntOrNull()?.let { it in 1..last } == true },
        onDone = { text -> text.toIntOrNull()?.let(onInsert) },
        onDismiss = onDismiss,
    )
}
