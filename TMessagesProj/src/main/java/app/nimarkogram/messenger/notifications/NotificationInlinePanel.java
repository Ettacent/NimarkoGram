/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.notifications;

import androidx.recyclerview.widget.RecyclerView;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AnimatedLinearLayout;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ViewPagerFixed;
import java.util.function.IntSupplier;
import java.util.function.IntConsumer;

public final class NotificationInlinePanel extends AnimatedLinearLayout implements ViewTreeObserver.OnPreDrawListener {
    public interface CompactContent {
        int getCompactHeight();
        float getCompactVisibleHeight();
    }
    private final BaseFragment fragment;
    private final FrameLayout root;
    private final View[] contents;
    private final int[] offsets;
    private final int[] writtenMargins;
    private final FrameLayout.LayoutParams[] contentParams;
    private final NotificationListInset[] listInsets;
    private final NotificationScrollInset[] scrollInsets;
    private final int[] location = new int[2];
    private ViewTreeObserver observer;
    private long preDrawPass;
    private int reserved;
    private int anchorTop;
    private float clipHeight = -1;
    private IntSupplier overlayAnchor;
    private IntSupplier overlayBottom;
    private boolean exactOverlayAnchor;
    private IntSupplier leadingContentReservation;
    private IntConsumer reservationListener;
    private Runnable reservationLayout;
    private IntConsumer overlayPositionListener;
    private boolean attached;
    private boolean released;
    private boolean floatingNotice;

    public NotificationInlinePanel floatingNotice() {
        if (!isOverlay()) throw new IllegalStateException("A floating notice must not own content insets");
        floatingNotice = true;
        updateStacking();
        return this;
    }

    private void updateStacking() {
        float highest = 0;
        for (int i = 0; i < root.getChildCount(); i++) {
            View sibling = root.getChildAt(i);
            if (sibling != this && sibling.getVisibility() == VISIBLE) highest = Math.max(highest, sibling.getZ());
        }
        float z = highest + AndroidUtilities.dp(1);
        if (getZ() != z) setZ(z);
    }
    public NotificationInlinePanel withOverlayPositionListener(IntConsumer listener) {
        if (released) return this;
        IntConsumer previous = overlayPositionListener;
        overlayPositionListener = listener;
        if (previous != null && previous != listener) previous.accept(-1);
        return this;
    }
    public NotificationInlinePanel withCompactReservation(IntConsumer listener, Runnable layout) {
        if (released) return this;
        IntConsumer previous = reservationListener;
        reservationListener = listener;
        reservationLayout = listener == null ? null : layout;
        if (previous != null && previous != listener) previous.accept(0);
        return this;
    }

    private boolean interruptedRemoval;
    void onInterruptedRemoval() {
        interruptedRemoval = true;
    }

    void onContentRemoved() {
        updateReservedHeight();
    }
    private void updateCompactReservation() {
        if (released || !attached || reservationListener == null) return;
        float height = 0f;
        for (int i = 0; i < getEntriesCount(); i++) {
            var entry = getEntry(i);
            if (!(entry.item.view instanceof CompactContent)) continue;
            CompactContent content = (CompactContent) entry.item.view;
            int compact = content.getCompactHeight();
            float visible = content.getCompactVisibleHeight();
            float coverage = compact > 0 ? Math.min(1f, visible / compact) : 0f;
            height += entry.getVisibility() * (visible + (getPaddingTop() + getPaddingBottom()) * coverage);
        }
        reservationListener.accept(Math.round(height));
    }

    public NotificationInlinePanel withLeadingContentReservation(IntSupplier reservation) {
        if (!released) leadingContentReservation = reservation;
        return this;
    }
    public NotificationInlinePanel withOverlayAnchor(IntSupplier anchor) {
        if (!released) {
            overlayAnchor = anchor;
            exactOverlayAnchor = false;
        }
        return this;
    }

    public NotificationInlinePanel withOverlayBottom(IntSupplier bottom) {
        if (!released) overlayBottom = bottom;
        return this;
    }

