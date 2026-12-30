package com.smap.core.domain.geometry

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

data class ScaleBarSpec(val widthDp: Float, val value: Int, val isKilometers: Boolean)

object MapScaleBarFormatter {
    /** [zoom] uses a 256-pixel Web Mercator world at zoom zero. */
    fun format(
        latitude: Double,
        zoom: Double,
        density: Float = 1f,
        pixelRatio: Float = density
    ): ScaleBarSpec? {
        val validPosition = latitude.isFinite() && zoom.isFinite()
        val validDensity = density > 0f && pixelRatio > 0f
        if (!validPosition || !validDensity) return null
        val mercatorLatitude = latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        val metersPerDp = EQUATOR_METERS_PER_PIXEL * cos(Math.toRadians(mercatorLatitude)) /
            2.0.pow(zoom) * density / pixelRatio
        val minMeters = MIN_WIDTH_DP * metersPerDp
        val maxMeters = MAX_WIDTH_DP * metersPerDp
        val distance = distanceInMeters(minMeters, maxMeters) ?: return null
        val isKilometers = distance % METERS_PER_KILOMETER == 0
        val value = if (isKilometers) distance / METERS_PER_KILOMETER else distance
        return ScaleBarSpec((distance / metersPerDp).toFloat(), value, isKilometers)
    }

    private fun distanceInMeters(minMeters: Double, maxMeters: Double): Int? {
        if (!maxMeters.isFinite() || maxMeters < 1.0 || minMeters > Int.MAX_VALUE.toDouble()) return null
        val preferred = distancesMeters.lastOrNull { it.toDouble() in minMeters..maxMeters }
        return preferred ?: extendedDistance(minMeters, maxMeters)
    }

    private fun extendedDistance(minMeters: Double, maxMeters: Double): Int? {
        // Extend the 1-2-5 progression at low and high zoom. Use a midpoint when
        // adjacent steps straddle both width limits, so the printed length stays accurate.
        val magnitude = 10.0.pow(floor(log10(maxMeters)))
        val available = minMeters..minOf(maxMeters, Int.MAX_VALUE.toDouble())
        val rounded = distanceMultipliers.asSequence().map { it * magnitude }
            .firstOrNull { it in available && it == floor(it) } ?: ceil(minMeters)
        return rounded.takeIf { it in available }?.toInt()
    }

    private const val EQUATOR_METERS_PER_PIXEL = 156543.03392
    private const val MAX_MERCATOR_LATITUDE = 85.05112878
    private const val MIN_WIDTH_DP = 44.0
    private const val MAX_WIDTH_DP = 108.0
    private const val METERS_PER_KILOMETER = 1000
    private val distancesMeters = listOf(5, 10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000, 100000)
    private val distanceMultipliers = listOf(5.0, 2.5, 2.0, 1.0, 0.5)
}
