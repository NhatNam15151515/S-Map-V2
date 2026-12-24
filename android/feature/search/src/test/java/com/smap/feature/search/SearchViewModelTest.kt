package com.smap.feature.search

import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.location.VoiceRecognitionState
import com.smap.core.location.VoiceSearchRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
class SearchViewModelTest {
    private val poiCoffee = PoiItem(
        poiKey = "coffee-1",
        name = "Cà phê Sáng",
        nameAscii = "ca phe sang",
        category = "coffee",
        point = GeoPoint(COFFEE_LAT, COFFEE_LON)
    )
    private val poiFood = PoiItem(
        poiKey = "food-1",
        name = "Phở Ngon",
        nameAscii = "pho ngon",
        category = "food",
        point = GeoPoint(FOOD_LAT, FOOD_LON)
    )
    private val dataSource = FakeOfflinePoiDataSource(listOf(poiCoffee, poiFood))
    private val recentDao = FakeRecentSearchDao()
    private val voiceRecognizer = FakeVoiceSearchRecognizer()
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val repository = MultiProvincePoiRepository(
            poiSourcesProvider = { listOf(dataSource) },
            overlaySourcesProvider = { emptyList() }
        )
        viewModel = SearchViewModel(OfflineSearchService(repository), recentDao, voiceRecognizer)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun voicePartialAndFinalUpdateInputAndEndTurnsOffMic() {
        viewModel.onQueryChanged("old query")
        viewModel.startVoiceSearch()
        assertTrue(viewModel.uiState.value.voiceSearch.isListening)

        voiceRecognizer.emit(VoiceRecognitionState.PartialResult("49 duong"))
        assertEquals("49 duong", viewModel.uiState.value.query)
        assertTrue(viewModel.uiState.value.voiceSearch.isListening)

        voiceRecognizer.emit(VoiceRecognitionState.Processing("49 duong"))
        assertFalse(viewModel.uiState.value.voiceSearch.isListening)

        voiceRecognizer.emit(VoiceRecognitionState.FinalResult("49 duong so 9"))
        assertEquals("49 duong so 9", viewModel.uiState.value.query)
        assertFalse(viewModel.uiState.value.voiceSearch.isListening)
    }

    @Test
    fun stoppingOrReceivingEmptySpeechKeepsTheLastQuery() {
        viewModel.onQueryChanged("old query")
        viewModel.startVoiceSearch()
        voiceRecognizer.emit(VoiceRecognitionState.FinalResult(" "))
        assertEquals("old query", viewModel.uiState.value.query)
        assertFalse(viewModel.uiState.value.voiceSearch.isListening)

        viewModel.startVoiceSearch()
        voiceRecognizer.emit(VoiceRecognitionState.PartialResult("49 duong"))
        viewModel.cancelVoiceSearch()
        voiceRecognizer.emit(VoiceRecognitionState.FinalResult("late result"))
        assertEquals("49 duong", viewModel.uiState.value.query)
        assertFalse(viewModel.uiState.value.voiceSearch.isListening)
    }

    @Test
    fun dismissMapResultsClearsBothSheetAndSearchTabButKeepsRecent() = runTest {
        viewModel.submitOnMap("ca phe")
        awaitMapResults("ca phe")
        viewModel.search("pho")
        awaitSearchResults()
        viewModel.startVoiceSearch()
        val sessionBeforeDismiss = viewModel.uiState.value.mapResultsSessionId

        viewModel.dismissMapResults()
        val state = viewModel.uiState.value

        assertEquals("", state.query)
        assertFalse(state.isLoading)
        assertFalse(state.isError)
        assertTrue(state.results.isEmpty())
        assertTrue(state.suggestions.isEmpty())
        assertEquals(VoiceSearchStatus.IDLE, state.voiceSearch.status)
        assertTrue(state.viewportResults.isEmpty())
        assertFalse(state.showingMapResults)
        assertFalse(state.isViewportSearchLoading)
        assertNull(state.mapQuery)
        assertFalse(state.mapError)
        assertFalse(state.fitResults)
        assertFalse(state.shouldShowSearchThisArea)
        assertTrue(state.mapResultsSessionId > sessionBeforeDismiss)
        assertEquals(listOf("ca phe"), state.recentSearches)
        assertTrue(voiceRecognizer.cancelCount > 0)
    }

