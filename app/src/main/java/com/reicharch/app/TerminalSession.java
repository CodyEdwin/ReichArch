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
    private final Object fdLock = new Object();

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
        synchronized (fdLock) {
            fd = r[0];
        }
        pid = r[1];
        alive = true;

        Thread reader = new Thread(this::readLoop, "reich-pty");
        reader.setDaemon(true);
        reader.start();

        Thread monitor = new Thread(this::monitorLoop, "reich-monitor");
        monitor.setDaemon(true);
        monitor.start();
    }

    /** Takes ownership of the fd exactly once, preventing double-close (fdsan). */
    private int takeFd() {
        synchronized (fdLock) {
            int f = fd;
            fd = -1;
            return f;
        }
    }

    private void readLoop() {
        byte[] buf = new byte[8192];
        int code = 0;
        try {
            while (alive) {
                int local;
                synchronized (fdLock) {
                    local = fd;
                }
                if (local < 0) {
                    break;
                }
                int n = Pty.read(local, buf, 0, buf.length, READ_TIMEOUT_MS);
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
        int f = takeFd();
        if (f >= 0) {
            try {
                Pty.close(f);
            } catch (Throwable ignored) {
            }
        }
        callback.onExit(code);
    }

    int write(byte[] data) {
        int local;
        synchronized (fdLock) {
            local = fd;
        }
        if (local >= 0 && alive) {
            return Pty.write(local, data, 0, data.length);
        }
        return -1;
    }

    void resize(int cols, int rows) {
        int local;
        synchronized (fdLock) {
            local = fd;
        }
        if (local >= 0 && alive) {
            Pty.resize(local, cols, rows);
        }
    }

    void close() {
        alive = false;
        int f = takeFd();
        if (pid > 0) {
            try {
                Pty.kill(pid);
            } catch (Throwable ignored) {
            }
            try {
                Pty.kill9(pid);
            } catch (Throwable ignored) {
            }
        }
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
