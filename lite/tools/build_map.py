#!/usr/bin/env python3
"""Builds the offline map, routing and search data bundled in Kudari Lite (all of Texas).

Inputs are OpenStreetMap .pbf files made in CI with osmium from the Geofabrik Texas extract
(see .github/workflows/build-lite.yml):
  roads.osm.pbf   every drivable road (motorway .. residential, plus public service roads)
  pois.osm.pbf    named places of interest (fuel, food, shops, hotels, hospitals, ...)
  places.osm.pbf  cities, towns, villages, hamlets, suburbs, neighbourhoods
  buildings.osm.pbf  building outlines (closed ways tagged building=*)

    pip install osmium numpy
    python3 lite/tools/build_map.py roads.osm.pbf pois.osm.pbf places.osm.pbf buildings.osm.pbf lite/src/main/assets/map.klm

Map data (c) OpenStreetMap contributors, ODbL. The app shows that credit on the map.

The phone cannot hold every road in memory, so the file is split:
  - major roads (motorway .. secondary) for the whole state, loaded at start;
  - minor roads (tertiary, residential, service, dirt/ranch tracks) and places of interest in
    0.1 degree tiles, read on demand;
  - building outlines in their own 0.1 degree tiles, read only when zoomed in to street level;
  - names and a sorted search index, read on demand.

File format (fixed fields big-endian, the rest varints):
  "KLM5", utf area name, double minLat minLon maxLat maxLon tileDeg, int cols rows junctionCount
  nameCount searchCount buildingCount, long namesIndexOff namesBlobOff majorOff tileIndexOff
  tileDataOff searchIndexOff searchBlobOff bldIndexOff bldDataOff
  names index:  int offset into the names blob per name; blob: varint length + UTF-8
  major:        varint wayCount, ways (see WAY)
  tile index:   per tile (row-major, row 0 = south): int offset from tileDataOff, int length
  tile:         varint wayCount, ways (see WAY), varint poiCount,
                pois (varint name, varint lat, varint lon, byte kind),
                varint crossCount, crossings (varint junctionId, varint otherTile) sorted by junction:
                roads stored in another tile that end at a junction inside this one
  search index: int offset into the search blob per entry, sorted by key
  search entry: varint keyLength + key (lower case UTF-8), varint name, byte kind, varint lat,
                varint lon, varint contextName + 1 (nearest town, 0 = none)
  building index: per tile (row-major): int offset from bldDataOff, int length
  building tile: varint count, BCELLS*BCELLS varint counts per cell (row-major, row 0 = south),
                then buildings sorted by cell: first point as zigzag deltas (lat, lon in 1e-5 degrees)
                from the previous building's first point (the tile's south-west corner for the
                first), varint extra point count, zigzag deltas for each extra point. Rings are
                closed implicitly (the first point is not repeated).
  WAY: byte class, byte flags (1 one way forward, 2 one way backward), byte mph (0 unknown),
       varint name + 1, varint pointCount, points: lat, lon in 1e-5 degrees above minLat / minLon
       (first absolute, then zigzag deltas), each followed by varint junctionId + 1 (0 = none)
"""
import math
import os
import re
import struct
import sys
from array import array

import numpy as np
import osmium

AREA_NAME = "Texas"
MIN_LAT, MIN_LON, MAX_LAT, MAX_LON = 25.80, -106.70, 36.55, -93.45
Q = 1e-5
TILE_DEG = 0.1
TILE_Q = int(round(TILE_DEG / Q))
COLS = int(math.ceil((MAX_LON - MIN_LON) / TILE_DEG - 1e-9))
ROWS = int(math.ceil((MAX_LAT - MIN_LAT) / TILE_DEG - 1e-9))
MAJOR_MAX_CLASS = 3

