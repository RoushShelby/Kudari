package com.kudari.lite;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.app.ActivityManager;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Date;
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
  private Button tripButton;

  // Map tab.
  private MapView mapView;
  private TextView mapSpeedView, mapStatusView;
  private Button followButton, speedTab, mapTab, settingsTab;
  private View speedPage, mapPage, settingsPage;
  private TextView memoryView;
  private int warnMarginMph;
  private MapData mapData;

  // Speed limit and navigation.
  private TextView limitView, mapLimitView, navLineView;
  private View navBanner, navBottom;
  private TextView navArrowView, navDistView, navTextView, navSummaryView;
  private Router router;
  private Navigator nav;
  private boolean routing, pendingRoute, arrivedShown;
  private float destX, destY;
  private String destName;
  private long lastRerouteMs;
  private int speedLimitMph;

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
    CrashLog.install(this);
    locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
    prefs = getSharedPreferences("lite", MODE_PRIVATE);
    metric = prefs.getBoolean("metric", false);
    warnMarginMph = prefs.getInt("warn_margin", 0);
    applyKeepScreenOn(prefs.getBoolean("keep_screen", true));
    setContentView(buildUi());
    applyMapSettings();
    showLastTrip();
    setSpeed(-1);
    showTab(prefs.getBoolean("map_tab", false));
    loadMap();
    CrashLog.showIfNew(this);
  }

  /** Reads the bundled offline map on a background thread (a few seconds on old phones). */
  private void loadMap() {
    mapStatusView.setText("Loading offline map...");
    new Thread(new Runnable() {
      @Override public void run() {
        MapData m = null;
        String error = null;
        try {
          final android.content.res.AssetFileDescriptor afd = getAssets().openFd("map.klm");
          final java.nio.channels.FileChannel ch = new java.io.FileInputStream(afd.getFileDescriptor()).getChannel();
          final long base = afd.getStartOffset();
          m = MapData.open(new MapData.Source() {
            @Override public void read(long pos, byte[] dst, int len) throws IOException {
              java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(dst, 0, len);
              long p = base + pos;
              while (buf.hasRemaining()) {
                int k = ch.read(buf, p + buf.position());
                if (k < 0) throw new IOException("End of map file");
              }
            }
          }, afd.getLength());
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
    } else {
      mapStatusView.setText("");
    }
    mapStatusView.setVisibility(mapStatusView.getText().length() == 0 ? View.GONE : View.VISIBLE);
  }

  private void showTab(boolean map) {
    showPage(map ? 1 : 0);
  }

  /** 0 Speed, 1 Map, 2 Settings. The app reopens on Speed or Map, whichever was last. */
  private void showPage(int page) {
    speedPage.setVisibility(page == 0 ? View.VISIBLE : View.GONE);
    mapPage.setVisibility(page == 1 ? View.VISIBLE : View.GONE);
    settingsPage.setVisibility(page == 2 ? View.VISIBLE : View.GONE);
    speedTab.setEnabled(page != 0);
    mapTab.setEnabled(page != 1);
    settingsTab.setEnabled(page != 2);
    if (page < 2) prefs.edit().putBoolean("map_tab", page == 1).apply();
    else refreshMemoryInfo();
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
    onFixForNavigation(loc, mps);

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
    boolean over = speedLimitMph > 0 && mps >= 0 && mps * MPS_TO_MPH > speedLimitMph + warnMarginMph + 0.5;
    int color = over ? 0xFFFF4A3D : Color.WHITE;
    speedView.setTextColor(color);
    if (mapSpeedView != null) mapSpeedView.setTextColor(color);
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

    limitView = limitSign(26);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    lp.gravity = Gravity.CENTER_HORIZONTAL;
    lp.topMargin = dp(8);
    root.addView(limitView, lp);

    navLineView = text(16, 0xFF7FD8FF, true);
    navLineView.setPadding(0, dp(8), 0, 0);
    navLineView.setVisibility(View.GONE);
    root.addView(navLineView);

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
    settingsPage = buildSettingsPage();

    // Tabs: Speed | Map | Settings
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
    settingsTab = new Button(this);
    settingsTab.setText("Settings");
    settingsTab.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showPage(2);
      }
    });
    tabs.addView(speedTab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    tabs.addView(mapTab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    tabs.addView(settingsTab, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

    FrameLayout pages = new FrameLayout(this);
    pages.addView(speedPage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    pages.addView(mapPage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    pages.addView(settingsPage, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(LinearLayout.VERTICAL);
    outer.setBackgroundColor(0xFF111111);
    outer.addView(tabs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    outer.addView(pages, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
    return outer;
  }

  /** A rounded search field look-alike; tapping it opens search. */
  private TextView searchBar() {
    TextView t = new TextView(this);
    t.setText("\u2315  Search places, streets, towns");
    t.setTextColor(0xFFB8C0CA);
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
    t.setGravity(Gravity.CENTER_VERTICAL);
    t.setPadding(dp(16), 0, dp(16), 0);
    t.setSingleLine(true);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(0xF21E242C);
    bg.setStroke(Math.max(1, dp(1)), 0xFF2E3640);
    bg.setCornerRadius(dp(24));
    t.setBackgroundDrawable(bg);
    t.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showSearch();
      }
    });
    return t;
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

    LinearLayout top = new LinearLayout(this);
    top.setOrientation(LinearLayout.VERTICAL);

    // Next turn banner.
    LinearLayout banner = new LinearLayout(this);
    banner.setOrientation(LinearLayout.HORIZONTAL);
    banner.setBackgroundColor(0xEE0B3D5C);
    banner.setPadding(dp(10), dp(6), dp(10), dp(6));
    banner.setGravity(Gravity.CENTER_VERTICAL);
    navArrowView = text(38, Color.WHITE, true);
    navArrowView.setMinWidth(dp(56));
    banner.addView(navArrowView);
    LinearLayout bannerText = new LinearLayout(this);
    bannerText.setOrientation(LinearLayout.VERTICAL);
    navDistView = text(24, Color.WHITE, true);
    navDistView.setGravity(Gravity.LEFT);
    navTextView = text(16, Color.WHITE, false);
    navTextView.setGravity(Gravity.LEFT);
    bannerText.addView(navDistView);
    bannerText.addView(navTextView);
    banner.addView(bannerText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    banner.setVisibility(View.GONE);
    navBanner = banner;
    top.addView(banner, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    // Search sits at the top of the map, where people look for it.
    TextView search = searchBar();
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
    slp.setMargins(dp(8), dp(8), dp(8), 0);
    top.addView(search, slp);

    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setPadding(dp(8), dp(8), dp(8), 0);

    LinearLayout left = new LinearLayout(this);
    left.setOrientation(LinearLayout.VERTICAL);
    mapSpeedView = text(30, Color.WHITE, true);
    mapSpeedView.setBackgroundColor(0xCC000000);
    mapSpeedView.setPadding(dp(12), dp(4), dp(12), dp(4));
    left.addView(mapSpeedView);
    mapLimitView = limitSign(18);
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    mlp.topMargin = dp(6);
    left.addView(mapLimitView, mlp);
    row.addView(left);
    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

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

      @Override public void onLongPress(final float x, final float y) {
        new AlertDialog.Builder(MainActivity.this)
            .setMessage("Get directions to this spot?")
            .setPositiveButton("Go", new DialogInterface.OnClickListener() {
              @Override public void onClick(DialogInterface d, int which) {
                startRouteTo(x, y, "Dropped pin");
              }
            })
            .setNegativeButton("Cancel", null)
            .show();
      }

      @Override public void onPlaceTap(String name, int kind, final float x, final float y) {
        showPlace(name, kind, x, y);
      }
    });
    controls.addView(plus);
    controls.addView(minus);
    controls.addView(followButton);
    row.addView(controls);
    top.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    page.addView(top, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

    // Bottom: status line, trip summary with End, map credit.
    LinearLayout bottom = new LinearLayout(this);
    bottom.setOrientation(LinearLayout.VERTICAL);
    mapStatusView = text(13, Color.WHITE, false);
    mapStatusView.setBackgroundColor(0xCC000000);
    mapStatusView.setPadding(dp(8), dp(4), dp(8), dp(4));
    bottom.addView(mapStatusView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    LinearLayout nb = new LinearLayout(this);
    nb.setOrientation(LinearLayout.HORIZONTAL);
    nb.setGravity(Gravity.CENTER_VERTICAL);
    nb.setBackgroundColor(0xEE111111);
    nb.setPadding(dp(10), dp(2), dp(4), dp(2));
    navSummaryView = text(17, Color.WHITE, true);
    navSummaryView.setGravity(Gravity.LEFT);
    nb.addView(navSummaryView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
    Button end = smallButton("End");
    end.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        endRoute();
      }
    });
    nb.addView(end);
    nb.setVisibility(View.GONE);
    navBottom = nb;
    bottom.addView(nb, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    TextView credit = text(11, 0xFFBBBBBB, false);
    credit.setText("\u00A9 OpenStreetMap contributors");
    credit.setBackgroundColor(0x99000000);
    credit.setPadding(dp(6), dp(2), dp(6), dp(2));
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    clp.gravity = Gravity.RIGHT;
    bottom.addView(credit, clp);
    page.addView(bottom, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    return page;
  }

  // ---------- Settings ----------

  private void applyKeepScreenOn(boolean on) {
    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  }

  private void applyMapSettings() {
    mapView.setShowBuildings(prefs.getBoolean("show_buildings", true));
    mapView.setShowTracks(prefs.getBoolean("show_tracks", true));
    for (int g = 0; g < MapData.GROUP_LABELS.length; g++) mapView.setPoiGroup(g, prefs.getBoolean("poi_g" + g, true));
  }

  private TextView sectionTitle(LinearLayout parent, String label) {
    TextView t = text(15, 0xFFFF6A00, true);
    t.setText(label);
    t.setGravity(Gravity.LEFT);
    t.setPadding(0, dp(18), 0, dp(4));
    parent.addView(t);
    return t;
  }

  private TextView note(LinearLayout parent, String s) {
    TextView t = text(13, 0xFF999999, false);
    t.setText(s);
    t.setGravity(Gravity.LEFT);
    t.setPadding(dp(4), 0, 0, dp(6));
    parent.addView(t);
    return t;
  }

  private interface Toggle {
    void set(boolean on);
  }

  private CheckBox check(LinearLayout parent, String label, final String key, boolean def, final Toggle then) {
    CheckBox cb = new CheckBox(this);
    cb.setText(label);
    cb.setTextColor(Color.WHITE);
    cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
    cb.setChecked(prefs.getBoolean(key, def));
    cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(CompoundButton b, boolean on) {
        prefs.edit().putBoolean(key, on).apply();
        if (then != null) then.set(on);
      }
    });
    parent.addView(cb);
    return cb;
  }

  private RadioGroup choice(LinearLayout parent, String[] labels, int selected, final RadioGroup.OnCheckedChangeListener l) {
    RadioGroup g = new RadioGroup(this);
    g.setOrientation(RadioGroup.VERTICAL);
    for (int i = 0; i < labels.length; i++) {
      RadioButton rb = new RadioButton(this);
      rb.setId(1000 + i);
      rb.setText(labels[i]);
      rb.setTextColor(Color.WHITE);
      rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
      g.addView(rb);
    }
    g.check(1000 + selected);
    g.setOnCheckedChangeListener(l);
    parent.addView(g);
    return g;
  }

  private View buildSettingsPage() {
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(16), dp(4), dp(16), dp(24));

    sectionTitle(root, "Units");
    choice(root, new String[] {"Miles (mph)", "Kilometres (km/h)"}, metric ? 1 : 0, new RadioGroup.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(RadioGroup g, int id) {
        metric = id == 1001;
        prefs.edit().putBoolean("metric", metric).apply();
        setSpeed(lastMps);
        showSpeedLimit(speedLimitMph);
        refreshTrip();
        showLastTrip();
        updateNavUi();
      }
    });

    sectionTitle(root, "Speed warning");
    note(root, "Your speed turns red when you go over the posted limit by:");
    int[] margins = {0, 5, 10};
    int sel = 0;
    for (int i = 0; i < margins.length; i++) if (margins[i] == warnMarginMph) sel = i;
    choice(root, new String[] {"Any amount", "More than 5 mph", "More than 10 mph"}, sel, new RadioGroup.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(RadioGroup g, int id) {
        warnMarginMph = new int[] {0, 5, 10}[id - 1000];
        prefs.edit().putInt("warn_margin", warnMarginMph).apply();
        setSpeed(lastMps);
      }
    });

    sectionTitle(root, "Places on the map");
    note(root, "Gas, food and health show at normal driving zoom; the rest show a little closer in. Tap a place for directions.");
    for (int g = 0; g < MapData.GROUP_LABELS.length; g++) {
      final int group = g;
      check(root, MapData.GROUP_LABELS[g], "poi_g" + g, true, new Toggle() {
        @Override public void set(boolean on) {
          mapView.setPoiGroup(group, on);
        }
      });
    }

    sectionTitle(root, "Map");
    check(root, "Building outlines (street level)", "show_buildings", true, new Toggle() {
      @Override public void set(boolean on) {
        mapView.setShowBuildings(on);
      }
    });
    check(root, "Dirt and ranch roads", "show_tracks", true, new Toggle() {
      @Override public void set(boolean on) {
        mapView.setShowTracks(on);
      }
    });
    check(root, "Use dirt and ranch roads for directions", "route_tracks", false, null);
    note(root, "Off by default: many are gated or private even when the map doesn't say so.");

    sectionTitle(root, "Screen");
    check(root, "Keep the screen on", "keep_screen", true, new Toggle() {
      @Override public void set(boolean on) {
        applyKeepScreenOn(on);
      }
    });

    sectionTitle(root, "Memory");
    memoryView = text(14, 0xFFCCCCCC, false);
    memoryView.setGravity(Gravity.LEFT);
    root.addView(memoryView);

    TextView about = text(12, 0xFF777777, false);
    about.setGravity(Gravity.LEFT);
    about.setPadding(0, dp(18), 0, 0);
    about.setText("Kudari Lite test build \u00B7 Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
        + ")\nMap data \u00A9 OpenStreetMap contributors, ODbL");
    root.addView(about);

    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(0xFF111111);
    scroll.addView(root);
    return scroll;
  }

  /** What the app uses now against what Android allows it, so the 1 GB phone can be checked. */
  private void refreshMemoryInfo() {
    if (memoryView == null) return;
    Runtime rt = Runtime.getRuntime();
    long mb = 1024 * 1024;
    long used = (rt.totalMemory() - rt.freeMemory()) / mb, max = rt.maxMemory() / mb;
    StringBuilder sb = new StringBuilder();
    sb.append("App memory in use: ").append(used).append(" MB of ").append(max).append(" MB allowed");
    ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
    if (am != null) {
      ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
      am.getMemoryInfo(mi);
      sb.append("\nPhone memory free: ").append(mi.availMem / mb).append(" MB");
      if (Build.VERSION.SDK_INT >= 16) sb.append(" of ").append(mi.totalMem / mb).append(" MB");
      if (mi.lowMemory) sb.append(" (low)");
    }
    if (mapData != null) {
      sb.append("\nMap areas kept in memory: up to ").append(mapData.maxTiles()).append(" for roads, ")
          .append(mapData.maxBuildingTiles()).append(" for buildings");
      sb.append(String.format(Locale.US, "\nOffline map: %s, %,d buildings", mapData.name, mapData.buildingCount));
    }
    memoryView.setText(sb.toString());
  }

  private void showPlace(final String name, int kind, final float x, final float y) {
    StringBuilder msg = new StringBuilder();
    String label = MapData.kindLabel(kind);
    if (label.length() > 0) msg.append(Character.toUpperCase(label.charAt(0))).append(label.substring(1));
    if (mapData != null && !Double.isNaN(lastLat)) {
      float px = (float) mapData.projX(lastLon), py = (float) mapData.projY(lastLat);
      float m = (float) Math.hypot(x - px, y - py) * mapData.cosAt(y);
      if (msg.length() > 0) msg.append(" \u00B7 ");
      msg.append(Navigator.distanceText(m, metric)).append(" away");
    }
    new AlertDialog.Builder(this)
        .setTitle(name == null || name.length() == 0 ? "Place" : name)
        .setMessage(msg.toString())
        .setPositiveButton("Directions", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            startRouteTo(x, y, name);
          }
        })
        .setNegativeButton("Close", null)
        .show();
  }

  // ---------- Speed limit ----------

  private TextView limitSign(float sp) {
    TextView t = text(sp, Color.BLACK, true);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.WHITE);
    bg.setStroke(dp(3), Color.BLACK);
    bg.setCornerRadius(dp(6));
    t.setBackgroundDrawable(bg);
    t.setPadding(dp(10), dp(4), dp(10), dp(4));
    t.setGravity(Gravity.CENTER);
    t.setVisibility(View.GONE);
    return t;
  }

  private void showSpeedLimit(int mph) {
    speedLimitMph = mph;
    String label = mph <= 0 ? "" : "LIMIT\n" + (metric ? Math.round(mph * 1.609344) : mph);
    for (TextView t : new TextView[] {limitView, mapLimitView}) {
      t.setText(label);
      t.setVisibility(mph > 0 ? View.VISIBLE : View.GONE);
    }
  }

  // ---------- Navigation ----------

  private void onFixForNavigation(Location loc, double mps) {
    if (mapData == null) return;
    float x = (float) mapData.projX(loc.getLongitude()), y = (float) mapData.projY(loc.getLatitude());
    float heading = loc.hasBearing() && mps > 2 ? loc.getBearing() : -1;

    if (pendingRoute) {
      pendingRoute = false;
      computeRoute(false);
    }

    int way = -1;
    if (nav != null) {
      nav.update(x, y);
      mapView.setRouteProgress(nav.segIdx);
      if (nav.offRouteM < 30) way = nav.wayHere;
      if (nav.arrived() && !arrivedShown) {
        arrivedShown = true;
        Toast.makeText(this, "You have arrived", Toast.LENGTH_LONG).show();
        handler.postDelayed(new Runnable() {
          @Override public void run() {
            if (arrivedShown) endRoute();
          }
        }, 15000);
      } else if (!arrivedShown && nav.offCount >= 3 && !routing && System.currentTimeMillis() - lastRerouteMs > 10000) {
        lastRerouteMs = System.currentTimeMillis();
        navTextView.setText("Rerouting...");
        computeRoute(true);
      }
      updateNavUi();
    }
    if (way < 0) {
      // Only roads already in memory: reading a tile here would stall the screen (and could run
      // it out of memory). The map asks the loader for anything missing.
      MapData.Snap snap = mapData.nearestRoad(x, y, 25, heading, MapData.CLASSES - 1, true);
      if (snap != null) way = snap.way;
    }
    showSpeedLimit(way >= 0 ? mapData.mph(way) : 0);
    setSpeed(mps);
  }

  private void startRouteTo(float x, float y, String name) {
    if (mapData == null) return;
    destX = x;
    destY = y;
    destName = name;
    arrivedShown = false;
    mapView.setDestination(true, x, y);
    navBanner.setVisibility(View.VISIBLE);
    navBottom.setVisibility(View.VISIBLE);
    navArrowView.setText("");
    navDistView.setText(name);
    navSummaryView.setText("");
    if (Double.isNaN(lastLat)) {
      pendingRoute = true;
      navTextView.setText("Waiting for GPS to plan the route...");
    } else {
      computeRoute(false);
    }
  }

  private void computeRoute(final boolean reroute) {
    if (routing || mapData == null || Double.isNaN(lastLat)) return;
    routing = true;
    if (!reroute) navTextView.setText("Planning route...");
    final float sx = (float) mapData.projX(lastLon), sy = (float) mapData.projY(lastLat);
    final float heading = lastTripPoint != null && lastTripPoint.hasBearing() && lastMps > 2 ? lastTripPoint.getBearing() : -1;
    final float dx = destX, dy = destY;
    final MapData m = mapData;
    final boolean useTracks = prefs.getBoolean("route_tracks", false);
    new Thread(new Runnable() {
      @Override public void run() {
        String error = null;
        Router.Route r = null;
        try {
          if (router == null) router = new Router(m);
          router.useTracks = useTracks;
          int maxClass = useTracks ? MapData.CLASS_TRACK : MapData.CLASS_TRACK - 1;
          MapData.Snap from = m.nearestRoad(sx, sy, 300, heading, maxClass);
          MapData.Snap to = m.nearestRoad(dx, dy, 1500, -1, maxClass);
          if (from == null) error = "No mapped road near you";
          else if (to == null) error = "No mapped road near the destination";
          else {
            r = router.route(from, to);
            if (r == null) error = "No route found";
          }
        } catch (OutOfMemoryError e) {
          error = "Not enough memory to plan this route";
        } catch (Router.TooLongException e) {
          error = "That trip is too long to plan on this phone. Try a closer stop first.";
        } catch (Throwable e) {
          error = "Routing failed: " + e.getClass().getSimpleName();
        }
        final Router.Route route = r;
        final String err = error;
        runOnUiThread(new Runnable() {
          @Override public void run() {
            routing = false;
            if (destName == null) return; // ended meanwhile
            if (route == null) {
              navTextView.setText(err);
              return;
            }
            nav = new Navigator(mapData, route);
            mapView.setRoute(route);
            if (!Double.isNaN(lastLat)) {
              nav.update((float) mapData.projX(lastLon), (float) mapData.projY(lastLat));
            }
            updateNavUi();
            if (!reroute) {
              mapView.showWholeRoute();
              handler.postDelayed(new Runnable() {
                @Override public void run() {
                  if (nav != null) mapView.follow();
                }
              }, 5000);
            }
          }
        });
      }
    }, "router").start();
  }

  private void endRoute() {
    nav = null;
    destName = null;
    pendingRoute = false;
    arrivedShown = false;
    mapView.setRoute(null);
    mapView.setDestination(false, 0, 0);
    navBanner.setVisibility(View.GONE);
    navBottom.setVisibility(View.GONE);
    navLineView.setVisibility(View.GONE);
  }

  private void updateNavUi() {
    if (nav == null) return;
    Navigator.Maneuver next = nav.next();
    String dist = Navigator.distanceText(Math.max(0, next.atM - nav.alongM), metric);
    navArrowView.setText(next.arrow);
    navDistView.setText(dist);
    navTextView.setText(next.text);
    float sec = nav.remainingSec();
    String eta = android.text.format.DateFormat.getTimeFormat(this).format(new Date(System.currentTimeMillis() + (long) (sec * 1000)));
    navSummaryView.setText(Navigator.durationText(sec) + " \u00B7 " + Navigator.distanceText(nav.remainingM(), metric) + " \u00B7 " + eta);
    navLineView.setText("In " + dist + ": " + next.text);
    navLineView.setVisibility(View.VISIBLE);
  }

  private void showSearch() {
    if (mapData == null) {
      Toast.makeText(this, "The map is still loading", Toast.LENGTH_SHORT).show();
      return;
    }
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(12), dp(8), dp(12), 0);
    final EditText query = new EditText(this);
    query.setHint("Town, street, or place (gas, food...)");
    query.setSingleLine(true);
    box.addView(query);
    final TextView hint = text(13, 0xFF999999, false);
    hint.setText("Type a few letters. Nearest matches show first.");
    box.addView(hint);
    final ListView list = new ListView(this);
    final ArrayList<MapData.Place> hits = new ArrayList<MapData.Place>();
    final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    list.setAdapter(adapter);
    box.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(300)));
    final int[] seq = new int[1];
    final float nearX = Double.isNaN(lastLat) ? Float.NaN : (float) mapData.projX(lastLon);
    final float nearY = Double.isNaN(lastLat) ? Float.NaN : (float) mapData.projY(lastLat);
    final Runnable filter = new Runnable() {
      @Override public void run() {
        final String q = query.getText().toString();
        final int my = ++seq[0];
        if (q.trim().length() < 2) {
          hits.clear();
          adapter.clear();
          adapter.notifyDataSetChanged();
          return;
        }
        hint.setText("Searching...");
        new Thread(new Runnable() {
          @Override public void run() {
            if (my != seq[0]) return; // typed again before this one started
            ArrayList<MapData.Place> result;
            try {
              result = mapData.search(q, 60, nearX, nearY);
            } catch (Throwable e) {
              result = new ArrayList<MapData.Place>();
            }
            final ArrayList<MapData.Place> found = result;
            runOnUiThread(new Runnable() {
              @Override public void run() {
                if (my != seq[0]) return; // a newer search is running
                hits.clear();
                hits.addAll(found);
                adapter.clear();
                for (MapData.Place p : found) {
                  StringBuilder sb = new StringBuilder(p.name);
                  String kind = MapData.kindLabel(p.kind);
                  if (kind.length() > 0) sb.append("  \u00B7 ").append(kind);
                  if (p.context != null && !p.context.equals(p.name)) sb.append(", ").append(p.context);
                  if (!Float.isNaN(nearX)) {
                    float m = (float) Math.hypot(p.x - nearX, p.y - nearY) * mapData.cosAt(p.y);
                    sb.append("  (").append(Navigator.distanceText(m, metric)).append(")");
                  }
                  adapter.add(sb.toString());
                }
                adapter.notifyDataSetChanged();
                hint.setText(found.isEmpty() ? "No matches" : "Tap one for directions");
              }
            });
          }
        }, "search").start();
      }
    };
    query.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

      @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}

      @Override public void afterTextChanged(Editable e) {
        // Wait for a short pause in typing instead of searching on every letter.
        handler.removeCallbacks(filter);
        handler.postDelayed(filter, 250);
      }
    });
    filter.run();
    final AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle("Search")
        .setView(box)
        .setNegativeButton("Cancel", null)
        .create();
    list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
      @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        MapData.Place p = hits.get(position);
        dialog.dismiss();
        showTab(true);
        startRouteTo(p.x, p.y, p.name);
      }
    });
    dialog.show();
  }
}
