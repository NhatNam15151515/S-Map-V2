@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.data.wallpaper.LocalWallpaper
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme

private const val WALLPAPER_GRID_COLUMNS = 3

private data class WallpaperGridActions(
    val onSelect: (String?) -> Unit,
    val onAddPhoto: () -> Unit,
    val onDeleteRequest: (LocalWallpaper) -> Unit
)

@Composable
fun WallpaperSettingsScreen(
    model: WallpaperViewModel,
    onBack: () -> Unit,
    @DrawableRes defaultLogoRes: Int? = null,
    bottomContentPadding: Dp = SMapTheme.spacing.md
) {
    val state by model.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<LocalWallpaper?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            model.importUri(context.contentResolver, uri)
        }
    }
    val launchPicker: () -> Unit = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = SMapTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        WallpaperHeader(
            onBack = onBack,
            onAddPhoto = launchPicker,
            modifier = Modifier.padding(top = SMapTheme.spacing.md)
        )
        Text(
            text = stringResource(R.string.wallpaper_hint),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent,
            modifier = Modifier.padding(horizontal = SMapTheme.spacing.xxs)
        )
        if (state.isImporting) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().clip(SMapTheme.radius.pill),
                color = SMapTheme.colors.primary
            )
        }
        if (state.importError) {
            WallpaperErrorBanner(onDismiss = model::dismissError)
        }
        WallpaperGrid(
            state = state,
            defaultLogoRes = defaultLogoRes,
            bottomContentPadding = bottomContentPadding,
            actions = WallpaperGridActions(
                onSelect = model::selectWallpaper,
                onAddPhoto = launchPicker,
                onDeleteRequest = { pendingDelete = it }
            ),
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }

    pendingDelete?.let { target ->
        WallpaperDeleteDialog(
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                model.deleteWallpaper(target.fileName)
            }
        )
    }
}

@Composable
private fun WallpaperGrid(
    state: WallpaperUiState,
    @DrawableRes defaultLogoRes: Int?,
    bottomContentPadding: Dp,
    actions: WallpaperGridActions,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(WALLPAPER_GRID_COLUMNS),
        modifier = modifier,
        contentPadding = PaddingValues(bottom = bottomContentPadding + SMapTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        item(key = "default") {
            DefaultWallpaperTile(
                selected = state.selectedFileName == null,
                defaultLogoRes = defaultLogoRes,
                onClick = { actions.onSelect(null) }
            )
        }
        item(key = "add_photo") {
            AddWallpaperTile(onClick = actions.onAddPhoto)
        }
        items(state.items, key = { it.fileName }) { item ->
            LocalWallpaperTile(
                item = item,
                selected = state.selectedFileName == item.fileName,
                onSelect = { actions.onSelect(item.fileName) },
                onDeleteRequest = { actions.onDeleteRequest(item) }
            )
        }
    }
}

@Composable
private fun WallpaperDeleteDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wallpaper_delete_confirm_title)) },
        text = { Text(stringResource(R.string.wallpaper_delete_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.wallpaper_delete_confirm), color = SMapTheme.colors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(DesignSystemR.string.common_cancel))
            }
        }
    )
}

@Composable
private fun WallpaperHeader(
    onBack: () -> Unit,
    onAddPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = SMapTheme.radius.card
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassIconButton(
                onClick = onBack,
                contentDescription = stringResource(DesignSystemR.string.common_back),
                icon = Icons.AutoMirrored.Filled.ArrowBack
            )
            Text(
                text = stringResource(R.string.wallpaper_picker_title),
                style = SMapTheme.typography.title,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = SMapTheme.spacing.xs)
            )
            LiquidGlassIconButton(
                onClick = onAddPhoto,
                contentDescription = stringResource(R.string.wallpaper_add_action),
                icon = Icons.Default.Add
            )
        }
    }
}

@Composable
private fun WallpaperErrorBanner(onDismiss: () -> Unit) {
    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Text(
                text = stringResource(R.string.wallpaper_import_error),
                style = SMapTheme.typography.label,
                color = SMapTheme.colors.danger,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(DesignSystemR.string.close),
                    tint = SMapTheme.colors.mutedContent
                )
            }
        }
    }
}
