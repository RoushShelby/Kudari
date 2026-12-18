#!/usr/bin/env python3
"""Builds the offline map + routing data bundled in Kudari Lite.

Inputs are OpenStreetMap .pbf files made in CI with osmium from the Geofabrik Texas extract
(see .github/workflows/build-lite.yml):
  state.osm.pbf   major roads for all of Texas (motorway, trunk, primary, secondary)
  city.osm.pbf    every street in the detail area (tertiary, residential, unclassified, living_street)
  places.osm.pbf  place nodes (towns statewide, neighbourhoods in the detail area)

    pip install osmium
    python3 lite/tools/build_map.py state.osm.pbf city.osm.pbf places.osm.pbf lite/src/main/assets/map.klm

Map data (c) OpenStreetMap contributors, ODbL. The app shows that credit on the map.

File format (big-endian header, then varints):
  4 bytes  magic 'KLM3'
  utf      area name (ushort length + UTF-8)
  double   minLat, minLon, maxLat, maxLon
  double   detail minLat, minLon, maxLat, maxLon (where every street is included)
  varint   nameCount, then each name: varint byteLength + UTF-8
  varint   placeCount, then each place: varint nameIndex, varint lat, varint lon, byte kind
  varint   junctionCount
  varint   wayCount, ways sorted by class (most minor first, so major roads draw on top):
    byte     class (0 motorway, 1 trunk, 2 primary, 3 secondary, 4 tertiary, 5 residential)
    byte     flags (1 = one way forward, 2 = one way backward)
    byte     speed limit in mph (0 = unknown)
    varint   nameIndex + 1 (0 = no name)
    varint   pointCount
    points   lat, lon in 1e-5 degrees above minLat / minLon (first absolute, then zigzag deltas),
             each followed by varint junctionId + 1 (0 = not a junction)
A junction is a point shared by two or more ways, or a way's end: the routing graph's nodes.
"""
import math
import os
import re
import struct
import sys

import osmium

AREA_NAME = "Texas (all streets in Austin)"
MIN_LAT, MIN_LON, MAX_LAT, MAX_LON = 25.80, -106.70, 36.55, -93.45
# Keep in sync with the workflow's osmium extract.
DETAIL = (30.05, -98.05, 30.65, -97.45)
Q = 1e-5

CLASSES = {
    "motorway": 0, "motorway_link": 0,
    "trunk": 1, "trunk_link": 1,
    "primary": 2, "primary_link": 2,
    "secondary": 3, "secondary_link": 3,
    "tertiary": 4, "tertiary_link": 4,
    "residential": 5, "unclassified": 5, "living_street": 5,
}
TOL_STATE = [6.0, 6.0, 8.0, 10.0, 4.0, 4.0]
TOL_CITY = [2.0, 2.0, 2.5, 2.5, 3.0, 4.0]
PLACE_KIND = {"city": 0, "town": 1, "village": 2, "suburb": 3, "neighbourhood": 4}


def parse_mph(v):
    if not v:
        return 0
    v = v.strip().lower()
    m = re.match(r"^(\d+(?:\.\d+)?)\s*(mph|km/h|kmh|kph)?$", v)
    if not m:
        return 0
    n = float(m.group(1))
    if m.group(2) == "mph":
        mph = n
    else:
        # A bare number means km/h in OSM, but in the US it is almost always a mistake for mph.
        mph = n if m.group(2) is None and n <= 85 and n % 5 == 0 else n / 1.609344
    mph = int(round(mph))
    return mph if 5 <= mph <= 100 else 0


class Roads(osmium.SimpleHandler):
    def __init__(self, keep_major):
        super().__init__()
        self.keep_major = keep_major
        self.ways = []

    def way(self, w):
        hw = w.tags.get("highway")
        cls = CLASSES.get(hw)
        if cls is None or (cls < 4) != self.keep_major:
            return
        refs, pts = [], []
        for n in w.nodes:
            if not n.location.valid():
                continue
            refs.append(n.ref)
            pts.append((n.location.lat, n.location.lon))
        if len(refs) < 2:
            return
        oneway = w.tags.get("oneway", "")
        flags = 0
        if oneway in ("yes", "true", "1") or hw in ("motorway", "motorway_link") or w.tags.get("junction") == "roundabout":
            flags = 1
        if oneway == "-1":
            flags = 2
        if oneway == "no":
            flags = 0
        name = w.tags.get("name", "")
        ref = w.tags.get("ref", "")
        if cls <= 1 and ref:
            name = ref.split(";")[0] + (f" ({name})" if name and cls == 1 else "")
        elif not name and ref:
            name = ref.split(";")[0]
        self.ways.append((cls, flags, parse_mph(w.tags.get("maxspeed")), name, refs, pts))


