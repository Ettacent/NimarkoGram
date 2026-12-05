package org.telegram.ui.Components;

import android.graphics.RectF;

import java.util.Arrays;

public final class AttachSheetMetrics {

    public int generation;

    public final int[] itemTop = new int[2];

    public int windowHeight;
    public int containerWidth, containerHeight;
    public int insetTop, insetBottom;
    public int columnLeft, columnRight;

    public float headerOffset;
    public final float[] restTop = new float[2];

    public float pin;
    public boolean switching;
    public float switchFade, switchDip, switchFromTop, switchFromEdge;
    public boolean sliding;
    public float slide;
    public float openOvershoot;
    public float sheetTop;
    public float round;
    public int backgroundColor;
    public boolean backgroundOpaque;

    public final RectF topPanel = new RectF();
    public float topPanelAlpha;
    public final RectF bottomPanel = new RectF();
    public float bottomPanelAlpha;
    public int headerRowHeight;
    public float headerRowTop;
    public float topFadeBottom, topFadeAlpha;
    public float bottomFadeTop, bottomFadeAlpha;

    private float[] values = new float[48];
    private float[] lastValues = new float[48];
    private int valueCount;
    private int lastCount = -1;
    private Object lastCurrent, lastNext;

    void begin() {
        valueCount = 0;
    }

    boolean commit(Object current, Object next) {
        put(itemTop[0]);
        put(itemTop[1]);
        put(windowHeight);
        put(containerWidth);
        put(containerHeight);
        put(insetTop);
        put(insetBottom);
        put(columnLeft);
        put(columnRight);
        put(headerOffset);
        put(restTop[0]);
        put(restTop[1]);
        put(pin);
        put(switching ? 1 : 0);
        put(switchFade);
        put(switchDip);
        put(switchFromTop);
        put(switchFromEdge);
        put(sliding ? 1 : 0);
        put(slide);
        put(openOvershoot);
        put(sheetTop);
        put(round);
        put(backgroundColor >>> 16);
        put(backgroundColor & 0xFFFF);
        put(backgroundOpaque ? 1 : 0);
        put(topPanel.left);
        put(topPanel.top);
        put(topPanel.right);
        put(topPanel.bottom);
        put(topPanelAlpha);
        put(bottomPanel.left);
        put(bottomPanel.top);
        put(bottomPanel.right);
        put(bottomPanel.bottom);
        put(bottomPanelAlpha);
        put(headerRowHeight);
        put(headerRowTop);
        put(topFadeBottom);
        put(topFadeAlpha);
        put(bottomFadeTop);
        put(bottomFadeAlpha);
        boolean changed = current != lastCurrent || next != lastNext || valueCount != lastCount;
        if (!changed) {
            for (int i = 0; i < valueCount; i++) {
                if (Float.compare(values[i], lastValues[i]) != 0) {
                    changed = true;
                    break;
                }
            }
        }
        final float[] swap = lastValues;
        lastValues = values;
        values = swap;
        lastCount = valueCount;
        lastCurrent = current;
        lastNext = next;
        if (changed) {
            generation++;
        }
        return changed;
    }

    void put(float value) {
        if (valueCount == values.length) {
            values = Arrays.copyOf(values, valueCount * 2);
            lastValues = Arrays.copyOf(lastValues, valueCount * 2);
        }
        values[valueCount++] = value;
    }

    static float lerp(float a, float b, float f) {
        return a + (b - a) * f;
    }
}
