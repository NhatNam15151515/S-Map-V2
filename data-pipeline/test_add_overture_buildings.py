import gzip
import math
import unittest

import mapbox_vector_tile
import shapely
from mapbox_vector_tile.Mapbox import vector_tile_pb2
from shapely import STRtree, box
from shapely.geometry import LineString, shape

from add_overture_buildings import (
    EXTENT,
    TIER_MICROSOFT,
    TIER_OVERTURE_ML,
    TIER_OVERTURE_OSM,
    ZOOM,
    _project_lonlat_to_tile,
    replace_buildings,
    tile_bounds,
)
from microsoft_building_footprints import merge


def _tile_xy_to_lonlat(tx, ty_bottom_up, x, y, zoom=ZOOM, extent=EXTENT):
    scale = 2 ** zoom
    lon = (x + tx / extent) / scale * 360.0 - 180.0
    rows = y + 1.0 - ty_bottom_up / extent
    lat = math.degrees(math.atan(math.sinh(math.pi * (1.0 - 2.0 * rows / scale))))
    return lon, lat


def _make_base_tile(roads=(), osm_buildings=()):
    layers = []
    if roads:
        layers.append({"name": "transportation", "features": list(roads)})
    if osm_buildings:
        layers.append({"name": "building", "features": list(osm_buildings)})
    raw = mapbox_vector_tile.encode(layers, default_options={"extents": EXTENT})
    return gzip.compress(raw, mtime=0)


class BuildingAlignmentTest(unittest.TestCase):
    def test_web_mercator_roundtrip_submetre_accuracy(self):
        x, y = 13045, 7698  # Ho Chi Minh City (Phu Lam)
        west, south, east, north = tile_bounds(x, y)
        lon = (west + east) / 2.0
        lat = (south + north) / 2.0
        poly = box(lon - 0.0001, lat - 0.0001, lon + 0.0001, lat + 0.0001)
        projected = _project_lonlat_to_tile(poly, x, y)
        cx, cy = projected.centroid.x, projected.centroid.y
        lon2, lat2 = _tile_xy_to_lonlat(cx, cy, x, y)
        self.assertLess(abs(lon2 - lon) * 111195, 0.5)
        self.assertLess(abs(lat2 - lat) * 111195, 0.5)

    def test_road_overlap_filters_misaligned_ml_and_preserves_osm(self):
        x, y = 13045, 7698
        bounds = tile_bounds(x, y)
        # Vertical residential road along tx=2048, plus an underground tunnel along tx=3000.
        roads = [
            {"geometry": LineString([(2048, 0), (2048, 4096)]), "properties": {"class": "residential"}},
            {"geometry": LineString([(3000, 0), (3000, 4096)]), "properties": {"class": "primary", "brunnel": "tunnel"}},
        ]
        # Existing OSM building cleanly left of the road at tx=[1500..1600], ty=[2000..2100].
        osm_bldg = box(1500, 2000, 1600, 2100)
        base_tile = _make_base_tile(roads=roads, osm_buildings=[{"geometry": osm_bldg}])

        def px_box_to_wgs(x0, y0, x1, y1):
            w, s = _tile_xy_to_lonlat(x0, y0, x, y)
            e, n = _tile_xy_to_lonlat(x1, y1, x, y)
            return box(w, s, e, n)

        # 1. Misaligned ML building straddling the road centerline at tx=[2042..2054] -> MUST BE DROPPED
        on_road_ml = px_box_to_wgs(2042, 2000, 2054, 2040)
        # 2. Shifted ML duplicate overlapping the existing OSM building -> MUST BE DROPPED
        shifted_dup = px_box_to_wgs(1510, 2005, 1610, 2105)
        # 3. Clean ML building over a tunnel -> MUST BE KEPT
        over_tunnel = px_box_to_wgs(2980, 2000, 3020, 2060)
        # 4. Clean ML building away from roads -> MUST BE KEPT
        clean_ml = px_box_to_wgs(1000, 1000, 1060, 1060)

        tree = STRtree([on_road_ml, shifted_dup, over_tunnel, clean_ml])
        tiers = [TIER_MICROSOFT, TIER_MICROSOFT, TIER_OVERTURE_ML, TIER_OVERTURE_OSM]

        out_data, count = replace_buildings(base_tile, tree, bounds, x=x, y=y, tiers=tiers)
        # Expect: existing OSM + over_tunnel + clean_ml = 3 buildings (on_road_ml and shifted_dup dropped)
        self.assertEqual(count, 3)

        decoded = mapbox_vector_tile.decode(gzip.decompress(out_data))["building"]["features"]
        geoms = [shape(f["geometry"]) for f in decoded]
        road_center = LineString([(2048, 0), (2048, 4096)])
        for geom in geoms:
            self.assertFalse(geom.intersects(road_center), "No building should cross the residential road centerline")

    def test_microsoft_merge_rejects_shifted_near_duplicates(self):
        primary = STRtree([box(106.62000, 10.75000, 106.62008, 10.75008)])
        # Shifted ~1.5m east/north (very small overlap, but clearly the same house)
        shifted = box(106.620015, 10.750015, 106.620095, 10.750095)
        # Distinct neighboring house ~15m away
        neighbor = box(106.62020, 10.75000, 106.62028, 10.75008)
        merged = merge(primary, [shifted, neighbor])
        self.assertEqual(len(merged.geometries), 2)


if __name__ == "__main__":
    unittest.main()
