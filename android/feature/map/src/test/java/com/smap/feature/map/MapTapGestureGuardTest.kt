@file:Suppress("MagicNumber")

package com.smap.feature.map

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTapGestureGuardTest {
    @Test
    fun cleanTapWhenStationaryIsAccepted() {
        val guard = MapTapGestureGuard(cooldownMs = 280L)
        guard.onPointerDown()
        guard.onPointerUp(nowMs = 1_000L)

        assertTrue(guard.shouldAcceptTap(nowMs = 1_005L))
    }

    @Test
    fun tapDuringOrRightAfterFlingIsRejectedUntilCooldownPasses() {
        val guard = MapTapGestureGuard(cooldownMs = 280L)
        guard.onCameraMoveStarted(isUserGesture = true)
        assertFalse(guard.shouldAcceptTap(nowMs = 1_000L))

        guard.onCameraIdle(nowMs = 1_100L)
        assertFalse(guard.shouldAcceptTap(nowMs = 1_200L))
        assertTrue(guard.shouldAcceptTap(nowMs = 1_400L))
    }

    @Test
    fun dragAndMultiTouchPinchTriggerCooldown() {
        val guard = MapTapGestureGuard(cooldownMs = 280L)
        guard.onPointerDown()
        guard.onMultiTouchOrDrag()
        assertFalse(guard.shouldAcceptTap(nowMs = 1_950L))

        guard.onPointerUp(nowMs = 2_000L)
        assertFalse(guard.shouldAcceptTap(nowMs = 2_100L))
        assertTrue(guard.shouldAcceptTap(nowMs = 2_300L))
    }

    @Test
    fun programmaticCameraMoveDoesNotBlockTap() {
        val guard = MapTapGestureGuard(cooldownMs = 280L)
        guard.onCameraMoveStarted(isUserGesture = false)
        guard.onCameraIdle(nowMs = 3_000L)

        assertTrue(guard.shouldAcceptTap(nowMs = 3_010L))
    }

    @Test
    fun findNearestResultPoiMatchesClosestWithinHitRadiusAndIgnoresFar() {
        val first = PoiItem("p1", "Quán 1", "quan 1", GeoPoint(10.77, 106.70))
        val second = PoiItem("p2", "Quán 2", "quan 2", GeoPoint(10.78, 106.71))
        val pins = listOf(
            ProjectedPoiPin(first, screenX = 100f, screenY = 100f),
            ProjectedPoiPin(second, screenX = 140f, screenY = 100f)
        )

        assertEquals(first, findNearestResultPoi(118f, 100f, pins, hitRadiusPx = 30f))
        assertEquals(second, findNearestResultPoi(128f, 100f, pins, hitRadiusPx = 30f))
        assertNull(findNearestResultPoi(200f, 200f, pins, hitRadiusPx = 30f))
    }
}
