/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components.voice;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.icons.CompactIconHelper;
import app.nimarkogram.messenger.icons.IconResources;
import org.telegram.messenger.R;

public final class SpeechControlIcons {
    private Resources resources;
    private long generation;
    private Drawable up, globe;
    private boolean liquid;
    private int upTint, globeTint;

    private void refresh(Context context) {
        Resources next = context.getResources();
        IconResources pack = next instanceof IconResources ? (IconResources) next : null;
        long current = pack == null ? -1 : pack.getReplacementGeneration();
        if (resources == next && generation == current) return;
        resources = next;
        generation = current;
        liquid = pack != null && pack.getAppliedSelection() == AppConfig.ICON_REPLACE_LIQUID_GLASS;
        globe = null;
        up = null;
        upTint = globeTint = 0;
        if (pack != null && pack.hasReplacement(R.drawable.arrow_more)) {
            up = CompactIconHelper.fitTitleDropdown(next.getDrawable(R.drawable.arrow_more, context.getTheme()).mutate());
            up.setBounds(0, 0, up.getIntrinsicWidth(), up.getIntrinsicHeight());
        }
    }

    public void drawChevron(Context context, Canvas canvas, Path stock, Paint paint, float centerY) {
        refresh(context);
        if (up == null) {
            canvas.drawPath(stock, paint);
            return;
        }
        int tint = paint.getColor() | 0xff000000;
        if (upTint != tint) {
            up.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            upTint = tint;
        }
        up.setAlpha(paint.getAlpha());
        int save = canvas.save();
        canvas.translate(0, centerY);
        canvas.rotate(180f);
        canvas.translate(-up.getIntrinsicWidth() / 2f, -up.getIntrinsicHeight() / 2f);
        up.draw(canvas);
        canvas.restoreToCount(save);
    }

    public void drawGlobe(Context context, Canvas canvas, int x, int y, int size, int color, float alpha, boolean dark) {
        refresh(context);
        if (globe == null) globe = resources.getDrawable(R.drawable.msg_language, context.getTheme()).mutate();
        int tint = color | 0xff000000;
        if (globeTint != tint) {
            globe.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            globeTint = tint;
        }
        globe.setAlpha((int) ((color >>> 24) * alpha * (liquid && dark ? .8f : 1f)));
        globe.setBounds(x, y, x + size, y + size);
        globe.draw(canvas);
    }
}
