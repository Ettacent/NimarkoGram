/* Copyright (C) 2026 Ettacent */

/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.Region;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.CombinedDrawable;

public final class CompactIconHelper {
    private CompactIconHelper() { }

    public static Drawable getDrawable(Context context, int resourceId) {
        Resources resources = context.getResources();
        Drawable icon = resources.getDrawable(resourceId, context.getTheme()).mutate();
        if (!(resources instanceof IconResources)
                || !((IconResources) resources).hasReplacement(resourceId)) {
            return icon;
        }
        Drawable stock = IconResources.getStockDrawable(context, resourceId).mutate();
        return fitActionIcon(icon, stock);
    }

    public static Drawable withLockClearance(Context context, Drawable base) {
        if (base == null || !(context.getResources() instanceof IconResources pack)
                || !pack.hasReplacement(org.telegram.messenger.R.drawable.msg_gallery_locked2)) return base;
        return new InsetDrawable(base, 0) {
            private final Path corner = new Path();

            @Override
            protected void onBoundsChange(Rect bounds) {
                super.onBoundsChange(bounds);
                float unitX = bounds.width() / 24f, unitY = bounds.height() / 24f;
                corner.rewind();
                corner.addRoundRect(bounds.left + 14 * unitX, bounds.top - 4 * unitY,
                        bounds.right + 4 * unitX, bounds.top + 12 * unitY,
                        3 * unitX, 3 * unitY, Path.Direction.CW);
            }

            @Override
            public void draw(Canvas canvas) {
                int save = canvas.save();
                canvas.clipPath(corner, Region.Op.DIFFERENCE);
                super.draw(canvas);
                canvas.restoreToCount(save);
            }
        };
    }

    private static Drawable fitActionIcon(Drawable icon, Drawable stock) {
        RectF stockInk = getInkBounds(stock, 25);
        RectF iconInk = getInkBounds(icon, 25);
        if (stockInk.isEmpty() || iconInk.isEmpty()) {
            return icon;
        }
        float scale = Math.min(1f, Math.min(stockInk.width() / iconInk.width(), stockInk.height() / iconInk.height()));
        CombinedDrawable result = new CombinedDrawable(new ColorDrawable(Color.TRANSPARENT), icon);
        result.setCustomSize(stock.getIntrinsicWidth(), stock.getIntrinsicHeight());
        result.setIconSize(Math.max(1, Math.round(icon.getIntrinsicWidth() * scale)),
                Math.max(1, Math.round(icon.getIntrinsicHeight() * scale)));
        return result;
    }

    public static Drawable fitTitleDropdown(Drawable icon) {
        final int slotWidth = AndroidUtilities.dp(12), slotHeight = AndroidUtilities.dp(10);
        final int sourceWidth = icon.getIntrinsicWidth() > 0 ? icon.getIntrinsicWidth() : slotWidth;
        final int sourceHeight = icon.getIntrinsicHeight() > 0 ? icon.getIntrinsicHeight() : slotHeight;
        RectF ink;
        try {
            ink = getInkBounds(icon, 0);
        } catch (RuntimeException unavailable) {
            ink = new RectF();
        }
        if (ink.isEmpty()) {
            ink.set(0, 0, sourceWidth, sourceHeight);
        }
        final float scale = Math.min(AndroidUtilities.dp(10) / ink.width(), AndroidUtilities.dp(8) / ink.height());
        final int width = Math.max(1, Math.round(sourceWidth * scale));
        final int height = Math.max(1, Math.round(sourceHeight * scale));
        CombinedDrawable result = new CombinedDrawable(new ColorDrawable(Color.TRANSPARENT), icon);
        result.setCustomSize(slotWidth, slotHeight);
        result.setIconSize(width, height);
        result.setIconOffset(Math.round(width / 2 - ink.centerX() / sourceWidth * width),
                Math.round(height / 2 - ink.centerY() / sourceHeight * height));
        return result;
    }

    private static RectF getInkBounds(Drawable drawable, int alphaThreshold) {
        int width = drawable.getIntrinsicWidth();
        int height = drawable.getIntrinsicHeight();
        if (width <= 0 || height <= 0) {
            return new RectF();
        }
        float sampleScale = Math.min(1f, 128f / Math.max(width, height));
        int sampleWidth = Math.max(1, Math.round(width * sampleScale));
        int sampleHeight = Math.max(1, Math.round(height * sampleScale));
        Bitmap sample = Bitmap.createBitmap(sampleWidth, sampleHeight, Bitmap.Config.ARGB_8888);
        Rect bounds = new Rect(drawable.getBounds());
        try {
            drawable.setBounds(0, 0, sampleWidth, sampleHeight);
            drawable.draw(new Canvas(sample));
            int[] pixels = new int[sampleWidth * sampleHeight];
            sample.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight);
            int left = sampleWidth, top = sampleHeight, right = -1, bottom = -1;
            for (int y = 0; y < sampleHeight; y++) {
                for (int x = 0; x < sampleWidth; x++) {
                    if (Color.alpha(pixels[y * sampleWidth + x]) > alphaThreshold) {
                        left = Math.min(left, x);
                        top = Math.min(top, y);
                        right = Math.max(right, x);
                        bottom = Math.max(bottom, y);
                    }
                }
            }
            if (right < left || bottom < top) {
                return new RectF();
            }
            return new RectF(left * (float) width / sampleWidth, top * (float) height / sampleHeight,
                    (right + 1) * (float) width / sampleWidth, (bottom + 1) * (float) height / sampleHeight);
        } finally {
            drawable.setBounds(bounds);
            sample.recycle();
        }
    }
}
