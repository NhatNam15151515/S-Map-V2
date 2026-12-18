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
}
