package com.smap.core.domain.trip

data class TripSummaryRecord(
    val dayKey: String, // e.g. "2026-12-17"
    val distanceMeters: Double,
    val durationSeconds: Long,
    val maxSpeedKmh: Double
)

data class DailyTripAggregate(
    val dayKey: String,
    val tripCount: Int,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Long,
    val averageSpeedKmh: Double,
    val maxSpeedKmh: Double
)

data class OverallTripStats(
    val totalTrips: Int,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Long,
    val averageSpeedKmh: Double,
    val maxSpeedKmh: Double,
    val dailyBreakdown: List<DailyTripAggregate>
)

/**
 * Pure Kotlin trip statistics aggregator for Activity & Daily Charts UI (`#20 [A16]`).
 */
object TripStatsAggregator {
    private const val MPS_TO_KMH: Double = 3.6

    fun aggregate(records: List<TripSummaryRecord>): OverallTripStats {
        if (records.isEmpty()) {
            return OverallTripStats(0, 0.0, 0L, 0.0, 0.0, emptyList())
        }

        val daily = records.groupBy { it.dayKey }
            .entries
            .sortedBy { it.key }
            .map { (day, items) ->
                val dist = items.sumOf { it.distanceMeters }
                val dur = items.sumOf { it.durationSeconds }
                val avg = if (dur > 0L) (dist / dur) * MPS_TO_KMH else 0.0
                val max = items.maxOf { it.maxSpeedKmh }
                DailyTripAggregate(
                    dayKey = day,
                    tripCount = items.size,
                    totalDistanceMeters = dist,
                    totalDurationSeconds = dur,
                    averageSpeedKmh = avg,
                    maxSpeedKmh = max
                )
            }

        val totalDist = records.sumOf { it.distanceMeters }
        val totalDur = records.sumOf { it.durationSeconds }
        val avgKmh = if (totalDur > 0L) (totalDist / totalDur) * MPS_TO_KMH else 0.0
        val maxKmh = records.maxOf { it.maxSpeedKmh }

        return OverallTripStats(
            totalTrips = records.size,
            totalDistanceMeters = totalDist,
            totalDurationSeconds = totalDur,
            averageSpeedKmh = avgKmh,
            maxSpeedKmh = maxKmh,
            dailyBreakdown = daily
        )
    }
}
