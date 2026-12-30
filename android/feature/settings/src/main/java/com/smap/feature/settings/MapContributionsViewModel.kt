package com.smap.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.poi.MapPointResolver
import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.poi.ContributionLifecycleStatus
import com.smap.core.domain.poi.ContributionStateMachine
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import com.smap.core.sync.AuthSyncManager
import com.smap.core.sync.FirestoreSyncEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ContributionKind {
    SPEED,
    POI_ADDED,
    POI_EDITED,
    LANE
}

data class SpeedContributionUpdate(
    val clientId: String,
    val start: GeoPoint,
    val end: GeoPoint?,
    val headingDeg: Double?,
    val speedLimitKmh: Int,
    val vehicleType: String,
    val isBridge: Boolean
)

data class LaneContributionUpdate(
    val clientId: String,
    val start: GeoPoint,
    val end: GeoPoint?,
    val headingDeg: Double?,
    val lanesSpec: String,
    val vehicleFilter: String,
    val isBridge: Boolean
)

data class ContributionDetailTarget(
    val kind: ContributionKind,
    val clientId: String
)

data class ContributionAddressKey(
    val clientId: String,
    val lat: Double,
    val lon: Double,
    val endLat: Double?,
    val endLon: Double?
)

data class SegmentAddressLabels(
    val startLabel: String,
    val endLabel: String? = null
)

internal sealed interface MapContributionsState {
    data object Loading : MapContributionsState
    data object Unavailable : MapContributionsState
    data class Loaded(
        val speeds: List<SpeedLimitContributionEntity>,
        val added: List<PoiContributionEntity>,
        val edited: List<PoiContributionEntity>,
        val lanes: List<LaneContributionEntity> = emptyList()
    ) : MapContributionsState
}

