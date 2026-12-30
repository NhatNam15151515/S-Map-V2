package com.smap.core.domain.map

/**
 * Pure day/night policy for automatic map appearance switching.
 * Daytime runs from [DAY_START_HOUR] (inclusive) to [NIGHT_START_HOUR] (exclusive).
 */
object MapDayNightPolicy {
    const val DAY_START_HOUR: Int = 6
    const val NIGHT_START_HOUR: Int = 18

    fun isNightHour(hourOfDay: Int): Boolean {
        val normalized = hourOfDay.mod(HOURS_PER_DAY)
        return normalized < DAY_START_HOUR || normalized >= NIGHT_START_HOUR
    }

    private const val HOURS_PER_DAY = 24
}
