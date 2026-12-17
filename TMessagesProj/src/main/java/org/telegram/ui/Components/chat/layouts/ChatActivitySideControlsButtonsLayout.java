/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components.chat.layouts;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.os.Build;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Components.chat.buttons.ChatActivityBlurredRoundPageDownButton;

import me.vkryl.android.AnimatorUtils;
import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

@SuppressLint("ViewConstructor")
public class ChatActivitySideControlsButtonsLayout extends FrameLayout implements FactorAnimator.Target {
    public static final int BUTTON_ATTACH = 0;
    public static final int BUTTON_PAGE_DOWN = 1;
    public static final int BUTTON_MENTION = 2;
    public static final int BUTTON_REACTIONS = 3;
    public static final int BUTTON_POLL_VOTES = 4;
    public static final int BUTTON_SEARCH_DOWN = 5;
    public static final int BUTTON_SEARCH_UP = 6;

    private static final int BUTTONS_COUNT = 7;
    public static final int ATTACH_BUTTON_SIZE_DP = 50;

    private static final int ANIMATOR_ID_VISIBILITY = 1;
    private static final int ANIMATOR_ID_COUNTER_VISIBILITY = 2;

    private static final @DrawableRes int[] buttonIcons = new int[] {
        R.drawable.msg_input_attach2,
        R.drawable.pagedown,
        R.drawable.mentionbutton,
        R.drawable.reactionbutton,
        R.drawable.menu_poll_notify,
        R.drawable.pagedown,
        R.drawable.pagedown
    };

    private final String[] buttonDescriptions = new String[] {
        LocaleController.getString(R.string.AttachMenu),
        LocaleController.getString(R.string.AccDescrPageDown),
        LocaleController.getString(R.string.AccDescrMentionDown),
        LocaleController.getString(R.string.AccDescrReactionMentionDown),
        LocaleController.getString(R.string.AccDescrPollVotesMentionDown),
        LocaleController.getString(R.string.AccDescrSearchPrev),
        LocaleController.getString(R.string.AccDescrSearchNext)
    };

    private final Theme.ResourcesProvider resourcesProvider;
    private final BlurredBackgroundColorProvider colorProvider;
    private final BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableViewFactory;
    private final ButtonHolder[] buttonHolders = new ButtonHolder[BUTTONS_COUNT];
    private final ButtonPendingState[] pendingStates = new ButtonPendingState[BUTTONS_COUNT];

