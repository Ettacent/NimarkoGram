/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.ActionBar;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import app.nimarkogram.messenger.AppConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;

public final class ContentPageMotion implements View.OnAttachStateChangeListener {
    private static final LinearInterpolator CLOCK = new LinearInterpolator();
    private static final DecelerateInterpolator CLASSIC = new DecelerateInterpolator(1.5f);
    private static final int SPRING_MS = 320;
    private static final double SPRING_RATE = Math.sqrt(700.0);
    private ValueAnimator animator;
    private View current, previous, shield;
    private int previousAccessibility, previousFocusPolicy, endVisibility;

    public void enter(View view, boolean forward) {
        begin(null, view, forward, View.GONE);
    }

    public void swap(View outgoing, View incoming, boolean forward) {
        begin(outgoing, incoming, forward, View.GONE);
    }

    public void swap(View outgoing, View incoming, boolean forward, int hiddenVisibility) {
        if (hiddenVisibility != View.INVISIBLE && hiddenVisibility != View.GONE) throw new IllegalArgumentException();
        begin(outgoing, incoming, forward, hiddenVisibility);
    }

    public boolean isRunning() { return animator != null; }

    public interface MaterialFrame {
        void apply(float position, float enteringAlpha);
    }

    public static ValueAnimator materialNavigationAnimator(MaterialFrame frame) {
        ValueAnimator clock = ValueAnimator.ofFloat(0f, 1f);
        clock.setDuration(MaterialSharedAxisMotion.DURATION_MS);
        clock.setInterpolator(CLOCK);
        clock.addUpdateListener(value -> {
            float phase = (float) value.getAnimatedValue();
            frame.apply(MaterialSharedAxisMotion.position(phase), MaterialSharedAxisMotion.enteringAlpha(phase));
        });
        return clock;
    }

    public void finish() {
        ValueAnimator owner = animator;
        animator = null;
        if (owner != null) {
            owner.removeAllUpdateListeners();
            owner.removeAllListeners();
            owner.cancel();
        }
        if (current != null) {
            current.removeOnAttachStateChangeListener(this);
            reset(current);
            current = null;
        }
        if (previous != null) {
            previous.setVisibility(endVisibility);
            reset(previous);
            previous.setImportantForAccessibility(previousAccessibility);
            if (previous instanceof ViewGroup) ((ViewGroup) previous).setDescendantFocusability(previousFocusPolicy);
            previous = null;
        }
        if (shield != null) {
            if (shield.getParent() instanceof FrameLayout) ((FrameLayout) shield.getParent()).removeView(shield);
            shield = null;
        }
    }

