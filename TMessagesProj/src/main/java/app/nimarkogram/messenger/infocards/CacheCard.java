/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.graphics.PixelFormat;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.CacheControlActivity;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

public class CacheCard extends BaseInfoCard {

    private final StorageRingDrawable ring;
    
    private final DataProgress storage = new DataProgress(0f, 650L);
    private boolean sizeRequestPending;
    private long reuseUntil;
    private long fractionRetryAt;
    private boolean lifecycleAttached;
    private long lifecycleGeneration;
    private long fractionRequestGeneration;
    private SizeCallbackHandle sizeCallback;
    private static final Object SIZE_LOCK = new Object();
    private static final ArrayList<Runnable> SIZE_CALLBACKS = new ArrayList<>();
    private static final ArrayList<WeakReference<SizeCallbackHandle>> SIZE_WEAK_CALLBACKS = new ArrayList<>();
    private static boolean sizeComputationRunning;

    public static final class SizeCallbackHandle {
        private Runnable callback;
        private boolean canceled;

        SizeCallbackHandle(Runnable callback) {
            this.callback = callback;
        }

        public void cancel() {
            synchronized (SIZE_LOCK) {
                canceled = true;
                callback = null;
                for (int i = SIZE_WEAK_CALLBACKS.size() - 1; i >= 0; i--) {
                    SizeCallbackHandle handle = SIZE_WEAK_CALLBACKS.get(i).get();
                    if (handle == null || handle == this) SIZE_WEAK_CALLBACKS.remove(i);
                }
            }
        }

        void dispatch() {
            Runnable runnable;
            synchronized (SIZE_LOCK) {
                if (canceled) return;
                canceled = true;
                runnable = callback;
                callback = null;
            }
            if (runnable != null) runnable.run();
        }
    }

    public CacheCard(Context context, Theme.ResourcesProvider resourcesProvider, int iconRes) {
        super(context, resourcesProvider);
        
        ring = new StorageRingDrawable();
        ring.setRingColor(currentFgColor());
        iconView.setImageDrawable(ring);
        
        iconView.setColorFilter(null);
    }

    @Override
    public int getCardId() {
        return InfoCardType.CACHE.id;
    }

    @Override
    public long getRefreshInterval() {
        return 300000; 
    }

    @Override
    protected void onAttachedToWindow() {
        lifecycleAttached = true;
        lifecycleGeneration++;
        super.onAttachedToWindow();
    }

    @Override
    protected boolean isRefreshDue() {
        
        return true;
    }

    @Override
    void refreshForDisplay() {
        refresh(true, false);
    }

    @Override
    public void onUpdateData(boolean force) {
        refresh(false, force);
    }

    private void refresh(boolean allowReuse, boolean force) {
        if (!lifecycleAttached || !isAttachedToWindow()) return;
        
        if (cachedFraction >= 0f) setStorageFraction(cachedFraction);
        if (cachedSizeText != null) {
            setText(cachedSizeText, true);
        } else {
            startLoading();
        }
        
        long now = android.os.SystemClock.elapsedRealtime();
        boolean recent = now < reuseUntil;
        boolean reuseFraction = !force && (recent || allowReuse && sizeRequestPending);
        if (!sizeRequestPending && (!allowReuse || !recent)) {
            sizeRequestPending = true;
            final long generation = lifecycleGeneration;
            sizeCallback = requestSizeComputationWeak(() -> {
                if (lifecycleAttached && generation == lifecycleGeneration && isAttachedToWindow()) {
                    sizeRequestPending = false;
                    sizeCallback = null;
                    setText(cachedSizeText, true);
                    stopLoading();
                    reuseUntil = android.os.SystemClock.elapsedRealtime() + 30_000L;
                    markDataUpdated();
                }
            });
        }

        if (reuseFraction && (fractionRetryAt == 0L || now < fractionRetryAt)) return;
        try {
            final long generation = lifecycleGeneration;
            final long fractionGeneration = ++fractionRequestGeneration;
            fractionRetryAt = now + 3_000L;
            final WeakReference<CacheCard> cardRef = new WeakReference<>(this);
            CacheControlActivity.getDeviceTotalSize(force, (deviceTotal, deviceFree) -> {
                CacheCard card = cardRef.get();
                if (card == null || !card.lifecycleAttached
                        || generation != card.lifecycleGeneration
                        || fractionGeneration != card.fractionRequestGeneration
                        || !card.isAttachedToWindow()) {
                    return;
                }
                if (deviceTotal == null || deviceTotal <= 0 || deviceFree == null || deviceFree < 0) return;
                cachedFraction = (float) (Math.max(0L, deviceTotal - deviceFree) / (double) deviceTotal);
                card.fractionRetryAt = 0L;
                card.setStorageFraction(cachedFraction);
            });
        } catch (Throwable ignore) {
        }
    }

    public static CharSequence liveValueText() {
        return cachedSizeText;
    }

    public static void computeAsync(Runnable onDone) {
        requestSizeComputation(onDone);
    }

    public static SizeCallbackHandle computeAsyncWeak(Runnable onDone) {
        return requestSizeComputationWeak(onDone);
    }

    private static void requestSizeComputation(Runnable onDone) {
        synchronized (SIZE_LOCK) {
            if (onDone != null) SIZE_CALLBACKS.add(onDone);
            if (sizeComputationRunning) return;
            sizeComputationRunning = true;
        }
        startSizeComputation();
    }

