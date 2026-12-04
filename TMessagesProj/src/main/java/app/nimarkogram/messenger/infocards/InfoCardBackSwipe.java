/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.graphics.Rect;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.Components.Switch;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.getPixelsInCM;

public final class InfoCardBackSwipe extends RecyclerView.SimpleOnItemTouchListener {
    private static final float BACK_FLING = 3500f;

    public interface DetailMotion {
        boolean start(int direction);
        void move(float progress);
        void finish(boolean commit, float velocityTowardBack);
        void cancel();
    }

    private final BaseFragment owner;
    private final Supplier<?> backTarget;
    private final BooleanSupplier isDetailPage;
    private final DetailMotion detailMotion;
    private final int[] location = new int[2];
    private final Rect bounds = new Rect();
    private Object target;
    private float downX, downY;
    private boolean captured;
    private DetailGesture detail;

    public InfoCardBackSwipe(BaseFragment owner, Supplier<?> backTarget) {
        this(owner, backTarget, () -> false);
    }

    public InfoCardBackSwipe(BaseFragment owner, Supplier<?> backTarget, BooleanSupplier isDetailPage) {
        this(owner, backTarget, isDetailPage, null);
    }

    public InfoCardBackSwipe(BaseFragment owner, Supplier<?> backTarget, BooleanSupplier isDetailPage,
                            DetailMotion detailMotion) {
        this.owner = owner;
        this.backTarget = backTarget;
        this.isDetailPage = isDetailPage;
        this.detailMotion = detailMotion;
    }

