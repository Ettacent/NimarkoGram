/* Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

public final class CounterTextTransition {
    private final StaticLayout from;
    private final StaticLayout to;
    private final Run[] runs;

    private static final class Run {
        final int start, end;
        final boolean stable;
        final float oldX, newX;

        Run(StaticLayout from, StaticLayout to, int start, int end, boolean stable) {
            this.start = start;
            this.end = end;
            this.stable = stable;
            oldX = from.getPrimaryHorizontal(start) - from.getWidth() * .5f;
            newX = to.getPrimaryHorizontal(start) - to.getWidth() * .5f;
        }
    }

    public CounterTextTransition(StaticLayout from, StaticLayout to) {
        this.from = from;
        this.to = to;
        CharSequence a = from.getText();
        CharSequence b = to.getText();
        if (a.length() == 0 || a.length() != b.length() || !(a instanceof String) || !(b instanceof String)
                || !TextUtils.isDigitsOnly(a) || !TextUtils.isDigitsOnly(b)
                || from.getPaint() != to.getPaint() || to.getPaint().getLetterSpacing() != 0
                || from.getLineCount() != 1 || to.getLineCount() != 1) {
            runs = null;
            return;
        }

        Run[] parts = new Run[a.length()];
        Rect bounds = new Rect();
        int index = 0;
        for (int start = 0; start < a.length();) {
            boolean stable = a.charAt(start) == b.charAt(start);
            int end = start + 1;
            while (end < a.length() && (a.charAt(end) == b.charAt(end)) == stable) {
                end++;
            }
            if (end < a.length() && (overlap(from, end, bounds) || overlap(to, end, bounds)
                    || !stable && advance(from, start, end) != advance(to, start, end))) {
                runs = null;
                return;
            }
            parts[index++] = new Run(from, to, start, end, stable);
            start = end;
        }
        runs = parts;
    }

    private static float advance(StaticLayout layout, int start, int end) {
        return layout.getPrimaryHorizontal(end) - layout.getPrimaryHorizontal(start);
    }

    private static boolean overlap(StaticLayout layout, int index, Rect bounds) {
        TextPaint paint = layout.getPaint();
        String text = (String) layout.getText();
        paint.getTextBounds(text, index - 1, index, bounds);
        int right = bounds.right;
        paint.getTextBounds(text, index, index + 1, bounds);
        return right > advance(layout, index - 1, index) + bounds.left;
    }

    static StaticLayout layout(String text, TextPaint paint) {
        int width = (int) Math.ceil(paint.measureText(text));
        return new StaticLayout(text, paint, width, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
    }

    public void draw(Canvas canvas, float centerX, float baseline, float progress, boolean moveUp) {
        if (progress <= 0f || progress >= 1f) {
            drawLayout(canvas, progress <= 0f ? from : to, centerX, baseline, 1f);
            return;
        }
        float distance = moveUp ? to.getPaint().getTextSize() : -to.getPaint().getTextSize();
        float oldY = baseline - distance * progress;
        float newY = baseline + distance * (1f - progress);
        if (runs == null) {
            drawLayout(canvas, to, centerX, newY, progress);
            drawLayout(canvas, from, centerX, oldY, 1f - progress);
            return;
        }
        TextPaint paint = to.getPaint();
        int alpha = paint.getAlpha();
        CharSequence before = from.getText();
        CharSequence after = to.getText();
        for (Run run : runs) {
            if (run == null) break;
            float x = centerX + run.oldX + (run.newX - run.oldX) * progress;
            if (run.stable) {
                paint.setAlpha(alpha);
                canvas.drawTextRun(after, run.start, run.end, 0, after.length(), x, baseline, false, paint);
            } else {
                paint.setAlpha((int) (alpha * progress));
                canvas.drawTextRun(after, run.start, run.end, 0, after.length(), x, newY, false, paint);
                paint.setAlpha((int) (alpha * (1f - progress)));
                canvas.drawTextRun(before, run.start, run.end, 0, before.length(), x, oldY, false, paint);
            }
        }
        paint.setAlpha(alpha);
    }

    private static void drawLayout(Canvas canvas, StaticLayout layout, float centerX, float baseline, float opacity) {
        TextPaint paint = layout.getPaint();
        int alpha = paint.getAlpha();
        paint.setAlpha((int) (alpha * opacity));
        canvas.save();
        canvas.translate(centerX - layout.getWidth() * .5f, baseline - layout.getLineBaseline(0));
        layout.draw(canvas);
        canvas.restore();
        paint.setAlpha(alpha);
    }

    public static void clipRoundRect(Canvas canvas, Path path, RectF bounds, float radius) {
        path.rewind();
        path.addRoundRect(bounds, radius, radius, Path.Direction.CW);
        canvas.clipPath(path);
    }
}
