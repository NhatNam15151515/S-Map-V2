package overlay

import (
	"database/sql"
	"path/filepath"
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/consensus"
)

func ptrF64(v float64) *float64 { return &v }

func TestBuildSQLite_CreatesValidRTreeOverlay(t *testing.T) {
	outPath := filepath.Join(t.TempDir(), "community_overlay.db")

	hazards := []TrafficHazardRecord{
		{
			OsmID:        "node/101",
			HazardType:   "speed_camera",
			Lat:          10.7839,
			Lon:          106.6442,
			MaxSpeedKmh:  ptrF64(50),
			DirectionDeg: ptrF64(90),
			Name:         "Camera Âu Cơ",
		},
	}
	speeds := []consensus.ConsensusSpeedSign{
		{
			Lat:             10.7850,
			Lon:             106.6450,
			HeadingDeg:      ptrF64(92),
			SpeedLimitKmh:   50,
			ReportCount:     3,
			UniqueUserCount: 3,
			ConsensusRatio:  0.85,
			DominantSource:  "user_manual",
		},
	}
	pois := []consensus.ConsensusPoi{
		{
			ActionType:      "create",
			Name:            "Phở Hòa Pasteur",
			NameASCII:       "pho hoa pasteur",
			Lat:             10.7885,
			Lon:             106.6892,
			Category:        "food",
			Address:         "260C Pasteur",
			ReportCount:     2,
			UniqueUserCount: 2,
		},
	}

	stats, err := BuildSQLite(outPath, "overlay-20261217", hazards, speeds, pois)
	if err != nil {
		t.Fatalf("BuildSQLite failed: %v", err)
	}
	if stats.SizeBytes <= 0 || len(stats.SHA256) != 64 {
		t.Fatalf("invalid build stats: %+v", stats)
	}
	if stats.HazardsCount != 1 || stats.SpeedsCount != 1 || stats.PoisCount != 1 {
		t.Fatalf("unexpected counts: %+v", stats)
	}

	db, err := sql.Open(sqliteDriverName, outPath)
	if err != nil {
		t.Fatalf("reopen sqlite: %v", err)
	}
	defer func() { _ = db.Close() }()

	var version string
	if err := db.QueryRow(`SELECT value FROM overlay_meta WHERE key = 'version'`).Scan(&version); err != nil {
		t.Fatalf("query overlay_meta: %v", err)
	}
	if version != "overlay-20261217" {
		t.Fatalf("expected version overlay-20261217, got %q", version)
	}

	var speedKmh int
	err = db.QueryRow(`
		SELECT s.maxspeed_kmh
		FROM speed_limit_signs s
		JOIN speed_limit_signs_rtree r ON r.id = s.id
		WHERE r.min_lat >= 10.78 AND r.max_lat <= 10.79
		  AND r.min_lon >= 106.64 AND r.max_lon <= 106.65
	`).Scan(&speedKmh)
	if err != nil {
		t.Fatalf("rtree query speed_limit_signs failed: %v", err)
	}
	if speedKmh != 50 {
		t.Fatalf("expected speed 50, got %d", speedKmh)
	}

	var poiName string
	err = db.QueryRow(`
		SELECT p.name
		FROM overlay_pois p
		JOIN overlay_pois_rtree r ON r.id = p.id
		WHERE r.min_lat >= 10.78 AND r.max_lat <= 10.79
		  AND r.min_lon >= 106.68 AND r.max_lon <= 106.70
	`).Scan(&poiName)
	if err != nil {
		t.Fatalf("rtree query overlay_pois failed: %v", err)
	}
	if poiName != "Phở Hòa Pasteur" {
		t.Fatalf("expected Phở Hòa Pasteur, got %q", poiName)
	}

	var hazardType string
	err = db.QueryRow(`
		SELECT h.hazard_type
		FROM traffic_hazards h
		JOIN traffic_hazards_rtree r ON r.id = h.id
		WHERE r.min_lat >= 10.78 AND r.max_lat <= 10.79
		  AND r.min_lon >= 106.64 AND r.max_lon <= 106.65
	`).Scan(&hazardType)
	if err != nil {
		t.Fatalf("rtree query traffic_hazards failed: %v", err)
	}
	if hazardType != "speed_camera" {
		t.Fatalf("expected speed_camera, got %q", hazardType)
	}
}
