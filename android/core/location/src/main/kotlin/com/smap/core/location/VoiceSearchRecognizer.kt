package com.smap.core.location

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceRecognitionError {
    NO_MATCH,
    SPEECH_TIMEOUT,
    AUDIO_ERROR,
    INSUFFICIENT_PERMISSIONS,
    UNAVAILABLE,
    NETWORK_OR_OFFLINE_MISSING,
    UNKNOWN
}

sealed interface VoiceRecognitionState {
    data object Idle : VoiceRecognitionState
    data object Listening : VoiceRecognitionState
    data class Processing(val partialText: String?) : VoiceRecognitionState
    data class PartialResult(val text: String) : VoiceRecognitionState
    data class FinalResult(val text: String, val alternatives: List<String> = emptyList()) : VoiceRecognitionState
    data class Error(val error: VoiceRecognitionError) : VoiceRecognitionState
}

interface VoiceSearchRecognizer {
    val state: StateFlow<VoiceRecognitionState>
    fun isAvailable(): Boolean
    fun startListening(preferOffline: Boolean = true)
    fun stopListening()
    fun cancel()
    fun destroy()
}

/**
 * Native Android [SpeechRecognizer] service configured for Vietnamese (`vi-VN`) with
 * offline-first preference (`EXTRA_PREFER_OFFLINE`). Safely dispatches all recognizer calls
 * onto Android's Main Looper as required by the platform API.
 */
class AndroidSpeechRecognizerService(
    context: Context
) : VoiceSearchRecognizer {
    private val appContext: Context = context.applicationContext
    private val mainHandler: Handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val _state = MutableStateFlow<VoiceRecognitionState>(VoiceRecognitionState.Idle)
    override val state: StateFlow<VoiceRecognitionState> = _state.asStateFlow()

    override fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    override fun startListening(preferOffline: Boolean) {
        if (!isAvailable()) {
            _state.value = VoiceRecognitionState.Error(VoiceRecognitionError.UNAVAILABLE)
            return
        }
        runOnMain {
            releaseRecognizer()
            try {
                val session = SpeechRecognizer.createSpeechRecognizer(appContext)
                recognizer = session
                session.setRecognitionListener(createListener(session))
                _state.value = VoiceRecognitionState.Listening
                session.startListening(buildRecognitionIntent(preferOffline))
            } catch (_: RuntimeException) {
                finish(VoiceRecognitionState.Error(VoiceRecognitionError.UNKNOWN))
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            recognizer?.stopListening()
        }
    }

    override fun cancel() = runOnMain { finish(VoiceRecognitionState.Idle) }

    override fun destroy() = cancel()

    private fun releaseRecognizer() {
        val session = recognizer
        recognizer = null
        session?.destroy()
    }

    private fun finish(state: VoiceRecognitionState) {
        releaseRecognizer()
        _state.value = state
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun createListener(session: SpeechRecognizer): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onEndOfSpeech() {
            if (recognizer !== session || _state.value is VoiceRecognitionState.Processing) return
            val partial = _state.value as? VoiceRecognitionState.PartialResult
            _state.value = VoiceRecognitionState.Processing(partial?.text)
        }

        override fun onError(error: Int) {
            if (recognizer !== session) return
            finish(VoiceRecognitionState.Error(mapSpeechError(error)))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (recognizer !== session || _state.value is VoiceRecognitionState.Processing) return
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotEmpty()) {
                _state.value = VoiceRecognitionState.PartialResult(text)
            }
        }

        override fun onResults(results: Bundle?) {
            if (recognizer !== session) return
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            finish(parseRecognitionResults(matches))
        }
    }

    companion object {
        const val LOCALE_VI_VN: String = "vi-VN"
        const val MAX_RECOGNITION_RESULTS: Int = 5

        internal fun parseRecognitionResults(rawMatches: List<String>?): VoiceRecognitionState {
            val matches = rawMatches.orEmpty()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
            return if (matches.isNotEmpty()) {
                VoiceRecognitionState.FinalResult(matches.first(), matches.drop(1))
            } else {
                VoiceRecognitionState.Error(VoiceRecognitionError.NO_MATCH)
            }
        }

        fun buildRecognitionIntent(
            preferOffline: Boolean = true
        ): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, LOCALE_VI_VN)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, LOCALE_VI_VN)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_RECOGNITION_RESULTS)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline)
        }

        fun mapSpeechError(errorCode: Int): VoiceRecognitionError = when (errorCode) {
            SpeechRecognizer.ERROR_NO_MATCH -> VoiceRecognitionError.NO_MATCH
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceRecognitionError.SPEECH_TIMEOUT
            SpeechRecognizer.ERROR_AUDIO -> VoiceRecognitionError.AUDIO_ERROR
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceRecognitionError.INSUFFICIENT_PERMISSIONS
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> VoiceRecognitionError.NETWORK_OR_OFFLINE_MISSING
            else -> VoiceRecognitionError.UNKNOWN
        }
    }
}
