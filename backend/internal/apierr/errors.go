package apierr

import (
	"encoding/json"
	"net/http"
)

// Code represents a stable machine-readable API error code.
// Client apps map these codes to localized strings (zero hardcoded user messages in backend).
type Code string

const (
	CodeInvalidPayload     Code = "ERR_INVALID_PAYLOAD"
	CodePayloadTooLarge    Code = "ERR_PAYLOAD_TOO_LARGE"
	CodeInvalidCoordinates Code = "ERR_INVALID_COORDINATES"
	CodeUnauthorized       Code = "ERR_UNAUTHORIZED"
	CodeTokenExpired       Code = "ERR_TOKEN_EXPIRED" //nolint:gosec // canonical API error code, not a secret
	CodeForbidden          Code = "ERR_FORBIDDEN"
	CodeNotFound           Code = "ERR_NOT_FOUND"
	CodeProvinceNotFound   Code = "ERR_PROVINCE_NOT_FOUND"
	CodeRateLimited        Code = "ERR_RATE_LIMITED"
	CodeInternal           Code = "ERR_INTERNAL"
)

const contentTypeJSON = "application/json; charset=utf-8"

// Response is the canonical error JSON envelope returned by all endpoints.
type Response struct {
	Code      Code   `json:"code"`
	Field     string `json:"field,omitempty"`
	RequestID string `json:"request_id,omitempty"`
}

// WriteJSON writes a JSON payload with the given HTTP status code.
func WriteJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", contentTypeJSON)
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

// WriteError writes a canonical machine-readable error envelope.
func WriteError(w http.ResponseWriter, status int, code Code, field string, requestID string) {
	WriteJSON(w, status, Response{
		Code:      code,
		Field:     field,
		RequestID: requestID,
	})
}
