/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.icons.ControlIconStyle;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;

public class VideoMessageDualIcon extends Drawable {

    private final ControlIconStyle style = new ControlIconStyle();
    private int drawnPack = -1;
    private float drawnScale;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path(), gap = new Path(), broken = new Path();
    private float brokenAngle = Float.NaN, brokenCx, brokenCy;
    private int idleColor = 0xFF404040, activeColor = 0xFF2C9BF0;
    private float activeK, activeFrom, activeTo;
    private long activeStart;
    private float angle = -45f, angleFrom = -45f, angleTo = -45f;
    private long angleStart;
    private float islandRadius;
    private final RectF rect = new RectF();

    public VideoMessageDualIcon() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(AndroidUtilities.dpf2(1.66f));
    }

    public void setColors(int idle, int active) {
        idleColor = idle;
        activeColor = active;
        invalidateSelf();
    }

    public void setIslandRadius(float radius) {
        islandRadius = radius;
    }

    public void setActive(boolean active) {
        activeFrom = activeK;
        activeTo = active ? 1f : 0f;
        if (ControlIconStyle.animationsEnabled()) {
            activeStart = SystemClock.uptimeMillis();
        } else {
            activeFrom = activeK = activeTo;
            activeStart = 0;
        }
        invalidateSelf();
    }

    public void setCorner(int corner) {
        final float target = -45f + 90f * corner;
        float delta = ((target - angle) % 360f + 540f) % 360f - 180f;
        if (Math.abs(Math.abs(delta) - 180f) < 1f) delta = 180f;
        angleFrom = angle;
        angleTo = angle + delta;
        if (ControlIconStyle.animationsEnabled()) {
            angleStart = SystemClock.uptimeMillis();
        } else {
            angleFrom = angle = angleTo;
            angleStart = 0;
        }
        invalidateSelf();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final long now = SystemClock.uptimeMillis();
        boolean running = false;
        final float ta = activeStart == 0 ? 1f : Math.min(1f, (now - activeStart) / 220f);
        activeK = activeFrom + (activeTo - activeFrom) * CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(ta);
        if (ta < 1f) running = true;
        final float tg = angleStart == 0 ? 1f : Math.min(1f, (now - angleStart) / 420f);
        angle = angleFrom + (angleTo - angleFrom) * CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(tg);
        if (tg < 1f) running = true;

        final float cx = getBounds().exactCenterX(), cy = getBounds().exactCenterY();
        if (activeK > 0 && islandRadius > 0) {
            fill.setColor(activeColor);
            fill.setAlpha((int) (255 * activeK));
            canvas.drawCircle(cx, cy, islandRadius, fill);
        }
        final int color = ColorUtils.blendARGB(idleColor, 0xFFFFFFFF, activeK);
        final float s = AndroidUtilities.dpf2(22) / 72f;
        final double rad = Math.toRadians(angle);
        final float px = cx + (float) (Math.cos(rad) * Math.sqrt(2.0)) * 12.5f * s;
        final float py = cy + (float) (Math.sin(rad) * Math.sqrt(2.0)) * 17.5f * s;
        final int pack = ControlIconStyle.applied(this);
        final boolean solar = pack == AppConfig.ICON_REPLACE_SOLAR;
        final boolean liquid = pack == AppConfig.ICON_REPLACE_LIQUID_GLASS;
        final boolean plumpy = pack == AppConfig.ICON_REPLACE_PLUMPY;
        if (angle != brokenAngle || cx != brokenCx || cy != brokenCy || pack != drawnPack || drawnScale != s) {
            drawnPack = pack;
            drawnScale = s;
            brokenAngle = angle;
            brokenCx = cx;
            brokenCy = cy;
            stroke.setStrokeWidth((solar ? 5.1f : liquid ? 5.4f : 4.8f) * s);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            float rx = (plumpy ? 18.5f : 16.5f) * s;
            float ry = (plumpy ? 29f : 25.5f) * s;
            float corner = (solar ? 9f : plumpy ? 10f : 6f) * s;
            rect.set(cx - rx, cy - ry, cx + rx, cy + ry);
            outline.rewind();
            outline.addRoundRect(rect, corner, corner, Path.Direction.CW);
            if (plumpy) broken.set(outline);
            else stroke.getFillPath(outline, broken);
            gap.rewind();
            gap.addCircle(px, py, (plumpy ? 14.5f : 16.3f) * s, Path.Direction.CW);
            broken.op(gap, Path.Op.DIFFERENCE);
        }
        fill.setColor(color);
        fill.setAlpha(plumpy ? 183 : 255);
        if (liquid) {
            float mid = (cx + cy) * .5f;
            style.glass(fill, pack, mid - 25f * s, mid + 25f * s);
        }
        canvas.drawPath(broken, fill);
        if (plumpy) {
            float home = Math.max(0, Math.min(1, (cy - py) / (12f * s)));
            if (home > 0) {
                fill.setAlpha(Math.round(home * 255));
                canvas.drawRoundRect(cx - 8f * s, cy + 18f * s, cx + 8f * s, cy + 22f * s, 2f * s, 2f * s, fill);
            }
            fill.setAlpha(255);
        }
        if (solar || liquid) {
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(stroke.getStrokeWidth());
            canvas.drawCircle(px, py, (solar ? 9f : 9.6f) * s, fill);
            fill.setStyle(Paint.Style.FILL);
        } else {
            canvas.drawCircle(px, py, (plumpy ? 9.5f : 11f) * s, fill);
        }
        if (liquid) fill.setShader(null);
        if (running) invalidateSelf();
    }

    @Override
    public int getIntrinsicWidth() {
        return AndroidUtilities.dp(30);
    }

    @Override
    public int getIntrinsicHeight() {
        return AndroidUtilities.dp(30);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
