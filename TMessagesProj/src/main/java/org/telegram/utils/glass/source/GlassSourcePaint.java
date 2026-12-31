package org.telegram.utils.glass.source;

import android.graphics.Paint;

import androidx.annotation.NonNull;

public interface GlassSourcePaint extends GlassSource {

    void applyTo(@NonNull Paint paint, float width, float height, float x, float y, float alpha);

    static int alpha(int alpha, float multiplier) {
        return Math.round(alpha * Math.max(0f, Math.min(1f, multiplier)));
    }
}
