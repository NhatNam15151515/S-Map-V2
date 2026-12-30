@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.designsystem.component.LaneArrowDirection
import com.smap.core.designsystem.component.LaneArrowStripItem
import com.smap.core.designsystem.component.LaneArrowsDividerStrip
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapBadgeTone
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.component.SMapScreenHeader
import com.smap.core.designsystem.component.SMapStatusBadge
import com.smap.core.designsystem.component.SMapTimelineItem
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneDirection
import com.smap.core.domain.navigation.LaneSpecCodec
import com.smap.core.domain.poi.ContributionLifecycleStatus
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import com.smap.core.domain.poi.SegmentBearingCalculator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class ContributionMiniMapSpec(
    val primaryPoint: GeoPoint,
    val secondaryPoint: GeoPoint? = null,
    val linePoints: List<GeoPoint> = emptyList(),
    val isBridge: Boolean = false,
    val headingDeg: Double? = null,
    val isSegment: Boolean = false
)

sealed interface ContributionEditRequest {
    data class PoiEdit(val entity: PoiContributionEntity) : ContributionEditRequest
    data class SpeedEdit(val entity: SpeedLimitContributionEntity) : ContributionEditRequest
    data class LaneEdit(val entity: LaneContributionEntity) : ContributionEditRequest
}

internal data class ContributionDetailActions(
    val onBack: () -> Unit,
    val onSubmit: () -> Unit,
    val onWithdraw: () -> Unit,
    val onEdit: () -> Unit,
    val onDelete: () -> Unit
)

private val CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val MINI_MAP_HEIGHT = 220.dp
private val SPEED_SIGN_SIZE = 54.dp
private val SPEED_SIGN_BORDER = 4.dp
private const val BADGE_BG_ALPHA = 0.16f

@Composable
@Suppress("LongParameterList")
internal fun ContributionDetailScreen(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget,
    resolvedAddresses: Map<ContributionAddressKey, SegmentAddressLabels> = emptyMap(),
    resolvedPolylines: Map<ContributionAddressKey, List<GeoPoint>> = emptyMap(),
    onRequestAddress: (ContributionAddressKey) -> Unit = {},
    onRequestPolyline: (ContributionAddressKey, GeoPoint, GeoPoint) -> Unit = { _, _, _ -> },
    miniMap: @Composable (ContributionMiniMapSpec) -> Unit,
    actions: ContributionDetailActions,
    bottomContentPadding: Dp
) {
    BackHandler(onBack = actions.onBack)
    val addressKey = remember(snapshot, target) { resolveDetailAddressKey(snapshot, target) }
    val segmentEndpoints = remember(snapshot, target) { resolveDetailSegmentEndpoints(snapshot, target) }
    LaunchedEffect(addressKey) {
        if (addressKey != null) onRequestAddress(addressKey)
    }
    LaunchedEffect(addressKey, segmentEndpoints) {
        if (addressKey != null && segmentEndpoints != null) {
            onRequestPolyline(addressKey, segmentEndpoints.first, segmentEndpoints.second)
        }
    }
    val addressLabels = addressKey?.let { resolvedAddresses[it] }
    val snappedPolyline = addressKey?.let { resolvedPolylines[it] }
    val vehicleLabel = resolveVehicleLabel(snapshot, target)
    val detail = remember(snapshot, target, addressLabels, snappedPolyline, vehicleLabel) {
        resolveDetailData(snapshot, target, addressLabels, snappedPolyline, vehicleLabel)
    }
    if (detail == null) {
        actions.onBack()
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(horizontal = SMapTheme.spacing.md),
        contentPadding = PaddingValues(
            top = SMapTheme.spacing.md,
            bottom = bottomContentPadding + SMapTheme.spacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { DetailHeader(actions.onBack) }
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MINI_MAP_HEIGHT)
                    .clip(SMapTheme.radius.card)
            ) {
                miniMap(detail.mapSpec)
            }
        }
        item { DetailSummaryCard(detail, actions) }
        itemsIndexed(detail.timeline) { index, event ->
            ContributionTimelineRow(
                event = event,
                isFirst = index == 0,
                isLast = index == detail.timeline.lastIndex
            )
        }
    }
}

private data class ResolvedDetail(
    val title: String,
    val subtitle: String,
    val status: ContributionLifecycleStatus,
    val rejectionReason: String,
    val mapSpec: ContributionMiniMapSpec,
    val speedKmh: Int? = null,
    val lanesSpec: String? = null,
    val infoLines: List<String>,
    val timeline: List<ContributionTimelineEvent>
)

