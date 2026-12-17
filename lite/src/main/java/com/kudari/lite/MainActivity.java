package com.kudari.lite;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.Locale;

/**
 * Kudari Lite: a one-screen test app for old phones (Android 4.0.3+).
 * Live GPS speed plus a simple trip (time, distance, average and top speed).
 * Plain framework classes only, no libraries, so it runs on API 15.
 */
public class MainActivity extends Activity implements LocationListener {

  private static final int REQ_LOCATION = 1;
  private static final double MPS_TO_MPH = 2.2369362920544;
  private static final double MPS_TO_KMH = 3.6;
  private static final double M_PER_MILE = 1609.344;

  private LocationManager locationManager;
  private SharedPreferences prefs;
  private final Handler handler = new Handler();

  private TextView speedView, unitView, gpsView, timeView, distView, avgView, maxView, lastTripView;
  private Button tripButton, unitButton;

  // Map tab.
  private MapView mapView;
  private TextView mapSpeedView, mapStatusView;
  private Button followButton, speedTab, mapTab;
  private View speedPage, mapPage;
  private MapData mapData;

  private boolean metric;
  private boolean listening;
  private boolean tripRunning;
  private long tripStartElapsed;
  private double tripMeters;
  private double tripMaxMps;
  private Location lastTripPoint;
  private long lastFixElapsed;

