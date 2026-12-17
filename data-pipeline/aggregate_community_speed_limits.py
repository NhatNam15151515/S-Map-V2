"""
Tong hop (Consensus / Voting) du lieu gioi han toc do cong dong tu Firestore
collection `community_speed_limits` cho goi ban do tong S-Map (Issue #139).

Quy tac dong thuan:
  1. Gom cum theo toa do <= 30m (Haversine) va cung chieu di chuyen (heading +/- 45 deg).
  2. Trong so bo phieu: `user_manual` (2.0 * confidence) > `ai_offline` (1.0 * confidence).
  3. Chi chap nhan cum khi dat:
     - So bao cao >= min_reports (mac dinh 3)
     - So tai khoan doc lap >= min_unique_users (mac dinh 2, chong spam)
     - Ti le trong so dong thuan cua toc do thang cuoc >= min_consensus_ratio (mac dinh 0.65)
  4. Ho tro xuat GeoJSON va nap truc tiep vao bang `speed_limit_signs` (SQLite R*Tree).
"""

from __future__ import annotations

import argparse
import json
import math
import sqlite3
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence

EARTH_RADIUS_METERS = 6_371_000.0
DEFAULT_CLUSTER_RADIUS_M = 30.0
DEFAULT_MAX_HEADING_DIFF_DEG = 45.0
DEFAULT_MIN_REPORTS = 3
DEFAULT_MIN_UNIQUE_USERS = 2
DEFAULT_MIN_CONSENSUS_RATIO = 0.65

SOURCE_WEIGHTS: Dict[str, float] = {
    "user_manual": 2.0,
    "ai_offline": 1.0,
}


@dataclass(frozen=True)
class CommunitySpeedReport:
    id: str
    user_id: str
    lat: float
    lon: float
    speed_limit_kmh: int
    source: str
    confidence: float = 1.0
    heading_deg: Optional[float] = None
    updated_at: str = ""

    @property
    def vote_weight(self) -> float:
        base = SOURCE_WEIGHTS.get(self.source, 1.0)
        clamped_conf = max(0.0, min(1.0, self.confidence))
        return base * clamped_conf


@dataclass
class _ReportCluster:
    reports: List[CommunitySpeedReport] = field(default_factory=list)
    lat_sum: float = 0.0
    lon_sum: float = 0.0
    heading_sin_sum: float = 0.0
    heading_cos_sum: float = 0.0
    heading_count: int = 0

    @property
    def center_lat(self) -> float:
        return self.lat_sum / len(self.reports)

    @property
    def center_lon(self) -> float:
        return self.lon_sum / len(self.reports)

    @property
    def mean_heading_deg(self) -> Optional[float]:
        if self.heading_count == 0:
            return None
        angle = math.degrees(math.atan2(self.heading_sin_sum, self.heading_cos_sum))
        return (angle + 360.0) % 360.0

    def add(self, report: CommunitySpeedReport) -> None:
        self.reports.append(report)
        self.lat_sum += report.lat
        self.lon_sum += report.lon
        if report.heading_deg is not None:
            rad = math.radians(report.heading_deg % 360.0)
            self.heading_sin_sum += math.sin(rad)
            self.heading_cos_sum += math.cos(rad)
            self.heading_count += 1


@dataclass(frozen=True)
class ConsensusSpeedLimitSign:
    lat: float
    lon: float
    heading_deg: Optional[float]
    speed_limit_kmh: int
    report_count: int
    unique_user_count: int
    consensus_ratio: float
    weighted_score: float
    dominant_source: str


def haversine_meters(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlambda = math.radians(lon2 - lon1)
    a = (
        math.sin(dphi / 2.0) ** 2
        + math.cos(phi1) * math.cos(phi2) * math.sin(dlambda / 2.0) ** 2
    )
    return 2.0 * EARTH_RADIUS_METERS * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))


def angular_diff_degrees(a: float, b: float) -> float:
    diff = abs((a - b) % 360.0)
    return 360.0 - diff if diff > 180.0 else diff


