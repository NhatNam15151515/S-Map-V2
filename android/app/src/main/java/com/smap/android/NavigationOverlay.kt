@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.feature.map.MapViewModel
import com.smap.feature.navigation.NavigationHud
import com.smap.feature.navigation.NavigationHudActions
import com.smap.feature.navigation.NavigationSpeedometerViewModel
import com.smap.feature.routing.RouteDrawingViewModel
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList")
internal fun NavigationOverlay(
    routes: RouteDrawingViewModel,
    mapModel: MapViewModel,
    state: NavigationState,
    freeDrive: NavigationState? = null,
    speedAlerts: SpeedAlertPreferences,
    onStopNavigation: () -> Unit = routes::exit,
    hazeState: HazeState? = null
) {
    val speedometerViewModel: NavigationSpeedometerViewModel = hiltViewModel()
    val speedometerState by speedometerViewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val foreground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    Box(Modifier.fillMaxSize()) {
        NavigationHud(
            state = state,
            freeDrive = freeDrive,
            hazeState = hazeState,
            actions = NavigationHudActions(
                onStop = onStopNavigation,
                onRecenter = mapModel::requestNavigationRecenter,
                speedometerState = speedometerState,
                onSpeedLimitSelected = { limit, point, heading ->
                    val guiding = state.activeRoute != null &&
                        (state.status == NavigationStatus.NAVIGATING || state.status == NavigationStatus.REROUTING)
                    val activeState = if (guiding) state else (freeDrive ?: state)
                    val endPoint = activeState.resolveSpeedSegmentEndPoint()
                    val resolvedHeading = heading
                        ?: endPoint?.let { MapGeometryUtils.bearingDegrees(point, it) }
                    speedometerViewModel.saveManualLimit(
                        limitKmh = limit,
                        point = point,
                        headingDeg = resolvedHeading,
                        originalLimit = activeState.originalSpeedLimitKmh,
                        endPoint = endPoint,
                        isBridge = activeState.activeBridgeGuidance != null
                    )
                },
                speakTurnInstruction = speedometerViewModel::speakTurnInstruction,
                speakOverspeed = speedometerViewModel::speakOverspeed,
                speedAlertsEnabled = foreground,
                speedAlerts = speedAlerts,
                onSpeedLimitConflictChoice = routes::chooseSpeedLimit
            )
        )
    }
}
