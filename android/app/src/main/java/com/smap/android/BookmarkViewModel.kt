package com.smap.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.ClickedPlaceCache
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedRouteFilter
import com.smap.core.sync.AuthSyncManager
import com.smap.feature.routing.RouteStorage
import com.smap.feature.routing.SavedRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class BookmarkPlaceSearch(
    val query: String = "",
    val filter: BookmarkPlaceFilter = BookmarkPlaceFilter.ALL
)

internal data class BookmarkUiState(
    val favorites: List<SavedMapPlace> = emptyList(),
    val recentPlaces: List<PoiItem> = emptyList(),
    val routes: List<SavedRoute> = emptyList(),
    val routeQuery: String = "",
    val isSyncing: Boolean = false,
    val placeSearch: BookmarkPlaceSearch = BookmarkPlaceSearch()
) {
    val filteredPlaces: List<SavedMapPlace>
        get() = BookmarkFilter.filter(favorites, placeSearch.query, placeSearch.filter)

    val filteredRoutes: List<SavedRoute>
        get() = routes.filter { route ->
            SavedRouteFilter.matches(routeQuery, route.name, route.searchKeywords)
        }
}

@HiltViewModel
internal class BookmarkViewModel @Inject constructor(
    private val placeRepository: PoiContributionRepository,
    private val clickedPlaceCache: ClickedPlaceCache,
    private val routeStorage: RouteStorage,
    private val authSyncManager: AuthSyncManager
) : ViewModel() {
    private val controls = MutableStateFlow(BookmarkControls())

    val uiState: StateFlow<BookmarkUiState> = combine(
        placeRepository.observeSavedPlaces(),
        clickedPlaceCache.observeRecentPlaces(),
        routeStorage.routes,
        controls
    ) { favorites, recent, routes, current ->
        BookmarkUiState(
            favorites = favorites,
            recentPlaces = recent,
            routes = routes,
            routeQuery = current.routeQuery,
            isSyncing = current.isSyncing,
            placeSearch = current.placeSearch
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = BookmarkUiState()
    )

    fun updateRouteQuery(query: String) {
        controls.update { it.copy(routeQuery = query) }
    }

    fun updatePlaceQuery(query: String) {
        controls.update { it.copy(placeSearch = it.placeSearch.copy(query = query)) }
    }

    fun updatePlaceFilter(filter: BookmarkPlaceFilter) {
        controls.update { it.copy(placeSearch = it.placeSearch.copy(filter = filter)) }
    }

    fun removeFavorite(poi: PoiItem) {
        viewModelScope.launch(Dispatchers.IO) {
            placeRepository.removeSavedPlace(poi)
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun removeRecentPlace(poiKey: String) {
        viewModelScope.launch(Dispatchers.IO) { clickedPlaceCache.deleteRecentPlace(poiKey) }
    }

    fun clearRecentPlaces() {
        viewModelScope.launch(Dispatchers.IO) { clickedPlaceCache.clearRecentPlaces() }
    }

    fun renameRoute(id: String, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            routeStorage.rename(id, newName)
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun deleteRoute(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            routeStorage.delete(id)
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun syncNow() {
        if (controls.value.isSyncing) return
        controls.update { it.copy(isSyncing = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                authSyncManager.syncFirestoreNow()
            } finally {
                controls.update { it.copy(isSyncing = false) }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

private data class BookmarkControls(
    val routeQuery: String = "",
    val isSyncing: Boolean = false,
    val placeSearch: BookmarkPlaceSearch = BookmarkPlaceSearch()
)
