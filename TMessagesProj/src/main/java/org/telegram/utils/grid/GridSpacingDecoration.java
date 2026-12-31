package org.telegram.utils.grid;

import android.graphics.Rect;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class GridSpacingDecoration extends RecyclerView.ItemDecoration {

    private final GridSpacing spacing;

    public GridSpacingDecoration(@NonNull GridSpacing spacing) {
        this.spacing = spacing;
    }

    protected boolean isCell(@NonNull View view, @NonNull RecyclerView parent) {
        return !(view.getLayoutParams() instanceof GridLayoutManager.LayoutParams) || ((GridLayoutManager.LayoutParams) view.getLayoutParams()).getSpanSize() == 1;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        outRect.set(0, 0, spacing.getGap(), isCell(view, parent) ? spacing.getGap() : 0);
    }
}
