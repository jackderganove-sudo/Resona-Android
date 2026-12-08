/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Lyrics editor model (round 15): pure functions on a list of lines, so the
 * screen stays thin and everything is unit-tested. Same operations, rules and
 * test cases as the iPad's `LyricsEditModel` (Trop/Resona/Lyrics/Editor/).
 *
 * Times are milliseconds. A line has a start (or none while untimed) and
 * optionally word times; words are the line's tokens (WordTimingEstimator
 * tokenization: each word keeps its trailing space, CJK characters stand alone).
 */
package moe.rukamori.archivetune.resona.editor

import moe.rukamori.archivetune.lyrics.LyricsUtils
import moe.rukamori.archivetune.resona.ResonaLyricsText
import moe.rukamori.archivetune.resona.WordTimingEstimator
import java.util.Locale
import kotlin.math.roundToLong

data class EditWord(
    val text: String,
    val startMs: Long? = null,
    val endMs: Long? = null,
)

data class EditLine(
    val text: String,
    val startMs: Long? = null,
    /** Word times; null = line-only. Texts always add up to [text]. */
    val words: List<EditWord>? = null,
)

object LyricsEditModel {
    /** Fine-adjust step of the ±buttons. */
    const val NUDGE_MS = 10L

    /** Length given to the last word of the last line when nothing follows it. */
    const val LAST_WORD_MS = 600L

    // region Load

    /** Any stored format (TTML, enhanced/plain LRC, plain text) → editable lines. */
    fun fromLyrics(raw: String): List<EditLine> {
        if (raw.isBlank()) return emptyList()
        val entries =
            runCatching {
                if (ResonaLyricsText.looksLikeTtml(raw)) LyricsUtils.parseTtml(raw) else LyricsUtils.parseLyrics(raw)
            }.getOrNull().orEmpty().filter { it.text.isNotBlank() && !it.isInstrumental }
        if (entries.isEmpty()) return ResonaLyricsText.lines(raw).map { EditLine(it) }
        return entries.map { entry ->
            val words =
                entry.words
                    ?.filterNot { it.isBackground }
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { list ->
                        // Bare words (no spaces of their own) get one between them.
                        val glued = list.joinToString("") { it.text }.trim() == entry.text.trim()
                        list.mapIndexed { i, w ->
                            val text = if (glued || i == list.lastIndex) w.text else w.text.trimEnd() + " "
                            EditWord(text, (w.startTime * 1000).roundToLong(), (w.endTime * 1000).roundToLong())
                        }
                    }
            val text = words?.joinToString("") { it.text }?.trim() ?: entry.text.trim()
            EditLine(text = text, startMs = entry.time, words = words?.let { trimLast(it) })
        }
    }

    private fun trimLast(words: List<EditWord>): List<EditWord> =
        words.mapIndexed { i, w -> if (i == words.lastIndex) w.copy(text = w.text.trimEnd()) else w }

    // endregion

    // region Text edits

    /** Words of a line: its own word times, or its tokens without times. */
    fun wordsOf(line: EditLine): List<EditWord> =
        line.words ?: WordTimingEstimator.tokenize(line.text).map { EditWord(it) }

    /** New text; word times survive when the word count stays the same. */
    fun setText(lines: List<EditLine>, index: Int, text: String): List<EditLine> =
        lines.update(index) { line ->
            val old = line.words
            val tokens = WordTimingEstimator.tokenize(text)
            val words =
                if (old != null && old.size == tokens.size) {
                    tokens.mapIndexed { i, t -> old[i].copy(text = t) }
                } else {
                    null
                }
            line.copy(text = text, words = words)
        }

    /** Splits a line before word [beforeWord]; the right part starts at that word's time. */
    fun split(lines: List<EditLine>, index: Int, beforeWord: Int): List<EditLine> {
        val line = lines.getOrNull(index) ?: return lines
        val words = wordsOf(line)
        if (beforeWord <= 0 || beforeWord >= words.size) return lines
        val timed = line.words != null
        val left = words.subList(0, beforeWord)
        val right = words.subList(beforeWord, words.size)
        val leftLine = EditLine(left.joinToString("") { it.text }.trimEnd(), line.startMs, if (timed) trimLast(left) else null)
        val rightLine = EditLine(right.joinToString("") { it.text }.trimEnd(), if (timed) right.first().startMs else null, if (timed) right else null)
        return lines.toMutableList().apply {
            set(index, leftLine)
            add(index + 1, rightLine)
        }
    }

