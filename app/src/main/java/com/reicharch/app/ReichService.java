package com.reicharch.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/**
 * Keeps the app process (and therefore the PTYs) alive while ReichArch is in
 * the background, e.g. while the user completes an opencode/browser login.
 */
public final class ReichService extends Service {

    private static final String TAG = "ReichArchService";
    private static final String CHANNEL = "reicharch-session";
    private static final int NOTIFICATION_ID = 1;
    static final String ACTION_STOP = "com.reicharch.STOP";

    static void start(Context context) {
        Intent i = new Intent(context, ReichService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(i);
        } else {
            context.startService(i);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL, "Terminal session", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                ch.setDescription("Keeps the ReichArch terminal alive in the background");
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) {
                    nm.createNotificationChannel(ch);
                }
            }

            Intent open = new Intent(this, MainActivity.class);
            PendingIntent content = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            Intent stop = new Intent(this, ReichService.class).setAction(ACTION_STOP);
            PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(this, CHANNEL);
            } else {
                b = new Notification.Builder(this);
            }
            b.setSmallIcon(R.drawable.ic_stat_reicharch)
                    .setContentTitle("ReichArch")
                    .setContentText("Terminal session is running")
                    .setContentIntent(content)
                    .setOngoing(true)
                    .setShowWhen(false)
                    .addAction(new Notification.Action.Builder(null, "Stop", stopPi).build());

            startForeground(NOTIFICATION_ID, b.build());
        } catch (Throwable t) {
            // Android 12+ may refuse an FGS start if the app is not visible
            // yet; never let that take down the process.
            Log.w(TAG, "startForeground refused; stopping service", t);
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            MainActivity.closeAllSessions();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
