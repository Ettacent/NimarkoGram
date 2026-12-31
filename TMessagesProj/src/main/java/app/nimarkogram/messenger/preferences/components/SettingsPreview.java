/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import org.telegram.tlgen.*;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.SnowflakesEffect;
import org.telegram.ui.Stories.recorder.PreviewView;
import app.nimarkogram.messenger.AppConfig;
import android.graphics.Canvas;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.ui.Components.MessagePreviewCrossfade;

import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

abstract class SettingsPreview extends ThemePreviewMessagesCell implements Theme.Colorable {

    private final NotificationCenter.NotificationCenterDelegate wallpaperListener = (event, account, args) -> {
        if (isAttachedToWindow()) {
            updateWallpaper(true);
            invalidate();
        }
    };
    private boolean drawingSnow;
    private boolean compactMode = SharedConfig.compactMode;
    private final Rect visible = new Rect();
    private final AnimatedFloat snowOpacity = new AnimatedFloat(this, 0, 240, CubicBezierInterpolator.EASE_BOTH);
    private SnowflakesEffect snow;
    private TLGen_WallPaper currentOverride;
    private Drawable dialogBackground;
    private boolean overrideDark;
    private boolean dark = Theme.isCurrentThemeDark();

    protected final MessagePreviewCrossfade fade = new MessagePreviewCrossfade(this, this::onFrame);
    private boolean animateReactionBounds;
    private int startHeight;
    private int targetHeight;
    private int wallpaperHeight;
    private int measuredWidth;

    SettingsPreview(Context context, BaseFragment owner, INavigationLayout layout, ChatMessageCell... rows) {
        super(context, layout, owner == null ? null : owner.getResourceProvider(), rows);
        setPadding(dp(6), dp(12), dp(6), dp(12));
        fragment = owner;
    }

    private TLGen_WallPaper sourceWallpaper() {
        if (SharedConfig.compactMode || fragment == null || fragment.getCurrentAccount() != UserConfig.selectedAccount
                || !(fragment.getResourceProvider() instanceof ChatActivity.ThemeDelegate context)) return null;
        TLGen_WallPaper wallpaper = context.getCurrentWallpaper();
        return wallpaper != null && (wallpaper.creator || AppConfig.customWallpapers) ? wallpaper : null;
    }

