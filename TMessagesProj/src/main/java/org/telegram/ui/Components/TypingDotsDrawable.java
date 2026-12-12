/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import app.nimarkogram.messenger.utils.UiAnimationClock;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.view.animation.DecelerateInterpolator;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;

public class TypingDotsDrawable extends StatusDrawable {

    private static final float RESTING_RADIUS = 1.33f;

    private int currentAccount = UserConfig.selectedAccount;
    private boolean isChat = false;
    private float[] scales = {RESTING_RADIUS, RESTING_RADIUS, RESTING_RADIUS};
    private float[] startTimes = new float[] {0, 150, 300};
    private float[] elapsedTimes = new float[] {0, 0, 0};
    private long lastUpdateTime = 0;
    private int visualEpoch;
    private boolean started = false;
    private DecelerateInterpolator decelerateInterpolator = new DecelerateInterpolator();
    private boolean ignoreAnimationLocks;

    private Paint currentPaint;

    public TypingDotsDrawable(boolean createPaint) {
        if (createPaint) {
            currentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        }
    }

    public void setIgnoreAnimationLocks() {
        this.ignoreAnimationLocks = true;
    }

    @Override
    public void setColor(int color) {
        if (currentPaint != null) {
            currentPaint.setColor(color);
        }
    }

    public void setIsChat(boolean value) {
        isChat = value;
    }

    private void update() {
        long newTime = UiAnimationClock.now();
        int epoch = UiAnimationClock.epoch();
        long dt = epoch == visualEpoch ? Math.max(0L, newTime - lastUpdateTime) : 0L;
        visualEpoch = epoch;
        lastUpdateTime = newTime;
        if (dt > 50) {
            dt = 50;
        }

        for (int a = 0; a < 3; a++) {
            elapsedTimes[a] += dt;
            float timeSinceStart = elapsedTimes[a] - startTimes[a];
            if (timeSinceStart > 0) {
                if (timeSinceStart <= 320) {
                    float diff = decelerateInterpolator.getInterpolation(timeSinceStart / 320.0f);
                    scales[a] = RESTING_RADIUS + diff;
                } else if (timeSinceStart <= 640) {
                    float diff = decelerateInterpolator.getInterpolation((timeSinceStart - 320.0f) / 320.0f);
                    scales[a] = RESTING_RADIUS + (1 - diff);
                } else if (timeSinceStart >= 800) {
                    elapsedTimes[a] = 0;
                    startTimes[a] = 0;
                    scales[a] = RESTING_RADIUS;
                } else {
                    scales[a] = RESTING_RADIUS;
                }
            } else {
                scales[a] = RESTING_RADIUS;
            }
        }

        invalidateLimited();
    }

    public void start() {
        lastUpdateTime = UiAnimationClock.now();
        visualEpoch = UiAnimationClock.epoch();
        started = true;
        invalidateSelf();
    }

    public void stop() {
        cancelDelayedUpdate();
        for (int a = 0; a < 3; a++) {
            elapsedTimes[a] = 0;
            scales[a] = RESTING_RADIUS;
        }
        startTimes[0] = 0;
        startTimes[1] = 150;
        startTimes[2] = 300;
        started = false;
    }

    @Override
    public void draw(Canvas canvas) {
        int x = getBounds().left;
        int y;
        if (isChat) {
            y = AndroidUtilities.dp(8.5f) + getBounds().top;
        } else {
            y = AndroidUtilities.dp(9.3f) + getBounds().top;
        }
        Paint paint;
        if (currentPaint == null) {
            paint = Theme.chat_statusPaint;
            paint.setAlpha(255);
        } else {
            paint = currentPaint;
        }

        canvas.drawCircle(x + AndroidUtilities.dp(3), y, scales[0] * AndroidUtilities.density, paint);
        canvas.drawCircle(x + AndroidUtilities.dp(9), y, scales[1] * AndroidUtilities.density, paint);
        canvas.drawCircle(x + AndroidUtilities.dp(15), y, scales[2] * AndroidUtilities.density, paint);
        checkUpdate();
    }

    private Runnable delayedUpdate;

    private void cancelDelayedUpdate() {
        if (delayedUpdate != null) {
            AndroidUtilities.cancelRunOnUIThread(delayedUpdate);
            delayedUpdate = null;
        }
    }

    private void checkUpdate() {
        if (started) {
            if (!NotificationCenter.getInstance(currentAccount).isAnimationInProgress() || ignoreAnimationLocks) {
                cancelDelayedUpdate();
                update();
            } else if (delayedUpdate == null) {
                delayedUpdate = () -> {
                    delayedUpdate = null;
                    checkUpdate();
                };
                AndroidUtilities.runOnUIThread(delayedUpdate, 100);
            }
        }
    }

    public boolean isStarted() {
        return started;
    }

    @Override
    public void setAlpha(int alpha) {

    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        if (currentPaint != null) {
            currentPaint.setColorFilter(cf);
        }
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSPARENT;
    }

    @Override
    public int getIntrinsicWidth() {
        return AndroidUtilities.dp(18);
    }

    @Override
    public int getIntrinsicHeight() {
        return AndroidUtilities.dp(18);
    }
}
