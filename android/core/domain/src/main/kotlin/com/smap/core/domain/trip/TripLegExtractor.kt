package com.smap.core.domain.trip

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TripLeg

/**
 * Extracts clean per-street trip legs from route steps, merging consecutive segments
 * on the same real street and avoiding generic placeholder names whenever real names exist.
 */
object TripLegExtractor {
    private const val MPS_TO_KMH: Double = 3.6
    private const val MIN_DURATION_EPS: Double = 1e-3
    private const val MILLIS_PER_SECOND: Double = 1_000.0

    private fun resolveStepWindow(step: RouteStep, cursorMs: Long): Pair<Long, Long> {
        val startMs = when {
            step.startedAtMs > 0L -> step.startedAtMs
            cursorMs > 0L -> cursorMs
            else -> 0L
        }
        val endMs = when {
            step.endedAtMs > 0L -> step.endedAtMs
            startMs > 0L -> startMs + (step.durationSeconds * MILLIS_PER_SECOND).toLong()
            else -> 0L
        }
        return startMs to endMs
    }

    private fun stepSpeedKmh(step: RouteStep): Double = if (step.durationSeconds > MIN_DURATION_EPS) {
        (step.distanceMeters / step.durationSeconds) * MPS_TO_KMH
    } else {
        0.0
    }

    private fun unrecordedGapPauseSeconds(
        prevStepEndMs: Long,
        stepStartMs: Long,
        prevStepHadPause: Boolean,
        stepPausedSec: Double
    ): Double {
        if (prevStepEndMs <= 0L || stepStartMs <= prevStepEndMs) return 0.0
        if (prevStepHadPause || stepPausedSec > 0.0) return 0.0
        val gapMs = stepStartMs - prevStepEndMs
        return if (gapMs >= NavigationConfig.LEG_PAUSE_THRESHOLD_MS) gapMs / MILLIS_PER_SECOND else 0.0
    }

    @Suppress("CyclomaticComplexMethod")
    fun extractLegs(
        steps: List<RouteStep>,
        fallbackPrefix: String = "",
        fallbackStartMs: Long = 0L
    ): List<TripLeg> {
        if (steps.isEmpty()) return emptyList()

        val legs = mutableListOf<TripLeg>()
        var currentName = ""
        var accDist = 0.0
        var accDur = 0.0
        var accPausedSec = 0.0
        var maxSpeed = 0.0
        var legStartMs = 0L
        var legEndMs = 0L
        var cursorMs = fallbackStartMs
        var prevStepEndMs = 0L
        var prevStepHadPause = false

        fun flush() {
            if (accDist >= NavigationConfig.MIN_LEG_DISTANCE_METERS) {
                val avgKmh = if (accDur > MIN_DURATION_EPS) (accDist / accDur) * MPS_TO_KMH else 0.0
                val label = currentName.ifBlank {
                    if (fallbackPrefix.isNotBlank()) "$fallbackPrefix ${legs.size + 1}" else ""
                }
                legs.add(
                    TripLeg(
                        streetName = label,
                        distanceMeters = accDist,
                        durationSeconds = accDur,
                        averageSpeedKmh = avgKmh,
                        maxSpeedKmh = maxOf(maxSpeed, avgKmh),
                        startedAtMs = legStartMs,
                        endedAtMs = legEndMs,
                        pausedDurationSeconds = accPausedSec
                    )
                )
            }
            accDist = 0.0
            accDur = 0.0
            accPausedSec = 0.0
            maxSpeed = 0.0
            legStartMs = 0L
            legEndMs = 0L
        }

        for (step in steps) {
            val cleaned = step.streetName.trim()
            val (stepStartMs, stepEndMs) = resolveStepWindow(step, cursorMs)
            val gapPauseSec = unrecordedGapPauseSeconds(
                prevStepEndMs = prevStepEndMs,
                stepStartMs = stepStartMs,
                prevStepHadPause = prevStepHadPause,
                stepPausedSec = step.pausedDurationSeconds
            )
            if (gapPauseSec > 0.0) {
                accPausedSec += gapPauseSec
                legEndMs = maxOf(legEndMs, stepStartMs)
            }
            if (cursorMs > 0L && stepEndMs > 0L) cursorMs = maxOf(cursorMs, stepEndMs)
            if (cleaned.isNotEmpty() && currentName.isNotEmpty() && !cleaned.equals(currentName, ignoreCase = true)) {
                flush()
                currentName = cleaned
            } else if (currentName.isEmpty() && cleaned.isNotEmpty()) {
                currentName = cleaned
            }
            if (stepStartMs > 0L && legStartMs == 0L) legStartMs = stepStartMs
            if (stepEndMs > 0L) legEndMs = maxOf(legEndMs, stepEndMs)
            accDist += step.distanceMeters
            accDur += step.durationSeconds
            accPausedSec += step.pausedDurationSeconds
            maxSpeed = maxOf(maxSpeed, stepSpeedKmh(step))
            prevStepEndMs = stepEndMs
            prevStepHadPause = step.pausedDurationSeconds > 0.0
        }
        flush()
        return legs
    }
}
