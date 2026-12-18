@file:Suppress("MagicNumber")

package com.smap.core.location

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.navigation.GpsTick
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.navigation.NavigationStatus
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveNavigationRunnerTest {
    private val sampleRoute = CalculatedRoute(
        polyline = listOf(
            GeoPoint(10.7700, 106.7000),
            GeoPoint(10.7710, 106.7000),
            GeoPoint(10.7720, 106.7000)
        ),
        steps = listOf(
            RouteStep(
                streetName = "Le Loi",
                distanceMeters = 222.0,
                durationSeconds = 30.0,
                startIndex = 0,
                endIndex = 2,
                maxSpeedKmh = 40
            )
        ),
        distanceMeters = 222.0,
        durationSeconds = 30.0
    )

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
    fun `runner feeds DevGpsSimulatorController ticks into session`() = runTest(UnconfinedTestDispatcher()) {
        val realFlow = MutableSharedFlow<GpsTick>()
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = realFlow
        }
        val simulator = DevGpsSimulatorController()
        val controller = NavigationSessionController(stubEngine)
        val runner = LiveNavigationRunner(
            sessionController = controller,
            locationSource = realSource,
            devGpsSimulator = simulator
        )

        runner.start(route = sampleRoute, scope = backgroundScope, useDevSimulator = true)
        assertTrue(runner.isRunning())
        assertEquals(NavigationStatus.NAVIGATING, runner.state.value.status)

        simulator.speedKmh = 36.0
        simulator.stepRouteOneSecond()
        simulator.stepRouteOneSecond()

        val state = runner.state.value
        assertEquals(NavigationStatus.NAVIGATING, state.status)
        assertTrue(state.remainingDistanceMeters < sampleRoute.distanceMeters)
        assertEquals("Le Loi", state.currentStreetName)

        runner.stop()
        assertFalse(runner.isRunning())
        assertEquals(NavigationStatus.IDLE, runner.state.value.status)
    }

    @Test
    fun `runner feeds real LocationSource ticks when simulator is off`() = runTest(UnconfinedTestDispatcher()) {
        val realFlow = MutableSharedFlow<GpsTick>(extraBufferCapacity = 4)
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = realFlow
        }
        val simulator = DevGpsSimulatorController()
        val controller = NavigationSessionController(stubEngine)
        val runner = LiveNavigationRunner(controller, realSource, simulator)

        runner.start(route = sampleRoute, scope = backgroundScope, useDevSimulator = false)
        realFlow.tryEmit(
            GpsTick(
                point = GeoPoint(10.7710, 106.7000),
                speedMps = 8.0,
                bearingDeg = 0.0,
                accuracyMeters = 5.0,
                timestampMs = 1_000L
            )
        )

        val state = runner.state.value
        assertEquals(NavigationStatus.NAVIGATING, state.status)
        assertTrue(state.remainingDistanceMeters < 150.0)
        runner.stop()
    }
}
