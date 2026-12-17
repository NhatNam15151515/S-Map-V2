package com.smap.feature.search

import com.smap.core.location.VoiceRecognitionError
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceSearchUiStateTest {
    @Test
    fun `permission failure is shown as permission denied`() {
        assertEquals(
            VoiceSearchStatus.PERMISSION_DENIED,
            mapVoiceRecognitionError(VoiceRecognitionError.INSUFFICIENT_PERMISSIONS)
        )
    }

    @Test
    fun `unavailable recognizer is shown as unavailable`() {
        assertEquals(
            VoiceSearchStatus.UNAVAILABLE,
            mapVoiceRecognitionError(VoiceRecognitionError.UNAVAILABLE)
        )
    }

    @Test
    fun `recognition failures show retry state`() {
        assertEquals(
            VoiceSearchStatus.ERROR,
            mapVoiceRecognitionError(VoiceRecognitionError.NETWORK_OR_OFFLINE_MISSING)
        )
    }
}
