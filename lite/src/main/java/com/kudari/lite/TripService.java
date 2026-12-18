package com.kudari.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps the app running while a trip records with the screen off or another app open, by showing
 * a small "Recording trip" notification. It does no work itself; GPS stays in the main screen.
 */
public class TripService extends Service {
  private static final String CHANNEL = "trip";
  private static final int ID = 1;

  static void start(Context c) {
    try {
      Intent i = new Intent(c, TripService.class);
      if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
      else c.startService(i);
    } catch (RuntimeException ignored) {
      // Newer Android can refuse this; the trip still records while the app is open.
    }
  }

  static void stop(Context c) {
    try {
      c.stopService(new Intent(c, TripService.class));
    } catch (RuntimeException ignored) {
    }
  }

  @SuppressWarnings("deprecation")
  @Override public int onStartCommand(Intent intent, int flags, int startId) {
    try {
      Notification.Builder b;
      if (Build.VERSION.SDK_INT >= 26) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Trip recording", NotificationManager.IMPORTANCE_LOW));
        b = new Notification.Builder(this, CHANNEL);
      } else {
        b = new Notification.Builder(this);
      }
      Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
      int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
      b.setContentTitle("Kudari Lite")
          .setContentText("Recording your trip")
          .setSmallIcon(R.drawable.ic_launcher)
          .setOngoing(true)
          .setContentIntent(PendingIntent.getActivity(this, 0, open, piFlags));
      Notification n = Build.VERSION.SDK_INT >= 16 ? b.build() : b.getNotification();
      if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
      else startForeground(ID, n);
    } catch (RuntimeException e) {
      stopSelf();
    }
    return START_NOT_STICKY;
  }

  @Override public void onDestroy() {
    stopForeground(true);
    super.onDestroy();
  }

  @Override public IBinder onBind(Intent intent) {
    return null;
  }
}
