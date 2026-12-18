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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DevGpsSimulatorControllerTest {
    @Test
    fun devGpsSimulatorStepsRouteAndInjectsNoiseAndZeroSpeed() {
        val sim = DevGpsSimulatorController()
        sim.speedKmh = 36.0
        sim.attachRoute(
            listOf(
                GeoPoint(10.7700, 106.6500),
                GeoPoint(10.7750, 106.6500)
            )
        )

        val step1 = sim.stepRouteOneSecond()
        assertTrue(step1.point.lat > 10.7700)
        assertEquals(10.0, step1.speedMps, 0.01)

        val jump = sim.injectLateralNoise(50.0)
        assertTrue(jump.point.lon > 106.6502)

        val zero = sim.injectZeroSpeedDrop()
        assertEquals(0.0, zero.speedMps, 0.001)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun devSimulatorIntegratesWithLiveNavigationRunner() = runTest(UnconfinedTestDispatcher()) {
        val route = CalculatedRoute(
            polyline = listOf(
                GeoPoint(10.7700, 106.7000),
                GeoPoint(10.7710, 106.7000),
                GeoPoint(10.7720, 106.7000)
            ),
            steps = listOf(
                RouteStep("Le Loi", 222.0, 30.0, 0, 2, maxSpeedKmh = 40)
            ),
            distanceMeters = 222.0,
            durationSeconds = 30.0
        )
        val stubEngine = object : OfflineRoutingEngine {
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
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = MutableSharedFlow()
        }
        val simulator = DevGpsSimulatorController()
        val runner = LiveNavigationRunner(
            sessionController = NavigationSessionController(stubEngine),
            locationSource = realSource,
            simulatedLocationSource = simulator
        )

        runner.start(route = route, scope = backgroundScope, useDevSimulator = true)
        simulator.speedKmh = 36.0
        simulator.stepRouteOneSecond()

        assertEquals(NavigationStatus.NAVIGATING, runner.state.value.status)
        assertTrue(runner.state.value.remainingDistanceMeters < route.distanceMeters)
        runner.stop()
    }
}
