package com.smap.feature.search

import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.RankedPoiResult

data class SearchUiState(
    val query: String = "",
    val activeQuickCategory: String? = null,
    val isLoading: Boolean = false,
    val isError: Boolean = false,
    val suggestions: List<String> = emptyList(),
    val results: List<RankedPoiResult> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val homePlace: PoiItem? = null,
    val workPlace: PoiItem? = null,
    val recentPlaces: List<PoiItem> = emptyList(),
    val voiceSearch: VoiceSearchUiState = VoiceSearchUiState(),
    val viewportResults: List<PoiItem> = emptyList(),
    val mapQuery: String? = null,
    val showingMapResults: Boolean = false,
    val mapError: Boolean = false,
    val fitResults: Boolean = false,
    val isViewportSearchLoading: Boolean = false,
    val shouldShowSearchThisArea: Boolean = false,
    val mapResultsSessionId: Long = 0L
)
