/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.ActionBar;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourcePaint;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import java.util.Arrays;

public final class ServiceBackground {

    private static final int MAX_BAKED_SIDE = 120;

    private static final ServiceType[] TYPES = ServiceType.values();
    private final State[] states = new State[TYPES.length];
    private float keyWidth, keyHeight, keyX, keyY;

    {
        for (int i = 0; i < states.length; i++) {
            states[i] = new State();
        }
    }

    private final Rect srcRect = new Rect(), dstRect = new Rect();
    private final PorterDuffXfermode srcMode = new PorterDuffXfermode(PorterDuff.Mode.SRC);
    private final GlassSourceBitmap rawSource = new GlassSourceBitmap();

    private int maxBakedSide = MAX_BAKED_SIDE;
    private int darken;
    private @Nullable Bitmap transitionFrom;
    private float transitionProgress = 1f;
    private int config;

    private final MotionBackgroundDrawable.PixelsListener pixelsListener = this::onPixelsChanged;

    public ServiceBackground() {
        MotionBackgroundDrawable.addPixelsListener(pixelsListener);
    }

    private void onPixelsChanged(Bitmap bitmap) {
        for (State v : states) {
            if (v.baked != null && v.source == bitmap && hasBitmap(v)) {
                bake(v);
            }
        }
    }

    public void setColor(@NonNull ServiceType type, int color) {
        final State v = state(type);
        v.color.setColor(color);
    }

    public int getColor(@NonNull ServiceType type) {
        return state(type).color.getColor();
    }

    public void setSource(@Nullable Bitmap source, @Nullable GlassSourceBitmap.Placement placement) {
        for (ServiceType type : ServiceType.values()) {
            setSource(type, source, placement);
        }
    }

    public void setSource(@NonNull ServiceType type, @Nullable Bitmap source, @Nullable GlassSourceBitmap.Placement placement) {
        final State v = state(type);
        v.placement = placement;
        v.bitmap.setPlacement(placement);
        if (v.source != source) {
            v.source = source;
            v.drawableSource = isHardware(source) ? source.copy(Bitmap.Config.ARGB_8888, false) : source;
            v.bakedConfig = -1;
        }
    }

    public @Nullable Bitmap getSource() {
        return state(ServiceType.ACTION).source;
    }

    public @Nullable GlassSourceBitmap.Placement getPlacement() {
        return state(ServiceType.ACTION).placement;
    }

    public void setMaxBakedSide(int side) {
        if (maxBakedSide != side) {
            maxBakedSide = side;
            config++;
        }
    }

    public void setDarken(int color) {
        if (darken != color) {
            darken = color;
            config++;
        }
    }

    public void setMatrix(@NonNull ServiceType type, @Nullable ColorMatrix matrix, int alpha) {
        final State v = state(type);
        final float[] values = matrix != null ? matrix.getArray() : null;
        v.alpha = alpha / 255f;
        if (Arrays.equals(values, v.matrixValues)) {
            return;
        }
        v.matrixValues = values != null ? values.clone() : null;
        v.hasMatrix = matrix != null;
        v.bakePaint.setColorFilter(matrix != null ? new ColorMatrixColorFilter(matrix) : null);
        v.bakedConfig = -1;
    }

    public void setTransition(@Nullable Bitmap from, float progress) {
        if (progress >= 1f) {
            from = null;
        }
        if (transitionFrom != from || from != null && transitionProgress != progress) {
            transitionFrom = from;
            transitionProgress = progress;
            config++;
        }
    }

    public boolean hasGradient() {
        return hasBitmap(state(ServiceType.ACTION));
    }

    public void apply(@NonNull ServiceType type, @NonNull Paint paint, float width, float height, float x, float y, float alpha) {
        final State v = state(type);
        final GlassSourcePaint source = get(v);
        source.applyTo(paint, width, height, x, y, source == v.bitmap ? alpha * v.alpha : alpha);
    }

    public void applyRaw(@NonNull ServiceType type, @NonNull Paint paint, float width, float height, float x, float y, float alpha) {
        final State v = state(type);
        if (hasBitmap(v)) {
            rawSource.setBitmap(v.drawableSource);
            rawSource.setPlacement(v.placement);
            rawSource.applyTo(paint, width, height, x, y, alpha * v.alpha);
        } else {
            v.color.applyTo(paint, width, height, x, y, alpha);
        }
    }

