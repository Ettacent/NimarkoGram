package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.Utilities;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;

public class ProfileBackdrop {

    private static final float TEXELS = 160f;
    private static final float CENTER_Y = 0.2f;
    private static final float MIDDLE_STOP = 0.5f;

    private Bitmap bitmap, sectionsBitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint sectionsPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private final Matrix texelsMatrix = new Matrix();
    private final Matrix sectionsMatrix = new Matrix();
    private final GlassSourceBitmap sectionsSource = new GlassSourceBitmap();
    private final float[] geom = new float[7];
    private final int[] colors = new int[3];

    private int width, height, centerColor, edgeColor;
    private boolean dark;
    private float cell;

    public boolean isReady() {
        return bitmap != null;
    }

    private final RectF sourceRect = new RectF();
    private long generation;

    private final GlassSource sectionsGlassSource = new GlassSource() {
        @Override
        public void draw(@NonNull Canvas canvas, float left, float top, float right, float bottom) {
            if (sectionsBitmap == null) {
                return;
            }
            sectionsSource.setMatrix(texelsMatrix);
            sourceRect.set(left, top, right, bottom);
            sectionsSource.drawRoundRect(canvas, sourceRect, 0f, 0f, 1f);
        }

        @Override
        public long getGenerationId() {
            return generation;
        }
    };

    public GlassSource getSectionsSource() {
        return sectionsGlassSource;
    }

    public int getTopColor() {
        return bitmap == null ? 0 : bitmap.getPixel(bitmap.getWidth() / 2, 0);
    }

    public boolean update(int width, int height, int centerColor, int edgeColor, boolean dark) {
        if (width <= 0 || height <= 0) {
            return false;
        }
        if (bitmap != null && this.width == width && this.height == height && this.centerColor == centerColor && this.edgeColor == edgeColor && this.dark == dark) {
            return false;
        }
        this.width = width;
        this.height = height;
        this.centerColor = centerColor;
        this.edgeColor = edgeColor;
        if (this.dark != dark || sectionsPaint.getColorFilter() == null) {
            this.dark = dark;
            sectionsPaint.setColorFilter(new ColorMatrixColorFilter(createSectionsMatrix(dark)));
        }

        cell = Math.max(width, height) / TEXELS;
        final int nx = (int) Math.ceil(width / cell) + 1, ny = (int) Math.ceil(height / cell) + 1;
        if (bitmap == null || bitmap.getWidth() != nx || bitmap.getHeight() != ny) {
            bitmap = Bitmap.createBitmap(nx, ny, Bitmap.Config.ARGB_8888);
            sectionsBitmap = Bitmap.createBitmap(nx, ny, Bitmap.Config.ARGB_8888);
        }

        final float centerX = width / 2f, centerY = height * CENTER_Y;
        geom[0] = 1f;
        geom[1] = centerX;
        geom[2] = centerY;
        geom[3] = 0f;
        geom[4] = 0f;
        geom[5] = 1f / (float) Math.hypot(centerX, height - centerY);
        geom[6] = MIDDLE_STOP;
        colors[0] = centerColor;
        colors[1] = ColorUtils.blendARGB(centerColor, edgeColor, 0.5f);
        colors[2] = edgeColor;
        Utilities.generateQrBackdrop(bitmap, null, cell, 1, geom, colors, null);

        sectionsBitmap.eraseColor(0);
        new Canvas(sectionsBitmap).drawBitmap(bitmap, 0, 0, sectionsPaint);
        sectionsSource.setBitmap(sectionsBitmap);
        generation++;

        texelsMatrix.setScale(cell, cell);
        texelsMatrix.postTranslate(-cell / 2f, -cell / 2f);
        return true;
    }

    private static ColorMatrix createSectionsMatrix(boolean dark) {
        final ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(dark ? 1.25f : 1.4f);
        final ColorMatrix darker = new ColorMatrix();
        final float scale = dark ? 0.79f : 0.75f;
        darker.setScale(scale, scale, scale, 1f);
        matrix.postConcat(darker);
        return matrix;
    }

    public void draw(@NonNull Canvas canvas, float alpha) {
        if (bitmap == null || alpha <= 0f) {
            return;
        }
        dst.set(-cell / 2f, -cell / 2f, (bitmap.getWidth() - 0.5f) * cell, (bitmap.getHeight() - 0.5f) * cell);
        paint.setAlpha(Math.round(0xFF * Math.min(1f, alpha)));
        canvas.drawBitmap(bitmap, null, dst, paint);
    }

    public void drawSection(@NonNull Canvas canvas, @NonNull RectF rect, float topRadius, float bottomRadius, float alpha, float offsetX, float offsetY) {
        if (sectionsBitmap == null) {
            return;
        }
        sectionsMatrix.set(texelsMatrix);
        sectionsMatrix.postTranslate(-offsetX, -offsetY);
        sectionsSource.setMatrix(sectionsMatrix);
        sectionsSource.drawRoundRect(canvas, rect, topRadius, bottomRadius, alpha);
    }
}
