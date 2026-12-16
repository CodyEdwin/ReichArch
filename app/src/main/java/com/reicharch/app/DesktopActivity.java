package com.reicharch.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full-screen native view of the Wayland desktop (raw frames over localhost). */
public final class DesktopActivity extends Activity implements NativeDesktopView.Status {

    private NativeDesktopView view;
    private NativeAudioClient audio;
    private TextView status;
    private LinearLayout keys;
    private EditText input;
    private LinearLayout overlay;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideOverlayRun = () -> hidePointerOverlay(true);
    private boolean overlayShown;
    private long overlayShownAtMs;
    private static final long OVERLAY_HOLD_MS = 3000L;
    private static final float HOT_CORNER_DP = 48f;
    private String sentText = "";
    private boolean syncingInput;
    private Button ctrlBtn;
    private Button altBtn;
    private TextView mouseBtn;
    private boolean ctrl;
    private boolean alt;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        view = new NativeDesktopView(this);
        view.setStatus(this);
        root.addView(view, match());

        status = new TextView(this);
        status.setTextColor(0xff9aa7b4);
        status.setTextSize(11);
        status.setText("Connecting to desktop…");
        status.setPadding(20, 8, 20, 8);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        sp.gravity = Gravity.BOTTOM | Gravity.START;
        sp.bottomMargin = 64;
        root.addView(status, sp);

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.HORIZONTAL);
        overlay.setGravity(Gravity.END);
        overlay.setVisibility(View.GONE);
        mouseBtn = iconButton("M");
        mouseBtn.setContentDescription("Mouse capture");
        mouseBtn.setOnClickListener(v -> {
            toggleCursorMode();
            hidePointerOverlay(false);
        });
        TextView keyboard = iconButton("KB");
        keyboard.setContentDescription("Keyboard");
        keyboard.setOnClickListener(v -> {
            toggleKeys();
            hidePointerOverlay(false);
        });
        TextView close = iconButton("✕");
        close.setContentDescription("Close desktop");
        close.setOnClickListener(v -> finish());
        overlay.addView(mouseBtn);
        overlay.addView(keyboard);
        overlay.addView(close);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        /* Hidden until the pointer reaches the bottom-right hot corner, then
         * appears right in that corner. A tiny inset keeps a click on the
         * exact screen corner from landing straight on the close button. */
        tp.gravity = Gravity.BOTTOM | Gravity.END;
        float density = getResources().getDisplayMetrics().density;
        int inset = Math.round(6f * density);
        tp.rightMargin = inset;
        tp.bottomMargin = inset;
        root.addView(overlay, tp);

        root.addView(buildKeys(), bottomParams());
        setContentView(root);
        View.OnTouchListener resetCornerOnFinger = (v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                if ((event.getSource() & InputDevice.SOURCE_MOUSE)
                        != InputDevice.SOURCE_MOUSE) {
                    view.resetHotCornerState();
                }
            }
            return false;
        };
        mouseBtn.setOnTouchListener(resetCornerOnFinger);
        keyboard.setOnTouchListener(resetCornerOnFinger);
        close.setOnTouchListener(resetCornerOnFinger);
        view.setHotCornerZone(HOT_CORNER_DP * density);
        view.setPointerListener(new NativeDesktopView.PointerListener() {
            @Override
            public void onHotCornerChanged(boolean inside, boolean fromTouch) {
                if (inside) {
                    showPointerOverlay(fromTouch);
                } else {
                    /* Ignore the synthetic hover that can arrive while a
                     * pointer capture is being released for the overlay. */
                    if (!fromTouch && overlayShown
                            && SystemClock.uptimeMillis() - overlayShownAtMs
                            < 250L) {
                        return;
                    }
                    hidePointerOverlay(false);
                }
            }

            @Override
            public void onPointerLifted(boolean fromTouch) {
                if (fromTouch && overlayShown) {
                    ui.removeCallbacks(hideOverlayRun);
                    ui.postDelayed(hideOverlayRun, OVERLAY_HOLD_MS);
                }
            }
        });
        hideSystemUi();
        // Bring up the session if it is not already running; the native view
        // retries while the compositor and reich-display start.
        DesktopLauncher.ensure(text -> runOnUiThread(() -> {
            if (!isDestroyed()) {
                status.setText(text);
            }
        }));
        // Desktop audio (null-sink monitor over localhost). Retries quietly
        // until the session's reich-audio helper is up.
        audio = new NativeAudioClient();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (audio != null) {
            audio.start();
        }
    }

    @Override
    protected void onStop() {
        if (audio != null) {
            audio.stop();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(hideOverlayRun);
        if (view != null) {
            view.setPointerListener(null);
        }
        if (audio != null) {
            audio.stop();
            audio = null;
        }
        super.onDestroy();
    }

    private void showPointerOverlay(boolean fromTouch) {
        ui.removeCallbacks(hideOverlayRun);
        if (!overlayShown) {
            overlayShown = true;
            overlayShownAtMs = SystemClock.uptimeMillis();
            overlay.bringToFront();
            overlay.setVisibility(View.VISIBLE);
            view.setPointerOverlayVisible(true);
        }
        if (fromTouch) {
            ui.postDelayed(hideOverlayRun, OVERLAY_HOLD_MS);
        }
    }

    private void hidePointerOverlay(boolean resetHotCorner) {
        ui.removeCallbacks(hideOverlayRun);
        if (resetHotCorner && view != null) {
            view.resetHotCornerState();
        }
        if (!overlayShown) {
            return;
        }
        overlayShown = false;
        if (overlay != null) {
            overlay.setVisibility(View.GONE);
        }
        if (view != null) {
            view.setPointerOverlayVisible(false);
        }
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private FrameLayout.LayoutParams bottomParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        return lp;
    }

    private TextView iconButton(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextColor(0xffd7dde5);
        v.setTextSize(14);
        v.setPadding(18, 8, 18, 8);
        v.setBackgroundColor(0x88000000);
        return v;
    }

    private LinearLayout buildKeys() {
        keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.HORIZONTAL);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.setBackgroundColor(0xcc0b0f14);
        keys.setPadding(6, 4, 6, 4);
        keys.setVisibility(View.GONE);

        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Type to desktop…");
        input.setTextColor(0xffd7dde5);
        input.setHintTextColor(0xff6b7785);
        input.setTextSize(13);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count,
                                          int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before,
                                      int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (syncingInput) {
                    return;
                }
                flushInputDiff(s.toString(), input.getSelectionStart());
            }
        });
        input.setOnEditorActionListener((v, action, ev) -> {
            sendEnterAndClear();
            return true;
        });
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        keys.addView(input, ip);

        keys.addView(key("Esc", () -> view.sendKeyTap(EvdevKeys.KEY_ESC)));
        keys.addView(key("Tab", () -> view.sendKeyTap(EvdevKeys.KEY_TAB)));
        ctrlBtn = key("Ctrl", () -> {
            ctrl = !ctrl;
            ctrlBtn.setSelected(ctrl);
            ctrlBtn.setTextColor(ctrl ? 0xff04121c : 0xffd7dde5);
            ctrlBtn.setBackgroundColor(ctrl ? 0xff1793d1 : 0x00000000);
        });
        keys.addView(ctrlBtn);
        altBtn = key("Alt", () -> {
            alt = !alt;
            altBtn.setSelected(alt);
            altBtn.setTextColor(alt ? 0xff04121c : 0xffd7dde5);
            altBtn.setBackgroundColor(alt ? 0xff1793d1 : 0x00000000);
        });
        keys.addView(altBtn);
        keys.addView(key("⌫", () -> {
            flushInputDiff(input.getText().toString(), input.getSelectionStart());
            view.sendBackspace();
        }));
        keys.addView(key("↵", () -> view.sendKeyTap(EvdevKeys.KEY_ENTER)));
        keys.addView(key("Send", () -> sendEnterAndClear()));
        return keys;
    }

    private Button key(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(10, 0, 10, 0);
        b.setBackgroundColor(0x00000000);
        b.setTextColor(0xffd7dde5);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, 44);
        lp.setMargins(2, 0, 2, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void toggleCursorMode() {
        boolean on = !view.isCursorMode();
        view.setCursorMode(on);
        mouseBtn.setBackgroundColor(on ? 0xff7b2cbf : 0x88000000);
        mouseBtn.setTextColor(on ? 0xff04121c : 0xffd7dde5);
        status.setText(on
                ? "Mouse capture on — bottom-right corner opens controls"
                : "");
        status.postDelayed(() -> status.setText(""), 4000);
    }

    private void toggleKeys() {
        if (keys.getVisibility() == View.VISIBLE) {
            keys.setVisibility(View.GONE);
            resetInput();
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) {
                imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
            }
            view.requestFocus();
        } else {
            keys.setVisibility(View.VISIBLE);
            input.requestFocus();
            input.postDelayed(() -> {
                InputMethodManager imm = getSystemService(InputMethodManager.class);
                if (imm != null) {
                    imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
            }, 100);
        }
    }

    /**
     * Send just the change between the last text sent to the desktop and the
     * current IME field content. This lets soft keyboards compose, autocorrect
     * and delete normally while the field keeps the IME's state; only the diff
     * reaches the focused text-input-v3 client.
     */
    private void flushInputDiff(String current, int cursor) {
        if (view == null) {
            return;
        }
        String prev = sentText;
        if (prev.equals(current)) {
            return;
        }
        int cp = 0;
        int maxPrefix = Math.min(prev.length(), current.length());
        while (cp < maxPrefix && prev.charAt(cp) == current.charAt(cp)) {
            cp++;
        }
        int cs = 0;
        while (cs < prev.length() - cp && cs < current.length() - cp
                && prev.charAt(prev.length() - 1 - cs)
                == current.charAt(current.length() - 1 - cs)) {
            cs++;
        }
        String removed = prev.substring(cp, prev.length() - cs);
        String added = current.substring(cp, current.length() - cs);
        sentText = current;
        // text-input-v3 counts delete lengths in UTF-8 bytes; the fallback
        // keycode path works character by character.
        int delBytes = removed.getBytes(
                java.nio.charset.StandardCharsets.UTF_8).length;
        int delChars = removed.codePointCount(0, removed.length());
        boolean sticky = ctrl || alt;
        if (delBytes > 0 && !sticky) {
            view.deleteBefore(delBytes);
        } else if (delChars > 0) {
            for (int i = 0; i < delChars; i++) {
                view.sendKeyTap(EvdevKeys.KEY_BACKSPACE);
            }
        }
        if (!added.isEmpty()) {
            view.sendText(added, ctrl, alt);
            if (sticky) {
                clearSticky();
                resetInput();
            }
        }
    }

    private void clearSticky() {
        ctrl = false;
        alt = false;
        if (ctrlBtn != null) {
            ctrlBtn.setSelected(false);
            ctrlBtn.setTextColor(0xffd7dde5);
            ctrlBtn.setBackgroundColor(0x00000000);
        }
        if (altBtn != null) {
            altBtn.setSelected(false);
            altBtn.setTextColor(0xffd7dde5);
            altBtn.setBackgroundColor(0x00000000);
        }
    }

    private void resetInput() {
        syncingInput = true;
        sentText = "";
        input.setText("");
        syncingInput = false;
    }

    private void sendEnterAndClear() {
        flushInputDiff(input.getText().toString(), input.getSelectionStart());
        view.sendKeyTap(EvdevKeys.KEY_ENTER);
        resetInput();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    @Override
    public void onStatus(String text) {
        runOnUiThread(() -> {
            status.setText(text);
            status.postDelayed(() -> status.setText(""), 4000);
        });
    }

    @Override
    public void onError(String text) {
        runOnUiThread(() -> status.setText(text));
    }

    @Override
    public void onBackPressed() {
        if (overlayShown) {
            hidePointerOverlay(true);
        } else if (keys != null && keys.getVisibility() == View.VISIBLE) {
            toggleKeys();
        } else {
            finish();
        }
    }
}
