@file:Suppress("MagicNumber")

package com.smap.core.domain.poi

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorePoiZoomPolicyTest {
    @Test
    fun selectsTheCorrectTierAndLimitAtEveryBoundary() {
        val expected = mapOf(
            14.49 to 0,
            14.5 to 30,
            15.99 to 30,
            16.0 to 75,
            17.49 to 75,
            17.5 to 140,
            18.99 to 140,
            19.0 to 240,
            21.0 to 240
        )
        expected.forEach { (zoom, limit) ->
            assertEquals("zoom $zoom", limit, ExplorePoiZoomPolicy.forZoom(zoom).limit)
        }
    }

    @Test
    fun expandsCategoriesAndKeepsOnlyNamedPlaces() {
        val candidates = listOf(
            poi(" fine ", " Hospital "),
            poi("cafe", "cafe"),
            poi("shop", "shop"),
            poi("prominent", "shop", prominence = ExplorePoiZoomPolicy.PROMINENCE_THRESHOLD),
            poi("unnamed", "hospital").copy(name = ""),
            poi("address category", "address"),
            poi("street category", "street"),
            poi("address pin", "hospital").copy(isAddressPin = true)
        )
        fun selected(zoom: Double) = ExplorePoiZoomPolicy.forZoom(zoom).select(candidates).map { it.poiKey }

        assertTrue(selected(14.49).isEmpty())
        assertEquals(listOf(" fine ", "prominent"), selected(14.5))
        assertEquals(listOf(" fine ", "cafe", "prominent"), selected(16.0))
        assertEquals(listOf(" fine ", "cafe", "prominent", "shop"), selected(17.5))
        assertEquals(selected(17.5), selected(19.0))
    }

    @Test
    fun appliesLimitAfterCategoryPriorityAndProminenceOrdering() {
        val shops = List(250) { poi("shop-$it", "shop", prominence = it) }
        val landmark = poi("school", "school")
        val selected = ExplorePoiZoomTier.STREET.select(shops + landmark)

        assertEquals(240, selected.size)
        assertEquals(landmark, selected.first())
        assertEquals("shop-249", selected[1].poiKey)
        assertFalse(ExplorePoiZoomTier.LANDMARKS.allows(poi("low", "shop", prominence = 69)))
    }

    private fun poi(key: String, category: String, prominence: Int = 0) = PoiItem(
        key,
        key,
        key,
        GeoPoint(10.75, 106.62),
        category = category,
        prominence = prominence
    )
}
