@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.database.datastore.SpeedAlertTiming
import com.smap.core.database.datastore.UserPreferences
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.theme.SMapTheme

@Composable
fun SpeedAlertSettingsScreen(model: SettingsViewModel, onBack: () -> Unit) {
    val prefs by model.preferences.collectAsStateWithLifecycle(UserPreferences())
    val alerts = prefs.speedAlerts
    LazyColumn(
        contentPadding = PaddingValues(SMapTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiquidGlassIconButton(
                    onBack,
                    stringResource(DesignSystemR.string.common_back),
                    Icons.AutoMirrored.Filled.ArrowBack
                )
                Text(stringResource(R.string.speed_alert_settings), style = SMapTheme.typography.title)
            }
        }
        item {
            SettingsCard {
                Toggle(R.string.alerts, alerts.voiceEnabled, model::alerts)
                Toggle(R.string.speed_alert_vibration, alerts.vibrationEnabled, model::alertVibration)
                Toggle(R.string.speed_alert_flash, alerts.flashEnabled, model::alertFlash)
            }
        }
        item {
            SettingsCard {
                AlertTimingOption(R.string.speed_alert_near_wait, SpeedAlertTiming.NEAR_WAIT, alerts.nearMinutes) {
                    model.alertTiming(SpeedAlertTiming.NEAR_WAIT, it)
                }
                AlertTimingOption(
                    R.string.speed_alert_initial_warning,
                    SpeedAlertTiming.INITIAL_WARNING,
                    alerts.initialSeconds
                ) { model.alertTiming(SpeedAlertTiming.INITIAL_WARNING, it) }
                AlertTimingOption(
                    R.string.speed_alert_overspeed_repeat,
                    SpeedAlertTiming.OVERSPEED_REPEAT,
                    alerts.repeatSeconds
                ) { model.alertTiming(SpeedAlertTiming.OVERSPEED_REPEAT, it) }
            }
        }
        item {
            SettingsCard { Toggle(R.string.camera, prefs.aiSpeedSignCameraEnabled, model::camera) }
        }
    }
}

@Composable
private fun AlertTimingOption(
    @StringRes label: Int,
    timing: SpeedAlertTiming,
    selected: Int,
    onSelected: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val unit = if (timing == SpeedAlertTiming.NEAR_WAIT) R.string.speed_alert_minutes else R.string.speed_alert_seconds
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Box {
            TextButton(onClick = { expanded = true }) { Text(stringResource(unit, selected)) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                timing.options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(stringResource(unit, option)) },
                        onClick = {
                            expanded = false
                            onSelected(option)
                        }
                    )
                }
            }
        }
    }
}
