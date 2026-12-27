@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.BridgeGuidancePhase
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.navigation.BridgeSegmentExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeSegmentExtractorTest {
    private fun straightLineMeters(count: Int, stepMeters: Double): List<GeoPoint> {
        val latStep = stepMeters / 111_320.0
        return List(count) { i -> GeoPoint(10.7700 + i * latStep, 106.6600) }
    }

    @Test
    fun filtersShortCulvertsAndBuildsApproachAndBridgeZone() {
        // 11 points spaced 50m apart = 500m total
        val polyline = straightLineMeters(count = 11, stepMeters = 50.0)
        val steps = listOf(
            RouteStep(
                streetName = "Cầu vượt Lăng Cha Cả",
                distanceMeters = 500.0,
                durationSeconds = 40.0,
                startIndex = 0,
                endIndex = 10
            )
        )
        // Short bridge: 20m (not in this grid, simulate with denser line)
        val denseLine = straightLineMeters(count = 6, stepMeters = 5.0) // 25m total
        val filtered = BridgeSegmentExtractor.extract(denseLine, emptyList(), listOf(0 to 5))
        assertTrue(filtered.isEmpty())

        // Significant bridge: index 6..9 (300m..450m, length = 150m >= 30m)
        val segments = BridgeSegmentExtractor.extract(polyline, steps, listOf(6 to 9))
        assertEquals(1, segments.size)
        val seg = segments.single()
        assertEquals("Cầu vượt Lăng Cha Cả", seg.name)
        assertTrue(seg.bridgeLengthMeters in 145.0..155.0)
        assertTrue(seg.approachStartMeters in 115.0..125.0) // 300 - 180 = 120m
        assertTrue(seg.approachAndBridgePoints.size >= 4)
    }

    @Test
    fun evaluatesApproachingOnBridgeAndClearedPhases() {
        val polyline = straightLineMeters(count = 21, stepMeters = 50.0) // 1000m total
        val steps = listOf(
            RouteStep("Cầu Sài Gòn", 1000.0, 70.0, 0, 20)
        )
        // Bridge at 500m..700m (index 10..14)
        val segments = BridgeSegmentExtractor.extract(polyline, steps, listOf(10 to 14))
        assertEquals(1, segments.size)

        // Far away (100m -> 400m to bridge > 300m): no banner
        assertNull(BridgeSegmentExtractor.evaluateActiveBridge(segments, alongTrackMeters = 100.0))

        // Within 300m (260m -> ~240m to bridge): APPROACHING
        val approaching = BridgeSegmentExtractor.evaluateActiveBridge(segments, alongTrackMeters = 260.0)
        assertNotNull(approaching)
        assertEquals(BridgeGuidancePhase.APPROACHING, approaching?.phase)
        assertTrue((approaching?.distanceToBridgeMeters ?: 0.0) in 230.0..250.0)
        assertEquals("Cầu Sài Gòn", approaching?.bridgeName)

        // On bridge (600m): ON_BRIDGE
        val onBridge = BridgeSegmentExtractor.evaluateActiveBridge(segments, alongTrackMeters = 600.0)
        assertNotNull(onBridge)
        assertEquals(BridgeGuidancePhase.ON_BRIDGE, onBridge?.phase)
        assertEquals(0.0, onBridge?.distanceToBridgeMeters ?: -1.0, 0.01)

        // Passed bridge (750m): cleared back to default Liquid Glass
        assertNull(BridgeSegmentExtractor.evaluateActiveBridge(segments, alongTrackMeters = 750.0))
    }
}
