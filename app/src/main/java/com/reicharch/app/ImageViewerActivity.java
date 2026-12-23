package com.reicharch.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * In-app image viewer for screenshots and images read while working.
 *
 * The app UID cannot read the chroot, so a short root shell manifest scan
 * finds images recursively under the curated Pictures directory and all of
 * /tmp/opencode (including every nested subfolder), plus top-level screenshots
 * in /data/local/reicharch. Missing images are copied into the app cache on
 * demand (visible tiles and full-screen views first) through stable
 * path-derived cache names; the grid polls every 2.5 s while visible, so new
 * screenshots appear without closing it.
 *
 * Limitations: images are copied (not streamed); very large images are sampled
 * to the screen size; animated GIFs show the first frame; the cache keeps
 * history, so old screenshots remain until the app data is cleared.
 */
public final class ImageViewerActivity extends Activity {
    private static final String TAG = "ReichImages";
    private static final int MAX_ITEMS = 5000;
    private static final int FETCH_BATCH = 24;
    private static final long POLL_MS = 2500L;
    private static final long SCAN_TIMEOUT_MS = 20_000L;
    private static final long COPY_TIMEOUT_MS = 15_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<GalleryItem> images = new ArrayList<>();
    private final Object fetchLock = new Object();
    private final LinkedHashMap<String, GalleryItem> fetchQueue =
            new LinkedHashMap<>();
    private final Set<String> failedFetch =
            Collections.synchronizedSet(new HashSet<String>());
    private boolean fetchRunning;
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
    private LinearLayout loading;
    private boolean loaded;
    private ImageAdapter adapter;
    private File cacheDir;
    private LruCache<String, Bitmap> thumbs;
    private volatile boolean refreshing;
    private boolean resumed;
    private boolean destroying;
    private boolean fullActive;
    private int fullIndex = -1;
    private File fullFile;

    /** A gallery entry: either backed by a cached copy or awaiting one. */
    private static final class GalleryItem {
        final File file;
        final String source;
        final long mtimeMs;

        GalleryItem(File file, String source, long mtimeMs) {
            this.file = file;
            this.source = source;
            this.mtimeMs = mtimeMs;
        }
    }

