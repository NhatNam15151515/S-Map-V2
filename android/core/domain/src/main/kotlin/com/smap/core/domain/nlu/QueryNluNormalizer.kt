package com.smap.core.domain.nlu

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import java.text.Normalizer

/**
 * Deterministic Vietnamese query normalizer aligned 1-1 with Python `query_nlu/normalizer.py` v4.1.
 * Uses Unicode `\p{L}\p{N}` character classes because Java/Kotlin `\w` is ASCII-only.
 */
object QueryNluNormalizer {
    private const val BIT_COMMA_BEFORE: Int = 1
    private const val BIT_DIGIT_ONLY: Int = 2
    private const val BIT_HOUSE_SLASH: Int = 4
    private const val BIT_ALPHANUMERIC: Int = 8
    private const val BIT_ADMIN_TOKEN: Int = 16
    private const val BIT_STREET_TOKEN: Int = 32
    private const val BIT_HAS_DIACRITIC: Int = 64

    private val MULTI_SPACE_RE = Regex("\\s+")
    private val NORTHERN_ALLEY_RE = Regex(
        "\\b(?:ngo|hem)\\s+(\\d+[a-z]{0,2})\\s+(?:ngach|hem)\\s+(\\d+[a-z]{0,2})\\b"
    )
    private val SUB_ALLEY_CONT_RE = Regex(
        "\\b(\\d+[a-z]{0,2}/\\d+[a-z]{0,2}(?:/\\d+[a-z]{0,2})*)\\s+(?:ngach|hem)\\s+(\\d+[a-z]{0,2})\\b"
    )
    private val NORTHERN_ALLEY_RICH_RE = Regex(
        "(?<![\\p{L}\\p{N}_])(?:ngõ|ngo|hẻm|hem)\\s+(\\d+[a-z]{0,2})\\s+" +
            "(?:ngách|ngach|hẻm|hem)\\s+(\\d+[a-z]{0,2})(?![\\p{L}\\p{N}_])"
    )
    private val SUB_ALLEY_CONT_RICH_RE = Regex(
        "(?<![\\p{L}\\p{N}_])(\\d+[a-z]{0,2}/\\d+[a-z]{0,2}(?:/\\d+[a-z]{0,2})*)\\s+" +
            "(?:ngách|ngach|hẻm|hem)\\s+(\\d+[a-z]{0,2})(?![\\p{L}\\p{N}_])"
    )
    private val SPOKEN_ALLEY_RE = Regex(
        "\\b(\\d+[a-z]{0,2}(?:/\\d+[a-z]{0,2})*)\\s+(?:xuyet|xet|set|sec|xec|gach\\s+cheo|slash)\\s+" +
            "(\\d+[a-z]{0,2})\\b"
    )
    private val SPOKEN_ALLEY_RICH_RE = Regex(
        "(?<![\\p{L}\\p{N}_])(\\d+[a-z]{0,2}(?:/\\d+[a-z]{0,2})*)\\s+" +
            "(?:xuyệt|xuyet|xẹt|xet|sẹt|set|sẹc|sec|xẹc|xec|gạch\\s+chéo|gach\\s+cheo|slash)\\s+" +
            "(\\d+[a-z]{0,2})(?![\\p{L}\\p{N}_])"
    )
    private val ABBR_DOT_BETWEEN_RE = Regex("([a-z0-9])\\.(?=[a-z0-9])")
    private val ABBR_DOT_RICH_RE = Regex("([\\p{L}\\p{N}])\\.(?=[\\p{L}\\p{N}])")
    private val SPACED_SLASH_RE = Regex("(\\d+[a-z]{0,2})\\s*/\\s*(\\d+[a-z]{0,2})")
    private val NON_WORD_RE = Regex("[^a-z0-9/\\s]+")
    private val NON_WORD_RICH_RE = Regex("[^\\p{L}\\p{N}/,;\\s]+")
    private val NON_HOUSE_SLASH_RE = Regex("(?<![a-z0-9])/|/(?![0-9])")
    private val NON_HOUSE_SLASH_RICH_RE = Regex("(?<![\\p{L}\\p{N}_])/|/(?![0-9])")
    private val HOUSE_TOKEN_RE = Regex("^\\d+[a-z]{0,2}(?:/\\d+[a-z]{0,2})*$")
    private val ADMIN_CODE_RE = Regex("^[qp]\\d+$")
    private val STREET_CODE_RE = Regex("^d\\d+[a-z]?$")
    private val ADMIN_STICKY_Q_RE = Regex("\\bq\\s*(\\d+)\\b")
    private val ADMIN_STICKY_P_RE = Regex("\\bp\\s*(\\d+)\\b")
    private val ADMIN_SHORT_H_RE = Regex("\\bh\\s+(?=[a-z])")
    private val ADMIN_SHORT_TP_RE = Regex("\\btp\\s*hcm\\b")
    private val ADMIN_SHORT_TX_RE = Regex("\\btx\\s+(?=[a-z])")
    private val ADMIN_SHORT_TT_RE = Regex("\\btt\\s+(?=[a-z])")
    private val ADMIN_TPHCM_RE = Regex("\\btphcm\\b")

