package com.reicharch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/** Renders the Wayland desktop (RFB) and forwards touch/mouse/key input. */
public final class DesktopView extends View implements RfbClient.Listener {

    public interface Status {
        void onStatus(String text);

        void onError(String text);
    }

    private Status status;
    private RfbClient client;
    private Bitmap bitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private int fbW;
    private int fbH;
    private int viewW;
    private int viewH;
    private float scale = 1f;
    private float offX;
    private float offY;
    private int draws;
    /** Connection attempts since the last success; bounds the auto-retry. */
    private int attempts;
    private static final int MAX_ATTEMPTS = 20;
    private static final long RETRY_MS = 1500L;
    private final Runnable reconnect = this::connect;

    public DesktopView(Context context) {
        super(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
        // The view is the keyboard target; Android's default focus highlight
        // draws a bright outline around the whole screen on this ROM.
        setDefaultFocusHighlightEnabled(false);
        setBackgroundColor(Color.BLACK);
    }

    public void setStatus(Status s) {
        status = s;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(reconnect);
        if (client == null) {
            attempts = 0;
            connect();
        }
        requestFocus();
    }

    /** Open a fresh RFB connection; safe to call from the UI thread. */
    private void connect() {
        if (client != null || !isAttachedToWindow()) {
            return;
        }
        client = new RfbClient("127.0.0.1", 5900, this);
        client.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(reconnect);
        if (client != null) {
            client.close();
            client = null;
        }
        if (bitmap != null) {
            bitmap.recycle();
            bitmap = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewW = w;
        viewH = h;
        layout();
    }

    private void layout() {
        if (fbW <= 0 || fbH <= 0 || viewW <= 0 || viewH <= 0) {
            return;
        }
        scale = Math.min((float) viewW / fbW, (float) viewH / fbH);
        offX = (viewW - fbW * scale) / 2f;
        offY = (viewH - fbH * scale) / 2f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.BLACK);
        RfbClient c = client;
        Bitmap bmp = bitmap;
        if (c == null || bmp == null || fbW == 0) {
            return;
        }
        synchronized (this) {
            c.blitTo(bmp);
            RectF dst = new RectF(offX, offY, offX + fbW * scale, offY + fbH * scale);
            if (draws++ < 2) {
                android.util.Log.i("ReichDesktop", "draw view=" + viewW + "x" + viewH
                        + " fb=" + fbW + "x" + fbH + " scale=" + scale + " dst=" + dst);
            }
            canvas.drawBitmap(bmp, null, dst, paint);
        }
    }

    @Override
    public void onConnected(String name) {
        android.util.Log.i("ReichDesktop", "onConnected " + name);
        attempts = 0;
        if (status != null) {
            status.onStatus("Connected: " + name);
        }
    }

    @Override
    public void onDesktopSize(int w, int h) {
        android.util.Log.i("ReichDesktop", "onDesktopSize " + w + "x" + h);
        post(() -> {
            fbW = w;
            fbH = h;
            if (bitmap != null) {
                bitmap.recycle();
            }
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            layout();
            invalidate();
        });
    }

    @Override
    public void onFrame() {
        postInvalidateOnAnimation();
    }

    @Override
    public void onError(String message) {
        android.util.Log.e("ReichDesktop", "onError " + message);
        // The session may still be starting (the launcher runs in parallel),
        // so retry briefly instead of showing a hard failure on the first
        // refused connection. Attempts reset on every successful handshake.
        post(() -> {
            if (client != null) {
                client.close();
                client = null;
            }
            if (!isAttachedToWindow()) {
                return;
            }
            if (attempts < MAX_ATTEMPTS) {
                attempts++;
                if (status != null && attempts == 1) {
                    status.onStatus("Waiting for desktop…");
                }
                postDelayed(reconnect, RETRY_MS);
            } else if (status != null) {
                status.onError("Desktop unavailable: " + message);
            }
        });
    }

    private static int buttonMask(MotionEvent e) {
        int state = e.getButtonState();
        int mask = 0;
        if ((state & MotionEvent.BUTTON_PRIMARY) != 0) {
            mask |= 1;
        }
        if ((state & MotionEvent.BUTTON_TERTIARY) != 0) {
            mask |= 2;
        }
        if ((state & MotionEvent.BUTTON_SECONDARY) != 0) {
            mask |= 4;
        }
        return mask;
    }

    private int[] mapPoint(float vx, float vy) {
        if (scale <= 0) {
            return new int[]{0, 0};
        }
        int x = (int) ((vx - offX) / scale);
        int y = (int) ((vy - offY) / scale);
        x = Math.max(0, Math.min(fbW - 1, x));
        y = Math.max(0, Math.min(fbH - 1, y));
        return new int[]{x, y};
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        RfbClient c = client;
        if (c == null) {
            return true;
        }
        int action = e.getActionMasked();
        boolean mouse = (e.getSource() & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE;
        int mask;
        if (mouse) {
            mask = buttonMask(e);
        } else {
            mask = (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) ? 1 : 0;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mask = 0;
        }
        int[] p = mapPoint(e.getX(), e.getY());
        c.pointer(p[0], p[1], mask);
        return true;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent e) {
        RfbClient c = client;
        if (c == null) {
            return super.onGenericMotionEvent(e);
        }
        boolean mouse = (e.getSource() & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE;
        if (!mouse) {
            return super.onGenericMotionEvent(e);
        }
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER) {
            int[] p = mapPoint(e.getX(), e.getY());
            c.pointer(p[0], p[1], buttonMask(e));
            return true;
        }
        if (action == MotionEvent.ACTION_SCROLL) {
            float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (v == 0) {
                return true;
            }
            int wheel = v > 0 ? 8 : 16;
            int[] p = mapPoint(e.getX(), e.getY());
            int base = buttonMask(e);
            c.pointer(p[0], p[1], base);
            c.pointer(p[0], p[1], base | wheel);
            c.pointer(p[0], p[1], base);
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    public void sendKey(int keysym, boolean down) {
        RfbClient c = client;
        if (c != null) {
            c.key(keysym, down);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        int sym = keysym(keyCode, event);
        if (sym != 0 && client != null) {
            client.key(sym, true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        int sym = keysym(keyCode, event);
        if (sym != 0 && client != null) {
            client.key(sym, false);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    /** Map Android key events to X11 keysyms understood by the compositor. */
    private static int keysym(int code, KeyEvent e) {
        // Control keys must be handled before getUnicodeChar(): Android maps
        // Enter to LF (0x0a), Tab to 0x09 and Backspace to 0x08, but X11 uses
        // the 0xffxx keysyms for them, and wayvnc drops the invalid values.
        switch (code) {
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return 0xff0d;
            case KeyEvent.KEYCODE_DEL: return 0xff08;
            case KeyEvent.KEYCODE_FORWARD_DEL: return 0xffff;
            case KeyEvent.KEYCODE_ESCAPE: return 0xff1b;
            case KeyEvent.KEYCODE_TAB: return 0xff09;
            case KeyEvent.KEYCODE_DPAD_UP: return 0xff52;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 0xff54;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 0xff51;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 0xff53;
            case KeyEvent.KEYCODE_MOVE_HOME: return 0xff50;
            case KeyEvent.KEYCODE_MOVE_END: return 0xff57;
            case KeyEvent.KEYCODE_PAGE_UP: return 0xff55;
            case KeyEvent.KEYCODE_PAGE_DOWN: return 0xff56;
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return 0xffe1;
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT: return 0xffe3;
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT: return 0xffe9;
            default: break;
        }
        if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) {
            return 'a' + (code - KeyEvent.KEYCODE_A);
        }
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            return '0' + (code - KeyEvent.KEYCODE_0);
        }
        // Printable punctuation and letters with modifiers fall back to the
        // character Android produced (ASCII == X11 keysym for 0x20..0x7e).
        int u = e.getUnicodeChar();
        if (u > 0 && u < 0x100) {
            return u;
        }
        return 0;
    }
}
