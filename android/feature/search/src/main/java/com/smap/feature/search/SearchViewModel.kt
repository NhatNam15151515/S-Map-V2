package com.smap.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.entity.RecentSearchEntity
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
class SearchViewModel @Inject constructor(
    private val offlineSearchService: OfflineSearchService,
    private val recentSearchDao: RecentSearchDao
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(SearchUiState())
    val uiState = mutableUiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            recentSearchDao.observeRecent(RECENT_SEARCH_LIMIT).collect { recentSearches ->
                mutableUiState.update { state ->
                    state.copy(recentSearches = recentSearches.map(RecentSearchEntity::queryText))
                }
            }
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

    companion object {
        private const val RECENT_SEARCH_LIMIT = 8
    }
}
