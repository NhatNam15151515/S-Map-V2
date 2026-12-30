package com.smap.android

import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel

internal enum class BookmarkPlaceFilter(private val labels: Set<SavedPlaceLabel>? = null) {
    ALL,
    FAVORITE(setOf(SavedPlaceLabel.FAVORITE)),
    WANT_TO_GO(setOf(SavedPlaceLabel.WANT_TO_GO)),
    HOME_AND_WORK(setOf(SavedPlaceLabel.HOME, SavedPlaceLabel.WORK));

    fun includes(label: SavedPlaceLabel): Boolean = labels?.contains(label) ?: true
}

internal object BookmarkFilter {
    fun filter(places: List<SavedMapPlace>, query: String, category: BookmarkPlaceFilter): List<SavedMapPlace> {
        val terms = PoiContributionOverlayHelper.stripVietnameseDiacritics(query).split(' ').filter(String::isNotEmpty)
        return places.filter { place -> category.includes(place.label) && matches(place, terms) }
    }

    private fun matches(place: SavedMapPlace, terms: List<String>): Boolean {
        if (terms.isEmpty()) return true
        val fields = listOf(place.poi.name, place.poi.address, place.note)
            .map(PoiContributionOverlayHelper::stripVietnameseDiacritics)
        return terms.all { term -> fields.any { term in it } }
    }
}
