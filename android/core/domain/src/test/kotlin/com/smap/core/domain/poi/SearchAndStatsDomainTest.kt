@file:Suppress("MagicNumber")

package com.smap.core.domain.poi

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.trip.TripStatsAggregator
import com.smap.core.domain.trip.TripSummaryRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchAndStatsDomainTest {
    @Test
    fun parsesVietnameseAddressWithSlashHouseNumberAndDistrict() {
        val parsed = VietnameseAddressParser.parse("185/12 Đường Ni Sư Huỳnh Liên, Tân Bình")
        assertEquals("185/12", parsed.houseNumber)
        assertEquals("ni su huynh lien", parsed.streetQuery)
        assertEquals("tan binh", parsed.adminFilter)
    }

    @Test
    fun ranksExactAndCloserPoiHigher() {
        val user = GeoPoint(10.7800, 106.6800)
        val far = PoiItem("p1", "Phở Hòa", "pho hoa", GeoPoint(10.8500, 106.7500))
        val near = PoiItem("p2", "Phở Hòa", "pho hoa", GeoPoint(10.7810, 106.6810), isCommunityOverlay = true)
        val parsed = VietnameseAddressParser.parse("Phở Hòa")

        val ranked = PoiSearchRanker.rank(listOf(far, near), parsed, user)
        assertEquals("p2", ranked.first().poi.poiKey)
    }

    @Test
    fun aggregatesDailyAndOverallTripStats() {
        val stats = TripStatsAggregator.aggregate(
            listOf(
                TripSummaryRecord("2026-12-16", 3600.0, 360L, 45.0),
                TripSummaryRecord("2026-12-17", 1800.0, 180L, 52.0),
                TripSummaryRecord("2026-12-17", 1800.0, 180L, 40.0)
            )
        )
        assertEquals(3, stats.totalTrips)
        assertEquals(7200.0, stats.totalDistanceMeters, 0.01)
        assertEquals(52.0, stats.maxSpeedKmh, 0.01)
        assertEquals(2, stats.dailyBreakdown.size)
        assertEquals(2, stats.dailyBreakdown[1].tripCount)
    }
}
