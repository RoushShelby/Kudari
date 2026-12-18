package com.kudari.lite;

import java.util.ArrayList;
import java.util.Locale;

/** Turn-by-turn on a {@link Router.Route}: builds the turn list and tracks progress along it. */
final class Navigator {

  static final class Maneuver {
    int index;        // route point where it happens
    float atM;        // metres from the route start
    String text;      // "Turn left onto Lamar Blvd"
    String arrow;     // ← → ↑ U or a flag at the end
  }

  final Router.Route route;
  final ArrayList<Maneuver> maneuvers = new ArrayList<Maneuver>();
  private final MapData m;

  // Progress.
  int segIdx;           // route segment we are on
  float alongM;         // metres travelled along the route
  float offRouteM;      // distance from the route at the last fix
  int offCount;         // consecutive fixes far from the route
  int wayHere = -1;     // road we are on, from the route

  Navigator(MapData m, Router.Route r) {
    this.m = m;
    this.route = r;
    buildManeuvers();
  }

  private String nameOf(int way) {
    String s = m.label(way);
    return s == null ? "" : s;
  }

  private void buildManeuvers() {
    Router.Route r = route;
    int n = r.size;
    String current = nameOf(r.segWay[0]); // road we are on; unnamed links keep the last name
    for (int i = 1; i < n - 1; i++) {
      int wIn = r.segWay[i - 1], wOut = r.segWay[i];
      if (wIn == wOut) continue;
      String nameIn = current, nameOut = nameOf(wOut);
      if (nameOut.length() > 0) current = nameOut;
      float in = bearingBefore(i), out = bearingAfter(i);
      if (Float.isNaN(in) || Float.isNaN(out)) continue;
      float turn = out - in;
      while (turn > 180) turn -= 360;
      while (turn <= -180) turn += 360;
      float a = Math.abs(turn);
      boolean nameChanges = !nameOut.equals(nameIn) && nameOut.length() > 0;
      if (!nameChanges && a < 40) continue;
      Maneuver mv = new Maneuver();
      mv.index = i;
      mv.atM = r.cum[i];
      String side = turn > 0 ? "right" : "left";
      String verb;
      if (a < 25) {
        verb = "Continue";
        mv.arrow = "\u2191";
      } else if (a < 60) {
        verb = "Slight " + side;
        mv.arrow = turn > 0 ? "\u2192" : "\u2190";
      } else if (a < 150) {
        verb = "Turn " + side;
        mv.arrow = turn > 0 ? "\u2192" : "\u2190";
      } else {
        verb = "Make a U-turn";
        mv.arrow = "U";
      }
      mv.text = nameOut.length() > 0 ? verb + " onto " + nameOut : verb;
      // Merge with a previous maneuver less than 25 m back (it is the same intersection).
      if (!maneuvers.isEmpty() && mv.atM - maneuvers.get(maneuvers.size() - 1).atM < 25) {
        maneuvers.set(maneuvers.size() - 1, mv);
      } else {
        maneuvers.add(mv);
      }
    }
    Maneuver end = new Maneuver();
    end.index = n - 1;
    end.atM = r.totalM;
    end.text = "Arrive at your destination";
    end.arrow = "End";
    maneuvers.add(end);
  }

  private float bearingBefore(int i) {
    Router.Route r = route;
    for (int k = i - 1; k >= 0; k--) {
      float dx = r.x[i] - r.x[k], dy = r.y[i] - r.y[k];
      if (dx * dx + dy * dy > 25) return MapData.bearing(dx, dy);
    }
    return Float.NaN;
  }

  private float bearingAfter(int i) {
    Router.Route r = route;
    for (int k = i + 1; k < r.size; k++) {
      float dx = r.x[k] - r.x[i], dy = r.y[k] - r.y[i];
      if (dx * dx + dy * dy > 25) return MapData.bearing(dx, dy);
    }
    return Float.NaN;
  }

  /** Updates progress with a position in projected metres. */
  void update(float x, float y) {
    Router.Route r = route;
    int from = Math.max(0, segIdx - 3), to = Math.min(r.size - 2, segIdx + 400);
    float best = Float.MAX_VALUE;
    int bestI = segIdx;
    float bestT = 0;
    for (int i = from; i <= to; i++) {
      float ax = r.x[i], ay = r.y[i], dx = r.x[i + 1] - ax, dy = r.y[i + 1] - ay;
      float len2 = dx * dx + dy * dy;
      float t = len2 == 0 ? 0 : ((x - ax) * dx + (y - ay) * dy) / len2;
      if (t < 0) t = 0;
      else if (t > 1) t = 1;
      float d = (float) Math.hypot(x - ax - t * dx, y - ay - t * dy) * m.cosAt(r.y[i]);
      if (d < best) {
        best = d;
        bestI = i;
        bestT = t;
      }
    }
    segIdx = bestI;
    alongM = r.cum[bestI] + (r.cum[bestI + 1] - r.cum[bestI]) * bestT;
    offRouteM = best;
    offCount = best > 45 ? offCount + 1 : 0;
    wayHere = r.segWay[bestI];
  }

  Maneuver next() {
    for (Maneuver mv : maneuvers) if (mv.atM > alongM + 3) return mv;
    return maneuvers.get(maneuvers.size() - 1);
  }

  float remainingM() {
    return Math.max(0, route.totalM - alongM);
  }

  float remainingSec() {
    return route.totalM <= 0 ? 0 : route.totalSec * remainingM() / route.totalM;
  }

  boolean arrived() {
    return remainingM() < 30;
  }

  static String distanceText(float meters, boolean metric) {
    if (metric) {
      if (meters < 950) return Math.round(meters / 10) * 10 + " m";
      return String.format(Locale.US, "%.1f km", meters / 1000);
    }
    float feet = meters * 3.28084f;
    if (feet < 1000) return Math.max(50, Math.round(feet / 50) * 50) + " ft";
    float mi = meters / 1609.344f;
    return mi < 10 ? String.format(Locale.US, "%.1f mi", mi) : Math.round(mi) + " mi";
  }

  static String durationText(float sec) {
    int min = Math.round(sec / 60);
    if (min < 60) return Math.max(1, min) + " min";
    return String.format(Locale.US, "%d h %02d min", min / 60, min % 60);
  }
}
