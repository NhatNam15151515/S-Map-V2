"""Build an address index of observations, never synthetic house numbers."""
import math
import re
from collections import Counter, defaultdict
from functools import lru_cache

import shapely
from shapely.geometry import Polygon

from address_normalizer import normalize
from address_sources import RoadLookup, join_straight, overture_points, street_key, verified_observation
from admin_boundaries import core

SIMPLIFY_METRES = 2.0
SNAP_METRES = 45
METRES_PER_DEGREE = 111195
HOUSE = re.compile(r"[0-9]{1,6}[a-z]?(?:/[0-9]{1,6}[a-z]?)*", re.I)


def copy_selected(db):
    # Recreate declared types, never execute DDL supplied by an attached DB.
    def create(name, target):
        columns = db.execute(f"PRAGMA national.table_info({name})").fetchall()
        if not columns:
            return False
        definitions = []
        keys = []
        for _, col, kind, required, _, pk in columns:
            if not re.fullmatch(r"\w+", col) or kind.upper() not in ("", "INTEGER", "TEXT", "REAL", "BLOB", "NUMERIC"):
                raise ValueError(f"Unsupported {name} column {col}")
            definitions.append(f'"{col}" {kind}' + (" NOT NULL" if required else ""))
            if pk:
                keys.append((pk, col))
        if keys:
            definitions.append("PRIMARY KEY (" + ",".join(k for _, k in sorted(keys)) + ")")
        db.execute(f"CREATE TABLE {target} (" + ",".join(definitions) + ")")
        return True

    create("poi", "pois")
    db.execute("INSERT INTO pois SELECT p.* FROM selected s CROSS JOIN national.poi p ON p.id=s.id")
    for name in ("admin_unit", "admin_alias", "admin_neighbor", "street", "db_meta"):
        if create(name, name):
            condition = " WHERE id IN (SELECT street_id FROM pois)" if name == "street" else ""
            db.execute(f"INSERT INTO {name} SELECT * FROM national.{name}" + condition)
    if db.execute("SELECT 1 FROM sqlite_master WHERE name='street'").fetchone():
        db.executescript("""
            CREATE INDEX idx_poi_street_house ON pois(street_id,house_no_main);
            CREATE INDEX idx_poi_province_cat ON pois(province_code,category);
            CREATE INDEX idx_street_province ON street(province_code,name_core);
            CREATE INDEX idx_street_district ON street(district_code,name_core);
            CREATE INDEX idx_admin_core ON admin_unit(level,name_core);
        """)


ADMIN_SUFFIX = re.compile(
    r"\s+(?:(?:phường|xã|quận|huyện|thị xã|thị trấn|thành phố|tỉnh|đặc khu)\s+|(?:p|q|h|tp|tx|tt|x)\.\s*)",
    re.I)


def strip_area(part, names, historical):
    # Match only complete suffixes. Preserve streets named after an area, e.g. 12 Đường Hòa Bình.
    part = ADMIN_SUFFIX.split(part, maxsplit=1)[0].strip(" .-")
    words = list(re.finditer(r"[\w/]+", part))
    end = len(words)
    tokens = normalize(part.replace("-", " ")).split()
    if len(tokens) != end:
        return part
    while end > 1:
        for start in range(max(1, end - 5), end):
            suffix = " ".join(tokens[start:end])
            if len(suffix) <= 1 or suffix.isdecimal() or not (suffix in names or
                    (end - start >= 3 and suffix in historical)):
                continue
            if tokens[start-1] in ("duong", "pho", "lo", "ngo", "hem", "ap", "thon"):
                continue
            if start == 1 and HOUSE.fullmatch(tokens[0]) and suffix not in names:
                continue
            end = start
            break
        else:
            break
    return part[:words[end-1].end()] if 0 < end < len(words) else part


