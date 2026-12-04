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

import org.telegram.messenger.FileLog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.RadialProgressView;

public class ChatLoadingCell extends FrameLayout implements Theme.Colorable {

    private FrameLayout frameLayout;
    private RadialProgressView progressBar;
    private android.widget.LinearLayout retryLayout;
    private android.widget.TextView retryButton;
    private Theme.ResourcesProvider resourcesProvider;

    public ChatLoadingCell(Context context, View parent, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        frameLayout = new FrameLayout(context) {
            private final RectF rect = new RectF();
            @Override
            protected void dispatchDraw(Canvas canvas) {
                rect.set(0, 0, getWidth(), getHeight());
                applyServiceShaderMatrix();
                canvas.drawRoundRect(rect, dp(18), dp(18), getThemedPaint(Theme.key_paint_chatActionBackground));
                if (hasGradientService()) {
                    canvas.drawRoundRect(rect, dp(18), dp(18), getThemedPaint(Theme.key_paint_chatActionBackgroundDarken));
                }

                super.dispatchDraw(canvas);
            }
        };
        frameLayout.setWillNotDraw(false);
        addView(frameLayout, LayoutHelper.createFrame(36, 36, Gravity.CENTER));

        progressBar = new RadialProgressView(context, resourcesProvider);
        progressBar.setSize(dp(28));
        progressBar.setProgressColor(getThemedColor(Theme.isCompactMode(resourcesProvider) ? Theme.key_chat_compact_progress : Theme.key_chat_serviceText));
        frameLayout.addView(progressBar, LayoutHelper.createFrame(32, 32, Gravity.CENTER));
    }

    public boolean hasGradientService() {
        return resourcesProvider != null ? resourcesProvider.hasGradientService() : Theme.hasGradientService();
    }

    private float viewTop;
    private int backgroundHeight;
    public void applyServiceShaderMatrix() {
        applyServiceShaderMatrix(getMeasuredWidth(), backgroundHeight, getX(), viewTop);
    }

    private void applyServiceShaderMatrix(int measuredWidth, int backgroundHeight, float x, float viewTop) {
        if (resourcesProvider != null) {
            resourcesProvider.applyServiceShaderMatrix(measuredWidth, backgroundHeight, x, viewTop);
        } else {
            Theme.applyServiceShaderMatrix(measuredWidth, backgroundHeight, x, viewTop);
        }
    }

    public void setVisiblePart(float viewTop, int backgroundHeight) {
        if (this.viewTop != viewTop) {
            invalidate();
        }
        this.viewTop = viewTop;
        this.backgroundHeight = backgroundHeight;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final boolean showRetry = retryLayout != null && retryLayout.getVisibility() == VISIBLE;
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                showRetry ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                        : MeasureSpec.makeMeasureSpec(dp(44), MeasureSpec.EXACTLY));
    }

    public void setProgressVisible(boolean value) {
        frameLayout.setVisibility(value ? VISIBLE : INVISIBLE);
    }

    public void setFeedRetry(Runnable retry) {
        if (retryLayout == null && retry != null) {
            retryLayout = new android.widget.LinearLayout(getContext());
            retryLayout.setOrientation(android.widget.LinearLayout.VERTICAL);
            retryLayout.setGravity(Gravity.CENTER_HORIZONTAL);
            retryLayout.setPadding(dp(16), dp(10), dp(16), dp(4));
            retryLayout.setBackground(Theme.createRoundRectDrawable(dp(14), getThemedColor(Theme.key_windowBackgroundWhite)));
            android.widget.TextView explanation = new android.widget.TextView(getContext());
            explanation.setGravity(Gravity.CENTER);
            explanation.setTextSize(14);
            explanation.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            explanation.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.NM_Feed_LoadError));
            retryLayout.addView(explanation, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            retryButton = new android.widget.TextView(getContext());
            retryButton.setGravity(Gravity.CENTER);
            retryButton.setTextSize(15);
            retryButton.setPadding(dp(16), 0, dp(16), 0);
            retryButton.setText(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.Retry));
            retryButton.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText));
            retryButton.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 2));
            retryLayout.addView(retryButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 48, Gravity.CENTER_HORIZONTAL));
            addView(retryLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 18, 2, 18, 2));
        }
        if (retryLayout != null) {
            retryLayout.setVisibility(retry == null ? GONE : VISIBLE);
            retryButton.setOnClickListener(retry == null ? null : v -> retry.run());
            if (retry != null) setProgressVisible(false);
        }
    }

    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    private Paint getThemedPaint(String paintKey) {
        Paint paint = resourcesProvider != null ? resourcesProvider.getPaint(paintKey) : null;
        return paint != null ? paint : Theme.getThemePaint(paintKey);
    }
    @Override
    public void updateColors() {
        try {
            progressBar.setProgressColor(getThemedColor(Theme.isCompactMode(resourcesProvider) ? Theme.key_chat_compact_progress : Theme.key_chat_serviceText));
            invalidate();
        } catch (Exception e) {
            FileLog.e(e);
}
    }
}
