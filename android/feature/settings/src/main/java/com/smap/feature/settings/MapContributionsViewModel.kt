package com.smap.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
class MapContributionsViewModel @Inject constructor(
    speeds: SpeedLimitContributionDao,
    places: PoiContributionDao,
    private val laneDao: LaneContributionDao
) : ViewModel() {
    private val contributions: Flow<MapContributionsState> =
        combine(speeds.observeAll(), places.observeAll(), laneDao.observeAll(), ::groupContributions)

    internal val state = contributions
        .catch { emit(MapContributionsState.Unavailable) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), MapContributionsState.Loading)

    fun saveLaneContribution(
        point: GeoPoint,
        headingDeg: Double?,
        isBridge: Boolean,
        lanesSpec: String,
        vehicleFilter: String = "all"
    ) {
        val cleaned = lanesSpec.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            laneDao.upsertDeduplicated(
                LaneContributionEntity(
                    clientId = UUID.randomUUID().toString(),
                    lat = point.lat,
                    lon = point.lon,
                    headingDeg = headingDeg,
                    isBridge = isBridge,
                    lanesSpec = cleaned,
                    vehicleFilter = vehicleFilter,
                    createdAtMs = System.currentTimeMillis(),
                    isSynced = false
                )
            )
        }
    }
}

internal fun groupContributions(
    speeds: List<SpeedLimitContributionEntity>,
    places: List<PoiContributionEntity>,
    lanes: List<LaneContributionEntity> = emptyList()
): MapContributionsState.Loaded = MapContributionsState.Loaded(
    speeds = speeds,
    added = places.filter { it.actionType.equals(PoiActionType.CREATE.name, ignoreCase = true) },
    edited = places.filter { it.actionType.equals(PoiActionType.UPDATE.name, ignoreCase = true) },
    lanes = lanes
)
