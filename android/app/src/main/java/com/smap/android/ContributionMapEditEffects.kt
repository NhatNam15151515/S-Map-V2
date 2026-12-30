@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.SegmentBearingCalculator
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.contribution.resolvePrimaryStreetName
import com.smap.feature.contribution.resolveRoadAddressLabel
import com.smap.feature.routing.RouteDrawingViewModel
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val RAW_COORD_REGEX = Regex("^-?\\d+\\.\\d+,\\s*-?\\d+\\.\\d+$")
private val STREET_PREFIX_REGEX = Regex("^(đường|duong|đ\\.|d\\.)\\s+", RegexOption.IGNORE_CASE)

@Composable
@Suppress("LongParameterList")
internal fun ContributionEditEffects(
    session: ContributionMapEditSession?,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel,
    routes: RouteDrawingViewModel,
    onTransformSession: (((ContributionMapEditSession) -> ContributionMapEditSession) -> Unit)?,
    onRequestFit: () -> Unit
) {
    val latestFit by rememberUpdatedState(onRequestFit)
    val startPoint = session?.primaryPoint
    val endPoint = session?.segmentEndPoint()
    val hasPolyline = session?.hasSnappedPolyline() == true

    LaunchedEffect(session?.clientId, startPoint, endPoint, hasPolyline) {
        if (session != null) latestFit()
    }
    ContributionEditAutoProjectEffect(session, tiles, activeProvince, places, onTransformSession)
    ContributionEditLabelEffect(session, startPoint, endPoint, tiles, activeProvince, places, onTransformSession)
    ContributionEditPolylineEffect(
        session,
        startPoint,
        endPoint,
        hasPolyline,
        tiles,
        activeProvince,
        routes,
        onTransformSession
    )
}

@Composable
private fun ContributionEditAutoProjectEffect(
    session: ContributionMapEditSession?,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel,
    onTransformSession: (((ContributionMapEditSession) -> ContributionMapEditSession) -> Unit)?
) {
    val latestSession by rememberUpdatedState(session)
    val latestTransform by rememberUpdatedState(onTransformSession)
    val pending = (session as? ContributionMapEditSession.Speed)?.pendingAutoProject == true
    LaunchedEffect(session?.clientId, pending) {
        val current = latestSession as? ContributionMapEditSession.Speed ?: return@LaunchedEffect
        val transform = latestTransform ?: return@LaunchedEffect
        if (!current.pendingAutoProject || current.endPoint != null) return@LaunchedEffect
        val heading = current.headingDeg ?: return@LaunchedEffect
        val projected = resolveSameStreetProjectedEndpoint(
            start = current.startPoint,
            headingDeg = heading,
            tiles = tiles,
            activeProvince = activeProvince,
            places = places
        )
        transform { live ->
            if (live is ContributionMapEditSession.Speed && live.sameEndpointsAs(current)) {
                live.copy(
                    endPoint = projected,
                    endLabel = "",
                    pendingAutoProject = false
                )
            } else {
                live
            }
        }
    }
}

private suspend fun resolveSameStreetProjectedEndpoint(
    start: GeoPoint,
    headingDeg: Double,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel
): GeoPoint? = withContext(Dispatchers.IO) {
    val candidate = SegmentBearingCalculator.projectEndpoint(
        start = start,
        headingDeg = headingDeg,
        distanceMeters = DEFAULT_SPEED_SEGMENT_METERS
    )
    val startStreet = normalizeStreetKey(
        places.resolvePrimaryStreetName(start, tiles?.provinceFor(start, activeProvince))
    )
    val endStreet = normalizeStreetKey(
        places.resolvePrimaryStreetName(candidate, tiles?.provinceFor(candidate, activeProvince))
    )
    if (startStreet.isNotBlank() && startStreet == endStreet) candidate else null
}

private fun normalizeStreetKey(raw: String?): String = raw.orEmpty()
    .trim()
    .replace(STREET_PREFIX_REGEX, "")
    .lowercase(Locale.ROOT)

