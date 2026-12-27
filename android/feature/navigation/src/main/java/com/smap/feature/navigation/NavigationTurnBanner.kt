@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.ActiveBridgeGuidance
import com.smap.core.domain.model.ActiveLaneGuidance
import com.smap.core.domain.model.BridgeGuidancePhase
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.navigation.NavigationState
import dev.chrisbanes.haze.HazeState

@Composable
internal fun NavigationTurnBannerGroup(
    state: NavigationState,
    hazeState: HazeState?,
    modifier: Modifier = Modifier
) {
    val bannerPair = resolveNavigationBanners(state)
    val secondary = bannerPair.secondary
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        PrimaryTurnBanner(
            primary = bannerPair.primary,
            bridgeGuidance = state.activeBridgeGuidance,
            laneGuidance = state.activeLaneGuidance,
            modifier = Modifier.fillMaxWidth(),
            hazeState = hazeState
        )
        if (secondary != null || state.matchedHazards.isNotEmpty()) {
            SecondaryAndHazardsRow(secondary, state, hazeState)
        }
    }
}

@Composable
private fun SecondaryAndHazardsRow(
    secondary: SecondaryBannerState?,
    state: NavigationState,
    hazeState: HazeState?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        if (secondary != null) {
            NextTurnBanner(
                secondary = secondary,
                hazeState = hazeState,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        if (state.matchedHazards.isNotEmpty()) {
            Row(
                modifier = if (secondary != null) Modifier.padding(start = SMapTheme.spacing.xs) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                state.matchedHazards.take(MAX_VISIBLE_HAZARDS).forEach { matched ->
                    HazardBadge(matched.hazard.type, matched.aheadMeters, hazeState)
                }
            }
        }
    }
}

@Composable
private fun PrimaryTurnBanner(
    primary: PrimaryBannerState,
    bridgeGuidance: ActiveBridgeGuidance?,
    laneGuidance: ActiveLaneGuidance?,
    modifier: Modifier,
    hazeState: HazeState?
) {
    val bridgePalette = SMapTheme.bridgeBanner
    val motion = SMapTheme.motion
    val isBridgeActive = bridgeGuidance != null
    val tintOverlay by animateColorAsState(
        targetValue = if (isBridgeActive) bridgePalette.tint else Color.Transparent,
        animationSpec = tween(durationMillis = motion.standardMillis),
        label = "bridgeBannerTint"
    )
    val iconTint by animateColorAsState(
        targetValue = if (isBridgeActive) bridgePalette.accent else SMapTheme.colors.primary,
        animationSpec = tween(durationMillis = motion.standardMillis),
        label = "bridgeIconTint"
    )
    val titleText = formatPrimaryTitle(primary, bridgeGuidance)
    val subtitleText = formatPrimarySubtitle(primary, bridgeGuidance)
    val advisoryText = formatLaneAdvisory(laneGuidance)
    val showTier1Strip = laneGuidance?.hasTier1Lanes == true &&
        laneGuidance.aheadMeters <= NavigationConfig.LANE_HINT_MAX_AHEAD_METERS

    LiquidGlassSurface(
        modifier = modifier,
        hazeState = hazeState,
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay,
        tintOverlay = tintOverlay
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            PrimaryTurnBannerRow(
                maneuver = primary.maneuver,
                iconTint = iconTint,
                titleText = titleText,
                subtitleText = subtitleText,
                showBridgeBadge = isBridgeActive
            )
            if (advisoryText.isNotBlank()) {
                Text(
                    text = advisoryText,
                    style = SMapTheme.typography.label,
                    color = if (isBridgeActive) bridgePalette.badgeContent else SMapTheme.colors.mutedContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showTier1Strip) {
                LaneArrowsStrip(
                    lanes = laneGuidance.tier1Lanes,
                    accentColor = iconTint
                )
            }
        }
    }
}

@Composable
private fun PrimaryTurnBannerRow(
    maneuver: TurnManeuver,
    iconTint: Color,
    titleText: String,
    subtitleText: String,
    showBridgeBadge: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.md)
    ) {
        ManeuverIcon(maneuver = maneuver, size = SMapTheme.spacing.navPrimaryIconSize, tint = iconTint)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                Text(
                    text = titleText,
                    style = SMapTheme.typography.navDistance,
                    color = SMapTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (showBridgeBadge) BridgeOverpassBadge()
            }
            if (subtitleText.isNotBlank()) {
                Text(
                    text = subtitleText,
                    style = SMapTheme.typography.navInstruction,
                    color = SMapTheme.colors.content,
                    maxLines = PRIMARY_SUBTITLE_MAX_LINES,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BridgeOverpassBadge() {
    val palette = SMapTheme.bridgeBanner
    Text(
        text = stringResource(R.string.navigation_bridge_badge),
        style = SMapTheme.typography.navigationLabel,
        color = palette.badgeContent,
        maxLines = 1,
        modifier = Modifier
            .clip(SMapTheme.radius.pill)
            .background(palette.badgeContainer)
            .padding(horizontal = SMapTheme.spacing.xs, vertical = SMapTheme.spacing.xxs)
    )
}

@Composable
private fun NextTurnBanner(
    secondary: SecondaryBannerState,
    hazeState: HazeState?,
    modifier: Modifier = Modifier
) {
    val detailText = formatSecondaryDetail(secondary)
    LiquidGlassSurface(
        modifier = modifier,
        hazeState = hazeState,
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay
    ) {
        Row(
            modifier = Modifier.padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            if (secondary.showThenPrefix) {
                Text(
                    text = stringResource(R.string.navigation_after),
                    style = SMapTheme.typography.navSecondary,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 1
                )
            }
            ManeuverIcon(secondary.maneuver, SMapTheme.spacing.navSecondaryIconSize)
            if (detailText.isNotBlank()) {
                Text(
                    text = detailText,
                    style = SMapTheme.typography.navSecondary,
                    color = SMapTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun formatPrimaryTitle(
    primary: PrimaryBannerState,
    bridgeGuidance: ActiveBridgeGuidance?
): String {
    if (bridgeGuidance?.phase == BridgeGuidancePhase.APPROACHING) {
        return formatDistance(bridgeGuidance.distanceToBridgeMeters)
    }
    val distanceText = formatDistance(primary.distanceMeters)
    return when (primary.style) {
        PrimaryBannerStyle.CONTINUE_STRAIGHT -> stringResource(R.string.navigation_straight_distance, distanceText)
        PrimaryBannerStyle.TURN_ACTION -> distanceText
        PrimaryBannerStyle.ARRIVE -> stringResource(R.string.navigation_arrive_distance, distanceText)
    }
}

@Composable
private fun formatPrimarySubtitle(
    primary: PrimaryBannerState,
    bridgeGuidance: ActiveBridgeGuidance?
): String {
    if (bridgeGuidance != null) {
        val bridgeName = bridgeGuidance.bridgeName.trim().ifBlank { primary.streetName.trim() }
        return when (bridgeGuidance.phase) {
            BridgeGuidancePhase.APPROACHING -> if (bridgeName.isNotBlank()) {
                stringResource(R.string.navigation_bridge_approach_named, bridgeName)
            } else {
                stringResource(R.string.navigation_bridge_approach_generic)
            }
            BridgeGuidancePhase.ON_BRIDGE -> if (bridgeName.isNotBlank()) {
                stringResource(R.string.navigation_bridge_on_named, bridgeName)
            } else {
                stringResource(R.string.navigation_bridge_on_generic)
            }
        }
    }
    return when (primary.style) {
        PrimaryBannerStyle.CONTINUE_STRAIGHT -> when {
            primary.streetName.isNotBlank() -> stringResource(R.string.navigation_on_street, primary.streetName)
            primary.towardStreetName.isNotBlank() ->
                stringResource(R.string.navigation_toward_street, primary.towardStreetName)
            else -> stringResource(R.string.navigation_continue_ahead)
        }
        PrimaryBannerStyle.ARRIVE -> if (primary.streetName.isNotBlank()) {
            stringResource(R.string.navigation_arrive_at_place, primary.streetName)
        } else {
            stringResource(R.string.navigation_arrive_destination)
        }
        PrimaryBannerStyle.TURN_ACTION -> formatTurnAction(primary.maneuver, primary.streetName)
    }
}

@Composable
private fun formatSecondaryDetail(secondary: SecondaryBannerState): String = when (secondary.maneuver) {
    TurnManeuver.ARRIVE -> if (secondary.streetName.isNotBlank()) {
        stringResource(R.string.navigation_arrive_at_place, secondary.streetName)
    } else {
        stringResource(R.string.navigation_arrive_destination)
    }
    else -> formatTurnAction(secondary.maneuver, secondary.streetName)
}

@Composable
private fun formatTurnAction(maneuver: TurnManeuver, streetName: String): String {
    val isUTurn = maneuver == TurnManeuver.U_TURN_LEFT || maneuver == TurnManeuver.U_TURN_RIGHT
    return when {
        isUTurn && streetName.isNotBlank() -> stringResource(R.string.navigation_uturn_at_street, streetName)
        isUTurn -> stringResource(R.string.navigation_uturn_short)
        streetName.isNotBlank() ->
            stringResource(R.string.navigation_action_onto_street, stringResource(maneuverLabel(maneuver)), streetName)
        maneuver == TurnManeuver.STRAIGHT -> stringResource(R.string.navigation_continue_ahead)
        else -> stringResource(maneuverLabel(maneuver))
    }
}

private const val MAX_VISIBLE_HAZARDS = 2
private const val PRIMARY_SUBTITLE_MAX_LINES = 2
