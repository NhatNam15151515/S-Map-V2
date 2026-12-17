package handler

import (
	"encoding/json"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	appMiddleware "github.com/NhatNam15151515/S-Map-V2/backend/internal/middleware"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

type syncCommunityPoisRequest struct {
	Pois []service.SyncCommunityPoiInput `json:"pois"`
}

type CommunityPoiHandler struct {
	svc *service.CommunityPoiService
}

func NewCommunityPoiHandler(svc *service.CommunityPoiService) *CommunityPoiHandler {
	return &CommunityPoiHandler{svc: svc}
}

func (h *CommunityPoiHandler) SyncPois(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	userID, ok := appMiddleware.UserIDFromContext(r.Context())
	if !ok {
		apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "", reqID)
		return
	}

	var req syncCommunityPoisRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "pois", reqID)
		return
	}

	syncedIDs, err := h.svc.SyncBatch(r.Context(), userID, req.Pois)
	if err != nil {
		writeServiceError(w, err, reqID)
		return
	}
	apierr.WriteJSON(w, http.StatusOK, map[string]any{
		"synced_client_ids": syncedIDs,
		"count":             len(syncedIDs),
	})
}
