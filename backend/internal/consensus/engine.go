package consensus

import (
	"math"
	"sort"

	"github.com/NhatNam15151515/S-Map-V2/backend/internal/config"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/repo"
	"github.com/NhatNam15151515/S-Map-V2/backend/internal/service"
	"github.com/google/uuid"
)

const (
	earthRadiusMeters = 6371000.0
	speedStepKmh      = 5.0
	minNormalizedKmh  = 10
	maxNormalizedKmh  = 150
	degToRad          = math.Pi / 180.0
	radToDeg          = 180.0 / math.Pi
	fullCircleDeg     = 360.0
	halfCircleDeg     = 180.0
	coordRoundScale   = 1e6
)

type ConsensusSpeedSign struct {
	Lat             float64
	Lon             float64
	HeadingDeg      *float64
	SpeedLimitKmh   int
	ReportCount     int
	UniqueUserCount int
	ConsensusRatio  float64
	DominantSource  string
}

type ConsensusPoi struct {
	ActionType      string
	TargetPoiKey    string
	Name            string
	NameASCII       string
	Lat             float64
	Lon             float64
	Category        string
	SubCategory     string
	Address         string
	Street          string
	HouseNumber     string
	Phone           string
	OpeningHours    string
	Note            string
	ReportCount     int
	UniqueUserCount int
}

type speedCluster struct {
	reports       []repo.ListAllCommunitySpeedLimitsRow
	latSum        float64
	lonSum        float64
	headingSinSum float64
	headingCosSum float64
	headingCount  int
}

func (c *speedCluster) centerLat() float64 { return c.latSum / float64(len(c.reports)) }
func (c *speedCluster) centerLon() float64 { return c.lonSum / float64(len(c.reports)) }

func (c *speedCluster) meanHeading() *float64 {
	if c.headingCount == 0 {
		return nil
	}
	deg := math.Mod(math.Atan2(c.headingSinSum, c.headingCosSum)*radToDeg+fullCircleDeg, fullCircleDeg)
	return &deg
}

func (c *speedCluster) add(r repo.ListAllCommunitySpeedLimitsRow) {
	c.reports = append(c.reports, r)
	c.latSum += r.Lat
	c.lonSum += r.Lon
	if r.HeadingDeg.Valid {
		rad := math.Mod(r.HeadingDeg.Float64, fullCircleDeg) * degToRad
		c.headingSinSum += math.Sin(rad)
		c.headingCosSum += math.Cos(rad)
		c.headingCount++
	}
}

// AggregateSpeedLimits clusters speed reports by spatial radius and travel direction,
// weighting user_manual higher than ai_offline, and filters out single-user spam or split votes.
func AggregateSpeedLimits(reports []repo.ListAllCommunitySpeedLimitsRow, cfg config.ConsensusConfig) []ConsensusSpeedSign {
	clusters := make([]*speedCluster, 0)

	for _, r := range reports {
		var best *speedCluster
		bestDist := math.Inf(1)

		for _, cl := range clusters {
			dist := HaversineMeters(r.Lat, r.Lon, cl.centerLat(), cl.centerLon())
			if dist > cfg.SpeedRadiusMeters {
				continue
			}
			clHeading := cl.meanHeading()
			if r.HeadingDeg.Valid && clHeading != nil {
				if AngularDiffDegrees(r.HeadingDeg.Float64, *clHeading) > cfg.SpeedHeadingTolerance {
					continue
				}
			}
			if dist < bestDist {
				bestDist = dist
				best = cl
			}
		}

		if best == nil {
			cl := &speedCluster{}
			cl.add(r)
			clusters = append(clusters, cl)
		} else {
			best.add(r)
		}
	}

	accepted := make([]ConsensusSpeedSign, 0)
	for _, cl := range clusters {
		if len(cl.reports) < cfg.SpeedMinReports {
			continue
		}
		users := make(map[uuid.UUID]struct{})
		speedWeights := make(map[int]float64)
		sourceWeights := make(map[string]float64)
		totalWeight := 0.0

		for _, r := range cl.reports {
			users[r.UserID] = struct{}{}
			baseW := cfg.AIOfflineWeight
			if r.Source == "user_manual" {
				baseW = cfg.UserManualWeight
			}
			w := baseW * clamp01(r.Confidence)
			if w <= 0 {
				continue
			}
			normSpeed := normalizeSpeedKmh(r.SpeedLimitKmh)
			speedWeights[normSpeed] += w
			sourceWeights[r.Source] += w
			totalWeight += w
		}

		if len(users) < cfg.SpeedMinUniqueUsers || totalWeight <= 0 {
			continue
		}

		winningSpeed := 0
		winningWeight := -1.0
		for sp, w := range speedWeights {
			if w > winningWeight || (w == winningWeight && sp < winningSpeed) {
				winningSpeed = sp
				winningWeight = w
			}
		}

		ratio := winningWeight / totalWeight
		if ratio < cfg.SpeedMinRatio {
			continue
		}

		domSource := "ai_offline"
		if sourceWeights["user_manual"] >= sourceWeights["ai_offline"] {
			domSource = "user_manual"
		}

		accepted = append(accepted, ConsensusSpeedSign{
			Lat:             roundCoord(cl.centerLat()),
			Lon:             roundCoord(cl.centerLon()),
			HeadingDeg:      cl.meanHeading(),
			SpeedLimitKmh:   winningSpeed,
			ReportCount:     len(cl.reports),
			UniqueUserCount: len(users),
			ConsensusRatio:  ratio,
			DominantSource:  domSource,
		})
	}
	return accepted
}

