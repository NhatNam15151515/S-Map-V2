package com.smap.core.database.entity

import androidx.room.ColumnInfo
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
    val isSynced: Boolean = false,
    val updatedAtMs: Long = savedAtMs,
    val syncStatus: String = DatabaseSchema.SYNC_STATUS_PENDING,
    @ColumnInfo(defaultValue = "'${DatabaseSchema.SAVED_LABEL_WANT_TO_GO}'")
    val labelType: String = DatabaseSchema.SAVED_LABEL_WANT_TO_GO,
    @ColumnInfo(defaultValue = "''")
    val note: String = ""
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

@Entity(
    tableName = DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES,
    indices = [Index(value = ["viewedAtMs"])]
)
data class RecentlyViewedPlaceEntity(
    @PrimaryKey val poiKey: String,
    val name: String,
    val address: String,
    val category: String,
    val street: String = "",
    val houseNumber: String = "",
    val lat: Double,
    val lon: Double,
    val viewedAtMs: Long,
    val viewCount: Int = 1,
    val source: String = DatabaseSchema.RECENT_PLACE_SOURCE_MAP_TAP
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
    val isSynced: Boolean = false,
    val geometryBlob: ByteArray = ByteArray(0),
    val searchKeywords: String = "",
    val syncStatus: String = DatabaseSchema.SYNC_STATUS_PENDING
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CustomRouteEntity) return false
        return clientId == other.clientId &&
            name == other.name &&
            waypointsJson == other.waypointsJson &&
            distanceMeters == other.distanceMeters &&
            durationSeconds == other.durationSeconds &&
            createdAtMs == other.createdAtMs &&
            updatedAtMs == other.updatedAtMs &&
            isSynced == other.isSynced &&
            geometryBlob.contentEquals(other.geometryBlob) &&
            searchKeywords == other.searchKeywords &&
            syncStatus == other.syncStatus
    }

    override fun hashCode(): Int {
        var result = clientId.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + waypointsJson.hashCode()
        result = 31 * result + distanceMeters.hashCode()
        result = 31 * result + durationSeconds.hashCode()
        result = 31 * result + createdAtMs.hashCode()
        result = 31 * result + updatedAtMs.hashCode()
        result = 31 * result + isSynced.hashCode()
        result = 31 * result + geometryBlob.contentHashCode()
        result = 31 * result + searchKeywords.hashCode()
        result = 31 * result + syncStatus.hashCode()
        return result
    }
}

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
    val isSynced: Boolean = false,
    val syncStatus: String = DatabaseSchema.SYNC_STATUS_PENDING,
    val actionType: String = DatabaseSchema.ACTION_ADD,
    val targetId: String? = null,
    val provinceId: String = "",
    val baseDataVersion: String = "",
    val vehicleType: String = DatabaseSchema.VEHICLE_ALL,
    val isBridge: Boolean = false,
    val endLat: Double? = null,
    val endLon: Double? = null,
    val uid: String? = null,
    val reviewStatus: String = DatabaseSchema.REVIEW_STATUS_PENDING,
    val updatedAtMs: Long = createdAtMs,
    val lifecycleStatus: String = DatabaseSchema.LIFECYCLE_DRAFT,
    val rejectionReason: String = "",
    val timelineJson: String = ""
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
    val note: String = "",
    val syncStatus: String = DatabaseSchema.SYNC_STATUS_PENDING,
    val provinceId: String = "",
    val baseDataVersion: String = "",
    val streetId: String = "",
    val alleyName: String = "",
    val sourceTier: Int = DatabaseSchema.SOURCE_TIER_USER_VERIFIED,
    val uid: String? = null,
    val reviewStatus: String = DatabaseSchema.REVIEW_STATUS_PENDING,
    val lifecycleStatus: String = DatabaseSchema.LIFECYCLE_DRAFT,
    val rejectionReason: String = "",
    val timelineJson: String = "",
    val originalLat: Double? = null,
    val originalLon: Double? = null,
    val originalName: String = "",
    val originalAddress: String = ""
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
    val isSynced: Boolean = false,
    val syncStatus: String = DatabaseSchema.SYNC_STATUS_PENDING,
    val actionType: String = DatabaseSchema.ACTION_ADD,
    val targetId: String? = null,
    val provinceId: String = "",
    val baseDataVersion: String = "",
    val uid: String? = null,
    val reviewStatus: String = DatabaseSchema.REVIEW_STATUS_PENDING,
    val updatedAtMs: Long = createdAtMs,
    val lifecycleStatus: String = DatabaseSchema.LIFECYCLE_DRAFT,
    val rejectionReason: String = "",
    val timelineJson: String = "",
    val endLat: Double? = null,
    val endLon: Double? = null
)
