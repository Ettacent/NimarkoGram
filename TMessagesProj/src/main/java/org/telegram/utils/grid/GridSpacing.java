package org.telegram.utils.grid;

public final class GridSpacing {

    private int columns = 1;
    private int gap;
    private int cellSize;
    private int paddingLeft, paddingRight;

    public boolean update(int width, int sidePadding, int columns, int gap) {
        columns = Math.max(1, columns);
        gap = Math.max(0, gap);
        sidePadding = Math.max(sidePadding, gap);
        final int available = Math.max(0, width - sidePadding * 2);
        final int cellSize = Math.max(0, (available - gap * (columns - 1)) / columns);
        final int rest = Math.max(0, available - cellSize * columns - gap * (columns - 1));
        final int paddingLeft = sidePadding + rest / 2;
        final int paddingRight = sidePadding + (rest - rest / 2) - gap;
        final boolean changed = this.columns != columns || this.gap != gap || this.cellSize != cellSize
            || this.paddingLeft != paddingLeft || this.paddingRight != paddingRight;
        this.columns = columns;
        this.gap = gap;
        this.cellSize = cellSize;
        this.paddingLeft = paddingLeft;
        this.paddingRight = paddingRight;
        return changed;
    }

    public static int scaledGap(int width, int sidePadding, int columns, int maxGap, float share) {
        columns = Math.max(1, columns);
        final int available = Math.max(0, width - Math.max(sidePadding, maxGap) * 2);
        final int cellSize = Math.max(0, (available - maxGap * (columns - 1)) / columns);
        return Math.max(Math.min(1, maxGap), Math.min(maxGap, Math.round(cellSize * share)));
    }

    public int getColumns() {
        return columns;
    }

    public int getGap() {
        return gap;
    }

    public int getCellSize() {
        return cellSize;
    }

    public int getContentWidth() {
        return cellSize * columns + gap * (columns - 1);
    }

    public int getPaddingLeft() {
        return paddingLeft;
    }

    public int getPaddingRight() {
        return paddingRight;
    }

    public int getCellLeft(int column) {
        return column * (cellSize + gap);
    }
}
