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
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.find;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.VectorDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.transition.TransitionValues;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewPropertyAnimator;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import app.nimarkogram.messenger.utils.UiAnimationClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Adapters.FiltersView;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ChatAvatarContainer;
import org.telegram.ui.Components.CounterView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EllipsizeSpanAnimator;
import org.telegram.ui.Components.FireworksEffect;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.MessagePreviewCrossfade;
import org.telegram.ui.Components.SectionsScrollView;
import org.telegram.ui.Components.SnowflakesEffect;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.utils.glass.source.GlassSourceCrossfade;
import org.telegram.ui.MainTabsLayout;

import java.util.ArrayList;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;
import me.vkryl.android.animator.ReplaceAnimator;
import java.util.HashSet;

public class ActionBar extends FrameLayout implements FactorAnimator.Target, Theme.Colorable, MenuOverlayHost, NewsSourceToolbar {
    public static final int TEXT_GLASS_TITLE_PADDING_DP = 60;
    private static final int HOSTED_FEED_TITLE_OUTER_INSET_DP = 18;
    private static final int HOSTED_FEED_TITLE_TRAILING_DP = 74;

    public static class ActionBarMenuOnItemClick {
        public void onItemClick(int id) {

        }

        public boolean canOpenMenu() {
            return true;
        }
    }

    private BlurredBackgroundDrawable glassDrawable;
    private BlurredBackgroundDrawable glassDrawableBack;
    private BlurredBackgroundDrawable glassDrawableMenu;
    private INavigationLayout.BackButtonState backButtonState = INavigationLayout.BackButtonState.BACK;
    public UnreadImageView backButtonImageView;
    private BackupImageView avatarSearchImageView;
    private Drawable backButtonDrawable;
    private float backButtonBackgroundAlpha = 1f;
    private boolean backButtonSelectorUpdatesSuppressed;
    private final SimpleTextView[] titleTextView = new SimpleTextView[2];
    private SimpleTextView subtitleTextView;
    private SimpleTextView additionalSubtitleTextView;
    private View actionModeTop;
    private int actionModeColor;
    private int actionBarColor;
    private boolean isMenuOffsetSuppressed;
    public ActionBarMenu menu;
    private ActionBarMenu actionMode;
    private String actionModeTag;
    private boolean ignoreLayoutRequest;
    protected boolean occupyStatusBar = true;
    protected boolean actionModeVisible;
    private boolean addToContainer = true;
    private boolean clipContent;
    private boolean interceptTouches = true;
    private boolean forceSkipTouches;
    private int extraHeight;
    private AnimatorSet actionModeAnimation;
    private View actionModeExtraView;
    private View actionModeTranslationView;
    private View actionModeShowingView;
    private View[] actionModeHidingViews;

    private boolean supportsHolidayImage;
    private SnowflakesEffect snowflakesEffect;
    private boolean snowPaused;
    private FireworksEffect fireworksEffect;
    private Paint.FontMetricsInt fontMetricsInt;
    private boolean manualStart;
    private Rect rect;

    private int titleRightMargin;

    private boolean allowOverlayTitle;
    private CharSequence lastTitle;
    private Drawable lastRightDrawable;
    private OnClickListener rightDrawableOnClickListener;
    private CharSequence lastOverlayTitle;
    private int lastOverlayTitleId;
    private Object[] overlayTitleToSet = new Object[3];
    private boolean overlayTitleGilroy;
    private Runnable lastRunnable;
    private boolean titleOverlayShown;
    private Runnable titleActionRunnable;
    private boolean castShadows = true;
    private int shadowAlpha = 0xFF;

    public boolean menuOccupyBack;
    protected boolean isSearchFieldVisible;
    public float searchFieldVisibleAlpha;
    public int itemsBackgroundColor;
    protected int itemsActionModeBackgroundColor;
    protected int itemsColor;
    protected int itemsActionModeColor;
    private boolean isBackOverlayVisible;
    protected BaseFragment parentFragment;
    public ActionBarMenuOnItemClick actionBarMenuOnItemClick;
    private int titleColorToSet = 0;
    private boolean overlayTitleAnimation;
    private boolean titleAnimationRunning;
    private boolean horizontalTitleAnimation;
    private int titleAnimationGeneration;
    private boolean fromBottom;
    private boolean centerScale;
    private CharSequence subtitle;
    private boolean drawBackButton;
    private boolean attached;
    private boolean resumed;
    private boolean attachState;
    private FrameLayout titlesContainer;
    private boolean useContainerForTitles;
    private boolean centerTitleAndGlass;
    private boolean drawSectionsBackground;

    private View.OnTouchListener interceptTouchEventListener;
    private final Theme.ResourcesProvider resourcesProvider;

    public interface BlurredBackgroundDrawer {
        void drawBlurRect(Canvas canvas, float y, Rect rect, Paint scrimPaint);
    }

    private BlurredBackgroundDrawer blurredBackgroundDrawer;
    boolean blurredBackground;
    public Paint blurScrimPaint = new Paint();
    Rect rectTmp = new Rect();

    EllipsizeSpanAnimator ellipsizeSpanAnimator = new EllipsizeSpanAnimator(this);

    public ActionBar(Context context) {
        this(context, null);
    }

    public ActionBar(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setClipChildren(false);
        setOnClickListener(v -> {
            if (isSearchFieldVisible()) {
                return;
            }
            if (titleActionRunnable != null) {
                titleActionRunnable.run();
            }
        });
    }


    private boolean glassMode;
    private boolean glassOnlyBack;
    private boolean glassModeIsForum;

    private ChatAvatarContainer chatAvatarContainer;
    private ChatAvatarContainer menuAvatarSource;
    private Object menuAvatarSourceOwner;
    private final RectF menuAvatarMenuBounds = new RectF();
    public boolean doNotDrawCenterGlass;

    public void setGlassOnlyBack() {
        glassOnlyBack = true;
    }

    public void setChatAvatarContainer(ChatAvatarContainer chatAvatarContainer) {
        if (chatAvatarContainer != null && !isChatAvatarContainerReady(chatAvatarContainer)) {
            return;
        }
        if (this.chatAvatarContainer == chatAvatarContainer) {
            return;
        }
        if (this.chatAvatarContainer != null && chatAvatarContainer == null) {
            this.chatAvatarContainer.setTranslationX(0f);
            this.chatAvatarContainer.syncCenteredAvatarAnchor();
        }
        releaseMenuAvatarSource();
        this.chatAvatarContainer = chatAvatarContainer;
        if (chatAvatarContainer != null) {
            if (chatAvatarContainer.isFeedHeader()) checkMenuItemsWidth();
            checkAvatarContainerWidth(false);
        }
        requestLayout();
        invalidate();
    }

    public void clearChatAvatarContainer(ChatAvatarContainer chatAvatarContainer) {
        if (this.chatAvatarContainer == chatAvatarContainer) {
            setChatAvatarContainer(null);
        }
    }

    public void setupGlass(BlurredBackgroundDrawableViewFactory factory, BlurredBackgroundColorProvider colorProvider) {
        setupGlass(factory, colorProvider, false);
    }

    public void setupGlass(BlurredBackgroundDrawableViewFactory factory,
                           BlurredBackgroundColorProvider colorProvider,
                           boolean isForum) {
        setBackground(null);
        setClipChildren(false);
        glassMode = true;
        glassModeIsForum = isForum;
        glassFactory = factory;
        glassColorProvider = colorProvider;

        glassDrawable = factory.create(this)
                .setColorProvider(colorProvider)
                .setPadding(dp(6));
        if (isForum) {
            glassDrawable.setRadius(dp(18.33f), dp(23), dp(23), dp(18.33f));
        } else {
            glassDrawable.setRadius(dp(23));
        }


        glassDrawableBack = factory.create(this)
                .setColorProvider(colorProvider)
                .setRadius(dp(23))
                .setPadding(dp(6));

        glassDrawableMenu = factory.create(this)
                .setColorProvider(colorProvider)
                .setRadius(dp(23))
                .setPadding(dp(6));

        if (menu != null) {
            menu.setTranslationX(-dp(10));
            menu.setGlassMode(true);
        }
        if (actionMode != null) {
            actionMode.setTranslationX(-dp(10));
            actionMode.setGlassMode(true);
        }
        if (backButtonImageView != null) {
            backButtonImageView.setTranslationX(dp(2));
        }
    }


    private BlurredBackgroundDrawableViewFactory glassFactory;
    private BlurredBackgroundColorProvider glassColorProvider;
    private BlurredBackgroundDrawableViewFactory menuGlassFactory;
    private GlassSourceCrossfade menuGlassSource;
    private BlurredBackgroundColorProvider menuGlassColorProvider;
    private boolean menuGlassStroke = true;
    private int menuRise;
    private SimpleActionBarMenuOverlay openMenuOverlay;
    private SimpleActionBarMenuOverlay standaloneMenuOverlay;
    private boolean menuOverlayUnavailable;
    private ActionBarMenuItem openMenuItem;
    private final RectF menuItemRect = new RectF();

    public void setMenuGlass(BlurredBackgroundDrawableViewFactory factory, GlassSourceCrossfade source) {
        setMenuGlass(factory, source, null);
    }

    public void setMenuGlass(BlurredBackgroundDrawableViewFactory factory, GlassSourceCrossfade source, @Nullable BlurredBackgroundColorProvider colors) {
        menuGlassFactory = factory;
        menuGlassSource = source;
        menuGlassColorProvider = colors;
        if (openMenuOverlay != null) openMenuOverlay.invalidate();
    }

    public void setMenuGlassStroke(boolean stroke) {
        menuGlassStroke = stroke;
        if (openMenuOverlay != null) openMenuOverlay.invalidate();
    }

    public void setMenuRise(int rise) {
        menuRise = rise;
    }

    @Override
    public int getMenuRise() {
        return menuRise;
    }

    @Override
    public BlurredBackgroundDrawable createMenuGlass(View owner) {
        final BlurredBackgroundDrawableViewFactory factory = menuGlassFactory != null ? menuGlassFactory : glassFactory;
        if (factory == null) {
            return null;
        }
        return factory.create(owner).setColorProvider(getMenuGlassColorProvider()).setRadius(dp(23)).setPadding(dp(6));
    }

    @Override
    public BlurredBackgroundColorProvider getMenuGlassColorProvider() {
        return menuGlassColorProvider != null ? menuGlassColorProvider : glassColorProvider;
    }

    @Override
    public int getButtonsGlassBackgroundColor() {
        return glassColorProvider != null ? glassColorProvider.getBackgroundColor() : 0;
    }

    @Override
    public BlurredBackgroundColorProvider getButtonsGlassColorProvider() {
        return glassColorProvider;
    }

    @Override
    public boolean hasMenuGlassStroke() {
        return menuGlassStroke;
    }

    @Override
    public void setMenuGlassFrostedProgress(float progress) {
        if (menuGlassSource != null) {
            menuGlassSource.setProgress(progress);
        }
    }

    @Override
    public boolean getMenuItemGlassRect(ActionBarMenuItem item, RectF out) {
        final int p = dp(6);
        final int s = dp(46);
        final int menuWidth = getPresentedMenuWidth();
        if (item.getParent() == menu && menuWidth > 0) {
            final int top = getHeight() - extraHeight - (getCurrentActionBarHeight() + s) / 2;
            if (hasHostedFeedHeader() && isBrowseBackHidden()) {
                final int left = LocaleController.isRTL ? p : getWidth() - s - p;
                out.set(left, top, left + s, top + s);
            } else {
                out.set(getWidth() - Math.max(s, menuWidth) - p, top, getWidth() - p, top + s);
            }
            return true;
        }
        final float half = s / 2f;
        final View itemMenu = (View) item.getParent();
        final float cx = (itemMenu != null ? itemMenu.getX() : 0) + item.getX() + item.getWidth() / 2f;
        final float cy = getHeight() - extraHeight - (getCurrentActionBarHeight() + s) / 2f + half;
        out.set(cx - half, cy - half, cx + half, cy + half);
        return false;
    }

    public int getPresentedMenuWidth() {
        return menu != null && glassDrawableMenu != null && !doNotDrawGlassMenu && !glassOnlyBack
                && searchFactor == 0 && getActionModeFactor() == 0 ? getGlassMenuWidth() : -1;
    }

    @Override
    public View getMenuView() {
        return menu;
    }

    @Override
    public void setMenuOverlay(SimpleActionBarMenuOverlay overlay, ActionBarMenuItem item) {
        if (overlay == null && menuAvatarSource != null && menuAvatarSource.isMenuAvatarOwned(menuAvatarSourceOwner) && openMenuOverlay != null
                && openMenuOverlay.isShown(openMenuItem)) return;
        releaseMenuAvatarSource();
        openMenuOverlay = overlay;
        openMenuItem = item;
        if (overlay != null && item != null && item.getParent() == menu
                && isChatAvatarContainerReady(chatAvatarContainer)
                && chatAvatarContainer.canDrawMenuAvatarSource(item)) {
            menuAvatarSource = chatAvatarContainer;
            menuAvatarSourceOwner = new Object();
            menuAvatarSource.setMenuAvatarOwner(menuAvatarSourceOwner, item,
                    new MenuOverlayHost.SourceState(this, item, parentFragment));
        }
        invalidate();
    }

    @Override
    public SimpleActionBarMenuOverlay getOpenMenuOverlay() {
        return openMenuOverlay;
    }