type poiCluster struct {
	actionType   string
	targetPoiKey string
	reports      []repo.ListAllCommunityPoisRow
	latSum       float64
	lonSum       float64
}

func (c *poiCluster) centerLat() float64 { return c.latSum / float64(len(c.reports)) }
func (c *poiCluster) centerLon() float64 { return c.lonSum / float64(len(c.reports)) }
func (c *poiCluster) add(r repo.ListAllCommunityPoisRow) {
	c.reports = append(c.reports, r)
	c.latSum += r.Lat
	c.lonSum += r.Lon
}

// AggregatePois clusters POI edits by targetPoiKey and new POIs by radius + ASCII name similarity.
func AggregatePois(reports []repo.ListAllCommunityPoisRow, cfg config.ConsensusConfig) []ConsensusPoi {
	updateMap := make(map[string]*poiCluster)
	createList := make([]*poiCluster, 0)

	for _, r := range reports {
		if r.ActionType == "update" && r.TargetPoiKey.Valid && r.TargetPoiKey.String != "" {
			key := r.TargetPoiKey.String
			cl, ok := updateMap[key]
			if !ok {
				cl = &poiCluster{actionType: "update", targetPoiKey: key}
				updateMap[key] = cl
			}
			cl.add(r)
			continue
		}

		var best *poiCluster
		bestDist := math.Inf(1)
		for _, cl := range createList {
			dist := HaversineMeters(r.Lat, r.Lon, cl.centerLat(), cl.centerLon())
			if dist > cfg.PoiRadiusMeters {
				continue
			}
			if NameSimilarity(r.NameAscii, cl.reports[0].NameAscii) < cfg.PoiNameSimilarity {
				continue
			}
			if dist < bestDist {
				bestDist = dist
				best = cl
			}
		}
		if best == nil {
			cl := &poiCluster{actionType: "create"}
			cl.add(r)
			createList = append(createList, cl)
		} else {
			best.add(r)
		}
	}

	all := make([]*poiCluster, 0, len(updateMap)+len(createList))
	for _, cl := range updateMap {
		all = append(all, cl)
	}
	all = append(all, createList...)

	accepted := make([]ConsensusPoi, 0)
	for _, cl := range all {
		if len(cl.reports) < cfg.PoiMinReports {
			continue
		}
		users := make(map[uuid.UUID]struct{})
		names := make([]string, 0, len(cl.reports))
		cats := make([]string, 0, len(cl.reports))
		subCats := make([]string, 0, len(cl.reports))
		addrs := make([]string, 0, len(cl.reports))
		streets := make([]string, 0, len(cl.reports))
		houses := make([]string, 0, len(cl.reports))
		phones := make([]string, 0, len(cl.reports))
		hours := make([]string, 0, len(cl.reports))
		notes := make([]string, 0, len(cl.reports))

		for _, r := range cl.reports {
			users[r.UserID] = struct{}{}
			names = append(names, r.Name)
			if r.Category.Valid {
				cats = append(cats, r.Category.String)
			}
			if r.SubCategory.Valid {
				subCats = append(subCats, r.SubCategory.String)
			}
			if r.Address.Valid {
				addrs = append(addrs, r.Address.String)
			}
			if r.Street.Valid {
				streets = append(streets, r.Street.String)
			}
			if r.HouseNumber.Valid {
				houses = append(houses, r.HouseNumber.String)
			}
			if r.Phone.Valid {
				phones = append(phones, r.Phone.String)
			}
			if r.OpeningHours.Valid {
				hours = append(hours, r.OpeningHours.String)
			}
			if r.Note.Valid {
				notes = append(notes, r.Note.String)
			}
		}

		if len(users) < cfg.PoiMinUniqueUsers {
			continue
		}

		winName := majorityString(names)
		if winName == "" {
			continue
		}

		accepted = append(accepted, ConsensusPoi{
			ActionType:      cl.actionType,
			TargetPoiKey:    cl.targetPoiKey,
			Name:            winName,
			NameASCII:       service.StripVietnameseDiacritics(winName),
			Lat:             roundCoord(cl.centerLat()),
			Lon:             roundCoord(cl.centerLon()),
			Category:        majorityString(cats),
			SubCategory:     majorityString(subCats),
			Address:         majorityString(addrs),
			Street:          majorityString(streets),
			HouseNumber:     majorityString(houses),
			Phone:           majorityString(phones),
			OpeningHours:    majorityString(hours),
			Note:            majorityString(notes),
			ReportCount:     len(cl.reports),
			UniqueUserCount: len(users),
		})
	}
	return accepted
}

