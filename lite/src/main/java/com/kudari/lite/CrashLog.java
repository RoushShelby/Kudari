package com.kudari.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Saves the reason for a crash to a small file so the next launch can show it (and it can be
 * copied and sent along). Kept tiny: one file of a few KB, written only when the app dies.
 */
final class CrashLog {
  private static final String NEW = "last_crash.txt", SEEN = "last_crash_seen.txt";

  private CrashLog() {}

  static void install(Context context) {
    final File dir = context.getApplicationContext().getFilesDir();
    final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
      @Override public void uncaughtException(Thread t, Throwable e) {
        try {
          StringWriter sw = new StringWriter();
          PrintWriter pw = new PrintWriter(sw);
          Runtime rt = Runtime.getRuntime();
          long mb = 1024 * 1024;
          pw.println("Kudari Lite crash, " + new java.util.Date());
          pw.println("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), " + Build.MANUFACTURER + " " + Build.MODEL);
          pw.println("Memory: " + (rt.totalMemory() - rt.freeMemory()) / mb + " MB used of " + rt.maxMemory() / mb + " MB allowed");
          pw.println("Thread: " + t.getName());
          e.printStackTrace(pw);
          pw.flush();
          String s = sw.toString();
          if (s.length() > 8000) s = s.substring(0, 8000);
          FileOutputStream out = new FileOutputStream(new File(dir, NEW));
          out.write(s.getBytes("UTF-8"));
          out.close();
        } catch (Throwable ignored) {
          // Never let the crash logger itself get in the way.
        }
        if (previous != null) previous.uncaughtException(t, e);
      }
    });
  }

  /** The last crash report, or null if there has not been one. */
  static String last(Context context) {
    File dir = context.getFilesDir();
    File f = new File(dir, NEW);
    if (!f.exists()) f = new File(dir, SEEN);
    return read(f);
  }

  /** Shows the crash from the last run once, then keeps it for Settings. */
  static void showIfNew(final Activity activity) {
    File dir = activity.getFilesDir();
    File f = new File(dir, NEW);
    final String report = read(f);
    if (report == null) return;
    File seen = new File(dir, SEEN);
    seen.delete();
    f.renameTo(seen);
    new AlertDialog.Builder(activity)
        .setTitle("Kudari Lite closed last time")
        .setMessage("Sorry about that. Here is what went wrong; Copy puts it on the clipboard so you can send it.\n\n" + report)
        .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
          @Override public void onClick(DialogInterface d, int which) {
            copy(activity, report);
          }
        })
        .setNegativeButton("Close", null)
        .show();
  }

  @SuppressWarnings("deprecation")
  static void copy(Context context, String text) {
    android.text.ClipboardManager cm = (android.text.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
    if (cm != null) cm.setText(text);
    android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show();
  }

  private static String read(File f) {
    if (!f.exists()) return null;
    try {
      FileInputStream in = new FileInputStream(f);
      byte[] b = new byte[(int) Math.min(f.length(), 16000)];
      int n = 0;
      while (n < b.length) {
        int k = in.read(b, n, b.length - n);
        if (k < 0) break;
        n += k;
      }
      in.close();
      return new String(b, 0, n, "UTF-8");
    } catch (Exception e) {
      return null;
    }
  }
}
