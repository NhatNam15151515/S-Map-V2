package com.smap.core.location

import android.content.Context
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.safety.MatchedHazard
import com.smap.core.domain.safety.SpeedAlertDecision
import com.smap.core.domain.safety.SpeedAlertKind
import kotlin.math.roundToInt

/**
 * Formats speed-limit and traffic-hazard alerts into localized spoken TTS prompts (zero hardcode).
 */
interface NavigationVoiceAlertFormatter {
    fun formatSpeedAlert(decision: SpeedAlertDecision): String?
    fun formatHazardAlert(matched: MatchedHazard): String?
}

class AndroidNavigationVoiceAlertFormatter(
    private val context: Context
) : NavigationVoiceAlertFormatter {
    override fun formatSpeedAlert(decision: SpeedAlertDecision): String? {
        val limit = decision.limitKmh ?: return null
        return when (decision.kind) {
            SpeedAlertKind.OVERSPEED -> context.getString(R.string.smap_tts_overspeed, limit)
            SpeedAlertKind.UPCOMING_LIMIT_FAR,
            SpeedAlertKind.UPCOMING_LIMIT_MID,
            SpeedAlertKind.UPCOMING_LIMIT_NEAR -> {
                val dist = (decision.distanceMeters ?: 0.0).roundToInt().coerceAtLeast(1)
                context.getString(R.string.smap_tts_upcoming_speed, dist, limit)
            }
            SpeedAlertKind.NONE -> null
        }
    }

    override fun formatHazardAlert(matched: MatchedHazard): String {
        val dist = matched.aheadMeters.roundToInt().coerceAtLeast(1)
        val resId = when (matched.hazard.type) {
            HazardType.SPEED_CAMERA -> R.string.smap_tts_hazard_speed_camera
            HazardType.RAILWAY_CROSSING -> R.string.smap_tts_hazard_railway
            HazardType.SHARP_CURVE -> R.string.smap_tts_hazard_sharp_curve
            HazardType.ROUNDABOUT -> R.string.smap_tts_hazard_roundabout
            HazardType.TUNNEL -> R.string.smap_tts_hazard_tunnel
            HazardType.FERRY -> R.string.smap_tts_hazard_ferry
            HazardType.U_TURN -> R.string.smap_tts_hazard_u_turn
        }
        return context.getString(resId, dist)
    }
}
