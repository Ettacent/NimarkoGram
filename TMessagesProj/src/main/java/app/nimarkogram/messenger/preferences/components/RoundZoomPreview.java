/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.view.Gravity;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.camera.RoundZoomControl;

public final class RoundZoomPreview extends SettingsPreview {
    private final RoundZoomControl zoom;
    private float ratio = 1f;

    public RoundZoomPreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setPadding(dp(16), dp(8), dp(16), dp(8));
        zoom = new RoundZoomControl(context, owner.getResourceProvider(), this::zoomTo);
        addView(zoom, LayoutHelper.createLinear(-1, -2, Gravity.CENTER_HORIZONTAL));
    }

    private void zoomTo(float value, boolean preset) {
        ratio = value;
        zoom.setValue(value, value);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        zoom.setRange(this, 1f, 3f, new float[]{1f, 2f, 3f});
        zoom.setValue(ratio, ratio);
        zoom.setPresented(true);
        zoom.setHostAlpha(1f);
        zoom.setInteractionReady(true);
    }

    @Override protected boolean allowLocalPreviewTouches() { return AppConfig.roundZoomScale; }
}
