/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;

import androidx.core.graphics.ColorUtils;

import static org.telegram.messenger.AndroidUtilities.dp;

public final class NewsHeaderGradient {
    private final Paint paint = new Paint();
    private int lastColor, lastHeight, lastRamp;

    public static int topColor(int color) {
        return ColorUtils.setAlphaComponent(color, 0xE8 * Color.alpha(color) / 285);
    }

    public void draw(Canvas canvas, int width, int height, int color, int alpha, int ramp) {
        if (width <= 0 || height <= 0 || alpha == 0) return;
        if (paint.getShader() == null || color != lastColor || height != lastHeight || ramp != lastRamp) {
            lastColor = color;
            lastHeight = height;
            lastRamp = ramp;
            int a = Color.alpha(color);
            paint.setShader(new LinearGradient(0, Math.max(0, height - ramp), 0, height, new int[] {
                topColor(color),
                ColorUtils.setAlphaComponent(color, 0xB0 * a / 285),
                ColorUtils.setAlphaComponent(color, 0x60 * a / 285),
                ColorUtils.setAlphaComponent(color, 0),
            }, null, Shader.TileMode.CLAMP));
        }
        paint.setAlpha(alpha);
        canvas.drawRect(0, 0, width, height, paint);
    }
}
