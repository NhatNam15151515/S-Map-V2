package config

import (
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/caarlos0/env/v11"
)

const (
	minPortNumber      = 1
	maxPortNumber      = 65535
	minJWTSecretLength = 32
)

// Config holds all runtime settings loaded strictly from environment variables.
// Zero secrets, URLs, buckets, or consensus thresholds are hardcoded in business logic.
type Config struct {
	AppEnv  string `env:"APP_ENV" envDefault:"development"`
	AppName string `env:"APP_NAME" envDefault:"smap-api"`

	HTTP      HTTPConfig
	Database  DatabaseConfig
	Auth      AuthConfig
	RateLimit RateLimitConfig
	R2        R2Config
	Consensus ConsensusConfig
}

type HTTPConfig struct {
	Port            int           `env:"HTTP_PORT" envDefault:"8080"`
	ReadTimeout     time.Duration `env:"HTTP_READ_TIMEOUT" envDefault:"10s"`
	WriteTimeout    time.Duration `env:"HTTP_WRITE_TIMEOUT" envDefault:"15s"`
	IdleTimeout     time.Duration `env:"HTTP_IDLE_TIMEOUT" envDefault:"60s"`
	ShutdownTimeout time.Duration `env:"HTTP_SHUTDOWN_TIMEOUT" envDefault:"10s"`
	MaxBodyBytes    int64         `env:"HTTP_MAX_BODY_BYTES" envDefault:"1048576"`
}

type DatabaseConfig struct {
	URL      string `env:"DATABASE_URL,required"`
	MaxConns int32  `env:"DB_MAX_CONNS" envDefault:"16"`
	MinConns int32  `env:"DB_MIN_CONNS" envDefault:"2"`
}

type AuthConfig struct {
	JWTSecret      string        `env:"JWT_SECRET,required"`
	AccessTTL      time.Duration `env:"JWT_ACCESS_TTL" envDefault:"15m"`
	RefreshTTL     time.Duration `env:"JWT_REFRESH_TTL" envDefault:"720h"`
	GoogleClientID string        `env:"GOOGLE_CLIENT_ID"`
}

type RateLimitConfig struct {
	RequestsPerSecond float64 `env:"RATE_LIMIT_RPS" envDefault:"20"`
	Burst             int     `env:"RATE_LIMIT_BURST" envDefault:"40"`
}

type R2Config struct {
	AccountID            string `env:"R2_ACCOUNT_ID"`
	AccessKeyID          string `env:"R2_ACCESS_KEY_ID"`
	SecretAccessKey      string `env:"R2_SECRET_ACCESS_KEY"`
	Bucket               string `env:"R2_BUCKET" envDefault:"smap-maps"`
	PublicBaseURL        string `env:"R2_PUBLIC_BASE_URL"`
	ManifestKey          string `env:"R2_MANIFEST_KEY" envDefault:"manifest.json"`
	OverlayKey           string `env:"R2_OVERLAY_KEY" envDefault:"community_overlay.db"`
	ProvincesPrefix      string `env:"R2_PROVINCES_PREFIX" envDefault:"provinces"`
	ProvincesManifestKey string `env:"R2_PROVINCES_MANIFEST_KEY" envDefault:"provinces/manifest.json"`
}

// IsConfigured returns true when all mandatory Cloudflare R2 credentials are present.
func (c R2Config) IsConfigured() bool {
	return c.AccountID != "" && c.AccessKeyID != "" && c.SecretAccessKey != "" && c.Bucket != ""
}

// EndpointURL builds the S3-compatible Cloudflare R2 API endpoint from AccountID.
func (c R2Config) EndpointURL() string {
	return fmt.Sprintf("https://%s.r2.cloudflarestorage.com", strings.TrimSpace(c.AccountID))
}

// PublicURL builds the public CDN download URL for a given R2 object key.
func (c R2Config) PublicURL(objectKey string) string {
	base := strings.TrimRight(strings.TrimSpace(c.PublicBaseURL), "/")
	key := strings.TrimLeft(strings.TrimSpace(objectKey), "/")
	if base == "" {
		return key
	}
	return base + "/" + key
}

