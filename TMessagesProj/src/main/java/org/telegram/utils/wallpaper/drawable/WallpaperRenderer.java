package org.telegram.utils.wallpaper.drawable;

import android.graphics.Canvas;

interface WallpaperRenderer {
    void draw(Canvas canvas, WallpaperFrame frame);
}
