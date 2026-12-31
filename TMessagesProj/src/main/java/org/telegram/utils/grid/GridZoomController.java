package org.telegram.utils.grid;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

public final class GridZoomController implements GridZoomGesture.Callback {

    public interface Host {
        boolean canZoom(float x, float y);

        void fillModel(@NonNull GridZoomModel model);

        int getLayoutColumns();

        int keyOf(@NonNull View child);

        @Nullable
        Object identityOf(int key);

        int findKey(@NonNull Object identity);

        boolean isCellsTopFixed();

        float getMaxCellsTop();

        void applyColumns(int columns, float cellsTop, int key, float keyTop);

        void cancelClicks();

        void onZoomStart();

        void onZoomFrame();

        void onZoomEnd(int columns, boolean changed);

        void onListReleased();
    }

    private static final int IDLE = 0, PINCHING = 1, SETTLING = 2, FINISHING = 3;

    private final RecyclerView list;
    private final Host host;
    private final GridZoomModel model;
    private final GridZoomGesture gesture;

    private int state = IDLE;
    private int startColumns;
    private int layoutColumns;
    private boolean layoutPending;
    private float startCell;
    private int endColumns;
    private ValueAnimator settle;

    private final float[] places = new float[2];
    private final int[] range = new int[2];

    private RecyclerView.Adapter<?> observed;
    private boolean contentChanged, contentFollowUp, contentReshaped;
    private boolean applying;

    private int focusKey = GridZoomModel.KEY_NONE;
    private Object focusIdentity;
    private final int[] focusRows = new int[2];

    private final RecyclerView.AdapterDataObserver observer = new RecyclerView.AdapterDataObserver() {
        @Override
        public void onChanged() {
            onContentChanged();
        }

        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            onContentChanged();
        }

        @Override
        public void onItemRangeRemoved(int positionStart, int itemCount) {
            onContentChanged();
        }

