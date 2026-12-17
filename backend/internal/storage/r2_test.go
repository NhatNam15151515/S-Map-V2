package storage

import (
	"errors"
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
)

func TestNewR2Client_FailFastWhenUnconfigured(t *testing.T) {
	_, err := NewR2Client(config.R2Config{Bucket: "smap-maps"})
	if !errors.Is(err, ErrNotConfigured) {
		t.Fatalf("expected ErrNotConfigured, got %v", err)
	}
}

func TestNewR2Client_PublicURLAndEndpoint(t *testing.T) {
	cfg := config.R2Config{
		AccountID:       "acct123",
		AccessKeyID:     "key",
		SecretAccessKey: "secret",
		Bucket:          "smap-maps",
		PublicBaseURL:   "https://maps.example.com/",
	}
	client, err := NewR2Client(cfg)
	if err != nil {
		t.Fatalf("NewR2Client failed: %v", err)
	}
	if got := cfg.EndpointURL(); got != "https://acct123.r2.cloudflarestorage.com" {
		t.Fatalf("unexpected endpoint: %q", got)
	}
	if got := client.PublicURL("/community_overlay.db"); got != "https://maps.example.com/community_overlay.db" {
		t.Fatalf("unexpected public URL: %q", got)
	}
}
