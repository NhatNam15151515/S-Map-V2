package com.smap.core.designsystem.tokens

import androidx.compose.ui.graphics.Color

data class ProvinceMapPalette(
    val regionFills: List<Color>,
    val regionStrokes: List<Color>,
    val selectedFill: Color,
    val selectedStroke: Color,
    val downloadedMarker: Color,
    val background: Color
) {
    fun fill(slot: Int, selected: Boolean): Color = if (selected) {
        selectedFill
    } else {
        regionFills[slot.mod(regionFills.size)]
    }

    fun stroke(slot: Int, selected: Boolean): Color = if (selected) {
        selectedStroke
    } else {
        regionStrokes[slot.mod(regionStrokes.size)]
    }
}

data class RouteLinePalette(
    val casing: Color,
    val main: Color,
    val alternative: Color
)

data class SMapColors(
    val content: Color,
    val mutedContent: Color,
    val primary: Color,
    val danger: Color,
    val surface: Color,
    val glassSurface: Color,
    val glassFallback: Color,
    val rimHighlight: Color,
    val rimLowlight: Color,
    val shadow: Color
)

object ColorTokens {
    val poiPin = Color(0xFFDB3028)
    val locationDot = Color(0xFF186BEE)
    val routeLineLight = RouteLinePalette(
        casing = Color(0xE6FFFFFF),
        main = Color(0xFF2F6FEB),
        alternative = Color(0xAA60758D)
    )

    val routeLineDark = RouteLinePalette(
        casing = Color(0xE61A2735),
        main = Color(0xFF8AB4FF),
        alternative = Color(0xAA9CAFC5)
    )

    val provinceMapLight = ProvinceMapPalette(
        regionFills = listOf(
            Color(0x444A90E2),
            Color(0x44E27058),
            Color(0x44E6B94F),
            Color(0x4457A773),
            Color(0x448A6FC2),
            Color(0x44D66B9D)
        ),
        regionStrokes = listOf(
            Color(0xFF2B66A8),
            Color(0xFFB84232),
            Color(0xFF9A721A),
            Color(0xFF33754D),
            Color(0xFF62439A),
            Color(0xFFA23E70)
        ),
        selectedFill = Color(0x994A90E2),
        selectedStroke = Color(0xFF123F78),
        downloadedMarker = Color(0xFF218838),
        background = Color(0xFFEAF0F6)
    )

    val provinceMapDark = ProvinceMapPalette(
        regionFills = listOf(
            Color(0x444A90E2),
            Color(0x44E27058),
            Color(0x44E6B94F),
            Color(0x4457A773),
            Color(0x448A6FC2),
            Color(0x44D66B9D)
        ),
        regionStrokes = listOf(
            Color(0xFF8ABDF1),
            Color(0xFFFF9A85),
            Color(0xFFF1D181),
            Color(0xFF91D7A9),
            Color(0xFFC1A6F0),
            Color(0xFFFFA3C7)
        ),
        selectedFill = Color(0xCC397CC0),
        selectedStroke = Color(0xFFFFFFFF),
        downloadedMarker = Color(0xFF73D78A),
        background = Color(0xFF1B2733)
    )

    val light = SMapColors(
        content = Color(0xFF17212B),
        mutedContent = Color(0xFF596775),
        primary = Color(0xFF2457C5),
        danger = Color(0xFFB42318),
        surface = Color(0xFFFFFFFF),
        glassSurface = Color(0xFFF7FAFF),
        glassFallback = Color(0xFFF4F7FC),
        rimHighlight = Color(0xFFFFFFFF),
        rimLowlight = Color(0xFF7C8DA3),
        shadow = Color(0xFF17212B)
    )

    val dark = SMapColors(
        content = Color(0xFFF4F7FB),
        mutedContent = Color(0xFFBBC5D0),
        primary = Color(0xFF9AB8FF),
        danger = Color(0xFFFF8A80),
        surface = Color(0xFF151B23),
        glassSurface = Color(0xFF242D39),
        glassFallback = Color(0xFF202833),
        rimHighlight = Color(0xFFEAF1FF),
        rimLowlight = Color(0xFF647184),
        shadow = Color(0xFF000000)
    )

    val mapOverlayLight = light.copy(
        content = Color(0xFF101820),
        mutedContent = Color(0xFF334454),
        glassSurface = Color(0xFFF8FAFD),
        glassFallback = Color(0xFFF3F7FC)
    )

    val mapOverlayDark = dark.copy(
        content = Color(0xFFFFFFFF),
        mutedContent = Color(0xFFD7E0EC),
        glassSurface = Color(0xFF202833),
        glassFallback = Color(0xFF18212B)
    )
}
