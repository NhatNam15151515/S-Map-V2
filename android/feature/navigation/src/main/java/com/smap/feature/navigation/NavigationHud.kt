@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.core.navigation.SpeedLimitChoice
import com.smap.core.navigation.SpeedLimitConflict
import dev.chrisbanes.haze.HazeState
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            DraggableBottomEtaPill(
                state = state,
                actions = actions,
                hazeState = hazeState
            )
        }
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
            hazeState = hazeState,
            onLimitConflictChoice = actions.onSpeedLimitConflictChoice.takeIf { actions.speedAlertsEnabled }
        )
    }
}

data class NavigationHudActions(
    val onStop: () -> Unit = {},
    val onRecenter: () -> Unit = {},
    val speedometerState: SpeedometerUiState = SpeedometerUiState(),
    val onSpeedLimitSelected: (Int, GeoPoint, Double?) -> Unit = { _, _, _ -> },
    val speakTurnInstruction: (String) -> Unit = {},
    val speakOverspeed: (String) -> Unit = {},
    val speedAlertsEnabled: Boolean = true,
    val speedAlerts: SpeedAlertPreferences = SpeedAlertPreferences(),
    val onSpeedLimitConflictChoice: ((SpeedLimitConflict, SpeedLimitChoice) -> Unit)? = null
)

@Composable
private fun TurnBanner(state: NavigationState, modifier: Modifier, hazeState: HazeState?) {
    LiquidGlassSurface(
        modifier = modifier,
        hazeState = hazeState,
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            ManeuverIcon(state.currentManeuver)
            Column(Modifier.weight(1f)) {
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
}

@Composable
private fun BoxWithConstraintsScope.DraggableBottomEtaPill(
    state: NavigationState,
    actions: NavigationHudActions,
    hazeState: HazeState?
) {
    val containerConstraints = constraints
    val spacing = SMapTheme.spacing
    val bottomInsetPx = with(LocalDensity.current) { spacing.md.roundToPx() }
    var offsetX by remember(state.activeRoute) { mutableFloatStateOf(0f) }
    var offsetY by remember(state.activeRoute) { mutableFloatStateOf(0f) }
    var pillSize by remember(state.activeRoute) { mutableStateOf(IntSize.Zero) }
    val dragModifier = Modifier.pointerInput(state.activeRoute, containerConstraints, pillSize) {
        detectDragGestures { change, dragAmount ->
            change.consume()
            val maxOffsetX = ((containerConstraints.maxWidth - pillSize.width) / 2f).coerceAtLeast(0f)
            val maxOffsetUp = (containerConstraints.maxHeight - pillSize.height - bottomInsetPx).coerceAtLeast(0)
            offsetX = (offsetX + dragAmount.x).coerceIn(-maxOffsetX, maxOffsetX)
            offsetY = (offsetY + dragAmount.y).coerceIn(-maxOffsetUp.toFloat(), bottomInsetPx.toFloat())
        }
    }
    BottomEtaPill(
        state = state,
        actions = actions,
        modifier = Modifier.align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = spacing.md)
            .padding(bottom = spacing.md)
            .onSizeChanged { pillSize = it }
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) },
        dragModifier = dragModifier,
        hazeState = hazeState
    )
}

@Composable
private fun BottomEtaPill(
    state: NavigationState,
    actions: NavigationHudActions,
    modifier: Modifier,
    dragModifier: Modifier,
    hazeState: HazeState? = null
) {
    LiquidGlassSurface(
        modifier = modifier,
        hazeState = hazeState,
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EtaSummary(state, Modifier.weight(1f).then(dragModifier))
            RecenterButton(actions.onRecenter)
            StopButton(actions.onStop)
        }
    }
}

@Composable
private fun EtaSummary(state: NavigationState, modifier: Modifier) {
    Column(modifier) {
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
