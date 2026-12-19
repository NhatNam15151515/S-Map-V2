@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.data.manifest.RemoteProvincePack
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.theme.SMapTheme

@Composable
internal fun ProvinceMapSheet(
    province: ProvinceBoundary,
    state: ProvinceMapState,
    model: ProvinceMapViewModel,
    onClose: () -> Unit
) {
    LiquidGlassBottomSheet(onDismissRequest = onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
            ProvincePackSummary(province, state.manifest[province.code])
            state.errorMessage?.let {
                Text(stringResource(it), color = SMapTheme.colors.danger, style = SMapTheme.typography.body)
            }
            ProvinceDownloadControls(province.code, state, model)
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
private fun ProvinceDownloadControls(code: String, state: ProvinceMapState, model: ProvinceMapViewModel) {
    val available = state.manifest[code]?.basePack != null
    val canDownload = available && state.downloadingCode == null
    if (state.downloadingCode == code && state.downloadPhase != ProvinceDownloadPhase.ERROR) {
        DownloadProgressControls(code, state, model)
    } else if (code in state.installed) {
        Button(onClick = { model.open(code) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.province_open))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
            TextButton(onClick = { model.download(code) }, enabled = canDownload) {
                Text(stringResource(R.string.province_update))
            }
            TextButton(onClick = { model.remove(code) }) {
                Text(stringResource(R.string.province_delete))
            }
        }
    } else {
        if (!available && state.errorMessage == null) {
            Text(
                stringResource(R.string.province_pack_unavailable),
                style = SMapTheme.typography.body,
                color = SMapTheme.colors.mutedContent
            )
        }
        Button(
            enabled = canDownload,
            onClick = { model.download(code) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.province_download))
        }
    }
}

@Composable
private fun DownloadProgressControls(code: String, state: ProvinceMapState, model: ProvinceMapViewModel) {
    val progress = state.progress?.fraction ?: INDETERMINATE_PROGRESS
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    Text(
        stringResource(R.string.province_download_progress, (progress * PERCENT_MULTIPLIER).toInt()),
        style = SMapTheme.typography.label,
        color = SMapTheme.colors.content
    )
    if (state.downloadPhase == ProvinceDownloadPhase.PAUSED) {
        Button(onClick = { model.download(code, resume = true) }) {
            Text(stringResource(R.string.province_resume))
        }
    } else {
        TextButton(onClick = model::pause) { Text(stringResource(R.string.province_pause)) }
    }
}

@Composable
private fun Long?.toMegabytes(): String = this?.let {
    stringResource(R.string.province_size_mb, it / BYTES_PER_MEGABYTE)
} ?: stringResource(R.string.province_size_unknown)

private const val BYTES_PER_MEGABYTE = 1_048_576.0
private const val INDETERMINATE_PROGRESS = 0f
private const val PERCENT_MULTIPLIER = 100