    private Object availableTarget(View view, boolean nested) {
        INavigationLayout nav = owner.getParentLayout();
        if (nav == null || !owner.isLastFragment() || owner.isPaused() || owner.isRemovingFromStack()
                || nav.isTransitionAnimationInProgress() || nav.isSwipeInProgress()
                || nav.isInPreviewMode() || nav.isInPassivePreviewMode() || !nav.allowSwipe()
                || owner.getVisibleDialog() != null || owner.hasShownSheet()) {
            return null;
        }
        View focus = view.findFocus();
        if (focus instanceof TextView && ((TextView) focus).hasSelection()) return null;
        if (!nested) {
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
            if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) return null;
        }
        return backTarget.get();
    }

    private boolean startsInBackArea(View view, float x, boolean nested) {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
        int left = 0;
        int right = view.getWidth();
        if (insets != null) {
            view.getLocationInWindow(location);
            Insets edges = insets.getInsets(WindowInsetsCompat.Type.systemGestures());
            left = Math.max(left, edges.left - location[0]);
            right = Math.min(right, view.getRootView().getWidth() - edges.right - location[0]);
        }
        if (!nested) left = Math.max(left, right - dp(24));
        return x >= left && x < right;
    }

    private boolean childOwnsSwipe(View child, float x, float y, boolean nested) {
        if (child.canScrollHorizontally(1) || (nested && child.canScrollHorizontally(-1))
                || child instanceof EditText || child instanceof SeekBar
                || child instanceof CompoundButton || child instanceof Switch || child instanceof ImageButton
                || (child instanceof TextView && ((TextView) child).isTextSelectable())) {
            return true;
        }
        if (child instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) child;
            x += group.getScrollX();
            y += group.getScrollY();
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View item = group.getChildAt(i);
                if (item.getVisibility() != View.VISIBLE) continue;
                item.getHitRect(bounds);
                if (bounds.contains((int) x, (int) y)
                        && childOwnsSwipe(item, x - item.getX(), y - item.getY(), nested)) {
                    return true;
                }
            }
        }
        return false;
    }

    public void cancelDetailTracking() {
        if (detail != null) {
            captured = false;
            detail.cancel();
        }
    }

    public void disallowIntercept() {
        if (!captured) {
            target = null;
            if (detail != null) detail.cancel();
        }
    }

    public boolean intercept(ViewGroup view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (detail != null) detail.cancel();
            captured = false;
            target = null;
            downX = event.getX();
            downY = event.getY();
            boolean nested = isDetailPage.getAsBoolean();
            if (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) && startsInBackArea(view, downX, nested)
                    && !childOwnsSwipe(view, downX, downY, nested)) {
                Object page = availableTarget(view, nested);
                if (!nested) {
                    target = page;
                } else if (page != null && detailMotion != null && isVisible(view)) {
                    detail = new DetailGesture(view, event, page);
                }
            }
            return false;
        }
        if (captured) return true;
        if (detail != null) return detail.handle(event, true);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (target == null) break;
                float dx = downX - event.getX();
                float dy = Math.abs(event.getY() - downY);
                int slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
                if (event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()
                        || dx < -slop || (dy > slop && dx <= 3 * dy)
                        || isDetailPage.getAsBoolean() || availableTarget(view, false) != target) {
                    target = null;
                } else if (dx > slop && dx > 3 * dy) {
                    captured = true;
                    takeOwnership(view);
                    return true;
                }
                break;
            default:
                target = null;
                break;
        }
        return false;
    }

    public boolean touch(ViewGroup view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) return target != null || detail != null;
        if (detail != null) return detail.handle(event, false) || detail != null;
        if (!captured) {
            return intercept(view, event) || target != null;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_UP:
                Object initialTarget = target;
                captured = false;
                target = null;
                float dx = downX - event.getX();
                if (dx >= dp(48) && dx > 3 * Math.abs(event.getY() - downY)) {
                    finishBack(view, initialTarget);
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                target = null;
                break;
            case MotionEvent.ACTION_CANCEL:
                captured = false;
                target = null;
                break;
        }
        return true;
    }

    private static void takeOwnership(ViewGroup view) {
        if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void finishBack(ViewGroup view, Object page) {
        if (page == null || isDetailPage.getAsBoolean() || availableTarget(view, false) != page) return;
        INavigationLayout nav = owner.getParentLayout();
        if (nav.canRebuildFragmentViewsNow()) nav.onBackPressed();
    }

    private static boolean isVisible(View view) {
        return view.isAttachedToWindow() && view.isShown() && view.getWindowVisibility() == View.VISIBLE;
    }

    private final class DetailGesture implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private final ViewGroup view;
        private final Object page;
        private final INavigationLayout nav;
        private final int pointerId, width, touchSlop;
        private final int startX, startY;
        private final VelocityTracker velocity = VelocityTracker.obtain();
        private int direction;
        private int captureX;
        private float progress;
        private ViewTreeObserver observer;
        private Runnable pendingRelease;

        DetailGesture(ViewGroup view, MotionEvent down, Object page) {
            this.view = view;
            this.page = page;
            nav = owner.getParentLayout();
            pointerId = down.getPointerId(0);
            width = view.getWidth();
            touchSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
            startX = (int) down.getX();
            startY = (int) down.getY();
            velocity.addMovement(down);
            view.addOnAttachStateChangeListener(this);
        }

        private boolean stillOwned() {
            return detail == this && isVisible(view) && view.getWidth() == width
                    && owner.getParentLayout() == nav && isDetailPage.getAsBoolean()
                    && availableTarget(view, true) == page;
        }

        boolean handle(MotionEvent event, boolean intercepting) {
            int action = event.getActionMasked();
            boolean up = action == MotionEvent.ACTION_UP;
            if (pendingRelease != null) {
                if (!up) cancel();
                return true;
            }

            if ((action != MotionEvent.ACTION_MOVE && !up) || event.getPointerCount() != 1
                    || event.getPointerId(0) != pointerId || !stillOwned()) {
                boolean wasCaptured = captured;
                if (up || action == MotionEvent.ACTION_CANCEL) captured = false;
                cancel();
                return wasCaptured;
            }

            int x = (int) event.getX();
            int dx = x - startX;
            int dy = Math.abs((int) event.getY() - startY);
            int horizontal = Math.abs(dx);
            boolean horizontalDrag = horizontal / 3 > dy;
            velocity.addMovement(event);
            float velocityX = 0f, speedY = 0f;
            if (up) {
                velocity.computeCurrentVelocity(1000);
                velocityX = velocity.getXVelocity(pointerId);
                speedY = Math.abs(velocity.getYVelocity(pointerId));
            }

            boolean firstSample = direction == 0;
            if (firstSample) {
                if (event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()
                        || (dy > touchSlop && !horizontalDrag)) {
                    cancel();
                    return false;
                }
                int candidateDirection = (up ? velocityX : dx) > 0 ? 1 : -1;
                boolean accepts = up
                        ? candidateDirection * velocityX >= BACK_FLING
                            && candidateDirection * velocityX > speedY
                        : horizontalDrag && horizontal >= getPixelsInCM(0.4f, true);
                if (!accepts) {
                    if (up) cancel();
                    return false;
                }
                if (!owner.canBeginSlide() || !detailMotion.start(candidateDirection)) {
                    cancel();
                    return false;
                }
                if (detail != this) {
                    detailMotion.cancel();
                    return false;
                }
                direction = candidateDirection;
                captureX = x;
                captured = true;
                observer = view.getViewTreeObserver();
                observer.addOnPreDrawListener(this);
                takeOwnership(view);
            }

            if (!up && stillOwned()) {
                float frame = Math.max(0f, Math.min(1f, direction * (x - captureX) / (float) width));
                if (progress != frame) {
                    progress = frame;
                    detailMotion.move(frame);
                }
            }
            if (!stillOwned()) {
                if (up) captured = false;
                cancel();
            } else if (up) {
                float velocityTowardBack = direction * velocityX;
                boolean forwardFling = velocityTowardBack >= BACK_FLING && velocityTowardBack >= speedY;
                boolean commit = progress >= 1f / 3f || forwardFling;
                if (firstSample && intercepting) {
                    pendingRelease = () -> release(commit, velocityTowardBack);
                    if (!view.post(pendingRelease)) {
                        captured = false;
                        cancel();
                    }
                } else {
                    release(commit, velocityTowardBack);
                }
            }
            return true;
        }

        private void release(boolean commit, float velocityTowardBack) {
            if (detail != this) return;
            captured = false;
            if (stillOwned()) {
                clear();
                detailMotion.finish(commit, velocityTowardBack);
            } else {
                cancel();
            }
        }

        void cancel() {
            if (detail != this) return;
            clear();
            if (direction != 0) detailMotion.cancel();
        }

        private void clear() {
            detail = null;
            velocity.recycle();
            if (pendingRelease != null) {
                captured = false;
                view.removeCallbacks(pendingRelease);
            }
            if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
            view.removeOnAttachStateChangeListener(this);
        }

        @Override public boolean onPreDraw() {
            if (!stillOwned()) cancel();
            return true;
        }

        @Override public void onViewAttachedToWindow(View v) {}

        @Override public void onViewDetachedFromWindow(View v) {
            cancel();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(RecyclerView view, MotionEvent event) {
        return intercept(view, event);
    }

    @Override
    public void onTouchEvent(RecyclerView view, MotionEvent event) {
        touch(view, event);
    }

    @Override
    public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
        if (disallowIntercept) disallowIntercept();
    }
}
