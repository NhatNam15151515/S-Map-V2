"""
Tong hop dong thuan (Consensus / Voting) du lieu dong gop dia diem cong dong
tu Firestore collection `community_pois` vao goi ban do tong SQLite (Issue #149).

Quy tac tong hop:
  1. Voi `actionType == "update"` co `targetPoiKey`: gom theo dung `targetPoiKey`.
  2. Voi `actionType == "create"`: gom cum theo ban kinh <= 35m (Haversine)
     va ten chuan hoa ASCII tuong dong (>= 0.72).
  3. Chong spam: chi chap nhan cum khi co >= min_unique_users tai khoan doc lap
     (mac dinh 2) va >= min_reports bao cao (mac dinh 2).
  4. Bo phieu da so tung truong (ten, loai, dia chi, so nha, ten duong, SDT, gio mo cua)
     va tinh toa do trung binh.
  5. Ho tro xuat GeoJSON review va nap truc tiep vao `poi` + `poi_fts` + `poi_rtree`.
"""

from __future__ import annotations

import argparse
import json
import math
import sqlite3
import unicodedata
from collections import Counter
from dataclasses import dataclass, field
from difflib import SequenceMatcher
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence

EARTH_RADIUS_METERS = 6_371_000.0
DEFAULT_CLUSTER_RADIUS_M = 35.0
DEFAULT_NAME_SIMILARITY_THRESHOLD = 0.72
DEFAULT_MIN_REPORTS = 2
DEFAULT_MIN_UNIQUE_USERS = 2


def strip_vietnamese_diacritics(text: str) -> str:
    lowered = text.lower().replace("đ", "d")
    decomposed = unicodedata.normalize("NFD", lowered)
    without_marks = "".join(
        ch for ch in decomposed if unicodedata.category(ch) != "Mn"
    )
    return " ".join(without_marks.split()).strip()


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


def name_similarity(a_ascii: str, b_ascii: str) -> float:
    if not a_ascii or not b_ascii:
        return 0.0
    if a_ascii == b_ascii:
        return 1.0
    return SequenceMatcher(None, a_ascii, b_ascii).ratio()


def _clean_optional(value: Any) -> Optional[str]:
    if value is None:
        return None
    s = str(value).strip()
    return s if s else None


@dataclass(frozen=True)
class CommunityPoiReport:
    id: str
    user_id: str
    action_type: str  # "create" | "update"
    name: str
    name_ascii: str
    lat: float
    lon: float
    target_poi_key: Optional[str] = None
    category: Optional[str] = None
    sub_category: Optional[str] = None
    address: Optional[str] = None
    street: Optional[str] = None
    house_number: Optional[str] = None
    phone: Optional[str] = None
    opening_hours: Optional[str] = None
    note: Optional[str] = None
    updated_at: str = ""


@dataclass
class _PoiCluster:
    action_type: str
    target_poi_key: Optional[str] = None
    reports: List[CommunityPoiReport] = field(default_factory=list)
    lat_sum: float = 0.0
    lon_sum: float = 0.0

    @property
    def center_lat(self) -> float:
        return self.lat_sum / len(self.reports)

    @property
    def center_lon(self) -> float:
        return self.lon_sum / len(self.reports)

    @property
    def primary_name_ascii(self) -> str:
        counts = Counter(r.name_ascii for r in self.reports if r.name_ascii)
        return counts.most_common(1)[0][0] if counts else ""

    def add(self, report: CommunityPoiReport) -> None:
        self.reports.append(report)
        self.lat_sum += report.lat
        self.lon_sum += report.lon


@dataclass(frozen=True)
class ConsensusPoiRecord:
    action_type: str
    target_poi_key: Optional[str]
    name: str
    name_ascii: str
    lat: float
    lon: float
    category: Optional[str]
    sub_category: Optional[str]
    address: Optional[str]
    address_ascii: Optional[str]
    street: Optional[str]
    house_number: Optional[str]
    phone: Optional[str]
    opening_hours: Optional[str]
    note: Optional[str]
    report_count: int
    unique_user_count: int


def parse_poi_report(raw: Dict[str, Any]) -> Optional[CommunityPoiReport]:
    try:
        lat = float(raw["lat"])
        lon = float(raw["lon"])
    except (KeyError, TypeError, ValueError):
        return None

    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        return None

    user_id = _clean_optional(raw.get("userId"))
    name = _clean_optional(raw.get("name"))
    action_type = str(raw.get("actionType", "")).strip().lower()
    if not user_id or not name or action_type not in ("create", "update"):
        return None

    target_key = _clean_optional(raw.get("targetPoiKey"))
    if action_type == "update" and not target_key:
        return None

    raw_ascii = _clean_optional(raw.get("nameAscii"))
    name_ascii = raw_ascii if raw_ascii else strip_vietnamese_diacritics(name)

    return CommunityPoiReport(
        id=str(raw.get("id", "")),
        user_id=user_id,
        action_type=action_type,
        target_poi_key=target_key if action_type == "update" else None,
        name=name,
        name_ascii=name_ascii,
        lat=lat,
        lon=lon,
        category=_clean_optional(raw.get("category")),
        sub_category=_clean_optional(raw.get("subCategory")),
        address=_clean_optional(raw.get("address")),
        street=_clean_optional(raw.get("street")),
        house_number=_clean_optional(raw.get("houseNumber")),
        phone=_clean_optional(raw.get("phone")),
        opening_hours=_clean_optional(raw.get("openingHours")),
        note=_clean_optional(raw.get("note")),
        updated_at=str(raw.get("updatedAt", "")),
    )


