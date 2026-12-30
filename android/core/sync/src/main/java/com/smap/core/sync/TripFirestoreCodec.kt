package com.smap.core.sync

import com.smap.core.database.codec.TripPayloadCodec
import com.smap.core.domain.model.GeoPoint
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Compresses trip polylines with uniform downsampling + GZIP so Firestore trip documents
 * always stay safely below the 1 MiB document size limit even for multi-hour rides.
 */
object TripFirestoreCodec {
    private const val MAX_POINTS = 2_000
    private const val MAX_COMPRESSED_BYTES = 700_000
    private const val FALLBACK_POINTS = 500

    fun compressPolylineJson(polylineJson: String): ByteArray {
        val points = TripPayloadCodec.decodePolyline(polylineJson)
        if (points.isEmpty()) return ByteArray(0)
        val bounded = downsample(points, MAX_POINTS)
        val compressed = gzip(TripPayloadCodec.encodePolyline(bounded))
        if (compressed.size <= MAX_COMPRESSED_BYTES) return compressed
        val smaller = downsample(bounded, FALLBACK_POINTS)
        return gzip(TripPayloadCodec.encodePolyline(smaller))
    }

    fun decompressToPolylineJson(bytes: ByteArray?): String {
        if (bytes == null || bytes.isEmpty()) return "[]"
        return runCatching {
            GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("[]")
    }

    internal fun downsample(points: List<GeoPoint>, maxPoints: Int): List<GeoPoint> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
        return buildList(maxPoints) {
            for (i in 0 until maxPoints - 1) {
                add(points[(i * step).toInt()])
            }
            add(points.last())
        }
    }

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).bufferedWriter(Charsets.UTF_8).use { it.write(text) }
        return out.toByteArray()
    }
}
