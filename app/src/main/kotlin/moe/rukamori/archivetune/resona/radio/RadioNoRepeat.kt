/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Radio without repeats (round 15): songs played in the last X hours or among
 * the last N songs are left out of radio/recommendation batches; when a batch
 * has nothing new, the radio reloads (next page, then the next seed) instead
 * of repeating. Several seeds take turns. Pure functions + a small play log;
 * same rules and test cases as the iPad's RadioNoRepeat.swift.
 */
package moe.rukamori.archivetune.resona.radio

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object RadioNoRepeat {
    const val DEFAULT_HOURS = 3
    const val DEFAULT_SONGS = 50

    /** Seeds that take turns: the radio's own seed plus recently played radio songs. */
    const val MAX_SEEDS = 3

    /** Reload attempts per batch before giving up (never repeat instead). */
    const val MAX_RELOADS = 3

    data class Play(val id: String, val atMs: Long)

    data class Config(
        val enabled: Boolean = true,
        val hours: Int = DEFAULT_HOURS,
        val songs: Int = DEFAULT_SONGS,
    )

    /** Ids that must not come back: played within [Config.hours] or among the last [Config.songs] distinct songs. */
    fun blocked(history: List<Play>, nowMs: Long, config: Config): Set<String> {
        if (!config.enabled) return emptySet()
        val since = nowMs - config.hours.coerceAtLeast(0) * 3_600_000L
        val result = history.filter { it.atMs >= since }.mapTo(mutableSetOf()) { it.id }
        val recent = LinkedHashSet<String>()
        for (play in history.sortedByDescending { it.atMs }) {
            if (recent.size >= config.songs.coerceAtLeast(0)) break
            recent += play.id
        }
        return result + recent
    }

    /** Keeps candidates that are neither blocked nor already seen; [keep] (e.g. the playing song) always passes. */
    fun <T> fresh(
        candidates: List<T>,
        id: (T) -> String,
        blocked: Set<String>,
        alreadyQueued: Set<String> = emptySet(),
        keep: Set<String> = emptySet(),
    ): List<T> {
        val seen = HashSet<String>()
        return candidates.filter { item ->
            val key = id(item)
            when {
                !seen.add(key) -> false
                key in keep -> true
                key in blocked || key in alreadyQueued -> false
                else -> true
            }
        }
    }

    /** Round-robin merge of several seed batches, first occurrence wins. */
    fun <T> interleave(batches: List<List<T>>, id: (T) -> String): List<T> {
        val seen = HashSet<String>()
        val result = mutableListOf<T>()
        val longest = batches.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (batch in batches) {
                val item = batch.getOrNull(i) ?: continue
                if (seen.add(id(item))) result += item
            }
        }
        return result
    }

    /** The seeds that take turns: the radio's seed first, then the latest played songs of this radio. */
    fun seeds(radioSeed: String, playedInRadio: List<String>): List<String> =
        (listOf(radioSeed) + playedInRadio.asReversed()).distinct().take(MAX_SEEDS)

    /** Seed for reload number [reload] (0, 1, 2, …): the seeds alternate. */
    fun seedFor(seeds: List<String>, reload: Int): String? =
        if (seeds.isEmpty()) null else seeds[Math.floorMod(reload, seeds.size)]

    // region Play log (filesDir/resona/radio-history.json, newest last, ≤ 1000 entries)

    private const val MAX_LOG = 1000
    private var file: File? = null
    private val log = ArrayList<Play>()
    private val lock = Any()

    fun configure(filesDir: File) {
        val f = File(filesDir, "resona/radio-history.json").apply { parentFile?.mkdirs() }
        synchronized(lock) {
            file = f
            log.clear()
            runCatching {
                if (f.isFile) {
                    val array = JSONArray(f.readText())
                    for (i in 0 until array.length()) {
                        val o = array.getJSONObject(i)
                        log += Play(o.getString("id"), o.getLong("at"))
                    }
                }
            }
        }
    }

    /** A song started playing (any source, not only radio). */
    fun recordPlay(id: String, atMs: Long = System.currentTimeMillis()) {
        if (id.isBlank()) return
        synchronized(lock) {
            if (log.lastOrNull()?.id == id && atMs - log.last().atMs < 30_000) return
            log += Play(id, atMs)
            while (log.size > MAX_LOG) log.removeAt(0)
            val f = file ?: return
            runCatching {
                val array = JSONArray()
                log.forEach { array.put(JSONObject().put("id", it.id).put("at", it.atMs)) }
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(array.toString())
                tmp.renameTo(f)
            }
        }
    }

    fun history(): List<Play> = synchronized(lock) { log.toList() }

    fun blockedNow(config: Config): Set<String> = blocked(history(), System.currentTimeMillis(), config)

    // endregion
}
