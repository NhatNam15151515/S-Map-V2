package com.smap.core.domain.poi

import com.smap.core.domain.model.PoiItem

object PlaceShareFormatter {
    fun format(poi: PoiItem, droppedPinTitle: String, mapQueryUrl: String): String {
        val title = poi.name.trim().ifBlank { droppedPinTitle }
        val address = poi.address.trim().ifBlank { poi.street.trim() }
        val (latitude, longitude) = poi.point
        return listOfNotNull(
            title,
            address.takeIf { it.isNotEmpty() && it != title },
            "$latitude, $longitude",
            "$mapQueryUrl$latitude,$longitude"
        ).joinToString("\n")
    }
}
