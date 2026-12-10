/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;

import app.nimarkogram.messenger.utils.ui.SystemTextPaint;
import app.nimarkogram.messenger.utils.UiAnimationClock;
public class UnreadCounterTextView extends View {

    private int currentCounter;
    private String currentCounterString;
    private int textWidth;
    private TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
    private Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RectF rect = new RectF();
    private int circleWidth;
    private int rippleColor;

    private Drawable icon;
    private StaticLayout textLayout;
    private Drawable iconOut;
    private StaticLayout textLayoutOut;
    private int layoutTextWidth;
    private TextPaint layoutPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);

    Drawable selectableBackground;

    ValueAnimator replaceAnimator;
    float replaceProgress = 1f;
    boolean animatedFromBottom;
    int textColor;
    int panelBackgroundColor;
    int counterColor;
    CharSequence lastText;

    private boolean textInfo;
    private ChannelMembershipLabel membershipLabel, membershipLabelOut;
    private int deferredMembershipBell;
    private boolean presented;
    private CharSequence pendingText;
    private boolean pendingFromBottom;
    private ValueAnimator windowPausedAnimator;
    private final UiAnimationClock.ResumeGate animationResumeGate = value ->
            isAttachedToWindow() && getWindowVisibility() == VISIBLE;
    private CounterView.CounterSnapshot snapshot;
    private float presentedProgress = 1f;
    private String presentedCounterString;
    private int presentedCircleWidth;
    private int presentedTextWidth;
    private final Runnable resumeText = new Runnable() {
        @Override
        public void run() {
            if ((pendingText == null && windowPausedAnimator == null && (snapshot == null || !snapshot.isWindowPaused())) || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
            if (UiAnimationClock.isPaused()) postOnAnimation(this);
            else {
                if (snapshot != null) snapshot.resumeWindow();
                if (windowPausedAnimator == replaceAnimator && replaceAnimator != null && replaceAnimator.isPaused()
                        && !UiAnimationClock.resumeAnimation(replaceAnimator)) return;
                windowPausedAnimator = null;
                invalidate();
            }
        }
    };
    int textColorKey = Theme.key_chat_fieldOverlayText;

    private long replaceDuration = 150;
    private android.animation.TimeInterpolator replaceInterpolator;
    private float replaceDistance = 18;
    private int textColorKeyOut = -1;
    private boolean rollChangedWords;
    private StaticLayout rollPrefix, rollOut, rollIn;
    private float rollPrefixWidth, rollOutWidth;

    public void setRollChangedWords(boolean roll) {
        rollChangedWords = roll;
    }

    private static int commonWordsPrefix(CharSequence a, CharSequence b) {
        if (a == null || b == null) return 0;
        int n = Math.min(a.length(), b.length()), i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) i++;
        if (i == a.length() || i == b.length()) return 0;
        while (i > 0 && a.charAt(i - 1) != ' ') i--;
        return i;
    }

    private float outEnd = 1f;

    public void setReplaceOutEnd(float end) {
        outEnd = end;
    }

    private float replaceTime = 1f;

    private float outAlpha() {
        if (outEnd >= 1f) return 1f - replaceProgress;
        return Math.max(0f, 1f - replaceTime / outEnd);
    }

    public void setReplaceAnimation(long duration, android.animation.TimeInterpolator interpolator, float distanceDp) {
        replaceDuration = duration;
        replaceInterpolator = interpolator;
        replaceDistance = distanceDp;
    }

    public UnreadCounterTextView(Context context) {
        super(context);
        textPaint.setTextSize(AndroidUtilities.dp(13));
        textPaint.setTypeface(AndroidUtilities.bold());

        layoutPaint.setTextSize(AndroidUtilities.dp(15));
        layoutPaint.setTypeface(AndroidUtilities.bold());
    }

    public void setText(CharSequence text, boolean animatedFromBottom) {
        if (membershipLabel != null) {
            setText(text);
            return;
        }
        if (presented && isAttachedToWindow()
                && (UiAnimationClock.isPaused() || getWindowVisibility() != VISIBLE)) {
            if (pendingText == null && (textInfo || !android.text.TextUtils.equals(lastText, text))
                    && (replaceAnimator != null || (snapshot != null && snapshot.hasSnapshot()))) {
                if (snapshot == null) snapshot = new CounterView.CounterSnapshot(this);
                float saved = replaceProgress;
                String savedCounterString = currentCounterString;
                int savedCircleWidth = circleWidth;
                int savedTextWidth = textWidth;
                replaceProgress = presentedProgress;
                currentCounterString = presentedCounterString;
                circleWidth = presentedCircleWidth;
                textWidth = presentedTextWidth;
                snapshot.capture(this::drawContent, getMeasuredWidth(), getMeasuredHeight());
                replaceProgress = saved;
                currentCounterString = savedCounterString;
                circleWidth = savedCircleWidth;
                textWidth = savedTextWidth;
            }
            boolean returnToSnapshotTarget = pendingText != null && replaceAnimator == null && snapshot != null && snapshot.hasSnapshot();
            if (pendingText != null && !textInfo && android.text.TextUtils.equals(lastText, text) && !returnToSnapshotTarget && snapshot != null) snapshot.finish();
            pendingText = !textInfo && android.text.TextUtils.equals(lastText, text) && !returnToSnapshotTarget ? null : android.text.TextUtils.stringOrSpannedString(text);
            pendingFromBottom = animatedFromBottom;
            removeCallbacks(resumeText);
            if (getWindowVisibility() == VISIBLE && (pendingText != null || windowPausedAnimator != null
                    || (snapshot != null && snapshot.isWindowPaused()))) postOnAnimation(resumeText);
            invalidate();
            return;
        }
        pendingText = null;
        removeCallbacks(resumeText);
        if (!isAttachedToWindow() || (!presented && UiAnimationClock.isPaused())) {
            setText(text);
            return;
        }
        if (!textInfo && android.text.TextUtils.equals(lastText, text)) {
            if (getWindowVisibility() == VISIBLE && (windowPausedAnimator != null
                    || (snapshot != null && snapshot.isWindowPaused()))) postOnAnimation(resumeText);
            return;
        }
        layoutPaint.setTypeface(AndroidUtilities.bold());
        replaceText(singleLine(text, layoutPaint), text, animatedFromBottom);
    }

    private void replaceText(StaticLayout next, CharSequence description, boolean animatedFromBottom) {
        if (snapshot != null) snapshot.finish();
        finishReplacement();
        final CharSequence previous = textLayout != null ? textLayout.getText() : null;
        final int previousWidth = layoutTextWidth;
        this.animatedFromBottom = animatedFromBottom;
        textLayoutOut = textLayout;
        iconOut = icon;
        bindText(next, description);
        CharSequence text = next.getText();

        rollPrefix = rollOut = rollIn = null;
        final int common = rollChangedWords && iconOut == null ? commonWordsPrefix(previous, text) : 0;
        if (common > 0 && textLayoutOut != null) {
            CharSequence prefix = text.subSequence(0, common), out = previous.subSequence(common, previous.length()), in = text.subSequence(common, text.length());
            rollPrefixWidth = Layout.getDesiredWidth(prefix, layoutPaint);
            rollOutWidth = previousWidth;
            rollPrefix = new StaticLayout(prefix, layoutPaint, (int) Math.ceil(rollPrefixWidth), Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, true);
            rollOut = new StaticLayout(out, layoutPaint, (int) Math.ceil(Layout.getDesiredWidth(out, layoutPaint)), Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, true);
            rollIn = new StaticLayout(in, layoutPaint, (int) Math.ceil(Layout.getDesiredWidth(in, layoutPaint)), Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, true);
        }

        if (textLayoutOut != null || iconOut != null) {
            replaceProgress = 0;
            replaceTime = 0;
            replaceAnimator = ValueAnimator.ofFloat(0,1f);
            replaceAnimator.addUpdateListener(animation -> {
                if (replaceAnimator != animation) return;
                replaceProgress = (float) animation.getAnimatedValue();
                replaceTime = animation.getAnimatedFraction();
                invalidate();
            });
            replaceAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (replaceAnimator != animation) return;
                    replaceAnimator = null;
                    finishReplacement();
                }
            });
            replaceAnimator.setDuration(replaceDuration);
            if (replaceInterpolator != null) replaceAnimator.setInterpolator(replaceInterpolator);
            replaceAnimator.start();
            UiAnimationClock.track(replaceAnimator, animationResumeGate);
        }
    }

    public void setText(CharSequence text) {
        membershipLabel = null;
        layoutPaint.setTypeface(AndroidUtilities.bold());
        setStaticText(singleLine(text, layoutPaint), text);
    }

    private void setStaticText(StaticLayout next, CharSequence description) {
        if (snapshot != null) snapshot.finish();
        pendingText = null;
        removeCallbacks(resumeText);
        presented = false;
        finishReplacement();
        bindText(next, description);
    }

    static StaticLayout singleLine(CharSequence text, TextPaint paint) {
        int width = (int) Math.ceil(Layout.getDesiredWidth(text, paint));
        return new StaticLayout(text, paint, width, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, true);
    }

    private void bindText(StaticLayout next, CharSequence description) {
        lastText = next.getText();
        textInfo = false;
        icon = null;
        textLayout = next;
        layoutTextWidth = next.getWidth();
        setContentDescription(description);
        invalidate();
    }

    public void setChannelMembershipText(CharSequence text, CharSequence compactText, int leading, int chevron) {
        setChannelMembershipText(text, compactText, leading, chevron, false);
    }

    public void setChannelMembershipText(CharSequence text, CharSequence compactText, int leading, int chevron, boolean sideMute) {
        deferredMembershipBell = sideMute && ChannelMembershipLabel.isBell(leading) ? leading : 0;
        if (deferredMembershipBell != 0) leading = 0;
        ChannelMembershipLabel previous = membershipLabel;
        if (sideMute && membershipLabelOut != null && ChannelMembershipLabel.isBell(membershipLabelOut.leadingId)) finishReplacement();
        if (previous != null && previous.matches(text, compactText, leading, chevron)) {
            updateMembershipMetrics();
            return;
        }

        layoutPaint.setTypeface(AndroidUtilities.bold());
        ChannelMembershipLabel next = new ChannelMembershipLabel(getContext(), text, compactText, leading, chevron);
        next.prepare(layoutPaint);
        boolean animate = previous != null && !TextUtils.equals(previous.text, text)
                && !(sideMute && ChannelMembershipLabel.isBell(previous.leadingId)) && !previous.prepare(layoutPaint)
                && fitsMembershipLine(previous.line) && fitsMembershipLine(next.line)
                && isAttachedToWindow() && getWindowVisibility() == VISIBLE && !UiAnimationClock.isPaused();
        membershipLabel = next;
        if (animate) {
            setReplaceAnimation(320, CubicBezierInterpolator.EASE_OUT_QUINT, 12);
            setReplaceOutEnd(previous.isAddToChatsOffer() ? .6f : 1f);
            setRollChangedWords(previous.leadingId == leading && !next.isAddToChatsOffer());
            replaceText(next.line, text, true);
            setRollChangedWords(false);
            if (replaceAnimator != null) membershipLabelOut = previous;
        } else {
            setStaticText(next.line, text);
        }
    }

    public void restoreChannelMembershipBell() {
        if (membershipLabel != null && deferredMembershipBell != 0) {
            setChannelMembershipText(membershipLabel.text, membershipLabel.compactText, deferredMembershipBell, membershipLabel.trailingId, false);
        }
    }

    private boolean rtlMembership() {
        return LocaleController.isRTL || getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    }

    private boolean fitsMembershipLine(StaticLayout line) {
        return !rtlMembership() && getResources().getConfiguration().fontScale == 1f
                && line.getLineCount() == 1 && line.getHeight() <= getHeight()
                && line.getWidth() + circleWidth + AndroidUtilities.dp(24) <= getWidth();
    }

    private void updateMembershipMetrics() {
        if (membershipLabel.prepare(layoutPaint)) {
            finishReplacement();
            bindText(membershipLabel.line, membershipLabel.text);
        } else if (membershipLabelOut != null && (!fitsMembershipLine(membershipLabelOut.line)
                || !fitsMembershipLine(membershipLabel.line))) {
            finishReplacement();
        }
    }

    public CharSequence getText() {
        return pendingText != null ? pendingText : lastText;
    }

    public void setTextInfo(CharSequence text) {
        membershipLabel = null;
        if (snapshot != null) snapshot.finish();
        pendingText = null;
        removeCallbacks(resumeText);
        presented = false;
        finishReplacement();
        lastText = text;
        textInfo = true;
        layoutPaint.setTypeface(null);
        layoutTextWidth = (int) Math.ceil(Layout.getDesiredWidth(text, layoutPaint));
        icon = null;
        textLayout = new StaticLayout(text, layoutPaint, layoutTextWidth + 1, Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, true);
        setContentDescription(text);
        invalidate();
    }

    public void setTextInfo(Drawable icon, CharSequence text) {
        membershipLabel = null;
        if (snapshot != null) snapshot.finish();
        pendingText = null;
        removeCallbacks(resumeText);
        presented = false;
        finishReplacement();
        lastText = text;
        textInfo = true;
        layoutPaint.setTypeface(null);
        layoutTextWidth = (int) Math.ceil(Layout.getDesiredWidth(text, layoutPaint));
        this.icon = icon;
        textLayout = new StaticLayout(text, layoutPaint, layoutTextWidth + 1, Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, true);
        setContentDescription(text);
        invalidate();
    }

    private void finishReplacement() {
        membershipLabelOut = null;
        windowPausedAnimator = null;
        ValueAnimator previous = replaceAnimator;
        replaceAnimator = null;
        if (previous != null) previous.cancel();
        replaceProgress = 1f;
        textLayoutOut = null;
        iconOut = null;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        presented = false;
        if (pendingText != null) setText(pendingText);
        if (snapshot != null) snapshot.finish();
        removeCallbacks(resumeText);
        finishReplacement();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (snapshot != null) snapshot.windowVisibilityChanged(visibility);
        removeCallbacks(resumeText);
        if (visibility != VISIBLE && replaceAnimator != null && replaceAnimator.isStarted()) {
            windowPausedAnimator = replaceAnimator;
            if (!replaceAnimator.isPaused()) replaceAnimator.pause();
        }
        if (visibility == VISIBLE && (pendingText != null || windowPausedAnimator != null
                || (snapshot != null && snapshot.isWindowPaused()))) postOnAnimation(resumeText);
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (selectableBackground != null) {
            selectableBackground.setState(getDrawableState());
        }
    }

    @Override
    public boolean verifyDrawable(Drawable drawable) {
        if (selectableBackground != null) {
            return selectableBackground == drawable || super.verifyDrawable(drawable);
        }
        return super.verifyDrawable(drawable);
    }

    @Override
    public void jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState();
        if (selectableBackground != null) {
            selectableBackground.jumpToCurrentState();
        }
    }

    protected Theme.ResourcesProvider getResourceProvider() {
        return null;
    }

    protected void updateCounter() {
    }

    protected float getTopOffset() {
        return 0;
    }

    public void setCounter(int newCount) {
        if (currentCounter != newCount) {
            currentCounter = newCount;
            if (currentCounter == 0) {
                currentCounterString = null;
                circleWidth = 0;
            } else {
                currentCounterString = AndroidUtilities.formatWholeNumber(currentCounter, 0);
                textWidth = (int) Math.ceil(textPaint.measureText(currentCounterString));
                int newWidth = Math.max(AndroidUtilities.dp(20), AndroidUtilities.dp(12) + textWidth);
                if (circleWidth != newWidth) {
                    circleWidth = newWidth;
                }
            }
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (snapshot != null) setMeasuredDimension(
                resolveSize(snapshot.reserveWidth(getMeasuredWidth()), widthMeasureSpec),
                resolveSize(snapshot.reserveHeight(getMeasuredHeight()), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (canvas.isHardwareAccelerated()) UiAnimationClock.resumeOwned(replaceAnimator);
        if (pendingText != null && canvas.isHardwareAccelerated() && isAttachedToWindow()
                && !UiAnimationClock.isPaused() && getWindowVisibility() == VISIBLE) {
            CharSequence latest = pendingText;
            CounterView.CounterSnapshot retained = snapshot;
            snapshot = null;
            if (replaceAnimator == null && (retained == null || !retained.hasSnapshot())) setText(latest, pendingFromBottom);
            else setText(latest);
            snapshot = retained;
            if (snapshot != null && snapshot.hasSnapshot()) {
                requestLayout();
                snapshot.start();
            }
        }
        if (snapshot != null) {
            snapshot.setSize(getMeasuredWidth(), getMeasuredHeight());
            snapshot.draw(canvas, this::drawContent);
        }
        else drawContent(canvas);
        if (canvas.isHardwareAccelerated() && isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && !UiAnimationClock.isPaused()) {
            presented = true;
            presentedProgress = replaceProgress;
            presentedCounterString = currentCounterString;
            presentedCircleWidth = circleWidth;
            presentedTextWidth = textWidth;
            if (snapshot != null) snapshot.presented();
        }
    }

    private void drawContent(Canvas canvas) {
        if (membershipLabel != null) updateMembershipMetrics();
        final int viewWidth = membershipLabel == null ? getMeasuredWidth() : getWidth();
        final int viewHeight = membershipLabel == null ? getMeasuredHeight() : getHeight();
        Layout layout = textLayout;
        int color = Theme.getColor(isEnabled() ? textColorKey : Theme.key_windowBackgroundWhiteGrayText, getResourceProvider());
        if (textColor != color) {
            layoutPaint.setColor(textColor = color);
        }
        color = Theme.getColor(Theme.key_chat_messagePanelBackground, getResourceProvider());
        if (panelBackgroundColor != color) {
            textPaint.setColor(panelBackgroundColor = color);
        }
        color = Theme.getColor(Theme.key_chat_goDownButtonCounterBackground, getResourceProvider());
        if (counterColor != color) {
            paint.setColor(counterColor = color);
        }

        if (getParent() != null) {
            int contentWidth = viewWidth;
            int x = (viewWidth - contentWidth) / 2;
            if (rippleColor != Theme.getColor(textColorKey, getResourceProvider()) || selectableBackground == null) {
                selectableBackground = Theme.createSimpleSelectorCircleDrawable(AndroidUtilities.dp(60), 0, ColorUtils.setAlphaComponent(rippleColor = Theme.getColor(textColorKey, getResourceProvider()), 26));
                selectableBackground.setCallback(this);
            }
            int start = (getLeft() + x) <= 0 ? x - AndroidUtilities.dp(20) : x;
            int end = x + contentWidth > ((View) getParent()).getMeasuredWidth() ? x + contentWidth + AndroidUtilities.dp(20) : x + contentWidth;
            selectableBackground.setBounds(
                    start, viewHeight / 2 - contentWidth / 2,
                    end, viewHeight / 2 + contentWidth / 2
            );
            selectableBackground.draw(canvas);
        }
        if (membershipLabel != null && !fitsMembershipLine(membershipLabel.line)) {
            membershipLabel.draw(canvas, getWidth(), getHeight(), textColor, getTopOffset(), rtlMembership());
            return;
        }
        if (textLayout != null) {
            canvas.save();
            if (replaceProgress != 1f && rollPrefix != null) {
                final int oldAlpha = layoutPaint.getAlpha();
                final float width = AndroidUtilities.lerp(rollOutWidth, layoutTextWidth, replaceProgress);
                final float x = (viewWidth - width) / 2f - circleWidth / 2f, y = (viewHeight - textLayout.getHeight()) / 2f + getTopOffset();
                final float distance = AndroidUtilities.dp(replaceDistance) * (animatedFromBottom ? 1f : -1f);
                canvas.save();
                canvas.translate(x, y);
                rollPrefix.draw(canvas);
                canvas.clipRect(rollPrefixWidth - AndroidUtilities.dp(1), -AndroidUtilities.dp(3), width + AndroidUtilities.dp(4), textLayout.getHeight() + AndroidUtilities.dp(3));
                canvas.save();
                canvas.translate(rollPrefixWidth, -distance * replaceProgress);
                layoutPaint.setAlpha((int) (oldAlpha * (1f - replaceProgress)));
                rollOut.draw(canvas);
                canvas.restore();
                canvas.translate(rollPrefixWidth, distance * (1f - replaceProgress));
                layoutPaint.setAlpha((int) (oldAlpha * replaceProgress));
                rollIn.draw(canvas);
                layoutPaint.setAlpha(oldAlpha);
                canvas.restore();
            } else if (replaceProgress != 1f && textLayoutOut != null) {
                int oldAlpha = layoutPaint.getAlpha();

                canvas.save();
                canvas.translate((viewWidth - textLayoutOut.getWidth()) / 2 - circleWidth / 2, (viewHeight - textLayout.getHeight()) / 2 + getTopOffset());
                canvas.translate(+(iconOut != null ? iconOut.getIntrinsicWidth() / 2 + AndroidUtilities.dp(3) : 0), (animatedFromBottom ? -1f : 1f) * AndroidUtilities.dp(replaceDistance) * replaceProgress);
                if (iconOut != null) {
                    iconOut.setBounds(
                            -iconOut.getIntrinsicWidth() - AndroidUtilities.dp(6),
                            (textLayout.getHeight() - iconOut.getIntrinsicHeight()) / 2 + AndroidUtilities.dp(1),
                            -AndroidUtilities.dp(6),
                            (textLayout.getHeight() + iconOut.getIntrinsicHeight()) / 2 + AndroidUtilities.dp(1)
                    );
                    iconOut.setAlpha((int) (oldAlpha * outAlpha()));
                    iconOut.draw(canvas);
                }
                if (textColorKeyOut != -1 && isEnabled()) layoutPaint.setColor(Theme.getColor(textColorKeyOut, getResourceProvider()));
                layoutPaint.setAlpha((int) (oldAlpha * outAlpha()));
                textLayoutOut.draw(canvas);
                if (textColorKeyOut != -1) layoutPaint.setColor(textColor);
                canvas.restore();

                canvas.save();
                canvas.translate((viewWidth - layoutTextWidth) / 2 - circleWidth / 2, (viewHeight - textLayout.getHeight()) / 2 + getTopOffset());
                canvas.translate(+(icon != null ? icon.getIntrinsicWidth() / 2 + AndroidUtilities.dp(3) : 0), (animatedFromBottom ? 1f : -1f) * AndroidUtilities.dp(replaceDistance) * (1f - replaceProgress));
                if (icon != null) {
                    icon.setBounds(
                            -icon.getIntrinsicWidth() - AndroidUtilities.dp(6),
                            (textLayout.getHeight() - icon.getIntrinsicHeight()) / 2 + AndroidUtilities.dp(1),
                            -AndroidUtilities.dp(6),
                            (textLayout.getHeight() + icon.getIntrinsicHeight()) / 2 + AndroidUtilities.dp(1)
                    );
                    icon.setAlpha((int) (oldAlpha * (replaceProgress)));
                    icon.draw(canvas);
                }
                layoutPaint.setAlpha((int) (oldAlpha * (replaceProgress)));
                textLayout.draw(canvas);
                canvas.restore();

                layoutPaint.setAlpha(oldAlpha);
            } else {
                textColorKeyOut = -1;
                canvas.translate((viewWidth - layoutTextWidth) / 2 - circleWidth / 2 + (icon != null ? icon.getIntrinsicWidth() / 2 + AndroidUtilities.dp(3) : 0), (viewHeight - textLayout.getHeight()) / 2 + getTopOffset());
                if (icon != null) {
                    icon.setBounds(
                            -icon.getIntrinsicWidth()-AndroidUtilities.dp(6),
                            (textLayout.getHeight() - icon.getIntrinsicHeight()) / 2 + AndroidUtilities.dp(1),
                            -AndroidUtilities.dp(6),
                            (textLayout.getHeight() + icon.getIntrinsicHeight()) / 2 + AndroidUtilities.dp(1)
                    );
                    icon.setAlpha(255);
                    icon.draw(canvas);
                }
                textLayout.draw(canvas);
            }

            canvas.restore();
        }

        if (currentCounterString != null) {
            if (layout != null) {
                int lineWidth = (int) Math.ceil(layout.getLineWidth(0));
                int x = (viewWidth - lineWidth) / 2 + lineWidth - circleWidth / 2 + AndroidUtilities.dp(6);
                rect.set(x, viewHeight / 2 - AndroidUtilities.dp(10), x + circleWidth, viewHeight / 2 + AndroidUtilities.dp(10));
                canvas.drawRoundRect(rect, AndroidUtilities.dp(10), AndroidUtilities.dp(10), paint);
                canvas.drawText(currentCounterString, rect.centerX() - textWidth / 2.0f, rect.top + AndroidUtilities.dp(14.5f), textPaint);
            }
        }
    }

    public void setTextColorKey(int textColorKey) {
        if (this.textColorKey != textColorKey && replaceAnimator != null && replaceAnimator.isRunning() && textLayoutOut != null) {
            textColorKeyOut = this.textColorKey;
        }
        this.textColorKey = textColorKey;
        invalidate();
    }
}