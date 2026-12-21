package com.kudari.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.View;

import java.util.Locale;

/**
 * A simple G meter for a phone mounted upright facing the driver. The sensor runs only while the
 * meter is on screen (start/stop), at the slow "UI" rate, to spare the battery.
 */
final class GMeterView extends View implements SensorEventListener {
  private final SensorManager sm;
  private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ball = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float density;
  private boolean running, linear;
  // Gravity estimate (only when the phone has no linear-acceleration sensor).
  private float gx, gy, gz;
  private boolean hasGravity;
  // Smoothed force in g: lateral (right +) and longitudinal (forward +).
  private float lat, lon;
  float peak;

  GMeterView(Context c) {
    super(c);
    sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
    density = c.getResources().getDisplayMetrics().density;
    ring.setStyle(Paint.Style.STROKE);
    ring.setStrokeWidth(Math.max(1, density));
    ring.setColor(0xFF39424E);
    ball.setColor(Ui.ACCENT);
    label.setColor(Ui.TEXT2);
    label.setTextSize(12 * density);
  }

  void start() {
    if (running || sm == null) return;
    Sensor s = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
    linear = s != null;
    if (s == null) s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    if (s == null) return;
    hasGravity = false;
    running = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
  }

  void stop() {
    if (!running) return;
    sm.unregisterListener(this);
    running = false;
  }

  void resetPeak() {
    peak = 0;
    invalidate();
  }

  @Override public void onSensorChanged(SensorEvent e) {
    float x = e.values[0], y = e.values[1], z = e.values[2];
    if (!linear) {
      // Slow low-pass filter tracks gravity; what is left is the car's acceleration.
      if (!hasGravity) {
        gx = x;
        gy = y;
        gz = z;
        hasGravity = true;
      }
      gx += (x - gx) * 0.02f;
      gy += (y - gy) * 0.02f;
      gz += (z - gz) * 0.02f;
      x -= gx;
      y -= gy;
      z -= gz;
    }
    float g = SensorManager.GRAVITY_EARTH;
    // Screen faces the driver: +x is to the right, the car's forward direction is -z.
    lat += (x / g - lat) * 0.3f;
    lon += (-z / g - lon) * 0.3f;
    float total = (float) Math.hypot(lat, lon);
    if (total > peak && total < 2.5f) peak = total;
    invalidate();
  }

  @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

  @Override protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight();
    float r = Math.min(w, h) / 2f - 4 * density;
    float cx = w / 2f, cy = h / 2f;
    c.drawCircle(cx, cy, r, ring);
    c.drawCircle(cx, cy, r / 2f, ring);
    c.drawLine(cx - r, cy, cx + r, cy, ring);
    c.drawLine(cx, cy - r, cx, cy + r, ring);
    // The ball moves the way you are pushed: back when speeding up, forward when braking.
    float bx = cx - Math.max(-1, Math.min(1, lat)) * r;
    float by = cy + Math.max(-1, Math.min(1, lon)) * r;
    c.drawCircle(bx, by, 7 * density, ball);
    c.drawText(String.format(Locale.US, "%.2f g", Math.hypot(lat, lon)), 4 * density, 14 * density, label);
    c.drawText(String.format(Locale.US, "peak %.2f", peak), 4 * density, h - 4 * density, label);
  }
}
