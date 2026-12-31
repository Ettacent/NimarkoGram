/**
 * This file is part of NimarkoGram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * NimarkoGram modifications:
 * Copyright Ettacent, 2026.
 *
 */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.camera;

import android.view.MotionEvent;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RoundRectShape;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Easings;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.NumberPicker;
import org.telegram.ui.LaunchActivity;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.VibrateUtils;

public class CameraTypeSelector extends LinearLayout {

    String[] strings = new String[]{
            "Telegram",
            "CameraX",
            "Camera2",
            org.telegram.messenger.LocaleController.getString(R.string.NM_CameraTypeSystem),
    };

    int[] icons = new int[]{
            R.drawable.camera_icon_telegram,
            R.drawable.camera_icon_nimarkogram,
            R.drawable.camera_icon_camerax,
            R.drawable.camera_icon_system
    };
    private int currentIcon = selectedCameraType();

    public static int selectedCameraType() {
        return switch (AppConfig.cameraType) {
            case AppConfig.CAMERA_X, AppConfig.CAMERA_2, AppConfig.CAMERA_SYSTEM -> AppConfig.cameraType;
            default -> AppConfig.TELEGRAM_CAMERA;
        };
    }

    public void syncSelection() {
        final int selected = selectedCameraType();
        if (numberPicker.getValue() != selected) {
            numberPicker.setValue(selected);
            updateIcon(false);
        }
    }

    private final NumberPicker numberPicker;
    private final int[] previewLocation = new int[2];
    private final FrameLayout preview;

    private final RectF rect = new RectF();
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textMeasure = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pickerDividersPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private ValueAnimator animator;
    private float progress;

