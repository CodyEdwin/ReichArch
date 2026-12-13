package com.reicharch.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/**
 * Runs short commands through the device's root manager (KernelSU/Magisk).
 * All long-lived interactive work goes through {@link TerminalSession} instead.
 */
final class RootShell {

    static final class Result {
        final int code;
        final String output;

        Result(int code, String output) {
            this.code = code;
            this.output = output;
        }

        boolean ok() {
            return code == 0;
        }
    }

    private RootShell() {
    }

    static Result exec(String script, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", script)
                    .redirectErrorStream(true)
                    .start();

            final ByteArrayOutputStream buf = new ByteArrayOutputStream();
            final InputStream in = p.getInputStream();
            Thread reader = new Thread(() -> {
                try {
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = in.read(b)) > 0) {
                        buf.write(b, 0, n);
                    }
                } catch (Exception ignored) {
                }
            }, "reich-su-reader");
            reader.setDaemon(true);
            reader.start();

            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return new Result(-2, "timeout");
            }
            reader.join(2000);
            return new Result(p.exitValue(), buf.toString("UTF-8").trim());
        } catch (Exception e) {
            return new Result(-1, String.valueOf(e.getMessage()));
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    static boolean isRoot(long timeoutMs) {
        Result r = exec("id", timeoutMs);
        return r.ok() && r.output.contains("uid=0");
    }
}
