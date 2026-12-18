package com.kudari.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Draws the offline road map with plain Canvas calls (works on Android 4.0).
 * One finger pans, two fingers zoom. North is always up.
 */
final class MapView extends View {

  interface Listener {
    void onFollowChanged(boolean following);

    /** Long press on the map, in projected metres. */
    void onLongPress(float x, float y);
  }

  // Smallest zoom (px per metre) at which each road class is drawn: motorway .. residential.
  private static final float[] MIN_SCALE = {0f, 0f, 0.0015f, 0.006f, 0.04f, 0.08f, 0.3f};
  private static final float POI_SCALE = 0.35f, POI_LABEL_SCALE = 0.7f;
  // Road width in metres, so roads grow as you zoom in, with a minimum in pixels.
  private static final float[] WIDTH_M = {16f, 14f, 12f, 10f, 8f, 6f, 4f};
  private static final float[] MIN_PX = {2.2f, 2f, 1.6f, 1.3f, 1f, 1f, 0.8f};
  private static final int[] COLOR = {
      0xFFFF8A3D, 0xFFFFB14D, 0xFFE8D27A, 0xFFBDBDBD, 0xFF9A9A9A, 0xFF6E6E6E, 0xFF4E4E4E};
  private static final float MIN_ZOOM = 0.0002f;
  private static final float MAX_ZOOM = 4f;

  private MapData map;
  private final Paint road = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint scaleText = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path arrow = new Path();
  private final ScaleGestureDetector scaleDetector;
  private final GestureDetector gestureDetector;
  private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint destPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private Router.Route route;
  private int routeFrom;  // first route point still ahead
  private boolean hasDest;
  private float destX, destY;
  private final float density;

  private float[] seg = new float[8192];
  private int[] stamp;
  private int frame;

  // View state in projected metres.
  private float cx, cy;
  private float scale = 0.12f;
  private boolean following = true;
  private Listener listener;

  // Position.
  private boolean hasFix;
  private float posX, posY, bearing;
  private boolean hasBearing;

  // Trip trail.
  private float[] trail = new float[1024];
  private int trailLen;

  private float lastX, lastY;
  private boolean dragging;

