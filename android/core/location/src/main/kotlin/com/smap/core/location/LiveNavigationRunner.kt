package com.smap.core.location

import com.smap.core.database.codec.TripPayloadCodec
import com.smap.core.database.dao.TripDao
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.safety.SpeedAlertKind
import com.smap.core.navigation.ActiveTripSnapshot
import com.smap.core.navigation.CompletedTripRecord
import com.smap.core.navigation.NavigationSafetyDataProvider
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.VehicleProfile
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Shared singleton runner wiring live GPS ticks from [LocationSource] (or an optional dev-only
 * [SimulatedLocationSource] when available in `dev` flavor) into [NavigationSessionController],
 * auto-loading overlay/Room hazards and speed limits, dispatching localized TTS voice alerts,
 * starting/stopping [NavigationForegroundService] for real GPS sessions, persisting periodic
 * [ActiveTripSnapshot] checkpoints, and saving completed [TripEntity] records to Room.
 */
@Suppress("LongParameterList", "TooManyFunctions")
class LiveNavigationRunner(
    val sessionController: NavigationSessionController,
    private val locationSource: LocationSource,
    private val simulatedLocationSource: SimulatedLocationSource? = null,
    private val preferencesDataStore: UserPreferencesDataStore? = null,
    private val serviceLauncher: NavigationServiceLauncher? = null,
    private val voiceAlertSpeaker: VoiceAlertSpeaker? = null,
    private val voiceFormatter: NavigationVoiceAlertFormatter? = null,
    private val safetyDataProvider: NavigationSafetyDataProvider? = null,
    private val tripDao: TripDao? = null
) {
    val state: StateFlow<NavigationState> = sessionController.state

    val locationTicks get() = locationSource.ticks

    fun observeLocalSpeedLimits() = safetyDataProvider?.observeLocalSpeedLimitContributions() ?: flowOf(emptyList())

    private val _lastCompletedTripId = MutableStateFlow<String?>(null)
    val lastCompletedTripId: StateFlow<String?> = _lastCompletedTripId.asStateFlow()

    val isSimulatorAvailable: Boolean
        get() = simulatedLocationSource != null

    private var collectionJob: Job? = null
    private var safetySyncJob: Job? = null
    private var lastPersistedSnapshotMs: Long = NO_SNAPSHOT_MS
    private var foregroundServiceActive: Boolean = false
    private val spokenHazardIds = HashSet<String>()

    fun isRunning(): Boolean = collectionJob?.isActive == true

    fun clearLastCompletedTripId() {
        _lastCompletedTripId.value = null
    }

    @Suppress("LongParameterList")
    fun start(
        route: CalculatedRoute,
        scope: CoroutineScope,
        hazards: List<TrafficHazard> = emptyList(),
        useDevSimulator: Boolean = false,
        speedAlertsEnabled: Boolean = true,
        notificationConfig: NavigationNotificationConfig? = null,
        originName: String = "",
        destinationName: String = "",
        waypoints: List<GeoPoint> = emptyList(),
        profile: VehicleProfile = VehicleProfile.MOTORCYCLE,
        handleOverspeedInHud: Boolean = false
    ) {
        cancelJobs()
        lastPersistedSnapshotMs = NO_SNAPSHOT_MS
        spokenHazardIds.clear()
        _lastCompletedTripId.value = null
        sessionController.startNavigation(
            route = route,
            hazards = hazards,
            originName = originName,
            destinationName = destinationName,
            waypoints = waypoints,
            profile = profile
        )
        startSafetyDataSync(route, hazards, scope)

        val simulator = if (useDevSimulator) simulatedLocationSource else null
        if (simulator != null) {
            stopForegroundServiceIfActive()
            simulator.attachRoute(route.polyline)
        } else {
            val launcher = serviceLauncher
            foregroundServiceActive = launcher != null &&
                runCatching { launcher.startForegroundNavigation(notificationConfig) }.isSuccess
        }
        val activeSource: LocationSource = simulator ?: locationSource
        collectionJob = scope.launch {
            var voiceEnabled = speedAlertsEnabled
            if (handleOverspeedInHud && preferencesDataStore != null) {
                launch {
                    preferencesDataStore.preferencesFlow.collect { voiceEnabled = it.speedAlerts.voiceEnabled }
                }
            }
            activeSource.ticks
                .catch { error ->
                    if (error is CancellationException) throw error
                }
                .collect { tick ->
                    try {
                        val next = sessionController.onGpsTick(tick, speedAlertsEnabled = voiceEnabled)
                        persistSnapshotIfUpdated(next.latestSnapshot)
                        if (voiceEnabled) {
                            dispatchVoiceAlerts(next, handleOverspeedInHud)
                        }
                        if (next.status == NavigationStatus.ARRIVED) {
                            persistCompletedTripRecord(sessionController.buildCompletedTripRecord(tick.timestampMs))
                            preferencesDataStore?.setActiveTripSnapshot(null)
                            stopForegroundServiceIfActive()
                            cancelJobs()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep live GPS collection alive if a single tick encounters a transient failure.
                    }
                }
        }
    }

    fun stop(scope: CoroutineScope? = null, saveTrip: Boolean = true) {
        val completedRecord = if (saveTrip) sessionController.buildCompletedTripRecord() else null
        cancelJobs()
        lastPersistedSnapshotMs = NO_SNAPSHOT_MS
        spokenHazardIds.clear()
        voiceAlertSpeaker?.stop()
        stopForegroundServiceIfActive()
        sessionController.stopNavigation()

        val persistScope = scope ?: CoroutineScope(Dispatchers.IO)
        if (completedRecord != null && tripDao != null) {
            persistScope.launch {
                persistCompletedTripRecord(completedRecord)
            }
        }
        if (scope != null && preferencesDataStore != null) {
            scope.launch {
                preferencesDataStore.setActiveTripSnapshot(null)
            }
        }
    }

    private suspend fun persistCompletedTripRecord(record: CompletedTripRecord?) {
        val dao = tripDao ?: return
        if (record == null) return
        val clientId = UUID.randomUUID().toString()
        val entity = TripEntity(
            clientId = clientId,
            startTimeMs = record.startTimeMs,
            endTimeMs = record.endTimeMs,
            distanceMeters = record.metrics.distanceMeters,
            durationSeconds = record.metrics.elapsedSeconds,
            averageSpeedKmh = record.metrics.averageSpeedKmh,
            maxSpeedKmh = record.metrics.maxSpeedKmh,
            originName = record.originName,
            destinationName = record.destinationName,
            legsJson = TripPayloadCodec.encodeLegs(record.legs),
            isSynced = false,
            polylineJson = TripPayloadCodec.encodePolyline(record.recordedPolyline)
        )
        dao.upsert(entity)
        _lastCompletedTripId.value = clientId
    }

    private fun startSafetyDataSync(
        route: CalculatedRoute,
        callerHazards: List<TrafficHazard>,
        scope: CoroutineScope
    ) {
        val provider = safetyDataProvider ?: return
        safetySyncJob = scope.launch {
            val loaded = runCatching { provider.loadForRoute(route.polyline) }.getOrNull()
            val overlaySpeeds: List<SpeedLimitContribution> = loaded?.speedLimitContributions.orEmpty()
            val overlayLanes = loaded?.laneHints.orEmpty()
            if (loaded != null) {
                sessionController.updateHazards(callerHazards + loaded.hazards)
                sessionController.updateSpeedLimitContributions(overlaySpeeds)
                sessionController.updateLaneHints(overlayLanes)
            }
            launch {
                provider.observeLocalSpeedLimitContributions().collect { localSpeeds ->
                    sessionController.updateSpeedLimitContributions(localSpeeds + overlaySpeeds)
                }
            }
            launch {
                provider.observeLocalLaneContributions().collect { localLanes ->
                    sessionController.updateLaneHints(localLanes + overlayLanes)
                }
            }
        }
    }

    private fun dispatchVoiceAlerts(state: NavigationState, handleOverspeedInHud: Boolean) {
        val speaker = voiceAlertSpeaker ?: return
        val formatter = voiceFormatter ?: return
        val speedDecision = state.speedAlert
        if (speedDecision.shouldSpeak && !(handleOverspeedInHud && speedDecision.kind == SpeedAlertKind.OVERSPEED)) {
            val prompt = formatter.formatSpeedAlert(speedDecision)
            if (!prompt.isNullOrBlank()) {
                val priority = if (speedDecision.kind == SpeedAlertKind.OVERSPEED) {
                    VoiceAlertPriority.URGENT
                } else {
                    VoiceAlertPriority.NORMAL
                }
                speaker.speak(prompt, priority)
            }
        }
        for (matched in state.matchedHazards) {
            if (spokenHazardIds.add(matched.hazard.id)) {
                val prompt = formatter.formatHazardAlert(matched)
                if (!prompt.isNullOrBlank()) {
                    speaker.speak(prompt, VoiceAlertPriority.NORMAL)
                }
            }
        }
    }

    private fun cancelJobs() {
        collectionJob?.cancel()
        collectionJob = null
        safetySyncJob?.cancel()
        safetySyncJob = null
    }

    private fun stopForegroundServiceIfActive() {
        if (foregroundServiceActive) {
            serviceLauncher?.stopForegroundNavigation()
            foregroundServiceActive = false
        }
    }

    private suspend fun persistSnapshotIfUpdated(snapshot: ActiveTripSnapshot?) {
        if (snapshot == null || snapshot.savedAtMs == lastPersistedSnapshotMs) return
        lastPersistedSnapshotMs = snapshot.savedAtMs
        preferencesDataStore?.setActiveTripSnapshot(encodeSnapshotJson(snapshot))
    }

    private fun encodeSnapshotJson(snapshot: ActiveTripSnapshot): String = buildString {
        append('{')
        append("\"savedAtMs\":${snapshot.savedAtMs},")
        append("\"lat\":${snapshot.lastPosition.lat},")
        append("\"lon\":${snapshot.lastPosition.lon},")
        append("\"distanceMeters\":${snapshot.metrics.distanceMeters},")
        append("\"elapsedSeconds\":${snapshot.metrics.elapsedSeconds},")
        append("\"averageSpeedKmh\":${snapshot.metrics.averageSpeedKmh},")
        append("\"maxSpeedKmh\":${snapshot.metrics.maxSpeedKmh},")
        append("\"remainingDistanceMeters\":${snapshot.remainingDistanceMeters}")
        append('}')
    }

    private companion object {
        const val NO_SNAPSHOT_MS: Long = -1L
    }
}
