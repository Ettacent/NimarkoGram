/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.Utilities.swapItems;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.Layout;
import android.text.TextPaint;

import app.nimarkogram.messenger.utils.ui.SystemTextPaint;
import android.text.TextUtils;
import android.transition.TransitionManager;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Stories.recorder.HintView2;

import java.util.ArrayList;

public class ViewPagerFixed extends FrameLayout {

    private Theme.ResourcesProvider resourcesProvider;
    public int currentPosition;
    public float currentProgress = 1f;
    protected int nextPosition;
    protected View[] viewPages;
    private int[] viewTypes;
    private int[] pageIds;

    protected SparseArray<View> viewsByType = new SparseArray<>();

    private int startedTrackingPointerId;
    private int startedTrackingX;
    private int startedTrackingY;
    private VelocityTracker velocityTracker;

    private AnimatorSet tabsAnimation;
    private boolean tabsAnimationInProgress;
    private boolean animatingForward;
    private float additionalOffset;
    private boolean backAnimation;
    private int maximumVelocity;
    private boolean startedTracking;
    private boolean maybeStartTracking;
    private static final Interpolator interpolator = t -> {
        --t;
        return t * t * t * t * t + 1.0F;
    };

    AnimationNotificationsLocker notificationsLocker = new AnimationNotificationsLocker();

    private final float touchSlop;

    public Adapter adapter;
    TabsView tabsView;

    ValueAnimator.AnimatorUpdateListener updateTabProgress = new ValueAnimator.AnimatorUpdateListener() {
        @Override
        public void onAnimationUpdate(ValueAnimator valueAnimator) {
            if (tabsAnimationInProgress) {
                float scrollProgress = Math.abs(viewPages[0].getTranslationX()) / (float) viewPages[0].getMeasuredWidth();
                currentProgress = 1f - scrollProgress;
                if (tabsView != null) {
                    tabsView.selectTab(nextPosition, currentPosition, currentProgress);
                }
            }
            onTabAnimationUpdateInternal(false);
        }
    };
    private Rect rect = new Rect();
    private boolean allowDisallowInterceptTouch = true;

    private final ArrayList<OnTabAnimationUpdateListener> onTabAnimationUpdateListeners = new ArrayList<>();
    private final ArrayList<OnScrollListener> onScrollListeners = new ArrayList<>();

    public void addOnTabAnimationUpdateListener(OnTabAnimationUpdateListener listener) {
        onTabAnimationUpdateListeners.add(listener);
    }