CLASSES = {
    "motorway": 0, "motorway_link": 0,
    "trunk": 1, "trunk_link": 1,
    "primary": 2, "primary_link": 2,
    "secondary": 3, "secondary_link": 3,
    "tertiary": 4, "tertiary_link": 4,
    "residential": 5, "unclassified": 5, "living_street": 5,
    "service": 6,
    # Dirt, gravel and ranch roads, and roads nobody has classified yet. Drawn only when zoomed in,
    # and left out of directions unless the user turns them on in Settings.
    "track": 7, "road": 7,
}
# Service roads that are not worth routing on or drawing.
SKIP_SERVICE = {"parking_aisle", "driveway", "drive-through", "emergency_access", "private"}
TOL = [6.0, 6.0, 8.0, 8.0, 4.0, 3.5, 3.0, 4.0]
# Roads closed to cars.
NO_ACCESS = {"private", "no", "agricultural", "forestry"}

PLACE_KIND = {"city": 0, "town": 1, "village": 2, "hamlet": 3, "suburb": 4, "neighbourhood": 5}
STREET_KIND = 9
# Places of interest: (key, value) -> kind (10+). Keep in sync with MapData.KIND_LABELS in the app.
POI_KIND = {
    ("amenity", "fuel"): 10, ("amenity", "charging_station"): 11,
    ("amenity", "restaurant"): 12, ("amenity", "fast_food"): 13, ("amenity", "cafe"): 14,
    ("amenity", "bar"): 15, ("amenity", "pub"): 15,
    ("shop", "supermarket"): 16, ("shop", "convenience"): 17, ("shop", "department_store"): 18,
    ("shop", "mall"): 18, ("shop", "hardware"): 19, ("shop", "doityourself"): 19,
    ("amenity", "pharmacy"): 20, ("amenity", "hospital"): 21, ("amenity", "clinic"): 21,
    ("amenity", "police"): 22, ("amenity", "fire_station"): 23,
    ("amenity", "bank"): 24, ("amenity", "atm"): 24, ("amenity", "post_office"): 25,
    ("tourism", "hotel"): 26, ("tourism", "motel"): 26,
    ("tourism", "museum"): 27, ("tourism", "attraction"): 27, ("leisure", "park"): 28,
    ("amenity", "school"): 29, ("amenity", "university"): 29, ("amenity", "college"): 29,
    ("amenity", "place_of_worship"): 30, ("amenity", "parking"): 31,
    ("shop", "car_repair"): 32, ("amenity", "car_wash"): 32, ("amenity", "cinema"): 33,
    ("aeroway", "aerodrome"): 34, ("amenity", "library"): 35,
}
POI_KEYS = sorted({k for k, _ in POI_KIND})


def parse_mph(v):
    if not v:
        return 0
    m = re.match(r"^(\d+(?:\.\d+)?)\s*(mph|km/h|kmh|kph)?$", v.strip().lower())
    if not m:
        return 0
    n = float(m.group(1))
    if m.group(2) == "mph" or (m.group(2) is None and n <= 85 and n % 5 == 0):
        mph = n  # in the US a bare number is almost always mph
    else:
        mph = n / 1.609344
    mph = int(round(mph))
    return mph if 5 <= mph <= 100 else 0


def quant(lat, lon):
    la = min(max(lat, MIN_LAT), MAX_LAT)
    lo = min(max(lon, MIN_LON), MAX_LON)
    return int(round((la - MIN_LAT) / Q)), int(round((lo - MIN_LON) / Q))


