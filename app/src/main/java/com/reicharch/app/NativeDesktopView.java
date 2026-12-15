package com.reicharch.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.util.Log;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Native view of the ReichArch desktop.
 *
 * <p>Pixels arrive from reich-display as whole BGRA frames (see
 * {@link NativeDesktopClient}). They are copied into an ARGB_8888 bitmap whose
 * byte order is swapped at draw time with a colour matrix, so the compositor
 * sends its buffer with zero conversion.
 *
 * <p>Input covers both touch and a Bluetooth/USB mouse and keyboard:
 * single-finger drag is a left-button drag, a long press is a right click,
 * two-finger drag scrolls, mouse hover/buttons/scroll map one-to-one, and
 * hardware key events are forwarded as evdev keycodes with an explicit XKB
 * modifier mask. Soft-keyboard text uses the character path (US layout);
 * composed/IME text is a later milestone.
 */
public final class NativeDesktopView extends View implements NativeDesktopClient.Listener {

    public interface Status {
        void onStatus(String text);

        void onError(String text);
    }

    private static final int MAX_ATTEMPTS = 20;
    private static final long RETRY_MS = 1500L;
    private static final long CURSOR_HIDE_MS = 1600L;
    private static final String TAG = "ReichDesktop";

    private Status status;
    private volatile NativeDesktopClient client;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint cursorRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable reconnect = this::connect;
    private final Runnable hideCursor = () -> {
        showCursor = false;
        invalidate();
    };
    private final Runnable longPress = this::fireLongPress;

    private int fbW;
    private int fbH;
    private int viewW;
    private int viewH;
    private float scale = 1f;
    private float offX;
    private float offY;
    private int attempts;
    private final int touchSlop;

    private boolean showCursor;
    private float cursorX;
    private float cursorY;
    private boolean pointerCaptured;
    private boolean captureRequested;
    private boolean cursorMode;
    private float mouseX;
    private float mouseY;
    private int requestedW;
    private int requestedH;

    private boolean touchActive;
    private boolean scrolling;
    private boolean leftDown;
    private float downX;
    private float downY;
    private float lastScrollY;
    private int lastButtons;

    public NativeDesktopView(Context context) {
        super(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
        setBackgroundColor(Color.BLACK);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        ColorMatrix swapRedBlue = new ColorMatrix(new float[]{
                0, 0, 1, 0, 0,
                0, 1, 0, 0, 0,
                1, 0, 0, 0, 0,
                0, 0, 0, 1, 0,
        });
        paint.setColorFilter(new ColorMatrixColorFilter(swapRedBlue));

        cursorRing.setStyle(Paint.Style.STROKE);
        cursorRing.setStrokeWidth(2.5f);
        cursorRing.setColor(0xffffffff);
        cursorDot.setStyle(Paint.Style.FILL);
        cursorDot.setColor(0xff0b0f14);
    }

    public void setStatus(Status s) {
        status = s;
    }

    // ------------------------------------------------------------------
    // Connection lifecycle

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(reconnect);
        if (client == null) {
            connect();
        }
        requestFocus();
    }

    private void connect() {
        if (client != null || !isAttachedToWindow()) {
            return;
        }
        client = new NativeDesktopClient("127.0.0.1", 5901, this);
        client.start();
    }

    boolean isCursorMode() {
        return cursorMode;
    }