    public NotificationInlinePanel withExactOverlayAnchor(IntSupplier anchor) {
        if (!released) {
            overlayAnchor = anchor;
            exactOverlayAnchor = anchor != null;
        }
        return this;
    }
    @Override public float getAnimatedHeightWithPadding() {
        return released || !attached || getLayoutVisibility() <= 0f ? 0f : super.getAnimatedHeightWithPadding();
    }
    public boolean isOverlay() {
        return contents.length == 0;
    }
    private int overlayTop() {
        if (exactOverlayAnchor) return Math.max(0, overlayAnchor.getAsInt());
        View content = fragment.getFragmentView();
        if (floatingNotice && root == content) {
            View header = fragment.getSimpleActionBar() != null ? fragment.getSimpleActionBar() : fragment.getActionBar();
            if (header == null || !header.isShown()) return 0;
            header.getLocationOnScreen(location);
            int bottom = location[1] + header.getHeight();
            root.getLocationOnScreen(location);
            int toolbarBottom = Math.max(0, bottom - location[1]);
            return overlayAnchor == null ? toolbarBottom : Math.max(toolbarBottom, overlayAnchor.getAsInt());
        }
        ActionBar bar = fragment.getActionBar();
        int top = content != null && content.getParent() == root ? content.getTop() : 0;
        int toolbarBottom = top + ActionBar.getCurrentActionBarHeight()
                + (bar != null && bar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0);
        if (overlayAnchor == null) return toolbarBottom;
        int desired = Math.max(toolbarBottom, overlayAnchor.getAsInt());
        int bottomLimit = overlayBottom == null ? -1 : overlayBottom.getAsInt();
        if (bottomLimit >= 0) {
            int height = Math.max(AndroidUtilities.dp(68), getSumHeightOfAllVisibleChild());
            int statusBottom = toolbarBottom - ActionBar.getCurrentActionBarHeight();
            return Math.max(statusBottom, Math.min(desired, bottomLimit - height - getPaddingTop() - getPaddingBottom()));
        }
        int maxTop = Math.max(toolbarBottom, root.getHeight() - AndroidUtilities.dp(132) - getPaddingTop() - getPaddingBottom());
        return Math.min(desired, maxTop);
    }
    public static int expansionLimit(int height) {
        return Math.min(AndroidUtilities.dp(260), Math.max(AndroidUtilities.dp(120), Math.round(height * .4f)));
    }
    public int getAvailableContentHeight(int viewportBottom) {
        int bottom = Math.min(root.getHeight(), viewportBottom);
        if (floatingNotice) {
            View pane = fragment.getFragmentView();
            int top = exactOverlayAnchor ? overlayTop()
                    : pane != null && pane.getParent() == root ? Math.round(pane.getY()) : overlayTop();
            return Math.max(AndroidUtilities.dp(68), bottom - top - getPaddingTop() - getPaddingBottom());
        }
        int bottomLimit = overlayBottom == null ? -1 : overlayBottom.getAsInt();
        int available = bottomLimit >= 0 && overlayAnchor != null
                ? Math.min(bottomLimit, bottom) - overlayAnchor.getAsInt()
                : bottom - overlayTop() - AndroidUtilities.dp(64);
        available -= getPaddingTop() + getPaddingBottom();
        return Math.max(AndroidUtilities.dp(68), Math.min(expansionLimit(root.getHeight()), available));
    }

