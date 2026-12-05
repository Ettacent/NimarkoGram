package org.telegram.utils.glass;

import android.view.View;

import androidx.annotation.Nullable;

import java.util.Arrays;

public class GlassCaptureSignature {

    private float[] current = new float[64];
    private float[] previous = new float[64];
    private int count;
    private int previousCount = -1;

    public void begin() {
        count = 0;
    }

    public void add(float value) {
        if (count == current.length) {
            current = Arrays.copyOf(current, count * 2);
        }
        current[count++] = value;
    }

    public void add(boolean value) {
        add(value ? 1f : 0f);
    }

    public void add(@Nullable View view) {
        if (view == null) {
            add(-1f);
            return;
        }
        add(view.getVisibility());
        add(view.getLeft());
        add(view.getTop());
        add(view.getRight());
        add(view.getBottom());
        add(view.getScrollX());
        add(view.getScrollY());
        add(view.getTranslationX());
        add(view.getTranslationY());
        add(view.getScaleX());
        add(view.getScaleY());
        add(view.getRotation());
        add(view.getRotationX());
        add(view.getRotationY());
        add(view.getPivotX());
        add(view.getPivotY());
        add(view.getAlpha());
    }

    public boolean end() {
        boolean changed = count != previousCount;
        if (!changed) {
            for (int a = 0; a < count; a++) {
                if (Float.floatToRawIntBits(current[a]) != Float.floatToRawIntBits(previous[a])) {
                    changed = true;
                    break;
                }
            }
        }
        final float[] swap = previous;
        previous = current;
        current = swap.length >= previous.length ? swap : new float[previous.length];
        previousCount = count;
        return changed;
    }

    public void reset() {
        previousCount = -1;
    }
}