def _majority_value(values: Iterable[Optional[str]]) -> Optional[str]:
    non_empty = [v for v in values if v]
    if not non_empty:
        return None
    return Counter(non_empty).most_common(1)[0][0]


def aggregate_poi_reports(
    reports: Iterable[CommunityPoiReport],
    cluster_radius_m: float = DEFAULT_CLUSTER_RADIUS_M,
    name_similarity_threshold: float = DEFAULT_NAME_SIMILARITY_THRESHOLD,
    min_reports: int = DEFAULT_MIN_REPORTS,
    min_unique_users: int = DEFAULT_MIN_UNIQUE_USERS,
) -> List[ConsensusPoiRecord]:
    update_clusters: Dict[str, _PoiCluster] = {}
    create_clusters: List[_PoiCluster] = []

    for report in reports:
        if report.action_type == "update" and report.target_poi_key:
            cluster = update_clusters.get(report.target_poi_key)
            if cluster is None:
                cluster = _PoiCluster(
                    action_type="update", target_poi_key=report.target_poi_key
                )
                update_clusters[report.target_poi_key] = cluster
            cluster.add(report)
            continue

        matched: Optional[_PoiCluster] = None
        best_dist = float("inf")
        for cluster in create_clusters:
            dist = haversine_meters(
                report.lat, report.lon, cluster.center_lat, cluster.center_lon
            )
            if dist > cluster_radius_m:
                continue
            sim = name_similarity(report.name_ascii, cluster.primary_name_ascii)
            if sim < name_similarity_threshold:
                continue
            if dist < best_dist:
                best_dist = dist
                matched = cluster

        if matched is None:
            new_cluster = _PoiCluster(action_type="create")
            new_cluster.add(report)
            create_clusters.append(new_cluster)
        else:
            matched.add(report)

    all_clusters = list(update_clusters.values()) + create_clusters
    accepted: List[ConsensusPoiRecord] = []

    for cluster in all_clusters:
        if len(cluster.reports) < min_reports:
            continue
        unique_users = {r.user_id for r in cluster.reports}
        if len(unique_users) < min_unique_users:
            continue

        # Bo phieu ten theo dang ASCII de gop bien the hoa/thuong, roi chon ten hien thi pho bien nhat
        winning_name = _majority_value(r.name for r in cluster.reports)
        if not winning_name:
            continue
        winning_address = _majority_value(r.address for r in cluster.reports)

        accepted.append(
            ConsensusPoiRecord(
                action_type=cluster.action_type,
                target_poi_key=cluster.target_poi_key,
                name=winning_name,
                name_ascii=strip_vietnamese_diacritics(winning_name),
                lat=round(cluster.center_lat, 6),
                lon=round(cluster.center_lon, 6),
                category=_majority_value(r.category for r in cluster.reports),
                sub_category=_majority_value(
                    r.sub_category for r in cluster.reports
                ),
                address=winning_address,
                address_ascii=(
                    strip_vietnamese_diacritics(winning_address)
                    if winning_address
                    else None
                ),
                street=_majority_value(r.street for r in cluster.reports),
                house_number=_majority_value(
                    r.house_number for r in cluster.reports
                ),
                phone=_majority_value(r.phone for r in cluster.reports),
                opening_hours=_majority_value(
                    r.opening_hours for r in cluster.reports
                ),
                note=_majority_value(r.note for r in cluster.reports),
                report_count=len(cluster.reports),
                unique_user_count=len(unique_users),
            )
        )

    return accepted


def export_geojson(
    records: Sequence[ConsensusPoiRecord], output_path: Path
) -> None:
    features = [
        {
            "type": "Feature",
            "geometry": {"type": "Point", "coordinates": [r.lon, r.lat]},
            "properties": {
                "action_type": r.action_type,
                "target_poi_key": r.target_poi_key,
                "name": r.name,
                "name_ascii": r.name_ascii,
                "category": r.category,
                "sub_category": r.sub_category,
                "address": r.address,
                "street": r.street,
                "house_number": r.house_number,
                "phone": r.phone,
                "opening_hours": r.opening_hours,
                "note": r.note,
                "report_count": r.report_count,
                "unique_user_count": r.unique_user_count,
            },
        }
        for r in records
    ]
    payload = {"type": "FeatureCollection", "features": features}
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8"
    )


