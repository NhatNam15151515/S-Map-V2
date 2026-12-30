package com.smap.feature.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.SpeedLimitContributionEntity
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
    @Suppress("UnusedPrivateProperty")
    private val authSyncManager: AuthSyncManager? = null
) : ViewModel() {
    private val state = MutableStateFlow(SpeedometerUiState())
    val uiState = state.asStateFlow()

    var activeProvinceId: String = ""
    var activeBaseDataVersion: String = ""

    @Suppress("LongParameterList")
    fun saveManualLimit(
        limitKmh: Int,
        point: GeoPoint?,
        headingDeg: Double?,
        originalLimit: Int? = null,
        endPoint: GeoPoint? = null,
        isBridge: Boolean = false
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
        viewModelScope.launch {
            runCatching {
                speedLimitDao.upsertDeduplicated(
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
            }.onSuccess {
                state.update { it.copy(isSaving = false, lastSavedLimitKmh = limitKmh, saveFailed = false) }
            }.onFailure {
                state.update { it.copy(isSaving = false, saveFailed = true) }
            }
        }
    }

    fun clearSessionLimit() {
        state.update { it.copy(lastSavedLimitKmh = null, saveFailed = false) }
    }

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
