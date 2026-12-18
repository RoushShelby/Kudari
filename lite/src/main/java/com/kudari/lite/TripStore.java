package com.kudari.lite;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Saved trips. Each trip is a small file of GPS points (15 bytes a point, about 55 KB an hour)
 * plus one line in an index. Points are streamed to disk while driving, so a long trip costs no
 * memory; a trip's points are only read when it is opened.
 */
final class TripStore {

  static final class Trip {
    long id;          // start time, ms since 1970; also the file name
    String name = "";
    long secs;        // moving time
    double meters, maxMps;
    long overSecs;    // time over the speed limit (plus the warning margin)
    float maxG;
    int points;

    String title() {
      if (name != null && name.length() > 0) return name;
      return new SimpleDateFormat("EEE, MMM d \u00B7 h:mm a", Locale.US).format(new Date(id));
    }
  }

  /** A trip's points, in parallel arrays. */
  static final class Track {
    int n;
    float[] lat, lon, mps;
    int[] t;          // seconds since the start
    byte[] limit;     // speed limit in mph at that point, 0 = unknown
  }

  private final File dir, index, exportDir;

  TripStore(Context c) {
    dir = new File(c.getFilesDir(), "trips");
    dir.mkdirs();
    index = new File(dir, "index.txt");
    exportDir = new File(c.getFilesDir(), "export");
  }

  // ---------- Index ----------

