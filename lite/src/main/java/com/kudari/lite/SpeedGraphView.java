package com.kudari.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Speed over a trip, with stretches over the speed limit in red. */
final class SpeedGraphView extends View {
  private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint over = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint grid = new Paint();
  private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final float density;
  private TripStore.Track track;
  private boolean metric;
  private int marginMph;

  SpeedGraphView(Context c) {
    super(c);
    density = c.getResources().getDisplayMetrics().density;
    line.setStyle(Paint.Style.STROKE);
    line.setStrokeWidth(2 * density);
    line.setColor(Ui.BLUE);
    over.setStyle(Paint.Style.STROKE);
    over.setStrokeWidth(2.5f * density);
    over.setColor(Ui.BAD);
    fill.setColor(0x302FB8FF);
    grid.setColor(0xFF252C35);
    label.setColor(Ui.TEXT3);
    label.setTextSize(11 * density);
  }

  void set(TripStore.Track t, boolean metric, int marginMph) {
    track = t;
    this.metric = metric;
    this.marginMph = marginMph;
    invalidate();
  }

  @Override protected void onDraw(Canvas c) {
    TripStore.Track t = track;
    if (t == null || t.n < 2) return;
    float w = getWidth(), h = getHeight();
    float k = metric ? 3.6f : 2.2369363f;
    float maxV = 10;
    for (int i = 0; i < t.n; i++) maxV = Math.max(maxV, t.mps[i] * k);
    float top = (float) Math.ceil(maxV / 20) * 20;
    float pad = 14 * density;
    float gh = h - pad;
    for (int v = 20; v <= top; v += 20) {
      float y = gh - v / top * gh;
      c.drawLine(0, y, w, y, grid);
      c.drawText(String.valueOf(v), 2 * density, y - 2 * density, label);
    }
    float t0 = t.t[0], span = Math.max(1, t.t[t.n - 1] - t0);
    path.reset();
    path.moveTo(0, gh);
    for (int i = 0; i < t.n; i++) path.lineTo((t.t[i] - t0) / span * w, gh - t.mps[i] * k / top * gh);
    path.lineTo(w, gh);
    path.close();
    c.drawPath(path, fill);
    for (int i = 1; i < t.n; i++) {
      float x0 = (t.t[i - 1] - t0) / span * w, x1 = (t.t[i] - t0) / span * w;
      float y0 = gh - t.mps[i - 1] * k / top * gh, y1 = gh - t.mps[i] * k / top * gh;
      int lim = t.limit[i];
      boolean isOver = lim > 0 && t.mps[i] * 2.2369363f > lim + marginMph + 0.5f;
      c.drawLine(x0, y0, x1, y1, isOver ? over : line);
    }
    c.drawText(metric ? "km/h" : "mph", w - 30 * density, h - 2 * density, label);
  }
}