    @Nullable
    public SimpleActionBarMenuOverlay getHeaderMenuOverlay() {
        if (!isMenuOverlaySourceActive()) {
            return null;
        }
        if (parentFragment != null) {
            return parentFragment.canShowHeaderMenuOverlay() ? parentFragment.getSimpleMenuOverlay() : null;
        }
        final View root = getRootView();
        if (!(root instanceof FrameLayout)) {
            return null;
        }
        final FrameLayout container = (FrameLayout) root;
        if (standaloneMenuOverlay == null || standaloneMenuOverlay.getParent() != container) {
            disposeStandaloneMenuOverlay();
            if (menuOverlayUnavailable || !isAttachedToWindow()) return null;
            standaloneMenuOverlay = new SimpleActionBarMenuOverlay(getContext());
            container.addView(standaloneMenuOverlay, new FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        return standaloneMenuOverlay;
    }

    @Override
    public boolean isMenuOverlaySourceActive() {
        return !menuOverlayUnavailable && MenuOverlayHost.super.isMenuOverlaySourceActive()
                && (parentFragment == null || parentFragment.isHeaderMenuOverlaySourceActive());
    }

    @Override
    public BaseFragment getMenuOverlaySourceFragment() {
        return parentFragment;
    }

    private void disposeStandaloneMenuOverlay() {
        final SimpleActionBarMenuOverlay overlay = standaloneMenuOverlay;
        final boolean unavailable = menuOverlayUnavailable;
        menuOverlayUnavailable = true;
        standaloneMenuOverlay = null;
        try {
            if (overlay != null) {
                try {
                    overlay.close(false);
                } finally {
                    AndroidUtilities.removeFromParent(overlay);
                }
            }
        } finally {
            menuOverlayUnavailable = unavailable;
        }
    }

    @Override
    public Theme.ResourcesProvider getMenuResourcesProvider() {
        return resourcesProvider;
    }

    private boolean isMenuPillInOverlay() {
        return openMenuItem != null && openMenuItem.getParent() == menu && getMenuItemGlassRect(openMenuItem, menuItemRect);
    }

    private void releaseMenuAvatarSource() {
        final ChatAvatarContainer source = menuAvatarSource;
        final Object owner = menuAvatarSourceOwner;
        menuAvatarSource = null;
        menuAvatarSourceOwner = null;
        if (source != null) source.clearMenuAvatarOwner(owner);
    }

    @Override
    public boolean getMenuIconSourceBounds(RectF out) {
        if (!isChatAvatarContainerReady(menuAvatarSource)
                || !menuAvatarSource.getMenuAvatarSourceBounds(menuAvatarSourceOwner, out)) return false;
        menuAvatarSource.getMatrix().mapRect(out);
        out.offset(menuAvatarSource.getLeft(), menuAvatarSource.getTop());
        if (isMenuPillInOverlay() && menu != null) {
            menuAvatarMenuBounds.set(0, 0, menu.getWidth(), menu.getHeight());
            menu.getMatrix().mapRect(menuAvatarMenuBounds);
            menuAvatarMenuBounds.offset(menu.getLeft(), menu.getTop());
            out.union(menuAvatarMenuBounds);
        }
        return true;
    }

    @Override
    public void drawMenuIconSource(Canvas canvas) {
        if (!isChatAvatarContainerReady(menuAvatarSource) || !menuAvatarSource.isMenuAvatarOwned(menuAvatarSourceOwner)) return;
        if (isMenuPillInOverlay() && menu != null) {
            final int menuSave = canvas.save();
            try {
                canvas.translate(menu.getLeft(), menu.getTop());
                canvas.concat(menu.getMatrix());
                final float menuAlpha = getAlpha() * menu.getAlpha();
                if (menuAlpha < 1f) canvas.saveLayerAlpha((RectF) null, Math.round(menuAlpha * 255));
                menu.draw(canvas);
            } finally {
                canvas.restoreToCount(menuSave);
            }
        }
    }

    @Override
    public boolean hasUnclippedMenuIconSource() {
        return isChatAvatarContainerReady(menuAvatarSource) && menuAvatarSource.isMenuAvatarOwned(menuAvatarSourceOwner);
    }

    @Override
    public void drawUnclippedMenuIconSource(Canvas canvas) {
        if (!hasUnclippedMenuIconSource()) return;
        final float alpha = getAlpha() * menuAvatarSource.getAlpha();
        if (!(alpha > 0f)) return;
        final int save = canvas.save();
        try {
            canvas.translate(menuAvatarSource.getLeft(), menuAvatarSource.getTop());
            canvas.concat(menuAvatarSource.getMatrix());
            if (alpha < 1f) canvas.saveLayerAlpha((RectF) null, Math.round(alpha * 255));
            menuAvatarSource.drawMenuAvatarSource(canvas, menuAvatarSourceOwner);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    public boolean isMenuOverlayOpened() {
        return openMenuOverlay != null && openMenuOverlay.isOpened();
    }

    public void closeMenuOverlay(boolean animated) {
        if (openMenuOverlay != null) {
            openMenuOverlay.close(animated);
        }
    }

    private void closeMenuForHeaderChange() {
        final boolean unavailable = menuOverlayUnavailable;
        menuOverlayUnavailable = true;
        try {
            closeMenuOverlay(false);
        } finally {
            menuOverlayUnavailable = unavailable;
        }
    }

    public INavigationLayout.BackButtonState getBackButtonState() {
        if (backButtonDrawable instanceof INavigationLayout.IBackButtonDrawable) {
            return ((INavigationLayout.IBackButtonDrawable) backButtonDrawable).getBackButtonState();
        }
        return backButtonState;
    }

    private void createBackButtonImage() {
        if (backButtonImageView != null) {
            return;
        }
        backButtonImageView = new UnreadImageView(getContext());
        backButtonImageView.setScaleType(ImageView.ScaleType.CENTER);
        setBackButtonSelector(itemsBackgroundColor);
        backButtonImageView.setPadding(dp(1), 0, 0, 0);
        addView(backButtonImageView, LayoutHelper.createFrame(54, 54, Gravity.LEFT | Gravity.TOP));

        backButtonImageView.setOnClickListener(v -> {
            if (!actionModeVisible && isSearchFieldVisible) {
                closeSearchField();
                return;
            }
            if (actionBarMenuOnItemClick != null) {
                actionBarMenuOnItemClick.onItemClick(-1);
            }
        });
        backButtonImageView.setContentDescription(LocaleController.getString(R.string.AccDescrGoBack));
    }

    private void setBackButtonSelector(int color) {
        if (backButtonImageView == null) {
            return;
        }
        if (backButtonSelectorUpdatesSuppressed && backButtonImageView.getBackground() != null) {
            return;
        }
        Drawable selector = Theme.createSelectorDrawable(color);
        selector.setAlpha(Math.round(255f * backButtonBackgroundAlpha));
        backButtonImageView.setBackgroundDrawable(selector);
    }

    public void setBackButtonBackgroundAlpha(float alpha) {
        backButtonBackgroundAlpha = Math.max(0f, Math.min(1f, alpha));
        if (backButtonImageView != null && backButtonImageView.getBackground() != null) {
            backButtonImageView.getBackground().setAlpha(Math.round(255f * backButtonBackgroundAlpha));
            backButtonImageView.invalidate();
        }
    }

    public void setBackButtonSelectorUpdatesSuppressed(boolean suppressed) {
        if (backButtonSelectorUpdatesSuppressed == suppressed) {
            return;
        }
        backButtonSelectorUpdatesSuppressed = suppressed;
        if (!suppressed && backButtonImageView != null) {
            setBackButtonSelector(actionModeVisible
                    ? itemsActionModeBackgroundColor : itemsBackgroundColor);
        }
    }

    public Drawable getBackButtonDrawable() {
        return backButtonDrawable;
    }

    private boolean backOnlyInContext;

    public void setBackButtonOnlyInContext(boolean value) {
        if (backOnlyInContext == value) return;
        backOnlyInContext = value;
        updateBackButtonVisibility();
        requestLayout();
        invalidate();
    }

    boolean hasHostedFeedHeader() {
        return chatAvatarContainer != null && chatAvatarContainer.hasHostedFeedHeader();
    }

    private boolean isBrowseBackHidden() {
        return backOnlyInContext && !isSearchFieldVisible && !actionModeVisible;
    }

    private void updateBackButtonVisibility() {
        if (backButtonImageView != null) {
            backButtonImageView.setVisibility(backButtonImageView.getDrawable() == null || isBrowseBackHidden() ? GONE : VISIBLE);
            if (countLayout != null) {
                countLayout.counterDrawable.updateVisibility = !isBrowseBackHidden();
                countLayout.setVisibility(backButtonImageView.getVisibility() == VISIBLE && backButtonImageView.unreadCount > 0 ? VISIBLE : GONE);
            }
        }
    }

    public void setBackButtonDrawable(Drawable drawable) {
        if (backButtonImageView == null) {
            createBackButtonImage();
        }
        backButtonImageView.setImageDrawable(backButtonDrawable = drawable);
        updateBackButtonVisibility();
        if (drawable instanceof BackDrawable) {
            BackDrawable backDrawable = (BackDrawable) drawable;
            backDrawable.setRotation(isActionModeShowed() ? 1 : 0, false);
            backDrawable.setRotatedColor(itemsActionModeColor);
            backDrawable.setColor(itemsColor);
        } else if (drawable instanceof MenuDrawable) {
            MenuDrawable menuDrawable = (MenuDrawable) drawable;
            menuDrawable.setBackColor(actionBarColor);
            menuDrawable.setIconColor(itemsColor);
        } else if (drawable instanceof BitmapDrawable || drawable instanceof VectorDrawable) {
            backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        }
        if (mAlwaysApplyColorFilterToBackButton) {
            backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        }

        checkBackButtonLayerType();
    }

    private void checkBackButtonLayerType() {
        if (backButtonImageView == null) {
            return;
        }


        final Drawable drawable = backButtonImageView.getDrawable();
        final int layerToSet = (drawable instanceof BackDrawable || drawable instanceof MenuDrawable) ?
                View.LAYER_TYPE_HARDWARE :
                View.LAYER_TYPE_NONE;

        if (backButtonImageView.getLayerType() != layerToSet) {
            backButtonImageView.setLayerType(layerToSet, null);
            backButtonImageView.invalidate();
        }
    }

    public void setBackButtonContentDescription(CharSequence description) {
        if (backButtonImageView != null) {
            backButtonImageView.setContentDescription(description);
        }
    }

    public void setSupportsHolidayImage(boolean value) {
        supportsHolidayImage = value;
        if (supportsHolidayImage) {
            fontMetricsInt = new Paint.FontMetricsInt();
            rect = new Rect();
        }
        invalidate();
    }

    public BackupImageView getSearchAvatarImageView() {
        return avatarSearchImageView;
    }

    public void setSearchAvatarImageView(BackupImageView backupImageView) {
        if (avatarSearchImageView == backupImageView) {
            return;
        }
        if (avatarSearchImageView != null) {
            removeView(avatarSearchImageView);
        }
        avatarSearchImageView = backupImageView;
        if (avatarSearchImageView != null) {
            addView(avatarSearchImageView);
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (supportsHolidayImage && !titleOverlayShown && !LocaleController.isRTL && ev.getAction() == MotionEvent.ACTION_DOWN) {
            Drawable drawable = Theme.getCurrentHolidayDrawable();
            if (drawable != null && drawable.getBounds().contains((int) ev.getX(), (int) ev.getY())) {
                manualStart = true;
                if (snowflakesEffect == null) {
                    fireworksEffect = null;
                    snowflakesEffect = new SnowflakesEffect(0);
                    titleTextView[0].invalidate();
                    invalidate();
                } else {
                    snowflakesEffect = null;
                    fireworksEffect = new FireworksEffect();
                    titleTextView[0].invalidate();
                    invalidate();
                }
            }
        }
        return interceptTouchEventListener != null && interceptTouchEventListener.onTouch(this, ev) || super.onInterceptTouchEvent(ev);
    }

    protected boolean shouldClipChild(View child) {
        return clipContent && (child == titleTextView[0] || child == titleTextView[1] || child == subtitleTextView || child == menu || child == backButtonImageView || child == additionalSubtitleTextView || child == titlesContainer);
    }

    private boolean drawingSourceChrome;
    private float sourceCaptureCorrectionX;

    @Override public float getGlassSourceCorrectionX() { return sourceCaptureCorrectionX; }
    @Override public void setSourceCaptureCorrectionX(float correction) { sourceCaptureCorrectionX = correction; }

    private boolean isSourceTitle(View child) {
        return child instanceof ChatAvatarContainer || child == titlesContainer || child == titleTextView[0]
                || child == titleTextView[1] || child == subtitleTextView || child == additionalSubtitleTextView;
    }

    @Override public void drawSourceChrome(Canvas canvas) {
        drawingSourceChrome = true;
        try {
            draw(canvas);
        } finally {
            drawingSourceChrome = false;
        }
    }

    @Override public void drawSourceTitle(Canvas canvas) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != VISIBLE || !isSourceTitle(child)) continue;
            drawChild(canvas, child, getDrawingTime());
        }
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (drawingSourceChrome && isSourceTitle(child)) return false;
        if (HeaderMenuOverlay.isDrawingSource(child)) return true;
        if (parentFragment != null && parentFragment.getParentLayout() != null && parentFragment.getParentLayout().isActionBarInCrossfade()) {
            return false;
        }
        if (drawBackButton && child == backButtonImageView) {
            return true;
        }
        if (child == menu && openMenuItem != null && isMenuPillInOverlay()) {
            return true;
        }

        boolean clip = shouldClipChild(child);
        if (clip) {
            canvas.save();
            canvas.clipRect(0, -getTranslationY() + (occupyStatusBar ? getStatusBarInset() : 0), getMeasuredWidth(), getMeasuredHeight());
        }
        boolean result = super.drawChild(canvas, child, drawingTime);
        if (supportsHolidayImage && (child == titleTextView[0] || child == titleTextView[1] || child == titlesContainer && useContainerForTitles)) {
            Drawable drawable = LocaleController.isRTL ? null : Theme.getCurrentHolidayDrawable();
            if (!titleOverlayShown && drawable != null) {
                SimpleTextView titleView = child == titlesContainer ? titleTextView[0] : (SimpleTextView) child;
                if (titleView != null && titleView.getVisibility() == View.VISIBLE && titleView.getText() instanceof String
                        && !((String) titleView.getText()).isEmpty()) {
                    TextPaint textPaint = titleView.getTextPaint();
                    textPaint.getFontMetricsInt(fontMetricsInt);
                    textPaint.getTextBounds((String) titleView.getText(), 0, 1, rect);
                    int x = titleView.getTextStartX() + Theme.getCurrentHolidayDrawableXOffset() + (rect.width() - (drawable.getIntrinsicWidth() + Theme.getCurrentHolidayDrawableXOffset())) / 2;
                    int y = titleView.getTextStartY() + Theme.getCurrentHolidayDrawableYOffset() + (int) Math.ceil((titleView.getTextHeight() - rect.height()) / 2.0f) + (int) (dp(8) * (1f - titlesContainer.getScaleY()));
                    drawable.setBounds(x, y - drawable.getIntrinsicHeight(), x + drawable.getIntrinsicWidth(), y);
                    drawable.setAlpha((int) (255 * titlesContainer.getAlpha() * titleView.getAlpha()));
                    drawable.draw(canvas);
                    if (overlayTitleAnimationInProgress) {
                        child.invalidate();
                        invalidate();
                    }
                }
            }

            boolean nimarkoSnow = app.nimarkogram.messenger.AppConfig.drawSnowInActionBar;
            boolean wantSnow = nimarkoSnow || !LocaleController.isRTL && Theme.canStartHolidayAnimation();
            if (wantSnow) {
                if (snowflakesEffect == null) {
                    snowflakesEffect = new SnowflakesEffect(0);
                }
                snowflakesEffect.bypassLiteMode = nimarkoSnow;
            } else if (!manualStart) {
                if (snowflakesEffect != null) {
                    snowflakesEffect = null;
                }
            }
            if (snowflakesEffect != null) {
                if (!snowPaused) snowflakesEffect.onDraw(this, canvas);
            } else if (!titleOverlayShown && !LocaleController.isRTL && fireworksEffect != null) {
                fireworksEffect.onDraw(this, canvas);
            }
        }
        if (clip) {
            canvas.restore();
        }
        return result;
    }

    @Override
    public void setTranslationY(float translationY) {
        super.setTranslationY(translationY);
        if (clipContent) {
            invalidate();
        }
    }

    public void setBackButtonImage(int resource) {
        if (backButtonImageView == null) {
            createBackButtonImage();
        }
        backButtonImageView.setImageResource(resource);
        updateBackButtonVisibility();
        backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        checkBackButtonLayerType();
    }

    private boolean mAlwaysApplyColorFilterToBackButton;

    public void alwaysApplyColorFilterToBackButton() {
        mAlwaysApplyColorFilterToBackButton = true;
    }

    private void createSubtitleTextView() {
        if (subtitleTextView != null) {
            return;
        }
        subtitleTextView = new SimpleTextView(getContext());
        subtitleTextView.setEllipsizeByGradient(true, LocaleController.isRTL);
        subtitleTextView.setGravity(getSubtitleGravity());
        subtitleTextView.setVisibility(GONE);
        ThemeBind.textColor(subtitleTextView, Theme.key_actionBarDefaultSubtitle, resourcesProvider);
        subtitleTextView.setWidthWrapContent(true);
        addView(subtitleTextView, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
    }

    public void createAdditionalSubtitleTextView() {
        if (additionalSubtitleTextView != null) {
            return;
        }
        additionalSubtitleTextView = new SimpleTextView(getContext());
        additionalSubtitleTextView.setEllipsizeByGradient(true, LocaleController.isRTL);
        additionalSubtitleTextView.setGravity(getSubtitleGravity());
        additionalSubtitleTextView.setVisibility(GONE);
        ThemeBind.textColor(additionalSubtitleTextView, Theme.key_actionBarDefaultSubtitle, resourcesProvider);
        additionalSubtitleTextView.setWidthWrapContent(true);
        addView(additionalSubtitleTextView, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
    }

    public SimpleTextView getAdditionalSubtitleTextView() {
        return additionalSubtitleTextView;
    }

    public void setAddToContainer(boolean value) {
        addToContainer = value;
    }

    public boolean shouldAddToContainer() {
        return addToContainer;
    }

    public void setClipContent(boolean value) {
        clipContent = value;
    }

    public void setSubtitle(CharSequence value) {
        if (value != null && subtitleTextView == null) {
            createSubtitleTextView();
        }
        if (subtitleTextView != null) {
            boolean isEmpty = TextUtils.isEmpty(value);
            final float visibleFraction = onSearchChangedIgnoreTitles() ? 1f
                    : Utilities.clamp01(1f - searchFieldVisibleAlpha);
            subtitleTextView.setVisibility(!isEmpty && visibleFraction > 0f ? VISIBLE : GONE);
            subtitleTextView.setAlpha(visibleFraction);
            if (!isEmpty) {
                subtitleTextView.setText(value);
            }
            subtitle = value;
        }
    }

    private void createTitleTextView(int i) {
        createTitleTextView(i, false);
    }

    private void createTitleTextView(int i, boolean gilroy) {
        if (titleTextView[i] != null) {
            return;
        }
        titleTextView[i] = new OverlayTitleTextView(getContext());
        titleTextView[i].setEllipsizeByGradient(true, LocaleController.isRTL);
        titleTextView[i].setGravity(getTitleGravity());
        if (titleColorToSet != 0) {
            titleTextView[i].setTextColor(titleColorToSet);
        } else {
            ThemeBind.textColor(titleTextView[i], Theme.key_actionBarDefaultTitle, resourcesProvider);
        }
        titleTextView[i].setEmojiColor(titleTextView[i].getTextColor());
        titleTextView[i].setTypeface(AndroidUtilities.bold());
        titleTextView[i].setDrawablePadding(dp(4));
        titleTextView[i].setPadding(0, dp(8), 0, dp(8));
        titleTextView[i].setRightDrawableTopPadding(-dp(1));
        titleTextView[i].setWidthWrapContent(true);
        titleTextView[i].setRightDrawableOutside(true);
        if (useContainerForTitles) {
            titlesContainer.addView(titleTextView[i], 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
        } else {
            addView(titleTextView[i], 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
        }
    }

    private boolean isCenterTitle = false;
    private boolean forceDisableCenterTitle;
    private final BoolAnimator centerTitleAnimator = new BoolAnimator(0,
            (id, factor, fraction, callee) -> requestLayout(), CubicBezierInterpolator.EASE_OUT_QUINT, 260);
    private boolean centerTitleInitialized;
    private boolean adaptiveCenterTitle;
    private boolean allowWideSettingsTitle;

    private android.text.TextPaint settingsTitleMeasure;

    public void setFitSettingsTitle(boolean fit) {
        settingsTitleMeasure = fit ? new android.text.TextPaint() : null;
        requestLayout();
    }

    private void measureSettingsTitle(SimpleTextView title, int size, int width) {
        if (settingsTitleMeasure == null || width <= 0) {
            title.setTextSize(size);
            return;
        }
        int pixels = dp(size);
        settingsTitleMeasure.set(title.getTextPaint());
        settingsTitleMeasure.setTextSize(pixels);
        float desired = android.text.Layout.getDesiredWidth(title.getText(), settingsTitleMeasure);
        if (desired > width) pixels = Math.max(dp(16), (int) (pixels * (width - dp(1)) / desired));
        title.setTextSizePx(pixels);
    }

    public void setAllowWideSettingsTitle(boolean allow) {
        if (allowWideSettingsTitle != allow) {
            allowWideSettingsTitle = allow;
            requestLayout();
        }
    }

    private boolean hasFreeTitleSpace() {
        return allowWideSettingsTitle && !isSearchFieldVisible && (menu == null || menu.getChildCount() == 0);
    }
    private int lastCenterMeasuredWidth = -1;

    public void centerTitle() {
        isCenterTitle = true;
        if (titleTextView != null) {
            for (int a = 0; a < titleTextView.length; a++) {
                if (titleTextView[a] != null) {
                    titleTextView[a].setGravity(getTitleGravity());
                }
            }
        }
        requestLayout();
    }

    public void setForceDisableCenterTitle(boolean value) {
        if (forceDisableCenterTitle == value) {
            return;
        }
        forceDisableCenterTitle = value;
        resetCenterTitleLayoutAnimation();
        requestLayout();
    }

    public boolean shouldCenterTitle() {
        if (forceDisableCenterTitle) {
            return false;
        }
        return isCenterTitle || centerTitleAndGlass || app.nimarkogram.messenger.AppConfig.centerTitle;
    }

    protected boolean alignCrowdedTitleToStart() {
        return false;
    }

    protected boolean shouldUseAdaptiveCenterTitle() {
        return shouldCenterTitle() && menu != null && menu.getVisibleItemsCount() > 2;
    }

    private boolean shouldAnimateCenterTitleLayout() {
        return attached && getWindowToken() != null && SharedConfig.animationsEnabled()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())
                && !isSearchFieldVisible && searchFactor == 0f && !actionModeVisible
                && getActionModeFactor() == 0f && !titleAnimationRunning;
    }

    private int getTitleGravity() {
        return Gravity.LEFT | Gravity.CENTER_VERTICAL;
    }

    private int getSubtitleGravity() {
        return Gravity.LEFT;
    }

    private int getCenterTitleRightBound(int width) {
        int menuW = menu != null && menu.getVisibility() != GONE ? menu.getMeasuredWidth() : 0;
        if (menu != null && !isSearchFieldVisible) {
            menuW = Math.max(0, menuW - menu.getClosingSearchFieldWidth());
        }
        return Math.max(0, width - menuW - dp(16) - titleRightMargin);
    }

    static float getBoundedTitleLeft(int width, int leftInset, int rightBound, int titleWidth, boolean centerBetweenControls) {
        float center = centerBetweenControls ? (leftInset + rightBound) / 2f : width / 2f;
        return Math.max(leftInset, Math.min(center - titleWidth / 2f, rightBound - titleWidth));
    }

    protected boolean centerCustomTitle() {
        return false;
    }

    private int getCenteredTitleAvailableWidth(int width, int textLeft, boolean adaptive) {
        if (!adaptive && !isSearchFieldVisible && centerCustomTitle()) {
            int side = Math.max(textLeft, width - getCenterTitleRightBound(width));
            int centered = width - 2 * side;
            if (centered >= dp(72)) return centered;
        }
        final boolean hasMenu = menu != null && menu.getVisibility() != GONE && menu.getMeasuredWidth() > 0;
        if (adaptive || hasFreeTitleSpace() || (!isSearchFieldVisible && (hasTitleBackButton() || hasMenu))) {
            return getLeftAlignedTitleAvailableWidth(width, textLeft);
        }
        int cap = Math.max(0, width - dp(120));
        int bound = Math.max(textLeft, getCenterTitleRightBound(width));
        int half = width / 2;
        return Math.min(cap, Math.max(0, Math.min(half - textLeft, bound - half)) * 2);
    }

    private int getLeftAlignedTitleAvailableWidth(int width, int textLeft) {
        return Math.max(0, getCenterTitleRightBound(width) - textLeft);
    }

    private boolean hasTitleBackButton() {
        return backButtonImageView != null && backButtonImageView.getVisibility() != GONE;
    }

    private int getTitleStartInset() {
        final boolean hasBack = hasTitleBackButton();
        return (glassMode ? dp(hasBack ? 76 : 24)
                : dp(hasBack ? (AndroidUtilities.isTablet() ? 80 : 72) : (AndroidUtilities.isTablet() ? 26 : 18)))
                + additionalTextLeft;
    }

    private int getTitleLayoutLeft(View view, int width, int textLeft) {
        return getTitleLayoutLeft(view, width, textLeft, view.getMeasuredWidth());
    }

    private int getTitleLayoutLeft(View view, int width, int textLeft, int measuredWidth) {
        final float progress = centerTitleAnimator.getFloatValue();
        final int rightBound = getCenterTitleRightBound(width);
        final int start = textLeft + uncenteredTitleOffsetX +
                (LocaleController.isRTL ? Math.max(0, rightBound - textLeft - measuredWidth) : 0);
        float centered = getBoundedTitleLeft(width, textLeft, rightBound, measuredWidth, adaptiveCenterTitle);
        if (titlesContainer != null && view.getParent() == titlesContainer) {
            centered -= titlesContainer.getTranslationX();
        } else if (view == additionalSubTitleOverlayContainer) {
            centered -= view.getTranslationX();
        }
        return Math.round(lerp((float) start, centered, progress));
    }

    private int getTitleAvailableWidth(int width, int textLeft) {
        return Math.max(0, (int) lerp(getLeftAlignedTitleAvailableWidth(width, textLeft),
                getCenteredTitleAvailableWidth(width, textLeft, adaptiveCenterTitle), centerTitleAnimator.getFloatValue()));
    }

    private void resetCenterTitleLayoutAnimation() {
        centerTitleAnimator.cancel();
        centerTitleInitialized = false;
    }

    public void prepareCenterTitleAnimation() {
        if (!centerTitleInitialized && getMeasuredWidth() > 0) {
            centerTitleAnimator.setValue(shouldCenterTitle(), false);
            adaptiveCenterTitle = shouldUseAdaptiveCenterTitle();
            centerTitleInitialized = true;
        }
    }

    private static int visibleTitleWidth(View view) {
        return view != null && view.getVisibility() == VISIBLE ? view.getMeasuredWidth() : 0;
    }

    private boolean titleFitsAtCenter(int width, int leftInset) {
        int measured = Math.max(visibleTitleWidth(titleTextView[0]), visibleTitleWidth(titleTextView[1]));
        measured = Math.max(measured, visibleTitleWidth(subtitleTextView));
        measured = Math.max(measured, visibleTitleWidth(additionalSubtitleTextView));
        measured = Math.max(measured, visibleTitleWidth(additionalSubTitleOverlayContainer));
        return measured <= Math.min(width - 2 * leftInset, 2 * getCenterTitleRightBound(width) - width);
    }

    private void updateCenterTitleLayoutAnimation(int width, boolean centered, boolean adaptive) {
        if (centered) {
            adaptiveCenterTitle = adaptive;
        }
        centerTitleAnimator.setValue(centered, centerTitleInitialized
                && lastCenterMeasuredWidth == width && shouldAnimateCenterTitleLayout());
        centerTitleInitialized = true;
        lastCenterMeasuredWidth = width;
    }

    public void setSectionsBackground() {
        this.drawSectionsBackground = true;
    }

    public void setCenterTitleAndGlass(boolean value) {
        if (centerTitleAndGlass == value) {
            return;
        }
        centerTitleAndGlass = value;
        for (SimpleTextView title : titleTextView) {
            if (title != null) {
                title.setGravity(getTitleGravity());
            }
        }
        if (subtitleTextView != null) {
            subtitleTextView.setGravity(getSubtitleGravity());
        }
        requestLayout();
        invalidate();
    }

    public void setTitleRightMargin(int value) {
        titleRightMargin = value;
    }

    public void setTitle(CharSequence value) {
        setTitle(value, null, false);
    }

    public void setTitle(CharSequence value, Drawable rightDrawable) {
        setTitle(value, rightDrawable, false);
    }

    public void setTitle(CharSequence value, Drawable rightDrawable, boolean gilroy) {
        if (titleOverlayShown) {
            if (!TextUtils.equals(lastTitle, value)) overlayScrollingState = null;
            lastTitle = value;
            lastRightDrawable = rightDrawable;
            return;
        }
        if (titleAnimationRunning && horizontalTitleAnimation && titleTextView[0] != null
                && !TextUtils.equals(titleTextView[0].getText(), value)) {
            settleTitleAnimation();
        }
        if (value != null && titleTextView[0] == null) {
            createTitleTextView(0, gilroy);
        }
        if (titleTextView[0] != null) {
            if (overlayTitleAnimationInProgress && (!TextUtils.equals(titleTextView[0].getText(), value)
                    || titleTextView[0].getRightDrawable() != rightDrawable)) {
                prepareOverlayTitleChange();
            }
            titleTextView[0].setVisibility(value != null && !isSearchFieldVisible ? VISIBLE : INVISIBLE);
            titleTextView[0].setText(lastTitle = value);
            if (attached && lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
                ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(null);
            }
            titleTextView[0].setRightDrawable(lastRightDrawable = rightDrawable);
            if (attached && lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
                ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(titleTextView[0]);
            }
            titleTextView[0].setRightDrawableOnClick(rightDrawableOnClickListener);
        }
        fromBottom = false;
    }

    public void setRightDrawableOnClick(OnClickListener onClickListener) {
        rightDrawableOnClickListener = onClickListener;
        if (titleTextView[0] != null) {
            titleTextView[0].setRightDrawableOnClick(rightDrawableOnClickListener);
        }
        if (titleTextView[1] != null) {
            titleTextView[1].setRightDrawableOnClick(rightDrawableOnClickListener);
        }
    }

    public void setTitleColor(int color) {
        setTitleColor(color, false);
    }

    public void setTitleColor(int color, boolean gilroy) {
        if (titleTextView[0] == null) {
            createTitleTextView(0, gilroy);
        }
        titleColorToSet = color;
        ThemeBind.clear(titleTextView[0]);
        titleTextView[0].setTextColor(color);
        titleTextView[0].setEmojiColor(color);
        if (titleTextView[1] != null) {
            ThemeBind.clear(titleTextView[1]);
            titleTextView[1].setTextColor(color);
            titleTextView[1].setEmojiColor(color);
        }
    }

    int getTitleColorToSet() {
        return titleColorToSet;
    }

    int getSubtitleColorInternal() {
        return subtitleTextView != null ? subtitleTextView.getTextColor() : 0;
    }

    public void setSubtitleColor(int color) {
        if (subtitleTextView == null) {
            createSubtitleTextView();
        }
        ThemeBind.clear(subtitleTextView);
        subtitleTextView.setTextColor(color);
    }

    public void setTitleScrollNonFitText(boolean b) {
        titleTextView[0].setScrollNonFitText(b);
    }

    public void setPopupItemsColor(int color, boolean icon, boolean forActionMode) {
        if (forActionMode && actionMode != null) {
            actionMode.setPopupItemsColor(color, icon);
        } else if (!forActionMode && menu != null) {
            menu.setPopupItemsColor(color, icon);
        }
    }

    public void setPopupItemsSelectorColor(int color, boolean forActionMode) {
        if (forActionMode && actionMode != null) {
            actionMode.setPopupItemsSelectorColor(color);
        } else if (!forActionMode && menu != null) {
            menu.setPopupItemsSelectorColor(color);
        }
    }

    public void setPopupBackgroundColor(int color, boolean forActionMode) {
        if (forActionMode && actionMode != null) {
            actionMode.redrawPopup(color);
        } else if (!forActionMode && menu != null) {
            menu.redrawPopup(color);
        }
    }

    public SimpleTextView getSubtitleTextView() {
        return subtitleTextView;
    }

    public SimpleTextView getTitleTextView() {
        return titleTextView[0];
    }

    public Paint.FontMetricsInt getTitleFontMetricsInt() {
        if (titleTextView[0] == null) {
            TextPaint paint = new app.nimarkogram.messenger.utils.ui.SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(dp(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20));
            return paint.getFontMetricsInt();
        }
        return titleTextView[0].getPaint().getFontMetricsInt();
    }

    public SimpleTextView getTitleTextView2() {
        return titleTextView[1];
    }

    public String getTitle() {
        if (titleTextView[0] == null) {
            return null;
        }
        return titleTextView[0].getText().toString();
    }

    public String getSubtitle() {
        if (subtitleTextView == null || subtitle == null) {
            return null;
        }
        return subtitle.toString();
    }

    public ActionBarMenu createMenu() {
        if (menu != null) {
            return menu;
        }
        menu = new ActionBarMenu(getContext(), this);
        addView(menu, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.RIGHT));
        return menu;
    }

    public void setActionBarMenuOnItemClick(ActionBarMenuOnItemClick listener) {
        actionBarMenuOnItemClick = listener;
    }

    public ActionBarMenuOnItemClick getActionBarMenuOnItemClick() {
        return actionBarMenuOnItemClick;
    }

    public ImageView getBackButton() {
        return backButtonImageView;
    }

    public ActionBarMenu createActionMode() {
        return createActionMode(true, null);
    }

    public boolean actionModeIsExist(String tag) {
        if (actionMode != null && ((actionModeTag == null && tag == null) || (actionModeTag != null && actionModeTag.equals(tag)))) {
            return true;
        }
        return false;
    }

    private Runnable doOnActionModeFactorChanged;

    public void setOnActionModeFactorChangeListener(Runnable listener) {
        doOnActionModeFactorChanged = listener;
    }

    public float getActionModeFactor() {
        return actionMode != null && actionMode.getVisibility() == VISIBLE ? actionMode.getAlpha() : 0;
    }

    public ActionBarMenu createActionMode(boolean needTop, String tag) {
        if (actionModeIsExist(tag)) {
            return actionMode;
        }
        if (actionMode != null) {
            removeView(actionMode);
            actionMode = null;
        }
        actionModeTag = tag;
        actionMode = new ActionBarMenu(getContext(), this) {
            @Override
            public void setBackgroundColor(int color) {
                actionModeColor = color;
                if (!blurredBackground) {
                    super.setBackgroundColor(actionModeColor);
                }
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (blurredBackground && drawBlur && actionModeColor != 0) {
                    rectTmp.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                    blurScrimPaint.setColor(actionModeColor);
                    drawBlurredRect(canvas, 0, rectTmp, blurScrimPaint);
                }
                super.dispatchDraw(canvas);
            }

            @Override
            public void setAlpha(float alpha) {
                super.setAlpha(alpha);
                ActionBar.this.invalidate();
                if (chatAvatarContainer != null
                        && (chatAvatarContainer.shouldUseCompactTitleIsland() || chatAvatarContainer.isScheduledHeader() || chatAvatarContainer.isFeedHeader())) {
                    chatAvatarContainer.requestLayout();
                }
                if (doOnActionModeFactorChanged != null) {
                    doOnActionModeFactorChanged.run();
                }
            }
        };
        actionMode.setTranslationX(glassMode ? -dp(10) : 0);
        actionMode.setGlassMode(glassMode);
        actionMode.isActionMode = true;
        actionMode.setClickable(true);
        if (!glassMode) {
            ThemeBind.backgroundColor(actionMode, Theme.key_actionBarActionModeDefault, resourcesProvider);
        }
        addView(actionMode, indexOfChild(backButtonImageView));
        actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionMode.getLayoutParams();
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.bottomMargin = extraHeight;
        layoutParams.gravity = Gravity.RIGHT;
        actionMode.setLayoutParams(layoutParams);
        actionMode.setVisibility(INVISIBLE);


        return actionMode;
    }

    public void onDrawCrossfadeContent(Canvas canvas, boolean front, boolean hideBackDrawable, float progress) {
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if ((!hideBackDrawable || ch != backButtonImageView) && ch.getVisibility() == View.VISIBLE && ch instanceof ActionBarMenu) {
                canvas.save();
                canvas.translate(ch.getX(), ch.getY());
                ch.draw(canvas);
                canvas.restore();
            }
        }

        canvas.save();
        canvas.translate(front ? getWidth() * progress * 0.5f : -getWidth() * 0.4f * (1f - progress), 0);
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if ((!hideBackDrawable || ch != backButtonImageView) && ch.getVisibility() == View.VISIBLE && !(ch instanceof ActionBarMenu)) {
                canvas.save();
                canvas.translate(ch.getX(), ch.getY());
                ch.draw(canvas);
                canvas.restore();
            }
        }
        canvas.restore();
    }

    public void showActionMode() {
        showActionMode(true, null, null, null, null, null, 0);
    }

    public void showActionMode(boolean animated) {
        showActionMode(animated, null, null, null, null, null, 0);
    }

    public void showActionMode(boolean animated, View extraView, View showingView, View[] hidingViews, boolean[] hideView, View translationView, int translation) {
        if (actionMode == null || actionModeVisible) {
            return;
        }
        closeMenuForHeaderChange();
        actionModeVisible = true;
        if (backOnlyInContext) updateBackButtonVisibility();
        checkMenuItemsWidth();
        if (animated) {
            ArrayList<Animator> animators = new ArrayList<>();
            animators.add(ObjectAnimator.ofFloat(actionMode, View.ALPHA, 0.0f, 1.0f));
            if (hidingViews != null) {
                for (int a = 0; a < hidingViews.length; a++) {
                    if (hidingViews[a] != null) {
                        animators.add(ObjectAnimator.ofFloat(hidingViews[a], View.ALPHA, 1.0f, 0.0f));
                    }
                }
            }
            if (showingView != null) {
                animators.add(ObjectAnimator.ofFloat(showingView, View.ALPHA, 0.0f, 1.0f));
            }
            if (translationView != null) {
                animators.add(ObjectAnimator.ofFloat(translationView, View.TRANSLATION_Y, translation));
                actionModeTranslationView = translationView;
            }
            actionModeExtraView = extraView;
            actionModeShowingView = showingView;
            actionModeHidingViews = hidingViews;
            if (actionModeExtraView != null) {
                animators.add(ObjectAnimator.ofFloat(actionModeExtraView, View.TRANSLATION_Y, 0));
            }
            if (actionModeColor == 0) {
                if (!isSearchFieldVisible) {
                    if (titleTextView[0] != null) {
                        animators.add(ObjectAnimator.ofFloat(titleTextView[0], View.ALPHA, 0));
                    }
                    if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                        animators.add(ObjectAnimator.ofFloat(subtitleTextView, View.ALPHA, 0));
                    }
                }
                if (menu != null) {
                    animators.add(ObjectAnimator.ofFloat(menu, View.ALPHA, 0));
                }
            }
            final int color = actionModeColor == 0 ? actionBarColor : actionModeColor;
            if (color == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else if (ColorUtils.calculateLuminance(color) < 0.7f) {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
            } else {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
            }
            if (actionModeAnimation != null) {
                actionModeAnimation.cancel();
            }
            actionModeAnimation = new AnimatorSet();
            actionModeAnimation.playTogether(animators);
            if (backgroundUpdateListener != null) {
                ValueAnimator alphaUpdate = ValueAnimator.ofFloat(0, 1);
                alphaUpdate.addUpdateListener(anm -> {
                    if (backgroundUpdateListener != null) {
                        backgroundUpdateListener.run();
                    }
                });
                actionModeAnimation.playTogether(alphaUpdate);
            }
            actionModeAnimation.setDuration(200);
            actionModeAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationStart(Animator animation) {
                    actionMode.setVisibility(VISIBLE);
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                        actionModeAnimation = null;
                        if (titleTextView[0] != null) {
                            titleTextView[0].setVisibility(INVISIBLE);
                        }
                        if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                            subtitleTextView.setVisibility(INVISIBLE);
                        }
                        if (menu != null) {
                            menu.setVisibility(INVISIBLE);
                        }
                        if (actionModeHidingViews != null) {
                            for (int a = 0; a < actionModeHidingViews.length; a++) {
                                if (actionModeHidingViews[a] != null) {
                                    if (hideView == null || a >= hideView.length || hideView[a]) {
                                        actionModeHidingViews[a].setVisibility(INVISIBLE);
                                    }
                                }
                            }
                        }
                    }
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                        actionModeAnimation = null;
                    }
                }
            });
            actionModeAnimation.start();
            if (backButtonImageView != null) {
                Drawable drawable = backButtonImageView.getDrawable();
                if (drawable instanceof BackDrawable) {
                    ((BackDrawable) drawable).setRotation(1, true);
                }
                setBackButtonSelector(itemsActionModeBackgroundColor);
            }
        } else {
            actionMode.setAlpha(1.0f);
            if (hidingViews != null) {
                for (int a = 0; a < hidingViews.length; a++) {
                    if (hidingViews[a] != null) {
                        hidingViews[a].setAlpha(0.0f);
                    }
                }
            }
            if (showingView != null) {
                showingView.setAlpha(1.0f);
            }
            if (translationView != null) {
                translationView.setTranslationY(translation);
                actionModeTranslationView = translationView;
            }
            actionModeExtraView = extraView;
            if (actionModeExtraView != null) {
                actionModeExtraView.setTranslationY(0);
            }
            actionModeShowingView = showingView;
            actionModeHidingViews = hidingViews;
            final int color = actionModeColor == 0 ? actionBarColor : actionModeColor;
            if (color == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else if (ColorUtils.calculateLuminance(color) < 0.7f) {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
            } else {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
            }
            actionMode.setVisibility(VISIBLE);
            if (titleTextView[0] != null) {
                titleTextView[0].setVisibility(INVISIBLE);
            }
            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                subtitleTextView.setVisibility(INVISIBLE);
            }
            if (menu != null) {
                menu.setVisibility(INVISIBLE);
            }
            if (actionModeHidingViews != null) {
                for (int a = 0; a < actionModeHidingViews.length; a++) {
                    if (actionModeHidingViews[a] != null) {
                        if (hideView == null || a >= hideView.length || hideView[a]) {
                            actionModeHidingViews[a].setVisibility(INVISIBLE);
                        }
                    }
                }
            }
            if (backButtonImageView != null) {
                Drawable drawable = backButtonImageView.getDrawable();
                if (drawable instanceof BackDrawable) {
                    ((BackDrawable) drawable).setRotation(1, false);
                }
                setBackButtonSelector(itemsActionModeBackgroundColor);
            }
        }
    }

    public void hideActionMode() {
        hideActionMode(null);
    }

    public void hideActionMode(Runnable onAnimationFinished) {
        if (actionMode == null || !actionModeVisible) {
            if (onAnimationFinished != null) {
                onAnimationFinished.run();
            }
            return;
        }
        closeMenuForHeaderChange();
        final boolean[] finishCallbackInvoked = {false};
        final Runnable finishCallback = () -> {
            if (!finishCallbackInvoked[0]) {
                finishCallbackInvoked[0] = true;
                if (onAnimationFinished != null) {
                    onAnimationFinished.run();
                }
            }
        };
        actionMode.hideAllPopupMenus();
        actionModeVisible = false;
        if (backOnlyInContext) updateBackButtonVisibility();
        checkMenuItemsWidth();
        ArrayList<Animator> animators = new ArrayList<>();
        animators.add(ObjectAnimator.ofFloat(actionMode, View.ALPHA, 0.0f));
        if (actionModeHidingViews != null) {
            for (int a = 0; a < actionModeHidingViews.length; a++) {
                if (actionModeHidingViews[a] != null) {
                    actionModeHidingViews[a].setVisibility(VISIBLE);
                    animators.add(ObjectAnimator.ofFloat(actionModeHidingViews[a], View.ALPHA, 1.0f));
                }
            }
        }
        if (actionModeTranslationView != null) {
            animators.add(ObjectAnimator.ofFloat(actionModeTranslationView, View.TRANSLATION_Y, 0.0f));
            actionModeTranslationView = null;
        }
        if (actionModeShowingView != null) {
            animators.add(ObjectAnimator.ofFloat(actionModeShowingView, View.ALPHA, 0.0f));
        }
        if (actionModeExtraView != null) {
            animators.add(ObjectAnimator.ofFloat(actionModeExtraView, View.TRANSLATION_Y, actionModeExtraView.getMeasuredHeight()));
        }
        if (!isSearchFieldVisible) {
            if (titleTextView[0] != null) {
                animators.add(ObjectAnimator.ofFloat(titleTextView[0], View.ALPHA, 1));
            }
            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                animators.add(ObjectAnimator.ofFloat(subtitleTextView, View.ALPHA, 1));
            }
        }
        if (menu != null) {
            animators.add(ObjectAnimator.ofFloat(menu, View.ALPHA, 1));
        }
        if (actionBarColor == 0 || glassMode) {
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
        } else if (ColorUtils.calculateLuminance(actionBarColor) < 0.7f) {
            AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
        } else {
            AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
        }
        if (actionModeAnimation != null) {
            actionModeAnimation.cancel();
        }
        actionModeAnimation = new AnimatorSet();
        actionModeAnimation.playTogether(animators);
        if (backgroundUpdateListener != null) {
            ValueAnimator alphaUpdate = ValueAnimator.ofFloat(0, 1);
            alphaUpdate.addUpdateListener(anm -> {
                if (backgroundUpdateListener != null) {
                    backgroundUpdateListener.run();
                }
            });
            actionModeAnimation.playTogether(alphaUpdate);
        }
        actionModeAnimation.setDuration(200);
        actionModeAnimation.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                    actionModeAnimation = null;
                    actionMode.setVisibility(INVISIBLE);
                    if (actionModeExtraView != null) {
                        actionModeExtraView.setVisibility(INVISIBLE);
                    }
                }
                finishCallback.run();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                    actionModeAnimation = null;
                }
                finishCallback.run();
            }
        });
        actionModeAnimation.start();
        if (!isSearchFieldVisible) {
            if (titleTextView[0] != null) {
                titleTextView[0].setVisibility(VISIBLE);
            }
            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                subtitleTextView.setVisibility(VISIBLE);
            }
        }
        if (menu != null) {
            menu.setVisibility(VISIBLE);
        }
        if (backButtonImageView != null) {
            Drawable drawable = backButtonImageView.getDrawable();
            if (drawable instanceof BackDrawable) {
                ((BackDrawable) drawable).setRotation(0, true);
            }
            setBackButtonSelector(itemsBackgroundColor);
        }
    }

    public void showActionModeTop() {
        if (occupyStatusBar && actionModeTop == null) {
            actionModeTop = new View(getContext());
            ThemeBind.backgroundColor(actionModeTop, Theme.key_actionBarActionModeDefaultTop, resourcesProvider);
            addView(actionModeTop);
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionModeTop.getLayoutParams();
            layoutParams.height = getStatusBarInset();
            layoutParams.width = LayoutHelper.MATCH_PARENT;
            layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
            actionModeTop.setLayoutParams(layoutParams);
        }
    }

    public void setActionModeTopColor(int color) {
        if (actionModeTop != null) {
            ThemeBind.clear(actionModeTop);
            actionModeTop.setBackgroundColor(color);
        }
    }

    public void setSearchTextColor(int color, boolean placeholder) {
        if (menu != null) {
            menu.setSearchTextColor(color, placeholder);
        }
    }

    public void setSearchCursorColor(int color) {
        if (menu != null) {
            menu.setSearchCursorColor(color);
        }
    }

    public void setActionModeColor(int color) {
        if (actionMode != null) {
            ThemeBind.clear(actionMode);
            actionMode.setBackgroundColor(color);
        }
    }

    public void setActionModeOverrideColor(int color) {
        actionModeColor = color;
    }

    @Override
    public void setBackgroundColor(int color) {
        actionBarColor = color;
        if (!blurredBackground) {
            super.setBackgroundColor(actionBarColor);
        }
        if (backButtonImageView != null) {
            Drawable drawable = backButtonImageView.getDrawable();
            if (drawable instanceof MenuDrawable) {
                ((MenuDrawable) drawable).setBackColor(color);
            }
        }
    }

    public int getBackgroundColor() {
        return actionBarColor;
    }

    int getActionModeColorFor(View view) {
        return actionMode != null && actionMode == view ? actionModeColor : 0;
    }

    boolean isActionModeView(View view) {
        return actionMode != null && actionMode == view;
    }

    public boolean isActionModeShowed() {
        return actionMode != null && actionModeVisible;
    }

    public boolean isActionModeShowed(String tag) {
        return actionMode != null && actionModeVisible && ((actionModeTag == null && tag == null) || (actionModeTag != null && actionModeTag.equals(tag)));
    }

    Runnable backgroundUpdateListener;
    private Runnable searchProgressListener;
    AnimatorSet searchVisibleAnimator;
    private boolean standardSearchGlassProgress;

    public void setStandardSearchGlassProgress(boolean enabled) {
        if (standardSearchGlassProgress == enabled) return;
        if (standardSearchGlassProgress && searchVisibleAnimator != null) {
            searchVisibleAnimator.removeAllListeners();
            searchVisibleAnimator.cancel();
            searchVisibleAnimator = null;
        }
        standardSearchGlassProgress = enabled;
        if (enabled) {
            searchFieldVisibleAlpha = isSearchFieldVisible ? 1f : 0f;
            updateStandardSearchGlassProgress(searchFieldVisibleAlpha);
        }
    }

    private void updateStandardSearchGlassProgress(float progress) {
        setSearchFactor(progress);
        if (chatAvatarContainer != null) {
            chatAvatarContainer.setAlpha(1f - progress);
            chatAvatarContainer.setVisibility(progress < 1f ? VISIBLE : INVISIBLE);
            chatAvatarContainer.requestLayout();
        }
    }

    public void listenToBackgroundUpdate(Runnable invalidate) {
        backgroundUpdateListener = invalidate;
    }

    public void setSearchProgressListener(Runnable listener) {
        searchProgressListener = listener;
    }

    protected boolean onSearchChangedIgnoreTitles() {
        return false;
    }

    public void onSearchFieldVisibilityChanged(boolean visible) {
        if (visible == isSearchFieldVisible && searchVisibleAnimator != null) return;
        if (visible && !isSearchFieldVisible && searchFactor == 0f) {
            captureSearchMenuGeometry();
        }
        if (visible != isSearchFieldVisible) closeMenuForHeaderChange();
        isSearchFieldVisible = visible;
        if (backOnlyInContext) updateBackButtonVisibility();
        if (menu != null) menu.syncSearchVisibility(visible, searchFactor);
        checkMenuItemsWidth();
        if (searchVisibleAnimator != null) {
            searchVisibleAnimator.removeAllListeners();
            searchVisibleAnimator.cancel();
        }
        searchVisibleAnimator = new AnimatorSet();
        final ArrayList<View> viewsToHide = new ArrayList<>();

        final boolean ignoreTitles = onSearchChangedIgnoreTitles();
        if (!ignoreTitles) {
            if (titleTextView[0] != null) {
                viewsToHide.add(titleTextView[0]);
            }

            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                viewsToHide.add(subtitleTextView);
            }
        }

        ValueAnimator alphaUpdate = ValueAnimator.ofFloat(searchFieldVisibleAlpha, visible ? 1f : 0f);
        alphaUpdate.addUpdateListener(anm -> {
            searchFieldVisibleAlpha = (float) anm.getAnimatedValue();
            if (standardSearchGlassProgress) updateStandardSearchGlassProgress(searchFieldVisibleAlpha);

            if (glassDrawable != null && glassModeIsForum) {
                final float r1 = dp(23);
                final float r2 = lerp(dp(18.33f), dp(23), searchFieldVisibleAlpha);
                glassDrawable.setRadius(r2, r1, r1, r2);
                invalidate();
            }

            if (glassMode && menu != null) {
                menu.setTranslationX(-lerp((float) dp(10), dp(5), searchFieldVisibleAlpha));
            }
            if (backgroundUpdateListener != null) {
                backgroundUpdateListener.run();
            }
            if (searchProgressListener != null) searchProgressListener.run();
        });
        searchVisibleAnimator.playTogether(alphaUpdate);

        for (int i = 0; i < viewsToHide.size(); i++) {
            View view = viewsToHide.get(i);
            if (!visible && view.getVisibility() != View.VISIBLE) {
                view.setAlpha(0);
                view.setScaleX(0.95f);
                view.setScaleY(0.95f);
            }
            view.setVisibility(View.VISIBLE);
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(view, View.ALPHA, visible ? 0f : 1f));
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_Y, visible ? 0.95f : 1f));
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_X, visible ? 0.95f : 1f));
        }
        if (avatarSearchImageView != null) {
            avatarSearchImageView.setVisibility(View.VISIBLE);
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(avatarSearchImageView, View.ALPHA, visible ? 1f : 0f));
        }
        centerScale = true;
        requestLayout();
        searchVisibleAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animation != searchVisibleAnimator) return;
                for (int i = 0; i < viewsToHide.size(); i++) {
                    View view = viewsToHide.get(i);
                    if (visible) {
                        view.setVisibility(View.INVISIBLE);
                        view.setAlpha(0);
                    } else {
                        view.setAlpha(1f);
                    }
                }

                if (visible && !ignoreTitles) {
                    if (titleTextView[0] != null) {
                        titleTextView[0].setVisibility(View.GONE);
                    }
                    if (titleTextView[1] != null) {
                        titleTextView[1].setVisibility(View.GONE);
                    }
                }

                if (avatarSearchImageView != null) {
                    if (!visible) {
                        avatarSearchImageView.setVisibility(View.GONE);
                    }
                }
            }
        });

        searchVisibleAnimator.setDuration(SharedConfig.animationsEnabled() ? 150 : 0).start();

        if (backButtonImageView != null) {
            Drawable drawable = backButtonImageView.getDrawable();
            if (drawable instanceof MenuDrawable) {
                MenuDrawable menuDrawable = (MenuDrawable) drawable;
                menuDrawable.setRotateToBack(true);
                menuDrawable.setRotation(visible ? 1 : 0, true);
            }
        }
    }

    public void setInterceptTouches(boolean value) {
        interceptTouches = value;
    }

    public void setInterceptTouchEventListener(View.OnTouchListener listener) {
        interceptTouchEventListener = listener;
    }

    public void setExtraHeight(int value) {
        extraHeight = value;
        if (actionMode != null) {
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionMode.getLayoutParams();
            layoutParams.bottomMargin = extraHeight;
            actionMode.setLayoutParams(layoutParams);
        }
    }

    public int getExtraHeight() {
        return extraHeight;
    }

    public int getMeasuredHeightNoExtra() {
        return getMeasuredHeight() - extraHeight;
    }

    public void closeSearchField() {
        closeSearchField(true);
    }

    public void closeSearchField(boolean closeKeyboard) {
        if (!isSearchFieldVisible || menu == null) {
            return;
        }
        menu.closeSearchField(closeKeyboard);
    }

    public void openSearchField(String text, boolean animated) {
        if (menu == null || text == null) {
            return;
        }
        menu.openSearchField(!isSearchFieldVisible, !isSearchFieldVisible, text, animated);
    }

    public void openSearchField(boolean animated) {
        if (menu == null) {
            return;
        }
        menu.openSearchField(!isSearchFieldVisible, false, "", animated);
    }

    public void setSearchFilter(FiltersView.MediaFilterData filter) {
        if (menu != null) {
            menu.setFilter(filter);
        }
    }

    public void clearSearchFilters() {
        if (menu != null) {
            menu.clearSearchFilters();
        }
    }

    public void setSearchFieldText(String text) {
        menu.setSearchFieldText(text);
    }

    public void onSearchPressed() {
        menu.onSearchPressed();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (backButtonImageView != null) {
            backButtonImageView.setEnabled(enabled);
        }
        if (menu != null) {
            menu.setEnabled(enabled);
        }
        if (actionMode != null) {
            actionMode.setEnabled(enabled);
        }
    }

    @Override
    public void requestLayout() {
        if (ignoreLayoutRequest) {
            return;
        }
        super.requestLayout();
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
    }

    private int additionalTextLeft;
    private int uncenteredTitleOffsetX;

    public void setAdditionalTextLeft(int x) {
        additionalTextLeft = x;
    }

    public void setUncenteredTitleOffsetX(int offsetX) {
        if (uncenteredTitleOffsetX != offsetX) {
            uncenteredTitleOffsetX = offsetX;
            requestLayout();
        }
    }


    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int actionBarHeight = getCurrentActionBarHeight();
        int actionBarHeightSpec = MeasureSpec.makeMeasureSpec(actionBarHeight, MeasureSpec.EXACTLY);

        ignoreLayoutRequest = true;
        if (actionModeTop != null) {
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionModeTop.getLayoutParams();
            layoutParams.height = getStatusBarInset();
        }
        if (actionMode != null) {
            actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
        }
        ignoreLayoutRequest = false;

        setMeasuredDimension(width, actionBarHeight + (occupyStatusBar ? getStatusBarInset() : 0) + extraHeight);
        if (prevWidth != width && chatAvatarContainer != null && chatAvatarContainer.shouldUseCompactTitleIsland()) {
            checkAvatarContainerWidth(animatorAvatarContainerWidth.isAnimating());
        }

        int textLeft = getTitleStartInset();
        if (backButtonImageView != null && backButtonImageView.getVisibility() != GONE) {
            backButtonImageView.measure(MeasureSpec.makeMeasureSpec(dp(54), MeasureSpec.EXACTLY), actionBarHeightSpec);
            if (countLayout != null) {
                countLayout.measure(
                        MeasureSpec.makeMeasureSpec(dp(100), MeasureSpec.EXACTLY),
                        actionBarHeightSpec);
            }
        }

        if (menu != null && menu.getVisibility() != GONE) {
            int menuWidth;
            boolean searchFieldIsVisible = menu.searchFieldVisible();
            if (searchFieldIsVisible && (!this.isSearchFieldVisible || menu.hasBrowseOnlyItems())) {
                menuWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
                menu.measure(menuWidth, actionBarHeightSpec);
                int itemsWidth = menu.getVisibleItemsLayoutWidth();
                menuWidth = MeasureSpec.makeMeasureSpec(width - dp(menuOccupyBack ? 0 : AndroidUtilities.isTablet() ? 74 : 66) + itemsWidth, MeasureSpec.EXACTLY);
                if (!isMenuOffsetSuppressed) {
                    menu.translateXItems(-itemsWidth);
                }
            } else if (isSearchFieldVisible) {
                menuWidth = MeasureSpec.makeMeasureSpec(width - dp(menuOccupyBack ? 0 : AndroidUtilities.isTablet() ? 74 : 66), MeasureSpec.EXACTLY);
                if (!isMenuOffsetSuppressed) {
                    menu.translateXItems(0);
                }
            } else {
                menuWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
                if (!isMenuOffsetSuppressed) {
                    menu.translateXItems(0);
                }
            }
            menu.measure(menuWidth, actionBarHeightSpec);

        }

        boolean checkTitleFit = shouldCenterTitle() && !isSearchFieldVisible && alignCrowdedTitleToStart();
        if (!checkTitleFit) {
            updateCenterTitleLayoutAnimation(width, shouldCenterTitle(), shouldUseAdaptiveCenterTitle());
        }
        for (int i = 0; i < 2; i++) {
            if (titleTextView[0] != null && titleTextView[0].getVisibility() != GONE || subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                int availableWidth = checkTitleFit ? getLeftAlignedTitleAvailableWidth(width, textLeft) : getTitleAvailableWidth(width, textLeft);

                if (((fromBottom && i == 0) || (!fromBottom && i == 1)) && overlayTitleAnimation && titleAnimationRunning) {
                    titleTextView[i].setTextSize(glassMode ? 17 : !AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20);
                } else {
                    if (titleTextView[0] != null && titleTextView[0].getVisibility() != GONE && subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                        if (titleTextView[i] != null) {
                            titleTextView[i].setTextSize(glassMode ? 17 : AndroidUtilities.isTablet() ? 20 : 18);
                        }
                        subtitleTextView.setTextSize(AndroidUtilities.isTablet() ? 16 : 14);
                        if (additionalSubtitleTextView != null) {
                            additionalSubtitleTextView.setTextSize(AndroidUtilities.isTablet() ? 16 : 14);
                        }
                    } else {
                        if (titleTextView[i] != null && titleTextView[i].getVisibility() != GONE) {
                            measureSettingsTitle(titleTextView[i], glassMode ? 17 : !AndroidUtilities.isTablet()
                                    && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20, availableWidth);
                        }
                        if (subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                            subtitleTextView.setTextSize(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 14 : 16);
                        }
                        if (additionalSubtitleTextView != null) {
                            additionalSubtitleTextView.setTextSize(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 14 : 16);
                        }
                    }
                }

                if (titleTextView[i] != null && titleTextView[i].getVisibility() != GONE) {
                    titleTextView[i].measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(24) + titleTextView[i].getPaddingTop() + titleTextView[i].getPaddingBottom(), MeasureSpec.AT_MOST));
                    if (centerScale) {
                        CharSequence text = titleTextView[i].getText();
                        titleTextView[i].setPivotX(titleTextView[i].getTextPaint().measureText(text, 0, text.length()) / 2f);
                        titleTextView[i].setPivotY((dp(24) >> 1));
                    } else {
                        titleTextView[i].setPivotX(0);
                        titleTextView[i].setPivotY(0);
                    }
                }
                if (subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                    subtitleTextView.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.AT_MOST));
                }
                if (additionalSubTitleOverlayContainer != null) {
                    additionalSubTitleOverlayContainer.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
                }
                if (additionalSubtitleTextView != null && additionalSubtitleTextView.getVisibility() != GONE) {
                    additionalSubtitleTextView.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.AT_MOST));
                }
            }
        }

        if (checkTitleFit) {
            updateCenterTitleLayoutAnimation(width, titleFitsAtCenter(width, textLeft), false);
        }

        if (avatarSearchImageView != null) {
            avatarSearchImageView.measure(
                    MeasureSpec.makeMeasureSpec(dp(42), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(42), MeasureSpec.EXACTLY)
            );
        }

        int childCount = getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE || child == titleTextView[0] || child == titleTextView[1] || child == additionalSubTitleOverlayContainer || child == subtitleTextView || child == menu || child == backButtonImageView || child == countLayout || child == additionalSubtitleTextView || child == avatarSearchImageView) {
                continue;
            }
            final int parentHeight = MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
            if (resolveFullIslandHeaderBounds(child, width)) {
                MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
                child.measure(MeasureSpec.makeMeasureSpec(chatAvatarOvalBounds.width(), MeasureSpec.EXACTLY),
                        getChildMeasureSpec(parentHeight, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin, lp.height));
            } else {
                measureChildWithMargins(child, widthMeasureSpec, 0, parentHeight, 0);
            }
        }
    }

    public void setMenuOffsetSuppressed(boolean menuOffsetSuppressed) {
        isMenuOffsetSuppressed = menuOffsetSuppressed;
    }

    int prevWidth;

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int additionalTop = occupyStatusBar ? getStatusBarInset() : 0;
        if (prevWidth != getMeasuredWidth()) {
            prevWidth = getMeasuredWidth();
            checkAvatarContainerWidth(animatorAvatarContainerWidth.isAnimating());
        }

        int textLeft = getTitleStartInset();
        if (backButtonImageView != null && backButtonImageView.getVisibility() != GONE) {
            backButtonImageView.layout(0, additionalTop, backButtonImageView.getMeasuredWidth(), additionalTop + backButtonImageView.getMeasuredHeight());
            if (countLayout != null) {
                int counterLeft = backButtonImageView.getLeft() + dp(30);
                int counterTop = backButtonImageView.getTop() - dp(15);
                countLayout.layout(
                        counterLeft,
                        counterTop,
                        counterLeft + countLayout.getMeasuredWidth(),
                        counterTop + countLayout.getMeasuredHeight());
                countLayout.setTranslationX(backButtonImageView.getTranslationX());
            }
        }

        if (menu != null && menu.getVisibility() != GONE) {
            int menuLeft = menu.searchFieldVisible() ? dp(menuOccupyBack ? 0 : AndroidUtilities.isTablet() ? 74 : 66) : (getMeasuredWidth()) - menu.getMeasuredWidth();
            if (hasHostedFeedHeader() && isBrowseBackHidden() && !menu.searchFieldVisible()) {
                final int menuCenter = LocaleController.isRTL ? dp(6 + 23) : getMeasuredWidth() - dp(6 + 23);
                menuLeft = menuCenter - menu.getMeasuredWidth() / 2 - Math.round(menu.getTranslationX());
            }
            menu.layout(menuLeft, additionalTop, menuLeft + menu.getMeasuredWidth(), additionalTop + menu.getMeasuredHeight());
        }

        int barWidth = getMeasuredWidth();

        for (int i = 0; i < 2; i++) {
            if (titleTextView[i] != null && titleTextView[i].getVisibility() != GONE) {
                int textTop;
                if (((fromBottom && i == 0) || (!fromBottom && i == 1)) && overlayTitleAnimation && titleAnimationRunning) {
                    textTop = (getCurrentActionBarHeight() - titleTextView[i].getTextHeight()) / 2;
                } else {
                    if ((subtitleTextView != null && subtitleTextView.getVisibility() != GONE)) {
                        textTop = (getCurrentActionBarHeight() / 2 - titleTextView[i].getTextHeight()) / 2 + dp(2) + dp(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 2 : 3);
                    } else {
                        textTop = (getCurrentActionBarHeight() - titleTextView[i].getTextHeight()) / 2;
                    }
                }
                {
                    int mw = titleTextView[i].getMeasuredWidth();
                    int titleTop = additionalTop + textTop - titleTextView[i].getPaddingTop();
                    int titleBottom = titleTop + (allowOverlayTitle
                            ? titleTextView[i].getMeasuredHeight()
                            : titleTextView[i].getTextHeight() + titleTextView[i].getPaddingBottom());
                    int leftX = getTitleLayoutLeft(titleTextView[i], barWidth, textLeft);
                    titleTextView[i].layout(leftX, titleTop, leftX + mw, titleBottom);
                }
            }
        }
        if (additionalSubTitleOverlayContainer != null) {
            int textTop = getCurrentActionBarHeight() / 2 + (getCurrentActionBarHeight() / 2 - additionalSubTitleOverlayContainer.getMeasuredHeight()) / 2 - dp(2);
            {
                int mw = additionalSubTitleOverlayContainer.getMeasuredWidth();
                int x = getTitleLayoutLeft(additionalSubTitleOverlayContainer, barWidth, textLeft);
                additionalSubTitleOverlayContainer.layout(x, additionalTop + textTop, x + mw, additionalTop + textTop + additionalSubTitleOverlayContainer.getMeasuredHeight());
            }
        }
        if (subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
            int textTop = getCurrentActionBarHeight() / 2 + (getCurrentActionBarHeight() / 2 - subtitleTextView.getTextHeight()) / 2 - dp(2);
            {
                int mw = subtitleTextView.getMeasuredWidth();
                int x = getTitleLayoutLeft(subtitleTextView, barWidth, textLeft);
                subtitleTextView.layout(x, additionalTop + textTop, x + mw, additionalTop + textTop + subtitleTextView.getTextHeight());
            }
        }

        if (additionalSubtitleTextView != null && additionalSubtitleTextView.getVisibility() != GONE) {
            int textTop = getCurrentActionBarHeight() / 2 + (getCurrentActionBarHeight() / 2 - additionalSubtitleTextView.getTextHeight()) / 2 - dp(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 1 : 1);
            {
                int mw = additionalSubtitleTextView.getMeasuredWidth();
                int x = getTitleLayoutLeft(additionalSubtitleTextView, barWidth, textLeft);
                additionalSubtitleTextView.layout(x, additionalTop + textTop, x + mw, additionalTop + textTop + additionalSubtitleTextView.getTextHeight());
            }
        }

        if (avatarSearchImageView != null) {
            avatarSearchImageView.layout(
                    dp(56 + 8),
                    additionalTop + (getCurrentActionBarHeight() - avatarSearchImageView.getMeasuredHeight()) / 2,
                    dp(56 + 8) + avatarSearchImageView.getMeasuredWidth(),
                    additionalTop + (getCurrentActionBarHeight() + avatarSearchImageView.getMeasuredHeight()) / 2
            );
        }

        int childCount = getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE || child == titleTextView[0] || child == titleTextView[1] || child == additionalSubTitleOverlayContainer || child == subtitleTextView || child == menu || child == backButtonImageView || child == countLayout || child == additionalSubtitleTextView || child == avatarSearchImageView) {
                continue;
            }

            LayoutParams lp = (LayoutParams) child.getLayoutParams();

            int width = child.getMeasuredWidth();
            int height = child.getMeasuredHeight();
            int childLeft;
            int childTop;

            int gravity = lp.gravity;
            if (gravity == -1) {
                gravity = Gravity.TOP | Gravity.LEFT;
            }

            final int absoluteGravity = gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
            final int verticalGravity = gravity & Gravity.VERTICAL_GRAVITY_MASK;

            switch (absoluteGravity & Gravity.HORIZONTAL_GRAVITY_MASK) {
                case Gravity.CENTER_HORIZONTAL:
                    childLeft = (getMeasuredWidth() - width) / 2 + lp.leftMargin - lp.rightMargin;
                    break;
                case Gravity.RIGHT:
                    childLeft = getMeasuredWidth() - width - lp.rightMargin;
                    break;
                case Gravity.LEFT:
                default:
                    childLeft = lp.leftMargin;
            }

            switch (verticalGravity) {
                case Gravity.CENTER_VERTICAL:
                    childTop = (bottom - top - height) / 2 + lp.topMargin - lp.bottomMargin;
                    break;
                case Gravity.BOTTOM:
                    childTop = (bottom - top) - height - lp.bottomMargin;
                    break;
                default:
                    childTop = lp.topMargin;
            }
            if (resolveFullIslandHeaderBounds(child, barWidth)) {
                childLeft = chatAvatarOvalBounds.left;
            }
            child.layout(childLeft, childTop, childLeft + width, childTop + height);
        }
    }

    public void onMenuButtonPressed() {
        if (isActionModeShowed()) {
            return;
        }
        if (menu != null) {
            menu.onMenuButtonPressed();
        }
    }

    public void onResume() {
        if (snowPaused && snowflakesEffect != null) invalidate();
        snowPaused = false;
        menuOverlayUnavailable = false;
        resumed = true;
        updateAttachState();
    }

    protected void onPause() {
        snowPaused = true;
        closeMenuOverlay(false);
        resumed = false;
        deferTitlePresentation();
        updateAttachState();
        if (menu != null) {
            menu.hideAllPopupMenus();
        }
    }

    public void setAllowOverlayTitle(boolean value) {
        allowOverlayTitle = value;
    }

    public void setTitleActionRunnable(Runnable action) {
        lastRunnable = titleActionRunnable = action;
    }

    boolean overlayTitleAnimationInProgress;
    private SimpleTextView.ScrollingState overlayScrollingState;
    private boolean hasPresentedTitle;
    private BaseFragment presentedTitleFragment;
    private int presentedTitleAccount;

    private class OverlayTitleTextView extends SimpleTextView {
        private boolean capturing;
        private boolean fadeCentered;
        private float presentedProgress = 1f;
        private int incomingWidth = -1;
        private final MessagePreviewCrossfade crossfade = new MessagePreviewCrossfade(
                this, this::onFadeFrame, new MessagePreviewCrossfade.Alignment() {
                    @Override
                    public boolean isCentered() { return fadeCentered; }

                    @Override
                    public float getHorizontalOffset(int frameWidth, int contentWidth) {
                        return getTitleOffsetX(frameWidth, contentWidth);
                    }
                });

        OverlayTitleTextView(Context context) {
            super(context);
        }

        private int getTitleOffsetX(int frameWidth, int contentWidth) {
            if (frameWidth == contentWidth) return 0;
            final int width = ActionBar.this.getMeasuredWidth();
            final int start = getTitleStartInset();
            return getTitleLayoutLeft(this, width, start, contentWidth)
                    - getTitleLayoutLeft(this, width, start, frameWidth);
        }

        private int getIncomingOffsetX() {
            return incomingWidth < 0 ? 0 : getTitleOffsetX(getWidth(), incomingWidth);
        }

        private void drawTitle(Canvas canvas) {
            final int save = canvas.save();
            try {
                canvas.translate(getIncomingOffsetX(), 0);
                super.onDraw(canvas);
            } finally {
                canvas.restoreToCount(save);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            final int offset = getIncomingOffsetX();
            if (offset == 0) return super.onTouchEvent(event);
            final MotionEvent localEvent = MotionEvent.obtain(event);
            try {
                localEvent.offsetLocation(-offset, 0);
                return super.onTouchEvent(localEvent);
            } finally {
                localEvent.recycle();
            }
        }

        @Override
        public int getTextStartX() {
            return super.getTextStartX() + getIncomingOffsetX();
        }

        @Override
        public int getRightDrawableX() {
            return super.getRightDrawableX() + getIncomingOffsetX();
        }

        @Override
        public void invalidateDrawable(Drawable who) {
            super.invalidateDrawable(who);
            if (getIncomingOffsetX() != 0) invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            incomingWidth = -1;
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            incomingWidth = getMeasuredWidth();
            int width = Math.max(incomingWidth, crossfade.getOutgoingWidth());
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                width = Math.min(width, MeasureSpec.getSize(widthMeasureSpec));
            }
            setMeasuredDimension(width, getMeasuredHeight());
        }

        @Override
        public int getMaxTextWidth() {
            final int width = super.getMaxTextWidth();
            return incomingWidth < 0 ? width : Math.max(0, width - (getMeasuredWidth() - incomingWidth));
        }

        @Override
        protected int getDrawableContentWidth() {
            return incomingWidth >= 0 ? incomingWidth : super.getDrawableContentWidth();
        }

        private void capture() {
            if (crossfade.getProgress() == 1f) fadeCentered = shouldCenterTitle();
            capturing = true;
            try {
                crossfade.capture(this::drawTitle, false,
                        crossfade.isRunning() ? presentedProgress : crossfade.getProgress());
            } finally {
                capturing = false;
            }
            presentedProgress = crossfade.getProgress();
            requestLayout();
            syncTransitionState();
        }

        private void syncTransitionState() {
            if (titleTextView[0] == this) {
                overlayTitleAnimationInProgress = crossfade.getProgress() < 1f;
            }
            ActionBar.this.invalidate();
        }

        private void onFadeFrame() {
            if (capturing) return;
            if (crossfade.getProgress() == 1f && !crossfade.isRunning()) {
                presentedProgress = 1f;
                requestLayout();
            }
            if (crossfade.isRunning() && (!isTitlePresentationVisible() || getAlpha() <= 0f)) {
                deferPresentation();
            }
            syncTransitionState();
        }

        private void deferPresentation() {
            if (!hasPresentedTitleIdentity() || !SharedConfig.animationsEnabled()) {
                crossfade.finish();
            } else if (crossfade.isRunning()) {
                capture();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (crossfade.getProgress() < 1f && (!hasPresentedTitleIdentity()
                    || !SharedConfig.animationsEnabled() || fadeCentered != shouldCenterTitle())) {
                crossfade.finish();
            }
            final boolean presenting = titleTextView[0] == this && parentFragment != null
                    && canvas.isHardwareAccelerated() && isTitlePresentationVisible() && getAlpha() > 0f;
            if (presenting && crossfade.getProgress() < 1f && !crossfade.isRunning()) {
                crossfade.start();
            }
            crossfade.draw(canvas, this::drawTitle);
            if (presenting) {
                presentedProgress = crossfade.getProgress();
                hasPresentedTitle = true;
                presentedTitleFragment = parentFragment;
                presentedTitleAccount = parentFragment.getCurrentAccount();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            crossfade.finish();
            super.onDetachedFromWindow();
        }
    }

    private boolean hasPresentedTitleIdentity() {
        return hasPresentedTitle && parentFragment == presentedTitleFragment
                && parentFragment != null && parentFragment.getCurrentAccount() == presentedTitleAccount;
    }

    private boolean isTitlePresentationVisible() {
        if (!resumed || UiAnimationClock.isPaused() || !isAttachedToWindow()
                || !isShown() || getWindowVisibility() != VISIBLE
                || titleTextView[0] == null || titleTextView[0].getVisibility() != VISIBLE
                || titlesContainer != null && (titlesContainer.getVisibility() != VISIBLE
                    || titlesContainer.getAlpha() <= 0f)) return false;
        for (View view = this; view != null;
                view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getVisibility() != VISIBLE || view.getAlpha() <= 0f) return false;
        }
        return true;
    }

    private void prepareOverlayTitleChange() {
        if (titleTextView[0] instanceof OverlayTitleTextView) {
            OverlayTitleTextView view = (OverlayTitleTextView) titleTextView[0];
            if (hasPresentedTitleIdentity() && SharedConfig.animationsEnabled() && !titleAnimationRunning) {
                view.capture();
            } else {
                view.crossfade.finish();
            }
        }
    }

    private void finishOverlayTitlePresentation() {
        for (SimpleTextView view : titleTextView) {
            if (view instanceof OverlayTitleTextView) {
                ((OverlayTitleTextView) view).crossfade.finish();
            }
        }
        overlayTitleAnimationInProgress = false;
    }

    private void settleTitleAnimation() {
        for (SimpleTextView view : titleTextView) {
            if (view != null) view.animate().setListener(null).setUpdateListener(null).cancel();
        }
        if (titleTextView[1] != null) {
            if (titleTextView[1].getParent() instanceof ViewGroup) {
                ((ViewGroup) titleTextView[1].getParent()).removeView(titleTextView[1]);
            }
            ellipsizeSpanAnimator.removeView(titleTextView[1]);
            titleTextView[1] = null;
        }
        if (titleTextView[0] != null) {
            titleTextView[0].setAlpha(adaptiveBackgroundHideTitle && titlesContainer == null ? 1f - onTopAnimated : 1f);
            titleTextView[0].setTranslationX(0f);
            titleTextView[0].setTranslationY(0f);
            titleTextView[0].setScaleX(1f);
            titleTextView[0].setScaleY(1f);
        }
        overlayTitleAnimationInProgress = false;
        titleAnimationRunning = false;
        titleAnimationGeneration++;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) {
            closeMenuOverlay(false);
            deferTitlePresentation();
        }
    }

    private void deferTitlePresentation() {
        if (titleTextView[0] instanceof OverlayTitleTextView) {
            ((OverlayTitleTextView) titleTextView[0]).deferPresentation();
        }
    }

    public void setTitleOverlayText(String title, int titleId, Runnable action) {
        setTitleOverlayText(title, titleId, false, action);
    }

    public void setTitleOverlayText(String title, int titleId, boolean gilroy, Runnable action) {
        if (!allowOverlayTitle || parentFragment == null || parentFragment.parentLayout == null) {
            return;
        }
        overlayTitleToSet[0] = title;
        overlayTitleToSet[1] = titleId;
        overlayTitleToSet[2] = action;
        overlayTitleGilroy = gilroy;
        titleActionRunnable = action != null ? action : lastRunnable;
        final boolean presentationVisible = isTitlePresentationVisible();
        if (!hasPresentedTitleIdentity()) {
            overlayScrollingState = null;
            finishOverlayTitlePresentation();
        } else if (!SharedConfig.animationsEnabled()) {
            finishOverlayTitlePresentation();
        } else if (!presentationVisible) {
            deferTitlePresentation();
        }
        if (TextUtils.equals(lastOverlayTitle, title) && (title == null || lastOverlayTitleId == titleId)) {
            return;
        }
        if (!titleOverlayShown && title != null && titleTextView[0] != null) {
            overlayScrollingState = titleTextView[0].captureScrollingState();
        }
        if (titleAnimationRunning || titleTextView[1] != null) {
            finishOverlayTitlePresentation();
            settleTitleAnimation();
        } else {
            prepareOverlayTitleChange();
        }
        lastOverlayTitle = title;
        lastOverlayTitleId = titleId;

        if (additionalSubTitleOverlayContainer != null) {
            final CharSequence textToSet;
            if (titleId == R.string.ConnectingToProxyWithDots) {
                textToSet = AndroidUtilities.replaceArrows(getString(R.string.TitleSetupProxy), true, dp(8f / 3f), dp(2));
            } else {
                textToSet = null;
            }
            additionalSubTitleOverlayContainer.setText(textToSet, presentationVisible && SharedConfig.animationsEnabled());
        }

        CharSequence textToSet = title != null ? LocaleController.getString(title, titleId) : lastTitle;
        Drawable rightDrawableToSet = title != null ? null : lastRightDrawable;
        boolean ellipsize = false;
        if (title != null) {
            int index = TextUtils.indexOf(textToSet, "...");
            if (index >= 0) {
                SpannableString spannableString = SpannableString.valueOf(textToSet);
                ellipsizeSpanAnimator.wrap(spannableString, index);
                textToSet = spannableString;
                ellipsize = true;
            }
        }
        titleOverlayShown = title != null;
        createTitleTextView(0, gilroy);
        Drawable previousDrawable = titleTextView[0].getRightDrawable();
        if (previousDrawable != rightDrawableToSet && previousDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
            ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) previousDrawable).setParentView(null);
        }
        titleTextView[0].setText(textToSet);
        titleTextView[0].setDrawablePadding(dp(4));
        titleTextView[0].setRightDrawable(rightDrawableToSet);
        titleTextView[0].setRightDrawableOnClick(rightDrawableOnClickListener);
        if (rightDrawableToSet instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
            ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) rightDrawableToSet).setParentView(titleTextView[0]);
        }
        if (ellipsize) {
            ellipsizeSpanAnimator.addView(titleTextView[0]);
        } else {
            ellipsizeSpanAnimator.removeView(titleTextView[0]);
        }
        if (title == null) {
            titleTextView[0].restoreScrollingState(overlayScrollingState);
            overlayScrollingState = null;
        }
        requestLayout();
        invalidate();
    }

    public boolean isSearchFieldVisible() {
        return isSearchFieldVisible;
    }

    private int statusBarInsetOverride = -1;

    public void setStatusBarInsetOverride(int inset) {
        if (statusBarInsetOverride != inset) {
            statusBarInsetOverride = inset;
            if (actionMode != null) {
                actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
            }
            requestLayout();
        }
    }

    protected int getStatusBarInset() {
        return statusBarInsetOverride >= 0 ? statusBarInsetOverride : AndroidUtilities.statusBarHeight;
    }

    public void setOccupyStatusBar(boolean value) {
        occupyStatusBar = value;
        if (actionMode != null) {
            actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
        }
    }

    public boolean getOccupyStatusBar() {
        return occupyStatusBar;
    }

    public void setItemsBackgroundColor(int color, boolean isActionMode) {
        if (isActionMode) {
            itemsActionModeBackgroundColor = color;
            if (actionModeVisible) {
                if (backButtonImageView != null) {
                    setBackButtonSelector(itemsActionModeBackgroundColor);
                }
            }
            if (actionMode != null) {
                actionMode.updateItemsBackgroundColor();
            }
        } else {
            itemsBackgroundColor = color;
            if (backButtonImageView != null) {
                setBackButtonSelector(itemsBackgroundColor);
            }
            if (menu != null) {
                menu.updateItemsBackgroundColor();
            }
        }
    }

    public void setItemsColor(int color, boolean isActionMode) {
        if (isActionMode) {
            itemsActionModeColor = color;
            if (actionMode != null) {
                actionMode.updateItemsColor();
            }
            if (backButtonImageView != null) {
                Drawable drawable = backButtonImageView.getDrawable();
                if (drawable instanceof BackDrawable) {
                    ((BackDrawable) drawable).setRotatedColor(color);
                } else if (drawable instanceof BitmapDrawable || drawable instanceof VectorDrawable) {
                    backButtonImageView.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                }
            }
        } else {
            itemsColor = color;
            if (backButtonImageView != null) {
                if (itemsColor != 0) {
                    Drawable drawable = backButtonImageView.getDrawable();
                    if (drawable instanceof BackDrawable) {
                        ((BackDrawable) drawable).setColor(color);
                    } else if (drawable instanceof MenuDrawable) {
                        ((MenuDrawable) drawable).setIconColor(color);
                    } else if (drawable instanceof BitmapDrawable || drawable instanceof VectorDrawable) {
                        backButtonImageView.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                    }
                }
            }
            if (menu != null) {
                menu.updateItemsColor();
            }
        }

        if (backButtonImageView != null && mAlwaysApplyColorFilterToBackButton) {
            backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        }
    }

    public void setCastShadows(boolean value) {
        if (castShadows != value && getParent() instanceof View) {
            ((View) getParent()).invalidate();
            invalidate();
        }
        castShadows = value;
    }

    public void setShadowAlpha(int alpha) {
        if (this.shadowAlpha == alpha) return;
        if (getParent() instanceof View) {
            ((View) getParent()).invalidate();
            invalidate();
        }
        this.shadowAlpha = alpha;
    }

    public int getShadowAlpha() {
        return shadowAlpha;
    }

    public boolean getCastShadows() {
        return castShadows;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (chatAvatarContainer != null && glassMode) {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                final int x = (int) ev.getX();
                final int y = (int) ev.getY();
                View child = findChildUnder(this, x, y, chatAvatarContainer);
                if (child == null) {
                    child = findChildUnder(this, x, y, null);
                }

                boolean contains = false;
                contains |= glassDrawable != null && glassDrawable.getBounds().contains(x, y);
                if (child != null && child != chatAvatarContainer) {
                    contains |= glassDrawableBack != null && glassDrawableBack.getBounds().contains(x, y);
                    contains |= glassDrawableMenu != null && glassDrawableMenu.getBounds().contains(x, y);
                }

                if (!contains && !(hasHostedFeedHeader() && isBrowseBackHidden() && child == menu)) {
                    return false;
                }
            }
        }

        return super.dispatchTouchEvent(ev);
    }

    public static View findChildUnder(ViewGroup parent, float x, float y, View exclude) {
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View child = parent.getChildAt(i);

            if (child.getVisibility() != View.VISIBLE || child == exclude) continue;

            if (x >= child.getX() && x <= (child.getX() + child.getWidth())
                    && y >= child.getTop() && y <= child.getBottom()) {
                return child;
            }
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (forceSkipTouches) {
            return false;
        }
        return super.onTouchEvent(event) || interceptTouches;
    }

    public static int getCurrentActionBarHeight() {
        if (AndroidUtilities.isTablet()) {
            return dp(46 + 6 * 2);
        } else if (AndroidUtilities.displaySize.x > AndroidUtilities.displaySize.y) {
            return dp(48);
        } else {
            return dp(56);
        }
    }

    public void setTitleAnimated(CharSequence title, boolean fromBottom, long duration) {
        setTitleAnimated(title, fromBottom, duration, null);
    }

    public void setTitleAnimated(CharSequence title, boolean fromBottom, long duration, Interpolator interpolator) {
        if (updateTitleBehindOverlay(title, null)) return;
        if (titleTextView[0] == null || title == null) {
            setTitle(title);
            return;
        }
        boolean crossfade = overlayTitleAnimation && !TextUtils.isEmpty(subtitle);
        if (crossfade) {
            if (subtitleTextView.getVisibility() != View.VISIBLE) {
                subtitleTextView.setVisibility(View.VISIBLE);
                subtitleTextView.setAlpha(0);
            }
            subtitleTextView.animate().alpha(fromBottom ? 0 : 1f).setDuration(220).start();
        }
        final int generation = ++titleAnimationGeneration;
        titleTextView[0].animate().setListener(null).cancel();
        if (titleTextView[1] != null) {
            titleTextView[1].animate().setListener(null).cancel();
            if (titleTextView[1].getParent() != null) {
                ViewGroup viewGroup = (ViewGroup) titleTextView[1].getParent();
                viewGroup.removeView(titleTextView[1]);
            }
            titleTextView[1] = null;
        }
        titleTextView[1] = titleTextView[0];
        final SimpleTextView outgoingTitle = titleTextView[1];
        titleTextView[0] = null;
        setTitle(title);
        horizontalTitleAnimation = false;
        this.fromBottom = fromBottom;
        titleTextView[0].setAlpha(0);
        if (!crossfade) {
            titleTextView[0].setTranslationY(fromBottom ? dp(20) : -dp(20));
        }
        ViewPropertyAnimator a1 = titleTextView[0].animate().alpha(1f).translationY(0).setDuration(duration);
        if (interpolator != null) {
            a1.setInterpolator(interpolator);
        }
        a1.start();

        titleAnimationRunning = true;
        ViewPropertyAnimator a = titleTextView[1].animate().alpha(0);
        if (!crossfade) {
            a.translationY(fromBottom ? -dp(20) : dp(20));
        }
        if (interpolator != null) {
            a.setInterpolator(interpolator);
        }
        a.setDuration(duration).setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (generation != titleAnimationGeneration || titleTextView[1] != outgoingTitle) return;
                if (outgoingTitle.getParent() instanceof ViewGroup) {
                    ((ViewGroup) outgoingTitle.getParent()).removeView(outgoingTitle);
                }
                titleTextView[1] = null;
                titleAnimationRunning = false;

                if (crossfade && fromBottom) {
                    subtitleTextView.setVisibility(View.GONE);
                }

                requestLayout();
            }
        }).start();
        requestLayout();
    }

    public void setTitleAnimatedX(CharSequence title, Drawable rightDrawable, boolean forward, long duration, boolean gilroy) {
        if (updateTitleBehindOverlay(title, rightDrawable)) return;
        if (titleTextView[0] == null || title == null || TextUtils.equals(titleTextView[0].getText(), title)) {
            setTitle(title, rightDrawable, gilroy);
            return;
        }
        final int generation = ++titleAnimationGeneration;
        final SimpleTextView current = titleTextView[0];
        final SimpleTextView previous = titleTextView[1];
        final boolean reversing = horizontalTitleAnimation && previous != null && TextUtils.equals(previous.getText(), title);
        current.animate().setListener(null).cancel();
        if (previous != null) {
            previous.animate().setListener(null).cancel();
        }
        if (reversing) {
            titleTextView[0] = previous;
            titleTextView[1] = current;
        } else {
            boolean keepPrevious = previous != null && previous.getAlpha() > current.getAlpha();
            SimpleTextView discarded = keepPrevious ? current : previous;
            if (discarded != null && discarded.getParent() instanceof ViewGroup) {
                ((ViewGroup) discarded.getParent()).removeView(discarded);
            }
            titleTextView[0] = null;
            titleTextView[1] = keepPrevious ? previous : current;
        }
        final SimpleTextView outgoingTitle = titleTextView[1];
        setTitle(title, rightDrawable, gilroy);
        if (reversing && rightDrawable != null) {
            rightDrawable.setCallback(titleTextView[0]);
        }
        if (!reversing) {
            titleTextView[0].setAlpha(0f);
            titleTextView[0].setTranslationX(forward ? dp(20) : -dp(20));
        } else if (outgoingTitle.getAlpha() == 0f) {
            settleTitleAnimation();
            return;
        }
        titleTextView[0].animate().alpha(1f).translationX(0).setDuration(duration).start();
        horizontalTitleAnimation = true;

        titleAnimationRunning = true;
        ViewPropertyAnimator a = titleTextView[1].animate().alpha(0);
        a.translationX(forward ? -dp(20) : dp(20));
        a.setDuration(duration).setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (generation != titleAnimationGeneration || titleTextView[1] != outgoingTitle) return;
                if (outgoingTitle.getParent() instanceof ViewGroup) {
                    ((ViewGroup) outgoingTitle.getParent()).removeView(outgoingTitle);
                }
                titleTextView[1] = null;
                titleAnimationRunning = false;

                requestLayout();
            }
        }).start();
        requestLayout();
    }

    private boolean updateTitleBehindOverlay(CharSequence title, Drawable rightDrawable) {
        if (!titleOverlayShown && !overlayTitleAnimationInProgress) return false;
        setTitle(title, rightDrawable);
        return true;
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        menuOverlayUnavailable = false;
        attached = true;
        updateAttachState();
        if (actionModeVisible) {
            final int color = actionModeColor == 0 ? actionBarColor : actionModeColor;
            if (color == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else if (ColorUtils.calculateLuminance(color) < 0.7f) {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
            } else {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
            }
        }
        if (lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
            ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(titleTextView[0]);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        menuOverlayUnavailable = true;
        closeMenuOverlay(false);
        disposeStandaloneMenuOverlay();
        super.onDetachedFromWindow();
        hasPresentedTitle = false;
        presentedTitleFragment = null;
        overlayScrollingState = null;
        finishOverlayTitlePresentation();
        attached = false;
        resetCenterTitleLayoutAnimation();
        updateAttachState();
        if (actionModeVisible) {
            if (actionBarColor == 0 || actionModeColor == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else {
                if (ColorUtils.calculateLuminance(actionBarColor) < 0.7f) {
                    AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
                } else {
                    AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
                }
            }
        }
        if (lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
            ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(null);
        }
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) closeMenuOverlay(false);
    }

    private void updateAttachState() {
        boolean attachState = attached && resumed;
        if (this.attachState != attachState) {
            this.attachState = attachState;
            if (attachState) {
                ellipsizeSpanAnimator.onAttachedToWindow();
            } else {
                ellipsizeSpanAnimator.onDetachedFromWindow();
            }
        }
    }

    public ActionBarMenu getActionMode() {
        return actionMode;
    }

    public void setOverlayTitleAnimation(boolean ovelayTitleAnimation) {
        this.overlayTitleAnimation = ovelayTitleAnimation;
    }

    public void beginDelayedTransition() {
        if (!LocaleController.isRTL) {
            TransitionSet transitionSet = new TransitionSet();
            transitionSet.setOrdering(TransitionSet.ORDERING_TOGETHER);
            transitionSet.addTransition(new Fade());
            transitionSet.addTransition(new ChangeBounds() {


                public void captureStartValues(TransitionValues transitionValues) {
                    super.captureStartValues(transitionValues);
                    if (transitionValues.view instanceof SimpleTextView) {
                        float textSize = ((SimpleTextView) transitionValues.view).getTextPaint().getTextSize();
                        transitionValues.values.put("text_size", textSize);
                    }
                }

                public void captureEndValues(TransitionValues transitionValues) {
                    super.captureEndValues(transitionValues);
                    if (transitionValues.view instanceof SimpleTextView) {
                        float textSize= ((SimpleTextView) transitionValues.view).getTextPaint().getTextSize();
                        transitionValues.values.put("text_size", textSize);
                    }
                }

                @Override
                public Animator createAnimator(ViewGroup sceneRoot, TransitionValues startValues, TransitionValues endValues) {
                    if (startValues != null && startValues.view instanceof SimpleTextView) {
                        AnimatorSet animatorSet = new AnimatorSet();
                        if (startValues != null && endValues != null) {
                            Animator animator = super.createAnimator(sceneRoot, startValues, endValues);
                            float s = (float) startValues.values.get("text_size") / (float) endValues.values.get("text_size");
                            startValues.view.setScaleX(s);
                            startValues.view.setScaleY(s);
                            if (animator != null) {
                                animatorSet.playTogether(animator);
                            }
                        }
                        animatorSet.playTogether(ObjectAnimator.ofFloat(startValues.view, SCALE_X, 1f));
                        animatorSet.playTogether(ObjectAnimator.ofFloat(startValues.view, SCALE_Y, 1f));
                        animatorSet.addListener(new AnimatorListenerAdapter() {

                            @Override
                            public void onAnimationStart(Animator animation) {
                                super.onAnimationStart(animation);
                                startValues.view.setLayerType(LAYER_TYPE_HARDWARE, null);
                            }

                            @Override
                            public void onAnimationEnd(Animator animation) {
                                super.onAnimationEnd(animation);
                                startValues.view.setLayerType(LAYER_TYPE_NONE, null);
                            }
                        });
                        return animatorSet;
                    } else {
                        return super.createAnimator(sceneRoot, startValues, endValues);
                    }
                }
            });
            centerScale = false;
            transitionSet.setDuration(220);
            transitionSet.setInterpolator(CubicBezierInterpolator.DEFAULT);
            TransitionManager.beginDelayedTransition(this, transitionSet);
        }
    }

    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    public void drawBlurredRect(Canvas canvas, float y, Rect bounds, Paint scrim) {
        if (blurredBackgroundDrawer != null) {
            blurredBackgroundDrawer.drawBlurRect(canvas, y, bounds, scrim);
        } else {
            canvas.drawRect(bounds, scrim);
        }
    }

    public void setDrawBlurBackground(BlurredBackgroundDrawer drawer) {
        blurredBackground = true;
        blurredBackgroundDrawer = drawer;
        setBackground(null);
        invalidate();
    }

    private boolean doNotDrawChild;

    public boolean getCenterGlassRect(Rect out) {
        if (glassDrawable == null || glassOnlyBack || !drawGlassTitle) {
            return false;
        }
        glassDrawable.getBoundsWithPaddingInset(out);
        return out.width() > 0 && out.height() > 0;
    }

    public void setSkipDrawChild(boolean skip) {
        if (doNotDrawChild != skip) {
            doNotDrawChild = skip;
            invalidate();
        }
    }

    private float glassAlpha = 1f;
    private float glassLiquidIntensity = BlurredBackgroundDrawable.DEFAULT_LIQUID_INTENSITY;
    public void setGlassAlpha(float a) {
        a = Float.isNaN(a) || Float.isInfinite(a) ? 1f : Utilities.clamp01(a);
        if (glassAlpha != a) {
            glassAlpha = a;
            invalidate();
        }
    }

    public void setGlassLiquidIntensity(float intensity) {
        intensity = Math.max(0f, intensity);
        if (glassLiquidIntensity == intensity) {
            return;
        }
        glassLiquidIntensity = intensity;
        if (glassDrawable != null) {
            glassDrawable.setIntensity(intensity);
        }
        if (glassDrawableBack instanceof BlurredBackgroundDrawable) {
            ((BlurredBackgroundDrawable) glassDrawableBack).setIntensity(intensity);
        }
        if (glassDrawableMenu instanceof BlurredBackgroundDrawable) {
            ((BlurredBackgroundDrawable) glassDrawableMenu).setIntensity(intensity);
        }
        invalidate();
    }

    private float searchFactor;
    private float searchClosedMenuWidth = -1f;
    private float searchClosedMenuPresence;
    private boolean searchMenuGeometryUpdating;
    private final FactorAnimator animatorSearchClosedMenuWidth = new FactorAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320);
    private final FactorAnimator animatorSearchClosedMenuPresence = new FactorAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320);

    private void captureSearchMenuGeometry() {
        if (searchClosedMenuWidth >= 0f) {
            return;
        }
        searchClosedMenuWidth = Math.max(0f, animatorMenuItemsWidth.getFactor());
        searchClosedMenuPresence = animatorHasMenuItems.getFloatValue();
        searchMenuGeometryUpdating = true;
        try {
            animatorSearchClosedMenuWidth.forceFactor(searchClosedMenuWidth);
            animatorSearchClosedMenuPresence.forceFactor(searchClosedMenuPresence);
        } finally {
            searchMenuGeometryUpdating = false;
        }
    }

    private void finishSearchMenuGeometryIfSettled() {
        if (!searchMenuGeometryUpdating && searchClosedMenuWidth >= 0f && searchFactor == 0f && !isSearchFieldVisible
                && searchClosedMenuWidth == animatorMenuItemsWidth.getFactor()
                && searchClosedMenuWidth == animatorMenuItemsWidth.getToFactor()
                && searchClosedMenuWidth == animatorSearchClosedMenuWidth.getToFactor()
                && searchClosedMenuPresence == animatorHasMenuItems.getFloatValue()
                && searchClosedMenuPresence == (animatorHasMenuItems.getValue() ? 1f : 0f)
                && searchClosedMenuPresence == animatorSearchClosedMenuPresence.getToFactor()) {
            searchClosedMenuWidth = -1f;
        }
    }

    float getSearchFactor() {
        return searchFactor;
    }

    public void setSearchFactor(float factor) {
        factor = Utilities.clamp01(factor);
        if (factor > 0f && searchClosedMenuWidth < 0f) {
            captureSearchMenuGeometry();
        }
        if (searchFactor != factor) {
            searchFactor = factor;
            if (menu != null) menu.syncSearchVisibility(isSearchFieldVisible, factor);
            finishSearchMenuGeometryIfSettled();
            invalidate();
            if (chatAvatarContainer != null
                    && (chatAvatarContainer.shouldUseCompactTitleIsland()
                    || chatAvatarContainer.isScheduledHeader() || chatAvatarContainer.isFeedHeader() || glassModeIsForum)) {
                chatAvatarContainer.requestLayout();
            }
        }
    }

    public float getChatAvatarContainerWidth(ChatAvatarContainer owner) {
        return owner == chatAvatarContainer && owner != null
                ? animatorAvatarContainerWidth.getFactor() : owner != null ? owner.getVisualWidth() : 0f;
    }

    public void checkAvatarContainerWidth(boolean animated) {
        if (chatAvatarContainer == null) {
            return;
        }

        final boolean hasVisibleAvatar = chatAvatarContainer.hasVisibleAvatar();
        final boolean hasDetachedAvatar = hasVisibleAvatar
                && !chatAvatarContainer.isInlineCenteredAvatar();
        int visualWidth = chatAvatarContainer.getVisualWidth();
        if (hasDetachedAvatar) {
            visualWidth = Math.max(visualWidth, dp(192));
        }

        final int width = Math.min(getMaxChatAvatarContentWidth(), Math.max(0, visualWidth));
        if (chatAvatarContainer.hasSubtitleWidthTransition()) {
            final float progress = Utilities.clamp01(chatAvatarContainer.getSubtitleWidthTransitionProgress());
            final float start = chatAvatarContainer.getSubtitleWidthTransitionStart();
            animatorAvatarContainerWidth.forceFactor(start + (width - start) * progress);
        } else if (animated) {
            if (animatorAvatarContainerWidth.getToFactor() != width) {
                animatorAvatarContainerWidth.animateTo(width);
            }
        } else {
            animatorAvatarContainerWidth.forceFactor(width);
        }
        animatorAvatarContainerHasAvatar.setValue(hasDetachedAvatar, animated);
    }

    private final FactorAnimator animatorAvatarContainerWidth = new FactorAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private final BoolAnimator animatorAvatarContainerHasAvatar = new BoolAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);

    private final FactorAnimator animatorMenuItemsWidth = new FactorAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320);
    private final BoolAnimator animatorHasMenuItems = new BoolAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320);

    private final Rect chatAvatarOvalBounds = new Rect();

    private boolean isChatAvatarContainerReady(ChatAvatarContainer container) {
        return container != null
                && container.getParent() == this
                && container.getLayoutParams() instanceof ViewGroup.MarginLayoutParams;
    }

    private int getChatAvatarContainerLeftMargin(ChatAvatarContainer container) {
        ViewGroup.LayoutParams params = container != null ? container.getLayoutParams() : null;
        return params instanceof ViewGroup.MarginLayoutParams
                ? ((ViewGroup.MarginLayoutParams) params).leftMargin
                : 0;
    }

    private boolean calculateChatAvatarOvalBounds(Rect out) {
        return calculateChatAvatarOvalBounds(out, getWidth());
    }

    private boolean resolveFullIslandHeaderBounds(View child, int barWidth) {
        if (child != chatAvatarContainer || !isChatAvatarContainerReady(chatAvatarContainer)
                || !(chatAvatarContainer.isScheduledHeader() || chatAvatarContainer.isFeedHeader()
                    || chatAvatarContainer.isCommentHeader() && !chatAvatarContainer.isCenterChatTitleEnabled())) return false;
        if (calculateChatAvatarOvalBounds(chatAvatarOvalBounds, barWidth)) return true;
        if (!isBrowseBackHidden() || !chatAvatarContainer.isFeedHeader()) return false;
        final int left = dp(8);
        int right = barWidth - dp(8);
        if (menu != null && menu.getVisibility() != GONE) right -= menu.getMeasuredWidth();
        chatAvatarOvalBounds.set(left, 0, Math.max(left, right), 0);
        return true;
    }

    private boolean calculateChatAvatarOvalBounds(Rect out, int barWidth) {
        final boolean hostedFeed = hasHostedFeedHeader();
        if (barWidth <= 0 || glassDrawable == null && !hostedFeed) {
            out.setEmpty();
            return false;
        }
        if (!isChatAvatarContainerReady(chatAvatarContainer)) {
            if (centerTitleAndGlass && titleTextView[0] != null && titleTextView[0].getVisibility() == View.VISIBLE) {
                int titleWidth = Math.min(barWidth, (int) Math.ceil(titleTextView[0].getTextWidth())
                        + dp(TEXT_GLASS_TITLE_PADDING_DP));
                int left = (barWidth - titleWidth) / 2 + Math.round(titleTextView[0].getTranslationX());
                out.set(left, 0, left + titleWidth, 0);
            } else {
                final int left = backButtonImageView != null && backButtonImageView.getVisibility() == View.VISIBLE ? dp(52) : 0;
                final float menuWidth = getGlassMenuWidthFloat();
                final float menuPadding = hasForcedMenuWidth || hasForcedMenuMinWidth
                        ? (menuWidth > 0 ? dp(6) : 0) : dp(6) * animatorHasMenuItems.getFloatValue();
                final int right = Math.max(left + 1, Math.round(barWidth - menuWidth - menuPadding));
                out.set(left, 0, right, 0);
            }
            return true;
        }
        final int p = dp(6);
        final int s = dp(46);
        final float search = Utilities.clamp01(searchFactor);
        final float actionModeFactor = Utilities.clamp01(getActionModeFactor());
        final boolean useCompactChatTitle =
                chatAvatarContainer.shouldUseCompactTitleIsland();
        final boolean hasBackButton = backButtonImageView != null && backButtonImageView.getVisibility() == View.VISIBLE;
        final boolean useClosedMenu = searchClosedMenuWidth >= 0f
                && (chatAvatarContainer.isFeedHeader()
                || useCompactChatTitle && chatAvatarContainer.isInlineCenteredAvatar());
        final float menuWidth = useClosedMenu ? resolveGlassMenuWidth(searchClosedMenuWidth, 1f) : getGlassMenuWidthFloat();
        final float menuWidthWithPadding = menuWidth + ((hasForcedMenuWidth || hasForcedMenuMinWidth)
                ? (menuWidth > 0 ? p : 0)
                : p * (useClosedMenu ? searchClosedMenuPresence : animatorHasMenuItems.getFloatValue()));
        if (hostedFeed) {
            final int trailing = Math.min(dp(HOSTED_FEED_TITLE_TRAILING_DP), Math.max(0, (barWidth - 1) / 2));
            final int leading = Math.min(dp(HOSTED_FEED_TITLE_OUTER_INSET_DP), trailing);
            final float context = Math.max(search, actionModeFactor);
            final int contextLeft = Math.min(s + p, Math.max(0, barWidth - 1));
            final int browseLeft = LocaleController.isRTL ? trailing : leading;
            final int browseRight = barWidth - (LocaleController.isRTL ? leading : trailing);
            out.set(Math.round(lerp((float) browseLeft, contextLeft, context)), 0,
                    Math.round(lerp((float) browseRight,
                            Math.max(contextLeft + 1, lerp(barWidth - menuWidthWithPadding, barWidth, search)), context)), 0);
            return true;
        }
        final float normalRightOffset = lerp(
                menuWidthWithPadding,
                Math.max(menuWidthWithPadding, p + s),
                useCompactChatTitle ? 1f - animatorAvatarContainerHasAvatar.getFloatValue() : 0f);
        final float rightOffset = lerp(normalRightOffset, 0f, search);
        final float leftDefault = isBrowseBackHidden() ? 0f : lerp(
                hasBackButton ? (float) s + p : 0f,
                (float) s + p,
                useCompactChatTitle ? 1f - animatorAvatarContainerHasAvatar.getFloatValue() : 0f);
        final int minimumIslandWidth = Math.min(barWidth, p * 2 + 1);
        final int boundedLeftDefault = Math.round(Math.min(
                leftDefault, Math.max(0, barWidth - minimumIslandWidth)));
        final int rightDefault = Math.round(Math.max(
                boundedLeftDefault + minimumIslandWidth,
                barWidth - Math.max(0, rightOffset)));
        final float widthDefault = rightDefault - boundedLeftDefault;
        float left = boundedLeftDefault;
        float right = rightDefault;
        if (useCompactChatTitle) {
            if (chatAvatarContainer.isInlineCenteredAvatar() && useClosedMenu) {
                final int closedRight = Math.round(Math.max(
                        boundedLeftDefault + minimumIslandWidth,
                        barWidth - Math.max(0f, normalRightOffset)));
                final int closedWidth = Math.round(Math.max(minimumIslandWidth,
                        Math.min(closedRight - boundedLeftDefault,
                                Math.max(0f, animatorAvatarContainerWidth.getFactor()) + p * 2)));
                final int actionWidth = Math.round(lerp((float) closedWidth,
                        closedRight - boundedLeftDefault, actionModeFactor));
                final int closedLeft = Math.round(Math.max(boundedLeftDefault,
                        Math.min((barWidth - actionWidth) / 2f, closedRight - actionWidth)));
                out.set(Math.round(lerp((float) closedLeft, boundedLeftDefault, search)), 0,
                        Math.round(lerp((float) (closedLeft + actionWidth), barWidth, search)), 0);
                return true;
            }
            final int compactWidth = Math.round(Math.max(
                    minimumIslandWidth,
                    Math.min(widthDefault,
                            Math.max(0f, animatorAvatarContainerWidth.getFactor()) + p * 2)));
            final int width = Math.round(lerp(
                    (float) compactWidth,
                    widthDefault,
                    Math.max(search, actionModeFactor)));
            if (chatAvatarContainer.isInlineCenteredAvatar()) {
                final float desiredLeft = (barWidth - width) / 2f;
                left = Math.max(boundedLeftDefault, Math.min(desiredLeft, rightDefault - width));
            } else {
                left = (rightDefault + boundedLeftDefault - width) / 2f;
            }
            right = left + width;
        }
        out.set(Math.round(left), 0, Math.round(right), 0);
        return true;
    }

    public int getChatAvatarOvalWidth() {
        if (chatAvatarContainer == null
                || !chatAvatarContainer.isCenterChatTitleEnabled()
                || !calculateChatAvatarOvalBounds(chatAvatarOvalBounds)) {
            return 0;
        }
        return chatAvatarOvalBounds.width();
    }

    public int getForumChatAvatarContentWidth() {
        if (!glassModeIsForum
                || chatAvatarContainer == null
                || !calculateChatAvatarOvalBounds(chatAvatarOvalBounds)) {
            return 0;
        }
        return Math.max(0, chatAvatarOvalBounds.width() - dp(6) * 2);
    }

    public int getChatAvatarCompactContentWidth() {
        if (chatAvatarContainer == null || !chatAvatarContainer.isCenterChatTitleEnabled()
                || hasHostedFeedHeader()) {
            return 0;
        }
        final boolean scheduled = chatAvatarContainer.isScheduledHeader();
        if (!calculateChatAvatarOvalBounds(chatAvatarOvalBounds, getMeasuredWidth())) return 0;
        final int glassPadding = dp(6);
        final int drawableContentWidth = Math.max(
                0, chatAvatarOvalBounds.width() - glassPadding * 2);
        return scheduled ? drawableContentWidth : Math.max(0, Math.min(
                drawableContentWidth,
                Math.round(animatorAvatarContainerWidth.getFactor())));
    }

    public int getScheduledHeaderContentWidth(ChatAvatarContainer owner) {
        return owner != null && owner.isScheduledHeader() && resolveFullIslandHeaderBounds(owner, getMeasuredWidth())
                ? Math.max(0, chatAvatarOvalBounds.width() - 2 * dp(6)) : -1;
    }

    public int getMaxChatAvatarContentWidth() {
        int scheduledWidth = getScheduledHeaderContentWidth(chatAvatarContainer);
        if (scheduledWidth >= 0) return scheduledWidth;
        if (hasHostedFeedHeader()) {
            return Math.max(0, getMeasuredWidth() - 2 * dp(6));
        }
        final int reserved = isBrowseBackHidden() ? 6 + 46 + 6 : 6 + 46 + 6 + 6 + 46 + 6;
        return Math.max(0, getMeasuredWidth() - dp(reserved));
    }

    public int getChatAvatarAnimatedContentRight(ChatAvatarContainer container) {
        if (container != null && !container.isCenterChatTitleEnabled()
                && resolveFullIslandHeaderBounds(container, getMeasuredWidth())) {
            return chatAvatarOvalBounds.width() - dp(6);
        }
        if (container == null || container != chatAvatarContainer
                || container.isCenterChatTitleEnabled()
                || !calculateChatAvatarOvalBounds(chatAvatarOvalBounds, getMeasuredWidth())) {
            return -1;
        }
        final float left = container.isLaidOut() ? container.getX() : getChatAvatarContainerLeftMargin(container);
        return Math.round(chatAvatarOvalBounds.right - left) - dp(6);
    }

    public float getChatAvatarOvalCenterInContainer(ChatAvatarContainer container) {
        if (glassDrawable == null && isBrowseBackHidden() && container != null
                && container == chatAvatarContainer && container.isFeedHeader() && !container.hasHostedFeedHeader()
                && container.isCenterChatTitleEnabled()) {
            final float half = Math.min(container.getWidth(), container.getVisualWidth()) / 2f;
            final float desired = getMeasuredWidth() / 2f - container.getLeft();
            return Math.max(half, Math.min(desired, container.getWidth() - half));
        }
        if (container == null
                || container != chatAvatarContainer
                || !container.isCenterChatTitleEnabled()
                || !calculateChatAvatarOvalBounds(chatAvatarOvalBounds)) {
            return Float.NaN;
        }
        if (container.shouldUseCompactTitleIsland() && !container.isFeedHeader()) {
            final int p = dp(6);
            container.setTranslationX(chatAvatarOvalBounds.left
                    - getChatAvatarContainerLeftMargin(container)
                    - container.getLeftPadding()
                    + p + dp(3));
        }
        return chatAvatarOvalBounds.exactCenterX()
                - (container.getLeft() + container.getTranslationX());
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (callee == animatorSearchClosedMenuWidth && searchClosedMenuWidth >= 0f) {
            searchClosedMenuWidth = factor;
        } else if (callee == animatorSearchClosedMenuPresence && searchClosedMenuWidth >= 0f) {
            searchClosedMenuPresence = factor;
        }
        finishSearchMenuGeometryIfSettled();
        invalidate();
        if (callee == animatorMenuItemsWidth) {
            onAnimatedMenuWidthChanged(getPresentedMenuWidth());
        }
        final boolean compactMenuGeometryChanged =
                chatAvatarContainer != null
                && chatAvatarContainer.shouldUseCompactTitleIsland()
                && (callee == animatorMenuItemsWidth
                || callee == animatorSearchClosedMenuWidth
                || callee == animatorSearchClosedMenuPresence
                || animatorHasMenuItems.isAnimating());
        final boolean compactTitleWidthChanged =
                callee == animatorAvatarContainerWidth
                        && chatAvatarContainer != null
                        && chatAvatarContainer.shouldUseCompactTitleIsland();
        if (chatAvatarContainer != null
                && (chatAvatarContainer.isInlineCenteredAvatar()
                || compactTitleWidthChanged
                || compactMenuGeometryChanged
                || callee == animatorMenuItemsWidth
                || animatorHasMenuItems.isAnimating())) {
            chatAvatarContainer.requestLayout();
        }
    }

    protected void onAnimatedMenuWidthChanged(int width) {
    }

    private int forcedMenuWidth;
    private int forcedMenuMinWidth;
    private boolean hasForcedMenuWidth;
    private boolean hasForcedMenuMinWidth;

    public void setForcedMenuWidth(int width) {
        width = Math.max(0, width);
        hasForcedMenuWidth = true;
        if (forcedMenuWidth != width) {
            forcedMenuWidth = width;
            invalidate();
            if (chatAvatarContainer != null
                    && (glassModeIsForum
                    || chatAvatarContainer.isInlineCenteredAvatar() || chatAvatarContainer.isFeedHeader())) {
                chatAvatarContainer.requestLayout();
            }
        }
    }

    public void setForcedMenuMinWidth(int width) {
        width = Math.max(0, width);
        hasForcedMenuMinWidth = true;
        if (forcedMenuMinWidth != width) {
            forcedMenuMinWidth = width;
            invalidate();
            if (chatAvatarContainer != null && chatAvatarContainer.isFeedHeader()) {
                chatAvatarContainer.requestLayout();
            }
        }
    }

    private boolean isAnimationsAllowed;

    private int getGlassMenuWidth() {
        return Math.round(getGlassMenuWidthFloat());
    }

    private float getGlassMenuWidthFloat() {
        return resolveGlassMenuWidth(animatorMenuItemsWidth.getFactor(), 1f - Utilities.clamp01(searchFactor));
    }

    private float resolveGlassMenuWidth(float animatedWidth, float minWidthFactor) {
        final float width = hasForcedMenuWidth ? forcedMenuWidth : animatedWidth;
        return Math.max(0, hasForcedMenuMinWidth
                ? Math.max(forcedMenuMinWidth * minWidthFactor, width)
                : width);
    }

    public void checkMenuItemsWidth() {
        final int defaultMenuWidth = Math.max(0, menu != null ? (int) menu.getItemsWidth() - dp(1) - dp(1) : 0);
        final int actionMenuWidth = Math.max(0, actionMode != null ? actionMode.getItemsWidth() - dp(1) - dp(1) : 0);
        final int searchMenuWidth = dp(46);
        final int width =  (actionModeVisible ? actionMenuWidth : defaultMenuWidth);
        if (searchClosedMenuWidth >= 0f && !isSearchFieldVisible
                && (searchFactor < 1f || menu == null || !menu.hasBrowseOnlyItems())) {
            if (isAnimationsAllowed) {
                if (animatorSearchClosedMenuWidth.getToFactor() != width) {
                    animatorSearchClosedMenuWidth.animateTo(width);
                }
                if (animatorSearchClosedMenuPresence.getToFactor() != (width > 0 ? 1f : 0f)) {
                    animatorSearchClosedMenuPresence.animateTo(width > 0 ? 1f : 0f);
                }
            } else {
                animatorSearchClosedMenuWidth.forceFactor(width);
                animatorSearchClosedMenuPresence.forceFactor(width > 0 ? 1f : 0f);
            }
        }

        final boolean feedMenu = chatAvatarContainer != null && chatAvatarContainer.isFeedHeader();
        boolean animateMenu = isAnimationsAllowed && !feedMenu;
        animatorHasMenuItems.setValue(width > 0, animateMenu);
        if (animatorMenuItemsWidth.getToFactor() != width || feedMenu && animatorMenuItemsWidth.getFactor() != width) {
            if (animateMenu) {
                animatorMenuItemsWidth.animateTo(width);
            } else {
                animatorMenuItemsWidth.forceFactor(width);
            }
        }
        finishSearchMenuGeometryIfSettled();
    }

    public boolean doNotDrawGlassMenu;
    private boolean drawGlassTitle = true;

    public void setDrawGlassTitle(boolean draw) {
        if (drawGlassTitle != draw) {
            drawGlassTitle = draw;
            if (!draw) {
                chatAvatarOvalBounds.setEmpty();
                if (glassDrawable != null) {
                    glassDrawable.setAlpha(0);
                    glassDrawable.setBounds(0, 0, 0, 0);
                }
            }
            invalidate();
        }
    }

    private Path sectionsPath;

    private void drawSectionsBackground(Canvas canvas) {
        if (drawSectionsBackground) {
            final int color = Theme.multAlpha(getThemedColor(Theme.key_windowBackgroundGray), customHeaderAlpha / 255f);

            final int t = getHeight() - extraHeight;
            final int s = dp(12) + dp(16);

            if (sectionsPath == null) {
                sectionsPath = new Path();
                sectionsPath.addRect(-s, -s, s, s, Path.Direction.CW);
                sectionsPath.addCircle(0, 0, dp(16), Path.Direction.CCW);
            }

            canvas.drawRect(0, 0, getWidth(), t, Theme.fillingPaint(color));
            canvas.save();
            canvas.translate(0, t);

            canvas.save();
            canvas.clipRect(0, 0, s, dp(16));
            canvas.translate(s, dp(16));
            canvas.drawPath(sectionsPath, Theme.fillingPaint(color));
            canvas.restore();

            canvas.save();
            canvas.clipRect(getWidth() - s, 0, getWidth(), dp(16));
            canvas.translate(getWidth() - s, dp(16));
            canvas.drawPath(sectionsPath, Theme.fillingPaint(color));
            canvas.restore();

            canvas.restore();
        }

    }

    public void prepareGlassForCapture() {
        drawGlass(null);
    }

    private void fitHostedFeedTitleGlass(Rect bounds, float context) {
        if (bounds.width() <= 0) return;
        final int content = chatAvatarContainer.getHostedFeedTitleColumnWidth(bounds.width());
        final int inset = Math.min(dp(HOSTED_FEED_TITLE_OUTER_INSET_DP), LocaleController.isRTL
                ? getWidth() - bounds.right : bounds.left);
        final int start = LocaleController.isRTL ? bounds.right - content : bounds.left;
        final int left = start - inset;
        final int right = start + content + inset;
        bounds.left = Math.round(lerp(Math.max(0, left), bounds.left, context));
        bounds.right = Math.round(lerp(Math.min(getWidth(), right), bounds.right, context));
    }

    private void drawGlass(Canvas canvas) {
        final int p = dp(6);
        final int s = dp(46);
        final float search = Utilities.clamp01(searchFactor);

        final int menuWidth = getGlassMenuWidth();

        final boolean hasBackButton = backButtonImageView != null && backButtonImageView.getVisibility() == View.VISIBLE;

        final int t = getHeight() - extraHeight - (getCurrentActionBarHeight() + s) / 2 - p;
        final int b = t + s + p * 2;

        final int glassA = Math.round(255 * glassAlpha);
        final boolean useCompactChatTitle = isChatAvatarContainerReady(chatAvatarContainer)
                && chatAvatarContainer.shouldUseCompactTitleIsland();
        final boolean hostedFeed = hasHostedFeedHeader();
        final float context = Math.max(search, Utilities.clamp01(getActionModeFactor()));
        final boolean showTitleMaterial = glassDrawable != null
                && !glassOnlyBack && drawGlassTitle && !doNotDrawCenterGlass;
        final boolean drawTitleGlass = showTitleMaterial
                && calculateChatAvatarOvalBounds(chatAvatarOvalBounds);
        final boolean searchGlassHandoff = standardSearchGlassProgress && drawTitleGlass;
        if (searchGlassHandoff) {
            drawGlassMenu(canvas, menuWidth, t, b, glassA, search, true);
        }
        if (drawTitleGlass) {
            if (useCompactChatTitle && !chatAvatarContainer.isFeedHeader()) {
                chatAvatarContainer.setTranslationX(chatAvatarOvalBounds.left
                    - getChatAvatarContainerLeftMargin(chatAvatarContainer)
                    - chatAvatarContainer.getLeftPadding()
                    + p + dp(3));
                chatAvatarContainer.syncCenteredAvatarAnchor();
            } else {
                if (chatAvatarContainer != null) {
                    chatAvatarContainer.setTranslationX(0f);
                    chatAvatarContainer.syncCenteredAvatarAnchor();
                }
            }

            if (hostedFeed) fitHostedFeedTitleGlass(chatAvatarOvalBounds, context);
            glassDrawable.setBounds(
                    chatAvatarOvalBounds.left, t, chatAvatarOvalBounds.right, b);
            glassDrawable.setAlpha(glassA);
            if (canvas != null) glassDrawable.draw(canvas);
        } else if (glassDrawable != null) {
            chatAvatarOvalBounds.setEmpty();
            glassDrawable.setAlpha(0);
            glassDrawable.setBounds(0, 0, 0, 0);
        }
        if (glassDrawableBack != null && hasBackButton) {
            glassDrawableBack.setBounds(0, t, s + p * 2, b);
            glassDrawableBack.setAlpha(glassA);
            if (canvas != null) glassDrawableBack.draw(canvas);
        } else if (glassDrawableBack != null) {
            glassDrawableBack.setAlpha(0);
            glassDrawableBack.setBounds(0, 0, 0, 0);
        }
        if (!searchGlassHandoff) {
            drawGlassMenu(canvas, menuWidth, t, b, glassA, search, false);
        }
    }

    protected float getNormalMenuGlassPresence(float layoutPresence) {
        return -1f;
    }

    private void drawGlassMenu(Canvas canvas, int menuWidth, int t, int b, int glassA, float search, boolean coveredByTitle) {
        if (glassDrawableMenu == null) return;
        final boolean useClosedBrowseMenu = searchClosedMenuWidth >= 0f && !actionModeVisible
                && getActionModeFactor() == 0f && menu != null && menu.hasBrowseOnlyItems();
        if (useClosedBrowseMenu) {
            menuWidth = Math.round(resolveGlassMenuWidth(searchClosedMenuWidth, 1f));
        }
        final float normalPresence = !coveredByTitle && !hasForcedMenuWidth && !hasForcedMenuMinWidth && search == 0f
                && !isSearchFieldVisible && !actionModeVisible && getActionModeFactor() == 0f
                ? getNormalMenuGlassPresence(animatorHasMenuItems.getFloatValue()) : -1f;
        if ((menuWidth > 0 || normalPresence > 0f) && normalPresence != 0f
                && !glassOnlyBack && !doNotDrawGlassMenu && !isMenuPillInOverlay()) {
            final int p = dp(6);
            final int s = dp(46);
            final boolean feedMenu = hasHostedFeedHeader() && (useClosedBrowseMenu
                    || isBrowseBackHidden() && search == 0f && getActionModeFactor() == 0f);
            final int width = feedMenu ? s : Math.max(s, menuWidth);
            if (feedMenu && LocaleController.isRTL) {
                glassDrawableMenu.setBounds(0, t, width + p * 2, b);
            } else {
                glassDrawableMenu.setBounds(getWidth() - width - p * 2, t, getWidth(), b);
            }
            final float animatedPresence = animatorHasMenuItems.getFloatValue();
            final float menuPresence;
            if (normalPresence >= 0f) {
                menuPresence = normalPresence;
            } else if (useClosedBrowseMenu) {
                menuPresence = searchClosedMenuPresence;
            } else {
                menuPresence = coveredByTitle && searchClosedMenuWidth >= 0f
                        ? Math.max(searchClosedMenuPresence, animatedPresence) : animatedPresence;
            }
            final int menuGlassA = hasForcedMenuWidth ? 255 : (int) (255 * menuPresence);
            glassDrawableMenu.setShadowAlpha(coveredByTitle ? 1f - search : 1f);
            glassDrawableMenu.setAlpha((int) (glassA * menuGlassA / 255f
                    * (coveredByTitle ? (search < 1f ? 1f : 0f) : 1f - search)));
            if (canvas != null) glassDrawableMenu.draw(canvas);
        } else {
            glassDrawableMenu.setAlpha(0);
            glassDrawableMenu.setBounds(0, 0, 0, 0);
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        drawSectionsBackground(canvas);
        drawGlass(canvas);
        if (blurredBackground && actionBarColor != Color.TRANSPARENT) {
            rectTmp.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
            blurScrimPaint.setColor(actionBarColor);
            drawBlurredRect(canvas, getY(), rectTmp, blurScrimPaint);
            if (adaptiveBackground && blurredBackgroundDrawer != null) {
                final int alpha = blurScrimPaint.getAlpha();
                blurScrimPaint.setAlpha(Math.round(alpha * adaptive_backgroundFactor()));
                canvas.drawRect(rectTmp, blurScrimPaint);
                blurScrimPaint.setAlpha(alpha);
            }
        }

        isAnimationsAllowed = true;
        if (!doNotDrawChild) {
            super.dispatchDraw(canvas);
        }
    }

    private int customHeaderAlpha = 255;

    public void setGlassCenterAlpha(int alpha) {
        if (customHeaderAlpha != alpha) {
            customHeaderAlpha = alpha;
            invalidate();
        }

        if (glassDrawable != null && glassDrawable.getAlpha() != alpha) {
            glassDrawable.setAlpha(alpha);
            invalidate();
        }
    }

    public void setForceSkipTouches(boolean forceSkipTouches) {
        this.forceSkipTouches = forceSkipTouches;
    }

    public void setDrawBackButton(boolean b) {
        this.drawBackButton = b;
        if (backButtonImageView != null) {
            backButtonImageView.invalidate();
        }
    }

    public void setUseContainerForTitles() {
        this.useContainerForTitles = true;
        if (titlesContainer == null) {
            titlesContainer = new FrameLayout(getContext()) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
                }

                @Override
                protected void onLayout(boolean changed, int left, int top, int right, int bottom) {

                }
            };
            addView(titlesContainer);
        }
    }

    public FrameLayout getTitlesContainer() {
        return titlesContainer;
    }

    @Override
    public void updateColors() {
        adaptive_updateColor();
        if (glassDrawable != null) {
            glassDrawable.updateColors();
        }
        if (glassDrawableMenu != null) {
            glassDrawableMenu.updateColors();
        }
        if (glassDrawableBack != null) {
            glassDrawableBack.updateColors();
        }
        if (additionalSubTitleOverlayContainer != null) {
            additionalSubTitleOverlayContainer.updateColors();
        }
        if (openMenuOverlay != null) openMenuOverlay.invalidate();
        invalidate();
    }
    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(adaptive_lowerColorKey);
        colors.add(adaptive_topColorKey);
    }

    private ActionBarAnimatedSubtitleOverlayContainer additionalSubTitleOverlayContainer;
    public FrameLayout createAdditionalSubTitleOverlayContainer() {
        if (additionalSubTitleOverlayContainer == null) {
            additionalSubTitleOverlayContainer = new ActionBarAnimatedSubtitleOverlayContainer(getContext(), resourcesProvider, ellipsizeSpanAnimator) {
                @Override
                public void onItemChanged(ReplaceAnimator<?> animator) {
                    super.onItemChanged(animator);
                    final float overlayVisibility = getTotalVisibility();
                    if (titlesContainer != null) {
                        titlesContainer.setTranslationY(overlayVisibility * dp(-11));
                    }
                }
            };
            additionalSubTitleOverlayContainer.setClipChildren(false);
            addView(additionalSubTitleOverlayContainer);
        }
        return additionalSubTitleOverlayContainer;
    }
    public FrameLayout getAdditionalSubTitleOverlayContainer() {
        return additionalSubTitleOverlayContainer;
    }

    private boolean adaptiveBackground, adaptiveBackgroundHideTitle;
    private boolean adaptiveBackgroundStatic;
    private float adaptive_backgroundFactor() {
        return adaptiveBackgroundStatic ? 1.0f : onTopAnimated;
    }
    private int adaptive_topColorKey;
    private int adaptive_lowerColorKey;
    private boolean onTop = true;
    private float onTopAnimated = 1.0f;
    private ValueAnimator adaptive_animator;
    public void setAdaptiveBackground(RecyclerView list) {
        setAdaptiveBackground(list, false, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault);
    }
    public void setAdaptiveBackground(RecyclerView list, boolean hideTitle) {
        setAdaptiveBackground(list, hideTitle, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault);
    }
    private void setAdaptiveBackground(RecyclerView list, boolean hideTitle, final int topColorKey, final int lowerColorKey) {
        this.adaptive_topColorKey = topColorKey;
        this.adaptive_lowerColorKey = lowerColorKey;
        this.adaptiveBackgroundStatic = AndroidUtilities.isTablet();
        final Runnable checkScroll = () -> {
            final boolean onTop = !list.canScrollVertically(-1);
            if (ActionBar.this.onTop == onTop) return;
            if (adaptive_animator != null)
                adaptive_animator.cancel();
            adaptive_animator = ValueAnimator.ofFloat(onTopAnimated, (ActionBar.this.onTop = onTop) ? 1.0f : 0.0f);
            adaptive_animator.addUpdateListener(anm -> {
                onTopAnimated = (float) anm.getAnimatedValue();
                adaptive_updateColor();
            });
            adaptive_animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    onTopAnimated = onTop ? 1.0f : 0.0f;
                    adaptive_updateColor();
                }
            });
            adaptive_animator.setDuration(320);
            adaptive_animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            adaptive_animator.start();
        };
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                checkScroll.run();
            }
        });
        this.adaptiveBackgroundHideTitle = hideTitle;
        if (this.adaptiveBackground) {
            checkScroll.run();
        } else {
            this.adaptiveBackground = true;
            this.onTopAnimated = (this.onTop = !list.canScrollVertically(-1)) ? 1 : 0;
            adaptive_updateColor();
        }
    }

    public void setAdaptiveBackground(SectionsScrollView list) {
        setAdaptiveBackground(list, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault);
    }
    private void setAdaptiveBackground(SectionsScrollView list, final int topColorKey, final int lowerColorKey) {
        this.adaptive_topColorKey = topColorKey;
        this.adaptive_lowerColorKey = lowerColorKey;
        this.adaptiveBackgroundStatic = AndroidUtilities.isTablet();
        adaptive_updateColor();
        final Runnable checkScroll = () -> {
            final boolean onTop = !list.canScrollVertically(-1);
            if (ActionBar.this.onTop == onTop) return;
            if (adaptive_animator != null)
                adaptive_animator.cancel();
            adaptive_animator = ValueAnimator.ofFloat(onTopAnimated, (ActionBar.this.onTop = onTop) ? 1.0f : 0.0f);
            adaptive_animator.addUpdateListener(anm -> {
                onTopAnimated = (float) anm.getAnimatedValue();
                adaptive_updateColor();
            });
            adaptive_animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    onTopAnimated = onTop ? 1.0f : 0.0f;
                    adaptive_updateColor();
                }
            });
            adaptive_animator.setDuration(320);
            adaptive_animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            adaptive_animator.start();
        };
        list.onScroll(checkScroll);
        if (this.adaptiveBackground) {
            checkScroll.run();
        } else {
            this.adaptiveBackground = true;
            this.onTopAnimated = (this.onTop = !list.canScrollVertically(-1)) ? 1 : 0;
            adaptive_updateColor();
        }
    }
    private void adaptive_updateColor() {
        if (!adaptiveBackground) return;
        if (adaptiveBackgroundHideTitle) {
            if (titlesContainer != null) {
                titlesContainer.setAlpha(1.0f - onTopAnimated);
            } else if (titleTextView[0] != null) {
                titleTextView[0].setAlpha(1.0f - onTopAnimated);
            }
        }

        final float factor = adaptive_backgroundFactor();
        int lowerColor = adaptive_lowerColorKey == -1 ? 0 : Theme.getColor(adaptive_lowerColorKey, resourcesProvider);
        int topColor = adaptive_topColorKey == -1 ? 0 : Theme.getColor(adaptive_topColorKey, resourcesProvider);

        if (topColor == 0) {
            topColor = ColorUtils.setAlphaComponent(lowerColor, 0);
        }
        if (lowerColor == 0) {
            lowerColor = ColorUtils.setAlphaComponent(topColor, 0);
        }

        setBackgroundColor(ColorUtils.blendARGB(lowerColor, topColor, factor));
        setShadowAlpha((int) ((1.0f - factor) * 0xFF));
        if (blurredBackground) {
            invalidate();
        }
    }

    private CounterView countLayout;

    public class UnreadImageView extends ImageView {
        private int unreadCount = 0;

        public UnreadImageView(Context context) {
            super(context);
        }

        public void createUnreadView(int count) {
            if (countLayout != null) {
                return;
            }
            countLayout = new CounterView(getContext(), resourcesProvider) {
                @Override
                public void invalidate() {
                    super.invalidate();
                }
            };
            countLayout.counterDrawable.updateVisibility = !isBrowseBackHidden();
            countLayout.setReverse(true);
            countLayout.setGravity(Gravity.LEFT);

            addView(countLayout, LayoutHelper.createFrame(54, 54, Gravity.LEFT | Gravity.TOP));
            countLayout.setClickable(false);
            countLayout.setFocusable(false);
            countLayout.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

            setUnread(count);
        }

        public void checkUnreadView(int count) {
            if (!app.nimarkogram.messenger.AppConfig.unreadBadgeOnBackButton) {
                if (countLayout != null) {
                    countLayout.setVisibility(GONE);
                    countLayout.setCount(0, false);
                    unreadCount = 0;
                }
                return;
            }
            if (countLayout == null) {
                createUnreadView(count);
            } else {
                setUnread(count);
            }
        }

        public void setUnread(int count) {
            count = Math.max(0, count);
            countLayout.setVisibility(count > 0 && !isBrowseBackHidden() ? VISIBLE : GONE);
            if (count != unreadCount) {
                unreadCount = count;
                countLayout.setCount(count, true);
            }
        }
    }

    public void onDrawCrossfadeBackground(Canvas canvas) {
        if (blurredBackground && actionBarColor != Color.TRANSPARENT) {
            rectTmp.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
            blurScrimPaint.setColor(actionBarColor);
            drawBlurredRect(canvas, getY(), rectTmp, blurScrimPaint);
        } else {
            Drawable drawable = getBackground();
            if (drawable != null) {
                drawable.setBounds(0, 0, getWidth(), getHeight());
                drawable.draw(canvas);
            }
        }
    }

    public int getItemsColor() {
        return itemsColor;
    }
}
