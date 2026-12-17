package handler

import (
	"encoding/json"
	"errors"
	"net/http"
	"strconv"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	appMiddleware "github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

type syncTripsRequest struct {
	Trips []service.SyncTripInput `json:"trips"`
}

type TripsHandler struct {
	tripService *service.TripSyncService
}

func NewTripsHandler(tripService *service.TripSyncService) *TripsHandler {
	return &TripsHandler{tripService: tripService}
}

func (h *TripsHandler) SyncTrips(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}

	var req syncTripsRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "trips", reqID)
		return
	}

	result, err := h.tripService.SyncTripsBatch(r.Context(), userID, req.Trips)
	if err != nil {
		var valErr service.ValidationError
		if errors.As(err, &valErr) {
			apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, valErr.Field, reqID)
			return
		}
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}

	apierr.WriteJSON(w, http.StatusOK, result)
}

func (h *TripsHandler) ListTrips(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}

	limit := parseInt32Query(r, "limit", service.DefaultTripsPageLimit)
	offset := parseInt32Query(r, "offset", 0)

	items, err := h.tripService.ListTrips(r.Context(), userID, limit, offset)
	if err != nil {
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"trips": items})
}

func (h *TripsHandler) ListDailyStats(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}

	limit := parseInt32Query(r, "limit", service.DefaultStatsDaysLimit)
	stats, err := h.tripService.ListDailyStats(r.Context(), userID, limit)
	if err != nil {
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{"daily_stats": stats})
}

func parseInt32Query(r *http.Request, key string, fallback int32) int32 {
	raw := r.URL.Query().Get(key)
	if raw == "" {
		return fallback
	}
	parsed, err := strconv.ParseInt(raw, 10, 32)
	if err != nil {
		return fallback
	}
	return int32(parsed)
}
