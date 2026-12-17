package repo_test

import (
	"context"
	"os"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/database"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/jackc/pgx/v5/pgtype"
)

// Compile-time check that SQLStore satisfies Store and Querier.
var _ repo.Store = (*repo.SQLStore)(nil)

func TestPostGISQueries_Integration(t *testing.T) {
	dsn := os.Getenv("TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("TEST_DATABASE_URL not set; skipping live PostGIS integration test")
	}

	ctx := context.Background()
	pool, err := database.NewPool(ctx, config.DatabaseConfig{
		URL:      dsn,
		MaxConns: 4,
		MinConns: 1,
	})
	if err != nil {
		t.Fatalf("connect test db: %v", err)
	}
	defer pool.Close()

	store := repo.NewSQLStore(pool)
	user, err := store.UpsertUserByGoogleSub(ctx, repo.UpsertUserByGoogleSubParams{
		GoogleSub:   "test-google-sub-b3",
		Email:       pgtype.Text{String: "b3@smap.test", Valid: true},
		DisplayName: "B3 Tester",
	})
	if err != nil {
		t.Fatalf("upsert user: %v", err)
	}

	now := time.Now().UTC()
	_, err = store.UpsertCommunitySpeedLimit(ctx, repo.UpsertCommunitySpeedLimitParams{
		UserID:        user.ID,
		ClientID:      "sl_b3_1",
		Lat:           10.7765,
		Lon:           106.7012,
		HeadingDeg:    pgtype.Float8{Float64: 90.0, Valid: true},
		SpeedLimitKmh: 50.0,
		Source:        "user_manual",
		Confidence:    1.0,
		UpdatedAt:     pgtype.Timestamptz{Time: now, Valid: true},
	})
	if err != nil {
		t.Fatalf("upsert speed limit: %v", err)
	}

	nearby, err := store.FindCommunitySpeedLimitsNear(ctx, repo.FindCommunitySpeedLimitsNearParams{
		Lon:     106.70125,
		Lat:     10.77652,
		RadiusM: 30.0,
	})
	if err != nil {
		t.Fatalf("find nearby speed limits: %v", err)
	}
	if len(nearby) == 0 {
		t.Fatal("expected at least 1 nearby speed limit within 30m")
	}
}
