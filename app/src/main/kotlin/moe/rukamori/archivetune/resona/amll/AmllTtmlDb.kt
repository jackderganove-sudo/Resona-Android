/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Lyrics provider for the AMLL TTML DB (github.com/amll-dev/amll-ttml-db,
 * CC0-1.0): hand-made, syllable-timed TTML lyrics. The index
 * (metadata/raw-lyrics-index.jsonl, ~2 MB) is cached on disk and refreshed
 * at most once a day with an ETag; matching runs locally on it, only the
 * matched TTML file is downloaded. Same matching rules as the iPad app
 * (Trop/Audio/Lyrics/Providers/AMLLProvider.swift).
 */
package moe.rukamori.archivetune.resona.amll

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.text.Normalizer
import kotlin.math.abs

/** One song of the AMLL index (several titles/artists: original, romanized, translated). */
data class AmllEntry(
    val file: String,
    val titles: List<String>,
    val artists: List<String>,
    val albums: List<String>,
    /** Platform ids by key: ncmMusicId, qqMusicId, spotifyId, appleMusicId, isrc. */
    val ids: Map<String, List<String>>,
    val author: String?,
)

/** What the player knows about the song. Platform ids are optional. */
data class AmllQuery(
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationSeconds: Double = 0.0,
    val isrc: String? = null,
    val spotifyId: String? = null,
    val appleMusicId: String? = null,
)

data class AmllLyrics(
    val ttml: String,
    val file: String,
    val author: String?,
)