    protected final void onTabAnimationUpdateInternal(boolean manual) {
        for (OnTabAnimationUpdateListener onTabAnimationUpdateListener : onTabAnimationUpdateListeners) {
            onTabAnimationUpdateListener.onTabAnimationUpdate(manual);
        }

        onTabAnimationUpdate(manual);
        if (canReverseManualScroll() && (manualScrolling != null || tabsAnimationInProgress)
                && (!SharedConfig.animationsEnabled() || Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) {
            Animator owner = manualScrolling != null ? manualScrolling : tabsAnimation;
            if (owner != null) post(() -> {
                if (owner == manualScrolling || owner == tabsAnimation) owner.end();
            });
        }
    }

    public interface OnTabAnimationUpdateListener {
        void onTabAnimationUpdate(boolean manual);
    }

    public interface OnScrollListener {
        void onScrolled(int dx);
    }

    public void addOnScrollListener(@NonNull OnScrollListener listener) {
        if (!onScrollListeners.contains(listener)) {
            onScrollListeners.add(listener);
        }
    }

    public void removeOnScrollListener(@NonNull OnScrollListener listener) {
        onScrollListeners.remove(listener);
    }

    public void onTabAnimationUpdate(boolean manual) {

    }

    public float getPositionVisibility(int position) {
        if (getMeasuredWidth() == 0) {
            return MathUtils.clamp(1 - Math.abs(getCurrentPosition() - position), 0, 1);
        } else {
            return MathUtils.clamp(1f - Math.abs(getPositionAnimated() - position), 0, 1);
        }
    }

    public float getPositionAnimated() {
        float position = 0;
        if (viewPages[0] != null && viewPages[0].getVisibility() == View.VISIBLE) {
            final float t = Utilities.clamp(1f - Math.abs(viewPages[0].getTranslationX() / getAvailableTranslationX()), 1, 0);
            position += currentPosition * t;
        }
        if (viewPages[1] != null && viewPages[1].getVisibility() == View.VISIBLE) {
            final float t = Utilities.clamp(1f - Math.abs(viewPages[1].getTranslationX() / getAvailableTranslationX()), 1, 0);
            position += nextPosition * t;
        }
        return position;
    }

    public float getCurrentPositionAlpha() {
        if (viewPages[0] != null && viewPages[0].getVisibility() == View.VISIBLE) {
            return Utilities.clamp(1f - Math.abs(viewPages[0].getTranslationX() / getAvailableTranslationX()), 1, 0);
        }
        return 0;
    }
    public int getNextPosition() {
        return nextPosition;
    }
    public boolean isPositionBound(int position) {
        return position == currentPosition || viewPages[1] != null && position == nextPosition;
    }
    public float getNextPositionAlpha() {
        if (viewPages[1] != null && viewPages[1].getVisibility() == View.VISIBLE) {
            return Utilities.clamp(1f - Math.abs(viewPages[1].getTranslationX() / getAvailableTranslationX()), 1, 0);
        }
        return 0;
    }

    protected float getAvailableTranslationX() {
        return (float) AndroidUtilities.displaySize.x;
    }

    protected boolean canScroll(MotionEvent e) {
        return true;
    }

    protected boolean canScrollForward(MotionEvent e) {
        return canScroll(e);
    }

    protected boolean canScrollBackward(MotionEvent e) {
        return true;
    }

    protected void onScrollEnd() {}

    public ViewPagerFixed(@NonNull Context context) {
        this(context, null);
    }

    public ViewPagerFixed(@NonNull Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        touchSlop = AndroidUtilities.getPixelsInCM(0.3f, true);
        maximumVelocity = ViewConfiguration.get(context).getScaledMaximumFlingVelocity();

        viewTypes = new int[2];
        viewPages = new View[2];
        setClipChildren(true);
    }

    public void setAdapter(Adapter adapter) {
        this.adapter = adapter;
        viewTypes[0] = adapter.getItemViewType(currentPosition);
        viewPages[0] = adapter.createView(viewTypes[0]);
        if (viewPages[0] == null && currentPosition != 0) {
            currentPosition = 0;
            viewTypes[0] = adapter.getItemViewType(currentPosition);
            viewPages[0] = adapter.createView(viewTypes[0]);
        }
        adapter.bindView(viewPages[0], currentPosition, viewTypes[0]);
        addView(viewPages[0]);
        viewPages[0].setVisibility(View.VISIBLE);
        fillTabs(false);
    }

    protected void onTabPageSelected(int position, boolean forward) {
        onTabPageSelected(position);
    }

    protected void onTabPageSelected(int position) {

    }

    protected int tabMarginDp() {
        return 16;
    }

    public boolean isManualScrolling() {
        return manualScrolling != null && manualScrolling.isRunning();
    }

    public boolean isPageTransitionRunning() {
        return startedTracking || tabsAnimationInProgress || isManualScrolling();
    }

    protected boolean canReverseManualScroll() { return false; }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!canReverseManualScroll() || oldw <= 0 || w == oldw || viewPages[1] == null) return;
        float oldTx = viewPages[0].getTranslationX();
        int tx = Math.round(oldTx * w / oldw);
        if (startedTracking) additionalOffset += tx - oldTx;
        setTranslationX(viewPages[0], tx);
        setTranslationX(viewPages[1], tx + (animatingForward ? w : -w));
        onTabAnimationUpdateInternal(manualScrolling != null);
    }

    private boolean returningToCurrent;
    private ValueAnimator manualScrolling;
    private MotionEvent manualScrollDown;

    public boolean scrollToPosition(int page) {
        return scrollToPosition(page, null);
    }
    public boolean scrollToPosition(int page, Boolean forwardOverride) {
        if (startedTracking && canReverseManualScroll()) return false;
        if (adjacentGesture != null && tabsAnimationInProgress && tabsAnimation != null) {
            tabsAnimation.end();
        }
        if (canReverseManualScroll() && tabsAnimationInProgress && tabsAnimation != null && viewPages[1] != null
                && (page == currentPosition || page == nextPosition)) {
            boolean back = page == currentPosition;
            if (back == backAnimation) return false;
            float from = Math.abs(viewPages[0].getTranslationX()) / Math.max(1, getWidth());
            tabsAnimation.removeAllListeners();
            tabsAnimation.cancel();
            tabsAnimation = null;
            tabsAnimationInProgress = false;
            maybeStartTracking = false;
            startManualScroll(from, back);
            return true;
        }
        if (manualScrolling != null && canReverseManualScroll() && viewPages[1] != null
                && (page == currentPosition || page == nextPosition)) {
            boolean back = page == currentPosition;
            if (back == returningToCurrent) return false;
            returningToCurrent = back;
            float from = (float) manualScrolling.getAnimatedValue();
            manualScrolling.setFloatValues(from, back ? 0f : 1f);
            manualScrolling.setCurrentPlayTime(0);
            if (!ContentPageMotion.enabled() || Math.abs(viewPages[back ? 0 : 1].getTranslationX()) < 1f) {
                manualScrolling.end();
            }
            return true;
        }
        if (page == currentPosition || (manualScrolling != null && nextPosition == page)) {
            return false;
        }
        if (manualScrolling != null) {
            manualScrolling.cancel();
            manualScrolling = null;
        }

        boolean forward = forwardOverride != null ? forwardOverride : (currentPosition < page);
        animatingForward = forward;
        nextPosition = page;
        updateViewForIndex(1);

        onTabPageSelected(page, forward);
        final int tX = viewPages[0] != null ? viewPages[0].getMeasuredWidth() : 0;
        if (forward) {
            setTranslationX(viewPages[1], tX);
        } else {
            setTranslationX(viewPages[1], -tX);
        }

        startManualScroll(0f, false);
        return true;
    }

    private void startManualScroll(float progressFrom, boolean back) {
        returningToCurrent = back;
        manualScrolling = ValueAnimator.ofFloat(progressFrom, back ? 0f : 1f);
        manualScrolling.addUpdateListener(anm -> {
            float progress = (float) anm.getAnimatedValue();
            if (viewPages[1] == null) {
                return;
            }
            if (animatingForward) {
                setTranslationX(viewPages[1], viewPages[0].getMeasuredWidth() * (1f - progress));
                setTranslationX(viewPages[0], -viewPages[0].getMeasuredWidth() * progress);
            } else {
                setTranslationX(viewPages[1], -viewPages[0].getMeasuredWidth() * (1f - progress));
                setTranslationX(viewPages[0], viewPages[0].getMeasuredWidth() * progress);
            }
            currentProgress = progress;
            onTabAnimationUpdateInternal(true);
            if (tabsView != null) {
                tabsView.listView.invalidate();
                tabsView.listView.invalidateViews();
                tabsView.invalidate();
            }
        });
        manualScrolling.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (viewPages[1] != null) {
                    if (!returningToCurrent) swapViews();
                    viewsByType.put(viewTypes[1], viewPages[1]);
                    removeView(viewPages[1]);
                    setTranslationX(viewPages[0], 0);
                    viewPages[1] = null;
                }
                manualScrolling = null;
                clearManualScrollTouch();
                onTabAnimationUpdateInternal(true);
                if (tabsView != null) {
                    tabsView.listView.invalidate();
                    tabsView.listView.invalidateViews();
                    tabsView.invalidate();
                }
                onScrollEnd();
                notificationsLocker.unlock();
            }
        });
        manualScrolling.setDuration(getManualScrollDuration());
        manualScrolling.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        final ValueAnimator animation = manualScrolling;
        animation.start();
        if ((canGrabManualScroll() || canReverseManualScroll()) && !ContentPageMotion.enabled() && animation.isStarted()) animation.end();
    }

    protected long getManualScrollDuration() {
        return 540;
    }

    protected boolean canGrabManualScroll() {
        return false;
    }

    private void clearManualScrollTouch() {
        if (manualScrollDown == null) return;
        manualScrollDown.recycle();
        manualScrollDown = null;
    }

    private boolean interceptManualScroll(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            clearManualScrollTouch();
            if (Math.abs(viewPages[returningToCurrent ? 0 : 1].getTranslationX()) < 1f) {
                manualScrolling.end();
            } else {
                manualScrollDown = MotionEvent.obtainNoHistory(event);
            }
        } else if (manualScrollDown != null && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            final float x = event.getX() - manualScrollDown.getX(), y = event.getY() - manualScrollDown.getY();
            if (Math.abs(y) >= touchSlop && Math.abs(y) >= Math.abs(x)) {
                clearManualScrollTouch();
                return false;
            }
            if (Math.abs(x) >= touchSlop && Math.abs(x) > Math.abs(y)) {
                ValueAnimator previous = manualScrolling;
                manualScrolling = null;
                previous.removeAllUpdateListeners();
                previous.removeAllListeners();
                previous.cancel();
                if (velocityTracker != null) velocityTracker.recycle();
                velocityTracker = VelocityTracker.obtain();
                addAdjacentGestureMovement(velocityTracker, manualScrollDown);
                captureSettlingPages(manualScrollDown);
                clearManualScrollTouch();
                onTouchEventInternal(event);
                return true;
            }
            if (action == MotionEvent.ACTION_UP) clearManualScrollTouch();
        } else if (action != MotionEvent.ACTION_MOVE) {
            clearManualScrollTouch();
        }
        return false;
    }

    public static final int SELECTOR_TYPE_BUBBLE_STYLE = -2;

    public TabsView createTabsView(boolean hasStableIds, int selectorType) {
        tabsView = new TabsView(getContext(), hasStableIds, selectorType, resourcesProvider) {
            @Override
            public void selectTab(int currentPosition, int nextPosition, float progress) {
                super.selectTab(currentPosition, nextPosition, progress);
                onTabPageSelected(progress <= 0.5f ? currentPosition : nextPosition, currentPosition < nextPosition);
            }
        };
        tabsView.tabMarginDp = tabMarginDp();
        tabsView.setDelegate(new TabsView.TabsViewDelegate() {
            @Override
            public void onPageSelected(int page, boolean forward) {
                animatingForward = forward;
                nextPosition = page;
                updateViewForIndex(1);

                onTabPageSelected(page, forward);
                int trasnlationX = viewPages[0] != null ? viewPages[0].getMeasuredWidth() : 0;
                if (viewPages[1] != null) {
                    if (forward) {
                        setTranslationX(viewPages[1], trasnlationX);
                    } else {
                        setTranslationX(viewPages[1], -trasnlationX);
                    }
                }
            }

            @Override
            public boolean needsTab(int page) {
                if (adapter == null) return true;
                return adapter.needsTab(page);
            }

            @Override
            public void onPageScrolled(float progress) {
                if (progress == 1f) {
                    if (viewPages[1] != null) {
                        swapViews();
                        viewsByType.put(viewTypes[1], viewPages[1]);
                        removeView(viewPages[1]);
                        setTranslationX(viewPages[0], 0);
                        viewPages[1] = null;
                    }
                    onTabScrollEnd(currentPosition);
                    return;
                }
                if (viewPages[1] == null) {
                    return;
                }
                if (animatingForward) {
                    setTranslationX(viewPages[1], viewPages[0].getMeasuredWidth() * (1f - progress));
                    setTranslationX(viewPages[0], -viewPages[0].getMeasuredWidth() * progress);
                } else {
                    setTranslationX(viewPages[1], -viewPages[0].getMeasuredWidth() * (1f - progress));
                    setTranslationX(viewPages[0], viewPages[0].getMeasuredWidth() * progress);
                }
                onTabAnimationUpdateInternal(false);
            }

            @Override
            public void onSamePageSelected() {

            }

            @Override
            public boolean canPerformActions() {
                return !tabsAnimationInProgress && !startedTracking;
            }

            @Override
            public void invalidateBlur() {
                ViewPagerFixed.this.invalidateBlur();
            }

            @Override
            public boolean canReorder(int position) {
                if (adapter == null) return false;
                return adapter.canReorder(position);
            }

            @Override
            public void applyReorder(ArrayList<Integer> ids) {
                if (adapter == null) return;
                adapter.applyReorder(ids);
            }
        });
        fillTabs(false);
        return tabsView;
    }

    protected ValueAnimator translateAnimator(View view, float toTx) {
        final int width = canReverseManualScroll() ? getWidth() : 0;
        ValueAnimator a = ValueAnimator.ofFloat(view.getTranslationX(), toTx);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(@NonNull ValueAnimator animation) {
                float tx = (float) animation.getAnimatedValue();
                setTranslationX(view, width > 0 && width != getWidth() ? tx * getWidth() / width : tx);
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            boolean canceled;

            @Override
            public void onAnimationCancel(Animator animation) {
                super.onAnimationCancel(animation);
                canceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!canceled) {
                    setTranslationX(view, width > 0 && width != getWidth() ? toTx * getWidth() / width : toTx);
                }
            }
        });
        return a;
    }

    protected void setTranslationX(View view, float tx) {
        final int translationX = Math.round(tx);
        final int previousTranslationX = Math.round(view.getTranslationX());
        view.setTranslationX(translationX);
        if (view == viewPages[0]) {
            final int dx = previousTranslationX - translationX;
            if (dx != 0) {
                for (int i = 0; i < onScrollListeners.size(); i++) {
                    onScrollListeners.get(i).onScrolled(dx);
                }
            }
        }
    }

    protected void invalidateBlur() {

    }

    public boolean isTouch() {
        return startedTracking;
    }

    public void resetTouch() {
        if (!startedTracking) {
            return;
        }
        maybeStartTracking = true;
        startedTracking = false;
        setTranslationX(viewPages[0], 0);
        if (viewPages[1] != null) {
            setTranslationX(viewPages[1], animatingForward ? viewPages[0].getMeasuredWidth() : -viewPages[0].getMeasuredWidth());
        }
        nextPosition = 0;
        currentProgress = 1f;
        if (tabsView != null) {
            tabsView.selectTab(nextPosition, currentPosition, currentProgress);
        }
        onTabAnimationUpdateInternal(false);
    }

    private void updateViewForIndex(int index) {
        int adapterPosition = index == 0 ? currentPosition : nextPosition;
        if (adapterPosition < 0 || adapterPosition >= adapter.getItemCount()) {
            return;
        }
        if (viewPages[index] == null) {
            viewTypes[index] = adapter.getItemViewType(adapterPosition);
            View v = viewsByType.get(viewTypes[index]);
            if (v == null) {
                v = adapter.createView(viewTypes[index]);
            } else {
                viewsByType.remove(viewTypes[index]);
            }
            if (v.getParent() != null) {
                ViewGroup parent = (ViewGroup) v.getParent();
                parent.removeView(v);
            }
            addView(v);
            v.setTranslationX(index == 0 ? 0 : getMeasuredWidth());
            viewPages[index] = v;
            adapter.bindView(viewPages[index], adapterPosition, viewTypes[index]);
            viewPages[index].setVisibility(View.VISIBLE);
        } else {
            if (viewTypes[index] == adapter.getItemViewType(adapterPosition)) {
                adapter.bindView(viewPages[index], adapterPosition, viewTypes[index]);
                viewPages[index].setVisibility(View.VISIBLE);
            } else {
                viewsByType.put(viewTypes[index], viewPages[index]);
                viewPages[index].setVisibility(View.GONE);
                removeView(viewPages[index]);
                viewTypes[index] = adapter.getItemViewType(adapterPosition);
                View v = viewsByType.get(viewTypes[index]);
                if (v == null) {
                    v = adapter.createView(viewTypes[index]);
                } else {
                    viewsByType.remove(viewTypes[index]);
                }
                v.setTranslationX(index == 0 ? 0 : getMeasuredWidth());
                addView(v);
                viewPages[index] = v;
                viewPages[index].setVisibility(View.VISIBLE);
                adapter.bindView(viewPages[index], adapterPosition, adapter.getItemViewType(adapterPosition));
            }
        }
    }

    protected void onBack() {

    }

    private float backProgress;
    protected boolean onBackProgress(float progress) {
        return false;
    }

    public void fillTabs(boolean animated) {
        if (adapter == null || tabsView == null) return;

        tabsView.removeTabs();
        for (int i = 0; i < adapter.getItemCount(); i++) {
            if (adapter.needsTab(i))
                tabsView.addTab(adapter.getItemId(i), adapter.getItemTitle(i));
        }
        addMoreTabs();
        if (animated) {
            TransitionManager.beginDelayedTransition(tabsView.listView, TransitionExt.createSimpleTransition());
        }
        tabsView.finishAddingTabs();
    }

    protected void addMoreTabs() {

    }

    public interface AdjacentGesture {
        default boolean limitToOnePage(MotionEvent down) { return false; }
        default boolean intercept(MotionEvent event) { return false; }
        default boolean touch(MotionEvent event) { return false; }
        default void childClaimed() {}
        default void reset() {}
        boolean acceptsPagerEdge(int position, boolean physicalForward, MotionEvent event);
        boolean enterFromPager(MotionEvent event, float overflowX, VelocityTracker history);
    }

    public static final class ReleaseDistance {
        private final int slop;
        private float anchor;
        private int direction;

        public ReleaseDistance(int slop) { this.slop = slop; }

        public void reset(float position) {
            anchor = position;
            direction = 0;
        }

        public void move(float position) {
            float step = position - anchor;
            if (Math.abs(step) >= slop) {
                direction = step > 0f ? 1 : -1;
                anchor = position;
            }
        }

        public float atUp(float rendered, float projected, float dx, float dy, float width) {
            if (!Float.isFinite(projected) || Math.abs(dy) > Math.abs(dx)) return rendered;
            float terminal = Math.max(0f, Math.min(width, projected));
            float tail = terminal - rendered;
            if (direction * tail < 0f && projected > 0f && Math.abs(tail) < width / 3f) return rendered;
            move(terminal);
            return terminal;
        }

        public float alignedVelocity(float velocity) {
            return direction * velocity < 0f ? 0f : velocity;
        }
    }

    private AdjacentGesture adjacentGesture;
    private boolean handleNextAdjacentIntercept;
    private boolean singlePageStroke;

    public boolean isSinglePageStroke() {
        return singlePageStroke;
    }
    private ReleaseDistance releaseDistance;

    public void continueAdjacentTouchFromChild() {
        handleNextAdjacentIntercept = adjacentGesture != null;
    }

    public void setAdjacentGesture(AdjacentGesture gesture) {
        if (adjacentGesture != null) adjacentGesture.reset();
        adjacentGesture = gesture;
        singlePageStroke = false;
        handleNextAdjacentIntercept = false;
        releaseDistance = gesture == null ? null : new ReleaseDistance(ViewConfiguration.get(getContext()).getScaledTouchSlop());
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (adjacentGesture == null && !canGrabManualScroll()) return super.dispatchTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            singlePageStroke = canReverseManualScroll() || adjacentGesture != null && adjacentGesture.limitToOnePage(event);
        }
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                singlePageStroke = false;
                clearManualScrollTouch();
                handleNextAdjacentIntercept = false;
                if (adjacentGesture != null) adjacentGesture.reset();
                if (adjacentGesture != null || sharesSwipeEdgesWithParent()) discardUnclaimedDrag();
            }
        }
    }

    public interface SwipeTargetResolver {
        int resolveSwipeTarget(int currentPosition, boolean physicalForward);
    }
    protected SwipeTargetResolver swipeTargetResolver;
    public void setSwipeTargetResolver(SwipeTargetResolver r) { this.swipeTargetResolver = r; }

    private int computeSwipeTarget(boolean forward) {
        if (swipeTargetResolver != null) {
            int t = swipeTargetResolver.resolveSwipeTarget(currentPosition, forward);
            if (t >= 0 && t != currentPosition) return t;
        }
        return currentPosition + (forward ? 1 : -1);
    }

    private boolean prepareForMoving(MotionEvent ev, boolean forward) {
        int target = computeSwipeTarget(forward);
        if ((target < 0 && !onBackProgress(backProgress = 0)) || target >= adapter.getItemCount() || manualScrolling != null) {
            return false;
        }
        if (!canScroll(ev)) {
            return false;
        }
        if (forward && !canScrollForward(ev)) {
            return false;
        }
        if (!forward && !canScrollBackward(ev)) {
            return false;
        }

        if (adapter != null && !adapter.canScrollTo(target)) {
            return false;
        }

        getParent().requestDisallowInterceptTouchEvent(true);
        maybeStartTracking = false;
        boolean keepOrigin = adjacentGesture != null && startedTracking;
        startedTracking = true;
        onStartTracking();
        if (!keepOrigin) startedTrackingX = (int) (ev.getX() + additionalOffset);
        if (tabsView != null) {
            tabsView.setEnabled(false);
        }

        notificationsLocker.lock();
        animatingForward = forward;
        if (releaseDistance != null) releaseDistance.reset(0f);
        nextPosition = target;
        updateViewForIndex(1);
        if (viewPages[1] != null) {
            if (forward) {
                setTranslationX(viewPages[1], viewPages[0].getMeasuredWidth());
            } else {
                setTranslationX(viewPages[1], -viewPages[0].getMeasuredWidth());
            }
        }
        onTabAnimationUpdateInternal(false);
        return true;
    }

    public void onStartTracking() {

    }

    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (tabsView != null && tabsView.isAnimatingIndicator()) {
            return false;
        }
        if (handleNextAdjacentIntercept) {
            handleNextAdjacentIntercept = false;
            if (adjacentGesture != null && ev.getActionMasked() != MotionEvent.ACTION_DOWN
                    && adjacentGesture.touch(ev)) return true;
        }
        if (adjacentGesture != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN
                && tabsAnimationInProgress && tabsAnimation != null && viewPages[1] != null) {
            View landingPage = viewPages[backAnimation ? 0 : 1];
            float remaining = Math.abs(landingPage.getTranslationX());
            float snap = Math.min(dp(12), getWidth() * .04f);
            if (remaining <= snap) tabsAnimation.end();
        }
        boolean settling = checkTabsAnimationInProgress();
        if (adjacentGesture != null && adjacentGesture.intercept(ev)) return true;
        if (settling) return true;
        if (manualScrolling != null && viewPages[1] != null && canGrabManualScroll()) {
            if (interceptManualScroll(ev)) return true;
            if (manualScrolling != null) return false;
        }
        if (adjacentGesture == null) onTouchEvent(ev);
        else onTouchEventInternal(ev);
        return startedTracking;
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
        if (disallowIntercept) clearManualScrollTouch();
        if (adjacentGesture != null && disallowIntercept) adjacentGesture.childClaimed();
        if (allowDisallowInterceptTouch && maybeStartTracking && !startedTracking) {
            onTouchEvent(null);
        }
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        handleNextAdjacentIntercept = false;
        if (ev != null && manualScrolling != null && viewPages[1] != null && canGrabManualScroll()) {
            if (ev.getActionMasked() != MotionEvent.ACTION_DOWN) interceptManualScroll(ev);
            return true;
        }
        if (adjacentGesture != null && ev != null && adjacentGesture.touch(ev)) return true;
        return onTouchEventInternal(ev);
    }

    public void discardUnclaimedDrag() {
        if (isPageTransitionRunning()) return;
        maybeStartTracking = false;
        additionalOffset = 0f;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    private void moveTrackedPages(int dx) {
        if ((adjacentGesture != null || singlePageStroke) && nextPosition >= 0) {
            int w = viewPages[0].getMeasuredWidth();
            if (singlePageStroke) {
                int bounded = animatingForward ? MathUtils.clamp(dx, -w, 0) : MathUtils.clamp(dx, 0, w);
                startedTrackingX += dx - bounded;
                dx = bounded;
            } else {
                dx = Math.max(-w, Math.min(w, dx));
            }
            if (releaseDistance != null) releaseDistance.move(animatingForward ? -dx : dx);
        }
        float scrollProgress = Math.abs(dx) / (float) viewPages[0].getMeasuredWidth();
        if (nextPosition == -1) {
            onBackProgress(backProgress = scrollProgress);
        } else {
            setTranslationX(viewPages[0], dx);
            if (viewPages[1] != null) {
                if (animatingForward) {
                    setTranslationX(viewPages[1], viewPages[0].getMeasuredWidth() + dx);
                } else {
                    setTranslationX(viewPages[1], dx - viewPages[0].getMeasuredWidth());
                }
            }
        }
        currentProgress = 1f - scrollProgress;
        if (tabsView != null) {
            tabsView.selectTab(nextPosition, currentPosition, currentProgress);
        }
        onTabAnimationUpdateInternal(false);
    }

    public boolean beginDragPastChild(MotionEvent event, float overflowX, VelocityTracker history) {
        if (adjacentGesture == null || adapter == null || viewPages[0] == null || history == null
                || overflowX == 0f || isPageTransitionRunning() || event.getPointerCount() != 1) return false;
        additionalOffset = 0f;
        if (!prepareForMoving(event, overflowX < 0)) return false;
        if (velocityTracker != null && velocityTracker != history) velocityTracker.recycle();
        velocityTracker = history;
        startedTrackingPointerId = event.getPointerId(0);
        startedTrackingX = Math.round(event.getX() - overflowX);
        startedTrackingY = (int) event.getY();
        int width = viewPages[0].getMeasuredWidth();
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            moveTrackedPages(0);
            onTouchEventInternal(event);
        } else {
            moveTrackedPages(Math.max(-width, Math.min(width, Math.round(overflowX))));
        }
        return true;
    }

    private boolean passDragIntoChild(MotionEvent event, int dx) {
        if (singlePageStroke || adjacentGesture == null || !startedTracking || nextPosition < 0 || viewPages[1] == null
                || event.getPointerCount() != 1) return false;
        int width = viewPages[0].getMeasuredWidth();
        if (width <= 0) return false;
        int signedWidth = animatingForward ? -width : width;
        boolean pastNext = animatingForward ? dx < -width : dx > width;
        boolean pastCurrent = animatingForward ? dx > 0 : dx < 0;
        if (!pastNext && !pastCurrent) return false;
        int page = pastNext ? nextPosition : currentPosition;
        int remainder = pastNext ? dx - signedWidth : dx;
        AdjacentGesture bridge = adjacentGesture;
        if (!bridge.acceptsPagerEdge(page, remainder < 0, event)) return false;

        setTranslationX(viewPages[0], pastNext ? signedWidth : 0);
        setTranslationX(viewPages[1], pastNext ? 0 : -signedWidth);
        currentProgress = pastNext ? 0f : 1f;
        if (pastNext) swapViews();
        View old = viewPages[1];
        viewsByType.put(viewTypes[1], old);
        removeView(old);
        old.setVisibility(View.GONE);
        viewPages[1] = null;
        nextPosition = -1;
        currentProgress = 1f;
        additionalOffset = 0f;
        startedTracking = maybeStartTracking = false;
        if (tabsView != null) {
            tabsView.setEnabled(true);
            tabsView.selectTab(currentPosition, currentPosition, 1f);
        }
        VelocityTracker history = velocityTracker;
        velocityTracker = null;
        onTabAnimationUpdateInternal(false);
        onScrollEnd();
        notificationsLocker.unlock();
        if ((adjacentGesture != bridge || currentPosition != page || !bridge.enterFromPager(event, remainder, history))
                && history != null) history.recycle();
        return true;
    }

    private void captureSettlingPages(MotionEvent event) {
        startedTracking = true;
        onStartTracking();
        startedTrackingPointerId = event.getPointerId(0);
        startedTrackingX = (int) event.getX();
        if (animatingForward) {
            if (startedTrackingX < viewPages[0].getMeasuredWidth() + viewPages[0].getTranslationX()) {
                additionalOffset = viewPages[0].getTranslationX();
            } else {
                swapViews();
                animatingForward = false;
                additionalOffset = viewPages[0].getTranslationX();
            }
        } else if (viewPages[1] != null) {
            if (startedTrackingX < viewPages[1].getMeasuredWidth() + viewPages[1].getTranslationX()) {
                swapViews();
                animatingForward = true;
                additionalOffset = viewPages[0].getTranslationX();
            } else {
                additionalOffset = viewPages[0].getTranslationX();
            }
        }
        if (releaseDistance != null) {
            startedTrackingY = (int) event.getY();
            releaseDistance.reset(animatingForward ? -additionalOffset : additionalOffset);
        }
    }

    public static void addAdjacentGestureMovement(VelocityTracker tracker, MotionEvent event) {
        final float dx = event.getRawX() - event.getX(), dy = event.getRawY() - event.getY();
        if (dx == 0f && dy == 0f) {
            tracker.addMovement(event);
        } else {
            MotionEvent translated = MotionEvent.obtain(event);
            translated.offsetLocation(dx, dy);
            tracker.addMovement(translated);
            translated.recycle();
        }
    }

    public boolean onTouchEventInternal(MotionEvent ev) {
        if (tabsView != null && tabsView.animatingIndicator) {
            return false;
        }
        if (ev != null) {
            if (velocityTracker == null) {
                velocityTracker = VelocityTracker.obtain();
            }
            if (adjacentGesture == null && !canGrabManualScroll()) velocityTracker.addMovement(ev);
            else addAdjacentGestureMovement(velocityTracker, ev);
        }
        if (ev != null && ev.getAction() == MotionEvent.ACTION_DOWN && checkTabsAnimationInProgress()) {
            captureSettlingPages(ev);
            tabsAnimation.removeAllListeners();
            tabsAnimation.cancel();
            tabsAnimationInProgress = false;
        } else if (!startedTracking && ev != null && ev.getAction() == MotionEvent.ACTION_DOWN) {
            additionalOffset = 0;
        }

        if (!startedTracking && ev != null) {
            if (adjacentGesture != null || sharesSwipeEdgesWithParent()) {
                int action = ev.getActionMasked();
                if (maybeStartTracking && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
                    float x = startedTrackingX - additionalOffset;
                    float dx = ev.getX() - x;
                    if (Math.abs(dx) >= touchSlop && Math.abs(dx) > Math.abs(ev.getY() - startedTrackingY)
                            && findScrollingChild(this, x, startedTrackingY, dx < 0f ? 1 : -1) != null) {
                        return false;
                    }
                }
            } else if (findScrollingChild(this, ev.getX(), ev.getY(), -1) != null) {
                return false;
            }
        }
        if (ev != null && ev.getAction() == MotionEvent.ACTION_DOWN && !startedTracking && !maybeStartTracking) {
            startedTrackingPointerId = ev.getPointerId(0);
            maybeStartTracking = true;
            startedTrackingX = (int) ev.getX();
            startedTrackingY = (int) ev.getY();
        } else if (ev != null && ev.getAction() == MotionEvent.ACTION_MOVE && ev.getPointerId(0) == startedTrackingPointerId) {
            int dx = (int) (ev.getX() - startedTrackingX + additionalOffset);
            int dy = Math.abs((int) ev.getY() - startedTrackingY);
            if (passDragIntoChild(ev, dx)) return true;
            if (startedTracking && !(singlePageStroke && nextPosition >= 0) && (animatingForward && dx > 0 || !animatingForward && dx < 0)) {
                if (!prepareForMoving(ev, dx < 0)) {
                    maybeStartTracking = true;
                    startedTracking = false;
                    setTranslationX(viewPages[0], 0);
                    if (viewPages[1] != null) {
                        setTranslationX(viewPages[1], animatingForward ? viewPages[0].getMeasuredWidth() : -viewPages[0].getMeasuredWidth());
                    }
                    nextPosition = 0;
                    currentProgress = 1f;
                    if (tabsView != null) {
                        tabsView.selectTab(nextPosition, currentPosition, currentProgress);
                    }
                    onTabAnimationUpdateInternal(false);
                }
            }
            if (maybeStartTracking && !startedTracking) {
                int dxLocal = (int) (ev.getX() - startedTrackingX);
                if (Math.abs(dxLocal) >= touchSlop && Math.abs(dxLocal) > dy) {
                    int downX = startedTrackingX;
                    if (prepareForMoving(ev, dx < 0) && adjacentGesture != null) {
                        startedTrackingX = downX + (int) Math.copySign(touchSlop, dxLocal);
                        moveTrackedPages((int) (ev.getX() - startedTrackingX + additionalOffset));
                    }
                }
            } else if (startedTracking) {
                moveTrackedPages(dx);
            }
        } else if (ev == null || ev.getPointerId(0) == startedTrackingPointerId && (ev.getAction() == MotionEvent.ACTION_CANCEL || ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_POINTER_UP)) {
            if (velocityTracker != null) {
                velocityTracker.computeCurrentVelocity(1000, maximumVelocity);
            }
            float velX;
            float velY;
            if (ev != null && ev.getAction() != MotionEvent.ACTION_CANCEL) {
                velX = velocityTracker.getXVelocity();
                velY = velocityTracker.getYVelocity();
                if (!startedTracking && (releaseDistance == null || maybeStartTracking)) {
                    float stroke = ev.getX() - startedTrackingX;
                    boolean horizontal = releaseDistance == null || Math.abs(stroke) > Math.abs(ev.getY() - startedTrackingY)
                            && (stroke < 0f) == (velX < 0f);
                    if (horizontal && Math.abs(velX) >= 3000 && Math.abs(velX) > Math.abs(velY)) {
                        int origin = startedTrackingX;
                        if (prepareForMoving(ev, velX < 0) && releaseDistance != null) {
                            startedTrackingX = origin + (int) Math.copySign(Math.min(Math.abs(ev.getX() - origin), touchSlop), velX);
                        }
                    }
                }
            } else {
                velX = 0;
                velY = 0;
            }
            if (startedTracking) {
                if (releaseDistance != null && ev != null && ev.getActionMasked() == MotionEvent.ACTION_UP
                        && viewPages[1] != null && ev.getPointerCount() == 1) {
                    int width = viewPages[0].getMeasuredWidth();
                    int projected = Math.round(ev.getX() - startedTrackingX + additionalOffset);
                    int edge = animatingForward ? -width : width;
                    int crossed = animatingForward ? (projected < edge ? edge : 0) : (projected > edge ? edge : 0);
                    float remainder = projected - crossed;
                    if (Math.abs(viewPages[0].getTranslationX() - crossed) <= touchSlop * 2
                            && Math.abs(remainder) >= width / 3f
                            && Math.abs(ev.getY() - startedTrackingY) < Math.abs(ev.getX() - startedTrackingX)
                            && passDragIntoChild(ev, projected)) return true;
                }
                float x = viewPages[0].getX();
                tabsAnimation = new AnimatorSet();
                if (adjacentGesture != null && (ev == null || ev.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
                    backAnimation = true;
                } else if (releaseDistance != null && ev != null && ev.getActionMasked() == MotionEvent.ACTION_UP
                        && nextPosition >= 0 && ev.getPointerCount() == 1) {
                    float sign = animatingForward ? -1f : 1f;
                    float width = viewPages[0].getMeasuredWidth();
                    float pointerDx = ev.getX() - startedTrackingX;
                    float distance = releaseDistance.atUp(sign * viewPages[0].getTranslationX(), sign * (pointerDx + additionalOffset),
                            pointerDx, ev.getY() - startedTrackingY, width);
                    float speed = releaseDistance.alignedVelocity(sign * velX);
                    boolean fling = Math.abs(speed) >= (additionalOffset != 0f ? 1500f : 3500f) && Math.abs(speed) >= Math.abs(velY);
                    backAnimation = fling ? speed < 0f : distance < width * (additionalOffset != 0f ? .5f : 1f / 3f);
                } else if (additionalOffset != 0) {
                    if (Math.abs(velX) > 1500) {
                        backAnimation = animatingForward ? velX > 0 : velX < 0;
                    } else {
                        if (animatingForward) {
                            if (viewPages[1] != null) {
                                backAnimation = (viewPages[1].getX() > (viewPages[0].getMeasuredWidth() >> 1));
                            } else {
                                backAnimation = false;
                            }
                        } else {
                            backAnimation = (viewPages[0].getX() < (viewPages[0].getMeasuredWidth() >> 1));
                        }
                    }
                } else {
                    backAnimation = Math.abs(x) < viewPages[0].getMeasuredWidth() / 3.0f && (Math.abs(velX) < 3500 || Math.abs(velX) < Math.abs(velY));
                }
                float distToMove;
                float dx = 0;
                if (backAnimation) {
                    dx = Math.abs(x);
                    if (animatingForward) {
                        tabsAnimation.playTogether(translateAnimator(viewPages[0], 0));
                        if (viewPages[1] != null) {
                            tabsAnimation.playTogether(translateAnimator(viewPages[1], viewPages[1].getMeasuredWidth()));
                        }
                    } else {
                        tabsAnimation.playTogether(translateAnimator(viewPages[0], 0));
                        if (viewPages[1] != null) {
                            tabsAnimation.playTogether(translateAnimator(viewPages[1], -viewPages[1].getMeasuredWidth()));
                        }
                    }
                } else if (nextPosition >= 0) {
                    dx = viewPages[0].getMeasuredWidth() - Math.abs(x);
                    if (animatingForward) {
                        tabsAnimation.playTogether(translateAnimator(viewPages[0], -viewPages[0].getMeasuredWidth()));
                        if (viewPages[1] != null) {
                            tabsAnimation.playTogether(translateAnimator(viewPages[1], 0));
                        }
                    } else {
                        tabsAnimation.playTogether(translateAnimator(viewPages[0], viewPages[0].getMeasuredWidth()));
                        if (viewPages[1] != null) {
                            tabsAnimation.playTogether(translateAnimator(viewPages[1], 0));
                        }
                    }
                }
                if (nextPosition < 0) {
                    ValueAnimator backAnimator = ValueAnimator.ofFloat(backProgress, backAnimation ? 0f : 1f);
                    backAnimator.addUpdateListener(anm -> {
                        onBackProgress(backProgress = (float) anm.getAnimatedValue());
                    });
                    tabsAnimation.playTogether(backAnimator);
                }
                ValueAnimator animator = ValueAnimator.ofFloat(0,1f);
                animator.addUpdateListener(updateTabProgress);
                tabsAnimation.playTogether(animator);
                tabsAnimation.setInterpolator(interpolator);

                int width = getMeasuredWidth();
                int halfWidth = width / 2;
                float distanceRatio = Math.min(1.0f, 1.0f * dx / (float) width);
                float distance = (float) halfWidth + (float) halfWidth * distanceInfluenceForSnapDuration(distanceRatio);
                velX = Math.abs(velX);
                int duration;
                if (velX > 0) {
                    duration = 4 * Math.round(1000.0f * Math.abs(distance / velX));
                } else {
                    float pageDelta = dx / getMeasuredWidth();
                    duration = (int) ((pageDelta + 1.0f) * 100.0f);
                }
                duration = Math.max(150, Math.min(duration, 600));

                tabsAnimation.setDuration(duration);
                tabsAnimation.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animator) {
                        tabsAnimation = null;
                        if (nextPosition < 0) {
                            onBack();
                        }
                        if (viewPages[1] != null) {
                            if (!backAnimation) {
                                swapViews();
                            }

                            viewsByType.put(viewTypes[1], viewPages[1]);
                            removeView(viewPages[1]);
                            viewPages[1].setVisibility(View.GONE);
                            viewPages[1] = null;
                        }
                        tabsAnimationInProgress = false;
                        maybeStartTracking = false;
                        if (tabsView != null) {
                            tabsView.setEnabled(true);
                        }

                        onTabAnimationUpdateInternal(false);
                        onScrollEnd();
                        notificationsLocker.unlock();
                    }
                });
                tabsAnimationInProgress = true;
                startedTracking = false;
                startDragSettle();

                onTabAnimationUpdateInternal(false);
            } else {
                maybeStartTracking = false;
                if (tabsView != null) {
                    tabsView.setEnabled(true);
                }
            }
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }
        return startedTracking || maybeStartTracking;
    }

    protected void swapViews() {
        View page = viewPages[0];
        viewPages[0] = viewPages[1];
        viewPages[1] = page;
        int p = currentPosition;
        currentPosition = nextPosition;
        nextPosition = p;
        currentProgress = 1f - currentProgress;
        p = viewTypes[0];
        viewTypes[0] = viewTypes[1];
        viewTypes[1] = p;

        onItemSelected(viewPages[0], viewPages[1], currentPosition, nextPosition);
    }

    void updatePages() {

    }


    public boolean checkTabsAnimationInProgress() {
        if (tabsAnimationInProgress) {
            boolean cancel = false;
            if (backAnimation) {
                if (Math.abs(viewPages[0].getTranslationX()) < 1) {
                    setTranslationX(viewPages[0], 0);
                    if (viewPages[1] != null) {
                        setTranslationX(viewPages[1], viewPages[0].getMeasuredWidth() * (animatingForward ? 1 : -1));
                    }
                    cancel = true;
                }
            } else if (Math.abs(viewPages[1].getTranslationX()) < 1) {
                setTranslationX(viewPages[0], viewPages[0].getMeasuredWidth() * (animatingForward ? -1 : 1));
                if (viewPages[1] != null) {
                    setTranslationX(viewPages[1], 0);
                }
                cancel = true;
            }
            onTabAnimationUpdateInternal(true);
            if (cancel) {
                //showScrollbars(true);
                if (tabsAnimation != null) {
                    tabsAnimation.cancel();
                    tabsAnimation = null;
                }
                tabsAnimationInProgress = false;
            }
            return tabsAnimationInProgress;
        }
        return false;
    }

    public static float distanceInfluenceForSnapDuration(float f) {
        f -= 0.5F;
        f *= 0.47123894F;
        return (float) Math.sin(f);
    }

    public void setPosition(int position) {
        if (adapter == null) {
            currentPosition = position;
            onTabAnimationUpdateInternal(false);
        }
        if (tabsAnimation != null) {
            tabsAnimation.cancel();
        }
        if (viewPages[1] != null) {
            viewsByType.put(viewTypes[1], viewPages[1]);
            removeView(viewPages[1]);
            viewPages[1] = null;
        }
        if (currentPosition != position) {
            int oldPosition = currentPosition;
            currentPosition = position;
            nextPosition = 0;
            currentProgress = 1f;
            View oldView = viewPages[0];
            updateViewForIndex(0);
            onItemSelected(viewPages[0], oldView, currentPosition, oldPosition);
            setTranslationX(viewPages[0], 0);
            if (tabsView != null) {
                tabsView.selectTab(nextPosition, currentPosition, currentProgress);
            }
            onTabAnimationUpdateInternal(true);
        }
    }

    public void updateCurrent() {
        if (viewTypes[0] != adapter.getItemViewType(currentPosition)) {
            updateViewForIndex(0);
            if (viewPages[1] != null) {
                viewsByType.put(viewTypes[1], viewPages[1]);
                removeView(viewPages[1]);
                viewPages[1] = null;
            }
            setTranslationX(viewPages[0], 0);
            onTabAnimationUpdateInternal(true);
        }
    }

    public int getSelectionForRebind() {
        return viewPages[1] != null && (isManualScrolling() && !returningToCurrent || tabsAnimationInProgress && !backAnimation)
                ? nextPosition : currentPosition;
    }

    public void rebindCurrentPage(int position) {
        stopPageAnimations();
        final int oldPosition = currentPosition;
        final View oldPage = viewPages[0];
        if (viewPages[1] != null) {
            if (viewTypes[1] == adapter.getItemViewType(position)) {
                viewPages[0] = viewPages[1];
                viewPages[1] = oldPage;
                final int oldType = viewTypes[0];
                viewTypes[0] = viewTypes[1];
                viewTypes[1] = oldType;
            }
            viewsByType.put(viewTypes[1], viewPages[1]);
            removeView(viewPages[1]);
            viewPages[1] = null;
        }

        currentPosition = position;
        nextPosition = -1;
        currentProgress = 1f;
        updateViewForIndex(0);
        setTranslationX(viewPages[0], 0);

        for (int i = viewsByType.size() - 1; i >= 0; i--) {
            final int type = viewsByType.keyAt(i);
            int page = 0;
            while (page < adapter.getItemCount() && adapter.getItemViewType(page) != type) {
                page++;
            }
            if (page == adapter.getItemCount()) {
                viewsByType.removeAt(i);
            }
        }
        if (tabsView != null) {
            tabsView.setEnabled(true);
            fillTabs(false);
            tabsView.selectTab(position, position, 1f);
        }
        onItemSelected(viewPages[0], oldPage, position, oldPosition);
        onTabAnimationUpdateInternal(true);
        notificationsLocker.unlock();
    }

    public void releasePageAnimations() {
        setAdjacentGesture(null);
        stopPageAnimations();
        notificationsLocker.unlock();
    }

    private void stopPageAnimations() {
        clearManualScrollTouch();
        if (manualScrolling != null) {
            manualScrolling.removeAllListeners();
            manualScrolling.removeAllUpdateListeners();
            manualScrolling.cancel();
            manualScrolling = null;
        }
        if (tabsAnimation != null) {
            tabsAnimation.removeAllListeners();
            tabsAnimation.cancel();
            tabsAnimation = null;
        }
        tabsAnimationInProgress = false;
        startedTracking = false;
        maybeStartTracking = false;
        additionalOffset = 0;
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    protected void onItemSelected(View currentPage, View oldPage, int position, int oldPosition) {

    }

    protected void onTabScrollEnd(int position) {

    }

    public View[] getViewPages() {
        return viewPages;
    }

    public boolean isCurrentTabFirst() {
        return currentPosition == 0;
    }

    public void rebuild(boolean animated) {
        onTouchEvent(null);
        if (!adapter.hasStableId()) {
            animated = false;
        }
        if (tabsAnimation != null) {
            tabsAnimation.cancel();
            tabsAnimation = null;
        }
        if (viewPages[1] != null) {
            removeView(viewPages[1]);
            viewPages[1] = null;
        }
        viewPages[1] = viewPages[0];

        int oldId = viewPages[1] == null || viewPages[1].getTag() == null ? 0 : (int) viewPages[1].getTag();
        boolean toRight = true;
        if (adapter.getItemCount() == 0) {
            if (viewPages[1] != null) {
                removeView(viewPages[1]);
                viewPages[1] = null;
            }
            if (viewPages[0] != null) {
                removeView(viewPages[0]);
                viewPages[0] = null;
            }
            return;
        }
        if (currentPosition > adapter.getItemCount() - 1) {
            currentPosition = adapter.getItemCount() - 1;
        }
        if (currentPosition < 0) {
            currentPosition = 0;
        }
        viewTypes[0] = adapter.getItemViewType(currentPosition);
        viewPages[0] = adapter.createView(viewTypes[0]);
        adapter.bindView(viewPages[0], currentPosition, viewTypes[0]);
        addView(viewPages[0]);
        viewPages[0].setVisibility(View.VISIBLE);


        int newId = viewPages[0].getTag() == null ? 0 : (int) viewPages[0].getTag();
        if (newId == oldId) {
            animated = false;
        }

        if (animated) {
            tabsView.saveFromValues();
        }
        fillTabs(animated);
        if (animated) {
            tabsAnimation = new AnimatorSet();
            if (viewPages[1] != null) {
                setTranslationX(viewPages[1], 0);
            }
            if (!toRight) {
                if (viewPages[0] != null) {
                    setTranslationX(viewPages[0], getMeasuredWidth());
                }
                if (viewPages[1] != null) {
                    tabsAnimation.playTogether(translateAnimator(viewPages[1], -getMeasuredWidth()));
                }
            } else {
                if (viewPages[0] != null) {
                    setTranslationX(viewPages[0], -getMeasuredWidth());
                }
                if (viewPages[1] != null) {
                    tabsAnimation.playTogether(translateAnimator(viewPages[1], getMeasuredWidth()));
                }
            }
            if (viewPages[0] != null) {
                tabsAnimation.playTogether(translateAnimator(viewPages[0], 0));
            }
            onTabAnimationUpdateInternal(true);

            tabsView.indicatorProgress2 = 0;
            tabsView.listView.invalidateViews();
            tabsView.invalidate();
            ValueAnimator animator = ValueAnimator.ofFloat(0,1f);
            animator.addUpdateListener(animation -> {
                updateTabProgress.onAnimationUpdate(animation);
                tabsView.indicatorProgress2 = (float) animation.getAnimatedValue();
                tabsView.listView.invalidateViews();
                tabsView.invalidate();
            });
            tabsAnimation.playTogether(animator);
            tabsAnimation.setInterpolator(interpolator);
            tabsAnimation.setDuration(220);
            tabsAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animator) {
                    tabsAnimation = null;
                    if (viewPages[1] != null) {
                        removeView(viewPages[1]);
                        viewPages[1] = null;
                    }
                    tabsAnimationInProgress = false;
                    if (tabsView != null) {
                        tabsView.setEnabled(true);
                        tabsView.animatingIndicator = false;
                        tabsView.indicatorProgress2 = 1f;
                        tabsView.listView.invalidateViews();
                        tabsView.invalidate();
                    }
                }
            });
            tabsView.setEnabled(false);
            tabsAnimationInProgress = true;
            tabsAnimation.start();

        } else {
            if (viewPages[1] != null) {
                removeView(viewPages[1]);
                viewPages[1] = null;
            }
        }
    }

    public void clearViews() {
        viewsByType.clear();
    }

    public abstract static class Adapter {
        public abstract int getItemCount();
        public abstract View createView(int viewType);
        public abstract void bindView(View view, int position, int viewType);

        public int getItemId(int position) {
            return position;
        }

        public CharSequence getItemTitle(int position) {
            return "";
        }

        public int getItemViewType(int position) {
            return 0;
        }

        public boolean hasStableId() {
            return false;
        }

        public boolean needsTab(int position) {
            return true;
        }

        public boolean canScrollTo(int position) {
            return true;
        }

        public boolean canReorder(int position) {
            return false;
        }

        public void applyReorder(ArrayList<Integer> itemIds) {

        }
    }

    @Override
    public boolean canScrollHorizontally(int direction) {
        if (direction == 0) {
            return false;
        }
        if (tabsAnimationInProgress || startedTracking) {
            return true;
        }
        boolean forward = direction > 0;
        if ((!forward && currentPosition == 0) || (forward && currentPosition == adapter.getItemCount() - 1)) {
            return false;
        }
        return true;
    }

    public View getCurrentView() {
        return viewPages[0];
    }

    public int getCurrentPosition() {
        return currentPosition;
    }

    private void startDragSettle() {
        AnimatorSet animation = tabsAnimation;
        boolean immediate = (adjacentGesture != null || canReverseManualScroll()) && !ContentPageMotion.enabled();
        animation.start();
        if (immediate && animation.isStarted()) {
            animation.end();
        }
    }

    public void cancelTouches() {
        if (velocityTracker != null) {
            velocityTracker.computeCurrentVelocity(1000, maximumVelocity);
        }
        float velX = 0;
        float velY = 0;
        if (startedTracking) {
            float x = viewPages[0].getX();
            tabsAnimation = new AnimatorSet();
            if (additionalOffset != 0) {
                if (Math.abs(velX) > 1500) {
                    backAnimation = animatingForward ? velX > 0 : velX < 0;
                } else {
                    if (animatingForward) {
                        if (viewPages[1] != null) {
                            backAnimation = (viewPages[1].getX() > (viewPages[0].getMeasuredWidth() >> 1));
                        } else {
                            backAnimation = false;
                        }
                    } else {
                        backAnimation = (viewPages[0].getX() < (viewPages[0].getMeasuredWidth() >> 1));
                    }
                }
            } else {
                backAnimation = Math.abs(x) < viewPages[0].getMeasuredWidth() / 3.0f && (Math.abs(velX) < 3500 || Math.abs(velX) < Math.abs(velY));
            }
            float distToMove;
            float dx = 0;
            if (backAnimation) {
                dx = Math.abs(x);
                if (animatingForward) {
                    tabsAnimation.playTogether(translateAnimator(viewPages[0], 0));
                    if (viewPages[1] != null) {
                        tabsAnimation.playTogether(translateAnimator(viewPages[1], viewPages[1].getMeasuredWidth()));
                    }
                } else {
                    tabsAnimation.playTogether(translateAnimator(viewPages[0], 0));
                    if (viewPages[1] != null) {
                        tabsAnimation.playTogether(translateAnimator(viewPages[1], -viewPages[1].getMeasuredWidth()));
                    }
                }
            } else if (nextPosition >= 0) {
                dx = viewPages[0].getMeasuredWidth() - Math.abs(x);
                if (animatingForward) {
                    tabsAnimation.playTogether(translateAnimator(viewPages[0], -viewPages[0].getMeasuredWidth()));
                    if (viewPages[1] != null) {
                        tabsAnimation.playTogether(translateAnimator(viewPages[1], 0));
                    }
                } else {
                    tabsAnimation.playTogether(translateAnimator(viewPages[0], viewPages[0].getMeasuredWidth()));
                    if (viewPages[1] != null) {
                        tabsAnimation.playTogether(translateAnimator(viewPages[1], 0));
                    }
                }
            }
            if (nextPosition < 0) {
                ValueAnimator backAnimator = ValueAnimator.ofFloat(backProgress, backAnimation ? 0f : 1f);
                backAnimator.addUpdateListener(anm -> {
                    onBackProgress(backProgress = (float) anm.getAnimatedValue());
                });
                tabsAnimation.playTogether(backAnimator);
            }
            ValueAnimator animator = ValueAnimator.ofFloat(0,1f);
            animator.addUpdateListener(updateTabProgress);
            tabsAnimation.playTogether(animator);
            tabsAnimation.setInterpolator(interpolator);

            int width = getMeasuredWidth();
            int halfWidth = width / 2;
            float distanceRatio = Math.min(1.0f, 1.0f * dx / (float) width);
            float distance = (float) halfWidth + (float) halfWidth * distanceInfluenceForSnapDuration(distanceRatio);
            velX = Math.abs(velX);
            int duration;
            if (velX > 0) {
                duration = 4 * Math.round(1000.0f * Math.abs(distance / velX));
            } else {
                float pageDelta = dx / getMeasuredWidth();
                duration = (int) ((pageDelta + 1.0f) * 100.0f);
            }
            duration = Math.max(150, Math.min(duration, 600));

            tabsAnimation.setDuration(duration);
            tabsAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animator) {
                    tabsAnimation = null;
                    if (nextPosition < 0) {
                        onBack();
                    }
                    if (viewPages[1] != null) {
                        if (!backAnimation) {
                            swapViews();
                        }

                        viewsByType.put(viewTypes[1], viewPages[1]);
                        removeView(viewPages[1]);
                        viewPages[1].setVisibility(View.GONE);
                        viewPages[1] = null;
                    }
                    tabsAnimationInProgress = false;
                    maybeStartTracking = false;
                    if (tabsView != null) {
                        tabsView.setEnabled(true);
                    }

                    onTabAnimationUpdateInternal(false);
                    onScrollEnd();
                    notificationsLocker.unlock();
                }
            });
            tabsAnimationInProgress = true;
            startedTracking = false;
            startDragSettle();

            onTabAnimationUpdateInternal(false);
        } else {
            maybeStartTracking = false;
            if (tabsView != null) {
                tabsView.setEnabled(true);
            }
        }
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    public static class TabsView extends FrameLayout implements Theme.Colorable {

        private float overrideFromX;
        private float overrideFromW;
        private float indicatorProgress2 = 1f;

        public interface TabsViewDelegate {
            default void onPageSelected(int page, boolean forward) {};
            default void onPageScrolled(float progress) {};
            default void onSamePageSelected() {};
            default void invalidateBlur() {};
            default boolean canPerformActions() { return true; };
            default boolean needsTab(int page) { return true; }
            default boolean canReorder(int position) { return false; }
            default void applyReorder(ArrayList<Integer> ids) {};
        }

        private Utilities.Callback2Return<Integer, View, Boolean> onTabLongClick;
        public void setOnTabLongClick(Utilities.Callback2Return<Integer, View, Boolean> onTabLongClick) {
            this.onTabLongClick = onTabLongClick;
        }

        private static class Tab {
            public int id;
            public CharSequence title;
            public int titleWidth;
            public int counter;
            public float alpha = 1f;

            public Tab(int i, CharSequence t) {
                id = i;
                title = t;
            }

            public int getWidth(boolean store, TextPaint textPaint) {
                int width = titleWidth = (int) Math.ceil(HintView2.measureCorrectly(title, textPaint));
                return Math.max(0, width);
            }

            public boolean setTitle(String newTitle) {
                if (TextUtils.equals(title, newTitle)) {
                    return false;
                }
                title = newTitle;
                return true;
            }
        }

        public class TabView extends View {

            private Tab currentTab;
            private int textHeight;
            private int tabWidth;
            private int currentPosition;
            private RectF rect = new RectF();
            private CharSequence currentText;
            private Text text;
            private int textOffsetX;

            private boolean reordering;
            private Shaker shaker;
            private final AnimatedFloat shakeAlpha = new AnimatedFloat(this, 360, CubicBezierInterpolator.EASE_OUT_QUINT);
            public void setReordering(boolean reordering) {
                if (this.reordering == reordering) return;
                this.reordering = reordering;
                invalidate();
            }

            public TabView(Context context) {
                super(context);
            }

            public void setTab(Tab tab, int position) {
                currentTab = tab;
                currentPosition = position;
                setContentDescription(tab.title);
                setAlpha(tab.alpha);
                requestLayout();
            }

            public int getId() {
                return currentTab.id;
            }

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int w = currentTab.getWidth(false, textPaint) + dp(tabMarginDp * 2) + additionalTabWidth;
                setMeasuredDimension(w, MeasureSpec.getSize(heightMeasureSpec));
            }

            @SuppressLint("DrawAllocation")
            @Override
            protected void onDraw(Canvas canvas) {
                canvas.save();
                final float shakeAlpha = this.shakeAlpha.set(reordering);
                if (shakeAlpha > 0) {
                    if (shaker == null) shaker = new Shaker(this);
                    canvas.translate(getWidth() / 2f, getHeight() / 2f);
                    shaker.concat(canvas, shakeAlpha);
                    canvas.translate(-getWidth() / 2f, -getHeight() / 2f);
                }
                if (currentTab.id != Integer.MAX_VALUE && editingAnimationProgress != 0) {
                    canvas.save();
                    float p = editingAnimationProgress * (currentPosition % 2 == 0 ? 1.0f : -1.0f);
                    canvas.translate(dp(0.66f) * p, 0);
                    canvas.rotate(p, getMeasuredWidth() / 2, getMeasuredHeight() / 2);
                }
                int key;
                int animateToKey;
                int otherKey;
                int animateToOtherKey;
                int unreadKey;
                int unreadOtherKey;
                int id1;
                int id2;
                if (manualScrollingToId != -1) {
                    id1 = manualScrollingToId;
                    id2 = selectedTabId;
                } else {
                    id1 = selectedTabId;
                    id2 = previousId;
                }
                if (currentTab.id == id1) {
                    key = activeTextColorKey;
                    otherKey = unactiveTextColorKey;
                    unreadKey = Theme.key_chats_tabUnreadActiveBackground;
                    unreadOtherKey = Theme.key_chats_tabUnreadUnactiveBackground;
                } else {
                    key = unactiveTextColorKey;
                    otherKey = activeTextColorKey;
                    unreadKey = Theme.key_chats_tabUnreadUnactiveBackground;
                    unreadOtherKey = Theme.key_chats_tabUnreadActiveBackground;
                }

                if (selectorType == 9) {
                    textPaint.setColor(Theme.getColor(unactiveTextColorKey, resourcesProvider));
                } else if ((animatingIndicator || manualScrollingToId != -1) && (currentTab.id == id1 || currentTab.id == id2)) {
                    textPaint.setColor(ColorUtils.blendARGB(Theme.getColor(otherKey, resourcesProvider), Theme.getColor(key, resourcesProvider), animatingIndicatorProgress));
                } else {
                    textPaint.setColor(Theme.getColor(key, resourcesProvider));
                }


                int counterWidth;
                int countWidth;
                String counterText;
                if (currentTab.counter > 0) {
                    counterText = String.format("%d", currentTab.counter);
                    counterWidth = (int) Math.ceil(textCounterPaint.measureText(counterText));
                    countWidth = Math.max(dp(10), counterWidth) + dp(10);
                } else {
                    counterText = null;
                    counterWidth = 0;
                    countWidth = 0;
                }

                if (currentTab.id != Integer.MAX_VALUE && (isEditing || editingStartAnimationProgress != 0)) {
                    countWidth = (int) (countWidth + (dp(20) - countWidth) * editingStartAnimationProgress);
                }

                tabWidth = currentTab.titleWidth + (countWidth != 0 ? countWidth + dp(6 * (counterText != null ? 1.0f : editingStartAnimationProgress)) : 0);
                int textX = (getMeasuredWidth() - tabWidth) / 2;
                if (currentTab.title == null && currentText != null || !TextUtils.equals(currentTab.title, currentText)) {
                    currentText = currentTab.title = Emoji.replaceEmoji(currentTab.title, textPaint.getFontMetricsInt(), false);
                    if (this.text != null) {
                        this.text.detach();
                    }
                    TextPaint titlePaint = new SystemTextPaint(textPaint.getFlags());
                    titlePaint.setTextSize(textPaint.getTextSize());
                    SystemTextPaint.copyTypeface(titlePaint, textPaint);
                    this.text = new Text(currentText, titlePaint)
                        .supportAnimatedEmojis(this);
                }
                if (this.text != null) {
                    this.text
                        .ellipsize(dp(400))
                        .draw(
                            canvas,
                            textX + textOffsetX, getMeasuredHeight() / 2,
                            textPaint.getColor(),
                            1.0f
                        );
                }

                if (counterText != null || currentTab.id != Integer.MAX_VALUE && (isEditing || editingStartAnimationProgress != 0)) {
                    textCounterPaint.setColor(Theme.getColor(backgroundColorKey, resourcesProvider));
                    if (Theme.hasThemeKey(unreadKey) && Theme.hasThemeKey(unreadOtherKey)) {
                        int color1 = Theme.getColor(unreadKey, resourcesProvider);
                        if ((animatingIndicator || manualScrollingToPosition != -1) && (currentTab.id == id1 || currentTab.id == id2)) {
                            int color3 = Theme.getColor(unreadOtherKey, resourcesProvider);
                            counterPaint.setColor(ColorUtils.blendARGB(color3, color1, animatingIndicatorProgress));
                        } else {
                            counterPaint.setColor(color1);
                        }
                    } else {
                        counterPaint.setColor(textPaint.getColor());
                    }

                    int x = textX + currentTab.titleWidth + dp(6);
                    int countTop = (getMeasuredHeight() - dp(20)) / 2;

                    if (currentTab.id != Integer.MAX_VALUE && (isEditing || editingStartAnimationProgress != 0) && counterText == null) {
                        counterPaint.setAlpha((int) (editingStartAnimationProgress * 255));
                    } else {
                        counterPaint.setAlpha(255);
                    }

                    rect.set(x, countTop, x + countWidth, countTop + dp(20));
                    canvas.drawRoundRect(rect, 11.5f * AndroidUtilities.density, 11.5f * AndroidUtilities.density, counterPaint);

                    if (counterText != null) {
                        if (currentTab.id != Integer.MAX_VALUE) {
                            textCounterPaint.setAlpha((int) (255 * (1.0f - editingStartAnimationProgress)));
                        }
                        canvas.drawText(counterText, rect.left + (rect.width() - counterWidth) / 2, countTop + dp(14.5f), textCounterPaint);
                    }
                    if (currentTab.id != Integer.MAX_VALUE && (isEditing || editingStartAnimationProgress != 0)) {
                        deletePaint.setColor(textCounterPaint.getColor());
                        deletePaint.setAlpha((int) (255 * editingStartAnimationProgress));
                        int side = dp(3);
                        canvas.drawLine(rect.centerX() - side, rect.centerY() - side, rect.centerX() + side, rect.centerY() + side, deletePaint);
                        canvas.drawLine(rect.centerX() - side, rect.centerY() + side, rect.centerX() + side, rect.centerY() - side, deletePaint);
                    }
                }
                if (currentTab.id != Integer.MAX_VALUE && editingAnimationProgress != 0) {
                    canvas.restore();
                }
                canvas.restore();
            }

            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setSelected(currentTab != null && selectedTabId != -1 && currentTab.id == selectedTabId);
            }
        }

        private final TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textCounterPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint deletePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint counterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final ArrayList<Tab> tabs = new ArrayList<>();

        private boolean isEditing;
        private long lastEditingAnimationTime;
        private boolean editingForwardAnimation;
        private float editingAnimationProgress;
        private float editingStartAnimationProgress;

        public int tabMarginDp = 16;
        private boolean orderChanged;

        private boolean ignoreLayout;

        public RecyclerListView listView;
        public LinearLayoutManager layoutManager;
        public ListAdapter adapter;

        private TabsViewDelegate delegate;

        private int selectorType;
        private int currentPosition;
        private int selectedTabId = -1;
        private int allTabsWidth;

        private int additionalTabWidth;

        private boolean animatingIndicator;
        private float animatingIndicatorProgress;
        private int manualScrollingToPosition = -1;
        private int manualScrollingToId = -1;

        private int scrollingToChild = -1;
        private GradientDrawable selectorDrawable;

        private int tabLineColorKey = Theme.key_profile_tabSelectedLine;
        private int activeTextColorKey = Theme.key_profile_tabSelectedText;
        private int unactiveTextColorKey = Theme.key_profile_tabText;
        private int selectorColorKey = Theme.key_profile_tabSelector;
        private int backgroundColorKey = Theme.key_actionBarDefault;

        public void setColors(
            int tabLineColorKey,
            int activeTextColorKey,
            int unactiveTextColorKey,
            int selectorColorKey,
            int backgroundColorKey
        ) {
            this.tabLineColorKey = tabLineColorKey;
            this.activeTextColorKey = activeTextColorKey;
            this.unactiveTextColorKey = unactiveTextColorKey;
            this.selectorColorKey = selectorColorKey;
            this.backgroundColorKey = backgroundColorKey;
            selectorDrawable.setColor(Theme.getColor(tabLineColorKey, resourcesProvider));
        }

        private int prevLayoutWidth;

        private boolean invalidated;

        private boolean isInHiddenMode;
        private float hideProgress;

        private CubicBezierInterpolator interpolator = CubicBezierInterpolator.EASE_OUT_QUINT;

        private SparseIntArray positionToId = new SparseIntArray(5);
        private SparseIntArray idToPosition = new SparseIntArray(5);
        private SparseIntArray positionToWidth = new SparseIntArray(5);
        private SparseIntArray positionToX = new SparseIntArray(5);

        private boolean animationRunning;
        private long lastAnimationTime;
        private float animationTime;
        private int previousPosition;
        private int previousId;
        private Runnable animationRunnable = new Runnable() {
            @Override
            public void run() {
                if (!animatingIndicator) {
                    return;
                }
                long newTime = SystemClock.elapsedRealtime();
                long dt = (newTime - lastAnimationTime);
                if (dt > 17) {
                    dt = 17;
                }
                animationTime += dt / 200.0f;
                setAnimationIdicatorProgress(interpolator.getInterpolation(animationTime));
                if (animationTime > 1.0f) {
                    animationTime = 1.0f;
                }
                if (animationTime < 1.0f) {
                    AndroidUtilities.runOnUIThread(animationRunnable);
                } else {
                    animatingIndicator = false;
                    setEnabled(true);
                    if (delegate != null) {
                        delegate.onPageScrolled(1.0f);
                    }
                }
            }
        };

        private Theme.ResourcesProvider resourcesProvider;

        ValueAnimator tabsAnimator;
        private float animationValue;

        public TabsView(Context context, boolean hasStableIds, int tabsSelectorType, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;

            this.selectorType = tabsSelectorType;
            textCounterPaint.setTextSize(dp(13));
            textCounterPaint.setTypeface(AndroidUtilities.bold());
            textPaint.setTextSize(dp(tabsSelectorType == 9 || tabsSelectorType == 10 || tabsSelectorType == SELECTOR_TYPE_BUBBLE_STYLE ? 14 : 15));
            textPaint.setTypeface(AndroidUtilities.bold());
            deletePaint.setStyle(Paint.Style.STROKE);
            deletePaint.setStrokeCap(Paint.Cap.ROUND);
            deletePaint.setStrokeWidth(dp(1.5f));

            selectorDrawable = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, null);
            selectorDrawable.setColor(Theme.getColor(tabLineColorKey, resourcesProvider));
            if (tabsSelectorType == SELECTOR_TYPE_BUBBLE_STYLE) {
                float rad = AndroidUtilities.dpf2(13);
                selectorDrawable.setCornerRadii(new float[]{rad, rad, rad, rad, rad, rad, rad, rad});
            } else {
                float rad = AndroidUtilities.dpf2(3);
                selectorDrawable.setCornerRadii(new float[]{rad, rad, rad, rad, 0, 0, 0, 0});
            }

            setHorizontalScrollBarEnabled(false);
            listView = new RecyclerListView(context) {

                @Override
                public void addView(View child, int index, ViewGroup.LayoutParams params) {
                    super.addView(child, index, params);
                    if (isInHiddenMode) {
                        child.setScaleX(0.3f);
                        child.setScaleY(0.3f);
                        child.setAlpha(0);
                    } else {
                        child.setScaleX(1f);
                        child.setScaleY(1f);
                        child.setAlpha(1f);
                    }
                }

                @Override
                public void setAlpha(float alpha) {
                    super.setAlpha(alpha);
                    TabsView.this.invalidate();
                }

                @Override
                protected boolean canHighlightChildAt(View child, float x, float y) {
                    if (isEditing) {
                        TabView tabView = (TabView) child;
                        int side = dp(6);
                        if (tabView.rect.left - side < x && tabView.rect.right + side > x) {
                            return false;
                        }
                    }
                    return super.canHighlightChildAt(child, x, y);
                }
            };
            listView.setOverScrollMode(OVER_SCROLL_NEVER);
            if (hasStableIds) {
                listView.setItemAnimator(null);
            } else {
                ((DefaultItemAnimator) listView.getItemAnimator()).setDelayAnimations(false);
            }

            if (tabsSelectorType == SELECTOR_TYPE_BUBBLE_STYLE) {
                listView.setSelectorType(9);
                listView.setSelectorRadius(6);
            } else {
                listView.setSelectorType(tabsSelectorType == 10 ? 9 : tabsSelectorType);
                if (tabsSelectorType == 3) {
                    listView.setSelectorRadius(0);
                } else {
                    listView.setSelectorRadius(6);
                }
            }
            ThemeBind.listSelectorColor(listView, selectorColorKey, resourcesProvider);
            listView.setLayoutManager(layoutManager = new LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false) {
                @Override
                public void smoothScrollToPosition(RecyclerView recyclerView, RecyclerView.State state, int position) {
                    LinearSmoothScroller linearSmoothScroller = new LinearSmoothScroller(recyclerView.getContext()) {
                        @Override
                        protected void onTargetFound(View targetView, RecyclerView.State state, Action action) {
                            int dx = calculateDxToMakeVisible(targetView, getHorizontalSnapPreference());
                            if (dx > 0 || dx == 0 && targetView.getLeft() - dp(21) < 0) {
                                dx += dp(60);
                            } else if (dx < 0 || dx == 0 && targetView.getRight() + dp(21) > getMeasuredWidth()) {
                                dx -= dp(60);
                            }

                            final int dy = calculateDyToMakeVisible(targetView, getVerticalSnapPreference());
                            final int distance = (int) Math.sqrt(dx * dx + dy * dy);
                            final int time = Math.max(180, calculateTimeForDeceleration(distance));
                            if (time > 0) {
                                action.update(-dx, -dy, time, mDecelerateInterpolator);
                            }
                        }
                    };
                    linearSmoothScroller.setTargetPosition(position);
                    startSmoothScroll(linearSmoothScroller);
                }

                @Override
                public void onInitializeAccessibilityNodeInfo(@NonNull RecyclerView.Recycler recycler, @NonNull RecyclerView.State state, @NonNull AccessibilityNodeInfoCompat info) {
                    super.onInitializeAccessibilityNodeInfo(recycler, state, info);
                    if (isInHiddenMode) {
                        info.setVisibleToUser(false);
                    }
                }
            });
            listView.setPadding(dp(7), 0, dp(7), 0);
            listView.setClipToPadding(false);
            listView.setDrawSelectorBehind(true);
            adapter = new ListAdapter(context);
            adapter.setHasStableIds(hasStableIds);
            listView.setAdapter(adapter);
            listView.setOnItemClickListener((view, position, x, y) -> {
                if (delegate != null && !delegate.canPerformActions()) {
                    return;
                }
                TabView tabView = (TabView) view;
                if (position == currentPosition && delegate != null) {
                    delegate.onSamePageSelected();
                    return;
                }
                if (preTabClick != null && preTabClick.run(tabView.currentTab.id, position)) {
                    return;
                }
                scrollToTab(tabView.currentTab.id, position);
            });
            listView.setOnItemLongClickListener((view, position) -> {
                if (onTabLongClick == null) {
                    return false;
                }
                TabView tabView = (TabView) view;
                return onTabLongClick.run(tabView.currentTab.id, view);
            });
            listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                    invalidate();
                }
            });
            if (tabsSelectorType == 9 || tabsSelectorType == 10) {
                addView(listView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
            } else {
                addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            }
        }

        public void setDelegate(TabsViewDelegate filterTabsViewDelegate) {
            delegate = filterTabsViewDelegate;
        }

        private Utilities.Callback2Return<Integer, Integer, Boolean> preTabClick;
        public void setPreTabClick(Utilities.Callback2Return<Integer, Integer, Boolean> listener) {
            preTabClick = listener;
        }

        public boolean isAnimatingIndicator() {
            return animatingIndicator;
        }

        public int getCurrentPosition() {
            return currentPosition;
        }

        public int getPreviousPosition() {
            return previousPosition;
        }

        public float getAnimatingIndicatorProgress() {
            return animatingIndicatorProgress;
        }

        public void scrollToTab(int id, int position) {
            boolean scrollingForward = currentPosition < position;
            scrollingToChild = -1;
            previousPosition = currentPosition;
            previousId = selectedTabId;
            final boolean moveTab = delegate == null || delegate.needsTab(position);
            if (moveTab) {
                currentPosition = position;
                selectedTabId = id;
            }

            if (tabsAnimator != null) {
                tabsAnimator.cancel();
            }
            if (animatingIndicator) {
                animatingIndicator = false;
            }

            animationTime = 0;
            animatingIndicatorProgress = 0;
            animatingIndicator = true;
            setEnabled(false);


            if (delegate != null) {
                delegate.onPageSelected(position, scrollingForward);
            }
            scrollToChild(currentPosition);
            tabsAnimator = ValueAnimator.ofFloat(0,1f);
            tabsAnimator.addUpdateListener(anm -> {
                float progress = (float) anm.getAnimatedValue();
                setAnimationIdicatorProgress(progress);
            });
            tabsAnimator.setDuration(250);
            tabsAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
            tabsAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    animatingIndicator = false;
                    setEnabled(true);
                    if (animatingIndicatorProgress < 1f) {
                        setAnimationIdicatorProgress(1f);
                    }
                    invalidate();
                }
            });
            tabsAnimator.start();
        }

        public void setAnimationIdicatorProgress(float value) {
            animatingIndicatorProgress = value;
            listView.invalidateViews();
            invalidate();
            if (delegate != null) {
                delegate.onPageScrolled(value);
            }
        }

        public Drawable getSelectorDrawable() {
            return selectorDrawable;
        }

        public RecyclerListView getTabsContainer() {
            return listView;
        }

        public int getNextPageId(boolean forward) {
            return positionToId.get(currentPosition + (forward ? 1 : -1), -1);
        }

        public int getPageIdByPosition(int position) {
            return positionToId.get(position, -1);
        }

        public void addTab(int id, CharSequence text) {
            int position = tabs.size();
            if (position == 0 && selectedTabId == -1) {
                selectedTabId = id;
            }
            positionToId.put(position, id);
            idToPosition.put(id, position);
            if (selectedTabId != -1 && selectedTabId == id) {
                currentPosition = position;
            }
            Tab tab = new Tab(id, text);
            allTabsWidth += tab.getWidth(true, textPaint) + dp(tabMarginDp * 2);
            tabs.add(tab);
        }

        public void removeTabs() {
            tabs.clear();
            positionToId.clear();
            idToPosition.clear();
            positionToWidth.clear();
            positionToX.clear();
            allTabsWidth = 0;
        }

        private boolean reordering;
        private ItemTouchHelper itemTouchHelper;
        private DefaultItemAnimator itemAnimator;

        public void setReordering(boolean reordering) {
            if (this.reordering == reordering)
                return;
            this.reordering = reordering;
            if (this.reordering && itemTouchHelper == null) {
                itemTouchHelper = new ItemTouchHelper(new ItemTouchHelper.Callback() {
                    @Override
                    public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                        if (delegate.canReorder(viewHolder.getAdapterPosition())) {
                            return makeMovementFlags(ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0);
                        } else {
                            return makeMovementFlags(0, 0);
                        }
                    }

                    @Override
                    public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                        final int from = viewHolder.getAdapterPosition();
                        final int to = target.getAdapterPosition();
                        if (!delegate.canReorder(from) || !delegate.canReorder(to))
                            return false;
                        swapItems(tabs, from, to);
                        adapter.notifyItemMoved(from, to);
                        final ArrayList<Integer> ids = new ArrayList<>();
                        for (final Tab tab : tabs) {
                            ids.add(tab.id);
                        }
                        delegate.applyReorder(ids);
                        return true;
                    }

                    @Override
                    public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {}

                    @Override
                    public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, float dX, float dY, int actionState, boolean isCurrentlyActive) {
                        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
                        invalidate();
                    }
                });
            }
            if (this.reordering && itemAnimator == null) {
                itemAnimator = new DefaultItemAnimator() {
                    @Override
                    protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                        super.onMoveAnimationUpdate(holder);
                        TabsView.this.invalidate();
                    }
                };
                itemAnimator.setSupportsChangeAnimations(false);
                itemAnimator.setDelayAnimations(false);
                itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
                itemAnimator.setDurations(350);
            }
            if (itemTouchHelper != null) {
                itemTouchHelper.attachToRecyclerView(reordering ? listView : null);
            }
            listView.setItemAnimator(reordering ? itemAnimator : null);
            AndroidUtilities.forEachViews(listView, child -> {
                final int position = listView.getChildAdapterPosition(child);
                if (child instanceof TabView) {
                    ((TabView) child).setReordering(reordering && delegate != null && delegate.canReorder(position));
                }
            });
        }

        private final Runnable finishAddingTabsRunnable = this::finishAddingTabs;

        public void finishAddingTabs() {
            AndroidUtilities.cancelRunOnUIThread(finishAddingTabsRunnable);
            if (listView.isComputingLayout()) {
                AndroidUtilities.runOnUIThread(finishAddingTabsRunnable, 16);
                return;
            }
            adapter.notifyDataSetChanged();
            if (wrapContent) {
                requestLayout();
            }
        }

        public int getCurrentTabId() {
            return selectedTabId;
        }

        public int getFirstTabId() {
            return positionToId.get(0, 0);
        }

        private void updateTabsWidths() {
            positionToX.clear();
            positionToWidth.clear();
            int xOffset = dp(7);
            for (int a = 0, N = tabs.size(); a < N; a++) {
                int tabWidth = tabs.get(a).getWidth(false, textPaint);
                positionToWidth.put(a, tabWidth);
                positionToX.put(a, xOffset + additionalTabWidth / 2);
                xOffset += tabWidth + dp(tabMarginDp * 2) + additionalTabWidth;
            }
        }

        float lastDrawnIndicatorX;
        float lastDrawnIndicatorW;
        private void saveFromValues() {
            overrideFromX = lastDrawnIndicatorX;
            overrideFromW = lastDrawnIndicatorW;
        }

        private final Paint selectorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
            boolean result = super.drawChild(canvas, child, drawingTime);
            if (child == listView) {
                final int height = getMeasuredHeight();
                boolean invalidate = false;
                if (isInHiddenMode && hideProgress != 1f) {
                    hideProgress += 0.1f;
                    if (hideProgress > 1f) {
                        hideProgress = 1f;
                    }
                    invalidate();
                } else if (!isInHiddenMode && hideProgress != 0) {
                    hideProgress -= 0.12f;
                    if (hideProgress < 0) {
                        hideProgress = 0;
                    }
                    invalidate();
                }
                selectorDrawable.setAlpha((int) (255 * listView.getAlpha()));
                int indicatorX = 0;
                int indicatorWidth = 0;
                if (animatingIndicator || manualScrollingToPosition != -1) {
                    int position = layoutManager.findFirstVisibleItemPosition();
                    if (position != RecyclerListView.NO_POSITION) {
                        RecyclerListView.ViewHolder holder = listView.findViewHolderForAdapterPosition(position);
                        if (holder != null) {
                            int idx1;
                            int idx2;
                            if (animatingIndicator) {
                                idx1 = previousPosition;
                                idx2 = currentPosition;
                            } else {
                                idx1 = currentPosition;
                                idx2 = manualScrollingToPosition;
                            }
                            int prevX = positionToX.get(idx1);
                            int newX = positionToX.get(idx2);
                            int prevW = positionToWidth.get(idx1);
                            int newW = positionToWidth.get(idx2);
                            if (additionalTabWidth != 0) {
                                indicatorX = (int) (prevX + (newX - prevX) * animatingIndicatorProgress) + dp(tabMarginDp);
                            } else {
                                int x = positionToX.get(position);
                                indicatorX = (int) (prevX + (newX - prevX) * animatingIndicatorProgress) - (x - holder.itemView.getLeft()) + dp(tabMarginDp);
                            }
                            indicatorWidth = (int) (prevW + (newW - prevW) * animatingIndicatorProgress);
                        }
                    }
                } else {
                    RecyclerListView.ViewHolder holder = listView.findViewHolderForAdapterPosition(currentPosition);
                    if (holder != null) {
                        TabView tabView = (TabView) holder.itemView;
                        indicatorWidth = tabView.tabWidth;
                        indicatorX = (int) (tabView.getX() + (tabView.getMeasuredWidth() - indicatorWidth) / 2);
                    }
                }
                indicatorX += listView.getX();
                if (indicatorWidth != 0) {
                    if (selectorType == 9 || selectorType == 10) {
                        selectorPaint.setColor(Theme.multAlpha(Theme.getColor(
                                selectorType == 9 ? unactiveTextColorKey : activeTextColorKey,
                                resourcesProvider), .15f));
                        final float cy = height / 2f, h = dp(26);
                        AndroidUtilities.rectTmp.set(indicatorX - dp(12), cy - h / 2f, indicatorX + indicatorWidth + dp(12), cy + h / 2f);
                        int clip = canvas.save();
                        canvas.clipRect(0, 0, getWidth(), getHeight());
                        canvas.drawRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.rectTmp.height() / 2f, AndroidUtilities.rectTmp.height() / 2f, selectorPaint);
                        canvas.restoreToCount(clip);
                    } else {
                        lastDrawnIndicatorX = indicatorX;
                        lastDrawnIndicatorW = indicatorWidth;
                        if (indicatorProgress2 != 1f) {
                            indicatorX = (int) AndroidUtilities.lerp(lastDrawnIndicatorX, indicatorX, indicatorProgress2);
                            indicatorWidth = (int) AndroidUtilities.lerp(lastDrawnIndicatorW, indicatorWidth, indicatorProgress2);
                        }
                        if (app.nimarkogram.messenger.AppConfig.tabStyleStroke) {
                            selectorDrawable.setStroke(AndroidUtilities.dp(1), Theme.getColor(activeTextColorKey, resourcesProvider));
                            selectorDrawable.setColor(ColorUtils.setAlphaComponent(Theme.getColor(tabLineColorKey), 50));
                        }
                        if (selectorType == SELECTOR_TYPE_BUBBLE_STYLE) {
                            final float TAB_INTERNAL_PADDING = 12.5f;
                            final float add = additionalTabWidth / 2f;
                            final int y = height / 2 - dp(14);
                            selectorDrawable.setBounds(
                                (int) (indicatorX - dp(TAB_INTERNAL_PADDING) - add), y,
                                (int) (indicatorX + indicatorWidth + dp(TAB_INTERNAL_PADDING) + add),
                                y + dp(28));
                            if (!app.nimarkogram.messenger.AppConfig.tabStyleStroke) selectorDrawable.setAlpha(31);
                            selectorDrawable.draw(canvas);
                        } else {
                            selectorDrawable.setBounds(indicatorX, (int) (height - AndroidUtilities.dpr(4) + hideProgress * AndroidUtilities.dpr(4)), indicatorX + indicatorWidth, (int) (height + hideProgress * AndroidUtilities.dpr(4)));
                            selectorDrawable.draw(canvas);
                        }
                    }
                }
            }

            return result;
        }

        private boolean wrapContent;

        public void setWrapContent(boolean wrapContent) {
            if (this.wrapContent == wrapContent) return;
            this.wrapContent = wrapContent;
            requestLayout();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int sides = getPaddingLeft() + getPaddingRight();
            if (wrapContent) {
                final int contentWidth = tabs.isEmpty() ? 0 : allTabsWidth + dp(7) + dp(7) + sides;
                final int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                    ? contentWidth
                    : Math.min(contentWidth, MeasureSpec.getSize(widthMeasureSpec));
                widthMeasureSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            }
            if (!tabs.isEmpty()) {
                int width = MeasureSpec.getSize(widthMeasureSpec) - sides - dp(7) - dp(7);
                int prevWidth = additionalTabWidth;
                if (tabs.size() == 1 || selectorType == 9 || selectorType == 10) {
                    additionalTabWidth = 0;
                } else {
                    additionalTabWidth = allTabsWidth < width ? (width - allTabsWidth) / tabs.size() : 0;
                }
                if (prevWidth != additionalTabWidth) {
                    ignoreLayout = true;
                    adapter.notifyDataSetChanged();
                    ignoreLayout = false;
                }
                updateTabsWidths();
                invalidated = false;
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        @Override
        public void updateColors() {
            if (blurredBackgroundDrawable != null) {
                blurredBackgroundDrawable.updateColors();
            }
            if (selectorDrawable != null) {
                selectorDrawable.setColor(Theme.getColor(tabLineColorKey, resourcesProvider));
            }
            if (listView != null) {
                listView.invalidateViews();
                listView.invalidate();
            }
            invalidate();
        }

        @Override
        public void requestLayout() {
            if (ignoreLayout) {
                return;
            }
            super.requestLayout();
        }

        private void scrollToChild(int position) {
            if (tabs.isEmpty() || scrollingToChild == position || position < 0 || position >= tabs.size()) {
                return;
            }
            scrollingToChild = position;

            if (listView.getVisibility() == GONE || listView.getMeasuredWidth() == 0) {
                AndroidUtilities.runOnUIThread(() -> listView.smoothScrollToPosition(position), 100);
            } else {
                listView.smoothScrollToPosition(position);
            }
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);

            if (prevLayoutWidth != r - l) {
                prevLayoutWidth = r - l;
                scrollingToChild = -1;
                if (animatingIndicator) {
                    AndroidUtilities.cancelRunOnUIThread(animationRunnable);
                    animatingIndicator = false;
                    setEnabled(true);
                    if (delegate != null) {
                        delegate.onPageScrolled(1.0f);
                    }
                }
            }
        }

        public void selectTab(int currentPosition, int nextPosition, float progress) {
            if (progress < 0) {
                progress = 0;
            } else if (progress > 1.0f) {
                progress = 1.0f;
            }

            this.currentPosition = currentPosition;
            selectedTabId = positionToId.get(currentPosition);

            if (progress > 0) {
                if (delegate == null || delegate.needsTab(nextPosition)) {
                    manualScrollingToPosition = nextPosition;
                } else {
                    manualScrollingToPosition = currentPosition;
                }
                manualScrollingToId = positionToId.get(nextPosition);
            } else {
                manualScrollingToPosition = -1;
                manualScrollingToId = -1;
            }
            animatingIndicatorProgress = progress;
            listView.invalidateViews();
            invalidate();
            scrollToChild(currentPosition);

            if (progress >= 1.0f) {
                manualScrollingToPosition = -1;
                manualScrollingToId = -1;
                this.currentPosition = nextPosition;
                selectedTabId = positionToId.get(nextPosition);
            }
            if (delegate != null) {
                delegate.invalidateBlur();
            }
        }

        public void selectTabWithId(int id, float progress) {
            int position = idToPosition.get(id, -1);
            if (position < 0) {
                return;
            }
            if (progress < 0) {
                progress = 0;
            } else if (progress > 1.0f) {
                progress = 1.0f;
            }

            if (progress > 0) {
                manualScrollingToPosition = position;
                manualScrollingToId = id;
            } else {
                manualScrollingToPosition = -1;
                manualScrollingToId = -1;
            }
            animatingIndicatorProgress = progress;
            listView.invalidateViews();
            invalidate();
            scrollToChild(position);

            if (progress >= 1.0f) {
                manualScrollingToPosition = -1;
                manualScrollingToId = -1;
                currentPosition = position;
                selectedTabId = id;
            }
        }

        private int getChildWidth(TextView child) {
            Layout layout = child.getLayout();
            if (layout != null) {
                int w = (int) Math.ceil(layout.getLineWidth(0)) + dp(2);
                if (child.getCompoundDrawables()[2] != null) {
                    w += child.getCompoundDrawables()[2].getIntrinsicWidth() + dp(6);
                }
                return w;
            } else {
                return child.getMeasuredWidth();
            }
        }

        public void onPageScrolled(int position, int first) {
            if (currentPosition == position) {
                return;
            }
            currentPosition = position;
            if (position >= tabs.size()) {
                return;
            }
            if (first == position && position > 1) {
                scrollToChild(position - 1);
            } else {
                scrollToChild(position);
            }
            invalidate();
        }

        public boolean isEditing() {
            return isEditing;
        }

        public void setIsEditing(boolean value) {
            isEditing = value;
            editingForwardAnimation = true;
            listView.invalidateViews();
            invalidate();
            if (!isEditing && orderChanged) {
                MessagesStorage.getInstance(UserConfig.selectedAccount).saveDialogFiltersOrder();
                TLMethod_messages_updateDialogFiltersOrder req = new TLMethod_messages_updateDialogFiltersOrder();
                ArrayList<MessagesController.DialogFilter> filters = MessagesController.getInstance(UserConfig.selectedAccount).dialogFilters;
                for (int a = 0, N = filters.size(); a < N; a++) {
                    MessagesController.DialogFilter filter = filters.get(a);
                    req.order.add(filters.get(a).id);
                }
                ConnectionsManager.getInstance(UserConfig.selectedAccount).sendRequest(req, (response, error) -> {

                });
                orderChanged = false;
            }
        }

        BlurredBackgroundDrawable blurredBackgroundDrawable;

        public void setBlurredBackground(BlurredBackgroundDrawable drawable) {
            setBackground(blurredBackgroundDrawable = drawable);
        }

        private class ListAdapter extends RecyclerListView.SelectionAdapter {

            private Context mContext;

            public ListAdapter(Context context) {
                mContext = context;
            }

            @Override
            public int getItemCount() {
                return tabs.size();
            }

            @Override
            public long getItemId(int i) {
                return tabs.get(i).id;
            }

            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return true;
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
                return new RecyclerListView.Holder(new TabView(mContext));
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                TabView tabView = (TabView) holder.itemView;
                tabView.setTab(tabs.get(position), position);
                tabView.setReordering(reordering && delegate != null && delegate.canReorder(position));
            }

            @Override
            public int getItemViewType(int i) {
                return 0;
            }

        }

        public void hide(boolean hide, boolean animated) {
            isInHiddenMode = hide;

            if (animated) {
                for (int i = 0; i < listView.getChildCount(); i++) {
                    listView.getChildAt(i).animate().alpha(hide ? 0 : 1f).scaleX(hide ? 0 : 1f).scaleY(hide ? 0 : 1f).setInterpolator(CubicBezierInterpolator.DEFAULT).setDuration(220).start();
                }
            } else {
                for (int i = 0; i < listView.getChildCount(); i++) {
                    View v = listView.getChildAt(i);
                    v.setScaleX(hide ? 0 : 1f);
                    v.setScaleY(hide ? 0 : 1f);
                    v.setAlpha(hide ? 0 : 1f);
                }
                hideProgress = hide ? 1 : 0;
            }
            invalidate();
        }
    }

    protected boolean sharesSwipeEdgesWithParent() {
        return false;
    }

    private View findScrollingChild(ViewGroup parent, float x, float y, int direction) {
        int n = parent.getChildCount();
        for (int i = 0; i < n; i++) {
            View child = parent.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) {
                continue;
            }
            child.getHitRect(rect);
            if (rect.contains((int) x, (int) y)) {
                if (child.canScrollHorizontally(direction)) {
                    return child;
                } else if (child instanceof ViewGroup) {
                    View v = findScrollingChild((ViewGroup) child, x - rect.left, y - rect.top, direction);
                    if (v != null) {
                        return v;
                    }
                }
            }
        }
        return null;
    }


    public void setAllowDisallowInterceptTouch(boolean allowDisallowInterceptTouch) {
        this.allowDisallowInterceptTouch = allowDisallowInterceptTouch;
    }

}
