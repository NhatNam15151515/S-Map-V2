@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme

@Composable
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
                Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.offline_notice_download))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.offline_notice_later))
                }
            }
        }
    }
}
