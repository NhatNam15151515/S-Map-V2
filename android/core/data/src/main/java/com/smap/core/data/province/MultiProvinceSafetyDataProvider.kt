package com.smap.core.data.province

import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.navigation.NavigationSafetyDataProvider
import com.smap.core.navigation.RouteSafetyData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Loads traffic hazards, speed-limit signs, and lane hints from installed province `overlay.db`
 * databases along a route's bounding box, and streams non-rejected personal Room speed-limit
 * contributions so user-saved limits apply immediately on the HUD within their matched scope.
 */
@Suppress("UnusedPrivateProperty")
class MultiProvinceSafetyDataProvider(
    private val poiRepository: MultiProvincePoiRepository,
    private val speedLimitDao: SpeedLimitContributionDao,
    private val laneContributionDao: LaneContributionDao? = null
) : NavigationSafetyDataProvider {
    override suspend fun loadForRoute(polyline: List<GeoPoint>): RouteSafetyData = withContext(Dispatchers.IO) {
        if (polyline.isEmpty()) {
            return@withContext RouteSafetyData()
        }
        val bounds = computePaddedBounds(polyline)
        val overlayHazards = poiRepository.queryHazardsInBounds(bounds)
        val overlaySpeeds = poiRepository.querySpeedSignsInBounds(bounds)
        val overlayLanes = poiRepository.queryLaneHintsInBounds(bounds)
        RouteSafetyData(
            hazards = overlayHazards,
            speedLimitContributions = overlaySpeeds,
            laneHints = overlayLanes
        )
    }

    override fun observeLocalSpeedLimitContributions(): Flow<List<SpeedLimitContribution>> = speedLimitDao
        .observeAll()
        .map { rows ->
            rows.asSequence()
                .filterNot { it.lifecycleStatus.equals(DatabaseSchema.LIFECYCLE_REJECTED, ignoreCase = true) }
                .filterNot { it.syncStatus.equals(DatabaseSchema.SYNC_STATUS_DELETED_PENDING, ignoreCase = true) }
                .map { it.toDomainContribution() }
                .toList()
        }

    override fun observeLocalLaneContributions(): Flow<List<LaneHint>> = emptyFlow()

    private fun computePaddedBounds(polyline: List<GeoPoint>): GeoBounds {
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        for (p in polyline) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lon < minLon) minLon = p.lon
            if (p.lon > maxLon) maxLon = p.lon
        }
        return GeoBounds(
            minLat = minLat - BOUNDS_PADDING_DEG,
            maxLat = maxLat + BOUNDS_PADDING_DEG,
            minLon = minLon - BOUNDS_PADDING_DEG,
            maxLon = maxLon + BOUNDS_PADDING_DEG
        )
    }

    private companion object {
        const val BOUNDS_PADDING_DEG: Double = 0.002
    }
}

private fun SpeedLimitContributionEntity.toDomainContribution(): SpeedLimitContribution {
    val endPoint = if (endLat != null && endLon != null) GeoPoint(endLat!!, endLon!!) else null
    return SpeedLimitContribution(
        id = clientId,
        point = GeoPoint(lat, lon),
        speedLimitKmh = speedLimitKmh,
        headingDeg = headingDeg,
        source = SpeedSource.USER_MANUAL,
        confidence = confidence,
        isLocal = true,
        actionType = actionType,
        targetId = targetId,
        provinceId = provinceId,
        baseDataVersion = baseDataVersion,
        vehicleType = vehicleType,
        isBridge = isBridge,
        endPoint = endPoint,
        reviewStatus = lifecycleStatus
    )
}
