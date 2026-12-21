package com.smap.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.PoiActionType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

internal sealed interface MapContributionsState {
    data object Loading : MapContributionsState
    data object Unavailable : MapContributionsState
    data class Loaded(
        val speeds: List<SpeedLimitContributionEntity>,
        val added: List<PoiContributionEntity>,
        val edited: List<PoiContributionEntity>
    ) : MapContributionsState
}

@HiltViewModel
class MapContributionsViewModel @Inject constructor(
    speeds: SpeedLimitContributionDao,
    places: PoiContributionDao
) : ViewModel() {
    private val contributions: Flow<MapContributionsState> =
        combine(speeds.observeAll(), places.observeAll(), ::groupContributions)

    internal val state = contributions
        .catch { emit(MapContributionsState.Unavailable) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), MapContributionsState.Loading)
}

internal fun groupContributions(
    speeds: List<SpeedLimitContributionEntity>,
    places: List<PoiContributionEntity>
): MapContributionsState.Loaded = MapContributionsState.Loaded(
    speeds = speeds,
    added = places.filter { it.actionType.equals(PoiActionType.CREATE.name, ignoreCase = true) },
    edited = places.filter { it.actionType.equals(PoiActionType.UPDATE.name, ignoreCase = true) }
)
