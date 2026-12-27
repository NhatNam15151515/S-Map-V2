package com.smap.feature.contribution

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.ClickedPlaceCache
import com.smap.core.data.poi.MapPointAddressSuggestions
import com.smap.core.data.poi.MapPointResolver
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.poi.ResolvedMapPoint
import com.smap.core.data.poi.splitVietnameseStreet
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiActionType as DomainPoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.sync.AuthSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PoiContributionUiState(
    val selected: PoiItem? = null,
    val isDroppedPin: Boolean = false,
    val draft: PoiContributionDraft? = null,
    val isSaving: Boolean = false,
    val error: Int? = null,
    val saved: PoiItem? = null,
    val streetOptions: List<String> = emptyList(),
    val alleyOptions: List<String> = listOf("")
)

@HiltViewModel
class PoiContributionViewModel @Inject constructor(
    private val repository: PoiContributionRepository,
    internal val pointResolver: MapPointResolver,
    private val authSyncManager: AuthSyncManager? = null,
    private val clickedPlaceCache: ClickedPlaceCache? = null
) : ViewModel() {
    internal val state = MutableStateFlow(PoiContributionUiState())
    val uiState = state.asStateFlow()
    private var resolveJob: Job? = null
    private var addressSuggestionJob: Job? = null

    fun select(poi: PoiItem?) {
        resolveJob?.cancel()
        if (!state.value.isSaving) {
            val isBlankDroppedPin = poi != null && poi.poiKey.startsWith(DROPPED_PIN_PREFIX)
            state.update {
                it.copy(selected = poi, isDroppedPin = isBlankDroppedPin, draft = null, error = null)
            }
            if (poi != null && !isBlankDroppedPin) {
                viewModelScope.launch { clickedPlaceCache?.recordClick(poi) }
            }
        }
    }

    fun selectMapPoint(
        point: GeoPoint,
        renderedHint: MapFeatureHint? = null,
        preferredProvinceCode: String? = null
    ) {
        if (state.value.isSaving) return
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            val resolved = pointResolver.resolve(point, renderedHint, preferredProvinceCode)
            when (resolved) {
                is ResolvedMapPoint.ExistingPlace -> {
                    state.update {
                        it.copy(selected = resolved.poi, isDroppedPin = false, draft = null, error = null)
                    }
                    clickedPlaceCache?.recordClick(resolved.poi)
                }
                is ResolvedMapPoint.DroppedPin -> {
                    val dropped = PoiItem(
                        poiKey = droppedPinKey(resolved.point),
                        name = "",
                        nameAscii = "",
                        point = resolved.point,
                        street = resolved.nearbyStreet
                    )
                    state.update {
                        it.copy(selected = dropped, isDroppedPin = true, draft = null, error = null)
                    }
                }
            }
        }
    }

    fun createFromDroppedPin(poi: PoiItem) {
        resolveJob?.cancel()
        state.update {
            it.copy(
                selected = null,
                isDroppedPin = false,
                draft = PoiContributionDraft(
                    alley = splitVietnameseStreet(poi.street).alley,
                    street = splitVietnameseStreet(poi.street).street,
                    point = poi.point,
                    houseNumber = if (poi.isAddressPin) poi.houseNumber else "",
                    address = if (poi.isAddressPin) poi.address else ""
                ),
                error = null
            )
        }
        addressSuggestionJob = viewModelScope.launchAddressSuggestions(
            addressSuggestionJob,
            state,
            pointResolver,
            poi.point
        )
    }

    fun create(point: GeoPoint, preferredProvinceCode: String? = null) {
        resolveJob?.cancel()
        state.update {
            it.copy(selected = null, isDroppedPin = false, draft = PoiContributionDraft(point = point), error = null)
        }
        addressSuggestionJob = viewModelScope.launchAddressSuggestions(
            addressSuggestionJob,
            state,
            pointResolver,
            point,
            preferredProvinceCode
        )
    }

    fun edit(poi: PoiItem) {
        resolveJob?.cancel()
        val addressParts = splitVietnameseStreet(poi.street)
        val draft = PoiContributionDraft(
            name = poi.name,
            category = poi.category,
            address = poi.address,
            houseNumber = poi.houseNumber,
            alley = addressParts.alley,
            street = addressParts.street,
            phone = poi.phone,
            openingHours = poi.openingHours,
            note = poi.note,
            point = poi.point
        )
        state.update { it.copy(selected = poi, isDroppedPin = false, draft = draft, error = null) }
        addressSuggestionJob = viewModelScope.launchAddressSuggestions(
            addressSuggestionJob,
            state,
            pointResolver,
            poi.point
        )
    }

    fun updateDraft(draft: PoiContributionDraft) {
        state.update { it.copy(draft = draft) }
    }

    fun updateDraftPoint(point: GeoPoint, preferredProvinceCode: String? = null) {
        state.update { current ->
            current.copy(draft = current.draft?.copy(point = point, alley = "", street = ""))
        }
        addressSuggestionJob = viewModelScope.launchAddressSuggestions(
            addressSuggestionJob,
            state,
            pointResolver,
            point,
            preferredProvinceCode
        )
    }

    fun save(draft: PoiContributionDraft) {
        val current = state.value
        if (current.isSaving || current.draft == null) return
        val error = validatePoiContributionForm(draft.point.lat, draft.point.lon)
        if (error != null) return
        state.value = current.copy(isSaving = true, error = null)
        viewModelScope.launch {
            try {
                val contribution = draft.toContribution(current.selected?.poiKey)
                repository.saveContribution(contribution)
                authSyncManager?.enqueueBackgroundSync()
                val poi = PoiContributionOverlayHelper.applyOverlay(emptyList(), listOf(contribution)).single()
                state.value = PoiContributionUiState(selected = poi, isDroppedPin = false, saved = poi)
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
                authSyncManager?.enqueueBackgroundSync()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.update {
                    if (it.selected?.poiKey == poi.poiKey) it.copy(error = R.string.poi_favorite_failed) else it
                }
            }
        }
    }
}

