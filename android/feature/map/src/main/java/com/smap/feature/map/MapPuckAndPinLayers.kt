package com.smap.feature.map

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.toArgb
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.GeoPoint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

internal object MapPuckAndPinLayers {
    fun install(style: Style, primaryColor: Int, surfaceColor: Int) {
        listOf(PUCK_SOURCE_ID, STOPS_SOURCE_ID, DESTINATION_SOURCE_ID).forEach { id ->
            if (style.getSource(id) == null) {
                style.addSource(GeoJsonSource(id, FeatureCollection.fromFeatures(emptyList())))
            }
        }
        if (style.getImage(PUCK_CONE_IMAGE_ID) == null) style.addImage(PUCK_CONE_IMAGE_ID, coneBitmap())
        if (style.getImage(DESTINATION_PIN_IMAGE_ID) == null) {
            style.addImage(DESTINATION_PIN_IMAGE_ID, destinationBitmap())
        }
        stopImage(style, 0, primaryColor, surfaceColor)
        val layers = listOf(
            symbolLayer(STOPS_LAYER_ID, STOPS_SOURCE_ID, Property.ICON_ANCHOR_CENTER).withProperties(
                PropertyFactory.iconImage(Expression.get(IMAGE_PROPERTY))
            ),
            symbolLayer(DESTINATION_LAYER_ID, DESTINATION_SOURCE_ID, Property.ICON_ANCHOR_BOTTOM).withProperties(
                PropertyFactory.iconImage(DESTINATION_PIN_IMAGE_ID),
                PropertyFactory.iconSize(1f / PIN_SUPERSAMPLE),
                // Offsets are scaled by iconSize, just like the bitmap's shadow padding.
                PropertyFactory.iconOffset(arrayOf(0f, (PIN_HEIGHT - PIN_TIP) * PIN_SUPERSAMPLE))
            ),
            symbolLayer(PUCK_CONE_LAYER_ID, PUCK_SOURCE_ID, Property.ICON_ANCHOR_CENTER).withProperties(
                PropertyFactory.iconImage(PUCK_CONE_IMAGE_ID),
                PropertyFactory.iconRotate(Expression.get(BEARING_PROPERTY)),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP)
            ).withFilter(Expression.has(BEARING_PROPERTY)),
            circleLayer(
                PUCK_HALO_LAYER_ID,
                ColorTokens.locationDot.copy(alpha = HALO_ALPHA).toArgb(),
                HALO_RADIUS
            ),
            circleLayer(PUCK_RIM_LAYER_ID, ColorTokens.light.rimHighlight.toArgb(), RIM_RADIUS),
            circleLayer(PUCK_DOT_LAYER_ID, ColorTokens.locationDot.toArgb(), DOT_RADIUS)
        )
        // Append above the base style and route lines; the puck remains above the pins.
        layers.forEach { if (style.getLayer(it.id) == null) style.addLayer(it) }
    }

    fun updatePuck(style: Style, point: GeoPoint?, bearingDegrees: Double?) {
        val features = listOfNotNull(
            point?.let {
                Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)).apply {
                    if (bearingDegrees?.isFinite() == true) addNumberProperty(BEARING_PROPERTY, bearingDegrees)
                }
            }
        )
        style.getSourceAs<GeoJsonSource>(PUCK_SOURCE_ID)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    @Suppress("LongParameterList")
    fun updatePins(
        style: Style,
        showPins: Boolean,
        stops: List<GeoPoint>,
        destination: GeoPoint?,
        primaryColor: Int,
        surfaceColor: Int
    ) {
        val stopFeatures = if (showPins) {
            stops.mapIndexed { index, point ->
                Feature.fromGeometry(Point.fromLngLat(point.lon, point.lat)).apply {
                    addStringProperty(IMAGE_PROPERTY, stopImage(style, index + 1, primaryColor, surfaceColor))
                }
            }
        } else {
            emptyList()
        }
        val destinationFeatures = listOfNotNull(
            destination?.takeIf { showPins }?.let {
                Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat))
            }
        )
        style.getSourceAs<GeoJsonSource>(STOPS_SOURCE_ID)?.setGeoJson(FeatureCollection.fromFeatures(stopFeatures))
        style.getSourceAs<GeoJsonSource>(DESTINATION_SOURCE_ID)
            ?.setGeoJson(FeatureCollection.fromFeatures(destinationFeatures))
    }

    private fun symbolLayer(
        id: String,
        source: String,
        anchor: String
    ): SymbolLayer = SymbolLayer(id, source).withProperties(
        PropertyFactory.iconAnchor(anchor),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true)
    )

    private fun circleLayer(
        id: String,
        color: Int,
        radius: Float
    ): CircleLayer = CircleLayer(id, PUCK_SOURCE_ID).withProperties(
        PropertyFactory.circleColor(color),
        PropertyFactory.circleRadius(radius),
        PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP)
    )

    private fun stopImage(style: Style, number: Int, primaryColor: Int, surfaceColor: Int): String {
        val label = number.takeIf { it in 1..MAX_STOP_NUMBER }?.toString().orEmpty()
        val id = if (label.isEmpty()) STOP_PIN_IMAGE_ID else "smap-stop-pin-$label"
        if (style.getImage(id) == null) {
            style.addImage(
                id,
                bitmap(STOP_SIDE) { canvas, paint ->
                    val center = STOP_SIDE / 2f
                    paint.color = surfaceColor
                    canvas.drawCircle(center, center, STOP_OUTER_RADIUS, paint)
                    paint.color = primaryColor
                    canvas.drawCircle(center, center, STOP_RING_RADIUS, paint)
                    paint.color = Color.WHITE
                    canvas.drawCircle(center, center, STOP_INNER_RADIUS, paint)
                    paint.color = primaryColor
                    paint.textSize = STOP_TEXT_SIZE
                    paint.textAlign = Paint.Align.CENTER
                    paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    val baseline = center - (paint.ascent() + paint.descent()) / 2f
                    canvas.drawText(label, center, baseline, paint)
                }
            )
        }
        return id
    }

    private fun coneBitmap(): Bitmap = bitmap(CONE_SIDE) { canvas, paint ->
        paint.color = ColorTokens.locationDot.copy(alpha = CONE_ALPHA).toArgb()
        canvas.drawArc(
            CONE_INSET,
            CONE_INSET,
            CONE_SIDE - CONE_INSET,
            CONE_SIDE - CONE_INSET,
            -NORTH_DEGREES - CONE_SWEEP / 2f,
            CONE_SWEEP,
            true,
            paint
        )
    }

    @Suppress("MagicNumber") // Vector control points follow the LocationOn teardrop silhouette.
    private fun destinationBitmap(): Bitmap = Bitmap.createBitmap(
        (PIN_WIDTH * PIN_SUPERSAMPLE).toInt(),
        (PIN_HEIGHT * PIN_SUPERSAMPLE).toInt(),
        Bitmap.Config.ARGB_8888
    ).apply {
        // Explicit 1x image density: iconSize alone handles the 2x supersampling.
        density = DisplayMetrics.DENSITY_DEFAULT
        val canvas = Canvas(this)
        canvas.scale(PIN_SUPERSAMPLE, PIN_SUPERSAMPLE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ColorTokens.light.shadow.copy(alpha = PIN_SHADOW_ALPHA).toArgb()
        paint.maskFilter = BlurMaskFilter(PIN_SHADOW_BLUR, BlurMaskFilter.Blur.NORMAL)
        canvas.drawOval(11f, PIN_TIP - 1f, 25f, PIN_TIP + 2f, paint)
        paint.maskFilter = null
        val teardrop = Path().apply {
            moveTo(PIN_CENTER, PIN_TIP)
            cubicTo(PIN_CENTER, PIN_TIP, 5f, 25.6f, 5f, PIN_DOT_Y)
            cubicTo(5f, 8.82f, 10.82f, 3f, PIN_CENTER, 3f)
            cubicTo(25.18f, 3f, 31f, 8.82f, 31f, PIN_DOT_Y)
            cubicTo(31f, 25.6f, PIN_CENTER, PIN_TIP, PIN_CENTER, PIN_TIP)
            close()
        }
        paint.color = ColorTokens.poiPin.toArgb()
        canvas.drawPath(teardrop, paint)
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = PIN_OUTLINE_WIDTH
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(teardrop, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(PIN_CENTER, PIN_DOT_Y, PIN_DOT_RADIUS, paint)
    }

    private fun bitmap(
        side: Int,
        draw: (Canvas, Paint) -> Unit
    ): Bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).apply {
        density = DisplayMetrics.DENSITY_XXXHIGH
        draw(Canvas(this), Paint(Paint.ANTI_ALIAS_FLAG))
    }

    private const val PUCK_CONE_IMAGE_ID = "smap-puck-cone-icon"
    private const val DESTINATION_PIN_IMAGE_ID = "smap-destination-pin-icon"
    private const val STOP_PIN_IMAGE_ID = "smap-stop-pin-icon"
    private const val PUCK_SOURCE_ID = "smap-location-puck-source"
    private const val STOPS_SOURCE_ID = "smap-route-stops-source"
    private const val DESTINATION_SOURCE_ID = "smap-route-destination-source"
    private const val STOPS_LAYER_ID = "smap-route-stops-layer"
    private const val DESTINATION_LAYER_ID = "smap-route-destination-layer"
    private const val PUCK_CONE_LAYER_ID = "smap-location-puck-cone"
    private const val PUCK_HALO_LAYER_ID = "smap-location-puck-halo"
    private const val PUCK_RIM_LAYER_ID = "smap-location-puck-rim"
    private const val PUCK_DOT_LAYER_ID = "smap-location-puck-dot"
    private const val IMAGE_PROPERTY = "image"
    private const val BEARING_PROPERTY = "bearing"
    private const val MAX_STOP_NUMBER = 9
    private const val HALO_ALPHA = 0.20f
    private const val HALO_RADIUS = 18f
    private const val RIM_RADIUS = 8.5f
    private const val DOT_RADIUS = 6f
    private const val STOP_SIDE = 96
    private const val STOP_OUTER_RADIUS = 47f
    private const val STOP_RING_RADIUS = 44f
    private const val STOP_INNER_RADIUS = 36f
    private const val STOP_TEXT_SIZE = 52f
    private const val CONE_SIDE = 256
    private const val CONE_INSET = 4f
    private const val CONE_ALPHA = 0.28f
    private const val CONE_SWEEP = 68f
    private const val NORTH_DEGREES = 90f
    private const val PIN_SUPERSAMPLE = 2f
    private const val PIN_WIDTH = 36f
    private const val PIN_HEIGHT = 44f
    private const val PIN_CENTER = 18f
    private const val PIN_TIP = 40f
    private const val PIN_DOT_Y = 16f
    private const val PIN_DOT_RADIUS = 4.5f
    private const val PIN_OUTLINE_WIDTH = 1f
    private const val PIN_SHADOW_ALPHA = 0.24f
    private const val PIN_SHADOW_BLUR = 1.2f
}
