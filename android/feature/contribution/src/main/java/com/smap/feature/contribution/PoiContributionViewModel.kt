package com.smap.feature.contribution

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType as DomainPoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PoiContributionUiState(
    val selected: PoiItem? = null,
    val draft: PoiContributionDraft? = null,
    val isSaving: Boolean = false,
    val error: Int? = null,
    val saved: PoiItem? = null
)

@HiltViewModel
class PoiContributionViewModel @Inject constructor(
    private val repository: PoiContributionRepository
) : ViewModel() {
    private val state = MutableStateFlow(PoiContributionUiState())
    val uiState = state.asStateFlow()

    fun select(poi: PoiItem?) {
        if (!state.value.isSaving) state.update { it.copy(selected = poi, draft = null, error = null) }
    }

    fun create(point: GeoPoint) {
        state.update { it.copy(selected = null, draft = PoiContributionDraft(point = point), error = null) }
    }

    fun edit(poi: PoiItem) {
        val draft = PoiContributionDraft(
            poi.name, poi.category, poi.address, poi.houseNumber, poi.street,
            poi.phone, poi.openingHours, poi.note, poi.point
        )
        state.update { it.copy(selected = poi, draft = draft, error = null) }
    }

    fun save(draft: PoiContributionDraft) {
        val current = state.value
        if (current.isSaving || current.draft == null) return
        val error = validatePoiContributionForm(draft.name, draft.point.lat, draft.point.lon)
        if (error != null) return
        state.value = current.copy(isSaving = true, error = null)
        viewModelScope.launch {
            try {
                val contribution = draft.toContribution(current.selected?.poiKey)
                repository.saveContribution(contribution)
                val poi = PoiContributionOverlayHelper.applyOverlay(emptyList(), listOf(contribution)).single()
                state.value = PoiContributionUiState(selected = poi, saved = poi)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = current.copy(error = R.string.poi_form_save_failed)
            }
        }
    }

    fun observeIsFavorite(key: String) = repository.observeIsFavorite(key)

    fun toggleFavorite(poi: PoiItem) {
        viewModelScope.launch {
            try {
                repository.toggleFavorite(poi)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.update { if (it.selected == poi) it.copy(error = R.string.poi_favorite_failed) else it }
            }
        }
    }
}

private const val LOCAL_PREFIX = "local:"

private fun PoiContributionDraft.toContribution(key: String?): PoiContribution {
    // A local CREATE must keep its client ID when edited, even after an app restart.
    val localId = key?.takeIf { it.startsWith(LOCAL_PREFIX) }?.removePrefix(LOCAL_PREFIX)
    val target = key?.takeIf { localId == null }
    return PoiContribution(
        clientId = localId ?: UUID.randomUUID().toString(),
        actionType = if (target == null) DomainPoiActionType.CREATE else DomainPoiActionType.UPDATE,
        targetPoiKey = target,
        name = name.trim(),
        point = point,
        category = category,
        address = address.trim(),
        street = street.trim(),
        houseNumber = houseNumber.trim(),
        phone = phone.trim(),
        openingHours = openingHours.trim(),
        note = note.trim()
    )
}
