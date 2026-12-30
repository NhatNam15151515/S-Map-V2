@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.map

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.GeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

private const val DASH_ON_PX = 14f
private const val DASH_OFF_PX = 10f
private const val DASH_STROKE_PX = 6f
private const val ARROW_LENGTH_PX = 26f
private const val ARROW_WING_RAD = 0.52f
private const val MIN_ARROW_SEGMENT_PX_SQ = 16f
private const val MIN_ROUTE_POINTS = 2

enum class SMapMiniMapMode {
    SINGLE_PIN,
    MOVED_PIN,
    DIRECTED_SEGMENT,
    POLYLINE
}

@Composable
@Suppress("LongParameterList", "LongMethod")
fun SMapMiniMapCard(
    pmtilesUri: String?,
    primaryPoint: GeoPoint?,
    modifier: Modifier = Modifier,
    secondaryPoint: GeoPoint? = null,
    linePoints: List<GeoPoint> = emptyList(),
    isBridge: Boolean = false,
    mode: SMapMiniMapMode = SMapMiniMapMode.SINGLE_PIN,
    singlePointZoom: Double = MiniMapCameraDefaults.SINGLE_POINT_ZOOM,
    maxFitZoom: Double = MiniMapCameraDefaults.MAX_FIT_ZOOM
) {
    val theme = SMapTheme.colors
    val isDark = SMapTheme.isDarkTheme
    val colors = if (isDark) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
    val routePalette = if (isDark) ColorTokens.routeLineDark else ColorTokens.routeLineLight
    val routeLineTokens = SMapTheme.routeLines
    val spacing = SMapTheme.spacing
    val density = LocalDensity.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var mapSizePx by remember { mutableStateOf(IntSize.Zero) }
    var cameraFrame by remember { mutableIntStateOf(0) }

    val validTiles = pmtilesUri?.takeIf(String::isNotBlank)
    val routeLines = remember(linePoints, isBridge, mode) {
        buildMiniMapRouteLines(linePoints, isBridge, mode)
    }

    val mapView = rememberMiniMapView(context, lifecycleOwner) {
        map = null
        styleReady = false
    }

    LaunchedEffect(mapView, validTiles, isDark, colors) {
        val currentMapView = mapView ?: return@LaunchedEffect
        currentMapView.getMapAsync { readyMap ->
            map = readyMap
            styleReady = false
            disableMiniMapGestures(readyMap)
            readyMap.addOnCameraMoveListener { cameraFrame++ }
            readyMap.addOnCameraIdleListener { cameraFrame++ }
            val styleBuilder = buildMiniMapStyleBuilder(context, validTiles, colors, isDark)
            readyMap.setStyle(styleBuilder) { style ->
                RouteLineLayers.install(style, routePalette, routeLineTokens)
                styleReady = true
            }
        }
    }

    LaunchedEffect(styleReady, routeLines) {
        if (!styleReady) return@LaunchedEffect
        map?.style?.let { RouteLineLayers.update(it, routeLines) }
    }

    LaunchedEffect(
        styleReady,
        mapSizePx,
        linePoints,
        primaryPoint,
        secondaryPoint,
        singlePointZoom,
        maxFitZoom
    ) {
        if (!styleReady) return@LaunchedEffect
        val currentMap = map ?: return@LaunchedEffect
        val desiredPadPx = with(density) { spacing.xl.roundToPx() }
        val target = resolveMiniMapCameraTarget(
            linePoints = linePoints,
            primaryPoint = primaryPoint,
            secondaryPoint = secondaryPoint,
            viewportWidthPx = mapSizePx.width,
            viewportHeightPx = mapSizePx.height,
            desiredPaddingPx = desiredPadPx,
            singlePointZoom = singlePointZoom,
            maxFitZoom = maxFitZoom
        ) ?: return@LaunchedEffect
        applyMiniMapCamera(currentMap, target)
        cameraFrame++
    }

    Box(
        modifier = modifier
            .clip(SMapTheme.radius.card)
            .background(theme.surface)
            .onSizeChanged { mapSizePx = it }
    ) {
        if (mapView != null) {
            AndroidView(
                factory = { mapView },
                modifier = Modifier.fillMaxSize(),
                update = {}
            )
        }
        if (styleReady) {
            MiniMapOverlayContent(
                map = map,
                mode = mode,
                primaryPoint = primaryPoint,
                secondaryPoint = secondaryPoint,
                linePoints = linePoints,
                isBridge = isBridge,
                routeMainColor = if (isBridge) routePalette.bridgeMain else routePalette.main,
                frame = { cameraFrame }
            )
        }
    }
}

