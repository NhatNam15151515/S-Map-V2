package com.smap.feature.contribution

import com.smap.core.data.poi.MapPointAddressSuggestions
import com.smap.core.data.poi.MapPointResolver
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.poi.ResolvedMapPoint
import com.smap.core.data.poi.splitVietnameseStreet
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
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
    fun renderedPlaceOpensImmediatelyWithItsOriginalIdentity() {
        val poi = PoiItem("saved:key", "Coffee", "coffee", point, category = "cafe")
        model.selectMapPoint(point, MapFeatureHint(poi.name, point, osmId = poi.poiKey, mapPlace = poi))

        assertEquals(poi, model.uiState.value.selected)
        assertTrue(model.uiState.value.selectedFromMapOverlay)
        assertFalse(model.uiState.value.isDroppedPin)
    }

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
    fun unapprovedDraftStaysIsolatedFromOfflineSearchAndKeepsMetadata() = runTest {
        model.activeProvinceId = "vn-sg"
        model.activeBaseDataVersion = "1.2.2"
        model.create(point)
        assertEquals(point, model.uiState.value.draft?.point)
        model.save(draft)
        assertNull(model.uiState.value.selected)
        val saved = requireNotNull(model.uiState.value.saved)
        assertEquals("Quán Đỏ", saved.name)
        val stored = repo.getAllContributions().single()
        assertEquals(PoiActionType.CREATE, stored.actionType)
        assertEquals("vn-sg", stored.provinceId)
        assertEquals("1.2.2", stored.baseDataVersion)
        assertEquals("DRAFT", stored.lifecycleStatus)

        val search = OfflineSearchService(MultiProvincePoiRepository({ emptyList() }, { emptyList() }), repo)
        assertTrue(search.search("quan do").isEmpty())
        assertTrue(search.searchInViewport(GeoBounds(0.0, 1.0, 0.0, 1.0)).isEmpty())
    }

    @Test
    fun editMainStreetPlaceDoesNotAutofillNearbyAlleyFallback() = runTest {
        resolver.nextSuggestions = MapPointAddressSuggestions(
            primaryAlley = "Hẻm 2b",
            alleyOptions = listOf("", "Hẻm 2b"),
            primaryStreet = "Đường Số 9",
            streetOptions = listOf("Đường Số 9")
        )
        val mainStreetPlace = PoiItem(
            poiKey = "address:49",
            name = "49 Đường Số 9",
            nameAscii = "49 duong so 9",
            point = point,
            street = "Đường Số 9",
            houseNumber = "49",
            address = "49 Đường Số 9, Phường Phú Lâm",
            isAddressPin = true
        )
        model.edit(mainStreetPlace)
        assertEquals("", model.uiState.value.draft?.alley)
        assertEquals("Đường Số 9", model.uiState.value.draft?.street)
        assertEquals(listOf("", "Hẻm 2b"), model.uiState.value.alleyOptions)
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
        assertNull(model.uiState.value.selected)
        assertEquals(draft.note, model.uiState.value.saved?.note)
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

    @Test
    fun suggestsNearbyStreetsAndAlleysAndAllowsClearingAlley() = runTest {
        resolver.nextSuggestions = MapPointAddressSuggestions(
            primaryAlley = "Hẻm 185",
            alleyOptions = listOf("", "Hẻm 185", "Hẻm 190"),
            primaryStreet = "Bà Hom",
            streetOptions = listOf("Bà Hom", "Đường số 9")
        )
        model.create(point)
        assertEquals("Hẻm 185", model.uiState.value.draft?.alley)
        assertEquals("Bà Hom", model.uiState.value.draft?.street)
        assertEquals(listOf("", "Hẻm 185", "Hẻm 190"), model.uiState.value.alleyOptions)
        assertEquals(listOf("Bà Hom", "Đường số 9"), model.uiState.value.streetOptions)

        // User switches to main road ("Không có hẻm" / blank) and picks neighboring street
        val updated = requireNotNull(model.uiState.value.draft).copy(
            houseNumber = "49",
            alley = "",
            street = "Đường số 9"
        )
        model.save(updated)
        val saved = repo.getAllContributions().single()
        assertEquals("49 Đường số 9", saved.address)
        assertEquals("Đường số 9", saved.street)

        // Standalone alley string parsing
        val standalone = splitVietnameseStreet("Hẻm 185")
        assertEquals("Hẻm 185", standalone.alley)
        assertEquals("", standalone.street)
    }

    @Test
    fun estimatedAddressPinAllowsDirectEdit() {
        val estimated = PoiItem(
            poiKey = "address:49",
            name = "49 Đường Số 9",
            nameAscii = "49 duong so 9",
            point = point,
            street = "Đường Số 9",
            houseNumber = "49",
            address = "49 Đường Số 9, Phường Phú Lâm",
            isAddressPin = true
        )
        model.select(estimated)
        assertFalse(model.uiState.value.isDroppedPin)
        assertEquals(estimated, model.uiState.value.selected)
    }

    private companion object {
        const val EMPTY_LAT = 10.7750
        const val EMPTY_LON = 106.6650
    }
}

private class TestMapPointResolver : MapPointResolver {
    var nextResult: ResolvedMapPoint = ResolvedMapPoint.DroppedPin(GeoPoint(0.0, 0.0))
    var nextSuggestions: MapPointAddressSuggestions? = null
    override suspend fun suggestAddress(
        point: GeoPoint,
        preferredProvinceCode: String?
    ): MapPointAddressSuggestions = nextSuggestions ?: super.suggestAddress(point, preferredProvinceCode)

    override suspend fun resolve(
        point: GeoPoint,
        renderedHint: MapFeatureHint?,
        preferredProvinceCode: String?
    ): ResolvedMapPoint = nextResult
}

private class TestPlaces : PoiContributionRepository {
    val rows = mutableMapOf<String, PoiContribution>()
    var fail = false
    private val favorites = MutableStateFlow(emptyMap<String, SavedMapPlace>())
    override suspend fun saveContribution(contribution: PoiContribution) {
        check(!fail)
        rows[contribution.clientId] = contribution
    }

    override suspend fun getAllContributions() = rows.values.toList()
    override fun observeContributions() = MutableStateFlow(rows.values.toList())
    override fun observeFavorites() = flowOf(emptyList<FavoritePlaceEntity>())
    override fun observeIsFavorite(poiKey: String) = favorites.map { poiKey in it }
    override suspend fun toggleFavorite(poi: PoiItem): Boolean {
        if (poi.poiKey in favorites.value) {
            removeSavedPlace(poi)
            return false
        }
        savePlace(poi, SavedPlaceLabel.WANT_TO_GO, "")
        return true
    }

    override suspend fun savePlace(poi: PoiItem, label: SavedPlaceLabel, note: String) {
        favorites.update { it + (poi.poiKey to SavedMapPlace(poi, false, label, note)) }
    }

    override suspend fun removeSavedPlace(poi: PoiItem) {
        favorites.update { it - poi.poiKey }
    }

    override fun observeSavedPlaces() = favorites.map { it.values.toList() }
    override fun observeSavedPlace(poiKey: String) = favorites.map { it[poiKey] }
}
