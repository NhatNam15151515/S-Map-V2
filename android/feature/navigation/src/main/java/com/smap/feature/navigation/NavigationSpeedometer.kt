@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.SpeedLimitChoice
import com.smap.core.navigation.SpeedLimitConflict
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

@Composable
internal fun NavigationSpeedometer(
    state: NavigationState,
    uiState: SpeedometerUiState,
    onLimitSelected: (Int, GeoPoint, Double?) -> Unit,
    hazeState: HazeState? = null,
    onLimitConflictChoice: ((SpeedLimitConflict, SpeedLimitChoice) -> Unit)? = null
) {
    var showPicker by remember { mutableStateOf(false) }
    var awaitingSave by remember { mutableStateOf(false) }
    val canSaveLimit = state.snappedPosition != null
    LaunchedEffect(awaitingSave, uiState.isSaving, uiState.lastSavedLimitKmh, uiState.saveFailed) {
        if (awaitingSave && !uiState.isSaving) {
            if (uiState.saveFailed) {
                awaitingSave = false
            } else if (uiState.lastSavedLimitKmh != null) {
                showPicker = false
                awaitingSave = false
            }
        }
    }

    DraggableSpeedSigns(state) { showPicker = true }
    if (showPicker) {
        SpeedLimitPickerSheet(
            state = state,
            uiState = uiState,
            canSaveLimit = canSaveLimit,
            hazeState = hazeState,
            onDismiss = { showPicker = false },
            onLimitSelected = { limit, point, heading ->
                awaitingSave = true
                onLimitSelected(limit, point, heading)
            }
        )
    } else if (onLimitConflictChoice != null) {
        state.speedLimitConflict?.let { conflict ->
            SpeedLimitConflictSheet(conflict, hazeState) { choice -> onLimitConflictChoice(conflict, choice) }
        }
    }
}

@Composable
private fun SpeedLimitConflictSheet(
    conflict: SpeedLimitConflict,
    hazeState: HazeState?,
    onChoose: (SpeedLimitChoice) -> Unit
) {
    var handled by remember(conflict) { mutableStateOf(false) }
    if (handled) return
    val choose: (SpeedLimitChoice) -> Unit = { choice ->
        if (!handled) {
            handled = true
            onChoose(choice)
        }
    }
    LiquidGlassBottomSheet(onDismissRequest = { choose(SpeedLimitChoice.ROAD) }, hazeState = hazeState) {
        Text(
            text = stringResource(R.string.navigation_speed_conflict_title),
            style = SMapTheme.typography.title,
            color = SMapTheme.colors.content
        )
        SMapActionRow {
            SMapButton(
                text = stringResource(R.string.navigation_speed_conflict_road, conflict.roadLimitKmh),
                onClick = { choose(SpeedLimitChoice.ROAD) }
            )
            SMapButton(
                text = stringResource(R.string.navigation_speed_conflict_personal, conflict.personalLimitKmh),
                onClick = { choose(SpeedLimitChoice.PERSONAL) },
                variant = SMapButtonVariant.Secondary
            )
        }
    }
}

