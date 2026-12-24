"""Generate group-disjoint Vietnamese Query NLU datasets from real S-Map POI DBs (pure stdlib)."""

import argparse
import hashlib
import json
import random
import re
import sqlite3
import tempfile
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

from .normalizer import normalize_query_rich, normalize_query_words, strip_vietnamese_diacritics
from .schema import CATEGORIES, INTENTS, SLOT_LABELS

DB_CATEGORY_MAP: dict[str, str] = {
    "food": "food",
    "coffee": "coffee",
    "gas": "gas",
    "atm": "atm",
    "hospital": "hospital",
    "healthcare": "hospital",
    "emergency": "hospital",
    "hotel": "hotel",
}

FILLER_PREFIXES: tuple[str, ...] = (
    "tìm",
    "tìm giúp",
    "tìm giùm",
    "tìm địa chỉ",
    "tìm vị trí",
    "chỉ đường",
    "chỉ đường tới",
    "chỉ đường đến",
    "chỉ đường ra",
    "chỉ đường đi",
    "chỉ đường giúp mình tới",
    "dẫn đường tới",
    "dẫn đường đến",
    "dẫn đường giúp mình đến",
    "làm sao đi tới",
    "đi tới",
    "đi đến",
    "cho hỏi",
    "cho mình hỏi",
    "cho tôi hỏi",
    "cho hỏi đường đi",
    "cho mình hỏi đường đi",
    "cho tôi hỏi đường đi",
    "cho hỏi đường tới",
    "cho mình hỏi đường tới",
    "cho tôi tới",
    "cho tui tới",
    "cho tôi tìm",
    "cho mình tìm",
    "muốn tìm",
    "muốn đi",
    "đường đi",
    "đường tới",
    "đường đến",
    "địa chỉ",
    "tới",
    "đến",
)

FILLER_SUFFIXES: tuple[str, ...] = (
    "ở đâu",
    "đi đường nào",
    "ở chỗ nào",
    "nằm ở đâu",
    "chỗ nào",
    "nào ngon",
    "ngon",
    "rẻ",
    "mở cửa",
    "gần",
    "nha",
    "nhé",
    "giúp mình",
    "giúp em",
    "giúp tôi",
    "giùm mình",
    "với",
)

ADDRESS_FILLER_SUFFIXES: tuple[str, ...] = (
    "ở đâu",
    "đi đường nào",
    "nằm ở đâu",
    "nha",
    "nhé",
    "giúp mình",
    "giúp tôi",
    "giùm mình",
    "với",
)

QUALITY_WORDS: tuple[str, ...] = (
    "ngon",
    "rẻ",
    "giá rẻ",
    "bình dân",
    "sạch sẽ",
    "view đẹp",
    "uy tín",
    "tốt",
    "đẹp",
    "nổi tiếng",
    "mở cửa",
    "24h",
    "24/7",
    "mở 24h",
    "đông khách",
)

NEAR_MODIFIERS: tuple[str, ...] = (
    "gần đây",
    "quanh đây",
    "xung quanh",
    "xung quanh đây",
    "gần tôi",
    "gần mình",
    "gần nhất",
    "ở gần đây",
    "quanh khu vực này",
    "ngay đây",
    "gần vị trí hiện tại",
    "quanh chỗ này",
)

CATEGORY_SYNONYMS: dict[str, tuple[str, ...]] = {
    "food": (
        "quán ăn",
        "ăn uống",
        "nhà hàng",
        "quán phở",
        "phở",
        "phở bò",
        "phở gà",
        "cơm tấm",
        "cơm bình dân",
        "cơm gà",
        "quán cơm",
        "bún bò",
        "bún bò huế",
        "bún chả",
        "bún thịt nướng",
        "bún đậu",
        "bánh mì",
        "bánh xèo",
        "xôi",
        "quán nhậu",
        "lẩu",
        "hủ tiếu",
        "mì quảng",
        "bún riêu",
        "cháo lòng",
        "phở cuốn",
        "quán ăn đêm",
        "ăn đêm",
        "ăn khuya",
        "quán ăn sáng",
        "ăn sáng",
        "ăn trưa",
        "ăn tối",
        "chỗ ăn",
        "đồ ăn",
    ),
    "coffee": (
        "cà phê",
        "quán cà phê",
        "cà phê sân vườn",
        "tiệm cà phê",
        "uống cà phê",
        "uống cafe",
        "cafe",
        "quán cafe",
        "cf",
        "trà sữa",
        "quán trà sữa",
        "tiệm trà sữa",
        "tiệm trà",
        "trà đào",
        "trà chanh",
        "bạc xỉu",
        "sinh tố",
        "uống nước",
        "quán nước",
        "nước uống",
        "coffee",
    ),
    "gas": (
        "cây xăng",
        "trạm xăng",
        "đổ xăng",
        "chỗ đổ xăng",
        "xăng dầu",
        "tiệm xăng",
        "đổ dầu",
        "petrolimex",
        "pvoil",
    ),
    "atm": (
        "atm",
        "cây atm",
        "máy atm",
        "rút tiền",
        "chỗ rút tiền",
        "ngân hàng",
        "phòng giao dịch",
        "chuyển tiền",
        "gửi tiền",
    ),
    "hospital": (
        "bệnh viện",
        "phòng khám",
        "cấp cứu",
        "trạm y tế",
        "nhà thuốc",
        "nhà thuốc tây",
        "tiệm thuốc",
        "tiệm thuốc tây",
        "hiệu thuốc",
        "mua thuốc",
        "khám bệnh",
        "nha khoa",
        "y tế",
    ),
    "hotel": (
        "khách sạn",
        "nhà nghỉ",
        "homestay",
        "chỗ ngủ",
        "resort",
        "phòng nghỉ",
        "chỗ ở",
        "hotel",
        "ngủ qua đêm",
    ),
    "other": (
        "siêu thị",
        "siêu thị mini",
        "cửa hàng tiện lợi",
        "tạp hóa",
        "nhà sách",
        "chợ",
        "bến xe",
        "bãi giữ xe",
        "gửi xe",
        "sửa xe",
        "vá xe",
        "tiệm sửa xe",
        "tiệm rửa xe",
        "gara",
        "rửa xe",
        "bưu điện",
        "trường học",
        "công an",
        "chùa",
        "nhà thờ",
    ),
}

ADMIN_SHORTCUTS: dict[str, tuple[str, ...]] = {
    "thanh pho ho chi minh": ("tphcm", "tp hcm", "hcm", "sai gon", "sg", "hochiminh"),
    "thanh pho ha noi": ("ha noi", "hn", "tp hn", "hanoi"),
    "thanh pho da nang": ("da nang", "dn", "danang"),
    "thanh pho can tho": ("can tho", "ct", "cantho"),
    "thanh pho hai phong": ("hai phong", "hp", "haiphong"),
}

_HOUSE_CLEAN_RE = re.compile(r"^\d{1,5}[a-z]{0,2}(?:/\d{1,5}[a-z]{0,2}){0,3}$", re.I)
_STREET_PREFIX_RE = re.compile(r"^(?:duong|pho|hem|ngo|dai lo|quoc lo)\s+", re.I)
_ADMIN_TYPE_RE = re.compile(
    r"^(?:thanh pho|tp\.?|tinh|quan|q\.?|huyen|h\.?|thi xa|tx\.?|phuong|p\.?|xa|x\.?|thi tran|tt\.?|dac khu)\s+",
    re.I,
)
_QWERTY_NEIGHBORS: dict[str, str] = {
    "a": "s", "s": "ad", "d": "sf", "f": "dg", "g": "fh", "h": "gj", "j": "hk", "k": "jl", "l": "k",
    "q": "w", "w": "qe", "e": "wr", "r": "et", "t": "ry", "y": "tu", "u": "yi", "i": "uo", "o": "ip", "p": "o",
    "n": "bm", "m": "n", "b": "vn", "v": "cb", "c": "xv",
}
_NOISE_STREET_RE = re.compile(r"[,;()\[\]]|\d{5,}")


