package org.telegram.utils.grid;

public final class GridZoomModel {

    public static final int KEY_NONE = Integer.MIN_VALUE;
    public static final int KEY_TILE = -1;
    public static final int KEY_HEADER = -2;
    private static final int KEY_LEAD_FIRST = -3;

    public static final int SMALL = 0, LARGE = 1;

    public static final int DRAW_NONE = 0, DRAW_SOLID = 1, DRAW_FADE_OUT = 2, DRAW_FADE_IN = 3;

    public static int leadKey(int index) {
        return KEY_LEAD_FIRST - index;
    }

    public final int minColumns, maxColumns;
    private final int[] counts;

    private final int[] cellSizes, cellHeights, gaps, lefts, contentWidths, footerHeights;

    private boolean hasTile;
    private int leadCount;
    private int itemCount;
    private int headerHeight;
    private int bottomPadding;

    private boolean topFixed;
    private float maxTop;
    private float height;
    private float focusX, focusY;

    private int knownColumns;
    private float knownTop;

    private int pairColumns = -1, pairLarge = -1;
    private float smallTop, largeTop;
    private int shiftRows, shiftColumns;

    private float cell, cellHeight, gap, pitch, rowPitch, progress;
    private float originX, originY;

    public GridZoomModel(int minColumns, int maxColumns) {
        this(range(minColumns, maxColumns));
    }

    public GridZoomModel(int[] counts) {
        if (counts.length < 2) {
            throw new IllegalArgumentException("two counts at least");
        }
        for (int i = 1; i < counts.length; i++) {
            if (counts[i] <= counts[i - 1] || counts[i - 1] < 1) {
                throw new IllegalArgumentException("counts ascend from 1");
            }
        }
        this.counts = counts.clone();
        minColumns = counts[0];
        maxColumns = counts[counts.length - 1];
        cellSizes = new int[maxColumns + 1];
        cellHeights = new int[maxColumns + 1];
        gaps = new int[maxColumns + 1];
        lefts = new int[maxColumns + 1];
        contentWidths = new int[maxColumns + 1];
        footerHeights = new int[maxColumns + 1];
    }

    public void setContent(boolean hasTile, int leadCount, int itemCount, int headerHeight, int bottomPadding) {
        this.hasTile = hasTile;
        this.leadCount = leadCount;
        this.itemCount = itemCount;
        this.headerHeight = headerHeight;
        this.bottomPadding = bottomPadding;
    }

    private static int[] range(int min, int max) {
        final int[] counts = new int[Math.max(0, max - min + 1)];
        for (int i = 0; i < counts.length; i++) {
            counts[i] = min + i;
        }
        return counts;
    }

    public int[] getCounts() {
        return counts.clone();
    }

    public boolean isCount(int columns) {
        return indexOf(columns) >= 0;
    }

    public int nextCount(int columns) {
        final int i = indexOf(columns);
        return i >= 0 && i + 1 < counts.length ? counts[i + 1] : columns;
    }

    public int previousCount(int columns) {
        final int i = indexOf(columns);
        return i > 0 ? counts[i - 1] : columns;
    }

