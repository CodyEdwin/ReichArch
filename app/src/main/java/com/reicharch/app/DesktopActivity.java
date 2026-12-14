package com.reicharch.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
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

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.END);
        mouseBtn = iconButton("M");
        mouseBtn.setContentDescription("Mouse capture");
        mouseBtn.setOnClickListener(v -> toggleCursorMode());
        TextView keyboard = iconButton("KB");
        keyboard.setContentDescription("Keyboard");
        keyboard.setOnClickListener(v -> toggleKeys());
        TextView close = iconButton("✕");
        close.setContentDescription("Close desktop");
        close.setOnClickListener(v -> finish());
        top.addView(mouseBtn);
        top.addView(keyboard);
        top.addView(close);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        /* Bottom-right: the desktop panel occupies the top-right, so the
         * Android overlay must not cover it. */
        tp.gravity = Gravity.BOTTOM | Gravity.END;
        tp.bottomMargin = 64;
        root.addView(top, tp);

        root.addView(buildKeys(), bottomParams());
        setContentView(root);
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
        if (audio != null) {
            audio.stop();
            audio = null;
        }
        super.onDestroy();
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
        input.setOnEditorActionListener((v, action, ev) -> {
            sendText(input.getText().toString());
            input.setText("");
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
        keys.addView(key("⌫", () -> view.sendKeyTap(EvdevKeys.KEY_BACKSPACE)));
        keys.addView(key("↵", () -> view.sendKeyTap(EvdevKeys.KEY_ENTER)));
        keys.addView(key("Send", () -> {
            sendText(input.getText().toString());
            input.setText("");
        }));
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
        status.setText(on ? "Mouse capture on — touch M to release" : "");
        status.postDelayed(() -> status.setText(""), 4000);
    }

    private void toggleKeys() {
        if (keys.getVisibility() == View.VISIBLE) {
            keys.setVisibility(View.GONE);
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

    private void sendText(String text) {
        if (text == null) {
            return;
        }
        view.sendText(text, ctrl, alt);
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
        if (keys != null && keys.getVisibility() == View.VISIBLE) {
            toggleKeys();
        } else {
            finish();
        }
    }
}
