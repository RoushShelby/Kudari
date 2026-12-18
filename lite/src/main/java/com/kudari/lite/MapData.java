package com.kudari.lite;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * Offline map of Texas read from assets/map.klm (written by lite/tools/build_map.py).
 *
 * Major roads are loaded at start. Minor roads and places of interest live in 0.1 degree tiles that
 * are read on demand and kept in a small cache; names and the search index are read on demand too,
 * so the app fits an old phone's memory.
 *
 * Coordinates are projected to Web Mercator metres from the map's north-west corner, y growing
 * south. Mercator metres are stretched by 1/cos(latitude); {@link #cos(int)} gives real metres.
 *
 * A road is named by a "way ref": a major road's index (0 or more), or for a tile road
 * -(tileId << 17 | index) - 1.
 */
final class MapData {
  interface Source {
    void read(long pos, byte[] dst, int len) throws IOException;
  }

  interface TileListener {
    void onTileLoaded();
  }

  static final int CLASSES = 7;
  static final int MAJOR_MAX_CLASS = 3;
  static final int ONEWAY_FWD = 1, ONEWAY_BACK = 2;
  static final int KIND_STREET = 9;
  private static final double R = 6378137.0;
  private static final double Q = 1e-5;
  private static final int MAX_TILES = 40;
  // Speeds used for routing when a road has no posted limit, mph by class.
  static final int[] DEFAULT_MPH = {65, 55, 45, 40, 35, 25, 10};

  /** Labels for place kinds (index = kind). Keep in sync with build_map.py. */
  static final String[] KIND_LABELS = {
      "city", "town", "village", "hamlet", "area", "neighborhood", "", "", "", "street",
      "gas", "EV charging", "restaurant", "fast food", "cafe", "bar", "grocery", "convenience",
      "store", "hardware", "pharmacy", "hospital", "police", "fire station", "bank", "post office",
      "hotel", "attraction", "park", "school", "worship", "parking", "car service", "cinema",
      "airport", "library"};

  private final Source src;
  String name;
  double minLat, minLon, maxLat, maxLon, tileDeg;
  int cols, rows, junctionCount, nameCount, searchCount;
  private long namesIndexOff, namesBlobOff, majorOff, tileIndexOff, tileDataOff, searchIndexOff, searchBlobOff;
  private int[] tileOff, tileLen;
  private double originX, originY;

  // Major roads (in memory).
  int wayCount;
  byte[] wayClass, wayFlags, waySpeed;
  int[] wayName;       // name index, -1 = none
  float[][] wayPts;    // x0, y0, x1, y1, ...
  int[][] wayJunc;     // per point: junction id, or -1
  float[] wayBox;      // minX, minY, maxX, maxY per way
  float[] wayCos;
  private int[] occJ, occWay, occPt; // junction occurrences on major roads, sorted by junction

  // Grid index over major roads.
  float cellSize;
  int gridW, gridH;
  int[][] cells;

  private MapData(Source src) {
    this.src = src;
  }

  // ---------- Projection ----------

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

  float cosAt(float y) {
    return (float) Math.cos(Math.toRadians(latOf(y)));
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

  // ---------- Way refs ----------

  static boolean isMajor(int ref) {
    return ref >= 0;
  }

  static int tileRef(int tileId, int local) {
    return -((tileId << 17) | local) - 1;
  }

  private Tile tileFor(int ref) {
    return tile((-ref - 1) >>> 17);
  }

  private static int localOf(int ref) {
    return (-ref - 1) & 0x1FFFF;
  }

  float[] pts(int ref) {
    return ref >= 0 ? wayPts[ref] : tileFor(ref).pts[localOf(ref)];
  }

  int[] junc(int ref) {
    return ref >= 0 ? wayJunc[ref] : tileFor(ref).junc[localOf(ref)];
  }

  int cls(int ref) {
    return ref >= 0 ? wayClass[ref] : tileFor(ref).cls[localOf(ref)];
  }

  int flags(int ref) {
    return ref >= 0 ? wayFlags[ref] : tileFor(ref).flags[localOf(ref)];
  }

  int mph(int ref) {
    return (ref >= 0 ? waySpeed[ref] : tileFor(ref).speed[localOf(ref)]) & 0xFF;
  }

  float cos(int ref) {
    return ref >= 0 ? wayCos[ref] : tileFor(ref).cos;
  }

  String label(int ref) {
    int n = ref >= 0 ? wayName[ref] : tileFor(ref).name[localOf(ref)];
    return n >= 0 ? name(n) : null;
  }

  /** Speed used for routing on a road, metres per second. */
  float mps(int ref) {
    int mph = mph(ref);
    if (mph == 0) mph = DEFAULT_MPH[cls(ref)];
    return mph * 0.44704f;
  }

  // ---------- Names ----------

  private final LinkedHashMap<Integer, String> nameCache = new LinkedHashMap<Integer, String>(256, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<Integer, String> e) {
      return size() > 3000;
    }
  };

  synchronized String name(int idx) {
    if (idx < 0 || idx >= nameCount) return null;
    String s = nameCache.get(idx);
    if (s != null) return s;
    try {
      byte[] b = new byte[4];
      src.read(namesIndexOff + 4L * idx, b, 4);
      long pos = namesBlobOff + readInt(b, 0);
      byte[] head = new byte[5];
      src.read(pos, head, (int) Math.min(5, fileEnd - pos));
      Reader r = new Reader(head);
      int len = r.varint();
      byte[] str = new byte[len];
      src.read(pos + r.pos, str, len);
      s = new String(str, "UTF-8");
    } catch (IOException e) {
      s = "";
    }
    nameCache.put(idx, s);
    return s;
  }

  // ---------- Tiles ----------

  static final class Tile {
    int id;
    int wayCount;
    byte[] cls, flags, speed;
    int[] name;
    float[][] pts;
    int[][] junc;
    float[] box;
    float cos;
    int[] occJ, occWay, occPt;
    int poiCount;
    int[] poiName;
    float[] poiX, poiY;
    byte[] poiKind;
    static final Tile EMPTY = new Tile();

    static {
      EMPTY.cls = EMPTY.flags = EMPTY.speed = new byte[0];
      EMPTY.name = new int[0];
      EMPTY.pts = new float[0][];
      EMPTY.junc = new int[0][];
      EMPTY.box = new float[0];
      EMPTY.occJ = EMPTY.occWay = EMPTY.occPt = new int[0];
      EMPTY.poiName = new int[0];
      EMPTY.poiX = EMPTY.poiY = new float[0];
      EMPTY.poiKind = new byte[0];
      EMPTY.cos = 1;
    }
  }

  private final LinkedHashMap<Integer, Tile> tiles = new LinkedHashMap<Integer, Tile>(64, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<Integer, Tile> e) {
      return size() > MAX_TILES;
    }
  };

  int tileCol(double lon) {
    return MapData.clamp((int) Math.floor((lon - minLon) / tileDeg), cols);
  }

  int tileRow(double lat) {
    return MapData.clamp((int) Math.floor((lat - minLat) / tileDeg), rows);
  }

  int tileAt(float x, float y) {
    return tileRow(latOf(y)) * cols + tileCol(lonOf(x));
  }

  boolean tileHasData(int id) {
    return id >= 0 && id < tileLen.length && tileLen[id] > 0;
  }

  synchronized Tile tileIfLoaded(int id) {
    if (!tileHasData(id)) return Tile.EMPTY;
    return tiles.get(id);
  }

  /** Reads a tile now (call off the UI thread when possible). */
  Tile tile(int id) {
    if (!tileHasData(id)) return Tile.EMPTY;
    synchronized (this) {
      Tile t = tiles.get(id);
      if (t != null) return t;
    }
    Tile t;
    try {
      byte[] b = new byte[tileLen[id]];
      src.read(tileDataOff + (tileOff[id] & 0xFFFFFFFFL), b, b.length);
      t = parseTile(id, b);
    } catch (IOException e) {
      t = Tile.EMPTY;
    }
    synchronized (this) {
      Tile old = tiles.get(id);
      if (old != null) return old;
      tiles.put(id, t);
    }
    return t;
  }

  /** Tiles whose area is within radiusM real metres of (x, y). */
  int[] tilesAround(float x, float y, float radiusM) {
    double lat = latOf(y), lon = lonOf(x);
    double dLat = radiusM / 111320.0, dLon = radiusM / (111320.0 * Math.cos(Math.toRadians(lat)));
    int c0 = tileCol(lon - dLon), c1 = tileCol(lon + dLon), r0 = tileRow(lat - dLat), r1 = tileRow(lat + dLat);
    int[] out = new int[(c1 - c0 + 1) * (r1 - r0 + 1)];
    int k = 0;
    for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) out[k++] = r * cols + c;
    return out;
  }

  private final LinkedBlockingDeque<Integer> loadQueue = new LinkedBlockingDeque<Integer>();
  private final HashSet<Integer> queued = new HashSet<Integer>();
  private volatile TileListener tileListener;
  private Thread loader;

  void setTileListener(TileListener l) {
    tileListener = l;
  }

  /** Asks the background loader for a tile; the listener hears when it is ready. */
  void requestTile(int id) {
    if (!tileHasData(id)) return;
    synchronized (this) {
      if (tiles.containsKey(id) || queued.contains(id)) return;
      queued.add(id);
      if (loader == null) {
        loader = new Thread(new Runnable() {
          @Override public void run() {
            while (true) {
              try {
                int t = loadQueue.takeFirst();
                tile(t);
                synchronized (MapData.this) {
                  queued.remove(t);
                }
                TileListener l = tileListener;
                if (l != null) l.onTileLoaded();
              } catch (InterruptedException e) {
                return;
              }
            }
          }
        }, "tile-loader");
        loader.setDaemon(true);
        loader.start();
      }
    }
    loadQueue.addFirst(id); // newest first: the view the user is looking at now
  }

  private Tile parseTile(int id, byte[] b) {
    Reader r = new Reader(b);
    Tile t = new Tile();
    t.id = id;
    int n = r.varint();
    t.wayCount = n;
    t.cls = new byte[n];
    t.flags = new byte[n];
    t.speed = new byte[n];
    t.name = new int[n];
    t.pts = new float[n][];
    t.junc = new int[n][];
    t.box = new float[n * 4];
    int row = id / cols;
    t.cos = (float) Math.cos(Math.toRadians(minLat + (row + 0.5) * tileDeg));
    int jcount = readWays(r, n, t.cls, t.flags, t.speed, t.name, t.pts, t.junc, t.box, null);
    int[][] occ = buildOcc(t.junc, jcount);
    t.occJ = occ[0];
    t.occWay = occ[1];
    t.occPt = occ[2];
    int pc = r.varint();
    t.poiCount = pc;
    t.poiName = new int[pc];
    t.poiX = new float[pc];
    t.poiY = new float[pc];
    t.poiKind = new byte[pc];
    for (int i = 0; i < pc; i++) {
      t.poiName[i] = r.varint();
      int la = r.varint(), lo = r.varint();
      t.poiY[i] = (float) projY(minLat + la * Q);
      t.poiX[i] = (float) projX(minLon + lo * Q);
      t.poiKind[i] = b[r.pos++];
    }
    return t;
  }

  /** Reads n ways; returns how many junction points they hold. */
  private int readWays(Reader r, int n, byte[] cls, byte[] flags, byte[] speed, int[] name, float[][] ptsOut,
                       int[][] juncOut, float[] box, float[] cosOut) {
    byte[] b = r.b;
    int jcount = 0;
    // Latitude to Mercator y is not linear, so cache it per quantized latitude within a way.
    for (int w = 0; w < n; w++) {
      cls[w] = b[r.pos++];
      flags[w] = b[r.pos++];
      speed[w] = b[r.pos++];
      name[w] = r.varint() - 1;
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
        float x = (float) projX(minLon + lo * Q);
        float y = (float) projY(minLat + la * Q);
        pts[i * 2] = x;
        pts[i * 2 + 1] = y;
        junc[i] = j;
        if (j >= 0) jcount++;
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
      ptsOut[w] = pts;
      juncOut[w] = junc;
      box[w * 4] = minX;
      box[w * 4 + 1] = minY;
      box[w * 4 + 2] = maxX;
      box[w * 4 + 3] = maxY;
      if (cosOut != null) cosOut[w] = cosAt((minY + maxY) / 2);
    }
    return jcount;
  }

  /** Junction occurrences sorted by junction id: {junction[], way[], point[]}. */
  private static int[][] buildOcc(int[][] juncs, int total) {
    long[] keys = new long[total];
    int k = 0;
    for (int w = 0; w < juncs.length; w++) {
      int[] junc = juncs[w];
      for (int i = 0; i < junc.length; i++) {
        if (junc[i] >= 0) keys[k++] = ((long) junc[i] << 40) | ((long) w << 16) | i;
      }
    }
    Arrays.sort(keys, 0, k);
    int[] j = new int[k], wy = new int[k], pt = new int[k];
    for (int i = 0; i < k; i++) {
      j[i] = (int) (keys[i] >>> 40);
      wy[i] = (int) ((keys[i] >>> 16) & 0xFFFFFF);
      pt[i] = (int) (keys[i] & 0xFFFF);
    }
    return new int[][] {j, wy, pt};
  }

  /** Index of the first entry with junction j in a sorted occurrence array, or -1. */
  static int firstOcc(int[] occ, int j) {
    int lo = 0, hi = occ.length;
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      if (occ[mid] < j) lo = mid + 1;
      else hi = mid;
    }
    return lo < occ.length && occ[lo] == j ? lo : -1;
  }

  interface OccVisitor {
    void visit(int ref, int pt);
  }

  /**
   * Calls back with every road through junction j at (x, y): major roads, and when withMinor,
   * roads in the tiles around it.
   */
  void forEachOcc(int j, float x, float y, boolean withMinor, OccVisitor v) {
    for (int o = firstOcc(occJ, j); o >= 0 && o < occJ.length && occJ[o] == j; o++) v.visit(occWay[o], occPt[o]);
    if (!withMinor) return;
    double lat = latOf(y), lon = lonOf(x);
    int c = tileCol(lon), r = tileRow(lat);
    for (int dr = -1; dr <= 1; dr++) {
      for (int dc = -1; dc <= 1; dc++) {
        int rr = r + dr, cc = c + dc;
        if (rr < 0 || rr >= rows || cc < 0 || cc >= cols) continue;
        int id = rr * cols + cc;
        if (!tileHasData(id)) continue;
        Tile t = tile(id);
        for (int o = firstOcc(t.occJ, j); o >= 0 && o < t.occJ.length && t.occJ[o] == j; o++) {
          v.visit(tileRef(id, t.occWay[o]), t.occPt[o]);
        }
      }
    }
  }

  // ---------- Nearest road ----------

  /** Result of a nearest-road search. */
  static final class Snap {
    int way;          // way ref
    int seg;          // segment index: between point seg and seg+1
    float t;          // 0..1 along that segment
    float x, y;       // snapped point
    float distM;      // real metres from the query point
  }

  private float bestScore;
  private Snap best;

  private void testWay(int ref, float[] p, int flags, float x, float y, float maxM, float cos, float headingDeg) {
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
        if ((flags & (ONEWAY_FWD | ONEWAY_BACK)) == 0) diff = Math.min(diff, 180 - diff);
        else if ((flags & ONEWAY_BACK) != 0) diff = 180 - diff;
        score += diff * 0.25f;
      }
      if (score < bestScore) {
        bestScore = score;
        if (best == null) best = new Snap();
        best.way = ref;
        best.seg = i / 2;
        best.t = t;
        best.x = sx;
        best.y = sy;
        best.distM = d;
      }
    }
  }

  /**
   * Nearest road to (x, y) within maxM real metres, of class maxClass or more major. When
   * headingDeg >= 0, roads pointing another way score worse, so a fix between two parallel roads
   * picks the one you drive along. Reads tiles as needed.
   */
  synchronized Snap nearestRoad(float x, float y, float maxM, float headingDeg, int maxClass) {
    best = null;
    bestScore = Float.MAX_VALUE;
    float cos = cosAt(y);
    float maxMerc = maxM / cos;
    int gx0 = clamp((int) ((x - maxMerc) / cellSize), gridW), gx1 = clamp((int) ((x + maxMerc) / cellSize), gridW);
    int gy0 = clamp((int) ((y - maxMerc) / cellSize), gridH), gy1 = clamp((int) ((y + maxMerc) / cellSize), gridH);
    for (int gy = gy0; gy <= gy1; gy++) {
      for (int gx = gx0; gx <= gx1; gx++) {
        int[] ws = cells[gy * gridW + gx];
        for (int w : ws) {
          if (wayClass[w] > maxClass) continue;
          int b = w * 4;
          if (wayBox[b] > x + maxMerc || wayBox[b + 2] < x - maxMerc || wayBox[b + 1] > y + maxMerc || wayBox[b + 3] < y - maxMerc) continue;
          testWay(w, wayPts[w], wayFlags[w], x, y, maxM, cos, headingDeg);
        }
      }
    }
    if (maxClass > MAJOR_MAX_CLASS) {
      for (int id : tilesAround(x, y, maxM + 500)) {
        if (!tileHasData(id)) continue;
        Tile t = tile(id);
        for (int w = 0; w < t.wayCount; w++) {
          if (t.cls[w] > maxClass) continue;
          int b = w * 4;
          if (t.box[b] > x + maxMerc || t.box[b + 2] < x - maxMerc || t.box[b + 1] > y + maxMerc || t.box[b + 3] < y - maxMerc) continue;
          testWay(tileRef(id, w), t.pts[w], t.flags[w], x, y, maxM, cos, headingDeg);
        }
      }
    }
    Snap s = best;
    best = null;
    return s;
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

  // ---------- Search ----------

  static final class Place {
    String name, context;
    int kind;
    float x, y;
  }

  private int compareKeyAt(int idx, byte[] prefix) throws IOException {
    byte[] b = new byte[4];
    src.read(searchIndexOff + 4L * idx, b, 4);
    long pos = searchBlobOff + readInt(b, 0);
    byte[] buf = new byte[Math.min(256, (int) Math.max(1, Math.min(256, fileEnd - pos)))];
    src.read(pos, buf, buf.length);
    Reader r = new Reader(buf);
    int len = r.varint();
    int n = Math.min(len, prefix.length);
    for (int i = 0; i < n; i++) {
      int a = buf[r.pos + i] & 0xFF, c = prefix[i] & 0xFF;
      if (a != c) return a - c;
    }
    return len < prefix.length ? -1 : 0; // 0 = starts with the prefix
  }

  private long fileEnd = Long.MAX_VALUE;

  /** Places, streets and points of interest whose name (or a word in it) starts with the query. */
  ArrayList<Place> search(String query, int max, final float nearX, final float nearY) {
    ArrayList<Place> out = new ArrayList<Place>();
    String q = query.trim().toLowerCase(java.util.Locale.US);
    if (q.length() == 0) return out;
    try {
      byte[] prefix = q.getBytes("UTF-8");
      int lo = 0, hi = searchCount;
      while (lo < hi) {
        int mid = (lo + hi) >>> 1;
        if (compareKeyAt(mid, prefix) < 0) lo = mid + 1;
        else hi = mid;
      }
      HashSet<Long> seen = new HashSet<Long>();
      // Scan up to 1500 matches, then keep the nearest ones.
      for (int i = lo; i < searchCount && i < lo + 1500; i++) {
        byte[] b = new byte[4];
        src.read(searchIndexOff + 4L * i, b, 4);
        long pos = searchBlobOff + readInt(b, 0);
        byte[] buf = new byte[Math.min(300, (int) Math.max(1, Math.min(300, fileEnd - pos)))];
        src.read(pos, buf, buf.length);
        Reader r = new Reader(buf);
        int len = r.varint();
        boolean match = len >= prefix.length;
        for (int k = 0; match && k < prefix.length; k++) match = buf[r.pos + k] == prefix[k];
        if (!match) break;
        r.pos += len;
        int nameIdx = r.varint();
        int kind = buf[r.pos++] & 0xFF;
        int la = r.varint(), lon = r.varint();
        int ctx = r.varint() - 1;
        long key = ((long) nameIdx << 34) ^ ((long) la << 17) ^ lon;
        if (!seen.add(key)) continue;
        Place p = new Place();
        p.name = name(nameIdx);
        p.kind = kind;
        p.context = ctx >= 0 ? name(ctx) : null;
        p.y = (float) projY(minLat + la * Q);
        p.x = (float) projX(minLon + lon * Q);
        out.add(p);
      }
    } catch (IOException e) {
      // return what we have
    }
    // Nearest first; towns count as five times closer so "Austin" beats "Austin Ave" nearby.
    final boolean hasNear = !Float.isNaN(nearX);
    java.util.Collections.sort(out, new java.util.Comparator<Place>() {
      @Override public int compare(Place a, Place b) {
        return Float.compare(score(a), score(b));
      }

      private float score(Place p) {
        float d = hasNear ? (float) Math.hypot(p.x - nearX, p.y - nearY) : 0;
        return p.kind <= 2 ? d * 0.2f - 1 : d;
      }
    });
    while (out.size() > max) out.remove(out.size() - 1);
    return out;
  }

  static String kindLabel(int kind) {
    return kind >= 0 && kind < KIND_LABELS.length ? KIND_LABELS[kind] : "";
  }

  // ---------- Loading ----------

  static MapData open(Source src, long fileLength) throws IOException {
    MapData m = new MapData(src);
    m.fileEnd = fileLength;
    byte[] h = new byte[512];
    src.read(0, h, (int) Math.min(h.length, fileLength));
    if (h[0] != 'K' || h[1] != 'L' || h[2] != 'M' || h[3] != '4') throw new IOException("Not a map file");
    Reader r = new Reader(h);
    r.pos = 4;
    int nameLen = r.u16();
    m.name = new String(h, r.pos, nameLen, "UTF-8");
    r.pos += nameLen;
    m.minLat = r.f64();
    m.minLon = r.f64();
    m.maxLat = r.f64();
    m.maxLon = r.f64();
    m.tileDeg = r.f64();
    m.cols = r.s32();
    m.rows = r.s32();
    m.junctionCount = r.s32();
    m.nameCount = r.s32();
    m.searchCount = r.s32();
    m.namesIndexOff = r.s64();
    m.namesBlobOff = r.s64();
    m.majorOff = r.s64();
    m.tileIndexOff = r.s64();
    m.tileDataOff = r.s64();
    m.searchIndexOff = r.s64();
    m.searchBlobOff = r.s64();
    m.originX = R * Math.toRadians(m.minLon);
    m.originY = R * Math.log(Math.tan(Math.PI / 4 + Math.toRadians(m.maxLat) / 2));

    // Tile index.
    int nt = m.cols * m.rows;
    byte[] ti = new byte[nt * 8];
    src.read(m.tileIndexOff, ti, ti.length);
    m.tileOff = new int[nt];
    m.tileLen = new int[nt];
    for (int i = 0; i < nt; i++) {
      m.tileOff[i] = readInt(ti, i * 8);
      m.tileLen[i] = readInt(ti, i * 8 + 4);
    }

    // Major roads.
    byte[] mb = new byte[(int) (m.tileIndexOff - m.majorOff)];
    src.read(m.majorOff, mb, mb.length);
    Reader mr = new Reader(mb);
    int n = mr.varint();
    m.wayCount = n;
    m.wayClass = new byte[n];
    m.wayFlags = new byte[n];
    m.waySpeed = new byte[n];
    m.wayName = new int[n];
    m.wayPts = new float[n][];
    m.wayJunc = new int[n][];
    m.wayBox = new float[n * 4];
    m.wayCos = new float[n];
    int jcount = m.readWays(mr, n, m.wayClass, m.wayFlags, m.waySpeed, m.wayName, m.wayPts, m.wayJunc, m.wayBox, m.wayCos);
    int[][] occ = buildOcc(m.wayJunc, jcount);
    m.occJ = occ[0];
    m.occWay = occ[1];
    m.occPt = occ[2];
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
          cells[c] = counts[c] == 0 ? EMPTY_INTS : new int[counts[c]];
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

  private static final int[] EMPTY_INTS = new int[0];

  static int clamp(int v, int n) {
    return v < 0 ? 0 : (v >= n ? n - 1 : v);
  }

  private static int readInt(byte[] b, int p) {
    return ((b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16) | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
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
      int v = readInt(b, pos);
      pos += 4;
      return v;
    }

    long s64() {
      long hi = s32() & 0xFFFFFFFFL;
      long lo = s32() & 0xFFFFFFFFL;
      return (hi << 32) | lo;
    }

    double f64() {
      return Double.longBitsToDouble(s64());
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
