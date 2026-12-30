package com.smap.core.designsystem.tokens

import androidx.compose.ui.graphics.Color
import com.smap.core.designsystem.theme.SMapThemePreset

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
    val alternative: Color,
    val bridgeCasing: Color,
    val bridgeMain: Color
)

data class BridgeBannerPalette(
    val accent: Color,
    val tint: Color,
    val badgeContainer: Color,
    val badgeContent: Color
)

data class BadgeColorPair(
    val container: Color,
    val content: Color,
    val border: Color
)

data class MapPoiColors(val badge: Color, val lightLabel: Color, val darkLabel: Color) {
    fun label(isDark: Boolean): Color = if (isDark) darkLabel else lightLabel
}

data class SavedPlaceColors(
    val lightBadge: Color,
    val darkBadge: Color,
    val lightLabel: Color = lightBadge,
    val darkLabel: Color = darkBadge
) {
    fun badge(isDark: Boolean): Color = if (isDark) darkBadge else lightBadge

    fun label(isDark: Boolean): Color = if (isDark) darkLabel else lightLabel
}

data class StatusBadgePalette(
    val neutral: BadgeColorPair,
    val info: BadgeColorPair,
    val success: BadgeColorPair,
    val warning: BadgeColorPair,
    val danger: BadgeColorPair,
    val accent: BadgeColorPair
)

data class BuildingFootprintPalette(val fill: Color, val outline: Color)

data class SMapColors(
    val content: Color,
    val mutedContent: Color,
    val primary: Color,
    val danger: Color,
    val surface: Color,
    val glassSurface: Color,
    val glassFallback: Color,
    val rimHighlight: Color,
    val selectionContent: Color,
    val shadow: Color
)

object ColorTokens {
    val mapPoiCafe = MapPoiColors(Color(0xFFEA7C1F), Color(0xFF99500D), Color(0xFFFFB772))
    val mapPoiFood = MapPoiColors(Color(0xFFF28B20), Color(0xFF99500D), Color(0xFFFFB772))
    val mapPoiHotel = MapPoiColors(Color(0xFFD81B60), Color(0xFFA40E49), Color(0xFFFF9FC0))
    val mapPoiShop = MapPoiColors(Color(0xFF1A73E8), Color(0xFF185ABC), Color(0xFF91C2FF))
    val mapPoiFuel = MapPoiColors(Color(0xFF1976D2), Color(0xFF185ABC), Color(0xFF91C2FF))
    val mapPoiBank = MapPoiColors(Color(0xFF1E5FA8), Color(0xFF185ABC), Color(0xFF91C2FF))
    val mapPoiHospital = MapPoiColors(Color(0xFFD93025), Color(0xFFB3261E), Color(0xFFFFA39B))
    val mapPoiSchool = MapPoiColors(Color(0xFF546E7A), Color(0xFF455A64), Color(0xFFB7C7D3))
    val mapPoiPark = MapPoiColors(Color(0xFF2E7D32), Color(0xFF28632B), Color(0xFF9AD495))
    val mapPoiTransit = MapPoiColors(Color(0xFF1565C0), Color(0xFF185ABC), Color(0xFF91C2FF))
    val mapPoiDefault = MapPoiColors(Color(0xFF607D8B), Color(0xFF455A64), Color(0xFFB7C7D3))
    val mapRecentBadgeLight = Color(0xFF5F6368)
    val mapRecentBadgeDark = Color(0xFF9AA8BA)
    val mapSavedBadgeLight = Color(0xFF188038)
    val mapSavedBadgeDark = Color(0xFF34A853)
    val mapSavedLabelLight = Color(0xFF137333)
    val mapSavedLabelDark = Color(0xFF81C995)
    val mapSavedWantToGo = SavedPlaceColors(
        mapSavedBadgeLight,
        mapSavedBadgeDark,
        mapSavedLabelLight,
        mapSavedLabelDark
    )
    val mapSavedFavorite = SavedPlaceColors(Color(0xFFD81B60), Color(0xFFF48FB1))
    val mapSavedHome = SavedPlaceColors(Color(0xFF1A73E8), Color(0xFF8AB4F8))
    val mapSavedWork = SavedPlaceColors(Color(0xFF3949AB), Color(0xFF9FA8DA))
    val mapArrowHaloLight = Color.White
    val mapArrowHaloDark = Color(0xFF172230)

