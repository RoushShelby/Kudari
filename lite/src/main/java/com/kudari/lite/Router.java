package com.kudari.lite;

import java.util.Arrays;

/**
 * Offline A* routing on the {@link MapData} road graph, fastest route by posted (or typical) speed.
 * Respects one-way streets. Arrays are reused between searches to keep garbage low on old phones.
 */
final class Router {

  /** A computed route as a polyline in projected metres. */
  static final class Route {
    float[] x, y;
    int[] segWay;     // way of the segment from point i to i+1
    float[] cum;      // real metres from the start to point i
    float totalM, totalSec;
    int size;
  }

  private static final float MAX_MPS = 75 * 0.44704f;
  private static final float MIN_COS = 0.80f; // cos(36.6 deg), keeps the A* estimate optimistic in Texas

  private final MapData m;
  private final float[] g;
  private final int[] stamp, parentJ, parentWay, parentFrom, parentTo;
  private int gen;
  private int[] heapNode = new int[4096];
  private float[] heapKey = new float[4096];
  private int heapSize;

  Router(MapData m) {
    this.m = m;
    int n = m.junctionCount;
    g = new float[n];
    stamp = new int[n];
    parentJ = new int[n];
    parentWay = new int[n];
    parentFrom = new int[n];
    parentTo = new int[n];
  }

  private static int prevJunction(int[] junc, int seg) {
    for (int k = seg; k >= 0; k--) if (junc[k] >= 0) return k;
    return 0;
  }

  private static int nextJunction(int[] junc, int seg) {
    for (int k = seg + 1; k < junc.length; k++) if (junc[k] >= 0) return k;
    return junc.length - 1;
  }

  /** Real metres along way w between point indices a and b (any order). */
  private float lengthAlong(int w, int a, int b) {
    if (a > b) {
      int t = a;
      a = b;
      b = t;
    }
    float[] p = m.wayPts[w];
    float s = 0;
    for (int i = a; i < b; i++) s += (float) Math.hypot(p[i * 2 + 2] - p[i * 2], p[i * 2 + 3] - p[i * 2 + 1]);
    return s * m.wayCos[w];
  }

  /** Fastest route between two snapped road positions, or null if there is none. */
  Route route(MapData.Snap from, MapData.Snap to) {
    gen++;
    heapSize = 0;
    int fw = from.way, tw = to.way;
    int[] fj = m.wayJunc[fw], tj = m.wayJunc[tw];
    int fFlags = m.wayFlags[fw], tFlags = m.wayFlags[tw];
    float fMps = m.wayMps(fw), tMps = m.wayMps(tw);

    float bestTotal = Float.MAX_VALUE;
    int bestEnd = -1; // junction index we finish from, or -2 for a direct route on one way

    // Same stretch of one road: drive straight there if the direction is allowed.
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

    // Start: the junctions reachable from the start point along its road.
    float tx = to.x, ty = to.y;
    if ((fFlags & MapData.ONEWAY_BACK) == 0) {
      float c = (partial(fw, from.seg, from.t, false) + lengthAlong(fw, from.seg + 1, fNext)) / fMps;
      relax(fj[fNext], c, -1, fw, -1, fNext, tx, ty);
    }
    if ((fFlags & MapData.ONEWAY_FWD) == 0) {
      float c = (partial(fw, from.seg, from.t, true) + lengthAlong(fw, fPrev, from.seg)) / fMps;
      relax(fj[fPrev], c, -1, fw, -1, fPrev, tx, ty);
    }

    while (heapSize > 0) {
      int j = heapNode[0];
      float f = heapKey[0];
      pop();
      if (f >= bestTotal) break;
      float gj = g[j];
      if (f > gj + heuristic(j, tx, ty) + 0.01f) continue; // stale entry
      if (j == endA && endACost >= 0 && gj + endACost < bestTotal) {
        bestTotal = gj + endACost;
        bestEnd = j;
      }
      if (j == endB && endBCost >= 0 && gj + endBCost < bestTotal) {
        bestTotal = gj + endBCost;
        bestEnd = j;
      }
      for (int o = m.occStart[j]; o < m.occStart[j + 1]; o++) {
        int w = m.occWay[o], i = m.occPt[o];
        int flags = m.wayFlags[w];
        int[] junc = m.wayJunc[w];
        float mps = m.wayMps(w);
        if ((flags & MapData.ONEWAY_BACK) == 0 && i + 1 < junc.length) {
          int k = i + 1;
          while (junc[k] < 0) k++;
          relax(junc[k], gj + lengthAlong(w, i, k) / mps, j, w, i, k, tx, ty);
        }
        if ((flags & MapData.ONEWAY_FWD) == 0 && i > 0) {
          int k = i - 1;
          while (junc[k] < 0) k--;
          relax(junc[k], gj + lengthAlong(w, i, k) / mps, j, w, i, k, tx, ty);
        }
      }
    }
    if (bestEnd == -1) return null;
    return build(from, to, bestEnd, bestTotal, tPrev, tNext, endA);
  }

