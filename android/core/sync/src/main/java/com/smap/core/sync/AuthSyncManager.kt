package com.smap.core.sync

import androidx.work.WorkManager
import com.google.firebase.auth.FirebaseAuth
import com.smap.core.database.db.SMapDatabase
import com.smap.core.sync.di.SyncClientFactory
import kotlinx.coroutines.flow.StateFlow

/**
 * Single Hilt entry point for FE authentication + offline-first background sync:
 * - [signInWithGoogle]: exchanges Google ID token, persists [AuthSession], and immediately enqueues
 *   [SMapSyncWorker] with `NetworkType.CONNECTED` so unsynced Room data syncs even if app closes.
 * - [syncNow]: runs foreground sync immediately with automatic 401 token refresh.
 * - [enqueueBackgroundSync]: schedules [SMapSyncWorker] whenever new unsynced local data is created.
 * - [signOut]: revokes refresh token (best-effort), clears session, and cancels pending sync work.
 */
class AuthSyncManager(
    private val database: SMapDatabase,
    private val sessionStore: AuthSessionStore,
    private val clientFactory: SyncClientFactory,
    private val enqueueWork: () -> Unit,
    private val cancelWork: () -> Unit
) {
    constructor(
        database: SMapDatabase,
        sessionStore: AuthSessionStore,
        clientFactory: SyncClientFactory,
        workManager: WorkManager
    ) : this(
        database = database,
        sessionStore = sessionStore,
        clientFactory = clientFactory,
        enqueueWork = { SyncWorkScheduler.enqueueImmediateSync<SMapSyncWorker>(workManager) },
        cancelWork = { workManager.cancelUniqueWork(SyncWorkScheduler.UNIQUE_SYNC_WORK) }
    )

    val sessionFlow: StateFlow<AuthSession?> = sessionStore.sessionFlow

    fun currentSession(): AuthSession? = sessionStore.currentSession()

    suspend fun signInWithGoogle(apiBaseUrl: String, idToken: String): Result<AuthSession> = runCatching {
        val authApi = clientFactory.createAuthApi(apiBaseUrl)
        val tokens = authApi.signInWithGoogle(idToken)
        val session = AuthSession(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            userId = tokens.userId,
            email = tokens.email,
            displayName = tokens.displayName,
            apiBaseUrl = apiBaseUrl
        )
        sessionStore.saveSession(session)
        enqueueWork()
        session
    }

    fun enqueueBackgroundSync() {
        val hasFirebaseUser = runCatching { FirebaseAuth.getInstance().currentUser != null }.getOrDefault(false)
        if (sessionStore.currentSession() != null || hasFirebaseUser) {
            enqueueWork()
        }
    }

    private val firestoreSync = FirestoreSyncEngine(database)

    suspend fun syncNow(): SyncOutcome {
        firestoreSync.syncForCurrentUser()
        val session = sessionStore.currentSession() ?: return SyncOutcome.SUCCESS
        return runSessionAwareSync(
            database = database,
            sessionStore = sessionStore,
            session = session,
            authApi = clientFactory.createAuthApi(session.apiBaseUrl),
            syncApi = clientFactory.createSyncApi(session.apiBaseUrl)
        )
    }

    suspend fun syncFirestoreNow(): Boolean = firestoreSync.syncForCurrentUser()

    suspend fun withdrawFirestoreContribution(collectionName: String, clientId: String): Boolean = firestoreSync
        .withdrawContribution(collectionName, clientId)

    fun isSignedInForFirestore(): Boolean = runCatching {
        FirebaseAuth.getInstance().currentUser != null
    }.getOrDefault(false)

    suspend fun signOut() {
        val current = sessionStore.currentSession()
        if (current != null && current.refreshToken.isNotBlank()) {
            runCatching {
                clientFactory.createAuthApi(current.apiBaseUrl).logout(current.refreshToken)
            }
        }
        sessionStore.clearSession()
        cancelWork()
    }
}
