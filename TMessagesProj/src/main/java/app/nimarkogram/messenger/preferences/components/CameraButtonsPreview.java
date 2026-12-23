/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.utils.glass.source.GlassSourceColor;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.camera.RoundZoomControl;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class CameraButtonsPreview extends SettingsPreview {
    private final FrameLayout stage;
    private final LinearLayout controls;
    private final AnimatedFloat position = new AnimatedFloat(this, 0, 250, CubicBezierInterpolator.EASE_OUT_QUINT);

    public CameraButtonsPreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout());
        setPadding(0, dp(7), 0, dp(7));
        stage = new FrameLayout(context);
        controls = new LinearLayout(context);
        controls.setOrientation(HORIZONTAL);
        controls.setPadding(dp(6), dp(6), dp(6), dp(6));
        addButton(R.drawable.camera_revert1);
        addButton(R.drawable.flash_off);
        stage.addView(controls, LayoutHelper.createFrame(-2, 56, Gravity.CENTER_VERTICAL | Gravity.LEFT));
        addView(stage, LayoutHelper.createLinear(-1, -2));
        refresh(false);
        updateColors();
    }

    private void addButton(int icon) {
        ImageView button = new ImageView(getContext());
        button.setImageResource(icon);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        controls.addView(button, LayoutHelper.createLinear(44, 44));
    }

    private float target() {
        return AppConfig.centerCameraControlButtons ? .5f : AppConfig.cameraControlButtonsRight ? 1f : 0f;
    }

    public void refresh(boolean animated) {
        position.set(target(), !animated || !isAttachedToWindow() || !MessageMenuTelegramPlus.shouldAnimate());
        invalidate();
    }

    @Override public void updateColors() {
        super.updateColors();
        if (controls == null) return;
        Theme.ResourcesProvider colors = fragment.getResourceProvider();
        BlurredBackgroundDrawable material = new BlurredBackgroundDrawableViewFactory(new GlassSourceColor())
                .create(controls, RoundZoomControl.createControlColorProvider(colors, null));
        material.setPadding(dp(6));
        material.setRadius(dp(21));
        controls.setBackground(material);
        int color = RoundZoomControl.getControlForegroundColor(colors);
        for (int i = 0; i < controls.getChildCount(); i++) {
            ((ImageView) controls.getChildAt(i)).setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }

    @Override protected void drawContents(Canvas canvas) {
        float room = Math.max(0, stage.getWidth() - controls.getWidth());
        float margin = Math.min(room / 2f, dp(16));
        controls.setTranslationX(margin + (room - 2f * margin) * position.set(target()));
        super.drawContents(canvas);
    }
}
