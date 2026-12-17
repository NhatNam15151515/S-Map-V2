package service

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgtype"
)

const (
	MaxTripsPerBatch      = 100
	DefaultTripsPageLimit = 50
	MaxTripsPageLimit     = 100
	DefaultStatsDaysLimit = 90
	MaxStatsDaysLimit     = 366
	defaultVehicleProfile = "motorcycle"
)

var ErrInvalidInput = errors.New("invalid input")

// ValidationError carries the exact field name for canonical apierr responses.
type ValidationError struct {
	Field string
}

func (e ValidationError) Error() string {
	return fmt.Sprintf("invalid field: %s", e.Field)
}

func (e ValidationError) Unwrap() error {
	return ErrInvalidInput
}

type SyncTripInput struct {
	ClientID        string          `json:"client_id"`
	OriginName      string          `json:"origin_name"`
	DestinationName string          `json:"destination_name"`
	VehicleProfile  string          `json:"vehicle_profile"`
	StartTime       time.Time       `json:"start_time"`
	EndTime         time.Time       `json:"end_time"`
	DurationMs      int64           `json:"duration_ms"`
	DistanceMeters  float64         `json:"distance_meters"`
	AvgSpeedKmh     float64         `json:"avg_speed_kmh"`
	TopSpeedKmh     float64         `json:"top_speed_kmh"`
	HasArrived      bool            `json:"has_arrived"`
	Polyline        json.RawMessage `json:"polyline,omitempty"`
	Legs            json.RawMessage `json:"legs,omitempty"`
}

type SyncTripsResult struct {
	SyncedClientIDs []string `json:"synced_client_ids"`
	Count           int      `json:"count"`
}

type TripSyncService struct {
	store repo.Store
}

func NewTripSyncService(store repo.Store) *TripSyncService {
	return &TripSyncService{store: store}
}

func (s *TripSyncService) SyncTripsBatch(ctx context.Context, userID uuid.UUID, inputs []SyncTripInput) (SyncTripsResult, error) {
	if len(inputs) == 0 || len(inputs) > MaxTripsPerBatch {
		return SyncTripsResult{}, ValidationError{Field: "trips"}
	}

	for _, item := range inputs {
		if err := validateTripInput(item); err != nil {
			return SyncTripsResult{}, err
		}
	}

	syncedIDs := make([]string, 0, len(inputs))
	err := s.store.ExecTx(ctx, func(q repo.Querier) error {
		for _, item := range inputs {
			clientID := strings.TrimSpace(item.ClientID)
			profile := strings.TrimSpace(item.VehicleProfile)
			if profile == "" {
				profile = defaultVehicleProfile
			}
			polyline := normalizeJSONArray(item.Polyline)
			legs := normalizeJSONArray(item.Legs)

			if _, err := q.UpsertTrip(ctx, repo.UpsertTripParams{
				UserID:          userID,
				ClientID:        clientID,
				OriginName:      strings.TrimSpace(item.OriginName),
				DestinationName: strings.TrimSpace(item.DestinationName),
				VehicleProfile:  profile,
				StartTime:       pgtype.Timestamptz{Time: item.StartTime.UTC(), Valid: true},
				EndTime:         pgtype.Timestamptz{Time: item.EndTime.UTC(), Valid: true},
				DurationMs:      item.DurationMs,
				DistanceMeters:  item.DistanceMeters,
				AvgSpeedKmh:     item.AvgSpeedKmh,
				TopSpeedKmh:     item.TopSpeedKmh,
				HasArrived:      item.HasArrived,
				PolylineJson:    polyline,
				LegsJson:        legs,
			}); err != nil {
				return fmt.Errorf("upsert trip %s: %w", clientID, err)
			}

			statDate := item.StartTime.UTC()
			if err := q.ApplyTripToDailyStats(ctx, repo.ApplyTripToDailyStatsParams{
				UserID:         userID,
				StatDate:       pgtype.Date{Time: statDate, Valid: true},
				DistanceMeters: item.DistanceMeters,
				DurationMs:     item.DurationMs,
				TopSpeedKmh:    item.TopSpeedKmh,
				ClientID:       clientID,
			}); err != nil {
				return fmt.Errorf("apply daily stats for trip %s: %w", clientID, err)
			}

			syncedIDs = append(syncedIDs, clientID)
		}
		return nil
	})
	if err != nil {
		return SyncTripsResult{}, err
	}

	return SyncTripsResult{
		SyncedClientIDs: syncedIDs,
		Count:           len(syncedIDs),
	}, nil
}

func (s *TripSyncService) ListTrips(ctx context.Context, userID uuid.UUID, limit, offset int32) ([]repo.Trip, error) {
	if limit <= 0 {
		limit = DefaultTripsPageLimit
	}
	if limit > MaxTripsPageLimit {
		limit = MaxTripsPageLimit
	}
	if offset < 0 {
		offset = 0
	}
	return s.store.ListTripsByUser(ctx, repo.ListTripsByUserParams{
		UserID: userID,
		Limit:  limit,
		Offset: offset,
	})
}

func (s *TripSyncService) ListDailyStats(ctx context.Context, userID uuid.UUID, limit int32) ([]repo.DailyStat, error) {
	if limit <= 0 {
		limit = DefaultStatsDaysLimit
	}
	if limit > MaxStatsDaysLimit {
		limit = MaxStatsDaysLimit
	}
	return s.store.ListDailyStatsByUser(ctx, repo.ListDailyStatsByUserParams{
		UserID: userID,
		Limit:  limit,
	})
}

func validateTripInput(item SyncTripInput) error {
	if strings.TrimSpace(item.ClientID) == "" {
		return ValidationError{Field: "client_id"}
	}
	if item.StartTime.IsZero() {
		return ValidationError{Field: "start_time"}
	}
	if item.EndTime.IsZero() || item.EndTime.Before(item.StartTime) {
		return ValidationError{Field: "end_time"}
	}
	if item.DurationMs < 0 {
		return ValidationError{Field: "duration_ms"}
	}
	if item.DistanceMeters < 0 {
		return ValidationError{Field: "distance_meters"}
	}
	if item.AvgSpeedKmh < 0 {
		return ValidationError{Field: "avg_speed_kmh"}
	}
	if item.TopSpeedKmh < 0 {
		return ValidationError{Field: "top_speed_kmh"}
	}
	return nil
}

func normalizeJSONArray(raw json.RawMessage) []byte {
	trimmed := strings.TrimSpace(string(raw))
	if trimmed == "" || trimmed == "null" {
		return []byte("[]")
	}
	return raw
}
