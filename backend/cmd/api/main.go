package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/database"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/handler"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/storage"
)

func main() {
	logger := slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{
		Level: slog.LevelInfo,
	}))

	cfg, err := config.Load()
	if err != nil {
		logger.Error("config_load_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}

	pool, err := database.NewPool(context.Background(), cfg.Database)
	if err != nil {
		logger.Error("database_connect_failed", slog.String("error", err.Error()))
		os.Exit(1)
	}
	defer pool.Close()

	store := repo.NewSQLStore(pool)
	tokenManager := service.NewTokenManager(
		cfg.Auth.JWTSecret,
		cfg.AppName,
		cfg.Auth.AccessTTL,
		cfg.Auth.RefreshTTL,
	)
	googleVerifier := service.NewGoogleIDTokenVerifier(cfg.Auth.GoogleClientID)
	authService := service.NewAuthService(store, tokenManager, googleVerifier)
	tripSyncService := service.NewTripSyncService(store)
	userDataService := service.NewUserDataService(store)
	communitySpeedService := service.NewCommunitySpeedService(store)
	communityPoiService := service.NewCommunityPoiService(store)

	var mapsManifestService *service.MapsManifestService
	var provincesManifestService *service.ProvincesManifestService
	if cfg.R2.IsConfigured() {
		r2Client, r2Err := storage.NewR2Client(cfg.R2)
		if r2Err != nil {
			logger.Error("r2_client_init_failed", slog.String("error", r2Err.Error()))
			os.Exit(1)
		}
		mapsManifestService = service.NewMapsManifestService(r2Client, cfg.R2.ManifestKey)
		provincesManifestService = service.NewProvincesManifestService(
			r2Client,
			cfg.R2.ProvincesManifestKey,
			cfg.R2.ProvincesPrefix,
		)
	} else {
		logger.Warn("r2_storage_not_configured", slog.String("route", handler.RouteMapsManifest))
	}

	router := handler.NewRouter(cfg, logger, handler.RouterDeps{
		AuthService:              authService,
		TokenManager:             tokenManager,
		TripSyncService:          tripSyncService,
		UserDataService:          userDataService,
		CommunitySpeedService:    communitySpeedService,
		CommunityPoiService:      communityPoiService,
		MapsManifestService:      mapsManifestService,
		ProvincesManifestService: provincesManifestService,
	})
	server := &http.Server{
		Addr:         cfg.HTTP.Address(),
		Handler:      router,
		ReadTimeout:  cfg.HTTP.ReadTimeout,
		WriteTimeout: cfg.HTTP.WriteTimeout,
		IdleTimeout:  cfg.HTTP.IdleTimeout,
	}

	errCh := make(chan error, 1)
	go func() {
		logger.Info("server_starting",
			slog.String("service", cfg.AppName),
			slog.String("env", cfg.AppEnv),
			slog.String("addr", cfg.HTTP.Address()),
		)
		if serveErr := server.ListenAndServe(); serveErr != nil && !errors.Is(serveErr, http.ErrServerClosed) {
			errCh <- serveErr
		}
	}()

	sigCtx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	select {
	case serveErr := <-errCh:
		logger.Error("server_failed", slog.String("error", serveErr.Error()))
		os.Exit(1)
	case <-sigCtx.Done():
		logger.Info("server_shutting_down")
	}

	shutdownCtx, cancel := context.WithTimeout(context.Background(), cfg.HTTP.ShutdownTimeout)
	defer cancel()

	if shutdownErr := server.Shutdown(shutdownCtx); shutdownErr != nil {
		logger.Error("server_shutdown_failed", slog.String("error", shutdownErr.Error()))
		os.Exit(1)
	}
	logger.Info("server_stopped")
}