    private val ADMIN_WORDS: Set<String> = setOf(
        "quan",
        "q",
        "phuong",
        "p",
        "huyen",
        "h",
        "xa",
        "tp",
        "tphcm",
        "tinh",
        "tx",
        "tt"
    )
    private val STREET_WORDS: Set<String> = setOf(
        "duong",
        "pho",
        "hem",
        "ngo",
        "ql",
        "tl",
        "dt",
        "dai",
        "lo",
        "quoc"
    )

    fun normalizeQueryWords(
        rawQuery: String,
        maxWords: Int = NavigationConfig.QUERY_NLU_MAX_WORDS
    ): List<String> {
        var text = PoiContributionOverlayHelper.stripVietnameseDiacritics(rawQuery)
        if (text.isEmpty()) return emptyList()

        text = ABBR_DOT_BETWEEN_RE.replace(text, "$1 ")
        text = NON_WORD_RE.replace(text, " ")
        text = MULTI_SPACE_RE.replace(text, " ").trim()
        text = collapseAlleys(text, NORTHERN_ALLEY_RE, SUB_ALLEY_CONT_RE, SPOKEN_ALLEY_RE)
        text = NON_HOUSE_SLASH_RE.replace(text, " ")

        val cleaned = mutableListOf<String>()
        for (tok in text.split(" ")) {
            if (tok.isEmpty()) continue
            if ('/' in tok && !HOUSE_TOKEN_RE.matches(tok)) {
                tok.split('/').filterTo(cleaned) { it.isNotEmpty() }
            } else {
                cleaned.add(tok)
            }
        }
        return cleaned.take(maxWords)
    }

    fun normalizeQueryRich(
        rawQuery: String,
        maxWords: Int = NavigationConfig.QUERY_NLU_MAX_WORDS
    ): NormalizedRichQuery {
        val expectedAscii = normalizeQueryWords(rawQuery, maxWords = maxWords)
        if (expectedAscii.isEmpty()) {
            return NormalizedRichQuery(emptyList(), emptyList(), emptyList())
        }

        var text = Normalizer.normalize(rawQuery, Normalizer.Form.NFC).lowercase().replace('_', ' ')
        text = ABBR_DOT_RICH_RE.replace(text, "$1 ")
        text = NON_WORD_RICH_RE.replace(text, " ")
        text = text.replace(",", " , ").replace(";", " , ")
        text = MULTI_SPACE_RE.replace(text, " ").trim()
        text = collapseAlleys(text, NORTHERN_ALLEY_RICH_RE, SUB_ALLEY_CONT_RICH_RE, SPOKEN_ALLEY_RICH_RE)
        text = NON_HOUSE_SLASH_RICH_RE.replace(text, " ")

        val parsed = collectRichTokens(text, maxWords)
        return if (parsed.asciiWords == expectedAscii) {
            parsed
        } else {
            NormalizedRichQuery(
                asciiWords = expectedAscii,
                displayWords = expectedAscii.toList(),
                commaBefore = List(expectedAscii.size) { 0 }
            )
        }
    }

    fun computeWordFeatureBits(
        asciiWords: List<String>,
        displayWords: List<String>,
        commaBefore: List<Int>
    ): List<Int> {
        val size = minOf(asciiWords.size, displayWords.size, commaBefore.size)
        return List(size) { idx ->
            val ascii = asciiWords[idx]
            val display = displayWords[idx]
            var bits = 0
            if (commaBefore[idx] != 0) bits = bits or BIT_COMMA_BEFORE
            if (ascii.isNotEmpty() && ascii.all { it.isDigit() }) bits = bits or BIT_DIGIT_ONLY
            if ('/' in ascii && HOUSE_TOKEN_RE.matches(ascii)) bits = bits or BIT_HOUSE_SLASH
            if ('/' !in ascii && ascii.any { it.isDigit() } && ascii.any { it in 'a'..'z' }) {
                bits = bits or BIT_ALPHANUMERIC
            }
            if (ascii in ADMIN_WORDS || ADMIN_CODE_RE.matches(ascii)) bits = bits or BIT_ADMIN_TOKEN
            if (ascii in STREET_WORDS || STREET_CODE_RE.matches(ascii)) bits = bits or BIT_STREET_TOKEN
            if (display != ascii) bits = bits or BIT_HAS_DIACRITIC
            bits
        }
    }

