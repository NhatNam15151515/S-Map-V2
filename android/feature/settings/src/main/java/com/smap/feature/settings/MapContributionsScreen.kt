@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import java.text.DateFormat
import java.util.Date

private enum class ContributionTab(val label: Int, val emptyMessage: Int) {
    SPEED(R.string.contribution_tab_speed, R.string.contribution_empty_speed),
    ADDED(R.string.contribution_tab_added, R.string.contribution_empty_added),
    EDITED(R.string.contribution_tab_edited, R.string.contribution_empty_edited)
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
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconButton(
                    onBack,
                    stringResource(DesignSystemR.string.common_back),
                    Icons.AutoMirrored.Filled.ArrowBack
                )
                Text(
                    stringResource(R.string.map_contributions),
                    modifier = Modifier.padding(start = SMapTheme.spacing.xs),
                    style = SMapTheme.typography.title
                )
            }
        }
        item { ContributionTabs(tab) { tab = it } }
        when (val snapshot = state) {
            MapContributionsState.Loading -> item {
                Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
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
    LiquidGlassPill(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalPadding = SMapTheme.spacing.xxs,
        tone = LiquidGlassTone.Surface
    ) {
        ContributionTab.entries.forEach { tab ->
            val active = tab == selected
            LiquidGlassSelectionSurface(
                selected = active,
                modifier = Modifier.weight(1f)
                    .heightIn(min = SMapTheme.spacing.iconButtonSize)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) }),
                horizontalPadding = SMapTheme.spacing.xxs,
                verticalPadding = SMapTheme.spacing.xs
            ) {
                Text(
                    stringResource(tab.label),
                    modifier = Modifier.align(Alignment.Center),
                    textAlign = TextAlign.Center,
                    style = SMapTheme.typography.body,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) SMapTheme.colors.content else SMapTheme.colors.mutedContent
                )
            }
        }
    }
}

@Composable
private fun ContributionList(state: MapContributionsState.Loaded, tab: ContributionTab) {
    val places = if (tab == ContributionTab.ADDED) state.added else state.edited
    val empty = if (tab == ContributionTab.SPEED) state.speeds.isEmpty() else places.isEmpty()
    if (empty) {
        ContributionMessage(tab.emptyMessage)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        if (tab == ContributionTab.SPEED) {
            state.speeds.forEach { entry ->
                ContributionCard(
                    title = stringResource(R.string.contribution_speed_value, entry.speedLimitKmh),
                    location = stringResource(R.string.contribution_coordinates, entry.lat, entry.lon),
                    timestamp = entry.createdAtMs,
                    sent = entry.isSynced
                )
            }
        } else {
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            stringResource(message),
            textAlign = TextAlign.Center,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent
        )
    }
}
