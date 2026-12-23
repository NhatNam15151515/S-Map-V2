"""Build-only OSM boundary cache. Never use the simplified picker or a pack's buffer as an address."""
import csv
import json
from collections import defaultdict
from functools import lru_cache
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

import shapely
from shapely.ops import nearest_points
from pyproj import Geod

from address_normalizer import normalize


def extract(pbf, historical):
    import osmium

    with tempfile.TemporaryDirectory() as tmp:
        source = Path(tmp) / "admin.osm.pbf"
        subprocess.run(["osmium", "tags-filter", str(pbf), "r/admin_level=4,6,8" if historical else "r/admin_level=6",
                        "-o", str(source)], check=True)
        factory = osmium.geom.WKBFactory()
        for area in osmium.FileProcessor(source).with_areas().with_filter(
                osmium.filter.EntityFilter(osmium.osm.AREA)):
            if area.from_way() or area.tags.get("boundary") != "administrative":
                continue
            level = area.tags.get("admin_level")
            name = area.tags.get("name", "")
            if level == "6" and historical and re.match(r"^(Quận|Huyện|Thành phố|Thị xã) ", name, re.I):
                layer = "district"
            elif historical and level == "8" and re.match(r"^(Phường|Xã|Thị trấn) ", name, re.I):
                layer = "legacy_ward"
            elif historical and level == "4" and re.match(r"^(Tỉnh|Thành phố) ", name, re.I):
                layer = "legacy_province"
            elif level == "6" and not historical and re.match(r"^(Xã|Phường|Đặc khu) ", name, re.I):
                layer = "ward"
            else:
                continue
            try:
                geom = shapely.from_wkb(factory.create_multipolygon(area))
            except RuntimeError as error:
                print("Skipped incomplete polygon", area.orig_id(), name, error)
                continue
            if not geom.is_valid:
                geom = shapely.make_valid(geom)
            yield layer, name, geom


class AdminBoundaries:
    def __init__(self, rows, crosswalk=None):
        self.crosswalk = MergeIndex(crosswalk)
        self.layers = {}
        for layer in ("ward", "district", "province", "legacy_ward", "legacy_province"):
            selected = sorted(((n, g) for k, n, g in rows if k == layer), key=lambda x: x[0])
            if not selected and layer.startswith("legacy_"):
                continue
            if not selected:
                raise ValueError(f"Missing {layer} polygons")
            names, geometries = zip(*selected)
            tree = shapely.STRtree(geometries)
            shapely.prepare(tree.geometries)
            self.layers[layer] = names, tree

    @classmethod
    def from_sources(cls, current, historical, hdx, crosswalk):
        from shapely.geometry import shape
        with zipfile.ZipFile(hdx) as archive:
            features = json.loads(archive.read("vnm_admin1.geojson"))["features"]
        catalog = json.loads((Path(__file__).parent / "boundaries/vietnam_provinces_2025.geojson")
                             .read_text(encoding="utf-8"))["features"]

        def key(name):
            return re.sub(r"^(tinh|thanh pho|tp) ", "", normalize(name))

        names = {key(f["properties"]["name"]): f["properties"]["name"] for f in catalog}
        rows = [*extract(current, False), *extract(historical, True)]
        rows.extend(("province", names[key(f["properties"]["adm1_name"])], shape(f["geometry"]))
                    for f in features if f["properties"]["adm0_pcode"] == "VNM")
        result = cls(rows, crosswalk)
        counts = {k: len(v[0]) for k, v in result.layers.items()}
        print("Admin polygons:", counts, flush=True)
        if counts["province"] != 34:
            raise ValueError("Expected 34 provinces from HDX")
        return result

    def lookup(self, coordinates, legacy=False):
        points = shapely.points(coordinates)
        columns = []
        for layer, (names, tree) in self.layers.items():
            if not legacy and layer.startswith("legacy_"):
                continue
            found = [""] * len(points)
            point_ids, polygons = tree.query(points)
            hits = shapely.covers(tree.geometries[polygons], points[point_ids])
            # Stable tie-break on shared edges. No unbounded nearest-neighbour fill.
            for i, j in zip(point_ids[hits], polygons[hits]):
                if not found[i] or names[j] < found[i]:
                    found[i] = names[j]
            columns.append(found)
        return zip(*columns)

    def resolve(self, coords, raw, stats):
        for pt, names, text in zip(coords, self.lookup(coords, legacy=True), raw, strict=True):
            ward, district, province, old_ward, old_province = (*names, "", "")[:5]
            stats["ward_polygon"] += bool(ward)
            stats["province_polygon"] += bool(province)
            old_ward, old_province, mapped, successor = self.crosswalk.match(
                text, old_ward, district, old_province, province)
            if not province and successor:
                province = successor
                stats["province_mapped"] += 1
            if not ward and province:
                ward = self.near_ward(pt, province)
                if ward:
                    stats["ward_near"] += 1
                elif mapped and core(successor) == core(province):
                    ward = mapped
                    stats["ward_mapped"] += 1
            aliases = self.crosswalk.aliases(text)
            labels = [old_ward, old_province]
            for name in aliases:
                if core(name) not in {core(n) for n in (*labels, ward, district, province)}:
                    labels.append(name)
            yield (ward, district, province), tuple(labels)

    def near_ward(self, pt, province):
        x, y = pt
        names, tree = self.layers["ward"]
        candidates = []
        for idx in tree.query(shapely.box(x - .003, y - .003, x + .003, y + .003)):
            geom = tree.geometries[idx]
            nearest = nearest_points(shapely.Point(pt), geom)[1]
            _, _, distance = GEOD.inv(x, y, nearest.x, nearest.y)
            if distance <= 200 and self.ward_province(int(idx)) == province:
                candidates.append((distance, names[idx]))
        return min(candidates)[1] if candidates else ""

    @lru_cache(maxsize=4096)
    def ward_province(self, index):
        centre = self.layers["ward"][1].geometries[index].representative_point()
        names, tree = self.layers["province"]
        matches = tree.query(centre, predicate="covered_by")
        return names[matches[0]] if len(matches) == 1 else ""


