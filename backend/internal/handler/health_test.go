package handler_test

import (
	"bytes"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/handler"
)

func testRouter(t *testing.T, overrides map[string]string) http.Handler {
	t.Helper()
	env := map[string]string{
		"DATABASE_URL": "postgres://smap:secret@localhost:5432/smap?sslmode=disable",
		"JWT_SECRET":   "12345678901234567890123456789012",
		"APP_NAME":     "smap-api-test",
		"APP_ENV":      "test",
	}
	for k, v := range overrides {
		env[k] = v
	}
	cfg, err := config.LoadFromMap(env)
	if err != nil {
		t.Fatalf("load test config: %v", err)
	}
	logger := slog.New(slog.NewJSONHandler(io.Discard, nil))
	return handler.NewRouter(cfg, logger)
}

func TestHealthz_ReturnsOK(t *testing.T) {
	router := testRouter(t, nil)
	req := httptest.NewRequest(http.MethodGet, handler.RouteHealthz, nil)
	rec := httptest.NewRecorder()

	router.ServeHTTP(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("expected 200, got %d", rec.Code)
	}
	var resp handler.HealthResponse
	if err := json.NewDecoder(rec.Body).Decode(&resp); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if resp.Status != "ok" || resp.Service != "smap-api-test" || resp.Env != "test" {
		t.Fatalf("unexpected health response: %+v", resp)
	}
}

func TestNotFound_ReturnsCanonicalErrorCode(t *testing.T) {
	router := testRouter(t, nil)
	req := httptest.NewRequest(http.MethodGet, "/v1/does-not-exist", nil)
	rec := httptest.NewRecorder()

	router.ServeHTTP(rec, req)

	if rec.Code != http.StatusNotFound {
		t.Fatalf("expected 404, got %d", rec.Code)
	}
	var errResp apierr.Response
	if err := json.NewDecoder(rec.Body).Decode(&errResp); err != nil {
		t.Fatalf("decode error response: %v", err)
	}
	if errResp.Code != apierr.CodeNotFound {
		t.Fatalf("expected %s, got %s", apierr.CodeNotFound, errResp.Code)
	}
}

func TestMaxBodyBytes_RejectsOversizedPayload(t *testing.T) {
	router := testRouter(t, map[string]string{
		"HTTP_MAX_BODY_BYTES": "16",
	})
	body := bytes.NewBufferString("01234567890123456789")
	req := httptest.NewRequest(http.MethodPost, handler.RouteHealthz, body)
	rec := httptest.NewRecorder()

	router.ServeHTTP(rec, req)

	if rec.Code != http.StatusRequestEntityTooLarge {
		t.Fatalf("expected 413, got %d", rec.Code)
	}
	var errResp apierr.Response
	if err := json.NewDecoder(rec.Body).Decode(&errResp); err != nil {
		t.Fatalf("decode error response: %v", err)
	}
	if errResp.Code != apierr.CodePayloadTooLarge {
		t.Fatalf("expected %s, got %s", apierr.CodePayloadTooLarge, errResp.Code)
	}
}

func TestRateLimiter_EnforcesBurst(t *testing.T) {
	router := testRouter(t, map[string]string{
		"RATE_LIMIT_RPS":   "1",
		"RATE_LIMIT_BURST": "2",
	})

	for i := 0; i < 2; i++ {
		req := httptest.NewRequest(http.MethodGet, handler.RouteHealthz, nil)
		req.RemoteAddr = "192.0.2.10:12345"
		rec := httptest.NewRecorder()
		router.ServeHTTP(rec, req)
		if rec.Code != http.StatusOK {
			t.Fatalf("request %d expected 200, got %d", i+1, rec.Code)
		}
	}

	req := httptest.NewRequest(http.MethodGet, handler.RouteHealthz, nil)
	req.RemoteAddr = "192.0.2.10:12345"
	rec := httptest.NewRecorder()
	router.ServeHTTP(rec, req)
	if rec.Code != http.StatusTooManyRequests {
		t.Fatalf("3rd burst request expected 429, got %d", rec.Code)
	}
}