    public NotificationInlinePanel(BaseFragment fragment, FrameLayout root, View... contents) {
        super(root.getContext());
        this.fragment = fragment;
        this.root = root;
        this.contents = contents;
        offsets = new int[contents.length];
        writtenMargins = new int[contents.length];
        contentParams = new FrameLayout.LayoutParams[contents.length];
        listInsets = new NotificationListInset[contents.length];
        scrollInsets = new NotificationScrollInset[contents.length];
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] instanceof RecyclerView) {
                listInsets[i] = new NotificationListInset((RecyclerView) contents[i]);
            } else if (contents[i] instanceof ScrollView) {
                scrollInsets[i] = new NotificationScrollInset((ScrollView) contents[i]);
            }
        }
        setOrientation(VERTICAL);
        setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(4), AndroidUtilities.dp(8), AndroidUtilities.dp(4));
        setOnAnimatedHeightChangedListener(this::updateReservedHeight);
        root.addView(this, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
    }
    public void release() {
        if (released) return;
        released = true;
        setOnAnimatedHeightChangedListener(null);
        removeObserver();
        IntConsumer positionListener = overlayPositionListener;
        IntConsumer heightListener = reservationListener;
        overlayPositionListener = null;
        reservationListener = null;
        reservationLayout = null;
        overlayAnchor = null;
        overlayBottom = null;
        exactOverlayAnchor = false;
        leadingContentReservation = null;
        restoreContentInsets();
        if (positionListener != null) positionListener.accept(-1);
        if (heightListener != null) heightListener.accept(0);
        root.removeView(this);
    }
    private void restoreContentInsets() {
        reserved = 0;
        clipHeight = 0;
        for (int i = 0; i < contents.length; i++) {
            restoreContentInset(i);
        }
    }
    private void restoreContentInset(int i) {
        View child = contents[i];
        if (listInsets[i] != null) {
            listInsets[i].release();
        } else if (scrollInsets[i] != null) {
            scrollInsets[i].release();
        } else if (offsets[i] != 0 && child.getLayoutParams() == contentParams[i]) {
            FrameLayout.LayoutParams params = contentParams[i];
            if (params.topMargin == writtenMargins[i]) {
                params.topMargin -= offsets[i];
                child.setLayoutParams(params);
            }
        }
        offsets[i] = 0;
        contentParams[i] = null;
    }

    public void onListPaddingReset(View list) {
        if (released || !attached) return;
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == list && listInsets[i] != null) {
                listInsets[i].rebasePadding();
                updateReservedHeight();
                return;
            }
        }
    }

    private void updateReservedHeight() {
        if (released || !attached) return;
        updateCompactReservation();
        if (released || !attached) return;
        float height = getAnimatedHeightWithPadding();
        if (clipHeight != height) {
            clipHeight = height;
            invalidate();
        }
        int next = Math.round(height);
        boolean changed = reserved != next;
        reserved = next;
        for (int i = 0; i < contents.length; i++) {
            View child = contents[i];
            if (child.getParent() != root || !child.isShown()
                    || !(child.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
                restoreContentInset(i);
                continue;
            }
            if (listInsets[i] != null) {
                float visibility = getLayoutVisibility();
                changed |= listInsets[i].apply(next, anchorTop, visibility,
                        leadingContentReservation == null ? 0 : leadingContentReservation.getAsInt());
                if (fragment.getSimpleActionBar() != null && leadingContentReservation == null && getEntriesCount() == 1) {
                    View notice = getEntry(0).item.view;
                    int edge = ((FrameLayout.LayoutParams) child.getLayoutParams()).topMargin + child.getPaddingTop() - anchorTop;
                    float shift = visibility > 0f && visibility < 1f
                            ? Math.min(0f, edge - getPaddingTop() - getMetadata().getTotalHeight() - getPaddingBottom() * visibility * visibility)
                            : 0f;
                    if (notice.getTranslationY() != shift) notice.setTranslationY(shift);
                }
                continue;
            }
            if (scrollInsets[i] != null) {
                changed |= scrollInsets[i].apply(next, anchorTop, getLayoutVisibility());
                continue;
            }
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) child.getLayoutParams();
            if (contentParams[i] != params || offsets[i] != 0 && params.topMargin != writtenMargins[i]) {
                contentParams[i] = params;
                offsets[i] = 0;
            }
            int overlap = Math.max(0, anchorTop - (params.topMargin - offsets[i]) - child.getPaddingTop());
            int offset = next + Math.round(overlap * getLayoutVisibility());
            if (offset != offsets[i]) {
                params.topMargin += offset - offsets[i];
                offsets[i] = offset;
                writtenMargins[i] = params.topMargin;
                child.setLayoutParams(params);
                changed = true;
            }
        }
        if (changed) {
            if (isOverlay()) {
                if (fragment.getFragmentView() != null) fragment.getFragmentView().invalidate();
            } else {
                root.requestLayout();
            }
        }
    }

    long getGlassCapturePass() {
        return observer == null || !attached || released || isOverlay() ? 0 : preDrawPass;
    }

    @Override public boolean onPreDraw() {
        if (released || !attached) return true;
        preDrawPass++;
        if (isAnimating() && !InAppNotifications.motionEnabled()) {
            finishPanelAnimation();
            return false;
        }
        if (getEntriesCount() == 0 && !isLayoutRequested()) removeObserver();
        if (isOverlay()) {
            if (floatingNotice) updateStacking();
            if (exactOverlayAnchor) {
                anchorTop = overlayTop();
                float translation = anchorTop - getTop();
                if (getTranslationY() != translation) setTranslationY(translation);
            }
            updateReservedHeight();
            if (released || !attached) return true;
            if (reservationLayout != null) reservationLayout.run();
            if (released || !attached) return true;
            if (!exactOverlayAnchor) {
                anchorTop = overlayTop();
                if (getTranslationY() != anchorTop) setTranslationY(anchorTop);
            }
            if (overlayPositionListener != null) overlayPositionListener.accept(anchorTop);
            return true;
        }
        int top = 0;
        View bar = fragment.getSimpleActionBar() != null
                ? fragment.getSimpleActionBar() : fragment.getActionBar();
        if (bar != null && bar.isShown()) {
            if (bar.getParent() == root) {
                top = Math.max(0, Math.round(bar.getY() + bar.getHeight()));
            } else if (bar.getParent() != null && bar.getParent() == root.getParent()) {
                top = Math.max(0, Math.round(bar.getY() + bar.getHeight() - root.getY()));
            } else {
            bar.getLocationOnScreen(location);
            int bottom = location[1] + bar.getHeight();
            root.getLocationOnScreen(location);
            top = Math.max(0, bottom - location[1]);
        }
        }
        anchorTop = top;
        float translation = top - getTop();
        if (getTranslationY() != translation) setTranslationY(translation);
        updateReservedHeight();
        if (interruptedRemoval && !isLayoutRequested()) {
            interruptedRemoval = false;
            if (getEntriesCount() == 1 && isAnimating()) finishPanelAnimation();
            for (int i = 0; i < contents.length; i++) {
                if (listInsets[i] != null) listInsets[i].alignAfterRemoval();
                if (contents[i] instanceof ViewPagerFixed pager && pager.getParent() == root
                        && contentParams[i] != null && pager.getLayoutParams() == contentParams[i]
                        && pager.isLaidOut() && !pager.isInLayout()) {
                    int y = root.getPaddingTop() + contentParams[i].topMargin;
                    int bottom = root.getHeight() - root.getPaddingBottom() - contentParams[i].bottomMargin;
                    if (pager.getTop() != y && y < bottom) {
                        pager.measure(MeasureSpec.makeMeasureSpec(pager.getWidth(), MeasureSpec.EXACTLY),
                                MeasureSpec.makeMeasureSpec(bottom - y, MeasureSpec.EXACTLY));
                        pager.layout(pager.getLeft(), y, pager.getRight(), bottom);
                    }
                }
            }
        }
        return true;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (floatingNotice) {
            super.dispatchDraw(canvas);
            return;
        }
        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getAnimatedHeightWithPadding());
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (released) return;
        attached = true;
        onContentAdded();
    }

    void onContentAdded() {
        if (released || !attached || observer != null) return;
        observer = getViewTreeObserver();
        observer.addOnPreDrawListener(this);
    }

    private void removeObserver() {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        observer = null;
    }
    @Override protected void onDetachedFromWindow() {
        attached = false;
        removeObserver();
        if (isAnimating()) finishPanelAnimation();
        restoreContentInsets();
        if (reservationListener != null) reservationListener.accept(0);
        if (overlayPositionListener != null) overlayPositionListener.accept(-1);
        super.onDetachedFromWindow();
    }
}
