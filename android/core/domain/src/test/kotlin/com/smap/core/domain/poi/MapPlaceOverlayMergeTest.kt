@file:Suppress("MagicNumber")

package com.smap.core.domain.poi

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Test

class MapPlaceOverlayMergeTest {
    @Test
    fun matchesStableKeysEvenWhenCoordinatesHaveChanged() {
        val saved = poi("same", 0.0)
        val otherSaved = poi("saved-only", 80.0)
        val recent = poi("same", 30.0)
        val recentOnly = poi("recent-only", 100.0)
        val explore = poi("explore-only", 200.0)
        val merged = mergeMapPlaces(
            savedPlaces = listOf(SavedMapPlace(saved, false), SavedMapPlace(otherSaved, false)),
            recentPlaces = listOf(recent, recentOnly),
            explorePois = listOf(poi("same", 300.0), poi("recent-only", 400.0), explore)
        )

        assertEquals(listOf(SavedMapPlace(saved, true), SavedMapPlace(otherSaved, false)), merged.savedPlaces)
        assertEquals(listOf(recentOnly), merged.recentPlaces)
        assertEquals(listOf(explore), merged.explorePois)
    }

    @Test
    fun givesSavedThenRecentPriorityWithinFifteenMeters() {
        val saved = poi("saved", 0.0)
        val renamedRecent = poi("renamed-recent", 15.0)
        val otherRecent = poi("other-recent", 72.0)
        val outsideRadius = poi("outside", 87.01)
        val merged = mergeMapPlaces(
            savedPlaces = listOf(SavedMapPlace(saved, false)),
            recentPlaces = listOf(renamedRecent, otherRecent),
            explorePois = listOf(
                poi("near-saved", -14.9),
                poi("near-merged-recent", 29.9),
                poi("near-other-recent", 86.9),
                outsideRadius
            )
        )

        assertEquals(listOf(SavedMapPlace(saved, true)), merged.savedPlaces)
        assertEquals(listOf(otherRecent), merged.recentPlaces)
        assertEquals(listOf(outsideRadius), merged.explorePois)
    }

    @Test
    fun doesNotDeduplicateBlankKeysAtUnrelatedCoordinates() {
        val saved = poi("", 0.0)
        val recent = poi("", 40.0)
        val merged = mergeMapPlaces(listOf(SavedMapPlace(saved, false)), listOf(recent), emptyList())
        assertEquals(listOf(SavedMapPlace(saved, false)), merged.savedPlaces)
        assertEquals(listOf(recent), merged.recentPlaces)
    }

    @Test
    fun preservesSavedLabelAndPersonalNoteWhenMatchingRecentPlaces() {
        val home = SavedMapPlace(poi("home", 0.0), false, SavedPlaceLabel.HOME, "Gửi xe ở hẻm")
        val work = SavedMapPlace(poi("work", 100.0), true, SavedPlaceLabel.WORK, "Tầng hai")
        val favorite = SavedMapPlace(poi("favorite", 200.0), false, SavedPlaceLabel.FAVORITE, "Hẹn cuối tuần")
        val merged = mergeMapPlaces(listOf(home, work, favorite), listOf(home.poi), emptyList())

        assertEquals(listOf(home.copy(isRecentlyViewed = true), work, favorite), merged.savedPlaces)
        assertEquals(emptyList<PoiItem>(), merged.recentPlaces)
    }

    private fun poi(key: String, metersNorth: Double): PoiItem {
        val degrees = metersNorth / NavigationConfig.EARTH_RADIUS_METERS * NavigationConfig.HALF_CIRCLE_DEGREES / PI
        return PoiItem(key, key, key, GeoPoint(degrees, 0.0))
    }
}
