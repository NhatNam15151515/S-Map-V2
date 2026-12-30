package com.smap.feature.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import com.smap.core.location.VoiceAlertPriority
import com.smap.core.location.VoiceAlertSpeaker
import com.smap.core.sync.AuthSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SpeedometerUiState(
    val isSaving: Boolean = false,
    val lastSavedLimitKmh: Int? = null,
    val saveFailed: Boolean = false
)

/** Prefer the current segment limit; use the session's saved manual limit when it is unavailable. */
internal fun resolveEffectiveSpeedLimitKmh(
    roadLimitKmh: Int?,
    savedPersonalLimitKmh: Int?
): Int? = roadLimitKmh?.takeIf { it > 0 } ?: savedPersonalLimitKmh?.takeIf { it > 0 }

@HiltViewModel
class NavigationSpeedometerViewModel @Inject constructor(
    private val speedLimitDao: SpeedLimitContributionDao,
    private val voiceAlertSpeaker: VoiceAlertSpeaker,
    private val authSyncManager: AuthSyncManager? = null
) : ViewModel() {
    private val state = MutableStateFlow(SpeedometerUiState())
    val uiState = state.asStateFlow()

    var activeProvinceId: String = ""
    var activeBaseDataVersion: String = ""
    private var activeSegment: ActiveManualSpeedSegment? = null
    private var lastPointOnSameRoad: GeoPoint? = null
    private var hasPendingManualSync: Boolean = false

    @Suppress("LongParameterList")
    fun saveManualLimit(
        limitKmh: Int,
        point: GeoPoint?,
        headingDeg: Double?,
        originalLimit: Int? = null,
        endPoint: GeoPoint? = null,
        isBridge: Boolean = false,
        stepIndex: Int? = null,
        streetName: String = ""
    ) {
        val supportedLimit = limitKmh in SUPPORTED_SPEED_LIMITS || limitKmh == originalLimit
        if (!supportedLimit || point == null) {
            state.update { it.copy(saveFailed = true) }
            return
        }
        state.update { it.copy(isSaving = true, saveFailed = false) }
        val now = System.currentTimeMillis()
        val timeline = ContributionTimelineCodec.encode(
            listOf(ContributionTimelineEvent(ContributionTimelineEventType.CREATED, now, "$limitKmh km/h"))
        )
        val previous = activeSegment
        viewModelScope.launch {
            runCatching {
                closePreviousSegmentIfContinued(previous, point, headingDeg, stepIndex, streetName)
                val savedId = speedLimitDao.upsertDeduplicated(
                    SpeedLimitContributionEntity(
                        clientId = UUID.randomUUID().toString(),
                        lat = point.lat,
                        lon = point.lon,
                        endLat = endPoint?.lat,
                        endLon = endPoint?.lon,
                        speedLimitKmh = limitKmh,
                        headingDeg = headingDeg,
                        isBridge = isBridge,
                        source = SpeedSource.USER_MANUAL.name.lowercase(Locale.ROOT),
                        confidence = CONFIDENCE_CERTAIN,
                        createdAtMs = now,
                        updatedAtMs = now,
                        provinceId = activeProvinceId.lowercase(Locale.US),
                        baseDataVersion = activeBaseDataVersion,
                        lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
                        timelineJson = timeline
                    )
                )
                val initialEndMeters = endPoint?.let { MapGeometryUtils.haversineMeters(point, it) } ?: 0.0
                activeSegment = ActiveManualSpeedSegment(
                    clientId = savedId,
                    startPoint = point,
                    headingDeg = headingDeg,
                    stepIndex = stepIndex,
                    streetName = streetName.trim(),
                    initialEndMeters = initialEndMeters
                )
                lastPointOnSameRoad = point
            }.onSuccess {
                hasPendingManualSync = true
                state.update { it.copy(isSaving = false, lastSavedLimitKmh = limitKmh, saveFailed = false) }
            }.onFailure {
                state.update { it.copy(isSaving = false, saveFailed = true) }
            }
        }
    }

    fun onRouteProgress(point: GeoPoint?, stepIndex: Int?, streetName: String, headingDeg: Double?) {
        val current = activeSegment ?: return
        if (point == null) return
        if (isSameRoad(current, stepIndex, streetName, headingDeg)) {
            lastPointOnSameRoad = point
        } else {
            finalizeActiveSegment()
        }
    }

    fun clearSessionLimit() {
        val shouldSync = hasPendingManualSync
        hasPendingManualSync = false
        finalizeActiveSegment(enqueueSyncWhenDone = shouldSync)
        state.update { it.copy(lastSavedLimitKmh = null, saveFailed = false) }
    }

    override fun onCleared() {
        super.onCleared()
        if (hasPendingManualSync) {
            hasPendingManualSync = false
            authSyncManager?.enqueueBackgroundSync()
        }
    }

    private suspend fun closePreviousSegmentIfContinued(
        previous: ActiveManualSpeedSegment?,
        nextPoint: GeoPoint,
        headingDeg: Double?,
        stepIndex: Int?,
        streetName: String
    ) {
        if (previous == null) return
        val dist = MapGeometryUtils.haversineMeters(previous.startPoint, nextPoint)
        val sameRoad = isSameRoad(previous, stepIndex, streetName, headingDeg)
        if (sameRoad && dist > DatabaseSchema.SPEED_DEDUP_RADIUS_METERS) {
            speedLimitDao.updateEndPoint(
                previous.clientId,
                nextPoint.lat,
                nextPoint.lon,
                System.currentTimeMillis()
            )
        }
    }

    private fun finalizeActiveSegment(enqueueSyncWhenDone: Boolean = false) {
        val current = activeSegment
        val lastPoint = lastPointOnSameRoad
        activeSegment = null
        lastPointOnSameRoad = null
        val travelled = if (current != null && lastPoint != null) {
            MapGeometryUtils.haversineMeters(current.startPoint, lastPoint)
        } else {
            0.0
        }
        val shouldExtend = current != null &&
            lastPoint != null &&
            travelled > current.initialEndMeters &&
            travelled > DatabaseSchema.SPEED_DEDUP_RADIUS_METERS
        if (shouldExtend) {
            val now = System.currentTimeMillis()
            viewModelScope.launch {
                runCatching {
                    speedLimitDao.updateEndPoint(current!!.clientId, lastPoint!!.lat, lastPoint.lon, now)
                }
                if (enqueueSyncWhenDone) authSyncManager?.enqueueBackgroundSync()
            }
        } else if (enqueueSyncWhenDone) {
            authSyncManager?.enqueueBackgroundSync()
        }
    }

    private fun isSameRoad(
        segment: ActiveManualSpeedSegment,
        stepIndex: Int?,
        streetName: String,
        headingDeg: Double?
    ): Boolean {
        val headingCompatible = segment.headingDeg == null ||
            headingDeg == null ||
            MapGeometryUtils.angularDiffDegrees(segment.headingDeg, headingDeg) <=
            DatabaseSchema.SPEED_DEDUP_HEADING_TOLERANCE_DEG
        val sameStep = segment.stepIndex != null && stepIndex != null && segment.stepIndex == stepIndex
        val sameStreet = segment.streetName.isNotBlank() &&
            segment.streetName.equals(streetName.trim(), ignoreCase = true)
        return headingCompatible && (sameStep || (segment.stepIndex == null && sameStreet))
    }

    private data class ActiveManualSpeedSegment(
        val clientId: String,
        val startPoint: GeoPoint,
        val headingDeg: Double?,
        val stepIndex: Int?,
        val streetName: String,
        val initialEndMeters: Double
    )

    fun speakTurnInstruction(message: String) {
        voiceAlertSpeaker.speak(message, VoiceAlertPriority.NORMAL)
    }

    fun speakOverspeed(message: String) {
        voiceAlertSpeaker.speak(message, VoiceAlertPriority.URGENT)
    }

    companion object {
        val SUPPORTED_SPEED_LIMITS = listOf(30, 40, 50, 60, 70, 80)
        private const val CONFIDENCE_CERTAIN = 1.0
    }
}
