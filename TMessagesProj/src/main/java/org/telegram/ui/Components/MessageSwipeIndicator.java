/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Region;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;

import androidx.core.graphics.ColorUtils;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

public final class MessageSwipeIndicator {
    private static final float SPRING_MULTIPLIER = 2000f;

    private final View host;
    private final Theme.ResourcesProvider provider;
    private final Paint outlineActionBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlineActionBackgroundDarkenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final FloatValueHolder slidingDrawableVisibilityProgress;
    private final FloatValueHolder slidingFillProgress;
    private final FloatValueHolder slidingOuterRingProgress;
    private final SpringAnimation slidingDrawableVisibilitySpring;
    private final SpringAnimation slidingFillProgressSpring;
    private final SpringAnimation slidingOuterRingSpring;
    private boolean slidingBeyondMax;

    public MessageSwipeIndicator(View host, Theme.ResourcesProvider provider) {
        this(host, provider, new FloatValueHolder(0), new FloatValueHolder(0), new FloatValueHolder(0));
    }

    public MessageSwipeIndicator(View host, Theme.ResourcesProvider provider, FloatValueHolder visibility,
                                FloatValueHolder fill, FloatValueHolder ring) {
        this.host = host;
        this.provider = provider;
        slidingDrawableVisibilityProgress = visibility;
        slidingFillProgress = fill;
        slidingOuterRingProgress = ring;
        slidingDrawableVisibilitySpring = spring(visibility, SpringForce.STIFFNESS_MEDIUM,
                SpringForce.DAMPING_RATIO_NO_BOUNCY).setMaxValue(SPRING_MULTIPLIER);
        slidingFillProgressSpring = spring(fill, 400f, SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY);
        slidingOuterRingSpring = spring(ring, 200f, SpringForce.DAMPING_RATIO_NO_BOUNCY);
        outlineActionBackgroundPaint.setStyle(Paint.Style.STROKE);
        outlineActionBackgroundPaint.setStrokeCap(Paint.Cap.ROUND);
        outlineActionBackgroundPaint.setStrokeWidth(AndroidUtilities.dp(2));
        outlineActionBackgroundDarkenPaint.setStyle(Paint.Style.STROKE);
        outlineActionBackgroundDarkenPaint.setStrokeCap(Paint.Cap.ROUND);
        outlineActionBackgroundDarkenPaint.setStrokeWidth(AndroidUtilities.dp(2));
    }

    private SpringAnimation spring(FloatValueHolder holder, float stiffness, float damping) {
        return new SpringAnimation(holder).setMinValue(0)
                .setSpring(new SpringForce(0).setStiffness(stiffness).setDampingRatio(damping))
                .addUpdateListener((animation, value, velocity) -> host.invalidate());
    }

    public static int offset(float x, int startX) {
        return Math.max(AndroidUtilities.dp(-80), Math.min(0, (int) (x - startX)));
    }

    public static boolean starts(int dx, int dy) {
        return dx <= -AndroidUtilities.getPixelsInCM(0.4f, true) && Math.abs(dx) / 3 > dy;
    }

    public static boolean reached(float offset) {
        return Math.abs(offset) >= AndroidUtilities.dp(50);
    }

    public static void thresholdHaptic(View view) {
        if (!app.nimarkogram.messenger.AppConfig.disableVibration) {
            try {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            } catch (Exception ignored) {}
        }
    }

    public void cancel() {
        slidingDrawableVisibilitySpring.cancel();
        slidingFillProgressSpring.cancel();
        slidingOuterRingSpring.cancel();
    }

