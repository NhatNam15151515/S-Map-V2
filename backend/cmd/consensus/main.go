package main

import (
	"context"
	"flag"
	"log/slog"
	"os"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/consensus"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/database"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/overlay"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/storage"
)

func main() {
	outputPath := flag.String("output", "tmp/community_overlay.db", "Output SQLite overlay file path")
	version := flag.String("version", "overlay-"+time.Now().UTC().Format("20060102"), "Overlay pack version tag")
	uploadR2 := flag.Bool("upload-r2", false, "Upload generated overlay and update manifest.json on Cloudflare R2")
	flag.Parse()

	logger := slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo}))

	cfg, err := config.Load()
	if err != nil {
		logger.Error("config_load_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}

	ctx := context.Background()
	pool, err := database.NewPool(ctx, cfg.Database)
	if err != nil {
		logger.Error("database_connect_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}
	defer pool.Close()

	store := repo.NewSQLStore(pool)
	speedReports, err := store.ListAllCommunitySpeedLimits(ctx)
	if err != nil {
		logger.Error("list_speed_limits_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}
	poiReports, err := store.ListAllCommunityPois(ctx)
	if err != nil {
		logger.Error("list_pois_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}

	acceptedSpeeds := consensus.AggregateSpeedLimits(speedReports, cfg.Consensus)
	acceptedPois := consensus.AggregatePois(poiReports, cfg.Consensus)

	stats, err := overlay.BuildSQLite(*outputPath, *version, nil, acceptedSpeeds, acceptedPois)
	if err != nil {
		logger.Error("build_overlay_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}

	logger.Info("consensus_overlay_built",
		slog.String("version", stats.Version),
		slog.String("output", stats.OutputPath),
		slog.Int64("size_bytes", stats.SizeBytes),
		slog.String("sha256", stats.SHA256),
		slog.Int("speed_signs", stats.SpeedsCount),
		slog.Int("pois", stats.PoisCount),
	)

	if *uploadR2 {
		r2Client, r2Err := storage.NewR2Client(cfg.R2)
		if r2Err != nil {
			logger.Error("r2_client_init_failed", slog.String("error", r2Err.Error()))
			os.Exit(1)
		}
		manifestSvc := service.NewMapsManifestService(r2Client, cfg.R2.ManifestKey)
		manifest, pubErr := manifestSvc.PublishOverlay(ctx, service.PublishOverlayInput{
			LocalPath:    stats.OutputPath,
			OverlayKey:   cfg.R2.OverlayKey,
			Version:      stats.Version,
			SizeBytes:    stats.SizeBytes,
			SHA256:       stats.SHA256,
			HazardsCount: stats.HazardsCount,
			SpeedsCount:  stats.SpeedsCount,
			PoisCount:    stats.PoisCount,
		})
		if pubErr != nil {
			logger.Error("r2_publish_overlay_failed", slog.String("error", pubErr.Error()))
			os.Exit(1)
		}
		logger.Info("overlay_published_to_r2",
			slog.String("manifest_key", cfg.R2.ManifestKey),
			slog.String("overlay_key", cfg.R2.OverlayKey),
			slog.String("overlay_url", manifest.OverlayPack.URL),
		)
	}
}