private fun buildMiniMapStyleBuilder(
    context: android.content.Context,
    validTiles: String?,
    colors: com.smap.core.designsystem.tokens.SMapColors,
    isDark: Boolean
): Style.Builder = if (validTiles != null) {
    Style.Builder().fromJson(OfflineMapStyle.load(context, validTiles, colors, isDark))
} else {
    Style.Builder().fromUri(if (isDark) OPENFREEMAP_DARK_STYLE_URL else OPENFREEMAP_LIGHT_STYLE_URL)
}

private fun buildMiniMapRouteLines(
    linePoints: List<GeoPoint>,
    isBridge: Boolean,
    mode: SMapMiniMapMode
): List<MapRouteLine> {
    if (linePoints.size < MIN_ROUTE_POINTS || mode == SMapMiniMapMode.MOVED_PIN) return emptyList()
    return listOf(
        MapRouteLine(
            points = linePoints,
            selected = true,
            bridgeHighlights = if (isBridge) listOf(linePoints) else emptyList()
        )
    )
}

@Composable
private fun rememberMiniMapView(
    context: android.content.Context,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onDisposed: () -> Unit
): MapView? {
    var mapView by remember { mutableStateOf<MapView?>(null) }
    DisposableEffect(lifecycleOwner) {
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(true)
        val nativeMapView = MapView(context, options).apply {
            onCreate(Bundle())
            isClickable = false
            isFocusable = false
        }
        mapView = nativeMapView
        val observer = LifecycleEventObserver { _, event ->
            dispatchMapViewLifecycle(nativeMapView, event)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!nativeMapView.isDestroyed) nativeMapView.onDestroy()
            mapView = null
            onDisposed()
        }
    }
    return mapView
}

private fun dispatchMapViewLifecycle(mapView: MapView, event: Lifecycle.Event) {
    when (event) {
        Lifecycle.Event.ON_START -> mapView.onStart()
        Lifecycle.Event.ON_RESUME -> mapView.onResume()
        Lifecycle.Event.ON_PAUSE -> mapView.onPause()
        Lifecycle.Event.ON_STOP -> mapView.onStop()
        Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
        else -> Unit
    }
}

private fun disableMiniMapGestures(map: MapLibreMap) {
    map.uiSettings.apply {
        isScrollGesturesEnabled = false
        isZoomGesturesEnabled = false
        isRotateGesturesEnabled = false
        isTiltGesturesEnabled = false
        isDoubleTapGesturesEnabled = false
        isQuickZoomGesturesEnabled = false
        isCompassEnabled = false
        isAttributionEnabled = false
        isLogoEnabled = false
    }
}