    val buildingFootprintLight = BuildingFootprintPalette(
        fill = Color(0xFFD5DDE5),
        outline = Color(0xFF9DAAB7)
    )
    val buildingFootprintDark = BuildingFootprintPalette(
        fill = Color(0xFF1D2736),
        outline = Color(0xFF2A3647)
    )

    val speedBelowLimit = Color(0xFF188038)
    val speedNearLimit = Color(0xFFE5A600)

    // Màu đỏ đặc trưng của ghim POI Google Maps.
    val poiPin = Color(0xFFEA4335)

    // Màu xanh Google Blue của chấm vị trí hiện tại.
    val locationDot = Color(0xFF1A73E8)

    val bridgeBannerLight = BridgeBannerPalette(
        accent = Color(0xFF7C3AED),
        tint = Color(0xFF7C3AED).copy(alpha = 0.18f),
        badgeContainer = Color(0xFF7C3AED).copy(alpha = 0.16f),
        badgeContent = Color(0xFF5B21B6)
    )
    val bridgeBannerDark = BridgeBannerPalette(
        accent = Color(0xFFA78BFA),
        tint = Color(0xFFA78BFA).copy(alpha = 0.20f),
        badgeContainer = Color(0xFFA78BFA).copy(alpha = 0.22f),
        badgeContent = Color(0xFFEDE9FE)
    )

    val statusBadgeLight = StatusBadgePalette(
        neutral = BadgeColorPair(
            container = Color(0xFFE8EAED).copy(alpha = 0.90f),
            content = Color(0xFF3C4043),
            border = Color(0xFF5F6368).copy(alpha = 0.25f)
        ),
        info = BadgeColorPair(
            container = Color(0xFFE8F0FE).copy(alpha = 0.92f),
            content = Color(0xFF174EA6),
            border = Color(0xFF1A73E8).copy(alpha = 0.30f)
        ),
        success = BadgeColorPair(
            container = Color(0xFFE6F4EA).copy(alpha = 0.92f),
            content = Color(0xFF137333),
            border = Color(0xFF188038).copy(alpha = 0.30f)
        ),
        warning = BadgeColorPair(
            container = Color(0xFFFEF3C7).copy(alpha = 0.94f),
            content = Color(0xFF8A4B00),
            border = Color(0xFFD97706).copy(alpha = 0.35f)
        ),
        danger = BadgeColorPair(
            container = Color(0xFFFCE8E6).copy(alpha = 0.92f),
            content = Color(0xFFC5221F),
            border = Color(0xFFD93025).copy(alpha = 0.30f)
        ),
        accent = BadgeColorPair(
            container = Color(0xFFEDE9FE).copy(alpha = 0.92f),
            content = Color(0xFF5B21B6),
            border = Color(0xFF7C3AED).copy(alpha = 0.30f)
        )
    )

