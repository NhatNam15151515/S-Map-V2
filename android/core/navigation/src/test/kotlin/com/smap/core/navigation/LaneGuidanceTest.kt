@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.ActiveBridgeGuidance
import com.smap.core.domain.model.BridgeGuidancePhase
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneAdvisoryKind
import com.smap.core.domain.model.LaneDirection
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.RoadClassKind
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.navigation.BridgeSegmentExtractor
import com.smap.core.domain.navigation.LaneHeuristicEvaluator
import com.smap.core.domain.navigation.LaneHintRouteMatcher
import com.smap.core.domain.navigation.LaneMatchInput
import com.smap.core.domain.navigation.LaneSpecCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaneGuidanceTest {
    private fun northPolyline(count: Int, stepMeters: Double): List<GeoPoint> {
        val latStep = stepMeters / 111_320.0
        return List(count) { i -> GeoPoint(10.7700 + i * latStep, 106.6600) }
    }

    @Test
    fun tier2BlocksLeftLanePromptForMotorcycleOnPrimaryAndTrunkRoads() {
        val primaryMoto = LaneHeuristicEvaluator.evaluate(
            isMotorcycle = true,
            roadClass = RoadClassKind.PRIMARY,
            nextManeuver = TurnManeuver.TURN_LEFT,
            distanceToNextTurnMeters = 180.0,
            bridgeGuidance = null
        )
        assertEquals(LaneAdvisoryKind.NONE, primaryMoto)

        val trunkMoto = LaneHeuristicEvaluator.evaluate(
            isMotorcycle = true,
            roadClass = RoadClassKind.TRUNK,
            nextManeuver = TurnManeuver.KEEP_LEFT,
            distanceToNextTurnMeters = 120.0,
            bridgeGuidance = null
        )
        assertEquals(LaneAdvisoryKind.NONE, trunkMoto)

        // Car IS allowed to get left-lane guidance on primary roads
        val primaryCar = LaneHeuristicEvaluator.evaluate(
            isMotorcycle = false,
            roadClass = RoadClassKind.PRIMARY,
            nextManeuver = TurnManeuver.TURN_LEFT,
            distanceToNextTurnMeters = 180.0,
            bridgeGuidance = null
        )
        assertEquals(LaneAdvisoryKind.KEEP_LEFT_TURN, primaryCar)

        // Motorcycle approaching a bridge split on left gets bridge guidance
        val bridgeSplit = LaneHeuristicEvaluator.evaluate(
            isMotorcycle = true,
            roadClass = RoadClassKind.PRIMARY,
            nextManeuver = TurnManeuver.SLIGHT_LEFT,
            distanceToNextTurnMeters = 200.0,
            bridgeGuidance = ActiveBridgeGuidance(BridgeGuidancePhase.APPROACHING, 200.0, "Cầu Chà Và")
        )
        assertEquals(LaneAdvisoryKind.KEEP_LEFT_FOR_BRIDGE, bridgeSplit)
    }

    @Test
    fun tier1MatcherFiltersByBearingAndBridgeFlag() {
        val polyline = northPolyline(count = 11, stepMeters = 50.0) // 500m heading North (0 deg)
        val steps = listOf(RouteStep("Cầu Chà Và", 500.0, 40.0, 0, 10))
        // Bridge occupies 200m..400m (index 4..8)
        val bridges = BridgeSegmentExtractor.extract(polyline, steps, listOf(4 to 8))
        val pointOnBridge = polyline[6] // 300m along track

        val oppositeDirHint = LaneHint(
            id = "opp",
            point = pointOnBridge,
            headingDeg = 180.0,
            isBridge = true,
            lanesSpec = "left|through|right"
        )
        val frontageRoadHint = LaneHint(
            id = "frontage",
            point = pointOnBridge,
            headingDeg = 0.0,
            isBridge = false, // Parallel ground road beneath bridge
            lanesSpec = "through|right"
        )
        val validBridgeHint = LaneHint(
            id = "bridge_valid",
            point = pointOnBridge,
            headingDeg = 5.0,
            isBridge = true,
            lanesSpec = "left|through|right"
        )

        // Only opposite and frontage hints -> must reject both
        val rejected = LaneHintRouteMatcher.matchAhead(
            LaneMatchInput(
                routePolyline = polyline,
                userAlongTrackMeters = 150.0,
                userHeadingDeg = 0.0,
                bridgeSegments = bridges,
                hints = listOf(oppositeDirHint, frontageRoadHint),
                nextManeuver = TurnManeuver.TURN_RIGHT,
                isMotorcycle = true
            )
        )
        assertNull(rejected)

        // Adding matching bridge hint -> matches and highlights right lane
        val matched = LaneHintRouteMatcher.matchAhead(
            LaneMatchInput(
                routePolyline = polyline,
                userAlongTrackMeters = 150.0,
                userHeadingDeg = 0.0,
                bridgeSegments = bridges,
                hints = listOf(oppositeDirHint, frontageRoadHint, validBridgeHint),
                nextManeuver = TurnManeuver.TURN_RIGHT,
                isMotorcycle = true
            )
        )
        assertNotNull(matched)
        assertEquals(3, matched!!.tier1Lanes.size)
        assertTrue(matched.tier1Lanes[2].highlighted)
        assertTrue(!matched.tier1Lanes[0].highlighted)
    }

    @Test
    fun laneSpecCodecEncodesDecodesMultiDirectionOsmFormatAndPreventsEmptyLane() {
        val parsed = LaneSpecCodec.parseForEditor("reverse;left|through|through;right")
        assertEquals(3, parsed.size)
        assertEquals(setOf(LaneDirection.U_TURN_LEFT, LaneDirection.LEFT), parsed[0])
        assertEquals(setOf(LaneDirection.THROUGH), parsed[1])
        assertEquals(setOf(LaneDirection.THROUGH, LaneDirection.RIGHT), parsed[2])
        assertEquals("reverse;left|through|through;right", LaneSpecCodec.encode(parsed))

        // Toggling off the only remaining direction on lane 1 must be blocked
        val unchanged = LaneSpecCodec.toggleDirection(parsed, 1, LaneDirection.THROUGH)
        assertEquals(setOf(LaneDirection.THROUGH), unchanged[1])

        // Toggling on additional directions supports up to all 4 directions simultaneously
        val multi = LaneSpecCodec.toggleDirection(parsed, 1, LaneDirection.LEFT)
        assertEquals("reverse;left|left;through|through;right", LaneSpecCodec.encode(multi))

        // Add & remove lanes (cannot remove the last lane)
        val added = LaneSpecCodec.addLane(parsed)
        assertEquals(4, added.size)
        val singleLane = listOf(setOf(LaneDirection.THROUGH))
        assertEquals(1, LaneSpecCodec.removeLane(singleLane, 0).size)

        // Multi-direction lane highlights ONLY the matching branch for upcoming turn
        val turnLeftLanes = LaneHintRouteMatcher.parseLanesSpec(
            "left;through|through|through;right",
            TurnManeuver.TURN_LEFT
        )
        assertTrue(turnLeftLanes[0].highlighted)
        assertEquals(setOf(LaneDirection.LEFT), turnLeftLanes[0].highlightedDirections)
        assertTrue(!turnLeftLanes[1].highlighted)
    }
}
