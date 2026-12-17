package handler

import (
	"net/http"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/apierr"
)

const healthStatusOK = "ok"

type HealthResponse struct {
	Status  string `json:"status"`
	Service string `json:"service"`
	Env     string `json:"env"`
}

type HealthHandler struct {
	serviceName string
	appEnv      string
}

func NewHealthHandler(serviceName, appEnv string) *HealthHandler {
	return &HealthHandler{
		serviceName: serviceName,
		appEnv:      appEnv,
	}
}

func (h *HealthHandler) GetHealth(w http.ResponseWriter, _ *http.Request) {
	apierr.WriteJSON(w, http.StatusOK, HealthResponse{
		Status:  healthStatusOK,
		Service: h.serviceName,
		Env:     h.appEnv,
	})
}