  /** Real metres from the snapped point to the segment's start (toStart) or end point. */
  private float partial(int w, int seg, float t, boolean toStart) {
    float[] p = m.wayPts[w];
    float len = (float) Math.hypot(p[seg * 2 + 2] - p[seg * 2], p[seg * 2 + 3] - p[seg * 2 + 1]) * m.wayCos[w];
    return toStart ? len * t : len * (1 - t);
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

  private float heuristic(int j, float tx, float ty) {
    return (float) Math.hypot(m.junX[j] - tx, m.junY[j] - ty) * MIN_COS / MAX_MPS;
  }

  private void relax(int j, float cost, int fromJ, int way, int fromPt, int toPt, float tx, float ty) {
    if (stamp[j] == gen && g[j] <= cost) return;
    stamp[j] = gen;
    g[j] = cost;
    parentJ[j] = fromJ;
    parentWay[j] = way;
    parentFrom[j] = fromPt;
    parentTo[j] = toPt;
    push(j, cost + heuristic(j, tx, ty));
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

  /** Points of way w from index a to b, excluding a, including b. */
  private void addAlong(int w, int a, int b) {
    float[] p = m.wayPts[w];
    if (b > a) for (int i = a + 1; i <= b; i++) add(p[i * 2], p[i * 2 + 1], w);
    else for (int i = a - 1; i >= b; i--) add(p[i * 2], p[i * 2 + 1], w);
  }

  private Route build(MapData.Snap from, MapData.Snap to, int endJ, float totalSec, int tPrev, int tNext, int endA) {
    bn = 0;
    add(from.x, from.y, from.way);
    if (endJ == -2) {
      // Direct along one way.
      int w = from.way;
      boolean forward = to.seg > from.seg || (to.seg == from.seg && to.t >= from.t);
      if (forward) addAlong(w, from.seg, to.seg);
      else addAlong(w, from.seg + 1, to.seg + 1);
      add(to.x, to.y, w);
    } else {
      // Walk parents back from the end junction.
      int count = 0;
      for (int j = endJ; j >= 0; j = parentJ[j]) count++;
      int[] chain = new int[count];
      int c = count;
      for (int j = endJ; j >= 0; j = parentJ[j]) chain[--c] = j;
      // First edge: from the start point to chain[0] along the start way.
      int first = chain[0];
      int fw = parentWay[first], fTo = parentTo[first];
      if (fTo > from.seg) addAlong(fw, from.seg, fTo);
      else addAlong(fw, from.seg + 1, fTo);
      for (int i = 1; i < count; i++) {
        int j = chain[i];
        addAlong(parentWay[j], parentFrom[j], parentTo[j]);
      }
      // Last piece: from the end junction to the destination point.
      int tw = to.way;
      if (endJ == endA) addAlong(tw, tPrev, to.seg);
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
      float cos = m.wayCos[r.segWay[i - 1]];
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
