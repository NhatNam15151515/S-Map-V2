@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationSessionControllerTest {
    private val sampleRoute = CalculatedRoute(
        polyline = listOf(
            GeoPoint(10.7700, 106.6500),
            GeoPoint(10.7710, 106.6500),
            GeoPoint(10.7720, 106.6500),
            GeoPoint(10.7730, 106.6500),
            GeoPoint(10.7740, 106.6500)
        ),
        steps = listOf(
            RouteStep("Hồng Lạc", 111.0, 20.0, 0, 1, maxSpeedKmh = 50),
            RouteStep("Âu Cơ", 333.0, 60.0, 1, 4, maxSpeedKmh = 60)
        ),
        distanceMeters = 444.0,
        durationSeconds = 80.0
    )

    private fun tick(
        lat: Double,
        lon: Double,
        speedMps: Double,
        ts: Long,
        acc: Double = 5.0
    ): GpsTick = GpsTick(GeoPoint(lat, lon), speedMps, bearingDeg = 0.0, accuracyMeters = acc, timestampMs = ts)

    @Test
    fun onRouteDoesNotSwitchStepEarlyAndArrivesCleanly() = runTest {
        val controller = NavigationSessionController(FakeRoutingEngine())
        controller.startNavigation(sampleRoute)

        val beforeTurn = controller.onGpsTick(tick(10.77092, 106.6500, 8.0, 1_000L))
        assertEquals(0, beforeTurn.currentStepIndex)
        assertEquals("Hồng Lạc", beforeTurn.currentStreetName)
        assertNotNull(beforeTurn.latestSnapshot)

        val afterTurn = controller.onGpsTick(tick(10.7712, 106.6500, 8.0, 5_000L))
        assertEquals(1, afterTurn.currentStepIndex)
        assertEquals("Âu Cơ", afterTurn.currentStreetName)
        assertEquals(60, afterTurn.originalSpeedLimitKmh)
        assertEquals(listOf(afterTurn.snappedPosition) + sampleRoute.polyline.drop(2), afterTurn.remainingPolyline)
        assertEquals(sampleRoute.polyline, afterTurn.activeRoute?.polyline)

        val arrived = controller.onGpsTick(tick(10.77395, 106.6500, 5.0, 15_000L))
        assertEquals(NavigationStatus.ARRIVED, arrived.status)
        assertEquals(15_000L, arrived.latestSnapshot?.savedAtMs)
    }

    @Test
    fun retracingSameRoadDoesNotRestoreAlreadyTravelledLine() = runTest {
        val west = GeoPoint(10.77, 106.650)
        val east = GeoPoint(10.77, 106.651)
        val northEast = GeoPoint(10.771, 106.651)
        val northWest = GeoPoint(10.771, 106.650)
        val route = sampleRoute.copy(
            polyline = listOf(west, east, northEast, northWest, west, east),
            steps = emptyList()
        )
        val controller = NavigationSessionController(FakeRoutingEngine())
        controller.startNavigation(route)

        controller.onGpsTick(tick(10.7702, 106.650, 8.0, 1_000L))
        val secondPass = controller.onGpsTick(tick(10.7700, 106.6501, 8.0, 2_000L))

        assertEquals(4, secondPass.routeSegmentIndex)
        assertEquals(east, secondPass.remainingPolyline?.last())
        assertEquals(2, secondPass.remainingPolyline?.size)
    }

    @Test
    fun redLightStationaryNoiseDoesNotTriggerOffRoute() = runTest {
        val fakeEngine = FakeRoutingEngine()
        val controller = NavigationSessionController(fakeEngine)
        controller.startNavigation(sampleRoute)

        controller.onGpsTick(tick(10.7705, 106.6505, 0.5, 1_000L, acc = 8.0))
        val state = controller.onGpsTick(tick(10.7705, 106.6505, 0.4, 2_000L, acc = 8.0))
        assertEquals(0, state.rerouteCount)
        assertEquals(0, fakeEngine.routeCallCount)
    }

    @Test
    fun waypointProposalKeepsAllStopsUntilSelectedSubsetIsConfirmed() = runTest {
        val engine = FakeRoutingEngine()
        val controller = NavigationSessionController(engine)
        val start = sampleRoute.polyline.first()
        val destination = sampleRoute.polyline.last()
        val firstStop = sampleRoute.polyline[1]
        val secondStop = sampleRoute.polyline[2]
        val rejoin = sampleRoute.polyline[3]
        controller.startNavigation(sampleRoute, waypoints = listOf(start, firstStop, secondStop, rejoin, destination))

        controller.onGpsTick(tick(10.7730, 106.65055, 7.0, 1_000L))
        val offered = controller.onGpsTick(tick(10.7731, 106.65055, 7.0, 2_000L))

        assertEquals(listOf(1, 2), offered.waypointSkipProposal?.waypointIndices)
        assertEquals(listOf(firstStop, secondStop, rejoin, destination), offered.activeRoute?.polyline?.drop(1))
        assertTrue(offered.skippedWaypointIndices.isEmpty())

        controller.requestWaypointSkip(setOf(2, 4))
        val accepted = controller.onGpsTick(tick(10.7732, 106.65055, 7.0, 3_000L))

        assertEquals(setOf(2), accepted.skippedWaypointIndices)
        assertEquals(listOf(firstStop, rejoin, destination), accepted.activeRoute?.polyline?.drop(1))
    }

    @Test
    fun twoConsecutiveOffRouteTicksTriggerUnifiedIncrementalReroute() = runTest {
        val fakeEngine = FakeRoutingEngine()
        val controller = NavigationSessionController(fakeEngine)
        controller.startNavigation(sampleRoute)

        controller.onGpsTick(tick(10.7702, 106.65055, 7.0, 1_000L, acc = 6.0))
        val rerouted = controller.onGpsTick(tick(10.7703, 106.65055, 7.0, 2_000L, acc = 6.0))
        assertEquals(1, rerouted.rerouteCount)
        assertEquals(1, fakeEngine.routeCallCount)
        assertTrue(fakeEngine.lastTargetPoint != sampleRoute.polyline.last())
        assertEquals(sampleRoute.polyline.last(), rerouted.activeRoute?.polyline?.last())
    }

    @Test
    fun rerouteExceptionRecoversToNavigatingAndDegradedTickAdvancesWithoutReroute() = runTest {
        val flakyEngine = FakeRoutingEngine(failWithException = true)
        val controller = NavigationSessionController(flakyEngine)
        controller.startNavigation(sampleRoute)

        // Degraded fix (65m) off-line updates progress but never triggers off-route reroute
        val degraded = controller.onGpsTick(tick(10.7708, 106.65055, 7.0, 1_000L, acc = 65.0))
        assertEquals(NavigationStatus.NAVIGATING, degraded.status)
        assertEquals(0, flakyEngine.routeCallCount)
        assertTrue(degraded.remainingDistanceMeters < sampleRoute.distanceMeters)

        // Two accurate off-route ticks trigger reroute whose engine throws -> stays NAVIGATING
        controller.onGpsTick(tick(10.7709, 106.65055, 7.0, 2_000L, acc = 6.0))
        val afterCrash = controller.onGpsTick(tick(10.7710, 106.65055, 7.0, 3_000L, acc = 6.0))
        assertEquals(NavigationStatus.NAVIGATING, afterCrash.status)
        assertEquals(1, flakyEngine.routeCallCount)

        // Subsequent GPS ticks continue advancing normally
        val continued = controller.onGpsTick(tick(10.7720, 106.6500, 7.0, 4_000L, acc = 6.0))
        assertEquals(NavigationStatus.NAVIGATING, continued.status)
        assertTrue(continued.remainingDistanceMeters < afterCrash.remainingDistanceMeters)
    }
}

private class FakeRoutingEngine(
    private val failWithException: Boolean = false
) : OfflineRoutingEngine {
    var routeCallCount: Int = 0
    var lastTargetPoint: GeoPoint? = null

    override suspend fun initialize(graphDirectory: File): Boolean = true
    override fun isInitialized(): Boolean = true

    override suspend fun calculateRoute(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile,
        includeAlternatives: Boolean
    ): RoutingOutcome {
        routeCallCount++
        lastTargetPoint = waypoints.last()
        if (failWithException) error("Transient graph failure")
        return RoutingOutcome.Success(
            primary = CalculatedRoute(
                polyline = waypoints,
                steps = listOf(RouteStep("Đoạn nối", 150.0, 25.0, 0, waypoints.lastIndex)),
                distanceMeters = 150.0,
                durationSeconds = 25.0 * (waypoints.size - 1)
            )
        )
    }

    override suspend fun snapToRoad(point: GeoPoint): SnappedRoadPoint? = null
    override fun dispose() = Unit
}
