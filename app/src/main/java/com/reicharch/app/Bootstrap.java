package com.reicharch.app;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Downloads and unpacks Arch Linux ARM into {@link Paths#ROOTFS}.
 * The download is streamed into a root-owned `cat` process, so the app
 * never needs write access to /data/local and no extra copy is made.
 */
final class Bootstrap {

    interface Listener {
        void progress(int percent, String message);

        void error(String message);

        void done();
    }

    private static final long MIN_FREE_KB = 3_000_000L; // ~3 GB

    private final Listener listener;
    private final Context context;

    Bootstrap(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        Thread t = new Thread(this::run, "reich-bootstrap");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        try {
            listener.progress(1, "Requesting root access\u2026");
            if (!RootShell.isRoot(180_000)) {
                listener.error("Root access denied.\nGrant ReichArch superuser permission in KernelSU, then tap Install again.");
                return;
            }

            RootShell.exec("mkdir -p " + Paths.CACHE + " " + Paths.ROOTFS, 20_000);

            if (new java.io.File(Paths.ROOTFS + "/bin/bash").exists()
                    || RootShell.exec("test -x " + Paths.ROOTFS + "/bin/bash && echo RA_OK", 10_000)
                            .output.contains("RA_OK")) {
                listener.progress(100, "Arch Linux ARM is already installed.");
                listener.done();
                return;
            }

            checkSpace();

            boolean haveTarball = RootShell.exec(
                    "test -s " + Paths.TARBALL + " && echo RA_TAR", 10_000).output.contains("RA_TAR");

            if (!haveTarball) {
                downloadToRoot();
            } else {
                listener.progress(70, "Using cached download\u2026");
            }

            listener.progress(72, "Extracting Arch Linux ARM (this takes a few minutes)\u2026");
            RootShell.Result ex = RootShell.exec(
                    "/system/bin/tar -xzf " + Paths.TARBALL + " -C " + Paths.ROOTFS
                            + " && test -x " + Paths.ROOTFS + "/bin/bash && echo RA_EXTRACTED",
                    45L * 60_000);
            if (!ex.output.contains("RA_EXTRACTED")) {
                listener.error("Extraction failed.\n" + tail(ex.output, 700));
                return;
            }

            listener.progress(88, "Configuring system and pacman keyring (may take a few minutes)\u2026");
            RootShell.exec(Chroot.configureScript(), 25L * 60_000);

            listener.progress(93, "Installing ReichArch helpers\u2026");
            installAsset("bootstrap/reich-init", Paths.ROOTFS + "/usr/local/bin/reich-init", "755");
            installAsset("bootstrap/session.sh", Paths.SESSION_SCRIPT, "755");
            installAsset("bootstrap/xdg-open", Paths.ROOTFS + "/usr/local/bin/xdg-open", "755");
            installAsset("bootstrap/reich", Paths.ROOTFS + "/usr/local/bin/reich", "755");
            installAsset("bootstrap/profile.sh", Paths.ROOTFS + "/etc/profile.d/reicharch.sh", "644");
            // Green themed prompt for interactive shells (never clobber an
            // existing user .bashrc).
            if (!new java.io.File(Paths.ROOTFS + "/home/reich/.bashrc").exists()) {
                installAsset("bootstrap/bashrc",
                        Paths.ROOTFS + "/home/reich/.bashrc", "644");
                RootShell.exec("chown 1000:1000 " + Paths.ROOTFS
                        + "/home/reich/.bashrc", 10_000);
            }

            try {
                listener.progress(94, "Provisioning opencode\u2026");
                provisionOpencode();
            } catch (Throwable t) {
                // Non-fatal: the OS is usable without the Code tab binary.
                listener.progress(97, "opencode not provisioned: " + t.getMessage());
            }

            try {
                installAsset("bootstrap/reich-firstboot",
                        Paths.ROOTFS + "/usr/local/bin/reich-firstboot", "755");
                installAsset("bootstrap/reich-services",
                        Paths.ROOTFS + "/usr/local/bin/reich-services", "755");
                installAsset("bootstrap/reich-snapshot",
                        Paths.ROOTFS + "/usr/local/bin/reich-snapshot", "755");
                installAsset("bootstrap/reich-aur",
                        Paths.ROOTFS + "/usr/local/bin/reich-aur", "755");
                installAsset("bootstrap/reichsh",
                        Paths.ROOTFS + "/usr/local/bin/reichsh", "755");
                installAsset("bootstrap/rls",
                        Paths.ROOTFS + "/usr/local/bin/rls", "755");
                installAsset("bootstrap/reichdesk",
                        Paths.ROOTFS + "/usr/local/bin/reichdesk", "755");
                installAsset("bootstrap/reichdesk-ws",
                        Paths.ROOTFS + "/usr/local/bin/reichdesk-ws", "755");
                installAsset("bootstrap/reichdesk-status",
                        Paths.ROOTFS + "/usr/local/bin/reichdesk-status", "755");
                installAsset("bootstrap/reich-shell",
                        Paths.ROOTFS + "/usr/local/bin/reich-shell", "755");
                installAsset("bootstrap/reich-bg",
                        Paths.ROOTFS + "/usr/local/bin/reich-bg", "755");
                installAsset("bootstrap/reich-launch",
                        Paths.ROOTFS + "/usr/local/bin/reich-launch", "755");
                RootShell.exec("mkdir -p " + Paths.ROOTFS
                        + "/usr/local/lib/reichdesk " + Paths.ROOTFS
                        + "/usr/share/applications", 5_000);
                installAsset("bootstrap/reich_ui.py",
                        Paths.ROOTFS + "/usr/local/lib/reichdesk/reich_ui.py",
                        "644");
                installAsset("bootstrap/reich_tray.py",
                        Paths.ROOTFS + "/usr/local/lib/reichdesk/reich_tray.py",
                        "644");
                installAsset("bootstrap/reich_desktop_model.py",
                        Paths.ROOTFS
                                + "/usr/local/lib/reichdesk/reich_desktop_model.py",
                        "644");
                installAsset("bootstrap/reich-settings",
                        Paths.ROOTFS + "/usr/local/bin/reich-settings", "755");
                installAsset("bootstrap/reich-settings.desktop",
                        Paths.ROOTFS
                                + "/usr/share/applications/reich-settings.desktop",
                        "644");
                installAsset("bootstrap/reich-desktop",
                        Paths.ROOTFS + "/usr/local/bin/reich-desktop", "755");
                installAsset("bootstrap/reich-start",
                        Paths.ROOTFS + "/usr/local/bin/reich-start", "755");
                installAsset("bootstrap/reich_apps.py",
                        Paths.ROOTFS + "/usr/local/lib/reichdesk/reich_apps.py",
                        "644");
                installAsset("bootstrap/reich_start_menu.py",
                        Paths.ROOTFS
                                + "/usr/local/lib/reichdesk/reich_start_menu.py",
                        "644");
                RootShell.exec("mkdir -p " + Paths.ROOTFS
                        + "/usr/share/pixmaps", 5_000);
                installAsset("bootstrap/reicharch.png",
                        Paths.ROOTFS + "/usr/share/pixmaps/reicharch.png",
                        "644");
                installAsset("bootstrap/reicharch-orb.png",
                        Paths.ROOTFS + "/usr/share/pixmaps/reicharch-orb.png",
                        "644");
                // Retro purple/green icon theme (folders, Places, gear, …).
                RootShell.exec("mkdir -p " + Paths.ROOTFS
                        + "/usr/share/icons/ReichArch/scalable/apps "
                        + Paths.ROOTFS + "/home/reich/.config/gtk-4.0 "
                        + Paths.ROOTFS + "/home/reich/.config/gtk-3.0",
                        10_000);
                installAsset("bootstrap/icons/index.theme",
                        Paths.ROOTFS + "/usr/share/icons/ReichArch/index.theme",
                        "644");
                for (String name : new String[]{"folder", "user-home",
                        "utilities-terminal", "system-file-manager",
                        "preferences-system", "view-refresh",
                        "application-exit", "system-shutdown",
                        "applications-system", "system-search"}) {
                    installAsset("bootstrap/icons/" + name + ".svg",
                            Paths.ROOTFS
                                    + "/usr/share/icons/ReichArch/scalable/apps/"
                                    + name + ".svg", "644");
                }
                installAsset("bootstrap/gtk4-settings.ini",
                        Paths.ROOTFS
                                + "/home/reich/.config/gtk-4.0/settings.ini",
                        "644");
                installAsset("bootstrap/gtk3-settings.ini",
                        Paths.ROOTFS
                                + "/home/reich/.config/gtk-3.0/settings.ini",
                        "644");
                RootShell.exec("chown -R 1000:1000 " + Paths.ROOTFS
                        + "/home/reich/.config/gtk-4.0 " + Paths.ROOTFS
                        + "/home/reich/.config/gtk-3.0", 10_000);
                RootShell.exec("chroot " + Paths.ROOTFS
                        + " gtk-update-icon-cache -f /usr/share/icons/ReichArch"
                        + " >/dev/null 2>&1 || true", 30_000);
                installAsset("bootstrap/reich-comp",
                        Paths.ROOTFS + "/usr/local/bin/reich-comp", "755");
                installAsset("bootstrap/reich-audio",
                        Paths.ROOTFS + "/usr/local/bin/reich-audio", "755");
                installAsset("bootstrap/reich-start",
                        Paths.ROOTFS + "/usr/local/bin/reich-start", "755");
                installAsset("bootstrap/reich-display",
                        Paths.ROOTFS + "/usr/local/bin/reich-display", "755");
                // pcmanfm runs natively on Wayland (dark GTK CSD); forcing
                // GDK_BACKEND=x11 in its .desktop also forced every app it
                // launched (Eclipse, ...) onto XWayland.
                // Terminal theme: dark palette + theme-matched CSD titlebar
                // (foot falls back to light CSDs when no server decoration
                // manager is available).
                RootShell.exec("mkdir -p " + Paths.ROOTFS
                        + "/home/reich/.config/foot", 10_000);
                installAsset("bootstrap/foot.ini",
                        Paths.ROOTFS + "/home/reich/.config/foot/foot.ini",
                        "644");
                RootShell.exec("chown -R 1000:1000 " + Paths.ROOTFS
                        + "/home/reich/.config/foot", 10_000);
                installAsset("bootstrap/pcmanfm.desktop",
                        Paths.ROOTFS + "/usr/share/applications/pcmanfm.desktop",
                        "644");
                // Desktop UI font: GTK/cairo clients cannot read the WebView's
                // bundled @font-face, so install the same JetBrains Mono Nerd
                // Font into the rootfs and refresh fontconfig.
                try {
                    RootShell.exec("mkdir -p " + Paths.ROOTFS
                            + "/usr/share/fonts/TTF", 5_000);
                    installAsset("terminal/fonts/JetBrainsMonoNerdFont-Regular.ttf",
                            Paths.ROOTFS
                                    + "/usr/share/fonts/TTF/JetBrainsMonoNerdFont-Regular.ttf",
                            "644");
                    installAsset("terminal/fonts/JetBrainsMonoNerdFont-Bold.ttf",
                            Paths.ROOTFS
                                    + "/usr/share/fonts/TTF/JetBrainsMonoNerdFont-Bold.ttf",
                            "644");
                    RootShell.exec("chroot " + Paths.ROOTFS + " fc-cache -f",
                            60_000);
                } catch (Throwable t) {
                    listener.progress(99, "desktop fonts skipped: "
                            + t.getMessage());
                }
                RootShell.exec("ln -sf reichsh " + Paths.ROOTFS + "/usr/local/bin/rsh", 15_000);
                listener.progress(99, "First boot setup (branding + packages, may take a while)\u2026");
                RootShell.exec("chroot " + Paths.ROOTFS + " /usr/local/bin/reich-firstboot",
                        30L * 60_000);
            } catch (Throwable t) {
                listener.progress(99, "first boot setup skipped: " + t.getMessage());
            }

            // The tarball is no longer needed once the rootfs is unpacked.
            RootShell.exec("rm -f " + Paths.TARBALL, 30_000);

            listener.progress(100, "Arch Linux ARM is ready.");
            listener.done();
        } catch (Throwable t) {
            listener.error("Install failed: " + t.getMessage());
        }
    }

    private void checkSpace() {
        RootShell.Result df = RootShell.exec("df -k /data 2>/dev/null || df -k /", 15_000);
        for (String line : df.output.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length >= 4 && f[3].matches("\\d+")) {
                long avail = Long.parseLong(f[3]);
                if (avail > 0 && avail < MIN_FREE_KB) {
                    throw new IllegalStateException(
                            "Not enough free space: need ~3 GB, have ~" + (avail / 1024 / 1024) + " GB.");
                }
                return;
            }
        }
    }

    private void downloadToRoot() throws Exception {
        HttpURLConnection conn = null;
        Process su = null;
        try {
            conn = (HttpURLConnection) new URL(Paths.DOWNLOAD_URL).openConnection();
            conn.setConnectTimeout(30_000);
            conn.setReadTimeout(180_000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "ReichArch/" + Paths.VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("Download failed: HTTP " + code);
            }
            long total = conn.getContentLengthLong();

            su = new ProcessBuilder("su", "-c", "cat > " + Paths.TARBALL)
                    .redirectErrorStream(false)
                    .start();

            long got = 0;
            long lastReport = 0;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 1 << 16);
                 OutputStream out = su.getOutputStream()) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    long now = System.currentTimeMillis();
                    if (now - lastReport > 500) {
                        lastReport = now;
                        int pct = total > 0 ? (int) (got * 68 / total) : 5;
                        listener.progress(Math.min(70, Math.max(2, pct)),
                                "Downloading Arch Linux ARM \u2014 " + mb(got)
                                        + " / " + (total > 0 ? mb(total) : "?"));
                    }
                }
                out.flush();
            }

            if (!su.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) || su.exitValue() != 0) {
                throw new IllegalStateException("Could not write the download (root pipe failed).");
            }

            RootShell.exec("test -s " + Paths.TARBALL + " && echo RA_TAR", 10_000);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
            if (su != null) {
                su.destroy();
            }
        }
    }

    /**
     * Installs opencode into the chroot. Prefers a staged copy under
     * {@link Paths#ROOT} and otherwise downloads the npm tarball for the
     * current v2 release. ReichArch has no NetHunter/Kali dependency.
     */
    private void provisionOpencode() throws Exception {
        String dest = Paths.ROOTFS + "/usr/local/bin/opencode";
        RootShell.Result check = RootShell.exec("test -x " + dest + " && echo OC_OK", 10_000);
        if (check.output.contains("OC_OK")) {
            return;
        }

        String[] local = {
                Paths.ROOT + "/opencode/opencode"
        };
        for (String src : local) {
            RootShell.Result r = RootShell.exec(
                    "test -x " + src + " && install -m755 " + src + " " + dest + " && echo OC_DONE",
                    5L * 60_000);
            if (r.output.contains("OC_DONE")) {
                listener.progress(98, "opencode installed from local binary.");
                return;
            }
        }

        final String meta = httpText("https://opencode.ai/update/api/latest/cli/npm", 30_000);
        String version = new JSONObject(meta).optString("version");
        if (version == null || version.isEmpty()) {
            throw new IllegalStateException("could not determine opencode version");
        }
        String url = "https://registry.npmjs.org/@opencode/cli-linux-arm64/-/cli-linux-arm64-"
                + version + ".tgz";

        String tgz = Paths.CACHE + "/opencode.tgz";
        downloadToRoot(url, tgz, 94, 98, "Downloading opencode " + version);

        RootShell.Result ex = RootShell.exec(
                "rm -rf " + Paths.CACHE + "/oc && mkdir -p " + Paths.CACHE + "/oc && "
                        + "/system/bin/tar -xzf " + tgz + " -C " + Paths.CACHE + "/oc && "
                        + "install -m755 " + Paths.CACHE + "/oc/package/bin/opencode " + dest + " && "
                        + "rm -rf " + Paths.CACHE + "/oc " + tgz + " && echo OC_DONE",
                5L * 60_000);
        if (!ex.output.contains("OC_DONE")) {
            throw new IllegalStateException("opencode unpack failed");
        }
        listener.progress(99, "opencode " + version + " installed.");
    }

    private static String httpText(String url, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "ReichArch/" + Paths.VERSION);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) {
                    out.write(b, 0, n);
                }
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    private void downloadToRoot(String url, String dest, int pctStart, int pctEnd, String label)
            throws Exception {
        HttpURLConnection conn = null;
        Process su = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(30_000);
            conn.setReadTimeout(180_000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "ReichArch/" + Paths.VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code);
            }
            long total = conn.getContentLengthLong();
            su = new ProcessBuilder("su", "-c", "cat > " + dest).start();
            long got = 0;
            long last = 0;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 1 << 16);
                 OutputStream out = su.getOutputStream()) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    got += n;
                    long now = System.currentTimeMillis();
                    if (now - last > 500) {
                        last = now;
                        int span = Math.max(1, pctEnd - pctStart);
                        int pct = total > 0 ? (int) (got * span / total) : 0;
                        listener.progress(Math.min(pctEnd, pctStart + pct),
                                label + " \u2014 " + mb(got) + (total > 0 ? " / " + mb(total) : ""));
                    }
                }
            }
            if (!su.waitFor(60, TimeUnit.SECONDS) || su.exitValue() != 0) {
                throw new IllegalStateException("root pipe closed");
            }
        } finally {
            if (conn != null) conn.disconnect();
            if (su != null) su.destroy();
        }
    }

    private void installAsset(String asset, String dest, String mode) throws Exception {        Process p = new ProcessBuilder("su", "-c",
                "cat > '" + dest + "' && chmod " + mode + " '" + dest + "'")
                .redirectErrorStream(true)
                .start();
        try (InputStream in = context.getAssets().open(asset);
             OutputStream out = p.getOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        if (!p.waitFor(30, TimeUnit.SECONDS) || p.exitValue() != 0) {
            throw new IllegalStateException("could not install " + asset);
        }
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.0f MB", bytes / 1048576.0);
    }

    private static String tail(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(s.length() - max);
    }
}
