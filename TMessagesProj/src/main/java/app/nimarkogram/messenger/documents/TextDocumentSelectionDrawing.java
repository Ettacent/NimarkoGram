/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.documents;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Region;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.text.Layout;

import androidx.core.graphics.ColorUtils;

final class TextDocumentSelectionDrawing {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Region region = new Region();
    private final Rect clip = new Rect();
    private final Path outline = new Path();
    private final Rect startJoin = new Rect(), endJoin = new Rect();
    private final Runs runs = new Runs();
    private final int radius;
    int handleColor;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint joinStroke = new Paint();
    private boolean drawOutline;

    TextDocumentSelectionDrawing(int radius) {
        this.radius = radius;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Math.max(1f, radius / 4f));
        joinStroke.set(stroke);
        CornerPathEffect corners = new CornerPathEffect(radius);
        fill.setPathEffect(corners);
        stroke.setPathEffect(corners);
    }

    void setColors(int paper, int text, int highlight, int cursor) {
        int surface = ColorUtils.setAlphaComponent(paper, 255);
        int pole = ColorUtils.calculateContrast(Color.BLACK, surface)
                >= ColorUtils.calculateContrast(Color.WHITE, surface) ? Color.BLACK : Color.WHITE;
        drawOutline = false;
        handleColor = cursor;
        int handleOnPaper = ColorUtils.compositeColors(cursor, surface);
        if (ColorUtils.calculateContrast(handleOnPaper, surface) < 1.25) {
            handleColor = handleOnPaper;
            for (int step = 1; step <= 16 && ColorUtils.calculateContrast(handleColor, surface) < 3; step++) {
                handleColor = ColorUtils.blendARGB(handleOnPaper, pole, step / 16f);
            }
        }
        double minimumText = Math.min(4.5, ColorUtils.calculateContrast(text, surface));
        int selected = ColorUtils.compositeColors(highlight, surface);
        if (ColorUtils.calculateContrast(selected, surface) >= 1.25
                && ColorUtils.calculateContrast(text, selected) >= minimumText) {
            fill.setColor(highlight);
            return;
        }
        if (ColorUtils.calculateContrast(selected, surface) < 1.25) {
            selected = ColorUtils.blendARGB(surface, ColorUtils.compositeColors(handleColor, surface), .40f);
        }
        int candidate = selected;
        for (int step = 1; step <= 16 && ColorUtils.calculateContrast(text, selected) < minimumText; step++) {
            selected = ColorUtils.blendARGB(candidate, surface, step / 16f);
        }
        fill.setColor(selected);
        drawOutline = ColorUtils.calculateContrast(selected, surface) < 1.25;
        if (drawOutline) {
            stroke.setColor(handleColor);
            joinStroke.setColor(handleColor);
        }
    }

    static int endpointLine(Layout layout, int offset, boolean start) {
        return layout.getLineForOffset(start ? offset : offset - 1);
    }

    static int textBottom(Layout layout, int line) {
        if (Build.VERSION.SDK_INT >= 34) return layout.getLineBottom(line, false);
        int bottom = layout.getLineBottom(line);
        if (line == layout.getLineCount() - 1) return bottom;
        int top = layout.getLineTop(line);
        return top + Math.round((bottom - top - layout.getSpacingAdd()) / layout.getSpacingMultiplier());
    }

    static boolean pointsLeft(Layout layout, int offset, boolean start) {
        return start != layout.isRtlCharAt(start ? offset : offset - 1);
    }

    float endpointX(Layout layout, int offset, boolean start) {
        int adjacent = start ? offset : offset - 1;
        if (layout.getText().charAt(adjacent) == '\n') return layout.getPrimaryHorizontal(adjacent);
        int other = Character.offsetByCodePoints(layout.getText(), offset, start ? 1 : -1);
        int line = endpointLine(layout, offset, start);
        runs.measure(layout, line, Math.min(offset, other), Math.max(offset, other),
                false, false, false, textBottom(layout, line));
        if (runs.found) return pointsLeft(layout, offset, start) ? runs.firstLeft : runs.firstRight;
        return layout.getPrimaryHorizontal(offset);
    }

    boolean visibleLineBounds(Layout layout, int line, int start, int end, float left, float right, RectF bounds) {
        bounds.setEmpty();
        runs.bounds = bounds;
        runs.clipLeft = left;
        runs.clipRight = right;
        try {
            runs.measure(layout, line, start, end, false, false, false, textBottom(layout, line));
        } finally {
            runs.bounds = null;
        }
        if (bounds.isEmpty() && layout.getText().charAt(start) == '\n') {
            float x = layout.getPrimaryHorizontal(start);
            if (x >= left && x < right) bounds.set(x, runs.top, Math.min(x + 1, right), runs.bottom);
        }
        return !bounds.isEmpty();
    }

    void draw(Canvas canvas, Layout layout, int start, int end, boolean hasStart, boolean hasEnd) {
        if (start < 0 || start >= end || end > layout.getText().length()) return;
        region.setEmpty();
        startJoin.setEmpty();
        endJoin.setEmpty();
        int first = endpointLine(layout, start, true), last = endpointLine(layout, end, false);
        int pad = radius / 2;
        if (!canvas.getClipBounds(clip)) return;
        int visibleFirst = Math.max(first, layout.getLineForVertical(clip.top - radius) - 1);
        int visibleLast = Math.min(last, layout.getLineForVertical(clip.bottom + radius) + 1);
        for (int line = visibleFirst; line <= visibleLast; line++) {
            int from = Math.max(start, layout.getLineStart(line)), to = Math.min(end, layout.getLineEnd(line));
            if (from >= to) continue;
            if (line > first && line < last) {
                region.op(Math.round(layout.getLineLeft(line)) - pad, layout.getLineTop(line),
                        Math.round(layout.getLineRight(line)) + pad, layout.getLineBottom(line), Region.Op.UNION);
            } else {
                int bottom = line == last && hasEnd ? textBottom(layout, line) : layout.getLineBottom(line);
                runs.measure(layout, line, from, to, true, line != first || !hasStart, line != last || !hasEnd, bottom);
                if (!runs.found && layout.getText().charAt(from) == '\n') {
                    int x = Math.round(layout.getPrimaryHorizontal(from));
                    region.op(x - pad, layout.getLineTop(line), x + pad, bottom, Region.Op.UNION);
                }
            }
        }
        if (region.isEmpty()) return;
        outline.rewind();
        region.getBoundaryPath(outline);
        if (hasStart && visibleFirst == first) setJoin(startJoin, layout, start, true);
        if (hasEnd && visibleLast == last) setJoin(endJoin, layout, end, false);

        int save = canvas.save();
        if (!startJoin.isEmpty()) canvas.clipRect(startJoin, Region.Op.DIFFERENCE);
        if (!endJoin.isEmpty()) canvas.clipRect(endJoin, Region.Op.DIFFERENCE);
        canvas.drawPath(outline, fill);
        if (drawOutline) canvas.drawPath(outline, stroke);
        canvas.restoreToCount(save);
        drawJoin(canvas, startJoin, null);
        drawJoin(canvas, endJoin, startJoin);
    }

    private void drawJoin(Canvas canvas, Rect join, Rect previous) {
        if (join.isEmpty()) return;
        int save = canvas.save();
        canvas.clipRect(join);
        if (previous != null && !previous.isEmpty()) canvas.clipRect(previous, Region.Op.DIFFERENCE);
        canvas.drawColor(fill.getColor());
        if (drawOutline) canvas.drawPath(outline, joinStroke);
        canvas.restoreToCount(save);
    }

    private void setJoin(Rect join, Layout layout, int offset, boolean start) {
        int x = Math.round(endpointX(layout, offset, start));
        int line = endpointLine(layout, offset, start);
        int bottom = textBottom(layout, line);
        int direction = pointsLeft(layout, offset, start) ? 1 : -1;
        int limit = Math.round(radius * 1.65f);
        int width = 0;
        while (width < limit && region.contains(direction > 0 ? x + width : x - width - 1, bottom - 1)) width++;
        int edge = x + direction * width;
        join.set(Math.min(x, edge), Math.max(layout.getLineTop(line), bottom - limit), Math.max(x, edge), bottom);
    }

    private final class Runs extends Path {
        private int top, bottom;
        private boolean collect, crossesLine, rtlParagraph;
        private float lineLeft, lineRight;
        private boolean padLeft, padRight;
        private RectF bounds;
        private float clipLeft, clipRight;
        boolean found;
        float firstLeft, firstRight;

        void measure(Layout layout, int line, int start, int end, boolean collect, boolean padStart, boolean padEnd, int bottom) {
            this.collect = collect;
            top = layout.getLineTop(line);
            this.bottom = bottom;
            crossesLine = layout.getLineForOffset(end) != line;
            rtlParagraph = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT;
            lineLeft = layout.getLineLeft(line);
            lineRight = layout.getLineRight(line);
            padLeft = rtlParagraph ? padEnd : padStart;
            padRight = rtlParagraph ? padStart : padEnd;
            found = false;
            layout.getSelectionPath(start, end, this);
        }

        @Override public void addRect(float left, float y, float right, float ignored, Direction direction) {
            if (y != top || crossesLine && (rtlParagraph ? left == lineLeft && right <= left : left == lineRight && right >= left)) return;
            if (!found) {
                firstLeft = left;
                firstRight = right;
                found = true;
            }
            if (bounds != null) bounds.union(Math.max(left, clipLeft), top, Math.min(right, clipRight), bottom);
            if (collect && right > left) {
                int l = Math.round(left), r = Math.round(right);
                if (padLeft && l <= Math.round(lineLeft)) l -= radius / 2;
                if (padRight && r >= Math.round(lineRight)) r += radius / 2;
                region.op(l, top, r, bottom, Region.Op.UNION);
            }
        }
    }
}
