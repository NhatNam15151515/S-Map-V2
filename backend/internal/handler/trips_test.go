package handler_test

import (
	"bytes"
	"context"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/handler"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

type stubTripStore struct {
	repo.Querier
}

func (s *stubTripStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *stubTripStore) UpsertTrip(_ context.Context, arg repo.UpsertTripParams) (repo.Trip, error) {
	return repo.Trip{ID: uuid.New(), UserID: arg.UserID, ClientID: arg.ClientID}, nil
}

func (s *stubTripStore) ApplyTripToDailyStats(_ context.Context, _ repo.ApplyTripToDailyStatsParams) error {
	return nil
}

func (s *stubTripStore) ListTripsByUser(_ context.Context, _ repo.ListTripsByUserParams) ([]repo.Trip, error) {
	return []repo.Trip{}, nil
}

func TestSyncTrips_RequiresAuthAndRejectsUnknownFields(t *testing.T) {
	secret := "12345678901234567890123456789012"
	cfg, _ := config.LoadFromMap(map[string]string{
		"DATABASE_URL": "postgres://smap:secret@localhost:5432/smap?sslmode=disable",
		"JWT_SECRET":   secret,
	})
	tokens := service.NewTokenManager(secret, "smap-api", time.Hour, 24*time.Hour)
	tripSvc := service.NewTripSyncService(&stubTripStore{})
	router := handler.NewRouter(cfg, slog.New(slog.NewJSONHandler(io.Discard, nil)), handler.RouterDeps{
		TokenManager:    tokens,
		TripSyncService: tripSvc,
	})

	// 1. No auth -> 401
	recNoAuth := httptest.NewRecorder()
	router.ServeHTTP(recNoAuth, httptest.NewRequest(http.MethodPost, "/v1/sync/trips", bytes.NewBufferString(`{"trips":[]}`)))
	if recNoAuth.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 without token, got %d", recNoAuth.Code)
	}

	// 2. Valid auth + unknown field -> 400
	accessToken, _, _ := tokens.GenerateAccessToken(uuid.New())
	reqBad := httptest.NewRequest(http.MethodPost, "/v1/sync/trips", bytes.NewBufferString(`{"trips":[],"unknown":"bad"}`))
	reqBad.Header.Set("Authorization", "Bearer "+accessToken)
	recBad := httptest.NewRecorder()
	router.ServeHTTP(recBad, reqBad)
	if recBad.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 on unknown JSON field, got %d", recBad.Code)
	}

	// 3. Valid auth + valid trip -> 200
	payload := `{"trips":[{"client_id":"t1","origin_name":"A","destination_name":"B","start_time":"2026-04-15T08:00:00Z","end_time":"2026-04-15T08:10:00Z","duration_ms":600000,"distance_meters":2400,"avg_speed_kmh":20,"top_speed_kmh":38,"has_arrived":true}]}`
	reqOK := httptest.NewRequest(http.MethodPost, "/v1/sync/trips", bytes.NewBufferString(payload))
	reqOK.Header.Set("Authorization", "Bearer "+accessToken)
	recOK := httptest.NewRecorder()
	router.ServeHTTP(recOK, reqOK)
	if recOK.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d (%s)", recOK.Code, recOK.Body.String())
	}
}
