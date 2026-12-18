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

  private static int prevJunction(int[] junc, int seg) {
    for (int k = seg; k >= 0; k--) if (junc[k] >= 0) return k;
    return 0;
  }

  private static int nextJunction(int[] junc, int seg) {
    for (int k = seg + 1; k < junc.length; k++) if (junc[k] >= 0) return k;
    return junc.length - 1;
  }

  /** Real metres along way ref between point indices a and b (any order). */
  private float lengthAlong(int ref, int a, int b) {
    if (a > b) {
      int t = a;
      a = b;
      b = t;
    }
    float[] p = m.pts(ref);
    float s = 0;
    for (int i = a; i < b; i++) s += (float) Math.hypot(p[i * 2 + 2] - p[i * 2], p[i * 2 + 3] - p[i * 2 + 1]);
    return s * m.cos(ref);
  }

  /** Real metres from the snapped point to the segment's start (toStart) or end point. */
  private float partial(int ref, int seg, float t, boolean toStart) {
    float[] p = m.pts(ref);
    float len = (float) Math.hypot(p[seg * 2 + 2] - p[seg * 2], p[seg * 2 + 3] - p[seg * 2 + 1]) * m.cos(ref);
    return toStart ? len * t : len * (1 - t);
  }

  /** Fastest route between two snapped road positions, or null if there is none. */
  Route route(MapData.Snap from, MapData.Snap to) {
    Route r = route(from, to, 15000);
    if (r == null) r = route(from, to, 60000);
    return r;
  }

  private Route route(MapData.Snap from, MapData.Snap to, float minorRadiusM) {
    resetState();
    int fw = from.way, tw = to.way;
    int[] fj = m.junc(fw), tj = m.junc(tw);
    int fFlags = m.flags(fw), tFlags = m.flags(tw);
    float fMps = m.mps(fw), tMps = m.mps(tw);
    tx = to.x;
    ty = to.y;
    sx0 = from.x;
    sy0 = from.y;
    minorRadiusMerc = minorRadiusM / m.cosAt(from.y);

    float bestTotal = Float.MAX_VALUE;
    int bestEnd = -1; // state we finish from, or -2 for a direct route on one road

    int fPrev = prevJunction(fj, from.seg), fNext = nextJunction(fj, from.seg);
    int tPrev = prevJunction(tj, to.seg), tNext = nextJunction(tj, to.seg);
    if (fw == tw && fPrev == tPrev) {
      boolean forward = to.seg > from.seg || (to.seg == from.seg && to.t >= from.t);
      if (forward ? (fFlags & MapData.ONEWAY_BACK) == 0 : (fFlags & MapData.ONEWAY_FWD) == 0) {
        bestTotal = directLength(from, to) / fMps;
        bestEnd = -2;
      }
    }

    // Finish costs from the destination stretch's two junctions.
    int endA = tj[tPrev], endB = tj[tNext];
    float endACost = (tFlags & MapData.ONEWAY_BACK) == 0
        ? (lengthAlong(tw, tPrev, to.seg) + partial(tw, to.seg, to.t, true)) / tMps : -1;
    float endBCost = (tFlags & MapData.ONEWAY_FWD) == 0
        ? (lengthAlong(tw, to.seg + 1, tNext) + partial(tw, to.seg, to.t, false)) / tMps : -1;

    float[] fp = m.pts(fw);
    if ((fFlags & MapData.ONEWAY_BACK) == 0) {
      float c = (partial(fw, from.seg, from.t, false) + lengthAlong(fw, from.seg + 1, fNext)) / fMps;
      relax(fj[fNext], fp[fNext * 2], fp[fNext * 2 + 1], c, -1, fw, -1, fNext);
    }
    if ((fFlags & MapData.ONEWAY_FWD) == 0) {
      float c = (partial(fw, from.seg, from.t, true) + lengthAlong(fw, fPrev, from.seg)) / fMps;
      relax(fj[fPrev], fp[fPrev * 2], fp[fPrev * 2 + 1], c, -1, fw, -1, fPrev);
    }

    final int[] curState = new int[1];
    MapData.OccVisitor visitor = new MapData.OccVisitor() {
      @Override public void visit(int ref, int i) {
        int s = curState[0];
        float gj = sG[s];
        int flags = m.flags(ref);
        int[] junc = m.junc(ref);
        float[] p = m.pts(ref);
        float mps = m.mps(ref);
        if ((flags & MapData.ONEWAY_BACK) == 0 && i + 1 < junc.length) {
          int k = i + 1;
          while (junc[k] < 0) k++;
          relax(junc[k], p[k * 2], p[k * 2 + 1], gj + lengthAlong(ref, i, k) / mps, s, ref, i, k);
        }
        if ((flags & MapData.ONEWAY_FWD) == 0 && i > 0) {
          int k = i - 1;
          while (junc[k] < 0) k--;
          relax(junc[k], p[k * 2], p[k * 2 + 1], gj + lengthAlong(ref, i, k) / mps, s, ref, i, k);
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

  private float directLength(MapData.Snap a, MapData.Snap b) {
    MapData.Snap lo = a, hi = b;
    if (b.seg < a.seg || (b.seg == a.seg && b.t < a.t)) {
      lo = b;
      hi = a;
    }
    if (lo.seg == hi.seg) return Math.abs(hi.t - lo.t) * partial(a.way, lo.seg, 0, false);
    return partial(a.way, lo.seg, lo.t, false) + lengthAlong(a.way, lo.seg + 1, hi.seg) + partial(a.way, hi.seg, hi.t, true);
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
    float[] p = m.pts(ref);
    if (b > a) for (int i = a + 1; i <= b; i++) add(p[i * 2], p[i * 2 + 1], ref);
    else for (int i = a - 1; i >= b; i--) add(p[i * 2], p[i * 2 + 1], ref);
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
