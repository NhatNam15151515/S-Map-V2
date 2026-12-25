package service_test

import (
	"context"
	"errors"
	"strings"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

type inMemoryCommunityPoiStore struct {
	repo.Querier
	saved []repo.UpsertCommunityPoiParams
}

func (s *inMemoryCommunityPoiStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *inMemoryCommunityPoiStore) UpsertCommunityPoi(_ context.Context, arg repo.UpsertCommunityPoiParams) (repo.UpsertCommunityPoiRow, error) {
	s.saved = append(s.saved, arg)
	return repo.UpsertCommunityPoiRow{
		ID:       uuid.New(),
		UserID:   arg.UserID,
		ClientID: arg.ClientID,
	}, nil
}

func TestCommunityPoiService_CreateUpdateAndValidation(t *testing.T) {
	store := &inMemoryCommunityPoiStore{}
	svc := service.NewCommunityPoiService(store)
	uid := uuid.New()
	now := time.Now().UTC()

	ids, err := svc.SyncBatch(context.Background(), uid, []service.SyncCommunityPoiInput{
		{
			ClientID:     "p_create_1",
			ActionType:   "create",
			Name:         "Quán Phở Độc Lập",
			Category:     "food",
			Lat:          10.7765,
			Lon:          106.7012,
			Address:      "45 Độc Lập, Tân Phú",
			Phone:        "0901234567",
			OpeningHours: "06:00 - 22:00",
			UpdatedAt:    now,
		},
		{
			ClientID:     "p_update_1",
			ActionType:   "update",
			TargetPoiKey: "id:101",
			Name:         "Cà Phê Highlands",
			Category:     "cafe",
			Lat:          10.7770,
			Lon:          106.7020,
			UpdatedAt:    now,
		},
	})
	if err != nil || len(ids) != 2 {
		t.Fatalf("expected 2 synced POIs, got ids=%v err=%v", ids, err)
	}
	if store.saved[0].NameAscii != "quan pho doc lap" {
		t.Fatalf("expected auto ASCII 'quan pho doc lap', got %q", store.saved[0].NameAscii)
	}

	// update without target_poi_key must fail
	_, err = svc.SyncBatch(context.Background(), uid, []service.SyncCommunityPoiInput{
		{ClientID: "bad1", ActionType: "update", Name: "Missing Key", Lat: 10.7, Lon: 106.7},
	})
	if !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput when target_poi_key missing, got %v", err)
	}

	// a place name is optional when a category is available
	ids, err = svc.SyncBatch(context.Background(), uid, []service.SyncCommunityPoiInput{
		{ClientID: "p_without_name", ActionType: "create", Category: "food", Lat: 10.7, Lon: 106.7},
	})
	if err != nil || len(ids) != 1 {
		t.Fatalf("expected unnamed categorized POI to sync, got ids=%v err=%v", ids, err)
	}

	// name > 160 runes must fail
	_, err = svc.SyncBatch(context.Background(), uid, []service.SyncCommunityPoiInput{
		{ClientID: "bad2", ActionType: "create", Name: strings.Repeat("a", 161), Lat: 10.7, Lon: 106.7},
	})
	if !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput for oversized name, got %v", err)
	}
}
