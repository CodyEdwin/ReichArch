package com.reicharch.app;

import android.util.Log;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Starts the headless desktop session on demand.
 *
 * <p>Opening the desktop used to require a manual {@code reichdesk start} in a
 * terminal. This helper probes 127.0.0.1:5901, and when nothing is listening,
 * runs the session in the background as the {@code reich} user (inside the
 * chroot, with its mounts applied first). It never blocks the UI thread; the
 * caller gets status updates and the RFB view keeps retrying while the
 * compositor and reich-display come up.
 *
 * <p>Limitations: starting detaches from the app, so the session keeps running
 * after the viewer is closed (matching desktop behaviour). Failures are
 * surfaced as text only; the root log is under /data/local/reicharch/cache.
 */
final class DesktopLauncher {

    private static final String TAG = "ReichDesktop";
    private static final int PORT = 5901;
    private static final long START_TIMEOUT_MS = 25_000L;
    private static final String LOG = Paths.CACHE + "/desktop-start.log";

    interface Listener {
        /** Called on a background thread with a human-readable update. */
        void onStatus(String text);
    }

    private static final Object LOCK = new Object();
    private static boolean busy;

    private DesktopLauncher() {
    }

    /** True when something accepts connections on the desktop port. */
    static boolean isUp() {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", PORT), 400);
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Ensure a desktop is available, starting it if necessary.
     * Duplicate calls while a start is in flight are ignored.
     */
    static void ensure(Listener listener) {
        synchronized (LOCK) {
            if (busy) {
                return;
            }
            busy = true;
        }
        Thread t = new Thread(() -> {
            try {
                run(listener);
            } finally {
                synchronized (LOCK) {
                    busy = false;
                }
            }
        }, "desktop-launcher");
        t.setDaemon(true);
        t.start();
    }

    private static void run(Listener listener) {
        if (isUp()) {
            listener.onStatus("Desktop is running");
            return;
        }
        listener.onStatus("Starting desktop…");
        RootShell.Result r = RootShell.exec(startCommand(), START_TIMEOUT_MS);
        Log.i(TAG, "start rc=" + r.code + " out=" + r.output);

        long deadline = System.currentTimeMillis() + START_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            if (isUp()) {
                listener.onStatus("Desktop started");
                return;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        listener.onStatus("Desktop start timed out — see " + LOG);
    }

    /**
     * Root script: apply chroot mounts, then detach reichdesk as the desktop
     * user. Output goes to a file because the session outlives this process.
     */
    private static String startCommand() {
        String r = Chroot.shq(Paths.ROOTFS);
        String s = Chroot.shq(Paths.SESSION_SCRIPT);
        String log = Chroot.shq(LOG);
        return "R=" + r + "; S=" + s + "; LOG=" + log + "; "
                + "mkdir -p " + Chroot.shq(Paths.CACHE) + "; "
                + "[ -f \"$S\" ] && /system/bin/sh \"$S\" mounts >/dev/null 2>&1; "
                + "U=$(grep '^reich:' \"$R/etc/passwd\" | cut -d: -f3); "
                + "G=$(grep '^reich:' \"$R/etc/passwd\" | cut -d: -f4); "
                + "if [ -z \"$U\" ] || [ -z \"$G\" ]; then echo 'no reich user'; exit 1; fi; "
                + "umask 077; "
                + "setsid /system/bin/chroot \"$R\" /usr/bin/setpriv "
                + "--reuid=\"$U\" --regid=\"$G\" --init-groups "
                + "/usr/bin/env -i HOME=/home/reich USER=reich LOGNAME=reich "
                + "SHELL=/bin/bash LANG=en_US.UTF-8 XDG_RUNTIME_DIR=/home/reich/.run "
                + "PATH=/run/reich:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin "
                + "/usr/local/bin/reichdesk start "
                + "</dev/null >\"$LOG\" 2>&1 & "
                + "echo detached:$!";
    }
}
