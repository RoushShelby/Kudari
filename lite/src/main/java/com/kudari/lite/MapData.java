package com.kudari.lite;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * Offline map of Texas read from assets/map.klm (written by lite/tools/build_map.py).
 *
 * Major roads are loaded at start. Minor roads and places of interest live in 0.1 degree tiles that
 * are read on demand and kept in a small cache; names and the search index are read on demand too,
 * so the app fits an old phone's memory. Roads are stored in flat arrays ({@link Layer}) rather
 * than an object per road, which matters on Dalvik.
 *
 * Coordinates are projected to Web Mercator metres from the map's north-west corner, y growing
 * south. Mercator metres are stretched by 1/cos(latitude); {@link #cosAt(float)} gives real metres.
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
  private static final int MAX_TILES = 16;
  // Speeds used for routing when a road has no posted limit, mph by class.
  static final int[] DEFAULT_MPH = {65, 55, 45, 40, 35, 25, 10};

  /** Labels for place kinds (index = kind). Keep in sync with build_map.py. */
  static final String[] KIND_LABELS = {
      "city", "town", "village", "hamlet", "area", "neighborhood", "", "", "", "street",
      "gas", "EV charging", "restaurant", "fast food", "cafe", "bar", "grocery", "convenience",
      "store", "hardware", "pharmacy", "hospital", "police", "fire station", "bank", "post office",
      "hotel", "attraction", "park", "school", "worship", "parking", "car service", "cinema",
      "airport", "library"};

  /** Roads (and for tiles, places of interest) in flat arrays. */
  static final class Layer {
    int id = -1;          // tile id, -1 for the major layer
    int wayCount;
    byte[] cls, flags, speed;
    int[] name;           // name index, -1 = none
    int[] start;          // wayCount + 1 offsets into px / py
    float[] px, py;
    int[] jStart;         // wayCount + 1 offsets into jPt / jId
    int[] jPt, jId;       // junction points: point index within the way, junction id
    int[] occ;            // indices into jPt / jId, sorted by junction id
    float[] box;          // minX, minY, maxX, maxY per way
    int poiCount;
    int[] poiName;
    float[] poiX, poiY;
    byte[] poiKind;
    int[] crossJ, crossT; // junctions here that roads stored in tile crossT end at, sorted by junction

    int count(int w) {
      return start[w + 1] - start[w];
    }

    /** The way that owns junction entry g (binary search on jStart). */
    int wayOfJ(int g) {
      int lo = 0, hi = wayCount - 1;
      while (lo < hi) {
        int mid = (lo + hi + 1) >>> 1;
        if (jStart[mid] <= g) lo = mid;
        else hi = mid - 1;
      }
      return lo;
    }

    /** First index in occ whose junction id is j, or -1. */
    int firstOcc(int j) {
      int lo = 0, hi = occ.length;
      while (lo < hi) {
        int mid = (lo + hi) >>> 1;
        if (jId[occ[mid]] < j) lo = mid + 1;
        else hi = mid;
      }
      return lo < occ.length && jId[occ[lo]] == j ? lo : -1;
    }

    static final Layer EMPTY = new Layer();

    static {
      EMPTY.cls = EMPTY.flags = EMPTY.speed = EMPTY.poiKind = new byte[0];
      EMPTY.name = EMPTY.jPt = EMPTY.jId = EMPTY.occ = EMPTY.poiName = EMPTY.crossJ = EMPTY.crossT = new int[0];
      EMPTY.start = EMPTY.jStart = new int[1];
      EMPTY.px = EMPTY.py = EMPTY.box = EMPTY.poiX = EMPTY.poiY = new float[0];
    }
  }

  private final Source src;
  String name;
  double minLat, minLon, maxLat, maxLon, tileDeg;
  int cols, rows, junctionCount, nameCount, searchCount;
  private long namesIndexOff, namesBlobOff, majorOff, tileIndexOff, tileDataOff, searchIndexOff, searchBlobOff;
  private long fileEnd;
  private int[] tileOff, tileLen;
  private double originX, originY;

  /** Major roads, always in memory. */
  Layer major;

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

  /** Real metres per Mercator metre at projected y. */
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

  static int tileRef(int tileId, int local) {
    return -((tileId << 17) | local) - 1;
  }

  /** The layer holding a way ref (reads the tile if needed). */
  Layer layerOf(int ref) {
    return ref >= 0 ? major : tile((-ref - 1) >>> 17);
  }

  static int localOf(int ref) {
    return ref >= 0 ? ref : (-ref - 1) & 0x1FFFF;
  }

  static int refOf(Layer l, int w) {
    return l.id < 0 ? w : tileRef(l.id, w);
  }

  String label(int ref) {
    Layer l = layerOf(ref);
    int n = l.name[localOf(ref)];
    return n >= 0 ? name(n) : null;
  }

  int mph(int ref) {
    return layerOf(ref).speed[localOf(ref)] & 0xFF;
  }

  /** Speed used for routing on a road, metres per second. */
  static float mps(Layer l, int w) {
    int mph = l.speed[w] & 0xFF;
    if (mph == 0) mph = DEFAULT_MPH[l.cls[w]];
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

  private final LinkedHashMap<Integer, Layer> tiles = new LinkedHashMap<Integer, Layer>(32, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<Integer, Layer> e) {
      return size() > MAX_TILES;
    }
  };

  int tileCol(double lon) {
    return clamp((int) Math.floor((lon - minLon) / tileDeg), cols);
  }

  int tileRow(double lat) {
    return clamp((int) Math.floor((lat - minLat) / tileDeg), rows);
  }

  boolean tileHasData(int id) {
    return id >= 0 && id < tileLen.length && tileLen[id] > 0;
  }

  /** A tile if it is in the cache, else null (empty tiles always come back as EMPTY). */
  synchronized Layer tileIfLoaded(int id) {
    if (!tileHasData(id)) return Layer.EMPTY;
    return tiles.get(id);
  }

  /** Reads a tile now (call off the UI thread when possible). */
  Layer tile(int id) {
    if (!tileHasData(id)) return Layer.EMPTY;
    synchronized (this) {
      Layer t = tiles.get(id);
      if (t != null) return t;
    }
    Layer t;
    try {
      byte[] b = new byte[tileLen[id]];
      src.read(tileDataOff + (tileOff[id] & 0xFFFFFFFFL), b, b.length);
      t = parseLayer(new Reader(b), id);
    } catch (IOException e) {
      t = Layer.EMPTY;
    }
    synchronized (this) {
      Layer old = tiles.get(id);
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
              } catch (OutOfMemoryError e) {
                synchronized (MapData.this) {
                  tiles.clear();
                  queued.clear();
                }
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

  /** Reads roads (and for tiles, places of interest) into flat arrays. Two passes: count, then fill. */
  private Layer parseLayer(Reader r, int tileId) {
    Layer l = new Layer();
    l.id = tileId;
    byte[] b = r.b;
    int n = r.varint();
    int begin = r.pos;
    // Pass 1: count points and junction points.
    int points = 0, jpoints = 0;
    for (int w = 0; w < n; w++) {
      r.pos += 3;
      r.varint();
      int count = r.varint();
      points += count;
      for (int i = 0; i < count; i++) {
        r.skipVarint();
        r.skipVarint();
        if (r.varint() != 0) jpoints++;
      }
    }
    // Pass 2: fill.
    r.pos = begin;
    l.wayCount = n;
    l.cls = new byte[n];
    l.flags = new byte[n];
    l.speed = new byte[n];
    l.name = new int[n];
    l.start = new int[n + 1];
    l.jStart = new int[n + 1];
    l.px = new float[points];
    l.py = new float[points];
    l.jPt = new int[jpoints];
    l.jId = new int[jpoints];
    l.box = new float[n * 4];
    int p = 0, jp = 0;
    for (int w = 0; w < n; w++) {
      l.cls[w] = b[r.pos++];
      l.flags[w] = b[r.pos++];
      l.speed[w] = b[r.pos++];
      l.name[w] = r.varint() - 1;
      int count = r.varint();
      l.start[w] = p;
      l.jStart[w] = jp;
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
        l.px[p] = x;
        l.py[p] = y;
        p++;
        if (j >= 0) {
          l.jPt[jp] = i;
          l.jId[jp] = j;
          jp++;
        }
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
      l.box[w * 4] = minX;
      l.box[w * 4 + 1] = minY;
      l.box[w * 4 + 2] = maxX;
      l.box[w * 4 + 3] = maxY;
    }
    l.start[n] = p;
    l.jStart[n] = jp;
    l.occ = sortedByJunction(l.jId);

    if (tileId >= 0) {
      int pc = r.varint();
      l.poiCount = pc;
      l.poiName = new int[pc];
      l.poiX = new float[pc];
      l.poiY = new float[pc];
      l.poiKind = new byte[pc];
      for (int i = 0; i < pc; i++) {
        l.poiName[i] = r.varint();
        int la = r.varint(), lo = r.varint();
        l.poiY[i] = (float) projY(minLat + la * Q);
        l.poiX[i] = (float) projX(minLon + lo * Q);
        l.poiKind[i] = b[r.pos++];
      }
      int cc = r.varint();
      l.crossJ = new int[cc];
      l.crossT = new int[cc];
      for (int i = 0; i < cc; i++) {
        l.crossJ[i] = r.varint();
        l.crossT[i] = r.varint();
      }
    } else {
      l.crossJ = l.crossT = Layer.EMPTY.crossJ;
      l.poiName = Layer.EMPTY.poiName;
      l.poiX = l.poiY = Layer.EMPTY.poiX;
      l.poiKind = Layer.EMPTY.poiKind;
    }
    return l;
  }

  /** Indices 0..n-1 sorted by key[index] (radix sort on the 32-bit key, 2 passes of 16 bits). */
  private static int[] sortedByJunction(int[] key) {
    int n = key.length;
    int[] a = new int[n], b = new int[n];
    for (int i = 0; i < n; i++) a[i] = i;
    int[] count = new int[65537];
    for (int shift = 0; shift < 32; shift += 16) {
      java.util.Arrays.fill(count, 0);
      for (int i = 0; i < n; i++) count[((key[a[i]] >>> shift) & 0xFFFF) + 1]++;
      for (int i = 0; i < 65536; i++) count[i + 1] += count[i];
      for (int i = 0; i < n; i++) b[count[(key[a[i]] >>> shift) & 0xFFFF]++] = a[i];
      int[] t = a;
      a = b;
      b = t;
    }
    return a;
  }

  interface OccVisitor {
    /** A road through the junction: layer, local way index, and its junction entry index. */
    void visit(Layer l, int w, int g);
  }

  private void visitLayer(Layer l, int j, OccVisitor v) {
    for (int o = l.firstOcc(j); o >= 0 && o < l.occ.length && l.jId[l.occ[o]] == j; o++) {
      int g = l.occ[o];
      v.visit(l, l.wayOfJ(g), g);
    }
  }

  /**
   * Calls back with every road through junction j at (x, y): major roads, and when withMinor,
   * roads in the tiles around it.
   */
  void forEachOcc(int j, float x, float y, boolean withMinor, OccVisitor v) {
    visitLayer(major, j, v);
    if (!withMinor) return;
    // The junction's own tile (and its neighbour if it sits right on an edge), then tiles holding
    // roads that end here.
    double fc = (lonOf(x) - minLon) / tileDeg, fr = (latOf(y) - minLat) / tileDeg;
    int c0 = (int) Math.floor(fc - 1e-4), c1 = (int) Math.floor(fc + 1e-4);
    int r0 = (int) Math.floor(fr - 1e-4), r1 = (int) Math.floor(fr + 1e-4);
    for (int r = r0; r <= r1; r++) {
      for (int c = c0; c <= c1; c++) {
        if (r < 0 || r >= rows || c < 0 || c >= cols) continue;
        int id = r * cols + c;
        if (!tileHasData(id)) continue;
        Layer t = tile(id);
        visitLayer(t, j, v);
        int k = java.util.Arrays.binarySearch(t.crossJ, j);
        if (k < 0) continue;
        while (k > 0 && t.crossJ[k - 1] == j) k--;
        for (; k < t.crossJ.length && t.crossJ[k] == j; k++) {
          int other = t.crossT[k];
          if (other != id && tileHasData(other)) visitLayer(tile(other), j, v);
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

  private void testWay(Layer l, int w, float x, float y, float maxM, float cos, float headingDeg) {
    float[] px = l.px, py = l.py;
    int s = l.start[w], e = l.start[w + 1] - 1;
    int flags = l.flags[w];
    for (int i = s; i < e; i++) {
      float ax = px[i], ay = py[i], dx = px[i + 1] - ax, dy = py[i + 1] - ay;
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
        best.way = refOf(l, w);
        best.seg = i - s;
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
    Layer l = major;
    for (int gy = gy0; gy <= gy1; gy++) {
      for (int gx = gx0; gx <= gx1; gx++) {
        for (int w : cells[gy * gridW + gx]) {
          if (l.cls[w] > maxClass) continue;
          int b = w * 4;
          if (l.box[b] > x + maxMerc || l.box[b + 2] < x - maxMerc || l.box[b + 1] > y + maxMerc || l.box[b + 3] < y - maxMerc) continue;
          testWay(l, w, x, y, maxM, cos, headingDeg);
        }
      }
    }
    if (maxClass > MAJOR_MAX_CLASS) {
      for (int id : tilesAround(x, y, maxM + 500)) {
        if (!tileHasData(id)) continue;
        Layer t = tile(id);
        for (int w = 0; w < t.wayCount; w++) {
          if (t.cls[w] > maxClass) continue;
          int b = w * 4;
          if (t.box[b] > x + maxMerc || t.box[b + 2] < x - maxMerc || t.box[b + 1] > y + maxMerc || t.box[b + 3] < y - maxMerc) continue;
          testWay(t, w, x, y, maxM, cos, headingDeg);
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
    byte[] buf = new byte[(int) Math.max(1, Math.min(256, fileEnd - pos))];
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

  /**
   * Places, streets and points of interest whose name (or a word in it) starts with the query,
   * nearest to (nearX, nearY) first when given.
   */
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
        byte[] buf = new byte[(int) Math.max(1, Math.min(300, fileEnd - pos))];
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

    int nt = m.cols * m.rows;
    byte[] ti = new byte[nt * 8];
    src.read(m.tileIndexOff, ti, ti.length);
    m.tileOff = new int[nt];
    m.tileLen = new int[nt];
    for (int i = 0; i < nt; i++) {
      m.tileOff[i] = readInt(ti, i * 8);
      m.tileLen[i] = readInt(ti, i * 8 + 4);
    }

    byte[] mb = new byte[(int) (m.tileIndexOff - m.majorOff)];
    src.read(m.majorOff, mb, mb.length);
    m.major = m.parseLayer(new Reader(mb), -1);
    m.buildGrid();
    return m;
  }

  private void buildGrid() {
    cellSize = 4000f; // 4 km
    gridW = Math.max(1, (int) Math.ceil(width() / cellSize));
    gridH = Math.max(1, (int) Math.ceil(height() / cellSize));
    int[] counts = new int[gridW * gridH];
    float[] box = major.box;
    for (int pass = 0; pass < 2; pass++) {
      if (pass == 1) {
        cells = new int[gridW * gridH][];
        for (int c = 0; c < counts.length; c++) {
          cells[c] = counts[c] == 0 ? EMPTY_INTS : new int[counts[c]];
          counts[c] = 0;
        }
      }
      for (int w = 0; w < major.wayCount; w++) {
        int x0 = clamp((int) (box[w * 4] / cellSize), gridW);
        int y0 = clamp((int) (box[w * 4 + 1] / cellSize), gridH);
        int x1 = clamp((int) (box[w * 4 + 2] / cellSize), gridW);
        int y1 = clamp((int) (box[w * 4 + 3] / cellSize), gridH);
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

    void skipVarint() {
      while ((b[pos++] & 0x80) != 0) {
        // skip
      }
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