    /** Opt-in immersive cursor mode: hides Android's pointer and shows the
     * compositor's real cursor. Off by default so the mouse can leave the
     * viewer normally. */
    void setCursorMode(boolean on) {
        cursorMode = on;
        NativeDesktopClient c = client;
        if (c != null) {
            c.cursorOverlay(on);
        }
        if (on) {
            requestFocus();
        } else {
            if (hasPointerCapture()) {
                releasePointerCapture();
            }
            pointerCaptured = false;
            captureRequested = false;
            hideLocalCursor();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (hasPointerCapture()) {
            releasePointerCapture();
        }
        pointerCaptured = false;
        captureRequested = false;
        removeCallbacks(reconnect);
        removeCallbacks(longPress);
        removeCallbacks(hideCursor);
        NativeDesktopClient c = client;
        client = null;
        if (c != null) {
            c.stop();
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onConnected(NativeDesktopClient c, int width, int height) {
        post(() -> {
            if (client != c) {
                return;
            }
            attempts = 0;
            if (cursorMode) {
                c.cursorOverlay(true);
            }
            fbW = width;
            fbH = height;
            requestOutputSize(c);
            layout();
            invalidate();
            if (status != null) {
                status.onStatus("Connected");
            }
        });
    }

    @Override
    public void onResized(NativeDesktopClient c, int width, int height) {
        post(() -> {
            if (client != c) {
                return;
            }
            fbW = width;
            fbH = height;
            layout();
            invalidate();
        });
    }

    /** One pixel per view pixel, so any phone/tablet fills the surface. */
    private void requestOutputSize(NativeDesktopClient c) {
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        if (viewW == requestedW && viewH == requestedH) {
            return;
        }
        requestedW = viewW;
        requestedH = viewH;
        c.outputSize(viewW, viewH);
    }

    @Override
    public void onFrame(NativeDesktopClient c) {
        if (client != c) {
            return;
        }
        postInvalidateOnAnimation();
    }

    @Override
    public void onError(NativeDesktopClient c, String message) {
        post(() -> {
            if (client != c) {
                return;
            }
            client = null;
            c.stop();
            attempts++;
            if (attempts <= MAX_ATTEMPTS) {
                if (status != null && attempts == 1) {
                    status.onStatus("Waiting for desktop…");
                }
                postDelayed(reconnect, RETRY_MS);
            } else if (status != null) {
                status.onError("Native display unavailable: " + message);
            }
        });
    }

    // ------------------------------------------------------------------
    // Layout and drawing

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewW = w;
        viewH = h;
        layout();
        NativeDesktopClient c = client;
        if (c != null) {
            requestOutputSize(c);
        }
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
        NativeDesktopClient c = client;
        if (c == null || fbW <= 0) {
            return;
        }
        dst.set(offX, offY, offX + fbW * scale, offY + fbH * scale);
        if (!c.drawFrame(canvas, dst, paint)) {
            return;
        }
        if (showCursor) {
            canvas.drawCircle(cursorX, cursorY, 8f, cursorRing);
            canvas.drawCircle(cursorX, cursorY, 2.5f, cursorDot);
        }
    }

    private int[] mapPoint(float vx, float vy) {
        if (scale <= 0 || fbW <= 0) {
            return new int[]{0, 0};
        }
        int x = (int) ((vx - offX) / scale);
        int y = (int) ((vy - offY) / scale);
        x = Math.max(0, Math.min(fbW - 1, x));
        y = Math.max(0, Math.min(fbH - 1, y));
        return new int[]{x, y};
    }

    /** Hide the local ring; the compositor cursor (with its real shape) is
     * already composited into the desktop frame. */
    private void hideLocalCursor() {
        removeCallbacks(hideCursor);
        if (showCursor) {
            showCursor = false;
            invalidate();
        }
    }

    /** Ask Android for relative mouse capture so its own arrow disappears and
     * the desktop cursor becomes the only pointer. Falls back to absolute
     * hover if the platform refuses the capture. */
    private void maybeCapturePointer(float x, float y) {
        mouseX = x;
        mouseY = y;
        if (!cursorMode || pointerCaptured || captureRequested ||
                !isAttachedToWindow()) {
            return;
        }
        captureRequested = true;
        requestFocus();
        requestPointerCapture();
        Log.i(TAG, "request pointer capture");
        postDelayed(() -> {
            if (!hasPointerCapture()) {
                captureRequested = false;
            }
        }, 300);
    }

    @Override
    public void onPointerCaptureChange(boolean hasCapture) {
        pointerCaptured = hasCapture;
        captureRequested = hasCapture;
        Log.i(TAG, "pointer capture " + hasCapture);
        if (!hasCapture) {
            hideLocalCursor();
        }
    }

    private int clampMouseX(float value) {
        return (int) Math.max(0, Math.min(viewW - 1, value));
    }

    private int clampMouseY(float value) {
        return (int) Math.max(0, Math.min(viewH - 1, value));
    }

    @Override
    public boolean onCapturedPointerEvent(MotionEvent e) {
        NativeDesktopClient c = client;
        if (c == null || !pointerCaptured) {
            return false;
        }
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE
                || action == MotionEvent.ACTION_HOVER_MOVE) {
            mouseX = clampMouseX(mouseX + e.getX());
            mouseY = clampMouseY(mouseY + e.getY());
            int[] p = mapPoint(mouseX, mouseY);
            c.motion(p[0], p[1]);
        }
        syncButtons(e.getButtonState(), c);
        float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
        float h = e.getAxisValue(MotionEvent.AXIS_HSCROLL);
        int vn = Math.round(v);
        int hn = Math.round(h);
        if (vn == 0 && v != 0f) {
            vn = v > 0f ? 1 : -1;
        }
        if (hn == 0 && h != 0f) {
            hn = h > 0f ? 1 : -1;
        }
        if (vn != 0) {
            c.wheel(false, vn);
        }
        if (hn != 0) {
            c.wheel(true, hn);
        }
        return true;
    }

    private void cursorTo(float x, float y, boolean persistent) {
        cursorX = x;
        cursorY = y;
        showCursor = true;
        removeCallbacks(hideCursor);
        if (!persistent) {
            postDelayed(hideCursor, CURSOR_HIDE_MS);
        }
        invalidate();
    }

    // ------------------------------------------------------------------
    // Mouse and touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        NativeDesktopClient c = client;
        if (c == null) {
            return true;
        }
        boolean mouse = (e.getSource() & InputDevice.SOURCE_MOUSE)
                == InputDevice.SOURCE_MOUSE;
        if (mouse) {
            if (!pointerCaptured) {
                int[] p = mapPoint(e.getX(), e.getY());
                c.motion(p[0], p[1]);
            }
            syncButtons(e.getButtonState(), c);
            hideLocalCursor();
            maybeCapturePointer(e.getX(), e.getY());
            return true;
        }
        return handleTouch(e, c);
    }

