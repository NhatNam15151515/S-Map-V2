package com.smap.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.ClickedPlaceCache
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.domain.poi.MapPlaceOverlay
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.mergeMapPlaces
import com.smap.feature.map.MapViewport
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
internal class MapExploreOverlayViewModel @Inject constructor(
    recentPlaces: ClickedPlaceCache,
    contributions: PoiContributionRepository
) : ViewModel() {
    private val exploreEnabled = MutableStateFlow(false)

    // Vector tiles (smap-poi-markers-major + smap-poi-markers) render all base POIs natively in C++.
    // Keep the GeoJSON explore overlay strictly for user-created local contributions so zooming
    // and panning never trigger SQLite viewport queries or GeoJSON re-tiling.
    private val localContributionPois = combine(
        exploreEnabled,
        contributions.observeContributions()
    ) { enabled, local ->
        if (!enabled || local.isEmpty()) {
            emptyList()
        } else {
            PoiContributionOverlayHelper.applyOverlay(emptyList(), local)
                .filter { it.name.isNotBlank() && !it.isAddressPin }
        }
    }

    val uiState = combine(
        contributions.observeSavedPlaces(),
        recentPlaces.observeRecentPlaces(),
        localContributionPois,
        ::mergeMapPlaces
    ).flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = MapPlaceOverlay()
    )

    fun setExploreTiles(installed: InstalledTiles?) {
        exploreEnabled.value = installed != null
    }

    fun onViewportChanged(@Suppress("UNUSED_PARAMETER") position: MapViewport?) = Unit
}

private const val STOP_TIMEOUT_MS = 5_000L
