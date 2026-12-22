package com.smap.feature.map

import android.net.Uri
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
        assertTrue((0 until layers.length()).all { layers.getJSONObject(it).optString("type") != "symbol" })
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

    private companion object {
        const val STYLE_TEMPLATE_FIXTURE = """
            {
              "version": 8,
              "sources": {"smap-vietnam": {"url": "pmtiles://__PMTILES_URI__"}},
              "layers": [
                {"type": "background", "paint": {"background-color": "__MAP_BACKGROUND__"}},
                {"type": "symbol", "layout": {"text-field": "fixture"}}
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