GEOD = Geod(ellps="WGS84")


@lru_cache(maxsize=65536)
def core(name):
    return re.sub(r"^(?:thanh pho|tp|tinh|quan|q|huyen|h|thi xa|tx|phuong|p|xa|x|thi tran|tt|dac khu) ", "",
                  normalize(name))


class MergeIndex:
    """Only complete transfers with one target; partial transfers are search aliases only."""

    def __init__(self, path):
        self.by_area = defaultdict(dict)
        self.provinces = defaultdict(set)
        self.transfers = defaultdict(set)
        self.partial = set()
        self.historical = set()
        if not path:
            return
        with path.open(encoding="utf-8-sig", newline="") as f:
            for r in csv.DictReader(f):
                old, district, ward = map(core, (r["tinh_cu"], r["quan_huyen_cu"], r["ten_xa_cu"]))
                code = r["ma_xa_cu"]
                self.historical.update((old, district, ward))
                if not old or not district or not code or not ward:
                    continue
                self.provinces[old].add(r["ten_tinh"])
                for area in {old, core(r["ten_tinh"])}:
                    self.by_area[area, district].setdefault(ward, set()).add(
                        (code, r["ten_xa_cu"], r["tinh_cu"]))
                self.transfers[code].add(r["ten_xa_moi"])
                if normalize(r["pham_vi"]) != "toan bo":
                    self.partial.add(code)

    def aliases(self, text):
        # Names in a source address remain searchable even if the historical PBF is incomplete.
        for i, segment in enumerate((text or "").split(",")):
            part = segment.strip()
            if not part or part.isdecimal():
                continue
            key = core(part)
            if key in self.historical and (i > 0 or key != normalize(part) or " " in key):
                yield part

    def match(self, text, ward, district, province, current):
        area = self.by_area.get((core(province or current), core(district)), {})
        keys = [core(ward)] if ward else [core(p.strip()) for p in (text or "").split(",")
                                          if not p.strip().isdigit()]
        matches = {row for k in keys for row in area.get(k, ())}
        mapped = ""
        if len(matches) == 1:
            code, ward, province = next(iter(matches))
            if code not in self.partial and len(self.transfers[code]) == 1:
                mapped = next(iter(self.transfers[code]))
        successors = self.provinces.get(core(province), set())
        successor = next(iter(successors)) if len(successors) == 1 else ""
        return ward, province, mapped, successor