    val statusBadgeDark = StatusBadgePalette(
        neutral = BadgeColorPair(
            container = Color(0xFF242D39).copy(alpha = 0.88f),
            content = Color(0xFFE8EAED),
            border = Color(0xFFB7C1CE).copy(alpha = 0.30f)
        ),
        info = BadgeColorPair(
            container = Color(0xFF132A4A).copy(alpha = 0.88f),
            content = Color(0xFF8AB4F8),
            border = Color(0xFF8AB4F8).copy(alpha = 0.35f)
        ),
        success = BadgeColorPair(
            container = Color(0xFF0E331D).copy(alpha = 0.88f),
            content = Color(0xFF81C995),
            border = Color(0xFF81C995).copy(alpha = 0.35f)
        ),
        warning = BadgeColorPair(
            container = Color(0xFF422C06).copy(alpha = 0.90f),
            content = Color(0xFFFDE68A),
            border = Color(0xFFF59E0B).copy(alpha = 0.45f)
        ),
        danger = BadgeColorPair(
            container = Color(0xFF441614).copy(alpha = 0.88f),
            content = Color(0xFFF28B82),
            border = Color(0xFFF28B82).copy(alpha = 0.35f)
        ),
        accent = BadgeColorPair(
            container = Color(0xFF2E1065).copy(alpha = 0.88f),
            content = Color(0xFFEDE9FE),
            border = Color(0xFFA78BFA).copy(alpha = 0.40f)
        )
    )

    // Bảng màu tuyến đường ở giao diện sáng (kiểu Google Maps).
    val routeLineLight = RouteLinePalette(
        // Viền trắng nhẹ giúp tuyến nổi bật trên nền bản đồ.
        casing = Color(0xE6FFFFFF),
        // Tuyến chính xanh Google Blue.
        main = Color(0xFF1A73E8),
        // Tuyến phụ xám xanh nhạt hơn.
        alternative = Color(0xCC9AA0A6),
        // Viền sáng tím cho đoạn lên cầu / cầu vượt.
        bridgeCasing = Color(0xEBF5F3FF),
        // Tím Violet nổi bật cho đoạn chuẩn bị lên cầu + mặt cầu.
        bridgeMain = Color(0xFF7C3AED)
    )

    // Bảng màu tuyến đường ở giao diện tối (kiểu Google Maps Dark).
    val routeLineDark = RouteLinePalette(
        // Viền xanh đen đậm tạo độ tách biệt trên nền tối.
        casing = Color(0xE6174EA6),
        // Tuyến chính xanh sáng (Google Blue 300).
        main = Color(0xFF8AB4F8),
        // Tuyến phụ xám trung tính.
        alternative = Color(0xCC80868B),
        // Viền tím đậm tách biệt rõ trên nền bản đồ tối.
        bridgeCasing = Color(0xEB2E1065),
        // Tím sáng cho đoạn lên cầu / cầu vượt ở nền tối.
        bridgeMain = Color(0xFFA78BFA)
    )

    // Bảng màu bản đồ 34 tỉnh ở giao diện sáng (tông Google palette dịu).
    val provinceMapLight = ProvinceMapPalette(
        regionFills = listOf(
            Color(0x3D4285F4), // Google Blue
            Color(0x3DEA4335), // Google Red / Coral
            Color(0x3DFBBC04), // Google Yellow
            Color(0x3D34A853), // Google Green
            Color(0x3DA142F4), // Purple
            Color(0x3DF439A0) // Pink
        ),
        regionStrokes = listOf(
            Color(0xFF1967D2),
            Color(0xFFC5221F),
            Color(0xFFEA8600),
            Color(0xFF188038),
            Color(0xFF7627BB),
            Color(0xFFC2185B)
        ),
        selectedFill = Color(0x731A73E8),
        selectedStroke = Color(0xFF174EA6),
        downloadedMarker = Color(0xFF1E8E3E),
        // Nền biển kiểu Google Maps sáng.
        background = Color(0xFFAADAFF)
    )

    // Bảng màu bản đồ 34 tỉnh ở giao diện tối.
    val provinceMapDark = ProvinceMapPalette(
        regionFills = listOf(
            Color(0x388AB4F8),
            Color(0x38F28B82),
            Color(0x38FDD663),
            Color(0x3881C995),
            Color(0x38C58AF9),
            Color(0x38FF8BCB)
        ),
        regionStrokes = listOf(
            Color(0xFF8AB4F8),
            Color(0xFFF28B82),
            Color(0xFFFDD663),
            Color(0xFF81C995),
            Color(0xFFC58AF9),
            Color(0xFFFF8BCB)
        ),
        selectedFill = Color(0x888AB4F8),
        selectedStroke = Color(0xFFFFFFFF),
        downloadedMarker = Color(0xFF81C995),
        // Nền biển kiểu Google Maps tối.
        background = Color(0xFF17263C)
    )

