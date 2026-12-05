package org.telegram.utils.wallpaper.drawable;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;

final class WallpaperFrame {

    int alpha = 255;

    final RectF fillRect = new RectF();

    final Matrix gradientMatrix = new Matrix();
    final Matrix patternMatrix = new Matrix();
    float patternScale = 1f;
    float patternTx, patternTy;

    Bitmap gradient;
    boolean solid;
    int solidColor;

    Bitmap mask;
    int softLightColor;
    float darkIntensity;

    private final WallpaperMemos.SoftLight softLight = new WallpaperMemos.SoftLight();
    private final WallpaperMemos.SoftLightSolid softLightSolid = new WallpaperMemos.SoftLightSolid();
    private final WallpaperMemos.Darkened darkened = new WallpaperMemos.Darkened();
    private final WallpaperMemos.InvertedMask invertedMask = new WallpaperMemos.InvertedMask();

    Bitmap softLight() {
        return softLight.get(gradient, softLightColor);
    }

    int softLightSolid() {
        return softLightSolid.get(solidColor, softLightColor);
    }

    Bitmap darkenedGradient() {
        return darkened.get(gradient, darkIntensity);
    }

    int darkenedSolid() {
        return WallpaperMemos.Darkened.darken(solidColor, darkIntensity);
    }

    Bitmap invertedMask() {
        return invertedMask.get(mask);
    }

}