    /**
     * Canonicalizes Vietnamese administrative abbreviations (`q1`, `q.1`, `p.5`, `tp.hcm`, `h.`)
     * for strict word-boundary ranking without false numeric prefix matches.
     */
    fun canonicalizeAdminText(rawText: String): String {
        val ascii = PoiContributionOverlayHelper.stripVietnameseDiacritics(rawText)
        if (ascii.isEmpty()) return ""
        var text = ABBR_DOT_BETWEEN_RE.replace(ascii, "$1 ")
        text = NON_WORD_RE.replace(text, " ").replace("/", " ")
        text = MULTI_SPACE_RE.replace(text, " ").trim()
        text = ADMIN_TPHCM_RE.replace(text, "ho chi minh")
        text = ADMIN_SHORT_TP_RE.replace(text, "ho chi minh")
        text = ADMIN_STICKY_Q_RE.replace(text, "quan $1")
        text = ADMIN_STICKY_P_RE.replace(text, "phuong $1")
        text = ADMIN_SHORT_H_RE.replace(text, "huyen ")
        text = ADMIN_SHORT_TX_RE.replace(text, "thi xa ")
        text = ADMIN_SHORT_TT_RE.replace(text, "thi tran ")
        return MULTI_SPACE_RE.replace(text, " ").trim()
    }

    private fun collectRichTokens(text: String, maxWords: Int): NormalizedRichQuery {
        val asciiWords = mutableListOf<String>()
        val displayWords = mutableListOf<String>()
        val commaBefore = mutableListOf<Int>()
        var pendingComma = 0

        for (tok in text.split(" ")) {
            if (tok == ",") {
                if (displayWords.isNotEmpty()) pendingComma = 1
            } else if (tok.isNotEmpty()) {
                val added = appendRichToken(tok, pendingComma, asciiWords, displayWords, commaBefore)
                if (added) pendingComma = 0
            }
        }
        return NormalizedRichQuery(
            asciiWords = asciiWords.take(maxWords),
            displayWords = displayWords.take(maxWords),
            commaBefore = commaBefore.take(maxWords)
        )
    }

    private fun appendRichToken(
        token: String,
        initialComma: Int,
        asciiWords: MutableList<String>,
        displayWords: MutableList<String>,
        commaBefore: MutableList<Int>
    ): Boolean {
        var pendingComma = initialComma
        var appended = false
        for (part in splitSlashParts(token)) {
            val aPart = PoiContributionOverlayHelper.stripVietnameseDiacritics(part)
            if (aPart.isNotEmpty()) {
                asciiWords.add(aPart)
                displayWords.add(part)
                commaBefore.add(pendingComma)
                pendingComma = 0
                appended = true
            }
        }
        return appended
    }

    private fun splitSlashParts(token: String): List<String> {
        val asciiTok = PoiContributionOverlayHelper.stripVietnameseDiacritics(token)
        return if ('/' in token && !HOUSE_TOKEN_RE.matches(asciiTok)) {
            token.split('/').filter { it.isNotEmpty() }
        } else {
            listOf(token)
        }
    }

    private fun collapseAlleys(
        input: String,
        northernAlleyRe: Regex,
        subAlleyContRe: Regex,
        spokenAlleyRe: Regex
    ): String {
        var text = northernAlleyRe.replace(input, "$1/$2")
        text = replaceUntilStable(text, subAlleyContRe, "$1/$2")
        text = replaceUntilStable(text, spokenAlleyRe, "$1/$2")
        return replaceUntilStable(text, SPACED_SLASH_RE, "$1/$2")
    }

    private fun replaceUntilStable(input: String, regex: Regex, replacement: String): String {
        var current = input
        while (true) {
            val updated = regex.replace(current, replacement)
            if (updated == current) return current
            current = updated
        }
    }
}
