package com.reicharch.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MainActivity extends Activity {

    private static final String TAG = "ReichArch";
    private static final String ID_SHELL = "shell";

    /** Sessions outlive the Activity so a foreground service can keep them. */
    private static final Map<String, TerminalSession> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<String, int[]> SIZES = new ConcurrentHashMap<>();
    private static final Map<String, ByteArrayOutputStream> BACKLOG = new ConcurrentHashMap<>();

    private static final int BACKLOG_MAX = 512 * 1024;
    private static final int REPLAY_MAX = 128 * 1024;

    private static volatile MainActivity current;
    private static volatile boolean loggedFirstData;

    private WebView web;
    private SharedPreferences prefs;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, ByteArrayOutputStream> pending = new ConcurrentHashMap<>();
    private final Map<String, Boolean> flushScheduled = new ConcurrentHashMap<>();

    private volatile boolean installing;
    private volatile boolean verifying;
    private volatile boolean verified;
    private volatile boolean rootOk;
    private volatile boolean installed;
    private boolean resumed;
    private boolean pageReady;
    private boolean recoveringWebView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        current = this;

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ReichService.protectProcess();
        getWindow().setStatusBarColor(0xff050308);
        getWindow().setNavigationBarColor(0xff050308);

        if (SIZES.isEmpty()) {
            SIZES.put(ID_SHELL, new int[]{80, 24});
        }

        prefs = getSharedPreferences("reicharch", MODE_PRIVATE);
        installed = prefs.getBoolean("installed", false);
        Log.i(TAG, "onCreate installed=" + installed);
        if (installed) {
            // The device script overrides the compiled-in bootstrap, so a stale
            // copy would keep old (unsafe) mount logic. Refresh it off the UI thread.
            Thread sync = new Thread(() -> {
                SessionScript.refresh(this);
                OpenUrlHelper.refresh(this);
            }, "reich-session-script");
            sync.setDaemon(true);
            sync.start();
        }

        if (Build.VERSION.SDK_INT >= 19) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= 33) {            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                }
            } catch (Throwable ignored) {
            }
        }

        attachWebView(uiUrl());
    }

    /** Resolve the terminal UI URL (hot dev copy when present, else APK asset). */
    private String uiUrl() {
        String url = "file:///android_asset/terminal/index.html";
        try {
            File dev = new File(getFilesDir(), "dev/terminal/index.html");
            if (!dev.isFile()) {
                File ext = getExternalFilesDir(null);
                if (ext != null) {
                    dev = new File(ext, "dev/terminal/index.html");
                }
            }
            if (dev.isFile()) {
                url = android.net.Uri.fromFile(dev).toString();
                Log.i(TAG, "using dev UI at " + url);
            }
        } catch (Throwable ignored) {
        }
        return url;
    }

    /**
     * Create and attach the WebView. Also used to recover after Android kills
     * the isolated WebView renderer under memory pressure: without overriding
     * onRenderProcessGone() below, the framework kills the whole app process
     * (which looked like random app restarts) even though the PTY sessions live
     * in this process and survive.
     */
    private void attachWebView(String url) {
        recoveringWebView = false;
        pageReady = false;
        WebView old = web;
        web = null;
        if (old != null) {
            try {
                old.stopLoading();
                old.removeJavascriptInterface("Reich");
                old.setWebChromeClient(null);
                old.setWebViewClient(new WebViewClient());
                old.destroy();
            } catch (Throwable t) {
                Log.w(TAG, "old WebView destroy failed", t);
            }
        }

        WebView w = new WebView(this);
        w.setFocusable(true);
        w.setFocusableInTouchMode(true);
        w.setBackgroundColor(0xff050308);
        try {
            // Ask Android to keep the renderer important even while the
            // Activity is briefly hidden; recovery still covers a kill.
            w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        } catch (Throwable ignored) {
        }

        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        w.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String loaded) {
                Log.i(TAG, "onPageFinished " + loaded);
                pushState();
                focusTerminal(false);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Log.w(TAG, "WebView renderer gone didCrash=" + detail.didCrash());
                if (view != web) {
                    return true;
                }
                if (!recoveringWebView) {
                    recoveringWebView = true;
                    ui.postDelayed(MainActivity.this::recoverWebView, 150);
                }
                // Claim the event so Android does not kill our process and
                // with it every PTY/opencode session.
                return true;
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i(TAG, "console: " + m.message() + " @" + m.lineNumber());
                return true;
            }
        });
        w.addJavascriptInterface(new Bridge(), "Reich");
        web = w;
        setContentView(w);
        w.requestFocus();
        w.loadUrl(url);
    }

    private void recoverWebView() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        Log.i(TAG, "recreating WebView after renderer loss");
        attachWebView(uiUrl());
    }

    private void focusTerminal(boolean showKeyboard) {
        final WebView w = web;
        if (w == null || !resumed) {
            return;
        }
        w.requestFocus();
        w.evaluateJavascript("window.reichFocus?window.reichFocus():false", value -> {
            if (!resumed || !"true".equals(value)) {
                return;
            }
            if (showKeyboard) {
                ui.postDelayed(this::showSoftKeyboard, 80);
            }
        });
    }

    private void showSoftKeyboard() {
        if (!resumed) {
            return;
        }
        WebView w = web;
        if (w == null) {
            return;
        }
        try {
            w.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(w, InputMethodManager.SHOW_IMPLICIT);
            }
        } catch (Throwable t) {
            Log.w(TAG, "show soft keyboard failed", t);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        // Starting the FGS from onCreate can be refused before the activity is
        // visible; onResume is always allowed.
        try {
            ReichService.start(this);
        } catch (Throwable t) {
            Log.w(TAG, "could not start foreground service", t);
        }
        // Returning from the desktop (or any other activity) restores focus to
        // the last focused button in the WebView; Enter would then never reach
        // xterm. Re-focus the active opencode/terminal and show the keyboard.
        if (pageReady) {
            ui.postDelayed(() -> focusTerminal(true), 120);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        ui.postDelayed(() -> focusTerminal(true), 120);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && resumed && pageReady) {
            ui.postDelayed(() -> focusTerminal(false), 60);
        }
    }

    /* ------------------------------------------------------------------ */
    /* JS bridge                                                          */
    /* ------------------------------------------------------------------ */

    public final class Bridge {

        @JavascriptInterface
        public void ready() {
            Log.i(TAG, "bridge ready");
            pageReady = true;
            replayBacklog();
            pushState();
            verifyInstall();
            // A TUI on the alternate screen is not line-oriented; replaying a
            // truncated byte tail mangles it. Redraw it with a short SIGWINCH
            // toggle instead.
            ui.postDelayed(MainActivity.this::forceCodeRedraw, 250);
            ui.postDelayed(() -> focusTerminal(true), 100);
        }

        @JavascriptInterface
        public String tabState() {
            return prefs.getString("tab_state", "");
        }

        @JavascriptInterface
        public void saveTabState(String state) {
            if (state == null || state.length() > 200_000) {
                return;
            }
            prefs.edit().putString("tab_state", state).apply();
        }

        @JavascriptInterface
        public void desktop() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, DesktopActivity.class)));
        }

        @JavascriptInterface
        public void images() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, ImageViewerActivity.class)));
        }

        @JavascriptInterface
        public String state() {
            return stateJson();
        }

        @JavascriptInterface
        public void start(String id, String cwd, String session) {
            ui.post(() -> startSession(id, cwd, session));
        }

        @JavascriptInterface
        public void restart(String id, String cwd, String session) {
            Log.i(TAG, "restart requested: " + id);
            ui.post(() -> {
                TerminalSession s = SESSIONS.remove(id);
                if (s != null) {
                    s.close();
                }
                BACKLOG.remove(id);
                ui.postDelayed(() -> startSession(id, cwd, session), 500);
            });
        }

        @JavascriptInterface
        public void close(String id) {
            ui.post(() -> {
                TerminalSession s = SESSIONS.remove(id);
                if (s != null) {
                    s.close();
                }
                BACKLOG.remove(id);
                SIZES.remove(id);
                pending.remove(id);
                uiState();
            });
        }

        @JavascriptInterface
        public void opencodeSessions(String dir) {
            final String workdir = Chroot.safeDir(dir);
            Thread t = new Thread(() -> {
                String db = "/home/reich/.local/share/opencode/opencode.db";
                String sql = "select id, title, directory, time_updated as updated, "
                        + "time_created as created from session_v2 "
                        + "where time_archived is null and directory = '"
                        + workdir.replace("'", "''")
                        + "' order by time_updated desc limit 20;";
                String dbCmd = "/system/bin/chroot \"" + Paths.ROOTFS + "\" /usr/bin/sqlite3 -json "
                        + db + " " + Chroot.shq(sql);
                RootShell.Result r = RootShell.exec(dbCmd, 20_000);
                String out = r.output == null ? "" : r.output.trim();
                if (out.startsWith("[")) {
                    Log.i(TAG, "sessions(db) " + workdir + " -> " + out.length() + " bytes");
                    js("window.reichUI&&reichUI.sessions(" + json(out) + ")");
                    return;
                }

                String inner = "cd " + Chroot.shq(workdir) + " 2>/dev/null || cd /home/reich; "
                        + "exec /usr/bin/runuser -u reich -- /usr/bin/env -i HOME=/home/reich "
                        + "PATH=/usr/local/bin:/usr/bin:/bin TERM=xterm-256color "
                        + "/usr/local/bin/opencode session list --format json --max-count 20";
                String cmd = "[ -f " + Chroot.shq(Paths.SESSION_SCRIPT) + " ] && "
                        + "/system/bin/sh " + Chroot.shq(Paths.SESSION_SCRIPT)
                        + " mounts >/dev/null 2>&1; "
                        + "/system/bin/chroot \"" + Paths.ROOTFS + "\" /bin/sh -c " + Chroot.shq(inner);
                // Bun aborts without a TTY, so run the fallback listing on a PTY.
                String output = capturePty(cmd, 25_000);
                Log.i(TAG, "sessions(cli) " + workdir + " -> " + output.replace('\n', ' '));
                js("window.reichUI&&reichUI.sessions(" + json(output) + ")");
            }, "reich-sessions");
            t.setDaemon(true);
            t.start();
        }

        @JavascriptInterface
        public void install() {
            ui.post(MainActivity.this::install);
        }

        @JavascriptInterface
        public void input(String id, String b64) {
            TerminalSession s = SESSIONS.get(id);
            if (s == null) {
                Log.w(TAG, "input dropped: no session " + id);
                return;
            }
            try {
                s.write(Base64.decode(b64, Base64.NO_WRAP));
            } catch (Throwable t) {
                Log.w(TAG, "input failed", t);
            }
        }

        @JavascriptInterface
        public void resize(String id, int c, int r) {
            int cols = Math.max(20, c);
            int rows = Math.max(5, r);
            SIZES.put(id, new int[]{cols, rows});
            TerminalSession s = SESSIONS.get(id);
            if (s != null) {
                s.resize(cols, rows);
            }
        }

        @JavascriptInterface
        public void toast(String msg) {
            ui.post(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void openUrl(String url) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Throwable t) {
                Log.w(TAG, "openUrl failed", t);
                ui.post(() -> Toast.makeText(MainActivity.this,
                        "No app can open that link", Toast.LENGTH_SHORT).show());
            }
        }

        @JavascriptInterface
        public void copy(String text) {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("ReichArch", text));
                }
            } catch (Throwable t) {
                Log.w(TAG, "copy failed", t);
            }
        }

        @JavascriptInterface
        public String clipboard() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip()) {
                    ClipData clip = cm.getPrimaryClip();
                    if (clip != null && clip.getItemCount() > 0) {
                        CharSequence text = clip.getItemAt(0).coerceToText(MainActivity.this);
                        return text == null ? "" : text.toString();
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "clipboard read failed", t);
            }
            return "";
        }
    }

    /* ------------------------------------------------------------------ */
    /* Sessions                                                           */
    /* ------------------------------------------------------------------ */

    /** Runs a command under a PTY via su and returns its combined output. */
    private static String capturePty(String command, long timeoutMs) {
        String[] envp = {
                "PATH=/system/bin:/system/xbin:/sbin",
                "HOME=" + Paths.ROOT,
                "TERM=xterm-256color",
                "LANG=C.UTF-8"
        };
        int[] r;
        try {
            r = Pty.fork(new String[]{"su", "-c", command}, envp, "/", 160, 48);
        } catch (Throwable t) {
            return "";
        }
        if (r == null || r.length < 2 || r[1] <= 0) {
            return "";
        }
        int fd = r[0];
        int pid = r[1];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long deadline = System.currentTimeMillis() + timeoutMs;
        try {
            while (System.currentTimeMillis() < deadline) {
                int n = Pty.read(fd, buf, 0, buf.length, 400);
                if (n == -2) {
                    continue;
                }
                if (n <= 0) {
                    break;
                }
                out.write(buf, 0, n);
            }
        } catch (Throwable ignored) {
        } finally {
            Pty.kill(pid);
            Pty.waitFor(pid, 3000);
            Pty.close(fd);
        }
        try {
            return out.toString("UTF-8");
        } catch (Exception e) {
            return out.toString();
        }
    }

    private static final class SessionCallback implements TerminalSession.Callback {
        private final String id;
        private final long startedAt = System.currentTimeMillis();
        private volatile TerminalSession session;

        SessionCallback(String id) {
            this.id = id;
        }

        @Override
        public void onData(byte[] data) {
            if (!loggedFirstData) {
                loggedFirstData = true;
                Log.i(TAG, "first pty data: " + data.length + " bytes (" + id + ")");
            }
            if (ID_SHELL.equals(id)) {
                appendBacklog(id, data);
            }
            MainActivity a = current;
            if (a != null) {
                a.queueOutput(id, data);
            }
        }

        @Override
        public void onExit(int code) {
            TerminalSession s = session;
            boolean stillCurrent = s != null && SESSIONS.remove(id, s);
            Log.i(TAG, "session " + id + " exited with " + code);
            if (!stillCurrent) {
                // Closed or replaced on purpose (Restart, tab close). Painting
                // this into the terminal would put "[shell exited immediately]"
                // above the new session's prompt for a session nobody is using.
                Log.i(TAG, "ignoring exit of replaced session " + id);
                return;
            }
            boolean quick = System.currentTimeMillis() - startedAt < 2000;
            MainActivity a = current;
            if (a != null) {
                a.ui.post(() -> {
                    a.flushOutput(id);
                    a.js("window.reichUI&&reichUI.exit(" + json(id) + "," + code + "," + quick + ")");
                    a.uiState();
                });
            }
        }
    }

    private void startSession(String id, String cwd, String session) {
        if (isFinishing() || isDestroyed() || installing) {
            return;
        }
        if (!ID_SHELL.equals(id) && !Chroot.isCode(id)) {
            return;
        }
        if (!installed) {
            fail(id, "Arch Linux ARM is not installed yet.");
            return;
        }
        TerminalSession existing = SESSIONS.get(id);
        if (existing != null && existing.isAlive()) {
            return;
        }

        int[] size = SIZES.get(id);
        if (size == null) {
            size = new int[]{80, 24};
        }

        SessionCallback cb = new SessionCallback(id);
        TerminalSession s = new TerminalSession(cb);
        cb.session = s;
        SESSIONS.put(id, s);
        try {
            Log.i(TAG, "starting " + id + " session " + size[0] + "x" + size[1]
                    + " cwd=" + cwd + " session=" + session);
            s.start(Chroot.sessionCommand(id, cwd, session), size[0], size[1]);
            uiState();
        } catch (Throwable t) {
            SESSIONS.remove(id, s);
            Log.e(TAG, "session start failed: " + id, t);
            fail(id, "Unable to start " + id + " session: " + t);
        }
    }

    static void closeAllSessions() {
        for (TerminalSession s : SESSIONS.values()) {
            s.close();
        }
        SESSIONS.clear();
        Thread t = new Thread(() -> RootShell.exec(Chroot.unmountScript(), 20_000), "reich-unmount");
        t.setDaemon(true);
        t.start();
    }

    private static void appendBacklog(String id, byte[] data) {
        ByteArrayOutputStream b = BACKLOG.computeIfAbsent(id, k -> new ByteArrayOutputStream());
        synchronized (b) {
            b.write(data, 0, data.length);
            if (b.size() > BACKLOG_MAX) {
                byte[] all = b.toByteArray();
                int keep = BACKLOG_MAX / 2;
                b.reset();
                b.write(all, all.length - keep, keep);
            }
        }
    }

    private static byte[] tail(ByteArrayOutputStream b, int max) {
        if (b == null) {
            return null;
        }
        synchronized (b) {
            byte[] all = b.toByteArray();
            if (all.length == 0) {
                return null;
            }
            if (all.length <= max) {
                return all;
            }
            byte[] out = new byte[max];
            System.arraycopy(all, all.length - max, out, 0, max);
            return out;
        }
    }

    /** Force a TUI to repaint after a WebView reload. */
    private void forceCodeRedraw() {
        for (Map.Entry<String, TerminalSession> entry : SESSIONS.entrySet()) {
            String id = entry.getKey();
            if (ID_SHELL.equals(id)) {
                continue;
            }
            TerminalSession session = entry.getValue();
            int[] size = SIZES.get(id);
            if (session == null || size == null || !session.isAlive()) {
                continue;
            }
            int cols = Math.max(20, size[0]);
            int rows = Math.max(5, size[1]);
            session.resize(Math.max(20, cols - 2), Math.max(5, rows - 1));
            ui.postDelayed(() -> {
                if (session.isAlive()) {
                    session.resize(cols, rows);
                }
            }, 120);
        }
    }

    private void replayBacklog() {
        for (Map.Entry<String, ByteArrayOutputStream> entry : BACKLOG.entrySet()) {
            String id = entry.getKey();
            if (!ID_SHELL.equals(id)) {
                continue;
            }
            byte[] data = tail(entry.getValue(), REPLAY_MAX);
            if (data != null && data.length > 0) {
                Log.i(TAG, "replaying " + data.length + " bytes to " + id);
                js("window.reichUI&&reichUI.write(" + json(id) + ",'"
                        + Base64.encodeToString(data, Base64.NO_WRAP) + "')");
                js("setTimeout(function(){window.reichUI&&reichUI.repaint(" + json(id) + ")},350)");
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* Install / verify                                                   */
    /* ------------------------------------------------------------------ */

    private void verifyInstall() {
        if (verifying) {
            return;
        }
        verifying = true;
        new Thread(() -> {
            RootShell.Result r = RootShell.exec(
                    "id; test -x " + Paths.ROOTFS + "/bin/bash && echo RA_INSTALLED", 180_000);
            boolean root = r.output.contains("uid=0");
            boolean inst = r.output.contains("RA_INSTALLED");
            Log.i(TAG, "verify root=" + root + " installed=" + inst + " out=" + r.output);
            prefs.edit().putBoolean("installed", inst).apply();
            ui.post(() -> {
                verified = true;
                verifying = false;
                rootOk = root;
                installed = inst;
                pushState();
            });
        }, "reich-verify").start();
    }

    private void install() {
        if (installing) {
            return;
        }
        installing = true;
        uiState();

        new Bootstrap(this, new Bootstrap.Listener() {
            @Override
            public void progress(int percent, String message) {
                js("window.reichUI&&reichUI.progress(" + percent + "," + json(message) + ")");
            }

            @Override
            public void error(String message) {
                ui.post(() -> {
                    installing = false;
                    uiState();
                    js("window.reichUI&&reichUI.fail(null," + json(message) + ")");
                });
            }

            @Override
            public void done() {
                ui.post(() -> {
                    installing = false;
                    installed = true;
                    verified = true;
                    rootOk = true;
                    prefs.edit().putBoolean("installed", true).apply();
                    js("window.reichUI&&reichUI.progress(100," + json("Ready.") + ")");
                    uiState();
                    startSession(ID_SHELL, "/home/reich", "");
                });
            }
        }).start();
    }

    /* ------------------------------------------------------------------ */
    /* WebView plumbing                                                   */
    /* ------------------------------------------------------------------ */

    private boolean running(String id) {
        TerminalSession s = SESSIONS.get(id);
        return s != null && s.isAlive();
    }

    private String stateJson() {
        StringBuilder sessions = new StringBuilder();
        for (Map.Entry<String, TerminalSession> e : SESSIONS.entrySet()) {
            if (sessions.length() > 0) {
                sessions.append(',');
            }
            sessions.append(json(e.getKey()))
                    .append(":{\"running\":")
                    .append(e.getValue().isAlive())
                    .append('}');
        }
        return "{\"installed\":" + installed
                + ",\"verified\":" + verified
                + ",\"root\":" + rootOk
                + ",\"installing\":" + installing
                + ",\"version\":\"" + Paths.VERSION + "\""
                + ",\"sessions\":{" + sessions + "}}";
    }

    private void uiState() {
        pushState();
    }

    /**
     * PTY output is coalesced into ~30 ms batches. A TUI like opencode can
     * emit thousands of small chunks per second, and one evaluateJavascript
     * call per chunk saturates the WebView main thread.
     */
    private void queueOutput(String id, byte[] data) {
        ByteArrayOutputStream buf = pending.computeIfAbsent(id, k -> new ByteArrayOutputStream());
        synchronized (buf) {
            buf.write(data, 0, data.length);
        }
        boolean immediate = buf.size() > 96 * 1024;
        if (immediate || flushScheduled.putIfAbsent(id, Boolean.TRUE) == null) {
            ui.postDelayed(() -> flushOutput(id), immediate ? 0 : 30);
        }
    }

    private void flushOutput(String id) {
        flushScheduled.remove(id);
        ByteArrayOutputStream buf = pending.get(id);
        if (buf == null) {
            return;
        }
        byte[] data;
        synchronized (buf) {
            if (buf.size() == 0) {
                return;
            }
            data = buf.toByteArray();
            buf.reset();
        }
        js("window.reichUI&&reichUI.write(" + json(id) + ",'"
                + Base64.encodeToString(data, Base64.NO_WRAP) + "')");
    }

    private void pushState() {
        js("window.reichUI&&reichUI.state(" + stateJson() + ")");
    }

    private void fail(String id, String message) {
        js("window.reichUI&&reichUI.fail(" + (id == null ? "null" : json(id)) + ","
                + json(message) + ")");
    }

    private void js(String code) {
        ui.post(() -> {
            WebView w = web;
            if (w != null) {
                w.evaluateJavascript(code, null);
            }
        });
    }

    private static String json(String s) {
        if (s == null) {
            s = "";
        }
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.append('"').toString();
    }

    @Override
    protected void onDestroy() {
        // Sessions are owned by the process (kept alive by ReichService), not
        // the Activity. Leaving and returning must not kill a running login.
        if (current == this) {
            current = null;
        }
        pageReady = false;
        resumed = false;
        final WebView w = web;
        web = null;
        if (w != null) {
            try {
                w.removeJavascriptInterface("Reich");
                w.destroy();
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }
}
