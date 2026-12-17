-- name: UpsertCommunityPoi :one
INSERT INTO community_pois (
    user_id, client_id, action_type, target_poi_key,
    name, name_ascii, category, sub_category,
    lat, lon, geom,
    address, street, house_number, phone, opening_hours, note,
    updated_at, synced_at
)
VALUES (
    sqlc.arg(user_id),
    sqlc.arg(client_id),
    sqlc.arg(action_type),
    sqlc.arg(target_poi_key),
    sqlc.arg(name),
    sqlc.arg(name_ascii),
    sqlc.arg(category),
    sqlc.arg(sub_category),
    sqlc.arg(lat),
    sqlc.arg(lon),
    ST_SetSRID(ST_MakePoint(sqlc.arg(lon)::double precision, sqlc.arg(lat)::double precision), 4326)::geography,
    sqlc.arg(address),
    sqlc.arg(street),
    sqlc.arg(house_number),
    sqlc.arg(phone),
    sqlc.arg(opening_hours),
    sqlc.arg(note),
    sqlc.arg(updated_at),
    NOW()
)
ON CONFLICT (user_id, client_id) DO UPDATE SET
    action_type = EXCLUDED.action_type,
    target_poi_key = EXCLUDED.target_poi_key,
    name = EXCLUDED.name,
    name_ascii = EXCLUDED.name_ascii,
    category = EXCLUDED.category,
    sub_category = EXCLUDED.sub_category,
    lat = EXCLUDED.lat,
    lon = EXCLUDED.lon,
    geom = EXCLUDED.geom,
    address = EXCLUDED.address,
    street = EXCLUDED.street,
    house_number = EXCLUDED.house_number,
    phone = EXCLUDED.phone,
    opening_hours = EXCLUDED.opening_hours,
    note = EXCLUDED.note,
    updated_at = EXCLUDED.updated_at,
    synced_at = NOW()
RETURNING id, user_id, client_id, action_type, target_poi_key,
          name, name_ascii, category, sub_category, lat, lon,
          address, street, house_number, phone, opening_hours, note,
          updated_at, synced_at;

-- name: FindCommunityPoisNear :many
SELECT id, user_id, client_id, action_type, target_poi_key,
       name, name_ascii, category, sub_category, lat, lon,
       address, street, house_number, phone, opening_hours, note,
       updated_at, synced_at
FROM community_pois
WHERE ST_DWithin(
    geom,
    ST_SetSRID(ST_MakePoint(sqlc.arg(lon)::double precision, sqlc.arg(lat)::double precision), 4326)::geography,
    sqlc.arg(radius_m)::double precision
)
ORDER BY updated_at DESC;

-- name: ListAllCommunityPois :many
SELECT id, user_id, client_id, action_type, target_poi_key,
       name, name_ascii, category, sub_category, lat, lon,
       address, street, house_number, phone, opening_hours, note,
       updated_at, synced_at
FROM community_pois
ORDER BY updated_at DESC;
