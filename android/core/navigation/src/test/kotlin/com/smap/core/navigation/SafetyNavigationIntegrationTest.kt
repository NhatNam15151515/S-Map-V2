@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.safety.SpeedAlertKind
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoadEnvironment
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyNavigationIntegrationTest {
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
    fun `overspeed cooldown keeps the road speed limit`() = runTest {
        val controller = NavigationSessionController(stubEngine)
        controller.startNavigation(route = speedAlertRoute(osmLimit = 50))

        assertLimitDuringOverspeedCooldown(controller, expectedLimit = 50)
    }

    @Test
    fun `overspeed cooldown keeps a matching manual speed limit`() = runTest {
        val controller = NavigationSessionController(stubEngine)
        controller.startNavigation(
            route = speedAlertRoute(osmLimit = 60),
            speedLimitContributions = listOf(manualSpeedSign())
        )

        val conflict = SpeedLimitConflict(60, 40)
        val first = controller.onGpsTick(speedAlertTick(lat = 10.7704, timestampMs = 500).copy(speedMps = 10.0))
        assertEquals(60, first.activeSpeedLimitKmh)
        assertEquals(conflict, first.speedLimitConflict)
        controller.chooseSpeedLimit(conflict, SpeedLimitChoice.PERSONAL)
        assertLimitDuringOverspeedCooldown(controller, expectedLimit = 40)
    }

    @Test
    fun `personal speed limit applies along its segment and clears on a subsequent road`() = runTest {
        val controller = NavigationSessionController(stubEngine)
        val route = speedAlertRoute(osmLimit = null)
        val segmentSign = manualSpeedSign().copy(endPoint = GeoPoint(10.7712, 106.7000))
        controller.startNavigation(
            route = route.copy(
                polyline = listOf(route.polyline.first(), GeoPoint(10.7715, 106.7000), route.polyline.last()),
                steps = listOf(
                    RouteStep("Le Loi", 167.0, 10.0, 0, 1),
                    RouteStep("Au Co", 166.0, 10.0, 1, 2)
                )
            ),
            speedLimitContributions = listOf(segmentSign)
        )

        val warning = controller.onGpsTick(speedAlertTick(lat = 10.7705, timestampMs = 1_000))
        assertEquals(40, warning.activeSpeedLimitKmh)
        assertTrue(warning.speedAlert.shouldSpeak)

        val midSegment = controller.onGpsTick(speedAlertTick(lat = 10.7710, timestampMs = 4_000))
        assertEquals(NavigationStatus.NAVIGATING, midSegment.status)
        assertEquals(warning.currentStepIndex, midSegment.currentStepIndex)
        assertEquals(warning.currentSpeedKmh, midSegment.currentSpeedKmh, 0.0)
        assertEquals(40, midSegment.activeSpeedLimitKmh)

        val nextRoad = controller.onGpsTick(speedAlertTick(lat = 10.7716, timestampMs = 7_000))
        assertEquals(1, nextRoad.currentStepIndex)
        assertNull(nextRoad.activeSpeedLimitKmh)
        assertNull(nextRoad.speedLimitConflict)
    }

    private suspend fun assertLimitDuringOverspeedCooldown(
        controller: NavigationSessionController,
        expectedLimit: Int
    ) {
        val warning = controller.onGpsTick(speedAlertTick(lat = 10.7705, timestampMs = 1_000))
        assertEquals(SpeedAlertKind.OVERSPEED, warning.speedAlert.kind)
        assertTrue(warning.speedAlert.shouldSpeak)
        assertEquals(expectedLimit, warning.activeSpeedLimitKmh)

        val duringCooldown = controller.onGpsTick(speedAlertTick(lat = 10.7706, timestampMs = 2_000))
        assertEquals(SpeedAlertKind.OVERSPEED, duringCooldown.speedAlert.kind)
        assertFalse(duringCooldown.speedAlert.shouldSpeak)
        assertEquals(expectedLimit, duringCooldown.activeSpeedLimitKmh)
    }

    private fun speedAlertRoute(osmLimit: Int?) = CalculatedRoute(
        polyline = listOf(GeoPoint(10.7700, 106.7000), GeoPoint(10.7730, 106.7000)),
        steps = listOf(RouteStep("Le Loi", 333.0, 20.0, 0, 1, maxSpeedKmh = osmLimit)),
        distanceMeters = 333.0,
        durationSeconds = 20.0
    )

    private fun manualSpeedSign() = SpeedLimitContribution(
        id = "room:manual",
        point = GeoPoint(10.7705, 106.7000),
        speedLimitKmh = 40,
        headingDeg = 0.0,
        source = SpeedSource.USER_MANUAL,
        isLocal = true
    )

    private fun speedAlertTick(lat: Double, timestampMs: Long) = GpsTick(
        point = GeoPoint(lat, 106.7000),
        speedMps = 20.0,
        bearingDeg = 0.0,
        accuracyMeters = 5.0,
        timestampMs = timestampMs
    )

    @Test
    fun `RouteHazardExtractor extracts curve roundabout u-turn tunnel and ferry hazards`() {
        val route = CalculatedRoute(
            polyline = listOf(
                GeoPoint(10.7700, 106.7000),
                GeoPoint(10.7707, 106.7000),
                GeoPoint(10.7714, 106.7000),
                GeoPoint(10.7721, 106.7000),
                GeoPoint(10.7728, 106.7000)
            ),
            steps = listOf(
                RouteStep("A", 78.0, 10.0, 0, 1, maneuver = TurnManeuver.STRAIGHT),
                RouteStep("B", 78.0, 10.0, 1, 2, maneuver = TurnManeuver.SHARP_LEFT),
                RouteStep("C", 78.0, 10.0, 2, 3, maneuver = TurnManeuver.ROUNDABOUT),
                RouteStep("D", 78.0, 10.0, 3, 4, maneuver = TurnManeuver.U_TURN_LEFT)
            ),
            distanceMeters = 312.0,
            durationSeconds = 40.0,
            roadEnvironmentBySegment = listOf(
                RoadEnvironment.ROAD,
                RoadEnvironment.TUNNEL,
                RoadEnvironment.FERRY,
                RoadEnvironment.ROAD
            )
        )

        val extracted = RouteHazardExtractor.extract(route)
        val types = extracted.map { it.type }.toSet()
        assertTrue(HazardType.SHARP_CURVE in types)
        assertTrue(HazardType.ROUNDABOUT in types)
        assertTrue(HazardType.U_TURN in types)
        assertTrue(HazardType.TUNNEL in types)
        assertTrue(HazardType.FERRY in types)
    }

    @Test
    fun `NavigationSessionController prefers road data when a direction-matched local sign conflicts`() = runTest {
        val route = CalculatedRoute(
            polyline = listOf(
                GeoPoint(10.7700, 106.7000),
                GeoPoint(10.7710, 106.7000),
                GeoPoint(10.7720, 106.7000)
            ),
            steps = listOf(
                RouteStep("Le Loi", 222.0, 20.0, 0, 2, maxSpeedKmh = 60, maneuver = TurnManeuver.STRAIGHT)
            ),
            distanceMeters = 222.0,
            durationSeconds = 20.0
        )

        val sameDirManual = SpeedLimitContribution(
            id = "room:same",
            point = GeoPoint(10.7705, 106.7000),
            speedLimitKmh = 40,
            headingDeg = 0.0,
            source = SpeedSource.USER_MANUAL,
            isLocal = true
        )
        val oppositeDirManual = SpeedLimitContribution(
            id = "room:opp",
            point = GeoPoint(10.7715, 106.7000),
            speedLimitKmh = 30,
            headingDeg = 180.0,
            source = SpeedSource.USER_MANUAL,
            isLocal = true
        )

        val controller = NavigationSessionController(stubEngine)
        controller.startNavigation(
            route = route,
            speedLimitContributions = listOf(sameDirManual, oppositeDirManual)
        )

        val oppDirState = controller.onGpsTick(
            GpsTick(GeoPoint(10.7715, 106.7000), speedMps = 10.0, bearingDeg = 0.0, accuracyMeters = 5.0, 1_000L)
        )
        assertEquals(60, oppDirState.activeSpeedLimitKmh)

        controller.startNavigation(route, speedLimitContributions = listOf(sameDirManual, oppositeDirManual))
        val sameDirState = controller.onGpsTick(
            GpsTick(GeoPoint(10.7705, 106.7000), speedMps = 13.0, bearingDeg = 0.0, accuracyMeters = 5.0, 2_000L)
        )
        assertEquals(60, sameDirState.activeSpeedLimitKmh)
        assertEquals(SpeedLimitConflict(60, 40), sameDirState.speedLimitConflict)
    }
}
