/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 */

package moe.rukamori.archivetune.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** One song the model put into a mix: a numbered candidate, a YouTube id, or title + artist. */
data class ParsedMixTrack(
    val candidateNumber: Int? = null,
    val videoId: String? = null,
    val title: String? = null,
    val artist: String? = null,
)

data class ParsedMix(
    val title: String,
    val description: String,
    val tracks: List<ParsedMixTrack>,
)

/**
 * Reads the AI's answer for the library mixes (round 13). The model was asked for JSON, but answers
 * come back in many shapes: wrapped in a Markdown code block, after a "<think>" block or a sentence,
 * cut off at the token limit, with other key names, or as a plain list. Before, anything but clean
 * JSON ended in an org.json exception whose message contained the whole raw answer – that text was
 * shown as the error. Pure Kotlin (kotlinx.serialization) so it is unit-tested on the JVM.
 */
object AiMixResponseParser {
    private val json = Json { isLenient = true }
    private val videoIdPattern = Regex("^[A-Za-z0-9_-]{11}$")
    private val mixKeys = listOf("mixes", "playlists", "mix", "playlist", "result", "data")
    private val trackKeys = listOf("songs", "songIds", "song_ids", "tracks", "candidates", "items", "ids")
    private val recommendationKeys = listOf("recommendations", "recommended", "recs", "suggestions", "extra")

    fun parse(raw: String): List<ParsedMix> {
        val text = clean(raw)
        val fromJson = jsonCandidates(text).firstNotNullOfOrNull { element -> mixesFrom(element).takeIf { it.isNotEmpty() } }
        return fromJson ?: parseLines(text)
    }

    /** Removes reasoning blocks and Markdown code fences. */
    internal fun clean(raw: String): String {
        var text = raw.replace(Regex("(?s)<think>.*?</think>"), "")
        // An unclosed reasoning block at the start: the answer follows the last closing tag, if any.
        if (text.contains("<think>")) text = text.substringAfterLast("</think>", text.substringAfter("<think>"))
        return text.replace(Regex("```[A-Za-z]*"), "").trim()
    }

    /** Every balanced (or repaired) JSON value in the text, the longest first. */
    internal fun jsonCandidates(text: String): List<JsonElement> {
        val found = mutableListOf<Pair<Int, JsonElement>>()
        var index = 0
        var tries = 0
        while (index < text.length && tries < 20) {
            val start = text.indexOfAny(charArrayOf('{', '['), index)
            if (start < 0) break
            tries++
            val segment = balancedSegment(text, start)
            val element = segment?.let(::tryParse) ?: repairTruncated(text.substring(start))
            if (element != null) {
                found += (segment?.length ?: (text.length - start)) to element
                index = start + (segment?.length ?: text.length)
            } else {
                index = start + 1
            }
        }
        return found.sortedByDescending { it.first }.map { it.second }
    }

    private fun tryParse(segment: String): JsonElement? = runCatching { json.parseToJsonElement(segment) }.getOrNull()

    /** The JSON value starting at [start] if it closes, else null. */
    private fun balancedSegment(text: String, start: Int): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    /**
     * An answer cut off at the token limit: go back to the last complete object ('}') and close
     * what is still open. Keeps every mix that arrived complete.
     */
    internal fun repairTruncated(fragment: String): JsonElement? {
        var end = fragment.length
        repeat(200) {
            val cut = fragment.lastIndexOf('}', end - 1)
            if (cut < 0) return null
            val prefix = fragment.substring(0, cut + 1)
            closers(prefix)?.let { suffix -> tryParse(prefix + suffix)?.let { return it } }
            end = cut
        }
        return null
    }