@Composable
@Suppress("LongParameterList")
private fun ContributionEditLabelEffect(
    session: ContributionMapEditSession?,
    startPoint: GeoPoint?,
    endPoint: GeoPoint?,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel,
    onTransformSession: (((ContributionMapEditSession) -> ContributionMapEditSession) -> Unit)?
) {
    val latestSession by rememberUpdatedState(session)
    val latestTransform by rememberUpdatedState(onTransformSession)
    LaunchedEffect(session?.clientId, startPoint, endPoint) {
        val current = latestSession ?: return@LaunchedEffect
        val transform = latestTransform ?: return@LaunchedEffect
        val resolved = resolveEditSessionLabels(current, tiles, activeProvince, places) ?: return@LaunchedEffect
        transform { live ->
            if (live.sameEndpointsAs(current)) {
                live.withResolvedLabels(resolved.first, resolved.second)
            } else {
                live
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun ContributionEditPolylineEffect(
    session: ContributionMapEditSession?,
    startPoint: GeoPoint?,
    endPoint: GeoPoint?,
    hasPolyline: Boolean,
    tiles: InstalledTiles?,
    activeProvince: String?,
    routes: RouteDrawingViewModel,
    onTransformSession: (((ContributionMapEditSession) -> ContributionMapEditSession) -> Unit)?
) {
    val latestSession by rememberUpdatedState(session)
    val latestTransform by rememberUpdatedState(onTransformSession)
    LaunchedEffect(session?.clientId, startPoint, endPoint, hasPolyline) {
        val current = latestSession ?: return@LaunchedEffect
        val transform = latestTransform ?: return@LaunchedEffect
        if (hasPolyline) return@LaunchedEffect
        val segment = current.segmentStartEnd() ?: return@LaunchedEffect
        val province = tiles?.provinceFor(segment.first, activeProvince)
        val result = routes.resolveSegmentPolyline(segment.first, segment.second, province)
        transform { live ->
            if (live.sameEndpointsAs(current)) {
                live.withSegmentPolyline(result.points, result.isDirectFallback)
            } else {
                live
            }
        }
    }
}

private fun isRawCoordLabel(label: String): Boolean {
    val trimmed = label.trim()
    return trimmed.isEmpty() || RAW_COORD_REGEX.matches(trimmed)
}

private suspend fun resolveEditSessionLabels(
    session: ContributionMapEditSession,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel
): Pair<String?, String?>? = when (session) {
    is ContributionMapEditSession.Poi -> resolveSingleLabel(session.point, session.label, tiles, activeProvince, places)
    is ContributionMapEditSession.Speed -> resolveSegmentLabels(
        start = session.startPoint,
        startLabel = session.startLabel,
        end = session.endPoint,
        endLabel = session.endLabel,
        tiles = tiles,
        activeProvince = activeProvince,
        places = places
    )
    is ContributionMapEditSession.Lane -> resolveSegmentLabels(
        start = session.startPoint,
        startLabel = session.startLabel,
        end = session.endPoint,
        endLabel = session.endLabel,
        tiles = tiles,
        activeProvince = activeProvince,
        places = places
    )
}

private suspend fun resolveSingleLabel(
    point: GeoPoint,
    currentLabel: String,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel
): Pair<String?, String?>? = withContext(Dispatchers.IO) {
    if (!isRawCoordLabel(currentLabel)) return@withContext null
    val prov = tiles?.provinceFor(point, activeProvince)
    places.resolveRoadAddressLabel(point, prov)?.let { it to null }
}

@Suppress("LongParameterList")
private suspend fun resolveSegmentLabels(
    start: GeoPoint,
    startLabel: String,
    end: GeoPoint?,
    endLabel: String,
    tiles: InstalledTiles?,
    activeProvince: String?,
    places: PoiContributionViewModel
): Pair<String?, String?>? = withContext(Dispatchers.IO) {
    val resolvedStart = if (isRawCoordLabel(startLabel)) {
        places.resolveRoadAddressLabel(start, tiles?.provinceFor(start, activeProvince))
    } else {
        null
    }
    val resolvedEnd = if (end != null && isRawCoordLabel(endLabel)) {
        places.resolveRoadAddressLabel(end, tiles?.provinceFor(end, activeProvince))
    } else {
        null
    }
    if (resolvedStart != null || resolvedEnd != null) resolvedStart to resolvedEnd else null
}

private fun ContributionMapEditSession.segmentEndPoint(): GeoPoint? = when (this) {
    is ContributionMapEditSession.Speed -> endPoint
    is ContributionMapEditSession.Lane -> endPoint
    is ContributionMapEditSession.Poi -> null
}

private fun ContributionMapEditSession.hasSnappedPolyline(): Boolean = when (this) {
    is ContributionMapEditSession.Speed -> segmentPolyline.size >= 2
    is ContributionMapEditSession.Lane -> segmentPolyline.size >= 2
    is ContributionMapEditSession.Poi -> false
}

private fun ContributionMapEditSession.segmentStartEnd(): Pair<GeoPoint, GeoPoint>? = when (this) {
    is ContributionMapEditSession.Speed -> endPoint?.let { startPoint to it }
    is ContributionMapEditSession.Lane -> startPoint to endPoint
    is ContributionMapEditSession.Poi -> null
}

private fun ContributionMapEditSession.sameEndpointsAs(other: ContributionMapEditSession): Boolean = when {
    this is ContributionMapEditSession.Poi && other is ContributionMapEditSession.Poi ->
        clientId == other.clientId && point == other.point
    this is ContributionMapEditSession.Speed && other is ContributionMapEditSession.Speed ->
        clientId == other.clientId && startPoint == other.startPoint && endPoint == other.endPoint
    this is ContributionMapEditSession.Lane && other is ContributionMapEditSession.Lane ->
        clientId == other.clientId && startPoint == other.startPoint && endPoint == other.endPoint
    else -> false
}

private fun ContributionMapEditSession.withResolvedLabels(
    startLabel: String?,
    endLabel: String?
): ContributionMapEditSession = when (this) {
    is ContributionMapEditSession.Poi ->
        if (!startLabel.isNullOrBlank()) copy(label = startLabel) else this
    is ContributionMapEditSession.Speed -> copy(
        startLabel = startLabel?.takeIf(String::isNotBlank) ?: this.startLabel,
        endLabel = endLabel?.takeIf(String::isNotBlank) ?: this.endLabel
    )
    is ContributionMapEditSession.Lane -> copy(
        startLabel = startLabel?.takeIf(String::isNotBlank) ?: this.startLabel,
        endLabel = endLabel?.takeIf(String::isNotBlank) ?: this.endLabel
    )
}

private fun ContributionMapEditSession.withSegmentPolyline(
    points: List<GeoPoint>,
    isDirectFallback: Boolean
): ContributionMapEditSession = when (this) {
    is ContributionMapEditSession.Speed -> copy(segmentPolyline = points, isDirectFallback = isDirectFallback)
    is ContributionMapEditSession.Lane -> copy(segmentPolyline = points, isDirectFallback = isDirectFallback)
    is ContributionMapEditSession.Poi -> this
}
