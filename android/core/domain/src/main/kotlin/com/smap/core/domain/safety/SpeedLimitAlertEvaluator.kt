package com.smap.core.domain.safety

import com.smap.core.domain.config.NavigationConfig

enum class SpeedAlertKind {
    NONE,
    UPCOMING_LIMIT_FAR,
    UPCOMING_LIMIT_MID,
    UPCOMING_LIMIT_NEAR,
    OVERSPEED
}

data class SpeedAlertDecision(
    val kind: SpeedAlertKind,
    val limitKmh: Int?,
    val distanceMeters: Double? = null,
    val shouldSpeak: Boolean = false
)

data class SpeedAlertInput(
    val currentSpeedKmh: Double,
    val activeLimitKmh: Int?,
    val upcomingLimitKmh: Int? = null,
    val distanceToUpcomingMeters: Double? = null,
    val nowMs: Long = 0L,
    val alertsEnabled: Boolean = true
)

/**
 * Evaluates upcoming speed-limit zone warnings (5m / 10m / 20m) and overspeed alerts
 * (currentSpeed > limit + 4.5 km/h) with cooldown throttling.
 */
class SpeedLimitAlertEvaluator(
    private val overspeedToleranceKmh: Double = NavigationConfig.OVERSPEED_TOLERANCE_KMH,
    private val cooldownMs: Long = NavigationConfig.ALERT_COOLDOWN_MS
) {
    private var lastOverspeedSpokenAtMs: Long? = null
    private var lastUpcomingLimitKey: String? = null

    fun evaluate(input: SpeedAlertInput): SpeedAlertDecision {
        if (!input.alertsEnabled) {
            return SpeedAlertDecision(kind = SpeedAlertKind.NONE, limitKmh = input.activeLimitKmh)
        }

        if (input.activeLimitKmh != null && input.currentSpeedKmh >= input.activeLimitKmh + overspeedToleranceKmh) {
            val prev = lastOverspeedSpokenAtMs
            val canSpeak = prev == null || input.nowMs - prev >= cooldownMs
            if (canSpeak) {
                lastOverspeedSpokenAtMs = input.nowMs
            }
            return SpeedAlertDecision(
                kind = SpeedAlertKind.OVERSPEED,
                limitKmh = input.activeLimitKmh,
                shouldSpeak = canSpeak
            )
        }

        return evaluateUpcoming(input.activeLimitKmh, input.upcomingLimitKmh, input.distanceToUpcomingMeters)
    }

    fun reset() {
        lastOverspeedSpokenAtMs = null
        lastUpcomingLimitKey = null
    }

    private fun evaluateUpcoming(
        activeLimitKmh: Int?,
        upcomingLimitKmh: Int?,
        distanceMeters: Double?
    ): SpeedAlertDecision {
        val isLowerOrNew = upcomingLimitKmh != null &&
            distanceMeters != null &&
            distanceMeters > 0.0 &&
            (activeLimitKmh == null || upcomingLimitKmh < activeLimitKmh)
        if (!isLowerOrNew) {
            return SpeedAlertDecision(kind = SpeedAlertKind.NONE, limitKmh = activeLimitKmh)
        }

        val kind = when {
            distanceMeters <= NavigationConfig.UPCOMING_SPEED_WARN_NEAR_METERS -> SpeedAlertKind.UPCOMING_LIMIT_NEAR
            distanceMeters <= NavigationConfig.UPCOMING_SPEED_WARN_MID_METERS -> SpeedAlertKind.UPCOMING_LIMIT_MID
            distanceMeters <= NavigationConfig.UPCOMING_SPEED_WARN_FAR_METERS -> SpeedAlertKind.UPCOMING_LIMIT_FAR
            else -> SpeedAlertKind.NONE
        }
        val key = "$upcomingLimitKmh:$kind"
        val shouldSpeak = kind != SpeedAlertKind.NONE && key != lastUpcomingLimitKey
        if (shouldSpeak) {
            lastUpcomingLimitKey = key
        }
        return SpeedAlertDecision(
            kind = kind,
            limitKmh = upcomingLimitKmh,
            distanceMeters = distanceMeters,
            shouldSpeak = shouldSpeak
        )
    }
}
