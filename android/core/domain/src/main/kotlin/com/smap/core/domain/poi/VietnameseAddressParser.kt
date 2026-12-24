package com.smap.core.domain.poi

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.nlu.QueryIntent
import com.smap.core.domain.nlu.QueryNluNormalizer
import com.smap.core.domain.nlu.StructuredSearchPlan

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
    private val LEADING_SO_RE = Regex("^so +(?=[0-9])")
    private val D_NUMBER_RE = Regex("^d\\.? *(?=\\d+\\b)")
    private val D_DOT_RE = Regex("^d\\. *")
    private val NG_DOT_RE = Regex("^ng\\.? +")
    private val STREET_PREFIXES = listOf("duong ", "hem ", "ngo ", "pho ", "d ")

    fun parse(rawQuery: String): ParsedVietnameseQuery {
        val ascii = PoiContributionOverlayHelper.stripVietnameseDiacritics(rawQuery)
            .replaceFirst(LEADING_SO_RE, "")
        if (ascii.isEmpty()) {
            return ParsedVietnameseQuery(rawQuery, "")
        }

        val parts = ascii.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val primary = parts.firstOrNull().orEmpty()
        val adminFilter = if (parts.size > 1) parts.drop(1).joinToString(" ") else null

        val match = HOUSE_NUMBER_PREFIX.matchEntire(primary)
        val houseNumber = match?.groupValues?.get(1)
        val rawStreet = match?.groupValues?.get(2) ?: primary
        val cleanedStreet = normalizeStreetKey(rawStreet)

        return ParsedVietnameseQuery(
            rawQuery = rawQuery,
            normalizedAscii = ascii,
            houseNumber = houseNumber,
            streetQuery = cleanedStreet,
            adminFilter = adminFilter
        )
    }

    /**
     * Normalizes Vietnamese street names to match SQLite `address_areas.street_key`
     * (e.g. `"duong so 9"` -> `"so 9"`, `"d9"` -> `"so 9"`, `"ng. trai"` -> `"nguyen trai"`).
     */
    fun normalizeStreetKey(rawStreet: String): String {
        val ascii = PoiContributionOverlayHelper.stripVietnameseDiacritics(rawStreet)
        if (ascii.isEmpty()) return ""
        val expanded = ascii.replaceFirst(D_NUMBER_RE, "so ")
            .replaceFirst(D_DOT_RE, "")
            .replaceFirst(NG_DOT_RE, "nguyen ")
        return stripLeadingStreetPrefix(expanded)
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
    private val NON_STREET_CHAR_RE = Regex("[^a-z0-9/ ]+")
    private val MULTI_SPACE_RE = Regex("\\s+")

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

    /**
     * Ranks candidates using NLU slots, word-boundary administrative matching, SQLite prominence,
     * category alignment, and stronger proximity weight for `preferNearby` queries.
     */
    fun rankWithPlan(
        candidates: List<PoiItem>,
        parsedQuery: ParsedVietnameseQuery,
        plan: StructuredSearchPlan,
        userLocation: GeoPoint? = null
    ): List<RankedPoiResult> {
        val targetName = if (plan.intent == QueryIntent.NEARBY_CATEGORY) {
            plan.poiName
        } else {
            plan.poiName.ifBlank { parsedQuery.normalizedAscii }
        }
        val targetHouse = plan.houseNumber.ifBlank { parsedQuery.houseNumber.orEmpty() }
        val targetStreet = VietnameseAddressParser.normalizeStreetKey(plan.street)
        val targetAdmin = QueryNluNormalizer.canonicalizeAdminText(plan.adminArea)
        val dbCategories = plan.category.toDbCategories()
        val maxProximity = if (plan.preferNearby) {
            NavigationConfig.RANK_PROXIMITY_NEARBY
        } else {
            NavigationConfig.RANK_PROXIMITY_DEFAULT
        }

        return candidates.map { poi ->
            var score = scoreNameMatch(poi, targetName)
            if (targetHouse.isNotEmpty() && poi.houseNumber.equals(targetHouse, ignoreCase = true)) {
                score += NavigationConfig.RANK_HOUSE_EXACT
            }
            if (targetStreet.isNotEmpty() && matchesStreet(poi, targetStreet)) {
                score += NavigationConfig.RANK_STREET_MATCH
            }
            if (targetAdmin.isNotEmpty() && matchesAdminBoundary(poi, targetAdmin)) {
                score += NavigationConfig.RANK_ADMIN_EXACT
            }
            if (dbCategories.isNotEmpty() && poi.category.lowercase() in dbCategories) {
                score += NavigationConfig.RANK_CATEGORY_MATCH
            }
            score += prominenceScore(poi.prominence)
            if (poi.isCommunityOverlay) {
                score += NavigationConfig.RANK_OVERLAY_BOOST
            }
            val dist = userLocation?.let { MapGeometryUtils.haversineMeters(it, poi.point) }
            if (dist != null) {
                score += maxProximity / (1.0 + dist / NavigationConfig.RANK_PROXIMITY_DECAY_METERS)
            }
            RankedPoiResult(poi = poi, score = score, distanceMeters = dist)
        }.sortedByDescending { it.score }
    }

    private fun scoreNameMatch(poi: PoiItem, targetName: String): Double {
        if (targetName.isEmpty()) return 0.0
        val nameAscii = poi.nameAscii.ifBlank {
            PoiContributionOverlayHelper.stripVietnameseDiacritics(poi.name)
        }
        return when {
            nameAscii == targetName -> NavigationConfig.RANK_POI_EXACT_NAME
            nameAscii.startsWith(targetName) -> NavigationConfig.RANK_POI_PREFIX_NAME
            nameAscii.contains(targetName) -> NavigationConfig.RANK_POI_CONTAINS_NAME
            else -> 0.0
        }
    }

    fun matchesStreet(poi: PoiItem, normalizedStreetKey: String): Boolean {
        val needle = normalizedStreetKey.trim()
        if (needle.isEmpty()) return false
        val streetKey = VietnameseAddressParser.normalizeStreetKey(poi.street)
        val addressNorm = MULTI_SPACE_RE.replace(
            NON_STREET_CHAR_RE.replace(PoiContributionOverlayHelper.stripVietnameseDiacritics(poi.address), " "),
            " "
        ).trim()
        val paddedNeedle = " $needle "
        return (streetKey.isNotEmpty() && " $streetKey ".contains(paddedNeedle)) ||
            (addressNorm.isNotEmpty() && " $addressNorm ".contains(paddedNeedle))
    }

    fun matchesAdminBoundary(poi: PoiItem, canonicalAdmin: String): Boolean {
        val needle = " $canonicalAdmin "
        val fields = listOf(poi.ward, poi.district, poi.province, poi.address)
        return fields.any { raw ->
            val canonical = QueryNluNormalizer.canonicalizeAdminText(raw)
            canonical.isNotEmpty() && " $canonical ".contains(needle)
        }
    }

    private fun prominenceScore(prominence: Int): Double {
        if (prominence <= 0) return 0.0
        val ratio = (prominence.toDouble() / NavigationConfig.RANK_PROMINENCE_CAP).coerceIn(0.0, 1.0)
        return ratio * NavigationConfig.RANK_PROMINENCE_MAX
    }
}