    void setKeyPaintPosition(float width, float height, float x, float y) {
        keyWidth = width;
        keyHeight = height;
        keyX = x;
        keyY = y;
        for (ServiceType type : TYPES) {
            if (state(type).keyPaint != null) getKeyPaint(type);
        }
    }

    public @NonNull Paint getKeyPaint(@NonNull ServiceType type) {
        final State v = state(type);
        if (v.keyPaint == null) v.keyPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        apply(type, v.keyPaint, keyWidth > 0 ? keyWidth : AndroidUtilities.displaySize.x,
                keyHeight > 0 ? keyHeight : AndroidUtilities.displaySize.y, keyX, keyY, 1f);
        return v.keyPaint;
    }

    private @NonNull State state(@NonNull ServiceType type) {
        return states[type.ordinal()];
    }

    private static boolean hasBitmap(State v) {
        return v.hasMatrix && v.drawableSource != null && !v.drawableSource.isRecycled();
    }

    private @NonNull GlassSourcePaint get(State v) {
        if (!hasBitmap(v)) {
            if (v != state(ServiceType.MESSAGE_SELECTED) && darken != 0) {
                v.darkenedColor.setColor(ColorUtils.compositeColors(darken, v.color.getColor()));
                return v.darkenedColor;
            }
            return v.color;
        }
        bake(v);
        return v.bitmap;
    }

    private void bake(State v) {
        final Bitmap source = v.drawableSource;
        final int generation = source.getGenerationId();
        if (v.bakedConfig == config && v.bakedGeneration == generation && v.baked != null) {
            return;
        }
        v.bakedConfig = config;
        v.bakedGeneration = generation;

        final float scale = Math.min(1f, (float) maxBakedSide / Math.max(source.getWidth(), source.getHeight()));
        final int width = Math.max(1, Math.round(source.getWidth() * scale));
        final int height = Math.max(1, Math.round(source.getHeight() * scale));
        if (v.baked == null || v.baked.getWidth() != width || v.baked.getHeight() != height) {
            v.baked = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            v.bakedCanvas = new Canvas(v.baked);
            v.bitmap.setBitmap(v.baked);
        }

        dstRect.set(0, 0, width, height);
        v.bakePaint.setAlpha(0xFF);
        v.bakePaint.setXfermode(srcMode);
        final Bitmap from = transitionFrom != null && !transitionFrom.isRecycled() && !isHardware(transitionFrom) ? transitionFrom : null;
        if (from != null) {
            srcRect.set(0, 0, from.getWidth(), from.getHeight());
            v.bakedCanvas.drawBitmap(from, srcRect, dstRect, v.bakePaint);
            v.bakePaint.setXfermode(null);
            v.bakePaint.setAlpha(Math.round(0xFF * transitionProgress));
        }
        srcRect.set(0, 0, source.getWidth(), source.getHeight());
        v.bakedCanvas.drawBitmap(source, srcRect, dstRect, v.bakePaint);
        v.bakePaint.setXfermode(null);
        if (darken != 0 && v != state(ServiceType.MESSAGE_SELECTED)) {
            v.bakedCanvas.drawColor(darken);
        }
    }

    private static boolean isHardware(@Nullable Bitmap bitmap) {
        return bitmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.getConfig() == Bitmap.Config.HARDWARE;
    }

    private static final class State {
        @Nullable float[] matrixValues;
        final GlassSourceBitmap bitmap = new GlassSourceBitmap();
        final GlassSourceColor color = new GlassSourceColor();
        final GlassSourceColor darkenedColor = new GlassSourceColor();
        final Paint bakePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        @Nullable Paint keyPaint;
        @Nullable Bitmap source;
        @Nullable GlassSourceBitmap.Placement placement;
        @Nullable Bitmap drawableSource;
        boolean hasMatrix;
        float alpha = 1f;
        int bakedConfig = -1;
        int bakedGeneration;
        @Nullable Bitmap baked;
        @Nullable Canvas bakedCanvas;
    }
}
