/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.SparseIntArray;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.view.GestureDetectorCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.ui.ActionBar.ActionBarMenuSlider;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;

public class PopupSwipeBackLayout extends FrameLayout {
    private final static int DURATION = 300;

    SparseIntArray overrideHeightIndex = new SparseIntArray();
    public float transitionProgress;
    private float toProgress = -1;
    private GestureDetectorCompat detector;
    private View touchTarget;
    private boolean isProcessingSwipe;
    private boolean isAnimationInProgress;
    private boolean isSwipeDisallowed;
    private Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint foregroundPaint = new Paint();
    private int foregroundColor = 0;
    private boolean drawForegroundBackground = true;
    private boolean drawBackgroundTransitionOverlay = true;

    private Path mPath = new Path();
    private RectF mRect = new RectF();

    private ArrayList<OnSwipeBackProgressListener> onSwipeBackProgressListeners = new ArrayList<>();
    private boolean isSwipeBackDisallowed;

    private float overrideForegroundHeight;
    private ValueAnimator foregroundAnimator;

    private ValueAnimator pageAnimator;
    private int transitionGeneration;
    private int currentForegroundIndex = -1;
    private AnimationNotificationsLocker notificationsLocker;
    Theme.ResourcesProvider resourcesProvider;

    private int lastHeightReported = -1;
    private IntCallback onHeightUpdateListener;

    private Rect hitRect = new Rect();