  synchronized ArrayList<Trip> list() {
    ArrayList<Trip> out = new ArrayList<Trip>();
    if (!index.exists()) return out;
    try {
      BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(index), "UTF-8"));
      String line;
      while ((line = r.readLine()) != null) {
        String[] f = line.split("\t", -1);
        if (f.length < 8) continue;
        try {
          Trip t = new Trip();
          t.id = Long.parseLong(f[0]);
          t.secs = Long.parseLong(f[1]);
          t.meters = Double.parseDouble(f[2]);
          t.maxMps = Double.parseDouble(f[3]);
          t.overSecs = Long.parseLong(f[4]);
          t.maxG = Float.parseFloat(f[5]);
          t.points = Integer.parseInt(f[6]);
          t.name = f[7];
          out.add(t);
        } catch (NumberFormatException ignored) {
        }
      }
      r.close();
    } catch (IOException ignored) {
    }
    // Newest first.
    java.util.Collections.sort(out, new java.util.Comparator<Trip>() {
      @Override public int compare(Trip a, Trip b) {
        return a.id < b.id ? 1 : a.id > b.id ? -1 : 0;
      }
    });
    return out;
  }

  private void writeIndex(ArrayList<Trip> trips) throws IOException {
    File tmp = new File(dir, "index.tmp");
    Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
    for (Trip t : trips) {
      String name = t.name == null ? "" : t.name.replace('\t', ' ').replace('\n', ' ');
      w.write(t.id + "\t" + t.secs + "\t" + t.meters + "\t" + t.maxMps + "\t" + t.overSecs + "\t" + t.maxG + "\t" + t.points + "\t" + name + "\n");
    }
    w.close();
    if (!tmp.renameTo(index)) {
      index.delete();
      tmp.renameTo(index);
    }
  }

  synchronized void save(Trip trip) {
    ArrayList<Trip> all = list();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).id == trip.id) {
        all.remove(i);
        break;
      }
    }
    all.add(trip);
    try {
      writeIndex(all);
    } catch (IOException ignored) {
    }
  }

  synchronized void delete(long id) {
    ArrayList<Trip> all = list();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).id == id) {
        all.remove(i);
        break;
      }
    }
    try {
      writeIndex(all);
    } catch (IOException ignored) {
    }
    new File(dir, id + ".trp").delete();
  }

  // ---------- Recording ----------

  /** Streams one trip's points to disk while it is driven. */
  final class Recorder {
    final Trip trip = new Trip();
    private DataOutputStream out;
    private final File file;

    Recorder(long startMs) {
      trip.id = startMs;
      file = new File(dir, startMs + ".trp");
      try {
        out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 4096));
      } catch (IOException e) {
        out = null;
      }
    }

    void add(double lat, double lon, double mps, int tSec, int limitMph) {
      if (out == null) return;
      try {
        out.writeFloat((float) lat);
        out.writeFloat((float) lon);
        out.writeShort((int) Math.max(0, Math.min(32000, Math.round(mps * 100))));
        out.writeByte(Math.max(0, Math.min(127, limitMph)));
        out.writeInt(tSec);
        trip.points++;
        // Push to disk every 30 points so a crash loses at most half a minute.
        if (trip.points % 30 == 0) out.flush();
      } catch (IOException e) {
        out = null;
      }
    }

    /** Closes the file; keeps the trip if it is long enough to matter, else deletes it. */
    boolean finish(boolean keep) {
      try {
        if (out != null) out.close();
      } catch (IOException ignored) {
      }
      out = null;
      if (keep && trip.points >= 2) {
        save(trip);
        return true;
      }
      file.delete();
      return false;
    }
  }

  Recorder record(long startMs) {
    return new Recorder(startMs);
  }

  // ---------- Reading ----------

  /** Reads a trip's points, at most maxPoints of them (evenly thinned beyond that). */
  Track read(long id, int maxPoints) {
    File f = new File(dir, id + ".trp");
    int total = (int) (f.length() / 15);
    int step = Math.max(1, (total + maxPoints - 1) / Math.max(1, maxPoints));
    Track tr = new Track();
    int cap = total / step + 1;
    tr.lat = new float[cap];
    tr.lon = new float[cap];
    tr.mps = new float[cap];
    tr.t = new int[cap];
    tr.limit = new byte[cap];
    try {
      DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(f), 8192));
      for (int i = 0; i < total; i++) {
        float la = in.readFloat(), lo = in.readFloat();
        int sp = in.readShort() & 0xFFFF;
        byte lim = in.readByte();
        int t = in.readInt();
        if (i % step != 0 && i != total - 1) continue;
        if (tr.n >= cap) break;
        tr.lat[tr.n] = la;
        tr.lon[tr.n] = lo;
        tr.mps[tr.n] = sp / 100f;
        tr.limit[tr.n] = lim;
        tr.t[tr.n] = t;
        tr.n++;
      }
      in.close();
    } catch (IOException ignored) {
      // Return what was read.
    }
    return tr;
  }

  /** Writes the trip as a GPX file for other apps; returns the file, or null. */
  File exportGpx(Trip trip) {
    exportDir.mkdirs();
    // Only the newest export is kept.
    File[] old = exportDir.listFiles();
    if (old != null) for (File o : old) o.delete();
    String stamp = new SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(new Date(trip.id));
    File f = new File(exportDir, "kudari-trip-" + stamp + ".gpx");
    SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
    iso.setTimeZone(TimeZone.getTimeZone("UTC"));
    try {
      Writer w = new java.io.BufferedWriter(new OutputStreamWriter(new FileOutputStream(f), "UTF-8"), 8192);
      w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
      w.write("<gpx version=\"1.1\" creator=\"Kudari Lite\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>");
      w.write(xml(trip.title()));
      w.write("</name><trkseg>\n");
      File src = new File(dir, trip.id + ".trp");
      int total = (int) (src.length() / 15);
      DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(src), 8192));
      for (int i = 0; i < total; i++) {
        float la = in.readFloat(), lo = in.readFloat();
        int sp = in.readShort() & 0xFFFF;
        in.readByte();
        int t = in.readInt();
        w.write(String.format(Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>%s</time><speed>%.2f</speed></trkpt>\n",
            la, lo, iso.format(new Date(trip.id + t * 1000L)), sp / 100f));
      }
      in.close();
      w.write("</trkseg></trk>\n</gpx>\n");
      w.close();
      return f;
    } catch (IOException e) {
      f.delete();
      return null;
    }
  }

  private static String xml(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