private fun applyMiniMapCamera(map: MapLibreMap, target: MiniMapCameraTarget) {
    when (target) {
        is MiniMapCameraTarget.CenterZoom -> {
            map.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(target.center.lat, target.center.lon),
                    target.zoom
                )
            )
        }
        is MiniMapCameraTarget.FitBounds -> {
            val bounds = LatLngBounds.Builder()
                .includes(target.points.map { LatLng(it.lat, it.lon) })
                .build()
            val pad = target.paddingPx
            val fitCamera = map.getCameraForLatLngBounds(bounds, intArrayOf(pad, pad, pad, pad))
            if (fitCamera != null) {
                val clamped = CameraPosition.Builder(fitCamera)
                    .zoom(clampMiniMapZoom(fitCamera.zoom, target.maxZoom))
                    .build()
                map.moveCamera(CameraUpdateFactory.newCameraPosition(clamped))
            } else {
                map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad))
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun MiniMapOverlayContent(
    map: MapLibreMap?,
    mode: SMapMiniMapMode,
    primaryPoint: GeoPoint?,
    secondaryPoint: GeoPoint?,
    linePoints: List<GeoPoint>,
    isBridge: Boolean,
    routeMainColor: Color,
    frame: () -> Int
) {
    val currentMap = map ?: return
    when (mode) {
        SMapMiniMapMode.SINGLE_PIN -> {
            primaryPoint?.let { MiniMapPin(currentMap, it, ColorTokens.poiPin, frame) }
        }
        SMapMiniMapMode.MOVED_PIN -> {
            MovedPinOverlay(currentMap, primaryPoint, secondaryPoint, frame)
        }
        SMapMiniMapMode.DIRECTED_SEGMENT -> {
            val start = linePoints.firstOrNull() ?: primaryPoint
            val end = resolveSegmentEnd(linePoints, secondaryPoint)
            if (start != null && end != null) {
                SegmentDirectionOverlay(currentMap, start, end, linePoints, routeMainColor, isBridge, frame)
            } else {
                start?.let { MiniMapPin(currentMap, it, routeMainColor, frame) }
            }
        }
        SMapMiniMapMode.POLYLINE -> {
            PolylineEndpointsOverlay(currentMap, primaryPoint, secondaryPoint, linePoints, frame)
        }
    }
}

private fun resolveSegmentEnd(
    linePoints: List<GeoPoint>,
    secondaryPoint: GeoPoint?
): GeoPoint? = linePoints.lastOrNull()?.takeIf { linePoints.size >= MIN_ROUTE_POINTS } ?: secondaryPoint

@Composable
private fun MovedPinOverlay(
    map: MapLibreMap,
    primaryPoint: GeoPoint?,
    secondaryPoint: GeoPoint?,
    frame: () -> Int
) {
    val mutedColor = SMapTheme.colors.mutedContent
    if (secondaryPoint != null && primaryPoint != null) {
        DashedShiftLine(map, secondaryPoint, primaryPoint, mutedColor, frame)
        MiniMapPin(map, secondaryPoint, mutedColor, frame)
        MiniMapPin(map, primaryPoint, ColorTokens.poiPin, frame)
    } else {
        primaryPoint?.let { MiniMapPin(map, it, ColorTokens.poiPin, frame) }
    }
}

@Composable
private fun PolylineEndpointsOverlay(
    map: MapLibreMap,
    primaryPoint: GeoPoint?,
    secondaryPoint: GeoPoint?,
    linePoints: List<GeoPoint>,
    frame: () -> Int
) {
    val spacing = SMapTheme.spacing
    val haloAlpha = SMapTheme.glass.edgeDepthAlpha
    val start = linePoints.firstOrNull() ?: primaryPoint
    val end = resolveSegmentEnd(linePoints, secondaryPoint)
    start?.let { point ->
        Canvas(Modifier.fillMaxSize()) {
            frame()
            val pixel = map.projection.toScreenLocation(LatLng(point.lat, point.lon))
            val center = Offset(pixel.x, pixel.y)
            drawCircle(ColorTokens.locationDot.copy(alpha = haloAlpha), spacing.lg.toPx(), center)
            drawCircle(ColorTokens.light.rimHighlight, spacing.xs.toPx(), center)
            drawCircle(ColorTokens.locationDot, spacing.xxs.toPx(), center)
        }
    }
    end?.let { MiniMapPin(map, it, ColorTokens.poiPin, frame) }
}

