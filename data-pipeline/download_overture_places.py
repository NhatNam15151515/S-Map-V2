#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Download a versioned, streamable Overture Places cache for S-Map.

The official overturemaps CLI selects the latest Overture release and streams
the requested bbox from S3.  S-Map stores GeoJSONSeq so the build step can
process a national cache line by line.
"""

import argparse
import importlib.util
import json
import shutil
import subprocess
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

sys.path.append(str(Path(__file__).parent))
from config import OVERTURE_GEOJSONSEQ, OVERTURE_METADATA, OVERTURE_RELEASE, REGIONS

if sys.platform == "win32":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.stderr.reconfigure(encoding="utf-8")


def _validate_bbox(value: str) -> str:
    parts = [part.strip() for part in value.split(",")]
    if len(parts) != 4:
        raise argparse.ArgumentTypeError(
            "bbox phải có dạng west,south,east,north"
        )
    try:
        west, south, east, north = (float(part) for part in parts)
    except ValueError as exc:
        raise argparse.ArgumentTypeError("bbox phải chứa 4 số hợp lệ") from exc
    if west >= east or south >= north:
        raise argparse.ArgumentTypeError("bbox phải có west < east và south < north")
    if not (-180 <= west <= 180 and -180 <= east <= 180):
        raise argparse.ArgumentTypeError("kinh độ bbox không hợp lệ")
    if not (-90 <= south <= 90 and -90 <= north <= 90):
        raise argparse.ArgumentTypeError("vĩ độ bbox không hợp lệ")
    return ",".join(parts)


def _find_cli():
    executable = shutil.which("overturemaps")
    if executable:
        return [executable]

    if shutil.which(sys.executable) and importlib.util.find_spec("overturemaps"):
        return [sys.executable, "-m", "overturemaps"]
    return None


def download_places(
    bbox: str,
    output: Path,
    metadata_path: Path,
    force: bool = False,
    release: str = OVERTURE_RELEASE,
):
    if output.exists() and not force:
        print(f"[SKIP] Overture cache đã tồn tại: {output}")
        return False

    cli = _find_cli()
    if cli is None:
        raise RuntimeError(
            "Chưa cài overturemaps. Hãy chạy: python -m pip install overturemaps"
        )

    output.parent.mkdir(parents=True, exist_ok=True)
    partial_output = output.with_name(output.name + ".part")
    state_output = Path(str(partial_output) + ".state")
    if partial_output.exists():
        partial_output.unlink()
    if state_output.exists():
        state_output.unlink()

    command = [
        *cli,
        "download",
        f"--bbox={bbox}",
        "-f",
        "geojsonseq",
        "--type=place",
        "-o",
        str(partial_output),
    ]
    if release:
        command.append(f"--release={release}")
    print("[RUN] " + " ".join(command), flush=True)
    try:
        subprocess.run(command, check=True)
        if not partial_output.exists() or partial_output.stat().st_size == 0:
            raise RuntimeError("Overture CLI không tạo ra file dữ liệu hợp lệ")
        partial_output.replace(output)
        if state_output.exists():
            state_output.unlink()
    except Exception:
        if partial_output.exists():
            partial_output.unlink()
        if state_output.exists():
            state_output.unlink()
        raise

    metadata = {
        "downloaded_at_utc": datetime.now(timezone.utc).isoformat(),
        "release": release or "latest",
        "bbox": bbox,
        "type": "place",
        "format": "geojsonseq",
        "output": str(output),
        "cli": "overturemaps",
        "selection": f"pinned release {release}" if release else "latest release selected by overturemaps CLI",
    }
    metadata_path.parent.mkdir(parents=True, exist_ok=True)
    metadata_path.write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(f"[OK] Đã lưu Overture cache: {output}")
    print(f"[OK] Đã lưu metadata: {metadata_path}")
    return True


def _has_contact_signal(phones, websites, socials) -> bool:
    for seq in (phones, websites, socials):
        if isinstance(seq, (list, tuple)) and any(str(v).strip() for v in seq if v is not None):
            return True
    return False


def _extract_latest_year(sources) -> str:
    years = []
    if isinstance(sources, str):
        try:
            sources = json.loads(sources)
        except json.JSONDecodeError:
            sources = []
    if isinstance(sources, list):
        for src in sources:
            if isinstance(src, dict):
                ut = src.get("update_time")
                if ut:
                    s = str(ut).strip()
                    if len(s) >= 4 and s[:4].isdigit():
                        years.append(s[:4])
    return max(years) if years else "MISSING"


def _confidence_bucket(conf) -> str:
    if conf is None:
        return "MISSING"
    try:
        val = float(conf)
    except (TypeError, ValueError):
        return "MISSING"
    if val < 0:
        return "<0.0"
    idx = min(int(val * 10), 9)
    return f"{idx / 10:.1f}-{(idx + 1) / 10:.1f}"


def run_dry_run_histogram(
    bbox: str,
    input_path: Path | None = None,
    s3_index: Path | None = None,
    inspect_names: tuple[str, ...] = ("Chuyển Vga Macbook", "Quán Hến 168"),
):
    """Print operating_status, confidence (with/without contact), and update_time year histogram."""
    west, south, east, north = (float(x) for x in bbox.split(","))
    status_counts = Counter()
    conf_with_contact = Counter()
    conf_without_contact = Counter()
    year_counts = Counter()
    total = 0
    inspected = []
    inspect_lower = tuple(n.lower() for n in inspect_names)

    def _record(oid, name, status, conf, phones, websites, socials, sources, addresses):
        nonlocal total
        total += 1
        st_key = (str(status).strip().lower() if status is not None else "") or "<empty>"
        status_counts[st_key] += 1
        has_contact = _has_contact_signal(phones, websites, socials)
        bucket = _confidence_bucket(conf)
        if has_contact:
            conf_with_contact[bucket] += 1
        else:
            conf_without_contact[bucket] += 1
        year_counts[_extract_latest_year(sources)] += 1
        if name and any(t in name.lower() for t in inspect_lower):
            inspected.append({
                "id": oid,
                "name": name,
                "operating_status": status,
                "confidence": conf,
                "has_contact": has_contact,
                "latest_year": _extract_latest_year(sources),
                "sources": sources,
                "addresses": addresses,
            })

    if s3_index is not None and s3_index.exists():
        import pyarrow.compute as pc
        import pyarrow.fs as pafs
        import pyarrow.parquet as pq

        bbox_col = pc.field("bbox")
        overlap = (
            (pc.struct_field(bbox_col, "xmax") >= west)
            & (pc.struct_field(bbox_col, "xmin") <= east)
            & (pc.struct_field(bbox_col, "ymax") >= south)
            & (pc.struct_field(bbox_col, "ymin") <= north)
        )
        assets = pq.read_table(
            s3_index,
            columns=["assets"],
            filters=overlap & (pc.field("collection") == "place") & (pc.field("type") == "Feature"),
        )["assets"]
        place_files = sorted({
            asset["aws"]["alternate"]["s3"]["href"].removeprefix("s3://")
            for asset in assets.to_pylist()
        })
        print(f"[DRY-RUN] Matched {len(place_files)} Overture place Parquet files on S3 for bbox={bbox}", flush=True)
        s3 = pafs.S3FileSystem(anonymous=True, region="us-west-2", connect_timeout=15, request_timeout=60)
        cols = ["id", "names", "operating_status", "confidence", "phones", "websites", "socials", "sources", "addresses", "bbox"]
        for s3_path in place_files:
            print(f"  Reading {s3_path} ...", flush=True)
            pf = pq.ParquetFile(s3_path, filesystem=s3)
            avail = [c for c in cols if c in pf.schema_arrow.names]
            table = pq.read_table(s3_path, filesystem=s3, columns=avail, filters=overlap)
            for rec in table.to_pylist():
                names = rec.get("names") or {}
                primary = names.get("primary") if isinstance(names, dict) else ""
                _record(
                    rec.get("id"),
                    primary or "",
                    rec.get("operating_status"),
                    rec.get("confidence"),
                    rec.get("phones"),
                    rec.get("websites"),
                    rec.get("socials"),
                    rec.get("sources"),
                    rec.get("addresses"),
                )
    elif input_path is not None and input_path.exists():
        with input_path.open("r", encoding="utf-8") as fh:
            for line in fh:
                line = line.strip().lstrip("\x1e")
                if not line:
                    continue
                feat = json.loads(line)
                geom = feat.get("geometry") or {}
                coords = geom.get("coordinates") or []
                if len(coords) < 2:
                    continue
                lon, lat = float(coords[0]), float(coords[1])
                if not (west <= lon <= east and south <= lat <= north):
                    continue
                props = feat.get("properties") or {}
                names = props.get("names") or {}
                primary = names.get("primary") if isinstance(names, dict) else ""
                _record(
                    feat.get("id") or props.get("id"),
                    primary or "",
                    props.get("operating_status"),
                    props.get("confidence"),
                    props.get("phones"),
                    props.get("websites"),
                    props.get("socials"),
                    props.get("sources"),
                    props.get("addresses"),
                )
    else:
        raise FileNotFoundError("Cần truyền --input (.geojsonseq) hoặc --s3-index (.parquet)")

    print(f"\n=== OVERTURE PLACES DRY-RUN HISTOGRAM (bbox={bbox}, total={total:,}) ===")
    print("\n1. operating_status:")
    for k, v in status_counts.most_common():
        print(f"  {k:22s}: {v:8,d} ({v * 100.0 / max(1, total):5.2f}%)")

    print("\n2. confidence histogram (0.1 steps | with_contact vs without_contact):")
    buckets = ["0.0-0.1", "0.1-0.2", "0.2-0.3", "0.3-0.4", "0.4-0.5", "0.5-0.6", "0.6-0.7", "0.7-0.8", "0.8-0.9", "0.9-1.0", "MISSING"]
    for b in buckets:
        wc = conf_with_contact[b]
        woc = conf_without_contact[b]
        tot_b = wc + woc
        if tot_b == 0 and b == "MISSING":
            continue
        print(f"  {b:8s}: total={tot_b:7,d} ({tot_b * 100.0 / max(1, total):5.2f}%) | with_contact={wc:7,d} | no_contact={woc:7,d}")

    print("\n3. sources.update_time year distribution:")
    for y, v in sorted(year_counts.items()):
        print(f"  {y:8s}: {v:8,d} ({v * 100.0 / max(1, total):5.2f}%)")

    if inspected:
        print("\n4. Inspected target POIs:")
        for item in inspected:
            print(" ", json.dumps(item, ensure_ascii=False))
    return {
        "total": total,
        "status_counts": dict(status_counts),
        "conf_with_contact": dict(conf_with_contact),
        "conf_without_contact": dict(conf_without_contact),
        "year_counts": dict(year_counts),
        "inspected": inspected,
    }


def main():
    parser = argparse.ArgumentParser(
        description="Download Overture Maps Places cache cho S-Map"
    )
    parser.add_argument(
        "--bbox",
        type=_validate_bbox,
        default=REGIONS["vietnam"]["bbox"],
        help="west,south,east,north; mặc định là bbox toàn quốc",
    )
    parser.add_argument(
        "--release",
        default=OVERTURE_RELEASE,
        help=f"Overture release version (mặc định {OVERTURE_RELEASE})",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=OVERTURE_GEOJSONSEQ,
        help="File GeoJSONSeq đầu ra",
    )
    parser.add_argument(
        "--metadata",
        type=Path,
        default=OVERTURE_METADATA,
        help="File metadata của lần tải",
    )
    parser.add_argument(
        "--force",
        action="store_true",
        help="Tải lại và ghi đè cache hiện tại",
    )
    parser.add_argument(
        "--dry-run-histogram",
        action="store_true",
        help="Chỉ chạy thống kê histogram operating_status/confidence/update_time, không tải cache",
    )
    parser.add_argument(
        "--input",
        type=Path,
        default=None,
        help="File GeoJSONSeq local dùng cho --dry-run-histogram",
    )
    parser.add_argument(
        "--s3-index",
        type=Path,
        default=None,
        help="File Overture collections Parquet index để quét trực tiếp từ S3 cho --dry-run-histogram",
    )
    args = parser.parse_args()

    try:
        if args.dry_run_histogram:
            run_dry_run_histogram(
                args.bbox,
                input_path=args.input or (args.output if args.output.exists() else None),
                s3_index=args.s3_index,
            )
        else:
            download_places(
                args.bbox,
                args.output,
                args.metadata,
                force=args.force,
                release=args.release,
            )
    except (OSError, RuntimeError, subprocess.CalledProcessError) as exc:
        print(f"[ERROR] {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
