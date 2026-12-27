package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.TrafficHazard
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

data class RouteSafetyData(
    val hazards: List<TrafficHazard> = emptyList(),
    val speedLimitContributions: List<SpeedLimitContribution> = emptyList(),
    val laneHints: List<LaneHint> = emptyList()
)

/**
 * Loads community overlay hazards/speed signs/lane hints along a route and observes live Room
 * [SpeedLimitContribution] and [LaneHint] updates.
 */
interface NavigationSafetyDataProvider {
    suspend fun loadForRoute(polyline: List<GeoPoint>): RouteSafetyData
    fun observeLocalSpeedLimitContributions(): Flow<List<SpeedLimitContribution>> = emptyFlow()
    fun observeLocalLaneContributions(): Flow<List<LaneHint>> = emptyFlow()
}
