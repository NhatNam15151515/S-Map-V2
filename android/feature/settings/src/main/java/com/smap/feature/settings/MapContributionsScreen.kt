@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.settings

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.poi.ContributionLifecycleStatus

private enum class ContributionTab(val label: Int, val emptyMessage: Int) {
    SPEED(R.string.contribution_tab_speed, R.string.contribution_empty_speed),
    ADDED(R.string.contribution_tab_added, R.string.contribution_empty_added),
    EDITED(R.string.contribution_tab_edited, R.string.contribution_empty_edited),
    LANES(R.string.contribution_tab_lanes, R.string.contribution_empty_lanes)
}

@Composable
@Suppress("LongMethod")
fun MapContributionsScreen(
    model: MapContributionsViewModel,
    onBack: () -> Unit,
    bottomContentPadding: Dp = SMapTheme.spacing.md,
    onEditOnMap: (ContributionEditRequest) -> Unit = {},
    miniMap: @Composable (ContributionMiniMapSpec) -> Unit = {}
) {
    val state by model.state.collectAsStateWithLifecycle()
    val noticeRes by model.notice.collectAsStateWithLifecycle()
    val activeTarget by model.selectedTarget.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ContributionTab.SPEED) }

    LaunchedEffect(Unit) { model.refreshReviews() }

    val loaded = state as? MapContributionsState.Loaded
    if (loaded != null && activeTarget != null) {
        val target = activeTarget!!
        ContributionDetailScreen(
            snapshot = loaded,
            target = target,
            miniMap = miniMap,
            actions = ContributionDetailActions(
                onBack = model::closeDetail,
                onSubmit = { model.submitContribution(target.kind, target.clientId) },
                onWithdraw = { model.withdrawContribution(target.kind, target.clientId) },
                onEdit = {
                    resolveEditRequest(loaded, target)?.let(onEditOnMap)
                },
                onDelete = {
                    model.deleteContribution(target.kind, target.clientId)
                    model.closeDetail()
                }
            ),
            bottomContentPadding = bottomContentPadding
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = SMapTheme.spacing.md),
        contentPadding = PaddingValues(
            top = SMapTheme.spacing.md,
            bottom = bottomContentPadding + SMapTheme.spacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { ContributionsHeader(onBack) }
        item { ContributionTabs(tab) { tab = it } }
        noticeRes?.let { msgRes ->
            item {
                LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.card) {
                    Text(
                        text = stringResource(msgRes),
                        modifier = Modifier.padding(SMapTheme.spacing.sm),
                        style = SMapTheme.typography.label,
                        color = SMapTheme.colors.danger
                    )
                }
            }
        }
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
                ContributionList(
                    snapshot = snapshot,
                    tab = tab,
                    onOpenDetail = model::openDetail,
                    onQuickSubmit = model::submitContribution
                )
            }
        }
    }
}

