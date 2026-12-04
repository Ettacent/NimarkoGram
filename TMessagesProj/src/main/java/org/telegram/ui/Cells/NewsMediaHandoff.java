/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Cells;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import org.telegram.messenger.ImageReceiver;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.RLottieDrawable;

final class NewsMediaHandoff {
    private static final long FADE_MS = 120;
    private boolean waited, complete;
    private long started = -1;

    void reset() {
        waited = complete = false;
        started = -1;
    }

    float alpha(boolean ready, boolean canDraw, boolean hasPreview, boolean animate, long now) {
        if (!canDraw) {
            waited = true;
            complete = false;
            started = -1;
            return 1f;
        }
        if (complete) return 0f;
        if (started < 0 && !ready) {
            waited = true;
            return 1f;
        }
        if (!waited || !hasPreview || !animate) {
            complete = true;
            return 0f;
        }
        if (started < 0) started = now;
        float progress = Math.max(0f, Math.min(1f, (now - started) / (float) FADE_MS));
        complete = progress >= 1f;
        return 1f - progress;
    }

    static boolean hasDrawablePixels(Drawable drawable) {
        if (drawable instanceof AnimatedFileDrawable) return ((AnimatedFileDrawable) drawable).hasRenderingBitmap();
        if (drawable instanceof RLottieDrawable) return ((RLottieDrawable) drawable).hasRenderingBitmap();
        if (drawable instanceof BitmapDrawable) {
            Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
            return bitmap != null && !bitmap.isRecycled();
        }
        return false;
    }

    static boolean hasOpaqueContent(ImageReceiver receiver, boolean poster, boolean media) {
        return media && receiver.hasFullyVisibleImage() || poster && receiver.getCurrentAlpha() >= 1f;
    }
}
