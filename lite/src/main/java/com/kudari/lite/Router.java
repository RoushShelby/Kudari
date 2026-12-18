package com.kudari.lite;

import java.util.Arrays;

/**
 * Offline A* routing on the {@link MapData} road graph, fastest route by posted (or typical) speed.
 * Respects one-way streets. Major roads are used everywhere; minor roads (read from tiles on demand)
 * only within a radius of the start and the destination, which keeps long trips within an old
 * phone's memory. If that finds nothing, it tries again with a bigger radius.
 */
final class Router {

  /** A computed route as a polyline in projected metres. */
  static final class Route {
    float[] x, y;
    int[] segWay;     // way ref of the segment from point i to i+1
    float[] cum;      // real metres from the start to point i
    float totalM, totalSec;
    int size;
  }

  static final class TooLongException extends RuntimeException {
  }

  private static final float MAX_MPS = 75 * 0.44704f;
  private static final float MIN_COS = 0.80f; // cos(36.6 deg), keeps the A* estimate optimistic in Texas
  private static final int MAX_STATES = 700000;

  private final MapData m;

  /** Whether dirt and ranch roads (class 7) may be used. Off by default: many are gated or private. */
  volatile boolean useTracks;

  // Search state per visited junction, found through an open-addressing hash.
  private int[] hashKeys = new int[1 << 16];
  private int[] hashVals = new int[1 << 16];
  private int stateCount;
  private int[] sJ = new int[1 << 14], sParent = new int[1 << 14], sWay = new int[1 << 14];
  private int[] sFrom = new int[1 << 14], sTo = new int[1 << 14];
  private float[] sG = new float[1 << 14], sX = new float[1 << 14], sY = new float[1 << 14];
  private int[] heapNode = new int[4096];
  private float[] heapKey = new float[4096];
  private int heapSize;

  // Current search.
  private float tx, ty, sx0, sy0, minorRadiusMerc;

  Router(MapData m) {
    this.m = m;
  }

  /** Point index of the last junction at or before point seg on way w. */
  private static int prevJunction(MapData.Layer l, int w, int seg) {
    int best = 0;
    for (int g = l.jStart[w]; g < l.jStart[w + 1]; g++) {
      if (l.jPt[g] <= seg) best = l.jPt[g];
      else break;
    }
    return best;
  }

  /** Point index of the first junction after point seg on way w. */
  private static int nextJunction(MapData.Layer l, int w, int seg) {
    for (int g = l.jStart[w]; g < l.jStart[w + 1]; g++) if (l.jPt[g] > seg) return l.jPt[g];
    return l.count(w) - 1;
  }

  /** Junction id at point index pt of way w (it must be a junction). */
  private static int junctionAt(MapData.Layer l, int w, int pt) {
    for (int g = l.jStart[w]; g < l.jStart[w + 1]; g++) if (l.jPt[g] == pt) return l.jId[g];
    return -1;
  }

  /** Real metres along way w between point indices a and b (any order). */
  private float lengthAlong(MapData.Layer l, int w, int a, int b) {
    if (a > b) {
      int t = a;
      a = b;
      b = t;
    }
    int o = l.start[w];
    float[] px = l.px, py = l.py;
    float s = 0;
    for (int i = o + a; i < o + b; i++) s += (float) Math.hypot(px[i + 1] - px[i], py[i + 1] - py[i]);
    return s * m.cosAt(py[o + a]);
  }

  /** Real metres from the snapped point to the segment's start (toStart) or end point. */
  private float partial(MapData.Layer l, int w, int seg, float t, boolean toStart) {
    int i = l.start[w] + seg;
    float len = (float) Math.hypot(l.px[i + 1] - l.px[i], l.py[i + 1] - l.py[i]) * m.cosAt(l.py[i]);
    return toStart ? len * t : len * (1 - t);
  }

  /** Fastest route between two snapped road positions, or null if there is none. */
  Route route(MapData.Snap from, MapData.Snap to) {
    Route r = route(from, to, 4000);
    if (r == null) r = route(from, to, 15000);
    if (r == null) r = route(from, to, 40000);
    return r;
  }