def local_address(raw, number, street, admin, legacy=(), historical=()):
    parts = []
    seen = set()
    names = {core(n) for n in (*admin, *legacy) if n}
    if "ho chi minh" in names:
        names.update(("hcm", "tphcm"))
    # Prefer structured address but retain localities, building names and free text.
    if street:
        street = strip_area(street, names, historical)
        if core(street) in names and core(street) != normalize(street):
            street = ""
        if street:
            parts.append(" ".join(filter(None, (number, street))))
    for part in (raw or "").split(","):
        part = " ".join(part.split())
        if not part.isdecimal() and core(part) in names:
            continue
        part = strip_area(part, names, historical)
        key = normalize(part)
        if not key or key in seen or (not key.isdecimal() and core(part) in names):
            continue
        # A legacy locality may differ from the spatial match after a merger.
        if re.match(r"^(phuong|xa|p|quan|q|huyen|h|thi xa|tx|tt|thi tran|tinh|thanh pho|tp|dac khu) (?!lo )", key):
            continue
        seen.add(key)
        if number and key.split()[:2] == ["so", normalize(number)]:
            key = key.removeprefix("so ")
        if street and (key == normalize(number) or
                       street_key(key.removeprefix(normalize(number) + " ")) == street_key(street)):
            continue
        parts.append(part)
    if number and not street and (not parts or not parts[0].startswith(number)):
        parts.insert(0, number)
    return ", ".join(dict.fromkeys(parts))


def read_osm(path, polygon, stats):
    import osmium
    roads = defaultdict(list)
    observations = []
    nodes = {}
    for obj in (osmium.FileProcessor(path, osmium.osm.NODE | osmium.osm.WAY).with_locations()
                .with_filter(osmium.filter.KeyFilter("highway", "addr:housenumber",
                                                     "addr:interpolation", "building"))):
        tags = obj.tags
        number = tags.get("addr:housenumber", "").strip()
        street = tags.get("addr:street", "").strip()
        if obj.is_node():
            if number:
                stats["number_nodes"] += 1
                point = (obj.location.lon, obj.location.lat)
                nodes[obj.id] = (number, street, point)
                if street:
                    observations.append((number, street, point))
            continue
        if "building" in tags:
            stats["buildings"] += 1
        if "addr:interpolation" in tags:
            stats["interpolation_ways"] += 1
            # Only explicit numbered nodes. Do not expand odd/even/all ranges.
            for node in obj.nodes:
                obs = nodes.get(node.ref)
                if obs and not obs[1] and street:
                    observations.append((obs[0], street, obs[2]))
        name = tags.get("name")
        road = name and "highway" in tags and tags["highway"] not in (
            "footway", "steps", "path", "construction", "cycleway", "proposed")
        building = "building" in tags and number and street and obj.is_closed()
        if not (road or building) or len(obj.nodes) < 2:
            continue
        coords = [(n.lon, n.lat) for n in obj.nodes]
        if road:
            roads[street_key(name)].append(coords)
        if building and len(coords) >= 4:
            stats["numbered_buildings"] += 1
            p = Polygon(coords).representative_point()
            observations.append((number, street, (p.x, p.y)))
    return roads, [o for o in observations if HOUSE.fullmatch(o[0])
                   and shapely.intersects_xy(polygon, *o[2])]


def filter_monotonic_anchors(anchors, max_offset_m: float = SNAP_METRES):
    """Keep the longest monotonic house-number sequence along chainage_m on one street side.

    Each item is `(anchor_id, chainage_m, house_no_main, offset_m)`.
    Rejects anchors farther than `max_offset_m` and drops order-inverting outliers.
    """
    valid = [a for a in anchors if a[3] <= max_offset_m and a[2] is not None and a[2] > 0]
    if len(valid) <= 2:
        return valid
    ordered = sorted(valid, key=lambda a: (a[1], a[2]))
    n = len(ordered)

    def _longest_chain(non_decreasing: bool):
        dp = [1] * n
        parent = [-1] * n
        for i in range(n):
            for j in range(i):
                ok = ordered[j][2] <= ordered[i][2] if non_decreasing else ordered[j][2] >= ordered[i][2]
                if ok and dp[j] + 1 > dp[i]:
                    dp[i] = dp[j] + 1
                    parent[i] = j
        best_end = max(range(n), key=lambda idx: dp[idx])
        seq = []
        cur = best_end
        while cur != -1:
            seq.append(ordered[cur])
            cur = parent[cur]
        seq.reverse()
        return seq

    inc = _longest_chain(non_decreasing=True)
    dec = _longest_chain(non_decreasing=False)
    return inc if len(inc) >= len(dec) else dec


