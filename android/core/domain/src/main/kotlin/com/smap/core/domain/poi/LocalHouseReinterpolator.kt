package com.smap.core.domain.poi

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SourceTier

data class HouseNode(
    val id: String,
    val houseNumber: String,
    val streetName: String,
    val point: GeoPoint,
    val sourceTier: Int,
    val alongMeters: Double
)

data class ReinterpolationResult(
    val nodes: List<HouseNode>,
    val reinterpolated: Boolean,
    val suppressedOldIds: Set<String>
)

/**
 * Local Piecewise House Number Re-interpolation (`A - B - C - D`):
 * - Separates even/odd house numbers on the same street.
 * - Guards against alley multi-slash numbers (e.g. `12/4/5`) and monotonicity violations.
 * - Replaces only old `INTERPOLATED` (`sourceTier == 0`) points strictly inside `[A, D]`,
 *   recomputing `A -> B` and `B -> D` (snapping to nearby building centroids if available).
 */
@Suppress("TooManyFunctions")
object LocalHouseReinterpolator {
    private const val BUILDING_SNAP_RADIUS_METERS = 25.0
    private val PURE_INT_REGEX = Regex("^\\d+$")

    fun isAlleyHouseNumber(houseNumber: String): Boolean = houseNumber.trim().contains('/')

    fun parseSimpleHouseNumber(houseNumber: String): Int? {
        val trimmed = houseNumber.trim()
        return if (PURE_INT_REGEX.matches(trimmed)) trimmed.toIntOrNull()?.takeIf { it > 0 } else null
    }

    fun reinterpolate(
        existingNodes: List<HouseNode>,
        updatedNode: HouseNode,
        buildingCentroids: List<GeoPoint> = emptyList(),
        previousNode: HouseNode? = null
    ): ReinterpolationResult {
        val working = existingNodes.filterNot { it.id == updatedNode.id }.toMutableList()
        val suppressed = mutableSetOf<String>()
        var reinterpolated = false

        if (previousNode != null && !sameStreet(previousNode.streetName, updatedNode.streetName)) {
            val restored = restoreOldStreetSegment(working, previousNode, buildingCentroids)
            suppressed.addAll(restored.suppressedOldIds)
            if (restored.reinterpolated) {
                working.clear()
                working.addAll(restored.nodes)
                reinterpolated = true
            }
        }

        val targetNum = parseSimpleHouseNumber(updatedNode.houseNumber)
        if (targetNum == null || isAlleyHouseNumber(updatedNode.houseNumber)) {
            working.add(updatedNode.copy(sourceTier = SourceTier.USER_VERIFIED.level))
            return ReinterpolationResult(working, reinterpolated = reinterpolated, suppressedOldIds = suppressed)
        }

        val verifiedB = updatedNode.copy(sourceTier = SourceTier.USER_VERIFIED.level)
        val sameSideAnchors = findSameSideAnchors(working, verifiedB.streetName, targetNum)
        val anchorA = sameSideAnchors.filter { it.alongMeters <= verifiedB.alongMeters }
            .maxByOrNull { it.alongMeters }
        val anchorD = sameSideAnchors.filter { it.alongMeters >= verifiedB.alongMeters }
            .minByOrNull { it.alongMeters }

        if (anchorA == null || anchorD == null || !isMonotonic(anchorA, verifiedB, anchorD)) {
            working.add(verifiedB)
            return ReinterpolationResult(working, reinterpolated = reinterpolated, suppressedOldIds = suppressed)
        }

        val bracketed = working.filter { node ->
            node.sourceTier == SourceTier.INTERPOLATED.level &&
                sameStreet(node.streetName, verifiedB.streetName) &&
                isSameParity(node.houseNumber, targetNum) &&
                node.alongMeters in anchorA.alongMeters..anchorD.alongMeters
        }
        val bracketedIds = bracketed.map(HouseNode::id).toSet()
        suppressed.addAll(bracketedIds)
        working.removeAll { it.id in bracketedIds }
        working.add(verifiedB)

        val recomputed = recomputeSubSegments(anchorA, verifiedB, anchorD, bracketed, buildingCentroids)
        working.addAll(recomputed)
        return ReinterpolationResult(
            nodes = working,
            reinterpolated = true,
            suppressedOldIds = suppressed
        )
    }

