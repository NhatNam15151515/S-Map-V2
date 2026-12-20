@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.activity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.database.codec.recordedLegs
import com.smap.core.database.codec.recordedPolyline
import com.smap.core.database.entity.TripEntity
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint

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
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { TextButton(onClick = back) { Text(stringResource(R.string.back)) } }
        item { Text(stringResource(R.string.details), style = SMapTheme.typography.title) }
        val trip = record ?: return@LazyColumn
        item { TripTotals(trip) }
        item {
            val line = remember(trip.polylineJson) { trip.recordedPolyline() }
            if (line.isEmpty()) {
                Text(stringResource(R.string.no_track))
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) { map(line) }
            }
        }
        items(trip.recordedLegs()) { leg ->
            StatCard {
                Text(leg.streetName.ifBlank { stringResource(R.string.unnamed) })
                Text(stringResource(R.string.total, leg.distanceMeters / METERS_PER_KM))
                Text(stringResource(R.string.average, leg.averageSpeedKmh))
                Text(stringResource(R.string.max_speed, leg.maxSpeedKmh))
            }
        }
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
        Text(stringResource(R.string.total, trip.distanceMeters / METERS_PER_KM))
        Text(stringResource(R.string.duration, trip.durationSeconds / SECONDS_PER_MINUTE))
        Text(stringResource(R.string.average, trip.averageSpeedKmh))
        Text(stringResource(R.string.max_speed, trip.maxSpeedKmh))
    }
}
