/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.Premium.LimitReachedBottomSheet.TYPE_ACCOUNTS;

import org.telegram.messenger.FileLog;
import android.animation.Animator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextPaint;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ui.MainTabsManager;
import app.nimarkogram.messenger.utils.ui.MainTabsManager.TabType;
import app.nimarkogram.messenger.utils.ui.SystemTextPaint;
import android.text.style.ReplacementSpan;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;

import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.EdgeToEdgeSupportMode;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.CounterView;
import org.telegram.ui.Components.FolderDrawable;
import org.telegram.ui.Components.HintsController;
import org.telegram.ui.Components.ItemOptions;
import app.nimarkogram.messenger.preferences.BottomTabsPreferencesActivity;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.RenderNodeWithHash;
import org.telegram.ui.Components.blur3.capture.IBlur3Hash;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.GlassEngine;
import org.telegram.utils.glass.GlassSettings;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.ui.Components.glass.GlassTabView;
import org.telegram.ui.Stories.recorder.HintView2;
import org.telegram.ui.Wallet.WalletActivity;

import app.nimarkogram.messenger.feed.ChannelFeedActivity;
import app.nimarkogram.messenger.feed.NativeFeedSources;
import app.nimarkogram.messenger.feed.TimelineController;
import app.nimarkogram.messenger.notifications.InAppNotifications;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;
import java.util.List;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

public class MainTabsActivity extends ViewPagerActivity implements NotificationCenter.NotificationCenterDelegate, FactorAnimator.Target {
    public static final int TABS_COUNT = 3;

    private static final int INDEX_PROFILE = 0;
    private static final int INDEX_CHATS = 1;
    private static final int INDEX_SETTINGS = 2;
    private static final int INDEX_CALLS = 3;
    private static final int INDEX_NEWS = 4;
    private static final int INACTIVE_NEWS_MODE = -2;

    private List<MainTabsManager.Tab> pagerTabs = getPagerTabs(AppConfig.showMainTabs);
    private boolean showCallsTab;
    private boolean showTabsBar = AppConfig.showMainTabs;
    private boolean showTabTitles = AppConfig.showMainTabsTitle;
    private boolean showSearchInTabs = AppConfig.showSearchInTabs;

    private static int positionOf(List<MainTabsManager.Tab> order, TabType type) {
        for (int i = 0; i < order.size(); i++) {
            if (order.get(i).getType() == type) {
                return i;
            }
        }
        return -1;
    }

    private List<MainTabsManager.Tab> getPagerTabs(boolean showBar) {
        final List<MainTabsManager.Tab> enabled = MainTabsManager.INSTANCE.getEnabledTabsForAccount(currentAccount);
        final ArrayList<MainTabsManager.Tab> pages = new ArrayList<>(enabled);
        if (!showBar || !canMountFeed()) {
            pages.removeIf(tab -> tab.getType() == TabType.NEWS);
        }
        return pages;
    }

    private long feedOwnerUserId, feedOwnerSession;
    private int feedOwnerLoginTime;
    private boolean feedSessionRevoked;

    private boolean canMountFeed() {
        return !feedSessionRevoked && currentAccount == UserConfig.selectedAccount
                && InAppNotifications.isCurrent(currentAccount, feedOwnerUserId, feedOwnerSession)
                && getUserConfig().loginTime == feedOwnerLoginTime;
    }

    private void revokeFeedTab() {
        finishNewsModeMotion();
        feedSessionRevoked = true;
        dropFragmentAtPosition(INACTIVE_NEWS_MODE);
        final int position = posNews();
        if (position < 0) return;
        final boolean newsBound = viewPager != null ? viewPager.isPositionBound(position)
                : getSelectedFragmentPosition() == position;
        syncFragmentsWithSettings(newsBound);
    }

    private int posNews() {
        return positionOf(pagerTabs, TabType.NEWS);
    }

    private int posFeed() {
        int position = posNews();
        FragmentState state = fragmentsArr.get(position);
        return state != null && state.fragment instanceof ChannelFeedActivity ? position : -1;
    }

    private boolean modeAvailable(BaseFragment child) {
        if (!canMountFeed()) return false;
        if (child instanceof NewsActivity news) {
            return MainTabsManager.INSTANCE.isNewsAvailable(currentAccount)
                    && news.isAwaitingAccess() == !getMessagesController().newsFeedAllowed();
        }
        return child instanceof ChannelFeedActivity && MainTabsManager.INSTANCE.isFeedEnabled(currentAccount);
    }

    public boolean hasNewsModeChoice() {
        return !lifecycleDestroyed && !isFinished && showTabsBar && canMountFeed()
                && MainTabsManager.INSTANCE.isFeedEnabled(currentAccount) && MainTabsManager.INSTANCE.isNewsAvailable(currentAccount);
    }

    private NewsModeMotion newsModeMotion;

    public boolean isNewsSourceTransitionRunningForNotifications() {
        return newsModeMotion != null;
    }
    private NewsModeGesture sourceGesture;

    BaseFragment boundNewsSource() {
        int position = posNews();
        FragmentState state = position < 0 ? null : fragmentsArr.get(position);
        return state == null ? null : state.fragment;
    }

    BaseFragment retainableNewsSource() {
        BaseFragment page = boundNewsSource();
        return page != null && page.getCurrentAccount() == currentAccount && modeAvailable(page) ? page : null;
    }

    float getNewsModePosition() {
        if (newsModeMotion != null) return newsModeMotion.position;
        BaseFragment page = boundNewsSource();
        if (page instanceof ChannelFeedActivity) return 0f;
        if (page instanceof NewsActivity) return 1f;
        return MainTabsManager.INSTANCE.isNewsModeSelected(currentAccount) ? 1f : 0f;
    }

    NewsModeMotion settlingNewsMotion() {
        return newsModeMotion != null && newsModeMotion.settling() ? newsModeMotion : null;
    }

    boolean blocksNewsToolbarTouch(MotionEvent e) {
        NewsModeMotion motion = newsModeMotion;
        if (motion == null || !motion.hitsToolbar(e.getRawX(), e.getRawY())) return false;
        motion.finishIfToolbarReadyForTouch();
        return newsModeMotion == motion;
    }

    @Override protected void drawPageChrome(FrameLayout page, Canvas canvas) {
        if (newsModeMotion != null && newsModeMotion.frame == page) newsModeMotion.drawToolbar(canvas);
    }

    private boolean ownsNewsSource(BaseFragment from) {
        return from != null && from == boundNewsSource() && from == getCurrentVisibleFragment()
                && hasNewsModeChoice() && !isPaused() && from.getCurrentAccount() == currentAccount
                && modeAvailable(from) && !from.isFinished && getParentLayout() != null
                && getParentLayout().getLastFragment() == this && getParentLayout().canRebuildFragmentViewsNow()
                && viewPager != null && !viewPager.isPageTransitionRunning() && from.getVisibleDialog() == null;
    }

    private boolean canSwitchNewsSource(BaseFragment from) {
        if (!ownsNewsSource(from)) return false;
        if (from instanceof ChannelFeedActivity feed) return feed.canChangeNewsMode();
        return from instanceof NewsActivity page && page.canChangeNewsMode();
    }

    BaseFragment newsGestureSource(MotionEvent down, android.graphics.Rect rect) {
        BaseFragment source = boundNewsSource();
        if (!ownsNewsSource(source) || source == feedOverlayOwner || source.getFragmentView() == null
                || !viewPager.getGlobalVisibleRect(rect)) return null;
        int x = (int) down.getRawX(), y = (int) down.getRawY();
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(viewPager);
        androidx.core.graphics.Insets edges = insets == null ? androidx.core.graphics.Insets.NONE
                : insets.getInsets(WindowInsetsCompat.Type.systemGestures());
        if (!rect.contains(x, y) || x < rect.left + Math.max(dp(16), edges.left)
                || x >= rect.right - Math.max(dp(16), edges.right)) return null;
        if (tabsViewWrapper != null && tabsViewWrapper.isShown() && tabsViewWrapper.getAlpha() > .01f
                && tabsViewWrapper.getGlobalVisibleRect(rect) && rect.contains(x, y)) return null;
        View bar = source instanceof TabFragmentDelegate tab ? tab.getNewsSourceToolbar() : null;
        if (bar == null || bar.isShown() && bar.getGlobalVisibleRect(rect) && rect.contains(x, y)) return null;
        return source;
    }

    boolean canDragNewsSource(BaseFragment source, MotionEvent down, boolean towardNews, int physicalDirection) {
        if (!canSwitchNewsSource(source) || newsModeMotion == null && (source instanceof NewsActivity) == towardNews) return false;
        return source instanceof TabFragmentDelegate page && page.canParentTabsSlide(down, physicalDirection > 0);
    }

    private boolean sourceContentCanYield(BaseFragment source, MotionEvent event, boolean forward) {
        if (source instanceof ChannelFeedActivity feed) return feed.canSlideSourceContent(event);
        return source instanceof TabFragmentDelegate page && page.canParentTabsSlide(event, forward);
    }

    boolean canLeaveSourceForDock(NewsModeMotion motion, boolean newsEdge, boolean forward, MotionEvent event) {
        return permitsNewsModeMotion(motion) && getVisualSwipeTarget(posNews(), forward) >= 0
                && sourceContentCanYield(newsEdge ? motion.news : motion.personal, event, forward);
    }

    boolean canEnterSourceFromDock(int position, boolean forward, MotionEvent event) {
        BaseFragment source = boundNewsSource();
        return position == posNews() && source != null && !source.isFinished && hasNewsModeChoice() && !isPaused()
                && source.getCurrentAccount() == currentAccount && modeAvailable(source) && source.getVisibleDialog() == null
                && getParentLayout() != null && getParentLayout().getLastFragment() == this && getParentLayout().canRebuildFragmentViewsNow()
                && (forward != LocaleController.isRTL) != (source instanceof NewsActivity)
                && sourceContentCanYield(source, event, forward);
    }

    boolean canContinueNewsSwipe(NewsActivity source, boolean forward) {
        if (viewPager == null || viewPager.isPageTransitionRunning() || newsModeMotion != null || lifecycleDestroyed
                || source != boundNewsSource() || source != getCurrentVisibleFragment() || isPaused()
                || source.isFinished || source.getCurrentAccount() != currentAccount || source.getVisibleDialog() != null
                || getParentLayout() == null || getParentLayout().getLastFragment() != this
                || !getParentLayout().canRebuildFragmentViewsNow() || !modeAvailable(source)) return false;
        return hasNewsModeChoice() && forward == LocaleController.isRTL
                || getVisualSwipeTarget(posNews(), forward) >= 0;
    }

    boolean continueNewsSwipe(NewsActivity source, MotionEvent event, float overflowX, android.view.VelocityTracker history) {
        final boolean forward = overflowX < 0f;
        if (!canContinueNewsSwipe(source, forward) || history == null) return false;
        viewPager.discardUnclaimedDrag();
        final boolean inward = hasNewsModeChoice() && forward == LocaleController.isRTL;
        final int[] location = new int[2];
        viewPager.getLocationOnScreen(location);
        MotionEvent dockEvent = MotionEvent.obtain(event);
        dockEvent.offsetLocation(event.getRawX() - location[0] - event.getX(),
                event.getRawY() - location[1] - event.getY());
        final boolean moved;
        try {
            moved = inward ? sourceGesture != null && sourceGesture.enterFromPager(dockEvent, overflowX, history)
                    : viewPager.beginDragPastChild(dockEvent, overflowX, history);
        } finally {
            dockEvent.recycle();
        }
        if (moved) {
            if (inward && event.getActionMasked() == MotionEvent.ACTION_MOVE) viewPager.continueAdjacentTouchFromChild();
            viewPager.requestDisallowInterceptTouchEvent(false);
            if (viewPager.getParent() != null) viewPager.getParent().requestDisallowInterceptTouchEvent(true);
        }
        return moved;
    }

    private BaseFragment createNewsSource(boolean official) {
        if (official) {
            NewsActivity news = new NewsActivity(!getMessagesController().newsFeedAllowed());
            news.setCurrentAccount(currentAccount);
            news.setNewsModeHost(this);
            return news;
        }
        ChannelFeedActivity feed = new ChannelFeedActivity(currentAccount);
        feed.setMainTabsHost(this);
        feed.setMainTabsBottomInset(getFeedBottomInset());
        return feed;
    }

    private FragmentState otherNewsSource(BaseFragment current) {
        return inactiveNewsSource(current instanceof ChannelFeedActivity);
    }

    private FragmentState inactiveNewsSource(boolean newsWanted) {
        FragmentState state = fragmentsArr.get(INACTIVE_NEWS_MODE);
        if (state != null && (state.fragment.getCurrentAccount() != currentAccount || state.fragment.isFinished
                || (state.fragment instanceof NewsActivity) != newsWanted || !modeAvailable(state.fragment))) {
            dropFragmentAtPosition(INACTIVE_NEWS_MODE);
            state = null;
        }
        if (state == null) {
            BaseFragment other = createNewsSource(newsWanted);
            if (other instanceof NewsActivity news) news.setModeParked(true);
            putFragmentAtPosition(INACTIVE_NEWS_MODE, other);
            state = fragmentsArr.get(INACTIVE_NEWS_MODE);
        }
        return state;
    }