def attach_geometry(db, roads, by_street, connect):
    # A metric local frame per street. Join only through shared endpoints.
    house_by_obs = dict(db.execute("SELECT id, house_no_main FROM observation").fetchall())
    for key, items in by_street.items():
        if key not in roads:
            continue
        x0, y0 = items[0][-1]
        sx = METRES_PER_DEGREE * math.cos(math.radians(y0))

        def xy(x, y):
            return ((x - x0) * sx, (y - y0) * METRES_PER_DEGREE)

        merged = shapely.line_merge(shapely.MultiLineString(
            [[xy(*pt) for pt in way] for way in roads[key]]))
        parts = shapely.get_parts(merged)
        paths = join_straight(parts) if connect else parts
        lines = [line.simplify(SIMPLIFY_METRES) for line in paths if line.length > 0]
        if not lines:
            continue
        tree = shapely.STRtree(lines)
        ids = {}
        staged = defaultdict(list)  # (route_id, side) -> [(anchor_id, m, house_no_main, offset_m)]
        for anchor_id, coord in items:
            pt = shapely.Point(*xy(*coord))
            index = tree.nearest(pt)
            line = lines[index]
            if line.distance(pt) > SNAP_METRES or line.is_ring:
                continue
            m = line.project(pt)
            a, b = line.interpolate(max(0, m - 1)), line.interpolate(min(line.length, m + 1))
            sign = (b.x - a.x) * (pt.y - a.y) - (b.y - a.y) * (pt.x - a.x)
            if index not in ids:
                route = db.execute("INSERT INTO address_line(lon,lat,sx) VALUES(?,?,?)",
                                   (x0, y0, sx)).lastrowid
                ids[index] = route
                distance = 0
                previous = None
                for vertex in line.coords:
                    if previous:
                        distance += math.dist(previous, vertex)
                    if previous != vertex:
                        db.execute("INSERT INTO address_vertex VALUES(?,?,?,?)",
                                   (route, distance, round(vertex[0]), round(vertex[1])))
                    previous = vertex
            side = 1 if sign > 0 else -1
            chainage = min(round(m), math.floor(line.length))
            offset_m = round(line.distance(pt))
            staged[(ids[index], side)].append((anchor_id, chainage, house_by_obs.get(anchor_id, 0), offset_m))

        for (route_id, side), side_anchors in staged.items():
            kept = filter_monotonic_anchors(side_anchors, max_offset_m=SNAP_METRES)
            for anchor_id, chainage, _, offset_m in kept:
                db.execute(
                    "INSERT INTO address_anchor VALUES(?,?,?,?,?)",
                    (anchor_id, route_id, chainage, side, offset_m),
                )


