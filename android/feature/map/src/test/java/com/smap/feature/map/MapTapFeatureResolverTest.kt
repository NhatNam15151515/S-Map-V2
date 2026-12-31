package com.smap.feature.map

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

class MapTapFeatureResolverTest {
    private val tap = GeoPoint(10.75, 106.62)
    private val placePoint = GeoPoint(10.75010, 106.62010)
    private val priority = listOf(
        MapPlaceLayer.SAVED.id,
        MapPlaceLayer.RECENT.id,
        MapPlaceLayer.EXPLORE.id,
        BASE_POI_MAJOR_LAYER_ID,
        BASE_POI_LAYER_ID,
        null
    )

    @Test
    fun selectsFirstRenderedLayerBeforeConsideringNearestBaseFeature() {
        priority.forEachIndexed { index, expectedLayer ->
            val queried = mutableListOf<String?>()
            val hint = requireNotNull(
                resolveMapFeatureHint(tap) { layer ->
                    queried.add(layer)
                    if (layer in priority.drop(index)) {
                        val isOverlay = MapPlaceLayer.entries.any { it.id == layer }
                        listOf(feature(layer ?: "fallback", isOverlay, if (layer == expectedLayer) placePoint else tap))
                    } else {
                        emptyList()
                    }
                }
            )
            assertEquals(expectedLayer ?: "fallback", hint.name)
            assertEquals(priority.take(index + 1), queried)
        }
    }

    @Test
    fun nativePlaceHintKeepsIdentityAndAddressMetadata() {
        val hint = requireNotNull(
            resolveMapFeatureHint(tap) { layer ->
                if (layer == MapPlaceLayer.SAVED.id) listOf(feature("saved", true, placePoint)) else emptyList()
            }
        )

        assertEquals("local:saved", hint.osmId)
        assertEquals(placePoint, hint.point)
        assertEquals("cafe", hint.category)
        assertEquals("11 Duong So 7", hint.address)
        assertEquals("Duong So 7", hint.street)
        assertEquals("11", hint.houseNumber)
        assertEquals("local:saved", hint.mapPlace?.poiKey)
        assertEquals(placePoint, hint.mapPlace?.point)
    }

    @Test
    fun findsClosestPlaceWithinAnOverlayAndIgnoresUnusableFeatures() {
        val hint = resolveMapFeatureHint(tap) { layer ->
            when (layer) {
                MapPlaceLayer.SAVED.id -> listOf(feature("unusable", false, tap))
                MapPlaceLayer.RECENT.id -> listOf(feature("farther", true, placePoint), feature("nearer", true, tap))
                else -> emptyList()
            }
        }
        assertEquals("nearer", hint?.name)
        assertNull(resolveMapFeatureHint(tap) { emptyList() })
    }

    @Test
    fun nativeResultPinUsesLatestPoiWithFullDetails() {
        val result = PoiItem(
            poiKey = "result:1",
            name = "Coffee",
            nameAscii = "coffee",
            point = placePoint,
            category = "cafe",
            address = "11 Duong So 7",
            street = "Duong So 7",
            houseNumber = "11",
            phone = "0123456789"
        )
        val stale = result.copy(poiKey = "stale", name = "Old")
        val current = result.toNativePinFeature()
        val hits = listOf(stale.toNativePinFeature(), current)

        assertEquals(result, resolveRenderedPin(hits, listOf(result)))
        assertNull(resolveRenderedPin(listOf(stale.toNativePinFeature()), listOf(result)))
        assertEquals(result.poiKey, current.getStringProperty(POI_KEY_PROPERTY))
        assertEquals(result.name, current.getStringProperty(PLACE_NAME_PROPERTY))
        assertEquals(result.category, current.getStringProperty("category"))
        assertEquals(result.address, current.getStringProperty("address"))
        assertEquals(result.street, current.getStringProperty("street"))
        assertEquals(result.houseNumber, current.getStringProperty("houseNumber"))
    }

    private fun feature(
        name: String,
        overlay: Boolean,
        point: GeoPoint
    ): Feature = Feature.fromGeometry(Point.fromLngLat(point.lon, point.lat)).apply {
        addStringProperty("name", name)
        addStringProperty("category", "cafe")
        addStringProperty("address", "11 Duong So 7")
        addStringProperty("street", "Duong So 7")
        addStringProperty("houseNumber", "11")
        addStringProperty("osm_id", "unrelated-osm-id")
        if (overlay) addStringProperty(POI_KEY_PROPERTY, "local:$name")
    }
}
