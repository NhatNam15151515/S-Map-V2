@file:Suppress("MagicNumber")

package com.smap.core.location

import android.content.Context
import android.location.Location
import androidx.test.core.app.ApplicationProvider
import com.smap.core.location.AndroidFusedLocationSource.Companion.toGpsTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AndroidFusedLocationTest {
    @Test
    fun androidLocationMapsCleanlyToGpsTick() {
        val loc = Location("fused").apply {
            latitude = 10.7769
            longitude = 106.7009
            speed = 8.5f
            bearing = 120.0f
            accuracy = 6.0f
            time = 5_000L
        }
        val tick = loc.toGpsTick()
        assertEquals(10.7769, tick.point.lat, 1e-6)
        assertEquals(106.7009, tick.point.lon, 1e-6)
        assertEquals(8.5, tick.speedMps, 1e-3)
        assertEquals(120.0, tick.bearingDeg!!, 1e-3)
        assertEquals(6.0, tick.accuracyMeters, 1e-3)
        assertEquals(5_000L, tick.timestampMs)

        val noBearing = Location("fused").apply {
            latitude = 10.77
            longitude = 106.70
        }
        assertNull(noBearing.toGpsTick().bearingDeg)
    }

    @Test
    fun foregroundServiceIntentsCarryLocalizedExtras() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val start = NavigationForegroundService.startIntent(
            context = ctx,
            channelName = "Navigation",
            title = "S-Map",
            content = "Navigating"
        )
        assertEquals(NavigationForegroundService.ACTION_START, start.action)
        assertEquals("S-Map", start.getStringExtra(NavigationForegroundService.EXTRA_TITLE))

        val stop = NavigationForegroundService.stopIntent(ctx)
        assertEquals(NavigationForegroundService.ACTION_STOP, stop.action)
    }
}
