#!/usr/bin/env python3
"""Builds the small offline road map bundled in Kudari Lite.

Input: GeoJSON-sequence files of OpenStreetMap roads, made in CI with osmium from the Geofabrik
Texas extract (see .github/workflows/build-lite.yml):
  - state.geojsonseq  major roads for all of Texas (motorway, trunk, primary, secondary)
  - city.geojsonseq   every street in the detail area (tertiary, residential, unclassified, living_street)

    python3 lite/tools/build_map.py state.geojsonseq city.geojsonseq lite/src/main/assets/map.klm

Map data (c) OpenStreetMap contributors, ODbL. The app shows that credit on the map.

File format (big-endian):
  4 bytes  magic 'KLM2'
  utf      area name (ushort length + UTF-8)
  double   minLat, minLon, maxLat, maxLon
  double   detail minLat, minLon, maxLat, maxLon (where every street is included)
  int      wayCount
  ways, sorted by class (most minor first, so major roads draw on top):
    byte     class (0 motorway, 1 trunk, 2 primary, 3 secondary, 4 tertiary, 5 residential)
    varint   pointCount
    points   lat, lon in units of 1e-5 degrees above minLat / minLon:
             first point as varints, the rest as zigzag varint deltas
"""
import json
import math
import os
import struct
import sys

AREA_NAME = "Texas (all streets in Austin)"
# Texas bounding box.
MIN_LAT, MIN_LON, MAX_LAT, MAX_LON = 25.80, -106.70, 36.55, -93.45
# Austin plus nearby suburbs: every street here. Keep in sync with the workflow's osmium extract.
DETAIL = (30.05, -98.05, 30.65, -97.45)
Q = 1e-5  # about 1 m

CLASSES = {
    "motorway": 0, "motorway_link": 0,
    "trunk": 1, "trunk_link": 1,
    "primary": 2, "primary_link": 2,
    "secondary": 3, "secondary_link": 3,
    "tertiary": 4, "tertiary_link": 4,
    "residential": 5, "unclassified": 5, "living_street": 5,
}
# Douglas-Peucker tolerance in metres. Statewide roads are simplified harder than city streets.
TOL_STATE = [6.0, 6.0, 8.0, 10.0, 4.0, 4.0]
TOL_CITY = [2.0, 2.0, 2.5, 2.5, 3.0, 4.0]


def in_detail(lat, lon):
    return DETAIL[0] <= lat <= DETAIL[2] and DETAIL[1] <= lon <= DETAIL[3]


def simplify(pts, tol):
    """Douglas-Peucker on (x, y) metres. Returns indices to keep."""
    n = len(pts)
    if n <= 2:
        return list(range(n))
    keep = [False] * n
    keep[0] = keep[-1] = True
    stack = [(0, n - 1)]
    t2 = tol * tol
    while stack:
        a, b = stack.pop()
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


def read_lines(path):
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip().lstrip("\x1e")
            if not line:
                continue
            feat = json.loads(line)
            geom = feat.get("geometry") or {}
            hw = (feat.get("properties") or {}).get("highway")
            cls = CLASSES.get(hw)
            if cls is None:
                continue
            if geom.get("type") == "LineString":
                yield cls, geom["coordinates"]
            elif geom.get("type") == "MultiLineString":
                for c in geom["coordinates"]:
                    yield cls, c


def varint(v, out):
    while v >= 0x80:
        out.append((v & 0x7F) | 0x80)
        v >>= 7
    out.append(v)


def zigzag(v):
    return (v << 1) ^ (v >> 63)


def main(state_path, city_path, out_path):
    ways = []
    raw = 0
    for path, tol, is_city in ((state_path, TOL_STATE, False), (city_path, TOL_CITY, True)):
        for cls, coords in read_lines(path):
            # City file carries minor streets only; the state file carries the major roads everywhere.
            if is_city and cls < 4:
                continue
            if not is_city and cls >= 4:
                continue
            raw += len(coords)
            q = []
            for lon, lat in ((c[0], c[1]) for c in coords):
                if is_city and not in_detail(lat, lon):
                    continue
                la = min(max(lat, MIN_LAT), MAX_LAT)
                lo = min(max(lon, MIN_LON), MAX_LON)
                p = (round((la - MIN_LAT) / Q), round((lo - MIN_LON) / Q))
                if not q or q[-1] != p:
                    q.append(p)
            if len(q) < 2:
                continue
            lat0 = MIN_LAT + q[0][0] * Q
            m_lon = 111320.0 * math.cos(math.radians(lat0))
            xy = [(p[1] * Q * m_lon, p[0] * Q * 111320.0) for p in q]
            ways.append((cls, [q[i] for i in simplify(xy, tol[cls])]))

    ways.sort(key=lambda w: -w[0])  # minor first
    kept = sum(len(w[1]) for w in ways)

    body = bytearray()
    for cls, pts in ways:
        body.append(cls)
        varint(len(pts), body)
        pla, plo = pts[0]
        varint(pla, body)
        varint(plo, body)
        for la, lo in pts[1:]:
            varint(zigzag(la - pla), body)
            varint(zigzag(lo - plo), body)
            pla, plo = la, lo

    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(b"KLM2")
        name = AREA_NAME.encode("utf-8")
        f.write(struct.pack(">H", len(name)) + name)
        f.write(struct.pack(">dddd", MIN_LAT, MIN_LON, MAX_LAT, MAX_LON))
        f.write(struct.pack(">dddd", *DETAIL))
        f.write(struct.pack(">i", len(ways)))
        f.write(body)

    per_class = [0] * 6
    for cls, pts in ways:
        per_class[cls] += len(pts)
    print(f"{AREA_NAME}: {len(ways)} roads, {raw} points -> {kept} after simplifying "
          f"(by class {per_class}), {os.path.getsize(out_path) / 1e6:.2f} MB")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3])
