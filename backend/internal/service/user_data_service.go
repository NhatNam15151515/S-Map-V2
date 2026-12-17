package service

import (
	"context"
	"encoding/json"
	"fmt"
	"strings"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgtype"
)

const (
	MaxFavoritesPerBatch      = 100
	MaxCustomRoutesPerBatch   = 50
	MaxRecentSearchesPerBatch = 100
	DefaultRecentSearchLimit  = 30
	MaxRecentSearchLimit      = 100
	minLat                    = -90.0
	maxLat                    = 90.0
	minLon                    = -180.0
	maxLon                    = 180.0
)

type SyncFavoriteInput struct {
	PoiKey   string          `json:"poi_key"`
	Name     string          `json:"name"`
	Address  string          `json:"address,omitempty"`
	Category string          `json:"category,omitempty"`
	Lat      float64         `json:"lat"`
	Lon      float64         `json:"lon"`
	Metadata json.RawMessage `json:"metadata,omitempty"`
}

type SyncCustomRouteInput struct {
	ClientID       string          `json:"client_id"`
	Name           string          `json:"name"`
	VehicleProfile string          `json:"vehicle_profile,omitempty"`
	DistanceMeters float64         `json:"distance_meters"`
	DurationMs     int64           `json:"duration_ms"`
	Waypoints      json.RawMessage `json:"waypoints,omitempty"`
	Polyline       json.RawMessage `json:"polyline,omitempty"`
}

type SyncRecentSearchInput struct {
	Query       string          `json:"query"`
	Destination json.RawMessage `json:"destination,omitempty"`
	SearchedAt  time.Time       `json:"searched_at"`
}

type UserDataService struct {
	store repo.Store
}

func NewUserDataService(store repo.Store) *UserDataService {
	return &UserDataService{store: store}
}

func (s *UserDataService) SyncFavorites(ctx context.Context, userID uuid.UUID, items []SyncFavoriteInput) ([]string, error) {
	if len(items) == 0 || len(items) > MaxFavoritesPerBatch {
		return nil, ValidationError{Field: "favorites"}
	}
	for _, item := range items {
		if strings.TrimSpace(item.PoiKey) == "" {
			return nil, ValidationError{Field: "poi_key"}
		}
		if strings.TrimSpace(item.Name) == "" {
			return nil, ValidationError{Field: "name"}
		}
		if !isValidLatLon(item.Lat, item.Lon) {
			return nil, ValidationError{Field: "coordinates"}
		}
	}

	syncedKeys := make([]string, 0, len(items))
	err := s.store.ExecTx(ctx, func(q repo.Querier) error {
		for _, item := range items {
			key := strings.TrimSpace(item.PoiKey)
			if _, err := q.UpsertSavedPlace(ctx, repo.UpsertSavedPlaceParams{
				UserID:       userID,
				PoiKey:       key,
				Name:         strings.TrimSpace(item.Name),
				Address:      optionalText(item.Address),
				Category:     optionalText(item.Category),
				Lat:          item.Lat,
				Lon:          item.Lon,
				MetadataJson: normalizeJSONObject(item.Metadata),
			}); err != nil {
				return fmt.Errorf("upsert saved place %s: %w", key, err)
			}
			syncedKeys = append(syncedKeys, key)
		}
		return nil
	})
	if err != nil {
		return nil, err
	}
	return syncedKeys, nil
}

func (s *UserDataService) ListFavorites(ctx context.Context, userID uuid.UUID) ([]repo.SavedPlace, error) {
	return s.store.ListSavedPlacesByUser(ctx, userID)
}

func (s *UserDataService) DeleteFavorite(ctx context.Context, userID uuid.UUID, poiKey string) error {
	clean := strings.TrimSpace(poiKey)
	if clean == "" {
		return ValidationError{Field: "poi_key"}
	}
	return s.store.DeleteSavedPlace(ctx, repo.DeleteSavedPlaceParams{
		UserID: userID,
		PoiKey: clean,
	})
}

