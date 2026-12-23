package com.smap.core.domain.poi

import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoPoint
import kotlin.math.abs
import kotlin.math.hypot

data class HouseAnchor(
    val number: String,
    val point: GeoPoint,
    val line: Long? = null,
    val metres: Double = 0.0,
    val offset: Double = 0.0,
    val poiId: Long? = null
)

data class HouseMatch(
    val point: GeoPoint,
    val confidence: AddressConfidence,
    val poiId: Long? = null,
    val nearestNumber: String? = null
)

data class RoadVertex(val metres: Double, val x: Double, val y: Double)

data class RoadSegment(
    val origin: GeoPoint,
    val metresPerLongitude: Double,
    val start: RoadVertex,
    val end: RoadVertex
) {
    fun locate(metres: Double, offset: Double): GeoPoint? {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val length = hypot(dx, dy)
        if (length == 0.0 || metres !in start.metres..end.metres || end.metres <= start.metres) return null
        val t = (metres - start.metres) / (end.metres - start.metres)
        return GeoPoint(
            lat = origin.lat + (start.y + dy * t + dx * offset / length) / METRES_PER_LATITUDE,
            lon = origin.lon + (start.x + dx * t - dy * offset / length) / metresPerLongitude
        )
    }

    private companion object {
        const val METRES_PER_LATITUDE = 111195.0
    }
}

/** One street and administrative area per call. Never extrapolate beyond a bracket. */
object HouseLocator {
    const val MAX_GAP_METRES = 250.0
    const val MAX_NUMBER_GAP = 40
    private const val NEAREST_NUMBER_GAP = 6
    private const val SUPPORT_METRES = 100.0
    private const val MAX_OFFSET_METRES = 12.0
    private const val MIN_OFFSET_METRES = 4.0

    fun locate(
        requested: String,
        anchors: List<HouseAnchor>,
        maxGap: Double = MAX_GAP_METRES,
        segment: (Long, Double) -> RoadSegment?
    ): HouseMatch? {
        anchors.firstOrNull { it.number.equals(requested, ignoreCase = true) }?.let {
            return HouseMatch(it.point, AddressConfidence.EXACT, it.poiId)
        }
        val target = requested.substringBefore('/').toIntOrNull() ?: return null
        return estimate(target, anchors, maxGap, segment)
    }

    const val MAX_SUGGESTIONS = 3
    private const val MAX_NEARBY_DELTA = 12

    /** Nearby integers are real alternatives, never estimates of the requested coordinate. */
    fun alternatives(requested: String, anchors: List<HouseAnchor>): List<HouseAnchor> {
        val root = requested.substringBefore('/').toIntOrNull() ?: return emptyList()
        return anchors.mapNotNull { anchor ->
            val value = anchor.number.toIntOrNull() ?: return@mapNotNull null
            val delta = abs(root - value)
            if (delta in 1..MAX_NEARBY_DELTA && anchor.line != null) delta to anchor else null
        }.sortedWith(
            compareBy<Pair<Int, HouseAnchor>> { it.first + it.first % 2 }
                .thenBy { it.first % 2 }
                .thenBy { it.second.number }
        ).distinctBy { it.second.number }.take(MAX_SUGGESTIONS).map { it.second }
    }

    private fun estimate(
        target: Int,
        anchors: List<HouseAnchor>,
        maxGap: Double,
        segment: (Long, Double) -> RoadSegment?
    ): HouseMatch? {
        val candidates = anchors.mapNotNull { a ->
            val n = a.number.toIntOrNull() ?: return@mapNotNull null
            if (n % 2 == target % 2) n to a else null
        }
        val nearest = candidates.minByOrNull { abs(it.first - target) } ?: return null
        val estimate = if (nearest.first != target) interpolate(target, candidates, maxGap, segment) else null
        val point = estimate ?: nearby(target, nearest, candidates)?.point ?: return null
        val confidence = if (estimate != null) AddressConfidence.INTERPOLATED else AddressConfidence.NEAREST_ANCHOR
        return HouseMatch(point, confidence, nearestNumber = nearest.second.number.takeIf { estimate == null })
    }

