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

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps the app process (and therefore the PTYs) alive while ReichArch is in
 * the background, e.g. while the user completes an opencode/browser login.
 */
public final class ReichService extends Service {

    private static final String TAG = "ReichArchService";
    private static final String CHANNEL = "reicharch-session";
    private static final int NOTIFICATION_ID = 1;
    static final String ACTION_STOP = "com.reicharch.STOP";
    private static final AtomicBoolean OOM_WATCH = new AtomicBoolean(false);

    static void start(Context context) {
        Intent i = new Intent(context, ReichService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(i);
        } else {
            context.startService(i);
        }
    }

    /**
     * Keep this process out of the low-memory killer's foreground candidate
     * pool. Android's OomAdjuster rewrites oom_score_adj as the app changes
     * state, and with several chroot compilers/builds running the device can
     * hit severe memory pressure; a tiny root watchdog restores -900 every
     * second while this process lives (KernelSU root is already required for
     * the chroot sessions). It exits on its own when the process dies.
     */
    static void protectProcess() {
        if (!OOM_WATCH.compareAndSet(false, true)) {
            return;
        }
        final int pid = android.os.Process.myPid();
        Thread watcher = new Thread(() -> {
            try {
                String queue = Paths.ROOTFS + "/tmp/reich-open-url.d";
                String cmd = "while kill -0 " + pid + " 2>/dev/null; do "
                        + "echo -900 > /proc/" + pid + "/oom_score_adj 2>/dev/null; "
                        + "if [ -d " + Chroot.shq(queue) + " ]; then "
                        + "for q in " + Chroot.shq(queue) + "/*; do "
                        + "[ -f \"$q\" ] || continue; "
                        + "u=$(head -n 1 \"$q\" 2>/dev/null); rm -f \"$q\" 2>/dev/null; "
                        + "case \"$u\" in "
                        + "http://*|https://*|mailto:*) /system/bin/am start --user 0 "
                        + "-a android.intent.action.VIEW -d \"$u\" >/dev/null 2>&1 ;; "
                        + "esac; done; fi; "
                        + "sleep 1; done";
                ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
                pb.environment().put("PATH",
                        "/system/bin:/system/xbin:/sbin:/vendor/bin:/product/bin");
                Process p = pb.redirectErrorStream(true).start();
                byte[] buf = new byte[256];
                try (java.io.InputStream in = p.getInputStream()) {
                    while (in.read(buf) >= 0) {
                        // discard output
                    }
                }
                p.waitFor();
                Log.i(TAG, "oom watchdog exited rc=" + p.exitValue());
            } catch (Throwable t) {
                Log.w(TAG, "oom watchdog failed", t);
            } finally {
                OOM_WATCH.set(false);
            }
        }, "reich-oom-watch");
        watcher.setDaemon(true);
        watcher.start();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        protectProcess();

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
        protectProcess();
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
