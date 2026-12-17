package service

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/storage"
)

// ErrProvinceNotFound is returned when the requested 2025 province code does not exist in the manifest.
var ErrProvinceNotFound = errors.New("province code not found")

type ProvincePackInfo struct {
	Code        string           `json:"code"`
	Name        string           `json:"name"`
	Region      string           `json:"region,omitempty"`
	ColorSlot   int              `json:"color_slot"`
	MergedFrom  []string         `json:"merged_from,omitempty"`
	BBox        [4]float64       `json:"bbox"`
	BasePack    *BasePackInfo    `json:"base_pack,omitempty"`
	OverlayPack *OverlayPackInfo `json:"overlay_pack,omitempty"`
}

type ProvincePackManifest struct {
	SchemaVersion int                `json:"schema_version"`
	UpdatedAt     string             `json:"updated_at"`
	Provinces     []ProvincePackInfo `json:"provinces"`
}

type ProvincesManifestService struct {
	store           storage.ObjectStore
	manifestKey     string
	provincesPrefix string
}

func NewProvincesManifestService(
	store storage.ObjectStore,
	manifestKey string,
	provincesPrefix string,
) *ProvincesManifestService {
	return &ProvincesManifestService{
		store:           store,
		manifestKey:     manifestKey,
		provincesPrefix: strings.Trim(strings.TrimSpace(provincesPrefix), "/"),
	}
}

// BaseObjectKey builds the standardized R2 object key: <prefix>/<code>/base-<version>.zip.
func (s *ProvincesManifestService) BaseObjectKey(code, version string) string {
	normCode := strings.ToLower(strings.TrimSpace(code))
	return fmt.Sprintf("%s/%s/base-%s.zip", s.provincesPrefix, normCode, strings.TrimSpace(version))
}

// OverlayObjectKey builds the standardized R2 object key: <prefix>/<code>/overlay-<version>.db.
func (s *ProvincesManifestService) OverlayObjectKey(code, version string) string {
	normCode := strings.ToLower(strings.TrimSpace(code))
	return fmt.Sprintf("%s/%s/overlay-%s.db", s.provincesPrefix, normCode, strings.TrimSpace(version))
}

// ListProvinces loads the 34-province (2025) manifest from R2 and resolves public download URLs.
func (s *ProvincesManifestService) ListProvinces(ctx context.Context) (ProvincePackManifest, error) {
	raw, err := s.store.GetBytes(ctx, s.manifestKey)
	if err != nil {
		if errors.Is(err, storage.ErrObjectNotFound) {
			return ProvincePackManifest{}, ErrManifestNotFound
		}
		return ProvincePackManifest{}, fmt.Errorf("load provinces manifest: %w", err)
	}

	var m ProvincePackManifest
	if err := json.Unmarshal(raw, &m); err != nil {
		return ProvincePackManifest{}, fmt.Errorf("decode provinces manifest: %w", err)
	}

	for i := range m.Provinces {
		s.resolveProvinceURLs(&m.Provinces[i])
	}
	return m, nil
}

// GetProvinceByCode returns download metadata for a single 2025 province code (case-insensitive).
func (s *ProvincesManifestService) GetProvinceByCode(ctx context.Context, code string) (ProvincePackInfo, error) {
	norm := strings.ToUpper(strings.TrimSpace(code))
	if norm == "" {
		return ProvincePackInfo{}, ErrProvinceNotFound
	}

	m, err := s.ListProvinces(ctx)
	if err != nil {
		return ProvincePackInfo{}, err
	}

	for _, p := range m.Provinces {
		if strings.EqualFold(p.Code, norm) {
			return p, nil
		}
	}
	return ProvincePackInfo{}, ErrProvinceNotFound
}

// PublishProvinceOverlay uploads a province-scoped overlay SQLite DB to R2 and updates provinces/manifest.json.
func (s *ProvincesManifestService) PublishProvinceOverlay(
	ctx context.Context,
	code string,
	in PublishOverlayInput,
) (ProvincePackInfo, error) {
	m, err := s.ListProvinces(ctx)
	if err != nil {
		return ProvincePackInfo{}, err
	}

	idx := -1
	for i := range m.Provinces {
		if strings.EqualFold(m.Provinces[i].Code, code) {
			idx = i
			break
		}
	}
	if idx < 0 {
		return ProvincePackInfo{}, ErrProvinceNotFound
	}

	overlayKey := in.OverlayKey
	if overlayKey == "" {
		overlayKey = s.OverlayObjectKey(m.Provinces[idx].Code, in.Version)
	}
	if err := s.store.PutFile(ctx, overlayKey, contentTypeOctetStream, in.LocalPath); err != nil {
		return ProvincePackInfo{}, fmt.Errorf("upload province overlay %q: %w", code, err)
	}

	now := time.Now().UTC().Format(time.RFC3339)
	m.SchemaVersion = manifestSchemaVersion
	m.UpdatedAt = now
	m.Provinces[idx].OverlayPack = &OverlayPackInfo{
		Version:   in.Version,
		SizeBytes: in.SizeBytes,
		SHA256:    in.SHA256,
		ObjectKey: overlayKey,
		URL:       s.store.PublicURL(overlayKey),
		BuiltAt:   now,
		Counts: OverlayCounts{
			Hazards:    in.HazardsCount,
			SpeedSigns: in.SpeedsCount,
			Pois:       in.PoisCount,
		},
	}

	payload, err := json.MarshalIndent(m, "", "  ")
	if err != nil {
		return ProvincePackInfo{}, fmt.Errorf("encode provinces manifest: %w", err)
	}
	if err := s.store.PutBytes(ctx, s.manifestKey, contentTypeJSON, payload); err != nil {
		return ProvincePackInfo{}, fmt.Errorf("upload provinces manifest: %w", err)
	}
	return m.Provinces[idx], nil
}

func (s *ProvincesManifestService) resolveProvinceURLs(p *ProvincePackInfo) {
	if p.BasePack != nil && p.BasePack.URL == "" {
		key := p.BasePack.ObjectKey
		if key == "" && p.BasePack.Version != "" {
			key = s.BaseObjectKey(p.Code, p.BasePack.Version)
			p.BasePack.ObjectKey = key
		}
		if key != "" {
			p.BasePack.URL = s.store.PublicURL(key)
		}
	}
	if p.OverlayPack != nil && p.OverlayPack.URL == "" {
		key := p.OverlayPack.ObjectKey
		if key == "" && p.OverlayPack.Version != "" {
			key = s.OverlayObjectKey(p.Code, p.OverlayPack.Version)
			p.OverlayPack.ObjectKey = key
		}
		if key != "" {
			p.OverlayPack.URL = s.store.PublicURL(key)
		}
	}
}
