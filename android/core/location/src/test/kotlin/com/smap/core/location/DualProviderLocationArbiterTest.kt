@file:Suppress("MagicNumber")

package com.smap.core.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DualProviderLocationArbiterTest {
    @Test
    fun hardwareGpsIsSuppressedWhileFusedIsFreshAndTakesOverWhenStaleOrUnavailable() {
        val arbiter = DualProviderLocationArbiter()
        arbiter.markSessionStarted(1_000L)

        // Fresh fused tick suppresses duplicate hardware GPS tick within 3s
        assertTrue(arbiter.onFusedTick(2_000L))
        assertFalse(arbiter.onHardwareGpsTick(3_500L))

        // After 3s without fused, hardware GPS seamlessly takes over
        assertTrue(arbiter.onHardwareGpsTick(5_000L))

        // New fused tick resumes primary ownership
        assertTrue(arbiter.onFusedTick(6_000L))
        assertFalse(arbiter.onHardwareGpsTick(6_500L))

        // Explicit fused unavailable immediately hands over to hardware GPS
        arbiter.onFusedUnavailable()
        assertTrue(arbiter.onHardwareGpsTick(6_600L))
    }

    @Test
    fun watchdogTriggersRestartOnlyAfterEightSecondsWithoutAnyFix() {
        val arbiter = DualProviderLocationArbiter()
        arbiter.markSessionStarted(10_000L)

        assertFalse(arbiter.needsRestart(17_999L))
        assertTrue(arbiter.needsRestart(18_000L))

        arbiter.onHardwareGpsTick(18_500L)
        assertFalse(arbiter.needsRestart(26_000L))
        assertTrue(arbiter.needsRestart(26_500L))
    }
}
