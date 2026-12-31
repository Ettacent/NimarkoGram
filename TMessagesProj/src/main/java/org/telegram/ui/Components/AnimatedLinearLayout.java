/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.lerp;

import android.content.Context;
import android.graphics.RectF;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;

import me.vkryl.android.animator.ListAnimator;
import me.vkryl.core.lambda.Destroyable;

public class AnimatedLinearLayout extends LinearLayout {
    public interface ClippedPanel {
        void updatePanelBounds(int height, boolean visible);
    }

    public interface IndependentPanel {
        boolean isDirectResize();
        default float getLayoutCoverage() { return 1f; }
        default void onSizeChangeConsumed() {}
    }
    protected float getSharedBackgroundOffset() {
        float offset = Float.MAX_VALUE;
        boolean independent = false, shared = false;
        for (ListAnimator.Entry<Holder> entry : listAnimator) {
            if (entry.getVisibility() <= 0) continue;
            if (entry.item.view instanceof IndependentPanel) {
                independent = true;
            } else {
                shared = true;
                offset = Math.min(offset, entry.getRectF().top);
            }
        }
        return independent ? shared ? Math.max(0, offset) : -1 : 0;
    }

    private Holder separated;
    private View anchorPanel;
    private ListAnimator.Entry<Holder> separatedEntry;

    private final HashMap<View, Holder> viewHolders = new HashMap<>();
    private final ArrayList<Holder> visibleHolders = new ArrayList<>();
    private ArrayList<Holder> trackedLayout;
    private final ListAnimator.Callback callback = animator -> {
        checkViewsVisibility();
        onItemsChanged();
    };

    private final ListAnimator<Holder> listAnimator = new ListAnimator<>(
        callback, CubicBezierInterpolator.EASE_OUT_QUINT, 420L);

    public AnimatedLinearLayout(Context context) {
        super(context);
    }

    public boolean isViewVisible(View child) {
        final Holder holder = viewHolders.get(child);
        return holder != null && holder.isVisible;
    }

