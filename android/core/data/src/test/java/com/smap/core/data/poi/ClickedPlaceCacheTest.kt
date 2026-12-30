@file:Suppress("MagicNumber")

package com.smap.core.data.poi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.db.SMapDatabase
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClickedPlaceCacheTest {
    private lateinit var db: SMapDatabase

    @Before
    fun setUp() {
        db = SMapDatabase.createInMemory(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun clickUpdatesReactiveMapHistoryAndKeepsSearchHistory() = runTest {
        val dao = db.recentlyViewedPlaceDao()
        val search = db.recentSearchDao()
        val cache = ClickedPlaceCache(search, dao)
        val updates = cache.observeRecentPlaces().produceIn(backgroundScope)
        assertTrue(updates.receive().isEmpty())
        val place = poi(1)
        cache.recordClick(place)
        assertEquals(place, updates.receive().single())
        assertEquals("map_tap", dao.findByKey(place.poiKey)?.source)
        assertEquals(place, cache.findByKeyOrName(place.poiKey))

        val updated = place.copy(address = "12 Đường Số 7", houseNumber = "12")
        cache.recordClick(updated, source = "search_selection")
        assertEquals(updated, updates.receive().single())
        updates.cancel()

        val recorded = dao.findByKey(place.poiKey)
        assertEquals(2, recorded?.viewCount)
        assertEquals("search_selection", recorded?.source)
        assertEquals(place.poiKey, search.observeRecent(1).first().single().poiKey)
        assertEquals(updated, ClickedPlaceCache(search, dao).observeRecentPlaces().first().single())
    }

    @Test
    fun prunesRoomToLatest150AndKeepsFrequentlyAccessedRamEntries() = runTest {
        val dao = db.recentlyViewedPlaceDao()
        val cache = ClickedPlaceCache(db.recentSearchDao(), dao)
        repeat(150) { cache.recordClick(poi(it)) }
        assertNotNull(cache.findByKeyOrName("node/0"))

        cache.recordClick(poi(150))
        assertEquals(150, cache.recentPlaces(limit = 200).size)
        assertNotNull(cache.findByKeyOrName("node/0"))
        assertNull(cache.findByKeyOrName("node/1"))
        assertNull(dao.findByKey("node/0"))
        assertEquals(poi(150), cache.observeRecentPlaces(limit = 1).first().single())
    }

    @Test
    fun deletingMapHistoryAlsoEvictsMemoryAndPreservesSearchHistory() = runTest {
        val searches = db.recentSearchDao()
        val cache = ClickedPlaceCache(searches, db.recentlyViewedPlaceDao())
        val older = poi(1)
        val newer = poi(2)
        cache.recordClick(older)
        cache.recordClick(newer)

        cache.deleteRecentPlace(newer.poiKey)

        assertEquals(listOf(older), cache.observeRecentPlaces().first())
        assertNull(cache.findByKeyOrName(newer.poiKey))
        cache.clearRecentPlaces()
        assertTrue(cache.observeRecentPlaces().first().isEmpty())
        assertTrue(cache.recentPlaces().isEmpty())
        assertEquals(setOf(older.poiKey, newer.poiKey), searches.observeRecent(2).first().map { it.poiKey }.toSet())
    }

    private fun poi(index: Int): PoiItem {
        val name = "Café $index"
        return PoiItem(
            poiKey = "node/$index",
            name = name,
            nameAscii = "cafe $index",
            point = GeoPoint(10.75, 106.62),
            category = "cafe",
            address = "11 Đường Số 7",
            street = "Đường Số 7",
            houseNumber = "11"
        )
    }
}
