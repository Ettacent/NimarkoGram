/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Color;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.messenger.utils.ViewOutlineProviderImpl;

public final class PreviewLayout extends FrameLayout {
    private final ScrollView sample;
    private final View list;
    private boolean sideBySide;

    public static PreviewLayout attach(FrameLayout parent, View list, View preview) {
        int position = parent.indexOfChild(list);
        parent.removeView(list);
        PreviewLayout host = new PreviewLayout(list, preview);
        parent.addView(host, position, LayoutHelper.createFrame(-1, -1));
        return host;
    }

    private PreviewLayout(View list, View preview) {
        super(list.getContext());
        this.list = list;
        sample = new ScrollView(getContext()) {
            private final Path clip = new Path();

            @Override protected void dispatchDraw(Canvas canvas) {
                if (canvas.isHardwareAccelerated()) {
                    super.dispatchDraw(canvas);
                    return;
                }
                int save = canvas.save();
                clip.rewind();
                clip.addRoundRect(0, getScrollY(), getWidth(), getScrollY() + getHeight(),
                        dp(16), dp(16), Path.Direction.CW);
                canvas.clipPath(clip);
                super.dispatchDraw(canvas);
                canvas.restoreToCount(save);
            }
        };
        sample.setVerticalScrollBarEnabled(false);
        sample.setOverScrollMode(OVER_SCROLL_NEVER);
        sample.setBackground(Theme.createRoundRectDrawable(dp(16), Color.TRANSPARENT));
        sample.setOutlineProvider(ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0, dp(16)));
        sample.setClipToOutline(true);
        sample.setFocusable(false);
        sample.setDescendantFocusability(preview instanceof GesturePreview
                ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        sample.addView(preview, new ScrollView.LayoutParams(-1, -2));
        if (list instanceof RecyclerListView recycler) recycler.setPinnedSectionViewport();
        addView(sample);
        addView(list);
    }

    public void setOrderDragging(boolean dragging) {
        if (sample.getChildAt(0) instanceof MessageMenuPreview preview) {
            preview.setReordering(dragging);
            preview.setDragViewport(dragging && isLaidOut() && !sideBySide ? sample.getHeight() : 0);
        }
    }

    private static int exact(int size) {
        return MeasureSpec.makeMeasureSpec(Math.max(0, size), MeasureSpec.EXACTLY);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        int inset = dp(12);
        sideBySide = width >= dp(544) && (height < dp(500) || width >= dp(790));
        int listWidth = sideBySide ? Math.max(dp(284), width / 2) : width;
        int sampleWidth = (sideBySide ? width - listWidth + inset : width) - 2 * inset;
        int available = sideBySide ? height - 2 * inset - list.getPaddingBottom()
                : Math.min(height - dp(164) - list.getPaddingBottom(), Math.round(height * .53f));
        if (sample.getChildAt(0) instanceof MessageMenuPreview menu) {
            if (!sideBySide && menu.getCells().length != 0) {
                available = height - dp(164) - list.getPaddingBottom();
            }
            if (sideBySide) menu.setDragViewport(0);
            menu.setEditorHeight(Math.max(0, available));
        }
        sample.measure(exact(sampleWidth), MeasureSpec.makeMeasureSpec(Math.max(0, available), MeasureSpec.AT_MOST));
        list.measure(exact(listWidth), exact(height - listTop(sample.getMeasuredHeight(), inset)));
        setMeasuredDimension(width, height);
    }

    private int listTop(int previewHeight, int inset) {
        if (sideBySide) return list instanceof RecyclerListView ? inset : 0;
        return previewHeight + inset + (list instanceof RecyclerListView ? inset : 0);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int x = sideBySide && LocaleController.isRTL ? getWidth() - sample.getMeasuredWidth() - dp(12) : dp(12);
        int y = dp(12);
        sample.layout(x, y, x + sample.getMeasuredWidth(), y + sample.getMeasuredHeight());
        int listLeft = sideBySide && !LocaleController.isRTL ? getWidth() - list.getMeasuredWidth() : 0;
        int listTop = listTop(sample.getHeight(), y);
        list.layout(listLeft, listTop, listLeft + list.getMeasuredWidth(), listTop + list.getMeasuredHeight());
    }
}
