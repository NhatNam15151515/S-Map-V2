package com.smap.core.sync

import com.smap.core.database.db.SMapDatabase

enum class SyncOutcome {
    SUCCESS,
    RETRY,
    UNAUTHORIZED
}

/**
 * Coordinates sequential batch syncing of all unsynced Room entities to Go Backend.
 * Marks `isSynced = true` ONLY for the exact IDs/keys confirmed in the server response
 * (`synced_client_ids` / `synced_keys`). Returns [SyncOutcome.UNAUTHORIZED] on HTTP 401
 * or [SyncOutcome.RETRY] if any batch fails or is only partially confirmed.
 */
class SyncCoordinator(
    private val database: SMapDatabase,
    private val apiClient: SyncApiClient
) {
    suspend fun syncAll(bearerToken: String): SyncOutcome {
        if (bearerToken.isBlank()) return SyncOutcome.SUCCESS

        var allOk = true
        val outcomes = listOf(
            syncBatch(
                items = database.tripDao().getUnsynced(),
                idOf = { it.clientId },
                send = { apiClient.syncTrips(bearerToken, it) },
                mark = { database.tripDao().markSynced(it) }
            ),
            syncBatch(
                items = database.favoriteDao().getUnsynced(),
                idOf = { it.poiKey },
                send = { apiClient.syncFavorites(bearerToken, it) },
                mark = { database.favoriteDao().markSynced(it) }
            ),
            syncBatch(
                items = database.customRouteDao().getUnsynced(),
                idOf = { it.clientId },
                send = { apiClient.syncCustomRoutes(bearerToken, it) },
                mark = { database.customRouteDao().markSynced(it) }
            ),
            syncBatch(
                items = database.speedLimitContributionDao().getUnsynced(),
                idOf = { it.clientId },
                send = { apiClient.syncSpeedLimits(bearerToken, it) },
                mark = { database.speedLimitContributionDao().markSynced(it) }
            ),
            syncBatch(
                items = database.poiContributionDao().getUnsynced(),
                idOf = { it.clientId },
                send = { apiClient.syncPois(bearerToken, it) },
                mark = { database.poiContributionDao().markSynced(it) }
            )
        )
        for (outcome in outcomes) {
            if (outcome == SyncOutcome.UNAUTHORIZED) return SyncOutcome.UNAUTHORIZED
            if (outcome == SyncOutcome.RETRY) allOk = false
        }
        return if (allOk) SyncOutcome.SUCCESS else SyncOutcome.RETRY
    }

    private suspend fun <T> syncBatch(
        items: List<T>,
        idOf: (T) -> String,
        send: suspend (List<T>) -> SyncBatchResult,
        mark: suspend (List<String>) -> Unit
    ): SyncOutcome {
        if (items.isEmpty()) return SyncOutcome.SUCCESS
        val result = send(items)
        if (result.unauthorized) return SyncOutcome.UNAUTHORIZED

        val sentIds = items.map(idOf)
        val confirmedSet = result.confirmedIds.toSet()
        val confirmedSentIds = sentIds.filter { it in confirmedSet }
        if (confirmedSentIds.isNotEmpty()) {
            mark(confirmedSentIds)
        }
        return if (result.succeeded && confirmedSentIds.size == sentIds.size) {
            SyncOutcome.SUCCESS
        } else {
            SyncOutcome.RETRY
        }
    }
}
