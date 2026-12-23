/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.view.HapticFeedbackConstants;
import org.telegram.ui.Components.GestureDetectorFixDoubleTap;
import org.telegram.messenger.AndroidUtilities;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.view.ViewCompat;

import org.telegram.messenger.MediaDataController;
import org.telegram.ui.Components.MessagePreviewCrossfade;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.MessageSwipeIndicator;
import org.telegram.ui.Components.Reactions.ReactionsEffectOverlay;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProviderThemed;
import org.telegram.ui.Components.chat.layouts.ChatActivityActionsButtonsLayout;
import org.telegram.utils.glass.source.GlassSourceColor;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.AppResourcesHelper;
import app.nimarkogram.messenger.utils.VibrateUtils;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class GesturePreview extends SettingsPreview {
    private final Result result;

    private static final class Result extends ChatActionCell {
        private final Theme.ResourcesProvider colors;
        private final AnimatedTextView.AnimatedTextDrawable label =
                new AnimatedTextView.AnimatedTextDrawable(true, false, false);
        private final android.graphics.Path background = new android.graphics.Path();
        private boolean singleLine;
        private int layoutWidth;
        private String action;
        private int oldHeight, newHeight;
        final MessagePreviewCrossfade fade = new MessagePreviewCrossfade(this, () -> {
            if (oldHeight != newHeight) requestLayout();
        });

        Result(Context context, BaseFragment owner) {
            super(context, false, owner.getResourceProvider(), false);
            colors = owner.getResourceProvider();
            label.setCallback(this);
            label.setStableBaseline(true);
            label.setGravity(Gravity.CENTER_HORIZONTAL);
            label.setAllowCancel(false);
            label.setAnimationProperties(.3f, 0, 250, CubicBezierInterpolator.EASE_OUT_QUINT);
        }

        private boolean fits(String text, int width) {
            Paint paint = getThemedPaint(Theme.key_paint_chatActionText);
            return text != null && text.indexOf('\n') < 0 && paint.measureText(text) <= width - dp(30);
        }

        void setAction(String text, boolean animated) {
            if (android.text.TextUtils.equals(action, text)) return;
            boolean nextSingle = fits(text, getWidth());
            boolean morph = singleLine && nextSingle && !fade.isRunning();
            oldHeight = getHeight();
            if (animated && action != null && getWidth() > 0 && !morph) {
                fade.capture(this::drawLabel, false);
            } else {
                fade.finish();
            }
            action = text;
            singleLine = nextSingle;
            setCustomText(text);
            if (singleLine) label.setText(text, animated && morph);
            else label.cancelAnimation();
            fade.start();
            if (!morph) requestLayout();
        }

        void finish() {
            fade.finish();
            label.cancelAnimation();
        }

        @Override protected boolean verifyDrawable(Drawable who) {
            return who == label || super.verifyDrawable(who);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            Paint paint = getThemedPaint(Theme.key_paint_chatActionText);
            if (layoutWidth != getMeasuredWidth() || label.getTextSize() != paint.getTextSize()
                    || label.getPaint().getTypeface() != paint.getTypeface()) {
                layoutWidth = getMeasuredWidth();
                finish();
                singleLine = fits(action, layoutWidth);
                label.setTypeface(paint.getTypeface());
                label.setTextSize(paint.getTextSize());
                label.setBounds(0, 0, layoutWidth, getMeasuredHeight());
                if (singleLine) label.setText(action, false);
            }
            newHeight = getMeasuredHeight();
            if (fade.isRunning() && oldHeight > 0 && oldHeight != newHeight) {
                int height = Math.round(oldHeight + (newHeight - oldHeight) * fade.getProgress());
                setMeasuredDimension(getMeasuredWidth(), resolveSize(height, heightSpec));
            }
        }

        private void drawLabel(Canvas canvas) {
            if (!singleLine) {
                super.draw(canvas);
                return;
            }
            int height = newHeight;
            float radius = Math.min(dp(11), height * .5f - dp(4));
            float half = label.getCurrentWidth() * .5f + dp(8);
            float cx = getWidth() * .5f;
            int parentHeight = getParent() instanceof View v ? v.getMeasuredHeight() : height;
            if (colors != null) colors.applyServiceShaderMatrix(getWidth(), parentHeight, 0, dp(4));
            else Theme.applyServiceShaderMatrix(getWidth(), parentHeight, 0, dp(4));
            background.rewind();
            background.addRoundRect(cx - half, dp(4), cx + half, height - dp(4), radius, radius,
                    android.graphics.Path.Direction.CW);
            canvas.drawPath(background, getThemedPaint(Theme.key_paint_chatActionBackground));
            if (hasGradientService()) {
                canvas.drawPath(background, getThemedPaint(Theme.key_paint_chatActionBackgroundDarken));
            }
            label.setTextColor(getThemedPaint(Theme.key_paint_chatActionText).getColor());
            label.setBounds(0, 0, getWidth(), height);
            int save = canvas.save();
            canvas.clipPath(background);
            label.draw(canvas);
            canvas.restoreToCount(save);
        }

        @Override public void draw(Canvas canvas) {
            if (fade.isRunning()) fade.draw(canvas, this::drawLabel);
            else drawLabel(canvas);
        }
    }

    private static final class ActionRow extends FrameLayout {
        final MessagePreviewCrossfade fade = new MessagePreviewCrossfade(this);

        ActionRow(Context context) {
            super(context);
        }

        void update(Runnable change, boolean animated) {
            if (animated && getChildCount() != 0) fade.capture(super::dispatchDraw, false);
            else fade.finish();
            change.run();
            fade.start();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            fade.draw(canvas, super::dispatchDraw);
        }
    }

    private static final class SampleRow extends PreviewMessageCell {
        SampleRow(Context context, BaseFragment owner) {
            super(context, owner.getCurrentAccount(), owner.getResourceProvider());
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && (event.getY() < 0 || event.getY() >= getHeight() + reactionHeightOffset())) return false;
            return super.dispatchTouchEvent(event);
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle arguments) {
            if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) return isClickable() && performClick();
            return super.performAccessibilityAction(action, arguments);
        }
    }

    private final GestureDetectorFixDoubleTap[] tapDetectors = new GestureDetectorFixDoubleTap[2];
    private float touchLeft, touchTop;
    private PreviewMessageCell touchedRow;
    private final VisibleReaction[] choices = new VisibleReaction[2];
    private MessageSwipeIndicator indicator;
    private final GlassSourceColor color = new GlassSourceColor();
    private final int timestamp = PreviewMessageCell.evening();
    private final ActionRow actionRow;
    private ChatActivityActionsButtonsLayout actions;
    private int currentButton = -1;
    private String doubleTapLabel, swipeLabel;
    private PreviewMessageCell sliding;
    private int startX, startY;
    private boolean swiping, pastThreshold;
    private int pointer = MotionEvent.INVALID_POINTER_ID;
    private final Runnable clearEffect = () -> ReactionsEffectOverlay.removeCurrent(fragment, true);
    private float offset;
    private ValueAnimator settle;
    private final Runnable restore = this::restoreMessage;

    public GesturePreview(Context context, BaseFragment owner, String tap, String swipe) {
        super(context, owner, owner.getParentLayout(),
                new SampleRow(context, owner), new SampleRow(context, owner));
        indicator = new MessageSwipeIndicator(this, owner.getResourceProvider());
        enableReactionTransitions();
        setPadding(dp(6), dp(6), dp(6), dp(6));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        result = new Result(context, owner);
        result.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(result, 0, LayoutHelper.createLinear(-1, -2, 0, 0, 0, 5));
        for (int i = 0; i < 2; i++) {
            bind(i);
            attachGestures(i);
        }
        actionRow = new ActionRow(context);
        addView(actionRow, LayoutHelper.createLinear(-1, -2, 0, 6, 0, 0));
        doubleTapLabel = tap;
        swipeLabel = swipe;
        refresh(tap, swipe, false);
        updateColors();
    }

    private void bind(int index) {
        VisibleReaction choice = choices[index];
        TLRPC.TL_message message = PreviewMessageCell.text(index + 1, timestamp + 60 * index, index == 1,
                getString(index == 0 ? R.string.NM_CP_Question : R.string.NM_CP_Early));
        ((PreviewMessageCell) getCells()[index]).bindReaction(message, choice);
    }

    public void setChooseLeftAction(Runnable choose) {
        actions.setReplyButtonOnLongClickListener(button -> {
            if (fragment.isPaused()) return false;
            choose.run();
            return true;
        });
    }

    private void buttons(boolean animated) {
        if (actions != null) {
            actionRow.update(() -> {
                boolean iconLeft = AppConfig.actionsBarLeftButton != AppConfig.ACTIONS_LEFT_REPLY;
                actions.updateReplyButtonUI(AppResourcesHelper.getLeftActionButtonText(false),
                        AppResourcesHelper.getLeftActionButtonDrawable(false), iconLeft);
                actions.updateForwardButtonUI(getString(R.string.Forward), R.drawable.input_forward, !iconLeft);
                actions.prepareForSettingsPreview();
            }, animated);
            currentButton = AppConfig.actionsBarLeftButton;
            return;
        }
        Theme.ResourcesProvider colors = fragment.getResourceProvider();
        BlurredBackgroundColorProviderThemed material = new BlurredBackgroundColorProviderThemed(
                colors, Theme.key_chat_messagePanelBackground) {
            @Override public int getStrokeColorTop() { return 0; }
            @Override public int getStrokeColorBottom() { return 0; }
        }.setReadableTextColors(Theme.key_glass_defaultText, Theme.key_glass_defaultIcon);
        material.setCompactOutlineKey(Theme.key_chat_compact_buttonGlassOutline);
        actions = new ChatActivityActionsButtonsLayout(getContext(), colors, material,
                new BlurredBackgroundDrawableViewFactory(color));
        actions.prepareForSettingsPreview();
        actions.setTotalVisibilityFactor(1f);
        actions.setReplyButtonOnClickListener(v -> showResult(AppResourcesHelper.getLeftActionButtonText(false)));
        actions.setForwardButtonOnClickListener(v -> showResult(getString(R.string.Forward)));
        actionRow.addView(actions, LayoutHelper.createFrame(-1, -2));
        currentButton = AppConfig.actionsBarLeftButton;
    }

    public void refresh(String tap, String swipe, boolean animated) {
        boolean buttonChanged = currentButton != AppConfig.actionsBarLeftButton || actions == null;
        boolean swipeChanged = !swipe.equals(swipeLabel);
        boolean tapChanged = !tap.equals(doubleTapLabel);
        for (int i = 0; i < getCells().length; i++) getCells()[i].setClickable(canDoubleTap(i));
        if (!buttonChanged && !swipeChanged && !tapChanged) return;
        cancelInput();
        stop();
        boolean animate = animated && canTransition();
        doubleTapLabel = tap;
        swipeLabel = swipe;
        if (buttonChanged) buttons(animate);
        if (tapChanged) {
            clearReaction(!animate);
            for (int i = 0; i < 2; ++i) if (choices[i] != null) {
                ((PreviewMessageCell) getCells()[i]).interruptReactionChange();
                choices[i] = null;
                bind(i);
                if (animate) ((PreviewMessageCell) getCells()[i]).animateReactionChange(fragment, null, null, null, false);
            }
        }
        String text = swipeChanged ? swipe : buttonChanged && animated ? AppResourcesHelper.getLeftActionButtonText(false) : tap;
        if (swipeChanged && animated) {
            showResult(text);
            demonstrateSwipe((PreviewMessageCell) getCells()[1]);
        } else {
            result.setAction(text, animate);
        }
    }

    private void showResult(String action) {
        result.setAction(action, canTransition());
        announceForAccessibility(action);
    }

    private static boolean canDoubleTap(int index) {
        return AppConfig.doubleTapAction != AppConfig.DTAP_NONE
                && (AppConfig.doubleTapAction != AppConfig.DTAP_EDIT || index != 0);
    }

    private void doubleTap(int index) {
        int tap = AppConfig.doubleTapAction;
        if (!canDoubleTap(index)) return;
        if (sliding != null) resetSlide();
        boolean react = tap == AppConfig.DTAP_REACTION || index == 0 && tap == AppConfig.DTAP_EDIT_OR_REACTION;
        if (react) {
            String emoji = MediaDataController.getInstance(fragment.getCurrentAccount()).getDoubleTapReaction();
            if (android.text.TextUtils.isEmpty(emoji)) return;
            toggleReaction(index, VisibleReaction.fromEmojicon(emoji));
            return;
        }
        VibrateUtils.performHaptic(getCells()[index], HapticFeedbackConstants.KEYBOARD_TAP);
        showResult(tap == AppConfig.DTAP_EDIT || tap == AppConfig.DTAP_EDIT_OR_REACTION
                ? getString(R.string.Edit) : doubleTapLabel);
    }

    private void toggleReaction(int index, VisibleReaction reaction) {
        PreviewMessageCell cell = (PreviewMessageCell) getCells()[index];
        choices[index] = reaction.equals(choices[index]) ? null : reaction;
        removeCallbacks(clearEffect);
        ReactionsEffectOverlay.removeCurrent(fragment, !canTransition());
        ((PreviewMessageCell) getCells()[1 - index]).cancelPendingEffect();
        if (canTransition()) cell.interruptReactionChange();
        else cell.stopReactionChange();
        bind(index);
        if (canTransition()) {
            cell.animateReactionChange(fragment, null, null, choices[index], false);
            if (choices[index] != null && !AppConfig.disableReactionAnim) postDelayed(clearEffect, 4000);
        }
        showResult(getString(R.string.Reactions));
    }

    private void attachGestures(int index) {
        PreviewMessageCell row = (PreviewMessageCell) getCells()[index];
        row.setDelegate(new ChatMessageCell.ChatMessageCellDelegate() {
            @Override public void didPressReaction(ChatMessageCell cell, TLRPC.ReactionCount reaction,
                                                   boolean longPress, float x, float y) {
                if (!longPress && choices[index] != null && !fragment.isPaused()
                        && choices[index].equals(VisibleReaction.fromTL(reaction.reaction))) {
                    toggleReaction(index, choices[index]);
                }
            }
        });
        row.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        row.setOnClickListener(v -> doubleTap(index));
        ViewCompat.addAccessibilityAction(row, getString(R.string.NM_MsgSlideAction), (v, args) -> {
            stop();
            MessageSwipeIndicator.thresholdHaptic(row);
            showResult(swipeLabel);
            demonstrateSwipe(row);
            return true;
        });
        GestureDetectorFixDoubleTap taps = new GestureDetectorFixDoubleTap(getContext(), new GestureDetectorFixDoubleTap.OnGestureListener() {
            @Override public boolean hasDoubleTap(MotionEvent e) {
                return canDoubleTap(index);
            }
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                row.performClick();
                return true;
            }
        });
        tapDetectors[index] = taps;
        taps.setIsLongpressEnabled(false);
        row.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                cancelDetector(tapDetectors[1 - index]);
                stop();
            }
            if (row.handleReactionTouch(event)) {
                if (action == MotionEvent.ACTION_DOWN) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    taps.onTouchEvent(cancel);
                    cancel.recycle();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                pointer = event.getPointerId(0);
                startX = (int) event.getRawX();
                startY = (int) event.getRawY();
            } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                taps.onTouchEvent(cancel);
                cancel.recycle();
                pointer = MotionEvent.INVALID_POINTER_ID;
                if (swiping) {
                    swiping = pastThreshold = false;
                    requestDisallowInterceptTouchEvent(false);
                    restoreMessage();
                }
                return true;
            } else if (pointer == MotionEvent.INVALID_POINTER_ID || event.getPointerId(0) != pointer) {
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                int dx = MessageSwipeIndicator.offset(event.getRawX(), startX);
                if (!swiping && MessageSwipeIndicator.starts(dx, Math.abs((int) event.getRawY() - startY))) {
                    requestDisallowInterceptTouchEvent(true);
                    swiping = true;
                    sliding = row;
                    startX = (int) event.getRawX();
                } else if (swiping) {
                    boolean reached = MessageSwipeIndicator.reached(dx);
                    if (reached && !pastThreshold) MessageSwipeIndicator.thresholdHaptic(row);
                    pastThreshold = reached;
                    applyOffset(dx);
                }
            } else if (action == MotionEvent.ACTION_UP) {
                pointer = MotionEvent.INVALID_POINTER_ID;
                if (swiping) {
                    swiping = false;
                    requestDisallowInterceptTouchEvent(false);
                    if (MessageSwipeIndicator.reached(offset)) showResult(swipeLabel);
                    restoreMessage();
                }
            }
            if (touchedRow == row) {
                event.offsetLocation(touchLeft, touchTop);
                try {
                    taps.onTouchEvent(event);
                } finally {
                    event.offsetLocation(-touchLeft, -touchTop);
                }
            } else {
                taps.onTouchEvent(event);
            }
            return true;
        });
    }

    private void applyOffset(float x) {
        offset = x;
        if (sliding != null) sliding.setSlidingOffset(x);
        invalidate();
    }

    private void demonstrateSwipe(PreviewMessageCell row) {
        if (!canTransition()) return;
        sliding = row;
        animateOffset(-dp(62));
        postDelayed(restore, 680);
    }

    private void animateOffset(float to) {
        cancelSettle();
        if (!canTransition() || offset == to) {
            if (to == 0) resetSlide();
            else applyOffset(to);
            return;
        }
        settle = ValueAnimator.ofFloat(offset, to);
        if (to == 0) {
            settle.setDuration(180);
            settle.setInterpolator(AndroidUtilities.decelerateInterpolator);
        } else {
            settle.setDuration(240);
            settle.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        }
        settle.addUpdateListener(value -> applyOffset((float) value.getAnimatedValue()));
        settle.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (animation != settle) return;
                settle = null;
                if (to == 0) resetSlide();
            }
        });
        settle.start();
    }

    private void cancelSettle() {
        ValueAnimator current = settle;
        settle = null;
        if (current != null) current.cancel();
    }

    private void restoreMessage() { animateOffset(0); }

    public void stop() {
        removeCallbacks(restore);
        cancelSettle();
        if (swiping) requestDisallowInterceptTouchEvent(false);
        swiping = pastThreshold = false;
        pointer = MotionEvent.INVALID_POINTER_ID;
        resetSlide();
    }

    private void resetSlide() {
        if (sliding != null) {
            applyOffset(0);
            sliding = null;
            indicator.cancel();
            indicator = new MessageSwipeIndicator(this, fragment.getResourceProvider());
        }
    }

    public void onPause() {
        stop();
        finishTransition();
        result.finish();
        cancelInput();
        actionRow.fade.finish();
        clearReaction(true);
    }

    private void clearReaction(boolean instant) {
        removeCallbacks(clearEffect);
        ReactionsEffectOverlay.removeCurrent(fragment, instant || !canTransition());
        for (ChatMessageCell row : getCells()) {
            if (instant) ((PreviewMessageCell) row).stopReactionChange();
            else ((PreviewMessageCell) row).cancelPendingEffect();
        }
    }

    private void cancelDetector(GestureDetectorFixDoubleTap detector) {
        if (detector == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        detector.onTouchEvent(cancel);
        cancel.recycle();
    }

    private void cancelInput() {
        if (touchedRow != null) {
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            touchedRow.dispatchTouchEvent(cancel);
            touchedRow = null;
            cancel.recycle();
        }
        for (GestureDetectorFixDoubleTap detector : tapDetectors) cancelDetector(detector);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (touchedRow != null) cancelInput();
            for (ChatMessageCell cell : getCells()) {
                PreviewMessageCell row = (PreviewMessageCell) cell;
                float y = event.getY() - row.getY();
                if (y >= 0 && y < row.getHeight() + row.reactionHeightOffset()
                        && event.getX() >= row.getLeft() && event.getX() < row.getRight()) {
                    touchLeft = row.getX();
                    touchTop = row.getY();
                    touchedRow = row;
                    break;
                }
            }
        }
        PreviewMessageCell target = touchedRow;
        if (target == null) return super.dispatchTouchEvent(event);
        MotionEvent local = MotionEvent.obtain(event);
        local.offsetLocation(-touchLeft, -touchTop);
        try {
            return target.dispatchTouchEvent(local);
        } finally {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchedRow = null;
            local.recycle();
        }
    }

    @Override protected boolean allowLocalPreviewTouches() { return true; }

    @Override protected void drawContents(Canvas canvas) {
        super.drawContents(canvas);
        if (sliding != null && offset < 0 && MessageMenuTelegramPlus.shouldAnimate()) {
            boolean outgoing = sliding == getCells()[1];
            float centerY = sliding.getY() + (sliding.getHeight() + sliding.reactionHeightOffset()) * .5f;
            indicator.draw(canvas, offset, centerY, outgoing);
        }
    }

    @Override public void updateColors() {
        super.updateColors();
        if (color != null) color.setColor(Theme.getColor(Theme.key_chat_wallpaper, fragment.getResourceProvider()));
        if (actions != null) {
            actions.updateColors();
            result.invalidate();
        }
    }

    @Override protected void onDetachedFromWindow() {
        onPause();
        super.onDetachedFromWindow();
    }
}
