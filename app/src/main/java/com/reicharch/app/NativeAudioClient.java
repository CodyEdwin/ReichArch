package com.reicharch.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Plays the Linux desktop's audio.
 *
 * Android's audio HAL owns the real PCM device, so the desktop mixes into a
 * PipeWire null sink; reich-audio captures that monitor and streams raw S16LE
 * on 127.0.0.1:5902. This client feeds it to an AudioTrack.
 */
final class NativeAudioClient {
    private static final String TAG = "ReichAudio";
    private static final int HELLO_MAGIC = 0x52434841; // "RCHA"
    private static final int VERSION = 1;
    private static final int FORMAT_S16 = 1;
    private static final int PORT = 5902;

    private volatile boolean running;
    private Thread thread;
    private Socket socket;
    private AudioTrack track;

    void start() {
        if (running) {
            return;
        }
        running = true;
        thread = new Thread(this::run, "native-audio");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        closeQuietly();
        Thread t = thread;
        thread = null;
        if (t != null) {
            t.interrupt();
            try {
                t.join(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void run() {
        while (running) {
            try {
                stream();
            } catch (Throwable t) {
                if (running) {
                    Log.i(TAG, "audio unavailable: " + t.getMessage());
                }
            } finally {
                closeQuietly();
            }
            if (!running) {
                break;
            }
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void stream() throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress("127.0.0.1", PORT), 1200);
        s.setTcpNoDelay(true);
        socket = s;
        DataInputStream in = new DataInputStream(
                new BufferedInputStream(s.getInputStream(), 16 * 1024));
        int magic = in.readInt();
        int version = in.readInt();
        int rate = in.readInt();
        int channels = in.readInt();
        int format = in.readInt();
        if (magic != HELLO_MAGIC || version != VERSION || format != FORMAT_S16
                || channels != 2 || rate < 8000 || rate > 192000) {
            throw new IOException("bad audio greeting");
        }

        AudioTrack t = buildTrack(rate);
        track = t;
        t.play();
        Log.i(TAG, "audio connected " + rate + " Hz");
        byte[] buffer = new byte[4096];
        while (running) {
            in.readFully(buffer);
            int written = t.write(buffer, 0, buffer.length);
            if (written < 0) {
                throw new IOException("AudioTrack write " + written);
            }
        }
    }

    private AudioTrack buildTrack(int rate) {
        int min = AudioTrack.getMinBufferSize(rate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) {
            min = rate / 2;
        }
        int size = Math.max(min * 2, rate / 5 * 4); // ~200 ms
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFormat fmt = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build();
        return new AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(size)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
    }

    private void closeQuietly() {
        Socket s = socket;
        socket = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // best effort
            }
        }
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try {
                t.pause();
                t.flush();
            } catch (IllegalStateException ignored) {
                // already stopped
            }
            try {
                t.release();
            } catch (IllegalStateException ignored) {
                // already released
            }
        }
    }
}
