package overlay

import (
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strconv"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/consensus"
	_ "modernc.org/sqlite"
)

const (
	sqliteDriverName = "sqlite"
	overlayDirPerm   = 0o750
)

type TrafficHazardRecord struct {
	OsmID        string
	HazardType   string
	Lat          float64
	Lon          float64
	MaxSpeedKmh  *float64
	DirectionDeg *float64
	Name         string
}

type BuildStats struct {
	OutputPath   string
	Version      string
	SizeBytes    int64
	SHA256       string
	HazardsCount int
	SpeedsCount  int
	PoisCount    int
}

const overlaySchemaSQL = `
CREATE TABLE IF NOT EXISTS overlay_meta (
	key TEXT PRIMARY KEY,
	value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS traffic_hazards (
	id INTEGER PRIMARY KEY AUTOINCREMENT,
	osm_id TEXT,
	hazard_type TEXT NOT NULL,
	lat REAL NOT NULL,
	lon REAL NOT NULL,
	max_speed_kmh REAL,
	direction_deg REAL,
	name TEXT
);

CREATE VIRTUAL TABLE IF NOT EXISTS traffic_hazards_rtree USING rtree(
	id, min_lat, max_lat, min_lon, max_lon
);

CREATE TABLE IF NOT EXISTS speed_limit_signs (
	id INTEGER PRIMARY KEY AUTOINCREMENT,
	lat REAL NOT NULL,
	lon REAL NOT NULL,
	maxspeed_kmh INTEGER NOT NULL,
	heading_deg REAL,
	source TEXT NOT NULL,
	sample_count INTEGER NOT NULL DEFAULT 1,
	confidence REAL NOT NULL DEFAULT 1.0
);

CREATE VIRTUAL TABLE IF NOT EXISTS speed_limit_signs_rtree USING rtree(
	id, min_lat, max_lat, min_lon, max_lon
);

CREATE TABLE IF NOT EXISTS overlay_pois (
	id INTEGER PRIMARY KEY AUTOINCREMENT,
	osm_id TEXT,
	name TEXT NOT NULL,
	name_ascii TEXT NOT NULL,
	category TEXT,
	sub_category TEXT,
	lat REAL NOT NULL,
	lon REAL NOT NULL,
	address TEXT,
	street TEXT,
	housenumber TEXT,
	prominence INTEGER NOT NULL DEFAULT 5
);

CREATE VIRTUAL TABLE IF NOT EXISTS overlay_pois_rtree USING rtree(
	id, min_lat, max_lat, min_lon, max_lon
);
`

// BuildSQLite atomically generates a lightweight community_overlay.db with R*Tree indexes and returns its SHA-256.
func BuildSQLite(
	outputPath string,
	version string,
	hazards []TrafficHazardRecord,
	speeds []consensus.ConsensusSpeedSign,
	pois []consensus.ConsensusPoi,
) (BuildStats, error) {
	if err := os.MkdirAll(filepath.Dir(outputPath), overlayDirPerm); err != nil {
		return BuildStats{}, fmt.Errorf("create output directory: %w", err)
	}
	tmpPath := outputPath + ".tmp"
	_ = os.Remove(tmpPath)

	db, err := sql.Open(sqliteDriverName, tmpPath)
	if err != nil {
		return BuildStats{}, fmt.Errorf("open temp sqlite: %w", err)
	}

	writeErr := populateOverlayDB(db, version, hazards, speeds, pois)
	closeErr := db.Close()
	if writeErr != nil {
		_ = os.Remove(tmpPath)
		return BuildStats{}, writeErr
	}
	if closeErr != nil {
		_ = os.Remove(tmpPath)
		return BuildStats{}, fmt.Errorf("close sqlite: %w", closeErr)
	}

	_ = os.Remove(outputPath)
	if err := os.Rename(tmpPath, outputPath); err != nil {
		return BuildStats{}, fmt.Errorf("atomic rename overlay db: %w", err)
	}

	size, sum, err := fileSizeAndSHA256(outputPath)
	if err != nil {
		return BuildStats{}, err
	}

	return BuildStats{
		OutputPath:   outputPath,
		Version:      version,
		SizeBytes:    size,
		SHA256:       sum,
		HazardsCount: len(hazards),
		SpeedsCount:  len(speeds),
		PoisCount:    len(pois),
	}, nil
}

