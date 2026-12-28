@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LaneArrowDirection
import com.smap.core.designsystem.component.LaneArrowStripItem
import com.smap.core.designsystem.component.LaneArrowsDividerStrip
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSurface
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
import kotlin.math.roundToInt

data class ContributionMiniMapSpec(
    val primaryPoint: GeoPoint,
    val secondaryPoint: GeoPoint? = null,
    val linePoints: List<GeoPoint> = emptyList(),
    val isBridge: Boolean = false,
    val headingDeg: Double? = null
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
private val TIMELINE_RAIL_WIDTH = 52.dp
private val TIMELINE_CIRCLE_SIZE = 44.dp
private const val TIMELINE_LINE_ALPHA = 0.45f
private const val BADGE_BG_ALPHA = 0.16f

@Composable
internal fun ContributionDetailScreen(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget,
    miniMap: @Composable (ContributionMiniMapSpec) -> Unit,
    actions: ContributionDetailActions,
    bottomContentPadding: Dp
) {
    BackHandler(onBack = actions.onBack)
    val detail = remember(snapshot, target) { resolveDetailData(snapshot, target) }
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
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.card) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassIconButton(
                onBack,
                stringResource(DesignSystemR.string.common_back),
                Icons.AutoMirrored.Filled.ArrowBack
            )
            Text(
                stringResource(R.string.contribution_detail_title),
                modifier = Modifier.weight(1f).padding(horizontal = SMapTheme.spacing.xs),
                textAlign = TextAlign.Center,
                style = SMapTheme.typography.title
            )
            Spacer(Modifier.size(SMapTheme.spacing.iconButtonSize))
        }
    }
}

@Composable
private fun DetailSummaryCard(detail: ResolvedDetail, actions: ContributionDetailActions) {
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.card) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    detail.speedKmh?.let { SpeedLimitSignBadge(it) }
                    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)) {
                        Text(detail.title, style = SMapTheme.typography.title, color = SMapTheme.colors.content)
                        if (detail.subtitle.isNotBlank()) {
                            Text(
                                detail.subtitle,
                                style = SMapTheme.typography.label,
                                color = SMapTheme.colors.mutedContent
                            )
                        }
                    }
                }
                ContributionStatusBadge(detail.status)
            }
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
private fun DetailActionButtons(status: ContributionLifecycleStatus, actions: ContributionDetailActions) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (status) {
            ContributionLifecycleStatus.DRAFT -> {
                OutlinedButton(
                    onClick = actions.onEdit,
                    contentPadding = PaddingValues(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(SMapTheme.spacing.xxs))
                    Text(stringResource(R.string.contribution_action_edit), maxLines = 1)
                }
                Button(
                    onClick = actions.onSubmit,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs)
                ) {
                    Text(stringResource(R.string.contribution_action_submit), maxLines = 1)
                }
                TextButton(
                    onClick = actions.onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = SMapTheme.colors.danger)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
            ContributionLifecycleStatus.REQUESTED -> {
                OutlinedButton(onClick = actions.onWithdraw, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.contribution_action_withdraw), maxLines = 1)
                }
            }
            ContributionLifecycleStatus.REJECTED -> {
                Button(onClick = actions.onEdit, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.contribution_action_resubmit), maxLines = 1)
                }
                TextButton(
                    onClick = actions.onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = SMapTheme.colors.danger)
                ) {
                    Text(stringResource(R.string.contribution_action_delete), maxLines = 1)
                }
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

