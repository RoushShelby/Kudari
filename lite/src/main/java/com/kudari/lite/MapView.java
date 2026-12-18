package com.kudari.lite;

import android.content.Context;
import android.graphics.Bitmap;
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
 * One finger pans, two fingers zoom, double tap zooms in. North is always up.
 *
 * Roads and buildings are drawn on a background thread into a picture a little bigger than the
 * screen. Panning, zooming and GPS updates only move and scale that picture, one bitmap copy per
 * frame; roads are redrawn only when the view has moved far enough or new map data has loaded.
 * That keeps scrolling smooth at every zoom and saves battery while driving. The route, trail,
 * places and your position are drawn live on top.
 */
final class MapView extends View {

  interface Listener {
    void onFollowChanged(boolean following);

    /** Long press on the map, in projected metres. */
    void onLongPress(float x, float y);

    /** Tap on a place of interest. */
    void onPlaceTap(String name, int kind, float x, float y);
  }

  // Smallest zoom (px per metre) at which each road class is drawn: motorway .. service, track.
  private static final float[] MIN_SCALE = {0f, 0f, 0.0015f, 0.006f, 0.04f, 0.08f, 0.3f, 0.15f};
  // Places of interest: the main kinds (gas, food, health) show from the default driving zoom, the
  // rest a little closer in, names closer still. Dots and names never overlap each other.
  private static final float POI_MAIN_SCALE = 0.08f, POI_ALL_SCALE = 0.2f, POI_LABEL_SCALE = 0.1f;
  // Buildings: street level only, so at most a few building tiles are ever needed.
  private static final float BUILDING_SCALE = 0.45f;
  // Road width in metres, so roads grow as you zoom in, with a minimum in pixels.
  private static final float[] WIDTH_M = {16f, 14f, 12f, 10f, 8f, 6f, 4f, 3.5f};
  private static final float[] MIN_PX = {2.4f, 2.2f, 1.8f, 1.4f, 1.1f, 1f, 0.8f, 0.8f};
  // A dark, low-glare palette: main roads warm, local streets cool grey.
  static final int BACKGROUND = 0xFF12161B;
  private static final int[] COLOR = {
      0xFFFF8A3D, 0xFFF2A54A, 0xFFE3C873, 0xFFAEB6C0, 0xFF8A939E, 0xFF5D6672, 0xFF424A55, 0xFF7A6548};
  private static final int BUILDING = 0xFF2B323C, BUILDING_NEAR = 0xFF39424E;
  private static final float MIN_ZOOM = 0.0002f;
  private static final float MAX_ZOOM = 4f;

  private MapData map;
  private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint dotRing = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint scaleText = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint routeCasing = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint destPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
  private final Path arrow = new Path();
  private final ScaleGestureDetector scaleDetector;
  private final GestureDetector gestureDetector;
  private Router.Route route;
  private int routeFrom;  // first route point still ahead
  private boolean hasDest;
  private float destX, destY;
  private final float density;

  private float[] seg = new float[4096]; // UI thread only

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

  // Settings.
  private volatile boolean showTracks = true, showBuildings = true;
  private final boolean[] poiGroups = {true, true, true, true, true, true};

  void setShowTracks(boolean on) {
    showTracks = on;
    markDirty();
  }

  void setShowBuildings(boolean on) {
    showBuildings = on;
    markDirty();
  }

  void setPoiGroup(int group, boolean on) {
    poiGroups[group] = on;
    invalidate();
  }