@dataclass(frozen=True)
class PoiRecord:
    name: str
    category: str
    house: str
    street: str
    ward: str
    district: str
    province: str
    legacy: tuple[str, ...]
    group_key: str


@dataclass(frozen=True)
class AddressRecord:
    house: str
    street: str
    ward: str
    district: str
    province: str
    legacy: tuple[str, ...]
    group_key: str


@dataclass(frozen=True)
class EntityPool:
    pois: list[PoiRecord]
    addresses: list[AddressRecord]
    admins: list[tuple[str, str, str, tuple[str, ...]]]


GENERIC_DB_CATEGORIES: frozenset[str] = frozenset(
    {"", "other", "amenity", "shop", "building", "office"}
)
MAJOR_URBAN_PACK_PREFIXES: tuple[str, ...] = (
    "vn-sg-",
    "vn-hn-",
    "vn-dn-",
    "vn-hp-",
    "vn-ct-",
    "vn-kh-",
    "vn-ld-",
    "vn-do-",
)
_CATEGORY_NAME_RULES: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("hospital", (
        "nha thuoc", "hieu thuoc", "tiem thuoc", "tram y te", "trung tam y te",
        "phong kham", "benh vien", "nha khoa", "y te",
    )),
    ("atm", (
        "ngan hang", "atm", "vietcombank", "vietinbank", "bidv", "agribank", "techcombank",
        "vpbank", "sacombank", "acb", "mb bank", "tpbank", "hdbank",
    )),
    ("coffee", (
        "ca phe", "cafe", "coffee", "tra sua", "tra chanh", "tra dao", "highlands",
        "phuc long", "starbucks", "katinat", "cong ca phe", "trung nguyen",
        "the coffee house", "gong cha", "tocotoco", "mixue",
    )),
    ("food", (
        "quan an", "nha hang", "pho ", "bun ", "bun bo", "com tam", "com ga",
        "banh mi", "banh xeo", "chao long", "hu tieu", "lau ", "quan nhau", "mi cay",
    )),
    ("hotel", ("khach san", "nha nghi", "homestay", "hotel", "resort", "motel")),
    ("gas", ("cay xang", "tram xang", "cua hang xang dau", "petrolimex", "pvoil", "xang dau")),
)

_ALL_CAT_SYNONYMS_NORM: frozenset[str] = frozenset(
    strip_vietnamese_diacritics(syn)
    for syns in CATEGORY_SYNONYMS.values()
    for syn in syns
)
_ADMIN_IN_SPLIT_RE = re.compile(
    r"(?:^|\s)(?:thanh pho|tp\.?|tinh|quan|q\.?|huyen|h\.?|thi xa|tx\.?|phuong|p\.?|xa|x\.?|thi tran|tt\.?|dac khu)\s+",
    re.I,
)
_EMBEDDED_ADDRESS_RE = re.compile(
    r"\b\d+[a-z]?/\d+\b|\b\d{2,4}[a-z]?\s+(?:duong|tinh lo|quoc lo|pho|hem|dai lo)\b",
    re.I,
)
_TRAILING_ADMIN_RE = re.compile(
    r"\b(?:quan|q\.?|huyen|h\.?|phuong|p\.?|tp\.?)\s+(?:\d+|[a-z]+(?:\s+[a-z]+)?)$"
    r"|\b(?:tphcm|tp hcm|ha noi|da nang|da lat|dalat|sai gon|can tho|hai phong)$",
    re.I,
)
_COFFEE_TAIL_SUFFIXES: tuple[tuple[str, ...], ...] = (
    ("coffee", "and", "tea", "house"),
    ("coffee", "&", "tea"),
    ("coffee", "and", "tea"),
    ("coffee",),
    ("cafe",),
)


def map_category(raw_category: str, name: str = "") -> str:
    clean = (raw_category or "").strip().lower()
    mapped = DB_CATEGORY_MAP.get(clean)
    if mapped is not None:
        return mapped
    if name:
        norm = f"{strip_vietnamese_diacritics(name)} "
        for target_cat, keywords in _CATEGORY_NAME_RULES:
            if any(kw in norm for kw in keywords):
                return target_cat
    return "other"


def is_clean_street(street: str) -> bool:
    text = (street or "").strip()
    if not text or len(text) < 3 or len(text) > 42:
        return False
    if text.count("-") >= 2 or _NOISE_STREET_RE.search(text):
        return False
    return any(ch.isalpha() for ch in text)


def is_clean_poi_name(name: str, street: str, house: str) -> bool:
    text = (name or "").strip()
    if not text or len(text) < 2 or len(text) > 54:
        return False
    if text.isdigit() or "," in text:
        return False
    norm = strip_vietnamese_diacritics(text)
    if not norm or norm == strip_vietnamese_diacritics(house):
        return False
    if street and norm == strip_vietnamese_diacritics(street):
        return False
    if norm.startswith("so ") and len(norm.split()) <= 2:
        return False
    return any(ch.isalpha() for ch in text)


def _strip_admin_prefix_if_safe(unit: str) -> str:
    norm = strip_vietnamese_diacritics(unit)
    match = _ADMIN_TYPE_RE.match(norm)
    if not match:
        return unit
    prefix_words = len(match.group(0).split())
    tail = " ".join(unit.split()[prefix_words:]).strip()
    alpha_count = sum(ch.isalpha() for ch in tail)
    if alpha_count >= 2 and not tail.isdigit():
        return tail
    return unit


def _filter_clean_legacy(legacy_raw: str, known_admin_cores: set[str]) -> tuple[str, ...]:
    if not legacy_raw:
        return ()
    cleaned: list[str] = []
    for raw in legacy_raw.split("|"):
        item = raw.strip()
        if not item:
            continue
        norm = strip_vietnamese_diacritics(item)
        if _ADMIN_TYPE_RE.match(norm) or (len(norm) >= 3 and norm in known_admin_cores):
            cleaned.append(item)
    return tuple(cleaned)


def sanitize_poi_name(
    name: str,
    street: str = "",
    house: str = "",
    ward: str = "",
    district: str = "",
    province: str = "",
) -> str:
    text = (name or "").strip()
    if not text:
        return ""
    if " - " in text:
        left, right = text.split(" - ", 1)
        right_norm = strip_vietnamese_diacritics(right)
        admin_norms = [
            strip_vietnamese_diacritics(part)
            for part in (ward, district, province)
            if part and len(strip_vietnamese_diacritics(part)) >= 4
        ]
        admin_tokens = ("chi nhanh", "co so", "cn ", "cs ", "tphcm", "tp hcm", "ha noi", "da nang", "da lat")
        if (
            _ADMIN_IN_SPLIT_RE.search(right_norm)
            or any(tok in right_norm for tok in admin_tokens)
            or any(adm in right_norm for adm in admin_norms)
        ):
            text = left.strip()

    if not is_clean_poi_name(text, street, house):
        return ""

    norm = strip_vietnamese_diacritics(text)
    if norm in _ALL_CAT_SYNONYMS_NORM:
        return ""
    if _EMBEDDED_ADDRESS_RE.search(norm):
        return ""

    if street:
        street_core = _STREET_PREFIX_RE.sub("", strip_vietnamese_diacritics(street)).strip()
        if len(street_core) >= 5 and re.search(rf"\b{re.escape(street_core)}\b", norm):
            return ""

    if _TRAILING_ADMIN_RE.search(norm):
        return ""

    if house and (len(house) >= 2 or "/" in house):
        if len(norm.split()) >= 4 and re.search(rf"\b{re.escape(house.lower())}\b", norm):
            return ""

    for part in (ward, district, province):
        if not part:
            continue
        bare = strip_vietnamese_diacritics(_strip_admin_prefix_if_safe(part))
        if len(bare) >= 5 and (norm == bare or norm.endswith(f" {bare}")):
            return ""
    return text


