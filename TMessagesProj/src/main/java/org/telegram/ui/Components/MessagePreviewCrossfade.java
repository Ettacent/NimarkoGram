/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import app.nimarkogram.messenger.utils.UiAnimationClock;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.View;

public final class MessagePreviewCrossfade {
    public interface Content { void draw(Canvas canvas); }
    public interface Alignment {
        boolean isCentered();
        default float getHorizontalFactor() { return isCentered() ? .5f : 0f; }
        default float getHorizontalOffset(int frameWidth, int contentWidth) {
            return (frameWidth - contentWidth) * getHorizontalFactor();
        }
    }
    public static final int FADE_THROUGH_DURATION_MS = 200;
    private static final float FADE_THROUGH_SWITCH = 75f / FADE_THROUGH_DURATION_MS;
    private static final int FADE_THROUGH_MIN_ALPHA = 64;

    private final View owner;
    private final Paint outgoingPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint incomingPaint = new Paint();
    private Bitmap outgoing;
    private ValueAnimator animator;
    private int startAlpha = 255;
    private boolean fadeThrough;
    private float progress = 1f;
    private final Runnable onFrame;

    private final Alignment alignment;
    public MessagePreviewCrossfade(View owner) {
        this(owner, null);
    }

    public MessagePreviewCrossfade(View owner, Runnable onFrame) {
        this(owner, onFrame, null);
    }

    public MessagePreviewCrossfade(View owner, Runnable onFrame, Alignment alignment) {
        this.owner = owner;
        this.onFrame = onFrame;
        this.alignment = alignment;
        incomingPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
    }

    public void setFadeThrough(boolean enabled) {
        fadeThrough = enabled;
    }

    public void capture(Content content) {
        capture(content, true);
    }

    public void capture(Content content, boolean animated) {
        capture(content, animated, progress);
    }

    public void capture(Content content, boolean animated, float snapshotProgress) {
        if (owner.getWidth() <= 0 || owner.getHeight() <= 0) {
            finish();
            return;
        }
        final float capturedProgress = Float.isNaN(snapshotProgress) ? progress
                : Math.max(0f, Math.min(1f, snapshotProgress));
        Bitmap snapshot;
        try {
            if (fadeThrough) {
                int alpha = fadeThroughAlpha(capturedProgress);
                startAlpha = capturedProgress < FADE_THROUGH_SWITCH ? Math.min(startAlpha, alpha) : alpha;
            }
            if (outgoing != null && (capturedProgress == 0f || fadeThrough && capturedProgress < FADE_THROUGH_SWITCH)) {
                snapshot = outgoing;
            } else {
                snapshot = Bitmap.createBitmap(contentWidth(), contentHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(snapshot);
                canvas.translate(horizontalOffset(snapshot.getWidth(), owner.getWidth()), 0);
                final float savedProgress = progress;
                progress = capturedProgress;
                try {
                    if (fadeThrough) content.draw(canvas);
                    else draw(canvas, content);
                } finally {
                    progress = savedProgress;
                }
            }
        } catch (RuntimeException | OutOfMemoryError error) {
            finish();
            return;
        }
        finish();
        outgoing = snapshot;
        progress = 0f;
        if (!animated) {
            owner.invalidate();
            return;
        }
        start();
    }

    public void start() {
        if (outgoing == null || animator != null) return;
        startClock();
    }

    public void startLive() {
        finish();
        progress = 0f;
        startClock();
    }

    private void startClock() {
        ValueAnimator next = ValueAnimator.ofFloat(0f, 1f);
        animator = next;
        next.setDuration(fadeThrough ? FADE_THROUGH_DURATION_MS : 300);
        next.setInterpolator(fadeThrough ? null : outgoing == null
                ? CubicBezierInterpolator.EASE_BOTH : CubicBezierInterpolator.EASE_OUT);
        next.addUpdateListener(value -> {
            progress = (float) value.getAnimatedValue();
            owner.invalidate();
            if (onFrame != null) onFrame.run();
        });
        next.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) finish();
            }
        });
        next.start();
        UiAnimationClock.track(next);
    }

    public boolean isRunning() { return animator != null; }
    public float getProgress() {
        return fadeThrough ? CubicBezierInterpolator.EASE_OUT.getInterpolation(progress) : progress;
    }
    public int getOutgoingWidth() { return outgoing == null ? 0 : outgoing.getWidth(); }
    private int contentWidth() { return Math.max(owner.getWidth(), outgoing == null ? 0 : outgoing.getWidth()); }
    private int contentHeight() { return Math.max(owner.getHeight(), outgoing == null ? 0 : outgoing.getHeight()); }

    private float horizontalOffset(int frameWidth, int contentWidth) {
        return alignment == null ? 0f : alignment.getHorizontalOffset(frameWidth, contentWidth);
    }

    public static float fadeThroughProgress(float p) {
        float alpha = fadeThroughAlpha(p) / 255f;
        return .5f * (p < FADE_THROUGH_SWITCH ? 1f - alpha : 1f + alpha);
    }

    private static int fadeThroughAlpha(float p) {
        final boolean leaving = p < FADE_THROUGH_SWITCH;
        final float t = leaving ? p / FADE_THROUGH_SWITCH : (1f - p) / (1f - FADE_THROUGH_SWITCH);
        return 255 - Math.round((255 - FADE_THROUGH_MIN_ALPHA) * t * t * t);
    }

    public void draw(Canvas canvas, Content content) {
        if (outgoing == null || progress >= 1f) {
            content.draw(canvas);
            return;
        }
        if (fadeThrough) {
            int alpha = fadeThroughAlpha(progress);
            if (progress < FADE_THROUGH_SWITCH) {
                outgoingPaint.setAlpha(Math.min(alpha, startAlpha));
                canvas.drawBitmap(outgoing, horizontalOffset(owner.getWidth(), outgoing.getWidth()), 0, outgoingPaint);
            } else {
                int save = canvas.saveLayerAlpha(0, 0, contentWidth(), contentHeight(), alpha);
                try { content.draw(canvas); } finally { canvas.restoreToCount(save); }
            }
            return;
        }
        int alpha = Math.round(255 * progress);
        float outgoingX = horizontalOffset(owner.getWidth(), outgoing.getWidth());
        float left = Math.min(0f, outgoingX);
        float right = Math.max(owner.getWidth(), outgoingX + outgoing.getWidth());
        int layer = canvas.saveLayer(left, 0, right, contentHeight(), null);
        try {
            outgoingPaint.setAlpha(255 - alpha);
            canvas.drawBitmap(outgoing, outgoingX, 0, outgoingPaint);
            if (alpha > 0) {
                incomingPaint.setAlpha(alpha);
                int incoming = canvas.saveLayer(0, 0, contentWidth(), contentHeight(), incomingPaint);
                try { content.draw(canvas); } finally { canvas.restoreToCount(incoming); }
            }
        } finally { canvas.restoreToCount(layer); }
    }

    public void finish() {
        if (animator != null) {
            animator.removeAllListeners();
            animator.removeAllUpdateListeners();
            animator.cancel();
            animator = null;
        }
        outgoing = null;
        progress = 1f;
        owner.invalidate();
        if (onFrame != null) onFrame.run();
    }
}
