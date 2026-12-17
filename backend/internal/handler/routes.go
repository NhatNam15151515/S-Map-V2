package handler

import (
	"log/slog"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	appMiddleware "github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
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
	RouteSyncTrips          = "/sync/trips"
	RouteTrips              = "/trips"
	RouteStatsDaily         = "/stats/daily"
	RouteSyncFavorites      = "/sync/favorites"
	RouteFavorites          = "/favorites"
	RouteFavoriteByKey      = "/favorites/{poiKey}"
	RouteSyncCustomRoutes   = "/sync/custom-routes"
	RouteCustomRoutes       = "/custom-routes"
	RouteCustomRouteByID    = "/custom-routes/{id}"
	RouteSyncRecentSearches = "/sync/recent-searches"
	RouteRecentSearches     = "/recent-searches"
	RouteSyncSpeedLimits    = "/sync/speed-limits"
	RouteSyncPois        = "/sync/pois"
	RouteMapsManifest       = "/maps/manifest"
	RouteMapsProvinces      = "/maps/provinces"
	RouteMapsProvinceByCode = "/maps/provinces/{code}"
)

// RouterDeps groups optional service dependencies injected into the HTTP router.
type RouterDeps struct {
	AuthService              *service.AuthService
	TokenManager             *service.TokenManager
	TripSyncService          *service.TripSyncService
	UserDataService          *service.UserDataService
	CommunitySpeedService    *service.CommunitySpeedService
	CommunityPoiService      *service.CommunityPoiService
	MapsManifestService      *service.MapsManifestService
	ProvincesManifestService *service.ProvincesManifestService
}

// NewRouter constructs the root HTTP router with standard security, logging, and error handling.
func NewRouter(cfg config.Config, logger *slog.Logger, deps ...RouterDeps) http.Handler {
	var d RouterDeps
	if len(deps) > 0 {
		d = deps[0]
	}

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

	r.Route(RouteAPIV1Prefix, func(v1 chi.Router) {
		if d.AuthService != nil {
			authHandler := NewAuthHandler(d.AuthService)
			v1.Post(RouteAuthGoogle, authHandler.SignInWithGoogle)
			v1.Post(RouteAuthRefresh, authHandler.Refresh)
			v1.Post(RouteAuthLogout, authHandler.Logout)
		}

		if d.MapsManifestService != nil || d.ProvincesManifestService != nil {
			mapsHandler := NewMapsHandler(d.MapsManifestService, d.ProvincesManifestService)
			if d.MapsManifestService != nil {
				v1.Get(RouteMapsManifest, mapsHandler.GetManifest)
			}
			if d.ProvincesManifestService != nil {
				v1.Get(RouteMapsProvinces, mapsHandler.ListProvinces)
				v1.Get(RouteMapsProvinceByCode, mapsHandler.GetProvinceByCode)
			}
		}

		if d.TokenManager != nil {
			v1.Group(func(authed chi.Router) {
				authed.Use(appMiddleware.RequireAuth(d.TokenManager))

				if d.TripSyncService != nil {
					tripsHandler := NewTripsHandler(d.TripSyncService)
					authed.Post(RouteSyncTrips, tripsHandler.SyncTrips)
					authed.Get(RouteTrips, tripsHandler.ListTrips)
					authed.Get(RouteStatsDaily, tripsHandler.ListDailyStats)
				}

				if d.UserDataService != nil {
					udHandler := NewUserDataHandler(d.UserDataService)
					authed.Post(RouteSyncFavorites, udHandler.SyncFavorites)
					authed.Get(RouteFavorites, udHandler.ListFavorites)
					authed.Delete(RouteFavoriteByKey, udHandler.DeleteFavorite)
					authed.Post(RouteSyncCustomRoutes, udHandler.SyncCustomRoutes)
					authed.Get(RouteCustomRoutes, udHandler.ListCustomRoutes)
					authed.Delete(RouteCustomRouteByID, udHandler.DeleteCustomRoute)
					authed.Post(RouteSyncRecentSearches, udHandler.SyncRecentSearches)
					authed.Get(RouteRecentSearches, udHandler.ListRecentSearches)
				}

				if d.CommunitySpeedService != nil {
					speedHandler := NewCommunitySpeedHandler(d.CommunitySpeedService)
					authed.Post(RouteSyncSpeedLimits, speedHandler.SyncSpeedLimits)
				}

				if d.CommunityPoiService != nil {
					poiHandler := NewCommunityPoiHandler(d.CommunityPoiService)
					authed.Post(RouteSyncPois, poiHandler.SyncPois)
				}
			})
		}
	})

	return r
}
