@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.designsystem.component.LaneArrowDirection
import com.smap.core.designsystem.component.LaneArrowIcon
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.component.SMapSegmentedTabs
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.LaneDirection
import com.smap.core.domain.navigation.LaneSpecCodec
import com.smap.feature.map.SMapMiniMapCard
import com.smap.feature.map.SMapMiniMapMode
import com.smap.feature.navigation.NavigationSpeedometerViewModel
import com.smap.feature.settings.ContributionMiniMapSpec
import dev.chrisbanes.haze.HazeState
import java.util.Locale

private val SPEED_CHIP_SIZE = 44.dp
private val LANE_BOX_SIZE = 48.dp
private val DIRECTION_CHIP_WIDTH = 44.dp
private val DIRECTION_CHIP_HEIGHT = 36.dp
private const val SPEED_CHIP_BORDER_WIDTH = 1
private const val SELECTED_LANE_BORDER_DP = 2
private const val SELECTED_LANE_BG_ALPHA = 0.10f
private const val LANE_BORDER_ALPHA = 0.35f

@Composable
internal fun ContributionEditDockedSheet(
    session: ContributionMapEditSession,
    callbacks: ContributionMapEditCallbacks,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    LiquidGlassSurface(
        shape = SMapTheme.radius.sheet,
        hazeState = hazeState,
        tone = LiquidGlassTone.Sheet,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.sm)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            when (session) {
                is ContributionMapEditSession.Poi -> PoiEditSheetContent(session, callbacks)
                is ContributionMapEditSession.Speed -> SpeedEditSheetContent(session, callbacks)
                is ContributionMapEditSession.Lane -> LaneEditSheetContent(session, callbacks)
            }
        }
    }
}

