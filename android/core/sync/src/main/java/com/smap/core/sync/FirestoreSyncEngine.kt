package com.smap.core.sync

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.poi.ContributionStateMachine
import com.smap.core.domain.poi.ContributionTimelineCodec
import kotlinx.coroutines.tasks.await

/**
 * Bidirectional Firestore sync engine for signed-in users:
 * - Pushes `PENDING` & `DELETED_PENDING` saved routes, favorites, trips (GZIP polyline Blob),
 *   personal draft contributions (`users/{uid}/draft_contributions`), and submitted map
 *   contributions (`contributions_*`) tagged with user `uid`.
 * - Pulls remote saved routes, favorites, trips, drafts, and submitted contribution reviews
 *   (including full recovery on fresh install) into Room.
 */
@Suppress("TooManyFunctions")
class FirestoreSyncEngine(
    private val database: SMapDatabase
) {
    suspend fun syncForCurrentUser(): Boolean {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) return false
        val firestore = runCatching { FirebaseFirestore.getInstance() }.getOrNull() ?: return false
        val results = listOf(
            runStep("pushSavedRoutes") { pushSavedRoutes(firestore, uid) },
            runStep("pushFavorites") { pushFavorites(firestore, uid) },
            runStep("pushTrips") { pushTrips(firestore, uid) },
            runStep("pushContributions") { pushContributions(firestore, uid) },
            runStep("pushDraftContributions") { pushDraftContributions(firestore, uid) },
            runStep("pullContributionReviews") { pullContributionReviews(firestore, uid) },
            runStep("pullDraftContributions") { pullDraftContributions(firestore, uid) },
            runStep("pullSavedRoutes") { pullSavedRoutes(firestore, uid) },
            runStep("pullFavorites") { pullFavorites(firestore, uid) },
            runStep("pullTrips") { pullTrips(firestore, uid) }
        )
        return results.all { it }
    }

    suspend fun withdrawContribution(collectionName: String, clientId: String): Boolean {
        val firestore = runCatching { FirebaseFirestore.getInstance() }.getOrNull() ?: return false
        return runCatching {
            firestore.collection(collectionName).document(clientId).delete().await()
            true
        }.onFailure { error ->
            logWarn("withdrawContribution($collectionName/$clientId) failed: ${error.message}")
        }.getOrDefault(false)
    }

    private suspend fun runStep(name: String, block: suspend () -> Unit): Boolean = runCatching {
        block()
        true
    }.onFailure { error ->
        logWarn("sync step '$name' failed: ${error.message}")
    }.getOrDefault(false)

    private fun logWarn(message: String) {
        runCatching { Log.w(TAG, message) }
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
            deleteRemoteDraft(firestore, uid, ContributionFirestoreMapper.KIND_POI, poi.clientId)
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
            deleteRemoteDraft(firestore, uid, ContributionFirestoreMapper.KIND_SPEED, speed.clientId)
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
            deleteRemoteDraft(firestore, uid, ContributionFirestoreMapper.KIND_LANE, lane.clientId)
            laneIds.add(lane.clientId)
        }
        if (laneIds.isNotEmpty()) laneDao.markSynced(laneIds)
    }

    private suspend fun deleteRemoteDraft(
        firestore: FirebaseFirestore,
        uid: String,
        kind: String,
        clientId: String
    ) {
        val docId = ContributionFirestoreMapper.draftDocId(kind, clientId)
        runCatching {
            firestore.collection(COL_USERS).document(uid)
                .collection(COL_DRAFT_CONTRIBS).document(docId)
                .delete()
                .await()
        }
    }

    private suspend fun pushDraftContributions(firestore: FirebaseFirestore, uid: String) {
        val col = firestore.collection(COL_USERS).document(uid).collection(COL_DRAFT_CONTRIBS)
        pushPoiDrafts(col, uid)
        pushSpeedDrafts(col, uid)
        pushLaneDrafts(col, uid)
    }

    private suspend fun pushPoiDrafts(
        col: com.google.firebase.firestore.CollectionReference,
        uid: String
    ) {
        val dao = database.poiContributionDao()
        val synced = mutableListOf<String>()
        for (poi in dao.getUnsynced()) {
            val docId = ContributionFirestoreMapper.draftDocId(ContributionFirestoreMapper.KIND_POI, poi.clientId)
            if (poi.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING) {
                col.document(docId).delete().await()
                dao.deleteById(poi.clientId)
            } else if (poi.lifecycleStatus == DatabaseSchema.LIFECYCLE_DRAFT) {
                col.document(docId)
                    .set(ContributionFirestoreMapper.poiToDraftPayload(poi, uid), SetOptions.merge())
                    .await()
                synced.add(poi.clientId)
            }
        }
        if (synced.isNotEmpty()) dao.markSynced(synced)
    }

    private suspend fun pushSpeedDrafts(
        col: com.google.firebase.firestore.CollectionReference,
        uid: String
    ) {
        val dao = database.speedLimitContributionDao()
        val synced = mutableListOf<String>()
        for (speed in dao.getUnsynced()) {
            val docId = ContributionFirestoreMapper.draftDocId(ContributionFirestoreMapper.KIND_SPEED, speed.clientId)
            if (speed.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING) {
                col.document(docId).delete().await()
                dao.deleteById(speed.clientId)
            } else if (speed.lifecycleStatus == DatabaseSchema.LIFECYCLE_DRAFT) {
                col.document(docId)
                    .set(ContributionFirestoreMapper.speedToDraftPayload(speed, uid), SetOptions.merge())
                    .await()
                synced.add(speed.clientId)
            }
        }
        if (synced.isNotEmpty()) dao.markSynced(synced)
    }

    private suspend fun pushLaneDrafts(
        col: com.google.firebase.firestore.CollectionReference,
        uid: String
    ) {
        val dao = database.laneContributionDao()
        val synced = mutableListOf<String>()
        for (lane in dao.getUnsynced()) {
            val docId = ContributionFirestoreMapper.draftDocId(ContributionFirestoreMapper.KIND_LANE, lane.clientId)
            if (lane.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING) {
                col.document(docId).delete().await()
                dao.deleteById(lane.clientId)
            } else if (lane.lifecycleStatus == DatabaseSchema.LIFECYCLE_DRAFT) {
                col.document(docId)
                    .set(ContributionFirestoreMapper.laneToDraftPayload(lane, uid), SetOptions.merge())
                    .await()
                synced.add(lane.clientId)
            }
        }
        if (synced.isNotEmpty()) dao.markSynced(synced)
    }

    private suspend fun pullDraftContributions(firestore: FirebaseFirestore, uid: String) {
        val snap = firestore.collection(COL_USERS).document(uid)
            .collection(COL_DRAFT_CONTRIBS).get().await()
        for (doc in snap.documents) {
            val data = doc.data ?: continue
            when (data["kind"] as? String) {
                ContributionFirestoreMapper.KIND_POI -> mergePoiDraft(data, uid)
                ContributionFirestoreMapper.KIND_SPEED -> mergeSpeedDraft(data, uid)
                ContributionFirestoreMapper.KIND_LANE -> mergeLaneDraft(data, uid)
            }
        }
    }

    private suspend fun mergePoiDraft(data: Map<String, Any?>, uid: String) {
        val remote = ContributionFirestoreMapper.poiFromDraftMap(data, uid) ?: return
        val dao = database.poiContributionDao()
        val local = dao.findById(remote.clientId)
        if (ContributionFirestoreMapper.shouldSkipDraftPull(local?.lifecycleStatus, local?.syncStatus)) return
        if (local == null || remote.updatedAtMs > local.updatedAtMs) dao.upsert(remote)
    }

    private suspend fun mergeSpeedDraft(data: Map<String, Any?>, uid: String) {
        val remote = ContributionFirestoreMapper.speedFromDraftMap(data, uid) ?: return
        val dao = database.speedLimitContributionDao()
        val local = dao.findById(remote.clientId)
        if (ContributionFirestoreMapper.shouldSkipDraftPull(local?.lifecycleStatus, local?.syncStatus)) return
        if (local == null || remote.updatedAtMs > local.updatedAtMs) dao.upsert(remote)
    }

    private suspend fun mergeLaneDraft(data: Map<String, Any?>, uid: String) {
        val remote = ContributionFirestoreMapper.laneFromDraftMap(data, uid) ?: return
        val dao = database.laneContributionDao()
        val local = dao.findById(remote.clientId)
        if (ContributionFirestoreMapper.shouldSkipDraftPull(local?.lifecycleStatus, local?.syncStatus)) return
        if (local == null || remote.updatedAtMs > local.updatedAtMs) dao.upsert(remote)
    }

    private suspend fun pullContributionReviews(firestore: FirebaseFirestore, uid: String) {
        val now = System.currentTimeMillis()
        pullPoiReviews(firestore, uid, now)
        pullSpeedReviews(firestore, uid, now)
        pullLaneReviews(firestore, uid, now)
    }

    private suspend fun pullPoiReviews(firestore: FirebaseFirestore, uid: String, now: Long) {
        val dao = database.poiContributionDao()
        val snap = firestore.collection(COL_CONTRIB_POIS).whereEqualTo("uid", uid).get().await()
        snap.documents.forEach { doc ->
            val data = doc.data ?: return@forEach
            val local = dao.findById(doc.id)
            if (local == null) {
                ContributionFirestoreMapper.poiFromRemoteSubmission(doc.id, data, uid)?.let { dao.upsert(it) }
                return@forEach
            }
            val reason = doc.getString("rejectionReason").orEmpty()
            val transition = ContributionStateMachine.applyRemoteReview(doc.getString("reviewStatus"), now, reason)
                ?: return@forEach
            if (local.lifecycleStatus == transition.first.name) return@forEach
            dao.upsert(
                local.copy(
                    lifecycleStatus = transition.first.name,
                    reviewStatus = transition.first.name,
                    rejectionReason = reason,
                    timelineJson = ContributionTimelineCodec.append(local.timelineJson, transition.second),
                    updatedAtMs = now
                )
            )
        }
    }

    private suspend fun pullSpeedReviews(firestore: FirebaseFirestore, uid: String, now: Long) {
        val dao = database.speedLimitContributionDao()
        val snap = firestore.collection(COL_CONTRIB_SPEEDS).whereEqualTo("uid", uid).get().await()
        snap.documents.forEach { doc ->
            val data = doc.data ?: return@forEach
            val local = dao.findById(doc.id)
            if (local == null) {
                ContributionFirestoreMapper.speedFromRemoteSubmission(doc.id, data, uid)?.let { dao.upsert(it) }
                return@forEach
            }
            val reason = doc.getString("rejectionReason").orEmpty()
            val transition = ContributionStateMachine.applyRemoteReview(doc.getString("reviewStatus"), now, reason)
                ?: return@forEach
            if (local.lifecycleStatus == transition.first.name) return@forEach
            dao.upsert(
                local.copy(
                    lifecycleStatus = transition.first.name,
                    reviewStatus = transition.first.name,
                    rejectionReason = reason,
                    timelineJson = ContributionTimelineCodec.append(local.timelineJson, transition.second),
                    updatedAtMs = now
                )
            )
        }
    }

    private suspend fun pullLaneReviews(firestore: FirebaseFirestore, uid: String, now: Long) {
        val dao = database.laneContributionDao()
        val snap = firestore.collection(COL_CONTRIB_LANES).whereEqualTo("uid", uid).get().await()
        snap.documents.forEach { doc ->
            val data = doc.data ?: return@forEach
            val local = dao.findById(doc.id)
            if (local == null) {
                ContributionFirestoreMapper.laneFromRemoteSubmission(doc.id, data, uid)?.let { dao.upsert(it) }
                return@forEach
            }
            val reason = doc.getString("rejectionReason").orEmpty()
            val transition = ContributionStateMachine.applyRemoteReview(doc.getString("reviewStatus"), now, reason)
                ?: return@forEach
            if (local.lifecycleStatus == transition.first.name) return@forEach
            dao.upsert(
                local.copy(
                    lifecycleStatus = transition.first.name,
                    reviewStatus = transition.first.name,
                    rejectionReason = reason,
                    timelineJson = ContributionTimelineCodec.append(local.timelineJson, transition.second),
                    updatedAtMs = now
                )
            )
        }
    }

    private suspend fun pushTrips(firestore: FirebaseFirestore, uid: String) {
        val dao = database.tripDao()
        val col = firestore.collection(COL_USERS).document(uid).collection(COL_TRIPS)
        val syncedIds = mutableListOf<String>()
        for (trip in dao.getUnsynced()) {
            val compressed = TripFirestoreCodec.compressPolylineJson(trip.polylineJson)
            val payload = mapOf(
                "clientId" to trip.clientId,
                "startTimeMs" to trip.startTimeMs,
                "endTimeMs" to trip.endTimeMs,
                "distanceMeters" to trip.distanceMeters,
                "durationSeconds" to trip.durationSeconds,
                "averageSpeedKmh" to trip.averageSpeedKmh,
                "maxSpeedKmh" to trip.maxSpeedKmh,
                "originName" to trip.originName,
                "destinationName" to trip.destinationName,
                "legsJson" to trip.legsJson,
                "polylineBlob" to Blob.fromBytes(compressed)
            )
            col.document(trip.clientId).set(payload, SetOptions.merge()).await()
            syncedIds.add(trip.clientId)
        }
        if (syncedIds.isNotEmpty()) dao.markSynced(syncedIds)
    }

    private suspend fun pullTrips(firestore: FirebaseFirestore, uid: String) {
        val dao = database.tripDao()
        val snap = firestore.collection(COL_USERS).document(uid).collection(COL_TRIPS).get().await()
        for (doc in snap.documents) {
            val id = doc.getString("clientId") ?: doc.id
            val remoteEnd = doc.getLong("endTimeMs") ?: 0L
            val local = dao.findById(id)
            if (local == null || remoteEnd > local.endTimeMs) {
                val polylineJson = TripFirestoreCodec.decompressToPolylineJson(doc.getBlob("polylineBlob")?.toBytes())
                dao.upsert(
                    TripEntity(
                        clientId = id,
                        startTimeMs = doc.getLong("startTimeMs") ?: remoteEnd,
                        endTimeMs = remoteEnd,
                        distanceMeters = doc.getDouble("distanceMeters") ?: 0.0,
                        durationSeconds = doc.getLong("durationSeconds") ?: 0L,
                        averageSpeedKmh = doc.getDouble("averageSpeedKmh") ?: 0.0,
                        maxSpeedKmh = doc.getDouble("maxSpeedKmh") ?: 0.0,
                        originName = doc.getString("originName").orEmpty(),
                        destinationName = doc.getString("destinationName").orEmpty(),
                        legsJson = doc.getString("legsJson") ?: "[]",
                        isSynced = true,
                        polylineJson = polylineJson
                    )
                )
            }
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
        private const val TAG = "SMapSync"
        const val COL_USERS = "users"
        const val COL_SAVED_ROUTES = "saved_routes"
        const val COL_FAVORITES = "favorites"
        const val COL_TRIPS = "trips"
        const val COL_DRAFT_CONTRIBS = "draft_contributions"
        const val COL_CONTRIB_POIS = "contributions_pois"
        const val COL_CONTRIB_SPEEDS = "contributions_speed_limits"
        const val COL_CONTRIB_LANES = "contributions_lanes"
        const val TYPE_PLACE_ADDRESS = "PLACE_ADDRESS"
        const val TYPE_SPEED_LIMIT = "SPEED_LIMIT"
        const val TYPE_LANE_HINT = "LANE_HINT"
    }
}
