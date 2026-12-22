@file:Suppress("MagicNumber")

package com.smap.core.location

import com.smap.core.database.codec.recordedLegs
import com.smap.core.database.codec.recordedPolyline
import com.smap.core.database.dao.TripDao
import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.safety.MatchedHazard
import com.smap.core.domain.safety.SpeedAlertDecision
import com.smap.core.navigation.GpsTick
import com.smap.core.navigation.NavigationSafetyDataProvider
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.navigation.NavigationStatus
import com.smap.core.navigation.RouteSafetyData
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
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

    @Test
    fun `runner speaks overspeed and deduplicates hazard TTS alerts`() = runTest(UnconfinedTestDispatcher()) {
        val realFlow = MutableSharedFlow<GpsTick>(extraBufferCapacity = 4)
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = realFlow
        }
        val spoken = mutableListOf<Pair<String, VoiceAlertPriority>>()
        val fakeSpeaker = object : VoiceAlertSpeaker {
            override fun speak(message: String, priority: VoiceAlertPriority) {
                spoken.add(message to priority)
            }

            override fun stop() = Unit
            override fun close() = Unit
        }
        val fakeFormatter = object : NavigationVoiceAlertFormatter {
            override fun formatSpeedAlert(decision: SpeedAlertDecision): String {
                val limit = decision.limitKmh
                return "speed:${decision.kind}:$limit"
            }

            override fun formatHazardAlert(matched: MatchedHazard): String = "hazard:${matched.hazard.type}"
        }
        val provider = object : NavigationSafetyDataProvider {
            override suspend fun loadForRoute(polyline: List<GeoPoint>): RouteSafetyData = RouteSafetyData(
                hazards = listOf(
                    TrafficHazard(
                        id = "cam-1",
                        type = HazardType.SPEED_CAMERA,
                        point = GeoPoint(10.7707, 106.7000),
                        directionDeg = 0.0
                    )
                )
            )
        }
        val runner = LiveNavigationRunner(
            sessionController = NavigationSessionController(stubEngine),
            locationSource = realSource,
            voiceAlertSpeaker = fakeSpeaker,
            voiceFormatter = fakeFormatter,
            safetyDataProvider = provider
        )

        runner.start(route = sampleRoute, scope = backgroundScope, speedAlertsEnabled = true)
        realFlow.tryEmit(GpsTick(GeoPoint(10.7700, 106.7000), 14.0, 0.0, 5.0, 1_000L))
        realFlow.tryEmit(GpsTick(GeoPoint(10.7701, 106.7000), 14.0, 0.0, 5.0, 2_000L))

        assertTrue(spoken.any { it.first == "speed:OVERSPEED:40" && it.second == VoiceAlertPriority.URGENT })
        assertEquals(1, spoken.count { it.first == "hazard:SPEED_CAMERA" })
        runner.stop()
    }

    @Test
    fun `runner saves completed trip with polyline and legs`() = runTest(UnconfinedTestDispatcher()) {
        val realFlow = MutableSharedFlow<GpsTick>(extraBufferCapacity = 4)
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = realFlow
        }
        val savedTrips = MutableStateFlow<List<TripEntity>>(emptyList())
        val fakeTripDao = object : TripDao {
            override suspend fun upsert(trip: TripEntity) {
                savedTrips.value = savedTrips.value.filterNot { it.clientId == trip.clientId } + trip
            }

            override fun observeAll(): Flow<List<TripEntity>> = savedTrips
            override suspend fun findById(clientId: String): TripEntity? {
                val all = savedTrips.value
                return all.firstOrNull { it.clientId == clientId }
            }

            override fun observeById(clientId: String): Flow<TripEntity?> {
                val flow = savedTrips
                return flow.map { list -> list.firstOrNull { it.clientId == clientId } }
            }
            override suspend fun getUnsynced(): List<TripEntity> = savedTrips.value.filter { !it.isSynced }
            override suspend fun markSynced(clientIds: List<String>) = Unit
        }
        val runner = LiveNavigationRunner(
            sessionController = NavigationSessionController(stubEngine),
            locationSource = realSource,
            tripDao = fakeTripDao
        )

        runner.start(
            route = sampleRoute,
            scope = backgroundScope,
            originName = "Start Le Loi",
            destinationName = "End Le Loi"
        )
        realFlow.tryEmit(GpsTick(GeoPoint(10.7700, 106.7000), 10.0, 0.0, 5.0, 1_000L))
        realFlow.tryEmit(GpsTick(GeoPoint(10.7710, 106.7000), 10.0, 0.0, 5.0, 12_000L))
        realFlow.tryEmit(GpsTick(GeoPoint(10.7720, 106.7000), 10.0, 0.0, 5.0, 23_000L))

        val completedId = runner.lastCompletedTripId.value
        assertNotNull(completedId)
        val entity = fakeTripDao.findById(completedId!!)
        assertNotNull(entity)
        assertEquals("Start Le Loi", entity!!.originName)
        assertEquals("End Le Loi", entity.destinationName)
        assertEquals(3, entity.recordedPolyline().size)
        assertEquals("Le Loi", entity.recordedLegs().first().streetName)

        runner.clearLastCompletedTripId()
        assertNull(runner.lastCompletedTripId.value)
    }

    @Test
    fun `runner keeps receiving GPS ticks when launcher or voice alert throws`() = runTest(UnconfinedTestDispatcher()) {
        val realFlow = MutableSharedFlow<GpsTick>(extraBufferCapacity = 4)
        val realSource = object : LocationSource {
            override val ticks: Flow<GpsTick> = realFlow
        }
        val throwingLauncher = object : NavigationServiceLauncher {
            override fun startForegroundNavigation(config: NavigationNotificationConfig?) {
                error("Foreground service blocked temporarily")
            }

            override fun stopForegroundNavigation() = Unit
        }
        var speakCalls = 0
        val flakySpeaker = object : VoiceAlertSpeaker {
            override fun speak(text: String, priority: VoiceAlertPriority) {
                speakCalls++
                if (speakCalls == 1) error("TTS engine busy")
            }

            override fun stop() = Unit
            override fun close() = Unit
        }
        val formatter = object : NavigationVoiceAlertFormatter {
            override fun formatSpeedAlert(decision: SpeedAlertDecision): String = "overspeed"
            override fun formatHazardAlert(matched: MatchedHazard): String = "hazard"
        }
        val runner = LiveNavigationRunner(
            sessionController = NavigationSessionController(stubEngine),
            locationSource = realSource,
            serviceLauncher = throwingLauncher,
            voiceAlertSpeaker = flakySpeaker,
            voiceFormatter = formatter
        )

        runner.start(route = sampleRoute, scope = backgroundScope, speedAlertsEnabled = true)
        realFlow.tryEmit(GpsTick(GeoPoint(10.7700, 106.7000), 14.0, 0.0, 5.0, 1_000L))
        realFlow.tryEmit(GpsTick(GeoPoint(10.7710, 106.7000), 10.0, 0.0, 5.0, 2_000L))

        assertTrue(runner.isRunning())
        assertEquals(NavigationStatus.NAVIGATING, runner.state.value.status)
        assertTrue(runner.state.value.remainingDistanceMeters < sampleRoute.distanceMeters)
        runner.stop()
    }
}
