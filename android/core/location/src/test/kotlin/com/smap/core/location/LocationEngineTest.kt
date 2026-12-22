@file:Suppress("MagicNumber")

package com.smap.core.location

import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.GpsTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocationEngineTest {
    @Test
    fun gpsNoiseFilterRejectsBadAccuracyClampsDriftAndDropsFakeZeroBearing() {
        val filter = GpsNoiseFilter()

        // Rule 1: accuracy > 35m rejected
        assertNull(filter.filter(GpsTick(GeoPoint(10.77, 106.65), 5.0, 90.0, 50.0, 1_000L)))

        // Moving tick establishes stable point and valid bearing
        val moving = filter.filter(GpsTick(GeoPoint(10.7700, 106.6500), 6.0, 85.0, 6.0, 2_000L))
        assertNotNull(moving)
        assertEquals(85.0, moving!!.bearingDeg!!, 0.01)

        // Rule 2 & 3: stationary (< 1.5 m/s) with < 4m drift and fake 0.0 bearing -> clamped
        val clamped = filter.filter(GpsTick(GeoPoint(10.77001, 106.65001), 0.3, 0.0, 6.0, 3_000L))
        assertNotNull(clamped)
        assertEquals(GeoPoint(10.7700, 106.6500), clamped!!.point)
        assertEquals(85.0, clamped.bearingDeg!!, 0.01)
    }

    @Test
    fun degradedAccuracyPassesAfterFiveSecondsAndResetsWhenGoodFixReturns() {
        val filter = GpsNoiseFilter()

        assertNotNull(filter.filter(GpsTick(GeoPoint(10.7700, 106.6500), 6.0, 0.0, 8.0, 10_000L)))
        // Within 5s of good fix, 60m is still filtered out
        assertNull(filter.filter(GpsTick(GeoPoint(10.7701, 106.6500), 6.0, 0.0, 60.0, 14_000L)))
        // After >= 5s without good fix, 60m is allowed through so tracking never freezes in alleys
        assertNotNull(filter.filter(GpsTick(GeoPoint(10.7702, 106.6500), 6.0, 0.0, 60.0, 15_000L)))
        // Extreme > 100m noise is always rejected
        assertNull(filter.filter(GpsTick(GeoPoint(10.7703, 106.6500), 6.0, 0.0, 120.0, 16_000L)))

        // Good fix restores strict <= 35m gate
        assertNotNull(filter.filter(GpsTick(GeoPoint(10.7704, 106.6500), 6.0, 0.0, 8.0, 17_000L)))
        assertNull(filter.filter(GpsTick(GeoPoint(10.7705, 106.6500), 6.0, 0.0, 60.0, 19_000L)))
    }

    @Test
    fun derivesSpeedAndBearingWhenChipReportsZeroWhileMovingAndDropsOutOfOrderTicks() {
        val filter = GpsNoiseFilter()

        assertNotNull(filter.filter(GpsTick(GeoPoint(10.7700, 106.6500), 0.0, 0.0, 6.0, 1_000L)))
        // Move ~15m north in 2s with missing speed=0.0 & bearing=0.0
        val moved = filter.filter(GpsTick(GeoPoint(10.770135, 106.6500), 0.0, 0.0, 6.0, 3_000L))
        assertNotNull(moved)
        assertEquals(7.5, moved!!.speedMps, 0.3)
        assertNotNull(moved.bearingDeg)
        assertEquals(GeoPoint(10.770135, 106.6500), moved.point)

        // Older timestamp is rejected so position never jumps backwards
        assertNull(filter.filter(GpsTick(GeoPoint(10.77005, 106.6500), 6.0, 10.0, 5.0, 2_500L)))
    }
}
