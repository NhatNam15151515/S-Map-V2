package com.smap.core.navigation

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver

data class TurnProgress(
    val stepIndex: Int,
    val currentStreetName: String,
    val distanceToNextTurnMeters: Double,
    val currentManeuver: TurnManeuver = TurnManeuver.STRAIGHT,
    val nextManeuver: TurnManeuver? = null,
    val nextStreetName: String = ""
)

/**
 * Turn-by-turn step progression engine designed to prevent premature turn switching:
 * only advances to the next step after actually passing the maneuver point (within 3m tolerance),
 * never switching 5–10m before the intersection.
 */
object TurnByTurnEngine {
    private const val PASSED_TURN_TOLERANCE_METERS: Double = 3.0

    fun evaluate(
        polyline: List<GeoPoint>,
        steps: List<RouteStep>,
        alongTrackMeters: Double,
        previousStepIndex: Int
    ): TurnProgress {
        if (steps.isEmpty() || polyline.isEmpty()) {
            return TurnProgress(0, "", 0.0)
        }

        val cumulativeEndByStep = computeStepEndDistances(polyline, steps)
        var idx = previousStepIndex.coerceIn(0, steps.lastIndex)
        while (idx < steps.lastIndex && alongTrackMeters >= cumulativeEndByStep[idx] - PASSED_TURN_TOLERANCE_METERS) {
            idx++
        }

        val distToTurn = (cumulativeEndByStep[idx] - alongTrackMeters).coerceAtLeast(0.0)
        val nextStep = steps.getOrNull(idx + 1)
        return TurnProgress(
            stepIndex = idx,
            currentStreetName = steps[idx].streetName,
            distanceToNextTurnMeters = distToTurn,
            currentManeuver = steps[idx].maneuver,
            nextManeuver = nextStep?.maneuver,
            nextStreetName = nextStep?.streetName.orEmpty()
        )
    }

    private fun computeStepEndDistances(
        polyline: List<GeoPoint>,
        steps: List<RouteStep>
    ): DoubleArray {
        val ends = DoubleArray(steps.size)
        var acc = 0.0
        for (i in steps.indices) {
            val step = steps[i]
            val segDist = if (step.distanceMeters > 0.0) {
                step.distanceMeters
            } else {
                val safeEnd = step.endIndex.coerceIn(0, polyline.lastIndex)
                val safeStart = step.startIndex.coerceIn(0, safeEnd)
                MapGeometryUtils.polylineLengthMeters(polyline.subList(safeStart, safeEnd + 1))
            }
            acc += segDist
            ends[i] = acc
        }
        return ends
    }
}