def parse_report(raw: Dict[str, Any]) -> Optional[CommunitySpeedReport]:
    """Chuyen ban ghi JSON Firestore thanh CommunitySpeedReport hop le."""
    try:
        lat = float(raw["lat"])
        lon = float(raw["lon"])
        speed_raw = float(raw["speedLimitKmh"])
    except (KeyError, TypeError, ValueError):
        return None

    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        return None
    if not (10.0 <= speed_raw <= 150.0):
        return None

    source = str(raw.get("source", "")).strip()
    if source not in SOURCE_WEIGHTS:
        return None

    user_id = str(raw.get("userId", "")).strip()
    if not user_id:
        return None

    heading_raw = raw.get("headingDeg")
    heading_deg: Optional[float] = None
    if heading_raw is not None:
        try:
            heading_deg = float(heading_raw) % 360.0
        except (TypeError, ValueError):
            heading_deg = None

    try:
        confidence = float(raw.get("confidence", 1.0))
    except (TypeError, ValueError):
        confidence = 1.0

    # Chuan hoa toc do ve boi so 5 gan nhat (vd: 30, 40, 50, 60, 70, 80)
    normalized_speed = int(round(speed_raw / 5.0) * 5)
    normalized_speed = max(10, min(150, normalized_speed))

    return CommunitySpeedReport(
        id=str(raw.get("id", "")),
        user_id=user_id,
        lat=lat,
        lon=lon,
        speed_limit_kmh=normalized_speed,
        source=source,
        confidence=max(0.0, min(1.0, confidence)),
        heading_deg=heading_deg,
        updated_at=str(raw.get("updatedAt", "")),
    )


def aggregate_reports(
    reports: Iterable[CommunitySpeedReport],
    cluster_radius_m: float = DEFAULT_CLUSTER_RADIUS_M,
    max_heading_diff_deg: float = DEFAULT_MAX_HEADING_DIFF_DEG,
    min_reports: int = DEFAULT_MIN_REPORTS,
    min_unique_users: int = DEFAULT_MIN_UNIQUE_USERS,
    min_consensus_ratio: float = DEFAULT_MIN_CONSENSUS_RATIO,
) -> List[ConsensusSpeedLimitSign]:
    """Gom cum bao cao va bo phieu dong thuan theo trong so `user_manual > ai_offline`."""
    clusters: List[_ReportCluster] = []

    for report in reports:
        matched_cluster: Optional[_ReportCluster] = None
        best_dist = float("inf")

        for cluster in clusters:
            dist = haversine_meters(
                report.lat, report.lon, cluster.center_lat, cluster.center_lon
            )
            if dist > cluster_radius_m:
                continue

            cluster_heading = cluster.mean_heading_deg
            if report.heading_deg is not None and cluster_heading is not None:
                if (
                    angular_diff_degrees(report.heading_deg, cluster_heading)
                    > max_heading_diff_deg
                ):
                    continue

            if dist < best_dist:
                best_dist = dist
                matched_cluster = cluster

        if matched_cluster is None:
            new_cluster = _ReportCluster()
            new_cluster.add(report)
            clusters.append(new_cluster)
        else:
            matched_cluster.add(report)

    accepted: List[ConsensusSpeedLimitSign] = []
    for cluster in clusters:
        if len(cluster.reports) < min_reports:
            continue

        unique_users = {r.user_id for r in cluster.reports}
        if len(unique_users) < min_unique_users:
            continue

        speed_weights: Dict[int, float] = defaultdict(float)
        source_weights: Dict[str, float] = defaultdict(float)
        total_weight = 0.0

        for r in cluster.reports:
            w = r.vote_weight
            if w <= 0:
                continue
            speed_weights[r.speed_limit_kmh] += w
            source_weights[r.source] += w
            total_weight += w

        if total_weight <= 0 or not speed_weights:
            continue

        winning_speed, winning_weight = max(
            speed_weights.items(), key=lambda kv: (kv[1], -kv[0])
        )
        consensus_ratio = winning_weight / total_weight
        if consensus_ratio < min_consensus_ratio:
            continue

        dominant_source = max(source_weights.items(), key=lambda kv: kv[1])[0]
        accepted.append(
            ConsensusSpeedLimitSign(
                lat=round(cluster.center_lat, 6),
                lon=round(cluster.center_lon, 6),
                heading_deg=(
                    round(cluster.mean_heading_deg, 1)
                    if cluster.mean_heading_deg is not None
                    else None
                ),
                speed_limit_kmh=winning_speed,
                report_count=len(cluster.reports),
                unique_user_count=len(unique_users),
                consensus_ratio=round(consensus_ratio, 3),
                weighted_score=round(winning_weight, 3),
                dominant_source=dominant_source,
            )
        )

    return accepted


