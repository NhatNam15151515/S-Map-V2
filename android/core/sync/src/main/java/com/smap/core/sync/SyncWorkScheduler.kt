package com.smap.core.sync

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules WorkManager background sync jobs with `NetworkType.CONNECTED` + exponential backoff,
 * and 24-hour Wi-Fi manifest checks for lightweight `community_overlay.db` updates.
 */
object SyncWorkScheduler {
    const val UNIQUE_SYNC_WORK: String = "smap_background_sync"
    const val UNIQUE_MANIFEST_WORK: String = "smap_manifest_check"
    const val INITIAL_BACKOFF_SECONDS: Long = 30L
    const val MANIFEST_CHECK_HOURS: Long = 24L

    fun <W : ListenableWorker> buildImmediateSyncRequest(workerClass: Class<W>): OneTimeWorkRequest {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        return OneTimeWorkRequest.Builder(workerClass)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    fun <W : ListenableWorker> buildPeriodicManifestRequest(workerClass: Class<W>): PeriodicWorkRequest {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .build()
        return PeriodicWorkRequest.Builder(workerClass, MANIFEST_CHECK_HOURS, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    inline fun <reified W : ListenableWorker> enqueueImmediateSync(workManager: WorkManager) {
        val req = OneTimeWorkRequestBuilder<W>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(UNIQUE_SYNC_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    inline fun <reified W : ListenableWorker> enqueueDailyManifestCheck(workManager: WorkManager) {
        val req = PeriodicWorkRequestBuilder<W>(MANIFEST_CHECK_HOURS, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(UNIQUE_MANIFEST_WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}
