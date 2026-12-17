-- name: UpsertSavedPlace :one
INSERT INTO saved_places (user_id, poi_key, name, address, category, lat, lon, metadata_json, updated_at)
VALUES ($1, $2, $3, $4, $5, $6, $7, $8, NOW())
ON CONFLICT (user_id, poi_key) DO UPDATE SET
    name = EXCLUDED.name,
    address = EXCLUDED.address,
    category = EXCLUDED.category,
    lat = EXCLUDED.lat,
    lon = EXCLUDED.lon,
    metadata_json = EXCLUDED.metadata_json,
    updated_at = NOW()
RETURNING user_id, poi_key, name, address, category, lat, lon, metadata_json, updated_at;

-- name: ListSavedPlacesByUser :many
SELECT user_id, poi_key, name, address, category, lat, lon, metadata_json, updated_at
FROM saved_places
WHERE user_id = $1
ORDER BY updated_at DESC;

-- name: DeleteSavedPlace :exec
DELETE FROM saved_places
WHERE user_id = $1 AND poi_key = $2;

-- name: UpsertCustomRoute :one
INSERT INTO custom_routes (
    user_id, client_id, name, vehicle_profile,
    distance_meters, duration_ms, waypoints_json, polyline_json, updated_at
)
VALUES ($1, $2, $3, $4, $5, $6, $7, $8, NOW())
ON CONFLICT (user_id, client_id) DO UPDATE SET
    name = EXCLUDED.name,
    vehicle_profile = EXCLUDED.vehicle_profile,
    distance_meters = EXCLUDED.distance_meters,
    duration_ms = EXCLUDED.duration_ms,
    waypoints_json = EXCLUDED.waypoints_json,
    polyline_json = EXCLUDED.polyline_json,
    updated_at = NOW()
RETURNING user_id, client_id, name, vehicle_profile,
          distance_meters, duration_ms, waypoints_json, polyline_json, updated_at;

-- name: ListCustomRoutesByUser :many
SELECT user_id, client_id, name, vehicle_profile,
       distance_meters, duration_ms, waypoints_json, polyline_json, updated_at
FROM custom_routes
WHERE user_id = $1
ORDER BY updated_at DESC;

-- name: DeleteCustomRoute :exec
DELETE FROM custom_routes
WHERE user_id = $1 AND client_id = $2;

-- name: UpsertRecentSearch :one
INSERT INTO recent_searches (user_id, query, destination_json, searched_at)
VALUES ($1, $2, $3, $4)
ON CONFLICT (user_id, query) DO UPDATE SET
    destination_json = COALESCE(EXCLUDED.destination_json, recent_searches.destination_json),
    searched_at = GREATEST(recent_searches.searched_at, EXCLUDED.searched_at)
RETURNING user_id, query, destination_json, searched_at;

-- name: ListRecentSearchesByUser :many
SELECT user_id, query, destination_json, searched_at
FROM recent_searches
WHERE user_id = $1
ORDER BY searched_at DESC
LIMIT $2;