    /** Joins a line with the next one (start of the first, words of both). */
    fun merge(lines: List<EditLine>, index: Int): List<EditLine> {
        val a = lines.getOrNull(index) ?: return lines
        val b = lines.getOrNull(index + 1) ?: return lines
        val words =
            if (a.words != null || b.words != null) {
                val left = wordsOf(a).let { list ->
                    list.mapIndexed { i, w -> if (i == list.lastIndex && !w.text.endsWith(" ")) w.copy(text = w.text + " ") else w }
                }
                left + wordsOf(b)
            } else {
                null
            }
        val merged = EditLine(listOf(a.text.trim(), b.text.trim()).filter { it.isNotEmpty() }.joinToString(" "), a.startMs ?: b.startMs, words)
        return lines.toMutableList().apply {
            set(index, merged)
            removeAt(index + 1)
        }
    }

    fun delete(lines: List<EditLine>, index: Int): List<EditLine> =
        if (index in lines.indices) lines.toMutableList().apply { removeAt(index) } else lines

    fun insertAfter(lines: List<EditLine>, index: Int, text: String = ""): List<EditLine> =
        lines.toMutableList().apply { add((index + 1).coerceIn(0, size), EditLine(text)) }

    // endregion

    // region Timing

    /** Sets a line's start; its word times move along so the rhythm stays. */
    fun stampLine(lines: List<EditLine>, index: Int, ms: Long): List<EditLine> =
        lines.update(index) { line ->
            val delta = line.startMs?.let { ms - it }
            val words =
                if (delta != null) {
                    line.words?.map { w -> w.copy(startMs = w.startMs?.plus(delta), endMs = w.endMs?.plus(delta)) }
                } else {
                    line.words
                }
            line.copy(startMs = ms.coerceAtLeast(0), words = words)
        }

    /**
     * Sets the start of word [word] (tapping in rhythm). The previous word
     * ends here; the first word also sets the line start.
     */
    fun stampWord(lines: List<EditLine>, index: Int, word: Int, ms: Long): List<EditLine> =
        lines.update(index) { line ->
            val words = wordsOf(line).toMutableList()
            if (word !in words.indices) return@update line
            val t = ms.coerceAtLeast(0)
            words[word] = words[word].copy(startMs = t, endMs = words[word].endMs?.takeIf { it > t })
            if (word > 0) words[word - 1] = words[word - 1].copy(endMs = t)
            line.copy(startMs = if (word == 0) t else line.startMs ?: t, words = words)
        }

    /** Ends the last word (tap after the last word of a line). */
    fun endLastWord(lines: List<EditLine>, index: Int, ms: Long): List<EditLine> =
        lines.update(index) { line ->
            val words = line.words ?: return@update line
            line.copy(words = words.mapIndexed { i, w -> if (i == words.lastIndex) w.copy(endMs = ms) else w })
        }

    /** ±[NUDGE_MS] on a line (with its words). */
    fun nudgeLine(lines: List<EditLine>, index: Int, deltaMs: Long): List<EditLine> {
        val start = lines.getOrNull(index)?.startMs ?: return lines
        return stampLine(lines, index, (start + deltaMs).coerceAtLeast(0))
    }

    /** ±[NUDGE_MS] on one word start (the previous word's end follows). */
    fun nudgeWord(lines: List<EditLine>, index: Int, word: Int, deltaMs: Long): List<EditLine> {
        val start = lines.getOrNull(index)?.words?.getOrNull(word)?.startMs ?: return lines
        return stampWord(lines, index, word, start + deltaMs)
    }

    /** Line playing at [ms] (last line that started), or -1. */
    fun activeLine(lines: List<EditLine>, ms: Long): Int {
        var active = -1
        lines.forEachIndexed { i, line -> if (line.startMs != null && line.startMs <= ms) active = i }
        return active
    }

    /** Word playing at [ms] within a line, or -1. */
    fun activeWord(line: EditLine, ms: Long): Int {
        val words = line.words ?: return -1
        var active = -1
        words.forEachIndexed { i, w -> if (w.startMs != null && w.startMs <= ms) active = i }
        return active
    }

    /** Lines whose start is earlier than the line before (shown as a warning). */
    fun outOfOrder(lines: List<EditLine>): Set<Int> {
        val result = mutableSetOf<Int>()
        var last = Long.MIN_VALUE
        lines.forEachIndexed { i, line ->
            val s = line.startMs ?: return@forEachIndexed
            if (s < last) result += i
            last = maxOf(last, s)
        }
        return result
    }

    fun isSynced(lines: List<EditLine>): Boolean = lines.any { it.startMs != null }

    /**
     * Untimed lines in synced lyrics get a time between their neighbours
     * (evenly spaced), so nothing is lost on export.
     */
    fun fillMissingTimes(lines: List<EditLine>): List<EditLine> {
        if (!isSynced(lines)) return lines
        val result = lines.toMutableList()
        var i = 0
        while (i < result.size) {
            if (result[i].startMs != null) {
                i++
                continue
            }
            var j = i
            while (j < result.size && result[j].startMs == null) j++
            val before = (i - 1).takeIf { it >= 0 }?.let { result[it].startMs }
            val after = result.getOrNull(j)?.startMs
            val from = before ?: ((after ?: 0L) - (j - i + 1) * 1000L).coerceAtLeast(0)
            val to = after ?: (from + (j - i + 1) * 2000L)
            val step = (to - from) / (j - i + 1)
            for (k in i until j) result[k] = result[k].copy(startMs = from + step * (k - i + 1))
            i = j
        }
        return result
    }

