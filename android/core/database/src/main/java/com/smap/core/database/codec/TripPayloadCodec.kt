package com.smap.core.database.codec

import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TripLeg
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON encoder/decoder for [TripEntity.polylineJson] and [TripEntity.legsJson].
 */
object TripPayloadCodec {
    private const val KEY_STREET_NAME = "streetName"
    private const val KEY_DISTANCE_METERS = "distanceMeters"
    private const val KEY_DURATION_SECONDS = "durationSeconds"
    private const val KEY_AVERAGE_SPEED_KMH = "averageSpeedKmh"
    private const val KEY_MAX_SPEED_KMH = "maxSpeedKmh"
    private const val KEY_STARTED_AT_MS = "startedAtMs"
    private const val KEY_ENDED_AT_MS = "endedAtMs"
    private const val KEY_PAUSED_DURATION_SECONDS = "pausedDurationSeconds"
    private const val MIN_POINT_PAIR_LEN = 2

    fun encodePolyline(points: List<GeoPoint>): String {
        val arr = JSONArray()
        for (p in points) {
            arr.put(JSONArray().put(p.lat).put(p.lon))
        }
        return arr.toString()
    }

    fun decodePolyline(json: String): List<GeoPoint> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val pair = arr.optJSONArray(i) ?: continue
                    if (pair.length() >= MIN_POINT_PAIR_LEN) {
                        val lat = pair.optDouble(0, Double.NaN)
                        val lon = pair.optDouble(1, Double.NaN)
                        if (lat.isFinite() && lon.isFinite()) {
                            add(GeoPoint(lat, lon))
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun encodeLegs(legs: List<TripLeg>): String {
        val arr = JSONArray()
        for (leg in legs) {
            arr.put(
                JSONObject()
                    .put(KEY_STREET_NAME, leg.streetName)
                    .put(KEY_DISTANCE_METERS, leg.distanceMeters)
                    .put(KEY_DURATION_SECONDS, leg.durationSeconds)
                    .put(KEY_AVERAGE_SPEED_KMH, leg.averageSpeedKmh)
                    .put(KEY_MAX_SPEED_KMH, leg.maxSpeedKmh)
                    .put(KEY_STARTED_AT_MS, leg.startedAtMs)
                    .put(KEY_ENDED_AT_MS, leg.endedAtMs)
                    .put(KEY_PAUSED_DURATION_SECONDS, leg.pausedDurationSeconds)
            )
        }
        return arr.toString()
    }

    fun decodeLegs(json: String): List<TripLeg> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        TripLeg(
                            streetName = obj.optString(KEY_STREET_NAME, ""),
                            distanceMeters = obj.optDouble(KEY_DISTANCE_METERS, 0.0),
                            durationSeconds = obj.optDouble(KEY_DURATION_SECONDS, 0.0),
                            averageSpeedKmh = obj.optDouble(KEY_AVERAGE_SPEED_KMH, 0.0),
                            maxSpeedKmh = obj.optDouble(KEY_MAX_SPEED_KMH, 0.0),
                            startedAtMs = obj.optLong(KEY_STARTED_AT_MS, 0L),
                            endedAtMs = obj.optLong(KEY_ENDED_AT_MS, 0L),
                            pausedDurationSeconds = obj.optDouble(KEY_PAUSED_DURATION_SECONDS, 0.0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

fun TripEntity.recordedPolyline(): List<GeoPoint> = TripPayloadCodec.decodePolyline(polylineJson)

fun TripEntity.recordedLegs(): List<TripLeg> = TripPayloadCodec.decodeLegs(legsJson)
