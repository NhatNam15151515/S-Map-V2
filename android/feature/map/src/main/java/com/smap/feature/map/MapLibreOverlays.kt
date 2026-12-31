@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.map

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.theme.SMapThemePreset
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.MapThemeSurfacePalettes
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoPoint
import dev.chrisbanes.haze.HazeState
import java.util.Locale
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.PropertyFactory

@Composable
@Suppress("CyclomaticComplexMethod")
internal fun MapLibreComposition.MapPins() {
    val showSketchMarkers = (updated.drawing || uiState.replay) && uiState.sketch.isNotEmpty()
    if (camera.styleReady && showSketchMarkers) {
        val drawFrame = { camera.cameraFrame }
        uiState.sketch.forEachIndexed { index, point ->
            Box(
                Modifier.offset {
                    drawFrame()
                    val pixel = camera.map?.projection?.toScreenLocation(LatLng(point.lat, point.lon))
                    val radius = spacing.md.roundToPx()
                    IntOffset((pixel?.x?.toInt() ?: 0) - radius, (pixel?.y?.toInt() ?: 0) - radius)
                }.size(spacing.md * 2).background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.map_point_index, index + 1), color = colors.surface)
            }
        }
    }
}

internal fun relativePuckBearing(bearing: Double, cameraBearing: Double): Float {
    val circle = NavigationConfig.FULL_CIRCLE_DEGREES
    return (((bearing - cameraBearing) % circle + circle) % circle).toFloat()
}

@Composable
internal fun MapLibreComposition.MapControls(
    modifier: Modifier,
    hazeState: HazeState?,
    onLocationClick: () -> Unit,
    compact: Boolean = false
) {
    Column(
        modifier = modifier.padding(end = spacing.md, top = spacing.md, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LocationAndZoomControls(hazeState, onLocationClick)
        if (!compact) {
            StyleAndCompassControls(hazeState)
            PlaceControls(hazeState)
        }
    }
}

@Composable
internal fun MapLibreComposition.LocationAndZoomControls(hazeState: HazeState?, onLocationClick: () -> Unit) {
    LiquidGlassIconButton(
        onClick = onLocationClick,
        contentDescription = stringResource(R.string.map_recenter),
        icon = Icons.Default.MyLocation,
        hazeState = hazeState
    )
    LiquidGlassIconButton(
        onClick = {
            if (!uiState.isNavigating) camera.isFollowingUser = false
            camera.map?.animateCamera(CameraUpdateFactory.zoomIn(), motion.quickMillis)
        },
        contentDescription = stringResource(R.string.map_zoom_in),
        icon = Icons.Default.Add,
        hazeState = hazeState,
        enabled = camera.styleReady
    )
    LiquidGlassIconButton(
        onClick = {
            if (!uiState.isNavigating) camera.isFollowingUser = false
            camera.map?.animateCamera(CameraUpdateFactory.zoomOut(), motion.quickMillis)
        },
        contentDescription = stringResource(R.string.map_zoom_out),
        icon = Icons.Default.Remove,
        hazeState = hazeState,
        enabled = camera.styleReady
    )
}

@Composable
internal fun MapLibreComposition.StyleAndCompassControls(hazeState: HazeState?) {
    LiquidGlassIconButton(
        onClick = {
            val next = !camera.isDarkMap
            camera.isDarkMap = next
            callbacks.onDarkMapChanged(next)
        },
        contentDescription = stringResource(R.string.map_toggle_style),
        icon = Icons.Default.Layers,
        hazeState = hazeState,
        enabled = camera.styleReady
    )
    LiquidGlassIconButton(
        onClick = {
            val current = camera.map ?: return@LiquidGlassIconButton
            if (!uiState.isNavigating) camera.isFollowingUser = false
            val currentCamera = current.cameraPosition
            camera.isHeadingUp = !camera.isHeadingUp
            current.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder(currentCamera)
                        .bearing(
                            if (camera.isHeadingUp) uiState.headingDegrees ?: camera.cameraBearing.toDouble() else 0.0
                        )
                        .tilt(if (camera.isHeadingUp) MapCameraDefaults.NAVIGATION_TILT else 0.0)
                        .build()
                ),
                motion.mapCameraMillis
            )
        },
        contentDescription = stringResource(R.string.map_compass),
        icon = Icons.Default.Explore,
        modifier = Modifier.graphicsLayer { rotationZ = -camera.cameraBearing },
        hazeState = hazeState,
        enabled = camera.styleReady
    )
}

