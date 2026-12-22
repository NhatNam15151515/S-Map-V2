package com.smap.core.location

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Android Foreground Service (`foregroundServiceType="location"`) keeping 1Hz GPS alive
 * during active turn-by-turn navigation, with a safely bounded PARTIAL_WAKE_LOCK released on stop.
 * All user-visible strings are passed via Intent extras from localized `strings.xml` (zero hardcode).
 */
class NavigationForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val channelName = intent?.getStringExtra(EXTRA_CHANNEL_NAME).orEmpty()
            .ifBlank { getString(R.string.smap_nav_service_channel_name) }
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
            .ifBlank { getString(R.string.smap_nav_service_title) }
        val content = intent?.getStringExtra(EXTRA_CONTENT).orEmpty()
            .ifBlank { getString(R.string.smap_nav_service_content) }
        val iconResId = intent?.getIntExtra(EXTRA_ICON_RES_ID, android.R.drawable.ic_menu_mylocation)
            ?: android.R.drawable.ic_menu_mylocation

        ensureNotificationChannel(channelName)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(iconResId)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(appLaunchPendingIntent())
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        return START_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun appLaunchPendingIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(this, NOTIFICATION_ID, launchIntent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun ensureNotificationChannel(channelName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName.ifBlank { CHANNEL_ID },
                NotificationManager.IMPORTANCE_LOW
            )
            mgr.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        val current = wakeLock
        if (current != null && current.isHeld) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
        lock.setReferenceCounted(false)
        lock.acquire(MAX_WAKE_LOCK_MS)
        wakeLock = lock
    }

    private fun releaseWakeLock() {
        val lock = wakeLock
        if (lock != null && lock.isHeld) {
            lock.release()
        }
        wakeLock = null
    }

    companion object {
        const val CHANNEL_ID: String = "smap_navigation_location"
        const val NOTIFICATION_ID: Int = 4102
        const val ACTION_START: String = "com.smap.core.location.ACTION_START_NAV"
        const val ACTION_STOP: String = "com.smap.core.location.ACTION_STOP_NAV"

        const val EXTRA_CHANNEL_NAME: String = "extra_channel_name"
        const val EXTRA_TITLE: String = "extra_title"
        const val EXTRA_CONTENT: String = "extra_content"
        const val EXTRA_ICON_RES_ID: String = "extra_icon_res_id"

        private const val WAKE_LOCK_TAG: String = "smap:navigation_gps_wakelock"
        private const val MAX_WAKE_LOCK_MS: Long = 6L * 60L * 60L * 1_000L

        fun startIntent(
            context: Context,
            channelName: String,
            title: String,
            content: String,
            iconResId: Int = android.R.drawable.ic_menu_mylocation
        ): Intent = Intent(context, NavigationForegroundService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_CHANNEL_NAME, channelName)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_CONTENT, content)
            putExtra(EXTRA_ICON_RES_ID, iconResId)
        }

        fun stopIntent(context: Context): Intent = Intent(context, NavigationForegroundService::class.java).apply {
            action = ACTION_STOP
        }
    }
}
