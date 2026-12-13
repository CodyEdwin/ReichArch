package com.reicharch.app;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** One interactive shell attached to a pseudo-terminal. */
final class TerminalSession {

    interface Callback {
        void onData(byte[] data);

        void onExit(int code);
    }

    private static final int READ_TIMEOUT_MS = 1000;

    private final Callback callback;
    private final AtomicBoolean finished = new AtomicBoolean();
    private int fd = -1;
    private int pid = -1;
    private volatile boolean alive;

    TerminalSession(Callback callback) {
        this.callback = callback;
    }

    boolean isAlive() {
        return alive;
    }

    void start(String command, int cols, int rows) throws Exception {
        String[] envp = {
                "PATH=/system/bin:/system/xbin:/sbin",
                "HOME=" + Paths.ROOT,
                "TERM=xterm-256color",
                "LANG=C.UTF-8",
                "ANDROID_ROOT=/system",
                "ANDROID_DATA=/data"
        };
        int[] r = Pty.fork(
                new String[]{"su", "-c", command},
                envp, "/", cols, rows);
        if (r == null || r.length < 2 || r[1] <= 0) {
            throw new IllegalStateException("forkpty failed");
        }
        fd = r[0];
        pid = r[1];
        alive = true;

        Thread reader = new Thread(this::readLoop, "reich-pty");
        reader.setDaemon(true);
        reader.start();

        Thread monitor = new Thread(this::monitorLoop, "reich-monitor");
        monitor.setDaemon(true);
        monitor.start();
    }

    private void readLoop() {
        byte[] buf = new byte[8192];
        int code = 0;
        try {
            while (alive) {
                int n = Pty.read(fd, buf, 0, buf.length, READ_TIMEOUT_MS);
                if (n == -2) {
                    continue;
                }
                if (n <= 0) {
                    break;
                }
                callback.onData(Arrays.copyOf(buf, n));
            }
        } catch (Throwable ignored) {
        } finally {
            if (pid > 0) {
                try {
                    code = Pty.waitFor(pid, 3000);
                } catch (Throwable ignored) {
                }
            }
            finish(code);
        }
    }

    /**
     * The master fd can stay open (and the reader blocked) if the root wrapper
     * leaks the slave fd, so also watch the child pid explicitly.
     */
    private void monitorLoop() {
        while (alive) {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                return;
            }
            if (!alive) {
                return;
            }
            if (pid > 0 && !Pty.alive(pid)) {
                int code = 0;
                try {
                    code = Pty.waitFor(pid, 1000);
                } catch (Throwable ignored) {
                }
                finish(code);
                return;
            }
        }
    }

    private void finish(int code) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        alive = false;
        int f = fd;
        fd = -1;
        if (f >= 0) {
            try {
                Pty.close(f);
            } catch (Throwable ignored) {
            }
        }
        callback.onExit(code);
    }

    int write(byte[] data) {
        int f = fd;
        if (f < 0 || !alive) {
            return -1;
        }
        return Pty.write(f, data, 0, data.length);
    }

    void resize(int cols, int rows) {
        int f = fd;
        if (f >= 0 && alive) {
            Pty.resize(f, cols, rows);
        }
    }

    void close() {
        alive = false;
        if (pid > 0) {
            try {
                Pty.kill(pid);
            } catch (Throwable ignored) {
            }
        }
        int f = fd;
        if (f >= 0) {
            try {
                Pty.hangup(f);
            } catch (Throwable ignored) {
            }
            try {
                Pty.close(f);
            } catch (Throwable ignored) {
            }
        }
    }
}