    private int indexOf(int columns) {
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == columns) {
                return i;
            }
        }
        return -1;
    }

    public void setColumnState(int columns, int cellSize, int gap, int left, int contentWidth, int footerHeight) {
        setColumnState(columns, cellSize, cellSize, gap, left, contentWidth, footerHeight);
    }

    public void setColumnState(int columns, int cellSize, int cellHeight, int gap, int left, int contentWidth, int footerHeight) {
        cellSizes[columns] = cellSize;
        cellHeights[columns] = cellHeight;
        gaps[columns] = gap;
        lefts[columns] = left;
        contentWidths[columns] = contentWidth;
        footerHeights[columns] = footerHeight;
    }

    public int getCellSize(int columns) {
        return cellSizes[columns];
    }

    public int getCellHeight(int columns) {
        return cellHeights[columns];
    }

    public float getMinCell() {
        return cellSizes[maxColumns];
    }

    public float getMaxCell() {
        return cellSizes[minColumns];
    }

    public int getItemCount() {
        return itemCount;
    }

    public int getLeadCount() {
        return leadCount;
    }

    public float getGap() {
        return gap;
    }

    public int getHeaderHeight() {
        return headerHeight;
    }

    public boolean hasTile() {
        return hasTile;
    }


    public void setFrame(boolean topFixed, float maxTop, float height) {
        this.topFixed = topFixed;
        this.maxTop = maxTop;
        this.height = height;
    }

    public void setFocus(float x, float y) {
        focusX = x;
        focusY = y;
    }

    public void start(int columns, float cellsTop) {
        knownColumns = columns;
        knownTop = cellsTop;
        pairColumns = -1;
        setCell(cellSizes[columns]);
    }


    public void setCell(float size) {
        size = Math.max(getMinCell(), Math.min(getMaxCell(), size));
        cell = size;
        while (true) {
            if (pairColumns < 0) {
                makePair(size > cellSizes[knownColumns] || knownColumns == maxColumns ? previousCount(knownColumns) : knownColumns);
            }
            if (size > cellSizes[pairColumns] && pairColumns > minColumns) {
                knownColumns = pairColumns;
                knownTop = smallTop;
                pairColumns = -1;
            } else if (size < cellSizes[pairLarge] && pairLarge < maxColumns) {
                knownColumns = pairLarge;
                knownTop = largeTop;
                pairColumns = -1;
            } else {
                break;
            }
        }
        final float from = cellSizes[pairColumns], to = cellSizes[pairLarge];
        progress = from > to ? clamp01((from - size) / (from - to)) : 0f;
        gap = lerp(gaps[pairColumns], gaps[pairLarge], progress);
        cellHeight = lerp(cellHeights[pairColumns], cellHeights[pairLarge], progress);
        pitch = size + gap;
        rowPitch = cellHeight + gap;
        originX = lerp(lefts[pairColumns] - shiftColumns * pitchAt(pairColumns), lefts[pairLarge], progress);
        originY = lerp(smallTop - shiftRows * rowPitchAt(pairColumns), largeTop, progress);
    }

    private void makePair(int small) {
        pairColumns = small;
        pairLarge = nextCount(small);
        final int large = pairLarge;
        final int other = knownColumns == small ? large : small;
        shiftColumns = hasTile ? 0 : Math.round(clamp01((focusX - lefts[small]) / Math.max(1, contentWidths[small])) * (large - small));
        final float otherTop;
        if (topFixed) {
            shiftRows = 0;
            otherTop = knownTop;
        } else {
            final float rowF = Math.max(0f, (focusY - knownTop) / rowPitchAt(knownColumns));
            final int row = (int) Math.floor(rowF);
            final int column = Math.max(0, Math.min(knownColumns - 1, (int) Math.floor((focusX - lefts[knownColumns]) / pitchAt(knownColumns))));
            final int ordinal = ordinalAt(knownColumns, row * knownColumns + column);
            final int otherRow = positionOf(other, ordinal) / other;
            final int smallRow = knownColumns == small ? row : otherRow;
            final int largeRow = knownColumns == small ? otherRow : row;
            shiftRows = largeRow - smallRow;
            final float anchoredTop = focusY - (otherRow + (rowF - row)) * rowPitchAt(other);
            otherTop = clampTop(anchoredTop, other);
            if (otherTop != anchoredTop) {
                final float smallGridTop = knownColumns == small ? knownTop : otherTop;
                final float largeGridTop = knownColumns == small ? otherTop : knownTop;
                shiftRows = Math.round((smallGridTop - largeGridTop) * 2f / (rowPitchAt(small) + rowPitchAt(large)));
            }
        }
        if (knownColumns == small) {
            smallTop = knownTop;
            largeTop = otherTop;
        } else {
            smallTop = otherTop;
            largeTop = knownTop;
        }
    }


    public int focusKey() {
        if (pairColumns < 0) {
            return KEY_NONE;
        }
        final int grid = progress < 0.5f ? SMALL : LARGE;
        final int columns = columnsOf(grid);
        final int shiftC = grid == SMALL ? shiftColumns : 0;
        final int row = Math.max(0, (int) Math.floor((focusY - cellsTopOf(grid)) / rowPitch));
        final int column = Math.max(0, Math.min(columns - 1, (int) Math.floor((focusX - originX) / pitch) - shiftC));
        int ordinal = ordinalAt(columns, row * columns + column);
        if (hasTile) {
            if (ordinal == 0) {
                return KEY_TILE;
            }
            ordinal--;
        }
        if (ordinal < leadCount) {
            return leadKey(ordinal);
        }
        final int key = ordinal - leadCount;
        return key >= 0 && key < itemCount ? key : KEY_NONE;
    }

    public void pairRowsOf(int key, int[] out) {
        for (int grid = SMALL; grid <= LARGE; grid++) {
            final int columns = columnsOf(grid);
            final int position = pairColumns < 0 ? -1 : positionOfKey(columns, key);
            out[grid] = position < 0 ? -1 : position / columns;
        }
    }

    public void rebase(int key, int[] rows) {
        if (pairColumns < 0) {
            return;
        }
        final int small = pairColumns, large = pairLarge;
        if (!topFixed) {
            final int position = rows[SMALL] < 0 || rows[LARGE] < 0 ? -1 : positionOfKey(small, key);
            if (position >= 0) {
                final int dSmall = position / small - rows[SMALL];
                final int dLarge = positionOfKey(large, key) / large - rows[LARGE];
                smallTop -= dSmall * rowPitchAt(small);
                largeTop -= dLarge * rowPitchAt(large);
                shiftRows -= dSmall - dLarge;
            }
            final float clampedSmall = clampTop(smallTop, small), clampedLarge = clampTop(largeTop, large);
            if (clampedSmall != smallTop || clampedLarge != largeTop) {
                smallTop = clampedSmall;
                largeTop = clampedLarge;
                shiftRows = Math.round((smallTop - largeTop) * 2f / (rowPitchAt(small) + rowPitchAt(large)));
            }
            knownTop = knownColumns == small ? smallTop : largeTop;
        }
        setCell(cell);
    }

    private float clampTop(float top, int columns) {
        final float minTop = height - (rowsAt(columns) * rowPitchAt(columns) + footerHeights[columns] + bottomPadding);
        if (top < minTop) {
            top = minTop;
        }
        if (top > maxTop) {
            top = maxTop;
        }
        return top;
    }

    public float getCell() {
        return cell;
    }

    public float getCellHeight() {
        return cellHeight;
    }

    public float getPitch() {
        return pitch;
    }

    public float getRowPitch() {
        return rowPitch;
    }

    public int getSmallColumns() {
        return pairColumns;
    }

    public int getLargeColumns() {
        return pairLarge;
    }

    public int columnsOf(int grid) {
        return grid == SMALL ? pairColumns : pairLarge;
    }

    public float getProgress() {
        return progress;
    }

    public int wholeGrid() {
        if (progress <= 0f) {
            return SMALL;
        }
        if (progress >= 1f) {
            return LARGE;
        }
        return -1;
    }

    public int wholeColumns() {
        final int grid = wholeGrid();
        return grid < 0 ? 0 : columnsOf(grid);
    }

    public float cellsTopOf(int grid) {
        return grid == SMALL ? originY + shiftRows * rowPitch : originY;
    }

    public float getCellsTop() {
        return lerp(cellsTopOf(SMALL), cellsTopOf(LARGE), progress);
    }

    public float getContentLeft() {
        return lerp(lefts[pairColumns], lefts[pairLarge], progress);
    }

    public float getContentWidth() {
        return lerp(contentWidths[pairColumns], contentWidths[pairLarge], progress);
    }

    public int nearestColumns() {
        return nearestColumns(cell);
    }

    public int nearestColumns(float size) {
        int best = minColumns;
        float bestDistance = Float.MAX_VALUE;
        for (int n : counts) {
            final float d = Math.abs((float) Math.log(size / cellSizes[n]));
            if (d < bestDistance) {
                bestDistance = d;
                best = n;
            }
        }
        return best;
    }


    public int slotOf(int key) {
        if (key >= 0) {
            return key < itemCount ? leadCount + key : -1;
        }
        if (key <= KEY_LEAD_FIRST) {
            final int index = KEY_LEAD_FIRST - key;
            return index < leadCount ? index : -1;
        }
        return -1;
    }

    private boolean tileTwoRows(int columns) {
        return hasTile && leadCount + itemCount + 1 > columns;
    }

    private int positionsAt(int columns) {
        return leadCount + itemCount + (hasTile ? 1 : 0) + (tileTwoRows(columns) ? 1 : 0);
    }

    private int positionOf(int columns, int ordinal) {
        return tileTwoRows(columns) && ordinal >= columns ? ordinal + 1 : ordinal;
    }

    private int ordinalAt(int columns, int position) {
        position = Math.max(0, Math.min(positionsAt(columns) - 1, position));
        if (tileTwoRows(columns)) {
            if (position == columns) {
                return 0;
            }
            if (position > columns) {
                return position - 1;
            }
        }
        return position;
    }

    private int positionOfKey(int columns, int key) {
        if (key == KEY_TILE) {
            return hasTile ? 0 : -1;
        }
        final int slot = slotOf(key);
        return slot < 0 ? -1 : positionOf(columns, slot + (hasTile ? 1 : 0));
    }

    private boolean filled(int columns, int row, int column) {
        return column >= 0 && column < columns && row >= 0 && row * columns + column < positionsAt(columns);
    }

    public int rowsAt(int columns) {
        return columns < 1 ? 0 : (positionsAt(columns) + columns - 1) / columns;
    }

    private boolean samePlace(int key) {
        return shiftRows == 0 && (key == KEY_HEADER || shiftColumns == 0);
    }

    public float tileHeightOf(int grid) {
        return cellHeight * 2 + gap;
    }


    public boolean placeOf(int grid, int key, float[] out) {
        if (key == KEY_HEADER) {
            if (headerHeight <= 0) {
                return false;
            }
            out[0] = getContentLeft();
            out[1] = originY + (grid == SMALL ? shiftRows : 0) * rowPitch - headerHeight;
            return true;
        }
        final int columns = columnsOf(grid);
        final int position = positionOfKey(columns, key);
        if (position < 0) {
            return false;
        }
        final int row = position / columns, column = position % columns;
        final int shiftR = grid == SMALL ? shiftRows : 0, shiftC = grid == SMALL ? shiftColumns : 0;
        out[0] = originX + (column + shiftC) * pitch;
        out[1] = originY + (row + shiftR) * rowPitch;
        return true;
    }

    public void firstRowOf(int grid, float[] out) {
        out[0] = originX + (grid == SMALL ? shiftColumns : 0) * pitch;
        out[1] = originY + (grid == SMALL ? shiftRows : 0) * rowPitch;
        out[2] = out[0] + columnsOf(grid) * pitch - gap;
    }

    public int drawOf(int grid, int key) {
        final int columns = columnsOf(grid);
        if (key == KEY_HEADER || key == KEY_TILE) {
            if (key == KEY_HEADER ? headerHeight <= 0 : !hasTile) {
                return DRAW_NONE;
            }
            if (samePlace(key)) {
                return grid == SMALL ? DRAW_SOLID : DRAW_NONE;
            }
        } else if (positionOfKey(columns, key) < 0) {
            return DRAW_NONE;
        }
        if (grid == LARGE) {
            return progress <= 0f ? DRAW_NONE : progress >= 1f ? DRAW_SOLID : DRAW_FADE_IN;
        }
        if (progress >= 1f) {
            return DRAW_NONE;
        }
        if (progress <= 0f) {
            return DRAW_SOLID;
        }
        if (key == KEY_HEADER) {
            return DRAW_FADE_OUT;
        }
        final int position = positionOfKey(columns, key);
        final int row = position / columns + shiftRows, column = position % columns + shiftColumns;
        return filled(pairLarge, row, column) ? DRAW_SOLID : DRAW_FADE_OUT;
    }

    public float alphaOf(int draw) {
        switch (draw) {
            case DRAW_SOLID:
                return 1f;
            case DRAW_FADE_OUT:
                return 1f - progress;
            case DRAW_FADE_IN:
                return progress;
        }
        return 0f;
    }

    public boolean itemsBetween(float top, float bottom, int[] out) {
        if (itemCount <= 0 || rowPitch <= 0) {
            return false;
        }
        int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE;
        final int lead = leadCount + (hasTile ? 1 : 0);
        for (int grid = SMALL; grid <= LARGE; grid++) {
            if (grid == SMALL ? progress >= 1f : progress <= 0f) {
                continue;
            }
            final int columns = columnsOf(grid);
            final float rowsTop = cellsTopOf(grid);
            final int firstRow = Math.max(0, (int) Math.floor((top - rowsTop) / rowPitch));
            final int lastRow = (int) Math.floor((bottom - rowsTop) / rowPitch);
            if (lastRow < firstRow) {
                continue;
            }
            first = Math.min(first, Math.max(0, ordinalAt(columns, firstRow * columns) - lead));
            last = Math.max(last, Math.min(itemCount - 1, ordinalAt(columns, (lastRow + 1) * columns - 1) - lead));
        }
        if (last < first) {
            return false;
        }
        out[0] = first;
        out[1] = last;
        return true;
    }

    public float wholeOffsetOf(int key, int columns) {
        final int position = positionOfKey(columns, key);
        return position < 0 ? 0 : (position / columns) * rowPitchAt(columns);
    }

    private float pitchAt(int columns) {
        return cellSizes[columns] + gaps[columns];
    }

    private float rowPitchAt(int columns) {
        return cellHeights[columns] + gaps[columns];
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