/** Index parsing, matching and TTML checks; pure, unit-tested. */
object AmllMatching {
    private val json = Json { ignoreUnknownKeys = true }
    private val bracketRegex = Regex("""\s*[(\[【（「《][^)\]】）」》]*[)\]】）」》]""")
    private val featuringRegex = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val dashSuffixRegex = Regex("""\s+[-–—]\s+.*$""")
    private val nonWordRegex = Regex("""[^\p{L}\p{N}]+""")
    private val diacriticsRegex = Regex("""\p{Mn}+""")
    private val artistSeparatorRegex =
        Regex("""\s*(?:,|&|/|;|、|\band\b|\bx\b|\bwith\b|\bfeat\.?|\bft\.?|\bfeaturing\b)\s*""", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("""(?:begin|end)="([^"]+)"""")
    private val bodyDurRegex = Regex("""<body[^>]*\bdur="([^"]+)"""")

    /** Words that make a different recording: a match must agree on them. */
    val versionWords =
        setOf(
            "live", "remix", "acoustic", "instrumental", "version", "edit", "mix", "sped", "slowed",
            "nightcore", "cover", "karaoke", "demo", "unplugged", "orchestral",
            "reverb", "inst", "off vocal", "tv size", "short",
        )

    /** Seconds that the TTML body length may differ from the song. */
    const val MAX_DURATION_DELTA_SECONDS = 6.0

    /** Timestamps may run past the end of the song by this much. */
    const val END_TOLERANCE_SECONDS = 3.0

    fun parseIndex(jsonl: String): List<AmllEntry> =
        jsonl.lineSequence().mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            runCatching {
                val obj = json.parseToJsonElement(line) as JsonObject
                val file = (obj["rawLyricFile"] as? JsonPrimitive)?.contentOrNull ?: return@runCatching null
                val values = mutableMapOf<String, MutableList<String>>()
                (obj["metadata"] as? JsonArray)?.forEach { pair ->
                    val arr = pair as? JsonArray ?: return@forEach
                    val key = (arr.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: return@forEach
                    val list = values.getOrPut(key) { mutableListOf() }
                    (arr.getOrNull(1) as? JsonArray)?.forEach { v ->
                        (v as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(list::add)
                    }
                }
                AmllEntry(
                    file = file,
                    titles = values["musicName"].orEmpty(),
                    artists = values["artists"].orEmpty(),
                    albums = values["album"].orEmpty(),
                    ids = ID_KEYS.associateWith { values[it].orEmpty() }.filterValues { it.isNotEmpty() },
                    author = values["ttmlAuthorGithubLogin"]?.firstOrNull(),
                ).takeIf { it.titles.isNotEmpty() }
            }.getOrNull()
        }.toList()

    private val ID_KEYS = listOf("ncmMusicId", "qqMusicId", "spotifyId", "appleMusicId", "isrc")

    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKD)
            .replace(diacriticsRegex, "")
            .lowercase()
            .replace(nonWordRegex, " ")
            .trim()

    /** Title without brackets, "feat." and " - suffix". */
    fun baseTitle(text: String): String =
        normalize(text.replace(bracketRegex, " ").replace(featuringRegex, "").replace(dashSuffixRegex, ""))

    fun versionWordsIn(text: String): Set<String> {
        val normalized = " ${normalize(text)} "
        return versionWords.filter { " $it " in normalized }.toSet()
    }

    fun splitArtists(text: String): List<String> =
        text.split(artistSeparatorRegex).map(::normalize).filter { it.isNotEmpty() }

    /** 1.0 exact title, 0.9 same base title and the same version words, else 0. */
    fun titleScore(queryTitle: String, entryTitle: String): Double {
        val q = normalize(queryTitle)
        val e = normalize(entryTitle)
        if (q.isEmpty() || e.isEmpty()) return 0.0
        if (q == e) return 1.0
        if (versionWordsIn(queryTitle) != versionWordsIn(entryTitle)) return 0.0
        val qb = baseTitle(queryTitle)
        val eb = baseTitle(entryTitle)
        return if (qb.isNotEmpty() && qb == eb) 0.9 else 0.0
    }

    fun artistMatches(queryArtist: String, entryArtists: List<String>): Boolean {
        val wanted = splitArtists(queryArtist)
        if (wanted.isEmpty()) return false
        val have = entryArtists.flatMap(::splitArtists)
        return wanted.any { w ->
            have.any { h -> h == w || (minOf(h.length, w.length) >= 3 && (h.contains(w) || w.contains(h))) }
        }
    }

    private fun idMatches(query: AmllQuery, entry: AmllEntry): Boolean {
        fun has(key: String, value: String?) =
            !value.isNullOrBlank() && entry.ids[key].orEmpty().any { it.equals(value.trim(), ignoreCase = true) }
        return has("isrc", query.isrc) || has("spotifyId", query.spotifyId) || has("appleMusicId", query.appleMusicId)
    }

    /**
     * Matching entries, best first: platform id > exact title > base title;
     * the artist must match unless an id does; album match and newer files
     * (the file name starts with the upload time) win ties.
     */
    fun match(entries: List<AmllEntry>, query: AmllQuery, limit: Int = 3): List<AmllEntry> {
        val albumNorm = query.album?.let(::normalize).orEmpty()
        return entries.mapNotNull { entry ->
            val byId = idMatches(query, entry)
            val title = entry.titles.maxOfOrNull { titleScore(query.title, it) } ?: 0.0
            if (!byId && (title == 0.0 || !artistMatches(query.artist, entry.artists))) return@mapNotNull null
            val album = if (albumNorm.isNotEmpty() && entry.albums.any { normalize(it) == albumNorm }) 0.05 else 0.0
            val score = (if (byId) 2.0 else 0.0) + title + album
            entry to score
        }.sortedWith(compareByDescending<Pair<AmllEntry, Double>> { it.second }.thenByDescending { it.first.file })
            .distinctBy { (entry, _) -> entry.ids["ncmMusicId"]?.firstOrNull() ?: entry.file }
            .take(limit)
            .map { it.first }
    }

    /** "1:02:03.5", "4:15.290", "12.5", "12.5s" → seconds. */
    fun parseTime(value: String): Double? {
        val v = value.trim().removeSuffix("s")
        val parts = v.split(":")
        if (parts.isEmpty() || parts.size > 3) return null
        var seconds = 0.0
        for (part in parts) {
            val number = part.toDoubleOrNull() ?: return null
            seconds = seconds * 60 + number
        }
        return seconds
    }

    fun bodyDurationSeconds(ttml: String): Double? = bodyDurRegex.find(ttml)?.groupValues?.get(1)?.let(::parseTime)

    fun lastTimestampSeconds(ttml: String): Double? =
        timeRegex.findAll(ttml).mapNotNull { parseTime(it.groupValues[1]) }.maxOrNull()

    /**
     * The TTML fits the song: its body length (when given) is within
     * [MAX_DURATION_DELTA_SECONDS] and no timestamp lies more than
     * [END_TOLERANCE_SECONDS] past the end. Unknown song length: accepted.
     */
    fun fitsDuration(ttml: String, durationSeconds: Double): Boolean {
        if (durationSeconds <= 0) return true
        bodyDurationSeconds(ttml)?.let { if (abs(it - durationSeconds) > MAX_DURATION_DELTA_SECONDS) return false }
        lastTimestampSeconds(ttml)?.let { if (it > durationSeconds + END_TOLERANCE_SECONDS) return false }
        return true
    }
}

/** Network + disk cache. Call [configure] once at app start. */
object AmllTtmlDb {
    private const val INDEX_PATH = "metadata/raw-lyrics-index.jsonl"
    private const val LYRICS_DIR = "raw-lyrics/"
    private const val INDEX_MAX_AGE_MS = 24L * 60 * 60 * 1000
    private val mirrors =
        listOf(
            "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main/",
            "https://cdn.jsdelivr.net/gh/amll-dev/amll-ttml-db@main/",
        )

    @Volatile private var cacheDir: File? = null

    @Volatile private var userAgent: String = "Resona"

    @Volatile private var entries: List<AmllEntry>? = null

    @Volatile private var loadedAt = 0L
    private val indexLock = Mutex()

    var logger: ((String) -> Unit)? = null

    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 8_000
                connectTimeoutMillis = 5_000
                socketTimeoutMillis = 8_000
            }
            expectSuccess = false
        }
    }

