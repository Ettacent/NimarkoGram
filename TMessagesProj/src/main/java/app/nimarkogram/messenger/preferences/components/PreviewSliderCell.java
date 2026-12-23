/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;
import app.nimarkogram.messenger.utils.UiAnimationClock;

abstract class PreviewSliderCell extends LinearLayout {
    private final Theme.ResourcesProvider colors;
    private final int min;
    private final int max;
    private final boolean percent;
    private final String minimum;
    private final String maximum;
    private final LinearLayout header;
    private final SeekBarView seekBar;
    private final AnimatedTextView valueChip;
    private int displayed;
    private float touchFraction = Float.NaN;
    private float target;
    private float rendered;
    private boolean pending;
    private boolean dragging;
    private ValueAnimator settle;

    private SpringAnimation mediaMotion;

    private final Runnable frame = () -> {
        pending = false;
        render(target);
    };

    PreviewSliderCell(Context context, int label, int small, int large, float low, float high, float value) {
        this(context, label, small, large, low, high, value, null);
    }

    PreviewSliderCell(Context context, int label, int small, int large, float low, float high, float value,
                      Theme.ResourcesProvider colors) {
        super(context);
        this.colors = colors;
        setOrientation(VERTICAL);
        setPadding(0, dp(12), 0, 0);
        min = (int) low;
        max = (int) high;
        percent = small == 0 && large == 0;
        if (!percent) ThemeBind.backgroundColor(this, Theme.key_windowBackgroundWhite);
        minimum = percent ? valueLabel(min) : getString(small);
        maximum = percent ? valueLabel(max) : getString(large);
        target = rendered = value;
        displayed = Math.round(value);

        header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        TextView title = label(getString(label), 15, Theme.key_windowBackgroundWhiteBlueHeader);
        title.setTypeface(AndroidUtilities.bold());
        header.addView(title, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        valueChip = new AnimatedTextView(context, false, true, true);
        valueChip.setAnimationProperties(.45f, 0, 160, CubicBezierInterpolator.EASE_OUT_QUINT);
        valueChip.setTypeface(AndroidUtilities.bold());
        valueChip.setTextSize(dp(14));
        valueChip.setGravity((LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
        valueChip.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ThemeBind.textColor(valueChip, Theme.key_windowBackgroundWhiteBlueHeader, colors);
        valueChip.setText(valueLabel(displayed), false);
        header.addView(valueChip, LocaleController.isRTL ? 0 : -1, LayoutHelper.createLinear(64, 26));
        addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 0));

        seekBar = new SeekBarView(context, true, colors) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int track = getWidth() - dp(32);
                int action = event.getActionMasked();
                if (track > 0 && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
                    touchFraction = (event.getX() - dp(32) / 2f) / track;
                }
                try {
                    return super.dispatchTouchEvent(event);
                } finally {
                    touchFraction = Float.NaN;
                }
            }

            @Override public float getProgress() {
                return (target - min) / (max - min);
            }
        };
        seekBar.setScaleX(LocaleController.isRTL ? -1f : 1f);
        seekBar.setReportChanges(true);
        seekBar.setLineWidth(6);
        seekBar.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            @Override
            public void onSeekBarDrag(boolean stop, float progress) {
                if (!Float.isNaN(touchFraction)) progress = touchFraction;
                if (Float.isNaN(progress)) return;
                float fraction = Math.max(0, Math.min(1, progress));
                target = min + (max - min) * fraction;
                if (!stop) {
                    dragging = true;
                    cancelSettle();
                    if (!Float.isNaN(touchFraction)) syncProgress();
                    if (percent) {
                        render(target);
                    } else if (!pending) {
                        pending = true;
                        postOnAnimation(frame);
                    }
                    return;
                }
                cancelSettle();
                boolean tap = !dragging;
                dragging = false;
                removeFrame();
                target = Math.round(target);
                syncProgress();
                if (Math.abs(storedValue() - target) > 0.0001f) storeValue(target);
                changeLabel(true, tap);
                if (!percent && tap && animateSlider() && rendered != target) animateToTarget();
                else render(target);
            }

            @Override
            public void onSeekBarPressed(boolean pressed) {
                if (pressed) {
                    dragging = true;
                    cancelSettle();
                    if (percent && !Float.isNaN(touchFraction)) onSeekBarDrag(false, touchFraction);
                } else if (dragging && percent) {
                    dragging = false;
                    target = storedValue();
                    changeLabel(false, false);
                    syncProgress();
                    render(target);
                } else if (dragging) {
                    synchronizeValue();
                }
            }

