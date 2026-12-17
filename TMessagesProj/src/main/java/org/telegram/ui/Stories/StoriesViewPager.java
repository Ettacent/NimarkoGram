/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Stories;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.TreeSet;

public class StoriesViewPager extends ViewPager {

    long daysDialogId;
    ArrayList<ArrayList<Integer>> days;

    int currentAccount;
    PagerAdapter pagerAdapter;
    ArrayList<Long> dialogs = new ArrayList<>();
    PeerStoriesView.Delegate delegate;

    boolean updateDelegate;
    boolean touchEnabled = true;
    int keyboardHeight;
    public int currentState;
    public boolean dissallowInterceptCalled;

    Runnable doOnNextIdle;
    PeerStoriesView.SharedResources resources;

    int selectedPosition;
    int toPosition;
    float progress;
    private boolean touchLocked;
    private int pagerPointerId = MotionEvent.INVALID_POINTER_ID;
    Runnable lockTouchRunnable = new Runnable() {
        @Override
        public void run() {
            touchLocked = false;
        }
    };

    StoryViewer storyViewer;
    private int selectedPositionInPage;
    private int updateVisibleItemPosition = -1;

    private final ArrayList<PeerStoriesView> cachedViews = new ArrayList<>();

    private final ArrayList<PeerStoriesView> ownedViews = new ArrayList<>();
    private final int ownerAccount, ownerGeneration;
    private final long ownerUserId;
    private boolean retired, destroyed;

    boolean isOwnerCurrent() {
        return storyViewer != null && !retired && isAccountOwner()
                && storyViewer.isPagerOwner(this, ownerGeneration, ownerAccount, ownerUserId);
    }

    boolean isAccountOwner() {
        return currentAccount == ownerAccount && ownerUserId == UserConfig.getInstance(ownerAccount).getClientUserId();
    }

    public void retire() {
        if (retired) return;
        retired = true;
        doOnNextIdle = null;
        AndroidUtilities.cancelRunOnUIThread(lockTouchRunnable);
        for (int i = 0; i < getChildCount(); i++) {
            final View child = getChildAt(i);
            if (child instanceof PageLayout) ((PageLayout) child).cancelPreload();
        }
        for (int i = 0; i < ownedViews.size(); i++) {
            ownedViews.get(i).retire();
        }
    }

