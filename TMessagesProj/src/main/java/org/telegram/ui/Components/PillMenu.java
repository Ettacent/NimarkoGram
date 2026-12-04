/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.MenuOverlayHost;
import org.telegram.ui.ActionBar.SimpleActionBarMenuOverlay;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.utils.glass.source.GlassSourceCrossfade;

public class PillMenu implements MenuOverlayHost {

    private final Context context;
    private final View menuView;
    private final ChannelMembershipMenu.PillGlass pill;
    private final SimpleActionBarMenuOverlay overlay;
    private final BlurredBackgroundDrawableViewFactory glassFactory;
    @Nullable
    private final GlassSourceCrossfade glassSource;
    private final BlurredBackgroundColorProvider menuColors;
    private final BlurredBackgroundColorProvider pillColors;
    private final Theme.ResourcesProvider resourcesProvider;
    private final ActionBarPopupWindow.ActionBarPopupWindowLayout layout;

    private boolean shown, fromBelow = true, wasOpen;
    private int extraBelow;

    @Override
    public int getMenuExtraBelow() {
        return extraBelow;
    }
    private int bottomLimitInWindow = -1, rowsHeight, maxHeight;

    public PillMenu setMaxHeight(int dp) {
        maxHeight = dp(dp);
        return this;
    }

    @Override
    public int getMenuMaxHeight() {
        return maxHeight;
    }

    public PillMenu setBottomLimit(int windowY) {
        bottomLimitInWindow = windowY;
        return this;
    }
    private Runnable pendingAction, onClosed;
    private Object openToken;
    private SimpleActionBarMenuOverlay.MenuSession menuSession;

    public PillMenu(Context context, View menuView, ChannelMembershipMenu.PillGlass pill, SimpleActionBarMenuOverlay overlay,
                    BlurredBackgroundDrawableViewFactory glassFactory, @Nullable GlassSourceCrossfade glassSource,
                    BlurredBackgroundColorProvider menuColors, BlurredBackgroundColorProvider pillColors,
                    Theme.ResourcesProvider resourcesProvider) {
        this.context = context;
        this.menuView = menuView;
        this.pill = pill;
        this.overlay = overlay;
        this.glassFactory = glassFactory;
        this.glassSource = glassSource;
        this.menuColors = menuColors;
        this.pillColors = pillColors;
        this.resourcesProvider = resourcesProvider;
        layout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, org.telegram.messenger.R.drawable.popup_fixed_alert2, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
    }

