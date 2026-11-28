package dev.ccrd.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Keeps the app alive while it isn't on screen: while the desktop's sound keeps playing behind another app (the way
 *  a music app does), and, quietly, after the desktop hung up (the TV turned off, or another app took the speakers).
 *  Without it Android 12+ freezes the app within seconds (its cached-app freezer), and a frozen app drops off the
 *  private network, so Claude can't reach the TV. MainActivity starts it whenever the app comes on screen (always
 *  allowed) and leaves it running, so going away never depends on a start from the background. */
public class KeepPlaying extends Service {
    static void start(Context c) { start(c, false); }
    /** standby: the desktop hung up; only stay reachable. */
    static void start(Context c, boolean standby) {
        Intent i = new Intent(c, KeepPlaying.class).putExtra("standby", standby);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) { android.util.Log.w("ClaudeDesktop", "keep playing: " + e); }
    }

    static void stop(Context c) { c.stopService(new Intent(c, KeepPlaying.class)); }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("sound", "Desktop sound", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "sound");
        } else {
            b = new Notification.Builder(this);
        }
        // The status bar wants a one-colour icon (an adaptive launcher icon there is refused on some Androids).
        // Looked up by name: the R class's package changes with APP_ID builds.
        int small = getResources().getIdentifier("ic_notify", "drawable", getPackageName());
        b.setSmallIcon(small != 0 ? small : getApplicationInfo().icon).setContentTitle("Claude's Computer")
            .setContentText(intent != null && intent.getBooleanExtra("standby", false)
                ? "Standing by. Open the app to come back to your desktop."
                : "The desktop's sound keeps playing. Open the app to come back.").setOngoing(true);
        // Android 10+ takes the service's type here too (Android 14 refuses a foreground service without one; the
        // manifest declares mediaPlayback). Android 12+ can still refuse a start from the background: then the app
        // carries on without the service rather than crashing. On Android 13+ the notification is shown only if
        // the person allowed notifications (never asked: see the manifest); the service runs either way.
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(1, b.build());
        } catch (Exception e) {
            android.util.Log.w("ClaudeDesktop", "keep playing: " + e);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