    // endregion

    // region Export

    private fun stamp(ms: Long): String {
        val centis = (ms.coerceAtLeast(0) + 5) / 10
        return String.format(Locale.ROOT, "%02d:%02d.%02d", centis / 6000, centis / 100 % 60, centis % 100)
    }

    /** Enhanced LRC when a line has word times, plain LRC otherwise; plain text when unsynced. */
    fun toLrc(lines: List<EditLine>): String {
        val filled = fillMissingTimes(lines)
        if (!isSynced(filled)) return filled.joinToString("\n") { it.text }
        return filled.mapIndexed { i, line ->
            val start = line.startMs ?: 0L
            val words = line.words?.takeIf { ws -> ws.all { it.startMs != null } }
            if (words == null) {
                "[${stamp(start)}]${line.text}"
            } else {
                val end = wordEnd(filled, i, words.lastIndex)
                "[${stamp(start)}]" + words.joinToString("") { "<${stamp(it.startMs!!)}>${it.text}" } + "<${stamp(end)}>"
            }
        }.joinToString("\n")
    }

    /** End of a word: its own end, else the next word's start, else the next line's start (≤ +600 ms after the last word). */
    fun wordEnd(lines: List<EditLine>, index: Int, word: Int): Long {
        val words = lines[index].words.orEmpty()
        val w = words[word]
        w.endMs?.let { return it }
        words.getOrNull(word + 1)?.startMs?.let { return it }
        val start = w.startMs ?: lines[index].startMs ?: 0L
        val next = lines.drop(index + 1).firstNotNullOfOrNull { it.startMs }
        return if (next != null && next > start) minOf(next, start + LAST_WORD_MS) else start + LAST_WORD_MS
    }

    private fun ttmlTime(ms: Long): String {
        val t = ms.coerceAtLeast(0)
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", t / 3_600_000, t / 60_000 % 60, t / 1000 % 60, t % 1000)
    }

    private fun xml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** TTML (word spans when the line has word times). Line end = next line start or last word end. */
    fun toTtml(lines: List<EditLine>, durationMs: Long? = null): String {
        val filled = fillMissingTimes(lines)
        val synced = isSynced(filled)
        val sb = StringBuilder()
        val timing = if (filled.any { l -> l.words?.all { it.startMs != null } == true }) "Word" else if (synced) "Line" else "None"
        sb.append("""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="$timing">""")
        val lastEnd = if (synced) lineEnd(filled, filled.lastIndex, durationMs) else null
        sb.append(if (lastEnd != null) """<body dur="${ttmlTime(lastEnd)}"><div>""" else "<body><div>")
        filled.forEachIndexed { i, line ->
            if (!synced) {
                sb.append("<p>").append(xml(line.text)).append("</p>")
                return@forEachIndexed
            }
            val begin = line.startMs ?: 0L
            sb.append("""<p begin="${ttmlTime(begin)}" end="${ttmlTime(lineEnd(filled, i, durationMs))}">""")
            val words = line.words?.takeIf { ws -> ws.all { it.startMs != null } }
            if (words == null) {
                sb.append(xml(line.text))
            } else {
                words.forEachIndexed { k, w ->
                    sb.append("""<span begin="${ttmlTime(w.startMs!!)}" end="${ttmlTime(wordEnd(filled, i, k))}">""")
                    sb.append(xml(w.text.trimEnd())).append("</span>")
                    if (w.text.endsWith(" ")) sb.append(" ")
                }
            }
            sb.append("</p>")
        }
        sb.append("</div></body></tt>")
        return sb.toString()
    }

    private fun lineEnd(lines: List<EditLine>, index: Int, durationMs: Long?): Long {
        val line = lines[index]
        val start = line.startMs ?: 0L
        val lastWord = line.words?.takeIf { ws -> ws.all { it.startMs != null } }?.let { wordEnd(lines, index, it.lastIndex) }
        val next = lines.drop(index + 1).firstNotNullOfOrNull { it.startMs }?.takeIf { it > start }
        return when {
            lastWord != null -> if (next != null) minOf(maxOf(lastWord, start + 1), next) else lastWord
            next != null -> next
            durationMs != null && durationMs > start -> minOf(durationMs, start + 5000)
            else -> start + 5000
        }
    }

    // endregion

    private inline fun List<EditLine>.update(index: Int, block: (EditLine) -> EditLine): List<EditLine> =
        if (index in indices) toMutableList().apply { set(index, block(get(index))) } else this
}
