package service_test

import (
	"context"
	"errors"
	"slices"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

type inMemoryTripStore struct {
	repo.Querier
	trips map[string]repo.Trip
	stats map[string]repo.DailyStat
}

func newInMemoryTripStore() *inMemoryTripStore {
	return &inMemoryTripStore{
		trips: make(map[string]repo.Trip),
		stats: make(map[string]repo.DailyStat),
	}
}

func (s *inMemoryTripStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *inMemoryTripStore) UpsertTrip(_ context.Context, arg repo.UpsertTripParams) (repo.Trip, error) {
	key := arg.UserID.String() + ":" + arg.ClientID
	t := repo.Trip{
		ID:              uuid.New(),
		UserID:          arg.UserID,
		ClientID:        arg.ClientID,
		OriginName:      arg.OriginName,
		DestinationName: arg.DestinationName,
		VehicleProfile:  arg.VehicleProfile,
		StartTime:       arg.StartTime,
		EndTime:         arg.EndTime,
		DurationMs:      arg.DurationMs,
		DistanceMeters:  arg.DistanceMeters,
		AvgSpeedKmh:     arg.AvgSpeedKmh,
		TopSpeedKmh:     arg.TopSpeedKmh,
		HasArrived:      arg.HasArrived,
		PolylineJson:    arg.PolylineJson,
		LegsJson:        arg.LegsJson,
	}
	s.trips[key] = t
	return t, nil
}

func (s *inMemoryTripStore) ApplyTripToDailyStats(_ context.Context, arg repo.ApplyTripToDailyStatsParams) error {
	dateKey := arg.UserID.String() + ":" + arg.StatDate.Time.Format("2006-01-02")
	existing, ok := s.stats[dateKey]
	if !ok {
		s.stats[dateKey] = repo.DailyStat{
			UserID:              arg.UserID,
			StatDate:            arg.StatDate,
			TotalDistanceMeters: arg.DistanceMeters,
			TotalDurationMs:     arg.DurationMs,
			TripCount:           1,
			TopSpeedKmh:         arg.TopSpeedKmh,
			AppliedTripIds:      []string{arg.ClientID},
		}
		return nil
	}
	if !slices.Contains(existing.AppliedTripIds, arg.ClientID) {
		existing.TotalDistanceMeters += arg.DistanceMeters
		existing.TotalDurationMs += arg.DurationMs
		existing.TripCount++
		existing.AppliedTripIds = append(existing.AppliedTripIds, arg.ClientID)
	}
	if arg.TopSpeedKmh > existing.TopSpeedKmh {
		existing.TopSpeedKmh = arg.TopSpeedKmh
	}
	s.stats[dateKey] = existing
	return nil
}

func (s *inMemoryTripStore) ListTripsByUser(_ context.Context, arg repo.ListTripsByUserParams) ([]repo.Trip, error) {
	out := make([]repo.Trip, 0)
	for _, t := range s.trips {
		if t.UserID == arg.UserID {
			out = append(out, t)
		}
	}
	return out, nil
}

func (s *inMemoryTripStore) ListDailyStatsByUser(_ context.Context, arg repo.ListDailyStatsByUserParams) ([]repo.DailyStat, error) {
	out := make([]repo.DailyStat, 0)
	for _, st := range s.stats {
		if st.UserID == arg.UserID {
			out = append(out, st)
		}
	}
	return out, nil
}

func TestTripSyncService_IdempotentBatchRetries(t *testing.T) {
	store := newInMemoryTripStore()
	svc := service.NewTripSyncService(store)
	uid := uuid.New()
	ctx := context.Background()

	start := time.Date(2026, 4, 15, 8, 0, 0, 0, time.UTC)
	batch := []service.SyncTripInput{
		{
			ClientID:        "trip_1",
			OriginName:      "Hồng Lạc",
			DestinationName: "Độc Lập",
			StartTime:       start,
			EndTime:         start.Add(15 * time.Minute),
			DurationMs:      900000,
			DistanceMeters:  3500,
			AvgSpeedKmh:     22,
			TopSpeedKmh:     42,
			HasArrived:      true,
		},
	}

	// Send the exact same batch 3 times -> daily_stats must count it only once.
	for i := 0; i < 3; i++ {
		res, err := svc.SyncTripsBatch(ctx, uid, batch)
		if err != nil {
			t.Fatalf("attempt %d failed: %v", i+1, err)
		}
		if res.Count != 1 {
			t.Fatalf("expected count 1, got %d", res.Count)
		}
	}

	stats, err := svc.ListDailyStats(ctx, uid, 30)
	if err != nil {
		t.Fatalf("list daily stats: %v", err)
	}
	if len(stats) != 1 {
		t.Fatalf("expected 1 daily stat row, got %d", len(stats))
	}
	if stats[0].TripCount != 1 || stats[0].TotalDistanceMeters != 3500 {
		t.Fatalf("idempotency violated: %+v", stats[0])
	}
}

func TestTripSyncService_Validation(t *testing.T) {
	store := newInMemoryTripStore()
	svc := service.NewTripSyncService(store)
	uid := uuid.New()

	if _, err := svc.SyncTripsBatch(context.Background(), uid, nil); !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput for empty batch, got %v", err)
	}

	start := time.Now().UTC()
	_, err := svc.SyncTripsBatch(context.Background(), uid, []service.SyncTripInput{
		{
			ClientID:       "bad_trip",
			StartTime:      start,
			EndTime:        start.Add(time.Minute),
			DistanceMeters: -10,
		},
	})
	if !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput for negative distance, got %v", err)
	}
}
