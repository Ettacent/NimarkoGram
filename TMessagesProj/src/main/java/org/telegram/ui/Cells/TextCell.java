/* Modifications Copyright (C) 2026 Ettacent */
/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.nimarkogram.messenger.icons.SettingsIcon;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.Switch;
import org.telegram.ui.FilterCreateActivity;
import org.telegram.ui.PeerColorActivity;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Stories.recorder.HintView2;

import java.util.ArrayList;

public class TextCell extends FrameLayout implements Theme.Colorable {

    public final SimpleTextView textView;
    public final SimpleTextView subtitleView;
    public final AnimatedTextView valueTextView;
    public final SimpleTextView valueSpoilersTextView;
    public final RLottieImageView imageView;
    private final int defaultIconColorKey;
    private boolean settingsIcons;
    private boolean plainSettingsIcon;
    private int colorfulIconTop;
    private int colorfulIconBottom;
    private SettingsActivity.SettingCell.Background colorfulIconBackground;
    public Switch checkBox;
    private ImageView valueImageView;
    public int leftPadding;
    private boolean needDivider;
    public int offsetFromImage = 71;
    private boolean valueImageAlignedToValue;
    public int heightDp = 50;
    public int imageLeft = 21;
    private boolean inDialogs;
    private boolean prioritizeTitleOverValue;
    private Theme.ResourcesProvider resourcesProvider;
    private boolean attached;
    private final SettingsValueTransition valueTransition = new SettingsValueTransition();

    private AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emojiDrawable;

    private int lastWidth;

    public TextCell(Context context) {
        this(context, 20, false, false, null);
    }

