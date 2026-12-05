/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.PorterDuff;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.core.view.ViewCompat;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.icons.IconResources;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;

/** Pull-to-refresh overlay that leaves horizontal feed paging to the parent. */
public class FeedRefreshLayout extends FrameLayout implements Theme.Colorable {
    private Theme.ResourcesProvider themeResourcesProvider;
    private int themedProgressColor;

    @Override
    public void updateColors() {
        try {
            if (progress != null) {
                final int color = Theme.getColor(Theme.key_featuredStickers_addButton, themeResourcesProvider);
                updateIndicatorIcon();
                if (color != themedProgressColor) {
                    progress.setColorSchemeColors(themedProgressColor = color);
                    if (packed) progressView.setColorFilter(color, PorterDuff.Mode.SRC_IN);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
    private final View scrollingChild;
    private final FrameLayout indicator;
    private View idleOverlay;
    private final androidx.swiperefreshlayout.widget.CircularProgressDrawable progress;
    private final ImageView progressView;
    private IconResources iconPack;
    private long iconGeneration = Long.MIN_VALUE;
    private boolean packed;
    private int spinDirection;
    private ObjectAnimator spin;
    private final Runnable onRefresh;
    private final int touchSlop;
    private float downX, downY, pull;
    private boolean eligible, dragging, refreshing;
    private int pointerId = -1;

    public FeedRefreshLayout(Context context, View scrollingChild, Theme.ResourcesProvider resourcesProvider, Runnable onRefresh) {
        super(context);
        this.scrollingChild = scrollingChild;
        this.onRefresh = onRefresh;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        addView(scrollingChild, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        indicator = new FrameLayout(context);
        ThemeBind.fillBackground(indicator, Theme.createRoundRectDrawable(dp(20), Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)), ThemeBind.of(Theme.key_windowBackgroundWhite), resourcesProvider);
        indicator.setElevation(dp(4));
        addView(indicator, LayoutHelper.createFrame(40, 40, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        progress = new androidx.swiperefreshlayout.widget.CircularProgressDrawable(context);
        progress.setStyle(androidx.swiperefreshlayout.widget.CircularProgressDrawable.DEFAULT);
        progress.setStrokeWidth(dp(2.25f));
        themeResourcesProvider = resourcesProvider;
        progress.setColorSchemeColors(themedProgressColor = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
        progressView = new ImageView(context);
        updateIndicatorIcon();
        indicator.addView(progressView, LayoutHelper.createFrame(32, 32, Gravity.CENTER));
        indicator.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ViewCompat.addAccessibilityAction(scrollingChild, LocaleController.getString(R.string.Refresh), (view, arguments) -> {
            if (!refreshing) {
                setRefreshing(true);
                onRefresh.run();
            }
            return true;
        });
        resetIndicator();
    }

    private void updateIndicatorIcon() {
        IconResources pack = getContext().getResources() instanceof IconResources icons ? icons : null;
        long generation = pack == null ? -1 : pack.getReplacementGeneration();
        if (pack == iconPack && generation == iconGeneration) return;
        iconPack = pack;
        iconGeneration = generation;
        stopIndicatorMotion();
        packed = pack != null && pack.hasReplacement(R.drawable.msg_retry);
        spinDirection = packed && pack.getAppliedSelection() == AppConfig.ICON_REPLACE_LIQUID_GLASS ? 1 : -1;
        int inset = packed ? dp(5) : 0;
        progressView.setPadding(inset, inset, inset, inset);
        if (packed) {
            progressView.setImageDrawable(pack.getDrawable(R.drawable.msg_retry, getContext().getTheme()).mutate());
            progressView.setColorFilter(themedProgressColor, PorterDuff.Mode.SRC_IN);
        } else {
            progressView.clearColorFilter();
            progressView.setImageDrawable(progress);
        }
        if (refreshing && isAttachedToWindow()) startIndicatorMotion();
    }

    private void startIndicatorMotion() {
        if (!isAttachedToWindow()) return;
        if (!packed) {
            if (!progress.isRunning()) progress.start();
        } else if (spin == null && SharedConfig.animationsEnabled()
                && AndroidUtilities.getAnimatorDurationScale() > 0) {
            float angle = progressView.getRotation();
            spin = ObjectAnimator.ofFloat(progressView, View.ROTATION, angle, angle + 360f * spinDirection);
            spin.setInterpolator(new LinearInterpolator());
            spin.setDuration(960);
            spin.setRepeatCount(ObjectAnimator.INFINITE);
            spin.start();
        }
    }

    private void stopIndicatorMotion() {
        if (spin != null) {
            spin.cancel();
            spin = null;
        }
        progress.stop();
        progressView.setRotation(0f);
    }

    public void addIdleOverlay(View overlay, LayoutParams params) {
        idleOverlay = overlay;
        addView(overlay, params);
    }

    private void setIdleOverlayAlpha(float alpha) {
        if (idleOverlay == null) return;
        idleOverlay.animate().cancel();
        idleOverlay.setAlpha(alpha);
        idleOverlay.setVisibility(alpha == 0f ? INVISIBLE : VISIBLE);
    }

    /**
     * Puts the drop on glass of the given look instead of the white disc with the stock elevation shadow,
     * e.g. the tabs pill's, so the header islands and the drop read as one set.
     */
    public void setIndicatorGlass(org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory factory,
                                  org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider colors) {
        indicator.setElevation(0);
        indicator.setBackground(factory.create(indicator).setColorProvider(colors).setRadius(dp(20)));
        // The glass's shadow and rim reach a few dp past the disc; let them draw instead of cutting them square.
        indicator.setClipToOutline(false);
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                updateIndicatorIcon();
                pointerId = event.getPointerId(0);
                downX = event.getX();
                downY = event.getY();
                eligible = !refreshing && !scrollingChild.canScrollVertically(-1);
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                int index = event.findPointerIndex(pointerId);
                if (eligible && index >= 0) {
                    float dx = event.getX(index) - downX;
                    float dy = event.getY(index) - downY;
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) || dy < -touchSlop) {
                        eligible = false;
                    } else if (dy > touchSlop && dy > Math.abs(dx) && !scrollingChild.canScrollVertically(-1)) {
                        stopIndicatorMotion();
                        dragging = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                eligible = false;
                pointerId = -1;
                break;
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!dragging) return super.onTouchEvent(event);
        int index = event.findPointerIndex(pointerId);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (index < 0) {
                    finishPull(false);
                    break;
                }
                pull = Math.min(dp(112), Math.max(0, (event.getY(index) - downY - touchSlop) * .5f));
                indicator.animate().cancel();
                indicator.setVisibility(VISIBLE);
                int handoff = idleOverlay == null ? 0 : dp(12);
                if (handoff > 0) setIdleOverlayAlpha(Math.max(0f, 1f - pull / handoff));
                indicator.setAlpha(Math.max(0f, Math.min(1f, (pull - handoff) / (dp(48) - handoff))));
                indicator.setTranslationY((pull - dp(40)) / 2f);
                scrollingChild.animate().cancel();
                scrollingChild.setTranslationY(pull);
                float dragPercent = Math.min(1f, pull / dp(72));
                float adjustedPercent = Math.max(dragPercent - .4f, 0) * 5f / 3f;
                float overPull = Math.max(0, pull - dp(72)) / dp(80);
                if (packed) {
                    progressView.setRotation(spinDirection * (180f * dragPercent + 90f * overPull));
                } else {
                    progress.setArrowEnabled(true);
                    progress.setArrowScale(adjustedPercent);
                    progress.setStartEndTrim(0, .8f * adjustedPercent);
                    progress.setProgressRotation((-.25f + .4f * adjustedPercent) * .5f + overPull);
                }
                break;
            case MotionEvent.ACTION_UP:
                finishPull(pull >= dp(72));
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                finishPull(false);
                break;
        }
        return true;
    }

    private void finishPull(boolean trigger) {
        dragging = eligible = false;
        pointerId = -1;
        getParent().requestDisallowInterceptTouchEvent(false);
        if (trigger) {
            setRefreshing(true);
            onRefresh.run();
        } else {
            setRefreshing(false);
        }
    }

    /** The drop comes out under a header that the list scrolls beneath. */
    public void setIndicatorTop(int top) {
        LayoutParams params = (LayoutParams) indicator.getLayoutParams();
        if (params.topMargin == top) return;
        params.topMargin = top;
        indicator.requestLayout();
    }

    public void setRefreshing(boolean refreshing) {
        updateIndicatorIcon();
        this.refreshing = refreshing;
        indicator.animate().cancel();
        scrollingChild.animate().cancel();
        if (refreshing) {
            setIdleOverlayAlpha(0f);
            indicator.setVisibility(VISIBLE);
            startIndicatorMotion();
            indicator.animate().translationY(dp(16)).alpha(1).setDuration(180).start();
            scrollingChild.animate().translationY(dp(72)).setDuration(180).start();
        } else {
            scrollingChild.animate().translationY(0).setDuration(180).start();
            indicator.animate().translationY(-dp(20)).alpha(0).setDuration(180)
                    .withEndAction(this::resetIndicator).start();
        }
    }

    private void resetIndicator() {
        indicator.setVisibility(INVISIBLE);
        indicator.setTranslationY(-dp(48));
        indicator.setAlpha(0);
        stopIndicatorMotion();
        pull = 0;
        scrollingChild.setTranslationY(0);
        if (idleOverlay != null && idleOverlay.getAlpha() < 1f) {
            idleOverlay.setVisibility(VISIBLE);
            if (isAttachedToWindow() && isShown()) {
                idleOverlay.animate().alpha(1f).setDuration(150).start();
            } else {
                setIdleOverlayAlpha(1f);
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateIndicatorIcon();
        if (refreshing) startIndicatorMotion();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopIndicatorMotion();
        indicator.animate().cancel();
        scrollingChild.animate().cancel();
        dragging = eligible = false;
        pointerId = -1;
        if (!refreshing) resetIndicator();
        super.onDetachedFromWindow();
    }
}
