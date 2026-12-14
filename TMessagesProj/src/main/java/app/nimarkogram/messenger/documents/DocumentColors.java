/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.documents;

import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

final class DocumentColors {
    private DocumentColors() {}

    static int text(int color, int surface) {
        return readable(color, surface, 4.5);
    }

    static int icon(int color, int surface) {
        return readable(color, surface, 3.0);
    }

    private static int readable(int color, int surface, double minimum) {
        surface |= 0xff000000;
        if (ColorUtils.calculateContrast(color, surface) >= minimum) return color;
        int target = ColorUtils.calculateContrast(Color.WHITE, surface) > ColorUtils.calculateContrast(Color.BLACK, surface)
                ? Color.WHITE : Color.BLACK;
        int low = 0, high = 256;
        while (low + 1 < high) {
            int middle = (low + high) >>> 1;
            int candidate = ColorUtils.blendARGB(color, target, middle / 256f);
            if (ColorUtils.calculateContrast(candidate, surface) >= minimum) high = middle;
            else low = middle;
        }
        return ColorUtils.blendARGB(color, target, high / 256f);
    }

    static int search(int accent, int paper, int text) {
        paper |= 0xff000000;
        int color = icon(accent | 0xff000000, paper);
        for (int alpha = 85; alpha >= 13; alpha -= 6) {
            int mark = ColorUtils.setAlphaComponent(color, alpha);
            int secondary = ColorUtils.setAlphaComponent(mark, alpha / 3);
            if (ColorUtils.calculateContrast(text, ColorUtils.compositeColors(mark, paper)) >= 4.5
                    && ColorUtils.calculateContrast(text, ColorUtils.compositeColors(secondary, paper)) >= 4.5) {
                return mark;
            }
        }
        return Color.TRANSPARENT;
    }
}