def apply_to_sqlite(
    records: Sequence[ConsensusPoiRecord], sqlite_path: Path
) -> Dict[str, int]:
    """Nap cac POI dat dong thuan vao `poi`, `poi_fts`, `poi_rtree` cua `poi_database.db`."""
    conn = sqlite3.connect(str(sqlite_path))
    stats = {"inserted": 0, "updated": 0}
    try:
        cur = conn.cursor()
        for r in records:
            if r.action_type == "update" and r.target_poi_key:
                row_id = _find_target_poi_id(cur, r.target_poi_key)
                if row_id is not None:
                    cur.execute(
                        """
                        UPDATE poi
                        SET name = ?, name_ascii = ?, category = COALESCE(?, category),
                            sub_category = COALESCE(?, sub_category),
                            lat = ?, lon = ?,
                            address = COALESCE(?, address),
                            address_ascii = COALESCE(?, address_ascii),
                            street = COALESCE(?, street),
                            housenumber = COALESCE(?, housenumber)
                        WHERE id = ?
                        """,
                        (
                            r.name,
                            r.name_ascii,
                            r.category,
                            r.sub_category,
                            r.lat,
                            r.lon,
                            r.address,
                            r.address_ascii,
                            r.street,
                            r.house_number,
                            row_id,
                        ),
                    )
                    # Dong bo lai FTS5 & R*Tree cho dong vua cap nhat
                    cur.execute("DELETE FROM poi_rtree WHERE id = ?", (row_id,))
                    cur.execute(
                        "INSERT INTO poi_rtree(id, min_lat, max_lat, min_lon, max_lon) VALUES (?, ?, ?, ?, ?)",
                        (row_id, r.lat, r.lat, r.lon, r.lon),
                    )
                    cur.execute("INSERT INTO poi_fts(poi_fts) VALUES('rebuild')")
                    stats["updated"] += 1
                    continue

            cur.execute(
                """
                INSERT INTO poi (
                    osm_id, name, name_ascii, category, sub_category,
                    lat, lon, address, address_ascii, street, housenumber, prominence
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    f"community:{r.name_ascii[:24]}:{r.lat}:{r.lon}",
                    r.name,
                    r.name_ascii,
                    r.category,
                    r.sub_category,
                    r.lat,
                    r.lon,
                    r.address,
                    r.address_ascii,
                    r.street,
                    r.house_number,
                    5,
                ),
            )
            stats["inserted"] += 1

        conn.commit()
        return stats
    finally:
        conn.close()


def _find_target_poi_id(cur: sqlite3.Cursor, target_poi_key: str) -> Optional[int]:
    if target_poi_key.startswith("id:"):
        try:
            pid = int(target_poi_key[3:])
            row = cur.execute("SELECT id FROM poi WHERE id = ?", (pid,)).fetchone()
            return int(row[0]) if row else None
        except ValueError:
            return None
    if target_poi_key.startswith("osm:"):
        osm_id = target_poi_key[4:]
        row = cur.execute(
            "SELECT id FROM poi WHERE osm_id = ?", (osm_id,)
        ).fetchone()
        return int(row[0]) if row else None
    return None


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Aggregate community POI contributions into GeoJSON / SQLite."
    )
    parser.add_argument("--input", required=True, type=Path)
    parser.add_argument("--output-geojson", type=Path, default=None)
    parser.add_argument("--sqlite-db", type=Path, default=None)
    parser.add_argument("--radius-m", type=float, default=DEFAULT_CLUSTER_RADIUS_M)
    parser.add_argument(
        "--name-similarity", type=float, default=DEFAULT_NAME_SIMILARITY_THRESHOLD
    )
    parser.add_argument("--min-reports", type=int, default=DEFAULT_MIN_REPORTS)
    parser.add_argument(
        "--min-unique-users", type=int, default=DEFAULT_MIN_UNIQUE_USERS
    )
    args = parser.parse_args()

    raw_items = json.loads(args.input.read_text(encoding="utf-8"))
    parsed = [r for item in raw_items if (r := parse_poi_report(item)) is not None]
    accepted = aggregate_poi_reports(
        parsed,
        cluster_radius_m=args.radius_m,
        name_similarity_threshold=args.name_similarity,
        min_reports=args.min_reports,
        min_unique_users=args.min_unique_users,
    )

    if args.output_geojson is not None:
        export_geojson(accepted, args.output_geojson)
    if args.sqlite_db is not None:
        stats = apply_to_sqlite(accepted, args.sqlite_db)
        print(f"SQLite updated: {stats}")

    print(
        f"Parsed {len(parsed)} valid POI reports -> accepted {len(accepted)} consensus POIs."
    )


if __name__ == "__main__":
    main()
