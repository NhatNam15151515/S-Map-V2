@file:Suppress("MagicNumber")

package com.smap.core.ai

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.safety.SpeedSignDetection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedSignAiPipelineTest {
    @Test
    fun gateBlocksWhenSettingOffOrWhenOsmOrUserLimitExists() {
        val fakeEngine = CountingInferenceEngine(SpeedSignDetection(50, 0.90, 1_000L))
        val controller = AiSpeedSignFallbackController(fakeEngine)
        val pos = GeoPoint(10.78, 106.66)

        assertFalse(controller.shouldRunCamera(aiCameraSettingEnabled = false, hasUserOrOsmSpeedLimit = false))
        assertFalse(controller.shouldRunCamera(aiCameraSettingEnabled = true, hasUserOrOsmSpeedLimit = true))
        assertTrue(controller.shouldRunCamera(aiCameraSettingEnabled = true, hasUserOrOsmSpeedLimit = false))

        assertNull(
            controller.onCameraFrame(
                ByteArray(4),
                2,
                2,
                AiFallbackContext(true, hasUserOrOsmSpeedLimit = true, pos, 90.0, 1_000L)
            )
        )
        assertEquals(0, fakeEngine.calls)
    }

    @Test
    fun throttlesFramesAndConfirmsAfterTwoHighConfidenceDetections() {
        val fakeEngine = CountingInferenceEngine(SpeedSignDetection(60, 0.88, 0L))
        val controller = AiSpeedSignFallbackController(fakeEngine)
        val pos = GeoPoint(10.78, 106.66)

        // Frame 1 at t=1000ms -> accepted by throttle, 1st frame in stability filter (not yet confirmed)
        assertNull(controller.onCameraFrame(ByteArray(4), 2, 2, AiFallbackContext(true, false, pos, 90.0, 1_000L)))
        assertEquals(1, fakeEngine.calls)

        // Frame 2 at t=1100ms -> throttled (< 400ms)
        assertNull(controller.onCameraFrame(ByteArray(4), 2, 2, AiFallbackContext(true, false, pos, 90.0, 1_100L)))
        assertEquals(1, fakeEngine.calls)

        // Frame 3 at t=1500ms -> 2nd high-confidence frame within 4s -> CONFIRMED!
        val confirmed = controller.onCameraFrame(ByteArray(4), 2, 2, AiFallbackContext(true, false, pos, 90.0, 1_500L))
        assertNotNull(confirmed)
        assertEquals(60, confirmed!!.speedLimitKmh)
        assertEquals(2, fakeEngine.calls)
    }
}

private class CountingInferenceEngine(
    private val template: SpeedSignDetection
) : SpeedSignInferenceEngine {
    var calls: Int = 0
    override val isModelLoaded: Boolean = true

    override fun inferFrame(rgbBytes: ByteArray, width: Int, height: Int, timestampMs: Long): SpeedSignDetection {
        calls++
        return template.copy(timestampMs = timestampMs)
    }
}
