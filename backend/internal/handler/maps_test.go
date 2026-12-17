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

func testMapsRouter(
	t *testing.T,
	svc *service.MapsManifestService,
	provSvc *service.ProvincesManifestService,
) http.Handler {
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
		MapsManifestService:      svc,
		ProvincesManifestService: provSvc,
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

	router := testMapsRouter(t, svc, nil)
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

	router := testMapsRouter(t, svc, nil)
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

func TestGetProvincesEndpoints_ListGetAndNotFound(t *testing.T) {
	payload, _ := json.Marshal(service.ProvincePackManifest{
		SchemaVersion: 1,
		UpdatedAt:     "2026-12-17T14:00:00Z",
		Provinces: []service.ProvincePackInfo{
			{
				Code:       "VN-SG",
				Name:       "TP. Hồ Chí Minh",
				ColorSlot:  0,
				MergedFrom: []string{"TP. Hồ Chí Minh", "Bình Dương", "Bà Rịa - Vũng Tàu"},
				BBox:       [4]float64{106.35, 10.35, 107.55, 11.50},
				BasePack: &service.BasePackInfo{
					Version:   "2026.12",
					SizeBytes: 120000000,
					SHA256:    "hcmc-sha",
				},
			},
		},
	})
	provSvc := service.NewProvincesManifestService(&stubManifestStore{
		data:    payload,
		baseURL: "https://maps.example.com",
	}, "provinces/manifest.json", "provinces")

	router := testMapsRouter(t, nil, provSvc)

	// 1. GET /v1/maps/provinces
	reqList := httptest.NewRequest(http.MethodGet, handler.RouteAPIV1Prefix+handler.RouteMapsProvinces, nil)
	recList := httptest.NewRecorder()
	router.ServeHTTP(recList, reqList)
	if recList.Code != http.StatusOK {
		t.Fatalf("expected 200 for list, got %d body=%s", recList.Code, recList.Body.String())
	}

	// 2. GET /v1/maps/provinces/vn-sg
	reqOne := httptest.NewRequest(http.MethodGet, handler.RouteAPIV1Prefix+handler.RouteMapsProvinces+"/vn-sg", nil)
	recOne := httptest.NewRecorder()
	router.ServeHTTP(recOne, reqOne)
	if recOne.Code != http.StatusOK {
		t.Fatalf("expected 200 for VN-SG, got %d body=%s", recOne.Code, recOne.Body.String())
	}
	var gotProv service.ProvincePackInfo
	if err := json.Unmarshal(recOne.Body.Bytes(), &gotProv); err != nil {
		t.Fatalf("decode province: %v", err)
	}
	if gotProv.BasePack == nil || gotProv.BasePack.URL != "https://maps.example.com/provinces/vn-sg/base-2026.12.zip" {
		t.Fatalf("unexpected province URL: %+v", gotProv.BasePack)
	}

	// 3. GET /v1/maps/provinces/VN-NOPE -> 404 ERR_PROVINCE_NOT_FOUND
	reqMissing := httptest.NewRequest(http.MethodGet, handler.RouteAPIV1Prefix+handler.RouteMapsProvinces+"/VN-NOPE", nil)
	recMissing := httptest.NewRecorder()
	router.ServeHTTP(recMissing, reqMissing)
	if recMissing.Code != http.StatusNotFound {
		t.Fatalf("expected 404, got %d", recMissing.Code)
	}
	var errResp apierr.Response
	if err := json.Unmarshal(recMissing.Body.Bytes(), &errResp); err != nil {
		t.Fatalf("decode error: %v", err)
	}
	if errResp.Code != apierr.CodeProvinceNotFound {
		t.Fatalf("expected ERR_PROVINCE_NOT_FOUND, got %s", errResp.Code)
	}
}
