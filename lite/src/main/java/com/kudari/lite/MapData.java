package com.kudari.lite;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * Offline map of Texas read from assets/map.klm (written by lite/tools/build_map.py).
 *
 * Major roads are loaded at start. Minor roads and places of interest live in 0.1 degree tiles that
 * are read on demand and kept in a small cache; names and the search index are read on demand too,
 * so the app fits an old phone's memory. Building outlines live in their own tiles, read only when
 * zoomed in to street level and kept in an even smaller cache. Roads are stored in flat arrays ({@link Layer}) rather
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

  static final int CLASSES = 8;
  /** Dirt, gravel and ranch roads. */
  static final int CLASS_TRACK = 7;
  static final int MAJOR_MAX_CLASS = 3;
  static final int ONEWAY_FWD = 1, ONEWAY_BACK = 2;
  static final int KIND_STREET = 9;
  private static final double R = 6378137.0;
  private static final double Q = 1e-5;
  /** Tiles kept in memory; set from the phone's memory limit when the map opens. */
  private int maxTiles = 16, maxBuildingTiles = 4;
  static final int BCELLS = 16;
  // Speeds used for routing when a road has no posted limit, mph by class.
  static final int[] DEFAULT_MPH = {65, 55, 45, 40, 35, 25, 10, 10};

  /** Labels for place kinds (index = kind). Keep in sync with build_map.py. */
  static final String[] KIND_LABELS = {
      "city", "town", "village", "hamlet", "area", "neighborhood", "", "", "", "street",
      "gas", "EV charging", "restaurant", "fast food", "cafe", "bar", "grocery", "convenience",
      "store", "hardware", "pharmacy", "hospital", "police", "fire station", "bank", "post office",
      "hotel", "attraction", "park", "school", "worship", "parking", "car service", "cinema",
      "airport", "library"};

  /** Place groups the user can turn on and off in Settings. */
  static final String[] GROUP_LABELS = {
      "Gas, charging and car service", "Food and drink", "Health and emergency", "Shopping",
      "Hotels, parks and sights", "Banks, schools, worship and other"};

  /** Group of a place kind (10+), or -1 for towns and streets. */
  static int groupOf(int kind) {
    switch (kind) {
      case 10: case 11: case 32: return 0;
      case 12: case 13: case 14: case 15: return 1;
      case 20: case 21: case 22: case 23: return 2;
      case 16: case 17: case 18: case 19: return 3;
      case 26: case 27: case 28: case 33: case 34: return 4;
      default: return kind >= 10 ? 5 : -1;
    }
  }

  /** One letter drawn on a place's map dot. */
  static String glyphOf(int kind) {
    switch (kind) {
      case 10: return "G";  // gas
      case 11: return "E";  // EV charging
      case 32: return "C";  // car service / wash
      case 12: return "R";  // restaurant
      case 13: return "F";  // fast food
      case 14: return "C";  // cafe
      case 15: return "B";  // bar
      case 20: return "+";  // pharmacy
      case 21: return "H";  // hospital
      case 22: return "P";  // police
      case 23: return "F";  // fire
      case 16: case 17: return "S"; // grocery, convenience
      case 18: return "S";
      case 19: return "T";  // hardware
      case 26: return "H";  // hotel
      case 27: return "A";  // attraction, museum
      case 28: return "P";  // park
      case 33: return "M";  // movies
      case 34: return "A";  // airport
      case 24: return "$";
      case 25: return "M";  // post office
      case 29: return "S";  // school
      case 30: return "W";  // worship
      case 31: return "P";  // parking
      case 35: return "L";  // library
      default: return "";
    }
  }

  /** Building outlines of one tile, in half-metre steps around the tile's projected centre. */
  static final class Buildings {
    int id = -1;
    int count;
    float ox, oy;         // projected centre of the tile
    short[] x, y;         // points, 0.5 m units from (ox, oy)
    int[] start;          // count + 1 offsets into x / y
    int[] cellStart;      // BCELLS * BCELLS + 1 offsets into the buildings, row 0 = south
    float[] cellBox;      // projected minX, minY, maxX, maxY per cell (empty cells: inverted box)

    static final Buildings EMPTY = new Buildings();

    static {
      EMPTY.x = EMPTY.y = new short[0];
      EMPTY.start = new int[1];
      EMPTY.cellStart = new int[BCELLS * BCELLS + 1];
      EMPTY.cellBox = new float[0];
    }
  }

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
  int cols, rows, junctionCount, nameCount, searchCount, buildingCount;
  private long namesIndexOff, namesBlobOff, majorOff, tileIndexOff, tileDataOff, searchIndexOff, searchBlobOff;
  private long bldIndexOff, bldDataOff;
  private int[] bldOff, bldLen;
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
      return ""; // not cached, so the next look tries again
    }
    nameCache.put(idx, s);
    return s;
  }

  // ---------- Tiles ----------

  private final LinkedHashMap<Integer, Layer> tiles = new LinkedHashMap<Integer, Layer>(32, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<Integer, Layer> e) {
      return size() > maxTiles;
    }
  };

  private final LinkedHashMap<Integer, Buildings> bldTiles = new LinkedHashMap<Integer, Buildings>(8, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<Integer, Buildings> e) {
      return size() > maxBuildingTiles;
    }
  };

  int maxTiles() {
    return maxTiles;
  }

  /** Drops every cached tile; called when memory runs short. The view reloads what it needs. */
  void trimMemory() {
    synchronized (this) {
      tiles.clear();
      bldTiles.clear();
      queued.clear();
      loadQueue.clear();
      lastPois = null;
      // After running short once, keep fewer tiles from now on.
      maxTiles = Math.max(4, maxTiles * 2 / 3);
      maxBuildingTiles = Math.max(1, maxBuildingTiles / 2);
    }
    System.gc();
  }

  /** Drops cached tiles without lowering the cache size (the app went to the background). */
  void releaseTiles() {
    synchronized (this) {
      lastPois = null;
      tiles.clear();
      bldTiles.clear();
      queued.clear();
      loadQueue.clear();
    }
  }

  /** Stops the background loader for good (the screen that owned this map is gone). */
  void close() {
    synchronized (this) {
      if (loader != null) loader.interrupt();
      loader = null;
      loadQueue.clear();
      queued.clear();
    }
    tileListener = null;
  }

  /** Forgets queued loads the view no longer needs (it asks again for what is still on screen). */
  void clearQueue() {
    synchronized (this) {
      loadQueue.clear();
      queued.clear();
    }
  }

  int maxBuildingTiles() {
    return maxBuildingTiles;
  }

  boolean buildingsHaveData(int id) {
    return bldLen != null && id >= 0 && id < bldLen.length && bldLen[id] > 0;
  }

  /** Building tile if cached, else null (tiles without buildings come back as EMPTY). */
  synchronized Buildings buildingsIfLoaded(int id) {
    if (!buildingsHaveData(id)) return Buildings.EMPTY;
    return bldTiles.get(id);
  }

  /** Reads a building tile now (call off the UI thread). */
  Buildings buildings(int id) {
    if (!buildingsHaveData(id)) return Buildings.EMPTY;
    synchronized (this) {
      Buildings b = bldTiles.get(id);
      if (b != null) return b;
    }
    Buildings b;
    try {
      byte[] raw = new byte[bldLen[id]];
      src.read(bldDataOff + (bldOff[id] & 0xFFFFFFFFL), raw, raw.length);
      b = parseBuildings(new Reader(raw), id);
    } catch (IOException e) {
      // Not cached: an empty tile kept here would hide this area's buildings for good.
      return Buildings.EMPTY;
    }
    synchronized (this) {
      Buildings old = bldTiles.get(id);
      if (old != null) return old;
      bldTiles.put(id, b);
    }
    return b;
  }

  /**
   * Building outlines of one tile. Mercator y is close to quadratic in latitude across a 0.1 degree
   * tile (error well under a centimetre), which saves a log and a tan per point on an old phone.
   */
  private Buildings parseBuildings(Reader r, int id) {
    int row = id / cols, col = id % cols;
    double lat0 = minLat + row * tileDeg, lon0 = minLon + col * tileDeg;
    int baseLa = (int) Math.round((lat0 - minLat) / Q), baseLo = (int) Math.round((lon0 - minLon) / Q);
    int half = (int) Math.round(tileDeg / Q / 2);
    int cLa = baseLa + half, cLo = baseLo + half;
    double latC = minLat + cLa * Q;
    Buildings b = new Buildings();
    b.id = id;
    b.ox = (float) projX(minLon + cLo * Q);
    b.oy = (float) projY(latC);
    double phi = Math.toRadians(latC), sec = 1 / Math.cos(phi);
    double ay = R * sec, by = 0.5 * R * sec * Math.tan(phi);
    double kx = R * Math.toRadians(Q);
    double qRad = Math.toRadians(Q);

    int n = r.varint();
    int cells = BCELLS * BCELLS;
    b.count = n;
    b.cellStart = new int[cells + 1];
    for (int c = 0; c < cells; c++) b.cellStart[c + 1] = b.cellStart[c] + r.varint();
    // Pass 1: count points.
    int begin = r.pos, points = 0;
    for (int i = 0; i < n; i++) {
      r.skipVarint();
      r.skipVarint();
      int extra = r.varint();
      points += extra + 1;
      for (int k = 0; k < extra * 2; k++) r.skipVarint();
    }
    r.pos = begin;
    b.x = new short[points];
    b.y = new short[points];
    b.start = new int[n + 1];
    b.cellBox = new float[cells * 4];
    for (int c = 0; c < cells; c++) {
      b.cellBox[c * 4] = b.cellBox[c * 4 + 1] = Float.MAX_VALUE;
      b.cellBox[c * 4 + 2] = b.cellBox[c * 4 + 3] = -Float.MAX_VALUE;
    }
    int p = 0, la0 = baseLa, lo0 = baseLo, cell = 0;
    for (int i = 0; i < n; i++) {
      while (cell < cells - 1 && i >= b.cellStart[cell + 1]) cell++;
      b.start[i] = p;
      la0 += r.zigzag();
      lo0 += r.zigzag();
      int la = la0, lo = lo0;
      int extra = r.varint();
      for (int k = 0; k <= extra; k++) {
        if (k > 0) {
          la += r.zigzag();
          lo += r.zigzag();
        }
        double d = (la - cLa) * qRad;
        float sx = (float) ((lo - cLo) * kx);
        float sy = (float) -(ay * d + by * d * d);
        b.x[p] = (short) Math.round(sx * 2);
        b.y[p] = (short) Math.round(sy * 2);
        p++;
        int cb = cell * 4;
        float px = b.ox + b.x[p - 1] * 0.5f, py = b.oy + b.y[p - 1] * 0.5f;
        if (px < b.cellBox[cb]) b.cellBox[cb] = px;
        if (py < b.cellBox[cb + 1]) b.cellBox[cb + 1] = py;
        if (px > b.cellBox[cb + 2]) b.cellBox[cb + 2] = px;
        if (py > b.cellBox[cb + 3]) b.cellBox[cb + 3] = py;
      }
    }
    b.start[n] = p;
    return b;
  }

  /** Asks the background loader for a building tile. */
  void requestBuildings(int id) {
    if (!buildingsHaveData(id)) return;
    enqueue(-id - 1, bldTiles.containsKey(id));
  }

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
      // Not cached: an empty tile kept here would hide this area's streets and places for good.
      return Layer.EMPTY;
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
    enqueue(id, false);
  }

  /** Queues a road tile (key >= 0) or building tile (key = -id - 1) for the loader thread. */
  private void enqueue(int key, boolean loadedAlready) {
    synchronized (this) {
      if (key >= 0 ? tiles.containsKey(key) : loadedAlready) return;
      if (queued.contains(key)) return;
      queued.add(key);
      if (loader == null) {
        loader = new Thread(new Runnable() {
          @Override public void run() {
            while (true) {
              try {
                int t = loadQueue.takeFirst();
                if (t >= 0) tile(t);
                else buildings(-t - 1);
                synchronized (MapData.this) {
                  queued.remove(t);
                }
                TileListener l = tileListener;
                if (l != null) l.onTileLoaded();
              } catch (InterruptedException e) {
                return;
              } catch (OutOfMemoryError e) {
                trimMemory();
              } catch (RuntimeException e) {
                synchronized (MapData.this) {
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
    loadQueue.addFirst(key); // newest first: the view the user is looking at now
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

  /** Best match so far of one nearestRoad call (so calls on different threads never share it). */
  private static final class Search {
    float bestScore = Float.MAX_VALUE;
    Snap best;
  }

  private void testWay(Search q, Layer l, int w, float x, float y, float maxM, float cos, float headingDeg) {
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
      if (score < q.bestScore) {
        q.bestScore = score;
        Snap best = q.best;
        if (best == null) best = q.best = new Snap();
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
  Snap nearestRoad(float x, float y, float maxM, float headingDeg, int maxClass) {
    return nearestRoad(x, y, maxM, headingDeg, maxClass, false);
  }

  /**
   * As above; with loadedOnly, tiles that are not in memory are queued for the background loader
   * instead of read now, so the UI thread never waits on the file or allocates a tile.
   */
  Snap nearestRoad(float x, float y, float maxM, float headingDeg, int maxClass, boolean loadedOnly) {
    Search q = new Search();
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
          testWay(q, l, w, x, y, maxM, cos, headingDeg);
        }
      }
    }
    if (maxClass > MAJOR_MAX_CLASS) {
      for (int id : tilesAround(x, y, maxM + 500)) {
        if (!tileHasData(id)) continue;
        Layer t = loadedOnly ? tileIfLoaded(id) : tile(id);
        if (t == null) {
          requestTile(id);
          continue;
        }
        for (int w = 0; w < t.wayCount; w++) {
          if (t.cls[w] > maxClass) continue;
          int b = w * 4;
          if (t.box[b] > x + maxMerc || t.box[b + 2] < x - maxMerc || t.box[b + 1] > y + maxMerc || t.box[b + 3] < y - maxMerc) continue;
          testWay(q, t, w, x, y, maxM, cos, headingDeg);
        }
      }
    }
    return q.best;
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

  // ---------- Search by area, typos and sound ----------

  /** What a search found, and a line saying how it read the query ("Showing H-E-B near Georgetown"). */
  static final class Results {
    final ArrayList<Place> places = new ArrayList<Place>();
    String note;
  }

  /** Real metres between a place and (x, y). */
  float metresTo(Place p, float x, float y) {
    return (float) Math.hypot(p.x - x, p.y - y) * cosAt(p.y);
  }

  /**
   * Search that understands "heb georgetown" and "gas in round rock": when the last words name a
   * town, that town is found first and the place is looked for around it, nearest to its middle
   * first. Without a town, names that are misspelled or sound alike are looked for near
   * (nearX, nearY) when the exact search finds little.
   */
  Results smartSearch(String query, int max, float nearX, float nearY) {
    boolean explicitOnlyHint = false;
    Results res = new Results();
    ArrayList<Place> base = search(query, max, nearX, nearY);
    if (base.isEmpty()) {
      // "buc-ees" for Buc-ee's: the index also has every name without its punctuation.
      String plain = query.replaceAll("[^\\p{L}\\p{N}\\s]", "");
      if (!plain.equals(query)) base = search(plain, max, nearX, nearY);
    }
    int[] kinds = SearchText.kindsFor(query);
    if (kinds != null) base.clear(); // "gas" means gas stations, not names that start with "gas"
    else explicitOnlyHint = !base.isEmpty();
    // A name found as typed ("olive garden") is only split at "in", "near" or a comma, so
    // "garden" is never taken for a town.
    boolean explicitOnly = explicitOnlyHint;
    ArrayList<SearchText.Split> splits = SearchText.splits(query);
    // Town names as typed first; only then allow a typo in the town ("georgtown").
    for (int pass = 0; pass < 2; pass++) {
      int tried = 0;
      for (SearchText.Split s : splits) {
        if (explicitOnly && !s.explicit) continue;
        if (++tried > (pass == 0 ? 4 : 2)) break;
        Place town = findTown(s.area, nearX, nearY, s.explicit ? Float.MAX_VALUE : 400000f, pass == 1);
        if (town == null) continue;
        ArrayList<Place> inTown = placesAround(s.place, town.x, town.y);
        if (inTown.isEmpty()) continue;
        // "heb" reads as "H-E-B" and "starbuks" as "Starbucks" when that is what was found.
        String want = SearchText.normalize(s.place);
        String label = SearchText.matchTier(s.place, inTown.get(0).name) == 1 ? inTown.get(0).name : s.place;
        for (Place p : inTown) {
          if (SearchText.normalize(p.name).equals(want)) {
            label = p.name;
            break;
          }
        }
        res.note = "Showing " + label + " near " + town.name;
        addUnique(res.places, inTown, max);
        addUnique(res.places, base, max);
        return res;
      }
    }
    res.places.addAll(base);
    if (kinds != null && !Float.isNaN(nearX)) {
      addUnique(res.places, fuzzyAround(query, nearX, nearY, 15000f, true), max);
      if (!res.places.isEmpty()) res.note = "Showing " + query.trim().toLowerCase(java.util.Locale.US) + " near you";
      return res;
    }
    if (base.size() < 5 && SearchText.normalize(query).length() >= 4 && !Float.isNaN(nearX)) {
      ArrayList<Place> close = fuzzyAround(query, nearX, nearY, 15000f, false);
      int before = res.places.size();
      addUnique(res.places, close, max);
      if (before == 0 && !res.places.isEmpty()) res.note = "No exact match. Showing close matches nearby";
    }
    return res;
  }

  /** Adds places from more that aren't already in out (same name within about 150 m). */
  private void addUnique(ArrayList<Place> out, ArrayList<Place> more, int max) {
    for (Place p : more) {
      if (out.size() >= max) return;
      boolean dup = false;
      for (Place o : out) {
        if (o.name != null && o.name.equals(p.name) && metresTo(o, p.x, p.y) < 150) {
          dup = true;
          break;
        }
      }
      if (!dup) out.add(p);
    }
  }

  /**
   * The town, area or neighbourhood called area (small typos allowed), nearest to (nearX, nearY)
   * when several share the name, or null when none is within maxM.
   */
  Place findTown(String area, float nearX, float nearY, float maxM, boolean allowTypo) {
    ArrayList<Place> towns = new ArrayList<Place>();
    String low = area.trim().toLowerCase(java.util.Locale.US);
    if (!allowTypo) {
      collectTowns(low, 400, area, towns);
    } else if (SearchText.normalize(area).length() >= 5 && low.length() >= 3) {
      collectTowns(low.substring(0, 3), 2500, area, towns); // "georgtown" still finds Georgetown
    }
    Place best = null;
    float bestScore = Float.MAX_VALUE;
    for (Place t : towns) {
      float d = Float.isNaN(nearX) ? 0 : metresTo(t, nearX, nearY);
      if (d > maxM) continue;
      // Nearest first; a city or town wins over a neighbourhood of the same name close by.
      float score = d + (t.kind >= 3 ? 20000 : 0) + t.kind;
      if (score < bestScore) {
        bestScore = score;
        best = t;
      }
    }
    return best;
  }

  private void collectTowns(String prefixText, int limit, String typed, ArrayList<Place> out) {
    try {
      byte[] prefix = prefixText.getBytes("UTF-8");
      int lo = firstWithPrefix(prefix);
      for (int i = lo; i < searchCount && i < lo + limit; i++) {
        byte[] buf = entryBytes(i);
        Reader r = new Reader(buf);
        int len = r.varint();
        if (!startsWith(buf, r.pos, len, prefix)) break;
        r.pos += len;
        int nameIdx = r.varint();
        int kind = buf[r.pos++] & 0xFF;
        if (kind > 5) continue;
        int la = r.varint(), lon = r.varint();
        String nm = name(nameIdx);
        if (nm == null || !SearchText.areaNameMatches(typed, nm)) continue;
        Place p = new Place();
        p.name = nm;
        p.kind = kind;
        p.y = (float) projY(minLat + la * Q);
        p.x = (float) projX(minLon + lon * Q);
        out.add(p);
      }
    } catch (IOException e) {
      // what we have
    }
  }

  private int firstWithPrefix(byte[] prefix) throws IOException {
    int lo = 0, hi = searchCount;
    while (lo < hi) {
      int mid = (lo + hi) >>> 1;
      if (compareKeyAt(mid, prefix) < 0) lo = mid + 1;
      else hi = mid;
    }
    return lo;
  }

  private byte[] entryBytes(int i) throws IOException {
    byte[] b = new byte[4];
    src.read(searchIndexOff + 4L * i, b, 4);
    long pos = searchBlobOff + readInt(b, 0);
    byte[] buf = new byte[(int) Math.max(1, Math.min(300, fileEnd - pos))];
    src.read(pos, buf, buf.length);
    return buf;
  }

  private static boolean startsWith(byte[] buf, int at, int len, byte[] prefix) {
    if (len < prefix.length) return false;
    for (int k = 0; k < prefix.length; k++) if (buf[at + k] != prefix[k]) return false;
    return true;
  }

  /**
   * Places called place around (x, y): streets and places from the search index within 30 km,
   * plus places of interest within 15 km whose names are misspelled or sound alike. Best fit
   * first, then nearest to (x, y).
   */
  private ArrayList<Place> placesAround(String place, float x, float y) {
    ArrayList<Place> found = new ArrayList<Place>();
    String full = SearchText.expandAbbreviations(place); // "main st" -> "main street"
    if (SearchText.kindsFor(place) == null) {
      for (Place p : search(place, 200, x, y)) {
        if (metresTo(p, x, y) <= 30000 && SearchText.matchTier(full, p.name) >= 0) found.add(p);
      }
    }
    ArrayList<Place> close = fuzzyAround(full, x, y, 15000f, true);
    addUnique(found, close, 400);
    sortByFit(found, full, x, y);
    while (found.size() > 60) found.remove(found.size() - 1);
    return found;
  }

  private void sortByFit(ArrayList<Place> list, final String place, final float x, final float y) {
    final String want = SearchText.normalize(place);
    final boolean street = SearchText.looksLikeStreet(place);
    final HashMap<String, Integer> tiers = new HashMap<String, Integer>();
    for (Place p : list) if (!tiers.containsKey(p.name)) tiers.put(p.name, SearchText.matchTier(place, p.name));
    java.util.Collections.sort(list, new java.util.Comparator<Place>() {
      @Override public int compare(Place a, Place b) {
        int c = tiers.get(a.name) - tiers.get(b.name);
        return c != 0 ? c : Float.compare(cost(a), cost(b));
      }

      // The place itself ("H-E-B") before its car wash or pharmacy next door.
      private float cost(Place p) {
        return metresTo(p, x, y) + (SearchText.normalize(p.name).equals(want) ? 0 : 800)
            + (street && p.kind != 9 ? 5000 : 0);
      }
    });
  }

  /**
   * Places of interest within radiusM of (x, y) whose names fit query, including typos and names
   * that sound alike. With anyFit false, only those the plain search could not have found.
   */
  private ArrayList<Place> fuzzyAround(String query, float x, float y, float radiusM, boolean anyFit) {
    ArrayList<Place> out = new ArrayList<Place>();
    String q = SearchText.normalize(query);
    if (q.length() < 2) return out;
    String qSound = SearchText.soundKey(q);
    int[] kinds = SearchText.kindsFor(query);
    NearbyPois pois = nearbyPois(x, y, radiusM);
    HashMap<Integer, Integer> tierByName = new HashMap<Integer, Integer>();
    for (int i = 0; i < pois.count; i++) {
      int n = pois.name[i];
      if (kinds != null) {
        if (!SearchText.contains(kinds, pois.kind[i])) continue;
        Place p = new Place();
        p.name = name(n);
        p.kind = pois.kind[i];
        p.x = pois.x[i];
        p.y = pois.y[i];
        if (metresTo(p, x, y) <= radiusM) out.add(p);
        continue;
      }
      Integer tier = tierByName.get(n);
      if (tier == null) {
        SearchText.NameInfo info = pois.info(this, n);
        tier = info == null ? -1 : SearchText.tier(q, qSound, info);
        if (!anyFit && tier >= 0 && SearchText.score(q, info.norm, qSound, info.sound) >= 0.85) tier = -1;
        tierByName.put(n, tier);
      }
      if (tier < 0) continue;
      Place p = new Place();
      p.name = name(n);
      p.kind = pois.kind[i];
      p.x = pois.x[i];
      p.y = pois.y[i];
      if (metresTo(p, x, y) <= radiusM) out.add(p);
    }
    sortByFit(out, query, x, y);
    while (out.size() > 300) out.remove(out.size() - 1);
    return out;
  }

  /** Places of interest of the tiles around a spot: name, kind and position only. */
  private static final class NearbyPois {
    int key = Integer.MIN_VALUE, count;
    int[] name = new int[0];
    byte[] kind = new byte[0];
    float[] x = new float[0], y = new float[0];
    // Names prepared for matching, kept while the search stays in this area.
    private final HashMap<Integer, SearchText.NameInfo> infos = new HashMap<Integer, SearchText.NameInfo>();

    synchronized SearchText.NameInfo info(MapData m, int n) {
      SearchText.NameInfo i = infos.get(n);
      if (i == null && !infos.containsKey(n)) {
        String nm = m.name(n);
        i = nm == null || nm.length() == 0 ? null : new SearchText.NameInfo(nm);
        infos.put(n, i);
      }
      return i;
    }

    void add(int n, byte k, float px, float py) {
      if (count == name.length) {
        int cap = Math.max(256, count * 2);
        name = java.util.Arrays.copyOf(name, cap);
        kind = java.util.Arrays.copyOf(kind, cap);
        x = java.util.Arrays.copyOf(x, cap);
        y = java.util.Arrays.copyOf(y, cap);
      }
      name[count] = n;
      kind[count] = k;
      x[count] = px;
      y[count] = py;
      count++;
    }
  }

  private NearbyPois lastPois;

  /**
   * Reads the places of interest of the tiles within radiusM of (x, y) without keeping their roads,
   * so a search doesn't push the map's tiles out of memory. The last area is reused while typing.
   */
  private NearbyPois nearbyPois(float x, float y, float radiusM) {
    int key = tileRow(latOf(y)) * cols + tileCol(lonOf(x));
    key = key * 64 + (int) (radiusM / 1000);
    synchronized (this) {
      if (lastPois != null && lastPois.key == key) return lastPois;
    }
    // The lock is only held to look at the tile cache, so drawing isn't held up by the reads.
    NearbyPois out = new NearbyPois();
    for (int t : tilesAround(x, y, radiusM)) {
      if (!tileHasData(t)) continue;
      Layer l;
      synchronized (this) {
        l = tiles.get(t);
      }
      if (l != null) {
        for (int i = 0; i < l.poiCount; i++) out.add(l.poiName[i], l.poiKind[i], l.poiX[i], l.poiY[i]);
        continue;
      }
      try {
        byte[] b = new byte[tileLen[t]];
        src.read(tileDataOff + (tileOff[t] & 0xFFFFFFFFL), b, b.length);
        Reader r = new Reader(b);
        int n = r.varint();
        for (int w = 0; w < n; w++) {
          r.pos += 3;
          r.varint();
          int count = r.varint();
          for (int i = 0; i < count; i++) {
            r.skipVarint();
            r.skipVarint();
            r.skipVarint();
          }
        }
        int pc = r.varint();
        for (int i = 0; i < pc; i++) {
          int nm = r.varint();
          int la = r.varint(), lo = r.varint();
          out.add(nm, b[r.pos++], (float) projX(minLon + lo * Q), (float) projY(minLat + la * Q));
        }
      } catch (IOException e) {
        // skip this tile; not remembered, so the next search tries again
        key = Integer.MIN_VALUE;
      } catch (RuntimeException e) {
        key = Integer.MIN_VALUE;
      }
    }
    out.key = key;
    if (key != Integer.MIN_VALUE) {
      synchronized (this) {
        lastPois = out;
      }
    }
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
    if (h[0] != 'K' || h[1] != 'L' || h[2] != 'M' || h[3] != '5') throw new IOException("Not a map file");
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
    m.buildingCount = r.s32();
    m.namesIndexOff = r.s64();
    m.namesBlobOff = r.s64();
    m.majorOff = r.s64();
    m.tileIndexOff = r.s64();
    m.tileDataOff = r.s64();
    m.searchIndexOff = r.s64();
    m.searchBlobOff = r.s64();
    m.bldIndexOff = r.s64();
    m.bldDataOff = r.s64();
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
    src.read(m.bldIndexOff, ti, ti.length);
    m.bldOff = new int[nt];
    m.bldLen = new int[nt];
    for (int i = 0; i < nt; i++) {
      m.bldOff[i] = readInt(ti, i * 8);
      m.bldLen[i] = readInt(ti, i * 8 + 4);
    }

    // Size the caches from the memory Android gives this app (largeHeap): a busy city road tile is
    // a few MB in memory, a dense building tile about 3 MB.
    byte[] mb = new byte[(int) (m.tileIndexOff - m.majorOff)];
    src.read(m.majorOff, mb, mb.length);
    m.major = m.parseLayer(new Reader(mb), -1);
    mb = null;
    m.buildGrid();
    m.sizeCaches();
    return m;
  }

  /**
   * Sizes the tile caches from the memory left once the main roads are loaded (about 40 MB for
   * Texas). A busy road tile is up to about 1.2 MB in memory and a dense building tile about 2 MB;
   * most are far smaller. Roads get a quarter of what is left, buildings a tenth.
   */
  private void sizeCaches() {
    Runtime rt = Runtime.getRuntime();
    long used = rt.totalMemory() - rt.freeMemory();
    double freeMb = (rt.maxMemory() - used) / (1024.0 * 1024.0);
    maxTiles = (int) Math.max(4, Math.min(16, freeMb * 0.25 / 1.2));
    maxBuildingTiles = (int) Math.max(1, Math.min(6, freeMb * 0.10 / 2.0));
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
