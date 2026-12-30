package com.smap.core.domain.poi

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceShareFormatterTest {
    @Test
    fun `named place includes title address coordinates and Maps link`() {
        val place = PoiItem(
            poiKey = "park",
            name = "Công viên Tao Đàn",
            nameAscii = "Cong vien Tao Dan",
            address = "55C Nguyễn Thị Minh Khai, TP. Hồ Chí Minh",
            point = taoDanPoint
        )

        assertEquals(
            """
            Công viên Tao Đàn
            55C Nguyễn Thị Minh Khai, TP. Hồ Chí Minh
            10.77633, 106.69152
            https://maps.google.com/?q=10.77633,106.69152
            """.trimIndent(),
            PlaceShareFormatter.format(place, DROPPED_PIN, MAP_QUERY_URL)
        )
    }

    @Test
    fun `dropped pin uses the localized title and omits an empty address`() {
        val place = PoiItem("pin", "", "", hoanKiemPoint)

        assertEquals(
            """
            Ghim đã thả
            21.02847, 105.85444
            https://maps.google.com/?q=21.02847,105.85444
            """.trimIndent(),
            PlaceShareFormatter.format(place, DROPPED_PIN, MAP_QUERY_URL)
        )
    }

    @Test
    fun `dropped pin with a nearby street shares that street`() {
        val place = PoiItem("pin", " ", "", hoanKiemPoint, street = " Đinh Tiên Hoàng ")

        assertEquals(
            "Đinh Tiên Hoàng",
            PlaceShareFormatter.format(place, DROPPED_PIN, MAP_QUERY_URL).lineSequence().elementAt(1)
        )
    }

    private companion object {
        const val DROPPED_PIN = "Ghim đã thả"
        const val MAP_QUERY_URL = "https://maps.google.com/?q="
        val taoDanPoint = GeoPoint(10.77633, 106.69152)
        val hoanKiemPoint = GeoPoint(21.02847, 105.85444)
    }
}
