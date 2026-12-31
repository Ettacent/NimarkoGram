/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.ActionBar;

import static org.telegram.messenger.AndroidUtilities.dp;
import android.animation.Animator;
import android.animation.AnimatorSet;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Trace;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.ScrollCaptureSession;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

import android.widget.ScrollView;
import androidx.annotation.CallSuper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.GiftAuctionController;
import org.telegram.messenger.LocationController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.SecretChatHelper;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.utils.DebugRecordingCanvas;
import org.telegram.messenger.utils.LeakDetector;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ArticleViewer;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SectionsScrollView;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Stories.StoryViewer;
import org.telegram.ui.bots.BotWebViewAttachedSheet;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;
import org.telegram.utils.glass.GlassEngine;

import java.util.ArrayList;

import java.util.HashSet;
public abstract class BaseFragment {

    public boolean isFinished;
    private long navigationRequestGeneration;
    public java.util.function.BooleanSupplier captureNavigationRequest() {
        final long generation = ++navigationRequestGeneration;
        final INavigationLayout layout = parentLayout;
        final int account = currentAccount;
        final int selectedAccount = UserConfig.selectedAccount;
        final BaseFragment top = layout == null ? null : layout.getLastFragment();
        final long topGeneration = top == null ? 0 : top.navigationRequestGeneration;
        final java.util.function.BooleanSupplier layoutCurrent = layout == null
                ? () -> false : layout.captureNavigationRequest();
        return () -> !isFinished && generation == navigationRequestGeneration
                && currentAccount == account && UserConfig.selectedAccount == selectedAccount
                && layout != null && parentLayout == layout && layout.getLastFragment() == top
                && top != null && top.navigationRequestGeneration == topGeneration
                && layoutCurrent.getAsBoolean()
                && !layout.isSwipeInProgress() && !layout.isTransitionAnimationInProgress();
    }
    protected boolean finishing;
    public Dialog visibleDialog;
    protected int currentAccount = UserConfig.selectedAccount;

    public View fragmentView;
    protected INavigationLayout parentLayout;
    protected ActionBar actionBar;
    protected SimpleActionBar simpleActionBar;
    protected boolean inPreviewMode;
    protected boolean inMenuMode;
    protected boolean inBubbleMode;
    protected int classGuid;
    protected Bundle arguments;
    protected boolean hasOwnBackground = false;
    protected boolean isPaused = true;
    protected Dialog parentDialog;
    protected boolean inTransitionAnimation = false;
    protected boolean fragmentBeginToShow;
    private boolean removingFromStack;
    private PreviewDelegate previewDelegate;
    protected View navigationBarFadeView;
    protected Theme.ResourcesProvider resourceProvider;
    private boolean isFullyVisible;
//    public ArrayList<StoryViewer> storyViewerStack;
//    public ArrayList<BotWebViewAttachedSheet> botsStack;
//
    public ArrayList<AttachedSheet> sheetsStack;

    public static interface AttachedSheet {
        public View getWindowView();
        public boolean isShown();
        public void dismiss();
        default void dismiss(boolean tabs) { dismiss(); }
        public void release();

        public boolean isFullyVisible();

        public boolean attachedToParent();

        public boolean onAttachedBackPressed();
        public boolean showDialog(Dialog dialog);

        public void setKeyboardHeightFromParent(int keyboardHeight);

        public boolean isAttachedLightStatusBar();
        public int getNavigationBarColor(int color);

        public void setOnDismissListener(Runnable onDismiss);

        default void setLastVisible(boolean lastVisible) {};

        default public BulletinFactory getBulletinFactory() {
            return null;
        }
    }

    public static interface AttachedSheetWindow {
        default boolean drawBehindNavigationBar() {
            return false;
        }
    }

    @Nullable
    public StoryViewer getLastStoryViewer() {
        if (sheetsStack == null || sheetsStack.isEmpty())
            return null;
        for (int i = sheetsStack.size() - 1; i >= 0; --i) {
            if (sheetsStack.get(i) instanceof StoryViewer && sheetsStack.get(i).isShown()) {
                return (StoryViewer) sheetsStack.get(i);
            }
        }
        return null;
    }

    public AttachedSheet getLastSheet() {
        if (sheetsStack == null || sheetsStack.isEmpty())
            return null;
        for (int i = sheetsStack.size() - 1; i >= 0; --i) {
            if (sheetsStack.get(i).isShown()) {
                return sheetsStack.get(i);
            }
        }
        return null;
    }

    public boolean hasStoryViewer() {
        return getLastStoryViewer() != null;
    }

    public boolean hasSheet() {
        return sheetsStack != null && !sheetsStack.isEmpty();
    }

    public boolean hasShownSheet() {
        if (!hasSheet()) return false;
        for (int i = sheetsStack.size() - 1; i >= 0; --i) {
            if (sheetsStack.get(i).isShown()) {
                return true;
            }
        }
        return false;
    }

