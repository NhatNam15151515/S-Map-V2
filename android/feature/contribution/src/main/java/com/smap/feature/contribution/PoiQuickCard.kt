@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import dev.chrisbanes.haze.HazeState

data class PoiQuickCardState(
    val poi: PoiItem,
    val isFavorite: Boolean = false,
    val isLocalUpdate: Boolean = false,
    val isDroppedPin: Boolean = false,
    val distanceAndEta: String? = null,
    val note: String = "",
    val error: Int? = null,
    val directionsLabelRes: Int = R.string.poi_quick_directions
)

data class PoiQuickCardActions(
    val onClose: () -> Unit,
    val onToggleFavorite: () -> Unit,
    val onCopyCoordinates: (String) -> Unit,
    val onEdit: () -> Unit,
    val onDirections: () -> Unit,
    val onDrawRoute: () -> Unit
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PoiQuickCard(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    LiquidGlassBottomSheet(
        onDismissRequest = actions.onClose,
        modifier = modifier,
        hazeState = hazeState
    ) {
        PoiQuickCardContent(state, actions, hazeState)
    }
}

@Composable
@Suppress("LongMethod")
private fun PoiQuickCardContent(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
    hazeState: HazeState? = null
) {
    val poi = state.poi
    val coordinateText = stringResource(R.string.poi_quick_coordinates_format, poi.point.lat, poi.point.lon)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        PoiQuickCardHeader(state, actions, hazeState)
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
        state.distanceAndEta?.let { PoiDetailRow(Icons.Default.Directions, it) }
        poi.phone.takeIf(String::isNotBlank)?.let {
            PoiDetailRow(
                Icons.Default.Phone,
                stringResource(R.string.poi_quick_phone_value, stringResource(R.string.poi_quick_phone), it)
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
        LiquidGlassPill(
            modifier = Modifier.fillMaxWidth(),
            hazeState = hazeState
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = SMapTheme.colors.primary)
            Text(
                text = coordinateText,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = SMapTheme.spacing.xs),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            androidx.compose.material3.TextButton(
                onClick = { actions.onCopyCoordinates("${poi.point.lat},${poi.point.lon}") }
            ) {
                Text(stringResource(R.string.poi_quick_copy_coordinates))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
            PoiActionPill(
                modifier = Modifier.fillMaxWidth(),
                text = stringResource(if (state.isDroppedPin) R.string.poi_quick_add else R.string.poi_quick_edit),
                icon = if (state.isDroppedPin) Icons.Default.AddLocationAlt else Icons.Default.EditLocationAlt,
                onClick = actions.onEdit,
                hazeState = hazeState
            )
            PoiActionPill(
                modifier = Modifier.fillMaxWidth(),
                text = stringResource(state.directionsLabelRes),
                icon = Icons.Default.Directions,
                onClick = actions.onDirections,
                hazeState = hazeState
            )
            PoiActionPill(
                modifier = Modifier.fillMaxWidth(),
                text = stringResource(R.string.poi_quick_route),
                icon = Icons.Default.Route,
                onClick = actions.onDrawRoute,
                hazeState = hazeState
            )
        }
    }
}

@Composable
private fun PoiQuickCardHeader(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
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
            onClick = actions.onToggleFavorite,
            contentDescription = stringResource(
                if (state.isFavorite) R.string.poi_quick_unfavorite else R.string.poi_quick_favorite
            ),
            icon = if (state.isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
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
    Text(
        text = label,
        modifier = Modifier
            .background(SMapTheme.colors.surface, SMapTheme.radius.pill)
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs),
        color = if (nearest) SMapTheme.colors.danger else SMapTheme.colors.primary,
        style = SMapTheme.typography.label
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
private fun PoiDetailRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = SMapTheme.colors.mutedContent)
        Text(text, color = SMapTheme.colors.content, style = SMapTheme.typography.body)
    }
}

@Composable
private fun PoiActionPill(
    modifier: Modifier,
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    hazeState: HazeState?
) {
    LiquidGlassPill(modifier = modifier, hazeState = hazeState) {
        androidx.compose.material3.TextButton(onClick = onClick) {
            Icon(icon, contentDescription = null, tint = SMapTheme.colors.primary)
            Text(text, color = SMapTheme.colors.content, style = SMapTheme.typography.label)
        }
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
                actions = PoiQuickCardActions({}, {}, {}, {}, {}, {})
            )
        }
    }
}

private const val PREVIEW_LATITUDE = 10.7765
private const val PREVIEW_LONGITUDE = 106.7012