  private final Runnable ticker = new Runnable() {
    @Override public void run() {
      refreshTrip();
      refreshGpsAge();
      handler.postDelayed(this, 1000);
    }
  };

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
    prefs = getSharedPreferences("lite", MODE_PRIVATE);
    metric = prefs.getBoolean("metric", false);
    setContentView(buildUi());
    showLastTrip();
    setSpeed(-1);
    showTab(prefs.getBoolean("map_tab", false));
    loadMap();
  }

  /** Reads the bundled offline map on a background thread (a few seconds on old phones). */
  private void loadMap() {
    mapStatusView.setText("Loading offline map...");
    new Thread(new Runnable() {
      @Override public void run() {
        MapData m = null;
        String error = null;
        try {
          m = MapData.load(getAssets().open("map.klm"));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
          error = "Could not load the map: " + e.getClass().getSimpleName();
        }
        final MapData loaded = m;
        final String err = error;
        runOnUiThread(new Runnable() {
          @Override public void run() {
            if (loaded != null) {
              mapData = loaded;
              mapView.setMap(loaded);
              updateMapStatus(lastLat, lastLon);
            } else {
              mapStatusView.setText(err);
            }
          }
        });
      }
    }, "map-loader").start();
  }

  private double lastLat = Double.NaN, lastLon;

  private void updateMapStatus(double lat, double lon) {
    if (mapData == null) return;
    if (Double.isNaN(lat)) {
      mapStatusView.setText("Offline map: " + mapData.name);
    } else if (!mapData.contains(lat, lon)) {
      mapStatusView.setText("You are outside the offline map (Texas)");
    } else if (!mapData.inDetail(lat, lon)) {
      mapStatusView.setText("Main roads only here. Every street is mapped in Austin.");
    } else {
      mapStatusView.setText("");
    }
    mapStatusView.setVisibility(mapStatusView.getText().length() == 0 ? View.GONE : View.VISIBLE);
  }

  private void showTab(boolean map) {
    speedPage.setVisibility(map ? View.GONE : View.VISIBLE);
    mapPage.setVisibility(map ? View.VISIBLE : View.GONE);
    speedTab.setEnabled(map);
    mapTab.setEnabled(!map);
    prefs.edit().putBoolean("map_tab", map).apply();
  }

  @Override protected void onResume() {
    super.onResume();
    startGps();
    handler.post(ticker);
  }

  @Override protected void onPause() {
    super.onPause();
    handler.removeCallbacks(ticker);
    // Keep listening while a trip runs so the distance stays right.
    if (!tripRunning) stopGps();
  }

  @Override protected void onDestroy() {
    super.onDestroy();
    stopGps();
  }

  // ---------- GPS ----------

  private boolean hasLocationPermission() {
    if (Build.VERSION.SDK_INT < 23) return true; // granted at install on old Android
    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
  }

  private void startGps() {
    if (listening || locationManager == null) return;
    if (!hasLocationPermission()) {
      if (Build.VERSION.SDK_INT >= 23) {
        requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
      }
      gpsView.setText("Location permission needed");
      return;
    }
    try {
      if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
        gpsView.setText("GPS is off. Tap here to turn it on.");
      } else {
        gpsView.setText("Searching for GPS...");
      }
      locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
      listening = true;
    } catch (SecurityException | IllegalArgumentException e) {
      gpsView.setText("No GPS on this device");
    }
  }

  private void stopGps() {
    if (!listening) return;
    try {
      locationManager.removeUpdates(this);
    } catch (SecurityException ignored) {
    }
    listening = false;
  }

  @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
    if (requestCode == REQ_LOCATION && hasLocationPermission()) startGps();
  }

  @Override public void onLocationChanged(Location loc) {
    lastFixElapsed = SystemClock.elapsedRealtime();
    double mps = -1;
    if (loc.hasSpeed()) {
      mps = loc.getSpeed();
    } else if (lastTripPoint != null && loc.getTime() > lastTripPoint.getTime()) {
      mps = lastTripPoint.distanceTo(loc) / ((loc.getTime() - lastTripPoint.getTime()) / 1000.0);
    }
    if (mps >= 0 && mps < 0.5) mps = 0; // GPS jitter while parked
    setSpeed(mps);

    lastLat = loc.getLatitude();
    lastLon = loc.getLongitude();
    mapView.setPosition(lastLat, lastLon, loc.getBearing(), loc.hasBearing() && mps > 1);
    updateMapStatus(lastLat, lastLon);

    String acc = loc.hasAccuracy() ? String.format(Locale.US, " (±%d m)", Math.round(loc.getAccuracy())) : "";
    gpsView.setText("GPS locked" + acc);

    if (tripRunning) {
      // Skip poor fixes so parked jitter does not add distance.
      boolean good = !loc.hasAccuracy() || loc.getAccuracy() <= 30;
      if (good) {
        if (lastTripPoint != null) {
          float d = lastTripPoint.distanceTo(loc);
          if (d >= 3 && mps != 0) tripMeters += d;
        }
        lastTripPoint = loc;
        mapView.addTrailPoint(loc.getLatitude(), loc.getLongitude());
        if (mps > tripMaxMps) tripMaxMps = mps;
      }
      refreshTrip();
    } else {
      lastTripPoint = loc;
    }
  }

  @Override public void onStatusChanged(String provider, int status, Bundle extras) {}

  @Override public void onProviderEnabled(String provider) {
    gpsView.setText("Searching for GPS...");
  }

  @Override public void onProviderDisabled(String provider) {
    gpsView.setText("GPS is off. Tap here to turn it on.");
    setSpeed(-1);
  }

  private void refreshGpsAge() {
    if (lastFixElapsed > 0 && SystemClock.elapsedRealtime() - lastFixElapsed > 5000) {
      gpsView.setText("GPS signal lost, searching...");
      setSpeed(-1);
      lastFixElapsed = 0;
    }
  }

  // ---------- Trip ----------

  private void toggleTrip() {
    if (!tripRunning) {
      tripRunning = true;
      tripStartElapsed = SystemClock.elapsedRealtime();
      tripMeters = 0;
      tripMaxMps = 0;
      lastTripPoint = null;
      mapView.clearTrail();
      tripButton.setText("Stop trip");
      startGps();
    } else {
      tripRunning = false;
      tripButton.setText("Start trip");
      long secs = (SystemClock.elapsedRealtime() - tripStartElapsed) / 1000;
      prefs.edit()
          .putLong("last_secs", secs)
          .putFloat("last_m", (float) tripMeters)
          .putFloat("last_max", (float) tripMaxMps)
          .apply();
      showLastTrip();
    }
    refreshTrip();
  }

  private void refreshTrip() {
    if (!tripRunning) {
      if (tripStartElapsed == 0) {
        timeView.setText("0:00");
        distView.setText(formatDistance(0));
        avgView.setText(formatSpeedWithUnit(0));
        maxView.setText(formatSpeedWithUnit(0));
      }
      return;
    }
    long secs = (SystemClock.elapsedRealtime() - tripStartElapsed) / 1000;
    timeView.setText(formatTime(secs));
    distView.setText(formatDistance(tripMeters));
    avgView.setText(formatSpeedWithUnit(secs > 0 ? tripMeters / secs : 0));
    maxView.setText(formatSpeedWithUnit(tripMaxMps));
  }

  private void showLastTrip() {
    if (!prefs.contains("last_secs")) {
      lastTripView.setText("No trips yet");
      return;
    }
    long secs = prefs.getLong("last_secs", 0);
    double m = prefs.getFloat("last_m", 0);
    double max = prefs.getFloat("last_max", 0);
    lastTripView.setText(String.format(Locale.US, "Last trip: %s, %s, avg %s, top %s",
        formatTime(secs), formatDistance(m), formatSpeedWithUnit(secs > 0 ? m / secs : 0), formatSpeedWithUnit(max)));
  }

  // ---------- Formatting ----------

  private double lastMps = -1;

  private void setSpeed(double mps) {
    lastMps = mps;
    String v = mps < 0 ? "--" : String.valueOf(Math.round(mps * (metric ? MPS_TO_KMH : MPS_TO_MPH)));
    speedView.setText(v);
    unitView.setText(metric ? "km/h" : "mph");
    if (mapSpeedView != null) mapSpeedView.setText(v + (metric ? " km/h" : " mph"));
  }

  private String formatSpeedWithUnit(double mps) {
    return Math.round(mps * (metric ? MPS_TO_KMH : MPS_TO_MPH)) + (metric ? " km/h" : " mph");
  }

  private String formatDistance(double meters) {
    if (metric) return String.format(Locale.US, "%.2f km", meters / 1000.0);
    return String.format(Locale.US, "%.2f mi", meters / M_PER_MILE);
  }

  private static String formatTime(long secs) {
    long h = secs / 3600, m = (secs % 3600) / 60, s = secs % 60;
    if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
    return String.format(Locale.US, "%d:%02d", m, s);
  }

  // ---------- UI (built in code, no XML layouts) ----------

  private int dp(float v) {
    return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
  }

  private TextView text(float sp, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    t.setTextColor(color);
    t.setGravity(Gravity.CENTER_HORIZONTAL);
    if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
    return t;
  }

  private TextView statRow(LinearLayout parent, String label) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setPadding(0, dp(6), 0, dp(6));
    TextView l = text(18, 0xFFAAAAAA, false);
    l.setText(label);
    l.setGravity(Gravity.LEFT);
    TextView v = text(20, Color.WHITE, true);
    v.setGravity(Gravity.RIGHT);
    row.addView(l, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    row.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    parent.addView(row);
    return v;
  }

  private View buildUi() {
    final int accent = 0xFFFF6A00;
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(0xFF111111);
    root.setPadding(dp(20), dp(16), dp(20), dp(16));

    TextView title = text(22, accent, true);
    title.setText("KUDARI LITE");
    root.addView(title);

    gpsView = text(15, 0xFFCCCCCC, false);
    gpsView.setPadding(0, dp(4), 0, dp(4));
    gpsView.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        if (locationManager != null && !locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
          try {
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
          } catch (Exception ignored) {
          }
        }
      }
    });
    root.addView(gpsView);

    speedView = text(110, Color.WHITE, true);
    speedView.setPadding(0, dp(8), 0, 0);
    root.addView(speedView);

    unitView = text(22, 0xFFAAAAAA, false);
    root.addView(unitView);

    LinearLayout stats = new LinearLayout(this);
    stats.setOrientation(LinearLayout.VERTICAL);
    stats.setPadding(0, dp(16), 0, dp(8));
    timeView = statRow(stats, "Trip time");
    distView = statRow(stats, "Distance");
    avgView = statRow(stats, "Average");
    maxView = statRow(stats, "Top speed");
    root.addView(stats);

    tripButton = new Button(this);
    tripButton.setText("Start trip");
    tripButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
    tripButton.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        toggleTrip();
      }
    });
    root.addView(tripButton, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)));

    unitButton = new Button(this);
    unitButton.setText("Switch mph / km/h");
    unitButton.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        metric = !metric;
        prefs.edit().putBoolean("metric", metric).apply();
        setSpeed(lastMps);
        refreshTrip();
        showLastTrip();
      }
    });
    root.addView(unitButton, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    lastTripView = text(14, 0xFF999999, false);
    lastTripView.setPadding(0, dp(12), 0, 0);
    root.addView(lastTripView);

    TextView info = text(12, 0xFF666666, false);
    info.setPadding(0, dp(12), 0, 0);
    info.setText("Test build for older phones · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
    root.addView(info);

    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(0xFF111111);
    scroll.addView(root);
    speedPage = scroll;
    mapPage = buildMapPage();

    // Tabs: Speed | Map
    LinearLayout tabs = new LinearLayout(this);
    tabs.setOrientation(LinearLayout.HORIZONTAL);
    tabs.setBackgroundColor(0xFF111111);
    speedTab = new Button(this);
    speedTab.setText("Speed");
    mapTab = new Button(this);
    mapTab.setText("Map");
    speedTab.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showTab(false);
      }
    });
    mapTab.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showTab(true);
      }
    });
    tabs.addView(speedTab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    tabs.addView(mapTab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

    FrameLayout pages = new FrameLayout(this);
    pages.addView(speedPage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    pages.addView(mapPage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(LinearLayout.VERTICAL);
    outer.setBackgroundColor(0xFF111111);
    outer.addView(tabs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    outer.addView(pages, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
    return outer;
  }

  private Button smallButton(String label) {
    Button b = new Button(this);
    b.setText(label);
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    b.setMinWidth(dp(52));
    return b;
  }

  private View buildMapPage() {
    FrameLayout page = new FrameLayout(this);
    mapView = new MapView(this);
    page.addView(mapView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

    mapSpeedView = text(30, Color.WHITE, true);
    mapSpeedView.setBackgroundColor(0xCC000000);
    mapSpeedView.setPadding(dp(12), dp(4), dp(12), dp(4));
    FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT);
    sp.setMargins(dp(8), dp(8), 0, 0);
    page.addView(mapSpeedView, sp);

    mapStatusView = text(13, Color.WHITE, false);
    mapStatusView.setBackgroundColor(0xCC000000);
    mapStatusView.setPadding(dp(8), dp(4), dp(8), dp(4));
    FrameLayout.LayoutParams st = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
    st.setMargins(0, 0, 0, dp(34));
    page.addView(mapStatusView, st);

    LinearLayout controls = new LinearLayout(this);
    controls.setOrientation(LinearLayout.VERTICAL);
    Button plus = smallButton("+");
    Button minus = smallButton("-");
    followButton = smallButton("Me");
    plus.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        mapView.zoomIn();
      }
    });
    minus.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        mapView.zoomOut();
      }
    });
    followButton.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        mapView.follow();
      }
    });
    followButton.setEnabled(false);
    mapView.setListener(new MapView.Listener() {
      @Override public void onFollowChanged(boolean following) {
        followButton.setEnabled(!following);
      }
    });
    controls.addView(plus);
    controls.addView(minus);
    controls.addView(followButton);
    FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
    cp.setMargins(0, dp(8), dp(8), 0);
    page.addView(controls, cp);

    TextView credit = text(11, 0xFFBBBBBB, false);
    credit.setText("\u00A9 OpenStreetMap contributors");
    credit.setBackgroundColor(0x99000000);
    credit.setPadding(dp(6), dp(2), dp(6), dp(2));
    page.addView(credit, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT));
    return page;
  }
}
