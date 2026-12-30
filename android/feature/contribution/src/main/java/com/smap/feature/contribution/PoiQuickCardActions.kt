@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedPlaceLabel
import dev.chrisbanes.haze.HazeState

data class PoiQuickCardActions(
    val onClose: () -> Unit,
    val onSavePlace: (SavedPlaceLabel, String) -> Unit,
    val onRemoveSavedPlace: () -> Unit,
    val onCopyCoordinates: (String) -> Unit,
    val onEdit: () -> Unit,
    val onDirections: () -> Unit,
    val onDrawRoute: () -> Unit,
    val onShare: () -> Unit,
    val onCall: (String) -> Unit
)

@Composable
internal fun PoiCoordinatesBar(poi: PoiItem, actions: PoiQuickCardActions, hazeState: HazeState?) {
    val coordinateText = stringResource(R.string.poi_quick_coordinates_format, poi.point.lat, poi.point.lon)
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
        SMapButton(
            text = stringResource(R.string.poi_quick_copy_coordinates),
            onClick = { actions.onCopyCoordinates("${poi.point.lat},${poi.point.lon}") },
            variant = SMapButtonVariant.Text,
            compact = true
        )
        IconButton(onClick = actions.onShare) {
            Icon(
                Icons.Default.Share,
                contentDescription = stringResource(R.string.poi_quick_share),
                tint = SMapTheme.colors.primary
            )
        }
    }
}

@Composable
internal fun PoiQuickCardRouteActions(state: PoiQuickCardState, actions: PoiQuickCardActions, hazeState: HazeState?) {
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

@Composable
private fun PoiActionPill(
    modifier: Modifier,
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    hazeState: HazeState?
) {
    LiquidGlassPill(modifier = modifier, hazeState = hazeState) {
        SMapButton(
            text = text,
            onClick = onClick,
            variant = SMapButtonVariant.Text,
            icon = icon,
            compact = true
        )
    }
}