    private static SizeCallbackHandle requestSizeComputationWeak(Runnable onDone) {
        SizeCallbackHandle handle = new SizeCallbackHandle(onDone);
        synchronized (SIZE_LOCK) {
            SIZE_WEAK_CALLBACKS.add(new WeakReference<>(handle));
            if (sizeComputationRunning) return handle;
            sizeComputationRunning = true;
        }
        startSizeComputation();
        return handle;
    }

    private static void startSizeComputation() {
        new Thread(() -> {
            long total = 0;
            try {
                Context ctx = ApplicationLoader.applicationContext;
                if (ctx != null) {
                    total += dirSize(ctx.getCacheDir(), 0);
                    total += dirSize(ctx.getFilesDir(), 0);
                }
            } catch (Throwable ignore) {
            }
            final long size = total;
            AndroidUtilities.runOnUIThread(() -> {
                cachedSizeText = AndroidUtilities.formatFileSize(size, true, true);
                ArrayList<Runnable> callbacks;
                ArrayList<WeakReference<SizeCallbackHandle>> weakCallbacks;
                synchronized (SIZE_LOCK) {
                    sizeComputationRunning = false;
                    callbacks = new ArrayList<>(SIZE_CALLBACKS);
                    SIZE_CALLBACKS.clear();
                    weakCallbacks = new ArrayList<>(SIZE_WEAK_CALLBACKS);
                    SIZE_WEAK_CALLBACKS.clear();
                }
                for (Runnable callback : callbacks) {
                    try { callback.run(); } catch (Throwable ignore) {}
                }
                for (WeakReference<SizeCallbackHandle> callbackRef : weakCallbacks) {
                    SizeCallbackHandle callback = callbackRef.get();
                    if (callback != null) {
                        try { callback.dispatch(); } catch (Throwable ignore) {}
                    }
                }
            });
        }, "pill-cache-size").start();
    }

    @Override
    protected void onDetachedFromWindow() {
        lifecycleAttached = false;
        reuseUntil = 0L;
        fractionRetryAt = 0L;
        lifecycleGeneration++;
        fractionRequestGeneration++;
        sizeRequestPending = false;
        if (sizeCallback != null) {
            sizeCallback.cancel();
            sizeCallback = null;
        }
        super.onDetachedFromWindow();
    }

    private void setStorageFraction(float fraction) {
        if (storage.target == fraction) return;
        storage.target = fraction;
        invalidate();
    }

    @Override
    boolean hasPendingDataMotion() {
        return super.hasPendingDataMotion() || storage.pending();
    }

    @Override
    void holdDataMotion() {
        super.holdDataMotion();
        storage.hold();
    }

    @Override
    void advanceDataMotion(float scale) {
        super.advanceDataMotion(scale);
        if (storage.pending()) ring.setProgress(storage.advance(scale));
    }

    private static volatile String cachedSizeText;
    private static volatile float cachedFraction = -1f;

    private static long dirSize(File dir, int depth) {
        if (dir == null || depth > 12) return 0;
        long total = 0;
        try {
            if (dir.isFile()) return dir.length();
            File[] children = dir.listFiles();
            if (children == null) return 0;
            for (File f : children) {
                if (f == null) continue;
                if (f.isDirectory()) {
                    total += dirSize(f, depth + 1);
                } else {
                    total += f.length();
                }
            }
        } catch (Throwable ignore) {
        }
        return total;
    }

    @Override
    public void onCardClicked() {
        
        onUpdateData(true);
        try {
            LaunchActivity la = LaunchActivity.instance;
            if (la != null) {
                INavigationLayout layout = la.getActionBarLayout();
                if (layout != null) {
                    layout.presentFragment(new CacheControlActivity());
                }
            }
        } catch (Throwable ignore) {
        }
    }

    @Override
    public void updateColors() {
        int fg = currentFgColor();
        setTextColor(fg);
        if (ring != null) ring.setRingColor(fg);
    }

    private int currentFgColor() {
        if (InfoCardsConfig.getColorMode() == InfoCardsConfig.COLOR_MODE_THEME) {
            return Theme.getColor(Theme.key_windowBackgroundWhiteBlueButton, resourcesProvider);
        }
        return 0xffffffff;
    }

    private static final class StorageRingDrawable extends Drawable {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float fraction;
        private int ringColor = 0xffffffff;

        StorageRingDrawable() {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        void setRingColor(int color) {
            this.ringColor = color;
            invalidateSelf();
        }

        void setProgress(float value) {
            if (fraction == value) return;
            fraction = value;
            invalidateSelf();
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            int w = bounds.width();
            int h = bounds.height();
            float stroke = AndroidUtilities.dp(2);
            float size = Math.min(w, h) - stroke;
            float left = (w - size) / 2f;
            float top = (h - size) / 2f;
            rect.set(left, top, left + size, top + size);

            paint.setStrokeWidth(stroke);
            paint.setColor(ringColor);

            paint.setAlpha(0x32);
            canvas.drawCircle(w / 2f, h / 2f, size / 2f, paint);

            paint.setAlpha(0xFF);
            if (fraction > 0f) canvas.drawArc(rect, -90f, fraction * 360f, false, paint);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }
    }
}