suspend fun PoiContributionViewModel.resolvePointLabel(
    point: GeoPoint,
    preferredProvinceCode: String? = null
): String? = pointResolver.resolveDisplayLabel(point, preferredProvinceCode)

internal fun PoiContributionViewModel.loadStreetOptions(prefix: String = "", point: GeoPoint? = null) {
    viewModelScope.launch {
        val streets = runCatching { pointResolver.suggestStreets(prefix, point) }.getOrDefault(emptyList())
        state.update { current ->
            val draft = current.draft
            val nearestStreet = streets.firstOrNull().orEmpty()
            current.copy(
                streetOptions = streets,
                draft = if (prefix.isBlank() && draft?.street?.isBlank() == true && nearestStreet.isNotBlank()) {
                    requireNotNull(draft).copy(street = nearestStreet)
                } else {
                    draft
                }
            )
        }
    }
}

private fun CoroutineScope.launchAddressSuggestions(
    previousJob: Job?,
    state: MutableStateFlow<PoiContributionUiState>,
    pointResolver: MapPointResolver,
    point: GeoPoint,
    preferredProvinceCode: String? = null
): Job {
    previousJob?.cancel()
    return launch {
        val suggestions = runCatching {
            pointResolver.suggestAddress(point, preferredProvinceCode)
        }.getOrDefault(MapPointAddressSuggestions())
        state.update { current ->
            val draft = current.draft ?: return@update current
            current.copy(
                draft = draft.copy(
                    alley = suggestions.primaryAlley.ifBlank { draft.alley },
                    street = suggestions.primaryStreet.ifBlank { draft.street }
                ),
                alleyOptions = suggestions.alleyOptions,
                streetOptions = suggestions.streetOptions
            )
        }
    }
}

private fun composePoiAddress(houseNumber: String, alley: String, street: String): String = listOf(
    houseNumber.trim(),
    alley.trim(),
    street.trim()
).filter(String::isNotBlank).joinToString(" ")

private const val LOCAL_PREFIX = "local:"
private const val DROPPED_PIN_PREFIX = "pin:"
private const val DROPPED_PIN_COORD_FORMAT = "%.5f,%.5f"

private fun droppedPinKey(point: GeoPoint): String {
    val coords = String.format(Locale.US, DROPPED_PIN_COORD_FORMAT, point.lat, point.lon)
    return "$DROPPED_PIN_PREFIX$coords"
}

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
        address = composePoiAddress(houseNumber, alley, street),
        street = street.trim(),
        houseNumber = houseNumber.trim(),
        phone = phone.trim(),
        openingHours = openingHours.trim(),
        note = note.trim()
    )
}
