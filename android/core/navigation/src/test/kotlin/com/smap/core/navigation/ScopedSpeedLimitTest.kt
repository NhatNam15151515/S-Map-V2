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
    private val sign = SpeedLimitContribution("manual", position, 40, 0.0, SpeedSource.USER_MANUAL, isLocal = true)

    @Test
    fun `unknown road keeps the last OSM limit only during a short gap`() {
        val resolver = ScopedSpeedLimit<String>()
        assertEquals(50, resolver.resolve("east", tick, position, 50, emptyList()).effectiveLimit())
        val briefGap = resolver.resolve(null, tick.copy(timestampMs = 2_000), position, null, emptyList())
        val expired = resolver.resolve(null, tick.copy(timestampMs = 4_000), position, null, emptyList())
        assertEquals(50, briefGap.effectiveLimit())
        assertNull(expired.effectiveLimit())
    }

    @Test
    fun `a conflict starts with road data and remembers a choice for the same pair`() {
        val resolver = ScopedSpeedLimit<String>()
        val signs = listOf(sign)
        val first = resolver.resolve("first", tick, position, 50, signs)
        val conflict = SpeedLimitConflict(50, 40)
        val choices = mapOf(conflict to SpeedLimitChoice.PERSONAL)
        assertEquals(conflict, first.conflict)
        assertEquals(50, first.effectiveLimit())
        assertEquals(40, first.effectiveLimit(choices))
        assertEquals(50, first.effectiveLimit(mapOf(conflict to SpeedLimitChoice.ROAD)))
        val second = resolver.resolve("second", tick.copy(timestampMs = 2_000), position, 60, signs)
        assertEquals(60, second.effectiveLimit(choices))
    }

    @Test
    fun `personal limit applies along its matched segment and drops when leaving scope`() {
        val resolver = ScopedSpeedLimit<String>()
        val segmentSign = sign.copy(endPoint = GeoPoint(10.7715, 106.7))
        assertEquals(40, resolver.resolve("north", tick, position, null, listOf(segmentSign)).effectiveLimit())
        val midSegment = GeoPoint(10.7710, 106.7)
        val midTick = tick.copy(point = midSegment, timestampMs = 3_000)
        assertEquals(40, resolver.resolve("north", midTick, midSegment, null, listOf(segmentSign)).effectiveLimit())
        val farAway = GeoPoint(10.7750, 106.7)
        val farTick = tick.copy(point = farAway, timestampMs = 6_000)
        assertNull(resolver.resolve("new-road", farTick, farAway, null, listOf(segmentSign)).effectiveLimit())
        assertEquals(50, resolver.resolve("north", farTick, farAway, 50, emptyList()).effectiveLimit())
    }

    @Test
    fun `matching personal and road limits do not create a conflict`() {
        val reading = ScopedSpeedLimit<String>().resolve("north", tick, position, 40, listOf(sign))
        assertEquals(40, reading.effectiveLimit())
        assertNull(reading.conflict)
    }

    @Test
    fun `reversed heading, bridge mismatch, and rejected local signs are ignored`() {
        val resolver = ScopedSpeedLimit<String>()
        assertEquals(50, resolver.resolve("north", tick, position, 50, listOf(sign)).effectiveLimit())
        val reversed = tick.copy(bearingDeg = 180.0, timestampMs = 2_000)
        assertNull(resolver.resolve(null, reversed, position, null, listOf(sign)).effectiveLimit())

        val bridgeSign = sign.copy(id = "bridge", isBridge = true, speedLimitKmh = 60)
        assertNull(
            resolver.resolve("north", tick, position, null, listOf(bridgeSign), isOnBridge = false).effectiveLimit()
        )
        assertEquals(
            60,
            resolver.resolve("north", tick, position, null, listOf(bridgeSign), isOnBridge = true).effectiveLimit()
        )

        val rejectedSign = sign.copy(id = "rejected", reviewStatus = "REJECTED", speedLimitKmh = 30)
        assertNull(resolver.resolve("north", tick, position, null, listOf(rejectedSign)).effectiveLimit())
    }
}