    private ButtonOnClickListener onClickListener;
    private ButtonOnLongClickListener onLongClickListener;
    private float searchButtonsViewportTop = Float.NEGATIVE_INFINITY;
    private final View.AccessibilityDelegate searchButtonAccessibility = new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            if (!isSearchButtonExposed(host)) {
                info.setVisibleToUser(false);
                info.setClickable(false);
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            }
        }

        @Override
        public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
            if ((action == AccessibilityNodeInfo.ACTION_CLICK || action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
                    && !isSearchButtonExposed(host)) {
                return false;
            }
            return super.performAccessibilityAction(host, action, arguments);
        }
    };

    public ChatActivitySideControlsButtonsLayout(@NonNull Context context,
                                            Theme.ResourcesProvider resourcesProvider,
                                            BlurredBackgroundColorProvider colorProvider,
                                            BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableViewFactory) {
        super(context);
        this.blurredBackgroundDrawableViewFactory = blurredBackgroundDrawableViewFactory;
        this.colorProvider = colorProvider;
        this.resourcesProvider = resourcesProvider;
    }

    private int gravity = Gravity.LEFT | Gravity.BOTTOM;
    public void setGravity(int gravity) {
        this.gravity = gravity;
    }

    public void setSearchButtonsViewportTop(float top) {
        searchButtonsViewportTop = top;
        updateSearchButtonsAccessibility();
    }

    private boolean isSearchButtonExposed(View button) {
        final int height = button.getHeight();
        if (height <= 0) {
            return true;
        }
        final float pivot = button.getPivotY();
        final float bottom = getY() + button.getY() + pivot + (height - pivot) * button.getScaleY();
        return bottom > searchButtonsViewportTop;
    }

    private void updateSearchButtonsAccessibility() {
        updateSearchButtonAccessibility(buttonHolders[BUTTON_SEARCH_DOWN]);
        updateSearchButtonAccessibility(buttonHolders[BUTTON_SEARCH_UP]);
    }

    private void updateSearchButtonAccessibility(ButtonHolder holder) {
        if (holder == null || holder.button.getVisibility() != VISIBLE) {
            return;
        }
        final int importance = isSearchButtonExposed(holder.button)
                ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
        if (holder.button.getImportantForAccessibility() != importance) {
            holder.button.setImportantForAccessibility(importance);
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updateSearchButtonsAccessibility();
    }

    public void setOnClickListener(ButtonOnClickListener onClickListener) {
        this.onClickListener = onClickListener;
    }

    public void setOnLongClickListener(ButtonOnLongClickListener onLongClickListener) {
        this.onLongClickListener = onLongClickListener;
    }

    public boolean getButtonLocationInWindow(final int buttonId, int[] loc) {
        final ButtonHolder holder = buttonHolders[buttonId];
        if (holder != null) {
            holder.button.getLocationInWindow(loc);
            return true;
        }
        return false;
    }

    public void updateColors() {
        for (ButtonHolder holder : buttonHolders) {
            if (holder != null) {
                holder.button.updateColors();
            }
        }
    }

    private static boolean usesPageDownMotion(int buttonId) {
        return buttonIcons[buttonId] == R.drawable.pagedown || buttonId == BUTTON_REACTIONS;
    }

    private static boolean canAnimateButton(int buttonId) {
        return !usesPageDownMotion(buttonId) || SharedConfig.animationsEnabled()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    public void showButton(final int buttonId, boolean show, boolean animated) {
        if (buttonHolders[buttonId] == null && !show) {
            return;
        }

        final ButtonHolder holder = getOrCreateButtonHolder(buttonId);
        final boolean animate = animated && canAnimateButton(buttonId);
        holder.visibilityAnimator.setValue(show, animate);
    }

    public void setButtonCount(final int buttonId, int count, boolean animated) {
        getOrCreatePendingState(buttonId).count = count;
        final ButtonHolder holder = buttonHolders[buttonId];
        if (holder != null) {
            final boolean animate = animated && canAnimateButton(buttonId);
            holder.button.setCount(count, animate);
            holder.counterVisibilityAnimator.setValue(count > 0, animate);
        }
    }

    public void setButtonLoading(final int buttonId, boolean loading, boolean animated) {
        getOrCreatePendingState(buttonId).loading = loading;
        final ButtonHolder holder = buttonHolders[buttonId];
        if (holder != null) {
            holder.button.showLoading(loading, animated);
        }
    }

    public boolean isButtonVisible(final int buttonId) {
        final ButtonHolder holder = getButtonHolder(buttonId);

        return holder != null && holder.visibilityAnimator.getValue();
    }

    public void setButtonEnabled(final int buttonId, boolean enabled, boolean animated) {
        getOrCreatePendingState(buttonId).enabled = enabled;
        final ButtonHolder holder = buttonHolders[buttonId];
        if (holder != null) {
            holder.button.setEnabled(enabled, animated);
        }
    }


    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        final int buttonId = id >> 16;
        final int animatorId = id & 0xFFFF;
        if (buttonId < 0 || buttonId >= buttonHolders.length || buttonHolders[buttonId] == null) {
            return;
        }

        if (animatorId == ANIMATOR_ID_VISIBILITY || animatorId == ANIMATOR_ID_COUNTER_VISIBILITY) {
            checkButtonsPositionsAndVisibility();
        }
    }

    private void checkButtonsPositionsAndVisibility() {
        float totalHeight = 0;

        for (int buttonId = 0; buttonId < buttonHolders.length; buttonId++) {
            ButtonHolder holder = buttonHolders[buttonId];

            if (holder == null) {
                continue;
            }

            final float visibility = holder.visibilityAnimator.getFloatValue();
            final float counterVisibility = holder.counterVisibilityAnimator.getFloatValue();

            holder.button.setVisibility(visibility > 0 ? VISIBLE : GONE);
            holder.button.setAlpha(visibility);
            final boolean pageDownMotion = usesPageDownMotion(buttonId);
            final float scale = lerp(pageDownMotion ? 0.86f : 0.7f, 1f, visibility);
            holder.button.setScaleX(scale);
            holder.button.setScaleY(scale);
            if (buttonId != BUTTON_ATTACH) {
                holder.button.setTranslationY(dp(pageDownMotion ? 12 : 80) * (1f - visibility) - totalHeight);
            }

            final int height = dp(44);
            final int gap = dp(10 + 10 * counterVisibility);

            totalHeight += (height + gap) * visibility;
        }
        updateSearchButtonsAccessibility();
    }



    private ButtonPendingState getOrCreatePendingState(final int buttonId) {
        if (pendingStates[buttonId] == null) {
            pendingStates[buttonId] = new ButtonPendingState();
        }
        return pendingStates[buttonId];
    }

    @Nullable
    private ButtonHolder getButtonHolder(final int buttonId) {
        if (buttonId < 0 || buttonId >= buttonHolders.length) {
            return null;
        }

        return buttonHolders[buttonId];
    }

    private ButtonHolder getOrCreateButtonHolder(final int buttonId) {
        if (buttonHolders[buttonId] == null) {

            final BoolAnimator visibilityAnimator = new BoolAnimator(
                (buttonId << 16) | ANIMATOR_ID_VISIBILITY, this,
                buttonId == BUTTON_ATTACH ? CubicBezierInterpolator.EASE_OUT_QUINT : AnimatorUtils.DECELERATE_INTERPOLATOR,
                buttonId == BUTTON_ATTACH ? 300 : 280
            );

            final BoolAnimator counterVisibilityAnimator = new BoolAnimator(
                (buttonId << 16) | ANIMATOR_ID_COUNTER_VISIBILITY, this,
                buttonId == BUTTON_ATTACH ? CubicBezierInterpolator.EASE_OUT_QUINT : AnimatorUtils.DECELERATE_INTERPOLATOR,
                buttonId == BUTTON_ATTACH ? 300 : 280);

            int size = 56, iconSize = buttonIcons[buttonId] == R.drawable.pagedown ? 24 : 48;
            if (buttonId == BUTTON_ATTACH) {
                size = ATTACH_BUTTON_SIZE_DP;
                iconSize = 32;
            }
            final ChatActivityBlurredRoundPageDownButton button = ChatActivityBlurredRoundPageDownButton.create(
                getContext(),
                size, iconSize,
                resourcesProvider,
                blurredBackgroundDrawableViewFactory,
                colorProvider,
                buttonIcons[buttonId]
            );

            button.setPivotX(dp(size / 2f));
            button.setPivotY(dp(size / 2f + 8));
            button.setVisibility(GONE);
            button.setContentDescription(buttonDescriptions[buttonId]);
            if (buttonId == BUTTON_SEARCH_DOWN || buttonId == BUTTON_SEARCH_UP) {
                button.setAccessibilityDelegate(searchButtonAccessibility);
            }
            button.setOnClickListener(v -> {
                if (onClickListener != null) {
                    onClickListener.onClick(buttonId, v);
                }
            });
            button.setOnLongClickListener(v -> {
                if (onLongClickListener != null) {
                    return onLongClickListener.onLongClick(buttonId, v);
                }
                return false;
            });

            if (buttonId == BUTTON_SEARCH_UP) {
                button.reverseIconByY();
            }
            if (buttonId == BUTTON_PAGE_DOWN || buttonId == BUTTON_REACTIONS) {
                button.reverseCounter();
            }

            addView(button, LayoutHelper.createFrame(size, size + 8, gravity));

            buttonHolders[buttonId] = new ButtonHolder(button, visibilityAnimator, counterVisibilityAnimator);

            final ButtonPendingState pending = pendingStates[buttonId];
            if (pending != null) {
                button.setCount(pending.count, false);
                visibilityAnimator.setValue(false, false);
                counterVisibilityAnimator.setValue(pending.count > 0, false);
                button.showLoading(pending.loading, false);
                button.setEnabled(pending.enabled, false);
            }

            checkButtonsPositionsAndVisibility();
        }

        return buttonHolders[buttonId];
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    private static class ButtonHolder {
        public final ChatActivityBlurredRoundPageDownButton button;
        public final BoolAnimator visibilityAnimator;
        public final BoolAnimator counterVisibilityAnimator;

        private ButtonHolder(ChatActivityBlurredRoundPageDownButton button, BoolAnimator visibilityAnimator, BoolAnimator counterVisibilityAnimator) {
            this.button = button;
            this.visibilityAnimator = visibilityAnimator;
            this.counterVisibilityAnimator = counterVisibilityAnimator;
        }
    }

    private static class ButtonPendingState {
        public int count = 0;
        public boolean loading = false;
        public boolean enabled = true;
    }
}