@HiltViewModel
@Suppress("TooManyFunctions")
class MapContributionsViewModel @Inject constructor(
    private val speedDao: SpeedLimitContributionDao,
    private val poiDao: PoiContributionDao,
    private val laneDao: LaneContributionDao,
    private val authSyncManager: AuthSyncManager,
    private val pointResolver: MapPointResolver,
    private val routingManager: MultiProvinceRoutingManager
) : ViewModel() {
    private val contributions: Flow<MapContributionsState> =
        combine(speedDao.observeAll(), poiDao.observeAll(), laneDao.observeAll(), ::groupContributions)

    internal val state = contributions
        .catch { emit(MapContributionsState.Unavailable) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), MapContributionsState.Loading)

    private val noticeFlow = MutableStateFlow<Int?>(null)
    val notice = noticeFlow.asStateFlow()

    private val selectedTargetFlow = MutableStateFlow<ContributionDetailTarget?>(null)
    val selectedTarget = selectedTargetFlow.asStateFlow()

    private val resolvedAddressesFlow =
        MutableStateFlow<Map<ContributionAddressKey, SegmentAddressLabels>>(emptyMap())
    val resolvedAddresses = resolvedAddressesFlow.asStateFlow()
    private val inFlightKeys = ConcurrentHashMap.newKeySet<ContributionAddressKey>()

    private val resolvedPolylinesFlow =
        MutableStateFlow<Map<ContributionAddressKey, List<GeoPoint>>>(emptyMap())
    val resolvedPolylines = resolvedPolylinesFlow.asStateFlow()
    private val inFlightPolylineKeys = ConcurrentHashMap.newKeySet<ContributionAddressKey>()

    var activeProvinceId: String = ""
    var activeBaseDataVersion: String = ""

    fun ensurePolylineResolved(key: ContributionAddressKey, start: GeoPoint, end: GeoPoint) {
        if (resolvedPolylinesFlow.value.containsKey(key) || !inFlightPolylineKeys.add(key)) return
        val province = activeProvinceId.takeIf(String::isNotBlank)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = routingManager.resolveSegmentPolyline(start, end, province)
                if (result.points.size >= 2) {
                    resolvedPolylinesFlow.update { current -> current + (key to result.points) }
                }
            } finally {
                inFlightPolylineKeys.remove(key)
            }
        }
    }

    fun ensureAddressResolved(key: ContributionAddressKey) {
        if (resolvedAddressesFlow.value.containsKey(key) || !inFlightKeys.add(key)) return
        val province = activeProvinceId.takeIf(String::isNotBlank)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val startLabel = pointResolver.resolveRoadAddressLabel(GeoPoint(key.lat, key.lon), province).orEmpty()
                val endLabel = if (key.endLat != null && key.endLon != null) {
                    pointResolver.resolveRoadAddressLabel(GeoPoint(key.endLat, key.endLon), province)
                } else {
                    null
                }
                if (startLabel.isNotBlank() || !endLabel.isNullOrBlank()) {
                    resolvedAddressesFlow.update { current ->
                        current + (key to SegmentAddressLabels(startLabel = startLabel, endLabel = endLabel))
                    }
                }
            } finally {
                inFlightKeys.remove(key)
            }
        }
    }

    fun openDetail(kind: ContributionKind, clientId: String) {
        selectedTargetFlow.value = ContributionDetailTarget(kind, clientId)
    }

    fun closeDetail() {
        selectedTargetFlow.value = null
    }

    fun consumeNotice() {
        noticeFlow.value = null
    }

    fun refreshReviews() {
        viewModelScope.launch(Dispatchers.IO) {
            authSyncManager.syncFirestoreNow()
        }
    }

    @Suppress("LongParameterList")
    fun saveLaneContribution(
        point: GeoPoint,
        headingDeg: Double?,
        isBridge: Boolean,
        lanesSpec: String,
        vehicleFilter: String = "all",
        end: GeoPoint? = null
    ) {
        val cleaned = lanesSpec.trim()
        if (cleaned.isEmpty()) return
        val now = System.currentTimeMillis()
        val timeline = ContributionTimelineCodec.encode(
            listOf(ContributionTimelineEvent(ContributionTimelineEventType.CREATED, now, cleaned))
        )
        viewModelScope.launch(Dispatchers.IO) {
            laneDao.upsertDeduplicated(
                LaneContributionEntity(
                    clientId = UUID.randomUUID().toString(),
                    lat = point.lat,
                    lon = point.lon,
                    endLat = end?.lat,
                    endLon = end?.lon,
                    headingDeg = headingDeg,
                    isBridge = isBridge,
                    lanesSpec = cleaned,
                    vehicleFilter = vehicleFilter,
                    provinceId = activeProvinceId.lowercase(java.util.Locale.US),
                    baseDataVersion = activeBaseDataVersion,
                    createdAtMs = now,
                    updatedAtMs = now,
                    isSynced = false,
                    lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
                    timelineJson = timeline
                )
            )
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun submitContribution(kind: ContributionKind, clientId: String) {
        if (!authSyncManager.isSignedInForFirestore()) {
            noticeFlow.value = R.string.contribution_login_required
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val submitted = when (kind) {
                ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> submitPoi(clientId, now)
                ContributionKind.SPEED -> submitSpeed(clientId, now)
                ContributionKind.LANE -> submitLane(clientId, now)
            }
            if (submitted) authSyncManager.enqueueBackgroundSync()
        }
    }

    fun withdrawContribution(kind: ContributionKind, clientId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val col = when (kind) {
                ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> FirestoreSyncEngine.COL_CONTRIB_POIS
                ContributionKind.SPEED -> FirestoreSyncEngine.COL_CONTRIB_SPEEDS
                ContributionKind.LANE -> FirestoreSyncEngine.COL_CONTRIB_LANES
            }
            val needsRemoteDelete = isContributionSynced(kind, clientId)
            if (needsRemoteDelete && !authSyncManager.withdrawFirestoreContribution(col, clientId)) {
                noticeFlow.value = R.string.contribution_withdraw_failed
                return@launch
            }
            when (kind) {
                ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> withdrawPoi(clientId, now)
                ContributionKind.SPEED -> withdrawSpeed(clientId, now)
                ContributionKind.LANE -> withdrawLane(clientId, now)
            }
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun deleteContribution(kind: ContributionKind, clientId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val shouldMarkDeletedForSync = authSyncManager.isSignedInForFirestore() ||
                isContributionSynced(kind, clientId)
            when (kind) {
                ContributionKind.POI_ADDED, ContributionKind.POI_EDITED ->
                    deleteOrTombstonePoi(clientId, shouldMarkDeletedForSync)
                ContributionKind.SPEED ->
                    deleteOrTombstoneSpeed(clientId, shouldMarkDeletedForSync)
                ContributionKind.LANE ->
                    deleteOrTombstoneLane(clientId, shouldMarkDeletedForSync)
            }
            if (shouldMarkDeletedForSync) authSyncManager.enqueueBackgroundSync()
        }
    }

    private suspend fun isContributionSynced(kind: ContributionKind, clientId: String): Boolean = when (kind) {
        ContributionKind.POI_ADDED, ContributionKind.POI_EDITED -> poiDao.findById(clientId)?.isSynced == true
        ContributionKind.SPEED -> speedDao.findById(clientId)?.isSynced == true
        ContributionKind.LANE -> laneDao.findById(clientId)?.isSynced == true
    }

    private suspend fun deleteOrTombstonePoi(clientId: String, tombstone: Boolean) {
        val existing = poiDao.findById(clientId) ?: return
        if (tombstone) {
            poiDao.upsert(
                existing.copy(
                    isSynced = false,
                    syncStatus = DatabaseSchema.SYNC_STATUS_DELETED_PENDING,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        } else {
            poiDao.deleteById(clientId)
        }
    }

    private suspend fun deleteOrTombstoneSpeed(clientId: String, tombstone: Boolean) {
        val existing = speedDao.findById(clientId) ?: return
        if (tombstone) {
            speedDao.upsert(
                existing.copy(
                    isSynced = false,
                    syncStatus = DatabaseSchema.SYNC_STATUS_DELETED_PENDING,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        } else {
            speedDao.deleteById(clientId)
        }
    }

    private suspend fun deleteOrTombstoneLane(clientId: String, tombstone: Boolean) {
        val existing = laneDao.findById(clientId) ?: return
        if (tombstone) {
            laneDao.upsert(
                existing.copy(
                    isSynced = false,
                    syncStatus = DatabaseSchema.SYNC_STATUS_DELETED_PENDING,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        } else {
            laneDao.deleteById(clientId)
        }
    }

    fun updateSpeedContribution(update: SpeedContributionUpdate) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = speedDao.findById(update.clientId) ?: return@launch
            val now = System.currentTimeMillis()
            val event = ContributionTimelineEvent(
                type = ContributionTimelineEventType.EDITED,
                timestampMs = now,
                note = "${update.speedLimitKmh} km/h"
            )
            speedDao.upsert(
                existing.copy(
                    lat = update.start.lat,
                    lon = update.start.lon,
                    endLat = update.end?.lat,
                    endLon = update.end?.lon,
                    headingDeg = update.headingDeg,
                    speedLimitKmh = update.speedLimitKmh,
                    vehicleType = update.vehicleType,
                    isBridge = update.isBridge,
                    lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
                    rejectionReason = "",
                    isSynced = false,
                    syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
                    updatedAtMs = now,
                    timelineJson = ContributionTimelineCodec.append(existing.timelineJson, event)
                )
            )
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun updateLaneContribution(update: LaneContributionUpdate) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = laneDao.findById(update.clientId) ?: return@launch
            val now = System.currentTimeMillis()
            val event = ContributionTimelineEvent(
                type = ContributionTimelineEventType.EDITED,
                timestampMs = now,
                note = update.lanesSpec
            )
            laneDao.upsert(
                existing.copy(
                    lat = update.start.lat,
                    lon = update.start.lon,
                    endLat = update.end?.lat,
                    endLon = update.end?.lon,
                    headingDeg = update.headingDeg,
                    lanesSpec = update.lanesSpec,
                    vehicleFilter = update.vehicleFilter,
                    isBridge = update.isBridge,
                    provinceId = existing.provinceId.ifBlank { activeProvinceId.lowercase(java.util.Locale.US) },
                    baseDataVersion = existing.baseDataVersion.ifBlank { activeBaseDataVersion },
                    lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
                    rejectionReason = "",
                    isSynced = false,
                    syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
                    updatedAtMs = now,
                    timelineJson = ContributionTimelineCodec.append(existing.timelineJson, event)
                )
            )
            authSyncManager.enqueueBackgroundSync()
        }
    }

    fun updatePoiPoint(clientId: String, point: GeoPoint, address: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = poiDao.findById(clientId) ?: return@launch
            val now = System.currentTimeMillis()
            val event = ContributionTimelineEvent(
                type = ContributionTimelineEventType.EDITED,
                timestampMs = now,
                note = address.ifBlank { existing.address }
            )
            poiDao.upsert(
                existing.copy(
                    lat = point.lat,
                    lon = point.lon,
                    address = address.ifBlank { existing.address },
                    lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
                    rejectionReason = "",
                    isSynced = false,
                    syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
                    updatedAtMs = now,
                    timelineJson = ContributionTimelineCodec.append(existing.timelineJson, event)
                )
            )
            authSyncManager.enqueueBackgroundSync()
        }
    }

    private suspend fun submitPoi(clientId: String, now: Long): Boolean {
        val item = poiDao.findById(clientId) ?: return false
        val current = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
        val (next, event) = ContributionStateMachine.submit(current, now) ?: return false
        poiDao.upsert(
            item.copy(
                provinceId = item.provinceId.ifBlank { activeProvinceId.lowercase(java.util.Locale.US) },
                baseDataVersion = item.baseDataVersion.ifBlank { activeBaseDataVersion },
                lifecycleStatus = next.name,
                reviewStatus = DatabaseSchema.REVIEW_STATUS_PENDING,
                rejectionReason = "",
                isSynced = false,
                syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
                updatedAtMs = now,
                timelineJson = ContributionTimelineCodec.append(item.timelineJson, event)
            )
        )
        return true
    }

    private suspend fun submitSpeed(clientId: String, now: Long): Boolean {
        val item = speedDao.findById(clientId) ?: return false
        val current = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
        val (next, event) = ContributionStateMachine.submit(current, now) ?: return false
        speedDao.upsert(
            item.copy(
                provinceId = item.provinceId.ifBlank { activeProvinceId.lowercase(java.util.Locale.US) },
                baseDataVersion = item.baseDataVersion.ifBlank { activeBaseDataVersion },
                lifecycleStatus = next.name,
                reviewStatus = DatabaseSchema.REVIEW_STATUS_PENDING,
                rejectionReason = "",
                isSynced = false,
                syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
                updatedAtMs = now,
                timelineJson = ContributionTimelineCodec.append(item.timelineJson, event)
            )
        )
        return true
    }

    private suspend fun submitLane(clientId: String, now: Long): Boolean {
        val item = laneDao.findById(clientId) ?: return false
        val current = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
        val (next, event) = ContributionStateMachine.submit(current, now) ?: return false
        laneDao.upsert(
            item.copy(
                provinceId = item.provinceId.ifBlank { activeProvinceId.lowercase(java.util.Locale.US) },
                baseDataVersion = item.baseDataVersion.ifBlank { activeBaseDataVersion },
                lifecycleStatus = next.name,
                reviewStatus = DatabaseSchema.REVIEW_STATUS_PENDING,
                rejectionReason = "",
                isSynced = false,
                syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
                updatedAtMs = now,
                timelineJson = ContributionTimelineCodec.append(item.timelineJson, event)
            )
        )
        return true
    }

    private suspend fun withdrawPoi(clientId: String, now: Long) {
        val item = poiDao.findById(clientId) ?: return
        val current = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
        val (next, event) = ContributionStateMachine.withdraw(current, now) ?: return
        poiDao.upsert(
            item.copy(
                lifecycleStatus = next.name,
                isSynced = false,
                updatedAtMs = now,
                timelineJson = ContributionTimelineCodec.append(item.timelineJson, event)
            )
        )
    }

    private suspend fun withdrawSpeed(clientId: String, now: Long) {
        val item = speedDao.findById(clientId) ?: return
        val current = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
        val (next, event) = ContributionStateMachine.withdraw(current, now) ?: return
        speedDao.upsert(
            item.copy(
                lifecycleStatus = next.name,
                isSynced = false,
                updatedAtMs = now,
                timelineJson = ContributionTimelineCodec.append(item.timelineJson, event)
            )
        )
    }

    private suspend fun withdrawLane(clientId: String, now: Long) {
        val item = laneDao.findById(clientId) ?: return
        val current = ContributionLifecycleStatus.fromRaw(item.lifecycleStatus)
        val (next, event) = ContributionStateMachine.withdraw(current, now) ?: return
        laneDao.upsert(
            item.copy(
                lifecycleStatus = next.name,
                isSynced = false,
                updatedAtMs = now,
                timelineJson = ContributionTimelineCodec.append(item.timelineJson, event)
            )
        )
    }
}

internal fun groupContributions(
    speeds: List<SpeedLimitContributionEntity>,
    places: List<PoiContributionEntity>,
    lanes: List<LaneContributionEntity> = emptyList()
): MapContributionsState.Loaded {
    val activePlaces = places.filterNot { it.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING }
    return MapContributionsState.Loaded(
        speeds = speeds.filterNot { it.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING },
        added = activePlaces.filter {
            it.actionType.equals(DatabaseSchema.ACTION_ADD, ignoreCase = true) ||
                it.actionType.equals(PoiActionType.CREATE.name, ignoreCase = true)
        },
        edited = activePlaces.filter {
            it.actionType.equals(DatabaseSchema.ACTION_EDIT, ignoreCase = true) ||
                it.actionType.equals(PoiActionType.UPDATE.name, ignoreCase = true)
        },
        lanes = lanes.filterNot { it.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING }
    )
}
