package consensus

import "testing"

func TestFilterByBBox(t *testing.T) {
	hcmcBBox := BBox{106.35, 10.35, 107.05, 11.20}
	signs := []ConsensusSpeedSign{
		{Lat: 10.78, Lon: 106.66, SpeedLimitKmh: 50}, // HCMC
		{Lat: 21.03, Lon: 105.85, SpeedLimitKmh: 60}, // Hanoi
	}
	pois := []ConsensusPoi{
		{Name: "Chợ Bến Thành", Lat: 10.772, Lon: 106.698},
		{Name: "Hồ Gươm", Lat: 21.028, Lon: 105.852},
	}

	gotSigns := FilterSpeedSignsByBBox(signs, hcmcBBox)
	if len(gotSigns) != 1 || gotSigns[0].SpeedLimitKmh != 50 {
		t.Fatalf("expected 1 HCMC sign, got %+v", gotSigns)
	}
	gotPois := FilterPoisByBBox(pois, hcmcBBox)
	if len(gotPois) != 1 || gotPois[0].Name != "Chợ Bến Thành" {
		t.Fatalf("expected 1 HCMC POI, got %+v", gotPois)
	}
}
