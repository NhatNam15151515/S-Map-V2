@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.safety.SpeedAlertKind
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus

@Composable
internal fun NavigationTurnVoiceEffect(state: NavigationState, speak: (String) -> Unit) {
    val context = LocalContext.current
    val lastGuidance = remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(state.status, state.activeRoute, state.currentStepIndex) {
        val route = state.activeRoute
        if (state.status != NavigationStatus.NAVIGATING || route == null) return@LaunchedEffect
        val key = route.hashCode() to state.currentStepIndex
        if (key == lastGuidance.value) return@LaunchedEffect
        lastGuidance.value = key
        val instruction = context.getString(maneuverResource(state.currentManeuver))
        speak(
            context.getString(
                R.string.navigation_voice_instruction,
                speechDistance(context, state.distanceToNextTurnMeters),
                instruction
            )
        )
    }
}

@Composable
internal fun SpeedAlertHapticEffect(state: NavigationState) {
    val haptic = LocalHapticFeedback.current
    val shouldWarn = state.status == NavigationStatus.NAVIGATING &&
        state.speedAlert.kind == SpeedAlertKind.OVERSPEED &&
        state.speedAlert.shouldSpeak &&
        state.speedAlert.limitKmh == state.activeSpeedLimitKmh
    LaunchedEffect(state.speedAlert.kind, state.speedAlert.shouldSpeak, state.activeSpeedLimitKmh) {
        if (shouldWarn) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
}

private fun maneuverResource(maneuver: TurnManeuver): Int = when (maneuver) {
    TurnManeuver.STRAIGHT -> R.string.navigation_maneuver_straight
    TurnManeuver.SLIGHT_LEFT -> R.string.navigation_maneuver_slight_left
    TurnManeuver.TURN_LEFT -> R.string.navigation_maneuver_left
    TurnManeuver.SHARP_LEFT -> R.string.navigation_maneuver_sharp_left
    TurnManeuver.SLIGHT_RIGHT -> R.string.navigation_maneuver_slight_right
    TurnManeuver.TURN_RIGHT -> R.string.navigation_maneuver_right
    TurnManeuver.SHARP_RIGHT -> R.string.navigation_maneuver_sharp_right
    TurnManeuver.U_TURN_LEFT -> R.string.navigation_maneuver_uturn_left
    TurnManeuver.U_TURN_RIGHT -> R.string.navigation_maneuver_uturn_right
    TurnManeuver.ROUNDABOUT -> R.string.navigation_maneuver_roundabout
    TurnManeuver.KEEP_LEFT -> R.string.navigation_maneuver_keep_left
    TurnManeuver.KEEP_RIGHT -> R.string.navigation_maneuver_keep_right
    TurnManeuver.ARRIVE -> R.string.navigation_maneuver_arrive
}

private fun speechDistance(context: Context, meters: Double): String = if (meters >= METERS_PER_KILOMETER) {
    context.getString(R.string.navigation_kilometers, meters / METERS_PER_KILOMETER)
} else {
    context.getString(R.string.navigation_meters, meters.toInt())
}

private const val METERS_PER_KILOMETER = 1_000.0
