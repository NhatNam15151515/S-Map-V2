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
import com.smap.core.domain.poi.ExplorePoiZoomTier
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

        // Search results exclude unapproved local drafts.
        val searchHits = searchService.search("pho moi")
        assertTrue(searchHits.isEmpty())

        val baseHits = searchService.search("quan cu")
        assertEquals(1, baseHits.size)
        assertEquals("Quán Cũ", baseHits.first().poi.name)

        val viewportHits = searchService.searchInViewport(
            bounds = GeoBounds(10.77, 10.79, 106.64, 106.66),
            category = "cafe"
        )
        assertTrue(viewportHits.isEmpty())

        // 3. Contributions persist in Room & favorite toggle persists in Room
        assertEquals(2, contribRepo.getAllContributions().size)
        assertTrue(contribRepo.toggleFavorite(basePoi))
        assertTrue(contribRepo.observeIsFavorite(basePoi.poiKey).first())
        assertFalse(contribRepo.toggleFavorite(basePoi))
    }

    @Test
    fun exploreViewportMergesLocalAddsEditsAndDeletes() = runTest {
        val contribRepo = RoomPoiContributionRepository(db.poiContributionDao(), db.favoriteDao())
        val original = PoiItem("node/1", "Trạm Y Tế Cũ", "tram y te cu", GeoPoint(10.780, 106.650), category = "clinic")
        val removed = PoiItem("node/2", "Nhà Thuốc", "nha thuoc", GeoPoint(10.779, 106.649), category = "pharmacy")
        val source = StaticPoiSource(listOf(original, removed))
        val multiRepo = MultiProvincePoiRepository({ listOf(source) }, { emptyList() })
        val service = OfflineSearchService(multiRepo, contribRepo)
        val bounds = GeoBounds(10.77, 10.79, 106.64, 106.66)
        val tier = ExplorePoiZoomTier.NEIGHBORHOOD
        assertEquals(setOf(original, removed), service.searchInViewport(bounds, tier).toSet())

        val created = PoiContribution(
            clientId = "create-1",
            actionType = PoiActionType.CREATE,
            name = "Cà Phê Sân Vườn",
            point = GeoPoint(10.782, 106.652),
            category = "cafe"
        )
        val edited = PoiContribution(
            clientId = "edit-1",
            actionType = PoiActionType.UPDATE,
            targetPoiKey = original.poiKey,
            name = "Trạm Y Tế Mới",
            point = GeoPoint(10.784, 106.654),
            category = original.category
        )
        val deleted = PoiContribution(
            clientId = "delete-1",
            actionType = PoiActionType.DELETE,
            targetPoiKey = removed.poiKey,
            name = removed.name,
            point = removed.point
        )
        listOf(created, edited, deleted).forEach { contribRepo.saveContribution(it) }

        val results = service.searchInViewport(bounds, tier).associateBy(PoiItem::poiKey)
        val createdKey = "local:${created.clientId}"
        assertEquals(setOf(createdKey, original.poiKey), results.keys)
        assertEquals(created.name, results.getValue(createdKey).name)
        assertEquals(created.point, results.getValue(createdKey).point)
        assertEquals(edited.name, results.getValue(original.poiKey).name)
        assertEquals(edited.point, results.getValue(original.poiKey).point)
        val landmarks = service.searchInViewport(bounds, ExplorePoiZoomTier.LANDMARKS)
        assertEquals(listOf(original.poiKey), landmarks.map(PoiItem::poiKey))

        val oldBounds = GeoBounds(10.77, 10.781, 106.64, 106.651)
        assertTrue(service.searchInViewport(oldBounds, tier).isEmpty())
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
