package com.smap.core.location

import android.content.Context
import androidx.core.content.ContextCompat

data class NavigationNotificationConfig(
    val channelName: String,
    val title: String,
    val content: String,
    val iconResId: Int = android.R.drawable.ic_menu_mylocation
)

/**
 * Controls starting and stopping [NavigationForegroundService] for live GPS navigation sessions.
 */
interface NavigationServiceLauncher {
    fun startForegroundNavigation(config: NavigationNotificationConfig? = null)
    fun stopForegroundNavigation()
}

class AndroidNavigationServiceLauncher(
    private val context: Context
) : NavigationServiceLauncher {
    override fun startForegroundNavigation(config: NavigationNotificationConfig?) {
        val resolved = config ?: NavigationNotificationConfig(
            channelName = context.getString(R.string.smap_nav_service_channel_name),
            title = context.getString(R.string.smap_nav_service_title),
            content = context.getString(R.string.smap_nav_service_content)
        )
        val intent = NavigationForegroundService.startIntent(
            context = context,
            channelName = resolved.channelName,
            title = resolved.title,
            content = resolved.content,
            iconResId = resolved.iconResId
        )
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }
    }

    override fun stopForegroundNavigation() {
        runCatching {
            context.stopService(NavigationForegroundService.stopIntent(context))
        }
    }
}
