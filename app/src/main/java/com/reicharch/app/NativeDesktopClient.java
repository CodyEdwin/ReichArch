package com.reicharch.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Native desktop transport (see reichdesk/display/display.h for the wire
 * protocol). Replaces RFB: raw BGRA frames arrive on a loopback socket and
 * pointer/keyboard events travel back over the same connection.
 *
 * <p>A reader thread fills one Bitmap; callers draw it through
 * {@link #drawFrame}, which holds the same lock and therefore never paints a
 * half-written frame. Frame size is fixed for the session; a compositor
 * restart closes the socket and the view reconnects.
 */
final class NativeDesktopClient {

    interface Listener {
        void onConnected(NativeDesktopClient client, int width, int height);

        void onFrame(NativeDesktopClient client);

        void onResized(NativeDesktopClient client, int width, int height);

        void onError(NativeDesktopClient client, String message);
    }

    private static final int HELLO_MAGIC = 0x52434844; // "RCHD"
    private static final int FRAME_MAGIC = 0x52434846; // "RCHF"
    private static final int PROTOCOL_VERSION = 1;

    static final int BTN_LEFT = 0x110;
    static final int BTN_RIGHT = 0x111;
    static final int BTN_MIDDLE = 0x112;

    private final String host;
    private final int port;
    private final Listener listener;
    private final Object frameLock = new Object();
    private final Object sendLock = new Object();
    private final Socket socket = new Socket();
    // Input is written by its own thread: Android forbids network writes on
    // the UI thread, and this keeps touch/key handling non-blocking.
    private final ArrayBlockingQueue<int[]> outbox =
            new ArrayBlockingQueue<>(512);
    private Thread writer;

    private volatile boolean running = true;
    private volatile boolean connected;
    private Thread thread;
    private DataInputStream in;
    private DataOutputStream out;
    private Bitmap bitmap;
    private int width;
    private int height;
    private long frames;

    NativeDesktopClient(String host, int port, Listener listener) {
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    void start() {
        thread = new Thread(this::run, "native-desktop");
        thread.setDaemon(true);
        thread.start();
    }

    /** Idempotent; safe from the UI thread. */
    void stop() {
        running = false;
        closeQuietly();
        Thread w = writer;
        writer = null;
        if (w != null) {
            try {
                w.join(600);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Thread t = thread;
        thread = null;
        if (t != null) {
            try {
                t.join(600);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void run() {
        String error = null;
        try {
            socket.connect(new InetSocketAddress(host, port), 1500);
            socket.setTcpNoDelay(true);
            in = new DataInputStream(
                    new BufferedInputStream(socket.getInputStream(), 64 * 1024));
            out = new DataOutputStream(socket.getOutputStream());

            int magic = in.readInt();
            int version = in.readInt();
            int w = in.readInt();
            int h = in.readInt();
            int stride = in.readInt();
            if (magic != HELLO_MAGIC) {
                throw new IOException("bad greeting");
            }
            if (version != PROTOCOL_VERSION) {
                throw new IOException("unsupported protocol " + version);
            }
            if (w <= 0 || h <= 0 || stride != w * 4) {
                throw new IOException("bad geometry " + w + "x" + h);
            }

            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            byte[] frame = new byte[w * h * 4];
            ByteBuffer buffer = ByteBuffer.wrap(frame);
            synchronized (frameLock) {
                bitmap = bmp;
                width = w;
                height = h;
            }
            connected = true;
            writer = new Thread(this::writeLoop, "native-desktop-writer");
            writer.setDaemon(true);
            writer.start();
            listener.onConnected(this, w, h);

            int[] header = new int[4];
            while (running) {
                readInts(header, 4);
                if (header[0] != FRAME_MAGIC) {
                    throw new IOException("bad frame");
                }
                int fw = header[2];
                int fh = header[3];
                if (fw <= 0 || fh <= 0) {
                    throw new IOException("bad frame size");
                }
                if (fw != w || fh != h) {
                    /* Output resized to match the viewer surface. Rebuild the
                     * bitmap and let the view relayout without reconnecting. */
                    w = fw;
                    h = fh;
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    frame = new byte[w * h * 4];
                    buffer = ByteBuffer.wrap(frame);
                    synchronized (frameLock) {
                        bitmap = bmp;
                        width = w;
                        height = h;
                    }
                    listener.onResized(this, w, h);
                }
                in.readFully(frame);
                buffer.rewind();
                synchronized (frameLock) {
                    bmp.copyPixelsFromBuffer(buffer);
                }
                frames++;
                listener.onFrame(this);
            }
        } catch (IOException e) {
            if (running) {
                error = e.getMessage() != null ? e.getMessage()
                        : e.getClass().getSimpleName();
            }
        } finally {
            closeQuietly();
            if (error != null) {
                listener.onError(this, error);
            }
        }
    }

    private void writeLoop() {
        while (running) {
            int[] first;
            try {
                first = outbox.poll(250, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (first == null) {
                continue;
            }
            synchronized (sendLock) {
                if (out == null) {
                    return;
                }
                try {
                    writeMessage(first);
                    int[] next;
                    while ((next = outbox.poll()) != null) {
                        writeMessage(next);
                    }
                    out.flush();
                } catch (IOException e) {
                    return;
                }
            }
        }
    }

    private void writeMessage(int[] msg) throws IOException {
        for (int value : msg) {
            out.writeInt(value);
        }
    }

    private void readInts(int[] dst, int count) throws IOException {
        for (int i = 0; i < count; i++) {
            dst[i] = in.readInt();
        }
    }

    private void closeQuietly() {
        connected = false;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        synchronized (sendLock) {
            in = null;
            out = null;
        }
        outbox.clear();
    }

    int width() {
        synchronized (frameLock) {
            return width;
        }
    }

    int height() {
        synchronized (frameLock) {
            return height;
        }
    }

    long frames() {
        return frames;
    }

    boolean drawFrame(Canvas canvas, RectF dst, Paint paint) {
        synchronized (frameLock) {
            if (bitmap == null) {
                return false;
            }
            canvas.drawBitmap(bitmap, null, dst, paint);
            return true;
        }
    }

    // ------------------------------------------------------------------
    // Input

    private boolean send(int type, int a, int b) {
        return send(type, a, b, 0);
    }

    private boolean send(int type, int a, int b, int c) {
        return send(type, a, b, c, 0);
    }

    private boolean send(int type, int a, int b, int c, int d) {
        if (!running || !connected) {
            return false;
        }
        return outbox.offer(new int[]{type, a, b, c, d});
    }

    boolean motion(int x, int y) {
        return send(1, x, y);
    }

    boolean button(int evdevButton, boolean pressed) {
        return send(2, evdevButton, pressed ? 1 : 0);
    }

    /** Continuous axis (touch/touchpad drag). */
    boolean axis(boolean horizontal, int pixels) {
        return send(3, horizontal ? 1 : 0, pixels, 0);
    }

    /** Mouse wheel: discrete notches, one notch = 48 px. */
    boolean wheel(boolean horizontal, int notches) {
        return send(3, horizontal ? 1 : 0, notches * 48, notches);
    }

    boolean key(int evdevCode, boolean pressed) {
        return send(4, evdevCode, pressed ? 1 : 0);
    }

    boolean character(int codePoint) {
        return send(5, codePoint, 0);
    }

    /**
     * Send arbitrary UTF-8 text to the compositor's input method. The bridge
     * accepts at most 12 bytes per message; longer strings are split.
     */
    boolean text(String text) {
        if (text == null || running == false || !connected) {
            return false;
        }
        byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (int off = 0; off < bytes.length; off += 12) {
            int n = Math.min(12, bytes.length - off);
            int b0 = 0;
            int b1 = 0;
            int b2 = 0;
            for (int i = 0; i < n; i++) {
                int v = bytes[off + i] & 0xff;
                if (i < 4) {
                    b0 |= v << (24 - 8 * i);
                } else if (i < 8) {
                    b1 |= v << (24 - 8 * (i - 4));
                } else {
                    b2 |= v << (24 - 8 * (i - 8));
                }
            }
            if (!send(9, n, b0, b1, b2)) {
                return false;
            }
        }
        return true;
    }

    /** Delete text around the cursor through text-input-v3. */
    boolean deleteSurrounding(int before, int after) {
        return send(10, before, after, 0);
    }

    boolean modifiers(int mask) {
        return send(6, mask, 0);
    }

    boolean cursorOverlay(boolean on) {
        return send(8, on ? 1 : 0, 0);
    }

    boolean outputSize(int width, int height) {
        return send(7, width, height);
    }
}
