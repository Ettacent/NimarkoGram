/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons;

import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;

import app.nimarkogram.messenger.AppConfig;

public final class ControlIconStyle {
    private Shader gradient;
    private int gradientColor;
    private float start, end;

    public static boolean animationsEnabled() {
        return SharedConfig.animationsEnabled()
                && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? ValueAnimator.areAnimatorsEnabled() : AndroidUtilities.getAnimatorDurationScale() > 0f);
    }

    public static IconResources resources(Drawable drawable) {
        if (drawable.getCallback() instanceof View view) {
            Resources resources = view.getResources();
            if (resources instanceof IconResources icons) return icons;
        }
        return null;
    }

    public static int applied(Drawable drawable) {
        IconResources icons = resources(drawable);
        return icons == null ? AppConfig.ICON_REPLACE_NONE : icons.getAppliedSelection();
    }

    public void glass(Paint paint, int pack, float from, float to) {
        if (pack != AppConfig.ICON_REPLACE_LIQUID_GLASS) {
            paint.setShader(null);
            return;
        }
        int rgb = paint.getColor() & 0x00FFFFFF;
        if (gradient == null || gradientColor != rgb || start != from || end != to) {
            start = from;
            end = to;
            gradientColor = rgb;
            gradient = new LinearGradient(from, from, to, to,
                    new int[] {0xFF000000 | rgb, 0x9E000000 | rgb, 0xEE000000 | rgb},
                    null, Shader.TileMode.CLAMP);
        }
        paint.setShader(gradient);
    }

    public void chevron(Drawable owner, Paint paint, float side) {
        int pack = applied(owner);
        float width = switch (pack) {
            case AppConfig.ICON_REPLACE_SOLAR -> side * (1.55f / 18f);
            case AppConfig.ICON_REPLACE_LIQUID_GLASS -> side * (2.08f / 18f);
            case AppConfig.ICON_REPLACE_PLUMPY -> side * (2.24f / 18f);
            default -> AndroidUtilities.dp(1.33f);
        };
        paint.setStrokeWidth(width);
        glass(paint, pack, side * .22f, side * .78f);
    }
}
