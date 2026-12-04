/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;

import androidx.recyclerview.widget.RecyclerView;

import app.nimarkogram.messenger.feed.ChannelFeedActivity;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ViewPagerFixed;

final class NewsModeGesture implements ViewPagerFixed.AdjacentGesture {
    private final MainTabsActivity host;
    private final ViewPagerFixed pager;
    private final int maxFling, touchSlop;
    private final ViewPagerFixed.ReleaseDistance releaseDistance;
    private final Rect rect = new Rect();
    private final int[] sourceLocation = new int[2];
    private BaseFragment from;
    private NewsModeMotion motion;
    private MotionEvent down;
    private VelocityTracker velocity;
    private int pointer = -1;
    private float start, originX;
    private boolean captured, regrabbed, touchedNews, block;

    NewsModeGesture(MainTabsActivity host, ViewPagerFixed pager, ViewConfiguration config) {
        this.host = host;
        this.pager = pager;
        maxFling = config.getScaledMaximumFlingVelocity();
        touchSlop = config.getScaledTouchSlop();
        releaseDistance = new ViewPagerFixed.ReleaseDistance(touchSlop);
    }

    @Override public boolean limitToOnePage(MotionEvent down) {
        NewsModeMotion settling = host.settlingNewsMotion();
        BaseFragment page = settling != null ? settling.personal : host.boundNewsSource();
        if (!(page instanceof ChannelFeedActivity)) return false;
        View feed = page.getFragmentView();
        if (feed == null || !feed.isShown() || feed.getAlpha() <= 0f || !feed.getLocalVisibleRect(rect)) return false;
        feed.getLocationOnScreen(sourceLocation);
        return rect.contains((int) Math.floor(down.getRawX() - sourceLocation[0]),
                (int) Math.floor(down.getRawY() - sourceLocation[1]));
    }

    boolean hasActiveTouch() { return down != null || captured || block; }