    public void draw(Canvas canvas, float translationX, float centerY, boolean outgoing) {
        if (Thread.currentThread() != Looper.getMainLooper().getThread()) {
            return;
        }
        Paint chatActionBackgroundPaint = Theme.getThemePaint(Theme.key_paint_chatActionBackground, provider);
        Paint chatActionBackgroundDarkenPaint = Theme.chat_actionBackgroundGradientDarkenPaint;
        if (outlineActionBackgroundPaint.getColor() != chatActionBackgroundPaint.getColor()) {
            outlineActionBackgroundPaint.setColor(chatActionBackgroundPaint.getColor());
        }
        if (outlineActionBackgroundDarkenPaint.getColor() != chatActionBackgroundDarkenPaint.getColor()) {
            outlineActionBackgroundDarkenPaint.setColor(chatActionBackgroundDarkenPaint.getColor());
        }
        if (outlineActionBackgroundPaint.getShader() != chatActionBackgroundPaint.getShader()) {
            outlineActionBackgroundPaint.setShader(chatActionBackgroundPaint.getShader());
        }
        if (outlineActionBackgroundDarkenPaint.getShader() != chatActionBackgroundDarkenPaint.getShader()) {
            outlineActionBackgroundDarkenPaint.setShader(chatActionBackgroundDarkenPaint.getShader());
        }

        float fillProgress = slidingFillProgress.getValue() / SPRING_MULTIPLIER;
        int wasDarkenColor = outlineActionBackgroundDarkenPaint.getColor();

        if (fillProgress > 1) {
            slidingBeyondMax = true;
        }

        if (slidingDrawableVisibilityProgress.getValue() == 0) {
            slidingFillProgressSpring.cancel();
            slidingFillProgressSpring.getSpring().setFinalPosition(0);
            slidingFillProgress.setValue(0f);
            slidingOuterRingSpring.cancel();
            slidingOuterRingSpring.getSpring().setFinalPosition(0);
            slidingOuterRingProgress.setValue(0f);
            slidingBeyondMax = false;
        }
        float progress;
        if (slidingFillProgressSpring.getSpring().getFinalPosition() != SPRING_MULTIPLIER) {
            progress = androidx.core.math.MathUtils.clamp((-translationX - AndroidUtilities.dp(20)) / AndroidUtilities.dp(30), 0, 1);
        } else {
            progress = 1f;
        }

        if (progress == 1f && slidingFillProgressSpring.getSpring().getFinalPosition() != SPRING_MULTIPLIER) {
            slidingFillProgressSpring.getSpring().setFinalPosition(SPRING_MULTIPLIER);
            slidingFillProgressSpring.start();

            slidingOuterRingSpring.getSpring().setFinalPosition(SPRING_MULTIPLIER);
            slidingOuterRingSpring.start();
        }

        boolean visible = translationX <= -AndroidUtilities.dp(20);
        float endVisibleValue = visible ? SPRING_MULTIPLIER : 0;
        if (endVisibleValue != slidingDrawableVisibilitySpring.getSpring().getFinalPosition()) {
            slidingDrawableVisibilitySpring.getSpring().setFinalPosition(endVisibleValue);
            if (!slidingDrawableVisibilitySpring.isRunning()) {
                slidingDrawableVisibilitySpring.start();
            }
        }

        float iconProgress = slidingDrawableVisibilityProgress.getValue() / SPRING_MULTIPLIER;
        if (iconProgress <= 0f) {
            return;
        }
        float x = host.getMeasuredWidth() + translationX * (outgoing ? 0.5f : 1f);
        float y = centerY;
        float scale = slidingBeyondMax ? fillProgress : iconProgress;

        float clearScale = slidingBeyondMax ? 0f : 1f - fillProgress;

        boolean gradientService = provider == null ? Theme.hasGradientService() : provider.hasGradientService();
        boolean isDark = ColorUtils.calculateLuminance(Theme.getColor(Theme.key_windowBackgroundWhite, provider)) <= 0.5f;
        if (iconProgress != 0) {
            AndroidUtilities.rectTmp.set((int) (x - AndroidUtilities.dp(16) * scale + outlineActionBackgroundPaint.getStrokeWidth() / 2f), (int) (y - AndroidUtilities.dp(16) * scale + outlineActionBackgroundPaint.getStrokeWidth() / 2f), (int) (x + AndroidUtilities.dp(16) * scale - outlineActionBackgroundPaint.getStrokeWidth() / 2f), (int) (y + AndroidUtilities.dp(16) * scale - outlineActionBackgroundPaint.getStrokeWidth() / 2f));
            Theme.applyServiceShaderMatrix(host.getMeasuredWidth(), AndroidUtilities.displaySize.y, 0, host.getY() + AndroidUtilities.rectTmp.top);
            if (fillProgress == 0) {
                int outlineAlpha = outlineActionBackgroundPaint.getAlpha();
                outlineActionBackgroundPaint.setAlpha((int) (outlineAlpha * iconProgress));
                canvas.drawArc(AndroidUtilities.rectTmp, -90, 360 * progress, false, outlineActionBackgroundPaint);
                outlineActionBackgroundPaint.setAlpha(outlineAlpha);

                if (gradientService) {
                    outlineAlpha = outlineActionBackgroundDarkenPaint.getAlpha();
                    if (isDark) {
                        outlineActionBackgroundDarkenPaint.setColor(Color.WHITE);
                    }
                    outlineActionBackgroundDarkenPaint.setAlpha((int) (outlineAlpha * iconProgress));
                    canvas.drawArc(AndroidUtilities.rectTmp, -90, 360 * progress, false, outlineActionBackgroundDarkenPaint);
                }
            }
        }
        AndroidUtilities.rectTmp.set((int) (x - AndroidUtilities.dp(16) * scale), (int) (y - AndroidUtilities.dp(16) * scale), (int) (x + AndroidUtilities.dp(16) * scale), (int) (y + AndroidUtilities.dp(16) * scale));
        Theme.applyServiceShaderMatrix(host.getMeasuredWidth(), AndroidUtilities.displaySize.y, 0, host.getY() + AndroidUtilities.rectTmp.top);
        path.rewind();
        path.addRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.dp(16) * scale, AndroidUtilities.dp(16) * scale, Path.Direction.CW);

