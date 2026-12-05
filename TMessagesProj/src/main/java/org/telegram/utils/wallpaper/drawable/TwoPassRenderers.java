package org.telegram.utils.wallpaper.drawable;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

final class TwoPassRenderers {

    private TwoPassRenderers() {
    }

    static WallpaperRenderer light() {
        return new Light();
    }

    static WallpaperRenderer dark() {
        return new Dark();
    }

    static WallpaperRenderer lightSolid() {
        return new LightSolid();
    }

    static WallpaperRenderer darkSolid() {
        return new DarkSolid();
    }

    private static abstract class Base implements WallpaperRenderer {
        final Paint gradientPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        final Paint colorPaint = new Paint();
        final Paint maskPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

        final void drawGradient(Canvas canvas, Bitmap gradient, WallpaperFrame f) {
            gradientPaint.setAlpha(f.alpha);
            canvas.save();
            canvas.concat(f.gradientMatrix);
            canvas.drawBitmap(gradient, 0, 0, gradientPaint);
            canvas.restore();
        }

        final void drawColor(Canvas canvas, int color, WallpaperFrame f) {
            colorPaint.setColor(color);
            colorPaint.setAlpha(f.alpha);
            canvas.drawRect(f.fillRect, colorPaint);
        }

        final void drawMask(Canvas canvas, Bitmap mask, WallpaperFrame f) {
            maskPaint.setAlpha(f.alpha);
            canvas.save();
            canvas.concat(f.patternMatrix);
            canvas.drawBitmap(mask, 0, 0, maskPaint);
            canvas.restore();
        }

        final void drawMaskTiled(Canvas canvas, Bitmap mask, WallpaperFrame f) {
            maskPaint.setShader(null);
            maskPaint.setColor(Color.BLACK);
            maskPaint.setAlpha(f.alpha);
            final RectF r = f.fillRect;
            final float s = f.patternScale;
            final float tw = mask.getWidth() * s, th = mask.getHeight() * s;
            final int i0 = (int) Math.floor((r.left - f.patternTx) / tw);
            final int i1 = (int) Math.ceil((r.right - f.patternTx) / tw);
            final int j0 = (int) Math.floor((r.top - f.patternTy) / th);
            final int j1 = (int) Math.ceil((r.bottom - f.patternTy) / th);
            for (int j = j0; j < j1; j++) {
                for (int i = i0; i < i1; i++) {
                    canvas.save();
                    canvas.translate(f.patternTx + i * tw, f.patternTy + j * th);
                    canvas.scale(s, s);
                    canvas.drawBitmap(mask, 0, 0, maskPaint);
                    canvas.restore();
                }
            }
        }
    }

    private static final class Light extends Base {
        private final ShaderCache softLight = new ShaderCache(Shader.TileMode.CLAMP);
        private final Matrix local = new Matrix();
        private final Matrix inverse = new Matrix();

        @Override
        public void draw(Canvas canvas, WallpaperFrame f) {
            drawGradient(canvas, f.gradient, f);
            softLight.setup(f.softLight());
            f.patternMatrix.invert(inverse);
            local.set(f.gradientMatrix);
            local.postConcat(inverse);
            final BitmapShader shader = softLight.shader;
            shader.setLocalMatrix(local);
            maskPaint.setShader(shader);
            drawMask(canvas, f.mask, f);
        }
    }

    private static final class LightSolid extends Base {
        @Override
        public void draw(Canvas canvas, WallpaperFrame f) {
            drawColor(canvas, f.solidColor, f);
            maskPaint.setShader(null);
            maskPaint.setColor(f.softLightSolid());
            drawMask(canvas, f.mask, f);
        }
    }

    private static final class Dark extends Base {
        @Override
        public void draw(Canvas canvas, WallpaperFrame f) {
            drawGradient(canvas, f.darkenedGradient(), f);
            drawMaskTiled(canvas, f.invertedMask(), f);
        }
    }

    private static final class DarkSolid extends Base {
        @Override
        public void draw(Canvas canvas, WallpaperFrame f) {
            drawColor(canvas, f.darkenedSolid(), f);
            drawMaskTiled(canvas, f.invertedMask(), f);
        }
    }
}
