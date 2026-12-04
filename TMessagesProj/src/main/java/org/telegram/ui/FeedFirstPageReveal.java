/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

final class FeedFirstPageReveal {
    private static final long MAX_FRAME_STEP_MS = 34;
    private static final long PLACEHOLDER_APPEAR_MS = 160;
    private final long placeholderDuration;
    private long previousPlaceholderAt;
    private float placeholderAlpha;
    private boolean placeholderShown, finished;
    private long previousFrameAt = -1, fadeDuration, elapsed;
    private float progress = 1f;

    FeedFirstPageReveal(float durationScale) {
        placeholderDuration = Math.round(PLACEHOLDER_APPEAR_MS * durationScale);
        previousPlaceholderAt = -1;
        placeholderAlpha = placeholderDuration > 0 ? 0f : 1f;
    }

    float placeholderAlpha(boolean presented, long now) {
        if (presented && needsRow() && placeholderAlpha < 1f) {
            if (previousPlaceholderAt >= 0) {
                long step = Math.min(MAX_FRAME_STEP_MS, Math.max(0L, now - previousPlaceholderAt));
                placeholderAlpha = Math.min(1f, placeholderAlpha + (float) step / placeholderDuration);
            }
            previousPlaceholderAt = now;
        }
        return placeholderAlpha;
    }

    void placeholderDrawn() {
        if (needsRow()) {
            placeholderShown = true;
            progress = 0f;
        }
    }

    boolean pending() { return progress < 1f; }
    boolean needsRow() { return !finished && fadeDuration == 0; }
    boolean finished() { return finished; }
    boolean hasPlaceholder() { return placeholderShown; }
    float progress() { return progress; }

    void onHiddenFrame() {
        previousFrameAt = -1;
        previousPlaceholderAt = -1;
    }

    float onVisibleFrame(boolean postInViewport, long now, long duration) {
        if (finished) return 1f;
        if (fadeDuration > 0) {
            if (previousFrameAt >= 0) {
                long step = Math.min(MAX_FRAME_STEP_MS, (fadeDuration + 1) / 2);
                elapsed += Math.min(step, Math.max(0L, now - previousFrameAt));
                progress = Math.min(1f, (float) elapsed / fadeDuration);
                if (progress >= 1f) finish();
            }
            previousFrameAt = now;
        } else if (!postInViewport) {
            progress = 0f;
        } else if (pending() && duration > 0) {
            fadeDuration = duration;
            previousFrameAt = now;
        } else {
            finish();
        }
        return progress;
    }

    void finish() {
        finished = true;
        progress = 1f;
    }
}
