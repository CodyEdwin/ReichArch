package com.reicharch.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Full-screen native view of the Wayland desktop (RFB over localhost). */
public final class DesktopActivity extends Activity implements DesktopView.Status {

    private DesktopView view;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        view = new DesktopView(this);
        view.setStatus(this);
        root.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(0xff9aa7b4);
        status.setTextSize(12);
        status.setText("Connecting to desktop…");
        status.setPadding(24, 12, 24, 12);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        sp.gravity = Gravity.BOTTOM | Gravity.START;
        root.addView(status, sp);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xffd7dde5);
        close.setTextSize(18);
        close.setPadding(28, 10, 28, 10);
        close.setBackgroundColor(0x88000000);
        close.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.TOP | Gravity.END;
        root.addView(close, cp);

        setContentView(root);
        hideSystemUi();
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
        runOnUiThread(() -> status.setText(text + "\nRun: reichdesk start"));
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