@Composable
private fun DetailHeader(onBack: () -> Unit) {
    SMapScreenHeader(
        title = stringResource(R.string.contribution_detail_title),
        onBack = onBack
    )
}

@Composable
private fun DetailSummaryCard(detail: ResolvedDetail, actions: ContributionDetailActions) {
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.card) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            DetailSummaryHeader(detail)
            detail.lanesSpec?.let { LaneArrowsPreviewRow(it) }
            detail.infoLines.forEach { line ->
                Text(line, style = SMapTheme.typography.body, color = SMapTheme.colors.content)
            }
            if (detail.status == ContributionLifecycleStatus.REJECTED && detail.rejectionReason.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SMapTheme.radius.input)
                        .background(SMapTheme.colors.danger.copy(alpha = BADGE_BG_ALPHA))
                        .padding(SMapTheme.spacing.sm)
                ) {
                    Text(
                        stringResource(R.string.contribution_rejection_reason, detail.rejectionReason),
                        style = SMapTheme.typography.label,
                        color = SMapTheme.colors.danger
                    )
                }
            }
            DetailActionButtons(detail.status, actions)
        }
    }
}

@Composable
private fun DetailSummaryHeader(detail: ResolvedDetail) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        detail.speedKmh?.let { SpeedLimitSignBadge(it) }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = detail.subtitle,
                    style = SMapTheme.typography.label,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = SMapTheme.spacing.xs)
                )
                ContributionStatusBadge(detail.status)
            }
            Text(
                text = detail.title,
                style = SMapTheme.typography.title,
                color = SMapTheme.colors.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DetailActionButtons(status: ContributionLifecycleStatus, actions: ContributionDetailActions) {
    SMapActionRow {
        when (status) {
            ContributionLifecycleStatus.DRAFT -> {
                SMapButton(
                    text = stringResource(R.string.contribution_action_edit),
                    onClick = actions.onEdit,
                    variant = SMapButtonVariant.Secondary,
                    icon = Icons.Default.Edit,
                    compact = true
                )
                SMapButton(
                    text = stringResource(R.string.contribution_action_submit),
                    onClick = actions.onSubmit,
                    variant = SMapButtonVariant.Primary,
                    compact = true
                )
                SMapButton(
                    text = stringResource(R.string.contribution_action_delete),
                    onClick = actions.onDelete,
                    variant = SMapButtonVariant.Destructive,
                    icon = Icons.Default.Delete,
                    compact = true
                )
            }
            ContributionLifecycleStatus.REQUESTED -> {
                SMapButton(
                    text = stringResource(R.string.contribution_action_withdraw),
                    onClick = actions.onWithdraw,
                    variant = SMapButtonVariant.Secondary,
                    compact = true
                )
            }
            ContributionLifecycleStatus.REJECTED -> {
                SMapButton(
                    text = stringResource(R.string.contribution_action_resubmit),
                    onClick = actions.onEdit,
                    variant = SMapButtonVariant.Primary,
                    icon = Icons.Default.Edit,
                    compact = true
                )
                SMapButton(
                    text = stringResource(R.string.contribution_action_delete),
                    onClick = actions.onDelete,
                    variant = SMapButtonVariant.Destructive,
                    icon = Icons.Default.Delete,
                    compact = true
                )
            }
            ContributionLifecycleStatus.APPROVED -> Unit
        }
    }
}

@Composable
private fun SpeedLimitSignBadge(speedKmh: Int) {
    Box(
        modifier = Modifier
            .size(SPEED_SIGN_SIZE)
            .clip(CircleShape)
            .background(Color.White)
            .border(SPEED_SIGN_BORDER, SMapTheme.colors.danger, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = speedKmh.toString(),
            style = SMapTheme.typography.title,
            fontWeight = FontWeight.Bold,
            color = Color.Black
        )
    }
}

@Composable
private fun LaneArrowsPreviewRow(lanesSpec: String) {
    val items = remember(lanesSpec) {
        LaneSpecCodec.parseForEditor(lanesSpec).map { dirs ->
            LaneArrowStripItem(directions = dirs.map(::toDetailArrowDirection).toSet())
        }
    }
    LaneArrowsDividerStrip(
        lanes = items,
        activeColor = SMapTheme.colors.content,
        iconSize = 28.dp
    )
}

private fun toDetailArrowDirection(direction: LaneDirection): LaneArrowDirection = when (direction) {
    LaneDirection.U_TURN_LEFT, LaneDirection.U_TURN_RIGHT -> LaneArrowDirection.REVERSE
    LaneDirection.LEFT, LaneDirection.SLIGHT_LEFT -> LaneArrowDirection.LEFT
    LaneDirection.THROUGH, LaneDirection.NONE -> LaneArrowDirection.THROUGH
    LaneDirection.RIGHT, LaneDirection.SLIGHT_RIGHT -> LaneArrowDirection.RIGHT
}

internal fun contributionStatusBadgeTone(status: ContributionLifecycleStatus): SMapBadgeTone = when (status) {
    ContributionLifecycleStatus.DRAFT -> SMapBadgeTone.Warning
    ContributionLifecycleStatus.REQUESTED -> SMapBadgeTone.Info
    ContributionLifecycleStatus.APPROVED -> SMapBadgeTone.Success
    ContributionLifecycleStatus.REJECTED -> SMapBadgeTone.Danger
}

@Composable
internal fun ContributionStatusBadge(status: ContributionLifecycleStatus) {
    val labelRes = when (status) {
        ContributionLifecycleStatus.DRAFT -> R.string.contribution_status_draft
        ContributionLifecycleStatus.REQUESTED -> R.string.contribution_status_requested
        ContributionLifecycleStatus.APPROVED -> R.string.contribution_status_approved
        ContributionLifecycleStatus.REJECTED -> R.string.contribution_status_rejected
    }
    SMapStatusBadge(
        text = stringResource(labelRes),
        tone = contributionStatusBadgeTone(status)
    )
}

@Composable
private fun timelineRingColor(type: ContributionTimelineEventType) = when (type) {
    ContributionTimelineEventType.CREATED,
    ContributionTimelineEventType.APPROVED -> ColorTokens.speedBelowLimit
    ContributionTimelineEventType.EDITED,
    ContributionTimelineEventType.REQUESTED -> SMapTheme.colors.primary
    ContributionTimelineEventType.WITHDRAWN -> ColorTokens.speedNearLimit
    ContributionTimelineEventType.REJECTED -> SMapTheme.colors.danger
}

@Composable
private fun ContributionTimelineRow(
    event: ContributionTimelineEvent,
    isFirst: Boolean,
    isLast: Boolean
) {
    val ringColor = timelineRingColor(event.type)
    val clock = remember(event.timestampMs) {
        Instant.ofEpochMilli(event.timestampMs).atZone(ZoneId.systemDefault()).format(CLOCK_FMT)
    }
    val date = remember(event.timestampMs) {
        Instant.ofEpochMilli(event.timestampMs).atZone(ZoneId.systemDefault()).format(DATE_FMT)
    }
    SMapTimelineItem(
        badgeLabel = clock,
        ringColor = ringColor,
        isFirst = isFirst,
        isLast = isLast
    ) {
        Text(
            text = "${stringResource(eventTitleRes(event.type))} · $date",
            style = SMapTheme.typography.body,
            fontWeight = FontWeight.SemiBold,
            color = SMapTheme.colors.content
        )
        if (event.note.isNotBlank()) {
            Text(event.note, style = SMapTheme.typography.label, color = SMapTheme.colors.mutedContent)
        }
    }
}

private fun eventTitleRes(type: ContributionTimelineEventType): Int = when (type) {
    ContributionTimelineEventType.CREATED -> R.string.contribution_event_created
    ContributionTimelineEventType.EDITED -> R.string.contribution_event_edited
    ContributionTimelineEventType.REQUESTED -> R.string.contribution_event_requested
    ContributionTimelineEventType.WITHDRAWN -> R.string.contribution_event_withdrawn
    ContributionTimelineEventType.APPROVED -> R.string.contribution_event_approved
    ContributionTimelineEventType.REJECTED -> R.string.contribution_event_rejected
}

private fun resolveDetailAddressKey(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget
): ContributionAddressKey? = when (target.kind) {
    ContributionKind.SPEED -> snapshot.speeds.firstOrNull { it.clientId == target.clientId }?.toAddressKey()
    ContributionKind.LANE -> snapshot.lanes.firstOrNull { it.clientId == target.clientId }?.toAddressKey()
    ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> null
}

@Composable
private fun resolveVehicleLabel(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget
): String {
    val raw = when (target.kind) {
        ContributionKind.SPEED -> snapshot.speeds.firstOrNull { it.clientId == target.clientId }?.vehicleType
        ContributionKind.LANE -> snapshot.lanes.firstOrNull { it.clientId == target.clientId }?.vehicleFilter
        ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> null
    }
    return when (raw?.uppercase(Locale.ROOT)) {
        "MOTORCYCLE" -> stringResource(R.string.contribution_vehicle_motorcycle)
        "CAR" -> stringResource(R.string.contribution_vehicle_car)
        else -> stringResource(R.string.contribution_vehicle_all)
    }
}

private fun resolveDetailSegmentEndpoints(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget
): Pair<GeoPoint, GeoPoint>? = when (target.kind) {
    ContributionKind.SPEED -> snapshot.speeds.firstOrNull { it.clientId == target.clientId }?.let { item ->
        val endLat = item.endLat
        val endLon = item.endLon
        if (endLat != null && endLon != null) GeoPoint(item.lat, item.lon) to GeoPoint(endLat, endLon) else null
    }
    ContributionKind.LANE -> snapshot.lanes.firstOrNull { it.clientId == target.clientId }?.let { item ->
        val start = GeoPoint(item.lat, item.lon)
        val endLat = item.endLat
        val endLon = item.endLon
        val end = if (endLat != null && endLon != null) {
            GeoPoint(endLat, endLon)
        } else {
            SegmentBearingCalculator.projectEndpoint(start, item.headingDeg)
        }
        start to end
    }
    ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> null
}

private fun resolveDetailData(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget,
    addressLabels: SegmentAddressLabels?,
    snappedPolyline: List<GeoPoint>?,
    vehicleLabel: String
): ResolvedDetail? = when (target.kind) {
    ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> resolvePoiDetail(snapshot, target)
    ContributionKind.SPEED -> resolveSpeedDetail(
        snapshot,
        target.clientId,
        addressLabels,
        snappedPolyline,
        vehicleLabel
    )
    ContributionKind.LANE -> resolveLaneDetail(
        snapshot,
        target.clientId,
        addressLabels,
        snappedPolyline,
        vehicleLabel
    )
}

private fun resolvePoiDetail(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget
): ResolvedDetail? {
    val list = if (target.kind == ContributionKind.POI_ADDED) snapshot.added else snapshot.edited
    val item = list.firstOrNull { it.clientId == target.clientId } ?: return null
    val origLat = item.originalLat
    val origLon = item.originalLon
    val origPoint = if (origLat != null && origLon != null) GeoPoint(origLat, origLon) else null
    val newPoint = GeoPoint(item.lat, item.lon)
    return ResolvedDetail(
        title = item.name.ifBlank { item.address },
        subtitle = if (target.kind == ContributionKind.POI_ADDED) "Đã thêm · Địa điểm" else "Đã sửa · Địa điểm",
        status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus),
        rejectionReason = item.rejectionReason,
        mapSpec = ContributionMiniMapSpec(
            primaryPoint = newPoint,
            secondaryPoint = origPoint,
            linePoints = if (origPoint != null) listOf(origPoint, newPoint) else emptyList()
        ),
        infoLines = buildPoiDetailLines(item, origPoint, newPoint),
        timeline = resolveTimeline(item.timelineJson, item.updatedAtMs)
    )
}