            @Override public CharSequence getContentDescription() {
                int value = Math.round(target);
                if (percent) return getString(label) + " " + valueLabel(value);
                return getString(label) + " " + (value == min ? minimum : value == max ? maximum : value);
            }
            @Override public int getStepsCount() { return max - min; }
        });
        addView(seekBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 6, 0, 6, 0));

        LinearLayout endpoints = new LinearLayout(context);
        endpoints.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        TextView left = label(LocaleController.isRTL ? maximum : minimum, 13, Theme.key_windowBackgroundWhiteGrayText);
        TextView right = label(LocaleController.isRTL ? minimum : maximum, 13, Theme.key_windowBackgroundWhiteGrayText);
        left.setGravity(Gravity.LEFT);
        right.setGravity(Gravity.RIGHT);
        endpoints.addView(left, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        endpoints.addView(right, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        addView(endpoints, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 0, 21, 12));
        syncProgress();
    }

    public final void setTitleLongClickListener(OnLongClickListener listener) {
        header.setOnLongClickListener(listener);
    }

    private String valueLabel(int value) {
        return percent ? value + "%" : value + " / " + max;
    }

    private TextView label(String name, int size, int key) {
        TextView view = new TextView(getContext());
        view.setText(name);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        ThemeBind.textColor(view, key, colors);
        return view;
    }

    private boolean animateSlider() {
        return isAttachedToWindow() && isShown() && MessageMenuTelegramPlus.shouldAnimate();
    }

    private void changeLabel(boolean notify, boolean animate) {
        int value = Math.round(target);
        if (value == displayed) return;
        displayed = value;
        valueChip.setText(valueLabel(value), animate && animateSlider());
        if (notify && (!percent || value % 5 == 0) && isAttachedToWindow()
                && isHapticFeedbackEnabled() && !AppConfig.disableVibration) {
            performHapticFeedback(value == min || value == max
                    ? HapticFeedbackConstants.LONG_PRESS : HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    private void render(float value) {
        changeLabel(true, false);
        if (!percent || !animateSlider()) {
            cancelMediaMotion();
            renderValue(value);
            return;
        }
        if (mediaMotion == null) {
            mediaMotion = new SpringAnimation(new FloatValueHolder(rendered));
            mediaMotion.setSpring(new SpringForce(value)
                    .setStiffness(SpringForce.STIFFNESS_MEDIUM)
                    .setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
            mediaMotion.setMinValue(min);
            mediaMotion.setMaxValue(max);
            mediaMotion.setMinimumVisibleChange(.05f);
            mediaMotion.addUpdateListener((animation, current, velocity) -> renderValue(current));
        }
        if (!mediaMotion.isRunning()) {
            if (value == rendered) return;
            mediaMotion.setStartValue(rendered);
            mediaMotion.setStartVelocity(0);
        }
        mediaMotion.animateToFinalPosition(value);
    }

    private void cancelMediaMotion() {
        if (mediaMotion == null) return;
        mediaMotion.cancel();
        mediaMotion = null;
    }

    private void renderValue(float value) {
        if (rendered == value) return;
        rendered = value;
        applyPreview(value);
    }

    private void animateToTarget() {
        settle = ValueAnimator.ofFloat(rendered, target);
        settle.setDuration(190);
        settle.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        settle.addUpdateListener(a -> render((float) a.getAnimatedValue()));
        settle.start();
        UiAnimationClock.track(settle);
    }

    private void cancelSettle() {
        if (settle == null) return;
        settle.cancel();
        settle = null;
    }

    private void removeFrame() {
        if (pending) removeCallbacks(frame);
        pending = false;
    }

    private void syncProgress() {
        float progress = (target - min) / (max - min);
        seekBar.setProgress(progress);
    }

    private void synchronizeValue() {
        removeFrame();
        cancelSettle();
        cancelMediaMotion();
        dragging = false;
        target = rendered = storedValue();
        changeLabel(false, false);
        syncProgress();
        applyPreview(target);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = seekBar.getMeasuredWidth();
        super.onMeasure(widthSpec, heightSpec);
        if (seekBar.getMeasuredWidth() != width) syncProgress();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        synchronizeValue();
    }

    @Override protected void onDetachedFromWindow() {
        removeFrame();
        cancelSettle();
        cancelMediaMotion();
        valueChip.cancelAnimation();
        dragging = false;
        super.onDetachedFromWindow();
    }

    abstract float storedValue();
    abstract void storeValue(float value);
    abstract void applyPreview(float value);
}
