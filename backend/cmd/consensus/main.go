package main

import (
	"context"
	"flag"
	"fmt"
	"log/slog"
	"os"
	"path/filepath"
	"strings"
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
	provincesOutDir := flag.String("provinces-out-dir", "", "Optional directory to also export per-province overlay_<code>.db files")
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

		if *provincesOutDir != "" {
			provSvc := service.NewProvincesManifestService(r2Client, cfg.R2.ProvincesManifestKey, cfg.R2.ProvincesPrefix)
			provManifest, pErr := provSvc.ListProvinces(ctx)
			if pErr != nil {
				logger.Error("list_provinces_manifest_failed", slog.String("error", pErr.Error()))
				os.Exit(1)
			}
			for _, prov := range provManifest.Provinces {
				bbox := consensus.BBox(prov.BBox)
				pSpeeds := consensus.FilterSpeedSignsByBBox(acceptedSpeeds, bbox)
				pPois := consensus.FilterPoisByBBox(acceptedPois, bbox)
				localFile := filepath.Join(*provincesOutDir, fmt.Sprintf("overlay_%s.db", strings.ToLower(prov.Code)))
				pStats, bErr := overlay.BuildSQLite(localFile, *version, nil, pSpeeds, pPois)
				if bErr != nil {
					logger.Error("build_province_overlay_failed", slog.String("code", prov.Code), slog.String("error", bErr.Error()))
					os.Exit(1)
				}
				if _, pubProvErr := provSvc.PublishProvinceOverlay(ctx, prov.Code, service.PublishOverlayInput{
					LocalPath:    pStats.OutputPath,
					Version:      pStats.Version,
					SizeBytes:    pStats.SizeBytes,
					SHA256:       pStats.SHA256,
					HazardsCount: pStats.HazardsCount,
					SpeedsCount:  pStats.SpeedsCount,
					PoisCount:    pStats.PoisCount,
				}); pubProvErr != nil {
					logger.Error("publish_province_overlay_failed", slog.String("code", prov.Code), slog.String("error", pubProvErr.Error()))
					os.Exit(1)
				}
			}
			logger.Info("province_overlays_published", slog.Int("provinces", len(provManifest.Provinces)))
		}
	}
}