    @Override public boolean intercept(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                reset();
                NewsModeMotion settling = host.settlingNewsMotion();
                if (settling != null) settling.finishIfNearTargetForTouch();
                if (host.blocksNewsToolbarTouch(e)) return block = true;
                from = host.newsGestureSource(e, rect);
                if (from == null) return false;
                down = MotionEvent.obtainNoHistory(e);
                pointer = e.getPointerId(0);
                originX = e.getX();
                velocity = VelocityTracker.obtain();
                ViewPagerFixed.addAdjacentGestureMovement(velocity, e);
                motion = host.settlingNewsMotion();
                if (motion != null) {
                    regrabbed = true;
                    touchedNews = motion.newsAt(down.getRawX());
                    motion.observeTouch();
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!captured && down != null) {
                    ViewPagerFixed.addAdjacentGestureMovement(velocity, e);
                    float dx = e.getX() - down.getX(), dy = e.getY() - down.getY();
                    if (Math.abs(dy) >= touchSlop && Math.abs(dy) >= Math.abs(dx)) {
                        yieldToChild();
                        return false;
                    }
                    if (regrabbed && host.settlingNewsMotion() != motion) {
                        motion = null;
                        regrabbed = false;
                        from = host.newsGestureSource(down, rect);
                        if (from == null) { reset(); return false; }
                    }
                    if (regrabbed && Math.abs(dx) >= touchSlop && Math.abs(dx) > Math.abs(dy)) {
                        captured = true;
                        takeOverMotion();
                        pager.discardUnclaimedDrag();
                        originX = down.getX();
                        disallowParent();
                        move(e, 0);
                    } else if (!regrabbed && Math.abs(dx) >= AndroidUtilities.getPixelsInCM(.3f, true)
                            && Math.abs(dx) > Math.abs(dy)) {
                        begin(e, dx < 0);
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
                if (!captured && down != null) {
                    ViewPagerFixed.addAdjacentGestureMovement(velocity, e);
                    velocity.computeCurrentVelocity(1000, maxFling);
                    float vx = velocity.getXVelocity(pointer), vy = velocity.getYVelocity(pointer);
                    if (regrabbed) {
                        final float dx = e.getX() - down.getX(), dy = e.getY() - down.getY();
                        if (host.settlingNewsMotion() != motion) {
                            motion = null;
                            regrabbed = false;
                            from = host.newsGestureSource(down, rect);
                            if (from != null && Math.abs(dx) >= AndroidUtilities.getPixelsInCM(.3f, true)
                                    && Math.abs(dx) > Math.abs(dy) && begin(e, dx < 0)) {
                                finishRelease(e, 0, vx, vy);
                            }
                        } else if (Math.abs(dx) >= touchSlop
                                && Math.abs(dx) > Math.abs(dy)) {
                            takeOverMotion();
                            finishRelease(e, 0, vx, vy);
                        }
                        reset();
                        return true;
                    } else {
                        float dx = e.getX() - down.getX(), dy = e.getY() - down.getY();
                        boolean fast = Math.abs(vx) >= 3000 && Math.abs(vx) > Math.abs(vy) && (vx < 0) == (dx < 0);
                        boolean far = Math.abs(dx) >= Math.max(touchSlop, pager.getWidth() / 3f);
                        if (Math.abs(dx) > Math.abs(dy) && (fast || far) && begin(e, dx < 0)) finishRelease(e, 0, vx, vy);
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                if (!captured) yieldToChild();
                break;
        }
        return captured || block;
    }

    private boolean begin(MotionEvent e, boolean left) {
        if (from == null || down == null || e.getPointerCount() != 1) return false;
        int direction = left ? 1 : -1;
        if (!host.canDragNewsSource(from, down, left != LocaleController.isRTL, direction)
                || scrollableAt(from.getFragmentView(), down.getRawX(), down.getRawY(), direction)) {
            reset();
            return false;
        }
        captured = true;
        motion = host.startNewsModeMotion(from);
        if (motion == null) {
            reset();
            return false;
        }
        takeOverMotion();
        pager.discardUnclaimedDrag();
        float dx = e.getX() - down.getX();
        originX = down.getX() + Math.copySign(Math.min(Math.abs(dx), AndroidUtilities.getPixelsInCM(.3f, true)), dx);
        disallowParent();
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) move(e, 0);
        return true;
    }

    private float fromStart(float position) {
        return (from instanceof NewsActivity ? 1f - position : position) * motion.width();
    }

    private void takeOverMotion() {
        start = motion.takeOver();
        releaseDistance.reset(fromStart(start));
    }

    private void dragTo(float position) {
        NewsModeMotion held = motion;
        held.dragTo(position);
        if (held == motion) releaseDistance.move(fromStart(held.position));
    }

    private void disallowParent() {
        if (pager.getParent() != null) pager.getParent().requestDisallowInterceptTouchEvent(true);
    }

    private boolean scrollableAt(View view, float x, float y, int direction) {
        if (view == null || view.getVisibility() != View.VISIBLE || !view.getGlobalVisibleRect(rect)
                || !rect.contains((int) x, (int) y)) return false;
        if ((view instanceof HorizontalScrollView || view instanceof RecyclerView) && view.canScrollHorizontally(direction)) return true;
        if (view instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                if (scrollableAt(group.getChildAt(i), x, y, direction)) return true;
            }
        }
        return false;
    }

    @Override public boolean acceptsPagerEdge(int position, boolean forward, MotionEvent e) {
        return host.canEnterSourceFromDock(position, forward, e);
    }

    @Override public boolean enterFromPager(MotionEvent e, float overflowX, VelocityTracker history) {
        reset();
        BaseFragment source = host.boundNewsSource();
        boolean left = overflowX < 0;
        if (!host.canDragNewsSource(source, e, left != LocaleController.isRTL, left ? 1 : -1)
                || scrollableAt(source.getFragmentView(), e.getRawX(), e.getRawY(), left ? 1 : -1)) return false;
        captured = true;
        motion = host.startNewsModeMotion(source);
        if (motion == null) { reset(); return false; }
        from = source;
        down = MotionEvent.obtainNoHistory(e);
        pointer = e.getPointerId(0);
        velocity = history != null ? history : VelocityTracker.obtain();
        if (history == null) ViewPagerFixed.addAdjacentGestureMovement(velocity, e);
        originX = e.getX() - overflowX;
        takeOverMotion();
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            velocity.computeCurrentVelocity(1000, maxFling);
            finishRelease(e, 0, velocity.getXVelocity(pointer), velocity.getYVelocity(pointer));
        } else {
            dragTo(start + (LocaleController.isRTL ? overflowX : -overflowX) / motion.width());
        }
        return true;
    }

    private void move(MotionEvent e, int index) {
        float dx = e.getX(index) - originX;
        float width = motion.width();
        float position = start + (LocaleController.isRTL ? dx : -dx) / width;
        float edge = Math.max(0f, Math.min(1f, position));
        dragTo(edge);
        if (position == edge || e.getActionMasked() != MotionEvent.ACTION_MOVE) return;
        float overflow = (position - edge) * width * (LocaleController.isRTL ? 1f : -1f);
        if (pager.isSinglePageStroke()) {
            originX += overflow;
            return;
        }
        boolean newsEdge = edge == 1f;
        if (!host.canLeaveSourceForDock(motion, newsEdge, overflow < 0, e)) return;
        BaseFragment endpoint = newsEdge ? motion.news : motion.personal;
        motion.finishAt(newsEdge);
        motion = null;
        if (host.getCurrentVisibleFragment() == endpoint && pager.beginDragPastChild(e, overflow, velocity)) {
            velocity = null;
            reset();
        } else if (host.getCurrentVisibleFragment() == endpoint) {
            from = endpoint;
            down.recycle();
            down = MotionEvent.obtainNoHistory(e);
            originX = e.getX();
            captured = regrabbed = false;
        }
    }