func (s *UserDataService) SyncCustomRoutes(ctx context.Context, userID uuid.UUID, items []SyncCustomRouteInput) ([]string, error) {
	if len(items) == 0 || len(items) > MaxCustomRoutesPerBatch {
		return nil, ValidationError{Field: "custom_routes"}
	}
	for _, item := range items {
		if strings.TrimSpace(item.ClientID) == "" {
			return nil, ValidationError{Field: "client_id"}
		}
		if strings.TrimSpace(item.Name) == "" {
			return nil, ValidationError{Field: "name"}
		}
		if item.DistanceMeters < 0 {
			return nil, ValidationError{Field: "distance_meters"}
		}
		if item.DurationMs < 0 {
			return nil, ValidationError{Field: "duration_ms"}
		}
	}

	syncedIDs := make([]string, 0, len(items))
	err := s.store.ExecTx(ctx, func(q repo.Querier) error {
		for _, item := range items {
			cid := strings.TrimSpace(item.ClientID)
			profile := strings.TrimSpace(item.VehicleProfile)
			if profile == "" {
				profile = defaultVehicleProfile
			}
			if _, err := q.UpsertCustomRoute(ctx, repo.UpsertCustomRouteParams{
				UserID:         userID,
				ClientID:       cid,
				Name:           strings.TrimSpace(item.Name),
				VehicleProfile: profile,
				DistanceMeters: item.DistanceMeters,
				DurationMs:     item.DurationMs,
				WaypointsJson:  normalizeJSONArray(item.Waypoints),
				PolylineJson:   normalizeJSONArray(item.Polyline),
			}); err != nil {
				return fmt.Errorf("upsert custom route %s: %w", cid, err)
			}
			syncedIDs = append(syncedIDs, cid)
		}
		return nil
	})
	if err != nil {
		return nil, err
	}
	return syncedIDs, nil
}

func (s *UserDataService) ListCustomRoutes(ctx context.Context, userID uuid.UUID) ([]repo.CustomRoute, error) {
	return s.store.ListCustomRoutesByUser(ctx, userID)
}

func (s *UserDataService) DeleteCustomRoute(ctx context.Context, userID uuid.UUID, clientID string) error {
	clean := strings.TrimSpace(clientID)
	if clean == "" {
		return ValidationError{Field: "client_id"}
	}
	return s.store.DeleteCustomRoute(ctx, repo.DeleteCustomRouteParams{
		UserID:   userID,
		ClientID: clean,
	})
}

func (s *UserDataService) SyncRecentSearches(ctx context.Context, userID uuid.UUID, items []SyncRecentSearchInput) (int, error) {
	if len(items) == 0 || len(items) > MaxRecentSearchesPerBatch {
		return 0, ValidationError{Field: "recent_searches"}
	}
	for _, item := range items {
		if strings.TrimSpace(item.Query) == "" {
			return 0, ValidationError{Field: "query"}
		}
	}

	err := s.store.ExecTx(ctx, func(q repo.Querier) error {
		for _, item := range items {
			ts := item.SearchedAt.UTC()
			if ts.IsZero() {
				ts = time.Now().UTC()
			}
			var dest []byte
			if trimmed := strings.TrimSpace(string(item.Destination)); trimmed != "" && trimmed != "null" {
				dest = item.Destination
			}
			if _, err := q.UpsertRecentSearch(ctx, repo.UpsertRecentSearchParams{
				UserID:          userID,
				Query:           strings.TrimSpace(item.Query),
				DestinationJson: dest,
				SearchedAt:      pgtype.Timestamptz{Time: ts, Valid: true},
			}); err != nil {
				return fmt.Errorf("upsert recent search: %w", err)
			}
		}
		return nil
	})
	if err != nil {
		return 0, err
	}
	return len(items), nil
}

func (s *UserDataService) ListRecentSearches(ctx context.Context, userID uuid.UUID, limit int32) ([]repo.RecentSearch, error) {
	if limit <= 0 {
		limit = DefaultRecentSearchLimit
	}
	if limit > MaxRecentSearchLimit {
		limit = MaxRecentSearchLimit
	}
	return s.store.ListRecentSearchesByUser(ctx, repo.ListRecentSearchesByUserParams{
		UserID: userID,
		Limit:  limit,
	})
}

func isValidLatLon(lat, lon float64) bool {
	return lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon
}

func optionalText(val string) pgtype.Text {
	trimmed := strings.TrimSpace(val)
	return pgtype.Text{String: trimmed, Valid: trimmed != ""}
}

func normalizeJSONObject(raw json.RawMessage) []byte {
	trimmed := strings.TrimSpace(string(raw))
	if trimmed == "" || trimmed == "null" {
		return []byte("{}")
	}
	return raw
}