    // Bộ màu giao diện sáng (Google Material neutral).
    val light = SMapColors(
        content = Color(0xFF202124),
        mutedContent = Color(0xFF5F6368),
        primary = Color(0xFF1A73E8),
        danger = Color(0xFFD93025),
        surface = Color(0xFFF2F5F9),
        // Kính sáng bán trong suốt nhẹ.
        glassSurface = Color.White.copy(alpha = 0.28f),
        glassFallback = Color(0xFFF2F5F9),
        rimHighlight = Color.White,
        selectionContent = Color(0xFF174EA6),
        shadow = Color(0xFF202124)
    )

    // Bộ màu giao diện tối (Google Maps Dark).
    val dark = SMapColors(
        content = Color(0xFFE8EAED),
        mutedContent = Color(0xFFB7C1CE),
        primary = Color(0xFF8AB4F8),
        danger = Color(0xFFF28B82),
        surface = Color(0xFF0B0F14),
        // Kính tối bán trong suốt để giữ hiệu ứng liquid glass (không bị đặc như 0xFF242D39).
        glassSurface = Color(0xFF141B24).copy(alpha = 0.24f),
        glassFallback = Color(0xFF1E2630),
        rimHighlight = Color.White,
        selectionContent = Color.White,
        shadow = Color(0xFF000000)
    )

    // Lớp phủ trên bản đồ sáng.
    val mapOverlayLight = light.copy(
        content = Color(0xFF202124),
        mutedContent = Color(0xFF3C4043)
    )

    // Lớp phủ trên bản đồ tối.
    val mapOverlayDark = dark.copy(
        content = Color(0xFFFFFFFF),
        mutedContent = Color(0xFFBDC1C6)
    )

    @Suppress("MagicNumber")
    fun resolveColors(darkTheme: Boolean, mapOverlay: Boolean, preset: SMapThemePreset): SMapColors {
        val base = when {
            darkTheme && mapOverlay -> mapOverlayDark
            mapOverlay -> mapOverlayLight
            darkTheme -> dark
            else -> light
        }
        return when (preset) {
            SMapThemePreset.DEFAULT -> base
            SMapThemePreset.CHRISTMAS -> if (darkTheme) {
                base.copy(
                    primary = Color(0xFFC62828),
                    selectionContent = Color(0xFFA5D6A7),
                    glassSurface = Color(0xFF1A1416).copy(alpha = 0.26f)
                )
            } else {
                base.copy(
                    primary = Color(0xFFB71C1C),
                    selectionContent = Color(0xFF1B5E20),
                    glassSurface = Color(0xFFFFF8F6).copy(alpha = 0.30f)
                )
            }
            SMapThemePreset.TET -> if (darkTheme) {
                base.copy(
                    primary = Color(0xFFC62828),
                    selectionContent = Color(0xFFFFE082),
                    glassSurface = Color(0xFF1E1712).copy(alpha = 0.26f)
                )
            } else {
                base.copy(
                    primary = Color(0xFFC62828),
                    selectionContent = Color(0xFF9A5700),
                    glassSurface = Color(0xFFFFFBF2).copy(alpha = 0.30f)
                )
            }
            SMapThemePreset.MIDNIGHT -> if (darkTheme) {
                base.copy(
                    primary = Color(0xFF3F51B5),
                    selectionContent = Color(0xFFE8EAF6),
                    glassSurface = Color(0xFF111626).copy(alpha = 0.26f)
                )
            } else {
                base.copy(
                    primary = Color(0xFF3949AB),
                    selectionContent = Color(0xFF1A237E),
                    glassSurface = Color(0xFFF3F5FF).copy(alpha = 0.30f)
                )
            }
        }
    }
}
