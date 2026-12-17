package handler_test

import (
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/handler"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/storage"
)

type stubManifestStore struct {
	data    []byte
	err     error
	baseURL string
}

func (s *stubManifestStore) PutBytes(_ context.Context, _ string, _ string, _ []byte) error {
	return nil
}
func (s *stubManifestStore) PutFile(_ context.Context, _ string, _ string, _ string) error {
	return nil
}
func (s *stubManifestStore) GetBytes(_ context.Context, _ string) ([]byte, error) {
	if s.err != nil {
		return nil, s.err
	}
	return s.data, nil
}
func (s *stubManifestStore) PublicURL(key string) string { return s.baseURL + "/" + key }

func testMapsRouter(t *testing.T, svc *service.MapsManifestService) http.Handler {
	t.Helper()
	cfg, err := config.LoadFromMap(map[string]string{
		"DATABASE_URL": "postgres://smap:secret@localhost:5432/smap?sslmode=disable",
		"JWT_SECRET":   "12345678901234567890123456789012",
		"APP_NAME":     "smap-api-test",
		"APP_ENV":      "test",
	})
	if err != nil {
		t.Fatalf("load test config: %v", err)
	}
	logger := slog.New(slog.NewJSONHandler(io.Discard, nil))
	return handler.NewRouter(cfg, logger, handler.RouterDeps{
		MapsManifestService: svc,
	})
}

func TestGetMapsManifest_PublicEndpointReturnsVersionAndSHA256(t *testing.T) {
	payload, _ := json.Marshal(service.MapManifest{
		SchemaVersion: 1,
		UpdatedAt:     "2026-12-17T14:00:00Z",
		OverlayPack: &service.OverlayPackInfo{
			Version:   "overlay-20261217",
			SizeBytes: 2450000,
			SHA256:    "0123456789abcdef",
			ObjectKey: "community_overlay.db",
		},
	})
	svc := service.NewMapsManifestService(&stubManifestStore{
		data:    payload,
		baseURL: "https://maps.example.com",
	}, "manifest.json")

	router := testMapsRouter(t, svc)
	req := httptest.NewRequest(http.MethodGet, handler.RouteAPIV1Prefix+handler.RouteMapsManifest, nil)
	rec := httptest.NewRecorder()
	router.ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d body=%s", rec.Code, rec.Body.String())
	}
	if rec.Header().Get("Cache-Control") != "public, max-age=300" {
		t.Fatalf("unexpected Cache-Control: %q", rec.Header().Get("Cache-Control"))
	}

	var got service.MapManifest
	if err := json.Unmarshal(rec.Body.Bytes(), &got); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if got.OverlayPack == nil || got.OverlayPack.Version != "overlay-20261217" || got.OverlayPack.SHA256 != "0123456789abcdef" {
		t.Fatalf("unexpected manifest payload: %+v", got)
	}
	if got.OverlayPack.URL != "https://maps.example.com/community_overlay.db" {
		t.Fatalf("expected resolved overlay URL, got %q", got.OverlayPack.URL)
	}
}

func TestGetMapsManifest_NotFoundReturnsCanonicalCode(t *testing.T) {
	svc := service.NewMapsManifestService(&stubManifestStore{
		err: storage.ErrObjectNotFound,
	}, "manifest.json")

	router := testMapsRouter(t, svc)
	req := httptest.NewRequest(http.MethodGet, handler.RouteAPIV1Prefix+handler.RouteMapsManifest, nil)
	rec := httptest.NewRecorder()
	router.ServeHTTP(rec, req)

	if rec.Code != http.StatusNotFound {
		t.Fatalf("expected 404, got %d", rec.Code)
	}
	var errResp apierr.Response
	if err := json.Unmarshal(rec.Body.Bytes(), &errResp); err != nil {
		t.Fatalf("decode error: %v", err)
	}
	if errResp.Code != apierr.CodeNotFound {
		t.Fatalf("expected ERR_NOT_FOUND, got %s", errResp.Code)
	}
}
