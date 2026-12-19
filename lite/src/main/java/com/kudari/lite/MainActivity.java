package com.kudari.lite;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

/**
 * Kudari Lite: Kudari for old phones (Android 4.0.3+, 1 GB of RAM).
 * Drive (speed, speed limit, trip), Map (offline Texas map, search, directions), Trips (saved
 * drives with a speed graph and GPX export) and Settings. Plain framework classes only.
 */
public class MainActivity extends Activity implements LocationListener {

  private static final int REQ_LOCATION = 1;
  private static final double MPS_TO_MPH = 2.2369362920544;
  private static final double MPS_TO_KMH = 3.6;
  private static final double M_PER_MILE = 1609.344;
  private static final int PAGE_DRIVE = 0, PAGE_MAP = 1, PAGE_TRIPS = 2, PAGE_SETTINGS = 3;
  // Auto trips: start after 3 fixes above 15 mph, stop after 5 minutes without moving.
  private static final double AUTO_START_MPS = 6.7;
  private static final long AUTO_STOP_MS = 5 * 60 * 1000;

  private Ui ui;
  private LocationManager locationManager;
  private SharedPreferences prefs;
  private final Handler handler = new Handler();
  private TripStore store;

  // Drive page.
  private TextView speedView, unitView, gpsView, timeView, distView, avgView, maxView, overView, lastTripView, tripState;
  private TextView tripButton, homeChip;
  private TextView limitView, navLineView;
  private GMeterView gMeter;
  private View gMeterCard;

  // Pages and navigation bar.
  private final View[] pages = new View[4];
  private final TextView[] tabs = new TextView[4];
  private int page = -1;

  // Map page.
  private MapView mapView;
  private TextView mapSpeedView, mapStatusView, mapLimitView, followButton, mapSearch;
  private boolean showingSavedTrip;
  private MapData mapData;

  // Trips page.
  private ListView tripList;
  private TextView tripsSummary, tripsEmpty;
  private final ArrayList<TripStore.Trip> trips = new ArrayList<TripStore.Trip>();
  private TripAdapter tripAdapter;

  // Settings page.
  private TextView memoryView, homeView, crashButton;

  // Navigation.
  private View navBanner, navBottom;
  private TextView navArrowView, navDistView, navTextView, navSummaryView;
  private Router router;
  private Navigator nav;
  private boolean routing, pendingRoute, arrivedShown;
  private float destX, destY;
  private String destName;
  private long lastRerouteMs;
  private int speedLimitMph;
  private int warnMarginMph;

  // Voice.
  private TextToSpeech tts;
  private boolean ttsReady;
  private Navigator.Maneuver spokenFor;
  private int spokenStage;

  // GPS and trip.
  private boolean metric;
  private boolean listening;
  private boolean tripRunning;
  private TripStore.Recorder recorder;
  private long tripStartElapsed, lastMovingElapsed, lastFixForTrip;
  private double tripMeters, tripMaxMps;
  private long tripOverMs;
  private int fastFixes;
  private Location lastTripPoint;
  private long lastFixElapsed;
  private double lastLat = Double.NaN, lastLon;
  private double lastMps = -1;