@Composable
private fun SheetHeaderRow(title: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = SMapTheme.typography.title,
            fontWeight = FontWeight.SemiBold,
            color = SMapTheme.colors.content
        )
        LiquidGlassIconButton(
            icon = Icons.Default.Close,
            contentDescription = stringResource(R.string.contribution_edit_cancel),
            onClick = onClose
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SheetSaveCancelRow(onCancel: () -> Unit, onSave: () -> Unit) {
    SMapActionRow {
        SMapButton(
            text = stringResource(R.string.contribution_edit_cancel),
            onClick = onCancel,
            variant = SMapButtonVariant.Text
        )
        SMapButton(
            text = stringResource(R.string.contribution_edit_save),
            onClick = onSave,
            variant = SMapButtonVariant.Primary
        )
    }
}

@Composable
private fun PoiEditSheetContent(
    session: ContributionMapEditSession.Poi,
    callbacks: ContributionMapEditCallbacks
) {
    SheetHeaderRow(
        title = stringResource(R.string.contribution_edit_place_title),
        onClose = callbacks.onCancel
    )
    Text(
        text = session.entity.name.ifBlank { session.label },
        style = SMapTheme.typography.body,
        fontWeight = FontWeight.SemiBold,
        color = SMapTheme.colors.content
    )
    Text(
        text = "${session.label} · ${formatEditCoord(session.point)}",
        style = SMapTheme.typography.label,
        color = SMapTheme.colors.mutedContent
    )
    SMapButton(
        text = stringResource(R.string.contribution_edit_details),
        onClick = { callbacks.onEditPlaceDetails(session) },
        variant = SMapButtonVariant.Secondary,
        modifier = Modifier.fillMaxWidth()
    )
    SheetSaveCancelRow(
        onCancel = callbacks.onCancel,
        onSave = { callbacks.onSave(session) }
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SpeedEditSheetContent(
    session: ContributionMapEditSession.Speed,
    callbacks: ContributionMapEditCallbacks
) {
    SheetHeaderRow(
        title = stringResource(R.string.contribution_edit_speed_title),
        onClose = callbacks.onCancel
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        NavigationSpeedometerViewModel.SUPPORTED_SPEED_LIMITS.forEach { limit ->
            val selected = session.speedLimitKmh == limit
            val bg = if (selected) SMapTheme.colors.primary else Color.Transparent
            val textColor = if (selected) Color.White else SMapTheme.colors.content
            Box(
                modifier = Modifier
                    .size(SPEED_CHIP_SIZE)
                    .clip(CircleShape)
                    .background(bg)
                    .border(
                        width = SPEED_CHIP_BORDER_WIDTH.dp,
                        color = if (selected) SMapTheme.colors.primary else SMapTheme.colors.mutedContent,
                        shape = CircleShape
                    )
                    .clickable { callbacks.onUpdateSession(session.copy(speedLimitKmh = limit)) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = limit.toString(),
                    style = SMapTheme.typography.body,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
            }
        }
    }
    VehicleSelectorRow(
        selected = session.vehicleType,
        onSelected = { callbacks.onUpdateSession(session.copy(vehicleType = it)) }
    )
    BridgeToggleRow(
        checked = session.isBridge,
        onCheckedChange = { callbacks.onUpdateSession(session.copy(isBridge = it)) }
    )
    SheetSaveCancelRow(
        onCancel = callbacks.onCancel,
        onSave = { callbacks.onSave(session) }
    )
}

@Composable
private fun LaneEditSheetContent(
    session: ContributionMapEditSession.Lane,
    callbacks: ContributionMapEditCallbacks
) {
    val lanes = remember(session.lanesSpec) { LaneSpecCodec.parseForEditor(session.lanesSpec) }
    var selectedLaneIndex by remember(session.clientId) { mutableIntStateOf(0) }
    val safeIndex = selectedLaneIndex.coerceIn(0, lanes.lastIndex)

    SheetHeaderRow(
        title = stringResource(R.string.contribution_edit_lane_title),
        onClose = callbacks.onCancel
    )
    LaneBoxesRow(
        lanes = lanes,
        selectedIndex = safeIndex,
        onSelect = { selectedLaneIndex = it },
        onAdd = {
            val next = LaneSpecCodec.addLane(lanes)
            selectedLaneIndex = next.lastIndex
            callbacks.onUpdateSession(session.copy(lanesSpec = LaneSpecCodec.encode(next)))
        },
        onRemoveSelected = {
            val next = LaneSpecCodec.removeLane(lanes, safeIndex)
            selectedLaneIndex = safeIndex.coerceAtMost(next.lastIndex)
            callbacks.onUpdateSession(session.copy(lanesSpec = LaneSpecCodec.encode(next)))
        }
    )
    LaneDirectionToggleRow(
        laneNumber = safeIndex + 1,
        enabledDirections = lanes[safeIndex],
        onToggle = { dir ->
            val next = LaneSpecCodec.toggleDirection(lanes, safeIndex, dir)
            callbacks.onUpdateSession(session.copy(lanesSpec = LaneSpecCodec.encode(next)))
        }
    )
    VehicleSelectorRow(
        selected = session.vehicleFilter,
        onSelected = { callbacks.onUpdateSession(session.copy(vehicleFilter = it)) }
    )
    BridgeToggleRow(
        checked = session.isBridge,
        onCheckedChange = { callbacks.onUpdateSession(session.copy(isBridge = it)) }
    )
    SheetSaveCancelRow(
        onCancel = callbacks.onCancel,
        onSave = { callbacks.onSave(session.copy(lanesSpec = LaneSpecCodec.encode(lanes))) }
    )
}

@Composable
private fun LaneBoxesRow(
    lanes: List<Set<LaneDirection>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onRemoveSelected: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lanes.forEachIndexed { index, dirs ->
            LaneSlotBox(
                directions = dirs,
                selected = index == selectedIndex,
                onClick = { onSelect(index) }
            )
        }
        Box(
            modifier = Modifier
                .size(LANE_BOX_SIZE)
                .clip(SMapTheme.radius.input)
                .border(
                    width = SPEED_CHIP_BORDER_WIDTH.dp,
                    color = SMapTheme.colors.mutedContent.copy(alpha = LANE_BORDER_ALPHA),
                    shape = SMapTheme.radius.input
                )
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.contribution_edit_lane_add),
                tint = SMapTheme.colors.content
            )
        }
        if (lanes.size > 1) {
            Box(
                modifier = Modifier
                    .size(LANE_BOX_SIZE)
                    .clip(SMapTheme.radius.input)
                    .clickable(onClick = onRemoveSelected),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.contribution_edit_lane_remove),
                    tint = SMapTheme.colors.danger
                )
            }
        }
    }
}