    public PopupSwipeBackLayout(@NonNull Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        detector = new GestureDetectorCompat(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (!isProcessingSwipe && !isSwipeDisallowed) {
                    if (!isSwipeBackDisallowed && transitionProgress == 1 && distanceX <= -touchSlop
                            && Math.abs(distanceX) >= Math.abs(distanceY * 1.5f)
                            && touchTarget != null && touchTarget != PopupSwipeBackLayout.this
                            && !isDisallowedView(e2, touchTarget)) {
                        isProcessingSwipe = true;
                        cancelTouchTarget(e2);
                    } else isSwipeDisallowed = true;
                }

                if (isProcessingSwipe) {
                    toProgress = -1;
                    transitionProgress = 1f - Math.max(0, Math.min(1, (e2.getX() - e1.getX()) / getWidth()));
                    invalidateTransforms();
                }

                return isProcessingSwipe;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (isAnimationInProgress || isSwipeDisallowed)
                    return false;

                if (velocityX >= 600) {
                    clearFlags();
                    animateToState(0, velocityX / 6000f);
                }
                return false;
            }
        });
        overlayPaint.setColor(Color.BLACK);
    }

    public void setSwipeBackDisallowed(boolean swipeBackDisallowed) {
        isSwipeBackDisallowed = swipeBackDisallowed;
    }

    public void addOnSwipeBackProgressListener(OnSwipeBackProgressListener onSwipeBackProgressListener) {
        onSwipeBackProgressListeners.add(onSwipeBackProgressListener);
    }

    public void removeOnSwipeBackProgressListener(OnSwipeBackProgressListener listener) {
        onSwipeBackProgressListeners.remove(listener);
    }

    private boolean foregroundOnGlass;

    public void setForegroundOnGlass(boolean onGlass) {
        if (foregroundOnGlass != onGlass) {
            foregroundOnGlass = onGlass;
            invalidate();
        }
    }
    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        int i = indexOfChild(child);
        if (foregroundOnGlass) {
            final float alpha = i == 0 ? 1f - Math.min(1f, transitionProgress * 2f) : Math.max(0f, transitionProgress * 2f - 1f);
            if (alpha <= 0) {
                return false;
            }
            if (alpha >= 1) {
                return super.drawChild(canvas, child, drawingTime);
            }
            final int s = canvas.saveLayerAlpha(child.getX(), child.getY(), child.getX() + child.getWidth(), child.getY() + child.getHeight(), (int) (0xFF * alpha));
            final boolean b = super.drawChild(canvas, child, drawingTime);
            canvas.restoreToCount(s);
            return b;
        }
        int s = canvas.save();
        if (i == 0 && !drawForegroundBackground
                && currentForegroundIndex > 0
                && currentForegroundIndex < getChildCount()
                && transitionProgress > 0f) {

            View foregroundView = getChildAt(currentForegroundIndex);
            float foregroundEdge = Math.max(0f,
                    Math.min(getWidth(), foregroundView.getX()));
            canvas.clipRect(0f, 0f, foregroundEdge, getHeight());
        }
        if (i != 0 && drawForegroundBackground) {
            if (foregroundColor == 0) {
                foregroundPaint.setColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider));
            } else {
                foregroundPaint.setColor(foregroundColor);
            }
            canvas.drawRect(child.getX(), 0, child.getX() + child.getMeasuredWidth(), getMeasuredHeight(), foregroundPaint);
        }
        boolean b = super.drawChild(canvas, child, drawingTime);
        if (i == 0 && drawBackgroundTransitionOverlay) {
            overlayPaint.setAlpha((int) (transitionProgress * 0x40));
            canvas.drawRect(0, 0, getWidth(), getHeight(), overlayPaint);
        }
        canvas.restoreToCount(s);
        return b;
    }

    public void invalidateTransforms() {
        invalidateTransforms(true);
    }

    float lastToProgress;
    float lastTransitionProgress;

    public void invalidateTransforms(boolean applyBackScaleY) {
        if (lastToProgress != toProgress || lastTransitionProgress != transitionProgress) {
            if (!onSwipeBackProgressListeners.isEmpty()) {
                for (int i = 0; i < onSwipeBackProgressListeners.size(); i++) {
                    onSwipeBackProgressListeners.get(i).onSwipeBackProgress(this, toProgress, transitionProgress);
                }
            }
            lastToProgress = toProgress;
            lastTransitionProgress = transitionProgress;
        }

        View backgroundView = getChildAt(0);
        if (backgroundView == null) {
            invalidate();
            return;
        }
        View foregroundView = null;
        if (currentForegroundIndex >= 0 && currentForegroundIndex < getChildCount()) {
            foregroundView = getChildAt(currentForegroundIndex);
        }
        backgroundView.setTranslationX(-transitionProgress * getWidth() * 0.5f);
        float bSc = 0.95f + (1f - transitionProgress) * 0.05f;
        backgroundView.setScaleX(bSc);
        backgroundView.setScaleY(bSc);
        if (foregroundView != null) {
            foregroundView.setTranslationX((1f - transitionProgress) * getWidth());
        }
        invalidateVisibility();

        float fW = backgroundView.getMeasuredWidth(), fH = backgroundView.getMeasuredHeight();
        float tW = 0;
        float tH = 0;
        if (foregroundView != null) {
            tW = foregroundView.getMeasuredWidth();
            tH = overrideForegroundHeight != 0 ? overrideForegroundHeight : foregroundView.getMeasuredHeight();
        }
        if (backgroundView.getMeasuredWidth() == 0 || backgroundView.getMeasuredHeight() == 0) {
            return;
        }

        if (!(getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout)) {
            invalidate();
            return;
        }
        ActionBarPopupWindow.ActionBarPopupWindowLayout p = (ActionBarPopupWindow.ActionBarPopupWindowLayout) getParent();
        if (p.getMeasuredWidth() == 0 || p.getMeasuredHeight() == 0) {
            invalidate();
            return;
        }
        float w = fW + (tW - fW) * transitionProgress;
        float h = fH + (tH - fH) * transitionProgress;
        w += p.getPaddingLeft() + p.getPaddingRight();
        h += p.getPaddingTop() + p.getPaddingBottom();
        p.updateAnimation = false;
        p.setBackScaleX(w / p.getMeasuredWidth());
        if (applyBackScaleY) {
            p.setBackScaleY(Math.min(1, h / p.getMeasuredHeight()));
        }
        p.updateAnimation = true;

        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            ch.setPivotX(0);
            ch.setPivotY(0);
        }

        invalidate();
    }

    public boolean isForegroundOpen() {
        return transitionProgress > 0;
    }

    private View currentTouchTarget() {
        if (currentForegroundIndex < 0 || currentForegroundIndex >= getChildCount()) {
            return this;
        }
        return getChildAt(transitionProgress > 0.5f ? currentForegroundIndex : 0);
    }

    private void cancelTouchTarget(MotionEvent source) {
        final View target = touchTarget;
        touchTarget = null;
        if (target == null) {
            return;
        }
        MotionEvent cancel = source == null ? MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0, 0, 0) : MotionEvent.obtain(source);
        try {
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            if (target == this) {
                super.dispatchTouchEvent(cancel);
            } else {
                target.dispatchTouchEvent(cancel);
            }
        } finally {
            cancel.recycle();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        final int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelTouchTarget(ev);
            clearFlags();
            if (isAnimationInProgress) {
                return true;
            }
            if (!mRect.contains(ev.getX(), ev.getY())) {
                callOnClick();
                return true;
            }
            touchTarget = currentTouchTarget();
        } else if (touchTarget == null && !isProcessingSwipe) {
            return true;
        }

        if (isAnimationInProgress || touchTarget != null && touchTarget != currentTouchTarget()) {
            cancelTouchTarget(ev);
            clearFlags();
            return true;
        }
        if (processTouchEvent(ev) || touchTarget == null) {
            return true;
        }
        final View target = touchTarget;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touchTarget = null;
        }
        if (target == this) {
            return super.dispatchTouchEvent(ev);
        }
        boolean handled = target.dispatchTouchEvent(ev);
        return handled || action == MotionEvent.ACTION_DOWN || onTouchEvent(ev);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        invalidateTransforms();
    }

    private boolean processTouchEvent(MotionEvent ev) {
        int act = ev.getAction() & MotionEvent.ACTION_MASK;
        if (!detector.onTouchEvent(ev)) {
            switch (act) {
                case MotionEvent.ACTION_DOWN:
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    if (isProcessingSwipe) {
                        clearFlags();
                        animateToState(transitionProgress >= 0.5f ? 1 : 0, 0);
                    } else if (isSwipeDisallowed) {
                        clearFlags();
                    }
                    return false;
            }
        }
        return isProcessingSwipe;
    }

    private void animateToState(float f, float flingVal) {
        ValueAnimator val = ValueAnimator.ofFloat(transitionProgress, f).setDuration((long) (DURATION * Math.max(0.5f, Math.abs(transitionProgress - f) - Math.min(0.2f, flingVal))));
        val.setInterpolator(CubicBezierInterpolator.DEFAULT);
        final int generation = ++transitionGeneration;
        final AnimationNotificationsLocker locker = new AnimationNotificationsLocker();
        val.addUpdateListener(animation -> {
            if (pageAnimator != animation) return;
            transitionProgress = (float) animation.getAnimatedValue();
            invalidateTransforms();
        });
        val.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                if (pageAnimator != animation) return;
                isAnimationInProgress = true;
                toProgress = f;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (pageAnimator != animation) return;
                pageAnimator = null;
                notificationsLocker = null;
                transitionProgress = f;
                if (f <= 0) {
                    currentForegroundIndex = -1;
                }
                isAnimationInProgress = foregroundAnimator != null;
                invalidateTransforms();
                locker.unlock();

                if (transitionGeneration == generation && onForegroundOpen != null && Math.abs(f - 1f) < .01f) {
                    onForegroundOpen.run();
                }
            }
        });
        pageAnimator = val;
        notificationsLocker = locker;
        isAnimationInProgress = true;
        toProgress = f;
        locker.lock();
        if (pageAnimator == val) val.start();
    }

    private Runnable onForegroundOpen;
    public void setOnForegroundOpenFinished(Runnable listener) {
        onForegroundOpen = listener;
    }

    private void clearFlags() {
        isProcessingSwipe = false;
        isSwipeDisallowed = false;
    }

    public void openForeground(int viewIndex) {
        if (isAnimationInProgress) {
            return;
        }
        currentForegroundIndex = viewIndex;
        overrideForegroundHeight = overrideHeightIndex.get(viewIndex);
        animateToState(1, 0);
    }

    public void closeForeground() {
        closeForeground(true);
    }

    public void closeForeground(boolean animated) {
        if (!animated) {
            cancelTouchTarget(null);
            ++transitionGeneration;
            final ValueAnimator page = pageAnimator;
            pageAnimator = null;
            final AnimationNotificationsLocker locker = notificationsLocker;
            notificationsLocker = null;
            if (page != null) {
                page.removeAllUpdateListeners();
                page.removeAllListeners();
                page.cancel();
            }
            cancelForegroundAnimator();
            currentForegroundIndex = -1;
            toProgress = -1;
            transitionProgress = 0;
            overrideForegroundHeight = 0;
            isAnimationInProgress = false;
            clearFlags();
            lastHeightReported = -1;
            invalidateTransforms();
            if (locker != null) locker.unlock();
            return;
        }
        if (isAnimationInProgress) return;
            animateToState(0, 0);
        }
    @Override
    protected void onDetachedFromWindow() {
        closeForeground(false);
        super.onDetachedFromWindow();
    }

    public boolean stickToRight;
    public void setStickToRight(boolean right) {
        stickToRight = right;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            boolean shownFromBottom = ch.getLayoutParams() instanceof FrameLayout.LayoutParams && ((LayoutParams) ch.getLayoutParams()).gravity == Gravity.BOTTOM;
            if (shownFromBottom) {
                if (stickToRight) {
                    ch.layout((right - left) - ch.getMeasuredWidth(), bottom - top - ch.getMeasuredHeight(), right - left, bottom - top);
                } else {
                    ch.layout(0, bottom - top - ch.getMeasuredHeight(), ch.getMeasuredWidth(), bottom - top);
                }
            } else {
                if (stickToRight) {
                    ch.layout((right - left) - ch.getMeasuredWidth(), 0, right - left, ch.getMeasuredHeight());
                } else {
                    ch.layout(0, 0, ch.getMeasuredWidth(), ch.getMeasuredHeight());
                }
            }
        }
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        super.addView(child, index, params);
        invalidateTransforms();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (getChildCount() == 0) {
            return;
        }
        View backgroundView = getChildAt(0);
        float fY = backgroundView.getTop(), fW = backgroundView.getMeasuredWidth(), fH = backgroundView.getMeasuredHeight();
        float y, w, h;
        if (currentForegroundIndex == -1 || currentForegroundIndex >= getChildCount()) {
            y = fY;
            w = fW;
            h = fH;
        } else {
            View foregroundView = getChildAt(currentForegroundIndex);
            float tY = foregroundView.getTop();
            float tW = foregroundView.getMeasuredWidth();
            float tH = overrideForegroundHeight != 0 ? overrideForegroundHeight : foregroundView.getMeasuredHeight();
            if (backgroundView.getMeasuredWidth() == 0 || backgroundView.getMeasuredHeight() == 0 || foregroundView.getMeasuredWidth() == 0 || foregroundView.getMeasuredHeight() == 0) {
                y = fY;
                w = fW;
                h = fH;
            } else {
                y = AndroidUtilities.lerp(fY, tY, transitionProgress);
                w = AndroidUtilities.lerp(fW, tW, transitionProgress);
                h = AndroidUtilities.lerp(fH, tH, transitionProgress);
            }
        }

        int s = canvas.save();
        mPath.rewind();
        int rad = AndroidUtilities.dp(12);
        if (stickToRight) {
            mRect.set(getWidth() - w, y, getWidth(), y + h);
        } else {
            mRect.set(0, y, w, y + h);
        }
        mPath.addRoundRect(mRect, rad, rad, Path.Direction.CW);
        canvas.clipPath(mPath);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(s);

        if (onHeightUpdateListener != null && lastHeightReported != mRect.height()) {
            onHeightUpdateListener.run(lastHeightReported = (int) mRect.height());
        }
    }

    public interface IntCallback {
        public void run(int height);
    }

    public void setOnHeightUpdateListener(IntCallback onHeightUpdateListener) {
        this.onHeightUpdateListener = onHeightUpdateListener;
    }

    private boolean isDisallowedView(MotionEvent e, View v) {
        v.getHitRect(hitRect);
        if (hitRect.contains((int) e.getX(), (int) e.getY()) && (v.canScrollHorizontally(-1) || v instanceof ActionBarMenuSlider))
            return true;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++)
                if (isDisallowedView(e, vg.getChildAt(i)))
                    return true;
        }

        return false;
    }

    private void invalidateVisibility() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);

            if (i == 0) {
                if (transitionProgress == 1 && child.getVisibility() != INVISIBLE)
                    child.setVisibility(INVISIBLE);
                if (transitionProgress != 1 && child.getVisibility() != VISIBLE)
                    child.setVisibility(VISIBLE);
            } else if (i == currentForegroundIndex) {
                if (transitionProgress == 0 && child.getVisibility() != INVISIBLE)
                    child.setVisibility(INVISIBLE);
                if (transitionProgress != 0 && child.getVisibility() != VISIBLE)
                    child.setVisibility(VISIBLE);
            } else {
                child.setVisibility(INVISIBLE);
            }
        }
    }

    public void setNewForegroundHeight(int index, int height, boolean animated) {
        overrideHeightIndex.put(index, height);
        if (index != currentForegroundIndex) {
            return;
        }
        if (currentForegroundIndex < 0 || currentForegroundIndex >= getChildCount()) {
            return;
        }
        cancelForegroundAnimator();
        if (animated) {
            View fg = getChildAt(currentForegroundIndex);
            float fromH = overrideForegroundHeight != 0 ? overrideForegroundHeight : fg.getMeasuredHeight();
            float toH = height;

            ValueAnimator animator = ValueAnimator.ofFloat(fromH, toH).setDuration(240);
            animator.setInterpolator(Easings.easeInOutQuad);
            animator.addUpdateListener(animation -> {
                if (foregroundAnimator != animation) return;
                overrideForegroundHeight = (float) animation.getAnimatedValue();
                invalidateTransforms();
            });
            isAnimationInProgress = true;
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (foregroundAnimator != animation) return;
                    foregroundAnimator = null;
                    isAnimationInProgress = pageAnimator != null;
                }
            });
            foregroundAnimator = animator;
            animator.start();
        } else {
            overrideForegroundHeight = height;
            invalidateTransforms();
        }
    }

    private void cancelForegroundAnimator() {
        final ValueAnimator animator = foregroundAnimator;
        foregroundAnimator = null;
        if (animator != null) {
            animator.removeAllUpdateListeners();
            animator.removeAllListeners();
            animator.cancel();
        }
        isAnimationInProgress = pageAnimator != null;
    }

    public void setForegroundColor(int color) {
        foregroundColor = color;
    }

    public void setDrawForegroundBackground(boolean draw) {
        if (drawForegroundBackground == draw) {
            return;
        }
        drawForegroundBackground = draw;
        invalidate();
    }

    public void setDrawBackgroundTransitionOverlay(boolean draw) {
        if (drawBackgroundTransitionOverlay == draw) {
            return;
        }
        drawBackgroundTransitionOverlay = draw;
        invalidate();
    }

    public interface OnSwipeBackProgressListener {
        void onSwipeBackProgress(PopupSwipeBackLayout layout, float toProgress, float progress);
    }
}
