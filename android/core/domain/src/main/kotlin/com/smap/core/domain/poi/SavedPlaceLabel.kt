package com.smap.core.domain.poi

enum class SavedPlaceLabel(val storageKey: String) {
    WANT_TO_GO("WANT_TO_GO"),
    FAVORITE("FAVORITE"),
    HOME("HOME"),
    WORK("WORK");

    companion object {
        fun fromStorageKey(key: String?): SavedPlaceLabel = entries.firstOrNull {
            it.storageKey == key
        } ?: WANT_TO_GO
    }
}
