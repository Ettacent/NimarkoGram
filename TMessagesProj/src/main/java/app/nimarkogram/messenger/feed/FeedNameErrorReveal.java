/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.feed;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.Components.CubicBezierInterpolator;

import static org.telegram.messenger.AndroidUtilities.dp;

final class FeedNameErrorReveal extends FrameLayout {
    private final TextView label;
    private CharSequence target;
    private float progress;
    private ValueAnimator animator;

    FeedNameErrorReveal(Context context, TextView label) {
        super(context);
        this.label = label;
        addView(label, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        updateProgress(0f);
        finish();
    }

    void setCaption(CharSequence caption, int color, boolean animate) {
        if (caption != null) label.setTextColor(color);
        if (TextUtils.equals(target, caption)) return;
        target = caption;
        stopAnimator();

        final boolean showing = caption != null;
        final float end = showing ? 1f : 0f;
        setImportantForAccessibility(showing ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (showing) {
            label.setText(caption);
            label.setVisibility(VISIBLE);
            setVisibility(VISIBLE);
        }
        if (!animate || !isAttachedToWindow() || getWindowVisibility() != VISIBLE
                || !ContentPageMotion.enabled() || progress == end) {
            updateProgress(end);
            finish();
            return;
        }
        final ValueAnimator transition = ValueAnimator.ofFloat(progress, end);
        animator = transition;
        transition.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        transition.setDuration(Math.max(80L, Math.round((showing ? 200 : 160) * Math.abs(end - progress))));
        transition.addUpdateListener(value -> updateProgress((float) value.getAnimatedValue()));
        transition.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (animator != transition) return;
                animator = null;
                finish();
            }
        });
        transition.start();
    }

    boolean isFullyRevealed() {
        return target != null && progress == 1f;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        setMeasuredDimension(getMeasuredWidth(), Math.round(getMeasuredHeight() * progress));
    }

    private void updateProgress(float value) {
        progress = value;
        label.setAlpha(value);
        label.setTranslationY(-(1f - value) * dp(4));
        requestLayout();
    }

    private void stopAnimator() {
        final ValueAnimator previous = animator;
        animator = null;
        if (previous != null) previous.cancel();
    }

    private void finish() {
        if (target == null) {
            label.setVisibility(GONE);
            label.setText(null);
            setVisibility(GONE);
        }
    }

    @Override protected void onDetachedFromWindow() {
        stopAnimator();
        updateProgress(target == null ? 0f : 1f);
        finish();
        super.onDetachedFromWindow();
    }
}
