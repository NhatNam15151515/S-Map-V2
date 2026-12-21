package com.smap.core.navigation

enum class SpeedLimitChoice { ROAD, PERSONAL }

data class SpeedLimitConflict(val roadLimitKmh: Int, val personalLimitKmh: Int)

data class SpeedLimitReading(val roadLimitKmh: Int?, val personalLimitKmh: Int?, val fallbackLimitKmh: Int? = null) {
    val conflict: SpeedLimitConflict?
        get() {
            val road = roadLimitKmh ?: return null
            val personal = personalLimitKmh ?: return null
            return SpeedLimitConflict(road, personal).takeIf { road != personal }
        }

    fun effectiveLimit(choices: Map<SpeedLimitConflict, SpeedLimitChoice> = emptyMap()): Int? {
        if (conflict?.let(choices::get) == SpeedLimitChoice.PERSONAL) return personalLimitKmh
        return roadLimitKmh ?: personalLimitKmh ?: fallbackLimitKmh
    }
}
