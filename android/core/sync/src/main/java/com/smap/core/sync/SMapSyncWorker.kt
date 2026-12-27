package com.smap.core.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.smap.core.database.db.SMapDatabase

/**
 * Concrete WorkManager background worker that reads the persisted [AuthSession] from
 * [SharedPrefsAuthSessionStore], refreshes the access token on HTTP 401, and runs
 * [SyncCoordinator.syncAll] even after the user has closed the app before connectivity returns.
 */
class SMapSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val database = SMapDatabase.create(applicationContext)
        return try {
            FirestoreSyncEngine(database).syncForCurrentUser()
            val sessionStore = SharedPrefsAuthSessionStore(applicationContext)
            val session = sessionStore.currentSession() ?: return Result.success()
            val outcome = runSessionAwareSync(
                database = database,
                sessionStore = sessionStore,
                session = session,
                authApi = OkHttpAuthApiClient(session.apiBaseUrl),
                syncApi = OkHttpSyncApiClient(session.apiBaseUrl)
            )
            when (outcome) {
                SyncOutcome.SUCCESS -> Result.success()
                SyncOutcome.RETRY -> Result.retry()
                SyncOutcome.UNAUTHORIZED -> Result.failure()
            }
        } finally {
            database.close()
        }
    }
}

internal suspend fun runSessionAwareSync(
    database: SMapDatabase,
    sessionStore: AuthSessionStore,
    session: AuthSession,
    authApi: AuthApiClient,
    syncApi: SyncApiClient
): SyncOutcome {
    val coordinator = SyncCoordinator(database, syncApi)
    val firstOutcome = coordinator.syncAll(session.accessToken)
    if (firstOutcome != SyncOutcome.UNAUTHORIZED || session.refreshToken.isBlank()) {
        return firstOutcome
    }
    val refreshed = runCatching { authApi.refresh(session.refreshToken) }.getOrNull()
        ?: return SyncOutcome.UNAUTHORIZED
    val updatedSession = session.copy(
        accessToken = refreshed.accessToken,
        refreshToken = refreshed.refreshToken.ifBlank { session.refreshToken },
        userId = refreshed.userId.ifBlank { session.userId },
        email = refreshed.email.ifBlank { session.email },
        displayName = refreshed.displayName.ifBlank { session.displayName }
    )
    sessionStore.saveSession(updatedSession)
    return coordinator.syncAll(updatedSession.accessToken)
}
