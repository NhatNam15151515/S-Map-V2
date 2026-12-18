@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.activity

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.trip.DailyTripAggregate
import java.time.ZoneId

private const val METERS_PER_KM = 1000.0
private const val SECONDS_PER_MINUTE = 60

@Composable
fun ActivityScreen(model: ActivityViewModel) {
    val snapshot by model.state.collectAsState()
    val state = snapshot ?: return
    val stats = state.stats
    LazyColumn(
        modifier = Modifier.padding(SMapTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { Text(stringResource(R.string.title), style = SMapTheme.typography.title) }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                Period.entries.forEach {
                    FilterChip(
                        selected = it == state.period,
                        onClick = { model.select(it) },
                        label = { Text(stringResource(it.label)) }
                    )
                }
            }
        }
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
            StatCard {
                Text(trip.day(ZoneId.systemDefault()).toString())
                Text(stringResource(R.string.route, trip.originName, trip.destinationName))
                Text(stringResource(R.string.total, trip.distanceMeters / METERS_PER_KM))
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
private fun StatCard(content: @Composable () -> Unit) {
    LiquidGlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(SMapTheme.spacing.md)) { content() }
    }
}
