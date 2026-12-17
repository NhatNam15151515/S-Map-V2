@file:Suppress("MagicNumber")

package com.smap.core.location

import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VoiceSearchRecognizerTest {
    @Test
    fun buildsVietnameseOfflineFirstRecognitionIntent() {
        val intent = AndroidSpeechRecognizerService.buildRecognitionIntent(preferOffline = true)
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals("vi-VN", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
    }

    @Test
    fun mapsPlatformSpeechErrorsToCanonicalEnum() {
        assertEquals(
            VoiceRecognitionError.NO_MATCH,
            AndroidSpeechRecognizerService.mapSpeechError(SpeechRecognizer.ERROR_NO_MATCH)
        )
        assertEquals(
            VoiceRecognitionError.INSUFFICIENT_PERMISSIONS,
            AndroidSpeechRecognizerService.mapSpeechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        )
        assertEquals(
            VoiceRecognitionError.NETWORK_OR_OFFLINE_MISSING,
            AndroidSpeechRecognizerService.mapSpeechError(SpeechRecognizer.ERROR_NETWORK)
        )
    }
}