private fun buildPoiDetailLines(
    item: PoiContributionEntity,
    origPoint: GeoPoint?,
    newPoint: GeoPoint
): List<String> = buildList {
    origPoint?.let {
        val shift = MapGeometryUtils.haversineMeters(it, newPoint).roundToInt()
        if (shift > 0) add("Vị trí: Dịch chuyển $shift m")
    }
    if (item.originalName.isNotBlank() && item.originalName != item.name) {
        add("Tên: ${item.originalName} → ${item.name}")
    }
    if (item.originalAddress.isNotBlank() && item.originalAddress != item.address) {
        add("Địa chỉ: ${item.originalAddress} → ${item.address}")
    } else if (item.address.isNotBlank()) {
        add("Địa chỉ: ${item.address}")
    }
    add("Hẻm: ${item.alleyName.ifBlank { "Không có hẻm (Mặt tiền)" }}")
    if (item.street.isNotBlank()) add("Đường: ${item.street}")
    if (item.phone.isNotBlank()) add("SĐT: ${item.phone}")
    if (item.openingHours.isNotBlank()) add("Giờ mở cửa: ${item.openingHours}")
    if (item.note.isNotBlank()) add("Ghi chú: ${item.note}")
}

private fun MutableList<String>.addSegmentAddressLine(addressLabels: SegmentAddressLabels?) {
    val startAddr = addressLabels?.startLabel?.trim().orEmpty()
    val endAddr = addressLabels?.endLabel?.trim().orEmpty()
    when {
        startAddr.isNotBlank() && endAddr.isNotBlank() -> add("Đoạn đường: $startAddr → $endAddr")
        startAddr.isNotBlank() -> add("Vị trí đường: $startAddr")
    }
}

