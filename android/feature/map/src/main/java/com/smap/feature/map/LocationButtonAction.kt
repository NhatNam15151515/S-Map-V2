@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.smap.core.location.AndroidFusedLocationSource
import kotlinx.coroutines.isActive

@Composable
internal fun rememberLocationButtonAction(onReady: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ready by rememberUpdatedState(onReady)
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var awaitingResult by rememberSaveable { mutableStateOf(false) }
    val settingsPage = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        awaitingResult = false
        if (context.isLocationEnabled()) ready()
    }
    val resolution = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        awaitingResult = false
        if (it.resultCode == Activity.RESULT_OK) ready()
    }

    fun checkSettings() {
        checking = true
        LocationServices.getSettingsClient(context).checkLocationSettings(locationSettingsRequest)
            .addOnCompleteListener { result ->
                if (!scope.isActive) return@addOnCompleteListener
                checking = false
                val error = result.exception
                when {
                    result.isSuccessful -> ready()
                    error is ResolvableApiException -> {
                        awaitingResult = true
                        resolution.launch(IntentSenderRequest.Builder(error.resolution).build())
                    }
                    context.isLocationEnabled() -> ready()
                    else -> awaitingResult = settingsPage.openLocationSettings()
                }
            }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        awaitingResult = false
        if (AndroidFusedLocationSource.hasLocationPermission(context)) checkSettings()
    }

    return {
        when {
            checking || awaitingResult -> Unit
            AndroidFusedLocationSource.hasLocationPermission(context) -> checkSettings()
            else -> {
                awaitingResult = true
                permissions.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        }
    }
}

private fun Context.isLocationEnabled(): Boolean {
    val manager = getSystemService(LocationManager::class.java) ?: return false
    return LocationManagerCompat.isLocationEnabled(manager)
}

private fun ActivityResultLauncher<Intent>.openLocationSettings(): Boolean = try {
    launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    true
} catch (_: ActivityNotFoundException) {
    false
}

private val locationSettingsRequest = LocationSettingsRequest.Builder()
    .addLocationRequest(
        LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            AndroidFusedLocationSource.DEFAULT_INTERVAL_MS
        ).build()
    )
    .setAlwaysShow(true)
    .build()