        int wasAlpha = chatActionBackgroundPaint.getAlpha();
        chatActionBackgroundPaint.setAlpha((int) (iconProgress * 0.6f * progress * wasAlpha));
        canvas.drawPath(path, chatActionBackgroundPaint);
        chatActionBackgroundPaint.setAlpha(wasAlpha);

        if (gradientService) {
            wasAlpha = Theme.chat_actionBackgroundGradientDarkenPaint.getAlpha();
            if (isDark) {
                Theme.chat_actionBackgroundGradientDarkenPaint.setColor(Color.WHITE);
            }
            Theme.chat_actionBackgroundGradientDarkenPaint.setAlpha((int) (iconProgress * 0.6f * progress * wasAlpha));
            canvas.drawPath(path, Theme.chat_actionBackgroundGradientDarkenPaint);
            Theme.chat_actionBackgroundGradientDarkenPaint.setAlpha(wasAlpha);
        }

        if (clearScale != 0f) {
            AndroidUtilities.rectTmp.set((int) (x - AndroidUtilities.dp(16) * clearScale), (int) (y - AndroidUtilities.dp(16) * clearScale), (int) (x + AndroidUtilities.dp(16) * clearScale), (int) (y + AndroidUtilities.dp(16) * clearScale));
            path.rewind();
            path.addRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.dp(16), AndroidUtilities.dp(16), Path.Direction.CW);

