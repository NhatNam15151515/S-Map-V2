@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.smap.core.navigation.NavigationState
import com.smap.feature.map.MapViewModel
import com.smap.feature.navigation.NavigationHud
import com.smap.feature.routing.RouteDrawingViewModel

@Composable
internal fun NavigationOverlay(
    routes: RouteDrawingViewModel,
    mapModel: MapViewModel,
    state: NavigationState
) {
    Box(Modifier.fillMaxSize()) {
        NavigationHud(
            state = state,
            onStop = routes::exit,
            onRecenter = mapModel::requestNavigationRecenter
        )
    }
}