    private FrameLayout overlay;
    private TextView counter;
    private TextView prevButton;
    private TextView nextButton;
    private ZoomImageView fullView;
    private Bitmap fullBitmap;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        cacheDir = new File(getCacheDir(), "gallery");
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) {
            cacheDir = getCacheDir();
        }
        cleanupLegacyCache();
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
        refresh.setOnClickListener(v -> {
            failedFetch.clear();
            refresh();
        });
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
                showFull(position);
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
        empty.setVisibility(View.GONE);
        FrameLayout.LayoutParams emptyParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyParams.gravity = Gravity.CENTER;
        content.addView(empty, emptyParams);

        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.setClickable(false);
        ProgressBar spinner = new ProgressBar(
                this, null, android.R.attr.progressBarStyleLarge);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(
                ColorStateList.valueOf(0xFF1793D1));
        TextView loadingText = new TextView(this);
        loadingText.setText("Loading images\u2026");
        loadingText.setTextColor(0xFF7B8794);
        loadingText.setTextSize(15);
        loadingText.setGravity(Gravity.CENTER);
        loadingText.setPadding(0, dp(10), 0, 0);
        loading.addView(spinner);
        loading.addView(loadingText);
        FrameLayout.LayoutParams loadingParams =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        loadingParams.gravity = Gravity.CENTER;
        content.addView(loading, loadingParams);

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
        failedFetch.clear();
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
        destroying = true;
        handler.removeCallbacksAndMessages(null);
        synchronized (fetchLock) {
            fetchQueue.clear();
        }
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

    private void showInitialLoading() {
        if (loaded || !images.isEmpty()) {
            return;
        }
        loading.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
    }

    private void finishLoading(boolean hasImages) {
        loaded = true;
        loading.setVisibility(View.GONE);
        empty.setVisibility(hasImages ? View.GONE : View.VISIBLE);
    }

    private static List<GalleryIndex.Root> galleryRoots() {
        List<GalleryIndex.Root> roots = new ArrayList<>();
        roots.add(new GalleryIndex.Root(
                Paths.ROOTFS + "/home/reich/Pictures/ReichArch", true));
        roots.add(new GalleryIndex.Root(Paths.ROOTFS + "/tmp/opencode", true));
        // Top-level only: recursing here would descend into rootfs and find
        // the same images twice.
        roots.add(new GalleryIndex.Root(Paths.ROOT, false));
        return roots;
    }

    private void cleanupLegacyCache() {
        File[] files = cacheDir.listFiles();
        if (files == null) {
            return;
        }
        int removed = 0;
        for (File file : files) {
            if (file.isFile()
                    && GalleryIndex.isLegacyCacheName(file.getName())
                    && file.delete()) {
                removed++;
            }
        }
        if (removed > 0) {
            Log.i(TAG, "removed " + removed + " legacy gallery cache files");
        }
    }

    private void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        showInitialLoading();
        new Thread(() -> {
            try {
                RootShell.Result scan = RootShell.exec(
                        GalleryIndex.scanScript(galleryRoots()),
                        SCAN_TIMEOUT_MS);
                List<GalleryIndex.Entry> entries =
                        GalleryIndex.parseManifest(scan.output);
                GalleryIndex.sortNewestFirst(entries);
                Map<String, GalleryIndex.Entry> manifest = new HashMap<>();
                List<GalleryItem> result = new ArrayList<>();
                for (GalleryIndex.Entry entry : entries) {
                    manifest.put(entry.cacheName, entry);
                    result.add(new GalleryItem(
                            new File(cacheDir, entry.cacheName),
                            entry.source, entry.mtimeMs));
                }
                // Keep historical copies whose sources have since disappeared.
                File[] cached = cacheDir.listFiles();
                if (cached != null) {
                    for (File file : cached) {
                        if (file.isFile()
                                && GalleryIndex.isImageName(file.getName())
                                && !manifest.containsKey(file.getName())) {
                            result.add(new GalleryItem(
                                    file, null, file.lastModified()));
                        }
                    }
                }
                Collections.sort(result, (a, b) -> {
                    int byTime = Long.compare(b.mtimeMs, a.mtimeMs);
                    return byTime != 0 ? byTime
                            : a.file.getName().compareTo(b.file.getName());
                });
                if (result.size() > MAX_ITEMS) {
                    result = new ArrayList<>(result.subList(0, MAX_ITEMS));
                }
                final List<GalleryItem> shown = result;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || destroying) {
                        return;
                    }
                    if (fullActive) {
                        return; // keep the full-screen sequence stable
                    }
                    images.clear();
                    images.addAll(shown);
                    adapter.notifyDataSetChanged();
                    finishLoading(!images.isEmpty());
                });
                Log.i(TAG, "gallery refresh: " + entries.size()
                        + " manifest, " + shown.size() + " shown");
            } catch (Throwable t) {
                Log.w(TAG, "gallery refresh failed", t);
                runOnUiThread(() -> finishLoading(!images.isEmpty()));
            } finally {
                refreshing = false;
            }
        }, "reich-image-scan").start();
    }

    private void requestFetch(GalleryItem item) {
        if (item == null || item.source == null || item.file.isFile()) {
            return;
        }
        String key = item.file.getName();
        if (failedFetch.contains(key)) {
            return;
        }
        synchronized (fetchLock) {
            if (fetchQueue.containsKey(key)) {
                return;
            }
            fetchQueue.put(key, item);
            if (fetchRunning) {
                return;
            }
            fetchRunning = true;
        }
        Thread worker = new Thread(this::runFetchLoop, "reich-image-fetch");
        worker.setDaemon(true);
        worker.start();
    }

    private void runFetchLoop() {
        while (true) {
            List<GalleryItem> batch = new ArrayList<>();
            synchronized (fetchLock) {
                Iterator<Map.Entry<String, GalleryItem>> it =
                        fetchQueue.entrySet().iterator();
                while (it.hasNext() && batch.size() < FETCH_BATCH) {
                    batch.add(it.next().getValue());
                    it.remove();
                }
                if (batch.isEmpty()) {
                    fetchRunning = false;
                    return;
                }
            }
            List<GalleryIndex.CopyOp> ops = new ArrayList<>();
            for (GalleryItem item : batch) {
                ops.add(new GalleryIndex.CopyOp(
                        item.source, item.file.getName()));
            }
            RootShell.exec(GalleryIndex.copyScript(cacheDir, ops),
                    COPY_TIMEOUT_MS);
            List<GalleryItem> copied = new ArrayList<>();
            for (GalleryItem item : batch) {
                if (item.file.isFile() && item.file.length() > 0) {
                    copied.add(item);
                } else {
                    failedFetch.add(item.file.getName());
                }
            }
            if (!copied.isEmpty()) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || destroying) {
                        return;
                    }
                    adapter.notifyDataSetChanged();
                    if (fullActive && fullFile != null) {
                        for (GalleryItem item : copied) {
                            if (fullFile.equals(item.file)) {
                                loadFull(fullFile);
                                break;
                            }
                        }
                    }
                });
            }
        }
    }

    private void showFull(int index) {
        if (index < 0 || index >= images.size()) {
            return;
        }
        fullActive = true;
        GalleryItem item = images.get(index);
        fullIndex = index;
        fullFile = item.file;
        ensureOverlay();
        if (!fullFile.isFile()) {
            requestFetch(item);
        }
        loadFull(fullFile);
        overlay.setVisibility(View.VISIBLE);
        updateFullChrome();
    }

    private void ensureOverlay() {
        if (overlay != null) {
            return;
        }
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xFF000000);
        fullView = new ZoomImageView(this);
        fullView.setSwipeListener(direction -> navigateFull(direction));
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

        prevButton = navButton("\u2039");
        FrameLayout.LayoutParams prevParams =
                new FrameLayout.LayoutParams(dp(52), dp(52));
        prevParams.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        prevParams.setMargins(dp(12), 0, 0, 0);
        overlay.addView(prevButton, prevParams);
        prevButton.setOnClickListener(v -> navigateFull(-1));

        nextButton = navButton("\u203a");
        FrameLayout.LayoutParams nextParams =
                new FrameLayout.LayoutParams(dp(52), dp(52));
        nextParams.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        nextParams.setMargins(0, 0, dp(12), 0);
        overlay.addView(nextButton, nextParams);
        nextButton.setOnClickListener(v -> navigateFull(1));

        counter = new TextView(this);
        counter.setTextColor(0xFFFFFFFF);
        counter.setTextSize(14);
        counter.setGravity(Gravity.CENTER);
        counter.setPadding(dp(10), dp(4), dp(10), dp(4));
        counter.setClickable(false);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x99000000);
        pill.setCornerRadius(dp(14));
        counter.setBackground(pill);
        FrameLayout.LayoutParams counterParams =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        counterParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        counterParams.setMargins(0, 0, 0, dp(20));
        overlay.addView(counter, counterParams);

        ((ViewGroup) grid.getParent()).addView(overlay,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView navButton(String label) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(0xFFFFFFFF);
        button.setTextSize(30);
        button.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setColor(0x99000000);
        circle.setShape(GradientDrawable.OVAL);
        button.setBackground(circle);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void loadFull(File file) {
        if (file == null || !file.isFile() || file.length() == 0) {
            if (fullBitmap != null) {
                fullView.reset(null);
                fullBitmap.recycle();
                fullBitmap = null;
            }
            return;
        }
        Bitmap bitmap = decode(file,
                getResources().getDisplayMetrics().widthPixels * 2,
                getResources().getDisplayMetrics().heightPixels * 2);
        if (bitmap == null) {
            return;
        }
        if (fullBitmap != null) {
            fullView.reset(null);
            fullBitmap.recycle();
        }
        fullBitmap = bitmap;
        fullView.reset(bitmap);
    }

    private void navigateFull(int direction) {
        if (images.isEmpty()) {
            return;
        }
        int next = fullIndex + direction;
        if (next < 0 || next >= images.size()) {
            return;
        }
        fullIndex = next;
        GalleryItem item = images.get(next);
        fullFile = item.file;
        if (!fullFile.isFile()) {
            requestFetch(item);
        }
        loadFull(fullFile);
        updateFullChrome();
    }

    private void updateFullChrome() {
        if (counter == null) {
            return;
        }
        counter.setText((fullIndex + 1) + " / " + images.size());
        boolean hasPrev = fullIndex > 0;
        boolean hasNext = fullIndex + 1 < images.size();
        prevButton.setEnabled(hasPrev);
        prevButton.setAlpha(hasPrev ? 1f : 0.25f);
        nextButton.setEnabled(hasNext);
        nextButton.setAlpha(hasNext ? 1f : 0.25f);
    }

    private void hideFull() {
        fullActive = false;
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
        if (!destroying && !isFinishing() && !isDestroyed()) {
            refresh();
        }
    }

    private Bitmap thumb(GalleryItem item) {
        File file = item.file;
        if (!file.isFile() || file.length() == 0) {
            requestFetch(item);
            return null;
        }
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

    /** Minimal pinch/pan/double-tap image view with horizontal swipe. */
    private final class ZoomImageView extends ImageView {
        interface SwipeListener {
            void onSwipe(int direction);
        }

        private final Matrix matrix = new Matrix();
        private final ScaleGestureDetector scale;
        private final GestureDetector taps;
        private SwipeListener swipeListener;
        private float baseScale = 1f;
        private float lastX;
        private float lastY;
        private float downX;
        private float downY;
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
                            if (currentScale() > baseScale * 1.05f) {
                                fitToView();
                            } else {
                                matrix.postScale(2f, 2f,
                                        event.getX(), event.getY());
                                setImageMatrix(matrix);
                            }
                            return true;
                        }
                    });
        }

        void setSwipeListener(SwipeListener listener) {
            swipeListener = listener;
        }

        private float currentScale() {
            float[] values = new float[9];
            matrix.getValues(values);
            return values[Matrix.MSCALE_X];
        }

        void reset(Bitmap bitmap) {
            matrix.reset();
            baseScale = 1f;
            setImageBitmap(bitmap);
            setImageMatrix(matrix);
            post(this::fitToView);
        }

        private boolean zoomed() {
            return currentScale() > baseScale * 1.01f;
        }

        /** Contain the whole image in the view, centred. */
        private void fitToView() {
            Drawable drawable = getDrawable();
            if (drawable == null || getWidth() == 0 || getHeight() == 0) {
                return;
            }
            int dw = drawable.getIntrinsicWidth();
            int dh = drawable.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) {
                return;
            }
            float scale = Math.min(getWidth() / (float) dw,
                                   getHeight() / (float) dh);
            matrix.reset();
            matrix.setScale(scale, scale);
            matrix.postTranslate((getWidth() - dw * scale) / 2f,
                                 (getHeight() - dh * scale) / 2f);
            baseScale = scale;
            setImageMatrix(matrix);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            fitToView();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scale.onTouchEvent(event);
            taps.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    downX = lastX = event.getX();
                    downY = lastY = event.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging && event.getPointerCount() == 1
                            && !scale.isInProgress()) {
                        float x = event.getX();
                        float y = event.getY();
                        if (zoomed()) {
                            matrix.postTranslate(x - lastX, y - lastY);
                        } else {
                            // Preview horizontally; snap back unless the
                            // release crosses the swipe threshold.
                            matrix.postTranslate(x - lastX, 0f);
                        }
                        setImageMatrix(matrix);
                        lastX = x;
                        lastY = y;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!zoomed()) {
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        if (swipeListener != null
                                && Math.abs(dx) > dp(60)
                                && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                            swipeListener.onSwipe(dx < 0 ? 1 : -1);
                        } else {
                            fitToView();
                        }
                    }
                    dragging = false;
                    break;
                case MotionEvent.ACTION_CANCEL:
                    if (!zoomed()) {
                        fitToView();
                    }
                    dragging = false;
                    break;
                default:
                    break;
            }
            return true;
        }
    }
}