def _maybe_shorten_poi_name(name: str, category: str, rng: random.Random) -> str:
    if category != "coffee" or rng.random() >= 0.25:
        return name
    words = name.split()
    norm_words = [strip_vietnamese_diacritics(w) for w in words]
    for suffix in _COFFEE_TAIL_SUFFIXES:
        k = len(suffix)
        if len(norm_words) > k and tuple(norm_words[-k:]) == suffix:
            head_words = words[:-k]
            head_norm = norm_words[:-k]
            has_brand = any(
                len(hw) >= 4 and hw.isalpha() and hw not in ("quan", "tiem", "cafe", "coffee")
                for hw in head_norm
            )
            if has_brand:
                return " ".join(head_words)
            break
    return name


def split_bucket(group_key: str) -> str:
    digest = hashlib.blake2b(group_key.encode("utf-8"), digest_size=4).hexdigest()
    slot = int(digest, 16) % 1000
    if slot < 850:
        return "train"
    if slot < 925:
        return "val"
    return "test"


def _clean_group_key(street: str, name: str, province: str) -> str:
    if street:
        core = _STREET_PREFIX_RE.sub("", strip_vietnamese_diacritics(street)).strip()
    else:
        core = strip_vietnamese_diacritics(name)
    prov = _ADMIN_TYPE_RE.sub("", strip_vietnamese_diacritics(province)).strip()
    return f"{prov}|{core}"