    public TextCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        this(context, 20, false, false, resourcesProvider);
    }

    public TextCell(Context context, int left, boolean dialog) {
        this(context, left, dialog, false, null);
    }

    public TextCell(Context context, int left, boolean dialog, boolean needCheck, Theme.ResourcesProvider resourcesProvider) {
        super(context);

        this.resourcesProvider = resourcesProvider;
        leftPadding = left;

        textView = new SimpleTextView(context);
        ThemeBind.textColor(textView, dialog ? Theme.key_dialogTextBlack : Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        textView.setTextSize(16);
        textView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        textView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(textView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT));

        subtitleView = new SimpleTextView(context);
        ThemeBind.textColor(subtitleView, dialog ? Theme.key_dialogTextGray : Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        subtitleView.setTextSize(13);
        subtitleView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        subtitleView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(subtitleView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT));

        valueTextView = new AnimatedTextView(context, false, true, true);
        ThemeBind.textColor(valueTextView, dialog ? Theme.key_dialogTextBlue2 : Theme.key_windowBackgroundWhiteValueText, resourcesProvider);
        valueTextView.setPadding(0, dp(18), 0, dp(18));
        valueTextView.setTextSize(dp(16));
        valueTextView.setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        valueTextView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        valueTextView.setTranslationY(dp(-2));
        addView(valueTextView);

        valueSpoilersTextView = new SimpleTextView(context);
        valueSpoilersTextView.setEllipsizeByGradient(18, false);
        ThemeBind.textColor(valueSpoilersTextView, dialog ? Theme.key_dialogTextBlue2 : Theme.key_windowBackgroundWhiteValueText, resourcesProvider);
        valueSpoilersTextView.setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        valueSpoilersTextView.setTextSize(16);
        valueSpoilersTextView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        valueSpoilersTextView.setVisibility(GONE);
        addView(valueSpoilersTextView);

        imageView = new RLottieImageView(context);
        imageView.setScaleType(ImageView.ScaleType.CENTER);
        defaultIconColorKey = dialog ? Theme.key_dialogIcon : Theme.key_windowBackgroundWhiteGrayIcon;
        ThemeBind.colorFilter(imageView, defaultIconColorKey, resourcesProvider, PorterDuff.Mode.SRC_IN);
        addView(imageView);

        valueImageView = new ImageView(context);
        valueImageView.setScaleType(ImageView.ScaleType.CENTER);
        addView(valueImageView);

        if (needCheck) {
            checkBox = new Switch(context, resourcesProvider);
            checkBox.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
            addView(checkBox, LayoutHelper.createFrame(39, 40, (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL, 22, 0, 22, 0));
        }

        setFocusable(true);
    }

    public boolean isChecked() {
        return checkBox != null && checkBox.isChecked();
    }

    public Switch getCheckBox() {
        return checkBox;
    }

    public void setIsInDialogs() {
        inDialogs = true;
    }

    public SimpleTextView getTextView() {
        return textView;
    }

    public RLottieImageView getImageView() {
        return imageView;
    }

    public AnimatedTextView getValueTextView() {
        return valueTextView;
    }

    public ImageView getValueImageView() {
        return valueImageView;
    }

    public void setPrioritizeTitleOverValue(boolean prioritizeTitleOverValue) {
        if (this.prioritizeTitleOverValue != prioritizeTitleOverValue) {
            this.prioritizeTitleOverValue = prioritizeTitleOverValue;
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = dp(heightDp);

        if (lastWidth != 0 && lastWidth != width && valueText != null) {
            valueTextView.setText(TextUtils.ellipsize(valueText, valueTextView.getPaint(), AndroidUtilities.displaySize.x / 2.5f, TextUtils.TruncateAt.END), false);
        }
        lastWidth = width;

        int valueWidth;
        if (prioritizeTitleOverValue) {
            textView.measure(MeasureSpec.makeMeasureSpec(width - dp(71 + leftPadding), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
            subtitleView.measure(MeasureSpec.makeMeasureSpec(width - dp(71 + leftPadding), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
            valueTextView.measure(MeasureSpec.makeMeasureSpec(width - dp(103 + leftPadding) - textView.getTextWidth(), LocaleController.isRTL ? MeasureSpec.AT_MOST : MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
            valueSpoilersTextView.measure(MeasureSpec.makeMeasureSpec(width - dp(103 + leftPadding) - textView.getTextWidth(), LocaleController.isRTL ? MeasureSpec.AT_MOST : MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
        } else {
            valueTextView.measure(MeasureSpec.makeMeasureSpec(width - dp(leftPadding), LocaleController.isRTL ? MeasureSpec.AT_MOST : MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
            valueSpoilersTextView.measure(MeasureSpec.makeMeasureSpec(width - dp(leftPadding), LocaleController.isRTL ? MeasureSpec.AT_MOST : MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
            int reserved = Math.min(valueTextView.getMeasuredWidth(), valueTextView.getPaddingLeft()
                    + (int) Math.ceil(valueTextView.getDrawable().getWidth()) + valueTextView.getPaddingRight());
            valueWidth = Math.max(valueTextView.getVisibility() == VISIBLE ? reserved : 0,
                    valueSpoilersTextView.getVisibility() == VISIBLE ? valueSpoilersTextView.getTextWidth() : 0);
            int labelWidth = Math.max(0, width - dp(71 + leftPadding) - valueWidth);
            textView.measure(MeasureSpec.makeMeasureSpec(labelWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
            subtitleView.measure(MeasureSpec.makeMeasureSpec(labelWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY));
        }
        if (imageView.getVisibility() == VISIBLE) {
            if (plainSettingsIcon || (settingsIcons && colorfulIconBackground != null)) {
                int size = MeasureSpec.makeMeasureSpec(dp(plainSettingsIcon ? 24 : 28), MeasureSpec.EXACTLY);
                imageView.measure(size, size);
            } else {
                imageView.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
            }
        }
        if (valueImageView.getVisibility() == VISIBLE) {
            valueImageView.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        }
        if (checkBox != null) {
            checkBox.measure(MeasureSpec.makeMeasureSpec(dp(39), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(30), MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(width, height + (needDivider ? 1 : 0));
    }

    @Override
    public void setEnabled(boolean enabled) {
        setEnabled(enabled, true);
    }

    public void setEnabled(boolean enabled, boolean animated) {
        super.setEnabled(enabled);
        if (checkBox != null) {
            checkBox.setEnabled(enabled);
        }
        if (animated) {
            textView.animate().alpha(enabled ? 1.0f : 0.5f).start();
            subtitleView.animate().alpha(enabled ? 1.0f : 0.5f).start();
            valueTextView.animate().alpha(enabled ? 1.0f : 0.5f).start();
            valueSpoilersTextView.animate().alpha(enabled ? 1.0f : 0.5f).start();
        } else {
            textView.setAlpha(enabled ? 1.0f : 0.5f);
            subtitleView.setAlpha(enabled ? 1.0f : 0.5f);
            valueTextView.setAlpha(enabled ? 1.0f : 0.5f);
            valueSpoilersTextView.setAlpha(enabled ? 1.0f : 0.5f);
        }
    }

    public void updateEmojiBounds() {
        if (emojiDrawable == null) return;
        emojiDrawable.setBounds(
            getWidth() - emojiDrawable.getIntrinsicWidth() - AndroidUtilities.dp(18),
            (getHeight() - emojiDrawable.getIntrinsicHeight()) / 2,
            getWidth() - AndroidUtilities.dp(18),
            (getHeight() + emojiDrawable.getIntrinsicHeight()) / 2
        );
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int height = bottom - top;
        int width = right - left;

        int viewTop = (height - Math.max(valueSpoilersTextView.getTextHeight(), valueTextView.getTextHeight())) / 2 + 1;
        int viewLeft = LocaleController.isRTL ? dp(leftPadding - 6) : width - valueTextView.getMeasuredWidth() - dp(leftPadding - 6);
        if (prioritizeTitleOverValue && !LocaleController.isRTL) {
            viewLeft = width - valueTextView.getMeasuredWidth() - dp(leftPadding);
        }
        valueTextView.layout(viewLeft, viewTop, viewLeft + valueTextView.getMeasuredWidth(), viewTop + valueTextView.getMeasuredHeight());
        viewLeft = LocaleController.isRTL ? dp(leftPadding - 6) : width - valueSpoilersTextView.getMeasuredWidth() - dp(leftPadding - 6);
        valueSpoilersTextView.layout(viewLeft, viewTop, viewLeft + valueSpoilersTextView.getMeasuredWidth(), viewTop + valueSpoilersTextView.getMeasuredHeight());

        if (LocaleController.isRTL) {
            viewLeft = getMeasuredWidth() - textView.getMeasuredWidth() - dp(imageView.getVisibility() == VISIBLE ? offsetFromImage : leftPadding);
        } else {
            viewLeft = dp(imageView.getVisibility() == VISIBLE ? offsetFromImage : leftPadding);
        }
        if (subtitleView.getVisibility() == View.VISIBLE) {
            int margin = heightDp > 50 ? 4 : 2;
            viewTop = (height - textView.getTextHeight() - subtitleView.getTextHeight() - dp(margin)) / 2 + dp(1);
            textView.layout(viewLeft, viewTop, viewLeft + textView.getMeasuredWidth(), viewTop + textView.getMeasuredHeight());
            viewTop = viewTop + textView.getTextHeight() + dp(margin);
            subtitleView.layout(viewLeft, viewTop, viewLeft + subtitleView.getMeasuredWidth(), viewTop + subtitleView.getMeasuredHeight());
        } else {
            viewTop = (height - textView.getTextHeight()) / 2 + dp(1);
            textView.layout(viewLeft, viewTop, viewLeft + textView.getMeasuredWidth(), viewTop + textView.getMeasuredHeight());
        }
        if (imageView.getVisibility() == VISIBLE) {
            boolean tile = settingsIcons && colorfulIconBackground != null;
            viewTop = (height - imageView.getMeasuredHeight()) / 2;
            if (!tile && !plainSettingsIcon) {
                viewTop += dp(heightDp > 50 ? 0 : 2) - imageView.getPaddingTop() + dp(1);
            }
            int inset = dp(tile ? 18 : plainSettingsIcon ? 20 : imageLeft);
            viewLeft = !LocaleController.isRTL ? inset : width - imageView.getMeasuredWidth() - inset;
            imageView.layout(viewLeft, viewTop, viewLeft + imageView.getMeasuredWidth(), viewTop + imageView.getMeasuredHeight());
        }

        if (valueImageView.getVisibility() == VISIBLE) {
            viewTop = (height - valueImageView.getMeasuredHeight()) / 2 + dp(1);
            final int valueImageInset = valueImageAlignedToValue ? dp(leftPadding - 6) : dp(23);
            viewLeft = LocaleController.isRTL ? valueImageInset : width - valueImageView.getMeasuredWidth() - valueImageInset;
            valueImageView.layout(viewLeft, viewTop, viewLeft + valueImageView.getMeasuredWidth(), viewTop + valueImageView.getMeasuredHeight());
        }
        if (checkBox != null && checkBox.getVisibility() == VISIBLE) {
            viewTop = (height - checkBox.getMeasuredHeight()) / 2;
            viewLeft = LocaleController.isRTL ? dp(22) : width - checkBox.getMeasuredWidth() - dp(22);
            checkBox.layout(viewLeft, viewTop, viewLeft + checkBox.getMeasuredWidth(), viewTop + checkBox.getMeasuredHeight());
        }
    }

    public void setTextColor(int color) {
        textKeyColors = false;
        textView.setTextColor(color);
    }

    private boolean textKeyColors, iconKeyColors;

    protected int processColor(int color) {
        return color;
    }

    private int lastIconKeyColor;
    private android.graphics.ColorFilter lastIconKeyFilter;

    private void applyColorKeys() {
        int textKey = textView.getTag() instanceof Integer ? (int) textView.getTag() : Theme.key_windowBackgroundWhiteBlackText;
        int textColor = Theme.getColor(textKey, resourcesProvider);
        if (textKey != Theme.key_dialogTextBlack && textKey != Theme.key_windowBackgroundWhiteBlackText) {
            textColor = processColor(textColor);
        }
        if (textKeyColors) {
            textView.setTextColor(textColor);
        }
        if (colorfulIconBackground != null) {
            updateColorfulIconColors();
        } else if (iconKeyColors && imageView.getTag() instanceof Integer) {
            int colorKey = (int) imageView.getTag();
            int color = Theme.getColor(colorKey, resourcesProvider);
            if (colorKey != Theme.key_dialogIcon && colorKey != Theme.key_windowBackgroundWhiteGrayIcon) {
                color = processColor(color);
            }
            if (color != lastIconKeyColor || imageView.getColorFilter() != lastIconKeyFilter) {
                lastIconKeyColor = color;
                imageView.setColorFilter(lastIconKeyFilter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            }
        }
        subtitleView.setTextColor(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider)));
        valueTextView.setTextColor(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteValueText, resourcesProvider)));
        valueSpoilersTextView.setTextColor(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteValueText, resourcesProvider)));
    }

    public void setColors(int icon, int text) {
        textView.setTextColor(Theme.getColor(text, resourcesProvider));
        textView.setTag(text);
        textKeyColors = true;
        if (icon >= 0) {
            imageView.setTag(icon);
            iconKeyColors = true;
        }
        applyColorKeys();
    }

    @Override
    public void updateColors() {
        if (colorfulIconBackground != null) {
            updateColorfulIconColors();
        }
        if (!textKeyColors && !iconKeyColors) {
            try {
                final int subtitle = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
                final int value = Theme.getColor(Theme.key_windowBackgroundWhiteValueText, resourcesProvider);
                final int processedSubtitle = processColor(subtitle), processedValue = processColor(value);
                if (processedSubtitle != subtitle || processedValue != value) {
                    subtitleView.setTextColor(processedSubtitle);
                    valueTextView.setTextColor(processedValue);
                    valueSpoilersTextView.setTextColor(processedValue);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            return;
        }
        try {
            applyColorKeys();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private CharSequence valueText;

    public void setText(CharSequence text, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        imageView.setVisibility(GONE);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setLockLevel(boolean plus, int level) {
        if (level <= 0) {
            textView.setRightDrawable(null);
        } else {
            textView.setRightDrawable(new PeerColorActivity.LevelLock(getContext(), plus, level, resourcesProvider));
            textView.setDrawablePadding(dp(6));
        }
    }

    public void setTextAndIcon(CharSequence text, int resId, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        imageView.setVisibility(VISIBLE);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        imageView.setPadding(0, dp(7), 0, 0);
        setRowImage(resId);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndColorfulIcon(CharSequence text, int resId, int color, boolean divider) {
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        setColorfulIcon(color, resId);
        valueTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndIcon(CharSequence text, Drawable drawable, boolean divider) {
        resetColorfulIcon();
        offsetFromImage = getOffsetFromImage(false);
        imageLeft = 18;
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        imageView.setColorFilter(null);
        if (drawable instanceof RLottieDrawable) {
            imageView.setAnimation((RLottieDrawable) drawable);
        } else {
            imageView.setImageDrawable(drawable);
        }
        imageView.setVisibility(VISIBLE);
        valueTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        imageView.setPadding(0, dp(6), 0, 0);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndValueAndIcon(CharSequence text, CharSequence value, Drawable drawable, boolean divider) {
        setTextAndValueAndIcon(text, value, false, drawable, divider);
    }

    public void setTextAndValueAndIcon(CharSequence text, CharSequence value, boolean animated, Drawable drawable, boolean divider) {
        animated = animated && !TextUtils.isEmpty(value) && valueTransition.canChangeText(this, text);
        resetColorfulIcon();
        offsetFromImage = getOffsetFromImage(false);
        imageLeft = 18;
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = value, animated);
        valueSpoilersTextView.setVisibility(GONE);
        imageView.setColorFilter(null);
        if (drawable instanceof RLottieDrawable) {
            imageView.setAnimation((RLottieDrawable) drawable);
        } else {
            imageView.setImageDrawable(drawable);
        }
        imageView.setVisibility(VISIBLE);
        valueTextView.setVisibility(VISIBLE);
        valueImageView.setVisibility(GONE);
        imageView.setPadding(0, dp(6), 0, 0);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setOffsetFromImage(int value) {
        offsetFromImage = value;
    }

    public void setImageLeft(int imageLeft) {
        this.imageLeft = imageLeft;
    }

    public void setTextAndValue(CharSequence text, CharSequence value, boolean divider) {
        setTextAndValue(text, value, false, divider);
    }

    public void setTextAndValue(CharSequence text, CharSequence value, boolean animated, boolean divider) {
        animated = animated && !TextUtils.isEmpty(value) && valueTransition.canChangeText(this, text);
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueText = value;
        valueTextView.setText(valueText == null ? null : TextUtils.ellipsize(valueText, valueTextView.getPaint(), AndroidUtilities.displaySize.x / 2.5f, TextUtils.TruncateAt.END), animated);
        valueTextView.setVisibility(VISIBLE);
        valueSpoilersTextView.setVisibility(GONE);
        imageView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setValue(CharSequence value, boolean animated) {
        valueText = value;
        animated = animated && !TextUtils.isEmpty(value) && valueTransition.canChangeText(this, textView.getText());
        valueTextView.setText(value == null ? "" : TextUtils.ellipsize(value, valueTextView.getPaint(), AndroidUtilities.displaySize.x / 2.5f, TextUtils.TruncateAt.END), animated);
    }

    public void setTextAndValueAndColorfulIcon(String text, CharSequence value, boolean animated, int resId, int colorTop, int colorBottom, boolean divider) {
        animated = animated && !TextUtils.isEmpty(value) && valueTransition.canChangeText(this, text);
        valueText = value;
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(value == null ? "" : TextUtils.ellipsize(value, valueTextView.getPaint(), AndroidUtilities.displaySize.x / 2.5f, TextUtils.TruncateAt.END), animated);
        valueTextView.setVisibility(VISIBLE);
        valueSpoilersTextView.setVisibility(GONE);
        setColorfulIcon(colorTop, colorBottom, resId);
        valueImageView.setVisibility(GONE);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndCheckAndColorfulIcon(CharSequence text, boolean checked, int resId, int color, boolean divider) {
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        setColorfulIcon(color, resId);
        if (checkBox == null) {
            checkBox = new Switch(getContext(), resourcesProvider);
            checkBox.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
            addView(checkBox, LayoutHelper.createFrame(37, 20, (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL, 22, 0, 22, 0));
        }
        if (checkBox != null) {
            checkBox.setVisibility(VISIBLE);
            checkBox.setChecked(checked, false);
        }
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndSpoilersValueAndIcon(String text, CharSequence value, int resId, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueSpoilersTextView.setVisibility(VISIBLE);
        valueSpoilersTextView.setText(value);
        valueTextView.setText(valueText = null, false);
        valueTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        imageView.setVisibility(VISIBLE);
        imageView.setTranslationX(0);
        imageView.setTranslationY(0);
        imageView.setPadding(0, dp(7), 0, 0);
        setRowImage(resId);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndSpoilersValueAndColorfulIcon(String text, CharSequence value, int resId, int color, boolean divider) {
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueSpoilersTextView.setVisibility(VISIBLE);
        valueSpoilersTextView.setText(value);
        valueTextView.setVisibility(GONE);
        setColorfulIcon(color, resId);
        valueImageView.setVisibility(GONE);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndValueAndIcon(CharSequence text, CharSequence value, int resId, boolean divider) {
        setTextAndValueAndIcon(text, value, false, resId, divider);
    }

    public void setTextAndValueAndIcon(CharSequence text, CharSequence value, boolean animated, int resId, boolean divider) {
        animated = animated && !TextUtils.isEmpty(value) && valueTransition.canChangeText(this, text);
        valueText = value;
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        imageView.setVisibility(VISIBLE);
        if (value != null) {
            int availableWidth = (int) Math.max(1, AndroidUtilities.displaySize.x - (dp(offsetFromImage) + HintView2.measureCorrectly(text, textView.getTextPaint()) + dp(16)));
            valueTextView.setText(value == null ? "" : TextUtils.ellipsize(value, valueTextView.getPaint(), availableWidth, TextUtils.TruncateAt.END), animated);
        } else {
            valueTextView.setText("", animated);
        }
        valueTextView.setVisibility(VISIBLE);
        valueSpoilersTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        imageView.setTranslationX(0);
        imageView.setTranslationY(0);
        imageView.setPadding(0, dp(7), 0, 0);
        setRowImage(resId);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public static CharSequence applyNewSpan(CharSequence str) {
        return applyNewSpan(str, false);
    }
    public static CharSequence applyNewSpanTimed(CharSequence str, int since) {
        if (ConnectionsManager.getInstance(UserConfig.selectedAccount).getCurrentTime() - since > 4 * 7 * 24 * 60 * 60)
            return str;
        return applyNewSpan(str);
    }
    public static CharSequence applyNewSpan(CharSequence str, boolean usePaintAlpha) {
        SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder(str);
        spannableStringBuilder.append("  d");
        FilterCreateActivity.NewSpan span = new FilterCreateActivity.NewSpan(10);
        span.usePaintAlpha = usePaintAlpha;
        span.setColor(Theme.getColor(Theme.key_premiumGradient1));
        spannableStringBuilder.setSpan(span, spannableStringBuilder.length() - 1, spannableStringBuilder.length(), 0);
        return spannableStringBuilder;
    }

    private void setRowImage(int resId) {
        imageView.setImageResource(resId);
        if (settingsIcons && SettingsIcon.hasProfile(resId)) {
            plainSettingsIcon = true;
            imageView.setPadding(0, 0, 0, 0);
            SettingsIcon.fit(imageView, resId, SettingsIcon.appliedPack(getContext().getResources()), 24);
        }
    }

    public TextCell useSettingsIcons() {
        settingsIcons = true;
        return this;
    }

    public void setColorfulIcon(int color, int resId) {
        setColorfulIcon(color, color, resId);
    }

    public void setColorfulIcon(int colorTop, int colorBottom, int resId) {
        colorfulIconTop = colorTop;
        colorfulIconBottom = colorBottom;

        offsetFromImage = getOffsetFromImage(true);
        imageView.setVisibility(VISIBLE);
        int inset = settingsIcons ? (dp(28) - dp(24)) / 2 : dp(2);
        imageView.setPadding(inset, inset, inset, inset);
        if (settingsIcons) {
            plainSettingsIcon = false;
            imageView.setTranslationX(0);
            SettingsIcon.set(imageView, resId, 28);
        } else {
            imageView.setTranslationX(dp(LocaleController.isRTL ? 0 : -3));
            imageView.setImageResource(resId);
        }
        iconKeyColors = false;
        colorfulIconBackground = new SettingsActivity.SettingCell.Background();
        imageView.setBackground(colorfulIconBackground);
        updateColorfulIconColors();
    }

    private void updateColorfulIconColors() {
        colorfulIconBackground.setColor(
                app.nimarkogram.messenger.utils.ui.MonetHelper.getSettingsIconBackgroundColor(colorfulIconTop),
                app.nimarkogram.messenger.utils.ui.MonetHelper.getSettingsIconBackgroundColor(colorfulIconBottom));
        colorfulIconBackground.setDrawBorder(resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark());
        imageView.setColorFilter(new PorterDuffColorFilter(
                app.nimarkogram.messenger.utils.ui.MonetHelper.getSettingsIconForegroundColor(Color.WHITE),
                PorterDuff.Mode.SRC_IN));
    }

    private void resetColorfulIcon() {
        if (plainSettingsIcon) {
            plainSettingsIcon = false;
            SettingsIcon.reset(imageView, ImageView.ScaleType.CENTER);
        }
        if (colorfulIconBackground == null) {
            return;
        }
        colorfulIconBackground = null;
        if (settingsIcons) {
            SettingsIcon.reset(imageView, ImageView.ScaleType.CENTER);
        }
        imageView.setBackground(null);
        imageView.setTranslationX(0);
        imageView.setTranslationY(0);
        imageView.setPadding(0, dp(7), 0, 0);
        int key = imageView.getTag() instanceof Integer ? (int) imageView.getTag() : defaultIconColorKey;
        int color = Theme.getColor(key, resourcesProvider);
        if (key != Theme.key_dialogIcon && key != Theme.key_windowBackgroundWhiteGrayIcon) {
            color = processColor(color);
        }
        ThemeBind.colorFilter(imageView, key, resourcesProvider, PorterDuff.Mode.SRC_IN);
        if (key != Theme.key_dialogIcon && key != Theme.key_windowBackgroundWhiteGrayIcon) {
            imageView.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        }
        iconKeyColors = imageView.getTag() instanceof Integer;
    }

    public void setTextAndCheck(CharSequence text, boolean checked, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        imageView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        needDivider = divider;
        if (checkBox != null) {
            checkBox.setVisibility(VISIBLE);
            checkBox.setChecked(checked, false);
        }
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndCheckAndIcon(CharSequence text, boolean checked, int resId, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        if (checkBox != null) {
            checkBox.setVisibility(VISIBLE);
            checkBox.setChecked(checked, false);
        }
        if (resId != 0) {
            imageView.setVisibility(VISIBLE);
            imageView.setPadding(0, dp(7), 0, 0);
            setRowImage(resId);
        } else {
            imageView.setVisibility(GONE);
        }
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndCheckAndIcon(String text, boolean checked, Drawable resDrawable, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        valueImageView.setVisibility(GONE);
        if (checkBox != null) {
            checkBox.setVisibility(VISIBLE);
            checkBox.setChecked(checked, false);
        }
        imageView.setVisibility(VISIBLE);
        imageView.setPadding(0, dp(7), 0, 0);
        imageView.setImageDrawable(resDrawable);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setValueImageAlignedToValue(boolean value) {
        if (valueImageAlignedToValue != value) {
            valueImageAlignedToValue = value;
            requestLayout();
        }
    }

    public void setTextAndValueDrawable(CharSequence text, Drawable drawable, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        valueImageView.setVisibility(VISIBLE);
        valueImageView.setImageDrawable(drawable);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        imageView.setVisibility(GONE);
        imageView.setPadding(0, dp(7), 0, 0);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        if (emojiDrawable != null) {
            emojiDrawable.set((Drawable) null, false);
        }
    }

    public void setTextAndSticker(CharSequence text, TLRPC.Document document, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        valueImageView.setVisibility(GONE);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        imageView.setVisibility(GONE);
        imageView.setPadding(0, dp(7), 0, 0);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        setValueSticker(document);
    }

    public void setTextAndSticker(CharSequence text, String localPath, boolean divider) {
        resetColorfulIcon();
        imageLeft = getDefaultImageLeft();
        offsetFromImage = getOffsetFromImage(false);
        textView.setText(text);
        textView.setRightDrawable(null);
        valueTextView.setText(valueText = null, false);
        valueImageView.setVisibility(GONE);
        valueTextView.setVisibility(GONE);
        valueSpoilersTextView.setVisibility(GONE);
        imageView.setVisibility(GONE);
        imageView.setPadding(0, dp(7), 0, 0);
        needDivider = divider;
        setWillNotDraw(!needDivider);
        if (checkBox != null) {
            checkBox.setVisibility(GONE);
        }
        setValueSticker(localPath);
    }

    public void setValueSticker(TLRPC.Document document) {
        if (emojiDrawable == null) {
            emojiDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(this, dp(30));
            if (attached) {
                emojiDrawable.attach();
            }
        }
        emojiDrawable.set(document, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES_LARGE, true);
        invalidate();
    }

    public void setValueSticker(String path) {
        if (emojiDrawable == null) {
            emojiDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(this, dp(30));
            if (attached) {
                emojiDrawable.attach();
            }
        }
        ImageReceiver imageReceiver = new ImageReceiver(this);
        if (isAttachedToWindow()) {
            imageReceiver.onAttachedToWindow();
        }
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                imageReceiver.onAttachedToWindow();
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                imageReceiver.onDetachedFromWindow();
            }
        });
        imageReceiver.setImage(path, "30_30", null, null, 0);
        emojiDrawable.set(new Drawable() {
            @Override
            public void draw(@NonNull Canvas canvas) {
                imageReceiver.setImageCoords(getBounds());
                imageReceiver.draw(canvas);
            }

            @Override
            public void setAlpha(int alpha) {
                imageReceiver.setAlpha(alpha / (float) 0xFF);
            }

            @Override
            public void setColorFilter(@Nullable ColorFilter colorFilter) {
                imageReceiver.setColorFilter(colorFilter);
            }

            @Override
            public int getOpacity() {
                return PixelFormat.TRANSPARENT;
            }

            @Override
            public int getIntrinsicWidth() {
                return dp(30);
            }

            @Override
            public int getIntrinsicHeight() {
                return dp(30);
            }
        }, true);
        invalidate();
    }

    private boolean compactLayout;

    public void setCompactLayout(boolean compact) {
        compactLayout = compact;
    }

    protected int getDefaultImageLeft() {
        return compactLayout ? 16 : 21;
    }

    protected int getOffsetFromImage(boolean colourful) {
        if (compactLayout) {
            return colourful ? 52 : 58;
        }
        return colourful ? 65 : 71;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            Paint paint = resourcesProvider != null ? resourcesProvider.getPaint(Theme.key_paint_divider) : null;
            if (paint == null) {
                paint = Theme.dividerPaint;
            }
            final int dividerLeft = dp(imageView.getVisibility() == VISIBLE ? (inDialogs ? 72 : offsetFromImage) : leftPadding);
            canvas.drawLine(LocaleController.isRTL ? 0 : dividerLeft, getMeasuredHeight() - 1, getMeasuredWidth() - (LocaleController.isRTL ? dividerLeft : 0), getMeasuredHeight() - 1, paint);
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        CharSequence text = textView.getText();
        if (!TextUtils.isEmpty(text)) {
            final CharSequence valueText = valueTextView.getText();
            if (!TextUtils.isEmpty(valueText)) {
                text = TextUtils.concat(text, ": ", valueText);
            }
        }
        if (checkBox != null) {
            info.setClassName("android.widget.Switch");
            info.setCheckable(true);
            info.setChecked(checkBox.isChecked());
            StringBuilder sb = new StringBuilder();
            sb.append(textView.getText());
            if (!TextUtils.isEmpty(valueTextView.getText())) {
                sb.append('\n');
                sb.append(valueTextView.getText());
            }
            info.setContentDescription(sb);
        } else {
            if (!TextUtils.isEmpty(text)) {
                info.setText(text);
            }
        }
        info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    public void setNeedDivider(boolean needDivider) {
        if (this.needDivider != needDivider) {
            this.needDivider = needDivider;
            setWillNotDraw(!needDivider);
            invalidate();
        }
    }

    public void setChecked(boolean checked) {
        checkBox.setChecked(checked, true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (emojiDrawable != null) {
            emojiDrawable.attach();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        valueTransition.reset();
        if (emojiDrawable != null) {
            emojiDrawable.detach();
        }
    }

    public void setDrawLoading(boolean drawLoading, int size, boolean animated) {
        valueTransition.loading(this, textView.getText(), drawLoading, size, animated);
    }

    public void resetValuePresentation() {
        valueTransition.reset();
    }

    public void revealValueOnFirstDraw() {
        valueTransition.revealOnFirstDraw();
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (child == valueTextView || child == valueSpoilersTextView) {
            float alpha = valueTransition.valueOpacity() * (emojiDrawable == null ? 1f : 1f - emojiDrawable.isNotEmpty());
            if (alpha <= 0f) return false;
            if (alpha < 1f) {
                int save = canvas.saveLayerAlpha(child.getLeft(), child.getTop(), child.getRight(), child.getBottom(), Math.round(alpha * 255));
                boolean more = super.drawChild(canvas, child, drawingTime);
                canvas.restoreToCount(save);
                return more;
            }
        }
        return super.drawChild(canvas, child, drawingTime);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        boolean hasValue = valueTextView.getVisibility() == VISIBLE && !TextUtils.isEmpty(valueTextView.getText())
                || valueSpoilersTextView.getVisibility() == VISIBLE && !TextUtils.isEmpty(valueSpoilersTextView.getText());
        valueTransition.draw(this, canvas, textView.getText(), hasValue, 21, resourcesProvider);
        super.dispatchDraw(canvas);
        if (emojiDrawable != null) {
            updateEmojiBounds();
            emojiDrawable.draw(canvas);
        }
    }

    public void setSubtitle(CharSequence charSequence) {
        if (!TextUtils.isEmpty(charSequence)) {
            subtitleView.setVisibility(View.VISIBLE);
            subtitleView.setText(charSequence);
        } else {
            subtitleView.setVisibility(View.GONE);
        }
    }

    public void setCheckBoxIcon(int icon) {
        if (checkBox != null) checkBox.setIcon(icon);
    }

    public void setEnabled(boolean value, ArrayList<Animator> animators) {
        super.setEnabled(value);
        if (animators != null) {
            if (textView != null) animators.add(ObjectAnimator.ofFloat(textView, View.ALPHA, value ? 1.0f : 0.5f));
            if (subtitleView != null) animators.add(ObjectAnimator.ofFloat(subtitleView, View.ALPHA, value ? 1.0f : 0.5f));
            if (valueTextView != null) animators.add(ObjectAnimator.ofFloat(valueTextView, View.ALPHA, value ? 1.0f : 0.5f));
            if (valueSpoilersTextView != null) animators.add(ObjectAnimator.ofFloat(valueSpoilersTextView, View.ALPHA, value ? 1.0f : 0.5f));
            if (imageView != null) animators.add(ObjectAnimator.ofFloat(imageView, View.ALPHA, value ? 1.0f : 0.5f));
            if (checkBox != null) animators.add(ObjectAnimator.ofFloat(checkBox, View.ALPHA, value ? 1.0f : 0.5f));
            if (valueImageView != null) animators.add(ObjectAnimator.ofFloat(valueImageView, View.ALPHA, value ? 1.0f : 0.5f));
        } else {
            if (textView != null) textView.setAlpha(value ? 1.0f : 0.5f);
            if (subtitleView != null) subtitleView.setAlpha(value ? 1.0f : 0.5f);
            if (valueTextView != null) valueTextView.setAlpha(value ? 1.0f : 0.5f);
            if (valueSpoilersTextView != null) valueSpoilersTextView.setAlpha(value ? 1.0f : 0.5f);
            if (imageView != null) imageView.setAlpha(value ? 1.0f : 0.5f);
            if (checkBox != null) checkBox.setAlpha(value ? 1.0f : 0.5f);
            if (valueImageView != null) valueImageView.setAlpha(value ? 1.0f : 0.5f);
        }
    }
}
