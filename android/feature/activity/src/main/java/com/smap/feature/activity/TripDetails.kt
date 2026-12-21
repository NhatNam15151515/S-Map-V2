@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.activity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.database.codec.recordedLegs
import com.smap.core.database.codec.recordedPolyline
import com.smap.core.database.entity.TripEntity
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TripLeg
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val TRIP_CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val LEG_CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
private const val CONNECTOR_STROKE_MULTIPLIER = 2
private const val RING_BORDER_MULTIPLIER = 3
private const val CONNECTOR_ALPHA = 0.45f

internal fun formatTripClock(
    epochMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): String = Instant.ofEpochMilli(epochMs).atZone(zoneId).format(TRIP_CLOCK_FORMAT)

internal fun formatLegClock(
    epochMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): String = Instant.ofEpochMilli(epochMs).atZone(zoneId).format(LEG_CLOCK_FORMAT)

@Composable
internal fun TripName(trip: TripEntity) {
    val name = when {
        trip.originName.isBlank() -> trip.destinationName
        trip.destinationName.isBlank() -> trip.originName
        else -> stringResource(R.string.route, trip.originName, trip.destinationName)
    }
    Text(name.ifBlank { stringResource(R.string.trip) })
}

@Composable
internal fun TripDetails(
    model: ActivityViewModel,
    id: String,
    map: @Composable (List<GeoPoint>) -> Unit,
    back: () -> Unit,
    bottomContentPadding: Dp = 0.dp
) {
    BackHandler(onBack = back)
    val record by remember(model, id) { model.trip(id) }.collectAsState(null)
    TripDetailsContent(record, map, back, bottomContentPadding)
}

@Composable
fun TripDetailsContent(
    record: TripEntity?,
    map: @Composable (List<GeoPoint>) -> Unit,
    back: () -> Unit,
    bottomContentPadding: Dp = 0.dp
) {
    LazyColumn(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = SMapTheme.spacing.md,
            top = SMapTheme.spacing.md,
            end = SMapTheme.spacing.md,
            bottom = SMapTheme.spacing.md + bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item { TextButton(onClick = back) { Text(stringResource(R.string.back)) } }
        item { Text(stringResource(R.string.details), style = SMapTheme.typography.title) }
        val trip = record ?: return@LazyColumn
        item {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                val line = remember(trip.polylineJson) { trip.recordedPolyline() }
                if (line.isEmpty()) {
                    Text(stringResource(R.string.no_track))
                } else {
                    map(line)
                }
            }
        }
        item {
            Spacer(Modifier.height(SMapTheme.spacing.sm))
            TripTotals(trip)
            Spacer(Modifier.height(SMapTheme.spacing.sm))
        }
        val legs = trip.recordedLegs()
        itemsIndexed(legs) { index, leg ->
            TripTimelineLegRow(
                leg = leg,
                index = index,
                isFirst = index == 0,
                isLast = index == legs.lastIndex
            )
        }
    }
}

@Composable
private fun TripTimelineLegRow(
    leg: TripLeg,
    index: Int,
    isFirst: Boolean,
    isLast: Boolean
) {
    val cardVerticalPadding = SMapTheme.spacing.xs
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TripTimelineRail(leg = leg, index = index, isFirst = isFirst, isLast = isLast)
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = cardVerticalPadding)
        ) {
            StatCard {
                Text(leg.streetName.ifBlank { stringResource(R.string.unnamed) }, style = SMapTheme.typography.title)
                TripLegTimeText(leg)
                Text(stringResource(R.string.total, leg.distanceMeters / METERS_PER_KM))
                Text(stringResource(R.string.average, leg.averageSpeedKmh))
                Text(stringResource(R.string.max_speed, leg.maxSpeedKmh))
            }
        }
    }
}

