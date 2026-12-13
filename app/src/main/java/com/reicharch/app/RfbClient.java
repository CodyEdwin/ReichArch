package com.reicharch.app;

import android.util.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Minimal RFB (VNC) client for wayvnc: RFB 3.8, security type None,
 * Raw + CopyRect + DesktopSize encodings, 32-bit true colour.
 */
public final class RfbClient implements Runnable {

    private static final String TAG = "ReichDesktop";
    private int frames;

    public interface Listener {
        void onConnected(String name);

        void onDesktopSize(int width, int height);

        void onFrame();

        void onError(String message);
    }

    private final String host;
    private final int port;
    private final Listener listener;
    private final Object lock = new Object();
    private final Object writeLock = new Object();
    private final LinkedBlockingQueue<byte[]> outgoing = new LinkedBlockingQueue<>();
    private Thread writer;

    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private volatile boolean running;
    private int width;
    private int height;
    private int[] pixels;
    private String name = "";

    public RfbClient(String host, int port, Listener listener) {
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        Thread t = new Thread(this, "rfb-client");
        t.setDaemon(true);
        t.start();
    }

    public void close() {
        running = false;
        if (writer != null) {
            writer.interrupt();
        }
        outgoing.clear();
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    public boolean isRunning() {
        return running;
    }

    public int getWidth() {
        synchronized (lock) {
            return width;
        }
    }

    public int getHeight() {
        synchronized (lock) {
            return height;
        }
    }

    public String getName() {
        return name;
    }

    /** Copy the latest framebuffer into a matching ARGB_8888 bitmap. */
    public void blitTo(android.graphics.Bitmap bitmap) {
        synchronized (lock) {
            if (pixels != null && bitmap != null
                    && bitmap.getWidth() == width && bitmap.getHeight() == height) {
                bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
            } else if (frames < 3) {
                Log.w(TAG, "blit skipped pixels=" + (pixels != null)
                        + " bmp=" + (bitmap == null ? "null" : bitmap.getWidth() + "x" + bitmap.getHeight())
                        + " fb=" + width + "x" + height);
            }
        }
    }

    public void pointer(int x, int y, int mask) {
        byte[] b = new byte[6];
        b[0] = 5;
        b[1] = (byte) (mask & 0xff);
        b[2] = (byte) ((x >> 8) & 0xff);
        b[3] = (byte) (x & 0xff);
        b[4] = (byte) ((y >> 8) & 0xff);
        b[5] = (byte) (y & 0xff);
        outgoing.offer(b);
    }

    public void key(int keysym, boolean down) {
        byte[] b = new byte[8];
        b[0] = 4;
        b[1] = (byte) (down ? 1 : 0);
        b[2] = 0;
        b[3] = 0;
        b[4] = (byte) ((keysym >> 24) & 0xff);
        b[5] = (byte) ((keysym >> 16) & 0xff);
        b[6] = (byte) ((keysym >> 8) & 0xff);
        b[7] = (byte) (keysym & 0xff);
        outgoing.offer(b);
    }

    @Override
    public void run() {
        try {
            Log.i(TAG, "connecting " + host + ":" + port);
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setTcpNoDelay(true);
            in = new DataInputStream(socket.getInputStream());
            out = new DataOutputStream(socket.getOutputStream());
            Log.i(TAG, "socket connected");
            handshake();
            Log.i(TAG, "handshake done " + width + "x" + height + " '" + name + "'");
            startWriter();
            listener.onConnected(name);
            readLoop();
        } catch (IOException e) {
            Log.e(TAG, "rfb failed", e);
            if (running) {
                listener.onError(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        } finally {
            running = false;
            try {
                if (socket != null) {
                    socket.close();
                }
            } catch (IOException ignored) {
            }
        }
    }

    private void startWriter() {
        writer = new Thread(() -> {
            try {
                while (running) {
                    byte[] msg = outgoing.take();
                    synchronized (writeLock) {
                        out.write(msg);
                        out.flush();
                    }
                }
            } catch (InterruptedException ignored) {
            } catch (IOException ignored) {
            }
        }, "rfb-writer");
        writer.setDaemon(true);
        writer.start();
    }

    private void handshake() throws IOException {
        byte[] version = new byte[12];
        in.readFully(version);
        out.write("RFB 003.008\n".getBytes("US-ASCII"));
        out.flush();

        Log.i(TAG, "server version " + new String(version, "US-ASCII").trim());
        int count = in.readUnsignedByte();
        int[] types = new int[count];
        for (int i = 0; i < count; i++) {
            types[i] = in.readUnsignedByte();
        }
        boolean none = false;
        for (int t : types) {
            if (t == 1) {
                none = true;
            }
        }
        if (!none) {
            throw new IOException("VNC requires authentication (types: " + java.util.Arrays.toString(types) + ")");
        }
        out.writeByte(1);
        out.flush();
        int result = in.readInt();
        if (result != 0) {
            throw new IOException("VNC authentication failed");
        }
        out.writeByte(1); // shared
        out.flush();

        int w = in.readUnsignedShort();
        int h = in.readUnsignedShort();
        byte[] pf = new byte[16];
        in.readFully(pf);
        int nameLen = in.readInt();
        byte[] nb = new byte[nameLen];
        in.readFully(nb);
        name = new String(nb, "UTF-8");

        synchronized (lock) {
            width = w;
            height = h;
            pixels = new int[w * h];
        }
        listener.onDesktopSize(w, h);

        // 32bpp, depth 24, little endian, true colour: R=16 G=8 B=0.
        out.writeByte(0);
        out.writeByte(0);
        out.writeByte(0);
        out.writeByte(0);
        out.writeByte(32);
        out.writeByte(24);
        out.writeByte(0);
        out.writeByte(1);
        out.writeShort(255);
        out.writeShort(255);
        out.writeShort(255);
        out.writeByte(16);
        out.writeByte(8);
        out.writeByte(0);
        out.writeByte(0);
        out.writeByte(0);
        out.writeByte(0);

        // Encodings: Raw, CopyRect, DesktopSize.
        out.writeByte(2);
        out.writeByte(0);
        out.writeShort(3);
        out.writeInt(0);
        out.writeInt(1);
        out.writeInt(-223);
        out.flush();

        requestUpdate(false);
    }

    private void readLoop() throws IOException {
        while (running) {
            int type = in.readUnsignedByte();
            switch (type) {
                case 0:
                    framebufferUpdate();
                    break;
                case 1:
                    in.skipBytes(2);
                    break;
                case 2:
                    colourMap();
                    break;
                case 3:
                    break;
                case 4:
                    in.skipBytes(4);
                    int len = in.readInt();
                    in.skipBytes(len);
                    break;
                default:
                    throw new IOException("unknown RFB message " + type);
            }
        }
    }

    private void colourMap() throws IOException {
        in.skipBytes(1);
        int count = in.readUnsignedShort();
        in.skipBytes(count * 6);
    }

    private void framebufferUpdate() throws IOException {
        in.skipBytes(1);
        int rects = in.readUnsignedShort();
        int w, h;
        synchronized (lock) {
            w = width;
            h = height;
        }
        for (int r = 0; r < rects; r++) {
            int x = in.readUnsignedShort();
            int y = in.readUnsignedShort();
            int rw = in.readUnsignedShort();
            int rh = in.readUnsignedShort();
            int enc = in.readInt();
            if (frames < 3) {
                Log.i(TAG, "rect " + x + "," + y + " " + rw + "x" + rh + " enc=" + enc);
            }
            if (enc == 0) {
                readRaw(x, y, rw, rh);
            } else if (enc == 1) {
                int sx = in.readUnsignedShort();
                int sy = in.readUnsignedShort();
                copyRect(x, y, rw, rh, sx, sy);
            } else if (enc == -223) {
                synchronized (lock) {
                    width = rw;
                    height = rh;
                    pixels = new int[rw * rh];
                }
                listener.onDesktopSize(rw, rh);
                requestUpdate(false);
                return;
            } else {
                throw new IOException("unsupported encoding " + enc);
            }
        }
        if (frames++ < 3) {
            Log.i(TAG, "frame " + frames + " rects=" + rects);
        }
        listener.onFrame();
        requestUpdate(true);
    }

    private void readRaw(int x, int y, int w, int h) throws IOException {
        byte[] buf = new byte[w * h * 4];
        in.readFully(buf);
        if (frames < 3) {
            int p0 = 0xff000000 | ((buf[2] & 0xff) << 16) | ((buf[1] & 0xff) << 8) | (buf[0] & 0xff);
            Log.i(TAG, "raw " + x + "," + y + " " + w + "x" + h + " first=" + Integer.toHexString(p0)
                    + " bytes=" + (buf[0] & 0xff) + "," + (buf[1] & 0xff) + "," + (buf[2] & 0xff));
        }
        synchronized (lock) {
            if (pixels == null || pixels.length != width * height) {
                pixels = new int[width * height];
            }
            int i = 0;
            for (int row = 0; row < h; row++) {
                int base = (y + row) * width + x;
                for (int col = 0; col < w; col++) {
                    int b = buf[i] & 0xff;
                    int g = buf[i + 1] & 0xff;
                    int rr = buf[i + 2] & 0xff;
                    pixels[base + col] = 0xff000000 | (rr << 16) | (g << 8) | b;
                    i += 4;
                }
            }
        }
    }

    private void copyRect(int x, int y, int w, int h, int sx, int sy) {
        synchronized (lock) {
            if (pixels == null) {
                return;
            }
            int[] tmp = new int[w * h];
            for (int row = 0; row < h; row++) {
                System.arraycopy(pixels, (sy + row) * width + sx, tmp, row * w, w);
            }
            for (int row = 0; row < h; row++) {
                System.arraycopy(tmp, row * w, pixels, (y + row) * width + x, w);
            }
        }
    }

    private void requestUpdate(boolean incremental) throws IOException {
        int w, h;
        synchronized (lock) {
            w = width;
            h = height;
        }
        synchronized (writeLock) {
            out.writeByte(3);
            out.writeByte(incremental ? 1 : 0);
            out.writeShort(0);
            out.writeShort(0);
            out.writeShort(w);
            out.writeShort(h);
            out.flush();
        }
    }
}
