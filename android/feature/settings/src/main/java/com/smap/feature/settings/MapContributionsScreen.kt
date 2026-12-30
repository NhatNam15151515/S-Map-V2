@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.component.SMapEmptyState
import com.smap.core.designsystem.component.SMapScreenHeader
import com.smap.core.designsystem.component.SMapSegmentedTabs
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
    val resolvedAddresses by model.resolvedAddresses.collectAsStateWithLifecycle()
    val resolvedPolylines by model.resolvedPolylines.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ContributionTab.SPEED) }

    LaunchedEffect(Unit) { model.refreshReviews() }

    val loaded = state as? MapContributionsState.Loaded
    if (loaded != null && activeTarget != null) {
        val target = activeTarget!!
        ContributionDetailScreen(
            snapshot = loaded,
            target = target,
            resolvedAddresses = resolvedAddresses,
            resolvedPolylines = resolvedPolylines,
            onRequestAddress = model::ensureAddressResolved,
            onRequestPolyline = model::ensurePolylineResolved,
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
        item { SMapScreenHeader(title = stringResource(R.string.map_contributions), onBack = onBack) }
        item {
            SMapSegmentedTabs(
                items = ContributionTab.entries,
                selected = tab,
                onSelect = { tab = it },
                label = { stringResource(it.label) }
            )
        }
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
                SMapEmptyState(message = stringResource(R.string.contribution_unavailable))
            }
            is MapContributionsState.Loaded -> item {
                ContributionList(
                    snapshot = snapshot,
                    tab = tab,
                    resolvedAddresses = resolvedAddresses,
                    onRequestAddress = model::ensureAddressResolved,
                    onOpenDetail = model::openDetail,
                    onQuickSubmit = model::submitContribution
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun ContributionList(
    snapshot: MapContributionsState.Loaded,
    tab: ContributionTab,
    resolvedAddresses: Map<ContributionAddressKey, SegmentAddressLabels>,
    onRequestAddress: (ContributionAddressKey) -> Unit,
    onOpenDetail: (ContributionKind, String) -> Unit,
    onQuickSubmit: (ContributionKind, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        when (tab) {
            ContributionTab.SPEED -> if (snapshot.speeds.isEmpty()) {
                SMapEmptyState(message = stringResource(tab.emptyMessage))
            } else {
                snapshot.speeds.forEach { speed ->
                    val key = speed.toAddressKey()
                    LaunchedEffect(key) { onRequestAddress(key) }
                    SpeedContributionItem(
                        item = speed,
                        addressLabels = resolvedAddresses[key],
                        onOpen = { onOpenDetail(ContributionKind.SPEED, speed.clientId) },
                        onSubmit = { onQuickSubmit(ContributionKind.SPEED, speed.clientId) }
                    )
                }
            }
            ContributionTab.ADDED -> if (snapshot.added.isEmpty()) {
                SMapEmptyState(message = stringResource(tab.emptyMessage))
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
                SMapEmptyState(message = stringResource(tab.emptyMessage))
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
                SMapEmptyState(message = stringResource(tab.emptyMessage))
            } else {
                snapshot.lanes.forEach { lane ->
                    val key = lane.toAddressKey()
                    LaunchedEffect(key) { onRequestAddress(key) }
                    LaneContributionItem(
                        item = lane,
                        addressLabels = resolvedAddresses[key],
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
    addressLabels: SegmentAddressLabels?,
    onOpen: () -> Unit,
    onSubmit: () -> Unit
) {
    val status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
    val surface = stringResource(
        if (item.isBridge) R.string.contribution_surface_bridge else R.string.contribution_surface_ground
    )
    val locationText = formatSegmentAddressSummary(
        labels = addressLabels,
        fallback = stringResource(R.string.contribution_coordinates, item.lat, item.lon)
    )
    ContributionListCard(
        title = stringResource(R.string.contribution_speed_title, item.speedLimitKmh),
        subtitle = "$locationText · $surface",
        status = status,
        onOpen = onOpen,
        onSubmit = onSubmit
    )
}

@Composable
private fun LaneContributionItem(
    item: LaneContributionEntity,
    addressLabels: SegmentAddressLabels?,
    onOpen: () -> Unit,
    onSubmit: () -> Unit
) {
    val status = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
    val locationText = formatSegmentAddressSummary(
        labels = addressLabels,
        fallback = stringResource(R.string.contribution_coordinates, item.lat, item.lon)
    )
    ContributionListCard(
        title = stringResource(R.string.contribution_lane_title),
        subtitle = "${item.lanesSpec} · $locationText",
        status = status,
        onOpen = onOpen,
        onSubmit = onSubmit
    )
}

internal fun SpeedLimitContributionEntity.toAddressKey(): ContributionAddressKey = ContributionAddressKey(
    clientId = clientId,
    lat = lat,
    lon = lon,
    endLat = endLat,
    endLon = endLon
)

internal fun LaneContributionEntity.toAddressKey(): ContributionAddressKey = ContributionAddressKey(
    clientId = clientId,
    lat = lat,
    lon = lon,
    endLat = endLat,
    endLon = endLon
)

private fun formatSegmentAddressSummary(labels: SegmentAddressLabels?, fallback: String): String {
    val start = labels?.startLabel?.trim().orEmpty()
    val end = labels?.endLabel?.trim().orEmpty()
    return when {
        start.isNotBlank() && end.isNotBlank() && !start.equals(end, ignoreCase = true) -> "$start → $end"
        start.isNotBlank() -> start
        end.isNotBlank() -> end
        else -> fallback
    }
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
                    SMapButton(
                        text = stringResource(R.string.contribution_action_submit),
                        onClick = onSubmit,
                        variant = SMapButtonVariant.Primary,
                        compact = true
                    )
                }
            }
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