def enrich(db, boundaries, roads_path, polygon, *, overture=(), connect=True, recover=True):
    db.executescript("""
        ALTER TABLE admin_unit ADD COLUMN id INTEGER;
        UPDATE admin_unit SET id=rowid;
        CREATE UNIQUE INDEX unit_id ON admin_unit(id);
        CREATE TABLE legacy_area(id INTEGER PRIMARY KEY, names TEXT, ascii TEXT);
        ALTER TABLE pois ADD COLUMN legacy_id INTEGER REFERENCES legacy_area(id);
        ALTER TABLE pois ADD COLUMN ward_id INTEGER REFERENCES admin_unit(id);
        ALTER TABLE pois ADD COLUMN district_id INTEGER REFERENCES admin_unit(id);
        ALTER TABLE pois ADD COLUMN province_id INTEGER REFERENCES admin_unit(id);
        CREATE TABLE address_group(id INTEGER PRIMARY KEY, street_key TEXT, street TEXT,
            ward_id INTEGER, district_id INTEGER, province_id INTEGER);
        CREATE INDEX address_lookup ON address_group(street_key);
        CREATE TABLE observation(id INTEGER PRIMARY KEY, street_id INTEGER, house_no_main INTEGER,
            lat_e7 INTEGER, lon_e7 INTEGER, poi_id INTEGER, legacy_id INTEGER);
        CREATE TABLE house_label(id INTEGER PRIMARY KEY, label TEXT);
        CREATE TABLE address_anchor(id INTEGER PRIMARY KEY, line INTEGER, chainage_m INTEGER,
            side INTEGER, offset_m INTEGER);
        CREATE TABLE address_line(id INTEGER PRIMARY KEY, lon REAL, lat REAL, sx REAL);
        CREATE TABLE address_vertex(line INTEGER, m REAL, x INTEGER, y INTEGER, PRIMARY KEY(line,m)) WITHOUT ROWID;
        CREATE VIEW house_points AS
            SELECT o.id,o.street_id AS group_id,coalesce(h.label,CAST(o.house_no_main AS TEXT)) AS number,
                   coalesce(p.lat,o.lat_e7/1e7) AS lat,coalesce(p.lon,o.lon_e7/1e7) AS lon,
                   a.line,a.chainage_m AS m,a.side*a.offset_m AS offset_m,o.poi_id,o.legacy_id
            FROM observation o LEFT JOIN address_anchor a ON a.id=o.id
            LEFT JOIN house_label h ON h.id=o.id LEFT JOIN pois p ON p.id=o.poi_id;
        CREATE VIEW address_areas AS
            SELECT g.id,g.street_key,g.street,w.name AS ward,d.name AS district,v.name AS province
            FROM address_group g LEFT JOIN admin_unit w ON g.ward_id=w.id
            LEFT JOIN admin_unit d ON g.district_id=d.id LEFT JOIN admin_unit v ON g.province_id=v.id;
        CREATE VIEW poi_display AS
            SELECT p.id,p.osm_id,p.name,p.name_ascii,p.category,p.lat,p.lon,p.street,p.housenumber,
                   p.street_id,p.house_no,p.prominence,
                   trim(coalesce(p.admin_aliases,'')||' '||coalesce(l.ascii,'')) AS admin_aliases,p.scope,
                   w.name AS ward,d.name AS district,v.name AS province,
                   ltrim(coalesce(p.address,'')||coalesce(', '||w.name,'')||
                         coalesce(', '||v.name,''),', ') AS address,
                   trim(coalesce(p.address_ascii,'')||coalesce(' '||w.name_core,'')||
                        coalesce(' '||d.name_core,'')||coalesce(' '||v.name_core,'')) AS address_ascii
            FROM pois p LEFT JOIN legacy_area l ON p.legacy_id=l.id LEFT JOIN admin_unit w ON p.ward_id=w.id
            LEFT JOIN admin_unit d ON p.district_id=d.id LEFT JOIN admin_unit v ON p.province_id=v.id;
    """)
    next_id = db.execute("SELECT coalesce(max(id),0)+1 FROM admin_unit").fetchone()[0]

    @lru_cache(maxsize=None)
    def unit(level, name, parent):
        nonlocal next_id
        if not name:
            return None
        # Separate namespaces preserve all imported codes, aliases and parent links.
        uid = next_id
        next_id += 1
        db.execute("""INSERT INTO admin_unit(id,code,level,name,name_core,accent_core,parent_code,is_legacy)
                      VALUES(?,?,?,?,?,?,?,?)""",
                   (uid, f"pack:{uid}", level, name, normalize(name), name.lower(),
                    f"pack:{parent}" if parent else None, int(level == 6)))
        return uid

    @lru_cache(maxsize=None)
    def unit_ids(admin):
        ward, district, province = admin
        province_id = unit(4, province, None)
        return unit(8, ward, province_id), unit(6, district, province_id), province_id

    stats = Counter()
    groups = {}
    by_street = defaultdict(list)
    seen = set()

    @lru_cache(maxsize=None)
    def legacy_id(legacy):
        names = "|".join(filter(None, legacy))
        if not names:
            return None
        return db.execute("INSERT INTO legacy_area VALUES(NULL,?,?)",
                          (names, normalize(names))).lastrowid

    known = set()

    def anchor(number, street, admin, coord, poi_id, legacy, source):
        key = street_key(street)
        if not key or not HOUSE.fullmatch(number):
            return
        group = (key, *admin)
        identity = (group, number.lower(), *(round(v, 5) for v in coord))
        address_key = (group, number.lower())
        if source == "overture" and address_key in known:
            stats["overture_duplicates"] += 1
            return
        known.add(address_key)
        if identity in seen:
            return
        seen.add(identity)
        if group not in groups:
            groups[group] = db.execute("INSERT INTO address_group VALUES(NULL,?,?,?,?,?)",
                                       (key, street, *unit_ids(admin))).lastrowid
        lat, lon = (None, None) if poi_id else (round(coord[1] * 1e7), round(coord[0] * 1e7))
        root = int(re.match(r"[0-9]+", number)[0])
        row = db.execute("INSERT INTO observation VALUES(NULL,?,?,?,?,?,?)",
                         (groups[group], root, lat, lon, poi_id, legacy_id(legacy)))
        if str(root) != number:
            db.execute("INSERT INTO house_label VALUES(?,?)", (row.lastrowid, number.lower()))
        stats[source + "_anchors"] += 1
        if "/" not in number and all(admin):
            by_street[key].append((row.lastrowid, coord))

    roads, observations = read_osm(roads_path, polygon, stats)
    lookup = RoadLookup(roads)
    cursor = db.execute("""SELECT p.id,p.lon,p.lat,p.address,p.name,
        coalesce(nullif(p.housenumber,''),p.house_no,''),
        coalesce(nullif(p.street,''),s.name,'')
        FROM pois p LEFT JOIN street s ON p.street_id=s.id""")
    while batch := cursor.fetchmany(8192):
        updates = []
        locations = boundaries.resolve([(r[1], r[2]) for r in batch], [r[3] for r in batch], stats)
        for row, (admin, legacy) in zip(batch, locations, strict=True):
            pid, x, y, raw, name, number, street = row
            number, street = number.strip(), street.strip()
            source = "poi"
            if recover and not number:
                for field, text in (("address", raw), ("name", name)):
                    parsed = verified_observation(text, lookup, (x, y))
                    if parsed and (not street or street_key(street) == street_key(parsed[1])):
                        number, street = parsed
                        source = field
                        break
            address = local_address(raw, number, street, admin, legacy, boundaries.crosswalk.historical)
            recovered = source != "poi"
            updates.append((*unit_ids(admin), legacy_id(legacy), address, normalize(address),
                            number if recovered else None, street if recovered else None, pid))
            stats["total"] += 1
            stats["complete"] += int(all(admin))
            for level, value in zip(("ward", "district", "province"), admin):
                stats[level] += int(bool(value))
            if number and street:
                anchor(number, street, admin, (x, y), pid, legacy, source)
        db.executemany("""UPDATE pois SET ward_id=?,district_id=?,province_id=?,legacy_id=?,
                          address=?,address_ascii=?,housenumber=coalesce(?,housenumber),
                          street=coalesce(?,street) WHERE id=?""", updates)

    def extra(items, source):
        for start in range(0, len(items), 8192):
            batch = items[start:start+8192]
            locations = boundaries.resolve([o[2] for o in batch], [""] * len(batch), Counter())
            for (number, street, coord), (admin, legacy) in zip(batch, locations, strict=True):
                anchor(number, street, admin, coord, None, legacy, source)

    extra(observations, "osm")
    if overture:
        extra(list(overture_points(overture, polygon, lookup, stats)), "overture")
    attach_geometry(db, roads, by_street, connect)
    db.execute("CREATE INDEX address_number ON observation(street_id,house_no_main)")
    db.executemany("INSERT OR REPLACE INTO db_meta VALUES(?,?)",
                   [("pack_" + k, str(v)) for k, v in stats.items()])
    print("Addresses:", dict(stats), flush=True)
