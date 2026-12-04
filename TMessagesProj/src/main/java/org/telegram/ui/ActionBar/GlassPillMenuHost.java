/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.ActionBar;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

public class GlassPillMenuHost implements MenuOverlayHost {
    private final BaseFragmentSimpleGlass glass;
    private final BlurredBackgroundColorProvider colors;
    private final Theme.ResourcesProvider resourcesProvider;
    private final int glassPadding;

    private FrameLayout pill;
    private View content;
    private SimpleActionBarMenuOverlay overlay;
    private boolean centered;
    private boolean shown;
    private float originalAlpha = 1f;

    public GlassPillMenuHost(BaseFragmentSimpleGlass glass, BlurredBackgroundColorProvider colors, Theme.ResourcesProvider resourcesProvider, int glassPadding) {
        this.glass = glass;
        this.colors = colors;
        this.resourcesProvider = resourcesProvider;
        this.glassPadding = glassPadding;
    }

    public boolean show(FrameLayout pill, View content, boolean centered, @Nullable SimpleActionBarMenuOverlay overlay, ItemOptions options) {
        if (overlay == null || overlay.isOpened() || !pill.isAttachedToWindow() || pill.getWidth() <= 0
                || !(options.getLayout() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout)) {
            return false;
        }
        set(pill, content, centered, overlay);
        options.setOnDismiss(() -> overlay.close(true));
        overlay.open(this, (ActionBarPopupWindow.ActionBarPopupWindowLayout) options.getLayout());
        return true;
    }

    private void set(FrameLayout pill, View content, boolean centered, SimpleActionBarMenuOverlay overlay) {
        if (shown && this.pill != null && this.pill != pill) {
            this.pill.setAlpha(originalAlpha);
        }
        this.pill = pill;
        this.content = content;
        this.centered = centered;
        this.overlay = overlay;
    }

    @Nullable
    @Override
    public BlurredBackgroundDrawable createMenuGlass(View owner) {
        return glass.menuFactory.create(owner).setColorProvider(colors).setRadius(dp(23)).setPadding(dp(6));
    }

    @Nullable
    @Override
    public BlurredBackgroundColorProvider getMenuGlassColorProvider() {
        return colors;
    }

    @Override
    public int getButtonsGlassBackgroundColor() {
        return colors.getBackgroundColor();
    }

    @Nullable
    @Override
    public BlurredBackgroundColorProvider getButtonsGlassColorProvider() {
        return colors;
    }

    @Override
    public boolean hasMenuGlassStroke() {
        return true;
    }

    @Override
    public void setMenuGlassFrostedProgress(float progress) {
        if (glass.menuGlassSource != null) {
            glass.menuGlassSource.setProgress(progress);
        }
    }

    @Override
    public boolean getMenuItemGlassRect(@Nullable ActionBarMenuItem item, RectF out) {
        out.set(glassPadding, glassPadding, pill.getWidth() - glassPadding, pill.getHeight() - glassPadding);
        return true;
    }

    @Override
    public View getMenuView() {
        return content;
    }

    @Override
    public void setMenuOverlay(@Nullable SimpleActionBarMenuOverlay overlay, @Nullable ActionBarMenuItem item) {
        if (overlay != null && !shown) originalAlpha = pill.getAlpha();
        shown = overlay != null;
        pill.setAlpha(shown ? 0f : originalAlpha);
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
        return pill;
    }

    @Override
    public boolean isMenuCentered() {
        return centered;
    }

    @Override
    public boolean isMenuContentFadeByShape() {
        return true;
    }

    @Override
    public int getMenuRise() {
        return dp(8);
    }
}