@Composable
private fun TripTimelineRail(
    leg: TripLeg,
    index: Int,
    isFirst: Boolean,
    isLast: Boolean
) {
    val badgeSize = SMapTheme.spacing.iconButtonSize
    val branchWidth = SMapTheme.spacing.sm
    val railWidth = badgeSize + branchWidth
    val ringStroke = SMapTheme.glass.borderWidth * RING_BORDER_MULTIPLIER
    val lineStrokeWidth = SMapTheme.glass.borderWidth * CONNECTOR_STROKE_MULTIPLIER
    val connectorColor = SMapTheme.colors.mutedContent.copy(alpha = CONNECTOR_ALPHA)
    val ringColor = when {
        isFirst -> ColorTokens.speedBelowLimit
        isLast -> ColorTokens.poiPin
        leg.hasPause -> ColorTokens.speedNearLimit
        else -> ColorTokens.locationDot
    }
    val badgeLabel = if (leg.startedAtMs > 0L) formatTripClock(leg.startedAtMs) else "${index + 1}"
    Box(
        modifier = Modifier
            .width(railWidth)
            .fillMaxHeight()
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val badgeRadius = badgeSize.toPx() / 2f
            val centerX = badgeRadius
            val centerY = size.height / 2f
            val strokePx = lineStrokeWidth.toPx()
            if (!isFirst) {
                drawLine(connectorColor, Offset(centerX, 0f), Offset(centerX, centerY - badgeRadius), strokePx)
            }
            if (!isLast) {
                drawLine(connectorColor, Offset(centerX, centerY + badgeRadius), Offset(centerX, size.height), strokePx)
            }
            drawLine(connectorColor, Offset(centerX + badgeRadius, centerY), Offset(size.width, centerY), strokePx)
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(badgeSize)
                .clip(CircleShape)
                .background(SMapTheme.colors.surface)
                .border(ringStroke, ringColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeLabel,
                style = SMapTheme.typography.navigationLabel,
                color = SMapTheme.colors.content,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TripLegTimeText(leg: TripLeg) {
    if (leg.startedAtMs > 0L && leg.endedAtMs > leg.startedAtMs) {
        Text(
            stringResource(
                R.string.leg_time_range,
                formatLegClock(leg.startedAtMs),
                formatLegClock(leg.endedAtMs)
            ),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
    } else if (leg.startedAtMs > 0L) {
        Text(
            stringResource(R.string.leg_entered_at, formatLegClock(leg.startedAtMs)),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
    }
    if (leg.hasPause) {
        val pauseMinutes = (leg.pausedDurationSeconds / SECONDS_PER_MINUTE).roundToInt().coerceAtLeast(1)
        Text(
            stringResource(R.string.leg_paused_minutes, pauseMinutes),
            style = SMapTheme.typography.label,
            color = ColorTokens.speedNearLimit
        )
    }
}

@Composable
fun CompletedTripSheet(model: ActivityViewModel) {
    val completed by model.completed.collectAsState()
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(completed) { completed?.let { shown = it } }
    val id = shown ?: return
    val record by remember(model, id) { model.trip(id) }.collectAsState(null)
    val trip = record?.takeIf { it.clientId == id } ?: return
    LiquidGlassBottomSheet(onDismissRequest = { shown = null }) {
        LaunchedEffect(id) { model.acknowledge(id) }
        Text(stringResource(R.string.summary), style = SMapTheme.typography.title)
        TripTotals(trip)
        TextButton(onClick = { shown = null }) { Text(stringResource(R.string.close)) }
    }
}

@Composable
private fun TripTotals(trip: TripEntity) {
    StatCard {
        TripName(trip)
        if (trip.startTimeMs > 0L && trip.endTimeMs >= trip.startTimeMs) {
            Text(
                stringResource(
                    R.string.trip_time_range,
                    formatTripClock(trip.startTimeMs),
                    formatTripClock(trip.endTimeMs)
                ),
                color = SMapTheme.colors.mutedContent
            )
        }
        Text(stringResource(R.string.total, trip.distanceMeters / METERS_PER_KM))
        Text(stringResource(R.string.duration, trip.durationSeconds / SECONDS_PER_MINUTE))
        Text(stringResource(R.string.average, trip.averageSpeedKmh))
        Text(stringResource(R.string.max_speed, trip.maxSpeedKmh))
    }
}
