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

    fun extractLegs(
        steps: List<RouteStep>,
        fallbackPrefix: String = ""
    ): List<TripLeg> {
        if (steps.isEmpty()) return emptyList()

        val legs = mutableListOf<TripLeg>()
        var currentName = ""
        var accDist = 0.0
        var accDur = 0.0
        var maxSpeed = 0.0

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
                        maxSpeedKmh = maxOf(maxSpeed, avgKmh)
                    )
                )
            }
            accDist = 0.0
            accDur = 0.0
            maxSpeed = 0.0
        }

        for (step in steps) {
            val cleaned = step.streetName.trim()
            val stepSpeedKmh = if (step.durationSeconds > MIN_DURATION_EPS) {
                (step.distanceMeters / step.durationSeconds) * MPS_TO_KMH
            } else {
                0.0
            }
            if (cleaned.isNotEmpty() && currentName.isNotEmpty() && !cleaned.equals(currentName, ignoreCase = true)) {
                flush()
                currentName = cleaned
            } else if (currentName.isEmpty() && cleaned.isNotEmpty()) {
                currentName = cleaned
            }
            accDist += step.distanceMeters
            accDur += step.durationSeconds
            if (stepSpeedKmh > maxSpeed) {
                maxSpeed = stepSpeedKmh
            }
        }
        flush()
        return legs
    }
}
