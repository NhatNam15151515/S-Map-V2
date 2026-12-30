package com.smap.feature.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.toArgb
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.MapPoiColors
import com.smap.core.designsystem.tokens.SavedPlaceColors
import com.smap.core.domain.poi.SavedPlaceLabel
import org.maplibre.android.maps.Style

internal object MapPoiIconRegistry {
    fun install(style: Style, isDark: Boolean) {
        val images = PoiMarker.entries.associateTo(hashMapOf()) { marker ->
            marker.id to badgeBitmap(marker.glyph, marker.colors.badge.toArgb())
        }
        val recent = if (isDark) ColorTokens.mapRecentBadgeDark else ColorTokens.mapRecentBadgeLight
        images[RECENT_PLACE_IMAGE] = badgeBitmap(PoiGlyph.DOT, recent.toArgb())
        SavedPlaceMarker.entries.forEach { marker ->
            images[marker.imageId] = badgeBitmap(marker.glyph, marker.colors.badge(isDark).toArgb())
        }
        style.addImages(images)
    }

    private fun badgeBitmap(glyph: PoiGlyph, color: Int): Bitmap = supersampledMapBitmap(BADGE_SIZE) { canvas ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = Color.WHITE
        }
        canvas.drawCircle(BADGE_CENTER, BADGE_CENTER, BADGE_RADIUS, paint)
        paint.color = color
        canvas.drawCircle(BADGE_CENTER, BADGE_CENTER, BADGE_RADIUS - BADGE_BORDER, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = GLYPH_STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        glyph.draw(canvas, paint)
    }

    const val RECENT_PLACE_IMAGE = "smap-recent-place-icon"
    private const val BADGE_SIZE = 22
    private const val BADGE_CENTER = BADGE_SIZE / 2f
    private const val BADGE_RADIUS = 10.5f
    private const val BADGE_BORDER = 1.3f
    private const val GLYPH_STROKE = 1.35f
}

internal fun resolvePoiIconId(category: String): String = PoiMarker.forCategory(category).id

internal enum class PoiMarker(
    val id: String,
    val colors: MapPoiColors,
    val glyph: PoiGlyph,
    vararg val categories: String
) {
    CAFE("poi-marker-cafe", ColorTokens.mapPoiCafe, PoiGlyph.CUP, "cafe", "coffee"),
    FOOD("poi-marker-food", ColorTokens.mapPoiFood, PoiGlyph.CUTLERY, "restaurant", "fast_food", "food", "food_court"),
    HOTEL(
        "poi-marker-hotel",
        ColorTokens.mapPoiHotel,
        PoiGlyph.BED,
        "hotel",
        "motel",
        "lodging",
        "hostel",
        "guest_house"
    ),
    SUPERMARKET("poi-marker-supermarket", ColorTokens.mapPoiShop, PoiGlyph.BAG, "supermarket", "grocery"),
    SHOP(
        "poi-marker-shop", ColorTokens.mapPoiShop, PoiGlyph.BAG, "shop", "convenience", "convenience_store", "mall",
        "shopping_mall", "department_store", "clothes", "electronics", "bakery"
    ),
    FUEL("poi-marker-fuel", ColorTokens.mapPoiFuel, PoiGlyph.PUMP, "fuel", "gas"),
    BANK("poi-marker-bank", ColorTokens.mapPoiBank, PoiGlyph.BANK, "bank", "atm"),
    HOSPITAL(
        "poi-marker-hospital",
        ColorTokens.mapPoiHospital,
        PoiGlyph.CROSS,
        "hospital",
        "pharmacy",
        "clinic",
        "doctors"
    ),
    SCHOOL(
        "poi-marker-school",
        ColorTokens.mapPoiSchool,
        PoiGlyph.CAP,
        "school",
        "university",
        "college",
        "kindergarten"
    ),
    PARK("poi-marker-park", ColorTokens.mapPoiPark, PoiGlyph.TREE, "park", "pitch", "sports_centre", "garden"),
    TRANSIT(
        "poi-marker-transit", ColorTokens.mapPoiTransit, PoiGlyph.BUS, "transit", "bus", "bus_station", "bus_stop",
        "station", "train_station", "railway", "tram_stop", "airport"
    ),
    DEFAULT("poi-marker-default", ColorTokens.mapPoiDefault, PoiGlyph.DOT);

    companion object {
        private val byCategory = entries.flatMap { marker -> marker.categories.map { it to marker } }.toMap()

        fun forCategory(category: String): PoiMarker = byCategory[category.trim().lowercase()] ?: DEFAULT
    }
}

