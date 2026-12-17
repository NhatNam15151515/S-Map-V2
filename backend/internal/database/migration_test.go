package database_test

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestInitSchemaMigration_ContainsPostGISAndAllTables(t *testing.T) {
	migrationPath := filepath.Join("..", "..", "sql", "migrations", "001_init_schema.sql")
	raw, err := os.ReadFile(migrationPath)
	if err != nil {
		t.Fatalf("read migration file: %v", err)
	}
	sql := string(raw)

	requiredFragments := []string{
		"-- +goose Up",
		"-- +goose Down",
		"CREATE EXTENSION IF NOT EXISTS postgis;",
		"CREATE TABLE IF NOT EXISTS users",
		"CREATE TABLE IF NOT EXISTS refresh_tokens",
		"CREATE TABLE IF NOT EXISTS trips",
		"CREATE TABLE IF NOT EXISTS daily_stats",
		"CREATE TABLE IF NOT EXISTS saved_places",
		"CREATE TABLE IF NOT EXISTS custom_routes",
		"CREATE TABLE IF NOT EXISTS recent_searches",
		"CREATE TABLE IF NOT EXISTS community_speed_limits",
		"CREATE TABLE IF NOT EXISTS community_pois",
		"GEOGRAPHY(Point, 4326)",
		"USING GIST (geom)",
		"UNIQUE (user_id, client_id)",
	}

	for _, fragment := range requiredFragments {
		if !strings.Contains(sql, fragment) {
			t.Errorf("migration missing required fragment: %q", fragment)
		}
	}
}
