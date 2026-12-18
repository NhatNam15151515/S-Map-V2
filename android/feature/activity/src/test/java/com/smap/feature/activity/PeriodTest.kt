package com.smap.feature.activity

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class PeriodTest {
    @Test
    fun calendarWeekCanBeginInPreviousYear() {
        val today = LocalDate.parse("2026-01-01")
        assertEquals(LocalDate.parse("2025-12-29"), Period.WEEK.start(today))
        assertEquals(today, Period.MONTH.start(today))
        assertEquals(today, Period.YEAR.start(today))
    }
}
