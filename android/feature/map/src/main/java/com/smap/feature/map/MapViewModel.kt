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

data class SavedCameraState(
    val target: GeoPoint,
    val zoom: Double,
    val bearing: Double = 0.0,
    val tilt: Double = 0.0,
    val isFollowingUser: Boolean = true
)

data class MapLocationUiState(
    val location: GeoPoint? = null,
    val headingDegrees: Double? = null,
    val recenterRequest: Int = 0,
    val savedCamera: SavedCameraState? = null,
    val isDarkMapOverride: Boolean? = null
)

@HiltViewModel
class MapViewModel @Inject constructor(
    private val locationSource: LocationSource
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(MapLocationUiState())
    val uiState = mutableUiState.asStateFlow()

    private var locationJob: Job? = null

    fun seedCachedState(camera: SavedCameraState?, isDarkMap: Boolean?) {
        mutableUiState.update { current ->
            current.copy(
                savedCamera = current.savedCamera ?: camera,
                isDarkMapOverride = current.isDarkMapOverride ?: isDarkMap
            )
        }
    }

    fun saveCamera(camera: SavedCameraState) {
        mutableUiState.update { it.copy(savedCamera = camera) }
    }

    fun saveDarkMap(isDarkMap: Boolean) {
        mutableUiState.update { it.copy(isDarkMapOverride = isDarkMap) }
    }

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
