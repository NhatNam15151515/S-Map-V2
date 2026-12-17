package handler

import (
	"encoding/json"
	"errors"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	appMiddleware "github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/go-chi/chi/v5"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

type syncFavoritesRequest struct {
	Favorites []service.SyncFavoriteInput `json:"favorites"`
}

type syncCustomRoutesRequest struct {
	CustomRoutes []service.SyncCustomRouteInput `json:"custom_routes"`
}

type syncRecentSearchesRequest struct {
	RecentSearches []service.SyncRecentSearchInput `json:"recent_searches"`
}

type UserDataHandler struct {
	svc *service.UserDataService
}

func NewUserDataHandler(svc *service.UserDataService) *UserDataHandler {
	return &UserDataHandler{svc: svc}
}

func (h *UserDataHandler) SyncFavorites(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	var req syncFavoritesRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "favorites", reqID)
		return
	}
	synced, err := h.svc.SyncFavorites(r.Context(), userID, req.Favorites)
	if err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"synced_keys": synced, "count": len(synced)})
}

func (h *UserDataHandler) ListFavorites(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	items, err := h.svc.ListFavorites(r.Context(), userID)
	if err != nil {
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"favorites": items})
}

func (h *UserDataHandler) DeleteFavorite(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	if err := h.svc.DeleteFavorite(r.Context(), userID, chi.URLParam(r, "poiKey")); err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h *UserDataHandler) SyncCustomRoutes(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	var req syncCustomRoutesRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "custom_routes", reqID)
		return
	}
	synced, err := h.svc.SyncCustomRoutes(r.Context(), userID, req.CustomRoutes)
	if err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"synced_client_ids": synced, "count": len(synced)})
}

func (h *UserDataHandler) ListCustomRoutes(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	items, err := h.svc.ListCustomRoutes(r.Context(), userID)
	if err != nil {
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"custom_routes": items})
}

func (h *UserDataHandler) DeleteCustomRoute(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	if err := h.svc.DeleteCustomRoute(r.Context(), userID, chi.URLParam(r, "id")); err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h *UserDataHandler) SyncRecentSearches(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	var req syncRecentSearchesRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "recent_searches", reqID)
		return
	}
	count, err := h.svc.SyncRecentSearches(r.Context(), userID, req.RecentSearches)
	if err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"count": count})
}

func (h *UserDataHandler) ListRecentSearches(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}
	limit := parseInt32Query(r, "limit", service.DefaultRecentSearchLimit)
	items, err := h.svc.ListRecentSearches(r.Context(), userID, limit)
	if err != nil {
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"recent_searches": items})
}

func writeServiceError(w http.ResponseWriter, err error, reqID string) {
	var valErr service.ValidationError
	if errors.As(err, &valErr) {
		code := apierr.CodeInvalidPayload
		if valErr.Field == "coordinates" {
			code = apierr.CodeInvalidCoordinates
		}
		apierr.WriteError(w, http.StatusBadRequest, code, valErr.Field, reqID)
		return
	}
	apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
}
