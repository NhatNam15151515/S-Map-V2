package service

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/storage"
)

const (
	manifestSchemaVersion  = 1
	contentTypeJSON        = "application/json; charset=utf-8"
	contentTypeOctetStream = "application/octet-stream"
)

// ErrManifestNotFound is returned when no map manifest has been published to R2 yet.
var ErrManifestNotFound = errors.New("map manifest not found")

type BasePackInfo struct {
	Version   string `json:"version"`
	SizeBytes int64  `json:"size_bytes"`
	SHA256    string `json:"sha256"`
	ObjectKey string `json:"object_key,omitempty"`
	URL       string `json:"url"`
}

type OverlayCounts struct {
	Hazards    int `json:"hazards"`
	SpeedSigns int `json:"speed_signs"`
	Pois       int `json:"pois"`
}

type OverlayPackInfo struct {
	Version   string        `json:"version"`
	SizeBytes int64         `json:"size_bytes"`
	SHA256    string        `json:"sha256"`
	ObjectKey string        `json:"object_key,omitempty"`
	URL       string        `json:"url"`
	BuiltAt   string        `json:"built_at"`
	Counts    OverlayCounts `json:"counts"`
}

type MapManifest struct {
	SchemaVersion int              `json:"schema_version"`
	UpdatedAt     string           `json:"updated_at"`
	BasePack      *BasePackInfo    `json:"base_pack,omitempty"`
	OverlayPack   *OverlayPackInfo `json:"overlay_pack,omitempty"`
}

type MapsManifestService struct {
	store       storage.ObjectStore
	manifestKey string
}

func NewMapsManifestService(store storage.ObjectStore, manifestKey string) *MapsManifestService {
	return &MapsManifestService{
		store:       store,
		manifestKey: manifestKey,
	}
}

// GetManifest loads manifest.json from R2 and resolves public download URLs from config when omitted.
func (s *MapsManifestService) GetManifest(ctx context.Context) (MapManifest, error) {
	raw, err := s.store.GetBytes(ctx, s.manifestKey)
	if err != nil {
		if errors.Is(err, storage.ErrObjectNotFound) {
			return MapManifest{}, ErrManifestNotFound
		}
		return MapManifest{}, fmt.Errorf("load map manifest: %w", err)
	}

	var m MapManifest
	if err := json.Unmarshal(raw, &m); err != nil {
		return MapManifest{}, fmt.Errorf("decode map manifest: %w", err)
	}
	if m.BasePack != nil && m.BasePack.URL == "" && m.BasePack.ObjectKey != "" {
		m.BasePack.URL = s.store.PublicURL(m.BasePack.ObjectKey)
	}
	if m.OverlayPack != nil && m.OverlayPack.URL == "" && m.OverlayPack.ObjectKey != "" {
		m.OverlayPack.URL = s.store.PublicURL(m.OverlayPack.ObjectKey)
	}
	return m, nil
}

type PublishOverlayInput struct {
	LocalPath    string
	OverlayKey   string
	Version      string
	SizeBytes    int64
	SHA256       string
	HazardsCount int
	SpeedsCount  int
	PoisCount    int
}

// PublishOverlay uploads community_overlay.db to R2 and atomically updates manifest.json
// while preserving any existing base_pack metadata.
func (s *MapsManifestService) PublishOverlay(
	ctx context.Context,
	in PublishOverlayInput,
) (MapManifest, error) {
	if err := s.store.PutFile(ctx, in.OverlayKey, contentTypeOctetStream, in.LocalPath); err != nil {
		return MapManifest{}, fmt.Errorf("upload overlay sqlite: %w", err)
	}

	manifest, err := s.GetManifest(ctx)
	if err != nil && !errors.Is(err, ErrManifestNotFound) {
		return MapManifest{}, err
	}

	now := time.Now().UTC().Format(time.RFC3339)
	manifest.SchemaVersion = manifestSchemaVersion
	manifest.UpdatedAt = now
	manifest.OverlayPack = &OverlayPackInfo{
		Version:   in.Version,
		SizeBytes: in.SizeBytes,
		SHA256:    in.SHA256,
		ObjectKey: in.OverlayKey,
		URL:       s.store.PublicURL(in.OverlayKey),
		BuiltAt:   now,
		Counts: OverlayCounts{
			Hazards:    in.HazardsCount,
			SpeedSigns: in.SpeedsCount,
			Pois:       in.PoisCount,
		},
	}

	payload, err := json.MarshalIndent(manifest, "", "  ")
	if err != nil {
		return MapManifest{}, fmt.Errorf("encode map manifest: %w", err)
	}
	if err := s.store.PutBytes(ctx, s.manifestKey, contentTypeJSON, payload); err != nil {
		return MapManifest{}, fmt.Errorf("upload map manifest: %w", err)
	}
	return manifest, nil
}
