/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.Components.RLottieDrawable;
import app.nimarkogram.messenger.icons.AnimatedIconCatalog;
import app.nimarkogram.messenger.icons.AnimatedIconRenderer;
import app.nimarkogram.messenger.icons.IconResources;
import app.nimarkogram.messenger.AppConfig;

final class NewsModeToggleIcon extends Drawable {
    private final int size = AndroidUtilities.dp(24);
    private final ImageView view;
    private final Drawable compactGlyph, expandedGlyph;
    private final Paint heldPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fallbackPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF fallbackBounds = new RectF();
    private final AnimatedIconRenderer fallbackRenderer = new AnimatedIconRenderer();
    private ColorFilter colorFilter;
    private ColorFilter shrinkDefaultFilter, enlargeDefaultFilter;
    private RLottieDrawable shrink, enlarge, requested;
    private Bitmap heldFrame;
    private Canvas frameCanvas;
    private int lastPack = -1;
    private Drawable packCompact, packExpanded;
    private boolean requestedExpanded, shownExpanded, presented, released;

    NewsModeToggleIcon(ImageView view) {
        this.view = view;
        compactGlyph = view.getContext().getDrawable(R.drawable.news_expanded).mutate();
        expandedGlyph = view.getContext().getDrawable(R.drawable.news_compact).mutate();
    }

    private RLottieDrawable load(int resource) {
        RLottieDrawable drawable = new RLottieDrawable(resource, size, size, false, null);
        drawable.setMasterParent(view);
        drawable.setPlayInDirectionOfCustomEndFrame(true);
        drawable.setAutoRepeat(0);
        drawable.setInvalidateOnProgressSet(true);
        if (resource == R.raw.media_shrink) shrinkDefaultFilter = drawable.getPaint().getColorFilter();
        else enlargeDefaultFilter = drawable.getPaint().getColorFilter();
        if (colorFilter != null) drawable.setColorFilter(colorFilter);
        return drawable;
    }

    void show(boolean expanded, boolean animated) {
        if (released) return;
        if (requested != null) requested.stop();
        requestedExpanded = expanded;
        if (animated) {
            if (expanded) {
                if (enlarge == null) enlarge = load(R.raw.media_enlarge);
                requested = enlarge;
            } else {
                if (shrink == null) shrink = load(R.raw.media_shrink);
                requested = shrink;
            }
            requested.setCurrentFrame(0, true, true);
        } else {
            shownExpanded = expanded;
            requested = null;
            presented = false;
        }
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        if (released) return;
        int pack = AppConfig.iconReplacement;
        if (lastPack != pack) {
            lastPack = pack;
            presented = false;
            packCompact = packExpanded = null;
        }
        boolean usesPack = pack == AppConfig.ICON_REPLACE_SOLAR || pack == AppConfig.ICON_REPLACE_LIQUID_GLASS
                || pack == AppConfig.ICON_REPLACE_PLUMPY;
        IconResources.NavigationIcons artwork = IconResources.activeNavigationIcons();
        if (artwork != null && artwork.selection != pack) artwork = null;
        boolean packReady = artwork != null && valid(artwork.getIcon(R.drawable.voice_expand))
                && valid(artwork.getIcon(R.drawable.voice_minimize));
        if (requested != null) {
            if (!requested.hasRenderingBitmap() || usesPack && !packReady) requested.updateCurrentFrame(SystemClock.uptimeMillis(), false);
            if (requested.hasRenderingBitmap() && (!usesPack || packReady)) {
                if (heldFrame == null) {
                    heldFrame = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    frameCanvas = new Canvas(heldFrame);
                }
                heldFrame.eraseColor(0);
                requested.setBounds(0, 0, size, size);
                requested.draw(frameCanvas);
                shownExpanded = requestedExpanded;
                presented = true;
            }
        }
        if (presented) {
            canvas.drawBitmap(heldFrame, null, getBounds(), heldPaint);
        } else {
            fallbackBounds.set(getBounds());
            int raw = shownExpanded ? R.raw.media_enlarge : R.raw.media_shrink;
            var spec = AnimatedIconCatalog.get(raw);
            float endpoint = spec.frames[spec.frames.length - 1];
            if (packReady && fallbackRenderer.draw(artwork, canvas, spec, endpoint, (int) endpoint + 1,
                    fallbackBounds, fallbackPaint, 0, colorFilter != null)) return;
            Drawable glyph = shownExpanded ? expandedGlyph : compactGlyph;
            if (usesPack) {
                if (packCompact == null) {
                    IconResources wrapped = IconResources.forCallButton(view.getContext());
                    android.content.res.Resources resources = wrapped != null ? wrapped : view.getResources();
                    packCompact = resources.getDrawable(R.drawable.voice_expand, view.getContext().getTheme()).mutate();
                    packExpanded = resources.getDrawable(R.drawable.voice_minimize, view.getContext().getTheme()).mutate();
                }
                glyph = shownExpanded ? packExpanded : packCompact;
                glyph.setAlpha(heldPaint.getAlpha());
                glyph.setColorFilter(colorFilter);
            }
            glyph.setBounds(getBounds());
            glyph.draw(canvas);
        }
    }

    private static boolean valid(IconResources.PreparedIcon icon) {
        return icon != null && !icon.bitmap.isRecycled();
    }

    @Override public void setAlpha(int alpha) {
        heldPaint.setAlpha(alpha);
        fallbackPaint.setAlpha(alpha);
        compactGlyph.setAlpha(alpha);
        expandedGlyph.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        if (colorFilter != filter) presented = false;
        colorFilter = filter;
        fallbackPaint.setColorFilter(filter);
        compactGlyph.setColorFilter(filter);
        expandedGlyph.setColorFilter(filter);
        if (shrink != null) shrink.setColorFilter(filter != null ? filter : shrinkDefaultFilter);
        if (enlarge != null) enlarge.setColorFilter(filter != null ? filter : enlargeDefaultFilter);
        invalidateSelf();
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    void release() {
        if (released) return;
        released = true;
        presented = false;
        frameCanvas = null;
        heldFrame = null;
        if (shrink != null) shrink.recycle(true);
        if (enlarge != null) enlarge.recycle(true);
    }
}