    private fun restoreOldStreetSegment(
        working: List<HouseNode>,
        removedNode: HouseNode,
        buildingCentroids: List<GeoPoint>
    ): ReinterpolationResult {
        val oldNum = parseSimpleHouseNumber(removedNode.houseNumber)
        val anchors = oldNum?.let { findSameSideAnchors(working, removedNode.streetName, it) }.orEmpty()
        val anchorA = anchors.filter { it.alongMeters < removedNode.alongMeters }.maxByOrNull { it.alongMeters }
        val anchorD = anchors.filter { it.alongMeters > removedNode.alongMeters }.minByOrNull { it.alongMeters }
        val bracketed = if (oldNum != null && anchorA != null && anchorD != null) {
            working.filter { node ->
                node.sourceTier == SourceTier.INTERPOLATED.level &&
                    sameStreet(node.streetName, removedNode.streetName) &&
                    isSameParity(node.houseNumber, oldNum) &&
                    node.alongMeters in anchorA.alongMeters..anchorD.alongMeters
            }
        } else {
            emptyList()
        }
        if (bracketed.isEmpty() || anchorA == null || anchorD == null) {
            return ReinterpolationResult(working, reinterpolated = false, suppressedOldIds = emptySet())
        }
        val ids = bracketed.map(HouseNode::id).toSet()
        val updated = working.filterNot { it.id in ids }.toMutableList()
        updated.addAll(interpolateBetween(anchorA, anchorD, bracketed, buildingCentroids))
        return ReinterpolationResult(updated, reinterpolated = true, suppressedOldIds = ids)
    }

    private fun findSameSideAnchors(
        nodes: List<HouseNode>,
        streetName: String,
        targetNum: Int
    ): List<HouseNode> = nodes.filter { node ->
        node.sourceTier >= SourceTier.OSM_ORIGINAL.level &&
            sameStreet(node.streetName, streetName) &&
            isSameParity(node.houseNumber, targetNum)
    }

    private fun isMonotonic(a: HouseNode, b: HouseNode, d: HouseNode): Boolean {
        val numA = parseSimpleHouseNumber(a.houseNumber)
        val numB = parseSimpleHouseNumber(b.houseNumber)
        val numD = parseSimpleHouseNumber(d.houseNumber)
        return numA != null &&
            numB != null &&
            numD != null &&
            ((numB in (numA + 1) until numD) || (numB in (numD + 1) until numA))
    }

    private fun recomputeSubSegments(
        anchorA: HouseNode,
        anchorB: HouseNode,
        anchorD: HouseNode,
        oldInterpolated: List<HouseNode>,
        buildingCentroids: List<GeoPoint>
    ): List<HouseNode> {
        val numA = parseSimpleHouseNumber(anchorA.houseNumber)
        val numB = parseSimpleHouseNumber(anchorB.houseNumber)
        val numD = parseSimpleHouseNumber(anchorD.houseNumber)
        if (numA == null || numB == null || numD == null) return emptyList()
        val leftTargets = oldInterpolated.filter { node ->
            parseSimpleHouseNumber(node.houseNumber)?.let { isStrictlyBetween(it, numA, numB) } == true
        }
        val rightTargets = oldInterpolated.filter { node ->
            parseSimpleHouseNumber(node.houseNumber)?.let { isStrictlyBetween(it, numB, numD) } == true
        }
        return interpolateBetween(anchorA, anchorB, leftTargets, buildingCentroids) +
            interpolateBetween(anchorB, anchorD, rightTargets, buildingCentroids)
    }

    private fun interpolateBetween(
        start: HouseNode,
        end: HouseNode,
        targets: List<HouseNode>,
        buildingCentroids: List<GeoPoint>
    ): List<HouseNode> {
        val startNum = parseSimpleHouseNumber(start.houseNumber)
        val endNum = parseSimpleHouseNumber(end.houseNumber)
        val span = if (startNum != null && endNum != null) (endNum - startNum).toDouble() else 0.0
        if (startNum == null || span == 0.0) return emptyList()
        return targets.mapNotNull { target ->
            val num = parseSimpleHouseNumber(target.houseNumber) ?: return@mapNotNull null
            val ratio = ((num - startNum) / span).coerceIn(0.0, 1.0)
            val rawPoint = GeoPoint(
                lat = start.point.lat + (end.point.lat - start.point.lat) * ratio,
                lon = start.point.lon + (end.point.lon - start.point.lon) * ratio
            )
            val snapped = snapToBuilding(rawPoint, buildingCentroids)
            val along = start.alongMeters + (end.alongMeters - start.alongMeters) * ratio
            target.copy(
                point = snapped,
                alongMeters = along,
                sourceTier = SourceTier.INTERPOLATED.level
            )
        }
    }

    private fun snapToBuilding(point: GeoPoint, centroids: List<GeoPoint>): GeoPoint {
        val nearest = centroids.minByOrNull { MapGeometryUtils.haversineMeters(point, it) } ?: return point
        return if (MapGeometryUtils.haversineMeters(point, nearest) <= BUILDING_SNAP_RADIUS_METERS) {
            nearest
        } else {
            point
        }
    }

    private fun isStrictlyBetween(value: Int, bound1: Int, bound2: Int): Boolean {
        val low = minOf(bound1, bound2)
        val high = maxOf(bound1, bound2)
        return value in (low + 1) until high
    }

    private fun isSameParity(houseNumber: String, targetNum: Int): Boolean {
        val n = parseSimpleHouseNumber(houseNumber) ?: return false
        return n % 2 == targetNum % 2
    }

    private fun sameStreet(a: String, b: String): Boolean = PoiContributionOverlayHelper.stripVietnameseDiacritics(a) ==
        PoiContributionOverlayHelper.stripVietnameseDiacritics(b)
}