            canvas.save();
            canvas.clipPath(path, Region.Op.DIFFERENCE);
        }

        AndroidUtilities.rectTmp.set((int) (x - AndroidUtilities.dp(16) * scale), (int) (y - AndroidUtilities.dp(16) * scale), (int) (x + AndroidUtilities.dp(16) * scale), (int) (y + AndroidUtilities.dp(16) * scale));
        Theme.applyServiceShaderMatrix(host.getMeasuredWidth(), AndroidUtilities.displaySize.y, 0, host.getY() + AndroidUtilities.rectTmp.top);
        path.rewind();
        path.addRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.dp(16) * scale, AndroidUtilities.dp(16) * scale, Path.Direction.CW);

        wasAlpha = chatActionBackgroundPaint.getAlpha();
        chatActionBackgroundPaint.setAlpha((int) (iconProgress * 0.4f * wasAlpha));
        canvas.drawPath(path, chatActionBackgroundPaint);
        chatActionBackgroundPaint.setAlpha(wasAlpha);

        if (gradientService) {
            wasAlpha = Theme.chat_actionBackgroundGradientDarkenPaint.getAlpha();
            if (isDark) {
                Theme.chat_actionBackgroundGradientDarkenPaint.setColor(Color.WHITE);
            }
            Theme.chat_actionBackgroundGradientDarkenPaint.setAlpha((int) (iconProgress * 0.4f * wasAlpha));
            canvas.drawPath(path, Theme.chat_actionBackgroundGradientDarkenPaint);
            Theme.chat_actionBackgroundGradientDarkenPaint.setAlpha(wasAlpha);
        }
        if (clearScale != 0f) {
            canvas.restore();
        }

        float outerRingProgress = slidingOuterRingProgress.getValue() / SPRING_MULTIPLIER;
        if (outerRingProgress != 0 && outerRingProgress != 1) {
            float outScale = 1f + outerRingProgress;

            float wasWidth = outlineActionBackgroundPaint.getStrokeWidth();
            float width = (1f - outerRingProgress) * wasWidth;
            if (width != 0f) {
                AndroidUtilities.rectTmp.set((int) (x - AndroidUtilities.dp(16) * outScale + width), (int) (y - AndroidUtilities.dp(16) * outScale + width), (int) (x + AndroidUtilities.dp(16) * outScale - width), (int) (y + AndroidUtilities.dp(16) * outScale - width));
                Theme.applyServiceShaderMatrix(host.getMeasuredWidth(), AndroidUtilities.displaySize.y, 0, host.getY() + AndroidUtilities.rectTmp.top);

                wasAlpha = outlineActionBackgroundPaint.getAlpha();
                outlineActionBackgroundPaint.setAlpha((int) (wasAlpha * iconProgress));

                outlineActionBackgroundPaint.setStrokeWidth(width);
                canvas.drawRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.dp(16) * outScale, AndroidUtilities.dp(16) * outScale, outlineActionBackgroundPaint);
                outlineActionBackgroundPaint.setStrokeWidth(wasWidth);

                outlineActionBackgroundPaint.setAlpha(wasAlpha);

                if (gradientService) {
                    wasAlpha = outlineActionBackgroundDarkenPaint.getAlpha();
                    if (isDark) {
                        outlineActionBackgroundDarkenPaint.setColor(Color.WHITE);
                    }
                    outlineActionBackgroundDarkenPaint.setAlpha((int) (wasAlpha * iconProgress));

                    outlineActionBackgroundDarkenPaint.setStrokeWidth(width);
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, AndroidUtilities.dp(16) * outScale, AndroidUtilities.dp(16) * outScale, outlineActionBackgroundDarkenPaint);
                    outlineActionBackgroundDarkenPaint.setStrokeWidth(wasWidth);
                }
            }
        }

        int alpha = (int) (iconProgress * 0xFF);

        Drawable replyIconDrawable = host.getContext().getResources().getDrawable(
                app.nimarkogram.messenger.AppResourcesHelper.getReplyIconDrawable());
        replyIconDrawable.setAlpha(alpha);
        replyIconDrawable.setBounds((int) (x - replyIconDrawable.getIntrinsicWidth() / 2 * scale), (int) (y - replyIconDrawable.getIntrinsicHeight() / 2 * scale), (int) (x + replyIconDrawable.getIntrinsicWidth() / 2 * scale), (int) (y + replyIconDrawable.getIntrinsicHeight() / 2 * scale));
        replyIconDrawable.draw(canvas);
        replyIconDrawable.setAlpha(255);

        outlineActionBackgroundDarkenPaint.setColor(wasDarkenColor);
        chatActionBackgroundDarkenPaint.setColor(wasDarkenColor);
    }
}
