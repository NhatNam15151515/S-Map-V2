package com.smap.feature.contribution

import com.smap.core.data.poi.MapPointResolver
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.poi.ResolvedMapPoint
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PoiContributionViewModelTest {
    private val repo = TestPlaces()
    private val resolver = TestMapPointResolver()
    private val model = PoiContributionViewModel(repo, resolver, null)
    private val point = GeoPoint(1.0, 1.0)
    private val draft = PoiContributionDraft(name = "Quán Đỏ", note = "Gác", point = point)

    @Before
    fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun cleanup() = Dispatchers.resetMain()

    @Test
    fun prefillRequestedHouseOnlyForAddressPins() {
        val pin = PoiItem(
            "address:68",
            "68 A",
            "68 a",
            point,
            street = "A",
            houseNumber = "68",
            address = "68 A, Phường B",
            isAddressPin = true
        )
        model.createFromDroppedPin(pin)
        assertEquals("68", model.uiState.value.draft?.houseNumber)
        assertEquals(pin.address, model.uiState.value.draft?.address)
        model.createFromDroppedPin(pin.copy(isAddressPin = false))
        assertEquals("", model.uiState.value.draft?.houseNumber)
    }

    @Test
    fun localEditSurvivesOfflineSearchAndViewport() = runTest {
        model.create(point)
        assertEquals(point, model.uiState.value.draft?.point)
        model.save(draft)
        val first = requireNotNull(model.uiState.value.saved)
        val search = OfflineSearchService(MultiProvincePoiRepository({ emptyList() }, { emptyList() }), repo)
        val found = search.search("quan do").single().poi
        assertEquals(first, found)
        model.edit(found)
        assertEquals(draft, model.uiState.value.draft)
        model.save(draft.copy(note = "Mới"))
        val result = search.searchInViewport(GeoBounds(0.0, 1.0, 0.0, 1.0)).single()
        assertEquals(first.poiKey, result.poiKey)
        assertEquals("Mới", result.note)
        assertEquals(PoiActionType.CREATE, repo.getAllContributions().single().actionType)
    }

    @Test
    fun basePlaceEditAndFavoritesKeepKey() = runTest {
        val base = PoiItem("base", "Store", "store", point)
        model.edit(base)
        model.save(draft)
        assertEquals(base.poiKey, repo.getAllContributions().single().targetPoiKey)
        val saved = requireNotNull(model.uiState.value.saved)
        model.toggleFavorite(saved)
        assertTrue(model.observeIsFavorite(base.poiKey).first())
        model.toggleFavorite(saved)
        assertFalse(model.observeIsFavorite(base.poiKey).first())
    }

    @Test
    fun failedSaveKeepsEditorAndCanRetry() = runTest {
        model.create(point)
        repo.fail = true
        model.save(draft)
        assertEquals(R.string.poi_form_save_failed, model.uiState.value.error)
        assertFalse(model.uiState.value.isSaving)
        repo.fail = false
        model.save(draft)
        assertEquals(draft.note, model.uiState.value.selected?.note)
    }

    @Test
    fun savesUnnamedPlaceLocally() = runTest {
        model.create(point)
        model.save(draft.copy(name = ""))
        assertEquals("", repo.getAllContributions().single().name)
    }

    @Test
    fun selectMapPointHandlesExistingPlaceAndDroppedPinCreateFlow() = runTest {
        val existing = PoiItem("osm:123", "Chợ Bến Thành", "cho ben thanh", point)
        resolver.nextResult = ResolvedMapPoint.ExistingPlace(existing)
        model.selectMapPoint(point)
        assertEquals(existing, model.uiState.value.selected)
        assertFalse(model.uiState.value.isDroppedPin)

        val emptyPoint = GeoPoint(EMPTY_LAT, EMPTY_LON)
        resolver.nextResult = ResolvedMapPoint.DroppedPin(emptyPoint, nearbyStreet = "Lạc Long Quân")
        model.selectMapPoint(emptyPoint)
        val dropped = requireNotNull(model.uiState.value.selected)
        assertTrue(model.uiState.value.isDroppedPin)
        assertEquals(emptyPoint, dropped.point)
        assertEquals("Lạc Long Quân", dropped.street)

        model.createFromDroppedPin(dropped)
        assertFalse(model.uiState.value.isDroppedPin)
        assertEquals(emptyPoint, model.uiState.value.draft?.point)
        assertEquals("Lạc Long Quân", model.uiState.value.draft?.street)

        model.save(PoiContributionDraft(name = "Quán Mới", street = "Lạc Long Quân", point = emptyPoint))
        val created = repo.getAllContributions().single()
        assertEquals(PoiActionType.CREATE, created.actionType)
        assertNull(created.targetPoiKey)
        assertFalse(model.uiState.value.isDroppedPin)
    }

    private companion object {
        const val EMPTY_LAT = 10.7750
        const val EMPTY_LON = 106.6650
    }
}

private class TestMapPointResolver : MapPointResolver {
    var nextResult: ResolvedMapPoint = ResolvedMapPoint.DroppedPin(GeoPoint(0.0, 0.0))
    override suspend fun resolve(
        point: GeoPoint,
        renderedHint: MapFeatureHint?,
        preferredProvinceCode: String?
    ): ResolvedMapPoint = nextResult
}

private class TestPlaces : PoiContributionRepository {
    val rows = mutableMapOf<String, PoiContribution>()
    var fail = false
    private val favorites = mutableSetOf<String>()
    override suspend fun saveContribution(contribution: PoiContribution) {
        check(!fail)
        rows[contribution.clientId] = contribution
    }

    override suspend fun getAllContributions() = rows.values.toList()
    override fun observeContributions() = MutableStateFlow(rows.values.toList())
    override fun observeFavorites() = flowOf(emptyList<FavoritePlaceEntity>())
    override fun observeIsFavorite(poiKey: String) = flowOf(poiKey in favorites)
    override suspend fun toggleFavorite(poi: PoiItem): Boolean {
        if (favorites.remove(poi.poiKey)) return false
        return favorites.add(poi.poiKey)
    }
}
