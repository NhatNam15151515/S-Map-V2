package com.smap.core.location

import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.navigation.ActiveTripSnapshot
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.core.routing.CalculatedRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Shared singleton runner wiring live GPS ticks from [LocationSource] (or an optional dev-only
 * [SimulatedLocationSource] when available in `dev` flavor) into [NavigationSessionController],
 * starting/stopping [NavigationForegroundService] for real GPS sessions, and persisting periodic
 * [ActiveTripSnapshot] checkpoints to [UserPreferencesDataStore].
 */
class LiveNavigationRunner(
    val sessionController: NavigationSessionController,
    private val locationSource: LocationSource,
    private val simulatedLocationSource: SimulatedLocationSource? = null,
    private val preferencesDataStore: UserPreferencesDataStore? = null,
    private val serviceLauncher: NavigationServiceLauncher? = null
) {
    val state: StateFlow<NavigationState> = sessionController.state

    val isSimulatorAvailable: Boolean
        get() = simulatedLocationSource != null

    private var collectionJob: Job? = null
    private var lastPersistedSnapshotMs: Long = NO_SNAPSHOT_MS
    private var foregroundServiceActive: Boolean = false

    fun isRunning(): Boolean = collectionJob?.isActive == true

    @Suppress("LongParameterList")
    fun start(
        route: CalculatedRoute,
        scope: CoroutineScope,
        hazards: List<TrafficHazard> = emptyList(),
        useDevSimulator: Boolean = false,
        speedAlertsEnabled: Boolean = true,
        notificationConfig: NavigationNotificationConfig? = null
    ) {
        collectionJob?.cancel()
        lastPersistedSnapshotMs = NO_SNAPSHOT_MS
        sessionController.startNavigation(route, hazards)
        val simulator = if (useDevSimulator) simulatedLocationSource else null
        if (simulator != null) {
            stopForegroundServiceIfActive()
            simulator.attachRoute(route.polyline)
        } else {
            serviceLauncher?.startForegroundNavigation(notificationConfig)
            foregroundServiceActive = serviceLauncher != null
        }
        val activeSource: LocationSource = simulator ?: locationSource
        collectionJob = scope.launch {
            activeSource.ticks.collect { tick ->
                val next = sessionController.onGpsTick(tick, speedAlertsEnabled = speedAlertsEnabled)
                persistSnapshotIfUpdated(next.latestSnapshot)
                if (next.status == NavigationStatus.ARRIVED) {
                    preferencesDataStore?.setActiveTripSnapshot(null)
                    stopForegroundServiceIfActive()
                    collectionJob?.cancel()
                }
            }
        }
    }

    fun stop(scope: CoroutineScope? = null) {
        collectionJob?.cancel()
        collectionJob = null
        lastPersistedSnapshotMs = NO_SNAPSHOT_MS
        stopForegroundServiceIfActive()
        sessionController.stopNavigation()
        if (scope != null && preferencesDataStore != null) {
            scope.launch {
                preferencesDataStore.setActiveTripSnapshot(null)
            }
        }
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
