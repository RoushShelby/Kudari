package com.kudari.lite;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Offline road map and routing graph read from assets/map.klm (written by lite/tools/build_map.py).
 * Coordinates are projected to Web Mercator metres, relative to the map's north-west corner,
 * with y growing south, so the view can draw them with a plain scale and offset.
 * Mercator metres are stretched by 1/cos(latitude); {@link #wayCos} turns them into real metres.
 */
final class MapData {
  static final int CLASSES = 6;
  static final int ONEWAY_FWD = 1, ONEWAY_BACK = 2;
  private static final double R = 6378137.0;
  private static final double Q = 1e-5;
  // Speeds used for routing when a road has no posted limit, mph by class.
  static final int[] DEFAULT_MPH = {65, 55, 45, 40, 35, 25};

  String name;
  double minLat, minLon, maxLat, maxLon;
  double dMinLat, dMinLon, dMaxLat, dMaxLon;

  String[] names;
  // Places (towns, neighbourhoods) for search.
  int placeCount;
  int[] placeName;
  float[] placeX, placeY;
  byte[] placeKind;

  int wayCount;
  byte[] wayClass, wayFlags;
  byte[] waySpeed;     // mph, 0 = unknown
  int[] wayName;       // index into names, -1 = none
  float[][] wayPts;    // x0, y0, x1, y1, ...
  int[][] wayJunc;     // per point: junction id, or -1
  float[] wayBox;      // minX, minY, maxX, maxY per way
  float[] wayCos;      // real metres per Mercator metre along this way

  // Routing graph nodes: junctions, and where each sits on which ways.
  int junctionCount;
  float[] junX, junY;
  int[] occStart;      // occurrences of junction j are occStart[j] .. occStart[j+1]-1
  int[] occWay, occPt;

  // Grid index: for each cell, the ways that pass through it.
  float cellSize;
  int gridW, gridH;
  int[][] cells;

  private double originX, originY;

  double projX(double lon) {
    return R * Math.toRadians(lon) - originX;
  }

  double projY(double lat) {
    return originY - R * Math.log(Math.tan(Math.PI / 4 + Math.toRadians(lat) / 2));
  }

  double lonOf(double x) {
    return Math.toDegrees((x + originX) / R);
  }

  double latOf(double y) {
    return Math.toDegrees(2 * Math.atan(Math.exp((originY - y) / R)) - Math.PI / 2);
  }

  float width() {
    return (float) projX(maxLon);
  }

  float height() {
    return (float) projY(minLat);
  }

  boolean contains(double lat, double lon) {
    return lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon;
  }

  boolean inDetail(double lat, double lon) {
    return lat >= dMinLat && lat <= dMaxLat && lon >= dMinLon && lon <= dMaxLon;
  }

  String wayLabel(int way) {
    int n = wayName[way];
    return n >= 0 ? names[n] : null;
  }

  /** Speed used for routing on a way, metres per second. */
  float wayMps(int way) {
    int mph = waySpeed[way] & 0xFF;
    if (mph == 0) mph = DEFAULT_MPH[wayClass[way]];
    return mph * 0.44704f;
  }

  // ---------- Lookups ----------

  /** Result of a nearest-road search. */
  static final class Snap {
    int way = -1;
    int seg;          // segment index: between point seg and seg+1
    float t;          // 0..1 along that segment
    float x, y;       // snapped point
    float distM;      // real metres from the query point
  }

  /**
   * Nearest road to (x, y) within maxM real metres, of class minClass or more major. When
   * headingDeg >= 0, roads pointing another way score worse, so a fix between two parallel roads
   * picks the one you drive along.
   */
  Snap nearestRoad(float x, float y, float maxM, float headingDeg, int minClass) {
    Snap best = new Snap();
    float bestScore = Float.MAX_VALUE;
    float cos = (float) Math.cos(Math.toRadians(latOf(y)));
    float maxMerc = maxM / cos;
    int gx0 = clamp((int) ((x - maxMerc) / cellSize), gridW), gx1 = clamp((int) ((x + maxMerc) / cellSize), gridW);
    int gy0 = clamp((int) ((y - maxMerc) / cellSize), gridH), gy1 = clamp((int) ((y + maxMerc) / cellSize), gridH);
    for (int gy = gy0; gy <= gy1; gy++) {
      for (int gx = gx0; gx <= gx1; gx++) {
        int[] ws = cells[gy * gridW + gx];
        for (int wi = 0; wi < ws.length; wi++) {
          int w = ws[wi];
          if (wayClass[w] > minClass) continue;
          int b = w * 4;
          if (wayBox[b] > x + maxMerc || wayBox[b + 2] < x - maxMerc || wayBox[b + 1] > y + maxMerc || wayBox[b + 3] < y - maxMerc) continue;
          float[] p = wayPts[w];
          for (int i = 0; i + 3 < p.length; i += 2) {
            float ax = p[i], ay = p[i + 1], dx = p[i + 2] - ax, dy = p[i + 3] - ay;
            float len2 = dx * dx + dy * dy;
            float t = len2 == 0 ? 0 : ((x - ax) * dx + (y - ay) * dy) / len2;
            if (t < 0) t = 0;
            else if (t > 1) t = 1;
            float sx = ax + t * dx, sy = ay + t * dy;
            float d = (float) Math.hypot(x - sx, y - sy) * cos;
            if (d > maxM) continue;
            float score = d;
            if (headingDeg >= 0 && len2 > 0) {
              float diff = angleDiff(headingDeg, bearing(dx, dy));
              if ((wayFlags[w] & (ONEWAY_FWD | ONEWAY_BACK)) == 0) diff = Math.min(diff, 180 - diff);
              else if ((wayFlags[w] & ONEWAY_BACK) != 0) diff = 180 - diff;
              score += diff * 0.25f;
            }
            if (score < bestScore) {
              bestScore = score;
              best.way = w;
              best.seg = i / 2;
              best.t = t;
              best.x = sx;
              best.y = sy;
              best.distM = d;
            }
          }
        }
      }
    }
    return best.way >= 0 ? best : null;
  }

  /** Compass bearing in degrees of a projected direction (y grows south). */
  static float bearing(float dx, float dy) {
    float deg = (float) Math.toDegrees(Math.atan2(dx, -dy));
    return deg < 0 ? deg + 360 : deg;
  }

  static float angleDiff(float a, float b) {
    float d = Math.abs(a - b) % 360;
    return d > 180 ? 360 - d : d;
  }

  // ---------- Loading ----------

  static MapData load(InputStream in) throws IOException {
    byte[] b = readAll(in);
    if (b.length < 4 || b[0] != 'K' || b[1] != 'L' || b[2] != 'M' || b[3] != '3') throw new IOException("Not a map file");
    Reader r = new Reader(b);
    r.pos = 4;
    MapData m = new MapData();
    int nameLen = r.u16();
    m.name = new String(b, r.pos, nameLen, "UTF-8");
    r.pos += nameLen;
    m.minLat = r.f64();
    m.minLon = r.f64();
    m.maxLat = r.f64();
    m.maxLon = r.f64();
    m.dMinLat = r.f64();
    m.dMinLon = r.f64();
    m.dMaxLat = r.f64();
    m.dMaxLon = r.f64();
    m.originX = R * Math.toRadians(m.minLon);
    m.originY = R * Math.log(Math.tan(Math.PI / 4 + Math.toRadians(m.maxLat) / 2));

    int nn = r.varint();
    m.names = new String[nn];
    for (int i = 0; i < nn; i++) {
      int len = r.varint();
      m.names[i] = new String(b, r.pos, len, "UTF-8");
      r.pos += len;
    }

    int pc = r.varint();
    m.placeCount = pc;
    m.placeName = new int[pc];
    m.placeX = new float[pc];
    m.placeY = new float[pc];
    m.placeKind = new byte[pc];
    for (int i = 0; i < pc; i++) {
      m.placeName[i] = r.varint();
      int la = r.varint(), lo = r.varint();
      m.placeY[i] = (float) m.projY(m.minLat + la * Q);
      m.placeX[i] = (float) m.projX(m.minLon + lo * Q);
      m.placeKind[i] = b[r.pos++];
    }

    int jc = r.varint();
    m.junctionCount = jc;
    m.junX = new float[jc];
    m.junY = new float[jc];
    int[] occCount = new int[jc];

    int n = r.varint();
    m.wayCount = n;
    m.wayClass = new byte[n];
    m.wayFlags = new byte[n];
    m.waySpeed = new byte[n];
    m.wayName = new int[n];
    m.wayPts = new float[n][];
    m.wayJunc = new int[n][];
    m.wayBox = new float[n * 4];
    m.wayCos = new float[n];

    for (int w = 0; w < n; w++) {
      m.wayClass[w] = b[r.pos++];
      m.wayFlags[w] = b[r.pos++];
      m.waySpeed[w] = b[r.pos++];
      m.wayName[w] = r.varint() - 1;
      int count = r.varint();
      float[] pts = new float[count * 2];
      int[] junc = new int[count];
      int la = 0, lo = 0;
      float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
      for (int i = 0; i < count; i++) {
        if (i == 0) {
          la = r.varint();
          lo = r.varint();
        } else {
          la += r.zigzag();
          lo += r.zigzag();
        }
        int j = r.varint() - 1;
        float x = (float) m.projX(m.minLon + lo * Q);
        float y = (float) m.projY(m.minLat + la * Q);
        pts[i * 2] = x;
        pts[i * 2 + 1] = y;
        junc[i] = j;
        if (j >= 0) {
          m.junX[j] = x;
          m.junY[j] = y;
          occCount[j]++;
        }
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
      m.wayPts[w] = pts;
      m.wayJunc[w] = junc;
      m.wayBox[w * 4] = minX;
      m.wayBox[w * 4 + 1] = minY;
      m.wayBox[w * 4 + 2] = maxX;
      m.wayBox[w * 4 + 3] = maxY;
      m.wayCos[w] = (float) Math.cos(Math.toRadians(m.latOf((minY + maxY) / 2)));
    }

    // Junction occurrences, CSR.
    m.occStart = new int[jc + 1];
    for (int j = 0; j < jc; j++) m.occStart[j + 1] = m.occStart[j] + occCount[j];
    int total = m.occStart[jc];
    m.occWay = new int[total];
    m.occPt = new int[total];
    int[] fill = occCount; // reuse as fill counters
    java.util.Arrays.fill(fill, 0);
    for (int w = 0; w < n; w++) {
      int[] junc = m.wayJunc[w];
      for (int i = 0; i < junc.length; i++) {
        int j = junc[i];
        if (j < 0) continue;
        int k = m.occStart[j] + fill[j]++;
        m.occWay[k] = w;
        m.occPt[k] = i;
      }
    }
    m.buildGrid();
    return m;
  }

  private void buildGrid() {
    cellSize = 4000f; // 4 km
    gridW = Math.max(1, (int) Math.ceil(width() / cellSize));
    gridH = Math.max(1, (int) Math.ceil(height() / cellSize));
    int[] counts = new int[gridW * gridH];
    for (int pass = 0; pass < 2; pass++) {
      if (pass == 1) {
        cells = new int[gridW * gridH][];
        for (int c = 0; c < counts.length; c++) {
          cells[c] = counts[c] == 0 ? EMPTY : new int[counts[c]];
          counts[c] = 0;
        }
      }
      for (int w = 0; w < wayCount; w++) {
        int x0 = clamp((int) (wayBox[w * 4] / cellSize), gridW);
        int y0 = clamp((int) (wayBox[w * 4 + 1] / cellSize), gridH);
        int x1 = clamp((int) (wayBox[w * 4 + 2] / cellSize), gridW);
        int y1 = clamp((int) (wayBox[w * 4 + 3] / cellSize), gridH);
        for (int gy = y0; gy <= y1; gy++) {
          for (int gx = x0; gx <= x1; gx++) {
            int c = gy * gridW + gx;
            if (pass == 1) cells[c][counts[c]] = w;
            counts[c]++;
          }
        }
      }
    }
  }

  private static final int[] EMPTY = new int[0];

  static int clamp(int v, int n) {
    return v < 0 ? 0 : (v >= n ? n - 1 : v);
  }

  private static byte[] readAll(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
    byte[] buf = new byte[64 * 1024];
    int k;
    while ((k = in.read(buf)) > 0) out.write(buf, 0, k);
    in.close();
    return out.toByteArray();
  }

  private static final class Reader {
    final byte[] b;
    int pos;

    Reader(byte[] b) {
      this.b = b;
    }

    int u16() {
      int v = ((b[pos] & 0xFF) << 8) | (b[pos + 1] & 0xFF);
      pos += 2;
      return v;
    }

    int s32() {
      int v = ((b[pos] & 0xFF) << 24) | ((b[pos + 1] & 0xFF) << 16) | ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
      pos += 4;
      return v;
    }

    double f64() {
      long hi = s32() & 0xFFFFFFFFL;
      long lo = s32() & 0xFFFFFFFFL;
      return Double.longBitsToDouble((hi << 32) | lo);
    }

    int varint() {
      int v = 0, shift = 0;
      while (true) {
        int c = b[pos++] & 0xFF;
        v |= (c & 0x7F) << shift;
        if (c < 0x80) return v;
        shift += 7;
      }
    }

    int zigzag() {
      int v = varint();
      return (v >>> 1) ^ -(v & 1);
    }
  }
}
