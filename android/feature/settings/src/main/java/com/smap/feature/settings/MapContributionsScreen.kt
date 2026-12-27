@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import java.text.DateFormat
import java.util.Date

private enum class ContributionTab(val label: Int, val emptyMessage: Int) {
    SPEED(R.string.contribution_tab_speed, R.string.contribution_empty_speed),
    ADDED(R.string.contribution_tab_added, R.string.contribution_empty_added),
    EDITED(R.string.contribution_tab_edited, R.string.contribution_empty_edited),
    LANES(R.string.contribution_tab_lanes, R.string.contribution_empty_lanes)
}

@Composable
fun MapContributionsScreen(
    model: MapContributionsViewModel,
    onBack: () -> Unit,
    bottomContentPadding: Dp = SMapTheme.spacing.md
) {
    val state by model.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ContributionTab.SPEED) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = SMapTheme.spacing.md),
        contentPadding = PaddingValues(
            top = SMapTheme.spacing.md,
            bottom = bottomContentPadding + SMapTheme.spacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = SMapTheme.radius.card
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassIconButton(
                        onBack,
                        stringResource(DesignSystemR.string.common_back),
                        Icons.AutoMirrored.Filled.ArrowBack
                    )
                    Text(
                        stringResource(R.string.map_contributions),
                        modifier = Modifier.weight(1f).padding(horizontal = SMapTheme.spacing.xs),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = SMapTheme.typography.title
                    )
                    Spacer(Modifier.size(SMapTheme.spacing.iconButtonSize))
                }
            }
        }
        item { ContributionTabs(tab) { tab = it } }
        when (val snapshot = state) {
            MapContributionsState.Loading -> item {
                Box(
                    Modifier.fillParentMaxWidth().padding(vertical = SMapTheme.spacing.xxl),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = SMapTheme.colors.primary)
                }
            }
            MapContributionsState.Unavailable -> item {
                ContributionMessage(R.string.contribution_unavailable)
            }
            is MapContributionsState.Loaded -> item {
                ContributionList(snapshot, tab)
            }
        }
    }
}

@Composable
private fun ContributionTabs(selected: ContributionTab, onSelect: (ContributionTab) -> Unit) {
    val selectedIndex = ContributionTab.entries.indexOf(selected).coerceAtLeast(0)
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = tween(durationMillis = SMapTheme.motion.standardMillis, easing = FastOutSlowInEasing),
        label = "contributionTabSelection"
    )
    LiquidGlassPill(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalPadding = SMapTheme.spacing.xxs,
        tone = LiquidGlassTone.Surface
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(SMapTheme.spacing.segmentedTabHeight)
        ) {
            val tabWidth = maxWidth / ContributionTab.entries.size
            LiquidGlassSelectionSurface(
                selected = true,
                modifier = Modifier
                    .offset { IntOffset(x = (tabWidth * animatedIndex).roundToPx(), y = 0) }
                    .width(tabWidth)
                    .fillMaxHeight(),
                shape = SMapTheme.radius.pill,
                includeContentPadding = false
            ) {}
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                ContributionTab.entries.forEach { tab ->
                    val active = tab == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(SMapTheme.radius.pill)
                            .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                            .padding(horizontal = SMapTheme.spacing.xs),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(tab.label),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = SMapTheme.typography.label,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContributionList(state: MapContributionsState.Loaded, tab: ContributionTab) {
    val empty = when (tab) {
        ContributionTab.SPEED -> state.speeds.isEmpty()
        ContributionTab.ADDED -> state.added.isEmpty()
        ContributionTab.EDITED -> state.edited.isEmpty()
        ContributionTab.LANES -> state.lanes.isEmpty()
    }
    if (empty) {
        ContributionMessage(tab.emptyMessage)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        when (tab) {
            ContributionTab.SPEED -> state.speeds.forEach { entry ->
                ContributionCard(
                    title = stringResource(R.string.contribution_speed_value, entry.speedLimitKmh),
                    location = stringResource(R.string.contribution_coordinates, entry.lat, entry.lon),
                    timestamp = entry.createdAtMs,
                    sent = entry.isSynced
                )
            }
            ContributionTab.LANES -> state.lanes.forEach { entry ->
                val specTitle = lanePresetLabel(entry.lanesSpec)
                val suffix = if (entry.isBridge) " · ${stringResource(R.string.contribution_lane_bridge_tag)}" else ""
                ContributionCard(
                    title = "$specTitle$suffix",
                    location = stringResource(R.string.contribution_coordinates, entry.lat, entry.lon),
                    timestamp = entry.createdAtMs,
                    sent = entry.isSynced
                )
            }
            ContributionTab.ADDED, ContributionTab.EDITED -> {
                val places = if (tab == ContributionTab.ADDED) state.added else state.edited
                places.forEach { entry ->
                    val address = entry.address.ifBlank {
                        listOf(entry.houseNumber, entry.street).filter(String::isNotBlank).joinToString(" ")
                    }
                    val location = address.ifBlank {
                        stringResource(R.string.contribution_coordinates, entry.lat, entry.lon)
                    }
                    ContributionCard(
                        title = entry.name,
                        location = location,
                        timestamp = entry.updatedAtMs,
                        sent = entry.isSynced
                    )
                }
            }
        }
    }
}

@Composable
private fun lanePresetLabel(spec: String): String = when (spec.trim().lowercase()) {
    "mixed" -> stringResource(R.string.contribution_lane_preset_mixed)
    "moto_right" -> stringResource(R.string.contribution_lane_preset_moto_right)
    "bridge_left" -> stringResource(R.string.contribution_lane_preset_bridge_left)
    "bridge_right" -> stringResource(R.string.contribution_lane_preset_bridge_right)
    else -> spec
}

@Composable
private fun ContributionCard(title: String, location: String, timestamp: Long, sent: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale, timestamp) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(timestamp))
    }
    SettingsCard {
        Text(title, style = SMapTheme.typography.body, color = SMapTheme.colors.content)
        Text(location, style = SMapTheme.typography.label, color = SMapTheme.colors.mutedContent)
        Text(
            stringResource(if (sent) R.string.contribution_sent_date else R.string.contribution_saved_date, date),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
    }
}

@Composable
private fun ContributionMessage(message: Int) {
    SettingsCard {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = SMapTheme.spacing.xl),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(message),
                textAlign = TextAlign.Center,
                style = SMapTheme.typography.body,
                color = SMapTheme.colors.mutedContent
            )
        }
    }
}
