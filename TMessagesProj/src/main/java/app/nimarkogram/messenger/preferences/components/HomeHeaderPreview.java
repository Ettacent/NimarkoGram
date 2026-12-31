/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.widget.LinearLayout;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.Components.FragmentFloatingButton;
import org.telegram.ui.ActionBar.BaseFragment;
import android.graphics.Canvas;
import android.graphics.Rect;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.SnowflakesEffect;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.DialogsActivity;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.UiAnimationClock;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class HomeHeaderPreview extends LinearLayout implements Theme.Colorable {
    private final ActionBar bar;
    private final FragmentSearchField search;
    private final Theme.ResourcesProvider colors;
    private ValueAnimator animator;
    private final ActionBarMenuItem searchButton;
    private final Rect barClip = new Rect();
    private int titleInset;
    private float reveal;

    public HomeHeaderPreview(Context context, BaseFragment owner) {
        super(context);
        colors = owner.getResourceProvider();
        setOrientation(VERTICAL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        bar = new ActionBar(context, colors) {
            @Override protected boolean centerCustomTitle() {
                return AppConfig.customTitleEnabled && android.text.TextUtils.equals(getTitle(), AppConfig.customTitleText);
            }

            private final AnimatedFloat opacity = new AnimatedFloat(this, 0, 240, CubicBezierInterpolator.EASE_BOTH);
            private final Rect visible = new Rect();
            private SnowflakesEffect snow;

            @Override protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                if (isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE
                        && !owner.isPaused() && getLocalVisibleRect(visible)) {
                    snow = SettingsPreview.drawPreviewSnow(this, canvas, snow, opacity, true);
                }
            }

            @Override protected void onDetachedFromWindow() {
                opacity.force(false);
                snow = null;
                super.onDetachedFromWindow();
            }
        };
        bar.setOccupyStatusBar(false);
        bar.setCastShadows(false);
        bar.setUseContainerForTitles();
        searchButton = bar.createMenu().addItem(0, R.drawable.outline_header_search);
        searchButton.setClickable(false);
        searchButton.setFocusable(false);
        searchButton.setContentDescription(getString(R.string.Search));
        addView(bar, LayoutHelper.createLinear(-1, -2));
        search = new FragmentSearchField(context, colors, false);
        search.setPadding(dp(4), dp(4), dp(4), dp(4));
        search.editText.setHint(getString(R.string.SearchChats));
        search.editText.setFocusable(false);
        addView(search, LayoutHelper.createLinear(-1, DialogsActivity.SEARCH_FIELD_HEIGHT, 8, 0, 8, 6));
        updateColors();
        refresh(false);
    }

    public void prepareTitleChange() {
        bar.prepareCenterTitleAnimation();
    }

    public void refresh(boolean animated) {
        bar.setTitle(AppConfig.resolveMainTitle(getString(R.string.AppName)), null, true);
        bar.requestLayout();
        bar.invalidate();
        boolean motion = animated && isShown() && isAttachedToWindow() && MessageMenuTelegramPlus.shouldAnimate();
        float target = AppConfig.hideSearchBar ? 0f : 1f;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (!motion || reveal == target) {
            reveal = target;
            requestLayout();
            return;
        }
        animator = ValueAnimator.ofFloat(reveal, target);
        animator.setDuration(210);
        animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        animator.addUpdateListener(value -> {
            int span = search.getMeasuredHeight() + dp(6);
            int before = Math.round(span * reveal);
            reveal = (float) value.getAnimatedValue();
            if (before != Math.round(span * reveal)) requestLayout();
            else applyReveal(reveal);
        });
        animator.start();
        UiAnimationClock.track(animator);
    }

    @Override public void updateColors() {
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, colors));
        bar.setTitleColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors), true);
        bar.setItemsColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors), false);
        search.updateColors();
    }

    private void applyReveal(float t) {
        boolean separateSearch = AppConfig.showMainTabs && AppConfig.showSearchInTabs;
        FragmentFloatingButton.setAnimatedVisibility(searchButton, separateSearch ? 0f : 1f - t);
        search.setAlpha(t);
        search.setTranslationY(-dp(6) * (1f - t));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        float t = reveal;
        applyReveal(t);
        super.onMeasure(widthSpec, heightSpec);
        int titleHeight = bar.getTitleTextView() == null ? bar.getMeasuredHeight()
                : Math.max(dp(36), bar.getTitleTextView().getMeasuredHeight());
        titleInset = Math.max(0, (bar.getMeasuredHeight() - titleHeight) / 2);
        int height = bar.getMeasuredHeight() - 2 * titleInset + Math.round((search.getMeasuredHeight() + dp(6)) * t);
        setMeasuredDimension(getMeasuredWidth(), resolveSize(height, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        bar.offsetTopAndBottom(-titleInset);
        search.offsetTopAndBottom(-2 * titleInset);
        barClip.set(0, titleInset, bar.getWidth(), bar.getHeight() - titleInset);
        bar.setClipBounds(barClip);
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        reveal = AppConfig.hideSearchBar ? 0f : 1f;
        super.onDetachedFromWindow();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) { return false; }
}
