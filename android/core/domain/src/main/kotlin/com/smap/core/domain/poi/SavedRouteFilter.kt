package com.smap.core.domain.poi

/**
 * Pure diacritic-insensitive matcher for filtering saved routes locally by name,
 * endpoint/stop labels, and search keywords without decompressing binary geometry.
 */
object SavedRouteFilter {
    fun matches(query: String, name: String, searchKeywords: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return true
        val normQuery = PoiContributionOverlayHelper.stripVietnameseDiacritics(trimmed)
        if (normQuery.isEmpty()) return true
        val haystack = PoiContributionOverlayHelper.stripVietnameseDiacritics("$name $searchKeywords")
        return normQuery.split(WHITESPACE_REGEX).all { token ->
            token.isEmpty() || haystack.contains(token)
        }
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}
