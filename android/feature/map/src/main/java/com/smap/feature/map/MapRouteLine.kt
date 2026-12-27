package com.smap.feature.map

import com.smap.core.domain.model.GeoPoint

data class MapRouteLine(
    val points: List<GeoPoint>,
    val selected: Boolean,
    val bridgeHighlights: List<List<GeoPoint>> = emptyList()
)
