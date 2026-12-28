@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.theme.SMapTheme

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun OfflineMapNotice(onDismiss: () -> Unit, onDownload: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.lg),
                verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
            ) {
                Text(stringResource(R.string.offline_notice_title), style = SMapTheme.typography.title)
                Text(
                    stringResource(R.string.offline_notice_message),
                    style = SMapTheme.typography.body,
                    color = SMapTheme.colors.mutedContent
                )
                SMapActionRow {
                    SMapButton(
                        text = stringResource(R.string.offline_notice_download),
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SMapButton(
                        text = stringResource(R.string.offline_notice_later),
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        variant = SMapButtonVariant.Text
                    )
                }
            }
        }
    }
}
