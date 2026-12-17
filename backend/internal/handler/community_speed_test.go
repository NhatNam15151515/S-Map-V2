package handler_test

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/handler"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

type stubSpeedStore struct {
	repo.Querier
}

func (s *stubSpeedStore) ExecTx(_ context.Context, fn func(q repo.Querier) error) error {
	return fn(s)
}

func (s *stubSpeedStore) UpsertCommunitySpeedLimit(_ context.Context, arg repo.UpsertCommunitySpeedLimitParams) (repo.UpsertCommunitySpeedLimitRow, error) {
	return repo.UpsertCommunitySpeedLimitRow{ID: uuid.New(), UserID: arg.UserID, ClientID: arg.ClientID}, nil
}

func TestSyncSpeedLimits_BlocksMediaFields(t *testing.T) {
	secret := "12345678901234567890123456789012"
	cfg, _ := config.LoadFromMap(map[string]string{
		"DATABASE_URL": "postgres://smap:secret@localhost:5432/smap?sslmode=disable",
		"JWT_SECRET":   secret,
	})
	tokens := service.NewTokenManager(secret, "smap-api", time.Hour, 24*time.Hour)
	speedSvc := service.NewCommunitySpeedService(&stubSpeedStore{})
	router := handler.NewRouter(cfg, slog.New(slog.NewJSONHandler(io.Discard, nil)), handler.RouterDeps{
		TokenManager:          tokens,
		CommunitySpeedService: speedSvc,
	})
	accessToken, _, _ := tokens.GenerateAccessToken(uuid.New())

	// Unknown field "image_base64" must be rejected with 400 ERR_INVALID_PAYLOAD
	badBody := `{"speed_limits":[{"client_id":"s1","lat":10.77,"lon":106.70,"speed_limit_kmh":50,"source":"user_manual","confidence":1.0,"image_base64":"AAAA"}]}`
	req := httptest.NewRequest(http.MethodPost, "/v1/sync/speed-limits", bytes.NewBufferString(badBody))
	req.Header.Set("Authorization", "Bearer "+accessToken)
	rec := httptest.NewRecorder()
	router.ServeHTTP(rec, req)

	if rec.Code != http.StatusBadRequest {
		t.Fatalf("expected 400 for media field, got %d", rec.Code)
	}
	var errResp apierr.Response
	_ = json.NewDecoder(rec.Body).Decode(&errResp)
	if errResp.Code != apierr.CodeInvalidPayload {
		t.Fatalf("expected %s, got %s", apierr.CodeInvalidPayload, errResp.Code)
	}

	// Clean metadata payload succeeds
	okBody := `{"speed_limits":[{"client_id":"s1","lat":10.77,"lon":106.70,"heading_deg":90,"speed_limit_kmh":50,"source":"user_manual","confidence":1.0,"updated_at":"2026-04-15T08:00:00Z"}]}`
	reqOK := httptest.NewRequest(http.MethodPost, "/v1/sync/speed-limits", bytes.NewBufferString(okBody))
	reqOK.Header.Set("Authorization", "Bearer "+accessToken)
	recOK := httptest.NewRecorder()
	router.ServeHTTP(recOK, reqOK)
	if recOK.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d (%s)", recOK.Code, recOK.Body.String())
	}
}
