package com.smap.core.domain.poi

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem

data class ParsedVietnameseQuery(
    val rawQuery: String,
    val normalizedAscii: String,
    val houseNumber: String? = null,
    val streetQuery: String = "",
    val adminFilter: String? = null
)

/**
 * Parses Vietnamese free-text search queries such as `"260C Pasteur, Quận 3"` or
 * `"185/12 Ni Sư Huỳnh Liên"` into structured house number, street, and admin segments.
 */
object VietnameseAddressParser {
    private val HOUSE_NUMBER_PREFIX = Regex("^(\\d+[a-z]?(?:/\\d+[a-z]?)*)\\s+(.+)$")
    private val STREET_PREFIXES = listOf("duong ", "hem ", "ngo ", "pho ", "d ")

    fun parse(rawQuery: String): ParsedVietnameseQuery {
        val ascii = PoiContributionOverlayHelper.stripVietnameseDiacritics(rawQuery)
            .replaceFirst(Regex("^so +(?=[0-9])"), "")
        if (ascii.isEmpty()) {
            return ParsedVietnameseQuery(rawQuery, "")
        }

        val parts = ascii.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val primary = parts.firstOrNull().orEmpty()
        val adminFilter = if (parts.size > 1) parts.drop(1).joinToString(" ") else null

        val match = HOUSE_NUMBER_PREFIX.matchEntire(primary)
        val houseNumber = match?.groupValues?.get(1)
        val rawStreet = match?.groupValues?.get(2) ?: primary
        val expanded = rawStreet.replaceFirst(Regex("^d\\.? *(?=\\d+\\b)"), "so ")
            .replaceFirst(Regex("^d\\. *"), "")
            .replaceFirst(Regex("^ng\\.? +"), "nguyen ")
        val cleanedStreet = stripLeadingStreetPrefix(expanded)

        return ParsedVietnameseQuery(
            rawQuery = rawQuery,
            normalizedAscii = ascii,
            houseNumber = houseNumber,
            streetQuery = cleanedStreet,
            adminFilter = adminFilter
        )
    }

    /** Try the longest actual street first. A shorter split needs a matching area from SQLite. */
    fun streetCandidates(query: ParsedVietnameseQuery): Sequence<ParsedVietnameseQuery> {
        val street = query.streetQuery.replace(Regex("[^a-z0-9/ -]+"), " ").trim()
        val words = street.split(Regex("\\s+"))
        return (words.size downTo 1).asSequence().map { count ->
            val suffix = words.drop(count).joinToString(" ")
            val area = listOf(suffix, query.adminFilter.orEmpty()).filter(String::isNotBlank).joinToString(" ")
            query.copy(streetQuery = words.take(count).joinToString(" "), adminFilter = area.ifBlank { null })
        }
    }

    fun oneTypo(left: String, right: String): Boolean {
        if (left == right || right.any(Char::isDigit)) return false
        val shorter = if (left.length <= right.length) left else right
        val longer = if (shorter == left) right else left
        val i = shorter.commonPrefixWith(longer).length
        return when (longer.length - shorter.length) {
            1 -> longer.removeRange(i, i + 1) == shorter
            0 -> shorter.drop(i + 1) == longer.drop(i + 1) ||
                (
                    i + 1 < shorter.length &&
                        shorter.substring(i, i + 2).reversed() == longer.substring(i, i + 2) &&
                        shorter.drop(i + 2) == longer.drop(i + 2)
                    )
            else -> false
        }
    }

    private fun stripLeadingStreetPrefix(text: String): String {
        for (prefix in STREET_PREFIXES) {
            if (text.startsWith(prefix)) {
                return text.removePrefix(prefix).trim()
            }
        }
        return text
    }
}

data class RankedPoiResult(
    val poi: PoiItem,
    val score: Double,
    val distanceMeters: Double?
)

/**
 * Ranks offline POI search candidates combining exact/prefix name match, house-number match,
 * community overlay boost, and Haversine proximity to the user's current position.
 */
object PoiSearchRanker {
    private const val SCORE_EXACT_NAME: Double = 100.0
    private const val SCORE_PREFIX_NAME: Double = 70.0
    private const val SCORE_CONTAINS_NAME: Double = 40.0
    private const val SCORE_HOUSE_EXACT: Double = 35.0
    private const val SCORE_OVERLAY_BOOST: Double = 10.0
    private const val DISTANCE_DECAY_METERS: Double = 2_000.0
    private const val MAX_PROXIMITY_SCORE: Double = 30.0

    fun rank(
        candidates: List<PoiItem>,
        parsedQuery: ParsedVietnameseQuery,
        userLocation: GeoPoint? = null
    ): List<RankedPoiResult> {
        val q = parsedQuery.normalizedAscii
        return candidates.map { poi ->
            val nameAscii = poi.nameAscii.ifBlank {
                PoiContributionOverlayHelper.stripVietnameseDiacritics(poi.name)
            }
            var score = when {
                q.isNotEmpty() && nameAscii == q -> SCORE_EXACT_NAME
                q.isNotEmpty() && nameAscii.startsWith(q) -> SCORE_PREFIX_NAME
                q.isNotEmpty() && nameAscii.contains(q) -> SCORE_CONTAINS_NAME
                else -> 0.0
            }
            if (parsedQuery.houseNumber != null &&
                poi.houseNumber.equals(parsedQuery.houseNumber, ignoreCase = true)
            ) {
                score += SCORE_HOUSE_EXACT
            }
            if (poi.isCommunityOverlay) {
                score += SCORE_OVERLAY_BOOST
            }
            val dist = userLocation?.let { MapGeometryUtils.haversineMeters(it, poi.point) }
            if (dist != null) {
                score += MAX_PROXIMITY_SCORE / (1.0 + dist / DISTANCE_DECAY_METERS)
            }
            RankedPoiResult(poi = poi, score = score, distanceMeters = dist)
        }.sortedByDescending { it.score }
    }
}