    @Test
    fun submitOnMapReplacesOldResultsWithNewSessionAndFitFlag() = runTest {
        assertTrue(viewModel.submitOnMap("ca phe"))
        awaitMapResults("ca phe")
        val firstSession = viewModel.uiState.value.mapResultsSessionId
        assertEquals(listOf(poiCoffee), viewModel.uiState.value.viewportResults)

        viewModel.search("ca phe")
        awaitSearchResults()
        viewModel.startVoiceSearch()
        assertTrue(viewModel.submitOnMap("pho"))
        awaitMapResults("pho")
        val state = viewModel.uiState.value

        assertTrue(state.mapResultsSessionId > firstSession)
        assertEquals("pho", state.query)
        assertEquals("pho", state.mapQuery)
        assertTrue(state.results.isEmpty())
        assertTrue(state.suggestions.isEmpty())
        assertEquals(VoiceSearchStatus.IDLE, state.voiceSearch.status)
        assertTrue(state.showingMapResults)
        assertTrue(state.fitResults)
        assertEquals(listOf(poiFood), state.viewportResults)
        assertEquals(listOf("pho", "ca phe"), state.recentSearches)
    }

    @Test
    fun clearMapResultsAndClearSearchInputDiscardStaleSheetAndQuery() = runTest {
        viewModel.submitOnMap("ca phe")
        awaitMapResults("ca phe")
        viewModel.search("pho")
        awaitSearchResults()
        viewModel.startVoiceSearch()
        val previousSession = viewModel.uiState.value.mapResultsSessionId

        viewModel.clearMapResults()
        viewModel.clearSearchInput()
        val state = viewModel.uiState.value

        assertTrue(state.mapResultsSessionId > previousSession)
        assertFalse(state.showingMapResults)
        assertTrue(state.viewportResults.isEmpty())
        assertNull(state.mapQuery)
        assertFalse(state.fitResults)
        assertFalse(state.shouldShowSearchThisArea)
        assertEquals("", state.query)
        assertTrue(state.results.isEmpty())
        assertTrue(state.suggestions.isEmpty())
        assertEquals(VoiceSearchStatus.IDLE, state.voiceSearch.status)
        assertEquals(listOf("ca phe"), state.recentSearches)
    }

    @Test
    fun consumeFitResultsTurnsOffFitFlagWithoutHidingResults() = runTest {
        viewModel.submitOnMap("ca phe")
        awaitMapResults("ca phe")
        assertTrue(viewModel.uiState.value.fitResults)

        viewModel.consumeFitResults()
        val state = viewModel.uiState.value

        assertFalse(state.fitResults)
        assertTrue(state.showingMapResults)
        assertEquals(listOf(poiCoffee), state.viewportResults)
    }

    @Test
    fun restoreMapResultsWorksOnlyBeforeDismiss() = runTest {
        viewModel.submitOnMap("ca phe")
        awaitMapResults("ca phe")
        assertTrue(viewModel.suspendMapResultsForPoi())
        assertFalse(viewModel.uiState.value.showingMapResults)

        viewModel.restoreMapResultsAfterPoi()
        assertTrue(viewModel.uiState.value.showingMapResults)

        viewModel.dismissMapResults()
        viewModel.restoreMapResultsAfterPoi()
        assertFalse(viewModel.uiState.value.showingMapResults)
        assertTrue(viewModel.uiState.value.viewportResults.isEmpty())
    }

    @Test
    fun searchThisAreaStartsNewSessionAndReplacesOldResults() = runTest {
        viewModel.submitOnMap("ca phe")
        awaitMapResults("ca phe")
        val initialSession = viewModel.uiState.value.mapResultsSessionId
        viewModel.onViewportChanged(TEST_BOUNDS)

        viewModel.searchThisArea(SearchCategoryId.FOOD)
        awaitMapResults()
        val state = viewModel.uiState.value

        assertTrue(state.mapResultsSessionId > initialSession)
        assertNull(state.mapQuery)
        assertFalse(state.fitResults)
        assertTrue(state.showingMapResults)
        assertEquals(listOf(poiFood), state.viewportResults)
    }

