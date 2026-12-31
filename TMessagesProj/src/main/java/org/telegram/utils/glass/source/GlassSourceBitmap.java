/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.utils.glass.source;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;


public final class GlassSourceBitmap implements GlassSourcePaint {

    public interface Placement {
        void getMatrix(int bitmapWidth, int bitmapHeight, float width, float height, @NonNull Matrix out);

        default long getGenerationId() {
            return 0;
        }
    }

    public static final Placement CENTER_CROP = GlassSourceBitmap::buildCenterCropMatrix;

    private static final class FixedPlacement implements Placement {
        final Matrix matrix = new Matrix();
        long generation;

        @Override
        public void getMatrix(int bitmapWidth, int bitmapHeight, float width, float height, @NonNull Matrix out) {
            out.set(matrix);
        }

        @Override
        public long getGenerationId() {
            return generation;
        }
    }

    private static final class PlacedMatrix {
        final Matrix matrix = new Matrix();
        private @Nullable Placement placement;
        private long generation;
        private int bitmapWidth = -1, bitmapHeight = -1;
        private float width = -1, height = -1;

        Matrix get(@NonNull Placement placement, @NonNull Bitmap bitmap, float width, float height) {
            final long generation = placement.getGenerationId();
            if (this.placement != placement || this.generation != generation || bitmapWidth != bitmap.getWidth() || bitmapHeight != bitmap.getHeight() || this.width != width || this.height != height) {
                this.placement = placement;
                this.generation = generation;
                bitmapWidth = bitmap.getWidth();
                bitmapHeight = bitmap.getHeight();
                this.width = width;
                this.height = height;
                placement.getMatrix(bitmapWidth, bitmapHeight, width, height, matrix);
            }
            return matrix;
        }
    }

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final PlacedMatrix parentMatrix = new PlacedMatrix();
    private final FixedPlacement fixedPlacement = new FixedPlacement();
    private @NonNull Placement placement = CENTER_CROP;
    private @Nullable BitmapShader bitmapShader;
    private @Nullable Bitmap bitmap;
    private int parentWidth, parentHeight;

    public GlassSourceBitmap() {
        bitmapPaint.setFilterBitmap(true);
    }

    public void setBitmap(Bitmap bitmap) {
        if (this.bitmap == bitmap) {
            return;
        }

        this.bitmap = bitmap;

        bitmapPaint.setShader(null);
        bitmapShader = null;

        if (bitmap != null) {
            bitmapShader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            bitmapPaint.setShader(bitmapShader);
        }
    }

    public void setPlacement(@Nullable Placement placement) {
        this.placement = placement != null ? placement : CENTER_CROP;
    }

    public @NonNull Placement getPlacement() {
        return placement;
    }

    public void setMatrix(Matrix matrix) {
        fixedPlacement.matrix.set(matrix);
        fixedPlacement.generation++;
        placement = fixedPlacement;
    }

    public void setParentSize(int width, int height) {
        parentWidth = width;
        parentHeight = height;
    }

    public Matrix getMatrix() {
        if (bitmap == null) {
            parentMatrix.matrix.reset();
            return parentMatrix.matrix;
        }
        return parentMatrix.get(placement, bitmap, parentWidth, parentHeight);
    }

    public @Nullable Bitmap getBitmap() {
        return bitmap;
    }

    @Override
    public void applyTo(@NonNull Paint paint, float width, float height, float x, float y, float alpha) {
        if (bitmap == null || bitmap.isRecycled()) {
            paint.setShader(null);
            paint.setColor(Color.TRANSPARENT);
            return;
        }
        final PaintShader shader = paint.getShader() instanceof PaintShader && ((PaintShader) paint.getShader()).bitmap == bitmap
            ? (PaintShader) paint.getShader()
            : new PaintShader(bitmap);
        shader.localMatrix.set(shader.placed.get(placement, bitmap, width, height));
        shader.localMatrix.postTranslate(-x, -y);
        shader.setLocalMatrix(shader.localMatrix);
        paint.setShader(shader);
        paint.setFilterBitmap(true);
        paint.setColor(Color.BLACK);
        paint.setAlpha(GlassSourcePaint.alpha(0xFF, alpha));
    }

    private static final class PaintShader extends BitmapShader {
        final Bitmap bitmap;
        final PlacedMatrix placed = new PlacedMatrix();
        final Matrix localMatrix = new Matrix();

        PaintShader(Bitmap bitmap) {
            super(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            this.bitmap = bitmap;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            }
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas, float left, float top, float right, float bottom) {
        if (bitmap == null || bitmap.isRecycled() || bitmapShader == null) {
            return;
        }

        bitmapShader.setLocalMatrix(getMatrix());

        canvas.drawRect(left, top, right, bottom, bitmapPaint);
    }

    private Bitmap bitmapInternal;

    public Canvas beginRecording(int width, int height) {
        return beginRecording(width, height, 1);
    }

    public Canvas beginRecording(int width, int height, float scale) {
        final int bitmapWidth = Math.max(1, Math.round(width / scale));
        final int bitmapHeight = Math.max(1, Math.round(height / scale));
        if (bitmapInternal == null || bitmapInternal.isRecycled() || bitmapInternal.getWidth() != bitmapWidth || bitmapInternal.getHeight() != bitmapHeight) {
            bitmapInternal = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
        } else {
            bitmapInternal.eraseColor(0);
        }

        final Canvas canvas = new Canvas(bitmapInternal);
        canvas.scale(bitmapWidth / (float) Math.max(1, width), bitmapHeight / (float) Math.max(1, height));
        return canvas;
    }

    public void endRecording() {
        setBitmap(bitmapInternal);
        bitmapInternal = null;
    }

    public boolean inRecording() {
        return bitmapInternal != null;
    }



    private static void buildCenterCropMatrix(int bitmapWidth, int bitmapHeight, float parentWidth, float parentHeight, @NonNull Matrix m) {
        m.reset();
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || parentWidth <= 0 || parentHeight <= 0) {
            return;
        }
        final float scale = Math.max(parentWidth / bitmapWidth, parentHeight / bitmapHeight);
        m.setScale(scale, scale);
        m.postTranslate((parentWidth - bitmapWidth * scale) * 0.5f, (parentHeight - bitmapHeight * scale) * 0.5f);
    }
}
