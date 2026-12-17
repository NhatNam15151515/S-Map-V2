package com.smap.core.designsystem.tokens

import androidx.compose.ui.graphics.Color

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
