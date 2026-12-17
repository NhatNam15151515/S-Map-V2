package com.smap.core.ai

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.safety.SpeedSignDetection
import com.smap.core.domain.safety.SpeedSignStabilityFilter

/**
 * On-device ONNX Runtime inference abstraction (0 disk image writes, safe no-op if model absent).
 */
interface SpeedSignInferenceEngine {
    val isModelLoaded: Boolean
    fun inferFrame(rgbBytes: ByteArray, width: Int, height: Int, timestampMs: Long): SpeedSignDetection?
}

object NoOpSpeedSignInferenceEngine : SpeedSignInferenceEngine {
    override val isModelLoaded: Boolean = false
    override fun inferFrame(rgbBytes: ByteArray, width: Int, height: Int, timestampMs: Long): SpeedSignDetection? = null
}

data class AiFallbackContext(
    val aiCameraSettingEnabled: Boolean,
    val hasUserOrOsmSpeedLimit: Boolean,
    val currentPosition: GeoPoint,
    val currentHeadingDeg: Double?,
    val timestampMs: Long
)

data class ConfirmedAiSpeedSign(
    val speedLimitKmh: Int,
    val confidence: Double,
    val position: GeoPoint,
    val headingDeg: Double?,
    val confirmedAtMs: Long
)

/**
 * Strict Fallback Gate for offline AI speed-sign recognition:
 * - Only runs when (a) Settings toggle is ON (default OFF) AND (b) road has NO user_manual/OSM limit.
 * - Throttles to 2–3 FPS (minFrameIntervalMs = 400ms) so MapLibre 60fps is never impacted.
 * - Confirms only via [SpeedSignStabilityFilter] (confidence >= 0.80, >= 2 frames within <= 4s).
 */
class AiSpeedSignFallbackController(
    private val inferenceEngine: SpeedSignInferenceEngine,
    private val stabilityFilter: SpeedSignStabilityFilter = SpeedSignStabilityFilter(),
    private val minFrameIntervalMs: Long = DEFAULT_FRAME_INTERVAL_MS
) {
    private var lastProcessedFrameAtMs: Long? = null

    fun shouldRunCamera(
        aiCameraSettingEnabled: Boolean,
        hasUserOrOsmSpeedLimit: Boolean
    ): Boolean = aiCameraSettingEnabled && !hasUserOrOsmSpeedLimit && inferenceEngine.isModelLoaded

    fun onCameraFrame(
        rgbBytes: ByteArray,
        width: Int,
        height: Int,
        ctx: AiFallbackContext
    ): ConfirmedAiSpeedSign? {
        if (!shouldRunCamera(ctx.aiCameraSettingEnabled, ctx.hasUserOrOsmSpeedLimit)) {
            stabilityFilter.clear()
            return null
        }

        val prevTs = lastProcessedFrameAtMs
        if (prevTs != null && ctx.timestampMs - prevTs < minFrameIntervalMs) {
            return null
        }
        lastProcessedFrameAtMs = ctx.timestampMs

        val raw = inferenceEngine.inferFrame(rgbBytes, width, height, ctx.timestampMs)
        val confirmedKmh = raw?.let { stabilityFilter.submit(it) }
        return if (raw != null && confirmedKmh != null) {
            ConfirmedAiSpeedSign(
                speedLimitKmh = confirmedKmh,
                confidence = raw.confidence,
                position = ctx.currentPosition,
                headingDeg = ctx.currentHeadingDeg,
                confirmedAtMs = ctx.timestampMs
            )
        } else {
            null
        }
    }

    companion object {
        const val DEFAULT_FRAME_INTERVAL_MS: Long = 400L // 2.5 FPS throttle
    }
}
