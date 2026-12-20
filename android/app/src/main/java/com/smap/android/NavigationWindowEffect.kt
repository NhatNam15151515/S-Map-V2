@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import com.smap.feature.routing.RouteDrawingViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun isHomeNavigating(entry: NavBackStackEntry?): Boolean {
    if (entry == null) return false
    val routes: RouteDrawingViewModel = hiltViewModel(entry)
    val navigating = remember(routes) { routes.ui.map { it.navigating }.distinctUntilChanged() }
    return navigating.collectAsState(initial = routes.ui.value.navigating).value
}

@Composable
internal fun NavigationWindowEffect(activity: Activity, active: Boolean) {
    if (!active) return

    DisposableEffect(activity) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val previousBehavior = controller.systemBarsBehavior
        val bars = WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars()

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity.showNavigationWhenLocked(true)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(bars)

        onDispose {
            activity.showNavigationWhenLocked(false)
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.show(bars)
            controller.systemBarsBehavior = previousBehavior
        }
    }
}

@Suppress("DEPRECATION")
private fun Activity.showNavigationWhenLocked(show: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(show)
    } else if (show) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
    } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
    }
}
