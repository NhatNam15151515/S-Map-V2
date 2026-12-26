package com.smap.feature.search

import com.smap.core.domain.model.PoiItem

sealed interface SearchTargetMode {
    val fromActiveNavigation: Boolean get() = false

    data object Normal : SearchTargetMode

    data class PickOrigin(
        override val fromActiveNavigation: Boolean = false
    ) : SearchTargetMode

    data class PickStop(
        val replaceIndex: Int? = null,
        override val fromActiveNavigation: Boolean = false
    ) : SearchTargetMode

    data class PickDestination(
        override val fromActiveNavigation: Boolean = false
    ) : SearchTargetMode
}

data class RouteSlotSummary(
    val originLabel: String? = null,
    val stopLabels: List<String> = emptyList(),
    val destinationLabel: String? = null
)

data class RouteSlotSearchActions(
    val onUseCurrentLocation: () -> Unit,
    val onPickOnMap: () -> Unit,
    val onSubmitFullSearch: (String) -> Unit,
    val onResultSelected: (PoiItem) -> Unit,
    val onBack: () -> Unit
)
