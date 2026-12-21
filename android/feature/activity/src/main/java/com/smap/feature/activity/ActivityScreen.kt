@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.trip.DailyTripAggregate
import java.time.ZoneId

internal const val METERS_PER_KM = 1000.0
internal const val SECONDS_PER_MINUTE = 60

@Composable
fun ActivityScreen(model: ActivityViewModel, map: @Composable (List<GeoPoint>) -> Unit) {
    ActivityScreen(model, 0.dp, map)
}

@Composable
fun ActivityScreen(
    model: ActivityViewModel,
    bottomContentPadding: Dp,
    map: @Composable (List<GeoPoint>) -> Unit
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val id = selected
    if (id != null) {
        TripDetails(
            model = model,
            id = id,
            map = map,
            back = { selected = null },
            bottomContentPadding = bottomContentPadding
        )
        return
    }
    ActivityHistory(model, bottomContentPadding) { selected = it }
}

@Composable
private fun ActivityHistory(
    model: ActivityViewModel,
    bottomContentPadding: Dp,
    open: (String) -> Unit
) {
    val snapshot by model.state.collectAsState()
    val state = snapshot ?: return
    val stats = state.stats
    LazyColumn(
        modifier = Modifier.padding(SMapTheme.spacing.md),
        contentPadding = PaddingValues(bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { Text(stringResource(R.string.title), style = SMapTheme.typography.title) }
        item { PeriodFilter(state.period, model::select) }
        item {
            StatCard {
                Text(stringResource(R.string.total, stats.totalDistanceMeters / METERS_PER_KM))
                Text(stringResource(R.string.duration, stats.totalDurationSeconds / SECONDS_PER_MINUTE))
                Text(stringResource(R.string.max_speed, stats.maxSpeedKmh))
            }
        }
        if (state.trips.isEmpty()) item { Text(stringResource(R.string.empty)) }
        if (state.trips.isNotEmpty()) item { Text(stringResource(R.string.chart), style = SMapTheme.typography.title) }
        val days = stats.dailyBreakdown
        val distanceScale = days.maxOfOrNull { it.totalDistanceMeters } ?: 0.0
        val speedScale = days.maxOfOrNull { it.averageSpeedKmh } ?: 0.0
        items(days) { day -> DailyStats(day, distanceScale, speedScale) }
        if (state.trips.isNotEmpty()) {
            item {
                Text(stringResource(R.string.history), style = SMapTheme.typography.title)
            }
        }
        items(state.trips, key = { it.clientId }) { trip ->
            StatCard(Modifier.clickable { open(trip.clientId) }) {
                Text(trip.day(ZoneId.systemDefault()).toString())
                if (trip.startTimeMs > 0L && trip.endTimeMs >= trip.startTimeMs) {
                    Text(
                        stringResource(
                            R.string.trip_time_range,
                            formatTripClock(trip.startTimeMs),
                            formatTripClock(trip.endTimeMs)
                        ),
                        style = SMapTheme.typography.label,
                        color = SMapTheme.colors.mutedContent
                    )
                }
                TripName(trip)
                Text(stringResource(R.string.total, trip.distanceMeters / METERS_PER_KM))
            }
        }
    }
}

@Composable
private fun PeriodFilter(selectedPeriod: Period, onSelect: (Period) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Period.entries.forEach { period ->
            val selected = period == selectedPeriod
            LiquidGlassSelectionSurface(
                selected = selected,
                modifier = Modifier
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onSelect(period) }
                    )
            ) {
                Text(
                    stringResource(period.label),
                    color = if (selected) SMapTheme.colors.content else SMapTheme.colors.mutedContent
                )
            }
        }
    }
}

@Composable
private fun DailyStats(day: DailyTripAggregate, distanceScale: Double, speedScale: Double) {
    StatCard {
        Text(day.dayKey)
        Text(stringResource(R.string.total, day.totalDistanceMeters / METERS_PER_KM))
        LinearProgressIndicator(progress = { fraction(day.totalDistanceMeters, distanceScale) })
        Text(stringResource(R.string.average, day.averageSpeedKmh))
        LinearProgressIndicator(progress = { fraction(day.averageSpeedKmh, speedScale) })
    }
}

private fun fraction(value: Double, scale: Double): Float {
    if (scale <= 0) return 0f
    return (value / scale).toFloat().coerceIn(0f, 1f)
}

@Composable
internal fun StatCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    LiquidGlassSurface(modifier.fillMaxWidth()) {
        Column(Modifier.padding(SMapTheme.spacing.md)) { content() }
    }
}