internal enum class SavedPlaceMarker(
    val label: SavedPlaceLabel,
    val imageId: String,
    val colors: SavedPlaceColors,
    val glyph: PoiGlyph
) {
    FLAG(SavedPlaceLabel.WANT_TO_GO, "smap-saved-flag-icon", ColorTokens.mapSavedWantToGo, PoiGlyph.FLAG),
    HEART(SavedPlaceLabel.FAVORITE, "smap-saved-heart-icon", ColorTokens.mapSavedFavorite, PoiGlyph.HEART),
    HOME(SavedPlaceLabel.HOME, "smap-saved-home-icon", ColorTokens.mapSavedHome, PoiGlyph.HOME),
    WORK(SavedPlaceLabel.WORK, "smap-saved-work-icon", ColorTokens.mapSavedWork, PoiGlyph.WORK);

    companion object {
        private val byLabel = entries.associateBy(SavedPlaceMarker::label)

        fun forLabel(label: SavedPlaceLabel): SavedPlaceMarker = byLabel.getValue(label)
    }
}

// These coordinates define the glyph silhouettes in the 22px badge.
@Suppress("MagicNumber")
internal enum class PoiGlyph(val draw: (Canvas, Paint) -> Unit) {
    CUP({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawRoundRect(7f, 7f, 13.5f, 12.7f, 1.4f, 1.4f, paint)
        canvas.drawArc(11.7f, 7.4f, 16f, 11.8f, -90f, 180f, false, paint)
        canvas.drawLine(6.5f, 15f, 15.5f, 15f, paint)
    }),
    CUTLERY({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawLine(8.5f, 6.5f, 8.5f, 15.5f, paint)
        canvas.trace(paint, 6.6f, 6.5f, 6.6f, 10.2f, 10.4f, 10.2f, 10.4f, 6.5f)
        canvas.trace(paint, 14.8f, 15.5f, 14.8f, 6.5f, 12.6f, 9f, 12.6f, 11.6f, 14.8f, 11.6f)
    }),
    BED({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawLine(6.4f, 7.3f, 6.4f, 15.1f, paint)
        canvas.drawLine(15.6f, 12.2f, 15.6f, 15.1f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(6.4f, 10.3f, 15.6f, 13.9f, 1f, 1f, paint)
        canvas.drawCircle(8.6f, 9.1f, 1f, paint)
    }),
    BAG({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawRoundRect(7f, 9f, 15f, 16f, 1f, 1f, paint)
        canvas.drawArc(9f, 6f, 13f, 10f, 180f, 180f, false, paint)
    }),
    PUMP({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawRoundRect(7f, 6.5f, 12.8f, 15.5f, 0.8f, 0.8f, paint)
        canvas.drawLine(7.4f, 10f, 12.4f, 10f, paint)
        canvas.trace(paint, 13f, 11.2f, 14.4f, 11.2f, 14.4f, 14.9f, 16f, 14.9f, 16f, 9.4f, 14.7f, 8f)
    }),
    BANK({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.trace(paint, 6.3f, 9.3f, 11f, 6.5f, 15.7f, 9.3f, 6.3f, 9.3f)
        canvas.drawLine(7.9f, 11.2f, 7.9f, 14f, paint)
        canvas.drawLine(11f, 11.2f, 11f, 14f, paint)
        canvas.drawLine(14.1f, 11.2f, 14.1f, 14f, paint)
        canvas.drawLine(6.5f, 15.7f, 15.5f, 15.7f, paint)
    }),
    CROSS({ canvas, paint ->
        paint.style = Paint.Style.FILL
        canvas.drawRect(9.6f, 6.4f, 12.4f, 15.6f, paint)
        canvas.drawRect(6.4f, 9.6f, 15.6f, 12.4f, paint)
    }),
    CAP({ canvas, paint ->
        paint.style = Paint.Style.FILL
        canvas.trace(paint, 5.4f, 9.2f, 11f, 6.9f, 16.6f, 9.2f, 11f, 11.8f, 5.4f, 9.2f)
        paint.style = Paint.Style.STROKE
        canvas.trace(paint, 7.9f, 11.2f, 7.9f, 13.6f, 11f, 15.2f, 14.1f, 13.6f, 14.1f, 11.2f)
        canvas.drawLine(16.1f, 9.5f, 16.1f, 13.2f, paint)
    }),
    TREE({ canvas, paint ->
        paint.style = Paint.Style.FILL
        canvas.trace(paint, 6.9f, 13.7f, 11f, 6f, 15.1f, 13.7f, 6.9f, 13.7f)
        paint.style = Paint.Style.STROKE
        canvas.drawLine(11f, 13f, 11f, 16.1f, paint)
    }),
    BUS({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawRoundRect(7f, 6.1f, 15f, 14.8f, 1.6f, 1.6f, paint)
        canvas.drawLine(7.4f, 10.7f, 14.6f, 10.7f, paint)
        canvas.drawLine(8.6f, 14.7f, 8.6f, 16f, paint)
        canvas.drawLine(13.4f, 14.7f, 13.4f, 16f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(9f, 12.6f, 0.7f, paint)
        canvas.drawCircle(13f, 12.6f, 0.7f, paint)
    }),
    DOT({ canvas, paint ->
        paint.style = Paint.Style.FILL
        canvas.drawCircle(11f, 11f, 3.5f, paint)
    }),
    FLAG({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawLine(7.8f, 6.5f, 7.8f, 16f, paint)
        paint.style = Paint.Style.FILL
        canvas.trace(paint, 7.8f, 6.7f, 15.8f, 6.7f, 13.6f, 9.4f, 15.8f, 12.1f, 7.8f, 12.1f)
    }),
    HEART({ canvas, paint ->
        paint.style = Paint.Style.FILL
        val heart = Path().apply {
            moveTo(11f, 16f)
            cubicTo(9.4f, 14.7f, 5.6f, 11.8f, 5.6f, 9.4f)
            cubicTo(5.6f, 6.3f, 9.3f, 5.7f, 11f, 8.4f)
            cubicTo(12.7f, 5.7f, 16.4f, 6.3f, 16.4f, 9.4f)
            cubicTo(16.4f, 11.8f, 12.6f, 14.7f, 11f, 16f)
            close()
        }
        canvas.drawPath(heart, paint)
    }),
    HOME({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.trace(paint, 5.6f, 10.7f, 11f, 6.2f, 16.4f, 10.7f)
        canvas.trace(paint, 7.4f, 10.3f, 7.4f, 15.8f, 14.6f, 15.8f, 14.6f, 10.3f)
        canvas.drawLine(11f, 13.2f, 11f, 15.8f, paint)
    }),
    WORK({ canvas, paint ->
        paint.style = Paint.Style.STROKE
        canvas.drawRoundRect(6f, 8.6f, 16f, 15.9f, 1f, 1f, paint)
        canvas.trace(paint, 9.2f, 8.6f, 9.2f, 6.7f, 12.8f, 6.7f, 12.8f, 8.6f)
        canvas.drawLine(6f, 11.8f, 16f, 11.8f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(10.3f, 11.8f, 11.7f, 13.4f, 0.4f, 0.4f, paint)
    })
}

private fun Canvas.trace(paint: Paint, vararg coordinates: Float) {
    val path = Path().apply {
        moveTo(coordinates[0], coordinates[1])
        for (index in 2 until coordinates.size step 2) {
            lineTo(coordinates[index], coordinates[index + 1])
        }
    }
    drawPath(path, paint)
}

internal fun supersampledMapBitmap(side: Int, draw: (Canvas) -> Unit): Bitmap {
    val pixels = side * MAP_ICON_SUPERSAMPLE
    return Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888).apply {
        density = DisplayMetrics.DENSITY_DEFAULT * MAP_ICON_SUPERSAMPLE
        val canvas = Canvas(this)
        val scale = MAP_ICON_SUPERSAMPLE.toFloat()
        canvas.scale(scale, scale)
        draw(canvas)
    }
}

private const val MAP_ICON_SUPERSAMPLE = 2
