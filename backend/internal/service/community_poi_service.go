package service

import (
	"context"
	"fmt"
	"strings"
	"time"
	"unicode"
	"unicode/utf8"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgtype"
	"golang.org/x/text/unicode/norm"
)

const (
	MaxCommunityPoisPerBatch = 100
	maxPoiNameRunes          = 160
	maxPoiAddressRunes       = 250
	maxPoiPhoneRunes         = 32
	maxPoiHoursRunes         = 120
	maxPoiNoteRunes          = 500
	poiActionCreate          = "create"
	poiActionUpdate          = "update"
)

type SyncCommunityPoiInput struct {
	ClientID     string    `json:"client_id"`
	ActionType   string    `json:"action_type"`
	TargetPoiKey string    `json:"target_poi_key,omitempty"`
	Name         string    `json:"name"`
	NameASCII    string    `json:"name_ascii,omitempty"`
	Category     string    `json:"category,omitempty"`
	SubCategory  string    `json:"sub_category,omitempty"`
	Lat          float64   `json:"lat"`
	Lon          float64   `json:"lon"`
	Address      string    `json:"address,omitempty"`
	Street       string    `json:"street,omitempty"`
	HouseNumber  string    `json:"house_number,omitempty"`
	Phone        string    `json:"phone,omitempty"`
	OpeningHours string    `json:"opening_hours,omitempty"`
	Note         string    `json:"note,omitempty"`
	UpdatedAt    time.Time `json:"updated_at"`
}

type CommunityPoiService struct {
	store repo.Store
}

func NewCommunityPoiService(store repo.Store) *CommunityPoiService {
	return &CommunityPoiService{store: store}
}

func (s *CommunityPoiService) SyncBatch(ctx context.Context, userID uuid.UUID, items []SyncCommunityPoiInput) ([]string, error) {
	if len(items) == 0 || len(items) > MaxCommunityPoisPerBatch {
		return nil, ValidationError{Field: "pois"}
	}

	for _, item := range items {
		if err := validateCommunityPoiInput(item); err != nil {
			return nil, err
		}
	}

	syncedIDs := make([]string, 0, len(items))
	err := s.store.ExecTx(ctx, func(q repo.Querier) error {
		for _, item := range items {
			cid := strings.TrimSpace(item.ClientID)
			action := strings.ToLower(strings.TrimSpace(item.ActionType))
			name := strings.TrimSpace(item.Name)
			nameASCII := strings.TrimSpace(item.NameASCII)
			if nameASCII == "" {
				nameASCII = StripVietnameseDiacritics(name)
			}
			ts := item.UpdatedAt.UTC()
			if ts.IsZero() {
				ts = time.Now().UTC()
			}

			var targetKey pgtype.Text
			if action == poiActionUpdate {
				targetKey = optionalText(item.TargetPoiKey)
			}

			if _, err := q.UpsertCommunityPoi(ctx, repo.UpsertCommunityPoiParams{
				UserID:       userID,
				ClientID:     cid,
				ActionType:   action,
				TargetPoiKey: targetKey,
				Name:         name,
				NameAscii:    nameASCII,
				Category:     optionalText(item.Category),
				SubCategory:  optionalText(item.SubCategory),
				Lat:          item.Lat,
				Lon:          item.Lon,
				Address:      optionalText(item.Address),
				Street:       optionalText(item.Street),
				HouseNumber:  optionalText(item.HouseNumber),
				Phone:        optionalText(item.Phone),
				OpeningHours: optionalText(item.OpeningHours),
				Note:         optionalText(item.Note),
				UpdatedAt:    pgtype.Timestamptz{Time: ts, Valid: true},
			}); err != nil {
				return fmt.Errorf("upsert community poi %s: %w", cid, err)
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

func validateCommunityPoiInput(item SyncCommunityPoiInput) error {
	if strings.TrimSpace(item.ClientID) == "" {
		return ValidationError{Field: "client_id"}
	}
	action := strings.ToLower(strings.TrimSpace(item.ActionType))
	if action != poiActionCreate && action != poiActionUpdate {
		return ValidationError{Field: "action_type"}
	}
	if action == poiActionUpdate && strings.TrimSpace(item.TargetPoiKey) == "" {
		return ValidationError{Field: "target_poi_key"}
	}
	nameLen := utf8.RuneCountInString(strings.TrimSpace(item.Name))
	if nameLen == 0 || nameLen > maxPoiNameRunes {
		return ValidationError{Field: "name"}
	}
	if !isValidLatLon(item.Lat, item.Lon) {
		return ValidationError{Field: "coordinates"}
	}
	if utf8.RuneCountInString(strings.TrimSpace(item.Address)) > maxPoiAddressRunes {
		return ValidationError{Field: "address"}
	}
	if utf8.RuneCountInString(strings.TrimSpace(item.Phone)) > maxPoiPhoneRunes {
		return ValidationError{Field: "phone"}
	}
	if utf8.RuneCountInString(strings.TrimSpace(item.OpeningHours)) > maxPoiHoursRunes {
		return ValidationError{Field: "opening_hours"}
	}
	if utf8.RuneCountInString(strings.TrimSpace(item.Note)) > maxPoiNoteRunes {
		return ValidationError{Field: "note"}
	}
	return nil
}

// StripVietnameseDiacritics converts Vietnamese text to lowercase ASCII for offline search & consensus matching.
func StripVietnameseDiacritics(input string) string {
	lowered := strings.ToLower(input)
	lowered = strings.ReplaceAll(lowered, "đ", "d")
	decomposed := norm.NFD.String(lowered)

	var b strings.Builder
	b.Grow(len(decomposed))
	for _, r := range decomposed {
		if unicode.Is(unicode.Mn, r) {
			continue
		}
		b.WriteRune(r)
	}
	return strings.Join(strings.Fields(b.String()), " ")
}
