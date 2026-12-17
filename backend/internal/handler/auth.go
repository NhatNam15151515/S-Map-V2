package handler

import (
	"encoding/json"
	"errors"
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	chiMiddleware "github.com/go-chi/chi/v5/middleware"
)

type googleSignInRequest struct {
	IDToken string `json:"id_token"`
}

type refreshTokenRequest struct {
	RefreshToken string `json:"refresh_token"`
}

type AuthHandler struct {
	authService *service.AuthService
}

func NewAuthHandler(authService *service.AuthService) *AuthHandler {
	return &AuthHandler{authService: authService}
}

func (h *AuthHandler) SignInWithGoogle(w http.ResponseWriter, r *http.Request) {
	var req googleSignInRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil || req.IDToken == "" {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "id_token", chiMiddleware.GetReqID(r.Context()))
		return
	}

	session, err := h.authService.SignInWithGoogle(r.Context(), req.IDToken)
	if err != nil {
		if errors.Is(err, service.ErrUnauthorized) {
			apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "id_token", chiMiddleware.GetReqID(r.Context()))
			return
		}
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", chiMiddleware.GetReqID(r.Context()))
		return
	}
	apierr.WriteJSON(w, http.StatusOK, session)
}

func (h *AuthHandler) Refresh(w http.ResponseWriter, r *http.Request) {
	var req refreshTokenRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil || req.RefreshToken == "" {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "refresh_token", chiMiddleware.GetReqID(r.Context()))
		return
	}

	session, err := h.authService.RefreshSession(r.Context(), req.RefreshToken)
	if err != nil {
		if errors.Is(err, service.ErrUnauthorized) {
			apierr.WriteError(w, http.StatusUnauthorized, apierr.CodeUnauthorized, "refresh_token", chiMiddleware.GetReqID(r.Context()))
			return
		}
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", chiMiddleware.GetReqID(r.Context()))
		return
	}
	apierr.WriteJSON(w, http.StatusOK, session)
}

func (h *AuthHandler) Logout(w http.ResponseWriter, r *http.Request) {
	var req refreshTokenRequest
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(&req); err != nil {
		apierr.WriteError(w, http.StatusBadRequest, apierr.CodeInvalidPayload, "refresh_token", chiMiddleware.GetReqID(r.Context()))
		return
	}
	if err := h.authService.Logout(r.Context(), req.RefreshToken); err != nil {
		apierr.WriteError(w, http.StatusInternalServerError, apierr.CodeInternal, "", chiMiddleware.GetReqID(r.Context()))
		return
	}
	w.WriteHeader(http.StatusNoContent)
}