@Composable
private fun MiniMapPin(
    map: MapLibreMap,
    point: GeoPoint,
    tint: Color,
    frame: () -> Int
) {
    val pinSize = SMapTheme.spacing.xxl
    Icon(
        imageVector = Icons.Default.LocationOn,
        contentDescription = stringResource(R.string.map_selected_point),
        tint = tint,
        modifier = Modifier
            .offset {
                frame()
                val pixel = map.projection.toScreenLocation(LatLng(point.lat, point.lon))
                IntOffset(pixel.x.toInt() - pinSize.roundToPx() / 2, pixel.y.toInt() - pinSize.roundToPx())
            }
            .size(pinSize)
    )
}

@Composable
private fun DashedShiftLine(
    map: MapLibreMap,
    from: GeoPoint,
    to: GeoPoint,
    color: Color,
    frame: () -> Int
) {
    Canvas(Modifier.fillMaxSize()) {
        frame()
        val p1 = map.projection.toScreenLocation(LatLng(from.lat, from.lon))
        val p2 = map.projection.toScreenLocation(LatLng(to.lat, to.lon))
        drawLine(
            color = color,
            start = Offset(p1.x, p1.y),
            end = Offset(p2.x, p2.y),
            strokeWidth = DASH_STROKE_PX,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH_ON_PX, DASH_OFF_PX))
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun SegmentDirectionOverlay(
    map: MapLibreMap,
    start: GeoPoint,
    end: GeoPoint,
    linePoints: List<GeoPoint>,
    color: Color,
    isBridge: Boolean,
    frame: () -> Int
) {
    val dotOuter = SMapTheme.spacing.xs
    val dotInner = SMapTheme.spacing.xxs
    Canvas(Modifier.fillMaxSize()) {
        frame()
        val pStart = map.projection.toScreenLocation(LatLng(start.lat, start.lon))
        val pEnd = map.projection.toScreenLocation(LatLng(end.lat, end.lon))
        val startOffset = Offset(pStart.x, pStart.y)
        val endOffset = Offset(pEnd.x, pEnd.y)
        drawCircle(ColorTokens.light.rimHighlight, dotOuter.toPx(), startOffset)
        drawCircle(color, dotInner.toPx(), startOffset)

        val tailOffset = resolveArrowTailOffset(map, linePoints, startOffset, endOffset)
        val dx = endOffset.x - tailOffset.x
        val dy = endOffset.y - tailOffset.y
        if (dx * dx + dy * dy > 1f) {
            val angle = atan2(dy, dx)
            val leftWing = Offset(
                x = endOffset.x - ARROW_LENGTH_PX * cos(angle - ARROW_WING_RAD),
                y = endOffset.y - ARROW_LENGTH_PX * sin(angle - ARROW_WING_RAD)
            )
            val rightWing = Offset(
                x = endOffset.x - ARROW_LENGTH_PX * cos(angle + ARROW_WING_RAD),
                y = endOffset.y - ARROW_LENGTH_PX * sin(angle + ARROW_WING_RAD)
            )
            val arrowPath = Path().apply {
                moveTo(endOffset.x, endOffset.y)
                lineTo(leftWing.x, leftWing.y)
                lineTo(rightWing.x, rightWing.y)
                close()
            }
            drawPath(path = arrowPath, color = if (isBridge) color else ColorTokens.poiPin)
        }
    }
}

private fun resolveArrowTailOffset(
    map: MapLibreMap,
    linePoints: List<GeoPoint>,
    startOffset: Offset,
    endOffset: Offset
): Offset {
    for (index in linePoints.lastIndex - 1 downTo 0) {
        val candidate = linePoints[index]
        val projected = map.projection.toScreenLocation(LatLng(candidate.lat, candidate.lon))
        val dx = endOffset.x - projected.x
        val dy = endOffset.y - projected.y
        if (dx * dx + dy * dy >= MIN_ARROW_SEGMENT_PX_SQ) {
            return Offset(projected.x, projected.y)
        }
    }
    return startOffset
}
