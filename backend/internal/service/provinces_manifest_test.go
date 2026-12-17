package service

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"testing"
)

func seed34Provinces(t *testing.T, store *memObjectStore) {
	t.Helper()
	provinces := make([]ProvincePackInfo, 0, 34)
	for i := 1; i <= 34; i++ {
		code := fmt.Sprintf("VN-%02d", i)
		provinces = append(provinces, ProvincePackInfo{
			Code:       code,
			Name:       fmt.Sprintf("Tỉnh %02d", i),
			ColorSlot:  i % 6,
			MergedFrom: []string{fmt.Sprintf("Cũ %02d", i)},
			BBox:       [4]float64{105.0, 10.0, 107.0, 12.0},
			BasePack: &BasePackInfo{
				Version:   "2026.12",
				SizeBytes: 35000000,
				SHA256:    fmt.Sprintf("sha256-%02d", i),
			},
		})
	}
	raw, _ := json.Marshal(ProvincePackManifest{
		SchemaVersion: 1,
		UpdatedAt:     "2026-12-17T14:00:00Z",
		Provinces:     provinces,
	})
	_ = store.PutBytes(context.Background(), "provinces/manifest.json", contentTypeJSON, raw)
}

func TestProvincesManifestService_List34AndGetByCode(t *testing.T) {
	store := newMemObjectStore("https://maps.example.com")
	seed34Provinces(t, store)

	svc := NewProvincesManifestService(store, "provinces/manifest.json", "provinces")
	all, err := svc.ListProvinces(context.Background())
	if err != nil {
		t.Fatalf("ListProvinces failed: %v", err)
	}
	if len(all.Provinces) != 34 {
		t.Fatalf("expected 34 provinces, got %d", len(all.Provinces))
	}
	if all.Provinces[0].BasePack.URL != "https://maps.example.com/provinces/vn-01/base-2026.12.zip" {
		t.Fatalf("unexpected resolved base pack URL: %q", all.Provinces[0].BasePack.URL)
	}

	one, err := svc.GetProvinceByCode(context.Background(), "vn-05")
	if err != nil {
		t.Fatalf("GetProvinceByCode failed: %v", err)
	}
	if one.Code != "VN-05" || one.BasePack.SHA256 != "sha256-05" {
		t.Fatalf("unexpected province: %+v", one)
	}

	_, err = svc.GetProvinceByCode(context.Background(), "VN-INVALID")
	if !errors.Is(err, ErrProvinceNotFound) {
		t.Fatalf("expected ErrProvinceNotFound, got %v", err)
	}
}

func TestProvincesManifestService_PublishProvinceOverlay(t *testing.T) {
	store := newMemObjectStore("https://maps.example.com")
	seed34Provinces(t, store)

	tmp := filepath.Join(t.TempDir(), "overlay_vn-01.db")
	if err := os.WriteFile(tmp, []byte("sqlite"), 0o600); err != nil {
		t.Fatalf("write temp: %v", err)
	}

	svc := NewProvincesManifestService(store, "provinces/manifest.json", "provinces")
	updated, err := svc.PublishProvinceOverlay(context.Background(), "VN-01", PublishOverlayInput{
		LocalPath:   tmp,
		Version:     "20261217",
		SizeBytes:   6,
		SHA256:      "ov-sha",
		SpeedsCount: 12,
		PoisCount:   4,
	})
	if err != nil {
		t.Fatalf("PublishProvinceOverlay failed: %v", err)
	}
	if updated.OverlayPack == nil || updated.OverlayPack.URL != "https://maps.example.com/provinces/vn-01/overlay-20261217.db" {
		t.Fatalf("unexpected updated overlay pack: %+v", updated.OverlayPack)
	}
}