@Composable
internal fun MapLibreComposition.PlaceControls(hazeState: HazeState?) {
    LiquidGlassIconButton(
        onClick = {
            val target = camera.map?.cameraPosition?.target
            val point = target?.let { GeoPoint(it.latitude, it.longitude) } ?: uiState.location
            point?.let(callbacks.onAddPlace)
        },
        contentDescription = stringResource(R.string.map_add_place),
        icon = Icons.Default.AddLocationAlt,
        hazeState = hazeState,
        enabled = (camera.styleReady || uiState.location != null) && !updated.drawing
    )
    if (uiState.isNavigating) {
        LiquidGlassIconButton(
            onClick = callbacks.onActiveNavSearch,
            contentDescription = stringResource(R.string.map_add_stop_search),
            icon = Icons.Default.Search,
            hazeState = hazeState
        )
    }
}

@Composable
internal fun MapLibreComposition.RouteLineEffect() {
    LaunchedEffect(camera.styleReady, renderedRouteLines) {
        if (!camera.styleReady) return@LaunchedEffect
        camera.map?.style?.let { RouteLineLayers.update(it, renderedRouteLines) }
    }
}

internal data class MapStyleThemeConfig(
    val preset: SMapThemePreset = SMapThemePreset.DEFAULT,
    val tintMapWithTheme: Boolean = false
)

internal object OfflineMapStyle {
    fun load(
        context: Context,
        pmtilesUri: String,
        colors: SMapColors,
        isDark: Boolean,
        theme: MapStyleThemeConfig = MapStyleThemeConfig()
    ): String = build(
        template = context.assets.open(if (isDark) DARK_STYLE_ASSET else LIGHT_STYLE_ASSET)
            .bufferedReader()
            .use { it.readText() },
        pmtilesUri = pmtilesUri,
        colors = colors,
        isDark = isDark,
        theme = theme
    )

    fun build(
        template: String,
        pmtilesUri: String,
        colors: SMapColors,
        isDark: Boolean,
        theme: MapStyleThemeConfig = MapStyleThemeConfig()
    ): String {
        val root = JSONObject(template)
        root.put("name", if (isDark) DARK_STYLE_NAME else LIGHT_STYLE_NAME)
        val hasLocalGlyphs = root.optString("glyphs").startsWith(ASSET_SCHEME_PREFIX)
        if (!hasLocalGlyphs) root.remove("glyphs")
        root.remove("font-faces")

        val source = root.getJSONObject("sources").getJSONObject(OFFLINE_SOURCE_ID)
        if (pmtilesUri.startsWith(HTTP_SCHEME_PREFIX) || pmtilesUri.startsWith(HTTPS_SCHEME_PREFIX)) {
            source.put("url", pmtilesUri)
            source.remove("bounds")
        } else {
            source.put("url", PMTILES_PROTOCOL_PREFIX + pmtilesUri)
        }

        filterOfflineLayers(root, hasLocalGlyphs)

        val replacements = styleReplacements(colors, isDark, theme.preset, theme.tintMapWithTheme)

        var json = root.toString()
        replacements.forEach { (token, value) -> json = json.replace(token, value) }
        json = json.replace(QUOTED_ROAD_CASING_OPACITY, ROAD_CASING_OPACITY)
            .replace(QUOTED_ROAD_SURFACE_OPACITY, ROAD_SURFACE_OPACITY)
        return json
    }

