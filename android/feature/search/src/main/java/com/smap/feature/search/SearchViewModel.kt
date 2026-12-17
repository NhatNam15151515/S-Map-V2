package com.smap.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.location.VoiceRecognitionError
import com.smap.core.location.VoiceRecognitionState
import com.smap.core.location.VoiceSearchRecognizer
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
@Suppress("TooManyFunctions")
class SearchViewModel @Inject constructor(
    private val offlineSearchService: OfflineSearchService,
    private val recentSearchDao: RecentSearchDao,
    private val voiceSearchRecognizer: VoiceSearchRecognizer
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(SearchUiState())
    val uiState = mutableUiState.asStateFlow()

    private var searchJob: Job? = null
    private var lastViewportBounds: GeoBounds? = null
    private var searchedViewportBounds: GeoBounds? = null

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
    }

    fun onQueryChanged(query: String) {
        searchJob?.cancel()
        mutableUiState.update {
            it.copy(
                query = query,
                isLoading = false,
                isError = false,
                results = emptyList(),
                suggestions = emptyList()
            )
        }
    }

    fun search(query: String) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) {
            onQueryChanged("")
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            mutableUiState.update { it.copy(query = normalizedQuery, isLoading = true, isError = false) }
            try {
                val results = offlineSearchService.search(normalizedQuery)
                runCatching {
                    recentSearchDao.upsert(
                        RecentSearchEntity(
                            queryKey = normalizedQuery.lowercase(Locale.ROOT),
                            queryText = normalizedQuery,
                            poiKey = null,
                            lat = null,
                            lon = null,
                            searchedAtMs = System.currentTimeMillis()
                        )
                    )
                }
                mutableUiState.update {
                    it.copy(
                        query = normalizedQuery,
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

    fun stopVoiceSearch() = voiceSearchRecognizer.stopListening()

    fun cancelVoiceSearch() {
        voiceSearchRecognizer.cancel()
        mutableUiState.update { it.copy(voiceSearch = VoiceSearchUiState()) }
    }

    fun dismissVoiceSearch() = cancelVoiceSearch()

    fun onViewportChanged(bounds: GeoBounds) {
        lastViewportBounds = bounds
        if (searchedViewportBounds == null && mutableUiState.value.viewportResults.isEmpty()) {
            searchedViewportBounds = bounds
            return
        }
        mutableUiState.update { state ->
            state.copy(shouldShowSearchThisArea = bounds != searchedViewportBounds)
        }
    }

    fun searchThisArea(category: String) {
        val bounds = lastViewportBounds ?: return
        searchedViewportBounds = bounds
        mutableUiState.update { it.copy(isViewportSearchLoading = true, shouldShowSearchThisArea = false) }
        viewModelScope.launch {
            runCatching {
                offlineSearchService.searchInViewport(bounds, category.takeUnless { it == SearchCategoryId.ALL })
            }.onSuccess { results ->
                mutableUiState.update {
                    it.copy(isViewportSearchLoading = false, viewportResults = results)
                }
            }.onFailure {
                mutableUiState.update { it.copy(isViewportSearchLoading = false) }
            }
        }
    }

    override fun onCleared() {
        voiceSearchRecognizer.destroy()
        super.onCleared()
    }

    private fun onVoiceRecognitionState(recognitionState: VoiceRecognitionState) {
        when (recognitionState) {
            VoiceRecognitionState.Idle -> Unit
            is VoiceRecognitionState.Listening -> mutableUiState.update {
                it.copy(voiceSearch = it.voiceSearch.copy(status = VoiceSearchStatus.LISTENING))
            }
            is VoiceRecognitionState.PartialResult -> mutableUiState.update {
                it.copy(voiceSearch = it.voiceSearch.copy(recognizedText = recognitionState.text))
            }
            is VoiceRecognitionState.FinalResult -> {
                mutableUiState.update {
                    it.copy(voiceSearch = VoiceSearchUiState(VoiceSearchStatus.SUCCESS, recognitionState.text))
                }
                search(recognitionState.text)
            }
            is VoiceRecognitionState.Error -> mutableUiState.update {
                it.copy(voiceSearch = VoiceSearchUiState(mapVoiceRecognitionError(recognitionState.error)))
            }
        }
    }

    companion object {
        private const val RECENT_SEARCH_LIMIT = 8
    }
}

internal fun mapVoiceRecognitionError(error: VoiceRecognitionError): VoiceSearchStatus = when (error) {
    VoiceRecognitionError.INSUFFICIENT_PERMISSIONS -> VoiceSearchStatus.PERMISSION_DENIED
    VoiceRecognitionError.UNAVAILABLE -> VoiceSearchStatus.UNAVAILABLE
    VoiceRecognitionError.NO_MATCH,
    VoiceRecognitionError.SPEECH_TIMEOUT,
    VoiceRecognitionError.AUDIO_ERROR,
    VoiceRecognitionError.NETWORK_OR_OFFLINE_MISSING,
    VoiceRecognitionError.UNKNOWN -> VoiceSearchStatus.ERROR
}
