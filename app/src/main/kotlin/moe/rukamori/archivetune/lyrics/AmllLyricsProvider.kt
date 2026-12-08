/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.lyrics

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.resona.amll.AmllQuery
import moe.rukamori.archivetune.resona.amll.AmllTtmlDb
import moe.rukamori.archivetune.constants.EnableAmllLyricsKey
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get

/** AMLL TTML DB (CC0): hand-made syllable-timed TTML, matched locally on the cached index. */
object AmllLyricsProvider : LyricsProvider {
    override val name = "AMLL TTML DB"

    override fun isEnabled(context: Context): Boolean = context.dataStore[EnableAmllLyricsKey] ?: true

    private fun query(title: String, artist: String, album: String?, duration: Int) =
        AmllQuery(title = title, artist = artist, album = album, durationSeconds = duration.toDouble())

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
    ): Result<String> = getAttributedLyrics(id, title, artist, album, duration).map { it.lyrics }

    override suspend fun getAttributedLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
    ): Result<ProviderLyrics> =
        withContext(Dispatchers.IO) {
            runCatching {
                val best = AmllTtmlDb.search(query(title, artist, album, duration), limit = 1).firstOrNull()
                    ?: throw IllegalStateException("No AMLL lyrics")
                best.toProviderLyrics()
            }
        }

    override suspend fun getAllAttributedLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
        callback: (ProviderLyrics) -> Unit,
    ): Unit =
        withContext(Dispatchers.IO) {
            AmllTtmlDb.search(query(title, artist, album, duration)).forEach { callback(it.toProviderLyrics()) }
        }

    override suspend fun getAllLyrics(
        id: String,
        title: String,
        artist: String,
        album: String?,
        duration: Int,
        callback: (String) -> Unit,
    ) = getAllAttributedLyrics(id, title, artist, album, duration) { callback(it.lyrics) }

    private fun moe.rukamori.archivetune.resona.amll.AmllLyrics.toProviderLyrics() =
        ProviderLyrics(
            lyrics = ttml,
            author = author,
            sourceUrl = AmllTtmlDb.sourceUrl(file),
            authorUrl = author?.let { "https://github.com/$it" },
        )
}
