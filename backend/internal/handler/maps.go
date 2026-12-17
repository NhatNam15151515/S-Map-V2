package handler

import (
	"errors"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

const manifestCacheControlHeader = "public, max-age=300"

type MapsHandler struct {
	manifestSvc *service.MapsManifestService
}

func NewMapsHandler(manifestSvc *service.MapsManifestService) *MapsHandler {
	return &MapsHandler{manifestSvc: manifestSvc}
}

func (h *MapsHandler) GetManifest(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	manifest, err := h.manifestSvc.GetManifest(r.Context())
	if err != nil {
		if errors.Is(err, service.ErrManifestNotFound) {
			apierr.WriteError(w, http.StatusNotFound, apierr.CodeNotFound, "", reqID)
			return
		}
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}

	w.Header().Set("Cache-Control", manifestCacheControlHeader)
	apierr.WriteJSON(w, http.StatusOK, manifest)
}