func populateOverlayDB(
	db *sql.DB,
	version string,
	hazards []TrafficHazardRecord,
	speeds []consensus.ConsensusSpeedSign,
	pois []consensus.ConsensusPoi,
) error {
	ctx := context.Background()
	if _, err := db.ExecContext(ctx, overlaySchemaSQL); err != nil {
		return fmt.Errorf("init overlay schema: %w", err)
	}

	tx, err := db.BeginTx(ctx, nil)
	if err != nil {
		return fmt.Errorf("begin sqlite tx: %w", err)
	}
	defer func() { _ = tx.Rollback() }()

	for _, h := range hazards {
		res, err := tx.ExecContext(
			ctx,
			`INSERT INTO traffic_hazards (osm_id, hazard_type, lat, lon, max_speed_kmh, direction_deg, name) VALUES (?, ?, ?, ?, ?, ?, ?)`,
			h.OsmID, h.HazardType, h.Lat, h.Lon, h.MaxSpeedKmh, h.DirectionDeg, h.Name,
		)
		if err != nil {
			return fmt.Errorf("insert traffic hazard: %w", err)
		}
		id, _ := res.LastInsertId()
		if _, err := tx.ExecContext(
			ctx,
			`INSERT INTO traffic_hazards_rtree (id, min_lat, max_lat, min_lon, max_lon) VALUES (?, ?, ?, ?, ?)`,
			id, h.Lat, h.Lat, h.Lon, h.Lon,
		); err != nil {
			return fmt.Errorf("insert hazard rtree: %w", err)
		}
	}

	for _, s := range speeds {
		res, err := tx.ExecContext(
			ctx,
			`INSERT INTO speed_limit_signs (lat, lon, maxspeed_kmh, heading_deg, source, sample_count, confidence) VALUES (?, ?, ?, ?, ?, ?, ?)`,
			s.Lat, s.Lon, s.SpeedLimitKmh, s.HeadingDeg, "community_"+s.DominantSource, s.ReportCount, s.ConsensusRatio,
		)
		if err != nil {
			return fmt.Errorf("insert speed limit sign: %w", err)
		}
		id, _ := res.LastInsertId()
		if _, err := tx.ExecContext(
			ctx,
			`INSERT INTO speed_limit_signs_rtree (id, min_lat, max_lat, min_lon, max_lon) VALUES (?, ?, ?, ?, ?)`,
			id, s.Lat, s.Lat, s.Lon, s.Lon,
		); err != nil {
			return fmt.Errorf("insert speed sign rtree: %w", err)
		}
	}

	for _, p := range pois {
		osmID := p.TargetPoiKey
		if osmID == "" {
			osmID = fmt.Sprintf("community:%.5f:%.5f", p.Lat, p.Lon)
		}
		res, err := tx.ExecContext(
			ctx,
			`INSERT INTO overlay_pois (osm_id, name, name_ascii, category, sub_category, lat, lon, address, street, housenumber, prominence) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 5)`,
			osmID, p.Name, p.NameASCII, p.Category, p.SubCategory, p.Lat, p.Lon, p.Address, p.Street, p.HouseNumber,
		)
		if err != nil {
			return fmt.Errorf("insert overlay poi: %w", err)
		}
		id, _ := res.LastInsertId()
		if _, err := tx.ExecContext(
			ctx,
			`INSERT INTO overlay_pois_rtree (id, min_lat, max_lat, min_lon, max_lon) VALUES (?, ?, ?, ?, ?)`,
			id, p.Lat, p.Lat, p.Lon, p.Lon,
		); err != nil {
			return fmt.Errorf("insert overlay poi rtree: %w", err)
		}
	}

	meta := map[string]string{
		"version":           version,
		"built_at":          time.Now().UTC().Format(time.RFC3339),
		"hazards_count":     strconv.Itoa(len(hazards)),
		"speed_signs_count": strconv.Itoa(len(speeds)),
		"pois_count":        strconv.Itoa(len(pois)),
	}
	for k, v := range meta {
		if _, err := tx.ExecContext(ctx, `INSERT OR REPLACE INTO overlay_meta (key, value) VALUES (?, ?)`, k, v); err != nil {
			return fmt.Errorf("insert overlay meta %s: %w", k, err)
		}
	}

	if err := tx.Commit(); err != nil {
		return fmt.Errorf("commit sqlite tx: %w", err)
	}
	return nil
}

func fileSizeAndSHA256(path string) (int64, string, error) {
	f, err := os.Open(filepath.Clean(path)) //nolint:gosec // path is an internal overlay output file
	if err != nil {
		return 0, "", fmt.Errorf("open built overlay: %w", err)
	}
	defer func() { _ = f.Close() }()

	h := sha256.New()
	n, err := io.Copy(h, f)
	if err != nil {
		return 0, "", fmt.Errorf("hash overlay: %w", err)
	}
	return n, hex.EncodeToString(h.Sum(nil)), nil
}