type ConsensusConfig struct {
	SpeedRadiusMeters       float64 `env:"CONSENSUS_SPEED_RADIUS_M" envDefault:"30.0"`
	SpeedHeadingTolerance   float64 `env:"CONSENSUS_SPEED_HEADING_TOLERANCE_DEG" envDefault:"45.0"`
	SpeedMinReports         int     `env:"CONSENSUS_SPEED_MIN_REPORTS" envDefault:"3"`
	SpeedMinUniqueUsers     int     `env:"CONSENSUS_SPEED_MIN_UNIQUE_USERS" envDefault:"2"`
	SpeedMinRatio           float64 `env:"CONSENSUS_SPEED_MIN_RATIO" envDefault:"0.65"`
	UserManualWeight        float64 `env:"CONSENSUS_USER_MANUAL_WEIGHT" envDefault:"2.0"`
	AIOfflineWeight         float64 `env:"CONSENSUS_AI_OFFLINE_WEIGHT" envDefault:"1.0"`
	PoiRadiusMeters         float64 `env:"CONSENSUS_POI_RADIUS_M" envDefault:"35.0"`
	PoiNameSimilarity       float64 `env:"CONSENSUS_POI_NAME_SIMILARITY" envDefault:"0.72"`
	PoiMinReports           int     `env:"CONSENSUS_POI_MIN_REPORTS" envDefault:"2"`
	PoiMinUniqueUsers       int     `env:"CONSENSUS_POI_MIN_UNIQUE_USERS" envDefault:"2"`
}

// Load parses environment variables and validates all invariants fail-fast.
func Load() (Config, error) {
	return LoadFromMap(nil)
}

// LoadFromMap parses from a custom env map (for deterministic unit tests) or os.Environ when nil.
func LoadFromMap(environment map[string]string) (Config, error) {
	var cfg Config
	opts := env.Options{}
	if environment != nil {
		opts.Environment = environment
	}
	if err := env.ParseWithOptions(&cfg, opts); err != nil {
		return Config{}, fmt.Errorf("parse environment config: %w", err)
	}
	if err := cfg.Validate(); err != nil {
		return Config{}, fmt.Errorf("validate config: %w", err)
	}
	return cfg, nil
}

// Validate checks domain bounds so misconfiguration fails immediately at startup.
func (c Config) Validate() error {
	if c.HTTP.Port < minPortNumber || c.HTTP.Port > maxPortNumber {
		return fmt.Errorf("HTTP_PORT must be between %d and %d", minPortNumber, maxPortNumber)
	}
	if c.HTTP.MaxBodyBytes <= 0 {
		return errors.New("HTTP_MAX_BODY_BYTES must be positive")
	}
	if len(c.Auth.JWTSecret) < minJWTSecretLength {
		return fmt.Errorf("JWT_SECRET must be at least %d characters", minJWTSecretLength)
	}
	if c.Database.MaxConns < c.Database.MinConns || c.Database.MinConns < 0 {
		return errors.New("DB_MAX_CONNS must be >= DB_MIN_CONNS >= 0")
	}
	if c.RateLimit.RequestsPerSecond <= 0 || c.RateLimit.Burst <= 0 {
		return errors.New("RATE_LIMIT_RPS and RATE_LIMIT_BURST must be positive")
	}
	if c.Consensus.SpeedRadiusMeters <= 0 || c.Consensus.PoiRadiusMeters <= 0 {
		return errors.New("consensus radii must be positive")
	}
	if c.Consensus.SpeedMinRatio <= 0 || c.Consensus.SpeedMinRatio > 1 {
		return errors.New("CONSENSUS_SPEED_MIN_RATIO must be in (0, 1]")
	}
	if c.Consensus.UserManualWeight <= c.Consensus.AIOfflineWeight {
		return errors.New("CONSENSUS_USER_MANUAL_WEIGHT must be greater than CONSENSUS_AI_OFFLINE_WEIGHT")
	}
	return nil
}

// Address returns the formatted listen address (e.g. ":8080").
func (c HTTPConfig) Address() string {
	return fmt.Sprintf(":%d", c.Port)
}
