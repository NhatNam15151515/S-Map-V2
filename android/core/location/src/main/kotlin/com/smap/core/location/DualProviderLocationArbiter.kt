package com.smap.core.location

import com.smap.core.domain.config.NavigationConfig

/**
 * Coordinates FusedLocationProviderClient and hardware LocationManager.GPS_PROVIDER so hardware
 * GPS seamlessly takes over whenever Fused stalls or becomes unavailable, and signals watchdog
 * restarts when neither provider has delivered a fix within the configured timeout.
 */
class DualProviderLocationArbiter {
    private var lastFusedElapsedMs: Long = 0L
    private var lastAnyFixElapsedMs: Long = 0L
    private var fusedAvailable: Boolean = true

    @Synchronized
    fun onFusedTick(elapsedMs: Long): Boolean {
        lastFusedElapsedMs = elapsedMs
        lastAnyFixElapsedMs = elapsedMs
        fusedAvailable = true
        return true
    }

    @Synchronized
    fun onFusedUnavailable() {
        fusedAvailable = false
        lastFusedElapsedMs = 0L
    }

    @Synchronized
    fun onHardwareGpsTick(elapsedMs: Long): Boolean {
        lastAnyFixElapsedMs = elapsedMs
        return !fusedAvailable ||
            lastFusedElapsedMs == 0L ||
            elapsedMs - lastFusedElapsedMs >= NavigationConfig.GPS_FUSED_STALE_FALLBACK_MS
    }

    @Synchronized
    fun needsRestart(nowElapsedMs: Long): Boolean = lastAnyFixElapsedMs == 0L ||
        nowElapsedMs - lastAnyFixElapsedMs >= NavigationConfig.GPS_WATCHDOG_STALE_RESTART_MS

    @Synchronized
    fun markSessionStarted(nowElapsedMs: Long) {
        lastAnyFixElapsedMs = nowElapsedMs
    }

    @Synchronized
    fun reset() {
        lastFusedElapsedMs = 0L
        lastAnyFixElapsedMs = 0L
        fusedAvailable = true
    }
}