private fun resolveSpeedDetail(
    snapshot: MapContributionsState.Loaded,
    clientId: String,
    addressLabels: SegmentAddressLabels?,
    snappedPolyline: List<GeoPoint>?,
    vehicleLabel: String
): ResolvedDetail? {
    val item = snapshot.speeds.firstOrNull { it.clientId == clientId } ?: return null
    val start = GeoPoint(item.lat, item.lon)
    val end = if (item.endLat != null && item.endLon != null) GeoPoint(item.endLat!!, item.endLon!!) else null
    val lengthM = end?.let { MapGeometryUtils.haversineMeters(start, it).roundToInt() }
    val lines = buildList {
        addSegmentAddressLine(addressLabels)
        lengthM?.let { add("Độ dài đoạn: $it m") }
        add("Phương tiện: $vehicleLabel")
        add("Vị trí: ${if (item.isBridge) "Trên cầu / cầu vượt" else "Đường bằng"}")
        item.headingDeg?.let { add("Hướng di chuyển: ${it.roundToInt()}°") }
    }
    val linePoints = snappedPolyline?.takeIf { it.size >= 2 } ?: end?.let { listOf(start, it) }.orEmpty()
    return ResolvedDetail(
        title = "Giới hạn ${item.speedLimitKmh} km/h",
        subtitle = "Đoạn đường tốc độ",
        status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus),
        rejectionReason = item.rejectionReason,
        mapSpec = ContributionMiniMapSpec(
            primaryPoint = start,
            secondaryPoint = end,
            linePoints = linePoints,
            isBridge = item.isBridge,
            headingDeg = item.headingDeg,
            isSegment = end != null
        ),
        speedKmh = item.speedLimitKmh,
        infoLines = lines,
        timeline = resolveTimeline(item.timelineJson, item.updatedAtMs)
    )
}

