/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Cells;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ShapeDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CombinedDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.LayoutHelper;

public class LocationCell extends FrameLayout {

    private AnimatedTextView nameTextView;
    private AnimatedTextView addressTextView;
    private BackupImageView imageView;
    private ShapeDrawable circleDrawable;
    private boolean needDivider;
    private boolean wrapContent;
    private final Theme.ResourcesProvider resourcesProvider;

    public LocationCell(Context context, boolean wrap, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        wrapContent = wrap;

        imageView = new BackupImageView(context);
        imageView.setBackground(circleDrawable = Theme.createCircleDrawable(AndroidUtilities.dp(42), 0xffffffff));
        imageView.setSize(AndroidUtilities.dp(30), AndroidUtilities.dp(30));
        addView(imageView, LayoutHelper.createFrame(42, 42, Gravity.TOP | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT), LocaleController.isRTL ? 0 : 15, 11, LocaleController.isRTL ? 15 : 0, 0));

        nameTextView = new AnimatedTextView(context, true, true, true);
        nameTextView.setAnimationProperties(0.4f, 0, 350, CubicBezierInterpolator.EASE_OUT_QUINT);
        nameTextView.setScaleProperty(.6f);
        nameTextView.setTextSize(AndroidUtilities.dp(16));
        nameTextView.setEllipsizeByGradient(true);
        ThemeBind.textColor(nameTextView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        nameTextView.setTypeface(AndroidUtilities.bold());
        nameTextView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        nameTextView.getDrawable().setOverrideFullWidth(AndroidUtilities.displaySize.x);
        NotificationCenter.listenEmojiLoading(nameTextView);
        addView(nameTextView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 22, Gravity.TOP | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT), (LocaleController.isRTL ? 16 : 73), 10, (LocaleController.isRTL ? 73 : 16), 0));

        addressTextView = new AnimatedTextView(context, true, true, true);
        addressTextView.setScaleProperty(.6f);
        addressTextView.setAnimationProperties(0.4f, 0, 350, CubicBezierInterpolator.EASE_OUT_QUINT);
        addressTextView.setTextSize(AndroidUtilities.dp(14));
        addressTextView.setEllipsizeByGradient(true);
        ThemeBind.textColor(addressTextView, Theme.key_windowBackgroundWhiteGrayText3, resourcesProvider);
        addressTextView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        addView(addressTextView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 20, Gravity.TOP | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT), (LocaleController.isRTL ? 16 : 73), 35, (LocaleController.isRTL ? 73 : 16), 0));

        imageView.setAlpha(enterAlpha);
        nameTextView.setAlpha(enterAlpha);
        addressTextView.setAlpha(enterAlpha);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (wrapContent) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(64) + (needDivider ? 1 : 0), MeasureSpec.EXACTLY));
        } else {
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(64) + (needDivider ? 1 : 0), MeasureSpec.EXACTLY));
        }
    }

    public BackupImageView getImageView() {
        return imageView;
    }

    public void setLocation(TLRPC.TL_messageMediaVenue location, int pos, boolean divider) {
        setLocation(location, null, pos, divider, false);
    }

    private boolean allowTextAnimation;
    public void setAllowTextAnimation(boolean allow) {
        allowTextAnimation = allow;
    }

    public static int getColorForIndex(int index) {
        switch (index % 7) {
            case 0:
                return 0xffeb6060;
            case 1:
                return 0xfff2c04b;
            case 2:
                return 0xff459df5;
            case 3:
                return 0xff36c766;
            case 4:
                return 0xff8771fd;
            case 5:
                return 0xff43b9d7;
            case 6:
            default:
                return 0xffec638b;
        }
    }

    private CharSequence lastCompleteTitle;
    private String lastEmoji, lastTitle;
    private CharSequence getTitle(TLRPC.TL_messageMediaVenue location) {
        if (location == null) {
            return "";
        }
        if (TextUtils.equals(lastEmoji, location.emoji) && TextUtils.equals(lastTitle, location.title)) {
            return lastCompleteTitle;
        }
        CharSequence title = location.title;
        if (!TextUtils.isEmpty(location.emoji)) {
            title = location.emoji + " " + title;
            title = Emoji.replaceEmoji(title, nameTextView.getPaint().getFontMetricsInt(), false);
        }
        lastEmoji = location.emoji;
        lastTitle = location.title;
        return lastCompleteTitle = title;
    }

    private float enterAlpha = 0f;
    private ValueAnimator enterAnimator;
    private boolean loading;
    public void setLocation(TLRPC.TL_messageMediaVenue location, String label, int pos, boolean divider, boolean animated) {
        needDivider = divider;
        if (location != null) {
            nameTextView.setText(getTitle(location), allowTextAnimation && !LocaleController.isRTL && animated);
        }
        if (label != null) {
            addressTextView.setText(label, allowTextAnimation && !LocaleController.isRTL);
        } else if (location != null) {
            addressTextView.setText(location.address, allowTextAnimation && !LocaleController.isRTL && animated);
        }
        int color = getColorForIndex(pos);
        if (location != null && location.icon != null) {
            if ("pin".equals(location.icon) || "city".equals(location.icon) || "country".equals(location.icon) || location.icon.startsWith("emoji")) {
                final int iconRes = "city".equals(location.icon) ? R.drawable.location_city : "country".equals(location.icon) ? R.drawable.location_country : R.drawable.pin;
                Drawable drawable = getResources().getDrawable(iconRes).mutate();
                ThemeBind.drawableColorFilter(this, drawable, Theme.key_location_sendLocationIcon, resourcesProvider, PorterDuff.Mode.MULTIPLY);
                CombinedDrawable combinedDrawable = new CombinedDrawable(Theme.createCircleDrawable(AndroidUtilities.dp(42), 0), drawable);
                combinedDrawable.setCustomSize(AndroidUtilities.dp(42), AndroidUtilities.dp(42));
                combinedDrawable.setIconSize(AndroidUtilities.dp(24), AndroidUtilities.dp(24));
                imageView.setImageDrawable(combinedDrawable);
            } else {
                imageView.setImage(location.icon, null, null);
            }
        }
        circleDrawable.getPaint().setColor(color);
        setWillNotDraw(false);
        setClickable(location == null);

        if (enterAnimator != null) {
            enterAnimator.cancel();
            enterAnimator = null;
        }

        loading = location == null;
        float targetAlpha = loading ? 0f : 1f;
        long duration = (long) (Math.abs(enterAlpha - targetAlpha) * 150);
        if (duration > 0 && canAnimatePlaceholder()) {
            enterAnimator = ValueAnimator.ofFloat(enterAlpha, targetAlpha);
            enterAnimator.setDuration(duration);
            enterAnimator.setInterpolator(new LinearInterpolator());
            enterAnimator.addUpdateListener(a -> setEnterAlpha((float) a.getAnimatedValue()));
            enterAnimator.start();
        } else {
            setEnterAlpha(targetAlpha);
        }
        updateContentDescription(location, label);
        invalidate();
    }

    private boolean canAnimatePlaceholder() {
        return isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE;
    }

    private void setEnterAlpha(float alpha) {
        enterAlpha = alpha;
        imageView.setAlpha(alpha);
        nameTextView.setAlpha(alpha);
        addressTextView.setAlpha(alpha);
        invalidate();
    }

    private void finishEnterAnimation() {
        if (enterAnimator != null) {
            enterAnimator.cancel();
            enterAnimator = null;
            setEnterAlpha(loading ? 0f : 1f);
        }
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible && loading) {
            invalidate();
        } else if (!isVisible) {
            finishEnterAnimation();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        finishEnterAnimation();
        super.onDetachedFromWindow();
    }

    private void updateContentDescription(TLRPC.TL_messageMediaVenue location, String label) {
        try {
            if (location == null && TextUtils.isEmpty(label)) {
                setContentDescription(null);
                return;
            }
            StringBuilder sb = new StringBuilder();
            if (location != null && !TextUtils.isEmpty(location.title)) {
                sb.append(location.title);
            }
            CharSequence secondary = !TextUtils.isEmpty(label) ? label : (location != null ? location.address : null);
            if (!TextUtils.isEmpty(secondary)) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(secondary);
            }
            setContentDescription(sb.length() > 0 ? sb.toString() : null);
        } catch (Exception e) {
            try {
                setContentDescription(null);
            } catch (Exception ignored) {}
        }
    }

    private static FlickerLoadingView globalGradientView;

    @Override
    protected void onDraw(Canvas canvas) {
        if (globalGradientView == null) {
            globalGradientView = new FlickerLoadingView(getContext(), resourcesProvider);
            globalGradientView.setIsSingleCell(true);
        }

        int index = getParent() instanceof ViewGroup ? ((ViewGroup) getParent()).indexOfChild(this) : 0;
        globalGradientView.setParentSize(getMeasuredWidth(), getMeasuredHeight(), -index * AndroidUtilities.dp(56));
        globalGradientView.setViewType(FlickerLoadingView.AUDIO_TYPE);
        globalGradientView.updateColors();
        globalGradientView.updateGradient();

        canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) ((1f - enterAlpha) * 255), Canvas.ALL_SAVE_FLAG);
        canvas.translate(AndroidUtilities.dp(2), (getMeasuredHeight() - AndroidUtilities.dp(56)) / 2);
        globalGradientView.draw(canvas);
        canvas.restore();
        super.onDraw(canvas);
        if (loading && canAnimatePlaceholder()) {
            postInvalidateOnAnimation();
        }

        if (needDivider) {
            Paint dividerPaint = resourcesProvider == null ? null : resourcesProvider.getPaint(Theme.key_paint_divider);
            if (dividerPaint == null) {
                dividerPaint = Theme.dividerPaint;
            }
            canvas.drawLine(
                LocaleController.isRTL ? 0 : AndroidUtilities.dp(72),
                getHeight() - 1,
                LocaleController.isRTL ? getWidth() - AndroidUtilities.dp(72) : getWidth(),
                getHeight() - 1,
                dividerPaint
            );
        }
    }

    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }
}
