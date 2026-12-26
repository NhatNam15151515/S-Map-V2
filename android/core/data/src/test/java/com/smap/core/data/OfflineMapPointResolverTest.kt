@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.poi.OfflineMapPointResolver
import com.smap.core.data.poi.ResolvedMapPoint
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineMapPointResolverTest {
    private fun resolverWith(
        pois: List<PoiItem>,
        snappedRoad: SnappedRoadPoint? = null
    ): OfflineMapPointResolver {
        val multiPoi = MultiProvincePoiRepository(
            poiSourcesProvider = { listOf(MapTapStaticPoiSource(pois)) },
            overlaySourcesProvider = { emptyList() }
        )
        val search = OfflineSearchService(multiPoi, contributionRepository = null)
        val tempDir = createTempDirectory("map-tap-test").toFile()
        val routingManager = MultiProvinceRoutingManager(
            layout = ProvinceStorageLayout(tempDir),
            routingEngine = MapTapStubRoutingEngine(snappedRoad)
        )
        return OfflineMapPointResolver(search, routingManager)
    }

    @Test
    fun tapNearDatabasePoiReturnsClosestOrHintMatchedPlace() = runTest {
        val tap = GeoPoint(10.77500, 106.66500)
        val closerOther = PoiItem("osm:1", "Tiệm Bánh", "tiem banh", GeoPoint(10.77508, 106.66500), category = "food")
        val targetMatch = PoiItem(
            poiKey = "osm:2",
            name = "Cà Phê Sáng",
            nameAscii = "ca phe sang",
            point = GeoPoint(10.77514, 106.66500),
            category = "cafe"
        )
        val resolver = resolverWith(listOf(closerOther, targetMatch))

        val withoutHint = resolver.resolve(tap)
        assertTrue(withoutHint is ResolvedMapPoint.ExistingPlace)
        assertEquals("osm:1", (withoutHint as ResolvedMapPoint.ExistingPlace).poi.poiKey)

        val withHint = resolver.resolve(tap, renderedHint = MapFeatureHint("Cà phê sáng", tap, category = "cafe"))
        assertTrue(withHint is ResolvedMapPoint.ExistingPlace)
        assertEquals("osm:2", (withHint as ResolvedMapPoint.ExistingPlace).poi.poiKey)
    }

    @Test
    fun tapBeyondStrictRadiusDoesNotFallbackToDistantPoi() = runTest {
        val tap = GeoPoint(10.77500, 106.66500)
        val distantPoi = PoiItem(
            poiKey = "osm:30m",
            name = "Quán Cách 30m",
            nameAscii = "quan cach 30m",
            point = GeoPoint(10.77527, 106.66500),
            category = "food"
        )
        val distantHint = MapFeatureHint(
            name = "Biển hiệu cách 35m",
            point = GeoPoint(10.77531, 106.66500),
            category = "shop"
        )
        val nearRoad = SnappedRoadPoint(
            snappedPoint = GeoPoint(10.77505, 106.66500),
            distanceMeters = 10.0,
            streetName = "Đường Số 9"
        )
        val resolver = resolverWith(listOf(distantPoi), snappedRoad = nearRoad)

        val result = resolver.resolve(tap, renderedHint = distantHint)
        assertEquals(ResolvedMapPoint.DroppedPin(tap, "Đường Số 9"), result)
    }

    @Test
    fun tapOutsideDbRadiusUsesVectorTileHintAsExistingPlace() = runTest {
        val tap = GeoPoint(10.77500, 106.66500)
        val farPoi = PoiItem("osm:far", "Xa", "xa", GeoPoint(10.78000, 106.67000))
        val hint = MapFeatureHint(
            name = "Nhà Sách Phương Nam",
            point = GeoPoint(10.77502, 106.66501),
            category = "shop",
            street = "Lý Thường Kiệt",
            houseNumber = "940",
            osmId = "999"
        )
        val resolver = resolverWith(listOf(farPoi))

        val result = resolver.resolve(tap, renderedHint = hint)
        assertTrue(result is ResolvedMapPoint.ExistingPlace)
        val poi = (result as ResolvedMapPoint.ExistingPlace).poi
        assertEquals("osm:999", poi.poiKey)
        assertEquals("Nhà Sách Phương Nam", poi.name)
        assertEquals("940 Lý Thường Kiệt", poi.address)
    }

    @Test
    fun tapOnEmptyLocationReturnsDroppedPinWithNearestStreetWithinThreshold() = runTest {
        val tap = GeoPoint(10.77500, 106.66500)
        val nearRoad = SnappedRoadPoint(
            snappedPoint = GeoPoint(10.77510, 106.66500),
            distanceMeters = 18.0,
            streetName = "Ni Sư Huỳnh Liên"
        )
        val resolverNear = resolverWith(emptyList(), snappedRoad = nearRoad)
        val nearResult = resolverNear.resolve(tap)
        assertEquals(ResolvedMapPoint.DroppedPin(tap, "Ni Sư Huỳnh Liên"), nearResult)

        val farRoad = SnappedRoadPoint(
            snappedPoint = GeoPoint(10.77600, 106.66500),
            distanceMeters = 90.0,
            streetName = "Âu Cơ"
        )
        val resolverFar = resolverWith(emptyList(), snappedRoad = farRoad)
        val farResult = resolverFar.resolve(tap)
        assertEquals(ResolvedMapPoint.DroppedPin(tap, ""), farResult)
    }
}

private class MapTapStaticPoiSource(
    private val items: List<PoiItem>
) : OfflinePoiDataSource {
    override fun isAvailable(): Boolean = true
    override fun searchByFts(query: String, limit: Int): List<PoiItem> = items.take(limit)
    override fun queryInBounds(bounds: GeoBounds, category: String?, limit: Int): List<PoiItem> = items.take(limit)
    override fun getPoiById(poiKey: String): PoiItem? = items.firstOrNull { it.poiKey == poiKey }
    override fun findStreets(prefix: String, limit: Int): List<String> = emptyList()
    override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> = emptyList()
    override fun close() = Unit
}

private class MapTapStubRoutingEngine(
    private val snappedRoad: SnappedRoadPoint?
) : OfflineRoutingEngine {
    override suspend fun initialize(graphDirectory: File): Boolean = true
    override fun isInitialized(): Boolean = true
    override suspend fun calculateRoute(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile,
        includeAlternatives: Boolean
    ): RoutingOutcome = RoutingOutcome.Failure(RoutingErrorCode.NO_ROUTE_FOUND)

    override suspend fun snapToRoad(point: GeoPoint): SnappedRoadPoint? = snappedRoad
    override fun dispose() = Unit
}
