/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.Interpolator;

import org.telegram.ui.Components.CubicBezierInterpolator;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;

public final class InfoCardBackPhysics {
    private static final Interpolator DEFAULT_SETTLE = new AccelerateDecelerateInterpolator();

    private InfoCardBackPhysics() {}

    public static float predictiveDistance(float adjustedProgress) {
        return dp(56) * CubicBezierInterpolator.StandardDecelerate.getInterpolation(adjustedProgress);
    }

    public static float predictiveScale(int innerTranslationPx, float alpha) {
        float progress = Math.max(0f, Math.min(1f, innerTranslationPx / dpf2(56)));
        return lerp(1f, lerp(.90f, .85f, 1f - alpha), progress);
    }

    public static float predictivePivotX(int width, int innerTranslationPx, int direction) {
        return direction > 0 ? innerTranslationPx + width - dp(82) : innerTranslationPx + dp(82);
    }

    public static float predictiveCanvasOffset(int innerTranslationPx, boolean settling) {
        int peek = dp(56);
        if (innerTranslationPx > peek && !settling) return innerTranslationPx;
        return Math.max(0, Math.min(peek, innerTranslationPx));
    }

    public static int settleDuration(int width, float translationPx, boolean commit, boolean predictiveFrame) {
        float distance = commit ? Math.abs(width - translationPx) : translationPx;
        int duration = (int) ((commit ? 200f : 320f) / width * distance);
        if (commit) return Math.max(duration, predictiveFrame ? 380 : 50);
        return Math.max(duration, predictiveFrame ? 320 : 120);
    }

    public static Interpolator settleInterpolator(boolean predictiveFrame) {
        return predictiveFrame ? CubicBezierInterpolator.EASE_OUT_QUINT : DEFAULT_SETTLE;
    }
}