    private fun styleReplacements(
        colors: SMapColors,
        isDark: Boolean,
        themePreset: SMapThemePreset,
        tintMapWithTheme: Boolean
    ): Map<String, String> {
        val themed = MapThemeSurfacePalettes.resolve(themePreset, isDark, tintMapWithTheme)
        if (themed != null) {
            return themedStyleReplacements(themed)
        }
        val buildings = if (isDark) ColorTokens.buildingFootprintDark else ColorTokens.buildingFootprintLight
        return mapOf(
            "__MAP_BACKGROUND__" to if (isDark) DARK_MAP_BACKGROUND else colors.surface,
            "__LAND_WOOD__" to colors.glassSurface,
            "__LAND_GRASS__" to colors.glassFallback,
            "__LAND_SCRUB__" to colors.glassSurface,
            "__LAND_WETLAND__" to colors.glassFallback,
            "__LAND_DEFAULT__" to if (isDark) DARK_MAP_BACKGROUND else colors.surface,
            "__LAND_RESIDENTIAL__" to colors.glassFallback,
            "__LAND_COMMERCIAL__" to colors.glassSurface,
            "__LAND_INDUSTRIAL__" to colors.glassFallback,
            "__LAND_CEMETERY__" to colors.glassSurface,
            "__LAND_MILITARY__" to colors.glassFallback,
            "__LANDUSE_DEFAULT__" to colors.glassSurface,
            "__PARK_FILL__" to colors.glassSurface,
            "__PARK_OUTLINE__" to colors.mutedContent,
            "__WATER_FILL__" to colors.primary,
            "__WATER_OUTLINE__" to colors.primary,
            "__WATERWAY_LINE__" to colors.primary,
            "__BOUNDARY_LINE__" to colors.mutedContent,
            "__AEROWAY_FILL__" to colors.glassSurface,
            "__AEROWAY_LINE__" to colors.mutedContent,
            "__BUILDING_FILL__" to buildings.fill,
            "__BUILDING_OUTLINE__" to buildings.outline,
            "__ROAD_CASING__" to if (isDark) DARK_ROAD_CASING else LIGHT_ROAD_CASING,
            "__ROAD_SURFACE__" to if (isDark) DARK_ROAD_SURFACE else LIGHT_ROAD_SURFACE,
            "__ROAD_SURFACE_PRIMARY__" to if (isDark) DARK_ROAD_SURFACE_PRIMARY else LIGHT_ROAD_SURFACE,
            "__ROAD_SURFACE_MAJOR__" to if (isDark) DARK_ROAD_SURFACE_MAJOR else LIGHT_ROAD_SURFACE,
            "__LABEL_PRIMARY__" to colors.content,
            "__LABEL_SECONDARY__" to colors.mutedContent,
            "__LABEL_WATER__" to colors.content,
            "__LABEL_HALO__" to colors.surface,
            "__PLACE_DOT__" to colors.primary,
            "__PLACE_STROKE__" to colors.surface,
            "__HOUSE_NUMBER_DOT__" to colors.content
        ).mapValues { (_, color) -> color.toStyleHex() }
    }

    private fun themedStyleReplacements(
        palette: com.smap.core.designsystem.tokens.MapSurfacePalette
    ): Map<String, String> = mapOf(
        "__MAP_BACKGROUND__" to palette.background,
        "__LAND_WOOD__" to palette.landWood,
        "__LAND_GRASS__" to palette.landGrass,
        "__LAND_SCRUB__" to palette.landWood,
        "__LAND_WETLAND__" to palette.landGrass,
        "__LAND_DEFAULT__" to palette.background,
        "__LAND_RESIDENTIAL__" to palette.landResidential,
        "__LAND_COMMERCIAL__" to palette.landCommercial,
        "__LAND_INDUSTRIAL__" to palette.landResidential,
        "__LAND_CEMETERY__" to palette.landGrass,
        "__LAND_MILITARY__" to palette.landResidential,
        "__LANDUSE_DEFAULT__" to palette.landResidential,
        "__PARK_FILL__" to palette.parkFill,
        "__PARK_OUTLINE__" to palette.parkOutline,
        "__WATER_FILL__" to palette.water,
        "__WATER_OUTLINE__" to palette.water,
        "__WATERWAY_LINE__" to palette.water,
        "__BOUNDARY_LINE__" to palette.labelSecondary,
        "__AEROWAY_FILL__" to palette.landCommercial,
        "__AEROWAY_LINE__" to palette.labelSecondary,
        "__BUILDING_FILL__" to palette.buildingFill,
        "__BUILDING_OUTLINE__" to palette.buildingOutline,
        "__ROAD_CASING__" to palette.roadCasing,
        "__ROAD_SURFACE__" to palette.roadSurface,
        "__ROAD_SURFACE_PRIMARY__" to palette.roadSurfacePrimary,
        "__ROAD_SURFACE_MAJOR__" to palette.roadSurfaceMajor,
        "__LABEL_PRIMARY__" to palette.labelPrimary,
        "__LABEL_SECONDARY__" to palette.labelSecondary,
        "__LABEL_WATER__" to palette.labelPrimary,
        "__LABEL_HALO__" to palette.labelHalo,
        "__PLACE_DOT__" to palette.placeDot,
        "__PLACE_STROKE__" to palette.labelHalo,
        "__HOUSE_NUMBER_DOT__" to palette.labelSecondary
    ).mapValues { (_, color) -> color.toStyleHex() }

