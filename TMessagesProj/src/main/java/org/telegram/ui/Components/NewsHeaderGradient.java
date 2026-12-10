/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;

import androidx.core.graphics.ColorUtils;

public final class NewsHeaderGradient {
    private final Paint paint = new Paint();
    private final boolean softFade;
    private int lastColor, lastHeight, lastRamp;

    public NewsHeaderGradient() {
        this(false);
    }

    public NewsHeaderGradient(boolean softFade) {
        this.softFade = softFade;
        if (softFade) paint.setDither(true);
    }

    public static int topColor(int color) {
        return ColorUtils.setAlphaComponent(color, 0xE8 * Color.alpha(color) / 285);
    }

    private int[] colors(int color) {
        if (softFade) {
            int[] stops = new int[33];
            int topAlpha = Color.alpha(topColor(color));
            for (int i = 0; i < stops.length; i++) {
                float t = (float) i / (stops.length - 1);
                int alpha = Math.round(topAlpha * (1f - t * t * (3f - 2f * t)));
                stops[i] = ColorUtils.setAlphaComponent(color, alpha);
            }
            return stops;
        }
        int a = Color.alpha(color);
        return new int[] {
            topColor(color),
            ColorUtils.setAlphaComponent(color, 0xB0 * a / 285),
            ColorUtils.setAlphaComponent(color, 0x60 * a / 285),
            ColorUtils.setAlphaComponent(color, 0),
        };
    }

    public void draw(Canvas canvas, int width, int height, int color, int alpha, int ramp) {
        if (width <= 0 || height <= 0 || alpha == 0) return;
        if (paint.getShader() == null || color != lastColor || height != lastHeight || ramp != lastRamp) {
            lastColor = color;
            lastHeight = height;
            lastRamp = ramp;
            paint.setShader(new LinearGradient(0, Math.max(0, height - ramp), 0, height,
                    colors(color), null, Shader.TileMode.CLAMP));
        }
        paint.setAlpha(alpha);
        canvas.drawRect(0, 0, width, height, paint);
    }
}