@Composable
internal fun ContributionStatusBadge(status: ContributionLifecycleStatus) {
    val (labelRes, tint) = when (status) {
        ContributionLifecycleStatus.DRAFT -> R.string.contribution_status_draft to ColorTokens.speedNearLimit
        ContributionLifecycleStatus.REQUESTED -> R.string.contribution_status_requested to SMapTheme.colors.primary
        ContributionLifecycleStatus.APPROVED -> R.string.contribution_status_approved to ColorTokens.speedBelowLimit
        ContributionLifecycleStatus.REJECTED -> R.string.contribution_status_rejected to SMapTheme.colors.danger
    }
    Box(
        modifier = Modifier
            .clip(SMapTheme.radius.pill)
            .background(tint.copy(alpha = BADGE_BG_ALPHA))
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xxs)
    ) {
        Text(
            text = stringResource(labelRes),
            style = SMapTheme.typography.label,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1
        )
    }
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
    val lineColor = SMapTheme.colors.mutedContent.copy(alpha = TIMELINE_LINE_ALPHA)
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(TIMELINE_RAIL_WIDTH).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxHeight().width(2.dp)) {
                val startY = if (isFirst) size.height / 2f else 0f
                val endY = if (isLast) size.height / 2f else size.height
                drawLine(lineColor, Offset(size.width / 2f, startY), Offset(size.width / 2f, endY), strokeWidth = 4f)
            }
            Box(
                modifier = Modifier
                    .size(TIMELINE_CIRCLE_SIZE)
                    .clip(CircleShape)
                    .background(SMapTheme.colors.surface)
                    .border(2.5.dp, ringColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(clock, style = SMapTheme.typography.label, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Spacer(Modifier.width(SMapTheme.spacing.xs))
        LiquidGlassSurface(
            modifier = Modifier.weight(1f).padding(vertical = SMapTheme.spacing.xxs),
            shape = SMapTheme.radius.card
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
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

private fun resolveDetailData(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget
): ResolvedDetail? = when (target.kind) {
    ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> resolvePoiDetail(snapshot, target)
    ContributionKind.SPEED -> resolveSpeedDetail(snapshot, target.clientId)
    ContributionKind.LANE -> resolveLaneDetail(snapshot, target.clientId)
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

private fun resolveSpeedDetail(
    snapshot: MapContributionsState.Loaded,
    clientId: String
): ResolvedDetail? {
    val item = snapshot.speeds.firstOrNull { it.clientId == clientId } ?: return null
    val start = GeoPoint(item.lat, item.lon)
    val endLat = item.endLat
    val endLon = item.endLon
    val end = if (endLat != null && endLon != null) GeoPoint(endLat, endLon) else null
    val lengthM = end?.let { MapGeometryUtils.haversineMeters(start, it).roundToInt() }
    val lines = buildList {
        if (lengthM != null) add("Độ dài đoạn: $lengthM m")
        add("Phương tiện: ${item.vehicleType}")
        add("Vị trí: ${if (item.isBridge) "Trên cầu / cầu vượt" else "Đường bằng"}")
        item.headingDeg?.let { add("Hướng di chuyển: ${it.roundToInt()}°") }
    }
    return ResolvedDetail(
        title = "Giới hạn ${item.speedLimitKmh} km/h",
        subtitle = "Đoạn đường tốc độ",
        status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus),
        rejectionReason = item.rejectionReason,
        mapSpec = ContributionMiniMapSpec(
            primaryPoint = start,
            secondaryPoint = end,
            linePoints = if (end != null) listOf(start, end) else emptyList(),
            isBridge = item.isBridge,
            headingDeg = item.headingDeg
        ),
        speedKmh = item.speedLimitKmh,
        infoLines = lines,
        timeline = resolveTimeline(item.timelineJson, item.updatedAtMs)
    )
}

private fun resolveLaneDetail(
    snapshot: MapContributionsState.Loaded,
    clientId: String
): ResolvedDetail? {
    val item = snapshot.lanes.firstOrNull { it.clientId == clientId } ?: return null
    val start = GeoPoint(item.lat, item.lon)
    val endLat = item.endLat
    val endLon = item.endLon
    val end = if (endLat != null && endLon != null) {
        GeoPoint(endLat, endLon)
    } else {
        SegmentBearingCalculator.projectEndpoint(start, item.headingDeg)
    }
    val lengthM = MapGeometryUtils.haversineMeters(start, end).roundToInt()
    val lines = buildList {
        add("Đoạn dẫn vào: Trước nút giao ($lengthM m)")
        add("Phương tiện: ${item.vehicleFilter}")
        add("Vị trí: ${if (item.isBridge) "Trên cầu / cầu vượt" else "Đường bằng"}")
        item.headingDeg?.let { add("Hướng di chuyển: ${it.roundToInt()}°") }
    }
    return ResolvedDetail(
        title = "Phân làn nút giao",
        subtitle = item.lanesSpec,
        status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus),
        rejectionReason = item.rejectionReason,
        mapSpec = ContributionMiniMapSpec(
            primaryPoint = start,
            secondaryPoint = end,
            linePoints = listOf(start, end),
            isBridge = item.isBridge,
            headingDeg = item.headingDeg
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
