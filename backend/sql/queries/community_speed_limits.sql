-- name: UpsertCommunitySpeedLimit :one
INSERT INTO community_speed_limits (
    user_id, client_id, lat, lon, geom,
    heading_deg, speed_limit_kmh, source, confidence, updated_at, synced_at
)
VALUES (
    sqlc.arg(user_id),
    sqlc.arg(client_id),
    sqlc.arg(lat),
    sqlc.arg(lon),
    ST_SetSRID(ST_MakePoint(sqlc.arg(lon)::double precision, sqlc.arg(lat)::double precision), 4326)::geography,
    sqlc.arg(heading_deg),
    sqlc.arg(speed_limit_kmh),
    sqlc.arg(source),
    sqlc.arg(confidence),
    sqlc.arg(updated_at),
    NOW()
)
ON CONFLICT (user_id, client_id) DO UPDATE SET
    lat = EXCLUDED.lat,
    lon = EXCLUDED.lon,
    geom = EXCLUDED.geom,
    heading_deg = EXCLUDED.heading_deg,
    speed_limit_kmh = EXCLUDED.speed_limit_kmh,
    source = EXCLUDED.source,
    confidence = EXCLUDED.confidence,
    updated_at = EXCLUDED.updated_at,
    synced_at = NOW()
RETURNING id, user_id, client_id, lat, lon, heading_deg, speed_limit_kmh, source, confidence, updated_at, synced_at;

-- name: FindCommunitySpeedLimitsNear :many
SELECT id, user_id, client_id, lat, lon, heading_deg, speed_limit_kmh, source, confidence, updated_at, synced_at
FROM community_speed_limits
WHERE ST_DWithin(
    geom,
    ST_SetSRID(ST_MakePoint(sqlc.arg(lon)::double precision, sqlc.arg(lat)::double precision), 4326)::geography,
    sqlc.arg(radius_m)::double precision
)
ORDER BY updated_at DESC;

-- name: ListAllCommunitySpeedLimits :many
SELECT id, user_id, client_id, lat, lon, heading_deg, speed_limit_kmh, source, confidence, updated_at, synced_at
FROM community_speed_limits
ORDER BY updated_at DESC;
