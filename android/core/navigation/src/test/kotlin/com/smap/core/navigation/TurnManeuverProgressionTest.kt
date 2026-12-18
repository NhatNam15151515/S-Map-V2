@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnManeuverProgressionTest {
    private val stubEngine = object : OfflineRoutingEngine {
        override suspend fun initialize(graphDirectory: File): Boolean = true
        override fun isInitialized(): Boolean = true
        override suspend fun calculateRoute(
            waypoints: List<GeoPoint>,
            profile: VehicleProfile,
            includeAlternatives: Boolean
        ): RoutingOutcome = RoutingOutcome.Failure(RoutingErrorCode.NO_ROUTE_FOUND)
        override suspend fun snapToRoad(point: GeoPoint): SnappedRoadPoint? = null
        override fun dispose() = Unit
    }

    @Test
    fun `NavigationState exposes currentManeuver, nextManeuver, and nextStreetName across steps`() = runTest {
        val route = CalculatedRoute(
            polyline = listOf(
                GeoPoint(10.7700, 106.7000),
                GeoPoint(10.7710, 106.7000),
                GeoPoint(10.7710, 106.7010)
            ),
            steps = listOf(
                RouteStep(
                    streetName = "Le Loi",
                    distanceMeters = 111.0,
                    durationSeconds = 15.0,
                    startIndex = 0,
                    endIndex = 1,
                    maneuver = TurnManeuver.STRAIGHT
                ),
                RouteStep(
                    streetName = "Nguyen Hue",
                    distanceMeters = 109.0,
                    durationSeconds = 15.0,
                    startIndex = 1,
                    endIndex = 2,
                    maneuver = TurnManeuver.TURN_RIGHT
                )
            ),
            distanceMeters = 220.0,
            durationSeconds = 30.0
        )

        val controller = NavigationSessionController(stubEngine)
        controller.startNavigation(route)

        val initial = controller.state.value
        assertEquals(TurnManeuver.STRAIGHT, initial.currentManeuver)
        assertEquals(TurnManeuver.TURN_RIGHT, initial.nextManeuver)
        assertEquals("Nguyen Hue", initial.nextStreetName)

        // Advance past the intersection into step 1
        val progressed = controller.onGpsTick(
            GpsTick(
                point = GeoPoint(10.7710, 106.7005),
                speedMps = 8.0,
                bearingDeg = 90.0,
                accuracyMeters = 5.0,
                timestampMs = 2_000L
            )
        )
        assertEquals(1, progressed.currentStepIndex)
        assertEquals("Nguyen Hue", progressed.currentStreetName)
        assertEquals(TurnManeuver.TURN_RIGHT, progressed.currentManeuver)
        assertNull(progressed.nextManeuver)
        assertEquals("", progressed.nextStreetName)
    }
}