func HaversineMeters(lat1, lon1, lat2, lon2 float64) float64 {
	phi1 := lat1 * degToRad
	phi2 := lat2 * degToRad
	dPhi := (lat2 - lat1) * degToRad
	dLon := (lon2 - lon1) * degToRad
	a := math.Sin(dPhi/2)*math.Sin(dPhi/2) +
		math.Cos(phi1)*math.Cos(phi2)*math.Sin(dLon/2)*math.Sin(dLon/2)
	return 2 * earthRadiusMeters * math.Atan2(math.Sqrt(a), math.Sqrt(1-a))
}

func AngularDiffDegrees(a, b float64) float64 {
	diff := math.Mod(math.Abs(a-b), fullCircleDeg)
	if diff > halfCircleDeg {
		return fullCircleDeg - diff
	}
	return diff
}

// NameSimilarity computes Dice bigram similarity in [0, 1] for ASCII POI names.
func NameSimilarity(a, b string) float64 {
	if a == "" || b == "" {
		return 0
	}
	if a == b {
		return 1
	}
	bgA := bigrams(a)
	bgB := bigrams(b)
	if len(bgA) == 0 || len(bgB) == 0 {
		return 0
	}
	overlap := 0
	for k, ca := range bgA {
		if cb, ok := bgB[k]; ok {
			if ca < cb {
				overlap += ca
			} else {
				overlap += cb
			}
		}
	}
	total := sumValues(bgA) + sumValues(bgB)
	return 2.0 * float64(overlap) / float64(total)
}

func bigrams(s string) map[string]int {
	runes := []rune(s)
	out := make(map[string]int)
	for i := 0; i < len(runes)-1; i++ {
		out[string(runes[i:i+2])]++
	}
	return out
}

func sumValues(m map[string]int) int {
	total := 0
	for _, v := range m {
		total += v
	}
	return total
}

func normalizeSpeedKmh(raw float64) int {
	rounded := int(math.Round(raw/speedStepKmh) * speedStepKmh)
	if rounded < minNormalizedKmh {
		return minNormalizedKmh
	}
	if rounded > maxNormalizedKmh {
		return maxNormalizedKmh
	}
	return rounded
}

func clamp01(v float64) float64 {
	if v < 0 {
		return 0
	}
	if v > 1 {
		return 1
	}
	return v
}

func roundCoord(v float64) float64 {
	return math.Round(v*coordRoundScale) / coordRoundScale
}

func majorityString(values []string) string {
	if len(values) == 0 {
		return ""
	}
	counts := make(map[string]int)
	for _, v := range values {
		if v != "" {
			counts[v]++
		}
	}
	if len(counts) == 0 {
		return ""
	}
	keys := make([]string, 0, len(counts))
	for k := range counts {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	best := keys[0]
	for _, k := range keys[1:] {
		if counts[k] > counts[best] {
			best = k
		}
	}
	return best
}
