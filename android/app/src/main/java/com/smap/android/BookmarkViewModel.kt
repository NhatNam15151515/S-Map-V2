package com.smap.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.entity.FavoritePlaceEntity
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
import kotlinx.coroutines.launch

data class BookmarkUiState(
    val favorites: List<FavoritePlaceEntity> = emptyList(),
    val routes: List<SavedRoute> = emptyList(),
    val routeQuery: String = "",
    val isSyncing: Boolean = false
) {
    val filteredRoutes: List<SavedRoute>
        get() = routes.filter { route ->
            SavedRouteFilter.matches(routeQuery, route.name, route.searchKeywords)
        }
}

@HiltViewModel
class BookmarkViewModel @Inject constructor(
    private val favoriteDao: FavoriteDao,
    private val routeStorage: RouteStorage,
    private val authSyncManager: AuthSyncManager
) : ViewModel() {
    private val routeQuery = MutableStateFlow("")
    private val syncing = MutableStateFlow(false)

    val uiState: StateFlow<BookmarkUiState> = combine(
        favoriteDao.observeAll(),
        routeStorage.routes,
        routeQuery,
        syncing
    ) { favorites, routes, query, isSyncing ->
        BookmarkUiState(
            favorites = favorites,
            routes = routes,
            routeQuery = query,
            isSyncing = isSyncing
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = BookmarkUiState()
    )

    fun updateRouteQuery(query: String) {
        routeQuery.value = query
    }

    fun removeFavorite(poiKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            favoriteDao.markDeletedPending(poiKey, System.currentTimeMillis())
            authSyncManager.enqueueBackgroundSync()
        }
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
        if (syncing.value) return
        viewModelScope.launch(Dispatchers.IO) {
            syncing.value = true
            try {
                authSyncManager.syncFirestoreNow()
            } finally {
                syncing.value = false
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
