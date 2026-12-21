package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint

internal data class DwellUpdate(
    val pauseSeconds: Double = 0.0,
    val pauseEndMs: Long = 0L,
    val gapWasPause: Boolean = false
)

/**
 * Detects continuous stationary pauses (including GPS gaps when stationary, while excluding
 * high-speed tunnel gaps and short red-light stops) using a spatial-temporal dwell anchor.
 */
internal class DwellPauseTracker {
    private var anchor: GeoPoint? = null
    private var anchorStartAtMs: Long? = null
    private var pendingInitialPauseSec: Double = 0.0

    fun onTick(tick: GpsTick, prevTickMs: Long?): DwellUpdate {
        val currentAnchor = anchor
        val currentStartMs = anchorStartAtMs
        if (currentAnchor == null || currentStartMs == null) {
            anchor = tick.point
            anchorStartAtMs = tick.timestampMs
            return DwellUpdate()
        }

        val distFromAnchor = MapGeometryUtils.haversineMeters(currentAnchor, tick.point)
        val stillDwelling = distFromAnchor <= NavigationConfig.PAUSE_DWELL_RADIUS_METERS &&
            tick.speedMps < NavigationConfig.STATIONARY_SPEED_MPS
        if (stillDwelling) return DwellUpdate()

        val liveDwellMs = ((prevTickMs ?: tick.timestampMs) - currentStartMs).coerceAtLeast(0L)
        val tickGapMs = if (prevTickMs != null) (tick.timestampMs - prevTickMs).coerceAtLeast(0L) else 0L
        val gapAvgSpeedMps = computeGapSpeedMps(distFromAnchor, tickGapMs)
        val isGapPause = tickGapMs >= NavigationConfig.LEG_PAUSE_THRESHOLD_MS &&
            gapAvgSpeedMps < NavigationConfig.STATIONARY_SPEED_MPS
        val totalGapMs = (tick.timestampMs - currentStartMs).coerceAtLeast(tickGapMs)
        val pauseMs = resolvePauseMs(isGapPause, totalGapMs, liveDwellMs)

        anchor = tick.point
        anchorStartAtMs = tick.timestampMs

        return if (pauseMs >= NavigationConfig.LEG_PAUSE_THRESHOLD_MS) {
            val pauseEndMs = if (isGapPause) tick.timestampMs else (prevTickMs ?: tick.timestampMs)
            DwellUpdate(
                pauseSeconds = pauseMs / MILLIS_PER_SECOND_DOUBLE,
                pauseEndMs = pauseEndMs,
                gapWasPause = isGapPause
            )
        } else {
            DwellUpdate(gapWasPause = isGapPause)
        }
    }

    fun stashInitialPause(seconds: Double) {
        pendingInitialPauseSec += seconds
    }

    fun drainInitialPause(): Double {
        val initial = pendingInitialPauseSec
        pendingInitialPauseSec = 0.0
        return initial
    }

    fun trailingPauseSeconds(lastTickAtMs: Long?): Double {
        val startMs = anchorStartAtMs ?: return 0.0
        val lastMs = lastTickAtMs ?: return 0.0
        val activeDwellMs = (lastMs - startMs).coerceAtLeast(0L)
        return if (activeDwellMs >= NavigationConfig.LEG_PAUSE_THRESHOLD_MS) {
            activeDwellMs / MILLIS_PER_SECOND_DOUBLE
        } else {
            0.0
        }
    }

    fun reset() {
        anchor = null
        anchorStartAtMs = null
        pendingInitialPauseSec = 0.0
    }

    private fun computeGapSpeedMps(distanceMeters: Double, gapMs: Long): Double = if (gapMs > 0L) {
        distanceMeters / (gapMs / MILLIS_PER_SECOND_DOUBLE)
    } else {
        Double.POSITIVE_INFINITY
    }

    private fun resolvePauseMs(
        isGapPause: Boolean,
        totalGapMs: Long,
        liveDwellMs: Long
    ): Long = when {
        isGapPause -> totalGapMs
        liveDwellMs >= NavigationConfig.LEG_PAUSE_THRESHOLD_MS -> liveDwellMs
        else -> 0L
    }

    private companion object {
        const val MILLIS_PER_SECOND_DOUBLE: Double = 1_000.0
    }
}
