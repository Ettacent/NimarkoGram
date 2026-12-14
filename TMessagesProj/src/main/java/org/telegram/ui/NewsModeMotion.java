/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import app.nimarkogram.messenger.feed.ChannelFeedActivity;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.NewsSourceToolbar;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FilterTabsView;

final class NewsModeMotion implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private static final TimeInterpolator FOLDER_RELEASE = t -> {
        float u = t - 1f;
        return u * u * u * u * u + 1f;
    };

    final BaseFragment personal, news;
    final FrameLayout frame;
    private final MainTabsActivity owner;
    private final View feedView, newsView;
    private final MainTabsActivity.TabFragmentDelegate fixedPage, otherPage;
    private final View fixedToolbar;
    private View peerToolbar;
    private float peerToolbarX;
    private final RectF feedBarBounds = new RectF(), newsBarBounds = new RectF(), mixBounds = new RectF();
    private final Paint attenuate = new Paint(), add = new Paint();
    private final int[] toolbarLocation = new int[2], frameLocation = new int[2];
    private final int feedAccessibility, newsAccessibility;
    private final float feedX, newsX, toolbarX;
    private final boolean fromNews;
    private ValueAnimator clock;
    private boolean pending, targetNews, closed, gestureSettle;
    private long duration;
    private boolean decidingTouch;
    boolean dragging;
    float position;

    NewsModeMotion(MainTabsActivity owner, BaseFragment active, BaseFragment other, FrameLayout frame) {
        this.owner = owner;
        this.frame = frame;
        fromNews = active instanceof NewsActivity;
        personal = fromNews ? other : active;
        news = fromNews ? active : other;
        feedView = personal.getFragmentView();
        newsView = news.getFragmentView();
        feedX = feedView.getTranslationX();
        newsX = newsView.getTranslationX();
        feedAccessibility = feedView.getImportantForAccessibility();
        newsAccessibility = newsView.getImportantForAccessibility();
        fixedPage = (MainTabsActivity.TabFragmentDelegate) active;
        otherPage = (MainTabsActivity.TabFragmentDelegate) other;
        fixedToolbar = fixedPage.getNewsSourceToolbar();
        toolbarX = fixedToolbar == null ? 0f : fixedToolbar.getTranslationX();
        attenuate.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        targetNews = fromNews;
        position = fromNews ? 1f : 0f;
    }

    void attach(BaseFragment other) {
        other.getFragmentView().setTranslationX((other == news ? 1f : -1f) * direction() * width());
        frame.addView(other.getFragmentView(), new FrameLayout.LayoutParams(-1, -1));
        if (closed) return;
        frame.addOnAttachStateChangeListener(this);
        frame.getViewTreeObserver().addOnPreDrawListener(this);
        if (fixedToolbar != null) {
            fixedPage.setNewsSourceToolbarDrawnByHost(true);
            otherPage.setNewsSourceToolbarDrawnByHost(true);
        }
        syncAccessibility();
        apply(position);
        owner.updateNewsModeSurface();
    }

    float width() { return Math.max(1, frame.getWidth()); }
    private int direction() { return LocaleController.isRTL ? -1 : 1; }

    private void apply(float value) {
        position = Math.max(0f, Math.min(1f, value));
        float signedWidth = direction() * width();
        float feedOffset = -position * signedWidth, newsOffset = (1f - position) * signedWidth;
        feedView.setTranslationX(feedX + feedOffset);
        if (personal instanceof ChannelFeedActivity feed) feed.setNewsTransitionSnow(true, 1f - position);
        newsView.setTranslationX(newsX + newsOffset);
        positionToolbars(feedOffset, newsOffset);
        owner.updateSourceTabProgress(position);
        owner.updateNewsModeGlass();
        frame.invalidate();
    }

    private static void pin(View toolbar, float originalX, float pageOffset) {
        if (toolbar == null) return;
        if (toolbar instanceof NewsSourceToolbar layers) layers.setSourceCaptureCorrectionX(pageOffset);
        toolbar.setTranslationX(originalX - pageOffset);
    }

    private void positionToolbars(float feedOffset, float newsOffset) {
        if (fixedToolbar == null) return;
        View peer = otherPage.getNewsSourceToolbar();
        if (peer != peerToolbar) {
            pin(peerToolbar, peerToolbarX, 0f);
            peerToolbar = peer;
            peerToolbarX = peer == null ? 0f : peer.getTranslationX();
        }
        pin(fixedToolbar, toolbarX, fromNews ? newsOffset : feedOffset);
        pin(peerToolbar, peerToolbarX, fromNews ? feedOffset : newsOffset);
    }

    private boolean bounds(View view, RectF out) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getWidth() == 0 || view.getHeight() == 0) {
            out.setEmpty();
            return false;
        }
        view.getLocationOnScreen(toolbarLocation);
        float left = toolbarLocation[0] - frameLocation[0], top = toolbarLocation[1] - frameLocation[1];
        out.set(left, top, left + view.getWidth(), top + view.getHeight());
        return true;
    }

    private static void paintToolbar(Canvas canvas, View view, RectF box, boolean whole, boolean title) {
        int save = canvas.save();
        canvas.translate(box.left, box.top);
        canvas.clipRect(0, 0, box.width(), box.height());
        if (whole) view.draw(canvas);
        else if (title) ((NewsSourceToolbar) view).drawSourceTitle(canvas);
        else ((NewsSourceToolbar) view).drawSourceChrome(canvas);
        canvas.restoreToCount(save);
    }

    static int titleOpacity(float position) {
        float t = Math.min(1f, Math.abs(position - .5f) / .10f);
        return Math.round(255f * (.16f + .84f * t * t * (3f - 2f * t)));
    }

    void drawToolbar(Canvas canvas) {
        if (closed || fixedToolbar == null) return;
        View feedBar = fromNews ? peerToolbar : fixedToolbar;
        View newsBar = fromNews ? fixedToolbar : peerToolbar;
        frame.getLocationOnScreen(frameLocation);
        boolean hasFeed = bounds(feedBar, feedBarBounds), hasNews = bounds(newsBar, newsBarBounds);
        int newsAlpha = Math.round(255f * position);
        if (!hasNews || newsAlpha == 0) {
            if (hasFeed) paintToolbar(canvas, feedBar, feedBarBounds, true, false);
            return;
        }
        if (!hasFeed || newsAlpha == 255) {
            int save = newsAlpha == 255 ? canvas.save() : canvas.saveLayerAlpha(newsBarBounds, newsAlpha);
            paintToolbar(canvas, newsBar, newsBarBounds, true, false);
            canvas.restoreToCount(save);
            return;
        }
        if (!(feedBar instanceof NewsSourceToolbar) || !(newsBar instanceof NewsSourceToolbar)) {
            paintToolbar(canvas, fixedToolbar, fromNews ? newsBarBounds : feedBarBounds, true, false);
            return;
        }
        mixBounds.set(feedBarBounds);
        mixBounds.union(newsBarBounds);
        if (!mixBounds.intersect(0, 0, frame.getWidth(), frame.getHeight())) return;
        int mix = canvas.saveLayer(mixBounds, null);
        paintToolbar(canvas, feedBar, feedBarBounds, false, false);
        attenuate.setAlpha(255 - newsAlpha);
        canvas.drawRect(mixBounds, attenuate);
        add.setAlpha(newsAlpha);
        int other = canvas.saveLayer(newsBarBounds, add);
        paintToolbar(canvas, newsBar, newsBarBounds, false, false);
        canvas.restoreToCount(other);
        canvas.restoreToCount(mix);

        boolean newsTitle = position >= .5f;
        View titleBar = newsTitle ? newsBar : feedBar;
        RectF titleBounds = newsTitle ? newsBarBounds : feedBarBounds;
        int opacity = titleOpacity(position);
        int save = opacity < 255 ? canvas.saveLayerAlpha(titleBounds, opacity) : canvas.save();
        paintToolbar(canvas, titleBar, titleBounds, false, true);
        canvas.restoreToCount(save);
    }

    boolean hitsToolbar(float x, float y) {
        View feedBar = fromNews ? peerToolbar : fixedToolbar;
        View newsBar = fromNews ? fixedToolbar : peerToolbar;
        return position < 1f && hitsToolbar(feedBar, x, y) || position > 0f && hitsToolbar(newsBar, x, y);
    }

    private boolean hitsToolbar(View bar, float x, float y) {
        if (bar == null || bar.getVisibility() != View.VISIBLE) return false;
        bar.getLocationOnScreen(toolbarLocation);
        return x >= toolbarLocation[0] && x < toolbarLocation[0] + bar.getWidth()
                && y >= toolbarLocation[1] && y < toolbarLocation[1] + bar.getHeight();
    }

    private void syncAccessibility() {
        feedView.setImportantForAccessibility(fromNews ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : feedAccessibility);
        newsView.setImportantForAccessibility(fromNews ? newsAccessibility : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    boolean settling() { return !closed && !dragging && (pending || clock != null || decidingTouch); }

    void finishIfNearTargetForTouch() {
        if (settling() && Math.abs(position - (targetNews ? 1f : 0f)) * width()
                <= Math.min(AndroidUtilities.dp(12), width() * .04f)) finishAt(targetNews);
    }

    void finishIfToolbarReadyForTouch() {
        if (settling() && Math.abs(position - (targetNews ? 1f : 0f)) <= .08f) finishAt(targetNews);
    }

    void observeTouch() {
        decidingTouch = true;
    }

    void releaseObservedTouch() {
        if (!decidingTouch) return;
        decidingTouch = false;
        if (pending) frame.invalidate();
    }

    boolean newsAt(float screenX) {
        frame.getLocationOnScreen(frameLocation);
        float x = screenX - frameLocation[0];
        return LocaleController.isRTL ? x < position * width() : x >= (1f - position) * width();
    }

    float takeOver() {
        decidingTouch = false;
        dragging = true;
        pending = false;
        stopClock();
        return position;
    }

    void dragTo(float value) {
        if (closed) return;
        if (owner.permitsNewsModeMotion(this)) apply(value); else finish();
    }

    void release(boolean chooseNews) { settle(chooseNews, false, 0f); }
    void release(boolean chooseNews, float velocityX) { settle(chooseNews, true, velocityX); }

    static int folderDuration(int width, float pixelsLeft, float velocityX) {
        int half = width / 2;
        float ratio = Math.min(1f, pixelsLeft / Math.max(1, width));
        float distance = half + half * AndroidUtilities.distanceInfluenceForSnapDuration(ratio);
        int ms = velocityX != 0f ? 4 * Math.round(1000f * Math.abs(distance / velocityX)) : (int) ((ratio + 1f) * 100f);
        return Math.max(150, Math.min(ms, 600));
    }

    private void settle(boolean chooseNews, boolean gesture, float vx) {
        if (closed) return;
        if (!owner.permitsNewsModeMotion(this)) { finish(); return; }
        decidingTouch = false;
        dragging = false;
        stopClock();
        targetNews = chooseNews;
        gestureSettle = gesture;
        float distance = Math.abs(position - (chooseNews ? 1f : 0f));
        duration = gesture ? folderDuration(frame.getWidth(), distance * width(), vx) : FilterTabsView.PAGE_SELECT_DURATION_MS;
        if (!ContentPageMotion.enabled() || distance * width() < 1f) {
            complete();
        } else if (feedView.isLaidOut() && newsView.isLaidOut() && !frame.isLayoutRequested()) {
            animate();
        } else {
            pending = true;
            frame.invalidate();
        }
    }

    private void animate() {
        pending = false;
        ValueAnimator next = ValueAnimator.ofFloat(position, targetNews ? 1f : 0f);
        clock = next;
        next.setDuration(duration);
        next.setInterpolator(gestureSettle ? FOLDER_RELEASE : CubicBezierInterpolator.EASE_OUT_QUINT);
        next.addUpdateListener(a -> {
            if (clock == a) {
                if (!owner.permitsNewsModeMotion(this)) finish();
                else {
                    final float value = (float) a.getAnimatedValue();
                    if (!ContentPageMotion.enabled()
                            || Math.abs(value - (targetNews ? 1f : 0f)) * width() < 1f) complete();
                    else apply(value);
                }
            }
        });
        next.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { if (clock == a) complete(); }
        });
        next.start();
    }

    void finishForNavigation() {
        if (settling() && !decidingTouch) finishAt(targetNews);
        else finish();
    }

    void finishAt(boolean news) {
        decidingTouch = false;
        targetNews = news;
        complete();
    }

    private void complete() {
        if (closed) return;
        pending = false;
        stopClock();
        if (owner.permitsNewsModeMotion(this)) {
            apply(targetNews ? 1f : 0f);
            owner.commitNewsMode(this, targetNews);
        }
        finish();
    }

    private void stopClock() {
        if (clock == null) return;
        ValueAnimator previous = clock;
        clock = null;
        previous.removeAllUpdateListeners();
        previous.removeAllListeners();
        previous.cancel();
    }

    @Override public boolean onPreDraw() {
        if (!closed) {
            if (!owner.permitsNewsModeMotion(this)) finish();
            else {
                if (peerToolbar != otherPage.getNewsSourceToolbar()) {
                    positionToolbars(feedView.getTranslationX() - feedX, newsView.getTranslationX() - newsX);
                }
                if (pending && feedView.getWidth() > 0 && newsView.getWidth() > 0) animate();
            }
        }
        return true;
    }

    boolean contains(BaseFragment page) { return page == personal || page == news; }

    void finish() {
        if (closed) return;
        closed = true;
        pending = false;
        stopClock();
        frame.removeOnAttachStateChangeListener(this);
        if (frame.getViewTreeObserver().isAlive()) frame.getViewTreeObserver().removeOnPreDrawListener(this);
        BaseFragment keep = owner.retainableNewsSource();
        if (personal instanceof ChannelFeedActivity feed) feed.setNewsTransitionSnow(false, 0f);
        owner.onNewsModeMotionFinished(this);
        if (keep != personal && feedView.getParent() == frame) frame.removeView(feedView);
        if (keep != news && newsView.getParent() == frame) frame.removeView(newsView);
        feedView.setTranslationX(feedX);
        newsView.setTranslationX(newsX);
        if (fixedToolbar != null) {
            pin(fixedToolbar, toolbarX, 0f);
            pin(peerToolbar, peerToolbarX, 0f);
            fixedPage.setNewsSourceToolbarDrawnByHost(false);
            otherPage.setNewsSourceToolbarDrawnByHost(false);
            fixedToolbar.invalidate();
            if (peerToolbar != null) peerToolbar.invalidate();
            feedView.invalidate();
            newsView.invalidate();
        }
        feedView.setImportantForAccessibility(feedAccessibility);
        newsView.setImportantForAccessibility(newsAccessibility);
        frame.invalidate();
        owner.updateNewsModeSurface();
    }

    @Override public void onViewAttachedToWindow(View ignored) {}
    @Override public void onViewDetachedFromWindow(View ignored) { finish(); }
}
