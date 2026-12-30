@file:Suppress("ktlint:standard:function-naming", "MatchingDeclarationName")

package com.smap.feature.contribution

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.component.SMapBadgeTone
import com.smap.core.designsystem.component.SMapStatusBadge
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel
import dev.chrisbanes.haze.HazeState

data class PoiQuickCardState(
    val poi: PoiItem,
    val savedPlace: SavedMapPlace? = null,
    val isLocalUpdate: Boolean = false,
    val isDroppedPin: Boolean = false,
    val distanceAndEta: String? = null,
    val note: String = "",
    val error: Int? = null,
    val directionsLabelRes: Int = R.string.poi_quick_directions,
    val preferredSaveLabel: SavedPlaceLabel? = null
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PoiQuickCard(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    var pickingList by rememberSaveable(state.poi.poiKey, state.preferredSaveLabel) {
        mutableStateOf(state.preferredSaveLabel != null)
    }
    var pickerPreference by rememberSaveable(state.poi.poiKey, state.preferredSaveLabel) {
        mutableStateOf(state.preferredSaveLabel)
    }
    LiquidGlassBottomSheet(
        onDismissRequest = actions.onClose,
        modifier = modifier,
        hazeState = hazeState
    ) {
        if (pickingList) {
            SavedPlacePicker(
                state.copy(preferredSaveLabel = pickerPreference),
                actions,
                onClose = {
                    pickingList = false
                    pickerPreference = null
                },
                hazeState = hazeState
            )
        } else {
            PoiQuickCardContent(state, actions, { pickingList = true }, hazeState)
        }
    }
}

@Composable
private fun PoiQuickCardContent(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
    onOpenSavePicker: () -> Unit,
    hazeState: HazeState? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        PoiQuickCardHeader(state, actions, onOpenSavePicker, hazeState)
        state.error?.let { Text(stringResource(it), color = SMapTheme.colors.danger) }
        if (state.isLocalUpdate) {
            LiquidGlassPill(hazeState = hazeState) {
                Text(
                    text = stringResource(R.string.poi_quick_local_update),
                    color = SMapTheme.colors.primary,
                    style = SMapTheme.typography.label
                )
            }
        }
        PoiQuickCardAddressBlock(state)
        PoiQuickCardDetails(state, actions.onCall)
        state.savedPlace?.let { SavedPlaceDetails(it) }
        PoiCoordinatesBar(state.poi, actions, hazeState)
        PoiQuickCardRouteActions(state, actions, hazeState)
    }
}

@Composable
private fun PoiQuickCardDetails(state: PoiQuickCardState, onCall: (String) -> Unit) {
    val poi = state.poi
    state.distanceAndEta?.let { PoiDetailRow(Icons.Default.Directions, it) }
    poi.phone.takeIf(String::isNotBlank)?.let {
        PoiDetailRow(
            Icons.Default.Phone,
            stringResource(R.string.poi_quick_phone_value, stringResource(R.string.poi_quick_phone), it),
            modifier = Modifier.fillMaxWidth().heightIn(min = SMapTheme.spacing.iconButtonSize)
                .clickable(
                    onClickLabel = stringResource(R.string.poi_quick_call),
                    role = Role.Button,
                    onClick = { onCall(it) }
                )
        )
    }
    poi.openingHours.takeIf(String::isNotBlank)?.let {
        PoiDetailRow(
            Icons.Default.LocationOn,
            stringResource(R.string.poi_quick_hours_value, stringResource(R.string.poi_quick_opening_hours), it)
        )
    }
    state.note.takeIf(String::isNotBlank)?.let {
        Text(
            text = stringResource(R.string.poi_quick_note_value, stringResource(R.string.poi_quick_note), it),
            color = SMapTheme.colors.content,
            style = SMapTheme.typography.body
        )
    }
}

