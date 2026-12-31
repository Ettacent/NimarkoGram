/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.view.HapticFeedbackConstants;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;

import app.nimarkogram.messenger.utils.UiAnimationClock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class InfoCardStripView extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {

    private static final int DRAG_DISTANCE_DP = 28;
    private static final float COMMIT_FRACTION = 0.25f;
    private static final int FLING_DP_PER_S = 700;
    public static final long AUTO_SCROLL_MS = 15000;

    private final Theme.ResourcesProvider resourcesProvider;
    private final ArrayList<BaseInfoCard> pills = new ArrayList<>();
    private final ArrayList<BaseInfoCard> preparedCards = new ArrayList<>();
    private int currentIndex = 0;

    private final int touchSlop;
    private VelocityTracker velocityTracker;
    private boolean dragging;
    private boolean touchActive;
    private int gesturePointerId = MotionEvent.INVALID_POINTER_ID;
    private float downX, downY;
    private final int[] touchLocation = new int[2];
    private float dragProgress;
    private boolean dragUp;
    private int incomingIndex = -1;
    private ValueAnimator animator;
    private boolean settlingToNext;
    private float releaseVelocity;
    private boolean dragCrossedCard;
    private int pendingActiveCardId = -1;
    private final Runnable resumeCardData = () -> {
        BaseInfoCard card = current();
        if (card != null && isPresenting(card) && (card.hasPendingDataMotion() || card.isWarmResumePending())
                && getWindowVisibility() == VISIBLE && isShown()) {
            invalidate();
        }
    };
    private final ViewTreeObserver.OnPreDrawListener presentCardData = () -> {
        BaseInfoCard card = current();
        if (card != null) card.prepareDataFrame();
        return true;
    };
    private ViewTreeObserver pendingActiveCardObserver;
    private final ViewTreeObserver.OnPreDrawListener pendingActiveCardListener = this::resumePendingActiveCard;
    private int measuredCardWidthLimit;

    private boolean potentialTap;
    private boolean longPressFired;
    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!touchActive || !potentialTap || dragging || !isHostVisible(1f)) return;
            BaseInfoCard cur = current();
            if (cur == null || !containsDownPoint()) return;
            longPressFired = true;
            potentialTap = false;
            setCardsPressed(false);
            if (cur.onCardLongClicked()) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        }
    };

    private float visibilityFactor = 1f;
    private boolean hasPresentedCard;
    private final Runnable resumeActiveCard = () -> {
        if (isAttachedToWindow() && getWindowVisibility() == VISIBLE && hasWindowFocus()) {
            followSharedActiveCard();
        }
    };
    private boolean opaqueCards;
    private boolean inlineFolderStyle;
    private boolean cardsOnLeft;
    private final Path resumeFadeShape = new Path();
    private final Matrix resumeFadeTransform = new Matrix();
    private BlurredBackgroundDrawableViewFactory glassBackgroundFactory;
    public void setGlassBackgroundFactory(BlurredBackgroundDrawableViewFactory factory) {
        glassBackgroundFactory = factory;
        for (BaseInfoCard pill : pills) pill.setGlassBackgroundFactory(factory);
    }
    public void setInlineFolderStyle(boolean inline) {
        if (inlineFolderStyle == inline) return;
        inlineFolderStyle = inline;
        for (BaseInfoCard pill : pills) {
            pill.setInlineFolderStyle(inline);
        }
        requestLayout();
    }

    public InfoCardStripView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setChildrenDrawingOrderEnabled(true);
        cardsOnLeft = InfoCardsConfig.isOnLeft();
        setClipChildren(false);
        setClipToPadding(false);
    }

    public void setOpaqueCards(boolean v) {
        opaqueCards = v;
        for (BaseInfoCard p : pills) p.setOpaqueFlat(v);
    }

    public void getResumeFadeShape(View root, Path out) {
        out.rewind();
        if (inlineFolderStyle || !isShown() || getAlpha() <= 0f) return;
        for (BaseInfoCard pill : pills) {
            pill.appendResumeFadeShape(root, out, resumeFadeShape, resumeFadeTransform);
        }
    }

    public void rebuildIfChanged() {
        updateCardSide();
        if (!InfoCardsConfig.isEnabled()) {
            setPendingActiveCard(-1);
            if (!pills.isEmpty()) {
                for (BaseInfoCard pill : pills) pill.finishResizeAnimation();
                resetForWindowLifecycle();
                removeAllViews();
                pills.clear();
                currentIndex = 0;
                incomingIndex = -1;
                requestLayout();
            }
            disarmGlobalTicker();
            disarmRateTicker();
            return;
        }
        armGlobalTicker();
        if (InfoCardRegistry.prepareForDisplay() && hasActiveCryptoCard()) armRateTicker();
        else disarmRateTicker();
        if (pills.isEmpty()) { rebuild(); return; }
        if (!InfoCardRegistry.prepareForDisplay()) return;
        List<Integer> active = InfoCardsConfig.getActiveCards();
        if (active.size() == pills.size()) {
            boolean same = true;
            for (int i = 0; i < active.size(); i++) {
                BaseInfoCard pill = pills.get(i);
                if (pill.getCardId() != active.get(i) || !isCurrentDefinition(pill)) { same = false; break; }
            }
            if (same) {
                updateColors();
                return;
            }
        }
        rebuild();
    }

    private static boolean isCurrentDefinition(BaseInfoCard pill) {
        return !(pill instanceof app.nimarkogram.messenger.infocards.custom.UserMetricCard)
                || ((app.nimarkogram.messenger.infocards.custom.UserMetricCard) pill).isCurrentDefinition();
    }

    private void updateCardSide() {
        final boolean onLeft = InfoCardsConfig.isOnLeft();
        if (cardsOnLeft == onLeft) return;
        cardsOnLeft = onLeft;
        if (touchActive) {
            MotionEvent cancel = AndroidUtilities.emptyMotionEvent();
            try {
                onTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
        }
        final int gravity = Gravity.CENTER_VERTICAL | (onLeft ? Gravity.LEFT : Gravity.RIGHT);
        for (BaseInfoCard pill : pills) {
            pill.updateLayoutDirection();
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) pill.getLayoutParams();
            if (lp != null && lp.gravity != gravity) {
                lp.gravity = gravity;
                pill.setLayoutParams(lp);
            }
            pill.setPivotX(onLeft ? 0f : pill.getWidth());
        }
        requestLayout();
        invalidate();
    }
    public void rebuild() {
        if (!InfoCardRegistry.prepareForDisplay()) return;
        updateCardSide();
        for (BaseInfoCard pill : pills) {
            if (pill.isWarmResumePending()) pill.finishResizeAnimation();
        }
        cancelAnim();
        setTouchActive(false);
        preparedCards.clear();
        dragging = false;
        dragProgress = 0f;
        incomingIndex = -1;
        potentialTap = false;
        longPressFired = false;
        removeCallbacks(longPressRunnable);
        setCardsPressed(false);
        releaseTracker();
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        setPendingActiveCard(-1);
        Map<Integer, BaseInfoCard> reusable = new HashMap<>();
        for (BaseInfoCard pill : pills) {
            reusable.put(pill.getCardId(), pill);
        }
        ArrayList<BaseInfoCard> nextPills = new ArrayList<>();
        currentIndex = 0;
        List<Integer> active = InfoCardsConfig.getActiveCards();
        for (int id : active) {
            BaseInfoCard pill = reusable.remove(id);
            if (pill != null && !isCurrentDefinition(pill)) {
                removeView(pill);
                pill = null;
            }
            if (pill == null) {
                pill = InfoCardRegistry.create(id, getContext(), resourcesProvider);
            }
            if (pill != null) {
                pill.setOpaqueFlat(opaqueCards);
                pill.setGlassBackgroundFactory(glassBackgroundFactory);
                pill.setInlineFolderStyle(inlineFolderStyle);
                pill.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override
                    public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(host, info);
                        int index = pills.indexOf(host);
                        if (index >= 0) {
                            info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                                    0, 1, index, 1, false, index == currentIndex));
                        }
                        boolean canForward = pills.size() > 1 && neighbor(true) >= 0;
                        boolean canBack = pills.size() > 1 && neighbor(false) >= 0;
                        info.setScrollable(canForward || canBack);
                        if (canForward) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                        if (canBack) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                    }

                    @Override
                    public boolean performAccessibilityAction(View host, int action, Bundle args) {
                        if ((action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                                || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                                || action == AccessibilityNodeInfo.ACTION_CLICK
                                || action == AccessibilityNodeInfo.ACTION_LONG_CLICK)
                                && (host != current() || touchActive || !isHostVisible(.01f))) return false;
                        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                            return moveFromAccessibility(true);
                        }
                        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                            return moveFromAccessibility(false);
                        }
                        return super.performAccessibilityAction(host, action, args);
                    }
                });
                nextPills.add(pill);
                if (pill.getParent() == null) {
                    int g = Gravity.CENTER_VERTICAL | (InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT);
                    addView(pill, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT,
                            LayoutHelper.WRAP_CONTENT, g));
                }
            }
        }
        for (BaseInfoCard removed : reusable.values()) {
            removeView(removed);
        }
        pills.clear();
        pills.addAll(nextPills);
        for (BaseInfoCard pill : pills) {
            bringChildToFront(pill);
        }
        int target = sharedCardId();
        if (target >= 0) {
            for (int i = 0; i < pills.size(); i++) {
                if (pills.get(i).getCardId() == target) { currentIndex = i; break; }
            }
        }
        applyResting(false);
        requestLayout();
    }

    private static final int CARD_WIDTH_DP = 88;
    private static final int STANDALONE_CARD_WIDTH_DP = 80;
    private int commonCardWidth() {
        return Math.min(usableCardWidth(), AndroidUtilities.dp(inlineFolderStyle ? CARD_WIDTH_DP : STANDALONE_CARD_WIDTH_DP));
    }
    public boolean isLayoutSuppressed() {
        return dragging || animator != null;
    }

    boolean isPresenting(BaseInfoCard card) {
        return current() == card && visibilityFactor > 0f && !isLayoutSuppressed();
    }

    public boolean canAnimateCardResize() {
        return !isLayoutSuppressed() && visibilityFactor > 0.999f;
    }
    private int carouselWidth() {
        BaseInfoCard cur = current();
        if (cur == null) return 0;
        return commonCardWidth();
    }

    private int usableCardWidth() {
        if (measuredCardWidthLimit > 0) {
            return measuredCardWidthLimit;
        }
        int parentW = 0;
        if (getParent() instanceof View) parentW = ((View) getParent()).getWidth();
        if (parentW <= 0) parentW = getWidth();
        if (parentW <= 0) parentW = AndroidUtilities.displaySize.x;
        if (parentW <= 0) parentW = AndroidUtilities.dp(400);
        int leadingReserve = opaqueCards ? 0 : AndroidUtilities.dp(56);
        int usable = parentW - leadingReserve;
        int floor = AndroidUtilities.dp(48);
        return Math.max(1, Math.min(parentW, Math.max(Math.min(floor, parentW), usable)));
    }

    private int usableCardWidth(int widthMeasureSpec) {
        int mode = View.MeasureSpec.getMode(widthMeasureSpec);
        int available = View.MeasureSpec.getSize(widthMeasureSpec);
        if (mode == View.MeasureSpec.UNSPECIFIED || available <= 0) {
            return usableCardWidth();
        }
        if (mode == View.MeasureSpec.EXACTLY) {
            return available;
        }
        int floor = AndroidUtilities.dp(48);
        int leadingReserve = opaqueCards ? 0 : AndroidUtilities.dp(56);
        return Math.max(1, Math.min(available,
                Math.max(Math.min(floor, available), available - leadingReserve)));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        measuredCardWidthLimit = usableCardWidth(widthMeasureSpec);
        for (BaseInfoCard pill : pills) {
            pill.setFixedChipWidth(commonCardWidth());
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) {
            setMeasuredDimension(Math.min(MeasureSpec.getSize(widthMeasureSpec), carouselWidth()), getMeasuredHeight());
        }
    }

    private void applyResting() {
        applyResting(true);
    }

    private void applyResting(boolean notifySelected) {
        int usable = commonCardWidth();
        for (int i = 0; i < pills.size(); i++) {
            BaseInfoCard p = pills.get(i);
            p.setFixedChipWidth(usable);
            boolean cur = i == currentIndex;
            p.setImportantForAccessibility(cur ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            p.setVisibility(cur ? VISIBLE : GONE);
            p.setAlpha(cur ? 1f : 0f);
            p.setScaleX(cur ? 1f : 0.8f);
            p.setScaleY(cur ? 1f : 0.8f);
            p.setTranslationX(0);
            p.setTranslationY(0);
            p.setCardLayerType(View.LAYER_TYPE_NONE);
            p.applyDeferredCarouselData();
        }
        incomingIndex = -1;
        if (!isLayoutSuppressed()) preparedCards.clear();
        BaseInfoCard cur = current();
        if (notifySelected && cur != null) cur.onCardSelected();
    }

    private void resetForWindowLifecycle() {
        cancelAnim();
        setTouchActive(false);
        dragging = false;
        dragProgress = 0f;
        incomingIndex = -1;
        setPendingActiveCard(-1);
        potentialTap = false;
        longPressFired = false;
        removeCallbacks(longPressRunnable);
        setCardsPressed(false);
        releaseTracker();
        for (BaseInfoCard pill : pills) {
            if (!pill.isWarmResumePending()) pill.finishResizeAnimation();
        }
        if (dragCrossedCard) {
            dragCrossedCard = false;
            syncToActiveCard(false);
        } else {
            applyResting(false);
        }
        requestLayout();
        invalidate();
    }

    private BaseInfoCard current() {
        return (currentIndex >= 0 && currentIndex < pills.size()) ? pills.get(currentIndex) : null;
    }

    @Override
    protected int getChildDrawingOrder(int childCount, int drawingPosition) {
        if (incomingIndex >= 0 && incomingIndex < currentIndex && currentIndex < childCount) {
            if (drawingPosition == currentIndex) return incomingIndex;
            if (drawingPosition == incomingIndex) return currentIndex;
        }
        return drawingPosition;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (current() != null && isHostVisible(.01f)) hasPresentedCard = true;
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        super.dispatchDraw(canvas);
        canvas.restore();
    }

    public void syncToActiveCard() {
        if (hasPresentedCard) {
            followSharedActiveCard();
        } else {
            syncToActiveCard(true);
        }
    }

    private void syncToActiveCard(boolean notifySelected) {
        if (pills.isEmpty()) return;
        cancelAnim();
        setPendingActiveCard(-1);
        dragging = false;
        dragProgress = 0;
        incomingIndex = -1;
        int target = sharedCardId();
        if (target >= 0) {
            for (int i = 0; i < pills.size(); i++) {
                if (pills.get(i).getCardId() == target) { currentIndex = i; break; }
            }
        }
        BaseInfoCard cur = current();
        applyResting(false);
        if (notifySelected && cur != null) cur.updateDataInstantly();
    }

    private int neighbor(boolean up) {
        int n = pills.size();
        if (n < 2) return -1;
        boolean inf = InfoCardsConfig.isInfiniteScrolling();
        int idx = up ? currentIndex + 1 : currentIndex - 1;
        if (idx < 0) return inf ? n - 1 : -1;
        if (idx >= n) return inf ? 0 : -1;
        return idx;
    }

    private boolean moveFromAccessibility(boolean forward) {
        int next = neighbor(forward);
        if (next < 0 || next == currentIndex) return false;
        cancelAnimResume();
        BaseInfoCard old = current();
        if (old != null) old.onCardUnselected();
        currentIndex = next;
        dragProgress = 0;
        dragging = false;
        applyResting();
        BaseInfoCard selected = current();
        if (selected != null) {
            InfoCardsConfig.setLastActiveCardId(selected.getCardId());
            selected.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsActiveCardChanged);
        restartGlobalTicker();
        return true;
    }

    private float dragHeight() {
        return AndroidUtilities.dp(DRAG_DISTANCE_DP);
    }

    private boolean containsDownPoint() {
        getLocationOnScreen(touchLocation);
        float x = downX - touchLocation[0], y = downY - touchLocation[1];
        return x >= 0 && x < getWidth() && y >= 0 && y < getHeight();
    }

    private static float screenY(MotionEvent ev, int index) {
        if (index == 0) return ev.getRawY();
        return android.os.Build.VERSION.SDK_INT >= 29 ? ev.getRawY(index)
                : ev.getRawY() + (ev.getY(index) - ev.getY());
    }

    private static float screenX(MotionEvent ev, int index) {
        if (index == 0) return ev.getRawX();
        return android.os.Build.VERSION.SDK_INT >= 29 ? ev.getRawX(index)
                : ev.getRawX() + (ev.getX(index) - ev.getX());
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (pills.isEmpty()) return false;
        if (ev.getActionMasked() != MotionEvent.ACTION_DOWN && !touchActive) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                return true;
            case MotionEvent.ACTION_MOVE:
                int pointerIndex = ev.findPointerIndex(gesturePointerId);
                if (pointerIndex < 0) return dragging;
                float dy = screenY(ev, pointerIndex) - downY, dx = screenX(ev, pointerIndex) - downX;
                if (!dragging && pills.size() >= 2 && Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) {
                    beginDrag();
                    return true;
                }
                break;
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (pills.isEmpty()) return false;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            releaseTracker();
            gesturePointerId = ev.getPointerId(0);
        } else if (!touchActive) {
            return true;
        }
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
        org.telegram.ui.Components.ViewPagerFixed.addAdjacentGestureMovement(velocityTracker, ev);
        final int pointerIndex = ev.findPointerIndex(gesturePointerId);
        if (pointerIndex < 0) {
            action = MotionEvent.ACTION_CANCEL;
        } else if (action == MotionEvent.ACTION_POINTER_UP) {
            if (ev.getActionIndex() != pointerIndex) return true;
            action = MotionEvent.ACTION_UP;
        }
        if (action == MotionEvent.ACTION_UP && (ev.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
            action = MotionEvent.ACTION_CANCEL;
        }
        float h = dragHeight();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                setTouchActive(true);
                downY = screenY(ev, pointerIndex);
                downX = screenX(ev, pointerIndex);
                releaseVelocity = 0f;
                dragging = incomingIndex >= 0 || dragProgress > 0f;
                cancelAnimResume();
                if (!dragging) dragCrossedCard = false;
                if (dragging) {
                    setPendingActiveCard(-1);
                    if (incomingIndex < 0) {
                        float raw = dragProgress / (0.18f * Math.max(0.0001f, 1f - dragProgress));
                        downY += (dragUp ? 1f : -1f) * raw * h;
                    } else {
                        downY += (dragUp ? 1f : -1f) * dragProgress * h;
                    }
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                potentialTap = !dragging;
                longPressFired = false;
                setCardsPressed(potentialTap);
                removeCallbacks(longPressRunnable);
                if (potentialTap) postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (potentialTap) {
                    potentialTap = false;
                    removeCallbacks(longPressRunnable);
                    setCardsPressed(false);
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                if (longPressFired) break;
                if (!dragging) {
                    float dy = screenY(ev, pointerIndex) - downY, dx = screenX(ev, pointerIndex) - downX;
                    if (Math.abs(dy) > touchSlop || Math.abs(dx) > touchSlop) {
                        if (potentialTap) {
                            potentialTap = false;
                            removeCallbacks(longPressRunnable);
                            setCardsPressed(false);
                        }
                    }
                    if (pills.size() >= 2 && Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) {
                        beginDrag();
                    } else {
                        break;
                    }
                }
                float dy = screenY(ev, pointerIndex) - downY;
                boolean up = dy < 0;
                int nb = up == dragUp && incomingIndex >= 0 ? incomingIndex : neighbor(up);
                dragUp = up;
                int count = pills.size();
                int pages = (int) (Math.abs(dy) / h);
                if (!InfoCardsConfig.isInfiniteScrolling()) {
                    int availablePages = nb < 0 ? 0 : 1 + (dragUp ? count - 1 - nb : nb);
                    pages = Math.min(pages, availablePages);
                }
                if (pages > 0 && count > 1) {
                    BaseInfoCard previous = current();
                    if (previous != null) previous.onCardUnselected();
                    int step = (pages - 1) % count;
                    int next = (nb + (dragUp ? step : count - step)) % count;
                    ensureIncomingPrepared(next);
                    currentIndex = next;
                    downY += (dragUp ? -1f : 1f) * pages * h;
                    dy = screenY(ev, pointerIndex) - downY;
                    dragProgress = 0f;
                    applyResting(false);
                    dragCrossedCard = true;
                    nb = neighbor(dragUp);
                }
                ensureIncomingPrepared(nb);
                float prog;
                if (nb < 0) {
                    float raw = Math.abs(dy) / h;
                    prog = (float) (1.0 - 1.0 / (raw * 0.18f + 1.0));
                } else {
                    prog = Math.min(1f, Math.abs(dy) / h);
                }
                dragProgress = prog;
                applyDrag(nb, dragProgress, dragUp, h);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                final boolean released = action == MotionEvent.ACTION_UP;
                final float endY = released ? screenY(ev, pointerIndex) - downY : 0f;
                final boolean tapInsideSlop = released && Math.abs(endY) <= touchSlop
                        && Math.abs(screenX(ev, pointerIndex) - downX) <= touchSlop;
                final float vy;
                if (released && dragging) {
                    velocityTracker.computeCurrentVelocity(1000);
                    vy = velocityTracker.getYVelocity(gesturePointerId);
                } else {
                    vy = 0f;
                }
                releaseTracker();
                setTouchActive(false);
                removeCallbacks(longPressRunnable);
                if (tapInsideSlop && potentialTap && !dragging && !longPressFired && containsDownPoint()) {
                    BaseInfoCard cur = current();
                    setCardsPressed(false);
                    if (cur != null) cur.onCardClicked();
                    potentialTap = false;
                    return true;
                }
                potentialTap = false;
                setCardsPressed(false);
                if (!dragging) return true;
                int nb = incomingIndex;
                final boolean fling = Math.abs(vy) > AndroidUtilities.dp(FLING_DP_PER_S);
                final boolean flingMatches = fling && (vy < 0) == dragUp;
                final boolean flingReturns = fling && !flingMatches;
                releaseVelocity = (dragUp ? -vy : vy) / h;
                if (nb < 0) {
                    releaseVelocity *= 0.18f * (1f - dragProgress) * (1f - dragProgress);
                }
                final float releasedTravel = (dragUp ? -endY : endY) / h;
                boolean commit = released && nb >= 0 && releasedTravel > 0f
                        && !flingReturns && (releasedTravel > COMMIT_FRACTION || flingMatches);
                dragging = false;
                if (commit) animateCommit(nb, true);
                else animateSnapBack(nb, released);
                break;
            }
        }
        return true;
    }

    private void setCardsPressed(boolean pressed) {
        BaseInfoCard cur = current();
        if (cur != null) cur.setPressed(pressed);
    }

    private void beginDrag() {
        setPendingActiveCard(-1);
        dragging = true;
        potentialTap = false;
        removeCallbacks(longPressRunnable);
        setCardsPressed(false);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void ensureIncomingPrepared(int nb) {
        if (nb == incomingIndex) return;
        BaseInfoCard cur = current();
        if (cur != null && !preparedCards.contains(cur)) preparedCards.add(cur);
        if (incomingIndex >= 0 && incomingIndex < pills.size() && incomingIndex != currentIndex) {
            BaseInfoCard old = pills.get(incomingIndex);
            old.setVisibility(GONE);
            old.applyDeferredCarouselData();
        }
        incomingIndex = nb;
        if (nb >= 0 && nb < pills.size()) {
            BaseInfoCard in = pills.get(nb);
            if (!preparedCards.contains(in)) {
                try { in.updateDataInstantly(); } catch (Throwable ignore) {}
                preparedCards.add(in);
            }
            in.prepareCarouselValue();
            in.setVisibility(VISIBLE);
            int sw = getWidth(), sh = getHeight();
            if (sw > 0 && sh > 0) {
                int cap = commonCardWidth();
                in.setFixedChipWidth(cap);
                in.measure(
                        View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST));
                int mw = in.getMeasuredWidth(), mh = in.getMeasuredHeight();
                mw = Math.min(mw, cap);
                int top = Math.max(0, (sh - mh) / 2);
                if (InfoCardsConfig.isOnLeft()) {
                    in.layout(0, top, mw, top + mh);
                } else {
                    in.layout(sw - mw, top, sw, top + mh);
                }
            }
        }
    }

    private void applyDrag(int incomingIdx, float prog, boolean up, float h) {
        dragProgress = Math.max(0f, Math.min(1f, prog));
        if (inlineFolderStyle && carouselWidth() != getMeasuredWidth()) requestLayout();
        applyCarouselTransforms(incomingIdx, dragProgress, up, h);
    }
    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        for (BaseInfoCard pill : pills) {
            pill.setPivotX(InfoCardsConfig.isOnLeft() ? 0f : pill.getWidth());
        }
        if (incomingIndex >= 0 || dragProgress > 0f) {
            applyCarouselTransforms(incomingIndex, dragProgress, dragUp, dragHeight());
        }
    }
    private void applyCarouselTransforms(int incomingIdx, float progress, boolean up, float h) {
        BaseInfoCard cur = current();
        if (cur == null || getWidth() <= 0 || getHeight() <= 0 || cur.getHeight() <= 0) return;
        float p = Math.max(0f, Math.min(1f, progress));
        float dir = up ? -1f : 1f;
        float curCenter = cur.getTop() + cur.getHeight() / 2f;
        if (incomingIdx < 0 || incomingIdx >= pills.size() || incomingIdx == currentIndex) {
            float scale = Math.min(inlineFolderStyle ? 1f - 0.16f * p : 1f,
                    getWidth() / (float) Math.max(1, cur.getWidth()));
            scale = Math.min(scale, getHeight() / (float) cur.getHeight());
            float half = cur.getHeight() * scale / 2f;
            float room = Math.max(0f, up ? curCenter - half : getHeight() - curCenter - half);
            float travel = h * 1.35f * p;
            float offset = room > 0f ? room * travel / (room + travel) : 0f;
            setCarouselTransform(cur, scale, curCenter + dir * offset);
            cur.setAlpha(1f);
            return;
        }
        BaseInfoCard in = pills.get(incomingIdx);
        if (in.getHeight() <= 0) return;
        float outScale = inlineFolderStyle ? 1f - 0.10f * p : 1f;
        float inScale = inlineFolderStyle ? 0.90f + 0.10f * p : 1f;
        outScale = Math.min(outScale, getWidth() / (float) Math.max(1, cur.getWidth()));
        inScale = Math.min(inScale, getWidth() / (float) Math.max(1, in.getWidth()));
        float center = curCenter + (in.getTop() + in.getHeight() / 2f - curCenter) * p;
        float available = Math.max(0f, 2f * Math.min(center, getHeight() - center));
        outScale = Math.min(outScale, available / cur.getHeight());
        inScale = Math.min(inScale, available / in.getHeight());
        float outRoom = Math.max(0f, available - cur.getHeight() * outScale) / 2f;
        float inRoom = Math.max(0f, available - in.getHeight() * inScale) / 2f;
        float travel = h * 0.55f;
        setCarouselTransform(cur, outScale, center + dir * Math.min(outRoom, travel) * p);
        setCarouselTransform(in, inScale, center - dir * Math.min(inRoom, travel) * (1f - p));
        cur.setAlpha(1f - p);
        in.setAlpha(p);
    }
    private void setCarouselTransform(BaseInfoCard card, float scale, float centerY) {
        card.setPivotX(InfoCardsConfig.isOnLeft() ? 0f : card.getWidth());
        card.setPivotY(card.getHeight() / 2f);
        card.setScaleX(scale);
        card.setScaleY(scale);
        card.setTranslationX(0f);
        card.setTranslationY(centerY - card.getTop() - card.getHeight() / 2f);
    }
    private ValueAnimator createSettleAnimator(float target) {
        final float distance = Math.abs(target - dragProgress);
        final float velocity = Math.max(0f, (target >= dragProgress ? 1f : -1f) * releaseVelocity);
        releaseVelocity = 0f;
        long duration = distance == 0f ? 0 : Math.round(160 + 120 * distance);
        if (velocity > 0f) {
            duration = Math.min(duration, Math.max(160,
                    Math.round(2000f * distance / velocity)));
        }
        final float slope = distance > 0f
                ? Math.min(3f, velocity * duration / (1000f * distance)) : 0f;
        ValueAnimator result = ValueAnimator.ofFloat(dragProgress, target);
        result.setDuration(BaseInfoCard.dataMotionEnabled() ? duration : 0L);
        result.setInterpolator(t -> t * (slope + t * (3f - 2f * slope + t * (slope - 2f))));
        return result;
    }

    private void animateCommit(final int incomingIdx, boolean publish) {
        final BaseInfoCard cur = current();
        final BaseInfoCard in = pills.get(incomingIdx);
        final boolean up = dragUp;
        final float h = dragHeight();
        cancelAnim();
        settlingToNext = true;
        final boolean[] cancelled = {false};
        animator = createSettleAnimator(1f);
        animator.addUpdateListener(a -> applyDrag(incomingIdx, (float) a.getAnimatedValue(), up, h));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) { cancelled[0] = true; }
            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled[0]) return;
                animator = null;
                if (cur != null) cur.onCardUnselected();
                currentIndex = pills.indexOf(in);
                dragProgress = 0;
                dragCrossedCard = false;
                applyResting(false);
                if (reconcilePendingActiveCard()) {
                    return;
                }
                applyResting();
                if (publish) {
                    InfoCardsConfig.setLastActiveCardId(in.getCardId());
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsActiveCardChanged);
                }
            }
        });
        animator.start();
        UiAnimationClock.track(animator);
    }

    private void animateSnapBack(final int incomingIdx, boolean released) {
        final boolean up = dragUp;
        final float h = dragHeight();
        cancelAnim();
        settlingToNext = false;
        final boolean[] cancelled = {false};
        animator = createSettleAnimator(0f);
        animator.addUpdateListener(a -> applyDrag(incomingIdx, (float) a.getAnimatedValue(), up, h));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) { cancelled[0] = true; }
            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled[0]) return;
                animator = null;
                dragProgress = 0;
                boolean crossed = dragCrossedCard;
                dragCrossedCard = false;
                applyResting(false);
                if (!released) {
                    followSharedActiveCard();
                } else if (!reconcilePendingActiveCard()) {
                    applyResting();
                    if (current() != null && (crossed
                            || InfoCardsConfig.getLastActiveCardId() != current().getCardId())) {
                        InfoCardsConfig.setLastActiveCardId(current().getCardId());
                        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsActiveCardChanged);
                    }
                }
            }
        });
        animator.start();
        UiAnimationClock.track(animator);
    }

    private int sharedCardId() {
        int id = InfoCardsConfig.getLastActiveCardId();
        return id < 0 && !pills.isEmpty() ? pills.get(0).getCardId() : id;
    }

    private boolean reconcilePendingActiveCard() {
        if (pendingActiveCardId < 0) return false;
        int target = sharedCardId();
        BaseInfoCard cur = current();
        followSharedActiveCard();
        return cur == null || cur.getCardId() != target;
    }

    private void cancelAnim() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private void cancelAnimResume() {
        ValueAnimator a = animator;
        if (a != null) {
            float target = settlingToNext ? 1f : 0f;
            if (Math.abs(target - dragProgress) * dragHeight() * 1.35f <= 1f) {
                animator = null;
                dragging = false;
                a.end();
                return;
            }
            cancelAnim();
            dragging = true;
        }
    }

    private void releaseTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }
    private void setTouchActive(boolean active) {
        if (touchActive == active) return;
        touchActive = active;
        if (active) {
            activeTouchCount++;
            disarmGlobalTicker();
        } else {
            gesturePointerId = MotionEvent.INVALID_POINTER_ID;
            activeTouchCount--;
            if (activeTouchCount == 0) restartGlobalTicker();
        }
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(active);
    }

    public void setVisibilityFactor(float f) {
        float scale = AndroidUtilities.lerp(0.6f, 1.0f, f);
        setHostVisibility(f, scale, scale, f <= 0.01f ? GONE : VISIBLE);
    }
    public void setHostVisibility(float f, float scaleX, float scaleY, int visibility) {
        float previousFactor = visibilityFactor;
        visibilityFactor = f;
        final boolean hidden = visibility != VISIBLE || f <= 0f;
        if (hidden) {
            setTouchActive(false);
            releaseTracker();
            potentialTap = false;
            removeCallbacks(longPressRunnable);
            setCardsPressed(false);
        }
        if (hidden && (dragging || animator != null)) {
            cancelAnimResume();
            if (dragging && dragCrossedCard) {
                dragCrossedCard = false;
                syncToActiveCard(false);
            } else if (dragging) {
                dragging = false;
                dragProgress = 0;
                applyResting(false);
                setPendingActiveCard(sharedCardId());
            }
        }
        if (previousFactor > 0f && hidden) {
            BaseInfoCard cur = current();
            if (cur != null) cur.finishResizeAnimation();
        }
        setAlpha(f);
        setScaleX(scaleX);
        setScaleY(scaleY);
        setVisibility(visibility);
    }

    public float getVisibilityFactor() {
        return visibilityFactor;
    }

    public int getCardsCount() {
        return pills.size();
    }

    public void updateColors() {
        for (BaseInfoCard p : pills) {
            p.updateColors();
            p.applyColorMode();
        }
    }

    private static int tickerWindows;
    private boolean tickerWindow;

    private void setTickerWindow(boolean visible) {
        if (tickerWindow == visible) return;
        tickerWindow = visible;
        tickerWindows += visible ? 1 : -1;
        if (tickerWindows == 0) {
            globalTickerArmed = rateTickerArmed = false;
            AndroidUtilities.cancelRunOnUIThread(GLOBAL_AUTOSCROLL);
            AndroidUtilities.cancelRunOnUIThread(GLOBAL_RATE_REFRESH);
        } else if (visible && !pills.isEmpty() && InfoCardsConfig.isEnabled()) {
            armGlobalTicker();
            if (InfoCardRegistry.prepareForDisplay() && hasActiveCryptoCard()) armRateTicker();
        }
    }

    private static long autoDue, rateDue;
    private static boolean globalTickerArmed = false;
    private static int activeTouchCount;
    private static final Runnable GLOBAL_AUTOSCROLL = () -> {
        globalTickerArmed = false;
        autoDue = 0;
        if (tickerWindows == 0 || !InfoCardsConfig.isEnabled() || !InfoCardsConfig.isAutoScroll() || activeTouchCount > 0) return;
        if (!InfoCardRegistry.prepareForDisplay() || !app.nimarkogram.messenger.infocards.custom.UserCards.isLoaded()) {
            armGlobalTicker();
            return;
        }
        List<Integer> active = InfoCardsConfig.getActiveCards();
        if (active.size() >= 2) {
            int curId = InfoCardsConfig.getLastActiveCardId();
            int idx = Math.max(0, active.indexOf(curId));
            int next = active.get((idx + 1) % active.size());
            InfoCardsConfig.setLastActiveCardId(next);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsActiveCardChanged);
        }
        armGlobalTicker();
    };

    static void armGlobalTicker() {
        if (!InfoCardsConfig.isEnabled() || !InfoCardsConfig.isAutoScroll()) {
            disarmGlobalTicker();
            return;
        }
        if (tickerWindows == 0 || globalTickerArmed || activeTouchCount > 0) return;
        globalTickerArmed = true;
        long now = android.os.SystemClock.elapsedRealtime();
        if (autoDue == 0 || autoDue - now > AUTO_SCROLL_MS) autoDue = now + AUTO_SCROLL_MS;
        AndroidUtilities.runOnUIThread(GLOBAL_AUTOSCROLL, Math.max(16L, autoDue - now));
    }

    static void restartGlobalTicker() {
        disarmGlobalTicker();
        armGlobalTicker();
    }

    static void disarmGlobalTicker() {
        globalTickerArmed = false;
        autoDue = 0;
        AndroidUtilities.cancelRunOnUIThread(GLOBAL_AUTOSCROLL);
    }

    private static final long RATE_REFRESH_MS = 90000;
    private static boolean rateTickerArmed = false;
    private static final Runnable GLOBAL_RATE_REFRESH = () -> {
        rateTickerArmed = false;
        rateDue = 0;
        if (tickerWindows == 0 || !InfoCardsConfig.isEnabled()) return;
        if (InfoCardRegistry.prepareForDisplay() && hasActiveCryptoCard()) {
            InfoCardRates.fetch(false, null);
        }
        armRateTicker();
    };

    private static boolean hasActiveCryptoCard() {
        List<Integer> active = InfoCardsConfig.getActiveCards();
        return active.contains(InfoCardType.TON.id)
                || active.contains(InfoCardType.USD.id);
    }

    static void armRateTicker() {
        if (tickerWindows == 0 || rateTickerArmed || !InfoCardsConfig.isEnabled() || !hasActiveCryptoCard()) return;
        rateTickerArmed = true;
        long now = android.os.SystemClock.elapsedRealtime();
        if (rateDue == 0 || rateDue - now > RATE_REFRESH_MS) rateDue = now + RATE_REFRESH_MS;
        AndroidUtilities.runOnUIThread(GLOBAL_RATE_REFRESH, Math.max(16L, rateDue - now));
    }

    static void disarmRateTicker() {
        rateTickerArmed = false;
        rateDue = 0;
        AndroidUtilities.cancelRunOnUIThread(GLOBAL_RATE_REFRESH);
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateCardSide();
        for (BaseInfoCard pill : pills) {
            if (pill.isWarmResumePending()) pill.finishResizeAnimation();
        }


        for (BaseInfoCard pill : pills) {
            pill.updateLayoutDirection();
            InfoCardRegistry.CardInfo info = InfoCardRegistry.get(pill.getCardId());
            if (info != null) pill.setCardAccessibilityLabel(info.getName());
            try { pill.onUpdateData(false); } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        setTickerWindow(getWindowVisibility() == VISIBLE);
        getViewTreeObserver().addOnPreDrawListener(presentCardData);
        UiAnimationClock.setResumeCallback(resumeCardData, true);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.infoCardsLayoutChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.infoCardsSettingsChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.infoCardsColorModeChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.infoCardsActiveCardChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewTheme);
        rebuildIfChanged();
        if (hasPresentedCard) {
            removeCallbacks(resumeActiveCard);
            postOnAnimation(resumeActiveCard);
        } else {
            syncToActiveCard();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isAttachedToWindow() && !tickerWindow && tickerWindows == 0) {
            autoDue = 0;
        }
        setTickerWindow(isAttachedToWindow() && visibility == VISIBLE);
        removeCallbacks(resumeActiveCard);
        if (visibility == View.VISIBLE) {
            postOnAnimation(resumeActiveCard);
        } else {
            BaseInfoCard cur = current();
            if (hasPresentedCard && cur != null && isShown() && visibilityFactor > 0f) {
                cur.suspendForWarmResume();
            }
            resetForWindowLifecycle();
            if (cur != null && cur.isWarmResumePending()) {
                setPendingActiveCard(sharedCardId());
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        removeCallbacks(resumeActiveCard);
        if (hasFocus) postOnAnimation(resumeActiveCard);
    }
    @Override
    protected void onDetachedFromWindow() {
        UiAnimationClock.setResumeCallback(resumeCardData, false);
        for (BaseInfoCard pill : pills) pill.finishResizeAnimation();
        getViewTreeObserver().removeOnPreDrawListener(presentCardData);
        setTickerWindow(false);
        super.onDetachedFromWindow();
        removeCallbacks(resumeActiveCard);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.infoCardsLayoutChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.infoCardsSettingsChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.infoCardsColorModeChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.infoCardsActiveCardChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewTheme);
        resetForWindowLifecycle();
        potentialTap = false;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.infoCardsLayoutChanged) {
            rebuildIfChanged();
        } else if (id == NotificationCenter.infoCardsColorModeChanged
                || id == NotificationCenter.didSetNewTheme) {
            updateColors();
        } else if (id == NotificationCenter.infoCardsSettingsChanged) {
            boolean refreshAll = args == null || args.length == 0;
            for (BaseInfoCard p : pills) {
                boolean affected = refreshAll;
                if (!affected) {
                    for (Object arg : args) {
                        if (arg instanceof Number && ((Number) arg).intValue() == p.getCardId()) {
                            affected = true;
                            break;
                        }
                    }
                }
                if (affected) {
                    try { p.onUpdateData(false); } catch (Throwable ignore) {}
                }
            }
            if (InfoCardsConfig.isAutoScroll()) armGlobalTicker(); else disarmGlobalTicker();
        } else if (id == NotificationCenter.infoCardsActiveCardChanged) {
            followSharedActiveCard();
        }
    }
    private boolean isHostVisible(float minimumAlpha) {
        if (!isAttachedToWindow() || getWindowVisibility() != VISIBLE || !hasWindowFocus()
                || !isShown() || visibilityFactor < minimumAlpha) return false;
        for (View view = this; view != null;
                view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getAlpha() < minimumAlpha) return false;
        }
        return true;
    }
    private void setPendingActiveCard(int targetId) {
        pendingActiveCardId = targetId;
        if (targetId < 0) {
            if (pendingActiveCardObserver != null) {
                if (pendingActiveCardObserver.isAlive()) {
                    pendingActiveCardObserver.removeOnPreDrawListener(pendingActiveCardListener);
                }
                pendingActiveCardObserver = null;
            }
        } else if (pendingActiveCardObserver == null && isAttachedToWindow()) {
            pendingActiveCardObserver = getViewTreeObserver();
            pendingActiveCardObserver.addOnPreDrawListener(pendingActiveCardListener);
        }
    }
    private boolean resumePendingActiveCard() {
        BaseInfoCard cur = current();
        if (cur != null) cur.validateWarmResumeIdentity();
        if (pendingActiveCardId >= 0 && !touchActive && !dragging && animator == null && isHostVisible(1f)) {
            followSharedActiveCard();
        }
        return true;
    }
    private void followSharedActiveCard() {
        BaseInfoCard cur = current();
        if (cur != null) cur.validateWarmResumeIdentity();
        int targetId = sharedCardId();
        int next = -1;
        for (int i = 0; i < pills.size(); i++) {
            if (pills.get(i).getCardId() == targetId) { next = i; break; }
        }
        if (cur != null && cur.isWarmResumePending() && (next < 0 || cur.getCardId() == targetId)
                && !touchActive && !dragging && animator == null) {
            if (isHostVisible(1f)) cur.resumeWarmValue();
            if (cur.isWarmResumePending()) {
                setPendingActiveCard(next < 0 ? cur.getCardId() : targetId);
                return;
            }
        }
        if (next < 0) {
            setPendingActiveCard(-1);
        } else if (touchActive || dragging || animator != null) {
            setPendingActiveCard(targetId);
        } else if (cur != null && cur.getCardId() == targetId) {
            setPendingActiveCard(-1);
        } else if (!isHostVisible(1f)) {
            setPendingActiveCard(targetId);
        } else {
            setPendingActiveCard(-1);
            dragUp = true;
            ensureIncomingPrepared(next);
            dragProgress = 0f;
            animateCommit(next, false);
        }
    }
}