    protected final void updateWallpaper(boolean animate) {
        TLGen_WallPaper wallpaper = sourceWallpaper();
        boolean night = Theme.isCurrentThemeDark();
        if (currentOverride == wallpaper && (wallpaper == null || overrideDark == night)) return;
        currentOverride = wallpaper;
        overrideDark = night;
        customAnimation = animate && canTransition();
        dialogBackground = wallpaper == null ? null : PreviewView.getBackgroundDrawable(
                dialogBackground, fragment.getCurrentAccount(), wallpaper, night);
        setOverrideBackground(dialogBackground);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!isAttachedToWindow() || !isShown() || getWindowVisibility() != VISIBLE
                || fragment != null && fragment.isPaused() || !getLocalVisibleRect(visible)) return;
        drawingSnow = true;
        try {
            snow = drawPreviewSnow(this, canvas, snow, snowOpacity, false);
        } finally {
            drawingSnow = false;
        }
    }

    static SnowflakesEffect drawPreviewSnow(android.view.View view, Canvas canvas, SnowflakesEffect effect,
                                            AnimatedFloat opacity, boolean header) {
        if (!MessageMenuTelegramPlus.shouldAnimate()) {
            opacity.force(false);
            return null;
        }
        boolean forced = header ? AppConfig.drawSnowInActionBar : AppConfig.drawSnowInChat;
        boolean enabled = forced || (!header || !org.telegram.messenger.LocaleController.isRTL)
                && Theme.canStartHolidayAnimation() && LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND);
        float alpha = opacity.set(enabled);
        if (!enabled && alpha <= 0f) return null;
        if (effect == null) {
            effect = new SnowflakesEffect(header ? 0 : 1);
            if (!header) effect.setForcedColor(0xFFFFFFFF);
        }
        effect.bypassLiteMode = forced || !enabled;
        effect.drawPreview(view, canvas, alpha);
        return effect;
    }

    @Override public void invalidate() {
        if (drawingSnow) invalidateWallpaperFrame();
        else super.invalidate();
    }

    @Override protected int wallpaperReferenceHeight() {
        if (!animateReactionBounds) return super.wallpaperReferenceHeight();
        if (wallpaperHeight == 0) wallpaperHeight = getMeasuredHeight();
        return wallpaperHeight;
    }

    protected final void enableReactionTransitions() {
        animateReactionBounds = true;
        setClipChildren(false);
    }

    protected final boolean canTransition() {
        return isAttachedToWindow() && isShown() && getWidth() > 0 && getHeight() > 0 && getWindowVisibility() == VISIBLE
                && (fragment == null || !fragment.isPaused()) && getLocalVisibleRect(visible)
                && !org.telegram.ui.ActionBar.Theme.isAnimatingColor() && MessageMenuTelegramPlus.shouldAnimate();
    }

    protected final boolean transitioning() {
        return fade.isRunning();
    }

    protected final void prepareTransition() {
        if (!canTransition()
                || (long) getWidth() * getHeight() > 2_000_000L) {
            finishTransition();
            return;
        }
        startHeight = getHeight();
        fade.capture(this::drawContents, false);
    }

    protected final void startTransition() {
        fade.start();
        requestLayout();
        invalidate();
    }

    protected final void startLiveTransition() {
        startHeight = getHeight();
        fade.startLive();
        requestLayout();
        invalidate();
    }

    protected final void finishTransition() {
        startHeight = 0;
        fade.finish();
    }

    private void onFrame() {
        if (startHeight != 0 && targetHeight != startHeight) requestLayout();
    }

    private static int heightOffset(android.view.View child) {
        return child instanceof PreviewMessageCell row && row.getVisibility() != GONE
                ? Math.round(row.reactionHeightOffset()) : 0;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        if (measuredWidth != width) {
            wallpaperHeight = 0;
            measuredWidth = width;
            if (fade.isRunning()) finishTransition();
        }
        super.onMeasure(widthSpec, heightSpec);
        targetHeight = getMeasuredHeight();
        if (animateReactionBounds) {
            int offset = 0;
            for (ChatMessageCell child : getCells()) offset += heightOffset(child);
            if (offset != 0) {
                targetHeight = resolveSize(targetHeight + offset, heightSpec);
                setMeasuredDimension(getMeasuredWidth(), targetHeight);
            }
        }
        if (fade.isRunning() && startHeight > 0 && targetHeight != startHeight) {
            int h = Math.round(startHeight + (targetHeight - startHeight) * fade.getProgress());
            setMeasuredDimension(getMeasuredWidth(), resolveSize(h, heightSpec));
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (!animateReactionBounds) return;
        int offset = 0;
        for (int i = 0; i < getChildCount(); i++) {
            android.view.View child = getChildAt(i);
            if (offset != 0) child.offsetTopAndBottom(offset);
            offset += heightOffset(child);
        }
    }

    void onBubbleFrame() {
        if (animateReactionBounds && !isLayoutRequested()) requestLayout();
    }

    protected void drawContents(Canvas canvas) {
        super.dispatchDraw(canvas);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (fade.isRunning()) fade.draw(canvas, this::drawContents);
        else drawContents(canvas);
    }

    @Override public void updateColors() {
        boolean night = Theme.isCurrentThemeDark();
        boolean changedLayout = compactMode != SharedConfig.compactMode;
        if (dark != night || changedLayout) {
            compactMode = SharedConfig.compactMode;
            updateWallpaper(false);
            dark = night;
            finishTransition();
            for (ChatMessageCell cell : getCells()) {
                PreviewMessageCell local = (PreviewMessageCell) cell;
                local.finishChange();
                if (local.getMessageObject() != null && (changedLayout || local.getMessageObject().customName != null)) local.refresh();
            }
        }
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getGlobalInstance().addWeakObserver(wallpaperListener, NotificationCenter.didSetNewWallpapper);
        updateWallpaper(false);
        updateColors();
    }

    @Override
    protected void onDetachedFromWindow() {
        NotificationCenter.getGlobalInstance().removeObserver(wallpaperListener, NotificationCenter.didSetNewWallpapper);
        snow = null;
        snowOpacity.force(false);
        finishTransition();
        super.onDetachedFromWindow();
    }
}