    public CameraTypeSelector(Context context) {
        super(context);

        textMeasure.setTextSize(AndroidUtilities.dp(13));
        pickerDividersPaint.setStyle(Paint.Style.STROKE);
        pickerDividersPaint.setStrokeCap(Paint.Cap.ROUND);
        pickerDividersPaint.setStrokeWidth(AndroidUtilities.dp(2));

        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_switchTrack), 0x3F));

        preview = new FrameLayout(context) {
            private final CameraClusterDrawable cameraCluster = new CameraClusterDrawable();
            private final Rect rect1 = new Rect();
            private final GradientDrawable fade = new GradientDrawable();
            private final float rad = AndroidUtilities.dp(15);
            private final ShapeDrawable phoneDrawable = new ShapeDrawable(new RoundRectShape(
                    new float[]{rad, rad, rad, rad, 0, 0, 0, 0}, null, null));
            private int background;

            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                int color = Theme.getColor(Theme.key_switchTrack);
                int r = Color.red(color);
                int g = Color.green(color);
                int b = Color.blue(color);

                int half = Math.min(AndroidUtilities.dp(90), Math.max(0, getMeasuredWidth() / 2 - AndroidUtilities.dp(4)));
                int left = getMeasuredWidth() / 2 - half;
                int right = getMeasuredWidth() / 2 + half;
                int top = AndroidUtilities.dp(18);
                int bottom = getMeasuredHeight() - top;

                outlinePaint.setStrokeWidth(Math.max(2, AndroidUtilities.dp(1)));

                float stroke = outlinePaint.getStrokeWidth() / 2;

                outlinePaint.setColor(ColorUtils.setAlphaComponent(color, 0x3F));
                phoneDrawable.getPaint().setStyle(Paint.Style.FILL);
                rect.set(left, top, right, bottom);
                rect.round(rect1);
                phoneDrawable.setBounds(rect1);
                phoneDrawable.getPaint().setColor(Color.argb(20, r, g, b));
                phoneDrawable.draw(canvas);

                rect.set(left + stroke, top + stroke, right - stroke, bottom - stroke);
                rect.round(rect1);
                phoneDrawable.setBounds(rect1);
                phoneDrawable.getPaint().set(outlinePaint);
                phoneDrawable.draw(canvas);

                int next = Theme.getColor(Theme.key_windowBackgroundWhite);
                if (background != next) {
                    background = next;
                    fade.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                    fade.setColors(new int[]{0, background});
                }
                fade.setBounds((int) (left - stroke), (int) (3 * getMeasuredHeight() / 4 - stroke),
                        (int) (right + stroke), (int) (bottom + stroke));
                fade.draw(canvas);

                Drawable d = ContextCompat.getDrawable(context, icons[currentIcon]);
                int ICON_WIDTH = AndroidUtilities.dp(16 + 2 * progress);
                int iconOffsetY = AndroidUtilities.dp(10);
                d.setBounds(
                        getMeasuredWidth() / 2 - ICON_WIDTH,
                        getMeasuredHeight() / 2 + iconOffsetY,
                        getMeasuredWidth() / 2 + ICON_WIDTH,
                        getMeasuredHeight() / 2 + iconOffsetY + 2 * ICON_WIDTH
                );
                d.setColorFilter(new PorterDuffColorFilter(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_switchTrack), (int) (0x4F * progress)), PorterDuff.Mode.MULTIPLY));
                d.draw(canvas);

                cameraCluster.draw(
                        canvas,
                        left + AndroidUtilities.dp(16),
                        top + AndroidUtilities.dp(16),
                        color,
                        Math.max(AndroidUtilities.dp(1.5f), 3)
                );
            }
        };
        preview.setWillNotDraw(false);
        addView(preview, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1.0f));

        numberPicker = new NumberPicker(context, 13) {
            @Override
            protected void onValueHaptic(boolean notifyChange) {
                if (notifyChange) VibrateUtils.performHaptic(this, HapticFeedbackConstants.KEYBOARD_TAP);
            }

            @Override protected float getTopFadingEdgeStrength() { return .48f; }
            @Override protected float getBottomFadingEdgeStrength() { return .48f; }

            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float y = AndroidUtilities.dp(31);
                pickerDividersPaint.setColor(Theme.getColor(Theme.key_radioBackgroundChecked));
                canvas.drawLine(AndroidUtilities.dp(2), y, getMeasuredWidth() - AndroidUtilities.dp(2), y, pickerDividersPaint);

                y = getMeasuredHeight() - AndroidUtilities.dp(31);
                canvas.drawLine(AndroidUtilities.dp(2), y, getMeasuredWidth() - AndroidUtilities.dp(2), y, pickerDividersPaint);
            }
        };

        numberPicker.setWrapSelectorWheel(true);
        numberPicker.setMinValue(0);
        numberPicker.setDrawDividers(false);
        numberPicker.setMaxValue(strings.length - 1);
        numberPicker.setFormatter(value -> strings[value]);
        numberPicker.setOnValueChangedListener((picker, oldVal, newVal) -> {
            onSelectedCamera(newVal);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT
                    && preview.isShown() && preview.getWidth() > 0 && preview.getHeight() > 0
                    && app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate()) {
                preview.getLocationInWindow(previewLocation);
                LaunchActivity.makeRipple(previewLocation[0] + preview.getWidth() * .5f,
                        previewLocation[1] + preview.getHeight() * .5f, 1.5f);
            }

            updateIcon(true);
        });
        numberPicker.setValue(currentIcon);
        addView(numberPicker, LayoutHelper.createLinear(132, 102, Gravity.CENTER_VERTICAL));
        updateIcon(false);
    }

    private static class CameraClusterDrawable {
        private final Paint outlinePaint;
        private final GradientDrawable fillDrawable;

        private final int bigSize;
        private final int bigRadius;
        private final int bigSpacing;

        private final int smallSize;
        private final int smallRadius;

        private final int flashRadius;

        public CameraClusterDrawable() {
            outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            outlinePaint.setStyle(Paint.Style.STROKE);

            fillDrawable = new GradientDrawable();
            fillDrawable.setShape(GradientDrawable.OVAL);

            bigSize = AndroidUtilities.dp(28);
            bigRadius = bigSize / 2;
            bigSpacing = AndroidUtilities.dp(35);

            smallSize = bigSize / 2;
            smallRadius = smallSize / 2;

            flashRadius = smallRadius / 2;
        }

        public void draw(Canvas canvas, int left, int top, int color, float strokeWidth) {
            int r = Color.red(color);
            int g = Color.green(color);
            int b = Color.blue(color);

            outlinePaint.setColor(ColorUtils.setAlphaComponent(color, 0x3F));
            outlinePaint.setStrokeWidth(strokeWidth);

            fillDrawable.setColor(Color.argb(30, r, g, b));

            int bigX = left;
            int smallX = bigX + bigSize + AndroidUtilities.dp(10);
            int flashX = smallX + smallRadius;

            float cy1 = top + bigRadius;
            float cy2 = cy1 + bigSpacing;
            float cy3 = cy2 + bigSpacing;

            drawModule(canvas, bigX, cy1, bigSize, bigRadius);
            drawModule(canvas, bigX, cy2, bigSize, bigRadius);
            drawModule(canvas, bigX, cy3, bigSize, bigRadius);

            drawModule(canvas, smallX, cy1, smallSize, smallRadius);
            drawModule(canvas, smallX, cy2, smallSize, smallRadius);

            float flashCy = (cy1 + cy2) / 2f;
            canvas.drawCircle(flashX, flashCy, flashRadius, outlinePaint);
        }

        private void drawModule(Canvas canvas, int x, float cy, int size, int radius) {
            fillDrawable.setBounds(
                    x,
                    (int) (cy - radius),
                    x + size,
                    (int) (cy + radius)
            );
            fillDrawable.draw(canvas);

            canvas.drawCircle(
                    x + radius,
                    cy,
                    radius,
                    outlinePaint
            );
        }
    }

    protected void onSelectedCamera(int cameraSelected) {
    }

    public void updateIcon(boolean animate) {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        final int next = selectedCameraType();
        if (!animate || !isAttachedToWindow() || !app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate()) {
            currentIcon = next;
            progress = 1f;
            preview.invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, 0f, 1f).setDuration(200);
        animator.setInterpolator(Easings.easeInOutQuad);
        animator.addUpdateListener(animation -> {
            progress = (float) animation.getAnimatedValue();
            if (animation.getAnimatedFraction() >= .5f) currentIcon = next;
            preview.invalidate();
        });
        animator.start();
        app.nimarkogram.messenger.utils.UiAnimationClock.track(animator);
    }

    @Override protected void onDetachedFromWindow() {
        updateIcon(false);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        Paint measure = textMeasure;
        float widest = 0;
        for (String value : strings) widest = Math.max(widest, measure.measureText(value));
        numberPicker.getLayoutParams().width = Math.min(Math.max(AndroidUtilities.dp(132),
                (int) Math.ceil(widest) + AndroidUtilities.dp(16)), Math.max(AndroidUtilities.dp(100), width - AndroidUtilities.dp(104)));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(168), MeasureSpec.EXACTLY));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {

        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN
                && ev.getX() >= numberPicker.getLeft() - AndroidUtilities.dp(24)
                && ev.getX() < numberPicker.getRight() + AndroidUtilities.dp(24)
                && ev.getY() >= numberPicker.getTop() && ev.getY() < numberPicker.getBottom()) {
            requestDisallowInterceptTouchEvent(true);
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (numberPicker.getValue() == 1) {
            canvas.drawLine(AndroidUtilities.dp(8), getMeasuredHeight() - 1, getMeasuredWidth() - AndroidUtilities.dp(8), getMeasuredHeight() - 1, Theme.dividerPaint);
        }
    }
}
