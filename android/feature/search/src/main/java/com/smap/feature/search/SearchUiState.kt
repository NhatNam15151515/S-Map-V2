package com.smap.feature.search

import com.smap.core.domain.poi.RankedPoiResult

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val isError: Boolean = false,
    val suggestions: List<String> = emptyList(),
    val results: List<RankedPoiResult> = emptyList(),
    val recentSearches: List<String> = emptyList()
)
