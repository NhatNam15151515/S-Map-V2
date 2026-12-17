-- +goose Up
-- +goose StatementBegin
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- 1. Users (Google Sign-In / Authenticated Accounts)
CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    google_sub TEXT UNIQUE NOT NULL,
    email TEXT,
    display_name TEXT NOT NULL DEFAULT '',
    avatar_url TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Refresh Tokens (Revocable JWT rotation)
CREATE TABLE IF NOT EXISTS refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT UNIQUE NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user_id ON refresh_tokens(user_id);

-- 3. Trips (Idempotent per user_id + client_id)
CREATE TABLE IF NOT EXISTS trips (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id TEXT NOT NULL,
    origin_name TEXT NOT NULL DEFAULT '',
    destination_name TEXT NOT NULL DEFAULT '',
    vehicle_profile TEXT NOT NULL DEFAULT 'motorcycle',
    start_time TIMESTAMPTZ NOT NULL,
    end_time TIMESTAMPTZ NOT NULL,
    duration_ms BIGINT NOT NULL CHECK (duration_ms >= 0),
    distance_meters DOUBLE PRECISION NOT NULL CHECK (distance_meters >= 0),
    avg_speed_kmh DOUBLE PRECISION NOT NULL CHECK (avg_speed_kmh >= 0),
    top_speed_kmh DOUBLE PRECISION NOT NULL CHECK (top_speed_kmh >= 0),
    has_arrived BOOLEAN NOT NULL DEFAULT FALSE,
    polyline_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    legs_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, client_id)
);
CREATE INDEX IF NOT EXISTS idx_trips_user_start_time ON trips(user_id, start_time DESC);

-- 4. Daily Stats (Idempotent via applied_trip_ids)
CREATE TABLE IF NOT EXISTS daily_stats (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    stat_date DATE NOT NULL,
    total_distance_meters DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (total_distance_meters >= 0),
    total_duration_ms BIGINT NOT NULL DEFAULT 0 CHECK (total_duration_ms >= 0),
    trip_count INTEGER NOT NULL DEFAULT 0 CHECK (trip_count >= 0),
    top_speed_kmh DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (top_speed_kmh >= 0),
    applied_trip_ids TEXT[] NOT NULL DEFAULT '{}',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, stat_date)
);

-- 5. Saved Places (Favorites)
CREATE TABLE IF NOT EXISTS saved_places (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    poi_key TEXT NOT NULL,
    name TEXT NOT NULL,
    address TEXT,
    category TEXT,
    lat DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lon DOUBLE PRECISION NOT NULL CHECK (lon BETWEEN -180 AND 180),
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, poi_key)
);

-- 6. Custom Routes (User-drawn routes)
CREATE TABLE IF NOT EXISTS custom_routes (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id TEXT NOT NULL,
    name TEXT NOT NULL,
    vehicle_profile TEXT NOT NULL DEFAULT 'motorcycle',
    distance_meters DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (distance_meters >= 0),
    duration_ms BIGINT NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
    waypoints_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    polyline_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, client_id)
);

-- 7. Recent Searches
CREATE TABLE IF NOT EXISTS recent_searches (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    query TEXT NOT NULL,
    destination_json JSONB,
    searched_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, query)
);
CREATE INDEX IF NOT EXISTS idx_recent_searches_user_time ON recent_searches(user_id, searched_at DESC);

-- 8. Community Speed Limits (PostGIS GEOGRAPHY + GIST index, zero media)
CREATE TABLE IF NOT EXISTS community_speed_limits (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id TEXT NOT NULL,
    lat DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lon DOUBLE PRECISION NOT NULL CHECK (lon BETWEEN -180 AND 180),
    geom GEOGRAPHY(Point, 4326) NOT NULL,
    heading_deg DOUBLE PRECISION CHECK (heading_deg IS NULL OR (heading_deg >= 0 AND heading_deg < 360)),
    speed_limit_kmh DOUBLE PRECISION NOT NULL CHECK (speed_limit_kmh BETWEEN 10 AND 150),
    source TEXT NOT NULL CHECK (source IN ('user_manual', 'ai_offline')),
    confidence DOUBLE PRECISION NOT NULL DEFAULT 1.0 CHECK (confidence BETWEEN 0 AND 1),
    updated_at TIMESTAMPTZ NOT NULL,
    synced_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, client_id)
);
CREATE INDEX IF NOT EXISTS idx_community_speed_limits_geom ON community_speed_limits USING GIST (geom);

-- 9. Community POI Contributions (PostGIS GEOGRAPHY + GIST index, zero media)
CREATE TABLE IF NOT EXISTS community_pois (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id TEXT NOT NULL,
    action_type TEXT NOT NULL CHECK (action_type IN ('create', 'update')),
    target_poi_key TEXT,
    name TEXT NOT NULL CHECK (char_length(name) BETWEEN 1 AND 160),
    name_ascii TEXT NOT NULL,
    category TEXT,
    sub_category TEXT,
    lat DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lon DOUBLE PRECISION NOT NULL CHECK (lon BETWEEN -180 AND 180),
    geom GEOGRAPHY(Point, 4326) NOT NULL,
    address TEXT,
    street TEXT,
    house_number TEXT,
    phone TEXT,
    opening_hours TEXT,
    note TEXT,
    updated_at TIMESTAMPTZ NOT NULL,
    synced_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, client_id),
    CHECK (action_type <> 'update' OR (target_poi_key IS NOT NULL AND char_length(target_poi_key) > 0))
);
CREATE INDEX IF NOT EXISTS idx_community_pois_geom ON community_pois USING GIST (geom);
CREATE INDEX IF NOT EXISTS idx_community_pois_target_key ON community_pois(target_poi_key) WHERE target_poi_key IS NOT NULL;
-- +goose StatementEnd

-- +goose Down
-- +goose StatementBegin
DROP TABLE IF EXISTS community_pois;
DROP TABLE IF EXISTS community_speed_limits;
DROP TABLE IF EXISTS recent_searches;
DROP TABLE IF EXISTS custom_routes;
DROP TABLE IF EXISTS saved_places;
DROP TABLE IF EXISTS daily_stats;
DROP TABLE IF EXISTS trips;
DROP TABLE IF EXISTS refresh_tokens;
DROP TABLE IF EXISTS users;
-- +goose StatementEnd
