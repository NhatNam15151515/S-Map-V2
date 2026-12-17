package config_test

import (
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
)

func validEnv() map[string]string {
	return map[string]string{
		"DATABASE_URL": "postgres://smap:secret@localhost:5432/smap?sslmode=disable",
		"JWT_SECRET":   "12345678901234567890123456789012",
	}
}

func TestLoadFromMap_SuccessAndDefaults(t *testing.T) {
	cfg, err := config.LoadFromMap(validEnv())
	if err != nil {
		t.Fatalf("expected valid config, got error: %v", err)
	}
	if cfg.HTTP.Port != 8080 {
		t.Fatalf("expected default port 8080, got %d", cfg.HTTP.Port)
	}
	if cfg.Consensus.SpeedRadiusMeters != 30.0 {
		t.Fatalf("expected default speed radius 30.0, got %f", cfg.Consensus.SpeedRadiusMeters)
	}
	if cfg.Consensus.UserManualWeight <= cfg.Consensus.AIOfflineWeight {
		t.Fatal("expected user manual weight > ai offline weight")
	}
}

func TestLoadFromMap_FailFastOnMissingRequiredEnv(t *testing.T) {
	_, err := config.LoadFromMap(map[string]string{})
	if err == nil {
		t.Fatal("expected error when required DATABASE_URL and JWT_SECRET are missing")
	}
}

func TestLoadFromMap_RejectsShortJWTSecret(t *testing.T) {
	env := validEnv()
	env["JWT_SECRET"] = "too-short"
	if _, err := config.LoadFromMap(env); err == nil {
		t.Fatal("expected validation error for short JWT_SECRET")
	}
}

func TestLoadFromMap_RejectsInvalidConsensusWeights(t *testing.T) {
	env := validEnv()
	env["CONSENSUS_USER_MANUAL_WEIGHT"] = "1.0"
	env["CONSENSUS_AI_OFFLINE_WEIGHT"] = "2.0"
	if _, err := config.LoadFromMap(env); err == nil {
		t.Fatal("expected validation error when user manual weight <= ai offline weight")
	}
}
