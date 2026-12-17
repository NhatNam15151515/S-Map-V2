package com.smap.core.sync

import com.smap.core.database.db.SMapDatabase

enum class SyncOutcome {
    SUCCESS,
    RETRY
}

/**
 * Coordinates sequential batch syncing of all unsynced Room entities to Go Backend.
 * Marks `isSynced = true` ONLY after HTTP 200 confirmation; returns [SyncOutcome.RETRY]
 * on network failure so WorkManager retries with exponential backoff.
 */
class SyncCoordinator(
    private val database: SMapDatabase,
    private val apiClient: SyncApiClient
) {
    suspend fun syncAll(bearerToken: String): SyncOutcome {
        if (bearerToken.isBlank()) return SyncOutcome.SUCCESS

        var allOk = true

        val trips = database.tripDao().getUnsynced()
        if (trips.isNotEmpty()) {
            if (apiClient.syncTrips(bearerToken, trips)) {
                database.tripDao().markSynced(trips.map { it.clientId })
            } else {
                allOk = false
            }
        }

        val favs = database.favoriteDao().getUnsynced()
        if (favs.isNotEmpty()) {
            if (apiClient.syncFavorites(bearerToken, favs)) {
                database.favoriteDao().markSynced(favs.map { it.poiKey })
            } else {
                allOk = false
            }
        }

        val routes = database.customRouteDao().getUnsynced()
        if (routes.isNotEmpty()) {
            if (apiClient.syncCustomRoutes(bearerToken, routes)) {
                database.customRouteDao().markSynced(routes.map { it.clientId })
            } else {
                allOk = false
            }
        }

        val speeds = database.speedLimitContributionDao().getUnsynced()
        if (speeds.isNotEmpty()) {
            if (apiClient.syncSpeedLimits(bearerToken, speeds)) {
                database.speedLimitContributionDao().markSynced(speeds.map { it.clientId })
            } else {
                allOk = false
            }
        }

        val pois = database.poiContributionDao().getUnsynced()
        if (pois.isNotEmpty()) {
            if (apiClient.syncPois(bearerToken, pois)) {
                database.poiContributionDao().markSynced(pois.map { it.clientId })
            } else {
                allOk = false
            }
        }

        return if (allOk) SyncOutcome.SUCCESS else SyncOutcome.RETRY
    }
}
