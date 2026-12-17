-- name: UpsertTrip :one
INSERT INTO trips (
    user_id, client_id, origin_name, destination_name, vehicle_profile,
    start_time, end_time, duration_ms, distance_meters,
    avg_speed_kmh, top_speed_kmh, has_arrived, polyline_json, legs_json, updated_at
)
VALUES (
    $1, $2, $3, $4, $5,
    $6, $7, $8, $9,
    $10, $11, $12, $13, $14, NOW()
)
ON CONFLICT (user_id, client_id) DO UPDATE SET
    origin_name = EXCLUDED.origin_name,
    destination_name = EXCLUDED.destination_name,
    vehicle_profile = EXCLUDED.vehicle_profile,
    start_time = EXCLUDED.start_time,
    end_time = EXCLUDED.end_time,
    duration_ms = EXCLUDED.duration_ms,
    distance_meters = EXCLUDED.distance_meters,
    avg_speed_kmh = EXCLUDED.avg_speed_kmh,
    top_speed_kmh = EXCLUDED.top_speed_kmh,
    has_arrived = EXCLUDED.has_arrived,
    polyline_json = EXCLUDED.polyline_json,
    legs_json = EXCLUDED.legs_json,
    updated_at = NOW()
RETURNING id, user_id, client_id, origin_name, destination_name, vehicle_profile,
          start_time, end_time, duration_ms, distance_meters,
          avg_speed_kmh, top_speed_kmh, has_arrived, polyline_json, legs_json,
          created_at, updated_at;

-- name: ListTripsByUser :many
SELECT id, user_id, client_id, origin_name, destination_name, vehicle_profile,
       start_time, end_time, duration_ms, distance_meters,
       avg_speed_kmh, top_speed_kmh, has_arrived, polyline_json, legs_json,
       created_at, updated_at
FROM trips
WHERE user_id = $1
ORDER BY start_time DESC
LIMIT $2 OFFSET $3;

-- name: ApplyTripToDailyStats :exec
INSERT INTO daily_stats (
    user_id, stat_date, total_distance_meters, total_duration_ms,
    trip_count, top_speed_kmh, applied_trip_ids, updated_at
)
VALUES (
    sqlc.arg(user_id),
    sqlc.arg(stat_date),
    sqlc.arg(distance_meters),
    sqlc.arg(duration_ms),
    1,
    sqlc.arg(top_speed_kmh),
    ARRAY[sqlc.arg(client_id)::text],
    NOW()
)
ON CONFLICT (user_id, stat_date) DO UPDATE SET
    total_distance_meters = CASE
        WHEN sqlc.arg(client_id)::text = ANY(daily_stats.applied_trip_ids) THEN daily_stats.total_distance_meters
        ELSE daily_stats.total_distance_meters + EXCLUDED.total_distance_meters
    END,
    total_duration_ms = CASE
        WHEN sqlc.arg(client_id)::text = ANY(daily_stats.applied_trip_ids) THEN daily_stats.total_duration_ms
        ELSE daily_stats.total_duration_ms + EXCLUDED.total_duration_ms
    END,
    trip_count = CASE
        WHEN sqlc.arg(client_id)::text = ANY(daily_stats.applied_trip_ids) THEN daily_stats.trip_count
        ELSE daily_stats.trip_count + 1
    END,
    top_speed_kmh = GREATEST(daily_stats.top_speed_kmh, EXCLUDED.top_speed_kmh),
    applied_trip_ids = CASE
        WHEN sqlc.arg(client_id)::text = ANY(daily_stats.applied_trip_ids) THEN daily_stats.applied_trip_ids
        ELSE array_append(daily_stats.applied_trip_ids, sqlc.arg(client_id)::text)
    END,
    updated_at = NOW();

-- name: ListDailyStatsByUser :many
SELECT user_id, stat_date, total_distance_meters, total_duration_ms,
       trip_count, top_speed_kmh, applied_trip_ids, updated_at
FROM daily_stats
WHERE user_id = $1
ORDER BY stat_date DESC
LIMIT $2;
