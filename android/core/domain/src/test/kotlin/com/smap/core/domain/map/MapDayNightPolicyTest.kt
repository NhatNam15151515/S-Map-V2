package com.smap.core.domain.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapDayNightPolicyTest {
    @Test
    fun daytimeHoursReturnFalse() {
        for (hour in MapDayNightPolicy.DAY_START_HOUR until MapDayNightPolicy.NIGHT_START_HOUR) {
            assertFalse("Expected hour $hour to be daytime", MapDayNightPolicy.isNightHour(hour))
        }
    }

    @Test
    fun nighttimeHoursReturnTrue() {
        val nightHours = (0 until MapDayNightPolicy.DAY_START_HOUR) +
            (MapDayNightPolicy.NIGHT_START_HOUR until HOURS_IN_DAY)
        for (hour in nightHours) {
            assertTrue("Expected hour $hour to be nighttime", MapDayNightPolicy.isNightHour(hour))
        }
    }

    @Test
    fun wrapsOutOfRangeHoursSafely() {
        assertFalse(MapDayNightPolicy.isNightHour(WRAPPED_DAY_HOUR))
        assertTrue(MapDayNightPolicy.isNightHour(-1))
    }

    private companion object {
        const val HOURS_IN_DAY = 24
        const val WRAPPED_DAY_HOUR = 30
    }
}