    @Override public boolean touch(MotionEvent e) {
        if (!captured) {
            if (block) return true;
            int action = e.getActionMasked();
            if (down != null && action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_CANCEL) {
                return intercept(e) || regrabbed;
            }
            return regrabbed;
        }
        if (motion == null) return true;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            cancel();
            return true;
        }
        int index = e.findPointerIndex(pointer);
        if (index < 0 || action == MotionEvent.ACTION_DOWN) return true;
        ViewPagerFixed.addAdjacentGestureMovement(velocity, e);
        if (action == MotionEvent.ACTION_MOVE) move(e, index);
        if (action == MotionEvent.ACTION_UP) {
            velocity.computeCurrentVelocity(1000, maxFling);
            finishRelease(e, index, velocity.getXVelocity(pointer), velocity.getYVelocity(pointer));
        }
        return true;
    }

    private void finishRelease(MotionEvent event, int index, float vx, float vy) {
        boolean onNews = from instanceof NewsActivity;
        boolean rtl = LocaleController.isRTL;
        float width = motion.width();
        float dx = event.getX(index) - originX;
        float projected = start + (rtl ? dx : -dx) / width;
        float distance = releaseDistance.atUp(fromStart(motion.position), fromStart(projected),
                event.getX(index) - down.getX(), event.getY(index) - down.getY(), width);
        float decision = onNews ? 1f - distance / width : distance / width;
        float sign = onNews != rtl ? 1f : -1f;
        vx = sign * releaseDistance.alignedVelocity(sign * vx);
        boolean wantNews = chooseEndpoint(decision, onNews, regrabbed, touchedNews, vx, vy, rtl);
        if (!pager.isSinglePageStroke() && continueTerminalStroke(event, index, projected, width, rtl)) return;
        motion.release(wantNews, vx);
        motion = null;
    }

    private boolean continueTerminalStroke(MotionEvent event, int index, float projected, float width, boolean rtl) {
        final boolean newsEdge = projected > 1f;
        final float edge = newsEdge ? 1f : 0f;
        final float overflow = (projected - edge) * width * (rtl ? 1f : -1f);
        if ((projected >= 0f && projected <= 1f) || Math.abs(overflow) < width / 3f
                || Math.abs(event.getY(index) - down.getY()) > Math.abs(event.getX(index) - down.getX())
                || Math.abs(edge - motion.position) * width > touchSlop * 2
                || !host.canLeaveSourceForDock(motion, newsEdge, overflow < 0f, event)) return false;
        motion.finishAt(newsEdge);
        motion = null;
        if (pager.beginDragPastChild(event, overflow, velocity)) velocity = null;
        return true;
    }

    static boolean chooseEndpoint(float position, boolean onNews, boolean regrabbed, boolean touchedNews,
                                  float vx, float vy, boolean rtl) {
        boolean velocityTowardNews = (vx < 0) != rtl;
        if (regrabbed) {
            if (Math.abs(vx) > 1500 && Math.abs(vx) >= Math.abs(vy)) return velocityTowardNews;
            return position == .5f ? !touchedNews : position > .5f;
        }
        float distance = Math.abs(position - (onNews ? 1f : 0f));
        boolean fling = Math.abs(vx) >= 3500 && Math.abs(vx) >= Math.abs(vy);
        boolean inward = velocityTowardNews != onNews;
        boolean advance = fling ? inward : distance >= 1f / 3f;
        return advance != onNews;
    }

    private void cancel() {
        NewsModeMotion held = motion;
        motion = null;
        if (held != null) {
            if (captured) held.release(from instanceof NewsActivity, 0f);
            else if (regrabbed) held.releaseObservedTouch();
        }
    }

    private void yieldToChild() {
        NewsModeMotion held = motion;
        motion = null;
        reset();
        if (held != null) held.releaseObservedTouch();
    }

    void yieldToOverlay(NewsModeMotion held) {
        if (motion != held) return;
        motion = null;
        reset();
        pager.discardUnclaimedDrag();
    }

    @Override public void childClaimed() {
        if (!captured && !block) yieldToChild();
    }

    @Override public void reset() {
        cancel();
        from = null;
        if (down != null) { down.recycle(); down = null; }
        if (velocity != null) { velocity.recycle(); velocity = null; }
        pointer = -1;
        captured = regrabbed = block = false;
    }
}
