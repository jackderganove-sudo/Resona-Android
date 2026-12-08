/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * "Own version" of a song's lyrics (round 15 lyrics editor). Kept apart from
 * ArchiveTune's lyrics table so it survives a refetch or a search pick and can
 * be reset: it ranks above every provider (LyricsHelper returns it first) until
 * the user resets to the original. Self-sync and AI sync results update it when
 * one exists. One small JSON file per song in filesDir/resona/own-lyrics/.
 */
package moe.rukamori.archivetune.resona.editor

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object OwnLyricsStore {
    private var dir: File? = null

    fun configure(filesDir: File) {
        dir = File(filesDir, "resona/own-lyrics").apply { mkdirs() }
    }

    data class OwnLyrics(
        val lyrics: String,
        /** Source label shown under the lyrics, e.g. "Own version". */
        val label: String,
        val savedAt: Long,
    )

    private fun file(mediaId: String): File? {
        val d = dir ?: return null
        val name = MessageDigest.getInstance("SHA-1").digest(mediaId.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(d, "$name.json")
    }

    fun get(mediaId: String): OwnLyrics? {
        val f = file(mediaId)?.takeIf { it.isFile } ?: return null
        return runCatching {
            val json = JSONObject(f.readText())
            OwnLyrics(json.getString("lyrics"), json.optString("label"), json.optLong("savedAt"))
        }.getOrNull()?.takeIf { it.lyrics.isNotBlank() }
    }

    fun has(mediaId: String): Boolean = file(mediaId)?.isFile == true

    fun save(mediaId: String, lyrics: String, label: String) {
        val f = file(mediaId) ?: return
        val json = JSONObject()
            .put("mediaId", mediaId)
            .put("lyrics", lyrics)
            .put("label", label)
            .put("savedAt", System.currentTimeMillis())
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(f)
    }

    /** Self-sync / AI sync saved new lyrics: keep the own version in step. */
    fun updateIfPresent(mediaId: String, lyrics: String) {
        val current = get(mediaId) ?: return
        save(mediaId, lyrics, current.label)
    }

    fun remove(mediaId: String) {
        file(mediaId)?.delete()
    }
}
