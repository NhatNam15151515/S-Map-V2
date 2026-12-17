package consensus

import (
	"testing"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgtype"
)

func defaultConsensusCfg() config.ConsensusConfig {
	return config.ConsensusConfig{
		SpeedRadiusMeters:     30.0,
		SpeedHeadingTolerance: 45.0,
		SpeedMinReports:       2,
		SpeedMinUniqueUsers:   2,
		SpeedMinRatio:         0.65,
		UserManualWeight:      2.0,
		AIOfflineWeight:       1.0,
		PoiRadiusMeters:       35.0,
		PoiNameSimilarity:     0.5,
		PoiMinReports:         2,
		PoiMinUniqueUsers:     2,
	}
}

func f8(v float64) pgtype.Float8 {
	return pgtype.Float8{Float64: v, Valid: true}
}

func txt(v string) pgtype.Text {
	return pgtype.Text{String: v, Valid: true}
}

func TestAggregateSpeedLimits_ManualOutweighsAIAndSeparatesHeading(t *testing.T) {
	u1, u2, u3, u4, u5 := uuid.New(), uuid.New(), uuid.New(), uuid.New(), uuid.New()

	reports := []repo.ListAllCommunitySpeedLimitsRow{
		// Eastbound (~90 deg): 2 manual users vote 50 (total weight 4.0) vs 1 AI votes 60 (weight 1.0) -> 50 wins (0.80)
		{UserID: u1, Lat: 10.78390, Lon: 106.64425, SpeedLimitKmh: 50, HeadingDeg: f8(88), Source: "user_manual", Confidence: 1.0},
		{UserID: u2, Lat: 10.78395, Lon: 106.64428, SpeedLimitKmh: 51, HeadingDeg: f8(94), Source: "user_manual", Confidence: 1.0},
		{UserID: u3, Lat: 10.78392, Lon: 106.64426, SpeedLimitKmh: 60, HeadingDeg: f8(90), Source: "ai_offline", Confidence: 1.0},
		// Westbound (~270 deg) at same spot: 2 users vote 60 -> separate sign
		{UserID: u4, Lat: 10.78391, Lon: 106.64425, SpeedLimitKmh: 60, HeadingDeg: f8(268), Source: "user_manual", Confidence: 1.0},
		{UserID: u5, Lat: 10.78394, Lon: 106.64427, SpeedLimitKmh: 60, HeadingDeg: f8(275), Source: "ai_offline", Confidence: 0.9},
	}

	got := AggregateSpeedLimits(reports, defaultConsensusCfg())
	if len(got) != 2 {
		t.Fatalf("expected 2 directional speed signs, got %d: %+v", len(got), got)
	}

	var east, west *ConsensusSpeedSign
	for i := range got {
		if got[i].HeadingDeg == nil {
			t.Fatalf("expected non-nil heading")
		}
		if *got[i].HeadingDeg < 180 {
			east = &got[i]
		} else {
			west = &got[i]
		}
	}
	if east == nil || west == nil {
		t.Fatalf("expected both eastbound and westbound signs, got %+v", got)
	}
	if east.SpeedLimitKmh != 50 || east.DominantSource != "user_manual" || east.UniqueUserCount != 3 {
		t.Fatalf("unexpected eastbound sign: %+v", *east)
	}
	if west.SpeedLimitKmh != 60 || west.UniqueUserCount != 2 {
		t.Fatalf("unexpected westbound sign: %+v", *west)
	}
}

func TestAggregateSpeedLimits_RejectsSingleUserSpamAndSplitVote(t *testing.T) {
	spammer := uuid.New()
	uA, uB := uuid.New(), uuid.New()

	reports := []repo.ListAllCommunitySpeedLimitsRow{
		// Single user spamming 3 reports -> rejected (UniqueUserCount < 2)
		{UserID: spammer, Lat: 10.77000, Lon: 106.65000, SpeedLimitKmh: 40, HeadingDeg: f8(10), Source: "user_manual", Confidence: 1.0},
		{UserID: spammer, Lat: 10.77002, Lon: 106.65001, SpeedLimitKmh: 40, HeadingDeg: f8(12), Source: "user_manual", Confidence: 1.0},
		{UserID: spammer, Lat: 10.77003, Lon: 106.65002, SpeedLimitKmh: 40, HeadingDeg: f8(11), Source: "user_manual", Confidence: 1.0},
		// 50/50 split vote -> ratio 0.50 < 0.65 -> rejected
		{UserID: uA, Lat: 10.80000, Lon: 106.70000, SpeedLimitKmh: 50, HeadingDeg: f8(180), Source: "user_manual", Confidence: 1.0},
		{UserID: uB, Lat: 10.80001, Lon: 106.70001, SpeedLimitKmh: 60, HeadingDeg: f8(182), Source: "user_manual", Confidence: 1.0},
	}

	got := AggregateSpeedLimits(reports, defaultConsensusCfg())
	if len(got) != 0 {
		t.Fatalf("expected 0 accepted signs, got %d: %+v", len(got), got)
	}
}

func TestAggregatePois_CreateAndUpdateConsensus(t *testing.T) {
	u1, u2, u3 := uuid.New(), uuid.New(), uuid.New()

	reports := []repo.ListAllCommunityPoisRow{
		// Create cluster: 2 users near each other with similar ASCII names
		{
			UserID: u1, ActionType: "create", Name: "Phở Hòa Pasteur", NameAscii: "pho hoa pasteur",
			Lat: 10.78850, Lon: 106.68920, Category: txt("food"), Address: txt("260C Pasteur"),
		},
		{
			UserID: u2, ActionType: "create", Name: "Phở Hòa Pasteur", NameAscii: "pho hoa pasteur",
			Lat: 10.78855, Lon: 106.68924, Category: txt("food"), Address: txt("260C Pasteur"),
		},
		// Update cluster: 2 users editing the same target_poi_key
		{
			UserID: u1, ActionType: "update", TargetPoiKey: txt("node/998877"), Name: "Cà Phê Sáng", NameAscii: "ca phe sang",
			Lat: 10.79000, Lon: 106.69000, Category: txt("cafe"), Phone: txt("0901234567"),
		},
		{
			UserID: u2, ActionType: "update", TargetPoiKey: txt("node/998877"), Name: "Cà Phê Sáng", NameAscii: "ca phe sang",
			Lat: 10.79001, Lon: 106.69001, Category: txt("cafe"), Phone: txt("0901234567"),
		},
		// Lone user spam -> rejected
		{
			UserID: u3, ActionType: "create", Name: "Spam Shop", NameAscii: "spam shop",
			Lat: 10.85000, Lon: 106.75000,
		},
	}

	got := AggregatePois(reports, defaultConsensusCfg())
	if len(got) != 2 {
		t.Fatalf("expected 2 consensus POIs, got %d: %+v", len(got), got)
	}

	var created, updated *ConsensusPoi
	for i := range got {
		if got[i].ActionType == "create" {
			created = &got[i]
		} else if got[i].ActionType == "update" {
			updated = &got[i]
		}
	}
	if created == nil || updated == nil {
		t.Fatalf("expected 1 create and 1 update POI, got %+v", got)
	}
	if created.Name != "Phở Hòa Pasteur" || created.NameASCII != "pho hoa pasteur" || created.UniqueUserCount != 2 {
		t.Fatalf("unexpected created POI: %+v", *created)
	}
	if updated.TargetPoiKey != "node/998877" || updated.Phone != "0901234567" {
		t.Fatalf("unexpected updated POI: %+v", *updated)
	}
}
