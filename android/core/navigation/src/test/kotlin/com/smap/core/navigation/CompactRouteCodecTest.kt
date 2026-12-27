@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.geometry.CompactRouteCodec
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.SavedRouteFilter
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactRouteCodecTest {
    @Test
    fun encodeAndDecodeRestoresCoordinatesWithinPrecisionAndCompressesSignificantly() {
        val points = List(120) { i ->
            GeoPoint(
                lat = 10.75000 + i * 0.00037,
                lon = 106.66000 + i * 0.00029 + (if (i % 3 == 0) 0.00011 else 0.0)
            )
        }
        val rawJsonBytes = points.joinToString(prefix = "[", postfix = "]") { p ->
            """{"lat":${p.lat},"lon":${p.lon}}"""
        }.toByteArray().size

        val encoded = CompactRouteCodec.encode(points)
        val decoded = CompactRouteCodec.decode(encoded)

        assertEquals(points.size, decoded.size)
        for (i in points.indices) {
            assertTrue(abs(points[i].lat - decoded[i].lat) <= 1e-5)
            assertTrue(abs(points[i].lon - decoded[i].lon) <= 1e-5)
        }
        val compressionRatio = 1.0 - (encoded.size.toDouble() / rawJsonBytes.toDouble())
        assertTrue(
            "Expected >= 80% compression vs JSON (raw=$rawJsonBytes, encoded=${encoded.size})",
            compressionRatio >= 0.80
        )
    }

    @Test
    fun savedRouteFilterMatchesVietnameseWithAndWithoutDiacritics() {
        val name = "Đi làm qua Cầu Chà Và"
        val keywords = "49 Đường Số 9 Phú Lâm · Okkio · Bến Thành"

        assertTrue(SavedRouteFilter.matches("", name, keywords))
        assertTrue(SavedRouteFilter.matches("cau cha va", name, keywords))
        assertTrue(SavedRouteFilter.matches("duong so 9 phu lam", name, keywords))
        assertTrue(SavedRouteFilter.matches("Okkio Ben Thanh", name, keywords))
        assertFalse(SavedRouteFilter.matches("Sân bay Tân Sơn Nhất", name, keywords))
    }
}
