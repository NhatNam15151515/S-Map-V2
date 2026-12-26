@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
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
        PrimaryTurnBanner(bannerPair.primary, Modifier.fillMaxWidth(), hazeState)
        if (secondary != null || state.matchedHazards.isNotEmpty()) {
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
                        modifier = if (secondary != null) {
                            Modifier.padding(start = SMapTheme.spacing.xs)
                        } else {
                            Modifier
                        },
                        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
                    ) {
                        state.matchedHazards.take(MAX_VISIBLE_HAZARDS).forEach { matched ->
                            HazardBadge(matched.hazard.type, matched.aheadMeters, hazeState)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimaryTurnBanner(
    primary: PrimaryBannerState,
    modifier: Modifier,
    hazeState: HazeState?
) {
    val distanceText = formatDistance(primary.distanceMeters)
    val titleText = when (primary.style) {
        PrimaryBannerStyle.CONTINUE_STRAIGHT -> stringResource(R.string.navigation_straight_distance, distanceText)
        PrimaryBannerStyle.TURN_ACTION -> distanceText
        PrimaryBannerStyle.ARRIVE -> stringResource(R.string.navigation_arrive_distance, distanceText)
    }
    val subtitleText = formatPrimarySubtitle(primary)
    LiquidGlassSurface(
        modifier = modifier,
        hazeState = hazeState,
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay
    ) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            ManeuverIcon(primary.maneuver)
            Column(Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = SMapTheme.typography.title,
                    color = SMapTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitleText.isNotBlank()) {
                    Text(
                        text = subtitleText,
                        style = SMapTheme.typography.body,
                        color = SMapTheme.colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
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
            modifier = Modifier.padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            if (secondary.showThenPrefix) {
                Text(
                    text = stringResource(R.string.navigation_after),
                    style = SMapTheme.typography.label,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 1
                )
            }
            ManeuverIcon(secondary.maneuver, SMapTheme.spacing.md)
            if (detailText.isNotBlank()) {
                Text(
                    text = detailText,
                    style = SMapTheme.typography.label,
                    color = SMapTheme.colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun formatPrimarySubtitle(primary: PrimaryBannerState): String = when (primary.style) {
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
