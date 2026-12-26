package com.smap.core.database.sqlite

import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.HouseAnchor
import com.smap.core.domain.poi.HouseLocator
import com.smap.core.domain.poi.HouseMatch
import com.smap.core.domain.poi.ParsedVietnameseQuery
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.RoadSegment
import com.smap.core.domain.poi.RoadVertex
import com.smap.core.domain.poi.VietnameseAddressParser

internal class AddressIndex(private val db: SqliteQueryExecutor) {
    private data class Area(
        val id: Long,
        val street: String,
        val ward: String,
        val district: String,
        val province: String
    ) {
        fun matches(filter: String, aliases: String): Boolean {
            if (filter.isEmpty()) return true
            val units = (listOf(ward, district, province) + aliases.split('|')).map(::canonical)
                .flatMap { listOf(it, it.replaceFirst(ADMIN_PREFIX, "")) }.filter(String::isNotEmpty)
            var remaining = filter
            while (remaining.isNotEmpty()) {
                val unit = units.filter { remaining == it || remaining.startsWith("$it ") }
                    .maxByOrNull { it.length } ?: return false
                remaining = remaining.removePrefix(unit).trim()
            }
            return true
        }
    }

    private val hasLegacy by lazy { db.tableExists("legacy_area") }
    private val hasPredictions by lazy { db.tableExists("address_interpolation") }

    fun lookup(
        query: ParsedVietnameseQuery,
        poi: (Long) -> PoiItem?
    ): List<PoiItem> {
        val queries = VietnameseAddressParser.streetCandidates(query).toList()
        val direct = queries.firstNotNullOfOrNull { find(it, poi).ifEmpty { null } }
        return direct ?: queries.firstNotNullOfOrNull { candidate ->
            correctedStreet(candidate.streetQuery)?.let { street ->
                find(candidate.copy(streetQuery = street), poi).ifEmpty { null }
            }
        }.orEmpty()
    }

    private fun correctedStreet(key: String): String? {
        if (key.length !in MIN_FUZZY..MAX_FUZZY || key.any(Char::isDigit)) return null
        val prefix = key.take(2)
        val keys = db.query(
            "SELECT DISTINCT street_key FROM address_areas WHERE street_key >= ? AND street_key < ? LIMIT 512",
            arrayOf(prefix, prefix + "~")
        ) { it.text(0) }
        return keys.singleOrNull { VietnameseAddressParser.oneTypo(key, it) }
    }

    private fun find(query: ParsedVietnameseQuery, poi: (Long) -> PoiItem?): List<PoiItem> {
        val number = query.houseNumber ?: return emptyList()
        val filter = canonical(query.adminFilter.orEmpty())
        val areas = db.query(
            "SELECT id,street,ward,district,province FROM address_areas WHERE street_key=?",
            arrayOf(query.streetQuery)
        ) { row ->
            Area(row.getLong(0), row.text(1), row.text(2), row.text(DISTRICT), row.text(PROVINCE))
        }
        return areas.flatMap { area ->
            val candidates = anchors(area, filter)
            val match = HouseLocator.locate(number, candidates, segment = ::segment)
            if (match?.confidence == AddressConfidence.EXACT) {
                listOf(match.poiId?.let(poi) ?: pin(area, number, match))
            } else {
                val predicted = if (hasPredictions) {
                    db.findPrediction(area.id, number, hasLegacy) { area.matches(filter, it) }?.let(poi)
                } else {
                    null
                }
                when {
                    predicted != null -> listOf(predicted)
                    match?.confidence == AddressConfidence.INTERPOLATED -> listOf(pin(area, number, match))
                    else -> suggestions(area, number, candidates, match, poi)
                }
            }
        }
    }

    private fun suggestions(
        area: Area,
        number: String,
        candidates: List<HouseAnchor>,
        match: HouseMatch?,
        poi: (Long) -> PoiItem?
    ): List<PoiItem> {
        if (match != null && '/' in number) return listOf(pin(area, number, match))
        val nearby = HouseLocator.alternatives(number, candidates).map { anchor ->
            val result = HouseMatch(anchor.point, AddressConfidence.NEARBY_ADDRESS, nearestNumber = anchor.number)
            val address = pin(area, anchor.number, result)
            anchor.poiId?.let(poi)?.copy(
                address = address.address,
                street = address.street,
                houseNumber = address.houseNumber,
                confidence = address.confidence,
                nearestHouseNumber = address.nearestHouseNumber
            ) ?: address
        }
        return nearby.ifEmpty { streetOnly(area, candidates) }
    }

    private fun streetOnly(area: Area, candidates: List<HouseAnchor>): List<PoiItem> {
        val line = candidates.filter { it.line != null }.groupBy { it.line }.values.maxByOrNull { it.size }
            ?.sortedBy { it.metres } ?: return emptyList()
        val middle = line[line.size / 2]
        val point = segment(requireNotNull(middle.line), middle.metres)?.locate(middle.metres, 0.0) ?: middle.point
        return listOf(pin(area, "", HouseMatch(point, AddressConfidence.STREET_ONLY)))
    }

