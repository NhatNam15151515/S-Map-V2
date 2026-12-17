package com.smap.core.location

import android.content.Context
import android.speech.tts.TextToSpeech
import java.io.Closeable
import java.util.Locale

enum class VoiceAlertPriority {
    NORMAL,
    URGENT
}

interface VoiceAlertSpeaker : Closeable {
    fun speak(message: String, priority: VoiceAlertPriority = VoiceAlertPriority.NORMAL)
    fun stop()
}

/**
 * Native Android Vietnamese TTS speaker (`vi-VN`) for turn guidance, speed-limit warnings,
 * and traffic hazard alerts (`#18 [A14]`). Receives already-localized strings from UI (zero hardcode).
 */
class AndroidVietnameseTtsSpeaker(
    context: Context
) : VoiceAlertSpeaker {
    @Volatile
    private var ready: Boolean = false

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            configureVietnameseLocale()
        }
    }

    private fun configureVietnameseLocale() {
        val viLocale = Locale.Builder().setLanguage(LANG_VI).setRegion(REGION_VN).build()
        tts.language = viLocale
        tts.setSpeechRate(DEFAULT_SPEECH_RATE)
    }

    override fun speak(message: String, priority: VoiceAlertPriority) {
        if (!ready || message.isBlank()) return
        val mode = when (priority) {
            VoiceAlertPriority.URGENT -> TextToSpeech.QUEUE_FLUSH
            VoiceAlertPriority.NORMAL -> TextToSpeech.QUEUE_ADD
        }
        tts.speak(message, mode, null, "smap_${System.nanoTime()}")
    }

    override fun stop() {
        if (ready) {
            tts.stop()
        }
    }

    override fun close() {
        ready = false
        tts.stop()
        tts.shutdown()
    }

    companion object {
        private const val LANG_VI: String = "vi"
        private const val REGION_VN: String = "VN"
        private const val DEFAULT_SPEECH_RATE: Float = 1.05f
    }
}