  private Route route(MapData.Snap from, MapData.Snap to, float minorRadiusM) {
    resetState();
    final MapData.Layer fl = m.layerOf(from.way), tl = m.layerOf(to.way);
    final int fw = MapData.localOf(from.way), tw = MapData.localOf(to.way);
    int fFlags = fl.flags[fw], tFlags = tl.flags[tw];
    float fMps = MapData.mps(fl, fw), tMps = MapData.mps(tl, tw);
    tx = to.x;
    ty = to.y;
    sx0 = from.x;
    sy0 = from.y;
    minorRadiusMerc = minorRadiusM / m.cosAt(from.y);

    float bestTotal = Float.MAX_VALUE;
    int bestEnd = -1; // state we finish from, or -2 for a direct route on one road

    int fPrev = prevJunction(fl, fw, from.seg), fNext = nextJunction(fl, fw, from.seg);
    int tPrev = prevJunction(tl, tw, to.seg), tNext = nextJunction(tl, tw, to.seg);
    if (from.way == to.way && fPrev == tPrev) {
      boolean forward = to.seg > from.seg || (to.seg == from.seg && to.t >= from.t);
      if (forward ? (fFlags & MapData.ONEWAY_BACK) == 0 : (fFlags & MapData.ONEWAY_FWD) == 0) {
        bestTotal = directLength(fl, fw, from, to) / fMps;
        bestEnd = -2;
      }
    }

    // Finish costs from the destination stretch's two junctions.
    int endA = junctionAt(tl, tw, tPrev), endB = junctionAt(tl, tw, tNext);
    float endACost = (tFlags & MapData.ONEWAY_BACK) == 0
        ? (lengthAlong(tl, tw, tPrev, to.seg) + partial(tl, tw, to.seg, to.t, true)) / tMps : -1;
    float endBCost = (tFlags & MapData.ONEWAY_FWD) == 0
        ? (lengthAlong(tl, tw, to.seg + 1, tNext) + partial(tl, tw, to.seg, to.t, false)) / tMps : -1;

    int fo = fl.start[fw];
    if ((fFlags & MapData.ONEWAY_BACK) == 0) {
      float c = (partial(fl, fw, from.seg, from.t, false) + lengthAlong(fl, fw, from.seg + 1, fNext)) / fMps;
      relax(junctionAt(fl, fw, fNext), fl.px[fo + fNext], fl.py[fo + fNext], c, -1, from.way, -1, fNext);
    }
    if ((fFlags & MapData.ONEWAY_FWD) == 0) {
      float c = (partial(fl, fw, from.seg, from.t, true) + lengthAlong(fl, fw, fPrev, from.seg)) / fMps;
      relax(junctionAt(fl, fw, fPrev), fl.px[fo + fPrev], fl.py[fo + fPrev], c, -1, from.way, -1, fPrev);
    }

    final int[] curState = new int[1];
    MapData.OccVisitor visitor = new MapData.OccVisitor() {
      @Override public void visit(MapData.Layer l, int w, int g) {
        if (!useTracks && l.cls[w] == MapData.CLASS_TRACK) return;
        int s = curState[0];
        float gj = sG[s];
        int flags = l.flags[w];
        float mps = MapData.mps(l, w);
        int ref = MapData.refOf(l, w);
        int i = l.jPt[g], o = l.start[w];
        if ((flags & MapData.ONEWAY_BACK) == 0 && g + 1 < l.jStart[w + 1]) {
          int k = l.jPt[g + 1];
          relax(l.jId[g + 1], l.px[o + k], l.py[o + k], gj + lengthAlong(l, w, i, k) / mps, s, ref, i, k);
        }
        if ((flags & MapData.ONEWAY_FWD) == 0 && g > l.jStart[w]) {
          int k = l.jPt[g - 1];
          relax(l.jId[g - 1], l.px[o + k], l.py[o + k], gj + lengthAlong(l, w, i, k) / mps, s, ref, i, k);
        }
      }
    };

    while (heapSize > 0) {
      int s = heapNode[0];
      float f = heapKey[0];
      pop();
      if (f >= bestTotal) break;
      float gj = sG[s];
      if (f > gj + heuristic(sX[s], sY[s]) + 0.01f) continue; // stale entry
      int j = sJ[s];
      if (j == endA && endACost >= 0 && gj + endACost < bestTotal) {
        bestTotal = gj + endACost;
        bestEnd = s;
      }
      if (j == endB && endBCost >= 0 && gj + endBCost < bestTotal) {
        bestTotal = gj + endBCost;
        bestEnd = s;
      }
      float x = sX[s], y = sY[s];
      boolean minor = Math.hypot(x - sx0, y - sy0) < minorRadiusMerc || Math.hypot(x - tx, y - ty) < minorRadiusMerc;
      curState[0] = s;
      m.forEachOcc(j, x, y, minor, visitor);
    }
    if (bestEnd == -1) return null;
    boolean endAtA = bestEnd >= 0 && sJ[bestEnd] == endA
        && (sJ[bestEnd] != endB || sG[bestEnd] + endACost <= bestTotal + 0.01f);
    return build(from, to, bestEnd, bestTotal, tPrev, tNext, endAtA);
  }