    @Test
    fun updateUserLocationPrioritizesCloserMatchingPoi() = runTest {
        val farCafe = PoiItem(
            poiKey = "coffee-far",
            name = "Cà phê Xa",
            nameAscii = "ca phe xa",
            category = "coffee",
            point = GeoPoint(FAR_COFFEE_LAT, FAR_COFFEE_LON)
        )
        val localSource = FakeOfflinePoiDataSource(listOf(farCafe, poiCoffee))
        val repository = MultiProvincePoiRepository(
            poiSourcesProvider = { listOf(localSource) },
            overlaySourcesProvider = { emptyList() }
        )
        val vm = SearchViewModel(OfflineSearchService(repository), recentDao, voiceRecognizer)
        vm.updateUserLocation(GeoPoint(COFFEE_LAT, COFFEE_LON))

        vm.search("ca phe")
        vm.uiState.first { !it.isLoading }

        assertEquals(poiCoffee.poiKey, vm.uiState.value.results.first().poi.poiKey)
    }

    private suspend fun awaitMapResults(expectedRecent: String? = null) {
        viewModel.uiState.first {
            val recentReady = expectedRecent == null || it.recentSearches.firstOrNull() == expectedRecent
            !it.isViewportSearchLoading && recentReady
        }
    }

    private suspend fun awaitSearchResults() {
        viewModel.uiState.first { !it.isLoading }
    }

    private class FakeOfflinePoiDataSource(private val pois: List<PoiItem>) : OfflinePoiDataSource {
        override fun isAvailable(): Boolean = true

        override fun searchByFts(query: String, limit: Int): List<PoiItem> = pois
            .filter { it.nameAscii.contains(query, ignoreCase = true) }
            .take(limit)

        override fun queryInBounds(bounds: GeoBounds, category: String?, limit: Int): List<PoiItem> = pois
            .filter { poi ->
                bounds.contains(poi.point) && (category == null || poi.category.equals(category, ignoreCase = true))
            }.take(limit)

        override fun getPoiById(poiKey: String): PoiItem? = pois.firstOrNull { it.poiKey == poiKey }

        override fun findStreets(prefix: String, limit: Int): List<String> = emptyList()

        override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> = emptyList()

        override fun close() = Unit
    }

    private class FakeRecentSearchDao : RecentSearchDao {
        private val items = MutableStateFlow<List<RecentSearchEntity>>(emptyList())

        override suspend fun upsert(item: RecentSearchEntity) {
            items.update { current -> listOf(item) + current.filterNot { it.queryKey == item.queryKey } }
        }

        override fun observeRecent(limit: Int): Flow<List<RecentSearchEntity>> = items.map { it.take(limit) }

        override suspend fun clearAll() {
            items.value = emptyList()
        }

        override suspend fun getUnsynced(): List<RecentSearchEntity> = emptyList()

        override suspend fun markSynced(keys: List<String>) = Unit
    }

    private class FakeVoiceSearchRecognizer : VoiceSearchRecognizer {
        private val mutableState = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
        override val state: StateFlow<VoiceRecognitionState> = mutableState.asStateFlow()
        var cancelCount: Int = 0
            private set

        override fun isAvailable(): Boolean = true

        override fun startListening(preferOffline: Boolean) {
            mutableState.value = VoiceRecognitionState.Listening
        }

        fun emit(state: VoiceRecognitionState) {
            mutableState.value = state
        }

        override fun stopListening() = Unit

        override fun cancel() {
            cancelCount++
            mutableState.value = VoiceRecognitionState.Idle
        }

        override fun destroy() = Unit
    }

    private companion object {
        const val COFFEE_LAT = 10.77
        const val COFFEE_LON = 106.69
        const val FAR_COFFEE_LAT = 10.95
        const val FAR_COFFEE_LON = 106.85
        const val FOOD_LAT = 10.78
        const val FOOD_LON = 106.70
        const val BOUNDS_MIN_LAT = 10.76
        const val BOUNDS_MAX_LAT = 10.79
        const val BOUNDS_MIN_LON = 106.68
        const val BOUNDS_MAX_LON = 106.71
        val TEST_BOUNDS = GeoBounds(
            minLat = BOUNDS_MIN_LAT,
            maxLat = BOUNDS_MAX_LAT,
            minLon = BOUNDS_MIN_LON,
            maxLon = BOUNDS_MAX_LON
        )
    }
}
