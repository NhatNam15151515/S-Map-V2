package com.smap.core.domain.safety

import com.smap.core.domain.config.NavigationConfig

data class SpeedSignDetection(
    val speedLimitKmh: Int,
    val confidence: Double,
    val timestampMs: Long
)

/**
 * Temporal stability filter for offline AI speed-sign recognition:
 * confirms a sign only when confidence >= 0.80 and at least 2 matching frames occur within <= 4s.
 */
class SpeedSignStabilityFilter(
    private val minConfidence: Double = NavigationConfig.AI_SIGN_MIN_CONFIDENCE,
    private val minFrames: Int = NavigationConfig.AI_SIGN_MIN_FRAMES,
    private val windowMs: Long = NavigationConfig.AI_SIGN_WINDOW_MS
) {
    private val recentDetections = ArrayDeque<SpeedSignDetection>()

    fun submit(detection: SpeedSignDetection): Int? {
        if (detection.confidence < minConfidence) return null

        while (recentDetections.isNotEmpty() &&
            detection.timestampMs - recentDetections.first().timestampMs > windowMs
        ) {
            recentDetections.removeFirst()
        }
        recentDetections.addLast(detection)

        val matchingCount = recentDetections.count { it.speedLimitKmh == detection.speedLimitKmh }
        return if (matchingCount >= minFrames) detection.speedLimitKmh else null
    }

    fun clear() {
        recentDetections.clear()
    }
}
