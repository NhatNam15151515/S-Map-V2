@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.data.manifest.RemoteProvincePack
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.theme.SMapTheme

@Composable
internal fun ProvinceMapSheet(
    province: ProvinceBoundary,
    state: ProvinceMapState,
    model: ProvinceMapViewModel,
    onClose: () -> Unit
) {
    val downloadState = state.downloadStateOf(province.code)
    val errorRes = downloadState.errorMessage ?: state.errorMessage
    LiquidGlassBottomSheet(onDismissRequest = onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
            ProvincePackSummary(province, state.manifest[province.code])
            errorRes?.let {
                Text(stringResource(it), color = SMapTheme.colors.danger, style = SMapTheme.typography.body)
            }
            ProvinceDownloadControls(province.code, state, downloadState, model)
        }
    }
}

@Composable
private fun ProvincePackSummary(province: ProvinceBoundary, pack: RemoteProvincePack?) {
    Text(province.name, style = SMapTheme.typography.title, color = SMapTheme.colors.content)
    val formerNames = province.formerNames()
    if (formerNames.isNotEmpty()) {
        Text(
            text = stringResource(R.string.province_merged_from, formerNames.joinToString()),
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent
        )
    }
    Text(
        text = stringResource(
            R.string.province_pack_sizes,
            pack?.basePack?.sizeBytes.toMegabytes(),
            pack?.overlayPack?.sizeBytes.toMegabytes()
        ),
        style = SMapTheme.typography.body,
        color = SMapTheme.colors.mutedContent
    )
}

@Composable
private fun ProvinceDownloadControls(
    code: String,
    state: ProvinceMapState,
    downloadState: ProvinceDownloadState,
    model: ProvinceMapViewModel
) {
    val available = state.manifest[code]?.basePack != null
    val isInProgress = downloadState.phase == ProvinceDownloadPhase.DOWNLOADING ||
        downloadState.phase == ProvinceDownloadPhase.PAUSED ||
        downloadState.phase == ProvinceDownloadPhase.VERIFYING
    when {
        isInProgress -> DownloadProgressControls(code, downloadState, model)
        code in state.installed -> InstalledProvinceControls(code, available, model)
        else -> UninstalledProvinceControls(code, available, state.errorMessage == null, model)
    }
}

@Composable
private fun InstalledProvinceControls(code: String, available: Boolean, model: ProvinceMapViewModel) {
    SMapButton(
        text = stringResource(R.string.province_open),
        onClick = { model.open(code) },
        modifier = Modifier.fillMaxWidth()
    )
    SMapActionRow {
        SMapButton(
            text = stringResource(R.string.province_update),
            onClick = { model.download(code) },
            enabled = available,
            variant = SMapButtonVariant.Secondary,
            compact = true
        )
        SMapButton(
            text = stringResource(R.string.province_delete),
            onClick = { model.remove(code) },
            variant = SMapButtonVariant.Destructive,
            compact = true
        )
    }
}

@Composable
private fun UninstalledProvinceControls(
    code: String,
    available: Boolean,
    showUnavailableHint: Boolean,
    model: ProvinceMapViewModel
) {
    if (!available && showUnavailableHint) {
        Text(
            stringResource(R.string.province_pack_unavailable),
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent
        )
    }
    SMapButton(
        text = stringResource(R.string.province_download),
        enabled = available,
        onClick = { model.download(code) },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun DownloadProgressControls(
    code: String,
    downloadState: ProvinceDownloadState,
    model: ProvinceMapViewModel
) {
    val progress = downloadState.progress?.fraction ?: INDETERMINATE_PROGRESS
    val percent = (progress * PERCENT_MULTIPLIER).toInt()
    if (downloadState.phase == ProvinceDownloadPhase.VERIFYING) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(
            stringResource(R.string.province_download_verifying),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.content
        )
        return
    }
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    val statusText = if (downloadState.phase == ProvinceDownloadPhase.PAUSED) {
        stringResource(R.string.province_download_paused_progress, percent)
    } else {
        stringResource(R.string.province_download_progress, percent)
    }
    Text(statusText, style = SMapTheme.typography.label, color = SMapTheme.colors.content)
    SMapActionRow {
        if (downloadState.phase == ProvinceDownloadPhase.PAUSED) {
            SMapButton(
                text = stringResource(R.string.province_resume),
                onClick = { model.download(code, resume = true) },
                compact = true
            )
        } else {
            SMapButton(
                text = stringResource(R.string.province_pause),
                onClick = { model.pause(code) },
                variant = SMapButtonVariant.Text,
                compact = true
            )
        }
        SMapButton(
            text = stringResource(R.string.province_cancel),
            onClick = { model.cancel(code) },
            variant = SMapButtonVariant.Destructive,
            compact = true
        )
    }
}

@Composable
private fun Long?.toMegabytes(): String = this?.let {
    stringResource(R.string.province_size_mb, it / BYTES_PER_MEGABYTE)
} ?: stringResource(R.string.province_size_unknown)

private const val BYTES_PER_MEGABYTE = 1_048_576.0
private const val INDETERMINATE_PROGRESS = 0f
private const val PERCENT_MULTIPLIER = 100
