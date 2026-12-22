package com.smap.feature.map

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.PoiItem
import kotlin.math.hypot

/**
 * Suppresses accidental map taps while panning, pinching, flinging, or immediately
 * after a camera/pointer gesture ends (Google Maps style tap debouncing).
 */
internal class MapTapGestureGuard(
    private val cooldownMs: Long = NavigationConfig.MAP_TAP_GESTURE_COOLDOWN_MS
) {
    private var gestureCameraMoving: Boolean = false
    private var activeGestureInvalidated: Boolean = false
    private var lastGestureEndMs: Long? = null

    fun onPointerDown() {
        activeGestureInvalidated = false
    }

    fun onMultiTouchOrDrag() {
        activeGestureInvalidated = true
    }

    fun onPointerUp(nowMs: Long) {
        if (activeGestureInvalidated) {
            lastGestureEndMs = nowMs
            activeGestureInvalidated = false
        }
    }

    fun onCameraMoveStarted(isUserGesture: Boolean) {
        if (isUserGesture) gestureCameraMoving = true
    }

    fun onCameraIdle(nowMs: Long) {
        if (gestureCameraMoving) {
            gestureCameraMoving = false
            lastGestureEndMs = nowMs
        }
    }

    fun shouldAcceptTap(nowMs: Long): Boolean {
        val recentEnd = lastGestureEndMs
        val inCooldown = recentEnd != null && (nowMs - recentEnd) < cooldownMs
        return !gestureCameraMoving && !activeGestureInvalidated && !inCooldown
    }
}

internal data class ProjectedPoiPin(
    val poi: PoiItem,
    val screenX: Float,
    val screenY: Float
)

internal fun findNearestResultPoi(
    tapX: Float,
    tapY: Float,
    pins: List<ProjectedPoiPin>,
    hitRadiusPx: Float
): PoiItem? = pins
    .mapNotNull { pin ->
        val distance = hypot((pin.screenX - tapX).toDouble(), (pin.screenY - tapY).toDouble()).toFloat()
        if (distance <= hitRadiusPx) pin.poi to distance else null
    }
    .minByOrNull { it.second }
    ?.first
