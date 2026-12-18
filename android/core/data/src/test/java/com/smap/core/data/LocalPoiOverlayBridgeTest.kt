@file:Suppress("MagicNumber")

package com.smap.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smap.core.data.poi.RoomPoiContributionRepository
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocalPoiOverlayBridgeTest {
    private lateinit var db: SMapDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = SMapDatabase.createInMemory(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun roomContributionsWithNoteAppearImmediatelyInSearchAndViewport() = runTest {
        val contribRepo = RoomPoiContributionRepository(db.poiContributionDao(), db.favoriteDao())
        val basePoi = PoiItem("node/1", "Quán Cũ", "quan cu", GeoPoint(10.7800, 106.6500), category = "food")
        val multiRepo = MultiProvincePoiRepository(
            poiSourcesProvider = { listOf(StaticPoiSource(listOf(basePoi))) },
            overlaySourcesProvider = { emptyList() }
        )
        val searchService = OfflineSearchService(multiRepo, contribRepo)

        // 1. UPDATE existing POI with a note
        contribRepo.saveContribution(
            PoiContribution(
                clientId = "edit-1",
                actionType = PoiActionType.UPDATE,
                targetPoiKey = "node/1",
                name = "Quán Phở Mới",
                point = GeoPoint(10.7800, 106.6500),
                category = "food",
                address = "10 Âu Cơ",
                note = "Mở cửa cả ngày, giữ xe miễn phí"
            )
        )
        // 2. CREATE brand-new offline POI with a note
        contribRepo.saveContribution(
            PoiContribution(
                clientId = "create-1",
                actionType = PoiActionType.CREATE,
                name = "Cà Phê Sân Vườn",
                point = GeoPoint(10.7820, 106.6520),
                category = "cafe",
                address = "25 Độc Lập",
                note = "Chỗ đậu xe rộng"
            )
        )

        val searchHits = searchService.search("pho moi")
        assertEquals(1, searchHits.size)
        assertEquals("Quán Phở Mới", searchHits.first().poi.name)
        assertEquals("Mở cửa cả ngày, giữ xe miễn phí", searchHits.first().poi.note)
        assertTrue(searchHits.first().poi.isCommunityOverlay)

        val viewportHits = searchService.searchInViewport(
            bounds = GeoBounds(10.77, 10.79, 106.64, 106.66),
            category = "cafe"
        )
        assertEquals(1, viewportHits.size)
        assertEquals("Cà Phê Sân Vườn", viewportHits.first().name)
        assertEquals("Chỗ đậu xe rộng", viewportHits.first().note)

        // 3. Favorite toggle persists in Room
        assertTrue(contribRepo.toggleFavorite(viewportHits.first()))
        assertTrue(contribRepo.observeIsFavorite(viewportHits.first().poiKey).first())
        assertFalse(contribRepo.toggleFavorite(viewportHits.first()))
    }
}

private class StaticPoiSource(
    private val items: List<PoiItem>
) : OfflinePoiDataSource {
    override fun isAvailable(): Boolean = true
    override fun searchByFts(query: String, limit: Int): List<PoiItem> = items.take(limit)
    override fun queryInBounds(bounds: GeoBounds, category: String?, limit: Int): List<PoiItem> = items.take(limit)
    override fun getPoiById(poiKey: String): PoiItem? = items.firstOrNull { it.poiKey == poiKey }
    override fun findStreets(prefix: String, limit: Int): List<String> = emptyList()
    override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> = emptyList()
    override fun close() = Unit
}
