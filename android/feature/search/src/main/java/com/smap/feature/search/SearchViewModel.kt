package com.smap.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.search.OfflineSearchService
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val offlineSearchService: OfflineSearchService
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(SearchUiState())
    val uiState = mutableUiState.asStateFlow()

    private var searchJob: Job? = null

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
                mutableUiState.update {
                    it.copy(
                        query = normalizedQuery,
                        isLoading = false,
                        isError = false,
                        results = results,
                        recentSearches = (listOf(normalizedQuery) + it.recentSearches)
                            .distinct()
                            .take(RECENT_SEARCH_LIMIT)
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
        mutableUiState.update { it.copy(recentSearches = emptyList()) }
    }

    companion object {
        private const val RECENT_SEARCH_LIMIT = 8
    }
}
