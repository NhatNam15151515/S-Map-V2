package com.smap.feature.search

import com.smap.core.domain.model.PoiItem

data class SearchScreenActions(
    val onQueryChanged: (String) -> Unit,
    val onSearchQuery: (String) -> Unit,
    val onResultSelected: (PoiItem) -> Unit,
    val onRecentSelected: (String) -> Unit,
    val onClearRecent: () -> Unit,
    val onBack: () -> Unit,
    val onStartVoiceSearch: () -> Unit,
    val onStopVoiceSearch: () -> Unit,
    val onRetryVoiceSearch: () -> Unit,
    val onDismissVoiceSearch: () -> Unit,
    val onSubmit: (String) -> Unit = onSearchQuery
)
