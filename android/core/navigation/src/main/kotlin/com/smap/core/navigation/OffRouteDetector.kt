package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils

/**
 * Off-route detector with field-hardened guards:
 * - Ignores red-light / stationary ticks (speed < 5 km/h) and noisy GPS (> 35m accuracy).
 * - Requires 2 consecutive off-route ticks (> 35m cross-track OR wrong-way >= 120 deg).
 */
class OffRouteDetector(
    private val thresholdMeters: Double = NavigationConfig.OFF_ROUTE_THRESHOLD_METERS,
    private val consecutiveTicksRequired: Int = REQUIRED_CONSECUTIVE_TICKS,
    private val minMovingSpeedKmh: Double = MIN_MOVING_SPEED_KMH,
    private val wrongWayAngleDeg: Double = WRONG_WAY_ANGLE_DEG
) {
    private var consecutiveOffRouteTicks: Int = 0

    fun evaluate(
        crossTrackMeters: Double,
        speedKmh: Double,
        accuracyMeters: Double,
        userBearingDeg: Double?,
        routeBearingDeg: Double?
    ): Boolean {
        if (speedKmh < minMovingSpeedKmh || accuracyMeters > NavigationConfig.MAX_ACCEPTABLE_ACCURACY_METERS) {
            return false
        }

        val isWrongWay = userBearingDeg != null &&
            routeBearingDeg != null &&
            MapGeometryUtils.angularDiffDegrees(userBearingDeg, routeBearingDeg) >= wrongWayAngleDeg

        val offThisTick = crossTrackMeters > thresholdMeters || isWrongWay
        if (offThisTick) {
            consecutiveOffRouteTicks++
        } else {
            consecutiveOffRouteTicks = 0
        }

        return consecutiveOffRouteTicks >= consecutiveTicksRequired
    }

    fun reset() {
        consecutiveOffRouteTicks = 0
    }

    companion object {
        const val REQUIRED_CONSECUTIVE_TICKS: Int = 2
        const val MIN_MOVING_SPEED_KMH: Double = 5.0
        const val WRONG_WAY_ANGLE_DEG: Double = 120.0
    }
}
