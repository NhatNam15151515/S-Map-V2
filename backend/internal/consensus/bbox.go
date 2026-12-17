package consensus

// BBox is [minLon, minLat, maxLon, maxLat] in WGS84 degrees.
type BBox [4]float64

func (b BBox) Contains(lat, lon float64) bool {
	return lon >= b[0] && lat >= b[1] && lon <= b[2] && lat <= b[3]
}

// FilterSpeedSignsByBBox returns consensus speed signs lying inside the given province bounding box.
func FilterSpeedSignsByBBox(signs []ConsensusSpeedSign, bbox BBox) []ConsensusSpeedSign {
	out := make([]ConsensusSpeedSign, 0)
	for _, s := range signs {
		if bbox.Contains(s.Lat, s.Lon) {
			out = append(out, s)
		}
	}
	return out
}

// FilterPoisByBBox returns consensus POIs lying inside the given province bounding box.
func FilterPoisByBBox(pois []ConsensusPoi, bbox BBox) []ConsensusPoi {
	out := make([]ConsensusPoi, 0)
	for _, p := range pois {
		if bbox.Contains(p.Lat, p.Lon) {
			out = append(out, p)
		}
	}
	return out
}
