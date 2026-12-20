@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.theme.SMapTheme

@Composable
internal fun WaitingForLocation() {
    Text(
        text = stringResource(R.string.navigation_speed_waiting_for_gps),
        modifier = Modifier.padding(top = SMapTheme.spacing.xs),
        style = SMapTheme.typography.label,
        color = SMapTheme.colors.danger
    )
}

@Composable
internal fun SpeedLimitSaveStatus(state: SpeedometerUiState) {
    val message = when {
        state.isSaving -> R.string.navigation_speed_saving
        state.saveFailed -> R.string.navigation_speed_save_failed
        state.lastSavedLimitKmh != null -> R.string.navigation_speed_saved
        else -> null
    } ?: return
    val savedLimit = state.lastSavedLimitKmh
    val color = if (state.saveFailed) SMapTheme.colors.danger else SMapTheme.colors.primary
    Text(
        text = if (savedLimit != null && !state.isSaving && !state.saveFailed) {
            stringResource(message, savedLimit)
        } else {
            stringResource(message)
        },
        modifier = Modifier.padding(top = SMapTheme.spacing.sm),
        style = SMapTheme.typography.label,
        color = color
    )
}

@Composable
internal fun SpeedLimitOptions(
    enabled: Boolean,
    originalLimit: Int?,
    onLimitSelected: (Int) -> Unit
) {
    originalLimit?.let { limit ->
        OutlinedButton(
            onClick = { onLimitSelected(limit) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(top = SMapTheme.spacing.sm)
        ) {
            Text(stringResource(R.string.navigation_speed_original, limit))
        }
    }
    val adjustableLimits = NavigationSpeedometerViewModel.SUPPORTED_SPEED_LIMITS.filterNot { it == originalLimit }
    adjustableLimits.chunked(OPTIONS_PER_ROW).forEach { row ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = SMapTheme.spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            row.forEach { limit ->
                Button(
                    onClick = { onLimitSelected(limit) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.navigation_speed_option, limit))
                }
            }
        }
    }
}

private const val OPTIONS_PER_ROW = 3
