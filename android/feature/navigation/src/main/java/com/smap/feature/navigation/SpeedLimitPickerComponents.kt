@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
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
        SMapButton(
            text = stringResource(R.string.navigation_speed_original, limit),
            onClick = { onLimitSelected(limit) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(top = SMapTheme.spacing.sm),
            variant = SMapButtonVariant.Secondary
        )
    }
    val adjustableLimits = NavigationSpeedometerViewModel.SUPPORTED_SPEED_LIMITS.filterNot { it == originalLimit }
    adjustableLimits.chunked(OPTIONS_PER_ROW).forEach { row ->
        SMapActionRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = SMapTheme.spacing.sm)
        ) {
            row.forEach { limit ->
                SMapButton(
                    text = stringResource(R.string.navigation_speed_option, limit),
                    onClick = { onLimitSelected(limit) },
                    enabled = enabled
                )
            }
        }
    }
}

private const val OPTIONS_PER_ROW = 3
