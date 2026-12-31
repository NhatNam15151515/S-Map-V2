package com.smap.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.ClickedPlaceCache
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.poi.ExplorePoiZoomPolicy
import com.smap.core.domain.poi.ExplorePoiZoomTier
import com.smap.core.domain.poi.MapPlaceOverlay
import com.smap.core.domain.poi.mergeMapPlaces
import com.smap.feature.map.MapViewport
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

@HiltViewModel
internal class MapExploreOverlayViewModel @Inject constructor(
    offlineSearch: OfflineSearchService,
    recentPlaces: ClickedPlaceCache,
    contributions: PoiContributionRepository
) : ViewModel() {
    private val viewport = MutableStateFlow<ExploreViewport?>(null)
    private val tiles = MutableStateFlow<InstalledTiles?>(null)
    private val cameraMoving = MutableStateFlow(false)
    private val requests = combine(
        viewport,
        tiles,
        contributions.observeContributions()
    ) { requested, installed, local ->
        if (installed == null || requested == null || requested.tier == ExplorePoiZoomTier.HIDDEN) {
            null
        } else {
            ExploreRequest(requested, installed, local)
        }
    }.distinctUntilChanged()
    private val explorePois = channelFlow {
        var loaded: LoadedExploreResult? = null
        send(emptyList())
        combine(requests, cameraMoving, ::Pair).collectLatest { (request, moving) ->
            if (request != null && moving) return@collectLatest
            if (request == null) {
                if (loaded != null) {
                    send(emptyList())
                    loaded = null
                }
                return@collectLatest
            }
            if (loaded?.covers(request) == true) return@collectLatest
            delay(EXPLORE_DEBOUNCE_MS)
            val paddedBounds = request.viewport.bounds.expandedBy(VIEWPORT_OVERSCAN_FRACTION)
            val results = offlineSearch.searchInViewport(paddedBounds, request.viewport.tier)
            send(results)
            loaded = LoadedExploreResult(
                coveredBounds = paddedBounds,
                tier = request.viewport.tier,
                tiles = request.tiles,
                contributions = request.contributions
            )
        }
    }

    val uiState = combine(
        contributions.observeSavedPlaces(),
        recentPlaces.observeRecentPlaces(),
        explorePois,
        ::mergeMapPlaces
    ).flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = MapPlaceOverlay()
    )

    fun setExploreTiles(installed: InstalledTiles?) {
        tiles.value = installed
    }

    fun onViewportChanged(position: MapViewport?) {
        if (position != null) {
            val next = ExploreViewport(position.bounds, ExplorePoiZoomPolicy.forZoom(position.zoom))
            viewport.update { previous -> if (previous == null || previous.differsFrom(next)) next else previous }
        }
        cameraMoving.value = position == null
    }
}

private data class ExploreRequest(
    val viewport: ExploreViewport,
    val tiles: InstalledTiles,
    val contributions: List<PoiContribution>
)

private data class ExploreViewport(val bounds: GeoBounds, val tier: ExplorePoiZoomTier) {
    fun differsFrom(next: ExploreViewport): Boolean {
        val latThreshold = (bounds.maxLat - bounds.minLat) * VIEWPORT_CHANGE_FRACTION
        val lonThreshold = (bounds.maxLon - bounds.minLon) * VIEWPORT_CHANGE_FRACTION
        return tier != next.tier ||
            abs(bounds.minLat - next.bounds.minLat) > latThreshold ||
            abs(bounds.maxLat - next.bounds.maxLat) > latThreshold ||
            abs(bounds.minLon - next.bounds.minLon) > lonThreshold ||
            abs(bounds.maxLon - next.bounds.maxLon) > lonThreshold
    }
}

private data class LoadedExploreResult(
    val coveredBounds: GeoBounds,
    val tier: ExplorePoiZoomTier,
    val tiles: InstalledTiles,
    val contributions: List<PoiContribution>
) {
    fun covers(request: ExploreRequest): Boolean = tier == request.viewport.tier &&
        tiles == request.tiles &&
        contributions == request.contributions &&
        coveredBounds.containsBounds(request.viewport.bounds)
}

private fun GeoBounds.expandedBy(fraction: Double): GeoBounds {
    val latPad = (maxLat - minLat) * fraction
    val lonPad = (maxLon - minLon) * fraction
    return GeoBounds(
        minLat = minLat - latPad,
        maxLat = maxLat + latPad,
        minLon = minLon - lonPad,
        maxLon = maxLon + lonPad
    )
}

private fun GeoBounds.containsBounds(inner: GeoBounds): Boolean = minLat <= inner.minLat &&
    maxLat >= inner.maxLat &&
    minLon <= inner.minLon &&
    maxLon >= inner.maxLon

private const val STOP_TIMEOUT_MS = 5_000L
private const val EXPLORE_DEBOUNCE_MS = 240L
private const val VIEWPORT_CHANGE_FRACTION = 0.12
private const val VIEWPORT_OVERSCAN_FRACTION = 0.25