  MapView(Context context) {
    super(context);
    density = context.getResources().getDisplayMetrics().density;
    setBackgroundColor(0xFF161A1F);
    road.setStyle(Paint.Style.STROKE);
    road.setStrokeCap(Paint.Cap.ROUND);
    trailPaint.setStyle(Paint.Style.STROKE);
    trailPaint.setStrokeCap(Paint.Cap.ROUND);
    trailPaint.setColor(0xFFB388FF);
    routePaint.setStyle(Paint.Style.STROKE);
    routePaint.setStrokeCap(Paint.Cap.ROUND);
    routePaint.setColor(0xDD00C2FF);
    destPaint.setColor(0xFFFF3B30);
    trailPaint.setStrokeWidth(4 * density);
    dot.setColor(0xFF3DA9FF);
    dotRing.setColor(Color.WHITE);
    scaleText.setColor(0xFFAAAAAA);
    scaleText.setTextSize(12 * density);
    scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
      @Override public boolean onScale(ScaleGestureDetector d) {
        zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
        return true;
      }
    });
    gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
      @Override public void onLongPress(MotionEvent e) {
        if (map == null || scaleDetector.isInProgress() || dragging) return;
        float x = cx + (e.getX() - getWidth() / 2f) / scale;
        float y = cy + (e.getY() - getHeight() / 2f) / scale;
        if (listener != null) listener.onLongPress(x, y);
      }
    });
  }

  void setRoute(Router.Route r) {
    route = r;
    routeFrom = 0;
    invalidate();
  }

  void setRouteProgress(int segIdx) {
    routeFrom = segIdx;
  }

  void setDestination(boolean has, float x, float y) {
    hasDest = has;
    destX = x;
    destY = y;
    invalidate();
  }

  /** Zooms so the whole route fits on screen. */
  void showWholeRoute() {
    if (route == null || getWidth() == 0) return;
    float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
    for (int i = 0; i < route.size; i++) {
      minX = Math.min(minX, route.x[i]);
      maxX = Math.max(maxX, route.x[i]);
      minY = Math.min(minY, route.y[i]);
      maxY = Math.max(maxY, route.y[i]);
    }
    setFollowing(false);
    cx = (minX + maxX) / 2;
    cy = (minY + maxY) / 2;
    float sx = getWidth() * 0.8f / Math.max(1, maxX - minX), sy = getHeight() * 0.7f / Math.max(1, maxY - minY);
    scale = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, Math.min(sx, sy)));
    invalidate();
  }

  void setListener(Listener l) {
    listener = l;
  }

  void setMap(MapData m) {
    map = m;
    m.setTileListener(new MapData.TileListener() {
      @Override public void onTileLoaded() {
        postInvalidate();
      }
    });
    stamp = new int[m.major.wayCount];
    if (hasFixLatLon) {
      posX = (float) m.projX(fixLon);
      posY = (float) m.projY(fixLat);
      hasFix = true;
      if (following) {
        cx = posX;
        cy = posY;
      }
    } else {
      // Start over downtown Austin until GPS locks.
      cx = (float) m.projX(-97.7431);
      cy = (float) m.projY(30.2672);
    }
    invalidate();
  }

  private boolean hasFixLatLon;
  private double fixLat, fixLon;

  void setPosition(double lat, double lon, float bearingDeg, boolean hasBearing) {
    fixLat = lat;
    fixLon = lon;
    hasFixLatLon = true;
    this.bearing = bearingDeg;
    this.hasBearing = hasBearing;
    if (map == null) return;
    posX = (float) map.projX(lon);
    posY = (float) map.projY(lat);
    hasFix = true;
    if (following) {
      cx = posX;
      cy = posY;
    }
    invalidate();
  }

  void addTrailPoint(double lat, double lon) {
    if (map == null) return;
    if (trailLen + 2 > trail.length) {
      float[] t = new float[trail.length * 2];
      System.arraycopy(trail, 0, t, 0, trailLen);
      trail = t;
    }
    trail[trailLen++] = (float) map.projX(lon);
    trail[trailLen++] = (float) map.projY(lat);
  }

  void clearTrail() {
    trailLen = 0;
    invalidate();
  }

  void follow() {
    setFollowing(true);
    if (hasFix) {
      cx = posX;
      cy = posY;
      if (scale < 0.05f) scale = 0.12f;
    }
    invalidate();
  }

  void zoomIn() {
    zoomBy(2f, getWidth() / 2f, getHeight() / 2f);
  }

  void zoomOut() {
    zoomBy(0.5f, getWidth() / 2f, getHeight() / 2f);
  }

  private void setFollowing(boolean f) {
    if (following == f) return;
    following = f;
    if (listener != null) listener.onFollowChanged(f);
  }

  private void zoomBy(float factor, float fx, float fy) {
    float ns = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, scale * factor));
    if (!following) {
      // Keep the point under the fingers still.
      float mx = cx + (fx - getWidth() / 2f) / scale;
      float my = cy + (fy - getHeight() / 2f) / scale;
      cx = mx - (fx - getWidth() / 2f) / ns;
      cy = my - (fy - getHeight() / 2f) / ns;
    }
    scale = ns;
    invalidate();
  }

  @Override public boolean onTouchEvent(MotionEvent e) {
    scaleDetector.onTouchEvent(e);
    gestureDetector.onTouchEvent(e);
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        lastX = e.getX();
        lastY = e.getY();
        dragging = false;
        return true;
      case MotionEvent.ACTION_POINTER_DOWN:
        dragging = false;
        return true;
      case MotionEvent.ACTION_MOVE:
        if (e.getPointerCount() == 1 && !scaleDetector.isInProgress()) {
          float dx = e.getX() - lastX, dy = e.getY() - lastY;
          if (dragging || Math.abs(dx) + Math.abs(dy) > 8 * density) {
            dragging = true;
            setFollowing(false);
            cx -= dx / scale;
            cy -= dy / scale;
            lastX = e.getX();
            lastY = e.getY();
            invalidate();
          }
        } else {
          lastX = e.getX();
          lastY = e.getY();
        }
        return true;
      case MotionEvent.ACTION_POINTER_UP:
        // Continue panning with the finger that stays down.
        int keep = e.getActionIndex() == 0 ? 1 : 0;
        lastX = e.getX(keep);
        lastY = e.getY(keep);
        return true;
      default:
        return true;
    }
  }

  @Override protected void onDraw(Canvas c) {
    int w = getWidth(), h = getHeight();
    float halfW = w / 2f, halfH = h / 2f;
    if (map != null) drawRoads(c, w, h, halfW, halfH);

    // Route ahead.
    if (route != null && route.size >= 2) {
      routePaint.setStrokeWidth(Math.max(5 * density, 14 * scale));
      int k = 0;
      ensureSeg(4096);
      for (int i = Math.max(0, routeFrom); i + 1 < route.size; i++) {
        if (k + 4 > seg.length) {
          c.drawLines(seg, 0, k, routePaint);
          k = 0;
        }
        seg[k++] = (route.x[i] - cx) * scale + halfW;
        seg[k++] = (route.y[i] - cy) * scale + halfH;
        seg[k++] = (route.x[i + 1] - cx) * scale + halfW;
        seg[k++] = (route.y[i + 1] - cy) * scale + halfH;
      }
      if (k > 0) c.drawLines(seg, 0, k, routePaint);
    }
    if (hasDest) {
      float dx = (destX - cx) * scale + halfW, dy = (destY - cy) * scale + halfH;
      c.drawCircle(dx, dy, 10 * density, dotRing);
      c.drawCircle(dx, dy, 7.5f * density, destPaint);
    }

    // Trip trail.
    if (trailLen >= 4) {
      int k = 0;
      ensureSeg(trailLen * 2);
      for (int i = 0; i + 3 < trailLen; i += 2) {
        seg[k++] = (trail[i] - cx) * scale + halfW;
        seg[k++] = (trail[i + 1] - cy) * scale + halfH;
        seg[k++] = (trail[i + 2] - cx) * scale + halfW;
        seg[k++] = (trail[i + 3] - cy) * scale + halfH;
      }
      c.drawLines(seg, 0, k, trailPaint);
    }

    // You are here.
    if (hasFix) {
      float px = (posX - cx) * scale + halfW, py = (posY - cy) * scale + halfH;
      if (hasBearing) {
        c.save();
        c.rotate(bearing, px, py);
        arrow.reset();
        arrow.moveTo(px, py - 14 * density);
        arrow.lineTo(px + 9 * density, py + 9 * density);
        arrow.lineTo(px, py + 4 * density);
        arrow.lineTo(px - 9 * density, py + 9 * density);
        arrow.close();
        dotRing.setStyle(Paint.Style.STROKE);
        dotRing.setStrokeWidth(3 * density);
        c.drawPath(arrow, dotRing);
        dotRing.setStyle(Paint.Style.FILL);
        c.drawPath(arrow, dot);
        c.restore();
      } else {
        c.drawCircle(px, py, 9 * density, dotRing);
        c.drawCircle(px, py, 6.5f * density, dot);
      }
    }

    drawScaleBar(c, h);
  }

  private int segCount;
  private final Paint poiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint poiText = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final java.util.ArrayList<MapData.Layer> visibleTiles = new java.util.ArrayList<MapData.Layer>();

  /** Adds the on-screen segments of one road to the batch, drawing the batch when it fills up. */
  private void addWay(Canvas c, MapData.Layer l, int w, float halfW, float halfH) {
    float[] xs = l.px, ys = l.py;
    int s = l.start[w], e = l.start[w + 1];
    float px = (xs[s] - cx) * scale + halfW, py = (ys[s] - cy) * scale + halfH;
    for (int i = s + 1; i < e; i++) {
      float qx = (xs[i] - cx) * scale + halfW, qy = (ys[i] - cy) * scale + halfH;
      // Skip segments shorter than a pixel when zoomed out.
      if (Math.abs(qx - px) + Math.abs(qy - py) < 1.2f && i + 1 < e) continue;
      if (segCount + 4 > seg.length) {
        c.drawLines(seg, 0, segCount, road);
        segCount = 0;
      }
      seg[segCount++] = px;
      seg[segCount++] = py;
      seg[segCount++] = qx;
      seg[segCount++] = qy;
      px = qx;
      py = qy;
    }
  }

  private void drawRoads(Canvas c, int w, int h, float halfW, float halfH) {
    float left = cx - halfW / scale, right = cx + halfW / scale;
    float top = cy - halfH / scale, bottom = cy + halfH / scale;
    int gx0 = Math.max(0, (int) (left / map.cellSize));
    int gx1 = Math.min(map.gridW - 1, (int) (right / map.cellSize));
    int gy0 = Math.max(0, (int) (top / map.cellSize));
    int gy1 = Math.min(map.gridH - 1, (int) (bottom / map.cellSize));
    if (gx0 > gx1 || gy0 > gy1) return;

    // Tiles with minor roads and places, when zoomed in far enough. Missing ones load in the background.
    visibleTiles.clear();
    if (scale >= MIN_SCALE[4]) {
      int c0 = map.tileCol(map.lonOf(left)), c1 = map.tileCol(map.lonOf(right));
      int r0 = map.tileRow(map.latOf(bottom)), r1 = map.tileRow(map.latOf(top));
      if ((c1 - c0 + 1) * (r1 - r0 + 1) <= 30) {
        for (int r = r0; r <= r1; r++) {
          for (int cc = c0; cc <= c1; cc++) {
            int id = r * map.cols + cc;
            if (!map.tileHasData(id)) continue;
            MapData.Layer t = map.tileIfLoaded(id);
            if (t == null) map.requestTile(id);
            else visibleTiles.add(t);
          }
        }
      }
    }

    // Draw minor roads first so major roads sit on top.
    for (int cls = MapData.CLASSES - 1; cls >= 0; cls--) {
      if (scale < MIN_SCALE[cls]) continue;
      road.setColor(COLOR[cls]);
      road.setStrokeWidth(Math.max(MIN_PX[cls] * density, WIDTH_M[cls] * scale));
      segCount = 0;
      if (cls <= MapData.MAJOR_MAX_CLASS) {
        frame++;
        MapData.Layer mj = map.major;
        for (int gy = gy0; gy <= gy1; gy++) {
          for (int gx = gx0; gx <= gx1; gx++) {
            int[] ways = map.cells[gy * map.gridW + gx];
            for (int way : ways) {
              if (mj.cls[way] != cls || stamp[way] == frame) continue;
              stamp[way] = frame;
              int b = way * 4;
              if (mj.box[b] > right || mj.box[b + 2] < left || mj.box[b + 1] > bottom || mj.box[b + 3] < top) continue;
              addWay(c, mj, way, halfW, halfH);
            }
          }
        }
      } else {
        for (MapData.Layer t : visibleTiles) {
          for (int way = 0; way < t.wayCount; way++) {
            if (t.cls[way] != cls) continue;
            int b = way * 4;
            if (t.box[b] > right || t.box[b + 2] < left || t.box[b + 1] > bottom || t.box[b + 3] < top) continue;
            addWay(c, t, way, halfW, halfH);
          }
        }
      }
      if (segCount > 0) c.drawLines(seg, 0, segCount, road);
    }

    // Places of interest.
    if (scale >= POI_SCALE) {
      poiText.setColor(0xFFE0E0E0);
      poiText.setTextSize(11 * density);
      poiText.setShadowLayer(2 * density, 0, 0, Color.BLACK);
      boolean labels = scale >= POI_LABEL_SCALE;
      for (MapData.Layer t : visibleTiles) {
        for (int i = 0; i < t.poiCount; i++) {
          float x = t.poiX[i], y = t.poiY[i];
          if (x < left || x > right || y < top || y > bottom) continue;
          float sx = (x - cx) * scale + halfW, sy = (y - cy) * scale + halfH;
          poiPaint.setColor(poiColor(t.poiKind[i]));
          c.drawCircle(sx, sy, 4.5f * density, poiPaint);
          if (labels) {
            String n = map.name(t.poiName[i]);
            if (n != null) c.drawText(n, sx + 7 * density, sy + 4 * density, poiText);
          }
        }
      }
    }
  }

  private static int poiColor(int kind) {
    switch (kind) {
      case 10: case 11: case 32: return 0xFF4CAF50;          // fuel, charging, car service
      case 12: case 13: case 14: case 15: return 0xFFFF9800; // food and drink
      case 20: case 21: return 0xFFF44336;                   // pharmacy, hospital
      case 22: case 23: return 0xFF2196F3;                   // police, fire
      case 26: return 0xFF9C27B0;                            // hotel
      default: return 0xFFBDBDBD;
    }
  }

  private void drawScaleBar(Canvas c, int h) {
    // Mercator metres are stretched by 1/cos(lat); correct for the view centre.
    double latRad = Math.toRadians(map != null ? centerLat() : 30.27);
    double metresPerPx = Math.cos(latRad) / scale;
    double target = metresPerPx * 90 * density; // about 90 dp worth of metres
    String label;
    double lenM;
    if (target >= 0.25 * 1609.344) {
      double[] mi = {0.25, 0.5, 1, 2, 5, 10, 20, 50, 100, 200};
      double pick = mi[0];
      for (double s : mi) if (s * 1609.344 <= target) pick = s;
      lenM = pick * 1609.344;
      label = (pick < 1 ? String.valueOf(pick) : String.valueOf((int) pick)) + " mi";
    } else {
      int[] ft = {50, 100, 200, 500, 1000};
      int pick = ft[0];
      for (int s : ft) if (s * 0.3048 <= target) pick = s;
      lenM = pick * 0.3048;
      label = pick + " ft";
    }
    float len = (float) (lenM / metresPerPx);
    float x = 12 * density, y = h - 14 * density;
    scaleText.setStrokeWidth(2 * density);
    c.drawLine(x, y, x + len, y, scaleText);
    c.drawLine(x, y - 5 * density, x, y, scaleText);
    c.drawLine(x + len, y - 5 * density, x + len, y, scaleText);
    c.drawText(label, x, y - 8 * density, scaleText);
  }

  private double centerLat() {
    // Inverse Mercator for the view centre.
    double top = Math.log(Math.tan(Math.PI / 4 + Math.toRadians(map.maxLat) / 2)) * 6378137.0;
    double merc = top - cy; // projected y grows south from the top edge
    return Math.toDegrees(2 * Math.atan(Math.exp(merc / 6378137.0)) - Math.PI / 2);
  }

  private void ensureSeg(int n) {
    if (seg.length < n) seg = new float[n];
  }
}
