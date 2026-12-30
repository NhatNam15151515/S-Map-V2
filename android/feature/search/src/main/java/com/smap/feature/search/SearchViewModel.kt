package com.smap.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.ClickedPlaceCache
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.location.VoiceRecognitionError
import com.smap.core.location.VoiceRecognitionState
import com.smap.core.location.VoiceSearchRecognizer
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
@Suppress("TooManyFunctions")
class SearchViewModel @Inject constructor(
    private val offlineSearchService: OfflineSearchService,
    private val recentSearchDao: RecentSearchDao,
    private val voiceSearchRecognizer: VoiceSearchRecognizer,
    private val favoriteDao: FavoriteDao? = null,
    private val clickedPlaceCache: ClickedPlaceCache? = null
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(SearchUiState())
    val uiState = mutableUiState.asStateFlow()

    private var mapJob: Job? = null
    private var searchJob: Job? = null
    private var warmUpStarted: Boolean = false
    private var lastViewportBounds: GeoBounds? = null
    private var searchedViewportBounds: GeoBounds? = null
    private var lastUserLocation: GeoPoint? = null

    init {
        viewModelScope.launch {
            recentSearchDao.observeRecent(RECENT_SEARCH_LIMIT).collect { recentSearches ->
                mutableUiState.update { state ->
                    state.copy(recentSearches = recentSearches.map(RecentSearchEntity::queryText))
                }
            }
        }
        viewModelScope.launch {
            voiceSearchRecognizer.state.collect(::onVoiceRecognitionState)
        }
        favoriteDao?.let { dao ->
            viewModelScope.launch {
                dao.observeAll().collect { favorites ->
                    val home = favorites
                        .firstOrNull { it.labelType == DatabaseSchema.SAVED_LABEL_HOME }
                        ?.toSearchPoiItem()
                    val work = favorites
                        .firstOrNull { it.labelType == DatabaseSchema.SAVED_LABEL_WORK }
                        ?.toSearchPoiItem()
                    mutableUiState.update { state ->
                        state.copy(homePlace = home, workPlace = work)
                    }
                }
            }
        }
        clickedPlaceCache?.let { cache ->
            viewModelScope.launch {
                cache.observeRecentPlaces(RECENT_PLACES_LIMIT).collect { places ->
                    mutableUiState.update { state -> state.copy(recentPlaces = places) }
                }
            }
        }
    }

    fun updateUserLocation(location: GeoPoint?) {
        lastUserLocation = location
    }

    fun warmUp() {
        if (warmUpStarted) return
        warmUpStarted = true
        viewModelScope.launch {
            runCatching { offlineSearchService.warmUp() }
        }
    }

    fun onQueryChanged(query: String) {
        if (uiState.value.voiceSearch.isListening || uiState.value.voiceSearch.status == VoiceSearchStatus.PROCESSING) {
            cancelVoiceSearch()
        }
        updateQuery(query)
    }

    private fun updateQuery(query: String) {
        searchJob?.cancel()
        mutableUiState.update {
            it.copy(
                query = query,
                activeQuickCategory = null,
                isLoading = false,
                isError = false,
                results = emptyList(),
                suggestions = emptyList()
            )
        }
    }

    fun searchQuickCategory(categoryId: String) {
        searchJob?.cancel()
        if (uiState.value.activeQuickCategory == categoryId) {
            mutableUiState.update {
                it.copy(
                    activeQuickCategory = null,
                    isLoading = false,
                    isError = false,
                    results = emptyList()
                )
            }
            return
        }
        searchJob = viewModelScope.launch {
            mutableUiState.update {
                it.copy(
                    query = "",
                    activeQuickCategory = categoryId,
                    isLoading = true,
                    isError = false,
                    results = emptyList(),
                    suggestions = emptyList()
                )
            }
            try {
                val results = offlineSearchService.searchNearbyByCategory(
                    categoryId = categoryId,
                    center = resolveSearchLocation(),
                    fallbackBounds = lastViewportBounds
                )
                ensureActive()
                mutableUiState.update {
                    it.copy(
                        isLoading = false,
                        isError = false,
                        results = results
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                mutableUiState.update { it.copy(isLoading = false, isError = true, results = emptyList()) }
            }
        }
    }

    fun search(query: String) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.length < MIN_LIVE_SEARCH_LENGTH) {
            searchJob?.cancel()
            mutableUiState.update {
                it.copy(
                    isLoading = false,
                    isError = false,
                    results = emptyList()
                )
            }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            // Keep the exact text in the input. Trimming is only for the search backend,
            // otherwise a debounced search removes a trailing space while the user is typing.
            mutableUiState.update { it.copy(isLoading = true, isError = false) }
            try {
                val results = offlineSearchService.search(normalizedQuery, userLocation = resolveSearchLocation())
                ensureActive()
                mutableUiState.update {
                    it.copy(
                        isLoading = false,
                        isError = false,
                        results = results
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                mutableUiState.update { it.copy(isLoading = false, isError = true, results = emptyList()) }
            }
        }
    }

    fun submitOnMap(query: String): Boolean {
        val text = query.trim()
        if (text.isEmpty()) return false
        voiceSearchRecognizer.cancel()
        onQueryChanged(text)
        mutableUiState.update { it.copy(voiceSearch = VoiceSearchUiState()) }
        showOnMap(text, fit = true) {
            val matches = offlineSearchService.search(text, userLocation = resolveSearchLocation())
            rememberQuery(text)
            matches.map { it.poi }
        }
        return true
    }

    private fun resolveSearchLocation(): GeoPoint? = lastUserLocation ?: lastViewportBounds?.let { bounds ->
        GeoPoint(
            lat = (bounds.minLat + bounds.maxLat) / 2.0,
            lon = (bounds.minLon + bounds.maxLon) / 2.0
        )
    }

    private suspend fun rememberQuery(text: String) {
        runCatching {
            recentSearchDao.upsert(
                RecentSearchEntity(
                    queryKey = text.lowercase(Locale.ROOT),
                    queryText = text,
                    poiKey = null,
                    lat = null,
                    lon = null,
                    searchedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun selectRecentSearch(query: String) {
        onQueryChanged(query)
        search(query)
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            runCatching { recentSearchDao.clearAll() }
            mutableUiState.update { it.copy(recentSearches = emptyList()) }
        }
    }

    fun startVoiceSearch() {
        mutableUiState.update { it.copy(voiceSearch = VoiceSearchUiState(status = VoiceSearchStatus.INITIALIZING)) }
        if (voiceSearchRecognizer.isAvailable()) {
            voiceSearchRecognizer.startListening()
        } else {
            mutableUiState.update { it.copy(voiceSearch = VoiceSearchUiState(status = VoiceSearchStatus.UNAVAILABLE)) }
        }
    }

    fun onVoicePermissionDenied() {
        mutableUiState.update {
            it.copy(voiceSearch = VoiceSearchUiState(status = VoiceSearchStatus.PERMISSION_DENIED))
        }
    }

    fun cancelVoiceSearch() {
        voiceSearchRecognizer.cancel()
        mutableUiState.update { it.copy(voiceSearch = VoiceSearchUiState()) }
    }

    fun onViewportChanged(bounds: GeoBounds) {
        lastViewportBounds = bounds
        if (searchedViewportBounds == null && mutableUiState.value.viewportResults.isEmpty()) {
            searchedViewportBounds = bounds
            return
        }
        mutableUiState.update { state ->
            state.copy(shouldShowSearchThisArea = state.showingMapResults && bounds != searchedViewportBounds)
        }
    }

    fun searchThisArea(category: String, repeatQuery: Boolean = false) {
        val bounds = lastViewportBounds ?: return
        val keyword = mutableUiState.value.mapQuery.takeIf { repeatQuery }
        showOnMap(keyword, fit = false) {
            if (keyword != null) {
                offlineSearchService.searchInViewportByQuery(keyword, bounds)
            } else {
                offlineSearchService.searchInViewport(bounds, category.takeUnless { it == SearchCategoryId.ALL })
            }
        }
    }

    fun clearSearchInput() {
        searchJob?.cancel()
        voiceSearchRecognizer.cancel()
        mutableUiState.update {
            it.copy(
                query = "",
                activeQuickCategory = null,
                isLoading = false,
                isError = false,
                suggestions = emptyList(),
                results = emptyList(),
                voiceSearch = VoiceSearchUiState()
            )
        }
    }

    fun clearMapResults() {
        mapJob?.cancel()
        searchedViewportBounds = null
        mutableUiState.update {
            it.copy(
                viewportResults = emptyList(),
                showingMapResults = false,
                isViewportSearchLoading = false,
                mapQuery = null,
                mapError = false,
                fitResults = false,
                shouldShowSearchThisArea = false,
                mapResultsSessionId = it.mapResultsSessionId + 1
            )
        }
    }

    fun consumeFitResults() {
        if (mutableUiState.value.fitResults) {
            mutableUiState.update { it.copy(fitResults = false) }
        }
    }

    fun dismissMapResults() {
        mapJob?.cancel()
        searchJob?.cancel()
        voiceSearchRecognizer.cancel()
        searchedViewportBounds = null
        mutableUiState.update {
            it.copy(
                query = "",
                isLoading = false,
                isError = false,
                suggestions = emptyList(),
                results = emptyList(),
                voiceSearch = VoiceSearchUiState(),
                viewportResults = emptyList(),
                showingMapResults = false,
                isViewportSearchLoading = false,
                mapQuery = null,
                mapError = false,
                fitResults = false,
                shouldShowSearchThisArea = false,
                mapResultsSessionId = it.mapResultsSessionId + 1
            )
        }
    }

    fun suspendMapResultsForPoi(): Boolean {
        val wasVisible = mutableUiState.value.showingMapResults
        if (wasVisible) {
            mutableUiState.update { it.copy(showingMapResults = false, fitResults = false) }
        }
        return wasVisible
    }

    fun restoreMapResultsAfterPoi() {
        if (mutableUiState.value.viewportResults.isNotEmpty()) {
            mutableUiState.update { it.copy(showingMapResults = true) }
        }
    }

    private fun showOnMap(query: String?, fit: Boolean, fetch: suspend () -> List<PoiItem>) {
        mapJob?.cancel()
        searchedViewportBounds = lastViewportBounds
        mutableUiState.update {
            it.copy(
                mapQuery = query,
                showingMapResults = true,
                isViewportSearchLoading = true,
                mapError = false,
                viewportResults = emptyList(),
                fitResults = fit,
                shouldShowSearchThisArea = false,
                mapResultsSessionId = it.mapResultsSessionId + 1
            )
        }
        mapJob = viewModelScope.launch {
            try {
                val results = fetch().distinctBy(PoiItem::poiKey)
                ensureActive()
                mutableUiState.update { it.copy(isViewportSearchLoading = false, viewportResults = results) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableUiState.update { it.copy(isViewportSearchLoading = false, mapError = true) }
            }
        }
    }

    override fun onCleared() {
        voiceSearchRecognizer.destroy()
        super.onCleared()
    }

    private fun onVoiceRecognitionState(recognitionState: VoiceRecognitionState) {
        val voice = uiState.value.voiceSearch
        if (!voice.isListening && voice.status != VoiceSearchStatus.PROCESSING) return

        val status = when (recognitionState) {
            VoiceRecognitionState.Idle -> VoiceSearchStatus.IDLE
            VoiceRecognitionState.Listening -> VoiceSearchStatus.LISTENING
            is VoiceRecognitionState.PartialResult -> {
                applyVoiceText(recognitionState.text)
                VoiceSearchStatus.LISTENING
            }
            is VoiceRecognitionState.Processing -> {
                applyVoiceText(recognitionState.partialText)
                VoiceSearchStatus.PROCESSING
            }
            is VoiceRecognitionState.FinalResult -> {
                applyVoiceText(recognitionState.text)
                VoiceSearchStatus.SUCCESS
            }
            is VoiceRecognitionState.Error -> mapVoiceRecognitionError(recognitionState.error)
        }
        mutableUiState.update { it.copy(voiceSearch = VoiceSearchUiState(status)) }
    }

    private fun applyVoiceText(text: String?) {
        if (!text.isNullOrBlank() && text != uiState.value.query) updateQuery(text)
    }

    companion object {
        private const val RECENT_SEARCH_LIMIT = 8
        private const val RECENT_PLACES_LIMIT = 6
        private const val MIN_LIVE_SEARCH_LENGTH = 2
    }
}

private fun FavoritePlaceEntity.toSearchPoiItem(): PoiItem = PoiItem(
    poiKey = poiKey,
    name = name,
    nameAscii = PoiContributionOverlayHelper.stripVietnameseDiacritics(name),
    point = GeoPoint(lat = lat, lon = lon),
    category = category,
    address = address
)

internal fun mapVoiceRecognitionError(error: VoiceRecognitionError): VoiceSearchStatus = when (error) {
    VoiceRecognitionError.INSUFFICIENT_PERMISSIONS -> VoiceSearchStatus.PERMISSION_DENIED
    VoiceRecognitionError.UNAVAILABLE -> VoiceSearchStatus.UNAVAILABLE
    VoiceRecognitionError.NO_MATCH,
    VoiceRecognitionError.SPEECH_TIMEOUT,
    VoiceRecognitionError.AUDIO_ERROR,
    VoiceRecognitionError.NETWORK_OR_OFFLINE_MISSING,
    VoiceRecognitionError.UNKNOWN -> VoiceSearchStatus.ERROR
}
