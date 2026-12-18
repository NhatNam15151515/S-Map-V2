package com.smap.feature.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.domain.model.GeoPoint
import com.smap.core.location.LocationSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MapLocationUiState(
    val location: GeoPoint? = null,
    val headingDegrees: Double? = null,
    val recenterRequest: Int = 0
)

@HiltViewModel
class MapViewModel @Inject constructor(
    private val locationSource: LocationSource
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(MapLocationUiState())
    val uiState = mutableUiState.asStateFlow()

    private var locationJob: Job? = null

    fun requestNavigationRecenter() {
        mutableUiState.update { it.copy(recenterRequest = it.recenterRequest + 1) }
    }

    fun stopLocationUpdates() {
        locationJob?.cancel()
        locationJob = null
    }

    fun startLocationUpdates() {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            locationSource.ticks.collect { tick ->
                mutableUiState.update {
                    it.copy(location = tick.point, headingDegrees = tick.bearingDeg)
                }
            }
        }
    }
}