    private fun filterOfflineLayers(root: JSONObject, hasLocalGlyphs: Boolean) {
        val layers = root.getJSONArray("layers")
        for (index in layers.length() - 1 downTo 0) {
            val layer = layers.getJSONObject(index)
            val needsGlyphs = layer.optString("type") == SYMBOL_LAYER_TYPE &&
                layer.optJSONObject("layout")?.has("text-field") == true
            if (!hasLocalGlyphs && needsGlyphs) {
                val layout = layer.getJSONObject("layout")
                val id = layer.optString("id")
                if (id == BASE_POI_LAYER_ID || id == BASE_POI_MAJOR_LAYER_ID) {
                    layout.remove("text-field")
                } else {
                    layers.remove(index)
                }
            }
        }
    }

    private fun Color.toStyleHex(): String = String.format(
        Locale.ROOT,
        HEX_COLOR_FORMAT,
        toArgb() and RGB_CHANNEL_MASK
    )

    private val LIGHT_ROAD_SURFACE = Color(0xFFFFFFFF)
    private val LIGHT_ROAD_CASING = Color(0xFF94A3B8)
    private val DARK_MAP_BACKGROUND = Color(0xFF0F1620)
    private val DARK_ROAD_SURFACE = Color(0xFF2F3E52)
    private val DARK_ROAD_SURFACE_PRIMARY = Color(0xFF3E5169)
    private val DARK_ROAD_SURFACE_MAJOR = Color(0xFF4B617D)
    private val DARK_ROAD_CASING = Color(0xFF1A2330)

    private const val DARK_STYLE_ASSET = "map/dark-style.json"
    private const val LIGHT_STYLE_ASSET = "map/light-style.json"
    private const val OFFLINE_SOURCE_ID = "smap-vietnam"
    private const val ASSET_SCHEME_PREFIX = "asset://"
    private const val PMTILES_PROTOCOL_PREFIX = "pmtiles://"
    private const val HTTP_SCHEME_PREFIX = "http://"
    private const val HTTPS_SCHEME_PREFIX = "https://"
    private const val SYMBOL_LAYER_TYPE = "symbol"
    private const val DARK_STYLE_NAME = "S-Map Offline Dark"
    private const val LIGHT_STYLE_NAME = "S-Map Offline Light"
    private const val QUOTED_ROAD_CASING_OPACITY = "\"__ROAD_CASING_OPACITY__\""
    private const val QUOTED_ROAD_SURFACE_OPACITY = "\"__ROAD_SURFACE_OPACITY__\""
    private const val ROAD_CASING_OPACITY = "0.92"
    private const val ROAD_SURFACE_OPACITY = "1.0"
    private const val HEX_COLOR_FORMAT = "#%06X"
    private const val RGB_CHANNEL_MASK = 0xFFFFFF
}

