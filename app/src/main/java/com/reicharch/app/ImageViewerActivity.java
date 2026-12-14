package com.reicharch.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * In-app image viewer for screenshots and images read while working.
 *
 * The app UID cannot read the chroot, so a short root shell command copies
 * matching images from the curated Pictures directory, /tmp/opencode and the
 * /data/local/reicharch screenshot folder into the app cache. The grid polls
 * every 2.5 s while visible, so new screenshots appear without closing it.
 *
 * Limitations: images are copied (not streamed); very large images are sampled
 * to the screen size; animated GIFs show the first frame; the cache keeps
 * history, so old screenshots remain until the app data is cleared.
 */
public final class ImageViewerActivity extends Activity {
    private static final String TAG = "ReichImages";
    private static final String[] EXTENSIONS = {
            ".png", ".jpg", ".jpeg", ".webp", ".gif"
    };
    private static final int MAX_ITEMS = 60;
    private static final long POLL_MS = 2500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<File> images = new ArrayList<>();
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!resumed) {
                return;
            }
            refresh();
            handler.postDelayed(this, POLL_MS);
        }
    };

    private GridView grid;
    private TextView empty;
    private ImageAdapter adapter;
    private File cacheDir;
    private LruCache<String, Bitmap> thumbs;
    private volatile boolean refreshing;
    private boolean resumed;

    private FrameLayout overlay;
    private ZoomImageView fullView;
    private Bitmap fullBitmap;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        cacheDir = new File(getCacheDir(), "gallery");
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) {
            cacheDir = getCacheDir();
        }
        int cacheKb = (int) Math.min(12 * 1024,
                Runtime.getRuntime().maxMemory() / 1024 / 6);
        thumbs = new LruCache<String, Bitmap>(cacheKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0B0F14);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(12), dp(12), dp(12));
        bar.setBackgroundColor(0xFF111820);

        TextView title = new TextView(this);
        title.setText("Images");
        title.setTextColor(0xFFD7DDE5);
        title.setTextSize(20);
        bar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button refresh = new Button(this);
        refresh.setText("Refresh");
        refresh.setOnClickListener(v -> refresh());
        bar.addView(refresh);

        Button close = new Button(this);
        close.setText("Close");
        close.setOnClickListener(v -> finish());
        bar.addView(close);

        FrameLayout content = new FrameLayout(this);
        grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(8));
        grid.setVerticalSpacing(dp(8));
        grid.setPadding(dp(12), dp(12), dp(12), dp(12));
        grid.setBackgroundColor(0xFF0B0F14);
        adapter = new ImageAdapter(this);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < images.size()) {
                showFull(images.get(position));
            }
        });
        content.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        empty = new TextView(this);
        empty.setText("No images yet.\n\nScreenshots from /tmp/opencode and\n"
                + "~/Pictures/ReichArch appear here.");
        empty.setTextColor(0xFF7B8794);
        empty.setTextSize(16);
        empty.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams emptyParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyParams.gravity = Gravity.CENTER;
        content.addView(empty, emptyParams);

        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        refresh();
        handler.postDelayed(poll, POLL_MS);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(poll);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        hideFull();
        thumbs.evictAll();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (overlay != null && overlay.getVisibility() == View.VISIBLE) {
            hideFull();
            return;
        }
        super.onBackPressed();
    }

    private void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        final String cachePath = cacheDir.getAbsolutePath();
        new Thread(() -> {
            int found = 0;
            try {
                StringBuilder script = new StringBuilder();
                script.append("mkdir -p ").append(Chroot.shq(cachePath))
                        .append("; ");
                String[] roots = {
                        Paths.ROOTFS + "/home/reich/Pictures/ReichArch",
                        Paths.ROOTFS + "/tmp/opencode",
                        Paths.ROOT
                };
                for (int r = 0; r < roots.length; r++) {
                    script.append("d=").append(Chroot.shq(roots[r]))
                            .append("; ");
                    for (String ext : EXTENSIONS) {
                        script.append("for f in \"$d\"/*").append(ext)
                                .append("; do [ -f \"$f\" ] || continue; ")
                                .append("cp -p \"$f\" ")
                                .append(Chroot.shq(cachePath)).append("/r")
                                .append(r).append("_${f##*/}")
                                .append(" 2>/dev/null; done; ");
                    }
                }
                RootShell.exec(script.toString(), 20_000);
                File[] files = cacheDir.listFiles();
                List<File> result = new ArrayList<>();
                if (files != null) {
                    for (File file : files) {
                        if (file.isFile() && isImage(file.getName())) {
                            result.add(file);
                        }
                    }
                }
                Collections.sort(result,
                        (a, b) -> Long.compare(b.lastModified(),
                                               a.lastModified()));
                if (result.size() > MAX_ITEMS) {
                    result = new ArrayList<>(result.subList(0, MAX_ITEMS));
                }
                found = result.size();
                final List<File> shown = result;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    images.clear();
                    images.addAll(shown);
                    adapter.notifyDataSetChanged();
                    empty.setVisibility(images.isEmpty()
                            ? View.VISIBLE : View.GONE);
                });
                Log.i(TAG, "gallery refresh: " + found + " images");
            } catch (Throwable t) {
                Log.w(TAG, "gallery refresh failed", t);
            } finally {
                refreshing = false;
            }
        }, "reich-image-scan").start();
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String ext : EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    private void showFull(File file) {
        Bitmap bitmap = decode(file,
                getResources().getDisplayMetrics().widthPixels * 2,
                getResources().getDisplayMetrics().heightPixels * 2);
        if (bitmap == null) {
            return;
        }
        if (overlay == null) {
            overlay = new FrameLayout(this);
            overlay.setBackgroundColor(0xFF000000);
            fullView = new ZoomImageView(this);
            overlay.addView(fullView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            Button close = new Button(this);
            close.setText("Close");
            FrameLayout.LayoutParams closeParams =
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            closeParams.gravity = Gravity.TOP | Gravity.END;
            closeParams.setMargins(dp(12), dp(12), dp(12), dp(12));
            overlay.addView(close, closeParams);
            close.setOnClickListener(v -> hideFull());
            ((ViewGroup) grid.getParent()).addView(overlay,
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (fullBitmap != null) {
            fullView.reset(null);
            fullBitmap.recycle();
            fullBitmap = null;
        }
        fullBitmap = bitmap;
        fullView.reset(bitmap);
        overlay.setVisibility(View.VISIBLE);
    }

    private void hideFull() {
        if (overlay != null) {
            overlay.setVisibility(View.GONE);
        }
        if (fullView != null) {
            fullView.reset(null);
        }
        if (fullBitmap != null) {
            fullBitmap.recycle();
            fullBitmap = null;
        }
    }

    private Bitmap thumb(File file) {
        String key = file.getAbsolutePath() + ":" + file.lastModified()
                + ":" + file.length();
        Bitmap bitmap = thumbs.get(key);
        if (bitmap == null) {
            bitmap = decode(file, dp(220), dp(220));
            if (bitmap != null) {
                thumbs.put(key, bitmap);
            }
        }
        return bitmap;
    }

    private static Bitmap decode(File file, int maxW, int maxH) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= maxW
                    && bounds.outHeight / (sample * 2) >= maxH) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Throwable t) {
            return null;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class ImageAdapter extends BaseAdapter {
        private final Context context;

        ImageAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getCount() {
            return images.size();
        }

        @Override
        public Object getItem(int position) {
            return images.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ImageView view;
            if (convertView instanceof ImageView) {
                view = (ImageView) convertView;
            } else {
                view = new ImageView(context);
                view.setScaleType(ImageView.ScaleType.CENTER_CROP);
                view.setBackgroundColor(0xFF151D27);
                int size = (getResources().getDisplayMetrics().widthPixels
                        - dp(24)) / 3;
                view.setLayoutParams(new GridView.LayoutParams(size, size));
            }
            view.setImageBitmap(thumb(images.get(position)));
            return view;
        }
    }

    /** Minimal pinch/pan/double-tap image view. */
    private final class ZoomImageView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scale;
        private final GestureDetector taps;
        private float lastX;
        private float lastY;
        private boolean dragging;

        ZoomImageView(Context context) {
            super(context);
            setScaleType(ImageView.ScaleType.MATRIX);
            scale = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector detector) {
                            matrix.postScale(detector.getScaleFactor(),
                                    detector.getScaleFactor(),
                                    detector.getFocusX(), detector.getFocusY());
                            setImageMatrix(matrix);
                            return true;
                        }
                    });
            taps = new GestureDetector(context,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDoubleTap(MotionEvent event) {
                            matrix.setScale(1f, 1f);
                            setImageMatrix(matrix);
                            return true;
                        }
                    });
        }

        void reset(Bitmap bitmap) {
            matrix.reset();
            setImageBitmap(bitmap);
            setImageMatrix(matrix);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scale.onTouchEvent(event);
            taps.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    lastX = event.getX();
                    lastY = event.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging && event.getPointerCount() == 1
                            && !scale.isInProgress()) {
                        float x = event.getX();
                        float y = event.getY();
                        matrix.postTranslate(x - lastX, y - lastY);
                        setImageMatrix(matrix);
                        lastX = x;
                        lastY = y;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    break;
                default:
                    break;
            }
            return true;
        }
    }
}
