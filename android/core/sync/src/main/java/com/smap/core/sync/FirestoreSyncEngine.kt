package com.smap.core.sync

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.poi.ContributionStateMachine
import com.smap.core.domain.poi.ContributionTimelineCodec
import kotlinx.coroutines.tasks.await

/**
 * Bidirectional Firestore sync engine for signed-in users:
 * - Pushes `PENDING` & `DELETED_PENDING` saved routes (binary `Blob` geometry), favorites,
 *   and map contributions (`pois`, `speed_limits`, `lanes`) tagged with user `uid`.
 * - Pulls remote saved routes & favorites and merges into Room via Last-Write-Wins (`updatedAtMs`).
 */
@Suppress("TooManyFunctions")
class FirestoreSyncEngine(
    private val database: SMapDatabase
) {
    suspend fun syncForCurrentUser(): Boolean {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) return false
        val firestore = runCatching { FirebaseFirestore.getInstance() }.getOrNull() ?: return false
        return runCatching {
            pushSavedRoutes(firestore, uid)
            pushFavorites(firestore, uid)
            pushContributions(firestore, uid)
            pullContributionReviews(firestore, uid)
            pullSavedRoutes(firestore, uid)
            pullFavorites(firestore, uid)
            true
        }.getOrDefault(false)
    }

    suspend fun withdrawContribution(collectionName: String, clientId: String): Boolean {
        val firestore = runCatching { FirebaseFirestore.getInstance() }.getOrNull() ?: return false
        return runCatching {
            firestore.collection(collectionName).document(clientId).delete().await()
            true
        }.getOrDefault(false)
    }

    private suspend fun pushSavedRoutes(firestore: FirebaseFirestore, uid: String) {
        val dao = database.customRouteDao()
        val col = firestore.collection(COL_USERS).document(uid).collection(COL_SAVED_ROUTES)
        val syncedIds = mutableListOf<String>()
        for (item in dao.getUnsynced()) {
            if (item.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING) {
                col.document(item.clientId).delete().await()
                dao.deleteById(item.clientId)
            } else {
                val payload = mapOf(
                    "clientId" to item.clientId,
                    "name" to item.name,
                    "waypointsJson" to item.waypointsJson,
                    "geometryBlob" to Blob.fromBytes(item.geometryBlob),
                    "searchKeywords" to item.searchKeywords,
                    "distanceMeters" to item.distanceMeters,
                    "durationSeconds" to item.durationSeconds,
                    "createdAtMs" to item.createdAtMs,
                    "updatedAtMs" to item.updatedAtMs
                )
                col.document(item.clientId).set(payload, SetOptions.merge()).await()
                syncedIds.add(item.clientId)
            }
        }
        if (syncedIds.isNotEmpty()) dao.markSynced(syncedIds)
    }

    private suspend fun pushFavorites(firestore: FirebaseFirestore, uid: String) {
        val dao = database.favoriteDao()
        val col = firestore.collection(COL_USERS).document(uid).collection(COL_FAVORITES)
        val syncedKeys = mutableListOf<String>()
        for (item in dao.getUnsynced()) {
            val docId = sanitizeDocId(item.poiKey)
            if (item.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING) {
                col.document(docId).delete().await()
                dao.deleteByKey(item.poiKey)
            } else {
                val payload = mapOf(
                    "poiKey" to item.poiKey,
                    "name" to item.name,
                    "address" to item.address,
                    "category" to item.category,
                    "lat" to item.lat,
                    "lon" to item.lon,
                    "savedAtMs" to item.savedAtMs,
                    "updatedAtMs" to item.updatedAtMs
                )
                col.document(docId).set(payload, SetOptions.merge()).await()
                syncedKeys.add(item.poiKey)
            }
        }
        if (syncedKeys.isNotEmpty()) dao.markSynced(syncedKeys)
    }

    private suspend fun pushContributions(firestore: FirebaseFirestore, uid: String) {
        pushPoiContributions(firestore, uid)
        pushSpeedContributions(firestore, uid)
        pushLaneContributions(firestore, uid)
    }

    private suspend fun pushPoiContributions(firestore: FirebaseFirestore, uid: String) {
        val poiDao = database.poiContributionDao()
        val poiIds = mutableListOf<String>()
        for (poi in poiDao.getRequestedUnsynced()) {
            val payload = mapOf(
                "id" to poi.clientId,
                "type" to TYPE_PLACE_ADDRESS,
                "actionType" to poi.actionType,
                "targetId" to poi.targetPoiKey,
                "provinceId" to poi.provinceId,
                "lat" to poi.lat,
                "lon" to poi.lon,
                "baseDataVersion" to poi.baseDataVersion,
                "uid" to uid,
                "reviewStatus" to DatabaseSchema.REVIEW_STATUS_PENDING,
                "updatedAt" to poi.updatedAtMs,
                "name" to poi.name,
                "category" to poi.category,
                "houseNumber" to poi.houseNumber,
                "streetId" to poi.streetId,
                "streetName" to poi.street,
                "alleyName" to poi.alleyName,
                "sourceTier" to poi.sourceTier,
                "address" to poi.address,
                "phone" to poi.phone,
                "openingHours" to poi.openingHours,
                "note" to poi.note
            )
            firestore.collection(COL_CONTRIB_POIS).document(poi.clientId).set(payload, SetOptions.merge()).await()
            poiIds.add(poi.clientId)
        }
        if (poiIds.isNotEmpty()) poiDao.markSynced(poiIds)
    }

    private suspend fun pushSpeedContributions(firestore: FirebaseFirestore, uid: String) {
        val speedDao = database.speedLimitContributionDao()
        val speedIds = mutableListOf<String>()
        for (speed in speedDao.getRequestedUnsynced()) {
            val payload = mapOf(
                "id" to speed.clientId,
                "type" to TYPE_SPEED_LIMIT,
                "actionType" to speed.actionType,
                "targetId" to speed.targetId,
                "provinceId" to speed.provinceId,
                "lat" to speed.lat,
                "lon" to speed.lon,
                "endLat" to speed.endLat,
                "endLon" to speed.endLon,
                "baseDataVersion" to speed.baseDataVersion,
                "uid" to uid,
                "reviewStatus" to DatabaseSchema.REVIEW_STATUS_PENDING,
                "updatedAt" to speed.updatedAtMs,
                "maxSpeed" to speed.speedLimitKmh,
                "headingDeg" to speed.headingDeg,
                "vehicleType" to speed.vehicleType,
                "isBridge" to speed.isBridge,
                "source" to speed.source
            )
            firestore.collection(COL_CONTRIB_SPEEDS).document(speed.clientId).set(payload, SetOptions.merge()).await()
            speedIds.add(speed.clientId)
        }
        if (speedIds.isNotEmpty()) speedDao.markSynced(speedIds)
    }

    private suspend fun pushLaneContributions(firestore: FirebaseFirestore, uid: String) {
        val laneDao = database.laneContributionDao()
        val laneIds = mutableListOf<String>()
        for (lane in laneDao.getRequestedUnsynced()) {
            val payload = mapOf(
                "id" to lane.clientId,
                "type" to TYPE_LANE_HINT,
                "actionType" to lane.actionType,
                "targetId" to lane.targetId,
                "provinceId" to lane.provinceId,
                "lat" to lane.lat,
                "lon" to lane.lon,
                "endLat" to lane.endLat,
                "endLon" to lane.endLon,
                "baseDataVersion" to lane.baseDataVersion,
                "uid" to uid,
                "reviewStatus" to DatabaseSchema.REVIEW_STATUS_PENDING,
                "updatedAt" to lane.updatedAtMs,
                "headingDeg" to lane.headingDeg,
                "isBridge" to lane.isBridge,
                "lanesSpec" to lane.lanesSpec,
                "vehicleType" to lane.vehicleFilter
            )
            firestore.collection(COL_CONTRIB_LANES).document(lane.clientId).set(payload, SetOptions.merge()).await()
            laneIds.add(lane.clientId)
        }
        if (laneIds.isNotEmpty()) laneDao.markSynced(laneIds)
    }

    private suspend fun pullContributionReviews(firestore: FirebaseFirestore, uid: String) {
        val now = System.currentTimeMillis()
        pullPoiReviews(firestore, uid, now)
        pullSpeedReviews(firestore, uid, now)
        pullLaneReviews(firestore, uid, now)
    }

    private suspend fun pullPoiReviews(firestore: FirebaseFirestore, uid: String, now: Long) {
        val dao = database.poiContributionDao()
        val pending = dao.getByLifecycle(DatabaseSchema.LIFECYCLE_REQUESTED)
        if (pending.isEmpty()) return
        val snap = firestore.collection(COL_CONTRIB_POIS).whereEqualTo("uid", uid).get().await()
        val remoteById = snap.documents.associateBy { it.id }
        pending.forEach { item ->
            val doc = remoteById[item.clientId] ?: return@forEach
            val reason = doc.getString("rejectionReason").orEmpty()
            val transition = ContributionStateMachine.applyRemoteReview(doc.getString("reviewStatus"), now, reason)
                ?: return@forEach
            dao.upsert(
                item.copy(
                    lifecycleStatus = transition.first.name,
                    reviewStatus = transition.first.name,
                    rejectionReason = reason,
                    timelineJson = ContributionTimelineCodec.append(item.timelineJson, transition.second),
                    updatedAtMs = now
                )
            )
        }
    }

    private suspend fun pullSpeedReviews(firestore: FirebaseFirestore, uid: String, now: Long) {
        val dao = database.speedLimitContributionDao()
        val pending = dao.getByLifecycle(DatabaseSchema.LIFECYCLE_REQUESTED)
        if (pending.isEmpty()) return
        val snap = firestore.collection(COL_CONTRIB_SPEEDS).whereEqualTo("uid", uid).get().await()
        val remoteById = snap.documents.associateBy { it.id }
        pending.forEach { item ->
            val doc = remoteById[item.clientId] ?: return@forEach
            val reason = doc.getString("rejectionReason").orEmpty()
            val transition = ContributionStateMachine.applyRemoteReview(doc.getString("reviewStatus"), now, reason)
                ?: return@forEach
            dao.upsert(
                item.copy(
                    lifecycleStatus = transition.first.name,
                    reviewStatus = transition.first.name,
                    rejectionReason = reason,
                    timelineJson = ContributionTimelineCodec.append(item.timelineJson, transition.second),
                    updatedAtMs = now
                )
            )
        }
    }

    private suspend fun pullLaneReviews(firestore: FirebaseFirestore, uid: String, now: Long) {
        val dao = database.laneContributionDao()
        val pending = dao.getByLifecycle(DatabaseSchema.LIFECYCLE_REQUESTED)
        if (pending.isEmpty()) return
        val snap = firestore.collection(COL_CONTRIB_LANES).whereEqualTo("uid", uid).get().await()
        val remoteById = snap.documents.associateBy { it.id }
        pending.forEach { item ->
            val doc = remoteById[item.clientId] ?: return@forEach
            val reason = doc.getString("rejectionReason").orEmpty()
            val transition = ContributionStateMachine.applyRemoteReview(doc.getString("reviewStatus"), now, reason)
                ?: return@forEach
            dao.upsert(
                item.copy(
                    lifecycleStatus = transition.first.name,
                    reviewStatus = transition.first.name,
                    rejectionReason = reason,
                    timelineJson = ContributionTimelineCodec.append(item.timelineJson, transition.second),
                    updatedAtMs = now
                )
            )
        }
    }

    private suspend fun pullSavedRoutes(firestore: FirebaseFirestore, uid: String) {
        val dao = database.customRouteDao()
        val snap = firestore.collection(COL_USERS).document(uid).collection(COL_SAVED_ROUTES).get().await()
        for (doc in snap.documents) {
            val id = doc.getString("clientId") ?: doc.id
            val remoteUpdated = doc.getLong("updatedAtMs") ?: 0L
            val local = dao.findById(id)
            if (local == null || remoteUpdated > local.updatedAtMs) {
                dao.upsert(
                    CustomRouteEntity(
                        clientId = id,
                        name = doc.getString("name").orEmpty(),
                        waypointsJson = doc.getString("waypointsJson").orEmpty(),
                        distanceMeters = doc.getDouble("distanceMeters") ?: 0.0,
                        durationSeconds = doc.getLong("durationSeconds") ?: 0L,
                        createdAtMs = doc.getLong("createdAtMs") ?: remoteUpdated,
                        updatedAtMs = remoteUpdated,
                        isSynced = true,
                        geometryBlob = doc.getBlob("geometryBlob")?.toBytes() ?: ByteArray(0),
                        searchKeywords = doc.getString("searchKeywords").orEmpty(),
                        syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED
                    )
                )
            }
        }
    }

    private suspend fun pullFavorites(firestore: FirebaseFirestore, uid: String) {
        val dao = database.favoriteDao()
        val snap = firestore.collection(COL_USERS).document(uid).collection(COL_FAVORITES).get().await()
        for (doc in snap.documents) {
            val key = doc.getString("poiKey") ?: continue
            val remoteUpdated = doc.getLong("updatedAtMs") ?: doc.getLong("savedAtMs") ?: 0L
            val local = dao.findByKey(key)
            if (local == null || remoteUpdated > local.updatedAtMs) {
                dao.upsert(
                    FavoritePlaceEntity(
                        poiKey = key,
                        name = doc.getString("name").orEmpty(),
                        address = doc.getString("address").orEmpty(),
                        category = doc.getString("category").orEmpty(),
                        lat = doc.getDouble("lat") ?: 0.0,
                        lon = doc.getDouble("lon") ?: 0.0,
                        savedAtMs = doc.getLong("savedAtMs") ?: remoteUpdated,
                        isSynced = true,
                        updatedAtMs = remoteUpdated,
                        syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED
                    )
                )
            }
        }
    }

    private fun sanitizeDocId(raw: String): String = raw.replace('/', '_')

    companion object {
        const val COL_USERS = "users"
        const val COL_SAVED_ROUTES = "saved_routes"
        const val COL_FAVORITES = "favorites"
        const val COL_CONTRIB_POIS = "contributions_pois"
        const val COL_CONTRIB_SPEEDS = "contributions_speed_limits"
        const val COL_CONTRIB_LANES = "contributions_lanes"
        const val TYPE_PLACE_ADDRESS = "PLACE_ADDRESS"
        const val TYPE_SPEED_LIMIT = "SPEED_LIMIT"
        const val TYPE_LANE_HINT = "LANE_HINT"
    }
}
