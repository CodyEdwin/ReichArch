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

    private void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        showInitialLoading();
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
                    // Newest 30 per root keeps a poll cheap. Image names have
                    // no spaces; a space would split in this for list.
                    script.append("for f in $(ls -t \"$d\"/*.png ")
                            .append("\"$d\"/*.jpg \"$d\"/*.jpeg ")
                            .append("\"$d\"/*.webp \"$d\"/*.gif ")
                            .append("2>/dev/null | head -30); do ")
                            .append("[ -f \"$f\" ] || continue; cp -p \"$f\" ")
                            .append(Chroot.shq(cachePath)).append("/r")
                            .append(r).append("_${f##*/} 2>/dev/null; done; ");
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
                Log.i(TAG, "gallery refresh: " + found + " images");
            } catch (Throwable t) {
                Log.w(TAG, "gallery refresh failed", t);
                runOnUiThread(() -> finishLoading(!images.isEmpty()));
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

    private void showFull(int index) {
        if (index < 0 || index >= images.size()) {
            return;
        }
        fullActive = true;
        fullIndex = index;
        fullFile = images.get(index);
        ensureOverlay();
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
        fullFile = images.get(next);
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
