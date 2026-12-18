package com.smap.feature.contribution

import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PoiContributionViewModelTest {
    private val repo = TestPlaces()
    private val model = PoiContributionViewModel(repo)
    private val point = GeoPoint(1.0, 1.0)
    private val draft = PoiContributionDraft(name = "Quán Đỏ", note = "Gác", point = point)

    @Before
    fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun cleanup() = Dispatchers.resetMain()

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
    fun failedSaveKeepsEditorAndCanRetry() {
        model.create(point)
        model.save(draft.copy(name = " "))
        assertTrue(repo.rows.isEmpty())
        repo.fail = true
        model.save(draft)
        assertEquals(R.string.poi_form_save_failed, model.uiState.value.error)
        assertFalse(model.uiState.value.isSaving)
        repo.fail = false
        model.save(draft)
        assertEquals(draft.note, model.uiState.value.selected?.note)
    }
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