    void addPanelAfter(View anchor, View child) {
        final Holder holder = viewHolders.get(anchor);
        addView(child, indexOfChild(anchor) + 1, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        setPriority(child, holder.priority);
        separated = viewHolders.get(child);
        anchorPanel = anchor;
        setChildrenDrawingOrderEnabled(true);
    }

    boolean isSeparated(View child) {
        return separated != null && separated.view == child;
    }

    boolean isAfterSeparated(Holder item) {
        return comparator.compare(item, separated) > 0;
    }

    ListAnimator.Entry<Holder> getSeparatedEntry() {
        return separatedEntry;
    }

    float getSeparatedSpacing() {
        return separatedEntry == null ? 0f : separatedEntry.getSpacingStart() * separatedEntry.getVisibility();
    }

    @Override
    protected int getChildDrawingOrder(int count, int position) {
        if (separatedEntry != null && separated != null && anchorPanel != null) {
            final int first = separated.order - 1;
            if (first >= 0 && first + 1 < count && position >= first
                    && getChildAt(first) == anchorPanel && getChildAt(first + 1) == separated.view) {
                return position < count - 2 ? position + 2 : first + position - (count - 2);
            }
        }
        return super.getChildDrawingOrder(count, position);
    }

    private void updatePanelSpacing() {
        if (separated == null || separated.view.getVisibility() == GONE) return;
        final int gap = CallPlayerPanels.gap();
        int top = 0, bottom = 0;
        separated.spacingStart = separated.spacingEnd = 0;
        separated.order = indexOfChild(separated.view);
        for (int i = 0; i < getChildCount(); i++) {
            final View view = getChildAt(i);
            final Holder item = viewHolders.get(view);
            if (item == null || item == separated || view.getVisibility() != VISIBLE || view instanceof IndependentPanel) continue;
            item.order = i;
            if (isAfterSeparated(item)) {
                bottom = gap;
                if (item.isVisible) separated.spacingEnd = gap;
            } else {
                top = gap;
                if (item.isVisible) separated.spacingStart = gap;
            }
        }
        final LayoutParams margins = (LayoutParams) separated.view.getLayoutParams();
        margins.topMargin = top;
        margins.bottomMargin = bottom;
    }

    public void setPriority(View child, int priority) {
        final Holder holder = viewHolders.get(child);
        if (holder != null) {
            holder.priority = priority;
        }
    }
    public void setTrackChildSize(View child) {
        Holder holder = viewHolders.get(child);
        if (holder != null) {
            holder.trackSize = true;
            if (trackedLayout == null) trackedLayout = new ArrayList<>();
        }
    }

    public void setDebugName(View child, String tag) {
        final Holder holder = viewHolders.get(child);
        if (holder != null) {
            holder.tag = tag;
        }
    }

    public void setViewVisible(View child, boolean visible) {
        setViewVisible(child, visible, true);
    }

    private boolean skipNextAnimation;
    private boolean collapsedPanelRemoved;
    private boolean pendingPanelResize;

    public void setViewVisible(View child, boolean visible, boolean animated) {
        if (child == null) {
            return;
        }

        final Holder holder = viewHolders.get(child);
        if (holder != null && holder.isVisible != visible) {
            holder.isVisible = visible;
            if (visible) {
                holder.view.setVisibility(VISIBLE);
            }
            if (!visible && !holder.hasInAnimator){
                holder.view.setVisibility(GONE);
            }
            if (!animated) {
                if (!visible && child instanceof IndependentPanel panel && panel.isDirectResize() && panel.getLayoutCoverage() == 0f) {
                    collapsedPanelRemoved = true;
                } else {
                    skipNextAnimation = true;
                }
            }
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        updatePanelSpacing();
        for (int i = 0; i < getChildCount(); i++) {
            final View child = getChildAt(i);
            if (child instanceof IndependentPanel) {
                child.forceLayout();
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        calculateTotalSizesAfterMeasure();
    }

    protected final void calculateTotalSizesAfterMeasure() {
        totalHeight = 0;
        totalWidth = 0;
        for (int a = 0, N = getChildCount(); a < N; a++) {
            final View view = getChildAt(a);
            final Holder holder = viewHolders.get(view);

            if (view.getVisibility() == VISIBLE && holder != null && holder.isVisible) {
                totalWidth += view.getMeasuredWidth();
                totalHeight += view.getMeasuredHeight() + holder.spacingStart + holder.spacingEnd;
            }
        }
    }

    private int totalWidth;
    private int totalHeight;

    public int getSumWidthOfAllVisibleChild() {
        return totalWidth;
    }

    public int getSumHeightOfAllVisibleChild() {
        return totalHeight;
    }

    public float getAnimatedHeightWithPadding(float padding) {
        return getMetadata().getTotalHeight() + (padding) * getLayoutVisibility();
    }
    public float getLayoutVisibility() {
        boolean independent = false;
        float coverage = 0f;
        for (ListAnimator.Entry<Holder> entry : listAnimator) {
            float factor = entry.getVisibility();
            if (entry.item.view instanceof IndependentPanel) {
                independent = true;
                factor *= ((IndependentPanel) entry.item.view).getLayoutCoverage();
            }
            coverage += factor;
        }
        return independent ? Math.min(getMetadata().getTotalVisibility(), Math.max(0f, coverage))
                : getMetadata().getTotalVisibility();
    }

    public float getAnimatedHeightWithPadding() {
        return getAnimatedHeightWithPadding(getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);

        visibleHolders.clear();
        boolean movingClip = false;
        for (int a = 0, N = getChildCount(); a < N; a++) {
            final View view = getChildAt(a);
            final Holder holder = viewHolders.get(view);
            if (holder == null) {
                continue;
            }

            holder.order = a;
            if (collapsedPanelRemoved && view instanceof ClippedPanel && view.getVisibility() == VISIBLE) {
                movingClip |= listAnimator.isAnimating() || holder.isVisible != holder.hasInAnimator
                        || holder.height != view.getMeasuredHeight();
            }
            if (view.getVisibility() == VISIBLE && holder.isVisible) {
                visibleHolders.add(holder);
            }
        }
        skipNextAnimation |= collapsedPanelRemoved && !movingClip;
        collapsedPanelRemoved = false;
        Collections.sort(visibleHolders, comparator);
        boolean sizeChanged = false;
        boolean directResize = false;
        boolean otherSizeChanged = false;
        boolean otherTrackedSizeChanged = false;
        boolean heightChanged = false;
        boolean noticeEntering = false;
        boolean clippedHeightChanged = false;
        for (Holder holder : visibleHolders) {
            if (trackedLayout != null) {
                noticeEntering |= holder.view instanceof IndependentPanel && holder.view.getAlpha() < 1f;
                boolean tallerOrShorter = holder.height != holder.view.getMeasuredHeight();
                heightChanged |= tallerOrShorter;
                clippedHeightChanged |= tallerOrShorter && holder.view instanceof ClippedPanel;
                boolean resized = tallerOrShorter || holder.width != holder.view.getMeasuredWidth();
                if (holder.trackSize) sizeChanged |= resized;
                else otherSizeChanged |= resized;
                boolean direct = holder.view instanceof IndependentPanel && ((IndependentPanel) holder.view).isDirectResize();
                if (resized) {
                    directResize |= direct;
                    otherTrackedSizeChanged |= holder.trackSize && !direct;
                }
                holder.width = holder.view.getMeasuredWidth();
                holder.height = holder.view.getMeasuredHeight();
            }
        }
        boolean sameItems = trackedLayout != null && trackedLayout.equals(visibleHolders);
        boolean active = sameItems && !skipNextAnimation && getOrientation() == VERTICAL && listAnimator.isAnimating();
        boolean pending = pendingPanelResize;
        pendingPanelResize = active && noticeEntering && (clippedHeightChanged || pending) && !directResize;
        if (pendingPanelResize) {
            sizeChanged = otherSizeChanged = false;
        } else if (pending) {
            sizeChanged = true;
        }
        if (active && !heightChanged && !pending && (sizeChanged || otherSizeChanged)) {
            listAnimator.retargetSize();
        } else if (!sameItems || skipNextAnimation || otherSizeChanged) {
            listAnimator.reset(visibleHolders, !skipNextAnimation);
        }
        else if (sizeChanged) {
            if (directResize && !otherTrackedSizeChanged) {
                if (listAnimator.isAnimating()) listAnimator.retargetSize();
                else listAnimator.measureImpl(false);
            } else listAnimator.measure(true);
        }
        for (Holder holder : visibleHolders) {
            if (holder.view instanceof IndependentPanel) ((IndependentPanel) holder.view).onSizeChangeConsumed();
        }
        if (trackedLayout != null) {
            trackedLayout.clear();
            trackedLayout.addAll(visibleHolders);
        }
        for (Holder holder : visibleHolders) {
            holder.hasInAnimator = true;
        }

        if (getOrientation() == VERTICAL && listAnimator.isAnimating()) {
            for (ListAnimator.Entry<Holder> entry : listAnimator) {
                if (entry.item.isVisible || !(entry.item.view instanceof ClippedPanel)) continue;
                int top = 0;
                for (Holder holder : visibleHolders) {
                    if (comparator.compare(holder, entry.item) >= 0) break;
                    top += holder.getHeight() + holder.spacingStart + holder.spacingEnd;
                }
                listAnimator.setRemovalTop(entry, top);
            }
        }
        skipNextAnimation = false;
        checkViewsVisibility();
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        child.setVisibility(GONE);
        viewHolders.put(child, new Holder(child));
        if (child instanceof ClippedPanel) setTrackChildSize(child);
    }

    @Override
    public void onViewRemoved(View child) {
        super.onViewRemoved(child);
        if (isSeparated(child)) {
            separated = null;
            separatedEntry = null;
            anchorPanel = null;
            setChildrenDrawingOrderEnabled(false);
        }
        viewHolders.remove(child);
    }

    private Runnable onAnimatedHeightChanged;

    public void setOnAnimatedHeightChangedListener(Runnable onAnimatedHeightChanged) {
        this.onAnimatedHeightChanged = onAnimatedHeightChanged;
    }

    private float lastAnimatedHeight;
    private float lastAnimatedVisibility;

    private void checkViewsVisibility() {
        separatedEntry = null;
        for (ListAnimator.Entry<Holder> entry : listAnimator) {
            final View view = entry.item.view;
            final RectF pos = entry.getRectF();
            if (getOrientation() == VERTICAL) {
                if (entry.item == separated) separatedEntry = entry;
                float spacing = entry.getSpacingStart() * entry.getVisibility();
                view.setTranslationY((getPaddingTop() + pos.top + spacing) - view.getTop());
            } else {
                view.setTranslationX((getPaddingLeft() + pos.left) - view.getLeft());
            }

            final float factor = entry.getVisibility();
            setChildVisibilityFactor(view, factor);
            if (view instanceof ClippedPanel clipped && getOrientation() == VERTICAL) {
                clipped.updatePanelBounds(Math.round(pos.height()), entry.item.isVisible);
            }
            if (pendingPanelResize && view instanceof IndependentPanel && factor >= 1f && entry.item.isVisible) {
                requestLayout();
            }
        }

        final float animatedHeight = getMetadata().getTotalHeight();
        final float animatedVisibility = getLayoutVisibility();
        if (lastAnimatedHeight != animatedHeight || lastAnimatedVisibility != animatedVisibility) {
            lastAnimatedHeight = animatedHeight;
            lastAnimatedVisibility = animatedVisibility;
            if (onAnimatedHeightChanged != null) {
                onAnimatedHeightChanged.run();
            }
        }
    }

    protected void setChildVisibilityFactor(View view, float factor) {
        final float s = lerp(0.95f, 1f, factor);
        view.setAlpha(factor);
        view.setScaleX(s);
        view.setScaleY(s);
    }

    public ListAnimator.Metadata getMetadata() {
        return listAnimator.getMetadata();
    }

    public boolean isAnimating() {
        return listAnimator.isAnimating();
    }

    protected final void finishPanelAnimation() {
        listAnimator.stopAnimation(true);
        checkViewsVisibility();
    }

    protected void onItemsChanged() {

    }

    protected int getEntriesCount() {
        return listAnimator.size();
    }

    protected ListAnimator.Entry<Holder> getEntry(int index) {
        return listAnimator.getEntry(index);
    }

    private static final Comparator<Holder> comparator = Comparator.comparingInt((Holder it) -> it.priority)
        .thenComparingInt(it -> it.order);

    protected static class Holder implements ListAnimator.Measurable, Destroyable {
        public final View view;
        private boolean isVisible;
        private boolean hasInAnimator;
        private String tag;
        private int priority;
        private int order;
        private int spacingStart, spacingEnd;
        private boolean trackSize;
        private int width, height;

        @Override public int getSpacingStart(boolean isFirst) { return spacingStart; }
        @Override public int getSpacingEnd(boolean isLast) { return spacingEnd; }

        public Holder(@NonNull View view) {
            this.view = view;
        }

        @Override
        public void performDestroy() {
            if (!isVisible) {
                view.setVisibility(View.GONE);
            }
            hasInAnimator = false;
        }

        @Override
        public int hashCode() {
            return view.hashCode();
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            if (obj instanceof Holder) {
                return view.equals(((Holder) obj).view);
            }
            return false;
        }

        @Override
        public int getWidth() {
            return view.getMeasuredWidth();
        }

        @Override
        public int getHeight() {
            return view.getMeasuredHeight();
        }
    }
}
