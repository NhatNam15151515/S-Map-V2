package com.smap.core.domain.poi

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Conservative fallback for Vietnamese street keys misheard by speech recognition. */
object VietnameseStreetFuzzyMatcher {
    private const val MIN_KEY_LENGTH = 4
    private const val EXACT_PHONETIC_SCORE = 0.96
    private const val MIN_SCORE = 0.78
    private const val RAW_WEIGHT = 0.45
    private const val PHONETIC_WEIGHT = 0.55
    private const val SHORT_TOKEN_COUNT = 2
    private const val SHORT_PHONETIC_DISTANCE = 2
    private const val STRONG_TOKEN_SCORE = 0.75
    private val INITIAL = Regex("^(ngh|ng|gh|gi|tr|ch|ph|qu|hu(?=[aeiouy])|[xsdrgqkc])")
    private val RHYME = Regex("uy|ui|[yi]|oa|ua|oe|ue|ay|ai|au|ao")

    private data class CandidateMatch(
        val candidate: String,
        val score: Double,
        val rawDistance: Int
    )

    fun phoneticKey(normalizedAscii: String): String {
        val clean = PoiContributionOverlayHelper.stripVietnameseDiacritics(normalizedAscii)
        return clean
            .split(' ')
            .filter(String::isNotEmpty)
            .joinToString(" ") { word ->
                val initial = INITIAL.replace(word) { normalizeInitial(it.value) }
                RHYME.replace(initial) { normalizeRhyme(it.value) }
            }
    }

    private fun normalizeInitial(value: String): String = when (value) {
        "tr", "ch" -> "c"
        "x", "s" -> "s"
        "gi", "d", "r" -> "z"
        "ngh", "ng" -> "ng"
        "gh", "g" -> "g"
        "q", "k", "c" -> "k"
        "ph" -> "f"
        "hu", "qu" -> "ku"
        else -> value
    }

    private fun normalizeRhyme(value: String): String = when (value) {
        "uy", "ui", "y", "i" -> "i"
        "oa", "ua" -> "oa"
        "oe", "ue" -> "oe"
        "ay", "ai" -> "ai"
        "au", "ao" -> "ao"
        else -> value
    }

    fun findBestStreetMatch(queryKey: String, candidates: List<String>): String? {
        val query = PoiContributionOverlayHelper.stripVietnameseDiacritics(queryKey)
        if (query.length < MIN_KEY_LENGTH || query.any(Char::isDigit)) return null
        val phonetic = phoneticKey(query)
        return candidates.mapNotNull { evaluateCandidate(query, phonetic, it) }
            .maxWithOrNull(compareBy<CandidateMatch> { it.score }.thenByDescending { it.rawDistance })
            ?.candidate
    }

    private fun evaluateCandidate(
        query: String,
        phonetic: String,
        candidate: String
    ): CandidateMatch? {
        val key = PoiContributionOverlayHelper.stripVietnameseDiacritics(candidate)
        val tokens = query.split(' ')
        val words = key.split(' ')
        if (key.isBlank() || key.any(Char::isDigit) || abs(tokens.size - words.size) > 1) return null
        val candidatePhonetic = phoneticKey(key)
        val rawLength = max(query.length, key.length)
        val rawLimit = if (phonetic == candidatePhonetic) {
            rawLength
        } else {
            ((1 - MIN_SCORE) * rawLength / RAW_WEIGHT).toInt()
        }
        val rawDistance = distance(query, key, rawLimit)
        if (rawDistance > rawLimit) return null
        return score(query, phonetic, key, candidatePhonetic, rawDistance)
            ?.takeIf { it > MIN_SCORE }
            ?.let { CandidateMatch(candidate, it, rawDistance) }
    }

    private fun score(
        query: String,
        phonetic: String,
        key: String,
        candidatePhonetic: String,
        rawDistance: Int
    ): Double? {
        if (phonetic == candidatePhonetic) return EXACT_PHONETIC_SCORE
        val rawLength = max(query.length, key.length)
        val rawSimilarity = 1 - rawDistance.toDouble() / rawLength
        val phoneticLength = max(phonetic.length, candidatePhonetic.length)
        val phoneticLimit = ((1 - MIN_SCORE) * phoneticLength / PHONETIC_WEIGHT).toInt()
        val phoneticDistance = distance(phonetic, candidatePhonetic, phoneticLimit)
        val tokens = query.split(' ')
        val words = key.split(' ')
        val shortName = min(tokens.size, words.size) <= SHORT_TOKEN_COUNT
        val weakShortName = shortName &&
            (phoneticDistance > SHORT_PHONETIC_DISTANCE || !hasStrongToken(tokens, words))
        val score = RAW_WEIGHT * rawSimilarity +
            PHONETIC_WEIGHT * (1 - phoneticDistance.toDouble() / phoneticLength)
        return score.takeIf { phoneticDistance <= phoneticLimit && !weakShortName && it >= MIN_SCORE }
    }

    private fun hasStrongToken(query: List<String>, candidate: List<String>): Boolean = query.any { left ->
        candidate.any { right ->
            phoneticKey(left) == phoneticKey(right) ||
                run {
                    val length = max(left.length, right.length)
                    val limit = ((1 - STRONG_TOKEN_SCORE) * length).toInt()
                    distance(left, right, limit) <= limit
                }
        }
    }

    /** Banded Levenshtein; distances above the bound return bound + 1. */
    private fun distance(left: String, right: String, bound: Int): Int {
        if (abs(left.length - right.length) > bound) return bound + 1
        var previous = IntArray(right.length + 1) { min(it, bound + 1) }
        var current = IntArray(right.length + 1)
        for (i in 1..left.length) {
            current.fill(bound + 1)
            current[0] = min(i, bound + 1)
            var rowMinimum = current[0]
            for (j in max(1, i - bound)..min(right.length, i + bound)) {
                val cost = if (left[i - 1] == right[j - 1]) 0 else 1
                current[j] = min(min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost)
                rowMinimum = min(rowMinimum, current[j])
            }
            if (rowMinimum > bound) return bound + 1
            val swap = previous
            previous = current
            current = swap
        }
        return previous[right.length]
    }
}
