@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.contribution

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList", "LongMethod")
fun PoiContributionRoute(
    viewModel: PoiContributionViewModel,
    location: GeoPoint?,
    onDirections: (PoiItem) -> Unit,
    onDrawRoute: (PoiItem) -> Unit,
    directionsLabelRes: Int = R.string.poi_quick_directions,
    isPickingLocation: Boolean = false,
    onChangeLocation: (PoiContributionDraft) -> Unit = {},
    hazeState: HazeState? = null
) {
    val state by viewModel.uiState.collectAsState()
    val poi = state.selected
    val draft = state.draft
    if (draft != null && !isPickingLocation) {
        PoiContributionSheet(
            action = if (poi == null) PoiContributionAction.CREATE else PoiContributionAction.EDIT,
            initialDraft = draft,
            streetOptions = state.streetOptions,
            alleyOptions = state.alleyOptions,
            onStreetQueryChange = viewModel::loadStreetOptions,
            onChangeLocation = onChangeLocation,
            onDismiss = { viewModel.select(poi) },
            onSubmit = viewModel::save,
            isSaving = state.isSaving,
            errorMessage = state.error?.let { stringResource(it) },
            hazeState = hazeState
        )
    } else if (poi != null && draft == null) {
        val context = LocalContext.current
        val favorite = remember(poi.poiKey) { viewModel.observeIsFavorite(poi.poiKey) }
        val isFavorite by favorite.collectAsState(initial = false)
        val distance = location?.let { MapGeometryUtils.haversineMeters(it, poi.point) }
        val titleFallback = if (poi.street.isNotBlank()) {
            stringResource(R.string.poi_near_street, poi.street)
        } else {
            stringResource(R.string.poi_dropped_pin_title)
        }
        val actionPoi = if (state.isDroppedPin && poi.name.isBlank()) {
            poi.copy(name = titleFallback, address = poi.address.ifBlank { poi.street })
        } else {
            poi
        }
        PoiQuickCard(
            state = PoiQuickCardState(
                poi = poi,
                isFavorite = isFavorite,
                isLocalUpdate = poi.isCommunityOverlay,
                isDroppedPin = state.isDroppedPin,
                distanceAndEta = distance?.let { stringResource(R.string.poi_distance, it) },
                note = poi.note,
                error = state.error,
                directionsLabelRes = directionsLabelRes
            ),
            hazeState = hazeState,
            actions = PoiQuickCardActions(
                onClose = { viewModel.select(null) },
                onToggleFavorite = { viewModel.toggleFavorite(actionPoi) },
                onCopyCoordinates = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(null, it))
                    Toast.makeText(context, R.string.poi_coordinates_copied, Toast.LENGTH_SHORT).show()
                },
                onEdit = {
                    if (state.isDroppedPin) viewModel.createFromDroppedPin(poi) else viewModel.edit(poi)
                },
                onDirections = { onDirections(actionPoi) },
                onDrawRoute = { onDrawRoute(actionPoi) }
            )
        )
    }
}