    public void onDestroy() {
        if (destroyed) return;
        retire();
        destroyed = true;
        for (int i = 0; i < ownedViews.size(); i++) {
            ownedViews.get(i).onDestroy();
        }
        ownedViews.clear();
        cachedViews.clear();
    }
    public StoriesViewPager(int account, @NonNull Context context, StoryViewer storyViewer, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.currentAccount = account;
        ownerAccount = account;
        ownerGeneration = storyViewer.getViewerGeneration();
        ownerUserId = UserConfig.getInstance(account).getClientUserId();
        resources = new PeerStoriesView.SharedResources(context);
        this.storyViewer = storyViewer;
        setAdapter(pagerAdapter = new PagerAdapter() {
            @Override
            public int getCount() {
                if (days != null) {
                    return days.size();
                }
                return dialogs.size();
            }


            @Override
            public int getItemPosition(@NonNull Object object) {
                if (days == null) return POSITION_UNCHANGED;
                PageLayout page = (PageLayout) object;
                for (int i = 0; i < days.size(); i++) {
                    if (eq(page.day, days.get(i))) {
                        int position = storyViewer.reversed ? days.size() - 1 - i : i;
                        page.setTag(position);
                        return position;
                    }
                }
                return POSITION_NONE;
            }
            @NonNull
            @Override
            public Object instantiateItem(@NonNull ViewGroup container, int position) {
                PageLayout pageLayout = new PageLayout(context);
                if (!isOwnerCurrent()) {
                    pageLayout.setTag(position);
                    container.addView(pageLayout);
                    return pageLayout;
                }
                PeerStoriesView view;
                if (!cachedViews.isEmpty()) {
                    view = cachedViews.remove(0);
                    view.reset();
                } else {
                    view = new HwPeerStoriesView(context, storyViewer, resources, resourcesProvider) {
                        @Override
                        public boolean isSelectedPeer() {
                            if (!isOwnerCurrent() || getParent() == null) {
                                return false;
                            }
                            return ((Integer) ((View) getParent()).getTag()) == getCurrentItem();
                        }
                    };
                    view.setOwner(StoriesViewPager.this);
                    ownedViews.add(view);
                }
                pageLayout.peerStoryView = view;
                view.setAccount(currentAccount);
                view.setDelegate(delegate);
                view.setLongpressed(storyViewer.isLongpressed);
                pageLayout.setTag(position);
                if (days != null) {
                    pageLayout.day = days.get(storyViewer.reversed ? days.size() - 1 - position : position);
                    if (storyViewer.storiesList instanceof StoriesController.SearchStoriesList || storyViewer.storiesList instanceof StoriesController.StoryRepostsList) {
                        MessageObject msg = storyViewer.storiesList.findMessageObject(pageLayout.day.get(0));
                        pageLayout.dialogId = msg == null ? daysDialogId : msg.getDialogId();
                    } else {
                        pageLayout.dialogId = daysDialogId;
                    }
                } else {
                    pageLayout.day = null;
                    pageLayout.dialogId = dialogs.get(position);
                }
                pageLayout.addView(view);
                view.requestLayout();
                container.addView(pageLayout);
                return pageLayout;
            }

            @Override
            public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
                PageLayout child = (PageLayout) object;
                child.cancelPreload();
                container.removeView(child);
                PeerStoriesView peerStoriesView = child.peerStoryView;
                if (peerStoriesView == null) return;
                AndroidUtilities.removeFromParent(peerStoriesView);
                if (retired) peerStoriesView.onDestroy();
                else cachedViews.add(peerStoriesView);
            }

            @Override
            public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
                return view == object;
            }
        });
        setPageTransformer(false, (page, position) -> {
            if (!isOwnerCurrent()) return;
            PageLayout pageLayout = (PageLayout) page;
            if (Math.abs(position) >= 1f) {
                pageLayout.setVisible(false);
                pageLayout.schedulePreload();
                return;
            }
            if (!pageLayout.isVisible) {
                pageLayout.setVisible(true);
                if (days != null) {
                    pageLayout.peerStoryView.setDay(pageLayout.dialogId, pageLayout.day, -1);
                } else {
                    pageLayout.peerStoryView.setDialogId(pageLayout.dialogId, -1);
                }
            }
            pageLayout.peerStoryView.setOffset(position);
            page.setCameraDistance(page.getWidth() * 15);
            page.setPivotX(position < 0f ? page.getWidth() : 0f);
            page.setPivotY(page.getHeight() * 0.5f);
            page.setRotationY(90f * position);
        });
        setOffscreenPageLimit(0);

        addOnPageChangeListener(new OnPageChangeListener() {

            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                if (!isOwnerCurrent()) return;
                selectedPosition = position;
                toPosition = positionOffsetPixels > 0 ? selectedPosition + 1 : selectedPosition - 1;
                progress = positionOffset;

                final long me = UserConfig.getInstance(currentAccount).clientUserId;

                if (selectedPosition >= 0 && (days == null ? selectedPosition < dialogs.size() && dialogs.get(selectedPosition) == me : daysDialogId == me)) {
                    delegate.setHideEnterViewProgress(1f - progress);
                } else if (toPosition >= 0 && (days == null ? toPosition < dialogs.size() && dialogs.get(toPosition) == me : daysDialogId == me)) {
                    delegate.setHideEnterViewProgress(progress);
                } else {
                    delegate.setHideEnterViewProgress(0);
                }
            }

            @Override
            public void onPageSelected(int position) {
                if (!isOwnerCurrent()) return;
                final PeerStoriesView peerStoriesView = getCurrentPeerView();
                if (peerStoriesView == null) {
                    return;
                }
                delegate.onPeerSelected(peerStoriesView.getCurrentPeer(), peerStoriesView.getSelectedPosition());
                updateActiveStory();
                if (storyViewer.placeProvider != null) {
                    if (position < 3) {
                        storyViewer.placeProvider.loadNext(false);
                    } else if (position > pagerAdapter.getCount() - 4) {
                        storyViewer.placeProvider.loadNext(true);
                    }
                }
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                if (!isOwnerCurrent()) return;
                delegate.setAllowTouchesByViewPager(state != SCROLL_STATE_IDLE);
                if (doOnNextIdle != null && state == SCROLL_STATE_IDLE) {
                    doOnNextIdle.run();
                    doOnNextIdle = null;
                }
                currentState = state;
                onStateChanged();
            }
        });
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    private void updateActiveStory() {
        if (!isOwnerCurrent()) return;
        for (int i = 0; i < getChildCount(); i++) {
            PeerStoriesView peerStoriesView = ((PeerStoriesView) ((FrameLayout) getChildAt(i)).getChildAt(0));
            peerStoriesView.setActive((Integer) getChildAt(i).getTag() == getCurrentItem() && !peerStoriesView.editOpened);
        }
    }

    public void checkAllowScreenshots() {
        if (!isOwnerCurrent()) return;
        boolean allowScreenshots = true;
        for (int i = 0; i < getChildCount(); i++) {
            PageLayout layout = (PageLayout) getChildAt(i);
            if (layout.isVisible && !layout.peerStoryView.currentStory.allowScreenshots()) {
                allowScreenshots = false;
                break;
            }
        }
        storyViewer.allowScreenshots(allowScreenshots);
    }

    public void onStateChanged() {

    }

    public boolean canScroll(float dx) {
        if (selectedPosition == 0 && progress == 0 && dx < 0) {
            return false;
        }
        if (selectedPosition == getAdapter().getCount() - 1 && progress == 0 && dx > 0) {
            return false;
        }
        return true;
    }

    @Nullable
    public PeerStoriesView getCurrentPeerView() {
        if (!isOwnerCurrent()) return null;
        for (int i = 0; i < getChildCount(); i++) {
            if ((Integer) getChildAt(i).getTag() == getCurrentItem()) {
                return (PeerStoriesView) ((FrameLayout) getChildAt(i)).getChildAt(0);
            }
        }
        return null;
    }

    public void setPeerIds(ArrayList<Long> peerIds, int currentAccount, int position) {
        if (!isOwnerCurrent() || currentAccount != ownerAccount) return;
        this.dialogs = new ArrayList<>(peerIds);
        this.days = null;
        this.currentAccount = currentAccount;
        setAdapter(null);
        setAdapter(pagerAdapter);
        setCurrentItem(position);
        updateDelegate = true;
    }

    public void setDays(long dialogId, ArrayList<ArrayList<Integer>> days, int currentAccount) {
        if (!isOwnerCurrent() || currentAccount != ownerAccount) return;
        if (this.daysDialogId == dialogId && eqA(this.days, days) && this.currentAccount == currentAccount) {
            return;
        }
        final boolean appendOnly = this.daysDialogId == dialogId && this.currentAccount == currentAccount && isPrefix(this.days, days);
        this.daysDialogId = dialogId;
        this.days = copyDays(days);
        this.currentAccount = currentAccount;
        if (appendOnly && pagerAdapter != null) {
            pagerAdapter.notifyDataSetChanged();
            updateDelegate = true;
            return;
        }
        setAdapter(null);
        setAdapter(pagerAdapter);
        int position;
        for (position = 0; position < days.size(); ++position) {
            if (days.get(position).contains(storyViewer.dayStoryId)) {
                break;
            }
        }
        if (storyViewer.reversed) {
            position = days.size() - 1 - position;
        }
        setCurrentItem(position);
        updateDelegate = true;
    }

    private static boolean isPrefix(ArrayList<ArrayList<Integer>> a, ArrayList<ArrayList<Integer>> b) {
        if (a == null || b == null) return false;
        if (b.size() <= a.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!eq(a.get(i), b.get(i))) return false;
        }
        return true;
    }

    private static ArrayList<ArrayList<Integer>> copyDays(ArrayList<ArrayList<Integer>> source) {
        ArrayList<ArrayList<Integer>> copy = new ArrayList<>(source.size());
        for (ArrayList<Integer> day : source) {
            copy.add(new ArrayList<>(day));
        }
        return copy;
    }

    private static boolean eqA(ArrayList<ArrayList<Integer>> a, ArrayList<ArrayList<Integer>> b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); ++i) {
            if (!eq(a.get(i), b.get(i)))
                return false;
        }
        return true;
    }
    public static boolean eq(ArrayList<Integer> a, ArrayList<Integer> b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); ++i) {
            if (a.get(i).intValue() != b.get(i).intValue())
                return false;
        }
        return true;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (!isOwnerCurrent()) return;
        if (updateDelegate) {
            updateDelegate = false;
            final PeerStoriesView peerStoriesView = getCurrentPeerView();
            if (peerStoriesView != null) {
                delegate.onPeerSelected(peerStoriesView.getCurrentPeer(), peerStoriesView.getSelectedPosition());
            }
        }
        checkPageVisibility();
        updateActiveStory();
    }

    public void checkPageVisibility() {
        if (!isOwnerCurrent()) return;
        if (updateVisibleItemPosition >= 0) {
            for (int i = 0; i < getChildCount(); i++) {
                if ((Integer) getChildAt(i).getTag() == getCurrentItem() && getCurrentItem() == updateVisibleItemPosition) {
                    PageLayout pageLayout = ((PageLayout) getChildAt(i));
                    if (!pageLayout.isVisible) {
                        updateVisibleItemPosition = -1;
                        pageLayout.setVisible(true);
                        if (days != null) {
                            pageLayout.peerStoryView.setDay(pageLayout.dialogId, pageLayout.day, selectedPositionInPage);
                        } else {
                            pageLayout.peerStoryView.setDialogId(pageLayout.dialogId, selectedPositionInPage);
                        }
                    }
                }
            }
        }
    }

    public void setDelegate(PeerStoriesView.Delegate delegate) {
        this.delegate = delegate;
    }

    public boolean useSurfaceInViewPagerWorkAround() {
        return storyViewer.USE_SURFACE_VIEW && Build.VERSION.SDK_INT < 33;
    }

    public boolean switchToNext(boolean forward) {
        if (!isOwnerCurrent()) return false;
        if (forward && getCurrentItem() < (days != null ? days : dialogs).size() - 1) {
            setCurrentItem(getCurrentItem() + 1, !useSurfaceInViewPagerWorkAround());
            return true;
        }
        if (!forward && getCurrentItem() > 0) {
            setCurrentItem(getCurrentItem() - 1, !useSurfaceInViewPagerWorkAround());
            return true;
        }
        return false;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!isOwnerCurrent() || !touchEnabled || touchLocked) {
            return false;
        }
        return trackPagerPointer(ev, true) && super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!isOwnerCurrent()) return false;
        if (!touchEnabled || touchLocked) {
            if (touchLocked && (ev.getAction() == MotionEvent.ACTION_DOWN || ev.getAction() == MotionEvent.ACTION_MOVE)) {
                return true;
            }
            return false;
        }
        return trackPagerPointer(ev, false) && super.onTouchEvent(ev);
    }

    private boolean trackPagerPointer(MotionEvent ev, boolean intercept) {
        final int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pagerPointerId = ev.getPointerId(0);
        } else if (action == MotionEvent.ACTION_CANCEL) {
            pagerPointerId = MotionEvent.INVALID_POINTER_ID;
        } else if (pagerPointerId == MotionEvent.INVALID_POINTER_ID || ev.findPointerIndex(pagerPointerId) < 0) {
            cancelPagerTouch();
            return false;
        } else if (action == MotionEvent.ACTION_UP) {
            pagerPointerId = MotionEvent.INVALID_POINTER_ID;
        } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            final int index = ev.getActionIndex();
            if (ev.getPointerCount() < 2 || index >= ev.getPointerCount()) {
                cancelPagerTouch();
                return false;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (!intercept) pagerPointerId = ev.getPointerId(index);
            } else if (ev.getPointerId(index) == pagerPointerId) {
                pagerPointerId = ev.getPointerId(index == 0 ? 1 : 0);
            }
        }
        return true;
    }

    private void cancelPagerTouch() {
        if (pagerPointerId == MotionEvent.INVALID_POINTER_ID) return;
        pagerPointerId = MotionEvent.INVALID_POINTER_ID;
        final long now = SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try {
            super.onTouchEvent(cancel);
            super.onInterceptTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
    }

    public void enableTouch(boolean enable) {
        touchEnabled = enable;
        if (!enable) cancelPagerTouch();
    }

    public void setPaused(boolean paused) {
        for (int i = 0; i < getChildCount(); i++) {
            ((PeerStoriesView) ((FrameLayout) getChildAt(i)).getChildAt(0)).setPaused(paused);
        }
    }

    public long getCurrentDialogId() {
        if (days != null) {
            return daysDialogId;
        }
        if (getCurrentItem() < dialogs.size()) {
            return dialogs.get(getCurrentItem());
        }
        return 0L;
    }

    public void onNextIdle(Runnable runnable) {
        if (!isOwnerCurrent()) return;
        this.doOnNextIdle = runnable;
    }

    public void setKeyboardHeight(int realKeyboardHeight) {
        if (keyboardHeight != realKeyboardHeight) {
            keyboardHeight = realKeyboardHeight;
            final View view = getCurrentPeerView();
            if (view != null) {
                view.requestLayout();
            }
        }
    }

    float lastProgressToDismiss;

    public void setHorizontalProgressToDismiss(float position) {
        if (Math.abs(position) > 1 || lastProgressToDismiss == position) {
            return;
        }
        lastProgressToDismiss = position;
        setCameraDistance(getWidth() * 15);
        setPivotX(position < 0f ? getWidth() : 0f);
        setPivotY(getHeight() * 0.5f);
        setRotationY(90f * position);
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
        if (disallowIntercept) {
            dissallowInterceptCalled = true;
        }
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
    }

    public void lockTouchEvent(long duration) {
        touchLocked = true;
        cancelPagerTouch();
        AndroidUtilities.cancelRunOnUIThread(lockTouchRunnable);
        AndroidUtilities.runOnUIThread(lockTouchRunnable, duration);
    }

    public ArrayList<Long> getDialogIds() {
        return dialogs;
    }

    private class PageLayout extends FrameLayout {

        public PeerStoriesView peerStoryView;

        long dialogId;
        ArrayList<Integer> day;

        boolean isVisible;
        private Runnable preloadRunnable;
        private long preloadedDialogId = Long.MIN_VALUE;
        private ArrayList<Integer> preloadedDay;

        public PageLayout(@NonNull Context context) {
            super(context);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            if (!isVisible) {
                return;
            }
            super.dispatchDraw(canvas);
        }

        public void setVisible(boolean visible) {
            if (!isOwnerCurrent()) return;
            if (visible) {
                cancelPreload();
            }
            if (isVisible != visible) {
                isVisible = visible;
                invalidate();
                peerStoryView.setIsVisible(visible);

                checkAllowScreenshots();
            }
        }

        void schedulePreload() {
            if (!isOwnerCurrent() || preloadRunnable != null || isVisible || peerStoryView == null
                    || (preloadedDialogId == dialogId && preloadedDay == day)) {
                return;
            }
            final long expectedDialogId = dialogId;
            final ArrayList<Integer> expectedDay = day;
            AndroidUtilities.runOnUIThread(preloadRunnable = () -> {
                preloadRunnable = null;
                if (!isOwnerCurrent() || isVisible || getParent() == null || peerStoryView == null
                        || dialogId != expectedDialogId || day != expectedDay) {
                    return;
                }
                if (expectedDay != null) {
                    peerStoryView.day = expectedDay;
                }
                preloadedDialogId = expectedDialogId;
                preloadedDay = expectedDay;
                peerStoryView.preloadMainImage(expectedDialogId);
            }, 16);
        }

        void cancelPreload() {
            if (preloadRunnable != null) {
                AndroidUtilities.cancelRunOnUIThread(preloadRunnable);
                preloadRunnable = null;
            }
        }
    }

    public void setCurrentDate(long day, int storyId) {
        if (!isOwnerCurrent()) return;
        for (int i = 0; i < days.size(); i++) {
            long currentDay = StoriesController.StoriesList.day(storyViewer.storiesList.findMessageObject(days.get(i).get(0)));
            if (day == currentDay) {
                int position = i;
                int positionInPage = 0;
                if (storyViewer.reversed) {
                    position = days.size() - 1 - position;
                }
                for (int j = 0; j < days.get(i).size(); j++) {
                    if (days.get(i).get(j) == storyId) {
                        positionInPage = j;
                        break;
                    }
                }
                if (getCurrentPeerView() == null || getCurrentItem() != position) {
                    setCurrentItem(position, false);
                    PeerStoriesView peerView = getCurrentPeerView();
                    if (peerView != null) {
                        PageLayout pageLayout = (PageLayout) peerView.getParent();
                        pageLayout.setVisible(true);
                        if (days != null) {
                            pageLayout.peerStoryView.setDay(pageLayout.dialogId, pageLayout.day, positionInPage);
                        } else {
                            pageLayout.peerStoryView.setDialogId(pageLayout.dialogId, positionInPage);
                        }
                    }
                } else {
                    getCurrentPeerView().selectPosition(positionInPage);
                }
                break;
            }
        }
    }
}