private fun resolveLaneDetail(
    snapshot: MapContributionsState.Loaded,
    clientId: String,
    addressLabels: SegmentAddressLabels?,
    snappedPolyline: List<GeoPoint>?,
    vehicleLabel: String
): ResolvedDetail? {
    val item = snapshot.lanes.firstOrNull { it.clientId == clientId } ?: return null
    val start = GeoPoint(item.lat, item.lon)
    val end = if (item.endLat != null && item.endLon != null) {
        GeoPoint(item.endLat!!, item.endLon!!)
    } else {
        SegmentBearingCalculator.projectEndpoint(start, item.headingDeg)
    }
    val lengthM = MapGeometryUtils.haversineMeters(start, end).roundToInt()
    val lines = buildList {
        addSegmentAddressLine(addressLabels)
        add("Đoạn dẫn vào: Trước nút giao ($lengthM m)")
        add("Phương tiện: $vehicleLabel")
        add("Vị trí: ${if (item.isBridge) "Trên cầu / cầu vượt" else "Đường bằng"}")
        item.headingDeg?.let { add("Hướng di chuyển: ${it.roundToInt()}°") }
    }
    val linePoints = snappedPolyline?.takeIf { it.size >= 2 } ?: listOf(start, end)
    return ResolvedDetail(
        title = "Phân làn nút giao",
        subtitle = item.lanesSpec,
        status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus),
        rejectionReason = item.rejectionReason,
        mapSpec = ContributionMiniMapSpec(
            primaryPoint = start,
            secondaryPoint = end,
            linePoints = linePoints,
            isBridge = item.isBridge,
            headingDeg = item.headingDeg,
            isSegment = true
        ),
        lanesSpec = item.lanesSpec,
        infoLines = lines,
        timeline = resolveTimeline(item.timelineJson, item.updatedAtMs)
    )
}

private fun resolveTimeline(rawJson: String, fallbackMs: Long): List<ContributionTimelineEvent> {
    val decoded = ContributionTimelineCodec.decode(rawJson)
    return decoded.ifEmpty {
        listOf(ContributionTimelineEvent(ContributionTimelineEventType.CREATED, fallbackMs))
    }
}
