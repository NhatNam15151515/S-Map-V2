package middleware

import (
	"context"
	"errors"
	"net/http"
	"strings"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
	"github.com/google/uuid"
)

type contextKey string

const (
	userIDContextKey contextKey = "smap_user_id"
	bearerPrefix     string     = "Bearer "
)

// RequireAuth validates the Bearer JWT access token and injects userID into context.
func RequireAuth(tokens *service.TokenManager) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			authHeader := strings.TrimSpace(r.Header.Get("Authorization"))
			if !strings.HasPrefix(authHeader, bearerPrefix) {
				apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "authorization", chiMiddleware.GetReqID(r.Context()))
				return
			}
			rawToken := strings.TrimSpace(strings.TrimPrefix(authHeader, bearerPrefix))
			if rawToken == "" {
				apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "authorization", chiMiddleware.GetReqID(r.Context()))
				return
			}

			userID, err := tokens.ParseAccessToken(rawToken)
			if err != nil {
				code := apierr.CodeUnauthorized
				if errors.Is(err, service.ErrTokenExpired) {
					code = apierr.CodeTokenExpired
				}
				apierr.WriteError(w, http.StatusUnauthorized, code, "authorization", chiMiddleware.GetReqID(r.Context()))
				return
			}

			ctx := context.WithValue(r.Context(), userIDContextKey, userID)
			next.ServeHTTP(w, r.WithContext(ctx))
		})
	}
}

// UserIDFromContext extracts the authenticated user's UUID set by RequireAuth.
func UserIDFromContext(ctx context.Context) (uuid.UUID, bool) {
	id, ok := ctx.Value(userIDContextKey).(uuid.UUID)
	return id, ok && id != uuid.Nil
}
