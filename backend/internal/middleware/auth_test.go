package middleware_test

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

func TestRequireAuth_ValidMissingAndExpired(t *testing.T) {
	secret := "12345678901234567890123456789012"
	tokens := service.NewTokenManager(secret, "smap-api", 15*time.Minute, time.Hour)
	expiredTokens := service.NewTokenManager(secret, "smap-api", -time.Minute, time.Hour)

	var extractedUID uuid.UUID
	protected := middleware.RequireAuth(tokens)(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		uid, ok := middleware.UserIDFromContext(r.Context())
		if !ok {
			t.Fatal("expected user ID in context")
		}
		extractedUID = uid
		w.WriteHeader(http.StatusOK)
	}))

	// 1. Missing header -> 401 ERR_UNAUTHORIZED
	rec := httptest.NewRecorder()
	protected.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/protected", nil))
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401, got %d", rec.Code)
	}

	// 2. Expired token -> 401 ERR_TOKEN_EXPIRED
	uid := uuid.New()
	expToken, _, _ := expiredTokens.GenerateAccessToken(uid)
	reqExp := httptest.NewRequest(http.MethodGet, "/v1/protected", nil)
	reqExp.Header.Set("Authorization", "Bearer "+expToken)
	recExp := httptest.NewRecorder()
	protected.ServeHTTP(recExp, reqExp)
	if recExp.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 for expired token, got %d", recExp.Code)
	}
	var errResp apierr.Response
	_ = json.NewDecoder(recExp.Body).Decode(&errResp)
	if errResp.Code != apierr.CodeTokenExpired {
		t.Fatalf("expected %s, got %s", apierr.CodeTokenExpired, errResp.Code)
	}

	// 3. Valid token -> 200 and userID matches
	validToken, _, _ := tokens.GenerateAccessToken(uid)
	reqOK := httptest.NewRequest(http.MethodGet, "/v1/protected", nil)
	reqOK.Header.Set("Authorization", "Bearer "+validToken)
	recOK := httptest.NewRecorder()
	protected.ServeHTTP(recOK, reqOK)
	if recOK.Code != http.StatusOK || extractedUID != uid {
		t.Fatalf("expected 200 and uid %s, got %d and %s", uid, recOK.Code, extractedUID)
	}
}
