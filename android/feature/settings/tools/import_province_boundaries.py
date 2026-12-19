"""Import the HDX level-1 boundaries for the Android province picker."""

import argparse
import json
import re
import unicodedata
from pathlib import Path
from zipfile import ZipFile

from shapely import coverage_is_valid, coverage_simplify, get_num_coordinates
from shapely.geometry import mapping, shape


SOURCE = "https://data.humdata.org/dataset/cod-ab-vnm"
LICENSE = "https://creativecommons.org/licenses/by/3.0/igo/"
ARCHIPELAGO_CODES = {"VN-HS": "XPI", "VN-TS": "XSI"}
PROVINCE_COUNT = 34
SIMPLIFICATION_DEGREES = 0.004


def plain_name(name: str) -> str:
    plain = "".join(
        char for char in unicodedata.normalize("NFD", name.casefold()) if not unicodedata.combining(char)
    ).replace("\u0111", "d")
    return re.sub(r"^(?:tinh |thanh pho |tp\. )", "", plain).strip()


def import_boundaries(archive: Path, metadata: Path) -> dict:
    with ZipFile(archive) as source:
        features = json.loads(source.read("vnm_admin1.geojson"))["features"]
    provinces = {
        plain_name(f["properties"]["adm1_name"]): f
        for f in features
        if f["properties"]["adm0_pcode"] == "VNM"
    }
    by_pcode = {f["properties"]["adm1_pcode"]: f for f in features}
    records = json.loads(metadata.read_text(encoding="utf-8"))["features"]
    inputs = [
        by_pcode[ARCHIPELAGO_CODES[props["province_code"]]]
        if props["province_code"] in ARCHIPELAGO_CODES
        else provinces[plain_name(props["name"])]
        for props in (record["properties"] for record in records)
    ]
    if len(provinces) != PROVINCE_COUNT or len({id(f) for f in inputs}) != len(records):
        raise ValueError("Expected an exact match for all 34 province codes and both archipelagos")

    geometry = [shape(f["geometry"]) for f in inputs]
    if not coverage_is_valid(geometry):
        raise ValueError("The input does not have consistent shared boundaries")
    simplified = coverage_simplify(geometry, SIMPLIFICATION_DEGREES)
    if not coverage_is_valid(simplified) or any(g.is_empty or not g.is_valid for g in simplified):
        raise ValueError("Simplification produced invalid boundaries")

    for record, area in zip(records, simplified, strict=True):
        props = record["properties"]
        center = max(area.geoms, key=lambda part: part.area) if area.geom_type == "MultiPolygon" else area
        point = center.representative_point()
        props.update(
            bbox=area.bounds,
            center_lon=point.x,
            center_lat=point.y,
        )
        record["geometry"] = mapping(area)
    print(f"{len(records)} areas, {sum(get_num_coordinates(g) for g in simplified):,} coordinates")
    return {
        "type": "FeatureCollection",
        "source": SOURCE,
        "license": LICENSE,
        "attribution": "General Statistics Office of Vietnam; OCHA ROAP and HDX",
        "changes": "Simplified shared boundaries for display and matched province codes to the S-Map manifest.",
        "features": records,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("metadata", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    output = import_boundaries(args.archive, args.metadata)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
