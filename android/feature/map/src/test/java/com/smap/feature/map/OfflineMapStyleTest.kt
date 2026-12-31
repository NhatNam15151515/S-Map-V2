package com.smap.feature.map

import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.smap.core.designsystem.tokens.ColorTokens
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfflineMapStyleTest {
    @Test
    fun bundledOfflineStylesRenderBuildingFootprintsAtStreetZoom() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for (isDark in listOf(false, true)) {
            val colors = if (isDark) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
            val palette = if (isDark) ColorTokens.buildingFootprintDark else ColorTokens.buildingFootprintLight
            val layers = JSONObject(OfflineMapStyle.load(context, "file:/tiles.pmtiles", colors, isDark))
                .getJSONArray("layers")
            val building = (0 until layers.length()).map(layers::getJSONObject)
                .single { it.getString("id") == "smap-buildings" }
            val paint = building.getJSONObject("paint")

            assertEquals("smap-vietnam", building.getString("source"))
            assertEquals("building", building.getString("source-layer"))
            assertEquals(BUILDING_MIN_ZOOM, building.getInt("minzoom"))
            assertEquals(palette.fill.toArgb(), android.graphics.Color.parseColor(paint.getString("fill-color")))
            assertFalse(paint.has("fill-outline-color"))
            assertFalse(palette.fill.toArgb() == colors.surface.toArgb())
        }
    }

    @Test
    fun offlineStyleUsesLocalPmtilesAndRemovesRemoteGlyphLayers() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val pmtilesUri = Uri.fromFile(File(context.filesDir, "tiles.pmtiles")).toString()

        val style = OfflineMapStyle.build(
            template = STYLE_TEMPLATE_FIXTURE,
            pmtilesUri = pmtilesUri,
            colors = ColorTokens.mapOverlayLight,
            isDark = false
        )
        val root = JSONObject(style)
        val source = root.getJSONObject("sources").getJSONObject("smap-vietnam")
        val layers = root.getJSONArray("layers")

        assertEquals("pmtiles://$pmtilesUri", source.getString("url"))
        assertEquals("S-Map Offline Light", root.getString("name"))
        assertFalse(style.contains("__"))
        assertFalse(root.has("glyphs"))
        assertFalse(root.has("font-faces"))
        val symbols = (0 until layers.length()).map(layers::getJSONObject).filter { it.getString("type") == "symbol" }
        val poi = symbols.single()
        assertEquals(BASE_POI_LAYER_ID, poi.getString("id"))
        assertEquals("poi-marker-default", poi.getJSONObject("layout").getString("icon-image"))
        assertFalse(poi.getJSONObject("layout").has("text-field"))
    }

    @Test
    fun offlineStyleUsesDarkPaletteName() {
        val style = OfflineMapStyle.build(
            template = STYLE_TEMPLATE_FIXTURE,
            pmtilesUri = "file:/tiles.pmtiles",
            colors = ColorTokens.mapOverlayDark,
            isDark = true
        )

        assertEquals("S-Map Offline Dark", JSONObject(style).getString("name"))
        assertFalse(style.contains("__"))
    }

    @Test
    fun offlineStyleUsesTileJsonUrlWithoutPmtilesPrefixAndRemovesStaticBounds() {
        val tileJsonUrl = "https://smap-offline-tiles.invalid/tilejson.json?v=123abc"
        val style = OfflineMapStyle.build(
            template = STYLE_TEMPLATE_WITH_BOUNDS_FIXTURE,
            pmtilesUri = tileJsonUrl,
            colors = ColorTokens.mapOverlayLight,
            isDark = false
        )
        val source = JSONObject(style).getJSONObject("sources").getJSONObject("smap-vietnam")

        assertEquals(tileJsonUrl, source.getString("url"))
        assertFalse(source.has("bounds"))
    }

    @Test
    fun bundledOfflineStylesExposeTieredRoadLabelsAndOfflineGlyphs() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for (isDark in listOf(false, true)) {
            val colors = if (isDark) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
            val root = JSONObject(OfflineMapStyle.load(context, "file:/tiles.pmtiles", colors, isDark))
            assertEquals("asset://map/glyphs/{fontstack}/{range}.pbf", root.getString("glyphs"))
            val layers = root.getJSONArray("layers")
            val byId = (0 until layers.length()).map(layers::getJSONObject).associateBy { it.getString("id") }

            val major = requireNotNull(byId["smap-road-labels-major"])
            val secondary = requireNotNull(byId["smap-road-labels-secondary"])
            val alley = requireNotNull(byId["smap-road-labels-alley"])

            assertEquals(MAJOR_LABEL_MIN_ZOOM, major.getInt("minzoom"))
            assertEquals(SECONDARY_LABEL_MIN_ZOOM, secondary.getInt("minzoom"))
            assertEquals(ALLEY_LABEL_MIN_ZOOM, alley.getInt("minzoom"))
            assertEquals("line", alley.getJSONObject("layout").getString("symbol-placement"))
            assertTrue(alley.getJSONObject("layout").getInt("symbol-spacing") in ALLEY_SPACING_MIN..ALLEY_SPACING_MAX)
            assertTrue(alley.getJSONObject("paint").getDouble("text-halo-width") > 0.0)
            val majorPoi = requireNotNull(byId[BASE_POI_MAJOR_LAYER_ID])
            val majorPoiLayout = majorPoi.getJSONObject("layout")
            assertEquals(POI_MAJOR_MIN_ZOOM, majorPoi.getDouble("minzoom"), 0.0)
            assertEquals("left", majorPoiLayout.getString("text-anchor"))
            assertFalse(majorPoiLayout.has("symbol-sort-key"))
            assertFalse(majorPoi.getJSONObject("paint").has("icon-opacity"))

            val poi = requireNotNull(byId[BASE_POI_LAYER_ID])
            val layout = poi.getJSONObject("layout")
            assertEquals(POI_MIN_ZOOM, poi.getDouble("minzoom"), 0.0)
            assertFalse(layout.has("symbol-sort-key"))
            assertEquals("left", layout.getString("text-anchor"))
            assertEquals(POI_TEXT_OFFSET, layout.getJSONArray("text-offset").toString())
            assertEquals("left", layout.getString("text-justify"))
            assertFalse(layout.has("text-variable-anchor"))
            assertEquals("center", layout.getString("icon-anchor"))
            assertTrue(layout.getDouble("icon-padding") >= POI_MIN_ICON_PADDING)
            assertTrue(layout.getDouble("text-padding") >= POI_MIN_TEXT_PADDING)
            assertFalse(layout.getBoolean("icon-allow-overlap"))
            assertFalse(layout.getBoolean("icon-ignore-placement"))
            assertFalse(layout.getBoolean("text-allow-overlap"))
            assertTrue(layout.getBoolean("text-optional"))
            assertEquals("[\"Montserrat-Regular\"]", layout.getJSONArray("text-font").toString())
            val houses = requireNotNull(byId["smap-house-number-labels"])
            assertTrue(houses.getInt("minzoom") >= HOUSE_NUMBER_LABEL_MIN_ZOOM)
            val iconMatch = majorPoiLayout.getJSONArray("icon-image").toString() +
                layout.getJSONArray("icon-image").toString()
            PoiMarker.entries.forEach { assertTrue(iconMatch.contains(it.id)) }
            assertEquals("poi-marker-transit", resolvePoiIconId("bus_station"))
            assertEquals("match", poi.getJSONObject("paint").getJSONArray("text-color").getString(0))
            assertFalse(poi.getJSONObject("paint").has("icon-opacity"))
        }
    }

    @Test
    fun bundledRoadWidthsUseExponentialStopsAndWiderCasings() {
        for (isDark in listOf(false, true)) {
            val layers = bundledLayers(isDark).associateBy { it.getString("id") }
            assertRoadTierWidths(layers)
            val centerline = layers.getValue("smap-road-centerline").getJSONObject("paint")
            assertEquals(CENTERLINE_OPACITY, centerline.getDouble("line-opacity"), 0.0)
            assertEquals(CENTERLINE_WIDTHS, centerline.getJSONArray("line-width").toString())
        }
    }

    @Test
    fun bundledRoadSurfacesContrastWithBackgroundInBothThemes() {
        for (isDark in listOf(false, true)) {
            val layers = bundledLayers(isDark)
            val background = layers.single { it.getString("type") == "background" }
                .getJSONObject("paint").getString("background-color")
            if (isDark) assertEquals("#0F1620", background)
            for (layer in layers.filter { it.getString("id").startsWith("smap-road-surface") }) {
                val paint = layer.getJSONObject("paint")
                val expectedColor = if (isDark) DARK_ROAD_SURFACE_COLORS.getValue(layer.getString("id")) else "#FFFFFF"
                assertEquals(expectedColor, paint.getString("line-color"))
                assertFalse(background == paint.getString("line-color"))
                assertEquals(1.0, paint.getDouble("line-opacity"), 0.0)
            }
            for (layer in layers.filter { it.getString("id").startsWith("smap-road-casing") }) {
                val paint = layer.getJSONObject("paint")
                assertEquals(if (isDark) "#1A2330" else "#94A3B8", paint.getString("line-color"))
                assertEquals(CASING_OPACITY, paint.getDouble("line-opacity"), 0.0)
            }
        }
    }

    @Test
    fun bundledOnewayArrowsUseMapAlignedIconsAndReverseRotation() {
        for (isDark in listOf(false, true)) {
            val layers = bundledLayers(isDark).associateBy { it.getString("id") }
            val sparse = requireNotNull(layers[ONEWAY_SPARSE_ID])
            val dense = requireNotNull(layers[ONEWAY_DENSE_ID])
            assertEquals(ONEWAY_SPARSE_ZOOM, sparse.getDouble("minzoom"), 0.0)
            assertFalse(sparse.has("maxzoom"))
            assertEquals(ONEWAY_DENSE_ZOOM, dense.getDouble("minzoom"), 0.0)
            assertFalse(dense.has("maxzoom"))
            val majorRoads = sparse.getJSONArray("filter").getJSONArray(MAJOR_ROAD_FILTER_INDEX)
            assertEquals(MAJOR_ROAD_FILTER, majorRoads.toString())
            val minorRoadsExclusion = dense.getJSONArray("filter").getJSONArray(MAJOR_ROAD_FILTER_INDEX)
            assertEquals(MINOR_ROAD_EXCLUSION_FILTER, minorRoadsExclusion.toString())
            assertOnewayLayer(sparse, ONEWAY_SPARSE_SPACING, ONEWAY_SPARSE_OPACITY, ONEWAY_SPARSE_SIZES)
            assertOnewayLayer(dense, ONEWAY_DENSE_SPACING, ONEWAY_DENSE_OPACITY, ONEWAY_DENSE_SIZES)
        }
    }

    private fun assertOnewayLayer(arrow: JSONObject, spacing: Int, opacity: Double, sizes: String) {
        assertEquals("transportation", arrow.getString("source-layer"))
        val layout = arrow.getJSONObject("layout")
        assertEquals("smap-road-oneway-arrow-icon", layout.getString("icon-image"))
        assertEquals("line", layout.getString("symbol-placement"))
        assertEquals(spacing, layout.getInt("symbol-spacing"))
        assertEquals("map", layout.getString("icon-rotation-alignment"))
        assertEquals("map", layout.getString("icon-pitch-alignment"))
        assertFalse(layout.getBoolean("icon-keep-upright"))
        assertTrue(layout.getBoolean("icon-allow-overlap"))
        assertTrue(layout.getBoolean("icon-ignore-placement"))
        assertFalse(layout.keys().asSequence().any { it.startsWith("text-") })
        assertEquals(ONEWAY_ROTATION, layout.getJSONArray("icon-rotate").toString())
        assertEquals(sizes, layout.getJSONArray("icon-size").toString())
        assertEquals(opacity, arrow.getJSONObject("paint").getDouble("icon-opacity"), 0.0)
        val filter = arrow.getJSONArray("filter")
        assertEquals("all", filter.getString(0))
        assertEquals(ONEWAY_DIRECTIONS, filter.getJSONArray(1).toString())
        val exclusions = (2 until filter.length()).map { filter.getJSONArray(it).toString() }
        for (roadClass in listOf("path", "pedestrian", "steps")) {
            assertTrue(exclusions.contains("[\"!=\",[\"get\",\"class\"],\"$roadClass\"]"))
        }
    }

    @Test
    fun bundledRoadLayersPlaceCasingsBelowSurfacesArrowsAndLabels() {
        for (isDark in listOf(false, true)) {
            val ids = bundledLayers(isDark).map { it.getString("id") }
            val casings = ids.indices.filter { ids[it].startsWith("smap-road-casing") }
            val surfaces = ids.indices.filter { ids[it].startsWith("smap-road-surface") }
            val arrow = ids.indexOf(ONEWAY_SPARSE_ID)
            val denseArrow = ids.indexOf(ONEWAY_DENSE_ID)
            val poi = ids.indexOf(BASE_POI_LAYER_ID)
            val labels = ids.indexOf("smap-road-labels-alley")
            assertEquals(ROAD_WIDTHS.size, casings.size)
            assertEquals(ROAD_WIDTHS.size, surfaces.size)
            assertTrue(casings.max() < surfaces.min())
            assertTrue(surfaces.max() < arrow)
            assertTrue(arrow < denseArrow)
            assertTrue(denseArrow < labels)
            assertTrue(labels < poi)
        }
    }

    @Test
    fun bundledPoiMarkersSitAboveRoadAndHouseNumberLabelsAndBelowSovereignty() {
        for (isDark in listOf(false, true)) {
            val ids = bundledLayers(isDark).map { it.getString("id") }
            val poi = ids.indexOf(BASE_POI_LAYER_ID)
            val major = ids.indexOf("smap-road-labels-major")
            val houses = ids.indexOf("smap-house-number-labels")
            val sovereignty = ids.indexOf(SOVEREIGNTY_LAYER_ID)
            assertTrue(major in 0 until poi)
            assertTrue(houses in 0 until poi)
            assertTrue(poi < sovereignty)
            assertEquals(poi + 1, sovereignty)
        }
    }

    @Test
    fun offlineStylePreservesLocalGlyphsAndLeavesRuntimePinIdsAvailable() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        for (isDark in listOf(false, true)) {
            val colors = if (isDark) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
            val style = JSONObject(OfflineMapStyle.load(context, "file:/tiles.pmtiles", colors, isDark))
            val sources = style.getJSONObject("sources")
            val ids = bundledLayers(isDark).map { it.getString("id") }
            assertTrue(style.getString("glyphs").startsWith("asset://"))
            assertTrue(SOVEREIGNTY_LAYER_ID in ids)
            assertFalse(SEARCH_RESULTS_LAYER_ID in ids)
            assertFalse(SELECTED_PLACE_LAYER_ID in ids)
            assertFalse(sources.has(SEARCH_RESULTS_SOURCE_ID))
            assertFalse(sources.has(SELECTED_PLACE_SOURCE_ID))
        }
    }

    @Test
    fun bundledBackgroundDotsStaySubtleAtCloseZoom() {
        for (isDark in listOf(false, true)) {
            val layers = bundledLayers(isDark).associateBy { it.getString("id") }
            for (id in listOf("smap-places", "smap-house-number-dots")) {
                val layer = layers.getValue(id)
                assertTrue(layer.getInt("minzoom") >= BACKGROUND_DOT_MIN_ZOOM)
                if (id == "smap-house-number-dots") {
                    assertTrue(layer.getInt("minzoom") >= HOUSE_NUMBER_DOT_MIN_ZOOM)
                }
                val paint = layer.getJSONObject("paint")
                assertTrue(paint.getDouble("circle-radius") in BACKGROUND_DOT_RADIUS_RANGE)
                assertTrue(paint.getDouble("circle-opacity") in BACKGROUND_DOT_OPACITY_RANGE)
            }
        }
    }

    @Test
    fun navigationHiddenBaseLayersHidePlacesWhileKeepingRoadLabelsAndOnewayArrows() {
        assertTrue(BASE_POI_MAJOR_LAYER_ID in NAVIGATION_HIDDEN_BASE_LAYERS)
        assertTrue(BASE_POI_LAYER_ID in NAVIGATION_HIDDEN_BASE_LAYERS)
        assertTrue("smap-house-number-labels" in NAVIGATION_HIDDEN_BASE_LAYERS)
        val preservedDuringNavigation = listOf(
            ONEWAY_SPARSE_ID,
            ONEWAY_DENSE_ID,
            "smap-road-labels-major",
            "smap-road-labels-secondary",
            "smap-road-labels-alley"
        )
        preservedDuringNavigation.forEach { layerId ->
            assertFalse("$layerId must stay visible during navigation", layerId in NAVIGATION_HIDDEN_BASE_LAYERS)
        }
    }

    private fun assertRoadTierWidths(byId: Map<String, JSONObject>) {
        for ((tier, widths) in ROAD_WIDTHS) {
            val surface = byId.getValue("smap-road-surface$tier").getJSONObject("paint")
                .getJSONArray("line-width")
            val casing = byId.getValue("smap-road-casing$tier").getJSONObject("paint")
                .getJSONArray("line-width")
            for ((expression, expected) in listOf(surface to widths.first, casing to widths.second)) {
                assertEquals("interpolate", expression.getString(0))
                assertEquals("[\"exponential\",1.85]", expression.getJSONArray(1).toString())
                val stops = (STOP_START until expression.length() step 2)
                    .associate { expression.getInt(it) to expression.getDouble(it + 1) }
                ROAD_ZOOMS.zip(expected).forEach { (zoom, width) ->
                    assertEquals(width, stops.getValue(zoom), 0.0)
                }
            }
            for (zoom in ROAD_ZOOMS.takeLast(HIGH_ZOOM_COUNT)) {
                val index = (STOP_START until surface.length() step 2).first { surface.getInt(it) == zoom }
                assertTrue(casing.getDouble(index + 1) > surface.getDouble(index + 1))
            }
        }
    }

    private fun bundledLayers(isDark: Boolean): List<JSONObject> {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val colors = if (isDark) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
        val layers = JSONObject(OfflineMapStyle.load(context, "file:/tiles.pmtiles", colors, isDark))
            .getJSONArray("layers")
        return (0 until layers.length()).map(layers::getJSONObject)
    }

    private companion object {
        const val BACKGROUND_DOT_MIN_ZOOM = 17
        const val HOUSE_NUMBER_LABEL_MIN_ZOOM = 17
        const val HOUSE_NUMBER_DOT_MIN_ZOOM = 18
        val BACKGROUND_DOT_RADIUS_RANGE = 2.0..2.5
        val BACKGROUND_DOT_OPACITY_RANGE = 0.25..0.30
        const val STOP_START = 3
        const val HIGH_ZOOM_COUNT = 3
        const val CENTERLINE_OPACITY = 0.38
        const val CASING_OPACITY = 0.92
        const val POI_MAJOR_MIN_ZOOM = 15.0
        const val POI_MIN_ZOOM = 17.5
        const val POI_MIN_ICON_PADDING = 6.0
        const val POI_MIN_TEXT_PADDING = 5.0
        const val POI_TEXT_OFFSET = "[1,0]"
        const val ONEWAY_SPARSE_ID = "smap-road-oneway-arrow"
        const val ONEWAY_DENSE_ID = "smap-road-oneway-arrow-dense"
        const val ONEWAY_SPARSE_ZOOM = 14.5
        const val ONEWAY_DENSE_ZOOM = 16.0
        const val ONEWAY_SPARSE_SPACING = 88
        const val ONEWAY_DENSE_SPACING = 72
        const val ONEWAY_SPARSE_OPACITY = 0.86
        const val ONEWAY_DENSE_OPACITY = 0.88
        const val MAJOR_ROAD_FILTER_INDEX = 5
        const val MAJOR_ROAD_FILTER =
            "[\"in\",[\"get\",\"class\"],[\"literal\",[\"motorway\",\"trunk\",\"primary\",\"secondary\",\"tertiary\"]]]"
        const val MINOR_ROAD_EXCLUSION_FILTER = "[\"!\",$MAJOR_ROAD_FILTER]"
        const val CENTERLINE_WIDTHS = "[\"interpolate\",[\"linear\"],[\"zoom\"],16,0.8,18,1.3,20,1.8]"
        const val ONEWAY_SPARSE_SIZES = "[\"interpolate\",[\"linear\"],[\"zoom\"],14.5,0.58,16,0.74,18,0.94,21,1.08]"
        const val ONEWAY_DENSE_SIZES = "[\"interpolate\",[\"linear\"],[\"zoom\"],16,0.72,18,0.92,21,1.06]"
        const val ONEWAY_ROTATION =
            "[\"case\",[\"any\",[\"==\",[\"get\",\"oneway\"],-1],[\"==\",[\"get\",\"oneway\"],\"-1\"]],180,0]"
        const val ONEWAY_DIRECTIONS =
            "[\"any\",[\"==\",[\"get\",\"oneway\"],1],[\"==\",[\"get\",\"oneway\"],\"1\"]," +
                "[\"==\",[\"get\",\"oneway\"],\"yes\"],[\"==\",[\"get\",\"oneway\"],-1]," +
                "[\"==\",[\"get\",\"oneway\"],\"-1\"]]"
        val DARK_ROAD_SURFACE_COLORS = mapOf(
            "smap-road-surface" to "#2F3E52",
            "smap-road-surface-tertiary" to "#2F3E52",
            "smap-road-surface-primary" to "#3E5169",
            "smap-road-surface-secondary" to "#3E5169",
            "smap-road-surface-major" to "#4B617D"
        )
        val ROAD_ZOOMS = listOf(13, 14, 15, 16, 18, 20)
        val ROAD_WIDTHS = mapOf(
            "" to (listOf(2.0, 3.2, 5.0, 8.5, 16.0, 26.0) to listOf(3.0, 4.6, 6.8, 10.5, 19.0, 30.0)),
            "-tertiary" to (listOf(4.0, 6.0, 8.5, 12.0, 22.0, 36.0) to listOf(5.6, 7.8, 10.8, 15.0, 26.0, 41.0)),
            "-secondary" to (listOf(5.5, 8.0, 11.0, 15.0, 28.0, 46.0) to listOf(7.5, 10.2, 13.5, 18.0, 32.0, 52.0)),
            "-primary" to (listOf(7.0, 10.0, 13.5, 18.0, 34.0, 56.0) to listOf(9.0, 12.5, 16.5, 21.0, 38.0, 62.0)),
            "-major" to (listOf(8.0, 11.5, 15.0, 20.0, 38.0, 62.0) to listOf(10.2, 14.0, 18.0, 23.5, 42.5, 68.5))
        )

        const val BUILDING_MIN_ZOOM = 16
        const val MAJOR_LABEL_MIN_ZOOM = 12
        const val SECONDARY_LABEL_MIN_ZOOM = 14
        const val ALLEY_LABEL_MIN_ZOOM = 16
        const val ALLEY_SPACING_MIN = 120
        const val ALLEY_SPACING_MAX = 150
        const val STYLE_TEMPLATE_FIXTURE = """
            {
              "version": 8,
              "sources": {"smap-vietnam": {"url": "pmtiles://__PMTILES_URI__"}},
              "layers": [
                {"type": "background", "paint": {"background-color": "__MAP_BACKGROUND__"}},
                {"type": "symbol", "layout": {"text-field": "fixture"}},
                {
                  "id": "smap-poi-markers",
                  "type": "symbol",
                  "layout": {"icon-image": "poi-marker-default", "text-field": "fixture"}
                }
              ]
            }
        """
        const val STYLE_TEMPLATE_WITH_BOUNDS_FIXTURE = """
            {
              "version": 8,
              "sources": {"smap-vietnam": {"url": "pmtiles://__PMTILES_URI__", "bounds": [102.1, 8.5, 109.5, 23.4]}},
              "layers": [
                {"type": "background", "paint": {"background-color": "__MAP_BACKGROUND__"}}
              ]
            }
        """
    }
}
