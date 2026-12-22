@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineViewportQuerySearchTest {
    @Test
    fun searchInViewportByQueryFindsLocalMatchesEvenWhenGlobalFtsOnlyReturnsOtherProvince() = runTest {
        val hcmcCafe = PoiItem("sg:1", "Cà Phê Sài Gòn", "ca phe sai gon", GeoPoint(10.77, 106.70), category = "cafe")
        val dalatCafe = PoiItem("ld:1", "Cà Phê Tùng", "ca phe tung", GeoPoint(11.94, 108.44), category = "cafe")
        val dalatHotel = PoiItem("ld:2", "Khách Sạn Đà Lạt", "khach san da lat", GeoPoint(11.95, 108.45), "hotel")
        val lamDongBounds = GeoBounds(minLat = 11.80, maxLat = 12.10, minLon = 108.30, maxLon = 108.60)

        val repo = MultiProvincePoiRepository(
            poiSourcesProvider = {
                listOf(
                    ViewportTestPoiSource(
                        ftsItems = listOf(hcmcCafe),
                        boundsItems = listOf(dalatCafe, dalatHotel)
                    )
                )
            },
            overlaySourcesProvider = { emptyList() }
        )
        val service = OfflineSearchService(repo, contributionRepository = null)

        val results = service.searchInViewportByQuery("cà phê", lamDongBounds)
        assertEquals(listOf("ld:1"), results.map(PoiItem::poiKey))
    }
}

private class ViewportTestPoiSource(
    private val ftsItems: List<PoiItem>,
    private val boundsItems: List<PoiItem>
) : OfflinePoiDataSource {
    override fun isAvailable(): Boolean = true
    override fun searchByFts(query: String, limit: Int): List<PoiItem> = ftsItems.take(limit)
    override fun queryInBounds(
        bounds: GeoBounds,
        category: String?,
        limit: Int
    ): List<PoiItem> = boundsItems.filter { bounds.contains(it.point) }.take(limit)

    override fun getPoiById(poiKey: String): PoiItem? = (ftsItems + boundsItems).firstOrNull { it.poiKey == poiKey }
    override fun findStreets(prefix: String, limit: Int): List<String> = emptyList()
    override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> = emptyList()
    override fun close() = Unit
}
