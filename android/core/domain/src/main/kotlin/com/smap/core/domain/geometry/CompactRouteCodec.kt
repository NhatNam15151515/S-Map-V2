package com.smap.core.domain.geometry

import com.smap.core.domain.model.GeoPoint
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.roundToLong

/**
 * Compact binary geometry codec using 1e5 fixed-point delta encoding, ZigZag varints,
 * and Deflate/Zlib compression (~85–90% smaller than raw JSON coordinate arrays).
 */
object CompactRouteCodec {
    private const val VERSION_V1: Byte = 1
    private const val COORD_SCALE: Double = 100_000.0
    private const val ZIGZAG_SIGN_SHIFT: Int = 63
    private const val VARINT_PAYLOAD_MASK: Long = 0x7FL
    private const val VARINT_CONTINUATION_BIT: Int = 0x80
    private const val VARINT_SHIFT_STEP: Int = 7
    private const val INFLATE_BUFFER_SIZE: Int = 1024
    private const val ESTIMATED_BYTES_PER_POINT: Int = 4
    private const val HEADER_OVERHEAD_BYTES: Int = 8
    private const val BYTE_MASK: Int = 0xFF

    fun encode(points: List<GeoPoint>): ByteArray {
        if (points.isEmpty()) return ByteArray(0)
        val raw = ByteArrayOutputStream(points.size * ESTIMATED_BYTES_PER_POINT + HEADER_OVERHEAD_BYTES)
        raw.write(VERSION_V1.toInt())
        writeVarint(raw, points.size.toLong())
        var prevLat = 0L
        var prevLon = 0L
        for (p in points) {
            val latInt = (p.lat * COORD_SCALE).roundToLong()
            val lonInt = (p.lon * COORD_SCALE).roundToLong()
            writeVarint(raw, zigZagEncode(latInt - prevLat))
            writeVarint(raw, zigZagEncode(lonInt - prevLon))
            prevLat = latInt
            prevLon = lonInt
        }
        return deflate(raw.toByteArray())
    }

    fun decode(blob: ByteArray): List<GeoPoint> {
        val raw = if (blob.isEmpty()) ByteArray(0) else inflate(blob)
        if (raw.isEmpty() || raw[0] != VERSION_V1) return emptyList()
        val reader = ByteReader(raw, offset = 1)
        val count = reader.readVarint().toInt()
        if (count <= 0) return emptyList()
        val points = ArrayList<GeoPoint>(count)
        var lat = 0L
        var lon = 0L
        repeat(count) {
            lat += zigZagDecode(reader.readVarint())
            lon += zigZagDecode(reader.readVarint())
            points.add(GeoPoint(lat / COORD_SCALE, lon / COORD_SCALE))
        }
        return points
    }

    private fun zigZagEncode(value: Long): Long = (value shl 1) xor (value shr ZIGZAG_SIGN_SHIFT)

    private fun zigZagDecode(value: Long): Long = (value ushr 1) xor -(value and 1L)

    private fun writeVarint(out: ByteArrayOutputStream, rawValue: Long) {
        var value = rawValue
        while ((value and VARINT_PAYLOAD_MASK.inv()) != 0L) {
            out.write(((value and VARINT_PAYLOAD_MASK).toInt()) or VARINT_CONTINUATION_BIT)
            value = value ushr VARINT_SHIFT_STEP
        }
        out.write((value and VARINT_PAYLOAD_MASK).toInt())
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buf = ByteArray(INFLATE_BUFFER_SIZE)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n) else break
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(input: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(input.size * 2)
            val buf = ByteArray(INFLATE_BUFFER_SIZE)
            while (!inflater.finished() && !inflater.needsInput()) {
                val n = inflater.inflate(buf)
                if (n > 0) out.write(buf, 0, n) else break
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private class ByteReader(private val data: ByteArray, private var offset: Int) {
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (offset < data.size) {
                val b = data[offset++].toInt() and BYTE_MASK
                result = result or ((b and VARINT_PAYLOAD_MASK.toInt()).toLong() shl shift)
                if ((b and VARINT_CONTINUATION_BIT) == 0) return result
                shift += VARINT_SHIFT_STEP
            }
            return result
        }
    }
}
