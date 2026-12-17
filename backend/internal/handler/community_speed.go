package handler

import (
	"encoding/json"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	appMiddleware "github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

type syncSpeedLimitsRequest struct {
	SpeedLimits []service.SyncSpeedLimitInput `json:"speed_limits"`
}

type CommunitySpeedHandler struct {
	svc *service.CommunitySpeedService
}

func NewCommunitySpeedHandler(svc *service.CommunitySpeedService) *CommunitySpeedHandler {
	return &CommunitySpeedHandler{svc: svc}
}

func (h *CommunitySpeedHandler) SyncSpeedLimits(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}

	var req syncSpeedLimitsRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "speed_limits", reqID)
		return
	}

	syncedIDs, err := h.svc.SyncBatch(r.Context(), userID, req.SpeedLimits)
	if err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{
		"synced_client_ids": syncedIDs,
		"count":             len(syncedIDs),
	})
}
