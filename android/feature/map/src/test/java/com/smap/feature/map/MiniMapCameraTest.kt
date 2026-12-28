package com.smap.feature.map

import com.smap.core.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniMapCameraTest {

    @Test
    fun viewportZero_returnsNullAndDoesNotFitEarly() {
        val point = GeoPoint(BASE_LAT, BASE_LON)
        assertNull(
            resolveMiniMapCameraTarget(
                linePoints = emptyList(),
                primaryPoint = point,
                secondaryPoint = null,
                viewportWidthPx = 0,
                viewportHeightPx = 0,
                desiredPaddingPx = DEFAULT_PADDING_PX
            )
        )
        assertNull(
            resolveMiniMapCameraTarget(
                linePoints = listOf(point),
                primaryPoint = point,
                secondaryPoint = null,
                viewportWidthPx = VIEWPORT_HALF_WIDTH_PX,
                viewportHeightPx = 0,
                desiredPaddingPx = DEFAULT_PADDING_PX
            )
        )
    }

    @Test
    fun singlePrimaryPointWithEmptyLine_usesCenterZoom17() {
        val point = GeoPoint(BASE_LAT, BASE_LON)
        val result = resolveMiniMapCameraTarget(
            linePoints = emptyList(),
            primaryPoint = point,
            secondaryPoint = null,
            viewportWidthPx = VIEWPORT_WIDTH_PX,
            viewportHeightPx = VIEWPORT_HEIGHT_PX,
            desiredPaddingPx = DEFAULT_PADDING_PX
        )

        assertTrue(result is MiniMapCameraTarget.CenterZoom)
        val target = result as MiniMapCameraTarget.CenterZoom
        assertEquals(point.lat, target.center.lat, EPSILON)
        assertEquals(point.lon, target.center.lon, EPSILON)
        assertEquals(MiniMapCameraDefaults.SINGLE_POINT_ZOOM, target.zoom, EPSILON)
    }

    @Test
    fun twoPointsCloserThan15Meters_usesCenterZoom17() {
        val p1 = GeoPoint(BASE_LAT, BASE_LON)
        val p2 = GeoPoint(NEAR_LAT_7M, BASE_LON)
        val result = resolveMiniMapCameraTarget(
            linePoints = listOf(p1, p2),
            primaryPoint = p1,
            secondaryPoint = p2,
            viewportWidthPx = VIEWPORT_WIDTH_PX,
            viewportHeightPx = VIEWPORT_HEIGHT_PX,
            desiredPaddingPx = DEFAULT_PADDING_PX
        )

        assertTrue(result is MiniMapCameraTarget.CenterZoom)
        val target = result as MiniMapCameraTarget.CenterZoom
        assertEquals(MiniMapCameraDefaults.SINGLE_POINT_ZOOM, target.zoom, EPSILON)
    }

    @Test
    fun twoPointsAround45Meters_usesFitBoundsWithMaxZoomCap() {
        val p1 = GeoPoint(BASE_LAT, BASE_LON)
        val p2 = GeoPoint(NEAR_LAT_45M, BASE_LON)
        val result = resolveMiniMapCameraTarget(
            linePoints = listOf(p1, p2),
            primaryPoint = p1,
            secondaryPoint = p2,
            viewportWidthPx = VIEWPORT_WIDTH_PX,
            viewportHeightPx = VIEWPORT_HEIGHT_PX,
            desiredPaddingPx = DEFAULT_PADDING_PX
        )

        assertTrue(result is MiniMapCameraTarget.FitBounds)
        val target = result as MiniMapCameraTarget.FitBounds
        assertEquals(2, target.points.size)
        assertEquals(DEFAULT_PADDING_PX, target.paddingPx)
        assertEquals(MiniMapCameraDefaults.MAX_FIT_ZOOM, target.maxZoom, EPSILON)
        assertEquals(
            MiniMapCameraDefaults.MAX_FIT_ZOOM,
            clampMiniMapZoom(computedZoom = OVER_ZOOM, maxZoom = target.maxZoom),
            EPSILON
        )
        assertEquals(
            NORMAL_ZOOM,
            clampMiniMapZoom(computedZoom = NORMAL_ZOOM, maxZoom = target.maxZoom),
            EPSILON
        )
    }

    @Test
    fun excessiveDesiredPadding_isClampedToQuarterOfMinViewportSide() {
        val p1 = GeoPoint(BASE_LAT, BASE_LON)
        val p2 = GeoPoint(FAR_LAT, FAR_LON)
        val result = resolveMiniMapCameraTarget(
            linePoints = listOf(p1, p2),
            primaryPoint = p1,
            secondaryPoint = p2,
            viewportWidthPx = WIDE_VIEWPORT_WIDTH_PX,
            viewportHeightPx = SHORT_VIEWPORT_HEIGHT_PX,
            desiredPaddingPx = EXCESSIVE_PADDING_PX
        )

        assertTrue(result is MiniMapCameraTarget.FitBounds)
        val target = result as MiniMapCameraTarget.FitBounds
        assertEquals(EXPECTED_CLAMPED_PADDING_PX, target.paddingPx)
    }

    companion object {
        private const val BASE_LAT = 10.77690
        private const val BASE_LON = 106.70090
        private const val NEAR_LAT_7M = 10.77696
        private const val NEAR_LAT_45M = 10.77730
        private const val FAR_LAT = 10.77850
        private const val FAR_LON = 106.70200
        private const val EPSILON = 1e-6
        private const val VIEWPORT_WIDTH_PX = 800
        private const val VIEWPORT_HALF_WIDTH_PX = 400
        private const val VIEWPORT_HEIGHT_PX = 440
        private const val DEFAULT_PADDING_PX = 48
        private const val WIDE_VIEWPORT_WIDTH_PX = 600
        private const val SHORT_VIEWPORT_HEIGHT_PX = 200
        private const val EXCESSIVE_PADDING_PX = 120
        private const val EXPECTED_CLAMPED_PADDING_PX = 50
        private const val OVER_ZOOM = 19.4
        private const val NORMAL_ZOOM = 15.2
    }
}
