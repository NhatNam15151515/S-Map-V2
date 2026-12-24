package com.smap.feature.search

import androidx.annotation.StringRes

data class VoiceSearchUiState(
    val status: VoiceSearchStatus = VoiceSearchStatus.IDLE
) {
    val isListening: Boolean
        get() = status == VoiceSearchStatus.INITIALIZING || status == VoiceSearchStatus.LISTENING
}

enum class VoiceSearchStatus(@StringRes val messageResource: Int) {
    IDLE(R.string.voice_search_prompt),
    INITIALIZING(R.string.voice_search_initializing),
    LISTENING(R.string.voice_search_listening),
    PROCESSING(R.string.voice_search_processing),
    SUCCESS(R.string.voice_search_complete),
    ERROR(R.string.voice_search_error),
    PERMISSION_DENIED(R.string.voice_search_permission_denied),
    UNAVAILABLE(R.string.voice_search_unavailable)
}