def export_geojson(
    signs: Sequence[ConsensusSpeedLimitSign], output_path: Path
) -> None:
    features = [
        {
            "type": "Feature",
            "geometry": {"type": "Point", "coordinates": [s.lon, s.lat]},
            "properties": {
                "speed_limit_kmh": s.speed_limit_kmh,
                "heading_deg": s.heading_deg,
                "report_count": s.report_count,
                "unique_user_count": s.unique_user_count,
                "consensus_ratio": s.consensus_ratio,
                "weighted_score": s.weighted_score,
                "source": f"community_{s.dominant_source}",
            },
        }
        for s in signs
    ]
    payload = {"type": "FeatureCollection", "features": features}
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8"
    )


def import_into_sqlite(
    signs: Sequence[ConsensusSpeedLimitSign], sqlite_path: Path
) -> int:
    """Nap cac bien toc do dat dong thuan vao bang `speed_limit_signs` + R*Tree."""
    conn = sqlite3.connect(str(sqlite_path))
    try:
        cur = conn.cursor()
        cur.execute(
            """
            CREATE TABLE IF NOT EXISTS speed_limit_signs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                maxspeed_kmh INTEGER NOT NULL,
                heading_deg REAL,
                source TEXT NOT NULL,
                sample_count INTEGER NOT NULL DEFAULT 1,
                confidence REAL NOT NULL DEFAULT 1.0
            )
            """
        )
        cur.execute(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS speed_limit_signs_rtree USING rtree(
                id, min_lat, max_lat, min_lon, max_lon
            )
            """
        )

        inserted = 0
        for s in signs:
            cur.execute(
                """
                INSERT INTO speed_limit_signs
                    (lat, lon, maxspeed_kmh, heading_deg, source, sample_count, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    s.lat,
                    s.lon,
                    s.speed_limit_kmh,
                    s.heading_deg,
                    f"community_{s.dominant_source}",
                    s.report_count,
                    s.consensus_ratio,
                ),
            )
            row_id = cur.lastrowid
            cur.execute(
                """
                INSERT INTO speed_limit_signs_rtree
                    (id, min_lat, max_lat, min_lon, max_lon)
                VALUES (?, ?, ?, ?, ?)
                """,
                (row_id, s.lat, s.lat, s.lon, s.lon),
            )
            inserted += 1

        conn.commit()
        return inserted
    finally:
        conn.close()


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Aggregate community speed limit reports with weighted consensus."
    )
    parser.add_argument(
        "--input",
        required=True,
        type=Path,
        help="Path to JSON file containing exported Firestore community_speed_limits list.",
    )
    parser.add_argument(
        "--output-geojson",
        type=Path,
        default=None,
        help="Optional output GeoJSON path.",
    )
    parser.add_argument(
        "--sqlite-db",
        type=Path,
        default=None,
        help="Optional SQLite POI database path to insert accepted signs.",
    )
    parser.add_argument("--radius-m", type=float, default=DEFAULT_CLUSTER_RADIUS_M)
    parser.add_argument(
        "--heading-tolerance-deg", type=float, default=DEFAULT_MAX_HEADING_DIFF_DEG
    )
    parser.add_argument("--min-reports", type=int, default=DEFAULT_MIN_REPORTS)
    parser.add_argument(
        "--min-unique-users", type=int, default=DEFAULT_MIN_UNIQUE_USERS
    )
    parser.add_argument(
        "--min-consensus-ratio", type=float, default=DEFAULT_MIN_CONSENSUS_RATIO
    )
    args = parser.parse_args()

    raw_items = json.loads(args.input.read_text(encoding="utf-8"))
    parsed = [r for item in raw_items if (r := parse_report(item)) is not None]
    accepted = aggregate_reports(
        parsed,
        cluster_radius_m=args.radius_m,
        max_heading_diff_deg=args.heading_tolerance_deg,
        min_reports=args.min_reports,
        min_unique_users=args.min_unique_users,
        min_consensus_ratio=args.min_consensus_ratio,
    )

    if args.output_geojson is not None:
        export_geojson(accepted, args.output_geojson)
    if args.sqlite_db is not None:
        import_into_sqlite(accepted, args.sqlite_db)

    print(
        f"Parsed {len(parsed)} valid reports -> accepted {len(accepted)} consensus speed limit signs."
    )


if __name__ == "__main__":
    main()
