package service

import (
	"context"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/storage"
)

type memObjectStore struct {
	objects map[string][]byte
	baseURL string
}

func newMemObjectStore(baseURL string) *memObjectStore {
	return &memObjectStore{
		objects: make(map[string][]byte),
		baseURL: baseURL,
	}
}

func (m *memObjectStore) PutBytes(_ context.Context, key string, _ string, data []byte) error {
	cp := make([]byte, len(data))
	copy(cp, data)
	m.objects[key] = cp
	return nil
}

func (m *memObjectStore) PutFile(ctx context.Context, key string, contentType string, localPath string) error {
	data, err := os.ReadFile(localPath)
	if err != nil {
		return err
	}
	return m.PutBytes(ctx, key, contentType, data)
}

func (m *memObjectStore) GetBytes(_ context.Context, key string) ([]byte, error) {
	data, ok := m.objects[key]
	if !ok {
		return nil, storage.ErrObjectNotFound
	}
	return data, nil
}

func (m *memObjectStore) PublicURL(key string) string {
	return m.baseURL + "/" + key
}

func TestMapsManifestService_PublishPreservesBasePackAndResolvesURLs(t *testing.T) {
	store := newMemObjectStore("https://maps.example.com")
	seed := MapManifest{
		SchemaVersion: 1,
		BasePack: &BasePackInfo{
			Version:   "2026.12",
			SizeBytes: 964000000,
			SHA256:    "abc123",
			ObjectKey: "vietnam.zip",
		},
	}
	rawSeed, _ := json.Marshal(seed)
	_ = store.PutBytes(context.Background(), "manifest.json", contentTypeJSON, rawSeed)

	tmpFile := filepath.Join(t.TempDir(), "community_overlay.db")
	if err := os.WriteFile(tmpFile, []byte("sqlite-bytes"), 0o600); err != nil {
		t.Fatalf("write temp file: %v", err)
	}

	svc := NewMapsManifestService(store, "manifest.json")
	published, err := svc.PublishOverlay(context.Background(), PublishOverlayInput{
		LocalPath:    tmpFile,
		OverlayKey:   "community_overlay.db",
		Version:      "overlay-20261217",
		SizeBytes:    12,
		SHA256:       "deadbeef",
		HazardsCount: 10,
		SpeedsCount:  25,
		PoisCount:    7,
	})
	if err != nil {
		t.Fatalf("PublishOverlay failed: %v", err)
	}
	if published.BasePack == nil || published.BasePack.Version != "2026.12" {
		t.Fatalf("expected BasePack to be preserved, got %+v", published.BasePack)
	}
	if published.BasePack.URL != "https://maps.example.com/vietnam.zip" {
		t.Fatalf("expected BasePack URL resolved, got %q", published.BasePack.URL)
	}
	if published.OverlayPack == nil || published.OverlayPack.Version != "overlay-20261217" {
		t.Fatalf("unexpected OverlayPack: %+v", published.OverlayPack)
	}
	if published.OverlayPack.URL != "https://maps.example.com/community_overlay.db" {
		t.Fatalf("unexpected OverlayPack URL: %q", published.OverlayPack.URL)
	}
	if published.OverlayPack.Counts.SpeedSigns != 25 || published.OverlayPack.Counts.Pois != 7 {
		t.Fatalf("unexpected overlay counts: %+v", published.OverlayPack.Counts)
	}

	reloaded, err := svc.GetManifest(context.Background())
	if err != nil {
		t.Fatalf("GetManifest failed: %v", err)
	}
	if reloaded.OverlayPack == nil || reloaded.OverlayPack.SHA256 != "deadbeef" {
		t.Fatalf("unexpected reloaded manifest: %+v", reloaded)
	}
}

func TestMapsManifestService_NotFound(t *testing.T) {
	svc := NewMapsManifestService(newMemObjectStore("https://maps.example.com"), "manifest.json")
	_, err := svc.GetManifest(context.Background())
	if !errors.Is(err, ErrManifestNotFound) {
		t.Fatalf("expected ErrManifestNotFound, got %v", err)
	}
}
