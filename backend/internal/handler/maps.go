package handler

import (
	"errors"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/go-chi/chi/v5"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

const (
	manifestCacheControlHeader = "public, max-age=300"
	paramProvinceCode          = "code"
)

type MapsHandler struct {
	manifestSvc  *service.MapsManifestService
	provincesSvc *service.ProvincesManifestService
}

func NewMapsHandler(
	manifestSvc *service.MapsManifestService,
	provincesSvc *service.ProvincesManifestService,
) *MapsHandler {
	return &MapsHandler{
		manifestSvc:  manifestSvc,
		provincesSvc: provincesSvc,
	}
}

func (h *MapsHandler) GetManifest(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	if h.manifestSvc == nil {
		apierr.WriteError(w, http.StatusNotFound, apierr.CodeNotFound, "", reqID)
		return
	}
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

func (h *MapsHandler) ListProvinces(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	if h.provincesSvc == nil {
		apierr.WriteError(w, http.StatusNotFound, apierr.CodeNotFound, "", reqID)
		return
	}
	manifest, err := h.provincesSvc.ListProvinces(r.Context())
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

func (h *MapsHandler) GetProvinceByCode(w http.ResponseWriter, r *http.Request) {
	reqID := chiMiddleware.GetReqID(r.Context())
	if h.provincesSvc == nil {
		apierr.WriteError(w, http.StatusNotFound, apierr.CodeNotFound, "", reqID)
		return
	}
	code := chi.URLParam(r, paramProvinceCode)
	province, err := h.provincesSvc.GetProvinceByCode(r.Context(), code)
	if err != nil {
		if errors.Is(err, service.ErrProvinceNotFound) {
			apierr.WriteError(w, http.StatusNotFound, apierr.CodeProvinceNotFound, paramProvinceCode, reqID)
			return
		}
		if errors.Is(err, service.ErrManifestNotFound) {
			apierr.WriteError(w, http.StatusNotFound, apierr.CodeNotFound, "", reqID)
			return
		}
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", reqID)
		return
	}

	w.Header().Set("Cache-Control", manifestCacheControlHeader)
	apierr.WriteJSON(w, http.StatusOK, province)
}