    public void prepareAdjacentNewsSourceAfterDraw(BaseFragment source) {
        View visible = source.getFragmentView();
        if (visible == null || !hasNewsModeChoice()) return;
        if (source instanceof NewsActivity) {
            scheduleCachedFeedPreparation();
            return;
        }
        OneShotPreDrawListener.add(visible, () -> android.os.Looper.myQueue().addIdleHandler(() -> {
            if (source.getFragmentView() == visible && visible.isAttachedToWindow() && visible.isShown()
                    && newsModeMotion == null && (sourceGesture == null || !sourceGesture.hasActiveTouch())
                    && canSwitchNewsSource(source) && visible.getParent() == viewPager.getViewPages()[0]) {
                FragmentState state = otherNewsSource(source);
                if (state.fragment.getFragmentView() == null) {
                    BaseFragment prepared = prepareFragmentView(INACTIVE_NEWS_MODE, visible.getContext());
                    if (prepared == state.fragment) applyPageInsets(prepared.getFragmentView());
                }
                View sibling = state.fragment.getFragmentView();
                if (sibling != null && !sibling.isLaidOut() && visible.getWidth() > 0 && visible.getHeight() > 0) {
                    sibling.measure(View.MeasureSpec.makeMeasureSpec(visible.getWidth(), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(visible.getHeight(), View.MeasureSpec.EXACTLY));
                    sibling.layout(0, 0, visible.getWidth(), visible.getHeight());
                }
            }
            return false;
        }));
        visible.postInvalidateOnAnimation();
    }

    NewsModeMotion startNewsModeMotion(BaseFragment from) {
        if (!canSwitchNewsSource(from)) return null;
        if (newsModeMotion != null) {
            if (permitsNewsModeMotion(newsModeMotion)) return newsModeMotion;
            finishNewsModeMotion();
        }
        View current = from.getFragmentView();
        if (!(from instanceof TabFragmentDelegate sourcePage) || sourcePage.getNewsSourceToolbar() == null) return null;
        if (current == null || !current.isLaidOut() || !current.isShown()
                || !(current.getParent() instanceof FrameLayout frame) || frame != viewPager.getViewPages()[0]
                || frame.getWidth() == 0) return null;
        ActionBar bar = from.getActionBar();
        if (bar != null && bar.shouldAddToContainer() && bar.getParent() == frame && bar.getVisibility() == View.VISIBLE) return null;
        FragmentState otherState = otherNewsSource(from);
        BaseFragment other = prepareFragmentView(INACTIVE_NEWS_MODE, frame.getContext());
        if (other == null || !ownsNewsSource(from) || fragmentsArr.get(INACTIVE_NEWS_MODE) != otherState
                || other != otherState.fragment || !modeAvailable(other)) return null;
        View incoming = other.getFragmentView();
        if (incoming.getParent() != null || other.getActionBar() != null && other.getActionBar().shouldAddToContainer()
                && other.getActionBar().getVisibility() == View.VISIBLE) return null;
        NewsModeMotion motion = new NewsModeMotion(this, from, other, frame);
        newsModeMotion = motion;
        boolean attached = false;
        try {
            motion.attach(other);
            applyPageInsets(incoming);
            onFragmentViewBound(other);
            attached = permitsNewsModeMotion(motion);
            return attached ? motion : null;
        } finally {
            if (!attached) motion.finish();
        }
    }

    boolean permitsNewsModeMotion(NewsModeMotion motion) {
        BaseFragment active = boundNewsSource();
        FragmentState parked = fragmentsArr.get(INACTIVE_NEWS_MODE);
        return newsModeMotion == motion && ownsNewsSource(active) && motion.contains(active)
                && parked != null && parked.fragment != active && motion.contains(parked.fragment)
                && !parked.fragment.isFinished && parked.fragment.getCurrentAccount() == currentAccount
                && modeAvailable(parked.fragment) && motion.frame.isAttachedToWindow()
                && motion.personal.getFragmentView().getParent() == motion.frame && motion.news.getFragmentView().getParent() == motion.frame;
    }

    void onNewsModeMotionFinished(NewsModeMotion motion) {
        if (newsModeMotion == motion) {
            newsModeMotion = null;
            updateSourceTabProgress(getNewsModePosition());
            if (boundNewsSource() instanceof ChannelFeedActivity feed) feed.onFeedNavigationSettled();
            scheduleCachedFeedPreparation();
        }
    }

    void finishNewsModeMotion() {
        if (newsModeMotion != null) newsModeMotion.finish();
    }

    void commitNewsMode(NewsModeMotion motion, boolean news) {
        if (newsModeMotion == motion) publishNewsSource(news, false);
    }

    private void publishNewsSource(boolean news, boolean rebind) {
        int position = posNews();
        FragmentState shown = fragmentsArr.get(position), next = fragmentsArr.get(INACTIVE_NEWS_MODE);
        if (shown == null || next == null || (shown.fragment instanceof NewsActivity) == news
                || (next.fragment instanceof NewsActivity) != news || !modeAvailable(next.fragment)) return;
        BaseFragment from = shown.fragment;
        if (from instanceof NewsActivity page) page.setModeParked(true);
        if (rebind) {
            AndroidUtilities.removeFromParent(from.getFragmentView());
            ActionBar bar = from.getActionBar();
            if (bar != null && bar.shouldAddToContainer()) AndroidUtilities.removeFromParent(bar);
        }
        fragmentsArr.put(INACTIVE_NEWS_MODE, shown);
        fragmentsArr.put(position, next);
        MainTabsManager.INSTANCE.setNewsModeSelected(currentAccount, news);
        refreshSourceTabTitle();
        if (next.fragment instanceof NewsActivity page) page.setModeParked(false);
        feedOverlayOwner = null;
        feedBottomPanelProgress = 0f;
        pendingChatsSearch = false;
        if (rebind) {
            rebindSelectedFragment(position);
        } else {
            checkFragmentsVisibility();
            onFragmentViewBound(next.fragment);
        }
        if (tabs != null) selectTab(position, false);
        updatePageTabControls();
        checkUi_tabsPosition();
        updateNewsModeSurface();
        checkSystemBarColors();
    }

    public void selectNewsMode(BaseFragment from, boolean official) {
        if (!canSwitchNewsSource(from) || (from instanceof NewsActivity) == official) return;
        NewsModeMotion motion = startNewsModeMotion(from);
        if (motion != null) motion.release(official);
        else if (canSwitchNewsSource(from)) {
            otherNewsSource(from);
            publishNewsSource(official, true);
        }
    }

    private void updateNewsModeSelector(FragmentState state) {
        if (state == null) return;
        if (state.fragment instanceof ChannelFeedActivity feed) feed.refreshNewsModeSelector();
        if (state.fragment instanceof NewsActivity news) news.refreshNewsModeSelector();
    }

    private int posProfile() {
        return positionOf(pagerTabs, TabType.PROFILE);
    }

    private int posChats() {
        return positionOf(pagerTabs, TabType.CHATS);
    }

    private int posSettings() {
        return positionOf(pagerTabs, TabType.SETTINGS);
    }

    private TabType tabTypeAt(int position) {
        return position >= 0 && position < pagerTabs.size() ? pagerTabs.get(position).getType() : null;
    }

    private int indexToPosition(int index) {
        switch (index) {
            case INDEX_PROFILE:  return posProfile();
            case INDEX_CHATS:    return posChats();
            case INDEX_NEWS:     return posNews();
            case INDEX_SETTINGS:
            case INDEX_CALLS:    return posSettings();
            default:             return -1;
        }
    }

    private boolean visualDirectionMismatchesPager(int tappedTabIndex, int targetPagerPosition, int currentPagerPosition) {
        if (tabsView == null || tabs == null) return false;
        GlassTabView currentTab = null;
        for (int i = 0; i < tabs.length; i++) {
            if (i == tappedTabIndex) continue;
            if (tabs[i] == null || tabs[i].getParent() != tabsView) continue;
            if (tabs[i].getVisibility() != View.VISIBLE) continue;
            if (indexToPosition(i) == currentPagerPosition) {
                currentTab = tabs[i];
                break;
            }
        }
        if (currentTab == null) return false;
        final float tappedCenter = tabs[tappedTabIndex].getX() + tabs[tappedTabIndex].getWidth() / 2f;
        final float currentCenter = currentTab.getX() + currentTab.getWidth() / 2f;
        if (tappedCenter == currentCenter) return false;
        final boolean visualForward = tappedCenter > currentCenter;
        final boolean pagerForward = targetPagerPosition > currentPagerPosition;
        return visualForward != pagerForward;
    }

    private int getVisualSwipeTarget(int current, boolean physicalForward) {
        if (!showTabsBar || tabsView == null || tabs == null) return -1;
        GlassTabView currentTab = null;
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i] != null && indexToPosition(i) == current && tabs[i].getParent() == tabsView && tabs[i].getVisibility() == View.VISIBLE) {
                currentTab = tabs[i];
                break;
            }
        }
        if (currentTab == null || currentTab.getWidth() == 0) return -1;
        final float center = currentTab.getX() + currentTab.getWidth() / 2f;
        int target = -1;
        float nearest = Float.MAX_VALUE;
        for (int i = 0; i < tabs.length; i++) {
            final GlassTabView tab = tabs[i];
            final int position = indexToPosition(i);
            if (tab == null || position < 0 || position == current || tab.getParent() != tabsView || tab.getVisibility() != View.VISIBLE || tab.getWidth() == 0) continue;
            final float otherCenter = tab.getX() + tab.getWidth() / 2f;
            final float distance = physicalForward ? otherCenter - center : center - otherCenter;
            if (distance > 0 && distance < nearest) {
                nearest = distance;
                target = position;
            }
        }
        return target;
    }

    private static final int ANIMATOR_ID_TABS_VISIBLE = 0;
    private final BoolAnimator animatorTabsVisible = new BoolAnimator(ANIMATOR_ID_TABS_VISIBLE,
        this, CubicBezierInterpolator.EASE_OUT_QUINT, 380, true);


    private IUpdateLayout updateLayout;

    private UpdateLayoutWrapper updateLayoutWrapper;
    private FrameLayout tabsViewWrapper;
    private MainTabsLayout tabsView;
    private BlurredBackgroundDrawable tabsViewBackground;
    private FadeView fadeView;

    private LinearLayout tabsContainer;
    private GlassTabView searchButton;
    private BlurredBackgroundDrawable searchButtonBackground;

    public MainTabsActivity() {
        super();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            iBlur3SourceTabGlass = createTabSource(false);
            iBlur3SourceTabFrosted = createTabSource(true);
        } else {
            iBlur3SourceTabGlass = null;
            iBlur3SourceTabFrosted = null;
        }

        iBlur3SourceColor = new GlassSourceColor();


        Bulletin.Delegate delegate = new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                return navigationBarHeight + (showTabsBar ? dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_MARGIN) : 0);
            }
        };

        Bulletin.addDelegate(this, delegate);
        Bulletin.addDelegate(contentView, delegate);
    }

    private boolean locateTabGlassPage(View view) {
        return positionTabGlassPage(view)
                && fragmentPosition.intersects(0, 0, contentView.getWidth(), contentView.getHeight());
    }

    private boolean positionTabGlassPage(View view) {
        return view != null && view.getParent() != null && view.isShown() && view.getAlpha() > 0f
                && ViewPositionWatcher.computeRectInParent(view, contentView, fragmentPosition);
    }

    private GlassSourceRenderNode visibleTabGlassSource(BaseFragment page, boolean frosted) {
        if (!(page instanceof TabFragmentDelegate delegate) || !locateTabGlassPage(page.fragmentView)) return null;
        return frosted ? delegate.getFrostedGlassSource() : delegate.getGlassSource();
    }

    @RequiresApi(api = Build.VERSION_CODES.S)
    private GlassSourceRenderNode createTabSource(boolean frosted) {
        final GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        source.setupRenderer(new RenderNodeWithHash.Renderer() {
            @Override
            public void renderNodeCalculateHash(IBlur3Hash hash) {
                hash.add(getTabGlassBackgroundColor());
                hash.add(SharedConfig.chatBlurEnabled());
                for (int i = 0; i < fragmentsArr.size(); i++) {
                    BaseFragment page = fragmentsArr.valueAt(i).fragment;
                    GlassSourceRenderNode pageSource = visibleTabGlassSource(page, frosted);
                    if (pageSource == null) continue;
                    hash.add(page.getClassGuid());
                    hash.add(System.identityHashCode(pageSource));
                    hash.addF(fragmentPosition.left);
                    hash.addF(fragmentPosition.top);
                    hash.addF(fragmentPosition.right);
                    hash.addF(fragmentPosition.bottom);
                }
            }

            @Override
            public void renderNodeUpdateDisplayList(Canvas canvas) {
                canvas.drawColor(getTabGlassBackgroundColor());
                for (int i = 0; i < fragmentsArr.size(); i++) {
                    BaseFragment page = fragmentsArr.valueAt(i).fragment;
                    GlassSourceRenderNode pageSource = visibleTabGlassSource(page, frosted);
                    if (pageSource == null) continue;
                    canvas.save();
                    canvas.clipRect(fragmentPosition);
                    canvas.translate(fragmentPosition.left, fragmentPosition.top);
                    pageSource.draw(canvas, 0, 0, fragmentPosition.width(), fragmentPosition.height());
                    canvas.restore();
                }
            }
        });
        return source;
    }

    @Override
    protected FrameLayout createContentView(Context context) {
        return new FrameLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) feedPreparationTouch = true;
                try {
                    return super.dispatchTouchEvent(event);
                } finally {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        feedPreparationTouch = false;
                        scheduleCachedFeedPreparation();
                    }
                }
            }

            @Override protected void onDetachedFromWindow() {
                if (contentView == this) {
                    feedPreparationTouch = false;
                    cachedFeedPageReady = false;
                    if (feedPreparationRoot == this) feedPreparationRoot = null;
                    if (feedWarmupRoot == this) feedWarmupRoot = null;
                    finishNewsModeMotion();
                    if (sourceGesture != null) sourceGesture.reset();
                }
                super.onDetachedFromWindow();
            }

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                checkUi_tabsPosition();
                checkUi_fadeView();
                blur3_updateFragmentsGlass();
            }

            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                final int color = getEstBackgroundColor();
                if (insetLeft != 0) {
                    canvas.drawRect(0, 0, insetLeft, getHeight(), Theme.fillingPaint(color));
                }
                if (insetRight != 0) {
                    canvas.drawRect(getWidth() - insetRight, 0, getWidth(), getHeight(), Theme.fillingPaint(color));
                }

                blur3_updateFadeColors(color);
                super.dispatchDraw(canvas);
                blur3_invalidateBlur();
            }
        };
    }

    public int getNavigationBackgroundColor() {
        return ColorUtils.setAlphaComponent(getEstBackgroundColor(), 255);
    }

    private int getTabGlassBackgroundColor() {
        final int background = getSharedNewsDockVisibility() > 0f ? getSharedNewsDockColor()
                : getThemedColor(Theme.key_windowBackgroundWhite);
        return ColorUtils.blendARGB(background,
                getThemedColor(Theme.key_chat_wallpaper), getPersonalFeedSurfaceVisibility());
    }

    private int getEstBackgroundColor() {
        final float shared = getSharedNewsDockVisibility();
        if (shared >= 1f) return getSharedNewsDockColor();
        final float white = viewPager == null ? 1f : Math.min(1f, shared
                + getPageVisibility(posChats()));
        final int background = ColorUtils.blendARGB(getThemedColor(Theme.key_windowBackgroundGray),
                getThemedColor(Theme.key_windowBackgroundWhite), white);
        return ColorUtils.blendARGB(background, getThemedColor(Theme.key_chat_wallpaper), getPersonalFeedSurfaceVisibility());
    }

    private float getPersonalFeedSurfaceVisibility() {
        final int index = posNews();
        if (index < 0 || !MainTabsManager.INSTANCE.isFeedEnabled(currentAccount) || !canMountFeed()) return 0f;
        if (hasSharedNewsDock()) return 0f;
        final float visibility = getPageVisibility(index);
        if (visibility <= 0f) return 0f;
        return visibility * (1f - Math.max(0f, Math.min(1f, getNewsModePosition())));
    }

    private boolean hasSharedNewsDock() {
        return hasNewsModeChoice() && posNews() >= 0;
    }

    private float getSharedNewsDockVisibility() {
        return viewPager != null && hasSharedNewsDock() ? getPageVisibility(posNews()) : 0f;
    }

    private int getSharedNewsDockColor() {
        return ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundWhite), 255);
    }

    private static boolean isNewsDockPage(BaseFragment fragment) {
        return fragment instanceof ChannelFeedActivity || fragment instanceof NewsActivity;
    }

    private static class FadeView extends View implements ItemOptions.ScrimOverlay {
        private final Paint paint = new Paint();
        private final int[] stops = new int[4];
        private int color;
        private float shift, opacity;

        FadeView(Context context) {
            super(context);
        }

        void setColor(int color) {
            setSurface(color, shift, opacity);
        }

        void setSurface(int color, float shift, float opacity) {
            if (this.color == color && this.shift == shift && this.opacity == opacity) return;
            this.color = color;
            this.shift = shift;
            this.opacity = opacity;
            if (opacity > 0f) {
                final int alpha = color >>> 24;
                stops[0] = ColorUtils.setAlphaComponent(color, 0);
                stops[1] = ColorUtils.setAlphaComponent(color, Math.round(0x60 * alpha / 285 * opacity));
                stops[2] = ColorUtils.setAlphaComponent(color, Math.round(0xB0 * alpha / 285 * opacity));
                stops[3] = ColorUtils.setAlphaComponent(color, Math.round(0xE8 * alpha / 285 * opacity));
                paint.setShader(new LinearGradient(0, shift, 0, shift + dp(60), stops, null, Shader.TileMode.CLAMP));
            }
            invalidate();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (opacity > 0f) canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        }

        @Override public boolean hasOverlappingRendering() {
            return false;
        }
    }

    private boolean tabletLayout;
    public void updateLayout() {
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        finishNewsModeMotion();
        dismissDockMenu();
        super.onConfigurationChanged(newConfig);
        updateLayout();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        TimelineController.releaseStartupPages(currentAccount);
        final int position = posProfile();
        if (viewPager != null && position >= 0 && viewPager.getCurrentPosition() != position
                && viewPager.getNextPosition() != position && viewPager.getPositionVisibility(position) == 0) {
            dropFragmentAtPosition(position);
        }
    }

    @Override
    public void onResume() {
        syncFragmentsWithSettings();
        super.onResume();
        blur3_updateColors();
        checkUnreadCount(true);

        showAccountChangeHint();
        scheduleFeedReaderWarmup(fragmentView);
    }

    @Override
    public void onPause() {
        pendingTabSearch = false;
        finishNewsModeMotion();
        dismissDockMenu();
        super.onPause();
        if (accountSwitchHint != null) {
            accountSwitchHint.hide();
        }
    }

    @Override
    public View createView(Context context) {
        syncFragmentsWithSettings();
        super.createView(context);
        tabletLayout = false;

        viewPager.setSwipeTargetResolver(this::getVisualSwipeTarget);
        sourceGesture = new NewsModeGesture(this, viewPager, android.view.ViewConfiguration.get(context));
        viewPager.setAdjacentGesture(sourceGesture);

        tabsView = new MainTabsLayout(context, resourceProvider);
        tabsView.setFitNavigationLabels(true);
        tabsView.setClipChildren(false);
        tabsView.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4));
        tabsView.setMaxWidth(dp(328 + DialogsActivity.MAIN_TABS_MARGIN * 2));

        tabs = new GlassTabView[INDEX_NEWS + 1];
        tabs[INDEX_PROFILE] = GlassTabView.createAvatar(context, resourceProvider, currentAccount, R.string.MainTabsProfile);
        tabs[INDEX_CHATS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CHATS, R.string.MainTabsChats);
        tabs[INDEX_SETTINGS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.SETTINGS, R.string.Settings);
        tabs[INDEX_CALLS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CALLS, R.string.MainTabsCalls);
        tabs[INDEX_NEWS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.NEWS, getActiveSourceTabTitle());
        refreshSourceTabTitle();
        bindSourceTabActions(tabs[INDEX_NEWS]);
        bindDockMenuTab(tabs[INDEX_CHATS], R.string.FilterChoose, this::openFoldersSelector);
        updateChatFolderAction();
        tabs[INDEX_CALLS].setOnLongClickListener(this::openCallsSelector);
        bindDockMenuTab(tabs[INDEX_PROFILE], R.string.AccDescrShowAccounts, this::openAccountSelector);

        tabsView.addTabToIgnoreClick(tabs[INDEX_CHATS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_NEWS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_PROFILE]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_CALLS]);

        for (int index = 0; index < tabs.length; index++) {
            final GlassTabView view = tabs[index];

            final int tabIndex = index;
            tabs[index].setOnClickListener(v -> {
                pendingTabSearch = false;
                if (tabIndex != INDEX_CHATS) {
                    pendingChatsSearch = false;
                }
                if (viewPager.isManualScrolling() || viewPager.isTouch()) {
                    return;
                }

                final int position = indexToPosition(tabIndex);
                if (position < 0 || position >= getFragmentsCount()) {
                    return;
                }

                if (viewPager.getCurrentPosition() == position) {
                    final BaseFragment fragment = getCurrentVisibleFragment();
                    if (fragment instanceof MainTabsActivity.TabFragmentDelegate) {
                        ((MainTabsActivity.TabFragmentDelegate) fragment).onParentScrollToTop();
                    }
                    return;
                }

                selectTab(position, true);
                Boolean forwardVisual = null;
                if (tabsView != null) {
                    int currentPos = viewPager.getCurrentPosition();
                    GlassTabView currentTab = null;
                    for (int j = 0; j < tabs.length; j++) {
                        if (tabs[j] != null && indexToPosition(j) == currentPos
                                && tabs[j].getVisibility() == View.VISIBLE
                                && tabs[j].getParent() == tabsView) {
                            currentTab = tabs[j];
                            break;
                        }
                    }
                    if (currentTab != null) {
                        float currentCenter = currentTab.getX() + currentTab.getWidth() / 2f;
                        float tappedCenter = view.getX() + view.getWidth() / 2f;
                        if (currentCenter != tappedCenter) {
                            forwardVisual = tappedCenter > currentCenter;
                        }
                    }
                }
                viewPager.scrollToPosition(position, forwardVisual);
            });

            view.useNavigationLabel();
            tabsView.addView(tabs[index]);
            tabsView.setViewVisible(view, true, false);
            tabs[index].setTitleVisible(showTabTitles);
        }
        applyEditorTabsVisibility(false);

        selectTab(viewPager.getCurrentPosition(), false);

        iBlur3SourceColor.setColor(getEstBackgroundColor());

        final ViewPositionWatcher viewPositionWatcher = new ViewPositionWatcher(contentView);

        BlurredBackgroundDrawableViewFactory iBlur3FactoryGlass = new BlurredBackgroundDrawableViewFactory(
            iBlur3SourceTabGlass != null ? iBlur3SourceTabGlass : iBlur3SourceColor,
            iBlur3SourceTabFrosted != null ? iBlur3SourceTabFrosted : iBlur3SourceColor,
            iBlur3SourceColor);
        iBlur3FactoryGlass.setSourceRootView(viewPositionWatcher, contentView);
        iBlur3FactoryGlass.setLiquidGlassEffectAllowed(true);

        tabsViewBackground = iBlur3FactoryGlass.create(tabsView, BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
        tabsViewBackground.setRadius(dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f));
        tabsViewBackground.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f));
        tabsView.setBackground(tabsViewBackground);

        fadeView = new FadeView(context);

        contentView.addView(fadeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.BOTTOM));

        tabsViewWrapper = new FrameLayout(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() != MotionEvent.ACTION_CANCEL
                        && (feedOverlayOwner != null || feedBottomPanelProgress > 0f)) return false;
                return super.dispatchTouchEvent(event);
            }
        };
        tabsViewWrapper.setOnClickListener(v -> {});
        tabsViewWrapper.setClipToPadding(false);
        tabsContainer = new LinearLayout(context);
        tabsContainer.setOrientation(LinearLayout.HORIZONTAL);
        tabsContainer.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
        tabsContainer.addView(tabsView);

        searchButton = GlassTabView.createStaticTab(context, resourceProvider,
                R.drawable.outline_header_search, R.string.Search, false);
        searchButton.setOnClickListener(v -> onSearchButtonClick());
        searchButton.setOnLongClickListener(v -> {
            app.nimarkogram.messenger.utils.chats.ChatMenuInjector.openArchivedChats(this);
            return true;
        });
        searchButtonBackground = iBlur3FactoryGlass.create(
                searchButton, BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
        searchButtonBackground.setRadius(dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f));
        searchButtonBackground.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f));
        searchButton.setBackground(searchButtonBackground);

        int searchSize = DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS;
        tabsContainer.addView(searchButton,
                LayoutHelper.createLinear(searchSize, searchSize, -8f, 0f, 0f, 0f));
        tabsViewWrapper.addView(tabsContainer);
        updateSearchInTabsLayout();
        tabsViewWrapper.setVisibility(showTabsBar && !hiddenByOverlay ? View.VISIBLE : View.GONE);
        contentView.addView(tabsViewWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateLayoutWrapper = new UpdateLayoutWrapper(context);
        contentView.addView(updateLayoutWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateLayout = ApplicationLoader.applicationLoaderInstance.takeUpdateLayout(getParentActivity(), updateLayoutWrapper);
        if (updateLayout != null) {
            updateLayout.updateAppUpdateViews(currentAccount, false);
        }

        updateLayout();
        checkUi_tabsPosition();
        checkUnreadCount(false);
        scheduleFeedReaderWarmup(contentView);
        return contentView;
    }

    private static boolean feedReaderWarmupStarted;
    private View feedWarmupRoot;

    private void scheduleFeedReaderWarmup(View root) {
        if (root == null || feedWarmupRoot == root || !canPrepareFeedReader()) return;
        feedWarmupRoot = root;
        final Runnable request = () -> {
            if (feedWarmupRoot != root) return;
            feedWarmupRoot = null;
            if (fragmentView != root || !root.isAttachedToWindow() || !canPrepareFeedReader()
                    || isPageTransitionRunning() || getCurrentVisibleFragment() instanceof ChannelFeedActivity) return;
            NativeFeedSources.warmSelected(currentAccount);
            TimelineController.warmStartupPages(currentAccount, this::onCachedFeedPageReady);
            if (feedReaderWarmupStarted) return;
            feedReaderWarmupStarted = true;
            Thread worker = new Thread(ChatActivityContainer::prepareFeedReaderClasses, "Feed reader warmup");
            worker.start();
        };
        if (root.isLaidOut()) root.post(request);
        else OneShotPreDrawListener.add(root, () -> root.post(request));
    }

    private View feedPreparationRoot;
    private boolean feedPreparationTouch;
    private boolean cachedFeedPageReady;

    private void onCachedFeedPageReady() {
        cachedFeedPageReady = true;
        scheduleCachedFeedPreparation();
    }

    private void scheduleCachedFeedPreparation() {
        final View root = fragmentView;
        if (!cachedFeedPageReady || root == null || feedPreparationRoot == root || !canPrepareCachedFeed(root)) return;
        feedPreparationRoot = root;
        android.os.Looper.myQueue().addIdleHandler(() -> {
            if (feedPreparationRoot == root) {
                feedPreparationRoot = null;
                if (canPrepareCachedFeed(root)) {
                    cachedFeedPageReady = false;
                    if (TimelineController.hasReadyStartupPage(currentAccount)) prepareCachedFeed(root);
                }
            }
            return false;
        });
    }

    private boolean canPrepareCachedFeed(View root) {
        return fragmentView == root && root.isAttachedToWindow() && canPrepareFeedReader()
                && !feedPreparationTouch && viewPager != null && !isPageTransitionRunning() && newsModeMotion == null
                && (sourceGesture == null || !sourceGesture.hasActiveTouch())
                && !(getCurrentVisibleFragment() instanceof ChannelFeedActivity)
                && getParentLayout() != null && getParentLayout().getLastFragment() == this
                && getParentLayout().canRebuildFragmentViewsNow();
    }

    private void prepareCachedFeed(View root) {
        final int feedPosition = MainTabsManager.INSTANCE.isNewsModeSelected(currentAccount)
                ? INACTIVE_NEWS_MODE : posNews();
        if (feedPosition == INACTIVE_NEWS_MODE) {
            if (!hasNewsModeChoice()) return;
            inactiveNewsSource(false);
        }
        final FragmentState state = fragmentsArr.get(feedPosition);
        if (state != null && state.fragment instanceof ChannelFeedActivity feed && feed.getFragmentView() != null) {
            if (feed.getFragmentView().getParent() == null) {
                applyPageInsets(feed.getFragmentView());
                feed.prepareCachedReader();
            }
            return;
        }
        BaseFragment prepared = prepareFragmentView(feedPosition, root.getContext());
        if (!(prepared instanceof ChannelFeedActivity feed) || feed.getFragmentView().getParent() != null) return;

        cachedFeedPageReady = true;
        feedPreparationRoot = root;
        root.postOnAnimation(() -> {
            if (feedPreparationRoot != root) return;
            feedPreparationRoot = null;
            scheduleCachedFeedPreparation();
        });
    }

    private boolean canPrepareFeedReader() {
        return !isPaused() && !lifecycleDestroyed && !isFinished && showTabsBar
                && posNews() >= 0 && MainTabsManager.INSTANCE.isFeedEnabled(currentAccount) && canMountFeed();
    }

    private void updateSearchInTabsLayout() {
        final int padding = showSearchInTabs ? dp(2) : 0;
        final int height = DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS;
        tabsContainer.setPadding(padding, padding, padding, padding);
        tabsContainer.setLayoutParams(LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                height, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        tabsView.setLayoutParams(showSearchInTabs ? LayoutHelper.createLinear(0, height, 1f)
                : LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, height));
        searchButton.setVisibility(showSearchInTabs ? View.VISIBLE : View.GONE);
    }

    private void checkUnreadCount(boolean animated) {
        if (tabsView == null) {
            return;
        }

        if (app.nimarkogram.messenger.AppConfig.tabsNoUnread) return;

        final int unreadCount = MessagesStorage.getInstance(currentAccount).getMainUnreadCount();
        if (unreadCount > 0) {
            final String unreadCountFmt = LocaleController.formatNumber(unreadCount, ',');
            tabs[INDEX_CHATS].setCounter(unreadCountFmt, false, animated);
        } else {
            tabs[INDEX_CHATS].setCounter(null, false, animated);
        }
    }


    private void bindSourceTabActions(GlassTabView tab) {
        tab.setOnLongClickListener(anchor -> boundNewsSource() instanceof ChannelFeedActivity feed ? feed.showTabOptions(anchor) : openNewsSettings(anchor));
        tab.setOnKeyListener((anchor, code, event) ->
                boundNewsSource() instanceof ChannelFeedActivity feed && feed.onTabOptionsKey(anchor, code, event));
        tab.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                BaseFragment source = boundNewsSource();
                if (source instanceof ChannelFeedActivity feed && feed.canOpenTabOptions(view) || canOpenNewsSettings(view)) {
                    String menu = getString(R.string.AccDescrOpenMenu2);
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, menu));
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_EXPAND, menu));
                } else {
                    info.setLongClickable(false);
                    info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
                }
                if (source == null || source != getCurrentVisibleFragment() || !hasNewsModeChoice()) return;
                boolean news = source instanceof NewsActivity;
                int action = news ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(action,
                        LocaleController.getString(news ? R.string.NM_NewsModeMyFeed : R.string.NM_NewsModeTelegram)));
            }

            @Override
            public boolean performAccessibilityAction(View view, int action, Bundle arguments) {
                BaseFragment source = boundNewsSource();
                if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK || action == AccessibilityNodeInfo.ACTION_EXPAND) {
                    return source instanceof ChannelFeedActivity feed ? feed.showTabOptions(view) : openNewsSettings(view);
                }
                if (action == (source instanceof NewsActivity ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) && canSwitchNewsSource(source)) {
                    selectNewsMode(source, !(source instanceof NewsActivity));
                    return true;
                }
                return super.performAccessibilityAction(view, action, arguments);
            }
        });
    }

    public boolean isFeedMenuAnchor(ChannelFeedActivity feed, View anchor) {
        return activeDockMenu == null && isCurrentFeedTab(feed) && boundNewsSource() == feed && newsModeMotion == null
                && tabs != null && anchor != null && anchor == tabs[INDEX_NEWS] && anchor.isEnabled() && anchor.isShown()
                && anchor.isAttachedToWindow() && tabsViewWrapper != null && tabsViewWrapper.isEnabled()
                && !hiddenByOverlay && feedOverlayOwner == null && feedBottomPanelProgress == 0f;
    }

    public void applyDockMenuBackdrop(ItemOptions options) {
        options.setBlur(BlurredBackgroundProviderImpl.checkBlurEnabled(currentAccount, getResourceProvider()))
                .keepGlassControlsVisible(tabsContainer)
                .useNativeRowSelectors();
    }

    private ItemOptions makeDockSelector(View anchor) {
        ItemOptions options = ItemOptions.makeOptions(this, anchor).setDrawScrim(false);
        applyDockMenuBackdrop(options);
        return options;
    }

    private boolean canOpenNewsSettings(View anchor) {
        return tabs != null && anchor == tabs[INDEX_NEWS] && anchor != null && anchor.isShown() && anchor.isEnabled()
                && anchor.isAttachedToWindow() && getParentActivity() != null && !isPaused() && !lifecycleDestroyed
                && posNews() >= 0 && !hiddenByOverlay && newsModeMotion == null && activeDockMenu == null
                && getMessagesController().newsFeedAllowed() && !(boundNewsSource() instanceof ChannelFeedActivity)
                && MainTabsManager.INSTANCE.isNewsModeSelected(currentAccount);
    }

    private boolean openNewsSettings(View anchor) {
        if (!canOpenNewsSettings(anchor)) return false;
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        BaseFragment source = boundNewsSource();
        if (source instanceof NewsActivity news && source == getCurrentVisibleFragment()) news.openNewsSettings();
        else presentFragment(new NewsSettingsActivity(null));
        return true;
    }

    public boolean openCallsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = makeDockSelector(anchor);
        o.add(R.drawable.menu_call_create, getString(R.string.GroupCallCreate2), () -> CallLogActivity.openCreateCall(this));
        o.add(R.drawable.msg_archive_hide, getString(R.string.HideCallTab), () -> {
            getUserConfig().setShowCallsTab(false);
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.callTabsVisibleToggled);
        });
        return showDockMenuAbove(anchor, o, Gravity.END);
    }

    private Integer pendingFolderId;
    private ItemOptions activeDockMenu;

    private void dismissDockMenu() {
        if (activeDockMenu != null) activeDockMenu.dismiss();
    }

    private void bindDockMenuTab(View tab, int menuLabel, View.OnLongClickListener open) {
        tab.setOnLongClickListener(open);
        tab.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                if (view.isLongClickable() && activeDockMenu == null) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, getString(menuLabel)));
                } else {
                    info.setLongClickable(false);
                    info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
                }
            }

            @Override
            public boolean performAccessibilityAction(View view, int action, Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) {
                    return view.isEnabled() && view.isLongClickable() && activeDockMenu == null && open.onLongClick(view);
                }
                return super.performAccessibilityAction(view, action, args);
            }
        });
    }

    private static boolean hasChatFolderChoices(List<MessagesController.DialogFilter> filters) {
        return filters != null && filters.size() > 1;
    }

    private void updateChatFolderAction() {
        if (tabs != null && tabs[INDEX_CHATS] != null) {
            tabs[INDEX_CHATS].setLongClickable(hasChatFolderChoices(getMessagesController().getDialogFilters()));
        }
    }

    private boolean openFoldersSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (!hasChatFolderChoices(filters)) return false;

        final ItemOptions o = makeDockSelector(anchor);
        final org.telegram.ui.Components.FilterTabsView folderTabs = dialogsActivity == null ? null : dialogsActivity.getFilterTabsView();
        final int selectedTabId = folderTabs == null ? -1 : folderTabs.getCurrentTabStableId();
        for (int i = 0; i < filters.size(); i++) {
            final MessagesController.DialogFilter folder = filters.get(i);
            if (folder.isDefault() && app.nimarkogram.messenger.AppConfig.tabsHideAllChats) continue;
            final ActionBarMenuSubItem folderItem = new ActionBarMenuSubItem(getParentActivity(), 2, false, false, getResourceProvider());
            folderItem.setPadding(dp(18), 0, dp(18), 0);
            CharSequence title = folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name;
            title = Emoji.replaceEmoji(title, folderItem.getTextView().getPaint().getFontMetricsInt(), false);
            if (!folder.isDefault()) {
                title = MessageObject.replaceAnimatedEmoji(title, folder.entities, folderItem.getTextView().getPaint().getFontMetricsInt());
            }
            final int unreadCount = folder.isDefault()
                    ? MessagesStorage.getInstance(currentAccount).getMainUnreadCount()
                    : folder.unreadCount;
            if (unreadCount > 0) {
                final SpannableStringBuilder titleWithCounter = new SpannableStringBuilder(title);
                final int counterStart = titleWithCounter.length();
                titleWithCounter.append(String.valueOf(unreadCount));
                titleWithCounter.setSpan(
                        new FolderCounterSpan(unreadCount, hasUnmutedUnreadDialogs(folder)),
                        counterStart,
                        titleWithCounter.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                title = titleWithCounter;
                folderItem.setContentDescription(
                        TextUtils.concat(
                                folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name,
                                "\n",
                                LocaleController.formatPluralString("AccDescrUnreadCount", unreadCount)
                        )
                );
            }
            folderItem.setEmojiCacheType(folder.title_noanimate ? AnimatedEmojiDrawable.CACHE_TYPE_NOANIMATE_FOLDER : AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES);
            final int color = getMessagesController().folderTags ? folder.color : -1;
            int nmFolderIcon = app.nimarkogram.messenger.preferences.folders.helpers.FolderIconHelper
                    .getTabIcon(folder.isDefault() ? null : folder.emoticon);
            folderItem.setTextAndIcon(title, 0, new FolderDrawable(getContext(), nmFolderIcon, color));
            folderItem.getTextView().setEmojiColor(getThemedColor(Theme.key_featuredStickers_addButton));
            folderItem.setChecked(selectedTabId == (folder.isDefault() ? 0 : folder.localId));
            folderItem.setMinimumWidth(dp(160));
            folderItem.setOnClickListener(e -> {
                o.dismiss();
                openFolder(folder.id);
            });
            o.addView(folderItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        return showDockMenuAbove(anchor, o, Gravity.START);
    }

    private boolean showDockMenuAbove(View anchor, ItemOptions options, int alignment) {
        if (activeDockMenu != null || anchor == null || !anchor.isAttachedToWindow() || getParentLayout() == null || options.getItemsCount() == 0) return false;
        final FrameLayout overlay = getParentLayout().getOverlayContainerView();
        if (overlay == null || !overlay.isAttachedToWindow() || overlay.getWidth() == 0) return false;
        final float[] point = new float[2];
        ItemOptions.getPointOnScreen(anchor, overlay, point);
        final int topInset = getParentLayout().isLayersLayout() ? 0 : AndroidUtilities.statusBarHeight;
        final int roomAbove = (int) point[1] - topInset - dp(4);
        if (roomAbove <= 0) return false;
        options.setMaxHeight(Math.min(dp(400), roomAbove));
        final View menu = options.getLayout();
        menu.measure(View.MeasureSpec.makeMeasureSpec(overlay.getWidth(), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(overlay.getHeight(), View.MeasureSpec.AT_MOST));
        final float anchorX = point[0] - (AndroidUtilities.isTablet() ? overlay.getPaddingLeft() : 0);
        final boolean alignRight = alignment == Gravity.END ? !LocaleController.isRTL : LocaleController.isRTL;
        final float preferredX = alignRight ? anchorX + anchor.getWidth() + menu.getPaddingRight() - menu.getMeasuredWidth()
                : anchorX - menu.getPaddingLeft();
        final float windowX = Math.max(0, Math.min(preferredX, overlay.getWidth() - menu.getMeasuredWidth()));
        options.setGravity(Gravity.LEFT).forceTop(true).translate(windowX - anchorX, -dp(4));
        activeDockMenu = options;
        options.setOnDismiss(() -> {
            if (activeDockMenu == options) activeDockMenu = null;
        }).show();
        if (options.isShown()) return true;
        activeDockMenu = null;
        return false;
    }

    private boolean hasUnmutedUnreadDialogs(MessagesController.DialogFilter folder) {
        final MessagesController messagesController = getMessagesController();
        final ArrayList<TLRPC.Dialog> dialogs = folder.isDefault()
                ? messagesController.getDialogs(0)
                : messagesController.getAllDialogs();
        for (int i = 0; i < dialogs.size(); i++) {
            final TLRPC.Dialog dialog = dialogs.get(i);
            if (!folder.isDefault()) {
                long dialogId = dialog.id;
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    final TLRPC.EncryptedChat encryptedChat = messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
                    if (encryptedChat != null) {
                        dialogId = encryptedChat.user_id;
                    }
                }
                if (!folder.includesDialog(getAccountInstance(), dialogId, dialog)) {
                    continue;
                }
            }
            if ((messagesController.getDialogUnreadCount(dialog) > 0 || dialog.unread_mark)
                    && !messagesController.isDialogMuted(dialog.id, 0)) {
                return true;
            }
        }
        return false;
    }

    private class FolderCounterSpan extends ReplacementSpan {

        private static final float HEIGHT_DP = 17.333f;
        private final String count;
        private final boolean hasUnmutedUnreadDialogs;
        private final TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float counterWidth;

        FolderCounterSpan(int count, boolean hasUnmutedUnreadDialogs) {
            this.count = String.valueOf(count);
            this.hasUnmutedUnreadDialogs = hasUnmutedUnreadDialogs;
            textPaint.setTextSize(AndroidUtilities.dpf2(11));
            textPaint.setTypeface(AndroidUtilities.bold());
            counterWidth = Math.max(dp(HEIGHT_DP - 10), textPaint.measureText(this.count)) + dp(10);
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
            return (int) Math.ceil(dp(5) + counterWidth);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {
            final float left = x + dp(5);
            final float centerY = (top + bottom) / 2f + dp(1);
            final float halfHeight = dp(HEIGHT_DP) / 2f;
            backgroundPaint.setColor(getThemedColor(
                hasUnmutedUnreadDialogs ?
                    Theme.key_featuredStickers_addButton :
                    Theme.key_chats_tabUnreadUnactiveBackground
            ));
            textPaint.setColor(getThemedColor(Theme.key_actionBarDefault));
            AndroidUtilities.rectTmp.set(left, centerY - halfHeight, left + counterWidth, centerY + halfHeight);
            canvas.drawRoundRect(AndroidUtilities.rectTmp, halfHeight, halfHeight, backgroundPaint);
            final Paint.FontMetrics fontMetrics = textPaint.getFontMetrics();
            final float baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f;
            canvas.drawText(count, left + (counterWidth - textPaint.measureText(count)) / 2f, baseline, textPaint);
        }
    }

    private boolean isDockFolderAvailable(int folderId) {
        final List<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (!hasChatFolderChoices(filters)) return false;
        for (MessagesController.DialogFilter folder : filters) {
            if (folder.id == folderId) return !folder.isDefault() || !app.nimarkogram.messenger.AppConfig.tabsHideAllChats;
        }
        return false;
    }

    private void openFolder(int folderId) {
        if (!isDockFolderAvailable(folderId)) return;
        if (viewPager.getCurrentPosition() == posChats() && dialogsActivity != null) {
            dialogsActivity.scrollToFolder(folderId);
        } else {
            if (dialogsActivity == null) {
                prepareDialogsActivity(null);
            }
            pendingFolderId = folderId;
            selectTab(posChats(), true);
            viewPager.scrollToPosition(posChats());
        }
    }

    public boolean openAccountSelector(View button) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ArrayList<Integer> accountNumbers = new ArrayList<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                accountNumbers.add(a);
            }
        }
        Collections.sort(accountNumbers, (o1, o2) -> {
            long l1 = UserConfig.getInstance(o1).loginTime;
            long l2 = UserConfig.getInstance(o2).loginTime;
            if (l1 > l2) {
                return 1;
            } else if (l1 < l2) {
                return -1;
            }
            return 0;
        });

        final ItemOptions o = makeDockSelector(button);
        if (
                UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT) {
            o.add(R.drawable.msg_addbot, getString(R.string.AddAccount), () -> {
                int freeAccounts = 0;
                Integer availableAccount = null;
                for (int a = UserConfig.MAX_ACCOUNT_COUNT - 1; a >= 0; a--) {
                    if (!UserConfig.getInstance(a).isClientActivated()) {
                        freeAccounts++;
                        if (availableAccount == null) {
                            availableAccount = a;
                        }
                    }
                }
                if (!UserConfig.hasPremiumOnAccounts()) {
                    freeAccounts -= (UserConfig.MAX_ACCOUNT_COUNT - UserConfig.MAX_ACCOUNT_DEFAULT_COUNT);
                }
                if (freeAccounts > 0 && availableAccount != null) {
                    presentFragment(new LoginActivity(availableAccount));
                } else if (!UserConfig.hasPremiumOnAccounts()) {
                    showDialog(new LimitReachedBottomSheet(this, getContext(), TYPE_ACCOUNTS, currentAccount, null));
                }
            });
        }

        if (BuildConfig.DEBUG_PRIVATE_VERSION) {
            o.add(R.drawable.menu_download_round, "Dump Canvas", () -> AndroidUtilities.runOnUIThread(this::dumpCanvas, 1000));
        }

        if (accountNumbers.size() > 0) {
            if (o.getItemsCount() > 0) o.addGap();
            for (int acc : accountNumbers) {
                final int account = acc;
                final View btn = accountView(acc, currentAccount == acc);
                if (account != currentAccount) {
                    final long userId = UserConfig.getInstance(account).getClientUserId();
                    final long session = InAppNotifications.session(account);
                    btn.setOnClickListener(v -> {
                        if (currentAccount != UserConfig.selectedAccount || !InAppNotifications.isCurrent(account, userId, session)) {
                            o.dismiss();
                            return;
                        }
                        o.dismissWithAccountSwitch(popup -> {
                            if (LaunchActivity.instance != null) {
                                LaunchActivity.instance.switchToAccountAnimated(account, popup);
                            } else if (popup != null) {
                                popup.finish();
                            }
                        });
                    });
                }
                o.addView(btn, LayoutHelper.createLinear(230, 48));
            }
        }

        if (o.getItemsCount() > 0) o.addGap();
        o.add(R.drawable.tabs_reorder, getString(R.string.NM_BT_OpenEditor),
                () -> presentFragment(new BottomTabsPreferencesActivity()));

        if (!showDockMenuAbove(button, o, Gravity.END)) return false;
        HintsController.Hint.AccountSwitchHint.doNotShowAgain();

        return true;
    }

    public LinearLayout accountView(int account, boolean selected) {
        final LinearLayout btn = new LinearLayout(getContext());
        final boolean rtl = LocaleController.isRTL;
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        btn.setSelected(selected);
        btn.setFocusable(true);
        btn.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        ThemeBind.selectorBackground(btn, ActionBarMenuSubItem.createNativeSelector(getThemedColor(Theme.key_listSelector), 0, 0), null, ThemeBind.of(Theme.key_listSelector), getResourceProvider());

        final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();

        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        avatarDrawable.setInfo(user);

        final FrameLayout avatarContainer = new FrameLayout(getContext()) {
            private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                super.dispatchDraw(canvas);
                if (selected) {
                    selectedPaint.setStyle(Paint.Style.STROKE);
                    selectedPaint.setStrokeWidth(dp(1.33f));
                    selectedPaint.setColor(getThemedColor(Theme.key_featuredStickers_addButton));
                    canvas.drawCircle(getWidth() / 2.0f, getHeight() / 2.0f, dp(16), selectedPaint);
                }
            }
        };
        avatarContainer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        btn.addView(avatarContainer, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, rtl ? 0 : 12, 0, rtl ? 12 : 0, 0));

        final BackupImageView avatarView = new BackupImageView(getContext());
        if (selected) {
            avatarView.setScaleX(0.833f);
            avatarView.setScaleY(0.833f);
        }
        avatarView.setRoundRadius(dp(16));
        avatarView.getImageReceiver().setCurrentAccount(account);
        avatarView.setForUserOrChat(user, avatarDrawable);
        avatarContainer.addView(avatarView, LayoutHelper.createFrame(32, 32, Gravity.CENTER));

        final TextView textView = new TextView(getContext());
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.textColor(textView, Theme.key_dialogTextBlack, getResourceProvider());
        final CharSequence accountName = UserObject.getUserName(user);
        textView.setText(accountName);
        btn.setContentDescription(accountName);
        textView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        textView.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        textView.setMaxLines(2);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        btn.addView(textView, rtl ? 0 : -1,
                LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, rtl ? 14 : 13, 0, rtl ? 13 : 14, 0));

        final CounterView unreadView = new CounterView(getContext(), resourceProvider) {
            private final NotificationCenter.NotificationCenterDelegate unreadObserver = (id, eventAccount, args) -> {
                if (id == NotificationCenter.notificationsCountUpdated
                        ? args.length > 0 && args[0] instanceof Integer && (Integer) args[0] == account
                        : eventAccount == account) {
                    updateUnread(true);
                }
            };

            private void updateUnread(boolean animated) {
                final int count = Math.max(0, MessagesStorage.getInstance(account).getMainUnreadCount());
                setCount(count, animated);
                btn.setContentDescription(count > 0
                        ? TextUtils.concat(accountName, "\n", LocaleController.formatPluralString("AccDescrUnreadCount", count))
                        : accountName);
            }

            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                NotificationCenter.getGlobalInstance().addObserver(unreadObserver, NotificationCenter.notificationsCountUpdated);
                NotificationCenter.getInstance(account).addObserver(unreadObserver, NotificationCenter.updateInterfaces);
                NotificationCenter.getInstance(account).addObserver(unreadObserver, NotificationCenter.dialogsNeedReload);
                updateUnread(false);
            }

            @Override
            protected void onDetachedFromWindow() {
                NotificationCenter.getGlobalInstance().removeObserver(unreadObserver, NotificationCenter.notificationsCountUpdated);
                NotificationCenter.getInstance(account).removeObserver(unreadObserver, NotificationCenter.updateInterfaces);
                NotificationCenter.getInstance(account).removeObserver(unreadObserver, NotificationCenter.dialogsNeedReload);
                super.onDetachedFromWindow();
            }
        };
        unreadView.counterDrawable.shortFormat = true;
        unreadView.setColors(Theme.key_chats_unreadCounterText, Theme.key_chats_unreadCounter);
        unreadView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        unreadView.setGravity(rtl ? Gravity.LEFT : Gravity.RIGHT);
        btn.addView(unreadView, rtl ? 0 : -1,
                LayoutHelper.createLinear(56, 28, Gravity.CENTER_VERTICAL, rtl ? 14 : 0, 0, rtl ? 0 : 14, 0));

        return btn;
    }

    @Override
    protected void onViewPagerScrollEnd() {
        if (pendingServerTabSync) AndroidUtilities.runOnUIThread(this::syncServerTabsWhenIdle);
        updatePageTabControls();
        if (tabsView != null) {
            selectTab(viewPager.getCurrentPosition(), true);
            setGestureSelectedOverride(0, false);
        }
        blur3_invalidateBlur();

        if (viewPager != null) {
            final int currentPosition = viewPager.getCurrentPosition();
            final int profilePosition = posProfile();
            if (profilePosition >= 0 && currentPosition != profilePosition && viewPager.getPositionVisibility(profilePosition) == 0) {
                FragmentState state = fragmentsArr.get(profilePosition);
                if (state != null && state.fragment instanceof ProfileActivity) {
                    ((ProfileActivity) state.fragment).resetMainTabScroll();
                }
            }
            if (pendingFolderId != null && currentPosition == posChats() && dialogsActivity != null) {
                if (isDockFolderAvailable(pendingFolderId)) dialogsActivity.scrollToFolder(pendingFolderId);
                pendingFolderId = null;
            }
            if (pendingTabSearch && !viewPager.isPageTransitionRunning()) {
                pendingTabSearch = false;
                onSearchButtonClick();
            }
            if (pendingChatsSearch && !viewPager.isPageTransitionRunning()) {
                if (viewPager.getCurrentPosition() == posChats()) {
                    openPendingChatsSearch();
                } else {
                    selectTab(posChats(), true);
                    viewPager.scrollToPosition(posChats());
                }
            }
            updateProfileBannerTabVisibility();
        }
        BaseFragment source = boundNewsSource();
        if (source instanceof NewsActivity news) news.onFeedNavigationSettled();
        else if (source instanceof ChannelFeedActivity feed) feed.onFeedNavigationSettled();
        scheduleCachedFeedPreparation();
    }

    @Override
    protected void onViewPagerTabAnimationUpdate(boolean manual) {
        if (newsModeMotion != null && (viewPager == null || viewPager.isPageTransitionRunning())) finishNewsModeMotion();
        updatePageTabControls();
        final boolean isDragByGesture = !manual;

        if (tabsView != null) {
            final float position = viewPager.getPositionAnimated();
            setGestureSelectedOverride(position, isDragByGesture);
            if (isDragByGesture) {
                final int target = viewPager.getNextPositionAlpha() > viewPager.getCurrentPositionAlpha()
                        ? viewPager.getNextPosition()
                        : viewPager.getCurrentPosition();
                selectTab(target, true);
            }
        }

        updateProfileBannerTabVisibility();

        checkUi_fadeView();
        blur3_invalidateBlur();
        contentView.invalidate();
    }


    private float getPageVisibility(int position) {
        if (viewPager == null || position < 0) return 0f;
        boolean measured = viewPager.getMeasuredWidth() > 0;
        float visibility = position == viewPager.getCurrentPosition()
                ? (measured ? viewPager.getCurrentPositionAlpha() : 1f) : 0f;
        if (position == viewPager.getNextPosition()) {
            visibility = Math.max(visibility, measured ? viewPager.getNextPositionAlpha() : 0f);
        }
        return visibility;
    }

    private void updateProfileBannerTabVisibility() {
        int position = posProfile();
        if (viewPager == null || position < 0) return;
        FragmentState state = fragmentsArr.get(position);
        if (state != null && state.fragment instanceof ProfileActivity) {
            ((ProfileActivity) state.fragment).onMainTabBannerVisibilityChanged(getPageVisibility(position));
        }
    }

    @Override
    protected int getFragmentsCount() {
        return pagerTabs.size();
    }

    @Override
    protected int getStartPosition() {
        return posChats();
    }

    @Override
    protected int getFragmentViewType(int position) {
        switch (tabTypeAt(position)) {
            case PROFILE: return INDEX_PROFILE;
            case CHATS: return INDEX_CHATS;
            case NEWS: return INDEX_NEWS;
            case SETTINGS: return showCallsTab ? INDEX_CALLS : INDEX_SETTINGS;
            default: throw new IllegalArgumentException("No pager page at " + position);
        }
    }

    private DialogsActivity dialogsActivity;

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (newsModeMotion != null && newsModeMotion.dragging) {
            if (invoked) finishNewsModeMotion();
            return false;
        }
        if (invoked) {
            pendingTabSearch = false;
            finishNewsModeMotion();
        }
        final boolean result = super.onBackPressed(invoked);
        if (result && viewPager != null) {
            final int startPosition = getStartPosition();
            if (viewPager.getCurrentPosition() != startPosition) {
                if (invoked) {
                    viewPager.scrollToPosition(startPosition);
                }
                return false;
            }
        }
        return result;
    }

    public DialogsActivity prepareDialogsActivity(Bundle bundle) {
        if (bundle == null) {
            bundle = new Bundle();
        }

        bundle.putBoolean("hasMainTabs", showTabsBar);
        dialogsActivity = new DialogsActivity(bundle);
        dialogsActivity.setCurrentAccount(currentAccount);
        dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl(dialogsActivity));
        putFragmentAtPosition(posChats(), dialogsActivity);
        return dialogsActivity;
    }

    @Override
    protected BaseFragment createBaseFragmentAt(int position) {
        TabType type = tabTypeAt(position);
        if (type == null) return null;
        Bundle args = new Bundle();
        args.putBoolean("hasMainTabs", showTabsBar);
        switch (type) {
            case CHATS:
                dialogsActivity = new DialogsActivity(args);
                dialogsActivity.setCurrentAccount(currentAccount);
                dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl(dialogsActivity));
                return dialogsActivity;
            case NEWS:
                if (!showTabsBar || !canMountFeed() || !MainTabsManager.INSTANCE.hasNewsSource(currentAccount)) return null;
                return createNewsSource(MainTabsManager.INSTANCE.isNewsModeSelected(currentAccount));
            case PROFILE:
                args.putLong("user_id", UserConfig.getInstance(currentAccount).getClientUserId());
                args.putBoolean("my_profile", true);
                ProfileActivity profile = new ProfileActivity(args);
                profile.onMainTabBannerVisibilityChanged(getPageVisibility(position));
                return profile;
            case SETTINGS:
                if (showCallsTab) {
                    args.putBoolean("needFinishFragment", false);
                    return new CallLogActivity(args);
                }
                return new SettingsActivity(args);
            default:
                return null;
        }
    }

    public void setTabsVisibleByTab(boolean visible) {
        animatorTabsVisible.setValue(visible, true);
    }

    public DialogsActivity getDialogsActivity() {
        return dialogsActivity;
    }

    private boolean pendingServerTabSync;

    private void syncServerTabsWhenIdle() {
        if (lifecycleDestroyed || isFinished) return;
        pendingServerTabSync = viewPager != null && (viewPager.isTouch() || viewPager.isManualScrolling()
                || viewPager.getViewPages()[1] != null);
        if (!pendingServerTabSync) syncFragmentsWithSettings();
    }

    private void syncFragmentsWithSettings() {
        syncFragmentsWithSettings(false);
    }

    private int getActiveSourceTabTitle() {
        return MainTabsManager.INSTANCE.isNewsModeSelected(currentAccount) ? R.string.NM_BT_News : R.string.NM_BT_Feed;
    }

    private void refreshSourceTabTitle() {
        if (tabs == null || tabs[INDEX_NEWS] == null || currentAccount != UserConfig.selectedAccount) return;
        GlassTabView tab = tabs[INDEX_NEWS];
        tab.setSourceLabels(getString(R.string.NM_BT_Feed), getString(R.string.NM_BT_News));
        String committed = getString(getActiveSourceTabTitle());
        if (!android.text.TextUtils.equals(tab.getContentDescription(), committed)) tab.setContentDescription(committed);
        updateSourceTabProgress(getNewsModePosition());
    }

    void updateSourceTabProgress(float newsPosition) {
        if (tabs != null && tabs[INDEX_NEWS] != null) tabs[INDEX_NEWS].setSourceLabelProgress(newsPosition);
    }

    private void syncFragmentsWithSettings(boolean returnToChats) {
        final boolean barVisible = AppConfig.showMainTabs;
        final List<MainTabsManager.Tab> enabled = getPagerTabs(barVisible);
        final boolean titlesVisible = AppConfig.showMainTabsTitle;
        final boolean searchVisible = AppConfig.showSearchInTabs;
        final boolean orderChanged = !pagerTabs.equals(enabled);
        final boolean barChanged = showTabsBar != barVisible;
        final boolean titlesChanged = showTabTitles != titlesVisible;
        final boolean searchChanged = showSearchInTabs != searchVisible;
        final boolean callsVisible = getMessagesController().callsTabShown();
        final boolean settingsKindChanged = showCallsTab != callsVisible && posSettings() >= 0;
        final boolean keepNews = positionOf(enabled, TabType.NEWS) >= 0;
        FragmentState inactive = fragmentsArr.get(INACTIVE_NEWS_MODE);
        if (inactive != null && (!keepNews || !modeAvailable(inactive.fragment) || inactive.fragment.isFinished || barChanged)) {
            dropFragmentAtPosition(INACTIVE_NEWS_MODE);
        }
        FragmentState newsState = fragmentsArr.get(posNews());
        final boolean modeLost = newsState != null && !modeAvailable(newsState.fragment);
        final boolean pagerChanged = orderChanged || barChanged || settingsKindChanged || modeLost;
        if (newsModeMotion != null && (pagerChanged || !hasNewsModeChoice())) finishNewsModeMotion();
        if (!pagerChanged && !titlesChanged && !searchChanged) {
            showCallsTab = callsVisible;
            updateNewsModeSelector(newsState);
            refreshSourceTabTitle();
            return;
        }
        final TabType selected = returnToChats ? TabType.CHATS : tabTypeAt(getSelectedFragmentPosition());

        if (pagerChanged) {
            final SparseArray<FragmentState> retained = new SparseArray<>();
            for (int i = fragmentsArr.size() - 1; i >= 0; i--) {
                final int oldPosition = fragmentsArr.keyAt(i);
                if (oldPosition == INACTIVE_NEWS_MODE) {
                    retained.put(INACTIVE_NEWS_MODE, fragmentsArr.valueAt(i));
                    continue;
                }
                final TabType type = tabTypeAt(oldPosition);
                final int newPosition = positionOf(enabled, type);
                final FragmentState state = fragmentsArr.valueAt(i);
                if (newPosition < 0 || state.fragment.isFinished || type == TabType.NEWS && modeLost
                        || type == TabType.SETTINGS && settingsKindChanged
                        || type != TabType.CHATS && barChanged) {
                    if (state.fragment == dialogsActivity) {
                        dialogsActivity = null;
                    }
                    dropFragmentAtPosition(oldPosition);
                } else {
                    retained.put(newPosition, state);
                }
            }
            fragmentsArr.clear();
            for (int i = 0; i < retained.size(); i++) {
                fragmentsArr.append(retained.keyAt(i), retained.valueAt(i));
            }
        }

        pagerTabs = enabled;
        showCallsTab = callsVisible;
        showTabsBar = barVisible;
        showTabTitles = titlesVisible;
        showSearchInTabs = searchVisible;
        if (keepNews && fragmentsArr.get(posNews()) == null) {
            FragmentState kept = fragmentsArr.get(INACTIVE_NEWS_MODE);
            if (kept != null && ((kept.fragment instanceof NewsActivity) == MainTabsManager.INSTANCE.isNewsModeSelected(currentAccount))) {
                fragmentsArr.remove(INACTIVE_NEWS_MODE);
                fragmentsArr.put(posNews(), kept);
                if (kept.fragment instanceof NewsActivity news) news.setModeParked(false);
            }
        }
        updateNewsModeSelector(fragmentsArr.get(posNews()));

        if ((barChanged || searchChanged) && dialogsActivity != null) {
            dialogsActivity.updateMainTabsLayout(showTabsBar);
        }
        if (fragmentView != null && viewPager != null) {
            if (orderChanged) {
                applyEditorTabsVisibility(true);
            }
            if (titlesChanged) {
                for (GlassTabView tab : tabs) {
                    tab.setTitleVisible(showTabTitles);
                }
            }
            if (searchChanged) {
                updateSearchInTabsLayout();
            }
            if (barChanged) {
                if (lastWindowInsets != null) {
                    onApplyWindowInsets(fragmentView, lastWindowInsets);
                } else {
                    checkUi_tabsPosition();
                    checkUi_fadeView();
                }
                ViewCompat.requestApplyInsets(fragmentView);
            }
        }
        if (pagerChanged) {
            final int position = selected == TabType.SETTINGS && settingsKindChanged ? -1 : positionOf(enabled, selected);
            rebindSelectedFragment(position >= 0 ? position : posChats());
            if (viewPager != null && tabs != null) {
                selectTab(viewPager.getCurrentPosition(), false);
                if (viewPager.getCurrentPosition() == posChats() && (pendingFolderId != null || pendingChatsSearch)) {
                    onViewPagerScrollEnd();
                }
            }
        }
        refreshSourceTabTitle();
    }


    public GlassTabView[] tabs;

    public void selectTab(int position, boolean animated) {
        for (int a = 0; a < tabs.length; a++) {
            GlassTabView tab = tabs[a];
            tab.setSelected(indexToPosition(a) == position, animated);
        }
    }

    public void setGestureSelectedOverride(float animatedPosition, boolean allow) {
        final float curAlpha = viewPager.getCurrentPositionAlpha();
        final float nextAlpha = viewPager.getNextPositionAlpha();
        final int curPagerPos = viewPager.getCurrentPosition();
        final int nextPagerPos = viewPager.getNextPosition();
        for (int index = 0; index < tabs.length; index++) {
            final int position = indexToPosition(index);
            float visibility;
            if (position == curPagerPos) {
                visibility = curAlpha;
            } else if (position == nextPagerPos) {
                visibility = nextAlpha;
            } else {
                visibility = 0f;
            }
            tabs[index].setGestureSelectedOverride(visibility, allow);
        }
        tabsView.invalidate();
    }



    public interface TabFragmentDelegate {
        default View getNewsSourceToolbar() { return null; }

        default void setNewsSourceToolbarDrawnByHost(boolean enabled) {
        }

        default boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
            return false;
        }

        default void onParentScrollToTop() {

        }

        default void onParentTabAppear() {

        }

        default GlassSourceRenderNode getGlassSource() {
            return null;
        }

        default GlassSourceRenderNode getFrostedGlassSource() {
            return null;
        }
    }

    @Override
    protected boolean canScrollForward(MotionEvent ev) {
        return canScrollInternal(ev, true);
    }

    @Override
    protected boolean canScrollBackward(MotionEvent ev) {
        return canScrollInternal(ev, false);
    }

    private boolean canScrollInternal(MotionEvent ev, boolean forward) {
        if (viewPager == null || lifecycleDestroyed) return false;
        final BaseFragment fragment = getCurrentVisibleFragment();

        if (showTabsBar) {
            if (fragment != null && fragment == boundNewsSource() && hasNewsModeChoice()
                    && (forward != LocaleController.isRTL) != (fragment instanceof NewsActivity)) return false;
            final int target = getVisualSwipeTarget(viewPager.getCurrentPosition(), forward);
            if (target < 0) return false;
            if (fragment instanceof DialogsActivity && tabTypeAt(target) == TabType.NEWS) {
                return ((DialogsActivity) fragment).canSlideToFeedTab(ev, forward);
            }
            if (fragment instanceof TabFragmentDelegate) {
                final TabFragmentDelegate delegate = (TabFragmentDelegate) fragment;
                return delegate.canParentTabsSlide(ev, forward);
            }
        } else {
            final int pos = viewPager != null ? viewPager.getCurrentPosition() : 0;
            final int count = getFragmentsCount();
            if (fragment instanceof DialogsActivity) {
                final DialogsActivity da = getDialogsActivity();
                if (da == null) return false;
                if (da.getRightSlidingProgress() > 0.5f) return false;
                if (da.isSearchVisible()) return false;

                final org.telegram.ui.Components.FilterTabsView ftv = da.getFilterTabsView();
                final boolean isFirstTab = ftv == null
                        || ftv.getTabsCount() < 2
                        || ftv.getCurrentTabId() == ftv.getFirstTabId();
                final boolean isLastTab = ftv == null
                        || ftv.getTabsCount() < 2
                        || ftv.getCurrentTabId() == ftv.getLastTabId();
                if (forward) {
                    return isLastTab && pos < count - 1;
                } else {
                    return isFirstTab && pos > 0;
                }
            }
            return forward ? (pos < count - 1) : (pos > 0);
        }

        return false;
    }



    private int navigationBarHeight;
    private int insetLeft;
    private int insetRight;
    private WindowInsetsCompat lastWindowInsets;

    @Override
    public void clearViews() {
        finishNewsModeMotion();
        lastWindowInsets = null;
        if (tabsViewWrapper != null) {
            tabsViewWrapper.animate().cancel();
        }
        feedOverlayOwner = null;
        feedBottomPanelProgress = 0f;
        dialogsOverlayHidden = false;
        hiddenByOverlay = false;
        super.clearViews();
    }

    @NonNull
    @Override
    protected WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        if (v != fragmentView || viewPager == null) {
            return WindowInsetsCompat.CONSUMED;
        }
        lastWindowInsets = insets;
        final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(insets, false);

        insetLeft = systemInsets.left;
        insetRight = systemInsets.right;

        navigationBarHeight = systemInsets.bottom;
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        updateLayoutWrapper.setPadding(0, 0, 0, navigationBarHeight);

        ViewGroup.MarginLayoutParams lp;
        {
            final int height = showTabsBar
                    ? (navigationBarHeight + updateLayoutHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS))
                    : 0;
            lp = (ViewGroup.MarginLayoutParams) fadeView.getLayoutParams();
            if (lp.height != height) {
                lp.height = height;
                fadeView.setLayoutParams(lp);
            }
        }
        {
            int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
            if (tabletLayout) {
                bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
            }
            lp = (ViewGroup.MarginLayoutParams) viewPager.getLayoutParams();
            if (lp.bottomMargin != bottomMargin || lp.leftMargin != systemInsets.left || lp.rightMargin != systemInsets.right) {
                lp.leftMargin = systemInsets.left;
                lp.rightMargin = systemInsets.right;
                lp.bottomMargin = bottomMargin;
                viewPager.setLayoutParams(lp);
            }
        }

        tabsViewWrapper.setPadding(systemInsets.left, 0, systemInsets.right, navigationBarHeight);

        final WindowInsetsCompat consumed = isUpdateLayoutVisible ?
            insets.inset(0, 0, 0, navigationBarHeight) : insets;

        checkUi_tabsPosition();
        checkUi_fadeView();
        updateFeedBottomInset();

        return super.onApplyWindowInsets(v, consumed);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (lifecycleDestroyed) {
            return;
        }
        if (id == NotificationCenter.notificationsCountUpdated || id == NotificationCenter.updateInterfaces) {
            checkUnreadCount(fragmentView != null && fragmentView.isAttachedToWindow());
        } else if (id == NotificationCenter.appUpdateLoading) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(null);
                updateLayout.updateAppUpdateViews(currentAccount, true);
            }
        } else if (id == NotificationCenter.fileLoaded) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadFailed) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadProgressChanged) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(args);
            }
        } else if (id == NotificationCenter.appUpdateAvailable) {
            if (updateLayout != null && LaunchActivity.instance != null) {
                updateLayout.updateAppUpdateViews(currentAccount, LaunchActivity.instance.getMainFragmentsStackSize() == 1);
            }
        } else if (id == NotificationCenter.didSetNewTheme) {
            if (fragmentView != null) {
                blur3_updateColors();
            }
        } else if (id == NotificationCenter.needSetDayNightTheme) {
            if (parentLayout == null || parentLayout.getLastFragment() == this) {
                clearAllHiddenFragments();
            }
        } else if (id == NotificationCenter.appDidLogout || id == NotificationCenter.activeAccountChanged) {
            if (id == NotificationCenter.appDidLogout || currentAccount != UserConfig.selectedAccount) {
                revokeFeedTab();
            }
        } else if (id == NotificationCenter.appConfigUpdated || id == NotificationCenter.currentUserPremiumStatusChanged
                || id == NotificationCenter.callTabsVisibleToggled) {
            syncServerTabsWhenIdle();
        } else if (id == NotificationCenter.dialogFiltersUpdated) {
            updateChatFolderAction();
        } else if (id == NotificationCenter.cgTabsUpdated) {
            syncFragmentsWithSettings();
        } else if (id == NotificationCenter.mainUserInfoChanged) {
            if (tabs != null && tabs[INDEX_PROFILE] != null) {
                tabs[INDEX_PROFILE].updateUserAvatar(currentAccount);
            }
        }
    }

    private NotificationCenter.ObserversGroup observersGroup;
    private boolean lifecycleDestroyed;


    @Override
    public boolean onFragmentCreate() {
        lifecycleDestroyed = false;
        feedOwnerUserId = getUserConfig().getClientUserId();
        feedOwnerLoginTime = getUserConfig().loginTime;
        feedOwnerSession = InAppNotifications.session(currentAccount);
        observersGroup = NotificationCenter.getInstance(currentAccount).createObserversGroup(this)
            .add(NotificationCenter.fileLoaded)
            .add(NotificationCenter.fileLoadProgressChanged)
            .add(NotificationCenter.fileLoadFailed)
            .add(NotificationCenter.notificationsCountUpdated)
            .add(NotificationCenter.dialogFiltersUpdated)
            .add(NotificationCenter.updateInterfaces)
            .add(NotificationCenter.appConfigUpdated)
            .add(NotificationCenter.currentUserPremiumStatusChanged)
            .add(NotificationCenter.callTabsVisibleToggled)
            .add(NotificationCenter.mainUserInfoChanged)
            .add(NotificationCenter.contactsPermissionBadgeCheck)
            .add(NotificationCenter.appDidLogout);

        observersGroup
            .addGlobal(NotificationCenter.appUpdateAvailable)
            .addGlobal(NotificationCenter.appUpdateLoading)
            .addGlobal(NotificationCenter.needSetDayNightTheme)
            .addGlobal(NotificationCenter.didSetNewTheme)
            .addGlobal(NotificationCenter.cgTabsUpdated)
            .addGlobal(NotificationCenter.activeAccountChanged);

        syncFragmentsWithSettings();

        return super.onFragmentCreate();
    }

    private boolean destroyed;

    @Override
    public void onFragmentDestroy() {
        destroyed = true;
        finishNewsModeMotion();
        dismissDockMenu();
        lifecycleDestroyed = true;
        TimelineController.releaseStartupPages(currentAccount);
        lastWindowInsets = null;
        pendingChatsSearch = pendingTabSearch = false;
        if (accountChangeHintRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(accountChangeHintRunnable);
            accountChangeHintRunnable = null;
        }
        if (accountSwitchHint != null) {
            accountSwitchHint.hide();
            accountSwitchHint = null;
        }
        Bulletin.removeDelegate(this);
        Bulletin.removeDelegate(contentView);

        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }

        super.onFragmentDestroy();
        if (dialogsActivity != null) {
            dialogsActivity.setMainTabsActivityController(null);
            dialogsActivity = null;
        }
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_TABS_VISIBLE) {
            checkUi_tabsPosition();
            checkUi_fadeView();
        }
    }

    private void checkUi_fadeView() {
        if (viewPager == null || fadeView == null) {
            return;
        }

        final float isProfile = getPageVisibility(posProfile());
        final float feed = getPersonalFeedSurfaceVisibility();
        final float shared = getSharedNewsDockVisibility();
        final float hide = 1f - AndroidUtilities.getNavigationBarThirdButtonsFactor(0, 1f, navigationBarHeight);
        final float dock = showTabsBar && !tabletLayout ? animatorTabsVisible.getFloatValue() : 0f;
        final float opacity = (1f - shared) * (1f - feed) * (1f - isProfile * hide) * dock;
        fadeView.setSurface(getEstBackgroundColor(), isProfile * dp(48), opacity);
        fadeView.setVisibility(opacity > 0f ? View.VISIBLE : View.GONE);
    }

    void updateNewsModeSurface() {
        checkUi_fadeView();
        if (contentView != null) {
            blur3_updateFadeColors();
            blur3_invalidateBlur();
            refreshNewsModeGlassLenses();
            contentView.invalidate();
        }
    }

    void updateNewsModeGlass() {
        blur3_updateTabGlassDisplayList();
        refreshNewsModeGlassLenses();
    }

    private void refreshNewsModeGlassLenses() {
        if (iBlur3SourceTabGlass == null || getActiveTabSource() != iBlur3SourceTabGlass) return;
        if (tabsViewBackground != null) tabsViewBackground.updateDisplayList();
        if (searchButtonBackground != null) searchButtonBackground.updateDisplayList();
    }

    private boolean hiddenByOverlay;
    private boolean dialogsOverlayHidden;
    private boolean dialogsTabsVisible = true;
    private ChannelFeedActivity feedOverlayOwner;
    private float feedBottomPanelProgress;

    private boolean isCurrentFeedTab(ChannelFeedActivity feed) {
        return feed != null && !lifecycleDestroyed && !isFinished && showTabsBar && canMountFeed()
                && feed.getCurrentAccount() == currentAccount && getCurrentVisibleFragment() == feed;
    }

    public void onFeedTabOverlayChanged(ChannelFeedActivity feed, boolean hidden) {
        if (hidden) {
            if (!isCurrentFeedTab(feed)) {
                if (feed == getCurrentVisibleFragment()) finishNewsModeMotion();
                return;
            }
            if (feedOverlayOwner == feed) return;
            feedOverlayOwner = feed;
            NewsModeMotion motion = newsModeMotion;
            if (motion != null && motion.personal == feed) {
                if (sourceGesture != null) sourceGesture.yieldToOverlay(motion);
                motion.release(false, 0f);
            }
        } else {
            if (feedOverlayOwner != feed || feed == null) return;
            feedOverlayOwner = null;
        }
        if (hidden && tabsViewWrapper != null) tabsViewWrapper.cancelPendingInputEvents();
        checkUi_tabsPosition();
        checkUi_fadeView();
    }

    public void onFeedBottomPanelProgress(ChannelFeedActivity feed, float progress) {
        if (!isCurrentFeedTab(feed) || feedBottomPanelProgress == progress) return;
        final boolean wasCovered = feedBottomPanelProgress >= 1f;
        feedBottomPanelProgress = progress;
        checkUi_tabsPosition();
        checkUi_fadeView();
        if (wasCovered != (progress >= 1f)) blur3_updateFragmentsGlass();
    }

    public void onFeedTabViewReady(ChannelFeedActivity feed) {
        final int position = posFeed();
        final FragmentState state = fragmentsArr.get(position);
        if (feed == null || lifecycleDestroyed || isFinished || !canMountFeed() || feed.getCurrentAccount() != currentAccount
                || viewPager == null || state == null || state.fragment != feed
                || !viewPager.isPositionBound(position) || getPageVisibility(position) <= 0f) return;
        feed.setMainTabsBottomInset(getFeedBottomInset());
        checkUi_fadeView();
        blur3_updateFragmentsGlass();
        blur3_onFragmentGlassCaptured();
        checkSystemBarColors();
        if (contentView != null) contentView.invalidate();
    }

    public void returnFromFeedTab(ChannelFeedActivity feed) {
        final FragmentState state = fragmentsArr.get(posNews());
        if (feed == null || lifecycleDestroyed || isFinished || state == null || state.fragment != feed) return;
        if (!canMountFeed()) {
            revokeFeedTab();
            return;
        }
        if (!isCurrentFeedTab(feed)) return;
        onFeedTabOverlayChanged(feed, false);
        final int home = posChats();
        pendingChatsSearch = false;
        if (viewPager.isPageTransitionRunning()) {
            rebindSelectedFragment(home);
            selectTab(home, false);
        } else {
            selectTab(home, true);
            viewPager.scrollToPosition(home);
        }
    }

    private int getFeedBottomInset() {
        if (!showTabsBar) return 0;
        final int height = dp(DialogsActivity.MAIN_TABS_HEIGHT) + dp(DialogsActivity.MAIN_TABS_MARGIN);
        if (viewPager == null || !(viewPager.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params)) return height;
        final int update = updateLayoutWrapper != null && updateLayoutWrapper.isUpdateLayoutVisible()
                ? navigationBarHeight + dp(UpdateLayoutWrapper.HEIGHT) : 0;
        return Math.max(0, height - Math.max(0, params.bottomMargin - update));
    }

    private void updateFeedBottomInset() {
        final FragmentState state = fragmentsArr.get(posFeed());
        if (state != null && state.fragment instanceof ChannelFeedActivity feed) {
            feed.setMainTabsBottomInset(getFeedBottomInset());
        }
    }

    @Override
    protected void onFragmentViewBound(BaseFragment fragment) {
        if (fragment instanceof ChannelFeedActivity feed) {
            feed.setMainTabsBottomInset(getFeedBottomInset());
            feed.refreshNewsModeSelector();
        } else if (fragment instanceof NewsActivity news) {
            news.refreshNewsModeSelector();
        }
    }

    @Override
    protected void dropFragmentAtPosition(int position) {
        final FragmentState state = fragmentsArr.get(position);
        if (state != null && newsModeMotion != null && newsModeMotion.contains(state.fragment)) finishNewsModeMotion();
        final ChannelFeedActivity feed = state != null && state.fragment instanceof ChannelFeedActivity
                ? (ChannelFeedActivity) state.fragment : null;
        if (feed != null && feedOverlayOwner == feed) feedOverlayOwner = null;
        super.dropFragmentAtPosition(position);
        if (feed != null) {
            feed.setMainTabsHost(null);
            updatePageTabControls();
        }
    }

    private void updatePageTabControls() {
        if (viewPager == null || lifecycleDestroyed) return;
        final BaseFragment page = getCurrentVisibleFragment();
        if (searchButton != null) {
            boolean unavailable = page instanceof NewsActivity news && news.isAwaitingAccess()
                    && !AppConfig.mainTabsForceOpenChats;
            searchButton.setVisibility(!showSearchInTabs ? View.GONE : unavailable ? View.INVISIBLE : View.VISIBLE);
        }
        final boolean feed = page instanceof ChannelFeedActivity;
        final boolean resetFeedPanel = !feed && feedBottomPanelProgress > 0f;
        if (!feed) {
            feedOverlayOwner = null;
            feedBottomPanelProgress = 0f;
        }
        final boolean chats = page != null && page == dialogsActivity;
        animatorTabsVisible.setValue(!chats || dialogsTabsVisible, true);
        final boolean hide = chats && dialogsOverlayHidden;
        if (hiddenByOverlay == hide) {
            if (feed || resetFeedPanel) checkUi_tabsPosition();
            return;
        }
        hiddenByOverlay = hide;
        final View wrapper = tabsViewWrapper;
        if (wrapper == null || !showTabsBar) return;
        wrapper.animate().cancel();
        if (feed || resetFeedPanel) {
            wrapper.setVisibility(hide ? View.GONE : View.VISIBLE);
            if (!hide) checkUi_tabsPosition();
        } else if (hide) {
            wrapper.animate().alpha(0f).translationY(dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS + 16))
                    .setDuration(200).withEndAction(() -> {
                        if (hiddenByOverlay && tabsViewWrapper == wrapper) wrapper.setVisibility(View.GONE);
                    }).start();
        } else {
            wrapper.setVisibility(View.VISIBLE);
            wrapper.animate().alpha(1f).translationY(0f).setDuration(200).withEndAction(this::checkUi_tabsPosition).start();
        }
    }

    private void checkUi_tabsPosition() {
        if (tabsViewWrapper == null || updateLayoutWrapper == null || viewPager == null) {
            return;
        }
        if (!showTabsBar) {
            tabsViewWrapper.animate().cancel();
            tabsViewWrapper.setVisibility(View.GONE);
            return;
        }
        if (hiddenByOverlay) return;
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int normalY = -(updateLayoutHeight);
        final int hiddenY = normalY + dp(40);

        final float factor = animatorTabsVisible.getFloatValue();

        final float visible = factor * (1f - feedBottomPanelProgress);
        final boolean interactive = factor >= 1f && feedBottomPanelProgress == 0f && feedOverlayOwner == null;
        tabsViewWrapper.setTranslationY(lerp(hiddenY, normalY, factor) + dp(8) * feedBottomPanelProgress);
        tabsViewWrapper.setAlpha(visible);
        tabsViewWrapper.setClickable(interactive);
        tabsViewWrapper.setEnabled(interactive);
        tabsViewWrapper.setImportantForAccessibility(interactive
                ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        tabsViewWrapper.setVisibility(visible > 0f ? View.VISIBLE : View.GONE);
    }

    private void applyEditorTabsVisibility(boolean animated) {
        if (tabsView == null || tabs == null) return;
        tabsView.setViewVisible(tabs[INDEX_PROFILE], posProfile() >= 0, animated);
        tabsView.setViewVisible(tabs[INDEX_NEWS], posNews() >= 0, animated);
        tabsView.setViewVisible(tabs[INDEX_SETTINGS], posSettings() >= 0 && !showCallsTab, animated);
        tabsView.setViewVisible(tabs[INDEX_CALLS], posSettings() >= 0 && showCallsTab, animated);
        for (MainTabsManager.Tab t : pagerTabs) {
            GlassTabView view = tabForType(t.getType());
            if (view != null && view.getParent() == tabsView) {
                tabsView.bringChildToFront(view);
            }
        }
    }

    private GlassTabView tabForType(TabType type) {
        switch (type) {
            case PROFILE: return tabs[INDEX_PROFILE];
            case CHATS: return tabs[INDEX_CHATS];
            case NEWS: return tabs[INDEX_NEWS];
            case SETTINGS: return tabs[showCallsTab ? INDEX_CALLS : INDEX_SETTINGS];
            default: return null;
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = super.getThemeDescriptions();

        ThemeDescription.ThemeDescriptionDelegate cellDelegate = this::blur3_updateColors;

        return themeDescriptions;
    }


    private class MainTabsActivityControllerImpl implements MainTabsActivityController {
        private final DialogsActivity owner;

        private MainTabsActivityControllerImpl(DialogsActivity owner) {
            this.owner = owner;
        }

        @Override
        public void setTabsVisible(boolean visible) {
            if (owner != dialogsActivity) return;
            dialogsTabsVisible = visible;
            updatePageTabControls();
        }

        @Override
        public void setTabsHiddenByOverlay(boolean hidden) {
            if (owner != dialogsActivity) return;
            dialogsOverlayHidden = hidden;
            updatePageTabControls();
        }
    }



    @Override
    public boolean canBeginSlide() {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null && fragment.canBeginSlide();
    }

    @Override
    public void onBeginSlide() {
        super.onBeginSlide();
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onBeginSlide();
        }
    }

    @Override
    public void onSlideProgress(boolean isOpen, float progress) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onSlideProgress(isOpen, progress);
        }
    }

    @Override
    public Animator getCustomSlideTransition(boolean topFragment, boolean backAnimation, float distanceToMove) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null ? fragment.getCustomSlideTransition(topFragment, backAnimation, distanceToMove) : null;
    }

    @Override
    public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.prepareFragmentToSlide(topFragment, beginSlide);
        }
    }


    private HintView2 accountSwitchHint;
    private boolean accountSwitchHintShown;
    private Runnable accountChangeHintRunnable;
    private boolean pendingChatsSearch;
    private boolean pendingTabSearch;

    private void showAccountChangeHint() {
        if (accountSwitchHintShown) return;

        if (accountSwitchHint == null && HintsController.Hint.AccountSwitchHint.show()) {
            accountChangeHintRunnable = () -> {
                accountChangeHintRunnable = null;
                if (lifecycleDestroyed || isFinished || fragmentView == null || getContext() == null
                        || tabs == null || INDEX_PROFILE < 0 || INDEX_PROFILE >= tabs.length
                        || tabsView == null || contentView == null) {
                    return;
                }

                final View v = tabs[INDEX_PROFILE];
                if (v == null || !v.isAttachedToWindow()) {
                    return;
                }
                final float translate = (contentView.getWidth() - ((tabsView.getX() + v.getX()) + v.getWidth()) + v.getWidth() / 2f) / AndroidUtilities.density;

                final HintView2 hint = new HintView2(getContext(), HintView2.DIRECTION_BOTTOM);
                accountSwitchHint = hint;
                hint.setTranslationY(-navigationBarHeight + dp(4));
                hint.setPadding(dp(7.33f), 0, dp(7.33f), 0);
                hint.setMultilineText(false);
                hint.setCloseButton(true);
                hint.setText(getString(R.string.SwitchAccountHint));
                hint.setJoint(1, -translate + 7.33f);
                contentView.addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 100, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL, 0, 0, 0, DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
                hint.setOnHiddenListener(() -> {
                    AndroidUtilities.removeFromParent(hint);
                    if (accountSwitchHint == hint) {
                        accountSwitchHint = null;
                    }
                });
                hint.setDuration(8000);
                hint.show();

                HintsController.Hint.AccountSwitchHint.increment();
            };
            AndroidUtilities.runOnUIThread(accountChangeHintRunnable, 1500);
        }

        accountSwitchHintShown = true;
    }



    private final @NonNull GlassSourceColor iBlur3SourceColor;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabGlass;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabFrosted;

    @Nullable
    private GlassSourceRenderNode getActiveTabSource() {
        final GlassSettings settings = GlassEngine.getCurrentGlassSettings();
        if (!settings.isBlurEnabled) {
            return null;
        }
        return settings.isLiquidGlassEnabled && Build.VERSION.SDK_INT >= 33 ? iBlur3SourceTabGlass : iBlur3SourceTabFrosted;
    }

    private final RectF fragmentPosition = new RectF();
    private final RectF tabsCapturePosition = new RectF();
    private final RectF readerDockBounds = new RectF();
    private final Runnable onFragmentGlassCaptured = this::blur3_onFragmentGlassCaptured;

    private void blur3_onFragmentGlassCaptured() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && iBlur3SourceTabGlass != null) {
            iBlur3SourceTabGlass.invalidateRenderer();
            iBlur3SourceTabFrosted.invalidateRenderer();
            blur3_updateTabGlassDisplayList();
            if (newsModeMotion != null) refreshNewsModeGlassLenses();
        }
    }

    private void blur3_updateFragmentsGlass() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || contentView == null) {
            return;
        }

        final int updateLayoutHeight = updateLayoutWrapper != null && updateLayoutWrapper.isUpdateLayoutVisible() ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int bottom = contentView.getHeight() - navigationBarHeight - updateLayoutHeight - dp(DialogsActivity.MAIN_TABS_MARGIN);
        final int top = bottom - dp(DialogsActivity.MAIN_TABS_HEIGHT);

        final boolean dockVisible = showTabsBar && !hiddenByOverlay && feedBottomPanelProgress < 1f;
        final boolean captureReaders = dockVisible && getActiveTabSource() != null && tabsView != null
                && tabsViewWrapper != null && tabsViewWrapper.isShown() && tabsViewWrapper.getAlpha() > 0f
                && ViewPositionWatcher.computeRectInParent(tabsView, contentView, readerDockBounds)
                && readerDockBounds.height() > 0f;
        for (int i = 0; i < fragmentsArr.size(); i++) {
            BaseFragment page = fragmentsArr.valueAt(i).fragment;
            if (!(page instanceof TabFragmentDelegate)) continue;
            View view = page.fragmentView;
            if (isNewsDockPage(page)) {
                final boolean sourceSwipe = newsModeMotion != null && newsModeMotion.contains(page);
                if (captureReaders && (sourceSwipe ? positionTabGlassPage(view) : locateTabGlassPage(view))) {
                    final float captureTop = readerDockBounds.top - dp(1);
                    final float captureBottom = readerDockBounds.bottom + dp(1);
                    final float left = sourceSwipe ? 0f : -fragmentPosition.left;
                    final float right = sourceSwipe ? view.getWidth() : contentView.getWidth() - fragmentPosition.left;
                    tabsCapturePosition.set(left, captureTop - fragmentPosition.top,
                            right, captureBottom - fragmentPosition.top);
                    if (tabsCapturePosition.intersect(0, 0, view.getWidth(), view.getHeight())) {
                        page.setParentGlass(tabsCapturePosition, onFragmentGlassCaptured);
                        continue;
                    }
                }
                page.setParentGlass(null, null);
            } else if (view != null && view.getWidth() > 0) {
                if (!dockVisible || top >= view.getHeight()) {
                    page.setParentGlass(null, null);
                } else {
                    tabsCapturePosition.set(0, top - dp(1), view.getWidth(), bottom + dp(1));
                    page.setParentGlass(tabsCapturePosition, onFragmentGlassCaptured);
                }
            }
        }
    }

    private void blur3_invalidateBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || fragmentView == null) {
            return;
        }

        blur3_updateFragmentsGlass();
        blur3_updateTabGlassDisplayList();
    }

    private void blur3_updateTabGlassDisplayList() {
        final GlassSourceRenderNode source = getActiveTabSource();
        if (source != null && fragmentView != null) {
            source.setSize(fragmentView.getMeasuredWidth(), fragmentView.getMeasuredHeight());
            source.updateDisplayListIfNeeded();
        }
    }

    private void blur3_updateFadeColors() {
        blur3_updateFadeColors(getEstBackgroundColor());
    }

    private void blur3_updateFadeColors(int color) {
        if (iBlur3SourceColor.getColor() != color) {
            iBlur3SourceColor.setColor(color);
            if (fadeView != null) {
                fadeView.setColor(color);
            }
        }
    }

    private void blur3_updateColors() {
        blur3_updateFadeColors();
        if (tabsViewBackground != null) {
            tabsViewBackground.updateColors();
        }
        if (searchButtonBackground != null) {
            searchButtonBackground.updateColors();
        }
        blur3_invalidateBlur();
        if (tabsView != null) {
            tabsView.updateColors();
        }
        if (tabs != null) {
            for (GlassTabView tabView : tabs) {
                tabView.updateColorsLottie();
            }
        }
        if (searchButton != null) {
            searchButton.invalidate();
            searchButton.updateColorsLottie();
        }
    }


    private void onSearchButtonClick() {
        if (isPaused() || viewPager == null || lifecycleDestroyed || isFinished) return;
        if (newsModeMotion != null) newsModeMotion.finishForNavigation();
        if (viewPager.isPageTransitionRunning()) {
            pendingTabSearch = true;
            return;
        }
        pendingTabSearch = false;
        if (app.nimarkogram.messenger.AppConfig.mainTabsForceOpenChats) {
            openSearchChats();
            return;
        }
        BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment instanceof ChannelFeedActivity feed) {
            if (isCurrentFeedTab(feed) && !viewPager.isPageTransitionRunning()) feed.openTabSearch();
            return;
        }
        if (fragment instanceof NewsActivity news) {
            if (canMountFeed() && !viewPager.isPageTransitionRunning()) news.openNewsTabSearch();
            return;
        }
        if (fragment instanceof SettingsActivity) {
            ((SettingsActivity) fragment).openSearch();
            return;
        }
        openSearchChats();
    }

    private void openSearchChats() {
        if (viewPager == null) return;
        pendingChatsSearch = true;
        if (viewPager.isPageTransitionRunning()) return;
        if (viewPager.getCurrentPosition() == posChats()) {
            openPendingChatsSearch();
        } else {
            selectTab(posChats(), true);
            viewPager.scrollToPosition(posChats());
        }
    }

    private void openPendingChatsSearch() {
        if (!pendingChatsSearch || lifecycleDestroyed || isFinished || fragmentView == null) return;
        final BaseFragment visibleFragment = getCurrentVisibleFragment();
        if (viewPager.getCurrentPosition() == posChats() && visibleFragment instanceof DialogsActivity) {
            pendingChatsSearch = false;
            ((DialogsActivity) visibleFragment).search("", true);
        }
    }

    @Override
    public EdgeToEdgeSupportMode getEdgeToEdgeSupportMode() {
        return EdgeToEdgeSupportMode.FULL;
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            super.onThemeColorsChanged();
            blur3_updateColors();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_dialogBackground);
        keys.add(Theme.key_windowBackgroundWhite);
    }
}