@Composable
private fun LaneSlotBox(
    directions: Set<LaneDirection>,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (selected) {
        SMapTheme.colors.primary
    } else {
        SMapTheme.colors.mutedContent.copy(alpha = LANE_BORDER_ALPHA)
    }
    val bgColor = if (selected) {
        SMapTheme.colors.primary.copy(alpha = SELECTED_LANE_BG_ALPHA)
    } else {
        Color.Transparent
    }
    Box(
        modifier = Modifier
            .size(LANE_BOX_SIZE)
            .clip(SMapTheme.radius.input)
            .background(bgColor)
            .border(
                width = if (selected) SELECTED_LANE_BORDER_DP.dp else SPEED_CHIP_BORDER_WIDTH.dp,
                color = borderColor,
                shape = SMapTheme.radius.input
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        LaneArrowIcon(
            directions = directions.map(::toEditArrowDirection).toSet(),
            activeColor = SMapTheme.colors.content,
            size = 28.dp
        )
    }
}

@Composable
private fun LaneDirectionToggleRow(
    laneNumber: Int,
    enabledDirections: Set<LaneDirection>,
    onToggle: (LaneDirection) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Text(
            text = stringResource(R.string.contribution_edit_lane_directions_label, laneNumber),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        LaneSpecCodec.EDITOR_DIRECTIONS.forEach { dir ->
            val enabled = dir in enabledDirections
            val bg = if (enabled) SMapTheme.colors.primary else Color.Transparent
            val borderColor = if (enabled) {
                SMapTheme.colors.primary
            } else {
                SMapTheme.colors.mutedContent.copy(alpha = LANE_BORDER_ALPHA)
            }
            Box(
                modifier = Modifier
                    .width(DIRECTION_CHIP_WIDTH)
                    .height(DIRECTION_CHIP_HEIGHT)
                    .clip(SMapTheme.radius.input)
                    .background(bg)
                    .border(SPEED_CHIP_BORDER_WIDTH.dp, borderColor, SMapTheme.radius.input)
                    .clickable { onToggle(dir) },
                contentAlignment = Alignment.Center
            ) {
                LaneArrowIcon(
                    directions = setOf(toEditArrowDirection(dir)),
                    activeColor = if (enabled) Color.White else SMapTheme.colors.content,
                    size = 20.dp
                )
            }
        }
    }
}

private fun toEditArrowDirection(direction: LaneDirection): LaneArrowDirection = when (direction) {
    LaneDirection.U_TURN_LEFT, LaneDirection.U_TURN_RIGHT -> LaneArrowDirection.REVERSE
    LaneDirection.LEFT, LaneDirection.SLIGHT_LEFT -> LaneArrowDirection.LEFT
    LaneDirection.THROUGH, LaneDirection.NONE -> LaneArrowDirection.THROUGH
    LaneDirection.RIGHT, LaneDirection.SLIGHT_RIGHT -> LaneArrowDirection.RIGHT
}

@Composable
private fun VehicleSelectorRow(selected: String, onSelected: (String) -> Unit) {
    SMapSegmentedTabs(
        items = listOf("ALL", "MOTORCYCLE", "CAR"),
        selected = selected.uppercase(Locale.ROOT),
        onSelect = onSelected,
        label = { code ->
            stringResource(
                when (code) {
                    "MOTORCYCLE" -> R.string.contribution_edit_vehicle_moto
                    "CAR" -> R.string.contribution_edit_vehicle_car
                    else -> R.string.contribution_edit_vehicle_all
                }
            )
        }
    )
}

@Composable
private fun BridgeToggleRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.contribution_edit_bridge_toggle),
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.content
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun ContributionMiniMapPreview(
    context: android.content.Context,
    tileSource: MultiProvinceTileSource?,
    spec: ContributionMiniMapSpec
) {
    val tiles = remember(context, tileSource, spec.primaryPoint) {
        findInstalledTilesForPoint(context, tileSource, spec.primaryPoint)?.uri
    }
    val mode = when {
        spec.isSegment -> SMapMiniMapMode.DIRECTED_SEGMENT
        spec.secondaryPoint != null -> SMapMiniMapMode.MOVED_PIN
        else -> SMapMiniMapMode.SINGLE_PIN
    }
    SMapMiniMapCard(
        pmtilesUri = tiles,
        primaryPoint = spec.primaryPoint,
        secondaryPoint = spec.secondaryPoint,
        linePoints = spec.linePoints,
        isBridge = spec.isBridge,
        mode = mode
    )
}