class Places(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.places = []

    def node(self, n):
        kind = PLACE_KIND.get(n.tags.get("place"))
        name = n.tags.get("name")
        if kind is None or not name:
            return
        lat, lon = n.location.lat, n.location.lon
        if kind >= 3 and not (DETAIL[0] <= lat <= DETAIL[2] and DETAIL[1] <= lon <= DETAIL[3]):
            return
        if MIN_LAT <= lat <= MAX_LAT and MIN_LON <= lon <= MAX_LON:
            self.places.append((name, lat, lon, kind))


def simplify(pts, tol, fixed):
    """Douglas-Peucker on (x, y) metres, always keeping indices in `fixed`. Returns kept indices."""
    n = len(pts)
    keep = [False] * n
    for i in fixed:
        keep[i] = True
    keep[0] = keep[-1] = True
    anchors = [i for i in range(n) if keep[i]]
    t2 = tol * tol
    for s in range(len(anchors) - 1):
        stack = [(anchors[s], anchors[s + 1])]
        while stack:
            a, b = stack.pop()
            if b - a < 2:
                continue
            ax, ay = pts[a]
            bx, by = pts[b]
            dx, dy = bx - ax, by - ay
            seg = dx * dx + dy * dy
            best, idx = -1.0, -1
            for i in range(a + 1, b):
                px, py = pts[i]
                if seg == 0:
                    d = (px - ax) ** 2 + (py - ay) ** 2
                else:
                    t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / seg))
                    d = (px - ax - t * dx) ** 2 + (py - ay - t * dy) ** 2
                if d > best:
                    best, idx = d, i
            if best > t2:
                keep[idx] = True
                stack.append((a, idx))
                stack.append((idx, b))
    return [i for i in range(n) if keep[i]]


def varint(v, out):
    assert v >= 0
    while v >= 0x80:
        out.append((v & 0x7F) | 0x80)
        v >>= 7
    out.append(v)


def zigzag(v):
    return (v << 1) ^ (v >> 63)


def quant(lat, lon):
    la = min(max(lat, MIN_LAT), MAX_LAT)
    lo = min(max(lon, MIN_LON), MAX_LON)
    return round((la - MIN_LAT) / Q), round((lo - MIN_LON) / Q)


def main(state_path, city_path, places_path, out_path):
    major = Roads(True)
    major.apply_file(state_path, locations=True)
    minor = Roads(False)
    minor.apply_file(city_path, locations=True)
    places_h = Places()
    places_h.apply_file(places_path)
    ways = [(w, TOL_STATE) for w in major.ways] + [(w, TOL_CITY) for w in minor.ways]

    # A junction is any node used by 2+ ways, used twice in one way, or at a way's end.
    use = {}
    for (cls, flags, mph, name, refs, pts), _ in ways:
        for r in refs:
            use[r] = use.get(r, 0) + 1
        use[refs[0]] = use.get(refs[0], 0) + 1
        use[refs[-1]] = use.get(refs[-1], 0) + 1
    junction_id = {}

    names, name_idx = [], {}

    def name_index(s):
        if not s:
            return 0
        if s not in name_idx:
            name_idx[s] = len(names)
            names.append(s)
        return name_idx[s] + 1

    out_ways = []
    raw = kept = 0
    for (cls, flags, mph, name, refs, pts), tol in ways:
        raw += len(pts)
        fixed = [i for i, r in enumerate(refs) if use[r] >= 2]
        lat0 = pts[0][0]
        m_lon = 111320.0 * math.cos(math.radians(lat0))
        xy = [(lon * m_lon, lat * 111320.0) for lat, lon in pts]
        idx = simplify(xy, tol[cls], fixed)
        seq = []
        for i in idx:
            r = refs[i]
            j = 0
            if use[r] >= 2:
                if r not in junction_id:
                    junction_id[r] = len(junction_id)
                j = junction_id[r] + 1
            q = quant(*pts[i])
            if seq and seq[-1][0] == q and (j == 0 or seq[-1][1] == j):
                continue
            seq.append((q, j))
        if len(seq) < 2:
            continue
        kept += len(seq)
        out_ways.append((cls, flags, mph, name_index(name), seq))

    out_ways.sort(key=lambda w: -w[0])  # minor first

    places = sorted(places_h.places, key=lambda p: (p[3], p[0]))
    # Place names join the name table, which is written first.
    for name, lat, lon, kind in places:
        name_index(name)
    body = bytearray()
    varint(len(names), body)
    for s in names:
        b = s.encode("utf-8")
        varint(len(b), body)
        body += b
    varint(len(places), body)
    for name, lat, lon, kind in places:
        la, lo = quant(lat, lon)
        varint(name_index(name) - 1, body)
        varint(la, body)
        varint(lo, body)
        body.append(kind)

    varint(len(junction_id), body)
    varint(len(out_ways), body)
    for cls, flags, mph, nidx, seq in out_ways:
        body.append(cls)
        body.append(flags)
        body.append(mph)
        varint(nidx, body)
        varint(len(seq), body)
        (pla, plo), j = seq[0]
        varint(pla, body)
        varint(plo, body)
        varint(j, body)
        for (la, lo), j in seq[1:]:
            varint(zigzag(la - pla), body)
            varint(zigzag(lo - plo), body)
            varint(j, body)
            pla, plo = la, lo

    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(b"KLM3")
        an = AREA_NAME.encode("utf-8")
        f.write(struct.pack(">H", len(an)) + an)
        f.write(struct.pack(">dddd", MIN_LAT, MIN_LON, MAX_LAT, MAX_LON))
        f.write(struct.pack(">dddd", *DETAIL))
        f.write(body)

    with_limit = sum(1 for w in out_ways if w[2])
    print(f"{AREA_NAME}: {len(out_ways)} roads ({with_limit} with speed limits), {raw} points -> {kept}, "
          f"{len(junction_id)} junctions, {len(names)} names, {len(places)} places, "
          f"{os.path.getsize(out_path) / 1e6:.2f} MB")


if __name__ == "__main__":
    main(*sys.argv[1:5])