  private float directLength(MapData.Layer l, int w, MapData.Snap a, MapData.Snap b) {
    MapData.Snap lo = a, hi = b;
    if (b.seg < a.seg || (b.seg == a.seg && b.t < a.t)) {
      lo = b;
      hi = a;
    }
    if (lo.seg == hi.seg) return Math.abs(hi.t - lo.t) * partial(l, w, lo.seg, 0, false);
    return partial(l, w, lo.seg, lo.t, false) + lengthAlong(l, w, lo.seg + 1, hi.seg) + partial(l, w, hi.seg, hi.t, true);
  }

  private float heuristic(float x, float y) {
    return (float) Math.hypot(x - tx, y - ty) * MIN_COS / MAX_MPS;
  }

  // ---------- State ----------

  private void resetState() {
    Arrays.fill(hashKeys, -1);
    stateCount = 0;
    heapSize = 0;
  }

  private int slot(int j, int mask) {
    return (j * 0x9E3779B1) >>> 7 & mask;
  }

  private int find(int j) {
    int mask = hashKeys.length - 1;
    int h = slot(j, mask);
    while (true) {
      int k = hashKeys[h];
      if (k == -1) return -1;
      if (k == j) return hashVals[h];
      h = (h + 1) & mask;
    }
  }

  private void insert(int j, int s) {
    if (stateCount * 2 >= hashKeys.length) rehash();
    int mask = hashKeys.length - 1;
    int h = slot(j, mask);
    while (hashKeys[h] != -1) h = (h + 1) & mask;
    hashKeys[h] = j;
    hashVals[h] = s;
  }

  private void rehash() {
    int[] oldK = hashKeys, oldV = hashVals;
    hashKeys = new int[oldK.length * 2];
    hashVals = new int[oldK.length * 2];
    Arrays.fill(hashKeys, -1);
    int mask = hashKeys.length - 1;
    for (int i = 0; i < oldK.length; i++) {
      if (oldK[i] == -1) continue;
      int h = slot(oldK[i], mask);
      while (hashKeys[h] != -1) h = (h + 1) & mask;
      hashKeys[h] = oldK[i];
      hashVals[h] = oldV[i];
    }
  }

  private void relax(int j, float x, float y, float cost, int parent, int way, int fromPt, int toPt) {
    int s = find(j);
    if (s >= 0 && sG[s] <= cost) return;
    if (s < 0) {
      if (stateCount >= MAX_STATES) throw new TooLongException();
      s = stateCount;
      if (s == sJ.length) growStates();
      stateCount++;
      insert(j, s);
      sJ[s] = j;
    }
    sG[s] = cost;
    sX[s] = x;
    sY[s] = y;
    sParent[s] = parent;
    sWay[s] = way;
    sFrom[s] = fromPt;
    sTo[s] = toPt;
    push(s, cost + heuristic(x, y));
  }

  private void growStates() {
    int n = sJ.length * 2;
    sJ = Arrays.copyOf(sJ, n);
    sParent = Arrays.copyOf(sParent, n);
    sWay = Arrays.copyOf(sWay, n);
    sFrom = Arrays.copyOf(sFrom, n);
    sTo = Arrays.copyOf(sTo, n);
    sG = Arrays.copyOf(sG, n);
    sX = Arrays.copyOf(sX, n);
    sY = Arrays.copyOf(sY, n);
  }