    public boolean hasShownFullyVisibleSheet() {
        if (!hasSheet()) return false;
        for (int i = sheetsStack.size() - 1; i >= 0; --i) {
            if (sheetsStack.get(i).isShown() && sheetsStack.get(i).isFullyVisible()) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasSheets(BaseFragment fragment) {
        if (fragment == null) return false;
        if (fragment.hasShownSheet()) return true;
        if (!(fragment.getParentLayout() instanceof ActionBarLayout)) return false;
        final BaseFragment sheetFragment = ((ActionBarLayout) fragment.getParentLayout()).getSheetFragment(false);
        return sheetFragment != null && sheetFragment.hasShownSheet();
    }

    public static boolean hasFullyVisibleSheets(BaseFragment fragment) {
        if (fragment == null) return false;
        if (fragment.hasShownFullyVisibleSheet()) return true;
        if (!(fragment.getParentLayout() instanceof ActionBarLayout)) return false;
        final BaseFragment sheetFragment = ((ActionBarLayout) fragment.getParentLayout()).getSheetFragment(false);
        return sheetFragment != null && sheetFragment.hasShownFullyVisibleSheet();
    }

    public void clearSheets() {
        if (sheetsStack == null || sheetsStack.isEmpty())
            return;
        for (int i = sheetsStack.size() - 1; i >= 0; --i) {
            sheetsStack.get(i).dismiss(true);
        }
        sheetsStack.clear();
    }

    public BaseFragment() {
        this(null);
    }

    public BaseFragment(Bundle args) {
        arguments = args;
        classGuid = ConnectionsManager.generateClassGuid();
        if (BuildConfig.DEBUG_PRIVATE_VERSION) {
            LeakDetector.getInstance().add(this);
        }

        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                return isSupportEdgeToEdge() ? AndroidUtilities.navigationBarHeight : 0;
            }
        });
    }

    public void setCurrentAccount(int account) {
        if (fragmentView != null) {
            throw new IllegalStateException("trying to set current account when fragment UI already created");
        }
        currentAccount = account;
    }

    public boolean hasOwnBackground() {
        return hasOwnBackground;
    }

    public void setHasOwnBackground(boolean hasOwnBackground) {
        this.hasOwnBackground = hasOwnBackground;
    }

    public boolean getFragmentBeginToShow() {
        return fragmentBeginToShow;
    }

    public ActionBar getActionBar() {
        return actionBar;
    }

    public View getFragmentView() {
        return fragmentView;
    }
    protected app.nimarkogram.messenger.notifications.NotificationInlinePanel notificationInlinePanel;
    private app.nimarkogram.messenger.notifications.NotificationListGlassSource notificationGlassSource;
    private View[] notificationGlassContents;
    public final View getExistingInAppNotificationPanel() {
        return notificationInlinePanel;
    }
    protected void releaseInAppNotificationPanel() {
        notificationGlassSource = null;
        notificationGlassContents = null;
        if (notificationInlinePanel != null) {
            notificationInlinePanel.release();
            notificationInlinePanel = null;
        }
    }
    protected boolean overlaysInAppNotifications() { return false; }

    protected boolean supportsListNotices() { return false; }

    public org.telegram.ui.Components.AnimatedLinearLayout getInAppNotificationPanel() {
        if (!(fragmentView instanceof android.widget.FrameLayout)) return null;
        if (simpleActionBar != null && supportsListNotices()) {
            if (isInBubbleMode() || parentLayout != null && parentLayout.isSheet()
                    || simpleActionBar.getParent() != fragmentView || !(listViewForSimpleGlass instanceof RecyclerListView)
                    || listViewForSimpleGlass.getParent() != fragmentView || !fragmentView.isShown()
                    || !simpleActionBar.isShown() || isPaused() || isInPreviewMode()) return null;
        } else if (actionBar == null || actionBar.getParent() == fragmentView || !actionBar.shouldAddToContainer()) {
            return null;
        }
        if (notificationInlinePanel == null || notificationInlinePanel.getParent() != fragmentView) {
            releaseInAppNotificationPanel();
            android.widget.FrameLayout root = (android.widget.FrameLayout) fragmentView;
            java.util.ArrayList<View> contents = new java.util.ArrayList<>();
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                if (root instanceof org.telegram.ui.Components.SizeNotifierFrameLayout
                        && child == ((org.telegram.ui.Components.SizeNotifierFrameLayout) root).backgroundView) continue;
                if (child.getLayoutParams().height == ViewGroup.LayoutParams.MATCH_PARENT) contents.add(child);
            }
            if (contents.isEmpty()) return null;
            notificationGlassContents = contents.toArray(new View[0]);
            notificationInlinePanel = overlaysInAppNotifications()
                    ? new app.nimarkogram.messenger.notifications.NotificationInlinePanel(this, root).floatingNotice()
                    : new app.nimarkogram.messenger.notifications.NotificationInlinePanel(this, root, notificationGlassContents);
        }
        return notificationInlinePanel;
    }

    public void setFragmentView(View fragmentView) {
        this.fragmentView = fragmentView;
    }
    protected final GlassEngine glassEngine = new GlassEngine();

    public View performCreateView(Context context) {
        if (!BuildConfig.DEBUG_PRIVATE_VERSION) {
            return performCreateViewImpl(context);
        }

        final String className = getClass().getSimpleName();
        final String sectionNameBase = "Fragment#createView#";
        final String sectionName = TextUtils.isEmpty(className) ? sectionNameBase : (sectionNameBase + className);
        Trace.beginSection(sectionName);
        try {
            return performCreateViewImpl(context);
        } finally {
            Trace.endSection();
        }
    }
    private View performCreateViewImpl(Context context) {
        headerMenuSourceGeneration++;
        headerMenusInactive = false;
        final View view = createView(context);
        final RecyclerListView listViewForGlass = getListViewForSimpleGlass();
        final SectionsScrollView scrollViewForGlass = getScrollViewForSimpleGlass();

        listViewForSimpleGlass = listViewForGlass != null ? listViewForGlass : scrollViewForGlass;
        if (listViewForSimpleGlass != null && view instanceof FrameLayout) {
            final BaseFragmentSimpleGlass simpleGlass = getBaseSimpleGlass();

            final View header = simpleActionBar != null ? simpleActionBar : actionBar;
            if (listViewForGlass != null) {
                simpleGlass.setViews((FrameLayout) view, listViewForGlass, header, resourceProvider);
            } else if (scrollViewForGlass != null) {
                simpleGlass.setViews((FrameLayout) view, scrollViewForGlass, header, resourceProvider);
            }

            if (useFadeDrawableForActionBar() && header != null) {
                header.setBackground(simpleGlass.createActionBarFadeDrawable(header));
            }
            BaseFragmentSimpleGlass.setListViewParams(listViewForSimpleGlass, getSimpleGlassTopInset(), mSystemInsets.bottom, ActionBar.getCurrentActionBarHeight(), 0);

            if (drawEdgeNavigationBar()) {
                navigationBarFadeView = new View(context);
                navigationBarFadeView.setBackground(simpleGlass.createNavigationBarFadeDrawable(navigationBarFadeView));
                FrameLayout.LayoutParams lp = LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.BOTTOM);
                lp.height = mSystemInsets.bottom;
                ((FrameLayout) view).addView(navigationBarFadeView, lp);
            }
        }
        onViewCreated(view);
        return view;
    }

    protected boolean useFadeDrawableForActionBar() {
        return true;
    }
    @CallSuper
    protected void onViewCreated(View view) {
        glassEngine.setRoot(view);
    }

    protected View createView(Context context) {
        return null;
    }

    public Bundle getArguments() {
        return arguments;
    }

    public int getCurrentAccount() {
        return currentAccount;
    }

    public int getClassGuid() {
        return classGuid;
    }

    public boolean isSwipeBackEnabled(MotionEvent event) {
        return true;
    }

    public void setInBubbleMode(boolean value) {
        inBubbleMode = value;
    }

    public boolean isInBubbleMode() {
        return inBubbleMode;
    }

    public boolean isInPreviewMode() {
        return inPreviewMode;
    }

    public boolean getInPassivePreviewMode() {
        return parentLayout != null && parentLayout.isInPassivePreviewMode();
    }

    public boolean isActionBarCrossfadeEnabled() {
        return actionBar != null;
    }

    public INavigationLayout.BackButtonState getBackButtonState() {
        return actionBar != null ? actionBar.getBackButtonState() : null;
    }

    public void setInPreviewMode(boolean value) {
        inPreviewMode = value;
        if (actionBar != null) {
            actionBar.setOccupyStatusBar(!inPreviewMode);
        }
        if (simpleActionBar != null) {
            simpleActionBar.setOccupyStatusBar(!inPreviewMode);
        }
    }

    public void setInMenuMode(boolean value) {
        inMenuMode = value;
    }

    public void onPreviewOpenAnimationEnd() {
    }

    protected boolean hideKeyboardOnShow() {
        return true;
    }

    public boolean onIconPackResourcesChanged() {
        return false;
    }
    public void clearViews() {
        headerMenuSourceGeneration++;
        headerMenusInactive = true;
        disposeMenuOverlays();
        releaseInAppNotificationPanel();
        if (fragmentView != null) {
            ViewGroup parent = (ViewGroup) fragmentView.getParent();
            if (parent != null) {
                try {
                    onRemoveFromParent();
                    parent.removeViewInLayout(fragmentView);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            fragmentView = null;
        }
        if (actionBar != null) {
            ViewGroup parent = (ViewGroup) actionBar.getParent();
            if (parent != null) {
                try {
                    parent.removeViewInLayout(actionBar);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            actionBar = null;
        }
        if (simpleActionBar != null) {
            AndroidUtilities.removeFromParent(simpleActionBar);
            simpleActionBar = null;
        }
        clearSheets();
        parentLayout = null;
    }

    public void onRemoveFromParent() {
        if (sheetsStack == null || sheetsStack.isEmpty())
            return;
        updateSheetsVisibility();
    }

    private static void nmClearClickListenersDeep(android.view.View v) {
        if (v == null) {
            return;
        }
        try {
            if (v.hasOnClickListeners()) {
                v.setOnClickListener(null);
            }
            v.setOnLongClickListener(null);
        } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0, n = g.getChildCount(); i < n; i++) {
                nmClearClickListenersDeep(g.getChildAt(i));
            }
        }
    }

    public void setParentFragment(BaseFragment fragment) {
        setParentLayout(fragment.parentLayout);
        fragmentView = createView(parentLayout.getView().getContext());
        if (fragmentView != null && app.nimarkogram.messenger.AppConfig.disableVibration) {
            app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
        }
    }

    public void setParentLayout(INavigationLayout layout) {
        if (parentLayout != layout) {
            parentLayout = layout;
            inBubbleMode = parentLayout != null && parentLayout.isInBubbleMode();
            if (fragmentView != null) {
                ViewGroup parent = (ViewGroup) fragmentView.getParent();
                if (parent != null) {
                    try {
                        onRemoveFromParent();
                        parent.removeViewInLayout(fragmentView);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
                if (parentLayout != null && parentLayout.getView().getContext() != fragmentView.getContext()) {
                    fragmentView = null;
                    clearSheets();
                }
            }
            if (actionBar != null) {
                boolean differentParent = parentLayout != null && parentLayout.getView().getContext() != actionBar.getContext();
                if (actionBar.shouldAddToContainer() || differentParent) {
                    ViewGroup parent = (ViewGroup) actionBar.getParent();
                    if (parent != null) {
                        try {
                            parent.removeViewInLayout(actionBar);
                        } catch (Exception e) {
                            FileLog.e(e);
                        }
                    }
                }
                if (differentParent) {
                    actionBar = null;
                }
            }
            if (simpleActionBar != null && parentLayout != null && parentLayout.getView().getContext() != simpleActionBar.getContext()) {
                AndroidUtilities.removeFromParent(simpleActionBar);
                simpleActionBar = null;
            }
            if (parentLayout != null && useSimpleActionBar()) {
                if (simpleActionBar == null) {
                    simpleActionBar = createSimpleActionBar(parentLayout.getView().getContext());
                    simpleActionBar.setMenuOverlayProvider(this::getSimpleMenuOverlay);
                    simpleActionBar.setMenuOverlaySourceAvailability(this::isHeaderMenuOverlaySourceActive);
                    simpleActionBar.setMenuOverlaySourceFragment(this);
                }
            } else if (parentLayout != null && actionBar == null) {
                actionBar = createActionBar(parentLayout.getView().getContext());
                if (actionBar != null) {
                    actionBar.parentFragment = this;
                }
            }
        }
    }

    protected boolean useSimpleActionBar() {
        return false;
    }

    public boolean clipsScrimUnderOccluders() {
        return false;
    }

    public SimpleActionBar createSimpleActionBar(Context context) {
        final SimpleActionBar simpleActionBar = new SimpleActionBar(context, getResourceProvider());
        if (inPreviewMode || inBubbleMode || parentLayout != null && parentLayout.isLayersLayout()) {
            simpleActionBar.setOccupyStatusBar(false);
        }
        return simpleActionBar;
    }

    @Nullable
    public SimpleActionBar getSimpleActionBar() {
        return simpleActionBar;
    }

    private SimpleActionBarMenuOverlay simpleMenuOverlay;
    private boolean disposingMenuOverlays;
    private boolean headerMenusInactive;
    private long headerMenuSourceGeneration;

    public long getHeaderMenuSourceGeneration() {
        return headerMenuSourceGeneration;
    }

    public boolean canShowHeaderMenuOverlay() {
        return isHeaderMenuOverlaySourceActive();
    }

    public boolean isHeaderMenuOverlaySourceActive() {
        return !isFinished && !isPaused && !headerMenusInactive && !disposingMenuOverlays;
    }

    public void restoreHeaderMenusAfterSlide() {
        if (!isFinished && !isPaused && parentLayout != null && parentLayout.getLastFragment() == this
                && fragmentView != null && fragmentView.isAttachedToWindow() && fragmentView.isShown()) {
            headerMenusInactive = false;
        }
    }

    @Nullable
    private BaseFragment simpleMenuOverlayHost;

    public void setSimpleMenuOverlayHost(@Nullable BaseFragment host) {
        if (simpleMenuOverlayHost != host) {
            headerMenuSourceGeneration++;
            closeOwnedMenuOverlays(false);
        }
        simpleMenuOverlayHost = host;
    }

    @Nullable
    public SimpleActionBarMenuOverlay peekMenuOverlay() {
        if (actionBar != null && actionBar.getOpenMenuOverlay() != null) {
            return actionBar.getOpenMenuOverlay();
        }
        if (simpleActionBar != null && simpleActionBar.getOpenMenuOverlay() != null) {
            return simpleActionBar.getOpenMenuOverlay();
        }
        return simpleMenuOverlay != null && simpleMenuOverlay.getVisibility() == View.VISIBLE ? simpleMenuOverlay : null;
    }

    public boolean hasSheetAboveMenu() {
        return hasShownSheet();
    }

    public boolean handleMenuOverlayBack(boolean invoked) {
        if (hasSheetAboveMenu()) return false;
        final SimpleActionBarMenuOverlay overlay = peekMenuOverlay();
        if (overlay != null) {
            if (invoked) overlay.close(true);
            return true;
        }
        if (HeaderMenuOverlay.hasOwnedMenu(fragmentView)) {
            if (invoked) HeaderMenuOverlay.closeOwned(fragmentView, true);
            return true;
        }
        return false;
    }

    private void closeOwnedMenuOverlays(boolean animated) {
        final boolean disposing = disposingMenuOverlays;
        disposingMenuOverlays = true;
        try {
            if (actionBar != null) actionBar.closeMenuOverlay(animated);
            if (simpleActionBar != null) simpleActionBar.closeMenuOverlay(animated);
            if (simpleMenuOverlay != null) simpleMenuOverlay.close(animated);
            HeaderMenuOverlay.closeOwned(fragmentView, animated);
        } finally {
            disposingMenuOverlays = disposing;
        }
    }

    private void disposeMenuOverlays() {
        final SimpleActionBarMenuOverlay overlay = simpleMenuOverlay;
        final boolean disposing = disposingMenuOverlays;
        disposingMenuOverlays = true;
        simpleMenuOverlay = null;
        try {
            closeOwnedMenuOverlays(false);
        } finally {
            try {
                if (overlay != null) {
                    try {
                        overlay.close(false);
                    } finally {
                        AndroidUtilities.removeFromParent(overlay);
                    }
                }
            } finally {
                disposingMenuOverlays = disposing;
            }
        }
    }

    @Nullable
    public SimpleActionBarMenuOverlay getSimpleMenuOverlay() {
        if (!canShowHeaderMenuOverlay()) return null;
        if (simpleMenuOverlayHost != null && simpleMenuOverlayHost.fragmentView != null) {
            return simpleMenuOverlayHost.getSimpleMenuOverlay();
        }
        final ViewGroup root;
        if (actionBar != null && actionBar.shouldAddToContainer() && actionBar.getParent() instanceof FrameLayout) {
            root = (FrameLayout) actionBar.getParent();
        } else if (fragmentView instanceof FrameLayout) {
            root = (ViewGroup) fragmentView;
        } else if (simpleActionBar != null && simpleActionBar.getParent() instanceof FrameLayout) {
            root = (ViewGroup) simpleActionBar.getParent();
        } else {
            return null;
        }
        if (!root.isAttachedToWindow()) return null;
        if (simpleMenuOverlay == null || simpleMenuOverlay.getParent() != root) {
            final SimpleActionBarMenuOverlay oldOverlay = simpleMenuOverlay;
            final View ownerView = fragmentView;
            final ActionBar ownerBar = actionBar;
            simpleMenuOverlay = null;
            disposingMenuOverlays = true;
            try {
                if (oldOverlay != null) {
                    try {
                        oldOverlay.close(false);
                    } finally {
                        AndroidUtilities.removeFromParent(oldOverlay);
                    }
                }
            } finally {
                disposingMenuOverlays = false;
            }
            if (!canShowHeaderMenuOverlay() || !root.isAttachedToWindow()
                    || ownerView != fragmentView || ownerBar != actionBar) return null;
            simpleMenuOverlay = new SimpleActionBarMenuOverlay(root.getContext());
            root.addView(simpleMenuOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        return simpleMenuOverlay;
    }

    @Nullable
    private SimpleButtonMenuHost simpleButtonMenuHost;

    public void showSimpleMenu(View button, ItemOptions options, boolean down) {
        showSimpleMenu(button, options, down, 0, 0);
    }

    public void showSimpleMenu(View button, ItemOptions options, boolean down, int shiftX, int shiftY) {
        if (!(options.getLayout() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout) || !showSimpleMenu(button, null, shiftX, shiftY, (ActionBarPopupWindow.ActionBarPopupWindowLayout) options.getLayout(), down, null)) {
            options.show();
            return;
        }
        options.setOnDismiss(() -> closeOpenMenuOverlay(true));
    }

    public boolean showSimpleMenu(View button, ActionBarPopupWindow.ActionBarPopupWindowLayout content, boolean down, @Nullable Runnable onClosed) {
        return showSimpleMenu(button, null, 0, 0, content, down, onClosed);
    }

    public boolean showSimpleMenu(View button, @Nullable RectF startRect, int shiftX, int shiftY, ActionBarPopupWindow.ActionBarPopupWindowLayout content, boolean down, @Nullable Runnable onClosed) {
        if (simpleGlass == null || simpleActionBar == null || !button.isAttachedToWindow() || button.getWidth() <= 0) {
            return false;
        }
        final SimpleActionBarMenuOverlay overlay = getSimpleMenuOverlay();
        if (overlay == null) {
            return false;
        }
        if (overlay.isOpened()) {
            return true;
        }
        if (simpleButtonMenuHost == null) {
            simpleButtonMenuHost = new SimpleButtonMenuHost(overlay, simpleGlass, getResourceProvider());
        }
        simpleButtonMenuHost.setButton(button);
        simpleButtonMenuHost.setMenuDown(down);
        simpleButtonMenuHost.setStartRect(startRect);
        simpleButtonMenuHost.setMenuShift(shiftX, shiftY);
        overlay.setOnClosed(onClosed);
        overlay.open(simpleButtonMenuHost, content);
        return true;
    }

    public ActionBar createActionBar(Context context) {
        ActionBar actionBar = new ActionBar(context, getResourceProvider());
        ThemeBind.backgroundColor(actionBar, Theme.key_actionBarDefault, themedColors);
        ThemeBind.actionBarItemsBackgroundColor(actionBar, Theme.key_actionBarDefaultSelector, themedColors, false);
        ThemeBind.actionBarItemsBackgroundColor(actionBar, Theme.key_actionBarActionModeDefaultSelector, themedColors, true);
        ThemeBind.actionBarItemsColor(actionBar, Theme.key_actionBarDefaultIcon, themedColors, false);
        ThemeBind.actionBarItemsColor(actionBar, Theme.key_actionBarActionModeDefaultIcon, themedColors, true);
        if (inPreviewMode || inBubbleMode || parentLayout != null && parentLayout.isLayersLayout()) {
            actionBar.setOccupyStatusBar(false);
        }
        return actionBar;
    }

    public void movePreviewFragment(float dy) {
        parentLayout.movePreviewFragment(dy);
    }

    public void finishPreviewFragment() {
        if (parentLayout != null) {
            parentLayout.finishPreviewFragment();
        }
    }

    public void finishFragment() {
        if (parentDialog != null) {
            parentDialog.dismiss();
            return;
        }
        if (inPreviewMode && previewDelegate != null) {
            previewDelegate.finishFragment();
        } else {
            finishFragment(true);
        }
    }

    public void setFinishing(boolean finishing) {
        this.finishing = finishing;
    }

    public boolean finishFragment(boolean animated) {
        if (isFinished || parentLayout == null) {
            return false;
        }
        finishing = true;
        parentLayout.closeLastFragment(animated);
        return true;
    }

    public void removeSelfFromStack() {
        removeSelfFromStack(false);
    }

    public void removeSelfFromStack(boolean immediate) {
        if (isFinished || parentLayout == null) {
            return;
        }
        if (parentDialog != null) {
            parentDialog.dismiss();
            return;
        }
        parentLayout.removeFragmentFromStack(this, immediate);
    }

    public boolean allowFinishFragmentInsteadOfRemoveFromStack() {
        return true;
    }

    protected boolean isFinishing() {
        return finishing;
    }

    public boolean onFragmentCreate() {
        return true;
    }

    @CallSuper
    public void onFragmentDestroy() {
        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.fragmentDestroyed(this);
        navigationRequestGeneration++;
        headerMenuSourceGeneration++;
        headerMenusInactive = true;
        releaseInAppNotificationPanel();
        getConnectionsManager().cancelRequestsForGuid(classGuid);
        getMessagesStorage().cancelTasksForGuid(classGuid);
        isFinished = true;
        disposeMenuOverlays();
        if (actionBar != null) {
            actionBar.setEnabled(false);
        }
        if (simpleActionBar != null) {
            simpleActionBar.setEnabled(false);
        }

        if (hasForceLightStatusBar() && !AndroidUtilities.isTablet() && getParentLayout().getLastFragment() == this && getParentActivity() != null && !finishing) {
            AndroidUtilities.setLightStatusBar(getParentActivity(), Theme.getColor(Theme.key_actionBarDefault) == Color.WHITE);
        }

        if (sheetsStack != null) {
            for (int i = sheetsStack.size() - 1; i >= 0; --i) {
                AttachedSheet sheet = sheetsStack.get(i);
                sheet.setLastVisible(false);
                sheet.dismiss(true);
                sheetsStack.remove(i);
            }
        }

        try { nmClearClickListenersDeep(actionBar); } catch (Throwable ignored) {}
    }

    public boolean needDelayOpenAnimation() {
        return false;
    }

    protected void resumeDelayedFragmentAnimation() {
        if (parentLayout != null && parentLayout.getLastFragment() == this) {
            parentLayout.resumeDelayedFragmentAnimation();
        }
    }

    public void onUserLeaveHint() {}

    @CallSuper
    public void onResume() {
        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.screenResumed(this);
        isPaused = false;
        headerMenusInactive = false;
        if (actionBar != null) {
            actionBar.onResume();
        }
        if (getLastStoryViewer() != null) {
            getLastStoryViewer().onResume();
            getLastStoryViewer().updatePlayingMode();
        }
    }

    @CallSuper
    public void onPause() {
        navigationRequestGeneration++;
        headerMenuSourceGeneration++;
        headerMenusInactive = true;
        if (actionBar != null) {
            actionBar.onPause();
        }
        closeOwnedMenuOverlays(false);
        isPaused = true;
        try {
            if (visibleDialog != null && visibleDialog.isShowing() && dismissDialogOnPause(visibleDialog)) {
                visibleDialog.dismiss();
                visibleDialog = null;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (getLastStoryViewer() != null) {
            getLastStoryViewer().onPause();
            getLastStoryViewer().updatePlayingMode();
        }
    }

    public void setPaused(boolean paused) {
        if (isPaused == paused) {
            return;
        }

        if (paused) {
            onPause();
        } else {
            onResume();
        }
    }

    public boolean isPaused() {
        return isPaused;
    }

    public BaseFragment getFragmentForAlert(int offset) {
        if (parentLayout == null || parentLayout.getFragmentStack().size() <= 1 + offset) {
            return this;
        }
        return parentLayout.getFragmentStack().get(parentLayout.getFragmentStack().size() - 2 - offset);
    }

    public void onConfigurationChanged(android.content.res.Configuration newConfig) {

    }

    public boolean closeOpenMenuOverlay(boolean invoked) {
        return handleMenuOverlayBack(invoked);
    }

    public boolean onBackPressed(boolean invoked) {
        if (handleMenuOverlayBack(invoked)) return false;
        if (hasShownSheet()) {
            if (invoked) closeSheet();
            return false;
        }
        return true;
    }

    public boolean closeSheet() {
        if (sheetsStack != null) {
            for (int i = sheetsStack.size() - 1; i >= 0; --i) {
                if (sheetsStack.get(i).isShown()) {
                    return sheetsStack.get(i).onAttachedBackPressed();
                }
            }
        }
        return false;
    }

    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {

    }

    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {

    }

    public void saveSelfArgs(Bundle args) {

    }

    public void restoreSelfArgs(Bundle args) {

    }

    public boolean isLastFragment() {
        return parentLayout != null && parentLayout.getLastFragment() == this;
    }

    public INavigationLayout getParentLayout() {
        return parentLayout;
    }

    public FrameLayout getLayoutContainer() {
        if (fragmentView != null) {
            final ViewParent parent = fragmentView.getParent();
            if (parent instanceof FrameLayout) {
                return (FrameLayout) parent;
            }
        }
        return null;
    }

    public FrameLayout getBulletinLayoutContainer() {
        return getLayoutContainer();
    }

    public boolean presentFragmentAsPreview(BaseFragment fragment) {
        return allowPresentFragment() && parentLayout != null && parentLayout.presentFragmentAsPreview(fragment);
    }

    public boolean presentFragmentAsPreviewWithMenu(BaseFragment fragment, ActionBarPopupWindow.ActionBarPopupWindowLayout menu) {
        return allowPresentFragment() && parentLayout != null && parentLayout.presentFragmentAsPreviewWithMenu(fragment, menu);
    }

    public boolean presentFragment(BaseFragment fragment) {
        return allowPresentFragment() && parentLayout != null && parentLayout.presentFragment(fragment);
    }

    public boolean presentFragment(BaseFragment fragment, boolean removeLast) {
        return allowPresentFragment() && parentLayout != null && parentLayout.presentFragment(fragment, removeLast);
    }

    public boolean presentFragment(BaseFragment fragment, boolean removeLast, boolean forceWithoutAnimation) {
        return allowPresentFragment() && parentLayout != null && parentLayout.presentFragment(fragment, removeLast, forceWithoutAnimation, true, false, null);
    }

    public boolean presentFragment(INavigationLayout.NavigationParams params) {
        return allowPresentFragment() && parentLayout != null && parentLayout.presentFragment(params);
    }

    public Activity getParentActivity() {
        if (parentLayout != null) {
            return parentLayout.getParentActivity();
        }
        return null;
    }

    public Context getContext() {
        return getParentActivity();
    }

    protected void setParentActivityTitle(CharSequence title) {
        Activity activity = getParentActivity();
        if (activity != null) {
            activity.setTitle(title);
        }
    }

    public void startActivityForResult(final Intent intent, final int requestCode) {
        if (parentLayout != null) {
            parentLayout.startActivityForResult(intent, requestCode);
        }
    }

    public void dismissCurrentDialog() {
        if (visibleDialog == null) {
            return;
        }
        try {
            visibleDialog.dismiss();
            visibleDialog = null;
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public boolean dismissDialogOnPause(Dialog dialog) {
        return true;
    }

    public boolean canBeginSlide() {
        return true;
    }

    public void onBeginSlide() {
        navigationRequestGeneration++;
        headerMenuSourceGeneration++;
        headerMenusInactive = true;
        closeOwnedMenuOverlays(false);
        try {
            if (visibleDialog != null && visibleDialog.isShowing()) {
                visibleDialog.dismiss();
                visibleDialog = null;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (actionBar != null) {
            actionBar.onPause();
        }
    }

    public void onSlideProgress(boolean isOpen, float progress) {

    }

    public boolean keepMaterialBackdropStationary() {
        return false;
    }

    public void onTransitionAnimationProgress(boolean isOpen, float progress) {

    }

    public void onTransitionAnimationStart(boolean isOpen, boolean backward) {
        inTransitionAnimation = true;
        if (isOpen) {
            fragmentBeginToShow = true;
        }
    }

    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        inTransitionAnimation = false;
    }

    public void onBecomeFullyVisible() {
        if (!isPaused) headerMenusInactive = false;
        isFullyVisible = true;
        AccessibilityManager mgr = (AccessibilityManager) ApplicationLoader.applicationContext.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (mgr.isEnabled()) {
            ActionBar actionBar = getActionBar();
            if (actionBar != null || simpleActionBar != null) {
                String title = actionBar != null ? actionBar.getTitle() : simpleActionBar.getTitle();
                if (!TextUtils.isEmpty(title)) {
                    setParentActivityTitle(title);
                }
            }
        }
        if (fullyVisibleListener != null) {
            Runnable c = fullyVisibleListener;
            fullyVisibleListener = null;
            c.run();
        }
        updateSheetsVisibility();
        checkSystemBarColors();
    }

    protected void checkSystemBarColors() {
        Activity activity = getParentActivity();
        if (activity instanceof LaunchActivity) {
            ((LaunchActivity) activity).checkSystemBarColors(true, true, true);
        }
    }

    protected void updateSheetsVisibility() {
        if (sheetsStack == null) return;
        for (int i = 0; i < sheetsStack.size(); ++i) {
            AttachedSheet sheet = sheetsStack.get(i);
            sheet.setLastVisible(i == sheetsStack.size() - 1 && isFullyVisible);
        }
    }

    private Runnable fullyVisibleListener;
    public void whenFullyVisible(Runnable callback) {
        fullyVisibleListener = callback;
    }

    public int getPreviewHeight() {
        return LayoutHelper.MATCH_PARENT;
    }

    public void onBecomeFullyHidden() {
        isFullyVisible = false;
        headerMenuSourceGeneration++;
        headerMenusInactive = true;
        closeOwnedMenuOverlays(false);
        updateSheetsVisibility();
    }

    public AnimatorSet onCustomTransitionAnimation(boolean isOpen, Runnable callback) {
        return null;
    }

    public void onLowMemory() {

    }

    public Dialog showDialog(Dialog dialog) {
        return showDialog(dialog, false, null);
    }

    public Dialog showDialog(Dialog dialog, Dialog.OnDismissListener onDismissListener) {
        return showDialog(dialog, false, onDismissListener);
    }

    public Dialog showDialog(Dialog dialog, boolean allowInTransition, final Dialog.OnDismissListener onDismissListener) {
        if (dialog == null || parentLayout == null || parentLayout.isTransitionAnimationInProgress() || parentLayout.isSwipeInProgress() || !allowInTransition && parentLayout.checkTransitionAnimation()) {
            return null;
        }
        if (sheetsStack != null) {
            for (int i = sheetsStack.size() - 1; i >= 0; --i) {
                if (sheetsStack.get(i).isShown()) {
                    if (sheetsStack.get(i).showDialog(dialog)) {
                        return dialog;
                    }
                }
            }
        }
        try {
            if (visibleDialog != null) {
                visibleDialog.dismiss();
                visibleDialog = null;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        try {
            visibleDialog = dialog;
            visibleDialog.setCanceledOnTouchOutside(true);
            visibleDialog.setOnDismissListener(dialog1 -> {
                if (onDismissListener != null) {
                    onDismissListener.onDismiss(dialog1);
                }
                onDialogDismiss((Dialog) dialog1);
                if (dialog1 == visibleDialog) {
                    visibleDialog = null;
                }
            });
            visibleDialog.show();
            return visibleDialog;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    protected void onDialogDismiss(Dialog dialog) {

    }

    protected void onPanTranslationUpdate(float y) {

    }

    protected void onPanTransitionStart() {

    }

    protected void onPanTransitionEnd() {

    }

    public Dialog getVisibleDialog() {
        return visibleDialog;
    }

    public void setVisibleDialog(Dialog dialog) {
        visibleDialog = dialog;
    }

    public boolean extendActionMode(Menu menu) {
        return false;
    }

    public void onThemeColorsChanged() {
    }

    public void addThemeColorKeys(HashSet<Integer> keys) {
    }

    public ArrayList<ThemeDescription> getThemeDescriptions() {
        return new ArrayList<>();
    }

    public AccountInstance getAccountInstance() {
        return AccountInstance.getInstance(currentAccount);
    }

    public MessagesController getMessagesController() {
        return getAccountInstance().getMessagesController();
    }

    public GiftAuctionController getGiftAuctionsController() {
        return getAccountInstance().getGiftAuctionsController();
    }

    protected ContactsController getContactsController() {
        return getAccountInstance().getContactsController();
    }

    public MediaDataController getMediaDataController() {
        return getAccountInstance().getMediaDataController();
    }

    public ConnectionsManager getConnectionsManager() {
        return getAccountInstance().getConnectionsManager();
    }

    public LocationController getLocationController() {
        return getAccountInstance().getLocationController();
    }

    protected NotificationsController getNotificationsController() {
        return getAccountInstance().getNotificationsController();
    }

    public MessagesStorage getMessagesStorage() {
        return getAccountInstance().getMessagesStorage();
    }

    public SendMessagesHelper getSendMessagesHelper() {
        return getAccountInstance().getSendMessagesHelper();
    }

    public FileLoader getFileLoader() {
        return getAccountInstance().getFileLoader();
    }

    protected SecretChatHelper getSecretChatHelper() {
        return getAccountInstance().getSecretChatHelper();
    }

    public DownloadController getDownloadController() {
        return getAccountInstance().getDownloadController();
    }

    protected SharedPreferences getNotificationsSettings() {
        return getAccountInstance().getNotificationsSettings();
    }

    public NotificationCenter getNotificationCenter() {
        return getAccountInstance().getNotificationCenter();
    }

    public MediaController getMediaController() {
        return MediaController.getInstance();
    }

    public UserConfig getUserConfig() {
        return getAccountInstance().getUserConfig();
    }

    public void setFragmentPanTranslationOffset(int offset) {
        if (parentLayout != null) {
            parentLayout.setFragmentPanTranslationOffset(offset);
        }
    }

    public void saveKeyboardPositionBeforeTransition() {

    }

    public Animator getCustomSlideTransition(boolean topFragment, boolean backAnimation, float distanceToMove) {
        return null;
    }

    protected boolean shouldOverrideSlideTransition(boolean topFragment, boolean backAnimation) {
        return false;
    }

    public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {

    }

    public INavigationLayout[] showAsSheet(BaseFragment fragment) {
        return showAsSheet(fragment, null);
    }

    public INavigationLayout[] showAsSheet(BaseFragment fragment, BottomSheetParams params) {
        if (getParentActivity() == null) {
            return null;
        }
        final java.util.function.BooleanSupplier requestCurrent = captureNavigationRequest();
        if (fragment instanceof org.telegram.ui.ProfileActivity) {
            if (((org.telegram.ui.ProfileActivity) fragment).prepareChatForNavigation(requestCurrent,
                    () -> showAsSheet(fragment, params))) {
                return null;
            }
        }
        if (fragment instanceof org.telegram.ui.ChatActivity chat && chat.needsPeerPreparation()
                && chat.preparePeerForNavigation(requestCurrent, () -> {
                    if (chat.getMessagesController().checkCanOpenChat(chat.getArguments(), this)) showAsSheet(chat, params);
                }, () -> {})) return null;
        BottomSheet[] bottomSheet = new BottomSheet[1];
        INavigationLayout[] actionBarLayout = new INavigationLayout[]{INavigationLayout.newLayout(getParentActivity(), false, () -> bottomSheet[0])};
        actionBarLayout[0].setIsSheet(true);
        LaunchActivity.instance.sheetFragmentsStack.add(actionBarLayout[0]);
        fragment.onTransitionAnimationStart(true, false);
        final boolean edgeToEdge = fragment.isSupportEdgeToEdge();
        bottomSheet[0] = new BottomSheet(getParentActivity(), true, fragment.getResourceProvider()) {
            {
                occupyNavigationBar = params != null && params.occupyNavigationBar;
                occupyNavigationBarWithoutKeyboard = edgeToEdge && !occupyNavigationBar;
                useSmoothKeyboard = edgeToEdge && !occupyNavigationBar;
                drawNavigationBar = !occupyNavigationBar && !edgeToEdge;
                if (!edgeToEdge && fragment.useSimpleActionBar()) {
                    behindKeyboardColorKey = Theme.key_windowBackgroundGray;
                }
                actionBarLayout[0].setFragmentStack(new ArrayList<>());
                actionBarLayout[0].addFragmentToStack(fragment);
                actionBarLayout[0].showLastFragment();
                actionBarLayout[0].getView().setPadding(backgroundPaddingLeft, 0, backgroundPaddingLeft, 0);
                ViewGroup view = actionBarLayout[0].getView();
                containerView = view;
                setApplyBottomPadding(false);
                setOnDismissListener(dialog -> {
                    fragment.onPause();
                    fragment.onFragmentDestroy();
                    if (params != null && params.onDismiss != null) {
                        params.onDismiss.run();
                    }
                });
            }

            @Override
            protected void onCreate(Bundle savedInstanceState) {
                super.onCreate(savedInstanceState);
                actionBarLayout[0].setWindow(bottomSheet[0].getWindow());
                if (edgeToEdge && (params == null || !params.occupyNavigationBar)) {
                    AndroidUtilities.setLightNavigationBar(bottomSheet[0], AndroidUtilities.computePerceivedBrightness(fragment.getNavigationBarColor()) >= .721f);
                } else if (params == null || !params.occupyNavigationBar) {
                    fixNavigationBarKey(fragment.useSimpleActionBar() ? Theme.key_windowBackgroundGray : Theme.key_dialogBackgroundGray);
                } else {
                    AndroidUtilities.setLightNavigationBar(bottomSheet[0], true);
                }
                AndroidUtilities.setLightStatusBar(this, fragment.isLightStatusBar());
                fragment.onBottomSheetCreated();
            }

            @Override
            protected boolean canDismissWithSwipe() {
                return false;
            }

            @Override
            protected boolean canSwipeToBack(MotionEvent event) {
                if (params != null && params.transitionFromLeft && actionBarLayout[0] != null && actionBarLayout[0].getFragmentStack().size() <= 1) {
                    if (actionBarLayout[0].getFragmentStack().size() == 1) {
                        BaseFragment lastFragment = actionBarLayout[0].getFragmentStack().get(0);
                        if (!lastFragment.isSwipeBackEnabled(event)) {
                            return false;
                        }
                        final View root = lastFragment.getFragmentView();
                        if (event != null && root instanceof ViewGroup && root.isAttachedToWindow()) {
                            final int[] location = new int[2];
                            root.getLocationOnScreen(location);
                            if (ActionBarLayout.findScrollingChild((ViewGroup) root, event.getRawX() - location[0], event.getRawY() - location[1]) != null) {
                                return false;
                            }
                        }
                    }
                    return true;
                }
                return false;
            }

            @Override
            public void onBackPressed() {
                if (actionBarLayout[0] == null || actionBarLayout[0].getFragmentStack().size() <= 1) {
                    if (actionBarLayout[0] != null && !actionBarLayout[0].getFragmentStack().isEmpty()) {
                        final BaseFragment fragment = actionBarLayout[0].getFragmentStack().get(0);
                        if (fragment.closeOpenMenuOverlay(true) || fragment.simpleActionBar != null && fragment.simpleActionBar.onBackPressed() || !fragment.onBackPressed(true)) {
                            return;
                        }
                    }
                    super.onBackPressed();
                } else {
                    actionBarLayout[0].onBackPressed();
                }
            }

            @Override
            public void dismiss() {
                if (!isDismissed()) {
                    if (params != null && params.onPreFinished != null) {
                        params.onPreFinished.run();
                    }
                }
                super.dismiss();
                LaunchActivity.instance.sheetFragmentsStack.remove(actionBarLayout[0]);
                actionBarLayout[0] = null;
            }

            @Override
            public void onOpenAnimationEnd() {
                fragment.onTransitionAnimationEnd(true, false);
                if (params != null && params.onOpenAnimationFinished != null) {
                    params.onOpenAnimationFinished.run();
                }
            }

            @Override
            protected void onInsetsChanged() {
                final WindowInsets lastInsets = getLastInsets();
                if (edgeToEdge && actionBarLayout[0] != null && lastInsets != null) {
                    final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(WindowInsetsCompat.toWindowInsetsCompat(lastInsets), false);
                    final boolean keyboardShown = lastInsets.getSystemWindowInsetBottom() > AndroidUtilities.navigationBarHeight + dp(10);
                    final Insets insets = Insets.of(0, systemInsets.top, 0, keyboardShown ? 0 : systemInsets.bottom);
                    ViewCompat.dispatchApplyWindowInsets(actionBarLayout[0].getView(), new WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.systemBars(), insets)
                        .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars(), insets)
                        .build());
                }
                if (actionBarLayout[0] != null) {
                    for (BaseFragment baseFragment : actionBarLayout[0].getFragmentStack()) {
                        if (baseFragment.getFragmentView() != null) {
                            if (!edgeToEdge && baseFragment.listViewForSimpleGlass != null) {
                                final WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                                    .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, getStatusBarHeight(), 0, occupyNavigationBar ? getBottomInset() : 0))
                                    .build();
                                baseFragment.onInsetsInternal(baseFragment.getFragmentView(), insets);
                            }
                            baseFragment.getFragmentView().requestLayout();
                        }
                    }
                }
            }
        };
        if (params != null) {
            bottomSheet[0].setAllowNestedScroll(params.allowNestedScroll);
            bottomSheet[0].transitionFromRight(params.transitionFromLeft);
        }
        fragment.setParentDialog(bottomSheet[0]);
        bottomSheet[0].setOpenNoDelay(true);
        bottomSheet[0].show();

        return actionBarLayout;
    }

    public int getThemedColor(int key) {
        return Theme.getColor(key, getResourceProvider());
    }

    private final Theme.ResourcesProvider themedColors = new ThemedColors();

    private class ThemedColors implements Theme.ResourcesProvider {
        @Override
        public int getColor(int key) {
            return getThemedColor(key);
        }
    }

    public Paint getThemedPaint(String paintKey) {
        Paint paint = getResourceProvider() != null ? getResourceProvider().getPaint(paintKey) : null;
        return paint != null ? paint : Theme.getThemePaint(paintKey);
    }

    public Drawable getThemedDrawable(String key) {
        return Theme.getThemeDrawable(key);
    }

    /**
     * @return If this fragment should have light status bar even if it's disabled in debug settings
     */
    public boolean hasForceLightStatusBar() {
        return false;
    }

    public int getNavigationBarColor() {
        int color = Theme.getColor(Theme.key_windowBackgroundGray, getResourceProvider());
        if (sheetsStack != null) {
            for (int i = 0; i < sheetsStack.size(); ++i) {
                AttachedSheet sheet = sheetsStack.get(i);
                if (sheet.attachedToParent()) {
                    color = sheet.getNavigationBarColor(color);
                }
            }
        }
        return color;
    }

    public void setNavigationBarColor(int color) {
        if (isSupportEdgeToEdge()) {
            return;
        }

        Activity activity = getParentActivity();
        if (activity instanceof LaunchActivity) {
            LaunchActivity launchActivity = (LaunchActivity) activity;
            launchActivity.setNavigationBarColor(color);
        } else {
            if (activity != null) {
                Window window = activity.getWindow();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && window != null && window.getNavigationBarColor() != color) {
                    // window.setNavigationBarColor(color);
                }
            }
        }

        final float brightness = AndroidUtilities.computePerceivedBrightness(color);
        AndroidUtilities.setLightNavigationBar(activity, brightness >= 0.721f);

        if (parentLayout != null) {
            parentLayout.setNavigationBarColor(color);
        }
    }

    public boolean isBeginToShow() {
        return fragmentBeginToShow;
    }

    private void setParentDialog(Dialog dialog) {
        parentDialog = dialog;
    }
    public org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory getNotificationGlassFactory() {
        if (android.os.Build.VERSION.SDK_INT < 31 || !org.telegram.messenger.SharedConfig.chatBlurEnabled()
                || notificationInlinePanel == null || !notificationInlinePanel.isAttachedToWindow()
                || notificationGlassContents == null || !(fragmentView instanceof ViewGroup)) return null;
        if (notificationGlassSource == null) {
            notificationGlassSource = new app.nimarkogram.messenger.notifications.NotificationListGlassSource(
                    (ViewGroup) fragmentView, notificationGlassContents);
        }
        return notificationGlassSource.update(notificationInlinePanel, getResourceProvider());
    }

    public Theme.ResourcesProvider getResourceProvider() {
        return resourceProvider;
    }

    protected boolean allowPresentFragment() {
        return true;
    }

    public boolean isRemovingFromStack() {
        return removingFromStack;
    }

    public void setRemovingFromStack(boolean b) {
        removingFromStack = b;
    }

    public boolean isLightStatusBar() {
        if (getLastStoryViewer() != null && getLastStoryViewer().isShown()) {
            return false;
        }
        if (hasForceLightStatusBar() && !Theme.getCurrentTheme().isDark()) {
            return true;
        }
        Theme.ResourcesProvider resourcesProvider = getResourceProvider();
        int color;
        int key = Theme.key_actionBarDefault;
        if (actionBar != null && actionBar.isActionModeShowed()) {
            key = Theme.key_actionBarActionModeDefault;
        } else if (simpleActionBar != null) {
            key = Theme.key_windowBackgroundGray;
        }
        if (resourcesProvider != null) {
            color = resourcesProvider.getColorOrDefault(key);
        } else {
            color = Theme.getColor(key, null, true);
        }
        return ColorUtils.calculateLuminance(color) > 0.7f;
    }

    public void setPreviewOpenedProgress(float progress) {

    }

    public void setPreviewReplaceProgress(float progress) {

    }

    public boolean closeLastFragment() {
        return false;
    }

    public void setPreviewDelegate(PreviewDelegate previewDelegate) {
        this.previewDelegate = previewDelegate;
    }

    public void resetFragment() {
        if (isFinished) {
            clearViews();
            isFinished = false;
            finishing = false;
        }
    }

    public void setResourceProvider(Theme.ResourcesProvider resourceProvider) {
        this.resourceProvider = resourceProvider;
    }

    public void onFragmentClosed() {

    }

    public void attachSheets(ActionBarLayout.LayoutContainer parentLayout) {
        if (sheetsStack != null) {
            for (int i = 0; i < sheetsStack.size(); ++i) {
                AttachedSheet sheet = sheetsStack.get(i);
                if (sheet != null && sheet.attachedToParent()) {
                    AndroidUtilities.removeFromParent(sheet.getWindowView());
                    parentLayout.addView(sheet.getWindowView());
                }
            }
        }
    }

    public void detachSheets() {
        if (sheetsStack != null) {
            for (int i = 0; i < sheetsStack.size(); ++i) {
                AttachedSheet sheet = sheetsStack.get(i);
                if (sheet != null && sheet.attachedToParent()) {
                    AndroidUtilities.removeFromParent(sheet.getWindowView());
                }
            }
        }
    }

    public boolean isStoryViewer(View child) {
        if (sheetsStack != null) {
            for (int i = 0; i < sheetsStack.size(); ++i) {
                AttachedSheet sheet = sheetsStack.get(i);
                if (sheet instanceof StoryViewer && child == sheet.getWindowView()) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean isBotView(View child) {
        if (sheetsStack != null) {
            for (int i = 0; i < sheetsStack.size(); ++i) {
                AttachedSheet sheet = sheetsStack.get(i);
                if (sheet instanceof BotWebViewAttachedSheet && child == sheet.getWindowView()) {
                    return true;
                }
            }
        }
        return false;
    }

    public void setKeyboardHeightFromParent(int keyboardHeight) {
        if (sheetsStack != null) {
            for (int i = 0; i < sheetsStack.size(); ++i) {
                AttachedSheet storyViewer = sheetsStack.get(i);
                if (storyViewer != null) {
                    storyViewer.setKeyboardHeightFromParent(keyboardHeight);
                }
            }
        }
    }

    public interface PreviewDelegate {
        void finishFragment();
    }

    public StoryViewer getOrCreateStoryViewer() {
        if (sheetsStack == null) {
            sheetsStack = new ArrayList<>();
        }
        StoryViewer storyViewer = null;
        if (!sheetsStack.isEmpty() && sheetsStack.get(sheetsStack.size() - 1) instanceof StoryViewer) {
            storyViewer = (StoryViewer) sheetsStack.get(sheetsStack.size() - 1);
        }
        if (storyViewer == null) {
            storyViewer = new StoryViewer(this);
            if (parentLayout != null && parentLayout.isSheet()) {
                storyViewer.fromBottomSheet = true;
            }
            sheetsStack.add(storyViewer);
            updateSheetsVisibility();
        }
        return storyViewer;
    }

    public StoryViewer getOrCreateStoryViewer(int account) {
        if (sheetsStack == null) {
            sheetsStack = new ArrayList<>();
        }
        StoryViewer storyViewer = null;
        if (!sheetsStack.isEmpty() && sheetsStack.get(sheetsStack.size() - 1) instanceof StoryViewer) {
            storyViewer = (StoryViewer) sheetsStack.get(sheetsStack.size() - 1);
        }
        if (storyViewer != null && storyViewer.currentAccount != account) {
            storyViewer.close(true);
            removeSheet(storyViewer);
            storyViewer = null;
        }
        if (storyViewer == null) {
            storyViewer = new StoryViewer(this);
            if (parentLayout != null && parentLayout.isSheet()) {
                storyViewer.fromBottomSheet = true;
            }
            sheetsStack.add(storyViewer);
            updateSheetsVisibility();
        }
        return storyViewer;
    }

    private @Nullable BaseFragmentSimpleGlass simpleGlass;

    @Nullable
    public BlurredBackgroundColorProvider getItemOptionsGlassColors() {
        return null;
    }

    protected int getSimpleGlassBackgroundColorKey() {
        return Theme.key_windowBackgroundGray;
    }

    protected BaseFragmentSimpleGlass getBaseSimpleGlass() {
        if (simpleGlass == null) {
            simpleGlass = new BaseFragmentSimpleGlass(glassEngine, () -> getThemedColor(getSimpleGlassBackgroundColorKey()));
        }
        return simpleGlass;
    }

    public void setupBulletinGlass(@NonNull Bulletin bulletin) {
        final Bulletin.Layout layout = bulletin.getLayout();
        if (simpleGlass == null || fragmentView == null || layout == null || !layout.canHaveGlassBackground()) {
            return;
        }
        final BlurredBackgroundDrawable glass = simpleGlass.factory.create(layout)
            .setColorProvider(BlurredBackgroundProviderImpl.bulletin(getResourceProvider()))
            .setRadius(dp(bulletin.isPillStyle() ? 24 : 16));
        layout.setGlassBackground(glass, () -> glassEngine.unregisterDrawable(glass));
    }

    public void setParentGlass(@Nullable RectF position, @Nullable Runnable onCaptured) {
        if (simpleGlass != null) {
            glassEngine.setExternalCapturePosition(position);
            simpleGlass.setOnCaptured(onCaptured);
        }
    }

    private ViewGroup listViewForSimpleGlass;

    @Nullable
    protected RecyclerListView getListViewForSimpleGlass() {
        return null;
    }

    @Nullable
    protected SectionsScrollView getScrollViewForSimpleGlass() {
        return null;
    }


    public void setTitleOverlayTextIfActionBarAttached(String title, int titleId, Runnable action) {
        if (actionBar != null && actionBar.shouldAddToContainer()) {
            setTitleOverlayText(title, titleId, action);
        }
    }

    public void setTitleOverlayText(String title, int titleId, Runnable action) {
        if (actionBar != null) {
            actionBar.setTitleOverlayText(title, titleId, true, action);
        }
    }

    public void removeSheet(BaseFragment.AttachedSheet sheet) {
        if (sheetsStack == null) return;
        sheetsStack.remove(sheet);
        updateSheetsVisibility();
    }

    public void addSheet(BaseFragment.AttachedSheet sheet) {
        if (sheetsStack == null) {
            sheetsStack = new ArrayList<>();
        }
        StoryViewer storyViewer = getLastStoryViewer();
        if (storyViewer != null) {
            storyViewer.listenToAttachedSheet(sheet);
        }
        sheetsStack.add(sheet);
        updateSheetsVisibility();
    }

    public StoryViewer createOverlayStoryViewer() {
        if (sheetsStack == null) {
            sheetsStack = new ArrayList<>();
        }
        StoryViewer storyViewer = new StoryViewer(this);
        if (parentLayout != null && parentLayout.isSheet()) {
            storyViewer.fromBottomSheet = true;
        }
        sheetsStack.add(storyViewer);
        updateSheetsVisibility();
        return storyViewer;
    }

    public ArticleViewer getArticleViewer() {
        if (getLastSheet() instanceof ArticleViewer.Sheet && getLastSheet().isShown()) {
            return ((ArticleViewer.Sheet) getLastSheet()).getArticleViewer();
        }
        if (
            parentLayout instanceof ActionBarLayout &&
            ((ActionBarLayout) parentLayout).getSheetFragment(false) != null &&
            ((ActionBarLayout) parentLayout).getSheetFragment(false).getLastSheet() instanceof ArticleViewer.Sheet
        ) {
            ArticleViewer.Sheet lastSheet = (ArticleViewer.Sheet) ((ActionBarLayout) parentLayout).getSheetFragment(false).getLastSheet();
            if (lastSheet.isShown()) {
                return lastSheet.getArticleViewer();
            }
        }
        return null;
    }

    public ArticleViewer createArticleViewer(boolean forceRecreate) {
        if (sheetsStack == null) {
            sheetsStack = new ArrayList<>();
        }
        if (!forceRecreate) {
            if (getLastSheet() instanceof ArticleViewer.Sheet && getLastSheet().isShown()) {
                return ((ArticleViewer.Sheet) getLastSheet()).getArticleViewer();
            }
            if (
                parentLayout instanceof ActionBarLayout &&
                ((ActionBarLayout) parentLayout).getSheetFragment(false) != null &&
                ((ActionBarLayout) parentLayout).getSheetFragment(false).getLastSheet() instanceof ArticleViewer.Sheet
            ) {
                ArticleViewer.Sheet lastSheet = (ArticleViewer.Sheet) ((ActionBarLayout) parentLayout).getSheetFragment(false).getLastSheet();
                if (lastSheet.isShown()) {
                    return lastSheet.getArticleViewer();
                }
            }
        }
        ArticleViewer articleViewer = ArticleViewer.makeSheet(this);
        addSheet(articleViewer.sheet);
        BottomSheetTabDialog.checkSheet(articleViewer.sheet);
        return articleViewer;
    }

    public void onBottomSheetCreated() {

    }

    public static class BottomSheetParams {
        public boolean transitionFromLeft;
        public boolean allowNestedScroll;
        public Runnable onDismiss;
        public Runnable onOpenAnimationFinished;
        public Runnable onPreFinished;
        public boolean occupyNavigationBar;
    }

    public EdgeToEdgeSupportMode getEdgeToEdgeSupportMode() {
        return isSupportEdgeToEdge() ?
            EdgeToEdgeSupportMode.VERTICAL :
            EdgeToEdgeSupportMode.NONE;
    }

    @Deprecated
    public boolean isSupportEdgeToEdge() {
        // warn: overridden method must return a constant
        return false;
    }

    public boolean drawEdgeNavigationBar() {
        return isSupportEdgeToEdge();
    }

    protected Insets mSystemInsets = Insets.NONE;

    protected int getSimpleGlassTopInset() {
        if (simpleActionBar != null && simpleActionBar.getOccupyStatusBar()) {
            return Math.max(mSystemInsets.top, AndroidUtilities.statusBarHeight);
        }
        return mSystemInsets.top;
    }

    public WindowInsetsCompat onInsetsInternal(@NonNull View view, @NonNull WindowInsetsCompat windowInsets) {
        final Insets insets = AndroidUtilities.getDefaultWindowInsets(windowInsets, false);
        mSystemInsets = insets;
        if (listViewForSimpleGlass != null) {
            BaseFragmentSimpleGlass.setListViewParams(listViewForSimpleGlass, getSimpleGlassTopInset(), mSystemInsets.bottom, ActionBar.getCurrentActionBarHeight(), 0);
            if (notificationInlinePanel != null && simpleActionBar != null
                    && notificationInlinePanel.getParent() == fragmentView) {
                notificationInlinePanel.onListPaddingReset(listViewForSimpleGlass);
            }
        }
        if (navigationBarFadeView != null) {
            final int visibility = mSystemInsets.bottom >= dp(40) ? View.VISIBLE : View.GONE;
            navigationBarFadeView.getLayoutParams().height = mSystemInsets.bottom;
            navigationBarFadeView.setVisibility(visibility);
        }
        onInsets(insets.left, insets.top, insets.right, bottomInset = insets.bottom);
        return WindowInsetsCompat.CONSUMED;
    }

    private int bottomInset;
    public int getBottomInset() {
        return bottomInset;
    }

    public void onInsets(int left, int top, int right, int bottom) {

    }


    private Bulletin.Delegate bulletinDelegate;

    public void setBulletinDelegate(Bulletin.Delegate bulletinDelegate) {
        this.bulletinDelegate = bulletinDelegate;
    }

    public Bulletin.Delegate getBulletinDelegate() {
        return bulletinDelegate;
    }


    protected void dumpCanvas() {
        AndroidUtilities.dumpCanvas(fragmentView);
    }
}