    public PillMenu openPage(java.util.List<View> rows, java.util.List<Runnable> actions, int heightDp) {
        final ActionBarPopupWindow.ActionBarPopupWindowLayout page = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, org.telegram.messenger.R.drawable.popup_fixed_alert2, resourcesProvider);
        final org.telegram.ui.ActionBar.ActionBarMenuSubItem back = ActionBarMenuItem.addItem(page, org.telegram.messenger.R.drawable.msg_arrow_back,
            org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Back), false, resourcesProvider);
        back.setOnClickListener(v -> layout.getSwipeBack().closeForeground());
        page.addView(new ActionBarPopupWindow.GapView(context, resourcesProvider), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
        for (int i = 0; i < rows.size(); i++) {
            final View row = rows.get(i);
            final Runnable action = actions.get(i);
            row.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider), .12f), Theme.RIPPLE_MASK_ALL));
            row.setMinimumWidth(dp(220));
            row.setOnClickListener(v -> choose(action));
            page.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, heightDp));
        }
        layout.getSwipeBack().openForeground(layout.addViewToSwipeBack(page));
        return this;
    }

    public PillMenu addRow(View row, int heightDp, Runnable action) {
        row.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider), .12f), Theme.RIPPLE_MASK_ALL));
        row.setMinimumWidth(dp(220));
        row.setOnClickListener(v -> choose(action));
        layout.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, heightDp));
        rowsHeight += dp(heightDp);
        return this;
    }

    private org.telegram.messenger.Utilities.Callback<Float> onProgress;

    public PillMenu setOnProgress(org.telegram.messenger.Utilities.Callback<Float> onProgress) {
        this.onProgress = onProgress;
        return this;
    }

    public PillMenu setOnClosed(Runnable onClosed) {
        this.onClosed = onClosed;
        return this;
    }

    public void show() {
        if (openToken != null) return;
        final RectF r = new RectF();
        pill.getGlassRect(r);
        final View owner = pill.getGlassOwner();
        final int[] loc = new int[2];
        owner.getLocationInWindow(loc);
        final android.graphics.Rect visible = new android.graphics.Rect();
        owner.getWindowVisibleDisplayFrame(visible);
        float need = rowsHeight + dp(24);
        if (maxHeight > 0) need = Math.min(need, maxHeight);
        final int bottom = bottomLimitInWindow > 0 ? Math.min(visible.bottom, bottomLimitInWindow) : visible.bottom;
        final float below = bottom - (loc[1] + r.bottom), above = (loc[1] + r.top) - visible.top;
        fromBelow = !(below >= need || below > above);
        extraBelow = fromBelow && above < need ? (int) Math.max(0, Math.min(below - dp(8), need - above)) : 0;
        pendingAction = null;
        final Object token = new Object();
        openToken = token;
        final SimpleActionBarMenuOverlay.MenuSession session = overlay.openOwned(this, layout,
                () -> completeShow(token), () -> openToken == token);
        if (openToken == token) menuSession = session;
        else session.close(false);
    }

    public boolean isShowing() {
        return menuSession != null && menuSession.isShown();
    }

    public void dismiss() {
        pendingAction = null;
        if (menuSession != null) menuSession.close(true);
        else if (openToken != null) completeShow(openToken);
    }

    private void choose(Runnable action) {
        final SimpleActionBarMenuOverlay.MenuSession session = menuSession;
        if (session == null || !session.isOpenForInteraction()) return;
        pendingAction = action;
        session.close(true);
    }

    private void completeShow(Object token) {
        if (openToken != token) return;
        openToken = null;
        menuSession = null;
        wasOpen = false;
        final Runnable action = pendingAction;
        final Runnable listener = onClosed;
        pendingAction = null;
        try {
            if (action != null) action.run();
        } finally {
            if (listener != null) listener.run();
        }
    }


    @Nullable
    @Override
    public BlurredBackgroundDrawable createMenuGlass(View owner) {
        return glassFactory.create(owner).setColorProvider(menuColors).setRadius(dp(22)).setPadding(dp(6));
    }

    @Nullable
    @Override
    public BlurredBackgroundColorProvider getMenuGlassColorProvider() {
        return menuColors;
    }

    @Override
    public int getButtonsGlassBackgroundColor() {
        return pillColors.getBackgroundColor();
    }

    @Nullable
    @Override
    public BlurredBackgroundColorProvider getButtonsGlassColorProvider() {
        return pillColors;
    }

    @Override
    public boolean hasMenuGlassStroke() {
        return true;
    }

    @Override
    public void setMenuGlassFrostedProgress(float progress) {
        if (glassSource != null) glassSource.setProgress(progress);
        if (onProgress != null) onProgress.run(progress);
        if (progress > .9f) wasOpen = true;
        if (wasOpen && progress < .06f && !overlay.isOpened() && shown) {
            wasOpen = false;
            final SimpleActionBarMenuOverlay.MenuSession closing = menuSession;
            if (closing != null) overlay.post(() -> {
                if (menuSession == closing) closing.close(false);
            });
        }
    }

    @Override
    public boolean getMenuItemGlassRect(@Nullable ActionBarMenuItem item, RectF out) {
        pill.getGlassRect(out);
        if (fromBelow) out.bottom += dp(6); else out.top -= dp(6);
        return true;
    }

    @Override
    public View getMenuView() {
        return menuView;
    }

    @Override
    public void setMenuOverlay(@Nullable SimpleActionBarMenuOverlay overlay, @Nullable ActionBarMenuItem item) {
        shown = overlay != null;
        pill.setGlassHidden(shown);
    }

    @Nullable
    @Override
    public SimpleActionBarMenuOverlay getOpenMenuOverlay() {
        return shown ? overlay : null;
    }

    @Nullable
    @Override
    public Theme.ResourcesProvider getMenuResourcesProvider() {
        return resourcesProvider;
    }

    @NonNull
    @Override
    public View getMenuHostView() {
        return pill.getGlassOwner();
    }

    @Override
    public boolean isMenuFromPillBelow() {
        return fromBelow;
    }

    @Override
    public int getMenuDimAlpha() {
        return 0x33;
    }

    @Override
    public boolean isMenuCentered() {
        return true;
    }
}
