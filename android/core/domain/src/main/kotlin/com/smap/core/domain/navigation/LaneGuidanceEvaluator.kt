package com.smap.core.domain.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.ActiveBridgeGuidance
import com.smap.core.domain.model.ActiveLaneGuidance
import com.smap.core.domain.model.BridgeGuidancePhase
import com.smap.core.domain.model.BridgeSegment
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneAdvisoryKind
import com.smap.core.domain.model.LaneArrowItem
import com.smap.core.domain.model.LaneDirection
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.RoadClassKind
import com.smap.core.domain.model.TurnManeuver

data class LaneMatchInput(
    val routePolyline: List<GeoPoint>,
    val userAlongTrackMeters: Double,
    val userHeadingDeg: Double?,
    val bridgeSegments: List<BridgeSegment>,
    val hints: List<LaneHint>,
    val nextManeuver: TurnManeuver,
    val isMotorcycle: Boolean
)

/**
 * Tier 1 matcher: matches verified OSM/community lane hints ahead (<= 300m),
 * enforcing cross-track <= 25m, heading <= 45 deg, and matching `isBridge` against route bridge segments.
 */
object LaneHintRouteMatcher {
    fun matchAhead(input: LaneMatchInput): ActiveLaneGuidance? {
        if (input.routePolyline.size < 2 || input.hints.isEmpty()) return null
        val candidates = input.hints.mapNotNull { hint -> evaluateCandidate(input, hint) }
        val best = candidates.minWithOrNull(
            compareBy<Pair<LaneHint, Double>> { !it.first.isLocal }.thenBy { it.second }
        ) ?: return null
        val parsed = parseLanesSpec(best.first.lanesSpec, input.nextManeuver)
        return if (parsed.isEmpty()) {
            null
        } else {
            ActiveLaneGuidance(tier1Lanes = parsed, aheadMeters = best.second)
        }
    }

    private fun evaluateCandidate(input: LaneMatchInput, hint: LaneHint): Pair<LaneHint, Double>? {
        if (!matchesVehicle(hint.vehicleFilter, input.isMotorcycle)) return null
        val proj = MapGeometryUtils.projectPointOntoPolyline(hint.point, input.routePolyline) ?: return null
        val ahead = proj.alongTrackMeters - input.userAlongTrackMeters
        val inRange = ahead in 0.0..NavigationConfig.LANE_HINT_MAX_AHEAD_METERS
        val onRoad = proj.crossTrackMeters <= NavigationConfig.LANE_HINT_MAX_CROSS_TRACK_METERS
        val headingMatches = hint.headingDeg == null ||
            input.userHeadingDeg == null ||
            MapGeometryUtils.angularDiffDegrees(input.userHeadingDeg, hint.headingDeg) <=
            NavigationConfig.LANE_HINT_HEADING_TOLERANCE_DEG
        val routeIsBridge = input.bridgeSegments.any {
            proj.alongTrackMeters in it.bridgeStartMeters..it.bridgeEndMeters
        }
        val bridgeMatches = hint.isBridge == routeIsBridge
        val spatialMatch = inRange && onRoad
        return if (spatialMatch && headingMatches && bridgeMatches) hint to ahead else null
    }

    private fun matchesVehicle(filter: String, isMotorcycle: Boolean): Boolean {
        val norm = filter.trim().lowercase()
        return when {
            norm.isEmpty() || norm == "all" || norm == "mixed" -> true
            isMotorcycle -> norm != "car" && norm != "car_only"
            else -> norm != "motorcycle" && norm != "moto_only"
        }
    }

    fun parseLanesSpec(rawSpec: String, nextManeuver: TurnManeuver): List<LaneArrowItem> {
        val expanded = expandVietnamPreset(rawSpec.trim().lowercase())
        if (expanded.isBlank()) return emptyList()
        val desired = desiredDirectionsFor(nextManeuver)
        return expanded.split('|').mapNotNull { laneToken ->
            val dirs = laneToken.split(';')
                .mapNotNull(::parseDirectionToken)
                .toSet()
            if (dirs.isEmpty()) {
                null
            } else {
                val matched = dirs.filter { it in desired }.toSet()
                LaneArrowItem(
                    directions = dirs,
                    highlighted = matched.isNotEmpty(),
                    highlightedDirections = matched
                )
            }
        }
    }

    private fun expandVietnamPreset(spec: String): String = when (spec) {
        "mixed" -> "left;through|through|through;right"
        "moto_right" -> "left|through|through;right"
        "bridge_left" -> "slight_left|slight_left|slight_right"
        "bridge_right" -> "slight_left|slight_right|slight_right"
        else -> spec
    }