  MapView(Context context) {
    super(context);
    density = context.getResources().getDisplayMetrics().density;
    setBackgroundColor(BACKGROUND);
    trailPaint.setStyle(Paint.Style.STROKE);
    trailPaint.setStrokeCap(Paint.Cap.ROUND);
    trailPaint.setColor(0xFFB388FF);
    trailPaint.setStrokeWidth(3.5f * density);
    routeCasing.setStyle(Paint.Style.STROKE);
    routeCasing.setStrokeCap(Paint.Cap.ROUND);
    routeCasing.setColor(0xFF0A3550);
    routePaint.setStyle(Paint.Style.STROKE);
    routePaint.setStrokeCap(Paint.Cap.ROUND);
    routePaint.setColor(0xFF2FB8FF);
    destPaint.setColor(0xFFFF4D4D);
    dot.setColor(0xFF2F8BFF);
    dotRing.setColor(Color.WHITE);
    halo.setColor(0x332F8BFF);
    scaleText.setColor(0xFF9AA3AD);
    scaleText.setTextSize(12 * density);
    scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
      @Override public boolean onScale(ScaleGestureDetector d) {
        zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
        return true;
      }
    });
    gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
      @Override public boolean onSingleTapConfirmed(MotionEvent e) {
        return tapPlace(e.getX(), e.getY());
      }

      @Override public boolean onDoubleTap(MotionEvent e) {
        zoomBy(2f, e.getX(), e.getY());
        return true;
      }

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
    float[] xy = new float[route.size * 2];
    for (int i = 0; i < route.size; i++) {
      xy[i * 2] = route.x[i];
      xy[i * 2 + 1] = route.y[i];
    }
    fit(xy, xy.length);
  }

  /** Shows a saved trip's track (x, y pairs in projected metres) in place of the live trail. */
  void showTrack(float[] xy, int len) {
    trail = xy;
    trailLen = len;
    fit(xy, len);
  }

  private void fit(float[] xy, int len) {
    if (len < 2 || getWidth() == 0) {
      invalidate();
      return;
    }
    float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
    for (int i = 0; i + 1 < len; i += 2) {
      minX = Math.min(minX, xy[i]);
      maxX = Math.max(maxX, xy[i]);
      minY = Math.min(minY, xy[i + 1]);
      maxY = Math.max(maxY, xy[i + 1]);
    }
    setFollowing(false);
    cx = (minX + maxX) / 2;
    cy = (minY + maxY) / 2;
    float sx = getWidth() * 0.8f / Math.max(50, maxX - minX), sy = getHeight() * 0.65f / Math.max(50, maxY - minY);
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
        markDirty();
      }
    });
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
    renderer.start(m);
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
    trail = new float[1024];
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

  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    super.onSizeChanged(w, h, ow, oh);
    renderer.resize(w, h);
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    if (map != null) renderer.start(map);
  }

  @Override protected void onDetachedFromWindow() {
    super.onDetachedFromWindow();
    renderer.stop();
  }

  /** Redraws the map from the data, loading what is missing (after coming back to the app). */
  /** The middle of the map on screen, in projected metres. */
  float centerX() {
    return cx;
  }

  float centerY() {
    return cy;
  }

  void refresh() {
    markDirty();
  }

  private void markDirty() {
    renderer.dirty = true;
    postInvalidate();
  }

  @Override protected void onDraw(Canvas c) {
    int w = getWidth(), h = getHeight();
    float halfW = w / 2f, halfH = h / 2f;
    drawnCount = 0;
    if (map != null) {
      try {
        renderer.drawOnto(c, w, h);
        drawPlaces(c, w, h, halfW, halfH);
      } catch (OutOfMemoryError e) {
        map.trimMemory();
      }
    }

    // Route ahead, with a dark edge so it reads over any road colour.
    if (route != null && route.size >= 2) {
      float rw = Math.max(5 * density, 14 * scale);
      routeCasing.setStrokeWidth(rw + 3 * density);
      routePaint.setStrokeWidth(rw);
      int k = 0;
      for (int i = Math.max(0, routeFrom); i + 1 < route.size; i++) {
        if (k + 4 > seg.length) {
          c.drawLines(seg, 0, k, routeCasing);
          c.drawLines(seg, 0, k, routePaint);
          k = 0;
        }
        seg[k++] = (route.x[i] - cx) * scale + halfW;
        seg[k++] = (route.y[i] - cy) * scale + halfH;
        seg[k++] = (route.x[i + 1] - cx) * scale + halfW;
        seg[k++] = (route.y[i + 1] - cy) * scale + halfH;
      }
      if (k > 0) {
        c.drawLines(seg, 0, k, routeCasing);
        c.drawLines(seg, 0, k, routePaint);
      }
    }
    if (hasDest) {
      float dx = (destX - cx) * scale + halfW, dy = (destY - cy) * scale + halfH;
      dotRing.setStyle(Paint.Style.FILL);
      c.drawCircle(dx, dy, 10 * density, dotRing);
      c.drawCircle(dx, dy, 7.5f * density, destPaint);
    }

    // Trip trail (or a saved trip being shown).
    if (trailLen >= 4) {
      int k = 0;
      for (int i = 0; i + 3 < trailLen; i += 2) {
        if (k + 4 > seg.length) {
          c.drawLines(seg, 0, k, trailPaint);
          k = 0;
        }
        seg[k++] = (trail[i] - cx) * scale + halfW;
        seg[k++] = (trail[i + 1] - cy) * scale + halfH;
        seg[k++] = (trail[i + 2] - cx) * scale + halfW;
        seg[k++] = (trail[i + 3] - cy) * scale + halfH;
      }
      if (k > 0) c.drawLines(seg, 0, k, trailPaint);
    }

    // You are here.
    if (hasFix) {
      float px = (posX - cx) * scale + halfW, py = (posY - cy) * scale + halfH;
      c.drawCircle(px, py, 22 * density, halo);
      dotRing.setStyle(Paint.Style.FILL);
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

    if (map != null) {
      drawScaleBar(c, h);
      if (renderer.needsFrame(cx, cy, scale)) renderer.request(cx, cy, scale);
    }
  }

  // ---------- Background map picture ----------

  private final Renderer renderer = new Renderer();

  /**
   * Draws roads and buildings into a bitmap off the UI thread. Two bitmaps: the UI shows one while
   * the other is drawn, and they swap on the UI thread, so a picture is never drawn while shown.
   */
  private final class Renderer implements Runnable {
    private Thread thread;
    private MapData m;
    private int viewW, viewH, margin;
    private Bitmap front, back;
    private float fcx, fcy, fscale; // what front shows (centre and zoom)
    private boolean hasFront;
    volatile boolean dirty;
    // Next job, set by the UI thread.
    private boolean pending, awaitingSwap;
    private float jcx, jcy, jscale;

    // Render-thread state.
    private final Paint road = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint casing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint buildingPaint = new Paint();
    private float[] rseg = new float[8192];
    private int rcount;
    private int[] stamp;
    private int frame;
    private final java.util.ArrayList<MapData.Layer> tiles = new java.util.ArrayList<MapData.Layer>();
    private final java.util.ArrayList<MapData.Buildings> blds = new java.util.ArrayList<MapData.Buildings>();
    private final int[] missing = new int[64], missingB = new int[64];
    private int missingRoads, missingBlds;

    Renderer() {
      road.setStyle(Paint.Style.STROKE);
      road.setStrokeCap(Paint.Cap.ROUND);
      casing.setStyle(Paint.Style.STROKE);
      casing.setStrokeCap(Paint.Cap.ROUND);
      casing.setColor(0xFF07090B);
    }

    synchronized void start(MapData map) {
      if (m != map) stamp = new int[map.major.wayCount];
      m = map;
      if (thread == null) {
        thread = new Thread(this, "map-render");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.setDaemon(true);
        thread.start();
      }
      dirty = true;
    }

    synchronized void stop() {
      if (thread != null) thread.interrupt();
      thread = null;
      awaitingSwap = false;
      notifyAll();
    }

    /** UI thread: new view size. Bitmaps are made on the render thread. */
    synchronized void resize(int w, int h) {
      if (w <= 0 || h <= 0) return;
      viewW = w;
      viewH = h;
      // 20% extra on every side: room to pan a little before a redraw is needed.
      margin = Math.round(Math.max(w, h) * 0.2f);
      dirty = true;
      notifyAll();
    }

    /** UI thread: is the picture missing, out of date, or about to run out at this view? */
    boolean needsFrame(float x, float y, float s) {
      if (m == null || viewW == 0) return false;
      if (!hasFront || dirty) return true;
      if (Math.abs(s / fscale - 1) > 0.02f) return true;
      return Math.abs(x - fcx) * fscale > margin * 0.6f || Math.abs(y - fcy) * fscale > margin * 0.6f;
    }

    /** UI thread: draw the latest picture, moved and scaled to the current view. */
    void drawOnto(Canvas c, int w, int h) {
      if (!hasFront) return;
      float k = scale / fscale;
      // Picture pixel (px, py) shows world point (fcx + (px - bw / 2) / fscale, ...).
      float bw = front.getWidth(), bh = front.getHeight();
      float tx = (fcx - cx) * scale + w / 2f - bw / 2f * k;
      float ty = (fcy - cy) * scale + h / 2f - bh / 2f * k;
      c.save();
      c.translate(tx, ty);
      c.scale(k, k);
      c.drawBitmap(front, 0, 0, Math.abs(k - 1) > 0.001f ? bitmapPaint : null);
      c.restore();
    }

    /** UI thread: ask for a picture at this view (the newest request wins). */
    synchronized void request(float x, float y, float s) {
      jcx = x;
      jcy = y;
      jscale = s;
      pending = true;
      notifyAll();
    }

    @Override public void run() {
      while (true) {
        float x, y, s;
        int w, h, mg;
        MapData map;
        synchronized (this) {
          try {
            while (thread == Thread.currentThread() && (!pending || awaitingSwap || viewW == 0)) wait();
          } catch (InterruptedException e) {
            return;
          }
          if (thread != Thread.currentThread()) return;
          pending = false;
          x = jcx;
          y = jcy;
          s = jscale;
          w = viewW;
          h = viewH;
          mg = margin;
          map = m;
        }
        dirty = false;
        try {
          int bw = w + 2 * mg, bh = h + 2 * mg;
          if (back == null || back.getWidth() != bw || back.getHeight() != bh) {
            back = null;
            back = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565);
          }
          Canvas c = new Canvas(back);
          c.drawColor(BACKGROUND);
          drawMap(c, map, x, y, s, bw, bh);
          final float fx = x, fy = y, fs = s;
          synchronized (this) {
            awaitingSwap = true;
          }
          post(new Runnable() {
            @Override public void run() {
              swap(fx, fy, fs);
            }
          });
        } catch (OutOfMemoryError e) {
          back = null;
          map.trimMemory();
          dirty = true;
          postInvalidate();
        } catch (RuntimeException e) {
          // A bad tile must never take the app down; skip this picture.
        }
      }
    }

    /** UI thread. */
    private synchronized void swap(float x, float y, float s) {
      Bitmap old = front;
      front = back;
      back = old;
      fcx = x;
      fcy = y;
      fscale = s;
      hasFront = front != null;
      awaitingSwap = false;
      notifyAll();
      invalidate();
    }

    private void flush(Canvas c, Paint p) {
      if (rcount > 0) c.drawLines(rseg, 0, rcount, p);
      rcount = 0;
    }

    /** Adds the segments of one road to the batch, drawing the batch when it fills up. */
    private void addWay(Canvas c, Paint p, MapData.Layer l, int w, float ox, float oy, float s) {
      float[] xs = l.px, ys = l.py;
      int i0 = l.start[w], e = l.start[w + 1];
      float px = (xs[i0] - ox) * s, py = (ys[i0] - oy) * s;
      for (int i = i0 + 1; i < e; i++) {
        float qx = (xs[i] - ox) * s, qy = (ys[i] - oy) * s;
        // Skip segments shorter than a pixel when zoomed out.
        if (Math.abs(qx - px) + Math.abs(qy - py) < 1.5f && i + 1 < e) continue;
        if (rcount + 4 > rseg.length) flush(c, p);
        rseg[rcount++] = px;
        rseg[rcount++] = py;
        rseg[rcount++] = qx;
        rseg[rcount++] = qy;
        px = qx;
        py = qy;
      }
    }

    private void drawMap(Canvas c, MapData map, float x, float y, float s, int bw, int bh) {
      // World point (wx, wy) lands at ((wx - ox) * s, (wy - oy) * s).
      float ox = x - bw / 2f / s, oy = y - bh / 2f / s;
      float left = ox, top = oy, right = ox + bw / s, bottom = oy + bh / s;

      // Tiles with minor roads, nearest the middle first and never more than the cache holds
      // (asking for more would make the loader evict and reload the same tiles forever).
      tiles.clear();
      missingRoads = 0;
      if (s >= MIN_SCALE[4]) {
        int[] ids = nearestTiles(map, left, top, right, bottom, x, y, Math.max(1, map.maxTiles() - 2));
        for (int id : ids) {
          if (!map.tileHasData(id)) continue;
          MapData.Layer t = map.tileIfLoaded(id);
          if (t == null) missing[missingRoads++] = id;
          else tiles.add(t);
        }
      }
      blds.clear();
      missingBlds = 0;
      boolean withBuildings = showBuildings && s >= BUILDING_SCALE;
      if (withBuildings) {
        int[] ids = nearestTiles(map, left, top, right, bottom, x, y, map.maxBuildingTiles());
        for (int id : ids) {
          MapData.Buildings b = map.buildingsIfLoaded(id);
          if (b == null) missingB[missingBlds++] = id;
          else if (b.count > 0) blds.add(b);
        }
      }
      // Ask only for what this view needs, nearest first: forget requests from earlier views, which
      // would otherwise load and push the tiles on screen out of the cache.
      map.clearQueue();
      for (int i = missingBlds - 1; i >= 0; i--) map.requestBuildings(missingB[i]);
      for (int i = missingRoads - 1; i >= 0; i--) map.requestTile(missing[i]);

      if (withBuildings) drawBuildings(c, s, ox, oy, left, top, right, bottom);

      int gx0 = Math.max(0, (int) (left / map.cellSize));
      int gx1 = Math.min(map.gridW - 1, (int) (right / map.cellSize));
      int gy0 = Math.max(0, (int) (top / map.cellSize));
      int gy1 = Math.min(map.gridH - 1, (int) (bottom / map.cellSize));
      boolean tracks = showTracks;
      // Minor roads first so major roads sit on top.
      for (int cls = MapData.CLASSES - 1; cls >= 0; cls--) {
        if (s < MIN_SCALE[cls]) continue;
        if (cls == MapData.CLASS_TRACK && !tracks) continue;
        float width = Math.max(MIN_PX[cls] * density, WIDTH_M[cls] * s);
        // Highways and main roads get a dark edge when zoomed in, like a modern map.
        boolean cased = cls <= 2 && s >= 0.04f;
        for (int pass = cased ? 0 : 1; pass < 2; pass++) {
          Paint p;
          if (pass == 0) {
            p = casing;
            p.setStrokeWidth(width + 2 * density);
          } else {
            p = road;
            p.setColor(COLOR[cls]);
            p.setStrokeWidth(width);
          }
          rcount = 0;
          if (cls <= MapData.MAJOR_MAX_CLASS) {
            if (gx0 > gx1 || gy0 > gy1) continue;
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
                  addWay(c, p, mj, way, ox, oy, s);
                }
              }
            }
          } else {
            for (MapData.Layer t : tiles) {
              for (int way = 0; way < t.wayCount; way++) {
                if (t.cls[way] != cls) continue;
                int b = way * 4;
                if (t.box[b] > right || t.box[b + 2] < left || t.box[b + 1] > bottom || t.box[b + 3] < top) continue;
                addWay(c, p, t, way, ox, oy, s);
              }
            }
          }
          flush(c, p);
        }
      }
    }

    private void drawBuildings(Canvas c, float s, float ox, float oy, float left, float top, float right, float bottom) {
      if (blds.isEmpty()) return;
      buildingPaint.setColor(s >= 1.2f ? BUILDING_NEAR : BUILDING);
      buildingPaint.setStrokeWidth(Math.max(1f, density * 0.8f));
      rcount = 0;
      int cells = MapData.BCELLS * MapData.BCELLS;
      float maxX = (right - left) * s, maxY = (bottom - top) * s;
      for (MapData.Buildings b : blds) {
        float[] box = b.cellBox;
        short[] xs = b.x, ys = b.y;
        // Picture x of point p = ((b.ox + x / 2) - ox) * s = x * hs + bx.
        float hs = s * 0.5f;
        float bx = (b.ox - ox) * s, by = (b.oy - oy) * s;
        for (int cell = 0; cell < cells; cell++) {
          int k = cell * 4;
          if (box[k] > right || box[k + 2] < left || box[k + 1] > bottom || box[k + 3] < top) continue;
          for (int i = b.cellStart[cell]; i < b.cellStart[cell + 1]; i++) {
            int s0 = b.start[i], e = b.start[i + 1];
            float fx = xs[s0] * hs + bx, fy = ys[s0] * hs + by;
            if (fx < -300 || fy < -300 || fx > maxX + 300 || fy > maxY + 300) continue;
            int need = 4 * (e - s0);
            if (rcount + need > rseg.length) {
              flush(c, buildingPaint);
              if (need > rseg.length) rseg = new float[need];
            }
            float px = fx, py = fy;
            for (int p = s0 + 1; p <= e; p++) {
              float qx = p < e ? xs[p] * hs + bx : fx, qy = p < e ? ys[p] * hs + by : fy;
              rseg[rcount++] = px;
              rseg[rcount++] = py;
              rseg[rcount++] = qx;
              rseg[rcount++] = qy;
              px = qx;
              py = qy;
            }
          }
        }
      }
      flush(c, buildingPaint);
    }
  }

  /** Tile ids covering the rectangle, nearest to (x, y) first, at most max of them. */
  static int[] nearestTiles(MapData map, float left, float top, float right, float bottom, float x, float y, int max) {
    int c0 = map.tileCol(map.lonOf(left)), c1 = map.tileCol(map.lonOf(right));
    int r0 = map.tileRow(map.latOf(bottom)), r1 = map.tileRow(map.latOf(top));
    int n = (c1 - c0 + 1) * (r1 - r0 + 1);
    if (n > 400 || max <= 0) return new int[0];
    int[] ids = new int[n];
    float[] dist = new float[n];
    double midLat = map.latOf(y), midLon = map.lonOf(x);
    int kk = 0;
    for (int r = r0; r <= r1; r++) {
      for (int cc = c0; cc <= c1; cc++) {
        ids[kk] = r * map.cols + cc;
        double tl = map.minLat + (r + 0.5) * map.tileDeg, tn = map.minLon + (cc + 0.5) * map.tileDeg;
        dist[kk] = (float) (Math.abs(tl - midLat) + Math.abs(tn - midLon));
        kk++;
      }
    }
    for (int a = 1; a < n; a++) {
      for (int b = a; b > 0 && dist[b] < dist[b - 1]; b--) {
        float td = dist[b];
        dist[b] = dist[b - 1];
        dist[b - 1] = td;
        int ti = ids[b];
        ids[b] = ids[b - 1];
        ids[b - 1] = ti;
      }
    }
    if (n <= max) return ids;
    int[] out = new int[max];
    System.arraycopy(ids, 0, out, 0, max);
    return out;
  }

  // ---------- Places of interest ----------

  private static final int MAX_DRAWN = 400, MAX_LABELS = 40;
  private final float[] drawnX = new float[MAX_DRAWN], drawnY = new float[MAX_DRAWN];
  private final MapData.Layer[] drawnLayer = new MapData.Layer[MAX_DRAWN];
  private final int[] drawnIdx = new int[MAX_DRAWN];
  private int drawnCount;
  private boolean[] occupied = new boolean[0];
  private final float[] labelBox = new float[MAX_LABELS * 4];
  private final Paint poiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint poiText = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final java.util.ArrayList<MapData.Layer> poiTiles = new java.util.ArrayList<MapData.Layer>();

  private void drawPlaces(Canvas c, int w, int h, float halfW, float halfH) {
    if (scale < POI_MAIN_SCALE) return;
    float left = cx - halfW / scale, right = cx + halfW / scale;
    float top = cy - halfH / scale, bottom = cy + halfH / scale;
    // Only tiles already in memory; the background picture asks for the rest.
    poiTiles.clear();
    for (int id : nearestTiles(map, left, top, right, bottom, cx, cy, map.maxTiles())) {
      if (!map.tileHasData(id)) continue;
      MapData.Layer t = map.tileIfLoaded(id);
      if (t != null) poiTiles.add(t);
    }
    if (poiTiles.isEmpty()) return;
    float cell = 20 * density, r = 7.5f * density;
    int gw = (int) (w / cell) + 1, gh = (int) (h / cell) + 1;
    if (occupied.length < gw * gh) occupied = new boolean[gw * gh];
    else java.util.Arrays.fill(occupied, 0, gw * gh, false);
    int labels = 0;
    boolean all = scale >= POI_ALL_SCALE, withLabels = scale >= POI_LABEL_SCALE;
    poiText.setColor(0xFFE8E8E8);
    poiText.setTextSize(11 * density);
    poiText.setShadowLayer(2 * density, 0, 0, Color.BLACK);
    glyph.setColor(Color.WHITE);
    glyph.setTextSize(10 * density);
    glyph.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    glyph.setTextAlign(Paint.Align.CENTER);
    dotRing.setStyle(Paint.Style.FILL);
    // Pass 0: gas, food, health (what a driver looks for). Pass 1: everything else.
    for (int pass = 0; pass < 2 && drawnCount < MAX_DRAWN; pass++) {
      if (pass == 1 && !all) break;
      for (MapData.Layer t : poiTiles) {
        for (int i = 0; i < t.poiCount && drawnCount < MAX_DRAWN; i++) {
          int kind = t.poiKind[i];
          int g = MapData.groupOf(kind);
          if (g < 0 || !poiGroups[g] || (g <= 2) != (pass == 0)) continue;
          float x = t.poiX[i], y = t.poiY[i];
          if (x < left || x > right || y < top || y > bottom) continue;
          float sx = (x - cx) * scale + halfW, sy = (y - cy) * scale + halfH;
          int gx = (int) (sx / cell), gy = (int) (sy / cell);
          if (gx < 0 || gy < 0 || gx >= gw || gy >= gh || occupied[gy * gw + gx]) continue;
          occupied[gy * gw + gx] = true;
          c.drawCircle(sx, sy, r + density, dotRing);
          poiPaint.setColor(poiColor(kind));
          c.drawCircle(sx, sy, r, poiPaint);
          c.drawText(MapData.glyphOf(kind), sx, sy + 3.5f * density, glyph);
          drawnX[drawnCount] = sx;
          drawnY[drawnCount] = sy;
          drawnLayer[drawnCount] = t;
          drawnIdx[drawnCount] = i;
          drawnCount++;
        }
      }
    }
    if (!withLabels) return;
    // Names show at normal driving zoom; fewer of them until zoomed in, to keep frames quick.
    int maxLabels = scale >= 0.4f ? MAX_LABELS : MAX_LABELS / 2;
    for (int d = 0; d < drawnCount && labels < maxLabels; d++) {
      String n = map.name(drawnLayer[d].poiName[drawnIdx[d]]);
      if (n == null || n.length() == 0) continue;
      if (n.length() > 28) n = n.substring(0, 27) + "\u2026";
      float lx = drawnX[d] + r + 3 * density, ly = drawnY[d] + 4 * density;
      float lw = poiText.measureText(n), lt = ly - 11 * density, lb = ly + 3 * density;
      if (lx + lw > w) continue;
      boolean clash = false;
      for (int k = 0; k < labels && !clash; k++) {
        int b = k * 4;
        clash = lx < labelBox[b + 2] && lx + lw > labelBox[b] && lt < labelBox[b + 3] && lb > labelBox[b + 1];
      }
      // Do not write over other places' dots either.
      for (int o = 0; o < drawnCount && !clash; o++) {
        if (o == d) continue;
        clash = drawnX[o] + r > lx && drawnX[o] - r < lx + lw && drawnY[o] + r > lt && drawnY[o] - r < lb;
      }
      if (clash) continue;
      int b = labels * 4;
      labelBox[b] = lx;
      labelBox[b + 1] = lt;
      labelBox[b + 2] = lx + lw;
      labelBox[b + 3] = lb;
      labels++;
      c.drawText(n, lx, ly, poiText);
    }
  }

  /** Opens the place under a tap, if any. */
  private boolean tapPlace(float x, float y) {
    if (listener == null || map == null) return false;
    float best = 26 * density;
    best *= best;
    int pick = -1;
    for (int d = 0; d < drawnCount; d++) {
      float dx = drawnX[d] - x, dy = drawnY[d] - y, d2 = dx * dx + dy * dy;
      if (d2 < best) {
        best = d2;
        pick = d;
      }
    }
    if (pick < 0) return false;
    MapData.Layer t = drawnLayer[pick];
    int i = drawnIdx[pick];
    if (i >= t.poiCount) return false;
    listener.onPlaceTap(map.name(t.poiName[i]), t.poiKind[i], t.poiX[i], t.poiY[i]);
    return true;
  }

  private static int poiColor(int kind) {
    switch (kind) {
      case 10: case 11: case 32: return 0xFF2E9E44;          // fuel, charging, car service
      case 12: case 13: case 14: case 15: return 0xFFE8820C; // food and drink
      case 20: case 21: return 0xFFE53935;                   // pharmacy, hospital
      case 22: case 23: return 0xFF1E73D8;                   // police, fire
      case 16: case 17: case 18: case 19: return 0xFF00897B; // shopping
      case 26: case 27: case 33: case 34: return 0xFF8E44AD; // hotel, sights, cinema, airport
      case 28: return 0xFF558B2F;                            // park
      default: return 0xFF6D7680;
    }
  }

  private void drawScaleBar(Canvas c, int h) {
    // Mercator metres are stretched by 1/cos(lat); correct for the view centre.
    double metresPerPx = map.cosAt(cy) / scale;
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
}
