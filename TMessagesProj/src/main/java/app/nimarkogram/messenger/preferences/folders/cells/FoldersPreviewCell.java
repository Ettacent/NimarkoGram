/* Modifications Copyright (C) 2026 Ettacent */

/*
 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @immat0x1, 2023
 */

/*
 * Copyright 2023, original contributor
 * Licensed under GNU GPL v2 or later. See LICENSE.
 */

package app.nimarkogram.messenger.preferences.folders.cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.view.MotionEvent;
import android.widget.LinearLayout;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.FilterTabsView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.MessagePreviewCrossfade;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceColor;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class FoldersPreviewCell extends LinearLayout implements Theme.Colorable {
    private final Theme.ResourcesProvider colors;
    private final AnimatedFloat placement = new AnimatedFloat(this, 280, CubicBezierInterpolator.EASE_BOTH);
    private final MessagePreviewCrossfade titleChange, styleChange;
    private final ActionBar bar;
    private final FilterTabsView tabs;
    private final DialogCell conversation;
    private final String activeFolder;
    private boolean animateNext;
    private boolean atBottom;
    private boolean hideAll;
    private boolean hideCounters;
    private int displayMode = -1;

    public FoldersPreviewCell(Context context, BaseFragment owner) {
        super(context);
        colors = owner.getResourceProvider();
        activeFolder = getString(R.string.FilterGroups);
        setOrientation(VERTICAL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setClipToPadding(true);
        bar = new ActionBar(context, colors);
        bar.setOccupyStatusBar(false);
        bar.setCastShadows(false);
        addView(bar, LayoutHelper.createLinear(-1, -2));

        titleChange = new MessagePreviewCrossfade(bar, this::invalidate);
        titleChange.setFadeThrough(true);
        tabs = new FilterTabsView(context, colors) {
            private final AnimatedFloat stroke = new AnimatedFloat(this, 200, CubicBezierInterpolator.EASE_OUT);

            @Override protected int getTabDisplayMode() {
                return displayMode < 0 ? AppConfig.tabMode : displayMode;
            }

            @Override protected float getSelectorStrokeProgress() {
                return stroke.set(AppConfig.tabStyleStroke ? 1f : 0f, !MessageMenuTelegramPlus.shouldAnimate());
            }
        };
        styleChange = new MessagePreviewCrossfade(tabs, this::invalidate);
        styleChange.setFadeThrough(true);
        tabs.setDelegate(new FilterTabsView.FilterTabsViewDelegate() {
            @Override public int getTabCounter(int id) { return !AppConfig.tabsNoUnread && id == 1 ? 2 : 0; }
            @Override public void onPageSelected(FilterTabsView.Tab tab, boolean forward) {}
            @Override public void onPageScrolled(float progress) {}
            @Override public void onSamePageSelected() {}
            @Override public boolean didSelectTab(FilterTabsView.TabView tab, boolean selected) { return false; }
            @Override public boolean isTabMenuVisible() { return false; }
            @Override public void onDeletePressed(int id) {}
            @Override public void onPageReorder(int from, int to) {}
            @Override public boolean canPerformActions() { return false; }
        });
        BlurredBackgroundDrawable background = new BlurredBackgroundDrawableViewFactory(new GlassSourceColor())
                .create(tabs, BlurredBackgroundProviderImpl.topPanel(colors));
        background.setRadius(dp(18));
        background.setPadding(dp(6.666f));
        tabs.setPadding(0, dp(7), 0, dp(7));
        tabs.setBlurredBackground(background);
        addView(tabs, LayoutHelper.createLinear(-1, -2, 4, 0, 4, 0));

        Theme.createDialogsResources(context);
        DialogCell.CustomDialog group = new DialogCell.CustomDialog();
        group.settingsPreview = true;
        group.id = 5;
        group.name = "NimarkoGram";
        group.message = getString(R.string.NM_CP_Concert);
        group.unread_count = 2;
        group.date = (int) (System.currentTimeMillis() / 1000);
        group.sent = DialogCell.SENT_STATE_NOTHING;
        conversation = new DialogCell(null, context, false, false, owner.getCurrentAccount(), colors);
        conversation.setDialog(group);
        addView(conversation, LayoutHelper.createLinear(-1, -2));
        refresh();
        updateColors();
    }

    public void prepareChange() {
        animateNext = isAttachedToWindow() && getWidth() > 0 && getHeight() > 0 && isShown()
                && !Theme.isAnimatingColor() && MessageMenuTelegramPlus.shouldAnimate();
    }

    public void refresh() {
        final boolean animate = animateNext;
        animateNext = false;
        CharSequence title = AppConfig.folderNameInHeader ? activeFolder : AppConfig.resolveMainTitle(getString(R.string.AppName));
        if (!android.text.TextUtils.equals(title, bar.getTitle())) {
            if (animate) titleChange.capture(bar::draw, false);
            else titleChange.finish();
            bar.setTitle(title);
            titleChange.start();
        }
        atBottom = AppConfig.foldersAtBottom;
        placement.set(atBottom ? 1f : 0f, !animate);
        int index = atBottom ? 2 : 1;
        if (indexOfChild(tabs) != index) {
            removeView(tabs);
            addView(tabs, index);
        }
        boolean changeStyle = displayMode != AppConfig.tabMode;
        boolean rebuild = changeStyle || hideAll != AppConfig.tabsHideAllChats;
        if (animate && changeStyle) styleChange.capture(tabs::draw, false);
        else if (rebuild) styleChange.finish();
        displayMode = AppConfig.tabMode;
        hideAll = AppConfig.tabsHideAllChats;
        if (rebuild) {
            rebuildTabs(animate && !changeStyle);
            if (changeStyle) styleChange.start();
        } else if (hideCounters != AppConfig.tabsNoUnread) {
            tabs.checkTabsCounter(animate);
        }
        hideCounters = AppConfig.tabsNoUnread;
        tabs.invalidate();
        invalidate();
    }

    private void rebuildTabs(boolean animate) {
        tabs.removeTabs();
        if (!AppConfig.tabsHideAllChats) {
            tabs.addTab(0, 0, getString(R.string.FilterAllChats), true, true, false, "💬");
        }
        tabs.addTab(1, 1, activeFolder, true, false, false, "👥");
        tabs.addTab(2, 2, getString(R.string.FilterChannels), true, false, false, "📢");
        tabs.addTab(3, 3, getString(R.string.FilterBots), true, false, false, "🤖");
        tabs.selectTabWithStableId(1);
        tabs.finishAddingTabs(animate);
    }

    @Override public void updateColors() {
        titleChange.finish();
        styleChange.finish();
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, colors));
        bar.setTitleColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors));
        bar.setItemsColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors), false);
        tabs.updateColors();
        conversation.invalidate();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (event.getY() < tabs.getY() || event.getY() >= tabs.getY() + tabs.getHeight()) return false;
            if (!tabs.getListView().canScrollHorizontally(-1) && !tabs.getListView().canScrollHorizontally(1)) return false;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        float progress = placement.set(atBottom ? 1f : 0f);
        float shift = progress - (atBottom ? 1f : 0f);
        float tabY = progress < .5f ? -progress * tabs.getHeight()
                : conversation.getHeight() + (1f - progress) * tabs.getHeight();
        tabs.setTranslationY(tabY - (atBottom ? conversation.getHeight() : 0));
        tabs.setAlpha(Math.abs(2f * progress - 1f));
        conversation.setTranslationY(-shift * tabs.getHeight());
        super.dispatchDraw(canvas);
    }

    @Override protected boolean drawChild(Canvas canvas, View child, long time) {
        MessagePreviewCrossfade change = child == bar ? titleChange : child == tabs ? styleChange : null;
        boolean changing = change != null && change.isRunning();
        if (!changing && (child != tabs || tabs.getTranslationY() == 0f)) return super.drawChild(canvas, child, time);
        int save = canvas.save();
        if (child == tabs) canvas.clipRect(0, bar.getBottom(), getWidth(), getHeight());
        boolean result;
        if (changing) {
            canvas.translate(child.getX(), child.getY());
            if (child.getAlpha() < 1f) canvas.saveLayerAlpha(0, 0, child.getWidth(), child.getHeight(), Math.round(255 * child.getAlpha()));
            change.draw(canvas, child::draw);
            result = true;
        } else {
            result = super.drawChild(canvas, child, time);
        }
        canvas.restoreToCount(save);
        return result;
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (oldWidth != width) {
            titleChange.finish();
            styleChange.finish();
        }
    }

    @Override protected void onDetachedFromWindow() {
        animateNext = false;
        titleChange.finish();
        styleChange.finish();
        placement.force(atBottom);
        super.onDetachedFromWindow();
    }
}