internal fun installBaseMapOnewayArrowIcon(style: Style, isDark: Boolean) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    // The positive X axis follows the line; reverse oneway features rotate the icon by 180 degrees.
    val path = Path().apply {
        moveTo(BaseMapArrow.TAIL, BaseMapArrow.CENTER)
        lineTo(BaseMapArrow.TIP, BaseMapArrow.CENTER)
        moveTo(BaseMapArrow.HEAD, BaseMapArrow.TOP)
        lineTo(BaseMapArrow.TIP, BaseMapArrow.CENTER)
        lineTo(BaseMapArrow.HEAD, BaseMapArrow.BOTTOM)
    }
    val halo = if (isDark) ColorTokens.mapArrowHaloDark else ColorTokens.mapArrowHaloLight
    val ink = if (isDark) ColorTokens.mapOverlayDark.content else ColorTokens.mapOverlayLight.mutedContent
    val bitmap = supersampledMapBitmap(BaseMapArrow.SIDE) { canvas ->
        paint.color = halo.toArgb()
        paint.strokeWidth = BaseMapArrow.HALO_STROKE
        canvas.drawPath(path, paint)
        paint.color = ink.toArgb()
        paint.strokeWidth = BaseMapArrow.STROKE
        canvas.drawPath(path, paint)
    }
    style.addImage("smap-road-oneway-arrow-icon", bitmap)
}

private object BaseMapArrow {
    const val SIDE = 32
    const val STROKE = 2.8f
    const val HALO_STROKE = 4.8f
    const val TAIL = 5f
    const val TIP = 27f
    const val HEAD = 19f
    const val CENTER = 16f
    const val TOP = 9.5f
    const val BOTTOM = 22.5f
}

internal fun applyOnlineBuildingStyle(style: Style, isDark: Boolean) {
    val buildings = if (isDark) ColorTokens.buildingFootprintDark else ColorTokens.buildingFootprintLight
    style.getLayerAs<FillLayer>(OPENFREEMAP_BUILDING_LAYER)?.setProperties(
        PropertyFactory.fillColor(buildings.fill.toArgb()),
        PropertyFactory.fillOutlineColor(buildings.outline.toArgb())
    )
}

private const val OPENFREEMAP_BUILDING_LAYER = "building"

internal const val OPENFREEMAP_LIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
internal const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

@Preview(name = "Map overlay light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun MapOverlayLightPreview() {
    MapOverlayPreview(isDark = false)
}

@Preview(name = "Map overlay dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun MapOverlayDarkPreview() {
    MapOverlayPreview(isDark = true)
}

@Composable
private fun MapOverlayPreview(isDark: Boolean) {
    SMapTheme(darkTheme = isDark, mapOverlay = true) {
        val colors = SMapTheme.colors
        val spacing = SMapTheme.spacing
        val glass = SMapTheme.glass
        Box(Modifier.fillMaxSize().background(colors.surface)) {
            Canvas(Modifier.fillMaxSize()) {
                drawLine(
                    color = colors.glassSurface,
                    start = Offset.Zero,
                    end = Offset(size.width, size.height * MapPreviewGeometry.ROAD_END_Y_RATIO),
                    strokeWidth = spacing.xl.toPx()
                )
                drawLine(
                    color = colors.mutedContent.copy(alpha = glass.specularBottomRightAlpha),
                    start = Offset(size.width * MapPreviewGeometry.CROSSING_START_X_RATIO, size.height),
                    end = Offset(size.width * MapPreviewGeometry.CROSSING_END_X_RATIO, 0f),
                    strokeWidth = spacing.sm.toPx()
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LiquidGlassIconButton({}, stringResource(R.string.map_recenter), Icons.Default.MyLocation)
                LiquidGlassIconButton({}, stringResource(R.string.map_zoom_in), Icons.Default.Add)
                LiquidGlassIconButton({}, stringResource(R.string.map_zoom_out), Icons.Default.Remove)
                LiquidGlassIconButton({}, stringResource(R.string.map_toggle_style), Icons.Default.Layers)
                LiquidGlassIconButton({}, stringResource(R.string.map_compass), Icons.Default.Explore)
                LiquidGlassIconButton({}, stringResource(R.string.map_add_place), Icons.Default.AddLocationAlt)
            }
        }
    }
}

private object MapPreviewGeometry {
    const val ROAD_END_Y_RATIO = 0.74f
    const val CROSSING_START_X_RATIO = 0.12f
    const val CROSSING_END_X_RATIO = 0.83f
}
