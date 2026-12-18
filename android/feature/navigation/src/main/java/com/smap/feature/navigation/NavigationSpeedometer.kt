@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.safety.SpeedAlertKind
import com.smap.core.navigation.NavigationState
import kotlin.math.roundToInt

@Composable
internal fun NavigationSpeedometer(
    state: NavigationState,
    uiState: SpeedometerUiState,
    onLimitSelected: (Int, GeoPoint, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    var showPicker by remember { mutableStateOf(false) }
    var awaitingSave by remember { mutableStateOf(false) }
    val canSaveLimit = state.snappedPosition != null && state.cameraBearingDeg != null
    val ringColor = speedRingColor(state)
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

    LiquidGlassSurface(
        modifier = modifier,
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay
    ) {
        SpeedometerContent(state, uiState, ringColor) { showPicker = true }
    }
    if (showPicker) {
        SpeedLimitPickerSheet(
            state = state,
            uiState = uiState,
            canSaveLimit = canSaveLimit,
            onDismiss = { showPicker = false },
            onLimitSelected = { limit, point, heading ->
                awaitingSave = true
                onLimitSelected(limit, point, heading)
            }
        )
    }
}

@Composable
private fun SpeedometerContent(
    state: NavigationState,
    uiState: SpeedometerUiState,
    ringColor: Color,
    openPicker: () -> Unit
) {
    Column(
        modifier = Modifier.padding(SMapTheme.spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            SpeedRing(state, ringColor)
            SpeedLimitControl(state.activeSpeedLimitKmh, openPicker)
        }
        if (state.matchedHazards.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                state.matchedHazards.take(MAX_VISIBLE_HAZARDS).forEach { matched ->
                    HazardBadge(matched.hazard.type, matched.aheadMeters)
                }
            }
        }
        uiState.lastSavedLimitKmh?.let { limit ->
            Text(
                text = stringResource(R.string.navigation_speed_saved, limit),
                style = SMapTheme.typography.label,
                color = SMapTheme.colors.primary
            )
        }
    }
}

@Composable
private fun SpeedLimitControl(speedLimitKmh: Int?, openPicker: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.navigation_speed_sign_label),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        SpeedLimitSign(speedLimitKmh, openPicker)
        LiquidGlassIconButton(
            onClick = openPicker,
            contentDescription = stringResource(R.string.navigation_speed_picker_open),
            icon = Icons.Default.Edit,
            modifier = Modifier.size(SMapTheme.spacing.iconButtonSize)
        )
    }
}

@Composable
private fun SpeedLimitPickerSheet(
    state: NavigationState,
    uiState: SpeedometerUiState,
    canSaveLimit: Boolean,
    onDismiss: () -> Unit,
    onLimitSelected: (Int, GeoPoint, Double) -> Unit
) {
    LiquidGlassBottomSheet(onDismissRequest = onDismiss) {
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
            enabled = canSaveLimit && !uiState.isSaving,
            onLimitSelected = { limit ->
                val point = state.snappedPosition
                val heading = state.cameraBearingDeg
                if (point != null && heading != null) onLimitSelected(limit, point, heading)
            }
        )
        SpeedLimitSaveStatus(uiState)
        Spacer(Modifier.size(SMapTheme.spacing.sm))
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.navigation_speed_picker_close))
        }
    }
}

@Composable
private fun SpeedRing(state: NavigationState, ringColor: Color) {
    Column(
        modifier = Modifier
            .size(SMapTheme.radius.speedometerDialSize)
            .clip(CircleShape)
            .background(SMapTheme.colors.glassSurface)
            .border(SMapTheme.spacing.xxs, ringColor, CircleShape)
            .padding(SMapTheme.spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.navigation_speed_value, state.currentSpeedKmh.roundToInt()),
            style = SMapTheme.typography.title,
            color = ringColor
        )
        Text(
            text = stringResource(R.string.navigation_speed_unit),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
    }
}

@Composable
private fun SpeedLimitSign(speedLimitKmh: Int?, onClick: () -> Unit) {
    val label = speedLimitKmh?.toString() ?: stringResource(R.string.navigation_speed_limit_unknown)
    val description = stringResource(R.string.navigation_speed_limit_content_description, label)
    Box(
        modifier = Modifier
            .size(SMapTheme.radius.speedLimitSignSize)
            .clip(CircleShape)
            .background(SMapTheme.colors.glassSurface)
            .border(SMapTheme.spacing.xxs, SMapTheme.colors.danger, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, style = SMapTheme.typography.title, color = SMapTheme.colors.content)
    }
}

@Composable
private fun HazardBadge(type: HazardType, aheadMeters: Double) {
    val (icon, label) = hazardContent(type)
    LiquidGlassPill {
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

@Composable
private fun speedRingColor(state: NavigationState): Color = if (
    state.speedAlert.kind == SpeedAlertKind.OVERSPEED &&
    state.speedAlert.limitKmh == state.activeSpeedLimitKmh
) {
    SMapTheme.colors.danger
} else {
    SMapTheme.colors.primary
}

private const val MAX_VISIBLE_HAZARDS = 2
