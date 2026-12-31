/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.chat.layouts;

import android.graphics.PorterDuffColorFilter;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Components.chat.buttons.ChatActivityBlurredRoundButton;

import me.vkryl.android.AnimatorUtils;
import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.AppResourcesHelper;

@SuppressLint("ViewConstructor")
public class ChatActivityActionsButtonsLayout extends LinearLayout {
    private final Theme.ResourcesProvider resourcesProvider;
    private final boolean forwardOnly;

    private final ButtonHolder replyButton = new ButtonHolder();
    private final ButtonHolder forwardButton = new ButtonHolder();

    private boolean noForwards;

    public ChatActivityActionsButtonsLayout(@NonNull Context context,
                                            Theme.ResourcesProvider resourcesProvider,
                                            BlurredBackgroundColorProvider colorProvider,
                                            BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableViewFactory) {
        this(context, resourcesProvider, colorProvider, blurredBackgroundDrawableViewFactory, false);
    }

    public ChatActivityActionsButtonsLayout(@NonNull Context context,
                                            Theme.ResourcesProvider resourcesProvider,
                                            BlurredBackgroundColorProvider colorProvider,
                                            BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableViewFactory,
                                            boolean forwardOnly) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.forwardOnly = forwardOnly;

        replyButton.button = ChatActivityBlurredRoundButton.create(
            context, blurredBackgroundDrawableViewFactory, colorProvider, resourcesProvider
        );
        replyButton.button.setOnClickListener(v -> {});
        ScaleStateListAnimator.apply(replyButton.button, .065f, 2f);

        forwardButton.button = ChatActivityBlurredRoundButton.create(
            context, blurredBackgroundDrawableViewFactory, colorProvider, resourcesProvider
        );
        forwardButton.button.setOnClickListener(v -> {});
        ScaleStateListAnimator.apply(forwardButton.button, .065f, 2f);

        int replyButtonIcon = AppResourcesHelper.getLeftActionButtonDrawable(noForwards);
        String replyButtonText = AppResourcesHelper.getLeftActionButtonText(noForwards);
        boolean replyIconLeft = AppConfig.actionsBarLeftButton != AppConfig.ACTIONS_LEFT_REPLY;

        addTextView(replyButton, replyButtonText, replyButtonIcon, replyIconLeft);
        addTextView(forwardButton, LocaleController.getString(R.string.Forward), R.drawable.input_forward, !replyIconLeft);

        setOrientation(HORIZONTAL);
        setClipChildren(false);

