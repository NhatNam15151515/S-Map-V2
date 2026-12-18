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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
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
    fun `simulator session skips foreground service`() = runTest(UnconfinedTestDispatcher()) {
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = MutableSharedFlow()
        }
        val simFlow = MutableSharedFlow<GpsTick>(extraBufferCapacity = 4)
        var attachedPolyline: List<GeoPoint> = emptyList()
        val fakeSimulator = object : SimulatedLocationSource {
            override val ticks: Flow<GpsTick> = simFlow
            override fun attachRoute(polyline: List<GeoPoint>) {
                attachedPolyline = polyline
            }
        }
        val runner = LiveNavigationRunner(
            sessionController = NavigationSessionController(stubEngine),
            locationSource = realSource,
            simulatedLocationSource = fakeSimulator,
            serviceLauncher = object : NavigationServiceLauncher {
                override fun startForegroundNavigation(config: NavigationNotificationConfig?) {
                    error("Dev simulator must not start NavigationForegroundService")
                }

                override fun stopForegroundNavigation() = Unit
            }
        )

        assertTrue(runner.isSimulatorAvailable)
        runner.start(route = sampleRoute, scope = backgroundScope, useDevSimulator = true)
        assertEquals(sampleRoute.polyline, attachedPolyline)

        simFlow.tryEmit(
            GpsTick(
                point = GeoPoint(10.7710, 106.7000),
                speedMps = 10.0,
                bearingDeg = 0.0,
                accuracyMeters = 5.0,
                timestampMs = 1_000L
            )
        )
        assertEquals(NavigationStatus.NAVIGATING, runner.state.value.status)
        assertTrue(runner.state.value.remainingDistanceMeters < sampleRoute.distanceMeters)
        runner.stop()
        assertFalse(runner.isRunning())
    }

    @Test
    fun `real GPS session starts and stops foreground service`() = runTest(UnconfinedTestDispatcher()) {
        val realFlow = MutableSharedFlow<GpsTick>(extraBufferCapacity = 4)
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = realFlow
        }
        var startCalls = 0
        var stopCalls = 0
        val launcher = object : NavigationServiceLauncher {
            override fun startForegroundNavigation(config: NavigationNotificationConfig?) {
                startCalls++
            }

            override fun stopForegroundNavigation() {
                stopCalls++
            }
        }
        val runner = LiveNavigationRunner(
            sessionController = NavigationSessionController(stubEngine),
            locationSource = realSource,
            simulatedLocationSource = null,
            serviceLauncher = launcher
        )

        assertFalse(runner.isSimulatorAvailable)
        runner.start(route = sampleRoute, scope = backgroundScope, useDevSimulator = true)
        assertEquals(1, startCalls)
        assertEquals(0, stopCalls)
        realFlow.tryEmit(
            GpsTick(
                point = GeoPoint(10.7710, 106.7000),
                speedMps = 8.0,
                bearingDeg = 0.0,
                accuracyMeters = 5.0,
                timestampMs = 1_000L
            )
        )

        assertEquals(NavigationStatus.NAVIGATING, runner.state.value.status)
        assertTrue(runner.state.value.remainingDistanceMeters < 150.0)
        runner.stop()
        assertEquals(1, stopCalls)
    }
}
