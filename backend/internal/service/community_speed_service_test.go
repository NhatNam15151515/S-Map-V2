package service_test

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

type inMemorySpeedStore struct {
	repo.Querier
	saved []repo.UpsertCommunitySpeedLimitParams
}

func (s *inMemorySpeedStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *inMemorySpeedStore) UpsertCommunitySpeedLimit(_ context.Context, arg repo.UpsertCommunitySpeedLimitParams) (repo.UpsertCommunitySpeedLimitRow, error) {
	s.saved = append(s.saved, arg)
	return repo.UpsertCommunitySpeedLimitRow{
		ID:       uuid.New(),
		UserID:   arg.UserID,
		ClientID: arg.ClientID,
	}, nil
}

func TestCommunitySpeedService_ValidAndRejectsBadBounds(t *testing.T) {
	store := &inMemorySpeedStore{}
	svc := service.NewCommunitySpeedService(store)
	uid := uuid.New()
	heading := 450.0 // wraps to 90 deg

	ids, err := svc.SyncBatch(context.Background(), uid, []service.SyncSpeedLimitInput{
		{
			ClientID:      "sl_1",
			Lat:           10.7765,
			Lon:           106.7012,
			HeadingDeg:    &heading,
			SpeedLimitKmh: 50,
			Source:        "user_manual",
			Confidence:    1.0,
			UpdatedAt:     time.Now().UTC(),
		},
	})
	if err != nil || len(ids) != 1 {
		t.Fatalf("expected valid sync, got ids=%v err=%v", ids, err)
	}
	if store.saved[0].HeadingDeg.Float64 != 90.0 {
		t.Fatalf("expected wrapped heading 90.0, got %f", store.saved[0].HeadingDeg.Float64)
	}

	// Out-of-range speed
	_, err = svc.SyncBatch(context.Background(), uid, []service.SyncSpeedLimitInput{
		{ClientID: "sl_bad", Lat: 10.7, Lon: 106.7, SpeedLimitKmh: 250, Source: "user_manual", Confidence: 1.0},
	})
	if !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput for speed 250, got %v", err)
	}

	// Invalid source
	_, err = svc.SyncBatch(context.Background(), uid, []service.SyncSpeedLimitInput{
		{ClientID: "sl_bad2", Lat: 10.7, Lon: 106.7, SpeedLimitKmh: 50, Source: "scraped", Confidence: 1.0},
	})
	if !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput for invalid source, got %v", err)
	}
}