  // ---------- Building the polyline ----------

  private float[] bx = new float[1024], by = new float[1024];
  private int[] bw = new int[1024];
  private int bn;

  private void add(float x, float y, int way) {
    if (bn == bx.length) {
      bx = Arrays.copyOf(bx, bn * 2);
      by = Arrays.copyOf(by, bn * 2);
      bw = Arrays.copyOf(bw, bn * 2);
    }
    if (bn > 0) bw[bn - 1] = way; // the segment ending here belongs to this way
    bx[bn] = x;
    by[bn] = y;
    bw[bn] = way;
    bn++;
  }

  /** Points of way ref from index a to b, excluding a, including b. */
  private void addAlong(int ref, int a, int b) {
    MapData.Layer l = m.layerOf(ref);
    int o = l.start[MapData.localOf(ref)];
    if (b > a) for (int i = a + 1; i <= b; i++) add(l.px[o + i], l.py[o + i], ref);
    else for (int i = a - 1; i >= b; i--) add(l.px[o + i], l.py[o + i], ref);
  }

  private Route build(MapData.Snap from, MapData.Snap to, int endS, float totalSec, int tPrev, int tNext, boolean endAtA) {
    bn = 0;
    add(from.x, from.y, from.way);
    if (endS == -2) {
      int w = from.way;
      boolean forward = to.seg > from.seg || (to.seg == from.seg && to.t >= from.t);
      if (forward) addAlong(w, from.seg, to.seg);
      else addAlong(w, from.seg + 1, to.seg + 1);
      add(to.x, to.y, w);
    } else {
      int count = 0;
      for (int s = endS; s >= 0; s = sParent[s]) count++;
      int[] chain = new int[count];
      int c = count;
      for (int s = endS; s >= 0; s = sParent[s]) chain[--c] = s;
      int first = chain[0];
      int fw = sWay[first], fTo = sTo[first];
      if (fTo > from.seg) addAlong(fw, from.seg, fTo);
      else addAlong(fw, from.seg + 1, fTo);
      for (int i = 1; i < count; i++) {
        int s = chain[i];
        addAlong(sWay[s], sFrom[s], sTo[s]);
      }
      int tw = to.way;
      if (endAtA) addAlong(tw, tPrev, to.seg);
      else addAlong(tw, tNext, to.seg + 1);
      add(to.x, to.y, tw);
    }

    Route r = new Route();
    r.size = bn;
    r.x = Arrays.copyOf(bx, bn);
    r.y = Arrays.copyOf(by, bn);
    r.segWay = Arrays.copyOf(bw, bn);
    r.cum = new float[bn];
    for (int i = 1; i < bn; i++) {
      float cos = m.cosAt(r.y[i]);
      r.cum[i] = r.cum[i - 1] + (float) Math.hypot(r.x[i] - r.x[i - 1], r.y[i] - r.y[i - 1]) * cos;
    }
    r.totalM = r.cum[bn - 1];
    r.totalSec = totalSec;
    return r;
  }

  // ---------- Binary heap ----------

  private void push(int node, float key) {
    if (heapSize == heapNode.length) {
      heapNode = Arrays.copyOf(heapNode, heapSize * 2);
      heapKey = Arrays.copyOf(heapKey, heapSize * 2);
    }
    int i = heapSize++;
    while (i > 0) {
      int p = (i - 1) >> 1;
      if (heapKey[p] <= key) break;
      heapNode[i] = heapNode[p];
      heapKey[i] = heapKey[p];
      i = p;
    }
    heapNode[i] = node;
    heapKey[i] = key;
  }

  private void pop() {
    int lastNode = heapNode[--heapSize];
    float lastKey = heapKey[heapSize];
    int i = 0;
    while (true) {
      int l = i * 2 + 1;
      if (l >= heapSize) break;
      int r = l + 1;
      int c = (r < heapSize && heapKey[r] < heapKey[l]) ? r : l;
      if (heapKey[c] >= lastKey) break;
      heapNode[i] = heapNode[c];
      heapKey[i] = heapKey[c];
      i = c;
    }
    if (heapSize > 0) {
      heapNode[i] = lastNode;
      heapKey[i] = lastKey;
    }
  }
}
