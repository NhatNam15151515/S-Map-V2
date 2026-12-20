@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.navigation.WaypointSkipProposal
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList")
internal fun WaypointSkipBanner(
    proposal: WaypointSkipProposal,
    labels: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    val spacing = SMapTheme.spacing
    var selected by remember(proposal) { mutableStateOf(proposal.waypointIndices.toSet()) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(proposal) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    LiquidGlassSurface(modifier.fillMaxWidth(), hazeState = hazeState) {
        Column(
            Modifier.padding(spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.xs)
        ) {
            Text(stringResource(R.string.waypoint_skip_title), style = SMapTheme.typography.title)
            Text(stringResource(R.string.waypoint_skip_select), style = SMapTheme.typography.body)
            LazyColumn(Modifier.heightIn(max = spacing.iconButtonSize * 3)) {
                items(proposal.waypointIndices, key = { it }) { index ->
                    val label = labels.getOrNull(index).orEmpty()
                    val checked = index in selected
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = spacing.iconButtonSize)
                            .toggleable(checked, role = Role.Checkbox) {
                                selected = if (it) selected + index else selected - index
                            },
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked, onCheckedChange = null)
                        val waypointLabel = if (label.isBlank()) {
                            stringResource(R.string.waypoint_skip_number, index + 1)
                        } else {
                            stringResource(R.string.waypoint_skip_named, index + 1, label)
                        }
                        Text(waypointLabel)
                    }
                }
            }
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.waypoint_skip_cancel)) }
                Button(onClick = { onConfirm(selected) }, enabled = selected.isNotEmpty()) {
                    Text(stringResource(R.string.waypoint_skip_confirm))
                }
            }
        }
    }
}
