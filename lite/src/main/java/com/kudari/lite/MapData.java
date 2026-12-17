package com.kudari.lite;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Offline road map read from assets/map.klm (written by lite/tools/build_map.py).
 * Coordinates are projected to Web Mercator metres, relative to the map's north-west corner,
 * with y growing south, so the view can draw them with a plain scale and offset.
 */
final class MapData {
  static final int CLASSES = 6;
  private static final double R = 6378137.0;
  private static final double Q = 1e-5;

  String name;
  double minLat, minLon, maxLat, maxLon;
  double dMinLat, dMinLon, dMaxLat, dMaxLon;

  int wayCount;
  byte[] wayClass;
  float[][] wayPts;   // x0, y0, x1, y1, ...
  float[] wayBox;     // minX, minY, maxX, maxY per way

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

  static MapData load(InputStream in) throws IOException {
    byte[] b = readAll(in);
    Reader r = new Reader(b);
    if (b.length < 4 || b[0] != 'K' || b[1] != 'L' || b[2] != 'M' || b[3] != '2') throw new IOException("Not a map file");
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

    int n = r.s32();
    m.wayCount = n;
    m.wayClass = new byte[n];
    m.wayPts = new float[n][];
    m.wayBox = new float[n * 4];

    for (int w = 0; w < n; w++) {
      m.wayClass[w] = b[r.pos++];
      int count = r.varint();
      float[] pts = new float[count * 2];
      int la = r.varint();
      int lo = r.varint();
      float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
      for (int i = 0; i < count; i++) {
        if (i > 0) {
          la += r.zigzag();
          lo += r.zigzag();
        }
        float x = (float) m.projX(m.minLon + lo * Q);
        float y = (float) m.projY(m.minLat + la * Q);
        pts[i * 2] = x;
        pts[i * 2 + 1] = y;
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
      m.wayPts[w] = pts;
      m.wayBox[w * 4] = minX;
      m.wayBox[w * 4 + 1] = minY;
      m.wayBox[w * 4 + 2] = maxX;
      m.wayBox[w * 4 + 3] = maxY;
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

  private static int clamp(int v, int n) {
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