        if (forwardOnly) {
            addView(forwardButton.button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56));
        } else {
            addView(replyButton.button, LayoutHelper.createLinear(0, 56, 1f, 1, 0, -1, 0));
            addView(forwardButton.button, LayoutHelper.createLinear(0, 56, 1f, -1, 0, 1, 0));
        }
    }

    public void prepareForSettingsPreview() {
        for (ButtonHolder holder : new ButtonHolder[] {replyButton, forwardButton}) {
            TextView label = holder.textView;
            holder.button.setContentDescription(label.getText());
            if (holder == replyButton) {
                switch (AppConfig.actionsBarLeftButton) {
                    case AppConfig.ACTIONS_LEFT_SAVE_MESSAGE -> label.setText(LocaleController.getString(R.string.NM_ToSaved));
                    case AppConfig.ACTIONS_LEFT_DIRECT_SHARE -> label.setText(LocaleController.getString(R.string.ShareFile));
                    case AppConfig.ACTIONS_LEFT_FORWARD_WO_AUTHORSHIP -> {
                        String shortName = LocaleController.getString(R.string.NM_Without_Authorship);
                        if (!shortName.isEmpty()) label.setText(Character.toUpperCase(shortName.charAt(0)) + shortName.substring(1));
                    }
                }
            }
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setSelected(false);
            label.setFocusable(false);
            label.setSingleLine(false);
            label.setHorizontallyScrolling(false);
            label.setGravity(Gravity.CENTER);
            label.setIncludeFontPadding(false);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(16), 0, dp(16), 0);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                label.setAutoSizeTextTypeUniformWithConfiguration(11, 13, 1, TypedValue.COMPLEX_UNIT_DIP);
            }
        }
    }

    public void setReplyButtonOnClickListener(View.OnClickListener listener) {
        replyButton.button.setOnClickListener(listener);
    }

    public void setForwardButtonOnClickListener(View.OnClickListener listener) {
        forwardButton.button.setOnClickListener(listener);
    }

    public View getForwardButton() {
        return forwardButton.button;
    }

    private void addTextView(ButtonHolder button, String text, @DrawableRes int iconRes, boolean iconLeft) {
        TextView forwardButton = new TextView(getContext());
        forwardButton.setText(text);
        forwardButton.setGravity(Gravity.CENTER_VERTICAL);
        forwardButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        forwardButton.setPadding(AndroidUtilities.dp(21), 0, AndroidUtilities.dp(21), 0);
        forwardButton.setCompoundDrawablePadding(AndroidUtilities.dp(6));
        forwardButton.setTypeface(AndroidUtilities.bold());

        if (button == replyButton && AppConfig.actionsBarLeftButton != AppConfig.ACTIONS_LEFT_REPLY) {
            forwardButton.setSingleLine(true);
            forwardButton.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            forwardButton.setMarqueeRepeatLimit(-1);
            forwardButton.setHorizontallyScrolling(true);
            forwardButton.setFocusable(true);
            forwardButton.setFocusableInTouchMode(true);
            forwardButton.setSelected(true);
        }

        Drawable image = getContext().getResources().getDrawable(iconRes).mutate();
        forwardButton.setCompoundDrawablesWithIntrinsicBounds(iconLeft ? image : null, null, iconLeft ? null : image, null);

        button.textView = forwardButton;
        button.icon = image;
        applyColors(button);
        button.button.addView(forwardButton, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

    }

    public void showReplyButton(boolean visible, boolean animated) {
        replyButton.visibilityAnimator.setValue(visible, animated);
    }

    public void setReplyButtonEnabled(boolean enabled, boolean animated) {
        replyButton.enabledAnimator.setValue(enabled, animated);
        replyButton.button.setEnabled(enabled);
    }

    public void showForwardButton(boolean visible, boolean animated) {
        forwardButton.visibilityAnimator.setValue(visible, animated);
    }

    public void setForwardButtonEnabled(boolean enabled, boolean animated) {
        forwardButton.enabledAnimator.setValue(enabled, animated);
        forwardButton.button.setEnabled(enabled);
    }






    private void applyColors(ButtonHolder button) {
        final boolean primary = Theme.isCompactMode(resourcesProvider);
        final int text = Theme.getColor(primary ? Theme.key_windowBackgroundWhiteBlackText : Theme.key_glass_defaultText, resourcesProvider);
        final int icon = Theme.getColor(primary ? Theme.key_windowBackgroundWhiteBlackText : Theme.key_glass_defaultIcon, resourcesProvider);
        button.textView.setTextColor(text);
        button.icon.setColorFilter(new PorterDuffColorFilter(icon, PorterDuff.Mode.MULTIPLY));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        final boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        if (appliedDark == null || dark != appliedDark || Theme.isCompactMode(resourcesProvider) != appliedCompact) {
            appliedCompact = Theme.isCompactMode(resourcesProvider);
            appliedDark = dark;
            applyColors(replyButton);
            applyColors(forwardButton);
        }
        super.dispatchDraw(canvas);
    }

    private Boolean appliedDark;
    private boolean appliedCompact;

    public void updateColors() {
        applyColors(replyButton);
        applyColors(forwardButton);
        replyButton.button.updateColors();
        forwardButton.button.updateColors();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        checkButtonsPositionsAndVisibility();
    }

    private float totalVisibilityFactor;
    public void setTotalVisibilityFactor(float factor) {
        if (totalVisibilityFactor != factor) {
            totalVisibilityFactor = factor;
            checkButtonsPositionsAndVisibility();
        }
    }

    private void checkButtonsPositionsAndVisibility() {
        checkHolderPositionsAndVisibility(forwardButton);
        checkHolderPositionsAndVisibility(replyButton);
    }

    private void checkHolderPositionsAndVisibility(ButtonHolder holder) {
        final float visibility = totalVisibilityFactor * holder.visibilityAnimator.getFloatValue();
        final float offsetY = forwardOnly ? 0f : -dp(54) * (1f - visibility);
        float offsetX = forwardOnly ? 0f
                : getMeasuredWidth() / 2f * (1f - AnimatorUtils.DECELERATE_INTERPOLATOR.getInterpolation(visibility));
        if (holder == replyButton) {
            offsetX *= -1;
        }

        holder.button.setTranslationX(offsetX);
        holder.button.setTranslationY(offsetY);
        holder.button.setAlpha(forwardOnly ? holder.visibilityAnimator.getFloatValue() : visibility);
        holder.button.setVisibility(visibility > 0 ? VISIBLE : INVISIBLE);
    }

    private class ButtonHolder implements FactorAnimator.Target {
        public ChatActivityBlurredRoundButton button;
        public TextView textView;
        public Drawable icon;

        public BoolAnimator visibilityAnimator = new BoolAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320, true);
        public BoolAnimator enabledAnimator = new BoolAnimator(1, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320, true);

        @Override
        public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
            textView.setAlpha(lerp(0.5f, 1, enabledAnimator.getFloatValue()));
            checkHolderPositionsAndVisibility(this);
        }
    }

    public void setNoForwards(boolean b) {
        this.noForwards = b;
    }

    public void setReplyButtonOnLongClickListener(View.OnLongClickListener listener) {
        replyButton.button.setOnLongClickListener(listener);
    }

    public View getReplyButton() {
        return replyButton.button;
    }

    public void updateReplyButtonUI(String text, @DrawableRes int iconRes, boolean iconLeft) {
        updateButtonUI(replyButton, text, iconRes, iconLeft);
    }

    public void updateForwardButtonUI(String text, @DrawableRes int iconRes, boolean iconLeft) {
        updateButtonUI(forwardButton, text, iconRes, iconLeft);
    }

    private void updateButtonUI(ButtonHolder holder, String text, @DrawableRes int iconRes, boolean iconLeft) {
        if (holder.textView == null) return;

        holder.textView.setText(text);

        Drawable image = getContext().getResources().getDrawable(iconRes).mutate();
        ThemeBind.drawableColorFilter(this, image, Theme.key_glass_defaultIcon, resourcesProvider, PorterDuff.Mode.MULTIPLY);
        holder.textView.setCompoundDrawablesWithIntrinsicBounds(iconLeft ? image : null, null, iconLeft ? null : image, null);

        holder.textView.invalidate();
        holder.button.invalidate();
    }
}
