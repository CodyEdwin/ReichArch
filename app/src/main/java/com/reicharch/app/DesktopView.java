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
import android.view.SurfaceHolder;
import android.view.SurfaceView;

/** Renders the Wayland desktop (via RFB) and forwards touch/key input. */
public final class DesktopView extends SurfaceView
        implements SurfaceHolder.Callback, RfbClient.Listener, Runnable {

    public interface Status {
        void onStatus(String text);

        void onError(String text);
    }

    private Status status;
    private RfbClient client;
    private Bitmap bitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private volatile boolean running;
    private Thread renderThread;
    private int fbW;
    private int fbH;
    private int viewW;
    private int viewH;
    private float scale = 1f;
    private float offX;
    private float offY;

    public DesktopView(Context context) {
        super(context);
        getHolder().addCallback(this);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(Color.BLACK);
    }

    public void setStatus(Status s) {
        status = s;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        if (client == null) {
            client = new RfbClient("127.0.0.1", 5900, this);
            client.start();
        }
        renderThread = new Thread(this, "desktop-render");
        renderThread.setDaemon(true);
        renderThread.start();
        requestFocus();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        viewW = w;
        viewH = h;
        layout();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        if (client != null) {
            client.close();
            client = null;
        }
        if (renderThread != null) {
            try {
                renderThread.join(1000);
            } catch (InterruptedException ignored) {
            }
            renderThread = null;
        }
        if (bitmap != null) {
            bitmap.recycle();
            bitmap = null;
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
    public void run() {
        while (running) {
            Canvas canvas = null;
            try {
                canvas = getHolder().lockCanvas();
                if (canvas != null) {
                    canvas.drawColor(Color.BLACK);
                    RfbClient c = client;
                    Bitmap bmp = bitmap;
                    if (c != null && bmp != null) {
                        synchronized (this) {
                            c.blitTo(bmp);
                            RectF dst = new RectF(offX, offY, offX + fbW * scale, offY + fbH * scale);
                            canvas.drawBitmap(bmp, null, dst, paint);
                        }
                    }
                }
            } finally {
                if (canvas != null) {
                    getHolder().unlockCanvasAndPost(canvas);
                }
            }
            try {
                Thread.sleep(16);
            } catch (InterruptedException ignored) {
            }
        }
    }

    @Override
    public void onConnected(String name) {
        if (status != null) {
            status.onStatus("Connected: " + name);
        }
    }

    @Override
    public synchronized void onDesktopSize(int w, int h) {
        fbW = w;
        fbH = h;
        if (bitmap != null) {
            bitmap.recycle();
        }
        bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        layout();
    }

    @Override
    public void onFrame() {
        // the render thread blits continuously
    }

    @Override
    public void onError(String message) {
        if (status != null) {
            status.onError("Desktop unavailable: " + message);
        }
    }

    public void sendKey(int keysym, boolean down) {
        RfbClient c = client;
        if (c != null) {
            c.key(keysym, down);
        }
    }

    /** RFB button mask: 1 left, 2 middle, 4 right (bit positions differ). */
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
            int wheel = v > 0 ? 8 : 16; // RFB wheel up / down
            int[] p = mapPoint(e.getX(), e.getY());
            int base = buttonMask(e);
            c.pointer(p[0], p[1], base);
            c.pointer(p[0], p[1], base | wheel);
            c.pointer(p[0], p[1], base);
            return true;
        }
        return super.onGenericMotionEvent(e);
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
        if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) {
            return 'a' + (code - KeyEvent.KEYCODE_A);
        }
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            return '0' + (code - KeyEvent.KEYCODE_0);
        }
        int u = e.getUnicodeChar();
        if (u > 0 && u < 0x100) {
            return u;
        }
        switch (code) {
            case KeyEvent.KEYCODE_ENTER: return 0xff0d;
            case KeyEvent.KEYCODE_DEL: return 0xff08;
            case KeyEvent.KEYCODE_FORWARD_DEL: return 0xffff;
            case KeyEvent.KEYCODE_ESCAPE: return 0xff1b;
            case KeyEvent.KEYCODE_TAB: return 0xff09;
            case KeyEvent.KEYCODE_SPACE: return 0x20;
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
            default: return 0;
        }
    }
}