    private fun nearby(
        target: Int,
        nearest: Pair<Int, HouseAnchor>,
        candidates: List<Pair<Int, HouseAnchor>>
    ): HouseAnchor? {
        val (n, anchor) = nearest
        if (target == n) return anchor
        if (abs(target - n) > NEAREST_NUMBER_GAP || anchor.line == null) return null
        return anchor.takeIf {
            candidates.any { (number, other) ->
                val sameSide = other.line == anchor.line && other.offset * anchor.offset > 0.0
                sameSide &&
                    abs(number - n) in 1..NEAREST_NUMBER_GAP &&
                    abs(other.metres - anchor.metres) <= SUPPORT_METRES
            }
        }
    }

    private fun collapse(
        candidates: List<Pair<Int, HouseAnchor>>
    ): List<Pair<Int, HouseAnchor>> = candidates.filter { it.second.line != null }
        .groupBy { (number, a) -> Triple(number, a.line, a.offset > 0) }
        .values.map { group ->
            val (number, first) = group.first()
            val metres = group.map { it.second.metres }.median()
            val offset = group.map { it.second.offset }.median()
            number to first.copy(metres = metres, offset = offset)
        }

    private fun List<Double>.median(): Double {
        val values = sorted()
        return (values[lastIndex / 2] + values[size / 2]) / 2
    }

    private fun interpolate(
        target: Int,
        candidates: List<Pair<Int, HouseAnchor>>,
        maxGap: Double,
        segment: (Long, Double) -> RoadSegment?
    ): GeoPoint? {
        val collapsed = collapse(candidates)
        val brackets = collapsed.groupBy { it.second.line }.values.mapNotNull { group ->
            val low = group.filter { it.first < target }.maxByOrNull { it.first }
            val high = group.filter { it.first > target }.minByOrNull { it.first }
            if (low == null || high == null) null else low to high
        }
        val (low, high) = brackets.singleOrNull() ?: return null
        val a = low.second
        val b = high.second
        val gap = abs(b.metres - a.metres)
        val invalidGap = gap == 0.0 || gap > maxGap || high.first - low.first > MAX_NUMBER_GAP
        if (invalidGap || a.offset * b.offset <= 0.0 || !monotone(collapsed, a, b)) return null
        val ratio = (target - low.first).toDouble() / (high.first - low.first)
        val m = a.metres + ratio * (b.metres - a.metres)
        val lateral = abs(a.offset + ratio * (b.offset - a.offset)).coerceIn(MIN_OFFSET_METRES, MAX_OFFSET_METRES)
        val offset = if (a.offset > 0) lateral else -lateral
        return segment(requireNotNull(a.line), m)?.locate(m, offset)
    }

    private fun monotone(candidates: List<Pair<Int, HouseAnchor>>, a: HouseAnchor, b: HouseAnchor): Boolean {
        val ordered = candidates.filter { it.second.line == a.line && it.second.offset * a.offset > 0 }
            .sortedBy { it.second.metres }
        val first = ordered.indexOfFirst { it.second === a }
        val last = ordered.indexOfFirst { it.second === b }
        if (abs(first - last) != 1) return false
        val from = (minOf(first, last) - 1).coerceAtLeast(0)
        val to = (maxOf(first, last) + 2).coerceAtMost(ordered.size)
        val steps = ordered.subList(from, to).zipWithNext { left, right ->
            if (first < last) right.first - left.first else left.first - right.first
        }
        // For sparse intervals require corroboration beyond the two endpoints.
        val supported = steps.count { it in 1..MAX_NUMBER_GAP } >= 2 ||
            abs(a.number.toInt() - b.number.toInt()) <= NEAREST_NUMBER_GAP
        return supported && steps.all { it >= 0 }
    }
}
