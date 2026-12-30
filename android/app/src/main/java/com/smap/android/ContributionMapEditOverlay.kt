@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import dev.chrisbanes.haze.HazeState

private val DOT_SIZE = 10.dp

@Composable
internal fun ContributionEditTopBanner(
    session: ContributionMapEditSession,
    callbacks: ContributionMapEditCallbacks,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    LiquidGlassSurface(
        shape = SMapTheme.radius.card,
        hazeState = hazeState,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm)
    ) {
        when (session) {
            is ContributionMapEditSession.Poi -> SinglePointBannerRow(
                label = session.label.ifBlank { formatEditCoord(session.point) },
                onClick = { callbacks.onPickSlot(ContributionEditSlot.PRIMARY) }
            )
            is ContributionMapEditSession.Lane -> TwoPointSegmentBanner(
                startLabel = session.startLabel.ifBlank { stringResource(R.string.contribution_edit_start_slot) },
                endLabel = session.endLabel.ifBlank { stringResource(R.string.contribution_edit_end_slot) },
                hintText = if (session.isDirectFallback) {
                    stringResource(R.string.contribution_edit_segment_reverse_hint)
                } else {
                    stringResource(R.string.contribution_edit_lane_hint)
                },
                onPickStart = { callbacks.onPickSlot(ContributionEditSlot.PRIMARY) },
                onPickEnd = { callbacks.onPickSlot(ContributionEditSlot.SECONDARY) },
                onReverse = { callbacks.onUpdateSession(session.reversed()) }
            )
            is ContributionMapEditSession.Speed -> TwoPointSegmentBanner(
                startLabel = session.startLabel.ifBlank { stringResource(R.string.contribution_edit_start_slot) },
                endLabel = session.endLabel.ifBlank { stringResource(R.string.contribution_edit_end_slot) },
                hintText = when {
                    session.endPoint == null -> stringResource(R.string.contribution_edit_speed_pick_end_hint)
                    session.isDirectFallback -> stringResource(R.string.contribution_edit_segment_reverse_hint)
                    else -> null
                },
                onPickStart = { callbacks.onPickSlot(ContributionEditSlot.PRIMARY) },
                onPickEnd = { callbacks.onPickSlot(ContributionEditSlot.SECONDARY) },
                onReverse = { callbacks.onUpdateSession(session.reversed()) }
            )
        }
    }
}

@Composable
private fun SinglePointBannerRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = null,
            tint = SMapTheme.colors.danger
        )
        Text(
            text = label,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun TwoPointSegmentBanner(
    startLabel: String,
    endLabel: String,
    hintText: String?,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onReverse: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                SlotLine(dotColor = ColorTokens.locationDot, text = startLabel, onClick = onPickStart)
                SlotLine(dotColor = SMapTheme.colors.danger, text = endLabel, onClick = onPickEnd)
            }
            LiquidGlassIconButton(
                icon = Icons.Default.SwapVert,
                contentDescription = stringResource(R.string.contribution_edit_reverse),
                onClick = onReverse
            )
        }
        if (!hintText.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
                modifier = Modifier.padding(horizontal = SMapTheme.spacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = SMapTheme.colors.mutedContent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = hintText,
                    style = SMapTheme.typography.label,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SlotLine(dotColor: Color, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SMapTheme.radius.input)
            .background(SMapTheme.colors.surface.copy(alpha = 0.4f))
            .clickable(onClick = onClick)
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Box(
            modifier = Modifier
                .size(DOT_SIZE)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = text,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
