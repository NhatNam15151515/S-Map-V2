@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.navigation.NavigationState
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal enum class SpeedBand { UNKNOWN, BELOW, NEAR, OVER }

internal fun speedBand(state: NavigationState): SpeedBand {
    val limit = state.activeSpeedLimitKmh ?: return SpeedBand.UNKNOWN
    val margin = limit - state.currentSpeedKmh
    return when {
        margin < 0.0 -> SpeedBand.OVER
        margin <= NEAR_LIMIT_MARGIN_KMH -> SpeedBand.NEAR
        else -> SpeedBand.BELOW
    }
}

@Composable
internal fun SpeedAlertEffect(band: SpeedBand, settings: SpeedAlertPreferences, speak: (String) -> Unit) {
    val context = LocalContext.current
    val latestSpeak = rememberUpdatedState(speak)
    val alpha = remember(band, settings) { Animatable(0f) }
    val flashColor = if (band == SpeedBand.OVER) ColorTokens.light.danger else ColorTokens.speedNearLimit
    val border = SMapTheme.spacing.sm
    LaunchedEffect(band, context, settings) {
        when (band) {
            SpeedBand.NEAR -> {
                if (!settings.flashEnabled) return@LaunchedEffect
                val interval = settings.nearMinutes * MILLIS_PER_MINUTE
                delay(interval)
                while (true) {
                    alpha.pulse(NEAR_LIMIT_PULSE_MS)
                    delay(interval - NEAR_LIMIT_PULSE_MS)
                }
            }
            SpeedBand.OVER -> {
                if (settings.voiceEnabled) {
                    latestSpeak.value(context.getString(R.string.navigation_speed_voice_overspeed))
                }
                coroutineScope {
                    if (settings.vibrationEnabled) {
                        launch {
                            context.getSystemService(Vibrator::class.java)
                                ?.vibrateFor(settings.initialSeconds * MILLIS_PER_SECOND)
                        }
                    }
                    if (settings.flashEnabled) {
                        repeat(settings.initialSeconds) { alpha.pulse(INITIAL_OVERSPEED_PULSE_MS) }
                    }
                }
                if (!settings.flashEnabled) return@LaunchedEffect
                val interval = settings.repeatSeconds * MILLIS_PER_SECOND
                delay(interval)
                while (true) {
                    repeat(OVERSPEED_REPEAT_PULSES) { alpha.pulse(OVERSPEED_REPEAT_PULSE_MS) }
                    delay(interval - OVERSPEED_REPEAT_PULSES * OVERSPEED_REPEAT_PULSE_MS)
                }
            }
            else -> Unit
        }
    }

    Box(
        Modifier.fillMaxSize().drawBehind {
            val width = border.toPx()
            if (alpha.value > 0f && size.width > width && size.height > width) {
                drawRoundRect(
                    color = flashColor,
                    topLeft = Offset(width / 2, width / 2),
                    size = Size(size.width - width, size.height - width),
                    cornerRadius = CornerRadius(width),
                    alpha = alpha.value,
                    style = Stroke(width)
                )
            }
        }
    )
}

private suspend fun Vibrator.vibrateFor(durationMs: Long) {
    vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
    try {
        delay(durationMs)
    } finally {
        cancel()
    }
}

private suspend fun Animatable<Float, *>.pulse(durationMs: Int) {
    animateTo(BORDER_ALPHA, tween(durationMs / 2))
    animateTo(0f, tween(durationMs / 2))
}

private const val NEAR_LIMIT_MARGIN_KMH = 5.0
private const val MILLIS_PER_MINUTE = 60_000L
private const val MILLIS_PER_SECOND = 1_000L
private const val NEAR_LIMIT_PULSE_MS = 2_000
private const val INITIAL_OVERSPEED_PULSE_MS = 1_000
private const val OVERSPEED_REPEAT_PULSES = 2
private const val OVERSPEED_REPEAT_PULSE_MS = 500
private const val BORDER_ALPHA = 0.35f
