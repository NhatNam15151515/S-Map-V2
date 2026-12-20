@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import dev.chrisbanes.haze.HazeState
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
fun BoxScope.NavigationHud(
    state: NavigationState,
    actions: NavigationHudActions = NavigationHudActions(),
    freeDrive: NavigationState? = null,
    hazeState: HazeState? = null
) {
    val guiding = state.activeRoute != null &&
        (state.status == NavigationStatus.NAVIGATING || state.status == NavigationStatus.REROUTING)
    if (guiding) {
        NavigationTurnVoiceEffect(state, actions.speakTurnInstruction)
        Column(
            Modifier.align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            TurnBanner(state, Modifier.fillMaxWidth(), hazeState)
            if (state.matchedHazards.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                    state.matchedHazards.take(MAX_VISIBLE_HAZARDS).forEach { matched ->
                        HazardBadge(matched.hazard.type, matched.aheadMeters, hazeState)
                    }
                }
            }
        }
        BottomEtaPill(
            state,
            actions.onStop,
            actions.onRecenter,
            Modifier.align(Alignment.BottomCenter).padding(bottom = SMapTheme.spacing.md),
            hazeState
        )
    }
    val speedometerPlacement = rememberSaveableStateHolder()
    val speedState = (if (guiding) state else freeDrive) ?: return
    if (actions.speedAlertsEnabled) {
        SpeedAlertEffect(speedBand(speedState), actions.speedAlerts, actions.speakOverspeed)
    }
    speedometerPlacement.SaveableStateProvider("navigation-speedometer") {
        NavigationSpeedometer(
            state = speedState,
            uiState = actions.speedometerState,
            onLimitSelected = actions.onSpeedLimitSelected,
            hazeState = hazeState
        )
    }
}

data class NavigationHudActions(
    val onStop: () -> Unit = {},
    val onRecenter: () -> Unit = {},
    val speedometerState: SpeedometerUiState = SpeedometerUiState(),
    val onSpeedLimitSelected: (Int, GeoPoint, Double) -> Unit = { _, _, _ -> },
    val speakTurnInstruction: (String) -> Unit = {},
    val speakOverspeed: (String) -> Unit = {},
    val speedAlertsEnabled: Boolean = true,
    val speedAlerts: SpeedAlertPreferences = SpeedAlertPreferences()
)

@Composable
private fun TurnBanner(state: NavigationState, modifier: Modifier, hazeState: HazeState?) {
    LiquidGlassPill(modifier, hazeState = hazeState) {
        ManeuverIcon(state.currentManeuver)
        Column(Modifier.weight(1f).padding(start = SMapTheme.spacing.sm)) {
            Text(
                text = stringResource(
                    R.string.navigation_turn_distance,
                    formatDistance(state.distanceToNextTurnMeters)
                ),
                style = SMapTheme.typography.title,
                color = SMapTheme.colors.content
            )
            Text(
                text = state.currentStreetName,
                style = SMapTheme.typography.body,
                color = SMapTheme.colors.content,
                maxLines = 1
            )
            state.nextManeuver?.takeIf { state.nextStreetName.isNotBlank() }?.let { nextManeuver ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.navigation_after),
                        style = SMapTheme.typography.label,
                        color = SMapTheme.colors.mutedContent
                    )
                    ManeuverIcon(nextManeuver, SMapTheme.spacing.md)
                    Text(
                        state.nextStreetName,
                        style = SMapTheme.typography.label,
                        color = SMapTheme.colors.mutedContent,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomEtaPill(
    state: NavigationState,
    onStop: () -> Unit,
    onRecenter: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    LiquidGlassPill(modifier, hazeState = hazeState) {
        EtaSummary(state)
        RecenterButton(onRecenter)
        StopButton(onStop)
    }
}

@Composable
private fun EtaSummary(state: NavigationState) {
    Column {
        Text(
            stringResource(R.string.navigation_eta, formatDuration(state.remainingDurationSeconds)),
            style = SMapTheme.typography.title,
            color = SMapTheme.colors.content
        )
        Text(
            stringResource(R.string.navigation_distance, formatDistance(state.remainingDistanceMeters)),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        Text(
            stringResource(R.string.navigation_arrival, arrivalTime(state.remainingDurationSeconds)),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.content
        )
    }
}

@Composable
private fun RecenterButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            Icons.Default.MyLocation,
            contentDescription = stringResource(R.string.navigation_recenter),
            tint = SMapTheme.colors.primary
        )
    }
}

@Composable
private fun StopButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            Icons.Default.Close,
            contentDescription = stringResource(R.string.navigation_stop),
            tint = SMapTheme.colors.danger
        )
    }
}

@Composable
private fun formatDistance(meters: Double): String = if (meters >= METERS_PER_KILOMETER) {
    stringResource(R.string.navigation_kilometers, meters / METERS_PER_KILOMETER)
} else {
    stringResource(R.string.navigation_meters, meters.toInt())
}

@Composable
private fun formatDuration(seconds: Double): String {
    val minutes = (seconds / SECONDS_PER_MINUTE).toInt().coerceAtLeast(0)
    val hours = minutes / MINUTES_PER_HOUR
    val remainingMinutes = minutes % MINUTES_PER_HOUR
    return if (hours > 0) {
        stringResource(R.string.navigation_hours_minutes, hours, remainingMinutes)
    } else {
        stringResource(R.string.navigation_minutes, remainingMinutes)
    }
}

@Composable
private fun arrivalTime(seconds: Double): String {
    val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
    return LocalTime.now().plusSeconds(seconds.toLong()).format(formatter)
}

private const val METERS_PER_KILOMETER = 1_000.0
private const val SECONDS_PER_MINUTE = 60.0
private const val MINUTES_PER_HOUR = 60

private const val MAX_VISIBLE_HAZARDS = 2
