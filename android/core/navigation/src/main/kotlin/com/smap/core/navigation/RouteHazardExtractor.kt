package com.smap.core.navigation

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.RoadEnvironment

/**
 * Extracts route-derived traffic hazards (sharp curves, roundabouts, U-turns, tunnels, ferries)
 * directly from [CalculatedRoute.steps] and [CalculatedRoute.roadEnvironmentBySegment] so every
 * navigation session starts with geometry-based hazards even when community overlay is empty.
 */
object RouteHazardExtractor {
    fun extract(route: CalculatedRoute): List<TrafficHazard> {
        val polyline = route.polyline
        if (polyline.isEmpty() || route.steps.isEmpty()) return emptyList()

        val result = LinkedHashMap<String, TrafficHazard>()
        for ((index, step) in route.steps.withIndex()) {
            val ptIdx = step.startIndex.coerceIn(0, polyline.lastIndex)
            val point = polyline[ptIdx]
            val heading = bearingAtIndex(polyline, ptIdx)

            maneuverToHazardType(step.maneuver)?.let { type ->
                val id = "route:${type.name.lowercase()}:$ptIdx"
                result.putIfAbsent(
                    id,
                    TrafficHazard(
                        id = id,
                        type = type,
                        point = point,
                        maxSpeedKmh = step.maxSpeedKmh,
                        directionDeg = heading,
                        name = step.streetName
                    )
                )
            }

            val env = route.roadEnvironmentBySegment.getOrNull(index)
            environmentToHazardType(env)?.let { type ->
                val id = "route:${type.name.lowercase()}:$ptIdx"
                result.putIfAbsent(
                    id,
                    TrafficHazard(
                        id = id,
                        type = type,
                        point = point,
                        maxSpeedKmh = step.maxSpeedKmh,
                        directionDeg = heading,
                        name = step.streetName
                    )
                )
            }
        }
        return result.values.toList()
    }

    private fun maneuverToHazardType(maneuver: TurnManeuver): HazardType? = when (maneuver) {
        TurnManeuver.SHARP_LEFT, TurnManeuver.SHARP_RIGHT -> HazardType.SHARP_CURVE
        TurnManeuver.ROUNDABOUT -> HazardType.ROUNDABOUT
        TurnManeuver.U_TURN_LEFT, TurnManeuver.U_TURN_RIGHT -> HazardType.U_TURN
        else -> null
    }

    private fun environmentToHazardType(env: RoadEnvironment?): HazardType? = when (env) {
        RoadEnvironment.TUNNEL -> HazardType.TUNNEL
        RoadEnvironment.FERRY -> HazardType.FERRY
        else -> null
    }

    private fun bearingAtIndex(polyline: List<GeoPoint>, index: Int): Double? {
        if (polyline.size < 2) return null
        val fromIdx = if (index > 0) index - 1 else 0
        val toIdx = if (index > 0) index else 1
        return MapGeometryUtils.bearingDegrees(polyline[fromIdx], polyline[toIdx])
    }
}
