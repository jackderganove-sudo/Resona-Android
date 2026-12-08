/*
 * Resona for Android – fork of ArchiveTune (2026) by Rukamori and contributors.
 * GPL-3.0 License
 *
 * Estimated word timing for line-synced lyrics (round 15). Real word
 * timings always win; this only fills in lines that have a start (and maybe
 * an end) but no words. Same rules, constants and test cases as the iPad's
 * `WordTimingEstimator` (Trop/Resona/Lyrics/WordTimingEstimator.swift).
 *
 * - Weight per word = syllables (vowel groups; one per CJK/kana/hangul
 *   character; digits count half), at least 1.
 * - Pauses after punctuation: , ; : → 0.5 syllable, . ! ? … → 0.8 syllable.
 * - Natural pace 0.28 s per syllable, 25 % slack; never longer than 92 % of
 *   the gap to the next line; a known line end is filled exactly.
 */
package moe.rukamori.archivetune.resona

import kotlin.math.ceil

object WordTimingEstimator {
    const val SECONDS_PER_SYLLABLE = 0.28
    const val SLACK = 1.25
    const val FILL_SHARE = 0.92
    const val DEFAULT_GAP_SECONDS = 6.0
    const val SHORT_PAUSE = 0.5
    const val LONG_PAUSE = 0.8
    const val MIN_SPAN_SECONDS = 0.4

    data class Word(
        val text: String,
        val start: Double,
        val end: Double,
    )

    private const val VOWELS =
        "aeiouyäöüáàâãåæéèêëíìîïóòôõøœúùûýÿ" + "аеёиоуыэюяіїє" + "αεηιουωάέήίόύώ"
    private const val SHORT_PAUSE_CHARS = ",;:、，；："
    private const val LONG_PAUSE_CHARS = ".!?…。！？"

    /** CJK ideographs, kana and hangul syllables: one syllable each, own token. */
    fun isCjk(codePoint: Int): Boolean =
        codePoint in 0x4E00..0x9FFF || codePoint in 0x3400..0x4DBF || codePoint in 0xF900..0xFAFF ||
            codePoint in 0x20000..0x2FA1F || codePoint in 0x3040..0x30FF || codePoint in 0x31F0..0x31FF ||
            codePoint in 0xAC00..0xD7AF || codePoint in 0x1100..0x11FF || codePoint in 0x3130..0x318F

    /** Latin, Greek and Cyrillic blocks: syllables are counted by vowel groups. */
    fun isLatinLike(codePoint: Int): Boolean =
        codePoint in 0x0041..0x024F || codePoint in 0x1E00..0x1EFF || codePoint in 0x2C60..0x2C7F ||
            codePoint in 0xA720..0xA7FF || codePoint in 0xAB30..0xAB6F ||
            codePoint in 0x0370..0x03FF || codePoint in 0x1F00..0x1FFF ||
            codePoint in 0x0400..0x052F || codePoint in 0x2DE0..0x2DFF || codePoint in 0xA640..0xA69F

    private fun isWhitespace(codePoint: Int): Boolean = Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)

    /** Words with their trailing spaces; every CJK character is its own token. */
    fun tokenize(text: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                tokens += current.toString()
                current.clear()
            }
        }
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val chars = String(Character.toChars(cp))
            when {
                isWhitespace(cp) -> {
                    current.append(chars)
                    flush()
                }
                isCjk(cp) -> {
                    flush()
                    current.append(chars)
                }
                else -> {
                    // Letters after a CJK character start a new token; punctuation stays with it.
                    if (current.isNotEmpty() && isCjk(current.codePointBefore(current.length)) &&
                        Character.isLetterOrDigit(cp)
                    ) {
                        flush()
                    }
                    current.append(chars)
                }
            }
            i += Character.charCount(cp)
        }
        flush()
        return tokens
    }

    /** Syllables of one token (0 for punctuation-only tokens). */
    fun syllables(token: String): Double {
        var cjk = 0
        var digits = 0
        var vowelGroups = 0
        var otherLetters = 0
        var latinLike = 0
        var inVowel = false
        var i = 0
        val lower = token.lowercase()
        while (i < lower.length) {
            val cp = lower.codePointAt(i)
            i += Character.charCount(cp)
            when {
                isCjk(cp) -> {
                    cjk++
                    inVowel = false
                }
                Character.isDigit(cp) -> {
                    digits++
                    inVowel = false
                }
                Character.isLetter(cp) -> {
                    val c = cp.toChar()
                    if (isLatinLike(cp)) {
                        latinLike++
                        val vowel = cp < 0x10000 && VOWELS.indexOf(c) >= 0
                        if (vowel && !inVowel) vowelGroups++
                        inVowel = vowel
                    } else {
                        otherLetters++
                        inVowel = false
                    }
                }
                else -> inVowel = false
            }
        }
        if (cjk + digits + latinLike + otherLetters == 0) return 0.0
        val latin = if (latinLike > 0) maxOf(1, vowelGroups) else 0
        val other = if (otherLetters > 0) maxOf(1, ceil(otherLetters / 3.0).toInt()) else 0
        val numbers = if (digits > 0) ceil(digits / 2.0).toInt() else 0
        return (cjk + latin + other + numbers).toDouble().coerceAtLeast(1.0)
    }

    /** Pause after a token, in syllables. */
    fun pauseAfter(token: String): Double {
        val last = token.trimEnd().lastOrNull() ?: return 0.0
        return when {
            last in LONG_PAUSE_CHARS -> LONG_PAUSE
            last in SHORT_PAUSE_CHARS -> SHORT_PAUSE
            else -> 0.0
        }
    }

    /**
     * Start/end (seconds) for each token of a line starting at [start].
     * [end]: the line's own end when the source gives one (filled exactly);
     * otherwise the next line's start [nextStart] limits the singing time.
     */
    fun estimate(
        tokens: List<String>,
        start: Double,
        end: Double? = null,
        nextStart: Double? = null,
    ): List<Word> {
        if (tokens.isEmpty()) return emptyList()
        val weights = tokens.map(::syllables)
        val pauses = tokens.mapIndexed { i, t -> if (i < tokens.lastIndex) pauseAfter(t) else 0.0 }
        val units = (weights.sum() + pauses.sum()).takeIf { it > 0 } ?: tokens.size.toDouble()
        val span =
            if (end != null && end > start) {
                end - start
            } else {
                val gap = ((nextStart ?: (start + DEFAULT_GAP_SECONDS)) - start).coerceAtLeast(0.0)
                val natural = units * SECONDS_PER_SYLLABLE * SLACK
                minOf(gap * FILL_SHARE, natural).takeIf { it > 0 } ?: MIN_SPAN_SECONDS
            }
        val perUnit = span / units
        val evenFallback = weights.sum() + pauses.sum() <= 0
        var t = start
        return tokens.mapIndexed { i, token ->
            val d = if (evenFallback) perUnit else weights[i] * perUnit
            val word = Word(token, t, t + d)
            t += d + pauses[i] * perUnit
            word
        }
    }

    fun estimate(
        text: String,
        start: Double,
        end: Double? = null,
        nextStart: Double? = null,
    ): List<Word> = estimate(tokenize(text), start, end, nextStart)
}
