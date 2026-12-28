@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.designsystem.component.LaneArrowDirection
import com.smap.core.designsystem.component.LaneArrowIcon
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneDirection
import com.smap.core.domain.navigation.LaneSpecCodec
import com.smap.core.domain.poi.SegmentBearingCalculator
import com.smap.feature.contribution.PoiContributionDraft
import com.smap.feature.map.MapLibreScreen
import com.smap.feature.map.MapRouteLine
import com.smap.feature.map.MapUiState
import com.smap.feature.settings.ContributionEditRequest
import com.smap.feature.settings.ContributionMiniMapSpec
import java.util.Locale

internal sealed interface ContributionMapEditSession {
    val clientId: String
    val primaryPoint: GeoPoint

    data class Poi(
        val entity: PoiContributionEntity,
        val point: GeoPoint,
        val label: String
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = point
    }

    data class Speed(
        val entity: SpeedLimitContributionEntity,
        val startPoint: GeoPoint,
        val startLabel: String,
        val endPoint: GeoPoint?,
        val endLabel: String,
        val speedLimitKmh: Int,
        val vehicleType: String,
        val isBridge: Boolean,
        val headingDeg: Double?
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = startPoint
    }

    data class Lane(
        val entity: LaneContributionEntity,
        val startPoint: GeoPoint,
        val startLabel: String,
        val endPoint: GeoPoint,
        val endLabel: String,
        val headingDeg: Double,
        val lanesSpec: String,
        val vehicleFilter: String,
        val isBridge: Boolean
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = startPoint
    }
}

internal enum class ContributionEditSlot {
    PRIMARY,
    SECONDARY
}

internal data class ContributionMapEditCallbacks(
    val onUpdateSession: (ContributionMapEditSession) -> Unit,
    val onPickSlot: (ContributionEditSlot) -> Unit,
    val onEditPlaceDetails: (ContributionMapEditSession.Poi) -> Unit,
    val onSave: (ContributionMapEditSession) -> Unit,
    val onCancel: () -> Unit
)

private val SPEED_PRESETS = listOf(40, 50, 60, 80)
private val DOT_SIZE = 10.dp
private val SPEED_CHIP_SIZE = 44.dp
private val LANE_BOX_SIZE = 48.dp
private val DIRECTION_CHIP_WIDTH = 44.dp
private val DIRECTION_CHIP_HEIGHT = 36.dp
private const val SPEED_CHIP_BORDER_WIDTH = 1
private const val SELECTED_LANE_BORDER_DP = 2
private const val SELECTED_LANE_BG_ALPHA = 0.10f
private const val LANE_BORDER_ALPHA = 0.35f

internal fun ContributionEditRequest.toMapEditSession(): ContributionMapEditSession = when (this) {
    is ContributionEditRequest.PoiEdit -> {
        val pt = GeoPoint(entity.lat, entity.lon)
        ContributionMapEditSession.Poi(
            entity = entity,
            point = pt,
            label = entity.address.ifBlank { entity.name.ifBlank { formatEditCoord(pt) } }
        )
    }
    is ContributionEditRequest.SpeedEdit -> {
        val start = GeoPoint(entity.lat, entity.lon)
        val endLat = entity.endLat
        val endLon = entity.endLon
        val end = if (endLat != null && endLon != null) {
            GeoPoint(endLat, endLon)
        } else {
            null
        }
        val heading = entity.headingDeg ?: end?.let { SegmentBearingCalculator.computeBearingDeg(start, it) }
        ContributionMapEditSession.Speed(
            entity = entity,
            startPoint = start,
            startLabel = formatEditCoord(start),
            endPoint = end,
            endLabel = end?.let(::formatEditCoord).orEmpty(),
            speedLimitKmh = entity.speedLimitKmh,
            vehicleType = entity.vehicleType,
            isBridge = entity.isBridge,
            headingDeg = heading
        )
    }
    is ContributionEditRequest.LaneEdit -> {
        val start = GeoPoint(entity.lat, entity.lon)
        val endLat = entity.endLat
        val endLon = entity.endLon
        val end = if (endLat != null && endLon != null) {
            GeoPoint(endLat, endLon)
        } else {
            SegmentBearingCalculator.projectEndpoint(start, entity.headingDeg)
        }
        val heading = entity.headingDeg ?: SegmentBearingCalculator.computeBearingDeg(start, end)
        ContributionMapEditSession.Lane(
            entity = entity,
            startPoint = start,
            startLabel = formatEditCoord(start),
            endPoint = end,
            endLabel = formatEditCoord(end),
            headingDeg = heading,
            lanesSpec = entity.lanesSpec,
            vehicleFilter = entity.vehicleFilter,
            isBridge = entity.isBridge
        )
    }
}