@Composable
private fun DraggableSpeedSigns(state: NavigationState, openPicker: () -> Unit) {
    var horizontal by rememberSaveable { mutableFloatStateOf(0f) }
    var vertical by rememberSaveable { mutableFloatStateOf(DEFAULT_VERTICAL_POSITION) }
    var scale by rememberSaveable { mutableFloatStateOf(1f) }
    val dialSize = SMapTheme.radius.speedometerDialSize
    val signSize = SMapTheme.radius.speedLimitSignSize
    val gap = SMapTheme.spacing.xs
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().padding(SMapTheme.spacing.sm)) {
        val availableWidth = maxWidth
        val availableHeight = maxHeight
        val travelX = (availableWidth - dialSize * scale).coerceAtLeast(Dp(0f))
        val travelY = (availableHeight - (dialSize + signSize + gap) * scale)
            .coerceAtLeast(Dp(0f))
        Column(
            modifier = Modifier
                .absoluteOffset(x = travelX * horizontal, y = travelY * vertical)
                .pointerInput(availableWidth, availableHeight, density) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val width = (availableWidth - dialSize * scale).toPx().coerceAtLeast(1f)
                        val height = (availableHeight - (dialSize + signSize + gap) * scale)
                            .toPx().coerceAtLeast(1f)
                        horizontal = (horizontal + pan.x / width).coerceIn(0f, 1f)
                        vertical = (vertical + pan.y / height).coerceIn(0f, 1f)
                        scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap * scale)
        ) {
            SpeedLimitSign(state.activeSpeedLimitKmh, scale, openPicker)
            SpeedRing(state, speedRingColor(state), scale)
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun SpeedLimitPickerSheet(
    state: NavigationState,
    uiState: SpeedometerUiState,
    canSaveLimit: Boolean,
    hazeState: HazeState?,
    onDismiss: () -> Unit,
    onLimitSelected: (Int, GeoPoint, Double?) -> Unit
) {
    LiquidGlassBottomSheet(onDismissRequest = onDismiss, hazeState = hazeState) {
        Text(
            text = stringResource(R.string.navigation_speed_picker_title),
            style = SMapTheme.typography.title,
            color = SMapTheme.colors.content
        )
        Text(
            text = stringResource(R.string.navigation_speed_picker_hint),
            modifier = Modifier.padding(top = SMapTheme.spacing.xs),
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent
        )
        if (!canSaveLimit) WaitingForLocation()
        SpeedLimitOptions(
            originalLimit = state.originalSpeedLimitKmh,
            enabled = canSaveLimit && !uiState.isSaving,
            onLimitSelected = { limit ->
                val point = state.snappedPosition
                val heading = state.travelBearingDeg ?: state.cameraBearingDeg
                if (point != null) onLimitSelected(limit, point, heading)
            }
        )
        SpeedLimitSaveStatus(uiState)
        Spacer(Modifier.size(SMapTheme.spacing.sm))
        SMapButton(
            text = stringResource(R.string.navigation_speed_picker_close),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            variant = SMapButtonVariant.Secondary
        )
    }
}

@Composable
private fun SpeedRing(state: NavigationState, ringColor: Color, scale: Float) {
    Column(
        modifier = Modifier
            .size(SMapTheme.radius.speedometerDialSize * scale)
            .clip(CircleShape)
            .background(Color.White)
            .border(SMapTheme.spacing.xxs, ringColor, CircleShape)
            .padding(SMapTheme.spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.navigation_speed_value, state.currentSpeedKmh.roundToInt()),
            style = SMapTheme.typography.title.let { it.copy(fontSize = it.fontSize * scale) },
            color = Color.Black
        )
    }
}

@Composable
private fun SpeedLimitSign(speedLimitKmh: Int?, scale: Float, onClick: () -> Unit) {
    val label = speedLimitKmh?.toString() ?: stringResource(R.string.navigation_speed_limit_unknown)
    val description = stringResource(R.string.navigation_speed_limit_content_description, label)
    val actionLabel = stringResource(R.string.navigation_speed_picker_open)
    Box(
        modifier = Modifier
            .size(SMapTheme.radius.speedLimitSignSize * scale)
            .clip(CircleShape)
            .background(Color.White)
            .border(SMapTheme.spacing.xxs, ColorTokens.light.danger, CircleShape)
            .clickable(onClickLabel = actionLabel, onClick = onClick)
            .semantics {
                contentDescription = actionLabel
                stateDescription = description
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = SMapTheme.typography.title.let { it.copy(fontSize = it.fontSize * scale) },
            color = Color.Black
        )
    }
}

@Composable
internal fun HazardBadge(type: HazardType, aheadMeters: Double, hazeState: HazeState? = null) {
    val (icon, label) = hazardContent(type)
    LiquidGlassPill(hazeState = hazeState) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(SMapTheme.spacing.md),
            tint = SMapTheme.colors.danger
        )
        Text(
            text = stringResource(
                R.string.navigation_hazard_badge,
                stringResource(label),
                aheadMeters.roundToInt()
            ),
            modifier = Modifier.padding(start = SMapTheme.spacing.xxs),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.content
        )
    }
}

@Composable
private fun hazardContent(type: HazardType): Pair<ImageVector, Int> = when (type) {
    HazardType.SPEED_CAMERA -> Icons.Default.CameraAlt to R.string.navigation_hazard_camera
    HazardType.RAILWAY_CROSSING -> Icons.Default.Train to R.string.navigation_hazard_railway
    HazardType.SHARP_CURVE -> Icons.Default.Warning to R.string.navigation_hazard_sharp_curve
    HazardType.ROUNDABOUT -> Icons.Default.Warning to R.string.navigation_hazard_roundabout
    HazardType.TUNNEL -> Icons.Default.Warning to R.string.navigation_hazard_tunnel
    HazardType.FERRY -> Icons.Default.Warning to R.string.navigation_hazard_ferry
    HazardType.U_TURN -> Icons.Default.Warning to R.string.navigation_hazard_u_turn
}

private fun speedRingColor(state: NavigationState): Color = when (speedBand(state)) {
    SpeedBand.UNKNOWN -> ColorTokens.locationDot
    SpeedBand.BELOW -> ColorTokens.speedBelowLimit
    SpeedBand.NEAR -> ColorTokens.speedNearLimit
    SpeedBand.OVER -> ColorTokens.light.danger
}

private const val DEFAULT_VERTICAL_POSITION = 0.52f
private const val MIN_SCALE = 0.9f
private const val MAX_SCALE = 1.6f
