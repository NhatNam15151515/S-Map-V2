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

type inMemoryUserDataStore struct {
	repo.Querier
	favorites map[string]repo.SavedPlace
	routes    map[string]repo.CustomRoute
	searches  map[string]repo.RecentSearch
}

func newInMemoryUserDataStore() *inMemoryUserDataStore {
	return &inMemoryUserDataStore{
		favorites: make(map[string]repo.SavedPlace),
		routes:    make(map[string]repo.CustomRoute),
		searches:  make(map[string]repo.RecentSearch),
	}
}

func (s *inMemoryUserDataStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *inMemoryUserDataStore) UpsertSavedPlace(_ context.Context, arg repo.UpsertSavedPlaceParams) (repo.SavedPlace, error) {
	k := arg.UserID.String() + ":" + arg.PoiKey
	sp := repo.SavedPlace{
		UserID:   arg.UserID,
		PoiKey:   arg.PoiKey,
		Name:     arg.Name,
		Address:  arg.Address,
		Category: arg.Category,
		Lat:      arg.Lat,
		Lon:      arg.Lon,
	}
	s.favorites[k] = sp
	return sp, nil
}

func (s *inMemoryUserDataStore) ListSavedPlacesByUser(_ context.Context, userID uuid.UUID) ([]repo.SavedPlace, error) {
	out := make([]repo.SavedPlace, 0)
	for _, item := range s.favorites {
		if item.UserID == userID {
			out = append(out, item)
		}
	}
	return out, nil
}

func (s *inMemoryUserDataStore) DeleteSavedPlace(_ context.Context, arg repo.DeleteSavedPlaceParams) error {
	delete(s.favorites, arg.UserID.String()+":"+arg.PoiKey)
	return nil
}

func (s *inMemoryUserDataStore) UpsertCustomRoute(_ context.Context, arg repo.UpsertCustomRouteParams) (repo.CustomRoute, error) {
	k := arg.UserID.String() + ":" + arg.ClientID
	cr := repo.CustomRoute{
		UserID:         arg.UserID,
		ClientID:       arg.ClientID,
		Name:           arg.Name,
		VehicleProfile: arg.VehicleProfile,
		DistanceMeters: arg.DistanceMeters,
		DurationMs:     arg.DurationMs,
	}
	s.routes[k] = cr
	return cr, nil
}

func (s *inMemoryUserDataStore) ListCustomRoutesByUser(_ context.Context, userID uuid.UUID) ([]repo.CustomRoute, error) {
	out := make([]repo.CustomRoute, 0)
	for _, item := range s.routes {
		if item.UserID == userID {
			out = append(out, item)
		}
	}
	return out, nil
}

func (s *inMemoryUserDataStore) DeleteCustomRoute(_ context.Context, arg repo.DeleteCustomRouteParams) error {
	delete(s.routes, arg.UserID.String()+":"+arg.ClientID)
	return nil
}

func (s *inMemoryUserDataStore) UpsertRecentSearch(_ context.Context, arg repo.UpsertRecentSearchParams) (repo.RecentSearch, error) {
	k := arg.UserID.String() + ":" + arg.Query
	rs := repo.RecentSearch{UserID: arg.UserID, Query: arg.Query, SearchedAt: arg.SearchedAt}
	s.searches[k] = rs
	return rs, nil
}

func (s *inMemoryUserDataStore) ListRecentSearchesByUser(_ context.Context, arg repo.ListRecentSearchesByUserParams) ([]repo.RecentSearch, error) {
	out := make([]repo.RecentSearch, 0)
	for _, item := range s.searches {
		if item.UserID == arg.UserID {
			out = append(out, item)
		}
	}
	return out, nil
}

func TestUserDataService_OwnershipIsolation(t *testing.T) {
	store := newInMemoryUserDataStore()
	svc := service.NewUserDataService(store)
	ctx := context.Background()

	userA := uuid.New()
	userB := uuid.New()

	_, err := svc.SyncFavorites(ctx, userA, []service.SyncFavoriteInput{
		{PoiKey: "id:101", Name: "Quán Phở A", Lat: 10.7765, Lon: 106.7012},
	})
	if err != nil {
		t.Fatalf("sync favorites userA: %v", err)
	}

	// User B cannot see or delete User A's favorite
	favB, _ := svc.ListFavorites(ctx, userB)
	if len(favB) != 0 {
		t.Fatalf("expected 0 favorites for userB, got %d", len(favB))
	}
	_ = svc.DeleteFavorite(ctx, userB, "id:101")
	favA, _ := svc.ListFavorites(ctx, userA)
	if len(favA) != 1 {
		t.Fatalf("userB delete must not affect userA; got %d", len(favA))
	}

	// Custom routes & recent searches work for owner
	if _, err := svc.SyncCustomRoutes(ctx, userA, []service.SyncCustomRouteInput{
		{ClientID: "rt_1", Name: "Đi làm", DistanceMeters: 4200, DurationMs: 720000},
	}); err != nil {
		t.Fatalf("sync custom routes: %v", err)
	}
	if _, err := svc.SyncRecentSearches(ctx, userA, []service.SyncRecentSearchInput{
		{Query: "Độc Lập", SearchedAt: time.Now().UTC()},
	}); err != nil {
		t.Fatalf("sync recent searches: %v", err)
	}
}

func TestUserDataService_RejectsInvalidCoordinates(t *testing.T) {
	svc := service.NewUserDataService(newInMemoryUserDataStore())
	_, err := svc.SyncFavorites(context.Background(), uuid.New(), []service.SyncFavoriteInput{
		{PoiKey: "id:1", Name: "Bad", Lat: 95.0, Lon: 106.7},
	})
	if !errors.Is(err, service.ErrInvalidInput) {
		t.Fatalf("expected ErrInvalidInput for invalid coordinates, got %v", err)
	}
}