internal fun ContributionMapEditSession.applyPickedPoint(
    slot: ContributionEditSlot,
    point: GeoPoint,
    label: String
): ContributionMapEditSession = when (this) {
    is ContributionMapEditSession.Poi -> copy(point = point, label = label)
    is ContributionMapEditSession.Lane -> {
        if (slot == ContributionEditSlot.PRIMARY) {
            val nextHeading = SegmentBearingCalculator.computeBearingDeg(point, endPoint)
            copy(startPoint = point, startLabel = label, headingDeg = nextHeading)
        } else {
            val nextHeading = SegmentBearingCalculator.computeBearingDeg(startPoint, point)
            copy(endPoint = point, endLabel = label, headingDeg = nextHeading)
        }
    }
    is ContributionMapEditSession.Speed -> {
        if (slot == ContributionEditSlot.PRIMARY) {
            val nextHeading = endPoint?.let { SegmentBearingCalculator.computeBearingDeg(point, it) } ?: headingDeg
            copy(startPoint = point, startLabel = label, headingDeg = nextHeading)
        } else {
            val nextHeading = SegmentBearingCalculator.computeBearingDeg(startPoint, point)
            copy(endPoint = point, endLabel = label, headingDeg = nextHeading)
        }
    }
}

internal fun ContributionMapEditSession.Poi.toContributionDraft(): PoiContributionDraft = PoiContributionDraft(
    name = entity.name,
    category = entity.category,
    address = entity.address,
    houseNumber = entity.houseNumber,
    alley = entity.alleyName,
    street = entity.street,
    phone = entity.phone,
    openingHours = entity.openingHours,
    note = entity.note,
    point = point,
    editingClientId = entity.clientId,
    editingTargetPoiKey = entity.targetPoiKey
)

internal fun ContributionMapEditSession.toOverlayRouteLines(): List<MapRouteLine> = when (this) {
    is ContributionMapEditSession.Speed -> {
        val end = endPoint
        if (end != null) {
            val pts = listOf(startPoint, end)
            listOf(
                MapRouteLine(
                    points = pts,
                    selected = true,
                    bridgeHighlights = if (isBridge) listOf(pts) else emptyList()
                )
            )
        } else {
            emptyList()
        }
    }
    is ContributionMapEditSession.Lane -> {
        val pts = listOf(startPoint, endPoint)
        listOf(
            MapRouteLine(
                points = pts,
                selected = true,
                bridgeHighlights = if (isBridge) listOf(pts) else emptyList()
            )
        )
    }
    else -> emptyList()
}

internal fun ContributionMapEditSession.destinationPinPoint(): GeoPoint? = when (this) {
    is ContributionMapEditSession.Poi -> point
    is ContributionMapEditSession.Speed -> endPoint ?: startPoint
    is ContributionMapEditSession.Lane -> endPoint
}

internal fun ContributionMapEditSession.secondaryPinPoints(): List<GeoPoint> = when (this) {
    is ContributionMapEditSession.Speed -> if (endPoint != null) listOf(startPoint) else emptyList()
    is ContributionMapEditSession.Lane -> listOf(startPoint)
    else -> emptyList()
}

@Composable
internal fun ContributionEditTopBanner(
    session: ContributionMapEditSession,
    callbacks: ContributionMapEditCallbacks,
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        shape = SMapTheme.radius.card,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm)
    ) {
        when (session) {
            is ContributionMapEditSession.Poi -> SinglePointBannerRow(
                label = session.label.ifBlank { formatEditCoord(session.point) },
                onClick = { callbacks.onPickSlot(ContributionEditSlot.PRIMARY) }
            )
            is ContributionMapEditSession.Lane -> TwoPointSegmentBanner(
                startLabel = session.startLabel.ifBlank { stringResource(R.string.contribution_edit_start_slot) },
                endLabel = session.endLabel.ifBlank { stringResource(R.string.contribution_edit_end_slot) },
                hintText = stringResource(R.string.contribution_edit_lane_hint),
                onPickStart = { callbacks.onPickSlot(ContributionEditSlot.PRIMARY) },
                onPickEnd = { callbacks.onPickSlot(ContributionEditSlot.SECONDARY) },
                onReverse = { callbacks.onUpdateSession(session.reversed()) }
            )
            is ContributionMapEditSession.Speed -> TwoPointSegmentBanner(
                startLabel = session.startLabel.ifBlank { stringResource(R.string.contribution_edit_start_slot) },
                endLabel = session.endLabel.ifBlank { stringResource(R.string.contribution_edit_end_slot) },
                hintText = null,
                onPickStart = { callbacks.onPickSlot(ContributionEditSlot.PRIMARY) },
                onPickEnd = { callbacks.onPickSlot(ContributionEditSlot.SECONDARY) },
                onReverse = { callbacks.onUpdateSession(session.reversed()) }
            )
        }
    }
}

private fun ContributionMapEditSession.Lane.reversed(): ContributionMapEditSession.Lane {
    val (newStart, newEnd, newHeading) = SegmentBearingCalculator.reverseSegment(startPoint, endPoint)
    return copy(
        startPoint = newStart,
        startLabel = endLabel.ifBlank { formatEditCoord(newStart) },
        endPoint = newEnd,
        endLabel = startLabel.ifBlank { formatEditCoord(newEnd) },
        headingDeg = newHeading
    )
}

