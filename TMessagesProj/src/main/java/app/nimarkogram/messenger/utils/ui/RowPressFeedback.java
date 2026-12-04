/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.utils.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.util.StateSet;
import android.view.View;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;

public final class RowPressFeedback {
    private RowPressFeedback() {}

    public static void apply(View row, Theme.ResourcesProvider theme, int radiusDp) {
        RippleDrawable selector = (RippleDrawable) (row.getBackground() == null || radiusDp <= 0
                ? Theme.getSelectorDrawable(false, theme)
                : Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_listSelector, theme), radiusDp, radiusDp));
        SelectorColor color = new SelectorColor();
        ThemeBind.custom(row, android.R.attr.foreground, Theme.key_listSelector, theme,
                color::getDefaultColor, value -> {
                    color.value = value;
                    row.invalidate();
                });
        selector.setColor(color);
        row.setForeground(selector);
    }

    private static final class SelectorColor extends ColorStateList {
        private int value;

        SelectorColor() {
            super(new int[][] { StateSet.WILD_CARD }, new int[] { Color.TRANSPARENT });
        }

        @Override
        public int getDefaultColor() {
            return value;
        }

        @Override
        public int getColorForState(int[] stateSet, int defaultColor) {
            return value;
        }

        @Override
        public boolean isOpaque() {
            return Color.alpha(value) == 255;
        }
    }
}