    private fun parseDirectionToken(token: String): LaneDirection? = when (token.trim()) {
        "left", "sharp_left" -> LaneDirection.LEFT
        "slight_left", "merge_to_left" -> LaneDirection.SLIGHT_LEFT
        "through", "straight", "none", "" -> LaneDirection.THROUGH
        "slight_right", "merge_to_right" -> LaneDirection.SLIGHT_RIGHT
        "right", "sharp_right" -> LaneDirection.RIGHT
        "reverse", "u_turn_left" -> LaneDirection.U_TURN_LEFT
        "u_turn_right" -> LaneDirection.U_TURN_RIGHT
        else -> null
    }

    private fun desiredDirectionsFor(maneuver: TurnManeuver): Set<LaneDirection> = when (maneuver) {
        TurnManeuver.TURN_LEFT, TurnManeuver.SHARP_LEFT -> setOf(LaneDirection.LEFT, LaneDirection.SLIGHT_LEFT)
        TurnManeuver.SLIGHT_LEFT, TurnManeuver.KEEP_LEFT -> setOf(LaneDirection.SLIGHT_LEFT, LaneDirection.LEFT)
        TurnManeuver.TURN_RIGHT, TurnManeuver.SHARP_RIGHT -> setOf(LaneDirection.RIGHT, LaneDirection.SLIGHT_RIGHT)
        TurnManeuver.SLIGHT_RIGHT, TurnManeuver.KEEP_RIGHT -> setOf(LaneDirection.SLIGHT_RIGHT, LaneDirection.RIGHT)
        TurnManeuver.U_TURN_LEFT -> setOf(LaneDirection.U_TURN_LEFT, LaneDirection.LEFT)
        TurnManeuver.U_TURN_RIGHT -> setOf(LaneDirection.U_TURN_RIGHT, LaneDirection.RIGHT)
        TurnManeuver.STRAIGHT, TurnManeuver.ROUNDABOUT, TurnManeuver.ARRIVE -> setOf(LaneDirection.THROUGH)
    }
}

/**
 * Tier 2 Vietnam-safe heuristic lane advisory (text/icon only, never fabricates multi-lane diagrams).
 * Explicitly blocks left-lane prompts for motorcycles on major arterial roads (primary/trunk/motorway).
 */
object LaneHeuristicEvaluator {
    private val LEFT_MANEUVERS = setOf(
        TurnManeuver.TURN_LEFT,
        TurnManeuver.SHARP_LEFT,
        TurnManeuver.SLIGHT_LEFT,
        TurnManeuver.KEEP_LEFT,
        TurnManeuver.U_TURN_LEFT
    )
    private val RIGHT_MANEUVERS = setOf(
        TurnManeuver.TURN_RIGHT,
        TurnManeuver.SHARP_RIGHT,
        TurnManeuver.SLIGHT_RIGHT,
        TurnManeuver.KEEP_RIGHT
    )

    fun evaluate(
        isMotorcycle: Boolean,
        roadClass: RoadClassKind,
        nextManeuver: TurnManeuver,
        distanceToNextTurnMeters: Double,
        bridgeGuidance: ActiveBridgeGuidance?
    ): LaneAdvisoryKind {
        if (bridgeGuidance?.phase == BridgeGuidancePhase.APPROACHING) {
            return when (nextManeuver) {
                TurnManeuver.SLIGHT_LEFT, TurnManeuver.KEEP_LEFT -> LaneAdvisoryKind.KEEP_LEFT_FOR_BRIDGE
                TurnManeuver.SLIGHT_RIGHT, TurnManeuver.KEEP_RIGHT -> LaneAdvisoryKind.KEEP_RIGHT_FOR_BRIDGE
                else -> LaneAdvisoryKind.NONE
            }
        }
        if (distanceToNextTurnMeters > NavigationConfig.LANE_HINT_MAX_AHEAD_METERS) {
            return LaneAdvisoryKind.NONE
        }
        val blockLeftForMoto = isMotorcycle && roadClass.isMajorArterial
        return when {
            nextManeuver in RIGHT_MANEUVERS -> LaneAdvisoryKind.KEEP_RIGHT_TURN
            nextManeuver in LEFT_MANEUVERS && !blockLeftForMoto -> LaneAdvisoryKind.KEEP_LEFT_TURN
            else -> LaneAdvisoryKind.NONE
        }
    }
}
