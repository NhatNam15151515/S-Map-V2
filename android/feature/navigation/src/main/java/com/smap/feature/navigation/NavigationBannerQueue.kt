package com.smap.feature.navigation

import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.navigation.NavigationState

const val UPCOMING_TURN_PROMOTE_THRESHOLD_METERS = 1_000.0

data class NavigationBannerStep(
    val maneuver: TurnManeuver,
    val streetName: String,
    val distanceMeters: Double
)

enum class PrimaryBannerStyle {
    CONTINUE_STRAIGHT,
    TURN_ACTION,
    ARRIVE
}

data class PrimaryBannerState(
    val maneuver: TurnManeuver,
    val distanceMeters: Double,
    val style: PrimaryBannerStyle,
    val streetName: String,
    val towardStreetName: String = ""
)

data class SecondaryBannerState(
    val maneuver: TurnManeuver,
    val streetName: String,
    val showThenPrefix: Boolean
)

data class NavigationBannerPair(
    val primary: PrimaryBannerState,
    val secondary: SecondaryBannerState?
)

fun RouteStep.toBannerStep(): NavigationBannerStep = NavigationBannerStep(
    maneuver = maneuver,
    streetName = streetName.trim(),
    distanceMeters = distanceMeters
)

fun resolveNavigationBanners(state: NavigationState): NavigationBannerPair {
    val routeSteps = state.activeRoute?.steps.orEmpty().map(RouteStep::toBannerStep)
    if (routeSteps.isNotEmpty()) {
        return resolveNavigationBanners(
            steps = routeSteps,
            currentStepIndex = state.currentStepIndex,
            remainingDistanceMeters = state.distanceToNextTurnMeters
        )
    }
    val fallbackSteps = buildList {
        add(
            NavigationBannerStep(
                maneuver = state.currentManeuver,
                streetName = state.currentStreetName.trim(),
                distanceMeters = state.distanceToNextTurnMeters
            )
        )
        state.nextManeuver?.let { next ->
            add(
                NavigationBannerStep(
                    maneuver = next,
                    streetName = state.nextStreetName.trim(),
                    distanceMeters = 0.0
                )
            )
        }
    }
    return resolveNavigationBanners(
        steps = fallbackSteps,
        currentStepIndex = 0,
        remainingDistanceMeters = state.distanceToNextTurnMeters
    )
}

fun resolveNavigationBanners(
    steps: List<NavigationBannerStep>,
    currentStepIndex: Int,
    remainingDistanceMeters: Double
): NavigationBannerPair {
    val distance = remainingDistanceMeters.coerceAtLeast(0.0)
    if (steps.isEmpty()) return emptyBannerPair(distance)
    val index = currentStepIndex.coerceIn(0, steps.lastIndex)
    val current = steps[index]
    val next = steps.getOrNull(index + 1)
    val afterNext = steps.getOrNull(index + 2)
    return when {
        current.maneuver == TurnManeuver.ARRIVE || next == null -> terminalBannerPair(current, distance)
        distance >= UPCOMING_TURN_PROMOTE_THRESHOLD_METERS -> longStraightBannerPair(current, next, distance)
        next.maneuver == TurnManeuver.ARRIVE -> arriveBannerPair(current, next, distance)
        else -> promotedTurnBannerPair(next, afterNext, distance)
    }
}

private fun emptyBannerPair(distance: Double) = NavigationBannerPair(
    primary = PrimaryBannerState(
        maneuver = TurnManeuver.STRAIGHT,
        distanceMeters = distance,
        style = PrimaryBannerStyle.CONTINUE_STRAIGHT,
        streetName = ""
    ),
    secondary = null
)

private fun terminalBannerPair(current: NavigationBannerStep, distance: Double): NavigationBannerPair {
    val style = if (current.maneuver == TurnManeuver.ARRIVE) {
        PrimaryBannerStyle.ARRIVE
    } else {
        PrimaryBannerStyle.CONTINUE_STRAIGHT
    }
    return NavigationBannerPair(
        primary = PrimaryBannerState(
            maneuver = current.maneuver,
            distanceMeters = distance,
            style = style,
            streetName = current.streetName.trim()
        ),
        secondary = null
    )
}

private fun longStraightBannerPair(
    current: NavigationBannerStep,
    next: NavigationBannerStep,
    distance: Double
) = NavigationBannerPair(
    primary = PrimaryBannerState(
        maneuver = TurnManeuver.STRAIGHT,
        distanceMeters = distance,
        style = PrimaryBannerStyle.CONTINUE_STRAIGHT,
        streetName = current.streetName.trim(),
        towardStreetName = next.streetName.trim()
    ),
    secondary = SecondaryBannerState(
        maneuver = next.maneuver,
        streetName = next.streetName.trim(),
        showThenPrefix = false
    )
)

private fun arriveBannerPair(
    current: NavigationBannerStep,
    next: NavigationBannerStep,
    distance: Double
) = NavigationBannerPair(
    primary = PrimaryBannerState(
        maneuver = TurnManeuver.ARRIVE,
        distanceMeters = distance,
        style = PrimaryBannerStyle.ARRIVE,
        streetName = next.streetName.trim().ifBlank { current.streetName.trim() }
    ),
    secondary = null
)

private fun promotedTurnBannerPair(
    next: NavigationBannerStep,
    afterNext: NavigationBannerStep?,
    distance: Double
): NavigationBannerPair {
    val promotedStyle = if (next.maneuver == TurnManeuver.STRAIGHT) {
        PrimaryBannerStyle.CONTINUE_STRAIGHT
    } else {
        PrimaryBannerStyle.TURN_ACTION
    }
    val secondary = afterNext?.let { upcoming ->
        SecondaryBannerState(
            maneuver = upcoming.maneuver,
            streetName = upcoming.streetName.trim(),
            showThenPrefix = true
        )
    }
    return NavigationBannerPair(
        primary = PrimaryBannerState(
            maneuver = next.maneuver,
            distanceMeters = distance,
            style = promotedStyle,
            streetName = next.streetName.trim(),
            towardStreetName = afterNext?.streetName?.trim().orEmpty()
        ),
        secondary = secondary
    )
}