  private final Runnable ticker = new Runnable() {
    @Override public void run() {
      refreshTrip();
      refreshGpsAge();
      checkAutoStop();
      // Once a second only while something on screen changes with time. In the background it
      // runs only during a trip, every 30 seconds, so a trip still ends if GPS goes quiet.
      if (!resumed) {
        if (tripRunning) handler.postDelayed(this, 30000);
      } else if (page == PAGE_DRIVE || tripRunning || lastFixElapsed > 0) handler.postDelayed(this, 1000);
      else handler.postDelayed(this, 5000);
    }
  };

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    CrashLog.install(this);
    ui = new Ui(this);
    store = new TripStore(this);
    locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
    prefs = getSharedPreferences("lite", MODE_PRIVATE);
    metric = prefs.getBoolean("metric", false);
    warnMarginMph = prefs.getInt("warn_margin", 0);
    applyKeepScreenOn(prefs.getBoolean("keep_screen", true));
    setContentView(buildUi());
    applyMapSettings();
    showLastTrip();
    refreshHome();
    setSpeed(-1);
    showPage(prefs.getInt("page", prefs.getBoolean("map_tab", false) ? PAGE_MAP : PAGE_DRIVE));
    loadMap();
    CrashLog.showIfNew(this);
  }

  /**
   * The map file inside the APK. It keeps the asset's file descriptor alive for as long as the
   * map is in use: when the descriptor was a local, Android closed it once it was garbage
   * collected (often while the app sat in the background), and from then on every street,
   * building and place read failed, leaving only the main roads loaded at start-up. If a read
   * still fails, the file is opened again once and the read retried.
   */
  static final class AssetSource implements MapData.Source {
    private final Context context;
    private android.content.res.AssetFileDescriptor afd;
    private java.io.FileInputStream in;
    private java.nio.channels.FileChannel ch;
    private long base;
    final long length;

    AssetSource(Context c) throws IOException {
      context = c;
      open();
      length = afd.getLength();
    }

    private synchronized void open() throws IOException {
      afd = context.getAssets().openFd("map.klm");
      in = new java.io.FileInputStream(afd.getFileDescriptor());
      ch = in.getChannel();
      base = afd.getStartOffset();
    }

    private synchronized java.nio.channels.FileChannel channel() {
      return ch;
    }

    @Override public void read(long pos, byte[] dst, int len) throws IOException {
      try {
        readFrom(channel(), pos, dst, len);
      } catch (IOException e) {
        synchronized (this) {
          try {
            in.close();
          } catch (IOException ignored) {
          }
          try {
            afd.close();
          } catch (IOException ignored) {
          }
          open();
        }
        readFrom(channel(), pos, dst, len);
      }
    }

    private void readFrom(java.nio.channels.FileChannel c, long pos, byte[] dst, int len) throws IOException {
      java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(dst, 0, len);
      long p = base + pos;
      while (buf.hasRemaining()) {
        if (c.read(buf, p + buf.position()) < 0) throw new IOException("End of map file");
      }
    }
  }

  /** Reads the bundled offline map on a background thread (a few seconds on old phones). */
  private void loadMap() {
    mapStatusView.setText("Loading the offline map...");
    mapStatusView.setVisibility(View.VISIBLE);
    new Thread(new Runnable() {
      @Override public void run() {
        MapData m = null;
        String error = null;
        try {
          AssetSource source = new AssetSource(getApplicationContext());
          m = MapData.open(source, source.length);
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
              updateMapStatus();
            } else {
              mapStatusView.setText(err);
            }
          }
        });
      }
    }, "map-loader").start();
  }

  private void updateMapStatus() {
    String s = "";
    if (showingSavedTrip) s = "Showing a saved trip. Tap here to hide it.";
    else if (mapData == null) s = "Loading the offline map...";
    else if (!Double.isNaN(lastLat) && !mapData.contains(lastLat, lastLon)) s = "You are outside the offline map (Texas)";
    mapStatusView.setText(s);
    mapStatusView.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
  }

  /** 0 Drive, 1 Map, 2 Trips, 3 Settings. The app reopens on Drive or Map, whichever was last. */
  private void showPage(int p) {
    if (p < 0 || p > 3) p = PAGE_DRIVE;
    page = p;
    for (int i = 0; i < 4; i++) {
      pages[i].setVisibility(i == p ? View.VISIBLE : View.GONE);
      tabs[i].setTextColor(i == p ? Ui.ACCENT : Ui.TEXT2);
      tabs[i].setBackgroundDrawable(i == p ? ui.round(0x22FF7A2F, 14, 0) : null);
    }
    if (p <= PAGE_MAP) prefs.edit().putInt("page", p).apply();
    if (p == PAGE_TRIPS) refreshTrips();
    if (p == PAGE_SETTINGS) refreshMemoryInfo();
    updateGMeter();
    handler.removeCallbacks(ticker);
    if (resumed) handler.post(ticker);
  }

  @Override public void onBackPressed() {
    if (page == PAGE_TRIPS || page == PAGE_SETTINGS) showPage(prefs.getInt("page", PAGE_DRIVE));
    else super.onBackPressed();
  }

  private boolean resumed;

  @Override protected void onResume() {
    super.onResume();
    resumed = true;
    startGps();
    // Map areas may have been let go while the app was in the background; load them again.
    if (mapData != null) mapView.refresh();
    handler.removeCallbacks(ticker);
    handler.post(ticker);
    updateGMeter();
  }

  @Override protected void onPause() {
    super.onPause();
    resumed = false;
    handler.removeCallbacks(ticker);
    updateGMeter();
    // Keep listening while a trip runs so the distance stays right.
    if (tripRunning) handler.postDelayed(ticker, 30000);
    else stopGps();
  }

  @Override protected void onDestroy() {
    super.onDestroy();
    stopGps();
    if (tripRunning) stopTrip(false);
    if (tts != null) tts.shutdown();
    tts = null;
    if (mapData != null) mapData.close();
  }

  @Override public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    // In the background, or when Android runs short: let go of cached map areas (they reload).
    if (level >= 15 && mapData != null) mapData.releaseTiles();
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
      setGps("Location permission needed", Ui.BAD);
      return;
    }
    try {
      if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
        setGps("GPS is off \u00B7 tap to turn on", Ui.BAD);
      } else {
        setGps("Searching for GPS", Ui.ACCENT);
      }
      locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
      listening = true;
    } catch (SecurityException | IllegalArgumentException e) {
      setGps("No GPS on this device", Ui.BAD);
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

  private void setGps(String text, int color) {
    gpsView.setText("\u25CF " + text);
    gpsView.setTextColor(color);
  }

  @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
    if (requestCode == REQ_LOCATION && hasLocationPermission()) startGps();
  }

  @Override public void onLocationChanged(Location loc) {
    long now = SystemClock.elapsedRealtime();
    lastFixElapsed = now;
    double mps = -1;
    if (loc.hasSpeed()) {
      mps = loc.getSpeed();
    } else if (lastTripPoint != null && loc.getTime() > lastTripPoint.getTime()) {
      mps = lastTripPoint.distanceTo(loc) / ((loc.getTime() - lastTripPoint.getTime()) / 1000.0);
    }
    if (mps >= 0 && mps < 0.5) mps = 0; // GPS jitter while parked
    lastMps = mps;

    lastLat = loc.getLatitude();
    lastLon = loc.getLongitude();
    mapView.setPosition(lastLat, lastLon, loc.getBearing(), loc.hasBearing() && mps > 1);
    updateMapStatus();
    onFixForNavigation(loc, mps);

    String acc = loc.hasAccuracy() ? String.format(Locale.US, " \u00B1%d m", Math.round(loc.getAccuracy())) : "";
    setGps("GPS" + acc, Ui.GOOD);

    // Auto start: a few fixes in a row clearly driving.
    if (!tripRunning && prefs.getBoolean("auto_trips", true)) {
      fastFixes = mps > AUTO_START_MPS ? fastFixes + 1 : 0;
      if (fastFixes >= 3) {
        startTrip();
        Toast.makeText(this, "Trip started", Toast.LENGTH_SHORT).show();
      }
    }

    if (tripRunning) {
      if (mps > 1.5) lastMovingElapsed = now;
      long dt = lastFixForTrip > 0 ? Math.min(5000, now - lastFixForTrip) : 0;
      lastFixForTrip = now;
      if (speedLimitMph > 0 && mps * MPS_TO_MPH > speedLimitMph + warnMarginMph + 0.5) tripOverMs += dt;
      // Skip poor fixes so parked jitter does not add distance.
      boolean good = !loc.hasAccuracy() || loc.getAccuracy() <= 30;
      if (good) {
        boolean moved = true;
        if (lastTripPoint != null) {
          float d = lastTripPoint.distanceTo(loc);
          moved = d >= 3 && mps != 0;
          if (moved) tripMeters += d;
        }
        if (moved) {
          lastTripPoint = loc;
          mapView.addTrailPoint(loc.getLatitude(), loc.getLongitude());
          if (recorder != null) {
            recorder.add(loc.getLatitude(), loc.getLongitude(), Math.max(0, mps), (int) ((now - tripStartElapsed) / 1000), speedLimitMph);
          }
        }
        if (mps > tripMaxMps) tripMaxMps = mps;
      }
      refreshTrip();
      checkAutoStop();
    } else {
      lastTripPoint = loc;
    }
  }

  @Override public void onStatusChanged(String provider, int status, Bundle extras) {}

  @Override public void onProviderEnabled(String provider) {
    setGps("Searching for GPS", Ui.ACCENT);
  }

  @Override public void onProviderDisabled(String provider) {
    setGps("GPS is off \u00B7 tap to turn on", Ui.BAD);
    setSpeed(-1);
  }

  private void refreshGpsAge() {
    if (lastFixElapsed > 0 && SystemClock.elapsedRealtime() - lastFixElapsed > 5000) {
      setGps("GPS signal lost, searching", Ui.ACCENT);
      setSpeed(-1);
      lastFixElapsed = 0;
    }
  }

  // ---------- Trip ----------

  private void startTrip() {
    if (tripRunning) return;
    tripRunning = true;
    fastFixes = 0;
    long now = SystemClock.elapsedRealtime();
    tripStartElapsed = now;
    lastMovingElapsed = now;
    lastFixForTrip = 0;
    tripMeters = 0;
    tripMaxMps = 0;
    tripOverMs = 0;
    lastTripPoint = null;
    recorder = store.record(System.currentTimeMillis());
    if (showingSavedTrip) hideSavedTrip();
    mapView.clearTrail();
    if (gMeter != null) gMeter.resetPeak();
    TripService.start(this);
    startGps();
    refreshTripButton();
    refreshTrip();
  }

  /** Ends the trip; with trimIdle the parked minutes at the end are left out. */
  private void stopTrip(boolean trimIdle) {
    if (!tripRunning) return;
    tripRunning = false;
    long end = trimIdle ? lastMovingElapsed : SystemClock.elapsedRealtime();
    TripStore.Trip t = recorder.trip;
    t.secs = Math.max(0, (end - tripStartElapsed) / 1000);
    t.meters = tripMeters;
    t.maxMps = tripMaxMps;
    t.overSecs = tripOverMs / 1000;
    t.maxG = gMeter != null ? gMeter.peak : 0;
    // Very short "trips" (moving the car in the driveway) are not worth a list entry.
    boolean keep = t.meters >= 160 && t.secs >= 30;
    boolean saved = recorder.finish(keep);
    recorder = null;
    TripService.stop(this);
    refreshTripButton();
    showLastTrip();
    if (page == PAGE_TRIPS) refreshTrips();
    Toast.makeText(this, saved ? "Trip saved" : "Trip too short to keep", Toast.LENGTH_SHORT).show();
    if (!resumed) stopGps();
    refreshTrip();
  }

  private void checkAutoStop() {
    if (!tripRunning || !prefs.getBoolean("auto_trips", true)) return;
    if (SystemClock.elapsedRealtime() - lastMovingElapsed > AUTO_STOP_MS) stopTrip(true);
  }

  private void refreshTripButton() {
    if (tripRunning) {
      tripButton.setText("Stop and save trip");
      ui.setButtonColor(tripButton, 0xFF3A1A18, 0xFF2A1210, 0xFFFF8A80);
      tripState.setText("\u25CF Recording");
      tripState.setTextColor(Ui.BAD);
    } else {
      tripButton.setText("Start trip");
      ui.setButtonColor(tripButton, Ui.ACCENT, Ui.ACCENT_DARK, 0xFF1A0E06);
      boolean auto = prefs.getBoolean("auto_trips", true);
      tripState.setText(auto ? "Starts by itself when you drive" : "");
      tripState.setTextColor(Ui.TEXT3);
    }
  }

  private void refreshTrip() {
    if (!tripRunning) {
      timeView.setText("0:00");
      distView.setText(formatDistance(0));
      avgView.setText(formatSpeedWithUnit(0));
      maxView.setText(formatSpeedWithUnit(0));
      overView.setText("0:00");
      overView.setTextColor(Ui.TEXT);
      return;
    }
    long secs = (SystemClock.elapsedRealtime() - tripStartElapsed) / 1000;
    timeView.setText(formatTime(secs));
    distView.setText(formatDistance(tripMeters));
    avgView.setText(formatSpeedWithUnit(secs > 0 ? tripMeters / secs : 0));
    maxView.setText(formatSpeedWithUnit(tripMaxMps));
    overView.setText(formatTime(tripOverMs / 1000));
    overView.setTextColor(tripOverMs >= 1000 ? Ui.BAD : Ui.TEXT);
  }

  private void showLastTrip() {
    ArrayList<TripStore.Trip> all = store.list();
    if (all.isEmpty()) {
      lastTripView.setText("Your trips will show up under Trips.");
      return;
    }
    TripStore.Trip t = all.get(0);
    lastTripView.setText("Last trip: " + formatDistance(t.meters) + " in " + formatTime(t.secs) + ", top " + formatSpeedWithUnit(t.maxMps));
  }

  // ---------- Formatting ----------

  private void setSpeed(double mps) {
    String v = mps < 0 ? "--" : String.valueOf(Math.round(mps * (metric ? MPS_TO_KMH : MPS_TO_MPH)));
    speedView.setText(v);
    unitView.setText(metric ? "km/h" : "mph");
    mapSpeedView.setText(v + (metric ? " km/h" : " mph"));
    boolean over = speedLimitMph > 0 && mps >= 0 && mps * MPS_TO_MPH > speedLimitMph + warnMarginMph + 0.5;
    int color = over ? Ui.BAD : Ui.TEXT;
    speedView.setTextColor(color);
    mapSpeedView.setTextColor(color);
  }

  private String formatSpeedWithUnit(double mps) {
    return Math.round(mps * (metric ? MPS_TO_KMH : MPS_TO_MPH)) + (metric ? " km/h" : " mph");
  }

  private String formatDistance(double meters) {
    if (metric) return String.format(Locale.US, "%.1f km", meters / 1000.0);
    return String.format(Locale.US, "%.1f mi", meters / M_PER_MILE);
  }

  private static String formatTime(long secs) {
    long h = secs / 3600, m = (secs % 3600) / 60, s = secs % 60;
    if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
    return String.format(Locale.US, "%d:%02d", m, s);
  }

  // ---------- UI (built in code, no XML layouts) ----------

  private int dp(float v) {
    return ui.dp(v);
  }

  private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT, WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

  private View buildUi() {
    pages[PAGE_DRIVE] = buildDrivePage();
    pages[PAGE_MAP] = buildMapPage();
    pages[PAGE_TRIPS] = buildTripsPage();
    pages[PAGE_SETTINGS] = buildSettingsPage();

    FrameLayout content = new FrameLayout(this);
    for (View p : pages) content.addView(p, new FrameLayout.LayoutParams(MATCH, MATCH));

    // Navigation bar at the bottom, in thumb reach.
    LinearLayout bar = new LinearLayout(this);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setBackgroundColor(0xFF12161C);
    bar.setPadding(dp(6), dp(6), dp(6), dp(6));
    String[] labels = {"Drive", "Map", "Trips", "Settings"};
    for (int i = 0; i < 4; i++) {
      final int p = i;
      TextView t = ui.text(15, Ui.TEXT2, true);
      t.setText(labels[i]);
      t.setGravity(Gravity.CENTER);
      t.setPadding(0, dp(10), 0, dp(10));
      t.setClickable(true);
      t.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) {
          showPage(p);
        }
      });
      tabs[i] = t;
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1);
      lp.setMargins(dp(3), 0, dp(3), 0);
      bar.addView(t, lp);
    }

    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(LinearLayout.VERTICAL);
    outer.setBackgroundColor(Ui.BG);
    outer.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
    View line = new View(this);
    line.setBackgroundColor(Ui.CARD_LINE);
    outer.addView(line, new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(1))));
    outer.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
    return outer;
  }

  private View buildDrivePage() {
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(dp(16), dp(12), dp(16), dp(16));

    // Header: brand and GPS state.
    LinearLayout header = ui.row();
    TextView brand = ui.text(16, Ui.ACCENT, true);
    brand.setText("KUDARI");
    header.addView(brand, new LinearLayout.LayoutParams(0, WRAP, 1));
    gpsView = ui.text(13, Ui.TEXT2, false);
    gpsView.setBackgroundDrawable(ui.round(Ui.CARD, 14, Ui.CARD_LINE));
    gpsView.setPadding(dp(10), dp(4), dp(10), dp(4));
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
    header.addView(gpsView);
    root.addView(header);

    // Speed.
    speedView = ui.text(112, Ui.TEXT, false);
    speedView.setTypeface(Ui.light());
    speedView.setGravity(Gravity.CENTER_HORIZONTAL);
    speedView.setIncludeFontPadding(false);
    speedView.setPadding(0, dp(12), 0, 0);
    root.addView(speedView, new LinearLayout.LayoutParams(MATCH, WRAP));
    unitView = ui.text(18, Ui.TEXT2, false);
    unitView.setGravity(Gravity.CENTER_HORIZONTAL);
    root.addView(unitView, new LinearLayout.LayoutParams(MATCH, WRAP));

    limitView = limitSign(24);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
    lp.gravity = Gravity.CENTER_HORIZONTAL;
    lp.topMargin = dp(10);
    root.addView(limitView, lp);

    // Next turn while navigating; tap to open the map.
    navLineView = ui.text(16, Color.WHITE, true);
    navLineView.setBackgroundDrawable(ui.round(0xFF0B3D5C, 14, 0));
    navLineView.setPadding(dp(14), dp(10), dp(14), dp(10));
    navLineView.setVisibility(View.GONE);
    navLineView.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showPage(PAGE_MAP);
      }
    });
    root.addView(navLineView, ui.cardParams(14));

    // Where to?
    LinearLayout searchRow = ui.row();
    TextView search = searchBar("Where to?");
    searchRow.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1));
    homeChip = ui.text(15, Ui.TEXT, true);
    homeChip.setText("Home");
    homeChip.setGravity(Gravity.CENTER);
    homeChip.setPadding(dp(16), 0, dp(16), 0);
    homeChip.setBackgroundDrawable(ui.pressable(Ui.RAISED, Ui.CARD_LINE, 24, Ui.CARD_LINE));
    homeChip.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        goHome();
      }
    });
    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(WRAP, dp(48));
    hp.leftMargin = dp(8);
    searchRow.addView(homeChip, hp);
    root.addView(searchRow, ui.cardParams(16));

    // Trip card.
    LinearLayout card = ui.card();
    LinearLayout top = ui.row();
    TextView cap = ui.text(13, Ui.TEXT2, true);
    cap.setText("TRIP");
    top.addView(cap, new LinearLayout.LayoutParams(0, WRAP, 1));
    tripState = ui.text(13, Ui.TEXT3, false);
    top.addView(tripState);
    card.addView(top);
    LinearLayout r1 = ui.row();
    timeView = ui.stat(r1, "Time", 1);
    distView = ui.stat(r1, "Distance", 1);
    card.addView(r1);
    LinearLayout r2 = ui.row();
    avgView = ui.stat(r2, "Average", 1);
    maxView = ui.stat(r2, "Top speed", 1);
    card.addView(r2);
    LinearLayout r3 = ui.row();
    overView = ui.stat(r3, "Over the limit", 1);
    r3.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    card.addView(r3);
    root.addView(card, ui.cardParams(12));

    // G meter (optional).
    LinearLayout gcard = ui.card();
    TextView gcap = ui.text(13, Ui.TEXT2, true);
    gcap.setText("G METER");
    gcard.addView(gcap);
    gMeter = new GMeterView(this);
    gcard.addView(gMeter, new LinearLayout.LayoutParams(MATCH, dp(150)));
    gMeterCard = gcard;
    root.addView(gcard, ui.cardParams(12));

    tripButton = ui.button("Start trip", true);
    tripButton.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        if (tripRunning) stopTrip(false);
        else startTrip();
      }
    });
    root.addView(tripButton, ui.cardParams(16));

    lastTripView = ui.text(13, Ui.TEXT3, false);
    lastTripView.setGravity(Gravity.CENTER_HORIZONTAL);
    lastTripView.setPadding(0, dp(10), 0, 0);
    lastTripView.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showPage(PAGE_TRIPS);
      }
    });
    root.addView(lastTripView, new LinearLayout.LayoutParams(MATCH, WRAP));

    refreshTripButton();
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(Ui.BG);
    scroll.addView(root);
    return scroll;
  }

  private void updateGMeter() {
    boolean on = prefs.getBoolean("gmeter", false);
    gMeterCard.setVisibility(on ? View.VISIBLE : View.GONE);
    // The motion sensor runs only while the meter is on screen.
    if (on && resumed && page == PAGE_DRIVE) gMeter.start();
    else gMeter.stop();
  }

  /** A rounded search field look-alike; tapping it opens search. */
  private TextView searchBar(String hint) {
    TextView t = ui.text(17, Ui.TEXT2, false);
    t.setText(hint);
    t.setGravity(Gravity.CENTER_VERTICAL);
    t.setPadding(dp(18), 0, dp(18), 0);
    t.setSingleLine(true);
    t.setBackgroundDrawable(ui.pressable(0xF21E242C, 0xF2262E38, 24, 0xFF2E3640));
    t.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        showSearch();
      }
    });
    return t;
  }

  private View buildMapPage() {
    FrameLayout pageView = new FrameLayout(this);
    mapView = new MapView(this);
    pageView.addView(mapView, new FrameLayout.LayoutParams(MATCH, MATCH));

    LinearLayout top = new LinearLayout(this);
    top.setOrientation(LinearLayout.VERTICAL);
    top.setPadding(dp(10), dp(10), dp(10), 0);

    // Next turn banner (replaces the search bar while navigating).
    LinearLayout banner = ui.row();
    banner.setBackgroundDrawable(ui.round(0xF20B3D5C, 16, 0));
    banner.setPadding(dp(12), dp(8), dp(12), dp(8));
    navArrowView = ui.text(36, Color.WHITE, true);
    navArrowView.setGravity(Gravity.CENTER);
    navArrowView.setMinWidth(dp(52));
    banner.addView(navArrowView);
    LinearLayout bannerText = new LinearLayout(this);
    bannerText.setOrientation(LinearLayout.VERTICAL);
    navDistView = ui.text(24, Color.WHITE, true);
    navTextView = ui.text(16, 0xFFD6ECF8, false);
    bannerText.addView(navDistView);
    bannerText.addView(navTextView);
    banner.addView(bannerText, new LinearLayout.LayoutParams(0, WRAP, 1));
    banner.setVisibility(View.GONE);
    navBanner = banner;
    top.addView(banner, new LinearLayout.LayoutParams(MATCH, WRAP));

    mapSearch = searchBar("Search places, streets, towns");
    top.addView(mapSearch, new LinearLayout.LayoutParams(MATCH, dp(48)));

    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setPadding(0, dp(10), 0, 0);

    LinearLayout left = new LinearLayout(this);
    left.setOrientation(LinearLayout.VERTICAL);
    mapSpeedView = ui.text(26, Ui.TEXT, true);
    mapSpeedView.setBackgroundDrawable(ui.round(0xE6171C23, 14, 0xFF2E3640));
    mapSpeedView.setPadding(dp(12), dp(4), dp(12), dp(4));
    left.addView(mapSpeedView);
    mapLimitView = limitSign(16);
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(WRAP, WRAP);
    mlp.topMargin = dp(6);
    left.addView(mapLimitView, mlp);
    row.addView(left);
    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

    LinearLayout controls = new LinearLayout(this);
    controls.setOrientation(LinearLayout.VERTICAL);
    TextView plus = ui.roundButton("+");
    TextView minus = ui.roundButton("\u2212");
    followButton = ui.roundButton("\u25CE");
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
    followButton.setTextColor(Ui.BLUE);
    mapView.setListener(new MapView.Listener() {
      @Override public void onFollowChanged(boolean following) {
        followButton.setTextColor(following ? Ui.BLUE : Ui.TEXT);
      }

      @Override public void onLongPress(final float x, final float y) {
        new AlertDialog.Builder(MainActivity.this)
            .setItems(new String[] {"Directions to here", "Set as Home"}, new DialogInterface.OnClickListener() {
              @Override public void onClick(DialogInterface d, int which) {
                if (which == 0) startRouteTo(x, y, "Dropped pin");
                else setHome(x, y, "Home");
              }
            })
            .show();
      }

      @Override public void onPlaceTap(String name, int kind, final float x, final float y) {
        showPlace(name, kind, x, y);
      }
    });
    for (TextView b : new TextView[] {plus, minus, followButton}) {
      LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(48), dp(48));
      bp.bottomMargin = dp(8);
      controls.addView(b, bp);
    }
    row.addView(controls);
    top.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
    pageView.addView(top, new FrameLayout.LayoutParams(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

    // Bottom: status line, route summary with End, map credit.
    LinearLayout bottom = new LinearLayout(this);
    bottom.setOrientation(LinearLayout.VERTICAL);
    bottom.setPadding(dp(10), 0, dp(10), dp(4));
    mapStatusView = ui.text(13, Ui.TEXT, false);
    mapStatusView.setBackgroundDrawable(ui.round(0xE6171C23, 12, 0));
    mapStatusView.setPadding(dp(12), dp(6), dp(12), dp(6));
    mapStatusView.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        if (showingSavedTrip) hideSavedTrip();
      }
    });
    bottom.addView(mapStatusView, new LinearLayout.LayoutParams(MATCH, WRAP));

    LinearLayout nb = ui.row();
    nb.setBackgroundDrawable(ui.round(0xF2171C23, 16, 0xFF2E3640));
    nb.setPadding(dp(14), dp(6), dp(6), dp(6));
    navSummaryView = ui.text(16, Ui.TEXT, true);
    nb.addView(navSummaryView, new LinearLayout.LayoutParams(0, WRAP, 1));
    TextView end = ui.text(15, 0xFFFF8A80, true);
    end.setText("End");
    end.setGravity(Gravity.CENTER);
    end.setPadding(dp(18), dp(8), dp(18), dp(8));
    end.setBackgroundDrawable(ui.pressable(0xFF3A1A18, 0xFF2A1210, 20, 0));
    end.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        endRoute();
      }
    });
    nb.addView(end);
    nb.setVisibility(View.GONE);
    navBottom = nb;
    LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(MATCH, WRAP);
    nlp.topMargin = dp(6);
    bottom.addView(nb, nlp);

    TextView credit = ui.text(10, 0xFF9AA3AE, false);
    credit.setText("\u00A9 OpenStreetMap contributors");
    credit.setPadding(dp(6), dp(2), dp(6), dp(2));
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(WRAP, WRAP);
    clp.gravity = Gravity.RIGHT;
    bottom.addView(credit, clp);
    pageView.addView(bottom, new FrameLayout.LayoutParams(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    return pageView;
  }

  // ---------- Trips ----------

  private View buildTripsPage() {
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Ui.BG);
    root.setPadding(dp(16), dp(12), dp(16), 0);
    TextView title = ui.text(24, Ui.TEXT, true);
    title.setText("Trips");
    root.addView(title);
    tripsSummary = ui.text(14, Ui.TEXT2, false);
    tripsSummary.setPadding(0, dp(2), 0, dp(10));
    root.addView(tripsSummary);
    tripsEmpty = ui.text(15, Ui.TEXT3, false);
    tripsEmpty.setText("No trips yet. Trips start by themselves when you drive off (you can turn that off in Settings), or tap Start trip on the Drive screen.");
    tripsEmpty.setPadding(0, dp(20), 0, 0);
    root.addView(tripsEmpty);
    tripList = new ListView(this);
    tripList.setDivider(null);
    tripList.setDividerHeight(dp(8));
    tripList.setSelector(new android.graphics.drawable.ColorDrawable(0));
    tripList.setCacheColorHint(0);
    tripAdapter = new TripAdapter();
    tripList.setAdapter(tripAdapter);
    tripList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
      @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        if (position < trips.size()) showTrip(trips.get(position));
      }
    });
    root.addView(tripList, new LinearLayout.LayoutParams(MATCH, 0, 1));
    return root;
  }

  private void refreshTrips() {
    trips.clear();
    trips.addAll(store.list());
    double m = 0;
    long secs = 0;
    for (TripStore.Trip t : trips) {
      m += t.meters;
      secs += t.secs;
    }
    tripsSummary.setText(trips.size() + (trips.size() == 1 ? " trip" : " trips") + " \u00B7 " + formatDistance(m) + " \u00B7 " + formatTime(secs) + " driving");
    tripsEmpty.setVisibility(trips.isEmpty() ? View.VISIBLE : View.GONE);
    tripAdapter.notifyDataSetChanged();
  }

  private final class TripAdapter extends BaseAdapter {
    @Override public int getCount() {
      return trips.size();
    }

    @Override public Object getItem(int i) {
      return trips.get(i);
    }

    @Override public long getItemId(int i) {
      return trips.get(i).id;
    }

    @Override public View getView(int i, View convert, ViewGroup parent) {
      LinearLayout card = (LinearLayout) convert;
      if (card == null) {
        card = ui.card();
        card.setBackgroundDrawable(ui.pressable(Ui.CARD, Ui.RAISED, 16, Ui.CARD_LINE));
        card.addView(ui.text(16, Ui.TEXT, true));
        card.addView(ui.text(14, Ui.TEXT2, false));
      }
      TripStore.Trip t = trips.get(i);
      ((TextView) card.getChildAt(0)).setText(t.title());
      StringBuilder sb = new StringBuilder();
      sb.append(formatDistance(t.meters)).append(" \u00B7 ").append(formatTime(t.secs)).append(" \u00B7 top ").append(formatSpeedWithUnit(t.maxMps));
      if (t.overSecs >= 5) sb.append(" \u00B7 ").append(formatTime(t.overSecs)).append(" over limit");
      ((TextView) card.getChildAt(1)).setText(sb.toString());
      return card;
    }
  }

  private void showTrip(final TripStore.Trip t) {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(8), dp(16), dp(8));
    LinearLayout r1 = ui.row();
    ui.stat(r1, "Distance", 1).setText(formatDistance(t.meters));
    ui.stat(r1, "Time", 1).setText(formatTime(t.secs));
    box.addView(r1);
    LinearLayout r2 = ui.row();
    ui.stat(r2, "Average", 1).setText(formatSpeedWithUnit(t.secs > 0 ? t.meters / t.secs : 0));
    ui.stat(r2, "Top speed", 1).setText(formatSpeedWithUnit(t.maxMps));
    box.addView(r2);
    LinearLayout r3 = ui.row();
    TextView over = ui.stat(r3, "Over the limit", 1);
    over.setText(formatTime(t.overSecs));
    if (t.overSecs >= 5) over.setTextColor(Ui.BAD);
    TextView g = ui.stat(r3, "Peak G", 1);
    g.setText(t.maxG > 0 ? String.format(Locale.US, "%.2f g", t.maxG) : "--");
    box.addView(r3);
    final SpeedGraphView graph = new SpeedGraphView(this);
    LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(MATCH, dp(150));
    gp.topMargin = dp(10);
    box.addView(graph, gp);
    TextView gl = ui.text(12, Ui.TEXT3, false);
    gl.setText("Speed over the trip; red where it was over the limit.");
    box.addView(gl);
    LinearLayout actions = ui.row();
    TextView onMap = ui.button("Show on map", false);
    TextView gpx = ui.button("Share GPX", false);
    LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, WRAP, 1);
    ap.rightMargin = dp(8);
    actions.addView(onMap, ap);
    actions.addView(gpx, new LinearLayout.LayoutParams(0, WRAP, 1));
    box.addView(actions, ui.cardParams(14));
    ScrollView scroll = new ScrollView(this);
    scroll.addView(box);

    final AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle(t.title())
        .setView(scroll)
        .setPositiveButton("Close", null)
        .setNeutralButton("Rename", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            renameTrip(t);
          }
        })
        .setNegativeButton("Delete", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            confirmDelete(t);
          }
        })
        .create();
    // Read the points off the UI thread (at most 2,000, enough for the graph).
    new Thread(new Runnable() {
      @Override public void run() {
        final TripStore.Track tr;
        try {
          tr = store.read(t.id, 2000);
        } catch (Throwable e) {
          return;
        }
        runOnUiThread(new Runnable() {
          @Override public void run() {
            graph.set(tr, metric, warnMarginMph);
          }
        });
      }
    }, "trip-read").start();
    onMap.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        if (tripRunning) {
          Toast.makeText(MainActivity.this, "Stop the current trip first", Toast.LENGTH_SHORT).show();
          return;
        }
        dialog.dismiss();
        showTripOnMap(t);
      }
    });
    gpx.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        shareGpx(t);
      }
    });
    dialog.show();
  }

  private void showTripOnMap(final TripStore.Trip t) {
    if (mapData == null) {
      Toast.makeText(this, "The map is still loading", Toast.LENGTH_SHORT).show();
      return;
    }
    final MapData m = mapData;
    new Thread(new Runnable() {
      @Override public void run() {
        final float[] xy;
        try {
          TripStore.Track tr = store.read(t.id, 20000);
          xy = new float[tr.n * 2];
          for (int i = 0; i < tr.n; i++) {
            xy[i * 2] = (float) m.projX(tr.lon[i]);
            xy[i * 2 + 1] = (float) m.projY(tr.lat[i]);
          }
        } catch (Throwable e) {
          return;
        }
        runOnUiThread(new Runnable() {
          @Override public void run() {
            if (tripRunning) return;
            showingSavedTrip = true;
            showPage(PAGE_MAP);
            mapView.showTrack(xy, xy.length);
            updateMapStatus();
          }
        });
      }
    }, "trip-map").start();
  }

  private void hideSavedTrip() {
    showingSavedTrip = false;
    mapView.clearTrail();
    updateMapStatus();
  }

  private void shareGpx(final TripStore.Trip t) {
    new Thread(new Runnable() {
      @Override public void run() {
        final File f = store.exportGpx(t);
        runOnUiThread(new Runnable() {
          @Override public void run() {
            if (f == null) {
              Toast.makeText(MainActivity.this, "Could not write the GPX file", Toast.LENGTH_SHORT).show();
              return;
            }
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/gpx+xml");
            send.putExtra(Intent.EXTRA_STREAM, ExportProvider.uriFor(f));
            send.putExtra(Intent.EXTRA_SUBJECT, t.title());
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
              startActivity(Intent.createChooser(send, "Share trip as GPX"));
            } catch (RuntimeException e) {
              Toast.makeText(MainActivity.this, "No app on this phone can take a GPX file", Toast.LENGTH_SHORT).show();
            }
          }
        });
      }
    }, "gpx").start();
  }

  private void renameTrip(final TripStore.Trip t) {
    final EditText name = new EditText(this);
    name.setSingleLine(true);
    name.setText(t.name);
    name.setHint(t.title());
    new AlertDialog.Builder(this)
        .setTitle("Rename trip")
        .setView(name)
        .setPositiveButton("Save", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            t.name = name.getText().toString().trim();
            store.save(t);
            refreshTrips();
            showLastTrip();
          }
        })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private void confirmDelete(final TripStore.Trip t) {
    new AlertDialog.Builder(this)
        .setMessage("Delete " + t.title() + "? This can't be undone.")
        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            store.delete(t.id);
            refreshTrips();
            showLastTrip();
          }
        })
        .setNegativeButton("Cancel", null)
        .show();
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

  private LinearLayout section(LinearLayout parent, String label) {
    TextView t = ui.text(13, Ui.ACCENT, true);
    t.setText(label.toUpperCase(Locale.US));
    t.setPadding(dp(4), dp(18), 0, dp(6));
    parent.addView(t);
    LinearLayout card = ui.card();
    parent.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
    return card;
  }

  private TextView note(LinearLayout parent, String s) {
    TextView t = ui.text(13, Ui.TEXT3, false);
    t.setText(s);
    t.setPadding(0, dp(2), 0, dp(6));
    parent.addView(t);
    return t;
  }

  private interface Toggle {
    void set(boolean on);
  }

  private CheckBox check(LinearLayout parent, String label, final String key, boolean def, final Toggle then) {
    CheckBox cb = new CheckBox(this);
    cb.setText(label);
    cb.setTextColor(Ui.TEXT);
    cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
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
      rb.setTextColor(Ui.TEXT);
      rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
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
    root.setPadding(dp(16), dp(12), dp(16), dp(24));
    TextView title = ui.text(24, Ui.TEXT, true);
    title.setText("Settings");
    root.addView(title);

    LinearLayout units = section(root, "Units");
    choice(units, new String[] {"Miles (mph)", "Kilometres (km/h)"}, metric ? 1 : 0, new RadioGroup.OnCheckedChangeListener() {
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

    LinearLayout warn = section(root, "Speed Warning");
    note(warn, "Your speed turns red when you go over the posted limit by:");
    int[] margins = {0, 5, 10};
    int sel = 0;
    for (int i = 0; i < margins.length; i++) if (margins[i] == warnMarginMph) sel = i;
    choice(warn, new String[] {"Any amount", "More than 5 mph", "More than 10 mph"}, sel, new RadioGroup.OnCheckedChangeListener() {
      @Override public void onCheckedChanged(RadioGroup g, int id) {
        warnMarginMph = new int[] {0, 5, 10}[id - 1000];
        prefs.edit().putInt("warn_margin", warnMarginMph).apply();
        setSpeed(lastMps);
      }
    });

    LinearLayout tripsBox = section(root, "Trips");
    check(tripsBox, "Start and stop trips by themselves", "auto_trips", true, new Toggle() {
      @Override public void set(boolean on) {
        refreshTripButton();
      }
    });
    note(tripsBox, "A trip starts when you drive off above 15 mph and is saved after 5 minutes parked. Works while Kudari Lite is open.");

    LinearLayout dir = section(root, "Directions");
    check(dir, "Spoken directions", "voice", true, new Toggle() {
      @Override public void set(boolean on) {
        if (on && nav != null) initTts();
        if (!on && tts != null) tts.stop();
      }
    });
    check(dir, "Use dirt and ranch roads for directions", "route_tracks", false, null);
    note(dir, "Off by default: many are gated or private even when the map doesn't say so.");
    homeView = ui.text(15, Ui.TEXT, false);
    homeView.setPadding(0, dp(8), 0, dp(4));
    dir.addView(homeView);
    TextView clearHome = ui.button("Clear Home", false);
    clearHome.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        prefs.edit().remove("home_x").remove("home_y").remove("home_name").apply();
        refreshHome();
      }
    });
    dir.addView(clearHome, ui.cardParams(4));
    note(dir, "Set Home from a place's card, or by pressing and holding the map.");

    LinearLayout places = section(root, "Places on the Map");
    note(places, "Gas, food and health show at normal driving zoom; the rest show a little closer in. Tap a place for directions.");
    for (int g = 0; g < MapData.GROUP_LABELS.length; g++) {
      final int group = g;
      check(places, MapData.GROUP_LABELS[g], "poi_g" + g, true, new Toggle() {
        @Override public void set(boolean on) {
          mapView.setPoiGroup(group, on);
        }
      });
    }

    LinearLayout map = section(root, "Map");
    check(map, "Building outlines (street level)", "show_buildings", true, new Toggle() {
      @Override public void set(boolean on) {
        mapView.setShowBuildings(on);
      }
    });
    check(map, "Dirt and ranch roads", "show_tracks", true, new Toggle() {
      @Override public void set(boolean on) {
        mapView.setShowTracks(on);
      }
    });

    LinearLayout screen = section(root, "Drive Screen");
    check(screen, "Keep the screen on", "keep_screen", true, new Toggle() {
      @Override public void set(boolean on) {
        applyKeepScreenOn(on);
      }
    });
    check(screen, "G meter", "gmeter", false, new Toggle() {
      @Override public void set(boolean on) {
        updateGMeter();
      }
    });
    note(screen, "For a phone mounted upright facing you. Uses the motion sensor only while the Drive screen is open.");

    LinearLayout mem = section(root, "Memory");
    memoryView = ui.text(14, Ui.TEXT2, false);
    mem.addView(memoryView);
    crashButton = ui.button("Show the last crash report", false);
    crashButton.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) {
        final String r = CrashLog.last(MainActivity.this);
        if (r == null) return;
        new AlertDialog.Builder(MainActivity.this)
            .setTitle("Last crash report")
            .setMessage(r)
            .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
              @Override public void onClick(DialogInterface d, int which) {
                CrashLog.copy(MainActivity.this, r);
              }
            })
            .setNegativeButton("Close", null)
            .show();
      }
    });
    mem.addView(crashButton, ui.cardParams(10));

    TextView about = ui.text(12, Ui.TEXT3, false);
    about.setPadding(dp(4), dp(18), 0, 0);
    about.setText("Kudari Lite \u00B7 Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
        + ")\nMap data \u00A9 OpenStreetMap contributors, ODbL");
    root.addView(about);

    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(Ui.BG);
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
    crashButton.setVisibility(CrashLog.last(this) != null ? View.VISIBLE : View.GONE);
  }

  // ---------- Home and recent places ----------

  private boolean hasHome() {
    return prefs.contains("home_x");
  }

  private void setHome(float x, float y, String name) {
    prefs.edit().putFloat("home_x", x).putFloat("home_y", y).putString("home_name", name == null || name.length() == 0 ? "Home" : name).apply();
    refreshHome();
    Toast.makeText(this, "Saved as Home", Toast.LENGTH_SHORT).show();
  }

  private void refreshHome() {
    homeChip.setVisibility(hasHome() ? View.VISIBLE : View.GONE);
    if (homeView != null) homeView.setText(hasHome() ? "Home: " + prefs.getString("home_name", "Home") : "No Home set");
  }

  private void goHome() {
    if (!hasHome()) return;
    showPage(PAGE_MAP);
    startRouteTo(prefs.getFloat("home_x", 0), prefs.getFloat("home_y", 0), "Home");
  }

  private void addRecent(String name, float x, float y) {
    if (name == null || name.length() == 0) return;
    String clean = name.replace('\t', ' ').replace('\n', ' ');
    ArrayList<String> lines = new ArrayList<String>();
    lines.add(clean + "\t" + x + "\t" + y);
    for (String l : prefs.getString("recent", "").split("\n")) {
      if (l.length() == 0 || l.startsWith(clean + "\t")) continue;
      if (lines.size() >= 6) break;
      lines.add(l);
    }
    StringBuilder sb = new StringBuilder();
    for (String l : lines) sb.append(l).append('\n');
    prefs.edit().putString("recent", sb.toString()).apply();
  }

  /** Home and recent destinations, shown before anything is typed. */
  private ArrayList<MapData.Place> savedPlaces() {
    ArrayList<MapData.Place> out = new ArrayList<MapData.Place>();
    if (hasHome()) {
      MapData.Place p = new MapData.Place();
      p.name = "Home";
      p.context = prefs.getString("home_name", "Home");
      p.kind = -1;
      p.x = prefs.getFloat("home_x", 0);
      p.y = prefs.getFloat("home_y", 0);
      out.add(p);
    }
    for (String l : prefs.getString("recent", "").split("\n")) {
      String[] f = l.split("\t");
      if (f.length != 3) continue;
      try {
        MapData.Place p = new MapData.Place();
        p.name = f[0];
        p.context = "Recent";
        p.kind = -1;
        p.x = Float.parseFloat(f[1]);
        p.y = Float.parseFloat(f[2]);
        out.add(p);
      } catch (NumberFormatException ignored) {
      }
    }
    return out;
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
        .setNeutralButton("Set as Home", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            setHome(x, y, name);
          }
        })
        .setNegativeButton("Close", null)
        .show();
  }

  // ---------- Speed limit ----------

  private TextView limitSign(float sp) {
    TextView t = ui.text(sp, Color.BLACK, true);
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
    if (mapData == null) {
      setSpeed(mps);
      return;
    }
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
        say("You have arrived");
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
      speakGuidance(mps);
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
    if (mapData == null) {
      Toast.makeText(this, "The map is still loading", Toast.LENGTH_SHORT).show();
      return;
    }
    if (name == null || name.length() == 0) name = "Destination";
    destX = x;
    destY = y;
    destName = name;
    arrivedShown = false;
    spokenFor = null;
    if (!"Dropped pin".equals(name) && !"Home".equals(name)) addRecent(name, x, y);
    mapView.setDestination(true, x, y);
    navBanner.setVisibility(View.VISIBLE);
    mapSearch.setVisibility(View.GONE);
    navBottom.setVisibility(View.VISIBLE);
    navArrowView.setText("");
    navDistView.setText(name);
    navSummaryView.setText("");
    if (prefs.getBoolean("voice", true)) initTts();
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
          m.trimMemory();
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
            spokenFor = null;
            mapView.setRoute(route);
            if (!Double.isNaN(lastLat)) {
              nav.update((float) mapData.projX(lastLon), (float) mapData.projY(lastLat));
            }
            updateNavUi();
            if (!reroute) {
              say("Route to " + destName + ", " + spokenDuration(nav.remainingSec()));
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
    spokenFor = null;
    mapView.setRoute(null);
    mapView.setDestination(false, 0, 0);
    navBanner.setVisibility(View.GONE);
    mapSearch.setVisibility(View.VISIBLE);
    navBottom.setVisibility(View.GONE);
    navLineView.setVisibility(View.GONE);
    if (tts != null) tts.stop();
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
    navLineView.setText(next.arrow + "  In " + dist + ": " + next.text);
    navLineView.setVisibility(View.VISIBLE);
  }

  // ---------- Spoken directions ----------

  private void initTts() {
    if (tts != null) return;
    try {
      tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
        @Override public void onInit(int status) {
          ttsReady = status == TextToSpeech.SUCCESS;
          if (ttsReady && tts != null) tts.setLanguage(Locale.US);
        }
      });
    } catch (RuntimeException e) {
      tts = null;
    }
  }

  @SuppressWarnings("deprecation")
  private void say(String s) {
    if (tts == null || !ttsReady || !prefs.getBoolean("voice", true)) return;
    try {
      tts.speak(s, TextToSpeech.QUEUE_FLUSH, (HashMap<String, String>) null);
    } catch (RuntimeException ignored) {
    }
  }

  /** One early heads-up and one "now" prompt per turn, timed by distance and speed. */
  private void speakGuidance(double mps) {
    if (nav == null || arrivedShown) return;
    Navigator.Maneuver next = nav.next();
    float d = next.atM - nav.alongM;
    if (next != spokenFor) {
      spokenFor = next;
      spokenStage = 0;
    }
    double v = Math.max(5, mps);
    if (spokenStage == 0 && d > 250 && d < Math.max(500, v * 35)) {
      spokenStage = 1;
      say("In " + spokenDistance(d) + ", " + lowerFirst(next.text));
    } else if (spokenStage < 2 && d <= Math.max(50, v * 7)) {
      spokenStage = 2;
      say(next.text);
    }
  }

  private static String lowerFirst(String s) {
    return s.length() == 0 ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
  }

  private String spokenDistance(float m) {
    if (metric) {
      if (m < 950) return Math.round(m / 50) * 50 + " meters";
      return String.format(Locale.US, "%.1f kilometers", m / 1000);
    }
    float feet = m * 3.28084f;
    if (feet < 1000) return Math.max(100, Math.round(feet / 100) * 100) + " feet";
    float mi = m / 1609.344f;
    if (mi < 0.375) return "a quarter mile";
    if (mi < 0.625) return "half a mile";
    if (mi < 0.875) return "three quarters of a mile";
    return mi < 1.25 ? "1 mile" : String.format(Locale.US, "%.1f miles", mi);
  }

  private static String spokenDuration(float sec) {
    int min = Math.max(1, Math.round(sec / 60));
    if (min < 60) return min + (min == 1 ? " minute" : " minutes");
    return (min / 60) + " hours " + (min % 60) + " minutes";
  }

  // ---------- Search ----------

  private void showSearch() {
    if (mapData == null) {
      Toast.makeText(this, "The map is still loading", Toast.LENGTH_SHORT).show();
      return;
    }
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(12), dp(8), dp(12), 0);
    final EditText query = new EditText(this);
    query.setHint("Place, street or town (try \"heb georgetown\")");
    query.setSingleLine(true);
    box.addView(query);
    final TextView hint = ui.text(13, 0xFF999999, false);
    box.addView(hint);
    final ListView list = new ListView(this);
    final ArrayList<MapData.Place> hits = new ArrayList<MapData.Place>();
    final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
    list.setAdapter(adapter);
    box.addView(list, new LinearLayout.LayoutParams(MATCH, dp(300)));
    final int[] seq = new int[1];
    final float nearX = Double.isNaN(lastLat) ? Float.NaN : (float) mapData.projX(lastLon);
    final float nearY = Double.isNaN(lastLat) ? Float.NaN : (float) mapData.projY(lastLat);
    // Search the part of the map on screen first, then outward from its middle. While the map
    // follows the car its middle is the car. Distances shown stay measured from the car.
    final float aroundX = mapView.centerX();
    final float aroundY = mapView.centerY();
    final MapData m = mapData;
    final Runnable show = new Runnable() {
      @Override public void run() {
        adapter.clear();
        for (MapData.Place p : hits) {
          StringBuilder sb = new StringBuilder(p.name);
          String kind = MapData.kindLabel(p.kind);
          if (kind.length() > 0) sb.append("  \u00B7 ").append(kind);
          if (p.context != null && !p.context.equals(p.name)) sb.append(", ").append(p.context);
          if (!Float.isNaN(nearX)) {
            float d = (float) Math.hypot(p.x - nearX, p.y - nearY) * m.cosAt(p.y);
            sb.append("  (").append(Navigator.distanceText(d, metric)).append(")");
          }
          adapter.add(sb.toString());
        }
        adapter.notifyDataSetChanged();
      }
    };
    final Runnable filter = new Runnable() {
      @Override public void run() {
        final String q = query.getText().toString();
        final int my = ++seq[0];
        if (q.trim().length() < 2) {
          hits.clear();
          hits.addAll(savedPlaces());
          show.run();
          hint.setText(hits.isEmpty() ? "Type a few letters. Nearest matches show first." : "Home and recent places");
          return;
        }
        hint.setText("Searching...");
        new Thread(new Runnable() {
          @Override public void run() {
            if (my != seq[0]) return; // typed again before this one started
            MapData.Results result;
            try {
              result = m.smartSearch(q, 60, aroundX, aroundY);
            } catch (Throwable e) {
              result = new MapData.Results();
            }
            final ArrayList<MapData.Place> found = result.places;
            final String note = result.note;
            runOnUiThread(new Runnable() {
              @Override public void run() {
                if (my != seq[0]) return; // a newer search is running
                hits.clear();
                hits.addAll(found);
                show.run();
                hint.setText(found.isEmpty() ? "No matches" : note != null ? note : "Tap one for directions");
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
    dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
      @Override public void onDismiss(DialogInterface d) {
        handler.removeCallbacks(filter);
        seq[0]++;
      }
    });
    list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
      @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        if (position >= hits.size()) return;
        MapData.Place p = hits.get(position);
        dialog.dismiss();
        showPage(PAGE_MAP);
        startRouteTo(p.x, p.y, p.name);
      }
    });
    // Open the keyboard right away.
    dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    dialog.show();
  }
}
