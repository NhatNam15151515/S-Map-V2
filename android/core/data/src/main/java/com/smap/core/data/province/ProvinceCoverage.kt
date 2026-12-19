package com.smap.core.data.province

import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Geographic fields of the fixed PMTiles v3 header, available without a network manifest. */
data class ProvinceCoverage(val bounds: GeoBounds, val center: GeoPoint) {
    companion object {
        private const val HEADER_BYTES = 127
        private const val BOUNDS_OFFSET = 102
        private const val CENTER_OFFSET = 119
        private const val E7 = 10_000_000.0
        private const val SIGNATURE = "PMTiles\u0003"

        fun read(tiles: File): ProvinceCoverage? = runCatching {
            val header = ByteArray(HEADER_BYTES)
            DataInputStream(tiles.inputStream()).use { it.readFully(header) }
            require(String(header, 0, SIGNATURE.length, Charsets.US_ASCII) == SIGNATURE)
            val data = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            data.position(BOUNDS_OFFSET)
            val west = data.int / E7
            val south = data.int / E7
            val east = data.int / E7
            val north = data.int / E7
            data.position(CENTER_OFFSET)
            val longitude = data.int / E7
            val latitude = data.int / E7
            val bounds = GeoBounds(south, north, west, east)
            val center = GeoPoint(latitude, longitude)
            require(bounds.contains(center))
            ProvinceCoverage(bounds, center)
        }.getOrNull()
    }
}