@Composable
private fun PoiQuickCardHeader(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
    onOpenSavePicker: () -> Unit,
    hazeState: HazeState?
) {
    val poi = state.poi
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        Column(modifier = Modifier.weight(1f)) {
            val displayTitle = if (state.isDroppedPin && poi.name.isBlank()) {
                stringResource(R.string.poi_dropped_pin_title)
            } else {
                poi.name
            }
            Text(displayTitle, color = SMapTheme.colors.content, style = SMapTheme.typography.title)
            if (poi.confidence != AddressConfidence.EXACT) {
                AddressEstimateBadge(poi)
            }
            if (poi.category.isNotBlank()) {
                Text(
                    stringResource(
                        PoiCategory.options.firstOrNull { it.key == poi.category }?.label
                            ?: R.string.poi_category_other
                    ),
                    color = SMapTheme.colors.mutedContent,
                    style = SMapTheme.typography.label
                )
            }
        }
        LiquidGlassIconButton(
            onClick = onOpenSavePicker,
            contentDescription = stringResource(R.string.saved_place_picker_title),
            icon = if (state.savedPlace != null) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
            hazeState = hazeState
        )
        LiquidGlassIconButton(
            onClick = actions.onClose,
            contentDescription = stringResource(R.string.poi_quick_close),
            icon = Icons.Default.Close,
            hazeState = hazeState
        )
    }
}

@Composable
private fun AddressEstimateBadge(poi: PoiItem) {
    val nearest = poi.confidence == AddressConfidence.NEAREST_ANCHOR
    val label = when (poi.confidence) {
        AddressConfidence.STREET_ONLY -> stringResource(R.string.contribution_street_only)
        AddressConfidence.NEARBY_ADDRESS -> stringResource(R.string.contribution_nearby_address)
        AddressConfidence.NEAREST_ANCHOR ->
            stringResource(R.string.contribution_nearest_anchor, poi.nearestHouseNumber.orEmpty(), poi.street)
        else -> stringResource(R.string.contribution_interpolated)
    }
    SMapStatusBadge(
        text = label,
        tone = if (nearest) SMapBadgeTone.Danger else SMapBadgeTone.Info
    )
}

@Composable
private fun PoiQuickCardAddressBlock(state: PoiQuickCardState) {
    val poi = state.poi
    if (state.isDroppedPin && poi.address.isBlank() && poi.street.isNotBlank()) {
        PoiDetailRow(Icons.Default.LocationOn, stringResource(R.string.poi_near_street, poi.street))
    } else {
        poi.address.takeIf(String::isNotBlank)?.let {
            PoiDetailRow(Icons.Default.LocationOn, it)
        }
    }
    if (state.isDroppedPin && !poi.isAddressPin) {
        Text(
            text = stringResource(R.string.poi_no_data_hint),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.label
        )
    }
}

@Composable
private fun PoiDetailRow(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = SMapTheme.colors.mutedContent)
        Text(text, color = SMapTheme.colors.content, style = SMapTheme.typography.body)
    }
}

@Preview(name = "POI quick card")
@Composable
fun PoiQuickCardPreview() {
    SMapTheme(mapOverlay = true) {
        LiquidGlassSurface(tone = LiquidGlassTone.MapOverlay) {
            PoiQuickCardContent(
                state = PoiQuickCardState(
                    poi = PoiItem(
                        poiKey = "preview-place",
                        name = "Quán Cũ",
                        nameAscii = "quan cu",
                        point = GeoPoint(PREVIEW_LATITUDE, PREVIEW_LONGITUDE),
                        category = "food",
                        address = "10 Âu Cơ, TP. Hồ Chí Minh",
                        phone = "0900000000",
                        openingHours = "07:00–22:00"
                    ),
                    note = stringResource(R.string.poi_preview_note)
                ),
                actions = PoiQuickCardActions({}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}),
                onOpenSavePicker = {}
            )
        }
    }
}

private const val PREVIEW_LATITUDE = 10.7765
private const val PREVIEW_LONGITUDE = 106.7012
