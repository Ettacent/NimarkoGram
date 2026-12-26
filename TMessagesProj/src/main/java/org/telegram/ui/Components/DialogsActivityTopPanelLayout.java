/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import me.vkryl.android.animator.ListAnimator;

public class DialogsActivityTopPanelLayout extends AnimatedLinearLayout implements Theme.Colorable {
    public DialogsActivityTopPanelLayout(@NonNull Context context) {
        super(context);

        setOrientation(LinearLayout.VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        updateColors();
    }

    BlurredBackgroundDrawable backgroundDrawable;

    private final CallPlayerPanels playerPanels = new CallPlayerPanels(this);

    public void setBlurredBackground(BlurredBackgroundDrawable background) {
        setBlurredBackground(background, null);
    }

    public void setBlurredBackground(BlurredBackgroundDrawable background, BlurredBackgroundDrawableViewFactory factory) {
        backgroundDrawable = background;
        playerPanels.setBackground(background, factory);
        if (isLaidOut()) checkBoundsAndClipping();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        checkBoundsAndClipping();
    }

    @Override
    protected void onItemsChanged() {
        super.onItemsChanged();
        checkBoundsAndClipping();
        invalidate();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (playerPanels.outside(ev)) return ev.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN;
        return super.dispatchTouchEvent(ev) || playerPanels.backgroundHit(ev);
    }

    private final Path clipPath = new Path();
    private final RectF clipRectF = new RectF();

    private void checkBoundsAndClipping() {
        if (playerPanels != null && playerPanels.layout(clipPath, dp(defaultRadiusDp))) return;
        final float bgHeight = getMetadata().getTotalHeight();
        final float bgAlpha = getMetadata().getTotalVisibility();

        clipRectF.set(getPaddingLeft(), getPaddingTop(), getMeasuredWidth() - getPaddingRight(), getPaddingTop() + bgHeight);

        final float r = Math.min(dp(defaultRadiusDp), Math.min(clipRectF.width(), clipRectF.height()) / 2f);
        clipPath.rewind();
        clipPath.addRoundRect(clipRectF, r, r, Path.Direction.CW);

        if (backgroundDrawable != null) {
            backgroundDrawable.setAlpha((int) (bgAlpha * 255));
            backgroundDrawable.setBounds(dp(4), dp(14) + Math.max(0, Math.round(getSharedBackgroundOffset())), getMeasuredWidth() - dp(4), getPaddingTop() + getPaddingBottom() + (int) bgHeight - dp(14));
            backgroundDrawable.setRadius(Math.min(dp(defaultRadiusDp), bgHeight / 2));
        }
    }

    void syncPlayerGlassOffsets() {
        playerPanels.syncOffsets();
    }

    private int defaultRadiusDp = 24;
    public float getSharedContentHeight() {
        float offset = getSharedBackgroundOffset();
        return offset < 0 ? 0 : Math.max(0f, getMetadata().getTotalHeight() - offset);
    }
    public float getSharedContentVisibility() {
        float appearing = 0f, retiring = 0f;
        for (int i = 0; i < getEntriesCount(); i++) {
            var entry = getEntry(i);
            if (entry.item.view instanceof IndependentPanel) continue;
            if (entry.isAffectingList()) appearing = Math.max(appearing, entry.getVisibility());
            else retiring = Math.max(retiring, entry.getVisibility());
        }
        return Math.min(1f, appearing + retiring);
    }
    public int getNotificationListInset(float padding, float tabsVisibility) {
        float independentHeight = getSharedBackgroundOffset();
        if (independentHeight == 0) return 0;
        if (independentHeight < 0) independentHeight = getMetadata().getTotalHeight();
        float nativeVisibility = 0;
        for (int i = 0; i < getEntriesCount(); i++) {
            var entry = getEntry(i);
            if (!(entry.item.view instanceof IndependentPanel)) nativeVisibility += entry.getVisibility();
        }
        nativeVisibility = Math.min(getMetadata().getTotalVisibility(), nativeVisibility);
        float nativeHeight = Math.max(0, getMetadata().getTotalHeight() - independentHeight);
        return (int) getAnimatedHeightWithPadding(padding)
                - (int) (nativeHeight + padding * nativeVisibility + .001f)
                - dp(5 * Math.max(tabsVisibility, getLayoutVisibility()))
                + dp(5 * Math.max(tabsVisibility, nativeVisibility));
    }

    public void setDefaultRadiusDp(int defaultRadius) {
        this.defaultRadiusDp = defaultRadius;
    }

    @Override
    public void updateColors() {
        playerPanels.updateColors();
        if (backgroundDrawable != null) {
            backgroundDrawable.updateColors();
        }
        invalidate();
    }

    private FragmentContextView callFragmentContextView;

    public void setCallFragmentContextView(FragmentContextView fragmentContextView) {
        callFragmentContextView = fragmentContextView;
        callFragmentContextView.getCapsuleBlobDrawable().setCallback(this);
        playerPanels.attach(callFragmentContextView);
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return super.verifyDrawable(who) || callFragmentContextView != null && callFragmentContextView.getCapsuleBlobDrawable() == who;
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        if (getMetadata().getTotalVisibility() == 0) return;

        if (backgroundDrawable != null && getSharedBackgroundOffset() >= 0) {
            backgroundDrawable.draw(canvas);
            playerPanels.draw(canvas);
        }

        View callDrawnView = null;
        if (callFragmentContextView != null) {
            final int style = callFragmentContextView.getCurrentStyle();
            if (style == FragmentContextView.STYLE_ACTIVE_GROUP_CALL || style == FragmentContextView.STYLE_CONNECTING_GROUP_CALL) {
                for (int a = 0, N = getEntriesCount(); a < N; a++) {
                    final ListAnimator.Entry<AnimatedLinearLayout.Holder> entry = getEntry(a);
                    final float top = getPaddingTop() + entry.getRectF().top;
                    final View view = entry.item.view;
                    final float alpha = entry.getVisibility();
                    if (alpha <= 0 || !isCallView(view)) {
                        continue;
                    }

                    callFragmentContextView.drawCallBackground(canvas, this, top, alpha);

                    callDrawnView = view;
                }
            }
        }

        canvas.save();
        canvas.clipPath(clipPath);
        for (int a = 0, N = getEntriesCount(); a < N; a++) {
            final ListAnimator.Entry<AnimatedLinearLayout.Holder> entry = getEntry(a);
            final float top = getPaddingTop() + entry.getRectF().top;
            final View view = entry.item.view;

            final float position = entry.getPosition();
            final float alpha = entry.getVisibility() * Math.min(1, position);

            if (alpha <= 0 || playerPanels.skipDivider(view)) {
                continue;
            }

            if (callDrawnView == view) {
                continue;
            }

            final int wasAlpha = Theme.dividerPaint.getAlpha();
            Theme.dividerPaint.setAlpha((int) (wasAlpha * alpha));
            final float offsetL = getPaddingLeft() + dp(16) * (1f - alpha);
            final float offsetR = getPaddingRight() + dp(16) * (1f - alpha);
            canvas.drawLine(offsetL, top, getWidth() - offsetR, top, Theme.dividerPaint);
            Theme.dividerPaint.setAlpha(wasAlpha);
        }

        exceptCall = callDrawnView != null;
        onlyCall = false;
        canvas.restore();
        super.dispatchDraw(canvas);

        if (callDrawnView != null) {
            onlyCall = true;
            exceptCall = false;
            super.dispatchDraw(canvas);
        }
    }



    private boolean exceptCall;
    private boolean onlyCall;

    @Override
    protected boolean drawChild(@NonNull Canvas canvas, View child, long drawingTime) {
        final boolean isCallView = isCallView(child);
        if (isCallView && exceptCall || !isCallView && onlyCall) {
            return false;
        }
        int save = canvas.save();
        if (!onlyCall) {
            if (!(child instanceof IndependentPanel)) canvas.clipPath(playerPanels.clipFor(child, clipPath));
            else canvas.clipRect(0, 0, getWidth(), getHeight());
        }
        boolean result = super.drawChild(canvas, child, drawingTime);
        canvas.restoreToCount(save);
        return result;
    }

    private boolean isCallView(View view) {
        return callFragmentContextView != null && (callFragmentContextView == view || callFragmentContextView.getParent() == view);
    }
}