class Roads(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.cls, self.flags, self.mph, self.name = [], [], [], []
        self.refs, self.la, self.lo = [], [], []

    def way(self, w):
        t = w.tags
        hw = t.get("highway")
        cls = CLASSES.get(hw)
        if cls is None:
            return
        if t.get("area") == "yes" or t.get("access") in NO_ACCESS:
            return
        if t.get("motor_vehicle") in NO_ACCESS or t.get("motorcar") in NO_ACCESS or t.get("vehicle") in NO_ACCESS:
            return
        if cls == 6 and t.get("service") in SKIP_SERVICE:
            return
        refs, la, lo = array("q"), array("i"), array("i")
        for n in w.nodes:
            if not n.location.valid():
                continue
            a, b = quant(n.location.lat, n.location.lon)
            refs.append(n.ref)
            la.append(a)
            lo.append(b)
        if len(refs) < 2:
            return
        ow = t.get("oneway", "")
        flags = 0
        if ow in ("yes", "true", "1") or hw in ("motorway", "motorway_link") or t.get("junction") == "roundabout":
            flags = 1
        if ow == "-1":
            flags = 2
        if ow == "no":
            flags = 0
        name = t.get("name", "")
        ref = t.get("ref", "").split(";")[0]
        if cls <= 1 and ref:
            name = ref + (f" ({name})" if name and cls == 1 else "")
        elif not name and ref:
            name = ref
        self.cls.append(cls)
        self.flags.append(flags)
        self.mph.append(parse_mph(t.get("maxspeed")))
        self.name.append(name)
        self.refs.append(refs)
        self.la.append(la)
        self.lo.append(lo)


class Pois(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.items = []  # (name, la, lo, kind)

    def _kind(self, tags):
        for k in POI_KEYS:
            v = tags.get(k)
            if v is not None:
                kind = POI_KIND.get((k, v))
                if kind is not None:
                    return kind
        return None

    def node(self, n):
        # Many chain stores carry only a brand tag (McDonald's, Shell, H-E-B), so use it as the name.
        name = n.tags.get("name") or n.tags.get("brand")
        if not name:
            return
        kind = self._kind(n.tags)
        if kind is not None and n.location.valid():
            self.items.append((name, *quant(n.location.lat, n.location.lon), kind))

    def way(self, w):
        name = w.tags.get("name") or w.tags.get("brand")
        if not name:
            return
        kind = self._kind(w.tags)
        if kind is None:
            return
        pts = [(n.location.lat, n.location.lon) for n in w.nodes if n.location.valid()]
        if pts:
            lat = sum(p[0] for p in pts) / len(pts)
            lon = sum(p[1] for p in pts) / len(pts)
            self.items.append((name, *quant(lat, lon), kind))


class Places(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.items = []

    def node(self, n):
        kind = PLACE_KIND.get(n.tags.get("place"))
        name = n.tags.get("name")
        if kind is None or not name or not n.location.valid():
            return
        lat, lon = n.location.lat, n.location.lon
        if MIN_LAT <= lat <= MAX_LAT and MIN_LON <= lon <= MAX_LON:
            self.items.append((name, *quant(lat, lon), kind))


# Buildings: each tile is split into BCELLS x BCELLS cells so the app only walks the cells on screen.
BCELLS = 16
BLD_MIN_M2 = 15.0     # skip sheds and tiny outbuildings
BLD_TOL_M = 1.0       # outline simplification
BLD_MAX_SPAN = 3000   # 1e-5 degrees (about 3 km); anything bigger is a mapping error
BLD_MAX_POINTS = 64


class Buildings(osmium.SimpleHandler):
    """Streams building outlines into flat arrays (millions of them, so no object per building)."""

    def __init__(self):
        super().__init__()
        self.tile = array("i")
        self.cell = array("h")
        self.la0 = array("i")
        self.lo0 = array("i")
        self.off = array("q")
        self.npts = array("h")
        self.blob = bytearray()  # per building: varint extra count, zigzag deltas
        self.skipped_small = 0
        self.points = 0

    def way(self, w):
        b = w.tags.get("building")
        if not b or b == "no" or len(w.nodes) < 4:
            return
        la, lo = [], []
        for n in w.nodes:
            if not n.location.valid():
                return
            a, c = quant(n.location.lat, n.location.lon)
            if la and a == la[-1] and c == lo[-1]:
                continue
            la.append(a)
            lo.append(c)
        if len(la) >= 2 and la[0] == la[-1] and lo[0] == lo[-1]:
            la.pop()
            lo.pop()
        n = len(la)
        if n < 3:
            return
        if max(la) - min(la) > BLD_MAX_SPAN or max(lo) - min(lo) > BLD_MAX_SPAN:
            return
        lat_m = 111320.0 * Q
        lon_m = lat_m * math.cos(math.radians(MIN_LAT + la[0] * Q))
        area = 0.0
        for i in range(n):
            j = i + 1 if i + 1 < n else 0
            area += lo[i] * la[j] - lo[j] * la[i]
        if abs(area) * 0.5 * lat_m * lon_m < BLD_MIN_M2:
            self.skipped_small += 1
            return
        if n > 4:
            # Douglas-Peucker on the ring, split at the point farthest from the first.
            xs = [v * lon_m for v in lo] + [lo[0] * lon_m]
            ys = [v * lat_m for v in la] + [la[0] * lat_m]
            far = max(range(n), key=lambda i: (xs[i] - xs[0]) ** 2 + (ys[i] - ys[0]) ** 2)
            fixed = [False] * (n + 1)
            fixed[far] = True
            keep = [i for i in simplify(xs, ys, BLD_TOL_M, fixed) if i < n]
            if len(keep) < 3:
                return
            if len(keep) > BLD_MAX_POINTS:
                step = len(keep) / BLD_MAX_POINTS
                keep = [keep[int(k * step)] for k in range(BLD_MAX_POINTS)]
            la = [la[i] for i in keep]
            lo = [lo[i] for i in keep]
            n = len(la)
        t = tile_of(la[0], lo[0])
        row, col = divmod(t, COLS)
        cr = min(max((la[0] - row * TILE_Q) * BCELLS // TILE_Q, 0), BCELLS - 1)
        cc = min(max((lo[0] - col * TILE_Q) * BCELLS // TILE_Q, 0), BCELLS - 1)
        self.tile.append(t)
        self.cell.append(cr * BCELLS + cc)
        self.la0.append(la[0])
        self.lo0.append(lo[0])
        self.off.append(len(self.blob))
        self.npts.append(n)
        out = self.blob
        varint(n - 1, out)
        for k in range(1, n):
            varint(zigzag(la[k] - la[k - 1]), out)
            varint(zigzag(lo[k] - lo[k - 1]), out)
        self.points += n


def write_buildings(B):
    """Returns (index, data, stats) for the building section."""
    count = len(B.tile)
    index = bytearray()
    data = bytearray()
    if count == 0:
        index += struct.pack(">ii", 0, 0) * (COLS * ROWS)
        return index, data, (0, 0, 0, 0)
    tile = np.frombuffer(B.tile, dtype=np.int32)
    cell = np.frombuffer(B.cell, dtype=np.int16)
    la0 = np.frombuffer(B.la0, dtype=np.int32)
    lo0 = np.frombuffer(B.lo0, dtype=np.int32)
    order = np.lexsort((lo0, la0, cell, tile))
    off = B.off
    blob = B.blob
    ends = array("q", off[1:])
    ends.append(len(blob))
    order_l = order.tolist()
    tiles_sorted = tile[order].tolist()
    biggest_bytes = biggest_count = biggest_points = 0
    i = 0
    pos = 0
    for t in range(COLS * ROWS):
        if i >= count or tiles_sorted[i] != t:
            index += struct.pack(">ii", 0, 0)
            continue
        j = i
        while j < count and tiles_sorted[j] == t:
            j += 1
        row, col = divmod(t, COLS)
        start = len(data)
        varint(j - i, data)
        counts = [0] * (BCELLS * BCELLS)
        pts = 0
        for k in order_l[i:j]:
            counts[B.cell[k]] += 1
            pts += B.npts[k]
        biggest_points = max(biggest_points, pts)
        for c in counts:
            varint(c, data)
        pla, plo = row * TILE_Q, col * TILE_Q
        for k in order_l[i:j]:
            a, c = B.la0[k], B.lo0[k]
            varint(zigzag(a - pla), data)
            varint(zigzag(c - plo), data)
            pla, plo = a, c
            data += blob[off[k]:ends[k]]
        length = len(data) - start
        index += struct.pack(">ii", start, length)
        if length > biggest_bytes:
            biggest_bytes = length
        if j - i > biggest_count:
            biggest_count = j - i
        i = j
    return index, data, (count, biggest_count, biggest_bytes, biggest_points)


def simplify(xs, ys, tol, fixed):
    """Douglas-Peucker over metres, always keeping indices where fixed[i]. Returns kept indices."""
    n = len(xs)
    keep = list(fixed)
    keep[0] = keep[-1] = True
    anchors = [i for i in range(n) if keep[i]]
    t2 = tol * tol
    for s in range(len(anchors) - 1):
        a0, b0 = anchors[s], anchors[s + 1]
        if b0 - a0 < 2:
            continue
        stack = [(a0, b0)]
        while stack:
            a, b = stack.pop()
            if b - a < 2:
                continue
            ax, ay, bx, by = xs[a], ys[a], xs[b], ys[b]
            dx, dy = bx - ax, by - ay
            seg = dx * dx + dy * dy
            best, idx = -1.0, -1
            for i in range(a + 1, b):
                px, py = xs[i] - ax, ys[i] - ay
                if seg == 0:
                    d = px * px + py * py
                else:
                    t = (px * dx + py * dy) / seg
                    t = 0.0 if t < 0 else (1.0 if t > 1 else t)
                    ex, ey = px - t * dx, py - t * dy
                    d = ex * ex + ey * ey
                if d > best:
                    best, idx = d, i
            if best > t2:
                keep[idx] = True
                stack.append((a, idx))
                stack.append((idx, b))
    return [i for i in range(n) if keep[i]]


def varint(v, out):
    if v < 0:
        raise ValueError(v)
    while v >= 0x80:
        out.append((v & 0x7F) | 0x80)
        v >>= 7
    out.append(v)


def zigzag(v):
    return (v << 1) ^ (v >> 63)


def tile_of(la, lo):
    return min(la // TILE_Q, ROWS - 1) * COLS + min(lo // TILE_Q, COLS - 1)


def write_way(out, cls, flags, mph, name_ref, la, lo, jid):
    out.append(cls)
    out.append(flags)
    out.append(mph)
    varint(name_ref, out)
    varint(len(la), out)
    pla, plo = la[0], lo[0]
    varint(pla, out)
    varint(plo, out)
    varint(jid[0] + 1, out)
    for k in range(1, len(la)):
        varint(zigzag(la[k] - pla), out)
        varint(zigzag(lo[k] - plo), out)
        varint(jid[k] + 1, out)
        pla, plo = la[k], lo[k]


def main(roads_path, pois_path, places_path, buildings_path, out_path):
    print("Reading roads...", flush=True)
    R = Roads()
    R.apply_file(roads_path, locations=True, idx="flex_mem")
    print(f"  {len(R.refs)} ways", flush=True)
    P = Pois()
    P.apply_file(pois_path, locations=True, idx="flex_mem")
    PL = Places()
    PL.apply_file(places_path)
    print(f"  {len(P.items)} places of interest, {len(PL.items)} towns", flush=True)
    print("Reading buildings...", flush=True)
    B = Buildings()
    B.apply_file(buildings_path, locations=True, idx="flex_mem")
    print(f"  {len(B.tile)} buildings ({B.points} points), {B.skipped_small} under {BLD_MIN_M2:.0f} m2 skipped", flush=True)

    # Minor roads are cut where they leave a tile, so each piece lives in one tile (its last point may
    # sit just over the edge). Cut points become junctions so the pieces stay connected for routing.
    pieces = []  # (way index, start, end) inclusive
    crossings = {}  # tile -> set of (node ref, other tile)
    forced = array("q")
    for w in range(len(R.refs)):
        n = len(R.refs[w])
        if R.cls[w] <= MAJOR_MAX_CLASS:
            pieces.append((w, 0, n - 1))
            continue
        la, lo = R.la[w], R.lo[w]
        s = 0
        t = tile_of(la[0], lo[0])
        for i in range(1, n):
            ti = tile_of(la[i], lo[i])
            if ti != t:
                pieces.append((w, s, i))
                crossings.setdefault(ti, set()).add((R.refs[w][i], t))
                if i < n - 1:
                    forced.append(R.refs[w][i])
                s, t = i, ti
        if s < n - 1:
            pieces.append((w, s, n - 1))

    # Junctions: nodes on 2+ ways (or twice on one), way ends, and cut points.
    print("Finding junctions...", flush=True)
    ends = array("q")
    for refs in R.refs:
        ends.append(refs[0])
        ends.append(refs[-1])
    all_refs = np.concatenate([np.frombuffer(r, dtype=np.int64) for r in R.refs] +
                              [np.frombuffer(ends, dtype=np.int64), np.frombuffer(forced, dtype=np.int64)])
    uniq, counts = np.unique(all_refs, return_counts=True)
    del all_refs
    is_j = counts >= 2
    jid_of = np.cumsum(is_j) - 1
    junction_count = int(is_j.sum())
    print(f"  {junction_count} junctions", flush=True)

    names, name_idx = [], {}

    def name_index(s):
        if s not in name_idx:
            name_idx[s] = len(names)
            names.append(s)
        return name_idx[s]

    major = bytearray()
    major_count = 0
    tiles_ways = {}   # tile -> bytearray
    tiles_wcount = {}
    street_seen = {}  # (name, coarse cell) -> (la, lo)
    kept = raw = 0
    lat_m = 111320.0
    print("Simplifying and writing roads...", flush=True)
    for (w, s, e) in pieces:
        refs = np.frombuffer(R.refs[w], dtype=np.int64)[s:e + 1]
        idx = np.searchsorted(uniq, refs)
        jj = np.where(is_j[idx], jid_of[idx], -1).tolist()
        la = R.la[w][s:e + 1]
        lo = R.lo[w][s:e + 1]
        raw += len(la)
        lon_m = lat_m * math.cos(math.radians(MIN_LAT + la[0] * Q))
        xs = [v * Q * lon_m for v in lo]
        ys = [v * Q * lat_m for v in la]
        cls = R.cls[w]
        keep = simplify(xs, ys, TOL[cls], [j >= 0 for j in jj])
        kla = [la[i] for i in keep]
        klo = [lo[i] for i in keep]
        kj = [jj[i] for i in keep]
        kept += len(keep)
        nm = R.name[w]
        nref = name_index(nm) + 1 if nm else 0
        if cls <= MAJOR_MAX_CLASS:
            write_way(major, cls, R.flags[w], R.mph[w], nref, kla, klo, kj)
            major_count += 1
        else:
            t = tile_of(kla[0], klo[0])
            buf = tiles_ways.setdefault(t, bytearray())
            write_way(buf, cls, R.flags[w], R.mph[w], nref, kla, klo, kj)
            tiles_wcount[t] = tiles_wcount.get(t, 0) + 1
            if tiles_wcount[t] >= (1 << 17):
                raise SystemExit(f"Tile {t} has too many roads")
        if nm and cls <= 5:
            mid = len(kla) // 2
            key = (nm, kla[mid] // 2000, klo[mid] // 2000)  # one search hit per name per ~2 km
            if key not in street_seen:
                street_seen[key] = (kla[mid], klo[mid])
    print(f"  {raw} points -> {kept}", flush=True)

    # Places of interest go in their tiles too.
    tiles_pois = {}
    tiles_pcount = {}
    for name, la, lo, kind in P.items:
        t = tile_of(la, lo)
        buf = tiles_pois.setdefault(t, bytearray())
        varint(name_index(name), buf)
        varint(la, buf)
        varint(lo, buf)
        buf.append(kind)
        tiles_pcount[t] = tiles_pcount.get(t, 0) + 1

    # Nearest town for search context.
    towns = [p for p in PL.items if p[3] <= 2]
    grid = {}
    for i, (_, la, lo, _) in enumerate(towns):
        grid.setdefault((la // 20000, lo // 20000), []).append(i)

    def context(la, lo):
        best, bi = 30000.0 ** 2, -1
        gy, gx = la // 20000, lo // 20000
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for i in grid.get((gy + dy, gx + dx), ()):
                    d = (towns[i][1] - la) ** 2 + ((towns[i][2] - lo) * 0.87) ** 2
                    if d < best:
                        best, bi = d, i
        return name_index(towns[bi][0]) + 1 if bi >= 0 else 0

    print("Building search index...", flush=True)
    entries = []  # (key, name, kind, la, lo, ctx)

    def add_entry(name, kind, la, lo, ctx):
        n = name_index(name)
        low = name.lower()
        keys = {low}
        for m in re.finditer(r"[\s\-/(&]+(\w)", low):
            keys.add(low[m.start(1):])
        # Also without punctuation, so "heb" finds H-E-B and "bucees" finds Buc-ee's.
        keys |= {re.sub(r"[^\w\s]", "", k) for k in keys}
        keys.discard("")
        for k in keys:
            entries.append((k.encode("utf-8"), n, kind, la, lo, ctx))

    for name, la, lo, kind in PL.items:
        add_entry(name, kind, la, lo, context(la, lo) if kind >= 3 else 0)
    for name, la, lo, kind in P.items:
        add_entry(name, kind, la, lo, context(la, lo))
    for (name, _, _), (la, lo) in street_seen.items():
        add_entry(name, STREET_KIND, la, lo, context(la, lo))
    entries.sort(key=lambda e: e[0])
    print(f"  {len(entries)} search entries, {len(names)} names", flush=True)

    # Assemble.
    names_blob = bytearray()
    names_index = bytearray()
    for s in names:
        names_index += struct.pack(">i", len(names_blob))
        b = s.encode("utf-8")
        varint(len(b), names_blob)
        names_blob += b

    major_sec = bytearray()
    varint(major_count, major_sec)
    major_sec += major

    tile_index = bytearray()
    tile_data = bytearray()
    for t in range(COLS * ROWS):
        if t not in tiles_ways and t not in tiles_pois and t not in crossings:
            tile_index += struct.pack(">ii", 0, 0)
            continue
        start = len(tile_data)
        varint(tiles_wcount.get(t, 0), tile_data)
        tile_data += tiles_ways.get(t, b"")
        varint(tiles_pcount.get(t, 0), tile_data)
        tile_data += tiles_pois.get(t, b"")
        cross = sorted({(int(jid_of[np.searchsorted(uniq, r)]), o) for r, o in crossings.get(t, ())})
        varint(len(cross), tile_data)
        for j, o in cross:
            varint(j, tile_data)
            varint(o, tile_data)
        tile_index += struct.pack(">ii", start, len(tile_data) - start)

    search_index = bytearray()
    search_blob = bytearray()
    for key, n, kind, la, lo, ctx in entries:
        search_index += struct.pack(">i", len(search_blob))
        varint(len(key), search_blob)
        search_blob += key
        varint(n, search_blob)
        search_blob.append(kind)
        varint(la, search_blob)
        varint(lo, search_blob)
        varint(ctx, search_blob)

    print("Writing buildings...", flush=True)
    bld_index, bld_data, bstats = write_buildings(B)
    del B

    head = bytearray(b"KLM5")
    an = AREA_NAME.encode("utf-8")
    head += struct.pack(">H", len(an)) + an
    head += struct.pack(">ddddd", MIN_LAT, MIN_LON, MAX_LAT, MAX_LON, TILE_DEG)
    head += struct.pack(">iiiiii", COLS, ROWS, junction_count, len(names), len(entries), bstats[0])
    header_len = len(head) + 9 * 8
    sections = [names_index, names_blob, major_sec, tile_index, tile_data, search_index, search_blob,
                bld_index, bld_data]
    offs, pos = [], header_len
    for sec in sections:
        offs.append(pos)
        pos += len(sec)
    head += struct.pack(">9q", *offs)
    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(head)
        for sec in sections:
            f.write(sec)
    with_limit = sum(1 for m in R.mph if m)
    print(f"{AREA_NAME}: {len(pieces)} road pieces ({with_limit} ways with speed limits), "
          f"{junction_count} junctions, {len(names)} names, {len(P.items)} places of interest, "
          f"{len(PL.items)} towns, major {len(major_sec) / 1e6:.1f} MB, tiles {len(tile_data) / 1e6:.1f} MB, "
          f"search {len(search_blob) / 1e6:.1f} MB, buildings {len(bld_data) / 1e6:.1f} MB, "
          f"total {os.path.getsize(out_path) / 1e6:.1f} MB")
    by_class = [0] * 8
    for c in R.cls:
        by_class[c] += 1
    print(f"Roads by class (motorway .. track): {by_class}")
    biggest_road_tile = max((len(b) for b in tiles_ways.values()), default=0)
    print(f"Biggest road tile {biggest_road_tile / 1e6:.2f} MB; biggest building tile {bstats[1]} buildings, "
          f"{bstats[3]} points, {bstats[2] / 1e6:.2f} MB on disk, about {(bstats[3] * 4 + bstats[1] * 4) / 1e6:.1f} MB in the app")


if __name__ == "__main__":
    main(*sys.argv[1:6])