def _read_pack_db(
    db_path: Path,
    rng: random.Random,
    max_pois: int,
    max_addresses: int,
) -> EntityPool:
    con = sqlite3.connect(f"file:{db_path}?mode=ro", uri=True)
    pois: list[PoiRecord] = []
    addresses: list[AddressRecord] = []
    admins_set: set[tuple[str, str, str, tuple[str, ...]]] = set()
    try:
        tables = {row[0] for row in con.execute("SELECT name FROM sqlite_master WHERE type IN ('table','view')")}
        has_display = "poi_display" in tables
        has_legacy = "legacy_area" in tables

        known_admin_cores: set[str] = set()
        admin_by_code: dict[str, tuple[str, int | None, str, str]] = {}
        if "admin_unit" in tables:
            for code, a_name, name_core, level, kind, parent_code in con.execute(
                "SELECT code, coalesce(name,''), coalesce(name_core,''), level, coalesce(kind,''), coalesce(parent_code,'') FROM admin_unit"
            ):
                if a_name:
                    n_norm = strip_vietnamese_diacritics(a_name)
                    if len(n_norm) >= 3:
                        known_admin_cores.add(n_norm)
                if name_core:
                    c_norm = strip_vietnamese_diacritics(name_core)
                    if len(c_norm) >= 3:
                        known_admin_cores.add(c_norm)
                admin_by_code[str(code)] = (a_name, level, (kind or "").lower(), str(parent_code or ""))
            for _code, (a_name, level, kind, parent_code) in admin_by_code.items():
                if a_name and (level == 6 or kind in ("quan", "huyen", "thanh pho", "thi xa")):
                    prov_name = admin_by_code[parent_code][0] if parent_code in admin_by_code else ""
                    admins_set.add(("", a_name, prov_name, ()))

        if has_display:
            has_pois = "pois" in tables
            if has_legacy and has_pois:
                legacy_join = "LEFT JOIN pois rp ON rp.id = p.id LEFT JOIN legacy_area l ON l.id = rp.legacy_id"
                legacy_col = "coalesce(l.names, '')"
            elif has_legacy:
                display_cols = {row[1] for row in con.execute("PRAGMA table_info(poi_display)")}
                if "legacy_id" in display_cols:
                    legacy_join = "LEFT JOIN legacy_area l ON l.id = p.legacy_id"
                    legacy_col = "coalesce(l.names, '')"
                else:
                    legacy_join = ""
                    legacy_col = "''"
            else:
                legacy_join = ""
                legacy_col = "''"

            def _consume_poi_rows(sql: str, params: tuple, bucket: list[PoiRecord], limit: int) -> None:
                seen_local = 0
                for row in con.execute(sql, params):
                    if seen_local >= limit:
                        break
                    name, cat, house, street, ward, district, province, legacy_raw = row
                    house = house.strip() if _HOUSE_CLEAN_RE.match((house or "").strip()) else ""
                    street = street.strip() if is_clean_street(street) else ""
                    clean_name = sanitize_poi_name(name, street, house, ward, district, province)
                    if not clean_name:
                        continue
                    legacy = _filter_clean_legacy(legacy_raw, known_admin_cores)
                    gkey = _clean_group_key(street, clean_name, province)
                    bucket.append(PoiRecord(
                        clean_name, map_category(cat, clean_name), house, street, ward, district, province, legacy, gkey
                    ))
                    seen_local += 1
                    if ward or district or province:
                        admins_set.add((ward, district, province, legacy[:2]))

            rare_cats = ("gas", "atm", "hospital", "healthcare", "emergency")
            core_cats = ("food", "coffee", "hotel")
            rare_pois: list[PoiRecord] = []
            core_pois: list[PoiRecord] = []
            rescued_pois: list[PoiRecord] = []
            other_pois: list[PoiRecord] = []

            base_select = f"""
                SELECT p.name, p.category, coalesce(p.housenumber,''), coalesce(p.street,''),
                       coalesce(p.ward,''), coalesce(p.district,''), coalesce(p.province,''),
                       {legacy_col}
                FROM poi_display p {legacy_join}
            """
            per_rare_limit = max(300, max_pois // 3)
            for cat_name in rare_cats:
                _consume_poi_rows(
                    f"{base_select} WHERE p.name <> '' AND p.category = ? ORDER BY p.prominence DESC LIMIT ?",
                    (cat_name, per_rare_limit * 2),
                    rare_pois,
                    per_rare_limit,
                )
            per_core_limit = max(400, max_pois // 3)
            for cat_name in core_cats:
                _consume_poi_rows(
                    f"{base_select} WHERE p.name <> '' AND p.category = ? ORDER BY p.prominence DESC LIMIT ?",
                    (cat_name, per_core_limit * 2),
                    core_pois,
                    per_core_limit,
                )
            generic_sql = f"""
                {base_select}
                WHERE p.name <> '' AND p.category NOT IN ('address','street','food','coffee','gas','atm','hospital','healthcare','emergency','hotel')
                ORDER BY p.prominence DESC
                LIMIT ?
            """
            for row in con.execute(generic_sql, (max_pois * 2,)):
                name, cat, house, street, ward, district, province, legacy_raw = row
                house = house.strip() if _HOUSE_CLEAN_RE.match((house or "").strip()) else ""
                street = street.strip() if is_clean_street(street) else ""
                clean_name = sanitize_poi_name(name, street, house, ward, district, province)
                if not clean_name:
                    continue
                mapped = map_category(cat, clean_name)
                if mapped == "other" and len(other_pois) >= max_pois // 3:
                    continue
                if mapped != "other" and len(rescued_pois) >= max_pois // 3:
                    continue
                legacy = _filter_clean_legacy(legacy_raw, known_admin_cores)
                gkey = _clean_group_key(street, clean_name, province)
                rec = PoiRecord(clean_name, mapped, house, street, ward, district, province, legacy, gkey)
                if mapped != "other":
                    rescued_pois.append(rec)
                else:
                    other_pois.append(rec)
                if ward or district or province:
                    admins_set.add((ward, district, province, legacy[:2]))

            rng.shuffle(rare_pois)
            rng.shuffle(core_pois)
            rng.shuffle(rescued_pois)
            top_other = other_pois[:200]
            tail_other = other_pois[200:]
            rng.shuffle(tail_other)
            other_pois = top_other + tail_other
            pois.extend(rare_pois)
            remaining = max(0, max_pois - len(pois))
            if remaining:
                core_cap = int(remaining * 0.50)
                rescued_cap = int(remaining * 0.20)
                picked_core = core_pois[:core_cap]
                picked_rescued = rescued_pois[:rescued_cap]
                pois.extend(picked_core)
                pois.extend(picked_rescued)
                leftover = max(0, max_pois - len(pois))
                if leftover:
                    pois.extend(other_pois[:leftover])
                leftover = max(0, max_pois - len(pois))
                if leftover:
                    pois.extend(core_pois[core_cap : core_cap + leftover])

            addr_sql = f"""
                SELECT coalesce(nullif(p.housenumber,''), p.house_no, ''),
                       coalesce(nullif(p.street,''), ''),
                       coalesce(p.ward,''), coalesce(p.district,''), coalesce(p.province,''),
                       {legacy_col}
                FROM poi_display p {legacy_join}
                WHERE coalesce(nullif(p.housenumber,''), p.house_no, '') <> ''
                  AND coalesce(nullif(p.street,''), '') <> ''
                LIMIT ?
            """
            street_area_counts: dict[tuple[str, str], int] = {}
            seen_streets_norm: set[str] = set()
            for row in con.execute(addr_sql, (max_addresses * 12,)):
                house, street, ward, district, province, legacy_raw = row
                house = (house or "").strip()
                street = (street or "").strip()
                if not _HOUSE_CLEAN_RE.match(house) or not is_clean_street(street):
                    continue
                street_norm = _STREET_PREFIX_RE.sub("", strip_vietnamese_diacritics(street)).strip()
                sa_key = (street_norm, district or ward)
                if street_area_counts.get(sa_key, 0) >= 3:
                    continue
                street_area_counts[sa_key] = street_area_counts.get(sa_key, 0) + 1
                seen_streets_norm.add(street_norm)
                legacy = _filter_clean_legacy(legacy_raw, known_admin_cores)
                gkey = _clean_group_key(street, "", province)
                addresses.append(AddressRecord(house, street, ward, district, province, legacy, gkey))
                if ward or district or province:
                    admins_set.add((ward, district, province, legacy[:2]))

            if "street" in tables and admin_by_code:
                synth_cap = max_addresses // 2
                synth_added = 0
                st_sql = """
                    SELECT coalesce(name,''), coalesce(district_code,''), coalesce(province_code,'')
                    FROM street
                    WHERE (house_count > 0 OR poi_count >= 2)
                    ORDER BY (house_count + poi_count) DESC
                    LIMIT ?
                """
                for s_name, d_code, p_code in con.execute(st_sql, (max_addresses * 2,)):
                    if synth_added >= synth_cap:
                        break
                    s_name = s_name.strip()
                    if not is_clean_street(s_name):
                        continue
                    street_norm = _STREET_PREFIX_RE.sub("", strip_vietnamese_diacritics(s_name)).strip()
                    if street_norm in seen_streets_norm:
                        continue
                    seen_streets_norm.add(street_norm)
                    d_info = admin_by_code.get(str(d_code))
                    p_info = admin_by_code.get(str(p_code))
                    district = d_info[0] if d_info else ""
                    province = p_info[0] if p_info else ""
                    if not province and d_info and d_info[3] in admin_by_code:
                        province = admin_by_code[d_info[3]][0]
                    base_num = rng.randint(1, 399)
                    h_roll = rng.random()
                    if h_roll < 0.15:
                        house = f"{base_num}/{rng.randint(1, 60)}"
                    elif h_roll < 0.25:
                        house = f"{base_num}/{rng.randint(1, 60)}/{rng.randint(1, 30)}"
                    elif h_roll < 0.35:
                        house = f"{base_num}{rng.choice(('A', 'B', 'C'))}"
                    else:
                        house = str(base_num)
                    gkey = _clean_group_key(s_name, "", province)
                    addresses.append(AddressRecord(house, s_name, "", district, province, (), gkey))
                    synth_added += 1
        elif "poi" in tables:
            has_street = "street" in tables
            street_join = "LEFT JOIN street s ON s.id = p.street_id" if has_street else ""
            street_col = "coalesce(nullif(p.street,''), s.name, '')" if has_street else "coalesce(p.street, '')"
            cols = {row[1] for row in con.execute("PRAGMA table_info(poi)")}
            house_col = "coalesce(nullif(p.housenumber,''), p.house_no, '')" if "house_no" in cols else "coalesce(p.housenumber,'')"
            prov_col = "coalesce(p.province_code, '')" if "province_code" in cols else "''"
            poi_sql = f"""
                SELECT coalesce(p.name,''), coalesce(p.category,''), {house_col}, {street_col}, {prov_col}
                FROM poi p {street_join}
                WHERE p.name <> '' AND p.category NOT IN ('address','street')
                ORDER BY p.prominence DESC
                LIMIT ?
            """
            for name, cat, house, street, prov_code in con.execute(poi_sql, (max_pois * 2,)):
                house = house.strip() if _HOUSE_CLEAN_RE.match((house or "").strip()) else ""
                street = street.strip() if is_clean_street(street) else ""
                clean_name = sanitize_poi_name(name, street, house)
                if not clean_name:
                    continue
                gkey = _clean_group_key(street, clean_name, prov_code)
                pois.append(PoiRecord(clean_name, map_category(cat, clean_name), house, street, "", "", "", (), gkey))

            addr_sql = f"""
                SELECT {house_col}, {street_col}, {prov_col}
                FROM poi p {street_join}
                WHERE {house_col} <> '' AND {street_col} <> ''
                LIMIT ?
            """
            for house, street, prov_code in con.execute(addr_sql, (max_addresses * 2,)):
                house = (house or "").strip()
                street = (street or "").strip()
                if not _HOUSE_CLEAN_RE.match(house) or not is_clean_street(street):
                    continue
                gkey = _clean_group_key(street, "", prov_code)
                addresses.append(AddressRecord(house, street, "", "", "", (), gkey))
    finally:
        con.close()

    rng.shuffle(pois)
    rng.shuffle(addresses)
    admins = list(admins_set)
    rng.shuffle(admins)
    return EntityPool(
        pois=pois[:max_pois],
        addresses=addresses[:max_addresses],
        admins=admins[: max(500, max_addresses // 2)],
    )


def load_entity_pool(
    packs_dir: Path | None,
    poi_db: Path | None,
    seed: int = 202512,
    max_pois_per_pack: int = 4500,
    max_addrs_per_pack: int = 5000,
    major_urban_limit: int = 14000,
) -> tuple[EntityPool, list[str]]:
    """Collect real Vietnamese POIs, streets, addresses, and admin names from v1.1.0 packs and/or national DB."""
    rng = random.Random(seed)
    all_pois: list[PoiRecord] = []
    all_addrs: list[AddressRecord] = []
    all_admins: set[tuple[str, str, str, tuple[str, ...]]] = set()
    sources_used: list[str] = []

    if packs_dir and packs_dir.is_dir():
        zips = sorted(packs_dir.glob("vn-*-base-*.zip"))
        for zip_path in zips:
            is_major = zip_path.name.startswith(MAJOR_URBAN_PACK_PREFIXES)
            pack_pois = major_urban_limit if is_major else max_pois_per_pack
            pack_addrs = major_urban_limit if is_major else max_addrs_per_pack
            try:
                with zipfile.ZipFile(zip_path) as zf:
                    if "poi.db" not in zf.namelist():
                        continue
                    with tempfile.TemporaryDirectory() as tmp:
                        extracted = Path(zf.extract("poi.db", tmp))
                        pool = _read_pack_db(extracted, rng, pack_pois, pack_addrs)
                all_pois.extend(pool.pois)
                all_addrs.extend(pool.addresses)
                all_admins.update(pool.admins)
                sources_used.append(zip_path.name)
            except (zipfile.BadZipFile, OSError, sqlite3.Error) as exc:
                print(f"WARN: skipped {zip_path.name}: {exc}", flush=True)
                continue

    if poi_db and poi_db.is_file() and (not all_pois or len(sources_used) < 34):
        pool = _read_pack_db(poi_db, rng, max_pois=20000, max_addresses=20000)
        all_pois.extend(pool.pois)
        all_addrs.extend(pool.addresses)
        all_admins.update(pool.admins)
        sources_used.append(poi_db.name)

    if not all_pois or not all_addrs:
        raise ValueError("No valid POI/address entities loaded from provided packs_dir or poi_db")

    # Deduplicate while keeping order stable.
    seen_poi: set[tuple[str, str, str]] = set()
    dedup_pois: list[PoiRecord] = []
    for rec in all_pois:
        key = (strip_vietnamese_diacritics(rec.name), strip_vietnamese_diacritics(rec.street), rec.province)
        if key not in seen_poi:
            seen_poi.add(key)
            dedup_pois.append(rec)

    seen_addr: set[tuple[str, str, str]] = set()
    dedup_addrs: list[AddressRecord] = []
    for rec in all_addrs:
        key = (rec.house.lower(), strip_vietnamese_diacritics(rec.street), rec.ward or rec.district)
        if key not in seen_addr:
            seen_addr.add(key)
            dedup_addrs.append(rec)

    # Ensure major urban admin units exist even if a subset of packs was scanned.
    fallback_admins = [
        ("Phường Bến Thành", "Quận 1", "Thành phố Hồ Chí Minh", ("Thành phố Hồ Chí Minh",)),
        ("Phường Bình Tân", "Quận Bình Tân", "Thành phố Hồ Chí Minh", ("Bình Trị Đông A",)),
        ("Phường Võ Thị Sáu", "Quận 3", "Thành phố Hồ Chí Minh", ("Quận 3",)),
        ("Phường Hoàn Kiếm", "Quận Hoàn Kiếm", "Thành phố Hà Nội", ("Hà Nội",)),
        ("Phường Xuân Hương - Đà Lạt", "Thành phố Đà Lạt", "Tỉnh Lâm Đồng", ("Phường 1", "Đà Lạt")),
    ]
    all_admins.update(fallback_admins)
    return EntityPool(dedup_pois, dedup_addrs, sorted(all_admins)), sources_used


def _format_admin_variant(
    ward: str,
    district: str,
    province: str,
    legacy: tuple[str, ...],
    rng: random.Random,
) -> str:
    options: list[str] = []
    ward_var = _abbreviate_admin(ward, rng) if ward else ""
    dist_var = _abbreviate_admin(district, rng) if district else ""
    prov_var = _abbreviate_province(province, rng) if province else ""

    if (
        ward_var
        and dist_var
        and prov_var
        and len({
            strip_vietnamese_diacritics(ward_var),
            strip_vietnamese_diacritics(dist_var),
            strip_vietnamese_diacritics(prov_var),
        }) == 3
    ):
        options.append(f"{ward_var}, {dist_var}, {prov_var}")
        options.append(f"{ward_var} {dist_var} {prov_var}")
    if ward_var and prov_var:
        options.append(f"{ward_var}, {prov_var}")
        options.append(f"{ward_var} {prov_var}")
    if ward_var and dist_var:
        options.append(f"{ward_var} {dist_var}")
        options.append(f"{ward_var}, {dist_var}")
    if dist_var:
        options.append(dist_var)
        options.append(dist_var)
        if prov_var:
            options.append(f"{dist_var}, {prov_var}")
            options.append(f"{dist_var} {prov_var}")
    if ward_var:
        options.append(ward_var)
    if legacy:
        leg = _abbreviate_admin(rng.choice(legacy), rng)
        if dist_var and strip_vietnamese_diacritics(leg) != strip_vietnamese_diacritics(district):
            options.append(f"{leg}, {dist_var}")
            options.append(f"{leg} {dist_var}")
        options.append(leg)
    if prov_var:
        options.append(prov_var)
        options.append(prov_var)
    return rng.choice(options) if options else ""


def _abbreviate_admin(unit: str, rng: random.Random) -> str:
    low = strip_vietnamese_diacritics(unit)
    bare = _strip_admin_prefix_if_safe(unit)
    roll = rng.random()
    if bare != unit:
        # Non-numeric names (e.g. "Quận Bình Tân", "Thành phố Đà Lạt").
        if roll < 0.54:
            return bare
        if roll < 0.62 and low.startswith("thanh pho "):
            bare_norm = strip_vietnamese_diacritics(bare)
            bare_nospace = bare_norm.replace(" ", "")
            if len(bare_norm.split()) == 2 and len(bare_nospace) <= 10 and bare_nospace.isalpha():
                return bare_nospace
        if roll < 0.80:
            if low.startswith("quan "):
                tail = unit[5:].strip()
                return rng.choice([f"q.{tail}", f"q {tail}", f"q.{tail}", f"q {tail}", f"q{tail}"])
            if low.startswith("phuong "):
                tail = unit[7:].strip()
                return rng.choice([f"p.{tail}", f"p {tail}", f"p.{tail}", f"p {tail}", f"p{tail}"])
            if low.startswith("huyen "):
                tail = unit[6:].strip()
                return rng.choice([f"h.{tail}", f"h {tail}"])
            if low.startswith("thi xa "):
                tail = unit[7:].strip()
                return rng.choice([f"tx.{tail}", f"tx {tail}", tail])
            if low.startswith("thi tran "):
                tail = unit[9:].strip()
                return rng.choice([f"tt.{tail}", f"tt {tail}", tail])
            if low.startswith("thanh pho "):
                tail = unit[10:].strip()
                return rng.choice([f"tp {tail}", f"tp.{tail}", f"tp{tail}", tail])
        return unit

    # Numbered units (e.g. "Quận 3", "Phường 5"): keep full form 52% vs shorthand 48%.
    if roll < 0.52:
        return unit
    if low.startswith("quan "):
        tail = unit[5:].strip()
        return rng.choice([f"q{tail}" if tail.isdigit() else f"q.{tail}", f"q {tail}"])
    if low.startswith("phuong "):
        tail = unit[7:].strip()
        return rng.choice([f"p{tail}" if tail.isdigit() else f"p.{tail}", f"p {tail}"])
    return unit


def _abbreviate_province(province: str, rng: random.Random) -> str:
    key = strip_vietnamese_diacritics(province)
    shortcuts = ADMIN_SHORTCUTS.get(key)
    roll = rng.random()
    if shortcuts and roll < 0.65:
        return rng.choice(shortcuts)
    bare = _strip_admin_prefix_if_safe(province)
    if bare != province and key.startswith("tinh ") and roll >= 0.95:
        return rng.choice([f"t {bare}", f"t.{bare}"])
    if roll < 0.82 and bare != province:
        return bare
    return province


def _augment_street(street: str, rng: random.Random) -> str:
    norm = strip_vietnamese_diacritics(street)
    if rng.random() < 0.35:
        match = re.match(r"^(?:duong\s+)?so\s+(\d+[a-z]?)$", norm)
        if match:
            return rng.choice([f"d{match.group(1)}", f"d.{match.group(1)}", f"duong so {match.group(1)}"])
    if rng.random() < 0.25 and norm.startswith("nguyen "):
        tail = street.split(None, 1)[1] if " " in street else ""
        if tail:
            return rng.choice([f"ng. {tail}", f"ng {tail}"])
    if rng.random() < 0.28:
        match = _STREET_PREFIX_RE.match(norm)
        if match:
            stripped = " ".join(street.split()[len(match.group(0).split()) :]).strip()
            if stripped:
                return stripped
    if rng.random() < 0.15 and not norm.startswith(("duong ", "pho ", "hem ", "ngo ", "quoc lo ", "dai lo ")):
        return f"đường {street}"
    return street


def _augment_house(house: str, rng: random.Random) -> str:
    if "/" in house and rng.random() < 0.50:
        parts = house.split("/")
        if len(parts) == 2 and rng.random() < 0.20:
            return f"ngõ {parts[0]} ngách {parts[1]}"
        sep = rng.choice([" xuyệt ", " xẹt ", " sẹc ", " set ", " xet ", " sec ", " / "])
        return house.replace("/", sep)
    if "/" not in house and house and house[0].isdigit() and len(house) <= 3 and rng.random() < 0.05:
        return f"0{house}"
    return house


def _pick_house_lead(house: str, street: str, rng: random.Random) -> str:
    st_norm = strip_vietnamese_diacritics(street)
    has_street_alley = st_norm.startswith(("hem ", "ngo "))
    roll = rng.random()
    if roll < 0.66:
        return ""
    if roll < 0.79:
        return "số"
    if roll < 0.88:
        return "số nhà"
    if has_street_alley:
        return ""
    if "/" in house:
        return "hẻm" if roll < 0.97 else "ngõ"
    return "hẻm" if roll < 0.95 else "ngõ"


def _apply_style_and_typo(
    chunks: list[tuple[str, str]],
    rng: random.Random,
    typo_prob: float = 0.18,
) -> tuple[str, list[str], list[str]] | None:
    mode = rng.random()  # <0.50 ASCII, <0.85 full diacritics, else mixed
    allow_typo = rng.random() < typo_prob
    typo_done = False

    raw_parts: list[str] = []
    raw_kinds: list[str] = []
    words: list[str] = []
    slots: list[str] = []

    for text, kind in chunks:
        if not text:
            continue
        rendered = text
        if mode < 0.50:
            rendered = strip_vietnamese_diacritics(rendered)
        elif mode >= 0.85:
            pieces = rendered.split()
            rendered = " ".join(
                strip_vietnamese_diacritics(tok) if rng.random() < 0.5 else tok
                for tok in pieces
            )
        if rng.random() < 0.08:
            rendered = rendered.upper()

        chunk_words = normalize_query_words(rendered, max_words=64)
        if not chunk_words:
            continue

        # Apply at most one realistic typo to a non-numeric content token.
        if allow_typo and not typo_done and kind in ("POI", "STREET", "ADMIN"):
            idx_candidates = [i for i, w in enumerate(chunk_words) if len(w) >= 4 and w.isalpha()]
            if idx_candidates:
                idx = rng.choice(idx_candidates)
                orig = chunk_words[idx]
                mutated = _inject_typo(orig, rng)
                if mutated != orig:
                    chunk_words[idx] = mutated
                    rendered = mutated if len(chunk_words) == 1 else " ".join(chunk_words)
                    typo_done = True

        raw_parts.append(rendered)
        raw_kinds.append(kind)
        if kind == "O":
            slots.extend(["O"] * len(chunk_words))
        else:
            slots.append(f"B-{kind}")
            slots.extend([f"I-{kind}"] * (len(chunk_words) - 1))
        words.extend(chunk_words)

    if not words or len(words) > 32:
        return None

    # Use realistic comma separators sporadically between semantic chunks.
    raw = ""
    for i, part in enumerate(raw_parts):
        if i == 0:
            raw = part
        elif rng.random() < 0.35 and (
            raw_kinds[i] == "ADMIN"
            or (raw_kinds[i] == "STREET" and raw_kinds[i - 1] != "HOUSE")
            or (raw_kinds[i] == "HOUSE" and raw_kinds[i - 1] in ("POI", "CAT", "ADMIN"))
            or (
                raw_kinds[i] == "O"
                and strip_vietnamese_diacritics(part) in ("so", "so nha", "hem", "ngo")
                and raw_kinds[i - 1] in ("POI", "CAT", "ADMIN")
            )
        ):
            raw = f"{raw}, {part}"
        else:
            raw = f"{raw} {part}"

    # Guarantee 100% alignment with inference rich normalizer.
    if normalize_query_rich(raw, max_words=32)[0] != words:
        raw = " ".join(words)
        if normalize_query_rich(raw, max_words=32)[0] != words:
            return None
    return raw, words, slots


def _inject_typo(word: str, rng: random.Random) -> str:
    op = rng.random()
    if op < 0.35:
        return word + word[-1]  # e.g. suy -> suyy
    if op < 0.65 and len(word) >= 4:
        pos = rng.randint(1, len(word) - 2)
        chars = list(word)
        chars[pos], chars[pos + 1] = chars[pos + 1], chars[pos]
        return "".join(chars)
    if op < 0.85 and len(word) >= 5:
        pos = rng.randint(1, len(word) - 2)
        return word[:pos] + word[pos + 1 :]
    candidates = [i for i, ch in enumerate(word) if ch in _QWERTY_NEIGHBORS]
    if candidates:
        pos = rng.choice(candidates)
        repl = rng.choice(_QWERTY_NEIGHBORS[word[pos]])
        return word[:pos] + repl + word[pos + 1 :]
    return word


def _build_address_example(
    addr: AddressRecord,
    rng: random.Random,
) -> tuple[list[tuple[str, str]], str, str, int]:
    chunks: list[tuple[str, str]] = []
    if rng.random() < 0.30:
        chunks.append((rng.choice(FILLER_PREFIXES), "O"))
    house_raw = _augment_house(addr.house, rng)
    street_raw = _augment_street(addr.street, rng)
    house_lead = "" if house_raw.startswith(("ngõ ", "ngo ")) else _pick_house_lead(addr.house, addr.street, rng)
    admin_text = ""
    if rng.random() < 0.80:
        admin_text = _format_admin_variant(addr.ward, addr.district, addr.province, addr.legacy, rng)

    order = rng.random()
    if 0.80 <= order < 0.91 and admin_text:
        # Inverted A: "Quận Thuận Hóa 8/53 Tam Thai"
        chunks.append((admin_text, "ADMIN"))
        if house_lead:
            chunks.append((house_lead, "O"))
        chunks.append((house_raw, "HOUSE"))
        chunks.append((street_raw, "STREET"))
    elif order >= 0.91:
        # Inverted B: "Tôn Đản số 33 Nha Trang"
        chunks.append((street_raw, "STREET"))
        chunks.append((rng.choice(("số", "số nhà")), "O"))
        chunks.append((house_raw, "HOUSE"))
        if admin_text:
            chunks.append((admin_text, "ADMIN"))
    else:
        if house_lead:
            chunks.append((house_lead, "O"))
        chunks.append((house_raw, "HOUSE"))
        chunks.append((street_raw, "STREET"))
        if admin_text:
            if rng.random() < 0.12:
                chunks.append((rng.choice(("ở", "tại")), "O"))
            chunks.append((admin_text, "ADMIN"))
        if rng.random() < 0.14:
            chunks.append((rng.choice(ADDRESS_FILLER_SUFFIXES), "O"))
    return chunks, "ADDRESS", "none", 0


def _build_poi_example(
    poi: PoiRecord,
    admins: list[tuple[str, str, str, tuple[str, ...]]],
    rng: random.Random,
) -> tuple[list[tuple[str, str]], str, str, int]:
    chunks: list[tuple[str, str]] = []
    near_me = 0
    if rng.random() < 0.28:
        chunks.append((rng.choice(FILLER_PREFIXES), "O"))

    r = rng.random()
    admin_text = _format_admin_variant(poi.ward, poi.district, poi.province, poi.legacy, rng)
    if not admin_text and admins and rng.random() < 0.45:
        w, d, p, leg = rng.choice(admins)
        admin_text = _format_admin_variant(w, d, p, leg, rng)

    poi_name = _maybe_shorten_poi_name(poi.name, poi.category, rng)
    if r < 0.20 and admin_text:
        # Reversed order: "quan 3 pho hoa" / "q1 highlands"
        chunks.append((admin_text, "ADMIN"))
        chunks.append((poi_name, "POI"))
    elif r < 0.42 and poi.street:
        chunks.append((poi_name, "POI"))
        chunks.append((_augment_street(poi.street, rng), "STREET"))
        if admin_text and rng.random() < 0.65:
            chunks.append((admin_text, "ADMIN"))
    elif r < 0.74 and admin_text:
        chunks.append((poi_name, "POI"))
        if rng.random() < 0.25:
            chunks.append(("ở", "O"))
        chunks.append((admin_text, "ADMIN"))
    else:
        chunks.append((poi_name, "POI"))
        if rng.random() < 0.22:
            chunks.append((rng.choice(NEAR_MODIFIERS), "MOD"))
            near_me = 1

    if not near_me and rng.random() < 0.10:
        chunks.append((rng.choice(FILLER_SUFFIXES), "O"))
    return chunks, "POI", poi.category, near_me


def _format_nearby_admin_variant(
    ward: str,
    district: str,
    province: str,
    legacy: tuple[str, ...],
    rng: random.Random,
    terse: bool,
) -> str:
    if not terse:
        return _format_admin_variant(ward, district, province, legacy, rng)
    options: list[str] = []
    dist_var = _abbreviate_admin(district, rng) if district else ""
    prov_var = _abbreviate_province(province, rng) if province else ""

    ward_pref = ""
    if ward:
        w_norm = strip_vietnamese_diacritics(ward)
        if _ADMIN_TYPE_RE.match(w_norm):
            if w_norm.startswith("phuong ") and rng.random() < 0.45:
                tail = " ".join(ward.split()[1:]).strip()
                ward_pref = rng.choice([f"p{tail}" if tail.isdigit() else f"p.{tail}", f"p {tail}"])
            else:
                ward_pref = ward

    if dist_var:
        options.append(dist_var)
        options.append(dist_var)
        if prov_var:
            options.append(f"{dist_var}, {prov_var}")
            options.append(f"{dist_var} {prov_var}")
    if prov_var:
        options.append(prov_var)
        options.append(prov_var)
    if ward_pref:
        options.append(ward_pref)
        if dist_var:
            options.append(f"{ward_pref} {dist_var}")
        if prov_var:
            options.append(f"{ward_pref} {prov_var}")
    for leg in legacy:
        l_norm = strip_vietnamese_diacritics(leg)
        if re.match(r"^(?:quan|q\.?|huyen|h\.?|thi xa|tx\.?|thanh pho|tp\.?|tinh)\s+", l_norm):
            options.append(_abbreviate_admin(leg, rng))
    return rng.choice(options) if options else ""


def _build_nearby_category_example(
    admins: list[tuple[str, str, str, tuple[str, ...]]],
    streets: list[AddressRecord],
    rng: random.Random,
) -> tuple[list[tuple[str, str]], str, str, int]:
    cat_keys = ("food", "coffee", "gas", "atm", "hospital", "hotel", "other")
    weights = (24, 20, 16, 12, 12, 10, 6)
    category = rng.choices(cat_keys, weights=weights, k=1)[0]
    synonym = rng.choice(CATEGORY_SYNONYMS[category])
    chunks: list[tuple[str, str]] = []

    pattern = rng.random()
    near_me = 0
    if pattern < 0.40:
        if rng.random() < 0.45:
            chunks.append((rng.choice(FILLER_PREFIXES), "O"))
        chunks.append((synonym, "CAT"))
        if rng.random() < 0.28:
            chunks.append((rng.choice(QUALITY_WORDS), "O"))
        chunks.append((rng.choice(NEAR_MODIFIERS), "MOD"))
        near_me = 1
    elif pattern < 0.60:
        if rng.random() < 0.45:
            chunks.append((rng.choice(FILLER_PREFIXES), "O"))
        chunks.append((synonym, "CAT"))
        if rng.random() < 0.28:
            chunks.append((rng.choice(QUALITY_WORDS), "O"))
        if rng.random() < 0.25:
            chunks.append((rng.choice(("ở đâu", "nào gần", "giúp tôi")), "O"))
        near_me = 1
    elif pattern < 0.92 and admins:
        if rng.random() < 0.25:
            chunks.append((rng.choice(FILLER_PREFIXES), "O"))
        w, d, p, leg = rng.choice(admins)
        sub = rng.random()
        if sub < 0.20:
            admin_text = _format_nearby_admin_variant(w, d, p, leg, rng, terse=True)
            if not admin_text:
                admin_text = _format_nearby_admin_variant(w, d, p, leg, rng, terse=False)
            chunks.append((admin_text, "ADMIN"))
            chunks.append((synonym, "CAT"))
        elif sub < 0.65:
            # Terse form: keep district/province or prefixed ward so CAT+ADMIN doesn't collide with POI names.
            admin_text = _format_nearby_admin_variant(w, d, p, leg, rng, terse=True)
            chunks.append((synonym, "CAT"))
            if admin_text:
                chunks.append((admin_text, "ADMIN"))
            else:
                chunks.append(("ở", "O"))
                chunks.append((_format_admin_variant(w, d, p, leg, rng), "ADMIN"))
        else:
            admin_text = _format_admin_variant(w, d, p, leg, rng)
            chunks.append((synonym, "CAT"))
            if rng.random() < 0.45:
                chunks.append((rng.choice(QUALITY_WORDS), "O"))
            if rng.random() < 0.65:
                chunks.append((rng.choice(("ở", "tại", "khu vực")), "O"))
            chunks.append((admin_text, "ADMIN"))
    else:
        if rng.random() < 0.45:
            chunks.append((rng.choice(FILLER_PREFIXES), "O"))
        st = rng.choice(streets)
        chunks.append((synonym, "CAT"))
        if rng.random() < 0.60:
            chunks.append((rng.choice(("trên", "ở", "dọc")), "O"))
            chunks.append((_augment_street(st.street, rng), "STREET"))
        else:
            st_text = _augment_street(st.street, rng)
            st_norm = strip_vietnamese_diacritics(st_text)
            if not st_norm.startswith(("duong ", "pho ", "hem ", "ngo ", "dai lo ", "quoc lo ")):
                st_text = f"{rng.choice(('đường', 'phố'))} {st_text}"
            chunks.append((st_text, "STREET"))
        if rng.random() < 0.30:
            chunks.append((rng.choice(NEAR_MODIFIERS), "MOD"))
            near_me = 1

    return chunks, "NEARBY_CATEGORY", category, near_me


def _build_hybrid_example(
    poi: PoiRecord,
    addr: AddressRecord,
    rng: random.Random,
) -> tuple[list[tuple[str, str]], str, str, int]:
    chunks: list[tuple[str, str]] = []
    use_poi = poi if (poi.house and poi.street) else None
    house = use_poi.house if use_poi else addr.house
    street = use_poi.street if use_poi else addr.street
    ward = use_poi.ward if use_poi else addr.ward
    district = use_poi.district if use_poi else addr.district
    province = use_poi.province if use_poi else addr.province
    legacy = use_poi.legacy if use_poi else addr.legacy

    if rng.random() < 0.28:
        chunks.append((rng.choice(FILLER_PREFIXES), "O"))

    # Either a real POI name or a category descriptor combined with house+street.
    is_real_poi = rng.random() < 0.72
    if is_real_poi:
        lead = (_maybe_shorten_poi_name(poi.name, poi.category, rng), "POI")
        category = poi.category
    else:
        category = rng.choice(("food", "coffee", "gas", "atm", "hospital", "hotel"))
        lead = (rng.choice(CATEGORY_SYNONYMS[category]), "CAT")

    house_chunk = (_augment_house(house, rng), "HOUSE")
    street_chunk = (_augment_street(street, rng), "STREET")
    admin_text = _format_admin_variant(ward, district, province, legacy, rng)

    order = rng.random()
    if order < 0.68:
        chunks.append(lead)
        if rng.random() < 0.20:
            chunks.append((rng.choice(("số", "số nhà")), "O"))
        chunks.extend([house_chunk, street_chunk])
    elif order < 0.84:
        if admin_text:
            chunks.append((admin_text, "ADMIN"))
            admin_text = ""
        chunks.extend([lead, house_chunk, street_chunk])
    else:
        chunks.extend([house_chunk, street_chunk, lead])

    if admin_text and rng.random() < 0.78:
        chunks.append((admin_text, "ADMIN"))
    if rng.random() < 0.08:
        chunks.append((rng.choice(ADDRESS_FILLER_SUFFIXES), "O"))

    return chunks, "HYBRID", category, 0


def _partition_pool(pool: EntityPool) -> dict[str, EntityPool]:
    pois_by_split: dict[str, list[PoiRecord]] = {"train": [], "val": [], "test": []}
    addrs_by_split: dict[str, list[AddressRecord]] = {"train": [], "val": [], "test": []}
    for poi in pool.pois:
        pois_by_split[split_bucket(poi.group_key)].append(poi)
    for addr in pool.addresses:
        addrs_by_split[split_bucket(addr.group_key)].append(addr)

    # Guarantee non-empty partitions on very small synthetic unit-test DBs.
    for split in ("val", "test"):
        if not pois_by_split[split]:
            pois_by_split[split] = pois_by_split["train"][: max(1, len(pois_by_split["train"]) // 5)]
        if not addrs_by_split[split]:
            addrs_by_split[split] = addrs_by_split["train"][: max(1, len(addrs_by_split["train"]) // 5)]

    return {
        split: EntityPool(pois_by_split[split], addrs_by_split[split], pool.admins)
        for split in ("train", "val", "test")
    }


def generate_split_records(
    pool: EntityPool,
    count: int,
    seed: int,
) -> list[dict]:
    rng = random.Random(seed)
    records: list[dict] = []
    intent_choices = ("ADDRESS", "POI", "NEARBY_CATEGORY", "HYBRID")
    intent_weights = (29, 27, 21, 23)
    digit_pois = [p for p in pool.pois if any(ch.isdigit() for ch in p.name)]

    attempts = 0
    max_attempts = count * 4
    while len(records) < count and attempts < max_attempts:
        attempts += 1
        chosen = rng.choices(intent_choices, weights=intent_weights, k=1)[0]
        if chosen == "ADDRESS":
            chunks, intent, category, near_me = _build_address_example(rng.choice(pool.addresses), rng)
        elif chosen == "POI":
            poi_pick = rng.choice(digit_pois) if (digit_pois and rng.random() < 0.12) else rng.choice(pool.pois)
            chunks, intent, category, near_me = _build_poi_example(poi_pick, pool.admins, rng)
        elif chosen == "NEARBY_CATEGORY":
            chunks, intent, category, near_me = _build_nearby_category_example(pool.admins, pool.addresses, rng)
        else:
            poi_pick = rng.choice(digit_pois) if (digit_pois and rng.random() < 0.12) else rng.choice(pool.pois)
            chunks, intent, category, near_me = _build_hybrid_example(
                poi_pick, rng.choice(pool.addresses), rng
            )

        assembled = _apply_style_and_typo(chunks, rng)
        if assembled is None:
            continue
        raw, words, slots = assembled
        ascii_w, display_w, comma_b = normalize_query_rich(raw, max_words=32)
        if ascii_w != words:
            display_w = list(words)
            comma_b = [0] * len(words)
        assert intent in INTENTS and category in CATEGORIES
        assert all(s in SLOT_LABELS for s in slots)
        records.append({
            "raw": raw,
            "words": words,
            "display_words": display_w,
            "comma_before": comma_b,
            "slots": slots,
            "intent": intent,
            "category": category,
            "near_me": near_me,
        })
    return records


def write_jsonl(path: Path, records: Iterable[dict]) -> int:
    path.parent.mkdir(parents=True, exist_ok=True)
    count = 0
    with path.open("w", encoding="utf-8") as fh:
        for rec in records:
            fh.write(json.dumps(rec, ensure_ascii=False) + "\n")
            count += 1
    return count


def generate_dataset(
    packs_dir: Path | None,
    poi_db: Path | None,
    output_dir: Path,
    num_samples: int = 100000,
    seed: int = 202512,
) -> dict:
    pool, sources = load_entity_pool(packs_dir, poi_db, seed=seed)
    splits = _partition_pool(pool)
    train_n = int(num_samples * 0.85)
    val_n = int(num_samples * 0.075)
    test_n = num_samples - train_n - val_n

    counts = {}
    for offset, (name, target) in enumerate((("train", train_n), ("val", val_n), ("test", test_n))):
        recs = generate_split_records(splits[name], target, seed=seed + offset * 97)
        counts[name] = write_jsonl(output_dir / f"{name}.jsonl", recs)

    summary = {
        "sources": sources,
        "pool_pois": len(pool.pois),
        "pool_addresses": len(pool.addresses),
        "pool_admins": len(pool.admins),
        "counts": counts,
    }
    (output_dir / "dataset_summary.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    return summary


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--packs-dir", type=Path, help="Directory with vn-*-base-1.1.0.zip packs")
    parser.add_argument("--poi-db", type=Path, help="Optional national vietnam_poi.db fallback")
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--num-samples", type=int, default=100000)
    parser.add_argument("--seed", type=int, default=202512)
    args = parser.parse_args()
    summary = generate_dataset(args.packs_dir, args.poi_db, args.output_dir, args.num_samples, args.seed)
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
