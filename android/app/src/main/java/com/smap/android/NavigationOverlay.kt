@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.smap.core.navigation.NavigationState
import com.smap.feature.map.MapViewModel
import com.smap.feature.navigation.NavigationHud
import com.smap.feature.navigation.NavigationHudActions
import com.smap.feature.navigation.NavigationSpeedometerViewModel
import com.smap.feature.routing.RouteDrawingViewModel

@Composable
internal fun NavigationOverlay(
    routes: RouteDrawingViewModel,
    mapModel: MapViewModel,
    state: NavigationState
) {
    val speedometerViewModel: NavigationSpeedometerViewModel = hiltViewModel()
    val speedometerState by speedometerViewModel.uiState.collectAsState()
    Box(Modifier.fillMaxSize()) {
        NavigationHud(
            state = state,
            actions = NavigationHudActions(
                onStop = routes::exit,
                onRecenter = mapModel::requestNavigationRecenter,
                speedometerState = speedometerState,
                onSpeedLimitSelected = speedometerViewModel::saveManualLimit,
                speakTurnInstruction = speedometerViewModel::speakTurnInstruction
            )
        )
    }
}