    private void begin(View old, View view, boolean forward, int hidden) {
        finish();
        if (view == null || old == view) return;
        view.setVisibility(View.VISIBLE);
        ViewGroup host = view.getParent() instanceof ViewGroup ? (ViewGroup) view.getParent() : null;
        int width = view.getWidth();
        if (width <= 0 && host != null) width = host.getWidth() - host.getPaddingLeft() - host.getPaddingRight();
        if (width <= 0 || host == null || !view.isAttachedToWindow() || !view.isShown() || !enabled()) {
            if (old != null) old.setVisibility(hidden);
            reset(view);
            return;
        }
        if (old != null && (!(host instanceof FrameLayout) || old.getParent() != host || old.getVisibility() != View.VISIBLE)) {
            old.setVisibility(hidden);
            old = null;
        }
        current = view;
        current.addOnAttachStateChangeListener(this);
        previous = old;
        endVisibility = hidden;
        if (old != null) {
            previousAccessibility = old.getImportantForAccessibility();
            old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if (old instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) old;
                previousFocusPolicy = group.getDescendantFocusability();
                group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            }
            if (old.hasFocus()) old.clearFocus();
            shield = new View(view.getContext());
            shield.setClickable(true);
            shield.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ((FrameLayout) host).addView(shield, new FrameLayout.LayoutParams(-1, -1));
            host.bringChildToFront(view);
        }
        final boolean material = AppConfig.isMaterialAnimationEnabled();
        final boolean spring = !material && AppConfig.isSpringAnimationEnabled();
        final float sign = (view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1f : 1f) * (forward ? 1f : -1f);
        final float distance = material ? MaterialSharedAxisMotion.slideDistance(width)
                : spring ? width * (forward ? .35f : .25f) : Math.min(width, AndroidUtilities.dp(48));
        ValueAnimator owner = ValueAnimator.ofFloat(0f, 1f);
        animator = owner;
        owner.setInterpolator(CLOCK);
        owner.setDuration(material ? MaterialSharedAxisMotion.DURATION_MS : spring ? SPRING_MS : 150);
        apply(0f, sign * distance, material, spring);
        owner.addUpdateListener(a -> {
            if (animator == owner) apply((float) a.getAnimatedValue(), sign * distance, material, spring);
        });
        owner.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (animator == owner) finish();
            }
        });
        owner.start();
    }

    private void apply(float phase, float dx, boolean material, boolean spring) {
        final float position = material ? MaterialSharedAxisMotion.position(phase)
                : spring ? response(phase) : CLASSIC.getInterpolation(phase);
        final float mix = material ? MaterialSharedAxisMotion.enteringAlpha(phase) : position;
        current.setTranslationX(dx * (1f - position));
        current.setAlpha(previous == null ? .42f + .58f * mix : mix);
        if (previous != null) {
            previous.setTranslationX(-dx * position);
            previous.setAlpha(1f);
        }
    }

    private static float response(float fraction) {
        double t = SPRING_RATE * SPRING_MS / 1000.0;
        return (float) ((1.0 - (1.0 + t * fraction) * Math.exp(-t * fraction)) /
                (1.0 - (1.0 + t) * Math.exp(-t)));
    }

    public static final class LivePair implements View.OnAttachStateChangeListener,
            android.view.ViewTreeObserver.OnPreDrawListener {
        private View lower, upper;
        private FrameLayout host;
        private ValueAnimator clock;
        private Runnable completion;
        private java.util.function.BooleanSupplier permit;
        private float position, mix;
        private boolean opening;

        public void move(View below, View above, boolean open, java.util.function.BooleanSupplier allowed, Runnable done) {
            if (below == null || above == null || below == above
                    || !(below.getParent() instanceof FrameLayout) || below.getParent() != above.getParent()) {
                throw new IllegalArgumentException("Expected a live page pair in a single frame");
            }
            if (lower != below || upper != above) {
                finish();
                lower = below;
                upper = above;
                host = (FrameLayout) below.getParent();
                position = mix = open ? 0f : 1f;
                host.addOnAttachStateChangeListener(this);
                host.getViewTreeObserver().addOnPreDrawListener(this);
            } else {
                cancelClock();
            }
            opening = open;
            completion = done;
            permit = allowed;
            float target = open ? 1f : 0f;
            float remaining = Math.max(Math.abs(target - position), Math.abs(target - mix));
            int width = host.getWidth() - host.getPaddingLeft() - host.getPaddingRight();
            if (remaining < .001f || width <= 0 || !host.isAttachedToWindow() || !host.isShown() || !enabled()) {
                finish(); return;
            }
            below.setVisibility(View.VISIBLE);
            above.setVisibility(View.VISIBLE);
            if (host.indexOfChild(above) < host.indexOfChild(below)) host.bringChildToFront(above);
            boolean material = AppConfig.isMaterialAnimationEnabled();
            boolean spring = !material && AppConfig.isSpringAnimationEnabled();
            float dx = host.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1f : 1f;
            float upperDx = dx * (material ? MaterialSharedAxisMotion.slideDistance(width)
                    : spring ? width * .35f : Math.min(width, AndroidUtilities.dp(48)));
            float lowerDx = spring ? dx * width * .25f : upperDx;
            float start = position, alpha = mix;
            paint(lowerDx, upperDx);
            ValueAnimator owner = ValueAnimator.ofFloat(0f, 1f);
            clock = owner;
            owner.setInterpolator(CLOCK);
            owner.setDuration(Math.max(32L, Math.round(remaining * (material ? MaterialSharedAxisMotion.DURATION_MS : spring ? SPRING_MS : 150))));
            owner.addUpdateListener(a -> {
                if (clock != a) return;
                float t = (float) a.getAnimatedValue();
                float pos = material ? MaterialSharedAxisMotion.position(t) : spring ? response(t) : CLASSIC.getInterpolation(t);
                float opacity = material ? MaterialSharedAxisMotion.enteringAlpha(t) : pos;
                position = start + (target - start) * pos;
                mix = alpha + (target - alpha) * opacity;
                paint(lowerDx, upperDx);
            });
            owner.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) { if (clock == a) finish(); }
            });
            owner.start();
        }

        private void paint(float lowerDx, float upperDx) {
            lower.setTranslationX(-lowerDx * position);
            lower.setAlpha(1f);
            upper.setTranslationX(upperDx * (1f - position));
            upper.setAlpha(mix);
        }

        private void cancelClock() {
            if (clock == null) return;
            clock.removeAllUpdateListeners(); clock.removeAllListeners(); clock.cancel(); clock = null;
        }

        public void finish() { settle(false); }

        private void settle(boolean detaching) {
            cancelClock();
            if (host == null) return;
            Runnable done = completion;
            completion = null; permit = null;
            host.removeOnAttachStateChangeListener(this);
            if (host.getViewTreeObserver().isAlive()) host.getViewTreeObserver().removeOnPreDrawListener(this);
            lower.setVisibility(opening ? View.INVISIBLE : View.VISIBLE);
            upper.setVisibility(opening ? View.VISIBLE : View.INVISIBLE);
            reset(lower); reset(upper);
            host = null; lower = upper = null;
            if (done != null) {
                if (detaching) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
                else done.run();
            }
        }

        @Override public boolean onPreDraw() {
            FrameLayout owner = host;
            if (owner != null && permit != null && !permit.getAsBoolean() && host == owner) finish();
            return true;
        }
        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { if (host == v) settle(true); }
    }

    private static void reset(View v) {
        v.setTranslationX(0f);
        v.setAlpha(1f);
    }

    public static boolean enabled() {
        return SharedConfig.animationsEnabled() && AndroidUtilities.getAnimatorDurationScale() > 0f
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    public static void beginControlResize(ViewGroup host, View control) {
        android.transition.TransitionManager.endTransitions(host);
        if (!host.isLaidOut() || !host.isAttachedToWindow() || !enabled()) return;
        final boolean material = AppConfig.isMaterialAnimationEnabled();
        final boolean spring = !material && AppConfig.isSpringAnimationEnabled();
        android.transition.ChangeBounds resize = new android.transition.ChangeBounds();
        resize.addTarget(control);
        resize.setDuration(material ? MaterialSharedAxisMotion.DURATION_MS : spring ? SPRING_MS : 150);
        resize.setInterpolator(material ? MaterialSharedAxisMotion::position : spring ? ContentPageMotion::response : CLASSIC);
        android.transition.TransitionManager.beginDelayedTransition(host, resize);
    }

    @Override public void onViewAttachedToWindow(View v) {}
    @Override public void onViewDetachedFromWindow(View v) {
        if (v != current) return;
        View inert = shield;
        shield = null;
        if (inert != null && inert.getParent() instanceof FrameLayout) {
            FrameLayout parent = (FrameLayout) inert.getParent();
            inert.setVisibility(View.GONE);
            inert.setClickable(false);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (inert.getParent() == parent) parent.removeView(inert);
            });
        }
        finish();
    }
}
