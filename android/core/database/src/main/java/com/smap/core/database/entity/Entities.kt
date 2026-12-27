package com.smap.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smap.core.database.db.DatabaseSchema

@Entity(tableName = DatabaseSchema.TABLE_TRIPS)
data class TripEntity(
    @PrimaryKey val clientId: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val distanceMeters: Double,
    val durationSeconds: Long,
    val averageSpeedKmh: Double,
    val maxSpeedKmh: Double,
    val originName: String,
    val destinationName: String,
    val legsJson: String,
    val isSynced: Boolean = false,
    val polylineJson: String = "[]"
)

@Entity(tableName = DatabaseSchema.TABLE_FAVORITES)
data class FavoritePlaceEntity(
    @PrimaryKey val poiKey: String,
    val name: String,
    val address: String,
    val category: String,
    val lat: Double,
    val lon: Double,
    val savedAtMs: Long,
    val isSynced: Boolean = false
)

@Entity(tableName = DatabaseSchema.TABLE_RECENT_SEARCHES)
data class RecentSearchEntity(
    @PrimaryKey val queryKey: String,
    val queryText: String,
    val poiKey: String?,
    val lat: Double?,
    val lon: Double?,
    val searchedAtMs: Long,
    val isSynced: Boolean = false
)

@Entity(tableName = DatabaseSchema.TABLE_CUSTOM_ROUTES)
data class CustomRouteEntity(
    @PrimaryKey val clientId: String,
    val name: String,
    val waypointsJson: String,
    val distanceMeters: Double,
    val durationSeconds: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val isSynced: Boolean = false
)

@Entity(tableName = DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS)
data class SpeedLimitContributionEntity(
    @PrimaryKey val clientId: String,
    val lat: Double,
    val lon: Double,
    val speedLimitKmh: Int,
    val headingDeg: Double?,
    val source: String,
    val confidence: Double,
    val createdAtMs: Long,
    val isSynced: Boolean = false
)

@Entity(
    tableName = DatabaseSchema.TABLE_POI_CONTRIBUTIONS,
    indices = [Index(value = ["targetPoiKey"])]
)
data class PoiContributionEntity(
    @PrimaryKey val clientId: String,
    val actionType: String,
    val targetPoiKey: String?,
    val name: String,
    val nameAscii: String,
    val lat: Double,
    val lon: Double,
    val category: String,
    val address: String,
    val street: String,
    val houseNumber: String,
    val phone: String,
    val openingHours: String,
    val updatedAtMs: Long,
    val isSynced: Boolean = false,
    val note: String = ""
)

@Entity(tableName = DatabaseSchema.TABLE_LANE_CONTRIBUTIONS)
data class LaneContributionEntity(
    @PrimaryKey val clientId: String,
    val lat: Double,
    val lon: Double,
    val headingDeg: Double?,
    val isBridge: Boolean = false,
    val lanesSpec: String,
    val vehicleFilter: String = "all",
    val source: String = "USER_MANUAL",
    val createdAtMs: Long,
    val isSynced: Boolean = false
)
