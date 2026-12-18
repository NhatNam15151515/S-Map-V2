package com.smap.feature.contribution

enum class PoiContributionFormError {
    NAME_REQUIRED,
    INVALID_COORDINATES
}

private const val MIN_LATITUDE = -90.0
private const val MAX_LATITUDE = 90.0
private const val MIN_LONGITUDE = -180.0
private const val MAX_LONGITUDE = 180.0

fun validatePoiContributionForm(name: String, latitude: Double?, longitude: Double?): PoiContributionFormError? = when {
    name.isBlank() -> PoiContributionFormError.NAME_REQUIRED
    latitude == null || longitude == null -> PoiContributionFormError.INVALID_COORDINATES
    latitude !in MIN_LATITUDE..MAX_LATITUDE || longitude !in MIN_LONGITUDE..MAX_LONGITUDE -> {
        PoiContributionFormError.INVALID_COORDINATES
    }
    else -> null
}
