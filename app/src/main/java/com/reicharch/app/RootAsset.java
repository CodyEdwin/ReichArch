package com.reicharch.app;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;

/** Copies small executable helpers from APK assets into the rootfs via su. */
final class RootAsset {

    private RootAsset() {
    }

    static byte[] read(Context ctx, String asset) throws Exception {
        try (InputStream in = ctx.getAssets().open(asset);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    static String sha256(byte[] data) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(h.length * 2);
        for (byte b : h) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16));
            sb.append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }

    static boolean install(Context ctx, byte[] asset, String dest, String mode)
            throws Exception {
        if (!"755".equals(mode) && !"644".equals(mode)) {
            throw new IllegalArgumentException("unsupported mode " + mode);
        }
        int slash = dest.lastIndexOf('/');
        String dir = slash > 0 ? dest.substring(0, slash) : "/";
        Process p = new ProcessBuilder("su", "-c",
                "mkdir -p " + shq(dir) + " && cat > " + shq(dest)
                        + " && chmod " + mode + " " + shq(dest))
                .redirectErrorStream(true)
                .start();
        try {
            try (OutputStream out = p.getOutputStream()) {
                out.write(asset);
            }
            if (!p.waitFor(30, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            if (p.exitValue() != 0) {
                try (InputStream err = p.getInputStream()) {
                    Log.w("ReichArch", "asset install failed for " + dest + ": "
                            + new String(err.readAllBytes()));
                } catch (Throwable ignored) {
                }
                return false;
            }
            return true;
        } finally {
            p.destroy();
        }
    }

    static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