@Composable
private fun ContributionsHeader(onBack: () -> Unit) {
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.card) {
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
                            .padding(horizontal = SMapTheme.spacing.xxs),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(tab.label),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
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
private fun ContributionList(
    snapshot: MapContributionsState.Loaded,
    tab: ContributionTab,
    onOpenDetail: (ContributionKind, String) -> Unit,
    onQuickSubmit: (ContributionKind, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        when (tab) {
            ContributionTab.SPEED -> if (snapshot.speeds.isEmpty()) {
                ContributionMessage(tab.emptyMessage)
            } else {
                snapshot.speeds.forEach { speed ->
                    SpeedContributionItem(
                        item = speed,
                        onOpen = { onOpenDetail(ContributionKind.SPEED, speed.clientId) },
                        onSubmit = { onQuickSubmit(ContributionKind.SPEED, speed.clientId) }
                    )
                }
            }
            ContributionTab.ADDED -> if (snapshot.added.isEmpty()) {
                ContributionMessage(tab.emptyMessage)
            } else {
                snapshot.added.forEach { poi ->
                    PoiContributionItem(
                        item = poi,
                        onOpen = { onOpenDetail(ContributionKind.POI_ADDED, poi.clientId) },
                        onSubmit = { onQuickSubmit(ContributionKind.POI_ADDED, poi.clientId) }
                    )
                }
            }
            ContributionTab.EDITED -> if (snapshot.edited.isEmpty()) {
                ContributionMessage(tab.emptyMessage)
            } else {
                snapshot.edited.forEach { poi ->
                    PoiContributionItem(
                        item = poi,
                        onOpen = { onOpenDetail(ContributionKind.POI_EDITED, poi.clientId) },
                        onSubmit = { onQuickSubmit(ContributionKind.POI_EDITED, poi.clientId) }
                    )
                }
            }
            ContributionTab.LANES -> if (snapshot.lanes.isEmpty()) {
                ContributionMessage(tab.emptyMessage)
            } else {
                snapshot.lanes.forEach { lane ->
                    LaneContributionItem(
                        item = lane,
                        onOpen = { onOpenDetail(ContributionKind.LANE, lane.clientId) },
                        onSubmit = { onQuickSubmit(ContributionKind.LANE, lane.clientId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PoiContributionItem(
    item: PoiContributionEntity,
    onOpen: () -> Unit,
    onSubmit: () -> Unit
) {
    val status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
    val subtitle = item.address.ifBlank {
        stringResource(R.string.contribution_coordinates, item.lat, item.lon)
    }
    ContributionListCard(
        title = item.name.ifBlank { subtitle },
        subtitle = subtitle,
        status = status,
        onOpen = onOpen,
        onSubmit = onSubmit
    )
}

@Composable
private fun SpeedContributionItem(
    item: SpeedLimitContributionEntity,
    onOpen: () -> Unit,
    onSubmit: () -> Unit
) {
    val status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
    val surface = stringResource(
        if (item.isBridge) R.string.contribution_surface_bridge else R.string.contribution_surface_ground
    )
    ContributionListCard(
        title = stringResource(R.string.contribution_speed_title, item.speedLimitKmh),
        subtitle = "${stringResource(R.string.contribution_coordinates, item.lat, item.lon)} · $surface",
        status = status,
        onOpen = onOpen,
        onSubmit = onSubmit
    )
}

@Composable
private fun LaneContributionItem(
    item: LaneContributionEntity,
    onOpen: () -> Unit,
    onSubmit: () -> Unit
) {
    val status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
    ContributionListCard(
        title = stringResource(R.string.contribution_lane_title),
        subtitle = "${item.lanesSpec} · ${stringResource(R.string.contribution_coordinates, item.lat, item.lon)}",
        status = status,
        onOpen = onOpen,
        onSubmit = onSubmit
    )
}

@Composable
private fun ContributionListCard(
    title: String,
    subtitle: String,
    status: ContributionLifecycleStatus,
    onOpen: () -> Unit,
    onSubmit: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = SMapTheme.radius.card
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
                ) {
                    Text(
                        title,
                        style = SMapTheme.typography.body,
                        fontWeight = FontWeight.SemiBold,
                        color = SMapTheme.colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        subtitle,
                        style = SMapTheme.typography.label,
                        color = SMapTheme.colors.mutedContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = SMapTheme.colors.mutedContent
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ContributionStatusBadge(status)
                if (status == ContributionLifecycleStatus.DRAFT) {
                    val btnPadding = PaddingValues(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.xxs)
                    Button(onClick = onSubmit, contentPadding = btnPadding) {
                        Text(stringResource(R.string.contribution_action_submit), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContributionMessage(message: Int) {
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.card) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.xl),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(message),
                style = SMapTheme.typography.body,
                color = SMapTheme.colors.mutedContent,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun resolveEditRequest(
    snapshot: MapContributionsState.Loaded,
    target: ContributionDetailTarget
): ContributionEditRequest? = when (target.kind) {
    ContributionKind.POI_ADDED -> snapshot.added.firstOrNull { it.clientId == target.clientId }
        ?.let(ContributionEditRequest::PoiEdit)
    ContributionKind.POI_EDITED -> snapshot.edited.firstOrNull { it.clientId == target.clientId }
        ?.let(ContributionEditRequest::PoiEdit)
    ContributionKind.SPEED -> snapshot.speeds.firstOrNull { it.clientId == target.clientId }
        ?.let(ContributionEditRequest::SpeedEdit)
    ContributionKind.LANE -> snapshot.lanes.firstOrNull { it.clientId == target.clientId }
        ?.let(ContributionEditRequest::LaneEdit)
}
