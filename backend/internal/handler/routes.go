package handler

import (
	"log/slog"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	appMiddleware "github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/go-chi/chi/v5"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

// Centralized HTTP route path constants (zero scattered magic strings).
const (
	RouteHealthz         = "/healthz"
	RouteAPIV1Prefix     = "/v1"
	RouteAuthGoogle      = "/auth/google"
	RouteAuthRefresh     = "/auth/refresh"
	RouteAuthLogout      = "/auth/logout"
	RouteSyncTrips       = "/sync/trips"
	RouteSyncSpeedLimits = "/sync/speed-limits"
	RouteSyncPois        = "/sync/pois"
	RouteMapsManifest    = "/maps/manifest"
	RouteMapsProvinces   = "/maps/provinces"
)

// NewRouter constructs the root HTTP router with standard security, logging, and error handling.
func NewRouter(cfg config.Config, logger *slog.Logger) http.Handler {
	r := chi.NewRouter()
	limiter := appMiddleware.NewRateLimiter(cfg.RateLimit.RequestsPerSecond, cfg.RateLimit.Burst)

	r.Use(chiMiddleware.RequestID)
	r.Use(chiMiddleware.RealIP)
	r.Use(chiMiddleware.Recoverer)
	r.Use(appMiddleware.RequestLogger(logger))
	r.Use(limiter.Middleware)
	r.Use(appMiddleware.MaxBodyBytes(cfg.HTTP.MaxBodyBytes))

	r.NotFound(func(w http.ResponseWriter, r *http.Request) {
		apierr.WriteError(
			w,
			http.StatusNotFound,
			apierr.CodeNotFound,
			"",
			chiMiddleware.GetReqID(r.Context()),
		)
	})

	healthHandler := NewHealthHandler(cfg.AppName, cfg.AppEnv)
	r.Get(RouteHealthz, healthHandler.GetHealth)

	return r
}