    /** Closing brackets for everything open at the end of [prefix]; null when it ends inside a string. */
    private fun closers(prefix: String): String? {
        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        for (c in prefix) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> stack.addLast('}')
                '[' -> stack.addLast(']')
                '}', ']' -> if (stack.isNotEmpty()) stack.removeLast()
            }
        }
        if (inString) return null
        return stack.reversed().joinToString("")
    }

    private fun mixesFrom(element: JsonElement): List<ParsedMix> =
        when (element) {
            is JsonObject -> {
                val nested = mixKeys.firstNotNullOfOrNull { key -> element[key]?.takeIf { it !is JsonNull } }
                when {
                    nested != null -> mixesFrom(nested)
                    looksLikeMix(element) -> listOfNotNull(mixFrom(element, 0))
                    else -> emptyList()
                }
            }
            is JsonArray -> {
                val objects = element.filterIsInstance<JsonObject>()
                if (objects.isNotEmpty() && objects.any(::looksLikeMix)) {
                    objects.mapIndexedNotNull { index, mix -> mixFrom(mix, index) }
                } else {
                    // A flat list of songs: one mix.
                    val tracks = element.mapNotNull(::trackFrom)
                    if (tracks.isEmpty()) emptyList() else listOf(ParsedMix("", "", tracks))
                }
            }
            else -> emptyList()
        }

    private fun looksLikeMix(obj: JsonObject): Boolean =
        (trackKeys + recommendationKeys).any { obj[it] is JsonArray }

    private fun mixFrom(obj: JsonObject, index: Int): ParsedMix? {
        val tracks =
            (trackKeys + recommendationKeys)
                .mapNotNull { obj[it] as? JsonArray }
                .flatMap { array -> array.mapNotNull(::trackFrom) }
        if (tracks.isEmpty()) return null
        return ParsedMix(
            title = obj.string("title", "name").orEmpty(),
            description = obj.string("description", "desc", "subtitle").orEmpty(),
            tracks = tracks,
        )
    }

    private fun trackFrom(element: JsonElement): ParsedMixTrack? =
        when (element) {
            is JsonPrimitive -> {
                val number = element.intOrNull
                val content = element.contentOrNull?.trim().orEmpty()
                when {
                    number != null && !element.isString -> ParsedMixTrack(candidateNumber = number)
                    content.toIntOrNull() != null -> ParsedMixTrack(candidateNumber = content.toInt())
                    videoIdPattern.matches(content) -> ParsedMixTrack(videoId = content)
                    content.isNotEmpty() -> trackFromLine(content)
                    else -> null
                }
            }
            is JsonObject -> {
                val number = (element["n"] ?: element["number"] ?: element["index"] ?: element["candidate"])
                    ?.let { (it as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() }
                val id = element.string("id", "videoId", "songId")?.takeIf { videoIdPattern.matches(it) }
                val title = element.string("title", "song", "track", "name")
                val artist = element.string("artist", "artists", "by")
                when {
                    number != null -> ParsedMixTrack(candidateNumber = number)
                    id != null -> ParsedMixTrack(videoId = id)
                    !title.isNullOrBlank() -> ParsedMixTrack(title = title, artist = artist?.takeIf { it.isNotBlank() })
                    else -> null
                }
            }
            else -> null
        }

    private fun JsonObject.string(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            when (val value = this[key]) {
                is JsonPrimitive -> value.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.joinToString(", ").takeIf { it.isNotEmpty() }
                else -> null
            }
        }

    // --- Plain text fallback -------------------------------------------------------------------

    private val listMarker = Regex("^\\s*(?:[-*•–]|\\d{1,3}[.)])\\s+")
    private val heading = Regex("^\\s*(?:#{1,6}\\s+|\\*\\*)(.+?)(?:\\*\\*)?:?\\s*$")

    /** "Title – Artist", "Title - Artist", "\"Title\" by Artist"; numbered candidates "#12" or "12". */
    internal fun trackFromLine(line: String): ParsedMixTrack? {
        val text = line.replace(listMarker, "").replace("**", "").trim().trim('"')
        if (text.isEmpty()) return null
        Regex("^#?(\\d{1,3})$").matchEntire(text)?.let { return ParsedMixTrack(candidateNumber = it.groupValues[1].toInt()) }
        Regex("^\"?(.+?)\"?\\s+by\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(text)?.let {
            return ParsedMixTrack(title = it.groupValues[1].trim().trim('"'), artist = it.groupValues[2].trim())
        }
        val parts = text.split(Regex("\\s+[–—-]\\s+"), limit = 2)
        if (parts.size == 2 && parts.all { it.isNotBlank() }) {
            return ParsedMixTrack(title = parts[0].trim().trim('"'), artist = parts[1].trim().trim('"'))
        }
        return null
    }

    internal fun parseLines(text: String): List<ParsedMix> {
        val mixes = mutableListOf<ParsedMix>()
        var title = ""
        var tracks = mutableListOf<ParsedMixTrack>()
        fun flush() {
            if (tracks.isNotEmpty()) mixes += ParsedMix(title, "", tracks)
            tracks = mutableListOf()
        }
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val headingMatch = heading.matchEntire(line)
            val isListItem = listMarker.containsMatchIn(rawLine)
            if (headingMatch != null && !isListItem) {
                flush()
                title = headingMatch.groupValues[1].trim().trimEnd(':')
                continue
            }
            if (!isListItem && line.endsWith(":") && line.length <= 80) {
                flush()
                title = line.trimEnd(':').trim()
                continue
            }
            if (isListItem) trackFromLine(line)?.let { tracks += it }
        }
        flush()
        return mixes
    }
}