    private fun pin(area: Area, number: String, match: HouseMatch): PoiItem {
        val title = "$number ${area.street}".trim()
        val address = listOf(title, area.ward, area.province).filter(String::isNotBlank).joinToString()
        return PoiItem(
            poiKey = "address:${canonical(address)}",
            name = title,
            nameAscii = PoiContributionOverlayHelper.stripVietnameseDiacritics(title),
            point = match.point,
            address = address,
            street = area.street,
            houseNumber = number,
            ward = area.ward,
            district = area.district,
            province = area.province,
            confidence = match.confidence,
            nearestHouseNumber = match.nearestNumber,
            isAddressPin = true
        )
    }

    private fun anchors(area: Area, filter: String): List<HouseAnchor> {
        // Include all numbers along the segment so a reset outside the numeric window is visible.
        val legacy = if (hasLegacy) "LEFT JOIN legacy_area l ON l.id=h.legacy_id" else ""
        val names = if (hasLegacy) "l.names" else "NULL"
        val sql = """
            SELECT number,lat,lon,line,m,offset_m,poi_id,$names FROM house_points h $legacy
            WHERE group_id=? ORDER BY h.id
        """.trimIndent()
        val matches = mutableMapOf<String, Boolean>()
        return db.query(sql, arrayOf(area.id.toString())) {
            val aliases = it.text(ALIASES)
            if (!matches.getOrPut(aliases) { area.matches(filter, aliases) }) return@query null
            HouseAnchor(
                number = it.text(0),
                point = GeoPoint(it.getDouble(1), it.getDouble(2)),
                line = it.optionalLong(LINE),
                metres = it.getDouble(METRES),
                offset = it.getDouble(OFFSET),
                poiId = it.optionalLong(POI)
            )
        }.filterNotNull()
    }

    internal fun segment(line: Long, metres: Double): RoadSegment? {
        val sql = """
            SELECT l.lat,l.lon,l.sx,a.m,a.x,a.y,b.m,b.x,b.y
            FROM address_line l JOIN address_vertex a ON a.line=l.id JOIN address_vertex b ON b.line=l.id
            WHERE l.id=? AND a.m=(SELECT max(m) FROM address_vertex WHERE line=l.id AND m<=?)
            AND b.m=(SELECT min(m) FROM address_vertex WHERE line=l.id AND m>?)
        """.trimIndent()
        return db.query(sql, arrayOf(line.toString(), metres.toString(), metres.toString())) {
            RoadSegment(GeoPoint(it.getDouble(0), it.getDouble(1)), it.getDouble(2), it.vertex(START), it.vertex(END))
        }.firstOrNull()
    }

    private fun SqliteRow.vertex(i: Int) = RoadVertex(getDouble(i), getDouble(i + 1), getDouble(i + 2))
    private fun SqliteRow.optionalLong(i: Int) = if (isNull(i)) null else getLong(i)

    private companion object {
        const val MIN_FUZZY = 6
        const val MAX_FUZZY = 60
        const val DISTRICT = 3
        const val PROVINCE = 4
        const val LINE = 3
        const val METRES = 4
        const val OFFSET = 5
        const val POI = 6
        const val ALIASES = 7
        const val START = 3
        const val END = 6
        val ADMIN_PREFIX = Regex("^(thanh pho|tp|tinh|quan|huyen|thi xa|phuong|xa|thi tran|dac khu) ")
        val SPACES = Regex("[.\\s]+")

        fun canonical(text: String): String {
            val name = PoiContributionOverlayHelper.stripVietnameseDiacritics(text).replace(SPACES, " ").trim()
            return when (name) {
                "hcm", "tp hcm", "tphcm", "sai gon" -> "ho chi minh"
                else -> name.replace(Regex("""\b(tp hcm|tphcm|hcm|sai gon)\b"""), "ho chi minh")
                    .replace(Regex("""\btp """), "thanh pho ")
                    .replace(Regex("""\bp """), "phuong ")
                    .replace(Regex("""\bq """), "quan ")
                    .replaceFirst(Regex("^q *(?=[0-9])"), "quan ")
                    .replaceFirst(Regex("^p *(?=[0-9])"), "phuong ")
            }
        }
    }
}

private fun SqliteRow.text(i: Int) = getString(i).orEmpty()

private fun SqliteQueryExecutor.findPrediction(
    group: Long,
    number: String,
    hasLegacy: Boolean,
    matches: (String) -> Boolean
): Long? {
    val legacy = if (hasLegacy) "LEFT JOIN legacy_area l ON l.id=a.legacy_id" else ""
    val names = if (hasLegacy) "l.names" else "NULL"
    val sql = """
        SELECT a.poi_id,$names FROM address_interpolation a $legacy
        WHERE a.group_id=? AND a.number=?
    """.trimIndent()
    val candidates = buildList {
        add(number)
        if ('/' !in number) {
            val digits = number.takeWhile(Char::isDigit)
            if (digits.isNotEmpty() && digits != number) add(digits)
        }
    }
    for (candidate in candidates) {
        val hit = query(sql, arrayOf(group.toString(), candidate)) { row ->
            row.getLong(0).takeIf { matches(row.text(1)) }
        }.firstOrNull()
        if (hit != null) return hit
    }
    return null
}