private fun ContributionMapEditSession.Speed.reversed(): ContributionMapEditSession.Speed {
    val end = endPoint
    return if (end != null) {
        val (newStart, newEnd, newHeading) = SegmentBearingCalculator.reverseSegment(startPoint, end)
        copy(
            startPoint = newStart,
            startLabel = endLabel.ifBlank { formatEditCoord(newStart) },
            endPoint = newEnd,
            endLabel = startLabel.ifBlank { formatEditCoord(newEnd) },
            headingDeg = newHeading
        )
    } else {
        copy(headingDeg = SegmentBearingCalculator.reverseHeadingDeg(headingDeg ?: 0.0))
    }
}

@Composable
private fun SinglePointBannerRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = null,
            tint = SMapTheme.colors.danger
        )
        Text(
            text = label,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun TwoPointSegmentBanner(
    startLabel: String,
    endLabel: String,
    hintText: String?,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onReverse: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                SlotLine(dotColor = SMapTheme.colors.primary, text = startLabel, onClick = onPickStart)
                SlotLine(dotColor = SMapTheme.colors.danger, text = endLabel, onClick = onPickEnd)
            }
            LiquidGlassIconButton(
                icon = Icons.Default.SwapVert,
                contentDescription = stringResource(R.string.contribution_edit_reverse),
                onClick = onReverse
            )
        }
        if (!hintText.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
                modifier = Modifier.padding(horizontal = SMapTheme.spacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = SMapTheme.colors.mutedContent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = hintText,
                    style = SMapTheme.typography.label,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SlotLine(dotColor: Color, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SMapTheme.radius.input)
            .background(SMapTheme.colors.surface.copy(alpha = 0.4f))
            .clickable(onClick = onClick)
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Box(
            modifier = Modifier
                .size(DOT_SIZE)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = text,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ContributionEditDockedSheet(
    session: ContributionMapEditSession,
    callbacks: ContributionMapEditCallbacks,
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        shape = SMapTheme.radius.sheet,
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
private fun SheetSaveCancelRow(onCancel: () -> Unit, onSave: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onCancel,
            modifier = Modifier.wrapContentWidth()
        ) {
            Text(text = stringResource(R.string.contribution_edit_cancel), maxLines = 1)
        }
        Button(
            onClick = onSave,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs)
        ) {
            Text(text = stringResource(R.string.contribution_edit_save), maxLines = 1)
        }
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
    OutlinedButton(
        onClick = { callbacks.onEditPlaceDetails(session) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = stringResource(R.string.contribution_edit_details), maxLines = 1)
    }
    SheetSaveCancelRow(
        onCancel = callbacks.onCancel,
        onSave = { callbacks.onSave(session) }
    )
}

@Composable
private fun SpeedEditSheetContent(
    session: ContributionMapEditSession.Speed,
    callbacks: ContributionMapEditCallbacks
) {
    SheetHeaderRow(
        title = stringResource(R.string.contribution_edit_speed_title),
        onClose = callbacks.onCancel
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SPEED_PRESETS.forEach { limit ->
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
    val options = listOf(
        "ALL" to stringResource(R.string.contribution_edit_vehicle_all),
        "MOTORCYCLE" to stringResource(R.string.contribution_edit_vehicle_moto),
        "CAR" to stringResource(R.string.contribution_edit_vehicle_car)
    )
    LiquidGlassPill(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(SMapTheme.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            options.forEach { (code, label) ->
                val isSelected = selected.equals(code, ignoreCase = true)
                LiquidGlassSelectionSurface(
                    selected = isSelected,
                    shape = SMapTheme.radius.pill,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(SMapTheme.radius.pill)
                        .clickable { onSelected(code) }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(36.dp)) {
                        Text(
                            text = label,
                            style = SMapTheme.typography.label,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) SMapTheme.colors.primary else SMapTheme.colors.content,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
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

private fun formatEditCoord(point: GeoPoint): String = String.format(
    Locale.US,
    "%.5f, %.5f",
    point.lat,
    point.lon
)

@Composable
internal fun ContributionMiniMapPreview(
    context: android.content.Context,
    tileSource: MultiProvinceTileSource?,
    spec: ContributionMiniMapSpec
) {
    val tiles = remember(context, tileSource, spec.primaryPoint) {
        findInstalledTilesForPoint(context, tileSource, spec.primaryPoint)?.uri
    }
    val lines = remember(spec) {
        if (spec.linePoints.size >= 2) {
            listOf(
                MapRouteLine(
                    points = spec.linePoints,
                    selected = true,
                    bridgeHighlights = if (spec.isBridge) listOf(spec.linePoints) else emptyList()
                )
            )
        } else {
            emptyList()
        }
    }
    MapLibreScreen(
        uiState = MapUiState(
            pmtilesUri = tiles,
            puck = spec.secondaryPoint,
            destinationPin = spec.primaryPoint,
            line = spec.linePoints,
            routeLines = lines,
            replay = true
        ),
        onAddPlace = {},
        modifier = Modifier.clip(SMapTheme.radius.card)
    )
}
