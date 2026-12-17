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

type stubPoiStore struct {
	repo.Querier
}

func (s *stubPoiStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *stubPoiStore) UpsertCommunityPoi(_ context.Context, arg repo.UpsertCommunityPoiParams) (repo.UpsertCommunityPoiRow, error) {
	return repo.UpsertCommunityPoiRow{ID: uuid.New(), UserID: arg.UserID, ClientID: arg.ClientID}, nil
}

func TestSyncPois_BlocksUnknownMediaFields(t *testing.T) {
	secret := "12345678901234567890123456789012"
	cfg, _ := config.LoadFromMap(map[string]string{
		"DATABASE_URL": "postgres://smap:secret@localhost:5432/smap?sslmode=disable",
		"JWT_SECRET":   secret,
	})
	tokens := service.NewTokenManager(secret, "smap-api", time.Hour, 24*time.Hour)
	poiSvc := service.NewCommunityPoiService(&stubPoiStore{})
	router := handler.NewRouter(cfg, slog.New(slog.NewJSONHandler(io.Discard, nil)), handler.RouterDeps{
		TokenManager:        tokens,
		CommunityPoiService: poiSvc,
	})
	accessToken, _, _ := tokens.GenerateAccessToken(uuid.New())

	badBody := `{"pois":[{"client_id":"p1","action_type":"create","name":"Test","lat":10.77,"lon":106.70,"photo":"data:image/jpeg;base64,AAA"}]}`
	req := httptest.NewRequest(http.MethodPost, "/v1/sync/pois", bytes.NewBufferString(badBody))
	req.Header.Set("Authorization", "Bearer "+accessToken)
	rec := httptest.NewRecorder()
	router.ServeHTTP(rec, req)
	if rec.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 on unknown photo field, got %d", rec.Code)
	}

	okBody := `{"pois":[{"client_id":"p1","action_type":"create","name":"Tiệm Sửa Xe Minh","category":"other","lat":10.77,"lon":106.70,"address":"12 Hồng Lạc"}]}`
	reqOK := httptest.NewRequest(http.MethodPost, "/v1/sync/pois", bytes.NewBufferString(okBody))
	reqOK.Header.Set("Authorization", "Bearer "+accessToken)
	recOK := httptest.NewRecorder()
	router.ServeHTTP(recOK, reqOK)
	if recOK.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d (%s)", recOK.Code, recOK.Body.String())
	}
}
