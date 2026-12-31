/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.ActionBar;

import static org.telegram.messenger.AndroidUtilities.dp;

import org.telegram.messenger.AndroidUtilities;

import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

public class SimpleButtonMenuHost implements MenuOverlayHost {
    private final SimpleActionBarMenuOverlay overlay;
    private final BaseFragmentSimpleGlass glass;
    private final Theme.ResourcesProvider resourcesProvider;
    private final BlurredBackgroundColorProvider colors;

    private View button;
    private boolean shown;
    private float buttonAlpha = 1f;

    public SimpleButtonMenuHost(SimpleActionBarMenuOverlay overlay, BaseFragmentSimpleGlass glass, Theme.ResourcesProvider resourcesProvider) {
        this.overlay = overlay;
        this.glass = glass;
        this.resourcesProvider = resourcesProvider;
        colors = BlurredBackgroundProviderImpl.simpleActionBar(resourcesProvider);
    }

    public void setButton(View button) {
        if (!shown) {
            this.button = button;
        }
    }

    private boolean menuDown;
    @Nullable
    private RectF startRect;
    private int shiftX, shiftY;

    public void setMenuShift(int x, int y) {
        if (!shown) {
            shiftX = x;
            shiftY = y;
        }
    }

    @Override
    public int getMenuShiftX() {
        return shiftX;
    }

    @Override
    public int getMenuShiftY() {
        return shiftY;
    }

    public void setStartRect(@Nullable RectF rect) {
        if (!shown) {
            startRect = rect;
        }
    }

    public void setMenuDown(boolean down) {
        if (!shown) {
            this.menuDown = down;
        }
    }

    public boolean isShown() {
        return overlay.isShown(this);
    }

    @Nullable
    @Override
    public BlurredBackgroundDrawable createMenuGlass(View owner) {
        return glass.menuFactory.create(owner).setColorProvider(colors).setRadius(dp(21)).setPadding(dp(6));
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
        if (startRect != null) {
            out.set(startRect);
        } else {
            out.set(0, 0, button.getWidth(), button.getHeight());
        }
        return true;
    }

    @Override
    public View getMenuView() {
        return button;
    }

    @Override
    public void setMenuOverlay(@Nullable SimpleActionBarMenuOverlay overlay, @Nullable ActionBarMenuItem item) {
        final boolean shown = overlay != null;
        if (this.shown == shown) {
            return;
        }
        this.shown = shown;
        onShown(button, shown);
    }

    protected void onShown(@NonNull View button, boolean shown) {
        if (shown) {
            buttonAlpha = button.getAlpha();
            button.setAlpha(0f);
        } else if (button.getAlpha() == 0f) {
            button.setAlpha(buttonAlpha);
        }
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
        return button;
    }

    @Override
    public boolean hasButtonGlass() {
        return false;
    }

    @Override
    public boolean isMenuFromPillBelow() {
        if (button == null || menuDown) {
            return false;
        }
        button.getLocationOnScreen(location);
        button.getWindowVisibleDisplayFrame(visibleFrame);
        final int middle = visibleFrame.height() > 0 ? visibleFrame.centerY() : AndroidUtilities.displaySize.y / 2;
        return location[1] + button.getHeight() / 2 > middle;
    }

    private final int[] location = new int[2];
    private final Rect visibleFrame = new Rect();
}