    fun configure(dir: File, appName: String, versionName: String) {
        cacheDir = File(dir, "amll").apply { mkdirs() }
        userAgent = "$appName/$versionName"
    }

    private val indexFile get() = cacheDir?.let { File(it, "raw-lyrics-index.jsonl") }
    private val etagFile get() = cacheDir?.let { File(it, "raw-lyrics-index.etag") }

    /**
     * Loaded index: memory, else disk; downloaded (or revalidated with the
     * ETag) when missing or older than a day. A failed refresh keeps the old
     * copy, so lookups work offline once the index was loaded.
     */
    suspend fun index(): List<AmllEntry> =
        indexLock.withLock {
            val now = System.currentTimeMillis()
            val file = indexFile
            entries?.let { if (now - loadedAt < INDEX_MAX_AGE_MS) return@withLock it }
            if (entries == null && file != null && file.exists() && now - file.lastModified() < INDEX_MAX_AGE_MS) {
                entries = AmllMatching.parseIndex(file.readText())
                loadedAt = file.lastModified()
                return@withLock entries.orEmpty()
            }
            val refreshed = refreshIndex(file)
            if (refreshed != null) {
                entries = refreshed
            } else if (entries == null && file != null && file.exists()) {
                entries = AmllMatching.parseIndex(file.readText())
            }
            loadedAt = now
            entries.orEmpty()
        }

    private suspend fun refreshIndex(file: File?): List<AmllEntry>? {
        val etag = etagFile?.takeIf { it.exists() && file?.exists() == true }?.readText()?.trim()
        for (base in mirrors) {
            try {
                val response =
                    client.get(base + INDEX_PATH) {
                        header(HttpHeaders.UserAgent, userAgent)
                        if (!etag.isNullOrEmpty() && base == mirrors.first()) header(HttpHeaders.IfNoneMatch, etag)
                    }
                if (response.status == HttpStatusCode.NotModified && file != null) {
                    file.setLastModified(System.currentTimeMillis())
                    logger?.invoke("AMLL index not modified")
                    return AmllMatching.parseIndex(file.readText())
                }
                if (!response.status.isSuccess()) continue
                val body = response.bodyAsText()
                val parsed = AmllMatching.parseIndex(body)
                if (parsed.isEmpty()) continue
                file?.writeText(body)
                response.headers[HttpHeaders.ETag]?.let { tag -> etagFile?.writeText(tag) }
                logger?.invoke("AMLL index loaded: ${parsed.size} entries")
                return parsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger?.invoke("AMLL index failed: ${e.javaClass.simpleName}")
            }
        }
        return null
    }

    /** Starts loading the index in the background (app start). */
    suspend fun warmUp() {
        runCatching { index() }
    }

    /** All fitting lyrics for the song, best match first. */
    suspend fun search(query: AmllQuery, limit: Int = 3): List<AmllLyrics> {
        if (query.title.isBlank()) return emptyList()
        val matches = AmllMatching.match(index(), query, limit)
        val results = mutableListOf<AmllLyrics>()
        for (entry in matches) {
            val ttml = download(entry.file) ?: continue
            if (!AmllMatching.fitsDuration(ttml, query.durationSeconds)) {
                logger?.invoke("AMLL ${entry.file}: length does not fit")
                continue
            }
            results += AmllLyrics(ttml, entry.file, entry.author)
        }
        return results
    }

    private suspend fun download(file: String): String? {
        for (base in mirrors) {
            try {
                val response = client.get(base + LYRICS_DIR + file) { header(HttpHeaders.UserAgent, userAgent) }
                if (!response.status.isSuccess()) continue
                val body = response.bodyAsText()
                if (body.contains("<tt", ignoreCase = true)) return body
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger?.invoke("AMLL download failed: ${e.javaClass.simpleName}")
            }
        }
        return null
    }

    fun sourceUrl(file: String): String = "https://github.com/amll-dev/amll-ttml-db/blob/main/raw-lyrics/$file"
}
