package com.smap.core.data.province

import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.LaneHintSource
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
 * databases along a route's bounding box. Local Room contributions are observed separately.
 */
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

    override fun observeLocalSpeedLimitContributions(): Flow<List<SpeedLimitContribution>> {
        val entities = speedLimitDao.observeAll()
        return entities.map { rows -> rows.map { it.toDomain() } }
    }

    override fun observeLocalLaneContributions(): Flow<List<LaneHint>> {
        val dao = laneContributionDao ?: return emptyFlow()
        return dao.observeAll().map { rows -> rows.map { it.toDomain() } }
    }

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

    private fun SpeedLimitContributionEntity.toDomain(): SpeedLimitContribution {
        val segEndLat = endLat
        val segEndLon = endLon
        return SpeedLimitContribution(
            id = "room:$clientId",
            point = GeoPoint(lat, lon),
            speedLimitKmh = speedLimitKmh,
            headingDeg = headingDeg,
            source = parseSource(source),
            confidence = confidence,
            isLocal = true,
            actionType = actionType,
            targetId = targetId,
            provinceId = provinceId,
            baseDataVersion = baseDataVersion,
            vehicleType = vehicleType,
            isBridge = isBridge,
            endPoint = if (segEndLat != null && segEndLon != null) GeoPoint(segEndLat, segEndLon) else null,
            reviewStatus = reviewStatus
        )
    }

    private fun LaneContributionEntity.toDomain(): LaneHint = LaneHint(
        id = "room_lane:$clientId",
        point = GeoPoint(lat, lon),
        headingDeg = headingDeg,
        isBridge = isBridge,
        lanesSpec = lanesSpec,
        vehicleFilter = vehicleFilter,
        source = LaneHintSource.USER_MANUAL,
        isLocal = true
    )

    private fun parseSource(raw: String): SpeedSource = when {
        raw.equals("USER_MANUAL", ignoreCase = true) || raw.contains("user", ignoreCase = true) ->
            SpeedSource.USER_MANUAL
        raw.equals("AI_OFFLINE", ignoreCase = true) || raw.contains("ai", ignoreCase = true) ->
            SpeedSource.AI_OFFLINE
        else -> SpeedSource.OSM
    }

    private companion object {
        const val BOUNDS_PADDING_DEG: Double = 0.002
    }
}