    private boolean handleTouch(MotionEvent e, NativeDesktopClient c) {
        int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                removeCallbacks(longPress);
                touchActive = true;
                scrolling = false;
                downX = e.getX();
                downY = e.getY();
                int[] p = mapPoint(downX, downY);
                c.motion(p[0], p[1]);
                c.button(NativeDesktopClient.BTN_LEFT, true);
                leftDown = true;
                cursorTo(downX, downY, false);
                postDelayed(longPress, 500L);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (e.getPointerCount() >= 2) {
                    removeCallbacks(longPress);
                    if (leftDown) {
                        c.button(NativeDesktopClient.BTN_LEFT, false);
                        leftDown = false;
                    }
                    touchActive = false;
                    scrolling = true;
                    lastScrollY = averageY(e);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (scrolling) {
                    if (e.getPointerCount() >= 2) {
                        float y = averageY(e);
                        float dy = y - lastScrollY;
                        if (Math.abs(dy) >= 1f) {
                            c.axis(false, Math.round(dy * 2f));
                            lastScrollY = y;
                        }
                    }
                } else if (touchActive) {
                    if (Math.hypot(e.getX() - downX, e.getY() - downY) > touchSlop) {
                        removeCallbacks(longPress);
                    }
                    int[] p = mapPoint(e.getX(), e.getY());
                    c.motion(p[0], p[1]);
                    cursorTo(e.getX(), e.getY(), false);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (scrolling && e.getPointerCount() <= 2) {
                    scrolling = false;
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                removeCallbacks(longPress);
                if (leftDown) {
                    c.button(NativeDesktopClient.BTN_LEFT, false);
                    leftDown = false;
                }
                touchActive = false;
                scrolling = false;
                postDelayed(hideCursor, CURSOR_HIDE_MS);
                return true;
            }
            default:
                return true;
        }
    }

    private float averageY(MotionEvent e) {
        float sum = 0f;
        int count = e.getPointerCount();
        for (int i = 0; i < count; i++) {
            sum += e.getY(i);
        }
        return count > 0 ? sum / count : e.getY();
    }

    private void fireLongPress() {
        if (!touchActive || scrolling || client == null) {
            return;
        }
        NativeDesktopClient c = client;
        if (leftDown) {
            c.button(NativeDesktopClient.BTN_LEFT, false);
            leftDown = false;
        }
        int[] p = mapPoint(cursorX, cursorY);
        c.motion(p[0], p[1]);
        c.button(NativeDesktopClient.BTN_RIGHT, true);
        c.button(NativeDesktopClient.BTN_RIGHT, false);
        touchActive = false;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent e) {
        NativeDesktopClient c = client;
        if (c == null) {
            return super.onGenericMotionEvent(e);
        }
        boolean mouse = (e.getSource() & InputDevice.SOURCE_MOUSE)
                == InputDevice.SOURCE_MOUSE;
        if (!mouse) {
            return super.onGenericMotionEvent(e);
        }
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_SCROLL) {
            if (!pointerCaptured) {
                int[] p = mapPoint(e.getX(), e.getY());
                c.motion(p[0], p[1]);
            }
            float v = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            float h = e.getAxisValue(MotionEvent.AXIS_HSCROLL);
            int vn = Math.round(v);
            int hn = Math.round(h);
            if (vn == 0 && v != 0f) {
                vn = v > 0f ? 1 : -1;
            }
            if (hn == 0 && h != 0f) {
                hn = h > 0f ? 1 : -1;
            }
            if (vn != 0) {
                c.wheel(false, vn);
            }
            if (hn != 0) {
                c.wheel(true, hn);
            }
            if (!pointerCaptured) {
                hideLocalCursor();
                maybeCapturePointer(e.getX(), e.getY());
            }
            return true;
        }
        if (pointerCaptured) {
            return true;
        }
        if (action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_HOVER_ENTER
                || action == MotionEvent.ACTION_MOVE
                || action == MotionEvent.ACTION_BUTTON_PRESS
                || action == MotionEvent.ACTION_BUTTON_RELEASE) {
            int[] p = mapPoint(e.getX(), e.getY());
            c.motion(p[0], p[1]);
            syncButtons(e.getButtonState(), c);
            hideLocalCursor();
            maybeCapturePointer(e.getX(), e.getY());
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    private void syncButtons(int state, NativeDesktopClient c) {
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
        int changed = mask ^ lastButtons;
        if ((changed & 1) != 0) {
            c.button(NativeDesktopClient.BTN_LEFT, (mask & 1) != 0);
        }
        if ((changed & 2) != 0) {
            c.button(NativeDesktopClient.BTN_MIDDLE, (mask & 2) != 0);
        }
        if ((changed & 4) != 0) {
            c.button(NativeDesktopClient.BTN_RIGHT, (mask & 4) != 0);
        }
        lastButtons = mask;
    }

    // ------------------------------------------------------------------
    // Keyboard

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Wayland clients (and Xwayland) run their own repeat timers.
        if (event.getRepeatCount() > 0) {
            return true;
        }
        return sendKeyEvent(keyCode, event, true);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return sendKeyEvent(keyCode, event, false);
    }

    private boolean sendKeyEvent(int keyCode, KeyEvent event, boolean down) {
        int code = EvdevKeys.evdev(keyCode);
        if (code == 0) {
            return false;
        }
        NativeDesktopClient c = client;
        if (c == null) {
            return true;
        }
        int mask = EvdevKeys.metaMask(event.getMetaState());
        int bit = EvdevKeys.modifierBit(keyCode);
        if (bit != 0 && EvdevKeys.isHeldModifier(bit)) {
            if (down) {
                mask |= bit;
            } else {
                mask &= ~bit;
            }
        }
        c.modifiers(mask);
        c.key(code, down);
        return true;
    }

    // ------------------------------------------------------------------
    // Accessory bar API

    boolean sendKeyTap(int evdevCode) {
        NativeDesktopClient c = client;
        if (c == null) {
            return false;
        }
        c.key(evdevCode, true);
        c.key(evdevCode, false);
        return true;
    }

    /**
     * Type text (soft keyboard / accessory bar). With an active text-input-v3
     * field the compositor commits the exact UTF-8 string; otherwise the
     * bridge falls back to US-layout keycodes. Sticky Ctrl/Alt always use
     * keycodes so shortcuts keep working.
     */
    void sendText(String text, boolean ctrl, boolean alt) {
        NativeDesktopClient c = client;
        if (c == null || text == null) {
            return;
        }
        int sticky = (ctrl ? EvdevKeys.CTRL : 0) | (alt ? EvdevKeys.ALT : 0);
        if (sticky == 0) {
            int start = 0;
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (ch == '\n' || ch == '\r') {
                    if (i > start) {
                        c.text(text.substring(start, i));
                    }
                    c.key(EvdevKeys.KEY_ENTER, true);
                    c.key(EvdevKeys.KEY_ENTER, false);
                    start = i + 1;
                }
            }
            if (start < text.length()) {
                c.text(text.substring(start));
            }
            return;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n' || cp == '\r') {
                c.key(EvdevKeys.KEY_ENTER, true);
                c.key(EvdevKeys.KEY_ENTER, false);
                continue;
            }
            if (cp < 0x20 || cp > 0x7e) {
                continue;
            }
            if (sticky != 0) {
                c.modifiers(sticky);
            }
            c.character(cp);
            if (sticky != 0) {
                c.modifiers(0);
            }
        }
    }

    /** Backspace: text-input-v3 delete when available, else the keycode. */
    boolean sendBackspace() {
        NativeDesktopClient c = client;
        if (c == null) {
            return false;
        }
        return c.deleteSurrounding(1, 0);
    }

    /** Delete a run of characters before the cursor (IME diff). */
    boolean deleteBefore(int count) {
        NativeDesktopClient c = client;
        if (c == null || count <= 0) {
            return false;
        }
        return c.deleteSurrounding(count, 0);
    }
}
