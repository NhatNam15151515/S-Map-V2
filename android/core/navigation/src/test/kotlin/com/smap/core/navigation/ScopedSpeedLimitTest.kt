@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScopedSpeedLimitTest {
    private val position = GeoPoint(10.7705, 106.7)
    private val tick = GpsTick(position, 20.0, 0.0, 5.0, 1_000)
    private val sign = SpeedLimitContribution("manual", position, 40, 0.0, SpeedSource.USER_MANUAL)

    @Test
    fun `unknown road keeps the last OSM limit only during a short gap`() {
        val resolver = ScopedSpeedLimit<String>()
        assertEquals(50, resolver.resolve("east", tick, position, 50, emptyList()))
        assertEquals(50, resolver.resolve(null, tick.copy(timestampMs = 2_000), position, null, emptyList()))
        assertNull(resolver.resolve(null, tick.copy(timestampMs = 4_000), position, null, emptyList()))
    }

    @Test
    fun `a confirmed new segment cannot reuse the last segment sign even near the sign`() {
        val resolver = ScopedSpeedLimit<String>()
        val signs = listOf(sign)
        assertEquals(40, resolver.resolve("first", tick, position, 50, signs))
        assertEquals(60, resolver.resolve("second", tick.copy(timestampMs = 2_000), position, 60, signs))
    }

    @Test
    fun `same road uses the latest saved value even after leaving the radius`() {
        val resolver = ScopedSpeedLimit<String>()
        assertEquals(40, resolver.resolve("north", tick, position, 50, listOf(sign)))
        val ahead = GeoPoint(10.7715, 106.7)
        val next = tick.copy(point = ahead, timestampMs = 6_000)
        assertEquals(30, resolver.resolve("north", next, ahead, 50, listOf(sign.copy(speedLimitKmh = 30))))
        assertEquals(50, resolver.resolve("north", next, ahead, 50, emptyList()))
    }

    @Test
    fun `unknown road with reversed heading clears the old direction limit immediately`() {
        val resolver = ScopedSpeedLimit<String>()
        assertEquals(40, resolver.resolve("north", tick, position, 50, listOf(sign)))
        val reversed = tick.copy(bearingDeg = 180.0, timestampMs = 2_000)
        assertNull(resolver.resolve(null, reversed, position, null, listOf(sign)))
    }
}
