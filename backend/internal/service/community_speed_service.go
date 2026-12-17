package service

import (
	"context"
	"fmt"
	"math"
	"strings"
	"time"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgtype"
)

const (
	MaxSpeedLimitsPerBatch = 200
	minSpeedLimitKmh       = 10.0
	maxSpeedLimitKmh       = 150.0
	minConfidence          = 0.0
	maxConfidence          = 1.0
	fullCircleDegrees      = 360.0
	sourceUserManual       = "user_manual"
	sourceAIOffline        = "ai_offline"
)

type SyncSpeedLimitInput struct {
	ClientID      string    `json:"client_id"`
	Lat           float64   `json:"lat"`
	Lon           float64   `json:"lon"`
	HeadingDeg    *float64  `json:"heading_deg,omitempty"`
	SpeedLimitKmh float64   `json:"speed_limit_kmh"`
	Source        string    `json:"source"`
	Confidence    float64   `json:"confidence"`
	UpdatedAt     time.Time `json:"updated_at"`
}

type CommunitySpeedService struct {
	store repo.Store
}

func NewCommunitySpeedService(store repo.Store) *CommunitySpeedService {
	return &CommunitySpeedService{store: store}
}

func (s *CommunitySpeedService) SyncBatch(ctx context.Context, userID uuid.UUID, items []SyncSpeedLimitInput) ([]string, error) {
	if len(items) == 0 || len(items) > MaxSpeedLimitsPerBatch {
		return nil, ValidationError{Field: "speed_limits"}
	}

	for _, item := range items {
		if err := validateSpeedLimitInput(item); err != nil {
			return nil, err
		}
	}

	syncedIDs := make([]string, 0, len(items))
	err := s.store.ExecTx(ctx, func(q repo.Querier) error {
		for _, item := range items {
			cid := strings.TrimSpace(item.ClientID)
			ts := item.UpdatedAt.UTC()
			if ts.IsZero() {
				ts = time.Now().UTC()
			}
			var heading pgtype.Float8
			if item.HeadingDeg != nil {
				normalized := math.Mod(math.Mod(*item.HeadingDeg, fullCircleDegrees)+fullCircleDegrees, fullCircleDegrees)
				heading = pgtype.Float8{Float64: normalized, Valid: true}
			}

			if _, err := q.UpsertCommunitySpeedLimit(ctx, repo.UpsertCommunitySpeedLimitParams{
				UserID:        userID,
				ClientID:      cid,
				Lat:           item.Lat,
				Lon:           item.Lon,
				HeadingDeg:    heading,
				SpeedLimitKmh: item.SpeedLimitKmh,
				Source:        strings.TrimSpace(item.Source),
				Confidence:    item.Confidence,
				UpdatedAt:     pgtype.Timestamptz{Time: ts, Valid: true},
			}); err != nil {
				return fmt.Errorf("upsert speed limit %s: %w", cid, err)
			}
			syncedIDs = append(syncedIDs, cid)
		}
		return nil
	})
	if err != nil {
		return nil, err
	}
	return syncedIDs, nil
}

func validateSpeedLimitInput(item SyncSpeedLimitInput) error {
	if strings.TrimSpace(item.ClientID) == "" {
		return ValidationError{Field: "client_id"}
	}
	if !isValidLatLon(item.Lat, item.Lon) {
		return ValidationError{Field: "coordinates"}
	}
	if item.SpeedLimitKmh < minSpeedLimitKmh || item.SpeedLimitKmh > maxSpeedLimitKmh {
		return ValidationError{Field: "speed_limit_kmh"}
	}
	src := strings.TrimSpace(item.Source)
	if src != sourceUserManual && src != sourceAIOffline {
		return ValidationError{Field: "source"}
	}
	if item.Confidence < minConfidence || item.Confidence > maxConfidence {
		return ValidationError{Field: "confidence"}
	}
	return nil
}