        @Override
        public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
            onContentChanged();
        }

    };

    private final Runnable contentFollowUpRunnable = this::followContentChange;

    public GridZoomController(@NonNull RecyclerView list, @NonNull Host host, int minColumns, int maxColumns) {
        this(list, host, new GridZoomModel(minColumns, maxColumns));
    }

    public GridZoomController(@NonNull RecyclerView list, @NonNull Host host, @NonNull int[] counts) {
        this(list, host, new GridZoomModel(counts));
    }

    private GridZoomController(@NonNull RecyclerView list, @NonNull Host host, @NonNull GridZoomModel model) {
        this.list = list;
        this.host = host;
        this.model = model;
        gesture = new GridZoomGesture(list, this);
    }

    public GridZoomGesture getGesture() {
        return gesture;
    }

    public GridZoomModel getModel() {
        return model;
    }

    public boolean isActive() {
        return state != IDLE;
    }

    public boolean isHoldingList() {
        return state != IDLE || gesture.isTracking();
    }


    @Override
    public boolean canStartPinch(float focusX, float focusY) {
        return state == IDLE && host.canZoom(focusX, focusY);
    }

    @Override
    public void onPinchCandidate() {
        host.cancelClicks();
    }

    @Override
    public boolean onPinchBegin(float focusX, float focusY) {
        return state == IDLE && host.canZoom(focusX, focusY) && begin(focusX, focusY);
    }

    public boolean animateTo(int columns) {
        if (state != IDLE || !model.isCount(columns) || list.getWidth() <= 0 || list.getHeight() <= 0) {
            return false;
        }
        final float top = Math.max(0, Math.min(list.getHeight(), host.getMaxCellsTop()));
        final float bottom = list.getHeight() - list.getPaddingBottom();
        final float focusX = list.getWidth() / 2f, focusY = bottom > top ? (top + bottom) / 2f : list.getHeight() / 2f;
        if (!host.canZoom(focusX, focusY)) {
            return false;
        }
        gesture.reset();
        if (!begin(focusX, focusY)) {
            return false;
        }
        settleTo(columns);
        return true;
    }

    private boolean begin(float focusX, float focusY) {
        list.stopScroll();
        host.fillModel(model);
        if (model.getItemCount() <= 0) {
            return false;
        }
        startColumns = layoutColumns = host.getLayoutColumns();
        if (!model.isCount(startColumns)) {
            return false;
        }
        final float top = measureCellsTop();
        if (Float.isNaN(top)) {
            return false;
        }
        model.setFrame(host.isCellsTopFixed(), Math.max(host.getMaxCellsTop(), top), list.getHeight());
        model.setFocus(focusX, focusY);
        model.start(startColumns, top);
        startCell = model.getCell();
        layoutPending = false;
        state = PINCHING;
        startObserving();
        rememberFocus();
        host.cancelClicks();
        host.onZoomStart();
        list.invalidate();
        return true;
    }

    private float measureCellsTop() {
        for (int i = 0, count = list.getChildCount(); i < count; i++) {
            final View child = list.getChildAt(i);
            final int key = host.keyOf(child);
            if (key == GridZoomModel.KEY_NONE) {
                continue;
            }
            if (key == GridZoomModel.KEY_TILE) {
                return child.getTop();
            }
            if (key == GridZoomModel.KEY_HEADER) {
                return child.getTop() + model.getHeaderHeight();
            }
            if (model.slotOf(key) >= 0) {
                return child.getTop() - model.wholeOffsetOf(key, startColumns);
            }
        }
        return Float.NaN;
    }

    @Override
    public void onPinch(float scale, float focusX, float focusY) {
        if (state != PINCHING) {
            return;
        }
        model.setFocus(focusX, focusY);
        update(startCell * scale);
    }

    @Override
    public void onPinchEnd(float velocity) {
        if (state != PINCHING) {
            return;
        }
        final float carried = Math.max(-0.4f, Math.min(0.4f, velocity * 0.12f));
        final int target = model.nearestColumns((float) (model.getCell() * Math.exp(carried)));
        settleTo(target);
    }

    @Override
    public boolean onTouchDown() {
        if (state == SETTLING || state == PINCHING) {
            finishNow();
            return true;
        }
        return state == FINISHING;
    }

    @Override
    public void onTouchReleased() {
        if (state == IDLE) {
            host.onListReleased();
        }
    }


    private void update(float cell) {
        update(cell, true);
    }

    private void update(float cell, boolean layout) {
        syncContent();
        model.setCell(cell);
        rememberFocus();
        if (layout) {
            ensureLayout();
        }
        list.invalidate();
        host.onZoomFrame();
    }

    private void ensureLayout() {
        final int dense = model.getProgress() > 0f ? model.getLargeColumns() : model.getSmallColumns();
        if (dense > layoutColumns) {
            layoutColumns = dense;
            relayout();
            return;
        }
        if (layoutPending || !model.itemsBetween(0, list.getHeight(), range)) {
            return;
        }
        int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE;
        for (int i = 0, count = list.getChildCount(); i < count; i++) {
            final int key = host.keyOf(list.getChildAt(i));
            if (key >= 0) {
                first = Math.min(first, key);
                last = Math.max(last, key);
            }
        }
        if (first > range[0] || last < range[1]) {
            relayout();
        }
    }

    private void relayout() {
        layoutPending = true;
        if (model.itemsBetween(0, list.getHeight(), range)) {
            final int key = (range[0] + range[1]) / 2;
            final int grid = model.getProgress() > 0f ? GridZoomModel.LARGE : GridZoomModel.SMALL;
            model.placeOf(grid, key, places);
            applyColumns(layoutColumns, model.cellsTopOf(grid), key, places[1]);
        } else {
            applyColumns(layoutColumns, model.getCellsTop(), GridZoomModel.KEY_NONE, 0);
        }
    }

    private void applyColumns(int columns, float cellsTop, int key, float keyTop) {
        applying = true;
        try {
            host.applyColumns(columns, cellsTop, key, keyTop);
        } finally {
            applying = false;
        }
    }

    public void onListLayout() {
        layoutPending = false;
        if (state == FINISHING) {
            state = IDLE;
            stopObserving();
            host.onZoomEnd(endColumns, endColumns != startColumns);
        }
    }

    private void settleTo(int columns) {
        state = SETTLING;
        endColumns = columns;
        final float from = model.getCell(), to = model.getCellSize(columns);
        final float logFrom = (float) Math.log(from), logTo = (float) Math.log(to);
        final float distance = Math.abs(logTo - logFrom);
        if (distance < 0.002f) {
            finish();
            return;
        }
        settle = ValueAnimator.ofFloat(0f, 1f);
        settle.setDuration((long) Math.min(280, 160 + distance * 300));
        settle.setInterpolator(new DecelerateInterpolator(1.5f));
        settle.addUpdateListener(a -> {
            if (state == SETTLING) {
                update((float) Math.exp(logFrom + (logTo - logFrom) * (float) a.getAnimatedValue()));
            }
        });
        settle.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (settle == animation) {
                    settle = null;
                    if (state == SETTLING) {
                        finish();
                    }
                }
            }
        });
        settle.start();
    }

    private void finish() {
        update(model.getCellSize(endColumns), false);
        state = FINISHING;
        layoutColumns = endColumns;
        final int grid = model.columnsOf(GridZoomModel.SMALL) == endColumns ? GridZoomModel.SMALL : GridZoomModel.LARGE;
        final float top = model.cellsTopOf(grid);
        if (model.itemsBetween(0, list.getHeight(), range)) {
            final int key = range[0];
            model.placeOf(grid, key, places);
            applyColumns(endColumns, top, key, places[1]);
        } else {
            applyColumns(endColumns, top, GridZoomModel.KEY_NONE, 0);
        }
        list.invalidate();
    }

    public void finishNow() {
        if (state == PINCHING) {
            gesture.reset();
            endColumns = model.nearestColumns();
            state = SETTLING;
        }
        if (state == SETTLING) {
            if (settle != null) {
                final ValueAnimator animator = settle;
                settle = null;
                animator.cancel();
            }
            finish();
        }
    }

    public void cancel() {
        if (state == IDLE) {
            return;
        }
        finishNow();
        if (state == FINISHING) {
            state = IDLE;
            layoutPending = false;
            stopObserving();
            host.onZoomEnd(endColumns, endColumns != startColumns);
        }
    }


    private void startObserving() {
        stopObserving();
        observed = list.getAdapter();
        if (observed != null) {
            observed.registerAdapterDataObserver(observer);
        }
    }

    private void stopObserving() {
        if (observed != null) {
            observed.unregisterAdapterDataObserver(observer);
            observed = null;
        }
        list.removeCallbacks(contentFollowUpRunnable);
        contentChanged = contentFollowUp = contentReshaped = false;
        focusKey = GridZoomModel.KEY_NONE;
        focusIdentity = null;
    }

    private void onContentChanged() {
        if (applying || state == IDLE) {
            return;
        }
        contentChanged = true;
        if (!contentFollowUp) {
            contentFollowUp = true;
            list.postOnAnimation(contentFollowUpRunnable);
        }
        list.invalidate();
    }

    private void rememberFocus() {
        if (contentChanged) {
            return;
        }
        focusKey = model.focusKey();
        focusIdentity = focusKey >= 0 ? host.identityOf(focusKey) : null;
        model.pairRowsOf(focusKey, focusRows);
    }

    public void syncContent() {
        if (!contentChanged || state == IDLE) {
            return;
        }
        contentChanged = false;
        final boolean tile = model.hasTile();
        final int lead = model.getLeadCount(), header = model.getHeaderHeight();
        host.fillModel(model);
        if (model.getItemCount() <= 0 || model.hasTile() != tile || model.getLeadCount() != lead || model.getHeaderHeight() != header) {
            contentReshaped = true;
            return;
        }
        int key = focusKey;
        if (key >= 0) {
            key = focusIdentity != null ? host.findKey(focusIdentity) : GridZoomModel.KEY_NONE;
            if (key == GridZoomModel.KEY_NONE) {
                key = Math.min(focusKey, model.getItemCount() - 1);
            }
        }
        model.rebase(key, focusRows);
        rememberFocus();
    }

    private void followContentChange() {
        contentFollowUp = false;
        if (state == IDLE) {
            return;
        }
        syncContent();
        if (contentReshaped) {
            contentReshaped = false;
            cancel();
            return;
        }
        if (state == FINISHING) {
            finish();
        } else {
            ensureLayout();
        }
        list.invalidate();
        host.onZoomFrame();
    }
}
