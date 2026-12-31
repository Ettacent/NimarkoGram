/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.notifications;

import org.telegram.tlgen.*;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.ViewParent;
import app.nimarkogram.messenger.api.dto.BadgeDTO;
import app.nimarkogram.messenger.badges.BadgesController;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.WindowInsetsCompatibility;
import org.telegram.ui.ViewPagerActivity;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.Paint;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.BidiFormatter;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextDirectionHeuristic;
import android.text.TextDirectionHeuristics;
import android.text.TextUtils;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.VelocityTracker;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.chats.ChatsPasswordHelper;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.NotificationsSettingsFacade;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarLayout;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.NewsActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedLinearLayout;
import org.telegram.ui.Components.ChatActivityTopPanelLayout;
import org.telegram.ui.Components.DialogsActivityTopPanelLayout;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.MessagePreviewCrossfade;
import org.telegram.ui.Components.Premium.PremiumGradient;
import org.telegram.ui.LaunchActivity;
import app.nimarkogram.messenger.quotes.QuoteCreator;

public final class InAppNotifications {
    private static volatile WeakReference<LaunchActivity> host = new WeakReference<>(null);
    private static WeakReference<LaunchActivity> lifecycleOwner = new WeakReference<>(null);
    private static volatile long generation;
    private static volatile boolean focused;
    private static volatile boolean focusLostToDialog;
    private static volatile WeakReference<AnimatedLinearLayout> quotePanel = new WeakReference<>(null);
    private static volatile long quoteFocusEpoch;
    private static volatile ForegroundSession foregroundSession;

    public static final class ForegroundSession {
        private final long startedAtSeconds = System.currentTimeMillis() / 1000;
        private final AtomicLong offerSequence = new AtomicLong();
        private long lastPresented;
        private long latestDeferred;

        private ForegroundSession() {}

        public boolean accepts(int messageDate, int serverTimeDifference) {
            return this == foregroundSession && messageDate >= startedAtSeconds + serverTimeDifference;
        }
    }

    public static ForegroundSession foregroundSession() {
        return foregroundSession;
    }
    private static Banner banner;
    private static Banner retiringBanner;
    private static final LinkedHashMap<String, RecentDelivery> recent = new LinkedHashMap<>();
    private static final AtomicLongArray sessions = new AtomicLongArray(UserConfig.MAX_ACCOUNT_COUNT);
    private static boolean contentGesture;
    private static final int[] resumeFadeRootLocation = new int[2];
    private static final Rect resumeFadeRetiringBounds = new Rect();
    private static long previewRequest;

    public static void getResumeFadeExclusion(View root, Rect out) {
        out.setEmpty();
        if (banner != null && banner.getWindowToken() == root.getWindowToken()
                && !banner.getGlobalVisibleRect(out)) out.setEmpty();
        resumeFadeRetiringBounds.setEmpty();
        if (retiringBanner != null && retiringBanner.getWindowToken() == root.getWindowToken()
                && retiringBanner.getGlobalVisibleRect(resumeFadeRetiringBounds)) out.union(resumeFadeRetiringBounds);
        if (out.isEmpty()) return;
        root.getLocationInWindow(resumeFadeRootLocation);
        out.offset(-resumeFadeRootLocation[0], -resumeFadeRootLocation[1]);
        if (!out.intersect(0, 0, root.getWidth(), root.getHeight())) out.setEmpty();
    }

    public static boolean hitTest(AnimatedLinearLayout panel, View root, MotionEvent event) {
        Banner current = banner;
        if (current == null || current.closing || current.opening || current.slot == null || current.slot.panel != panel
                || current.getWindowToken() != root.getWindowToken() || !current.hasVisibleContent()) {
            return false;
        }
        root.getLocationInWindow(current.viewportLocation);
        float x = current.viewportLocation[0] + event.getX();
        float y = current.viewportLocation[1] + event.getY();
        if (!current.readingBounds.contains((int) x, (int) y)) return false;
        current.touchPoint[0] = event.getX();
        current.touchPoint[1] = event.getY();
        return current.mapTouch(root, current) && current.containsTouch(current.touchPoint[0], current.touchPoint[1]);
    }

    public static void onContentTouch(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            contentGesture = true;
            if (banner != null) banner.setReadingState(Banner.ReadingState.HELD);
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            contentGesture = false;
            if (banner != null) banner.invalidate();
        }
    }

    private static boolean dialogShowing(BaseFragment fragment) {
        return fragment != null && (fragment.visibleDialog != null && fragment.visibleDialog.isShowing()
                || fragment.getParentLayout() != null && fragment.getParentLayout().isSheet());
    }

    private static BaseFragment visibleLayer(LaunchActivity activity) {
        INavigationLayout layers = activity == null ? null : activity.getLayersActionBarLayout();
        return layers != null && layers.getView().isShown() ? layers.getLastFragment() : null;
    }

    private static boolean sheetOrDialogShowing(BaseFragment fragment, boolean focusedQuote) {
        return fragment != null && (!focusedQuote && dialogShowing(fragment) || fragment.hasShownSheet()
                || fragment.getParentLayout() instanceof ActionBarLayout
                && ((ActionBarLayout) fragment.getParentLayout()).hasShownLayoutSheet());
    }

    private static boolean navigationRunning(BaseFragment fragment) {
        BaseFragment root = LaunchActivity.getLastFragment();
        LaunchActivity activity = host.get();
        BaseFragment layer = visibleLayer(activity);
        boolean quote = currentQuotePanel(fragment) != null;
        return fragment == null || fragment.isInPreviewMode() || sheetOrDialogShowing(fragment, quote)
                || layer != null && layer.getParentLayout() != fragment.getParentLayout()
                || activity != null && activity.getVisibleDialog() != null
                || root != null && root != fragment && (root.isInPreviewMode() || sheetOrDialogShowing(root, false))
                || root instanceof ViewPagerActivity && ((ViewPagerActivity) root).isPageTransitionRunning()
                || root instanceof MainTabsActivity && ((MainTabsActivity) root).isNewsSourceTransitionRunningForNotifications()
                || fragment instanceof NewsActivity && ((NewsActivity) fragment).isNewsNotificationPageTransitionRunning()
                || fragment.getParentLayout() != null && (fragment.getParentLayout().isTransitionAnimationInProgress()
                || fragment.getParentLayout().isSwipeInProgress());
    }

    public static boolean isLandscapePhone() {
        return !AndroidUtilities.isTablet() && AndroidUtilities.displaySize.x > AndroidUtilities.displaySize.y;
    }

    private static boolean matchesHostWindow(View view) {
        LaunchActivity activity = host.get();
        if (activity == null) return false;
        android.view.Window window = activity.getWindow();
        View decor = window == null ? null : window.peekDecorView();
        return decor == null || decor.getWindowToken() == null || decor.getWindowToken() == view.getWindowToken();
    }

    private static AnimatedLinearLayout resolvePanel() {
        return resolvePanel(null);
    }

    private static AnimatedLinearLayout resolvePanel(Banner request) {
        return resolvePanel(request, null);
    }

    private static AnimatedLinearLayout resolvePanel(Banner request, AnimatedLinearLayout retainedPanel) {
        BaseFragment fragment = LaunchActivity.getLastFragmentIncludeMainTabs();
        if (navigationRunning(fragment)) return null;
        if (dialogShowing(fragment)) {
            return request != null && request.sample ? null : currentQuotePanel(fragment);
        }
        View root = fragment.getFragmentView();
        if (root != null && !matchesHostWindow(root)) return null;
        AnimatedLinearLayout panel = fragment.getInAppNotificationPanel();
        return panel != null && panel.isAttachedToWindow() && matchesHostWindow(panel)
                && (panel.isShown() || panel == retainedPanel) ? panel : null;
    }

    private static final class Slot extends FrameLayout implements AnimatedLinearLayout.IndependentPanel, NotificationInlinePanel.CompactContent {
        final AnimatedLinearLayout panel;
        private Paint edgeFadePaint;
        private int contentAlpha = 255;
        private final RectF contentBounds = new RectF();
        private final RectF childBounds = new RectF();
        private final Matrix edgeFadeMatrix = new Matrix();
        boolean directResize;
        boolean retirementResizePending;
        float retainedCoverage = 1f;
        float replacementProgress = -1f;
        float replacementStartHeight;
        int retainedCompactHeight;
        float retainedCompactVisibleHeight;
        @Override public int getCompactHeight() {
            if (getChildCount() == 0) return retainedCompactHeight;
            int height = 0;
            for (int i = 0; i < getChildCount(); i++) {
                Banner child = (Banner) getChildAt(i);
                if (child.getVisibility() != GONE) height = Math.max(height, child.collapsedHeight);
            }
            return height;
        }
        @Override public float getCompactVisibleHeight() {
            if (getChildCount() == 0) return retainedCompactVisibleHeight;
            float height = 0f;
            for (int i = 0; i < getChildCount(); i++) {
                Banner child = (Banner) getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                height = Math.max(height, Math.max(0f, Math.min(child.collapsedHeight,
                        child.getMeasuredHeight() + child.pullOffset)));
            }
            return height;
        }
        @Override public boolean isDirectResize() { return directResize && !retirementResizePending; }
        @Override public void onSizeChangeConsumed() { retirementResizePending = false; }
        @Override public float getLayoutCoverage() {
            if (getChildCount() == 0) return retainedCoverage;
            if (replacementProgress >= 0 && retiringBanner != null && retiringBanner.slot == this) {
                int total = banner == null ? retiringBanner.collapsedHeight : banner.getMeasuredHeight();
                return Math.min(1f, (float) getMeasuredHeight() / Math.max(1, total));
            }
            float coverage = 0f;
            for (int i = 0; i < getChildCount(); i++) {
                Banner child = (Banner) getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                int height = child.getMeasuredHeight();
                coverage = Math.max(coverage, height > 0
                        ? Math.max(0f, Math.min(1f, (height + child.pullOffset) / height)) : 1f);
            }
            return coverage;
        }
        Slot(AnimatedLinearLayout panel) {
            super(panel.getContext());
            this.panel = panel;
            setClipChildren(true);
            panel.addView(this, new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            panel.setPriority(this, -100);
            panel.setTrackChildSize(this);
        }
        static Slot obtain(AnimatedLinearLayout panel) {
            for (int i = 0; i < panel.getChildCount(); i++) if (panel.getChildAt(i) instanceof Slot) return (Slot) panel.getChildAt(i);
            return new Slot(panel);
        }
        void attach(Banner value) {
            value.slot = this;
            replacementProgress = retiringBanner != null && retiringBanner.getParent() == this && value.inListPanel() ? 0f : -1f;
            if (replacementProgress >= 0) {
                replacementStartHeight = getMeasuredHeight();
            }
            value.suspended = false;
            directResize = value.slidingIn;
            retirementResizePending = false;
            retainedCoverage = 1f;
            setMinimumHeight(0);
            if (panel instanceof NotificationInlinePanel inline) inline.onContentAdded();
            addView(value, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            panel.setViewVisible(this, true, !value.slidingIn && motionEnabled());
        }
        void release(Banner value) {
            boolean interrupted = value.inListPanel() && (value.waitingForRelease != null || !mayRetain(value));
            boolean animate = !interrupted && motionEnabled() && host.get() != null && isAttachedToWindow() && isShown() && value.getVisibility() == VISIBLE
                    && value.getAlpha() > 0f && !value.moving && !value.opening
                    && !navigationRunning(LaunchActivity.getLastFragmentIncludeMainTabs());
            if (value.getParent() == this && getChildCount() == 1) {
                retainedCoverage = getLayoutCoverage();
                retainedCompactHeight = getCompactHeight();
                retainedCompactVisibleHeight = getCompactVisibleHeight();
                setMinimumHeight(retainedCoverage == 0f ? 0 : getMeasuredHeight());
            }
            if (value.getParent() == this) {
                removeView(value);
            }
            if (getChildCount() > 0) {
                directResize = replacementProgress >= 0f;
                retirementResizePending = !directResize;
                if (directResize && replacementProgress < 1f) {
                    if (panel instanceof NotificationInlinePanel inline) inline.onInterruptedRemoval();
                    if (banner == null && retiringBanner != null && retiringBanner.slot == this) return;
                    if (motionEnabled() && banner != null && banner.slot == this && !banner.touching && !banner.closing
                            && !banner.opening && banner.pullAnimator == null && banner.getAlpha() < 1f) {
                        banner.resumeSlide(getMeasuredHeight());
                    }
                }
            }
            replacementProgress = -1f;
            if (getChildCount() == 0) {
                if (!animate) {
                    if (!interrupted) retainedCoverage = 0f;
                    retainedCompactHeight = 0;
                    retainedCompactVisibleHeight = 0f;
                    setMinimumHeight(0);
                }
                panel.setViewVisible(this, false, animate);
                if (!animate && panel instanceof NotificationInlinePanel) {
                    if (interrupted) ((NotificationInlinePanel) panel).onInterruptedRemoval();
                    ((NotificationInlinePanel) panel).onContentRemoved();
                }
            }
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int height = getMinimumHeight();
            int width = MeasureSpec.getSize(widthSpec);
            for (int i = 0; i < getChildCount(); i++) {
                Banner child = (Banner) getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                if (child.slidingIn) {
                    child.pullOffset = (child.getAlpha() - 1f) * child.getMeasuredHeight();
                    child.setTranslationY(child.pullOffset);
                    if (child.getAlpha() >= 1f) child.slidingIn = false;
                }
                height = Math.max(height, Math.max(0, child.getMeasuredHeight() + Math.round(child.pullOffset)));
            }
            if (replacementProgress >= 0 && retiringBanner != null && retiringBanner.slot == this) {
                float next = banner == null ? 0f : Math.max(0, banner.getMeasuredHeight() + banner.pullOffset);
                height = Math.round(replacementStartHeight + (next - replacementStartHeight) * replacementProgress);
                directResize = true;
            }
            if (getChildCount() > 0 && height > 0) {
                for (int i = 0; i < panel.getChildCount(); i++) {
                    View sibling = panel.getChildAt(i);
                    if (!(sibling instanceof AnimatedLinearLayout.IndependentPanel) && panel.isViewVisible(sibling)) {
                        height += Math.round(dp(8) * getLayoutCoverage());
                        break;
                    }
                }
            }
            setMeasuredDimension(width, height);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (contentAlpha == 0 || panel.getAlpha() <= 0f) return false;
                float bottom = panel.getPaddingTop() + panel.getMetadata().getTotalHeight() - getY();
                if (event.getY() < 0 || event.getY() >= Math.min(getHeight(), bottom)) return false;
            }
            return super.dispatchTouchEvent(event);
        }

        @Override protected boolean onSetAlpha(int alpha) {
            contentAlpha = alpha;
            invalidate();
            return true;
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (contentAlpha == 0) return;
            int layer = -1;
            if (contentAlpha < 255) {
                contentBounds.set(0, 0, getWidth(), getHeight());
                for (int i = 0; i < getChildCount(); i++) {
                    Banner child = (Banner) getChildAt(i);
                    if (child.getVisibility() != VISIBLE) continue;
                    float outset = child.surface.getShadowOutset();
                    childBounds.set(-outset, -outset, child.getWidth() + outset, child.getHeight() + outset);
                    child.getMatrix().mapRect(childBounds);
                    childBounds.offset(child.getLeft(), child.getTop());
                    contentBounds.union(childBounds);
                }

                layer = canvas.saveLayerAlpha(contentBounds.left, contentBounds.top,
                        contentBounds.right, contentBounds.bottom, contentAlpha);
            }
            super.dispatchDraw(canvas);
            if (layer != -1) canvas.restoreToCount(layer);
        }

        private float getEdgeFadeHeight(float offset) {
            return Math.min(dp(12), Math.max(0f, -offset));
        }

        private float getVisibleCardHeight(float height, float offset) {
            return Math.max(0f, Math.min(getHeight(), height + offset));
        }

        @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
            Banner value = (Banner) child;
            float visibleHeight = getVisibleCardHeight(child.getHeight(), value.pullOffset);
            if (getWidth() <= 0 || visibleHeight <= 0f) return false;
            if (value.delivery != null && !value.delivery.allowDraw(value)) return false;
            float fadeHeight = getEdgeFadeHeight(value.pullOffset);
            if (fadeHeight > 0f && edgeFadePaint == null) {
                edgeFadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                edgeFadePaint.setShader(new LinearGradient(0, 0, 0, 1,
                        Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP));
                edgeFadePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            }
            float outset = value.surface.getShadowOutset();
            int layer = fadeHeight > 0f ? canvas.saveLayer(-outset, 0, getWidth() + outset, visibleHeight + outset, null) : -1;
            int save = canvas.save();
            canvas.translate(child.getLeft(), child.getTop());
            canvas.concat(child.getMatrix());
            value.surface.drawShadow(canvas, child.getAlpha());
            canvas.restoreToCount(save);
            boolean result = super.drawChild(canvas, child, drawingTime);
            if (layer != -1) {
                edgeFadeMatrix.setScale(1f, fadeHeight);
                edgeFadePaint.getShader().setLocalMatrix(edgeFadeMatrix);
                canvas.drawRect(-outset, 0, getWidth() + outset, fadeHeight, edgeFadePaint);
                canvas.restoreToCount(layer);
            }
            return result;
        }
    }

    private InAppNotifications() {}

    static boolean motionEnabled() {
        return SharedConfig.animationsEnabled() && (android.os.Build.VERSION.SDK_INT >= 26
                ? ValueAnimator.areAnimatorsEnabled() : AndroidUtilities.getAnimatorDurationScale() > 0f);
    }

    public static final class Content {
        public final int messageId;
        public final long randomId;
        public final String title, text;
        public final boolean preview;

        public Content(int messageId, long randomId, String title, String text, boolean preview) {
            this.messageId = messageId; this.randomId = randomId;
            this.title = title; this.text = text; this.preview = preview;
        }
    }

    public static final class Delivery {
        private static final int COMPLETE = 1, CANCELED = 2, HANDLED = 4, VISIBLE_FRAME = 8, READ = 16;
        private final AtomicInteger state = new AtomicInteger();
        public final Boolean channelHint;
        private volatile TLGen_Peer mentionSender;
        public void setMentionSender(TLGen_Peer sender) { mentionSender = sender; }
        private volatile Content content;
        private volatile boolean presented;
        private volatile boolean retiring;

        public boolean isInCurrentForeground() {
            return receivedIn != null && receivedIn == foregroundSession && isHostVisible();
        }

        public boolean isRetiring() {
            return retiring;
        }
        private long presentationWaitMillis, presentationWaitStarted = -1;

        public synchronized long getPresentationWaitMillis() {
            if (receivedIn != foregroundSession) return 0;
            return presentationWaitMillis + (presentationWaitStarted < 0 ? 0 : SystemClock.elapsedRealtime() - presentationWaitStarted);
        }

        private synchronized void setWaitingForPresentation(boolean waiting, long now) {
            if (waiting && presentationWaitStarted < 0) {
                presentationWaitStarted = now;
            } else if (!waiting && presentationWaitStarted >= 0) {
                presentationWaitMillis += now - presentationWaitStarted;
                presentationWaitStarted = -1;
            }
        }
        public boolean wasPresented() { return presented; }
        public Delivery() { this(null); }
        private final BooleanSupplier privacyCurrent;
        private final ForegroundSession receivedIn;
        public Delivery(Boolean channelHint) { this(channelHint, null); }
        public Delivery(Boolean channelHint, BooleanSupplier privacyCurrent) {
            this(channelHint, privacyCurrent, foregroundSession);
        }
        public Delivery(Boolean channelHint, BooleanSupplier privacyCurrent, ForegroundSession receivedIn) {
            this.channelHint = channelHint;
            this.privacyCurrent = privacyCurrent;
            this.receivedIn = receivedIn;
        }
        public boolean canRetainPrivacy() { return privacyCurrent == null || privacyCurrent.getAsBoolean(); }
        public Content getContent() { return content; }
        public void setContent(Content value) {
            content = value;
            AndroidUtilities.runOnUIThread(() -> {
                if (isActive() && banner != null && banner.delivery == this) banner.refreshDeliveryContent();
            });
        }
        public boolean isActive() { return (state.get() & CANCELED) == 0; }
        public boolean isComplete() { return (state.get() & COMPLETE) != 0; }
        public boolean wasHandled() { return (state.get() & HANDLED) != 0; }
        private boolean allowDraw(Banner view) {
            int flags = state.get();
            if (flags == (COMPLETE | HANDLED) && view == banner && !view.closing
                    && Math.round(view.text.crossfade.getProgress() * 255) > 0 && view.hasVisibleContent()
                    && (!(view.slot.panel instanceof NotificationInlinePanel) || view.inlineFrameOwner == this)
                    && !navigationRunning(view.screen)) {
                return state.compareAndSet(flags, flags | VISIBLE_FRAME);
            }
            return (flags & CANCELED) == 0;
        }

        public boolean hasVisibleFrame() {
            return (state.get() & (VISIBLE_FRAME | CANCELED)) == VISIBLE_FRAME;
        }

        public boolean wasReadOnScreen() {
            return (state.get() & (READ | VISIBLE_FRAME | CANCELED)) == (READ | VISIBLE_FRAME);
        }

        public void onMessageRead() {
            int previous = state.getAndUpdate(value -> value | ((value & VISIBLE_FRAME) != 0 ? READ : CANCELED));
            if ((previous & (VISIBLE_FRAME | CANCELED)) == 0) removeBanner();
        }

        public void cancel() {
            if ((state.getAndUpdate(value -> value | CANCELED) & CANCELED) == 0) removeBanner();
        }

        private void removeBanner() {
            AndroidUtilities.runOnUIThread(() -> {
                if (banner != null && banner.delivery == this) {
                    Banner old = banner; banner = null; remove(old);
                }
                if (retiringBanner != null && retiringBanner.delivery == this) {
                    Banner old = retiringBanner; retiringBanner = null; remove(old);
                }
            });
        }
        public boolean complete() { return complete(false); }
        public boolean complete(boolean handled) { return state.compareAndSet(0, COMPLETE | (handled ? HANDLED : 0)); }
    }

    private static final class RecentDelivery {
        final long shownAt;
        final AtomicInteger state;

        RecentDelivery(long shownAt, Delivery delivery) {
            this.shownAt = shownAt;
            state = delivery.state;
        }

        boolean suppressesDuplicate(long now) {
            int flags = state.get();
            return now - shownAt < 120_000
                    && ((flags & Delivery.CANCELED) == 0 || (flags & Delivery.HANDLED) != 0);
        }
    }

    public static long session(int account) {
        return account >= 0 && account < sessions.length() ? sessions.get(account) : -1;
    }

    public static boolean isCurrent(int account, long owner, long session) {
        return session >= 0 && session(account) == session && owner != 0
                && UserConfig.isValidAccount(account) && UserConfig.getInstance(account).isClientActivated()
                && UserConfig.getInstance(account).getClientUserId() == owner;
    }

    public static void onAccountLoggedOut(int account) {
        if (account < 0 || account >= sessions.length()) return;
        long nextSession = sessions.incrementAndGet(account);
        AndroidUtilities.runOnUIThread(() -> {
            if (banner != null && banner.account == account && banner.loginSession < nextSession) {
                Banner old = banner;
                banner = null;
                remove(old);
            }
            if (retiringBanner != null && retiringBanner.account == account && retiringBanner.loginSession < nextSession) {
                Banner old = retiringBanner;
                retiringBanner = null;
                remove(old);
            }
            recent.keySet().removeIf(key -> key.startsWith(account + ":")
                    && Long.parseLong(key.split(":", 4)[2]) < nextSession);
        });
    }

    public static void onResume(LaunchActivity activity) {
        contentGesture = false;
        if (host.get() != activity) {
            host.clear();
            removeCurrent();
            foregroundSession = new ForegroundSession();
        }
        host = new WeakReference<>(activity);
        lifecycleOwner = new WeakReference<>(activity);
        generation++;
        focusLostToDialog = false;
        focused = activity.hasWindowFocus();
        onQuotePanelFocusChanged(activity, true);
    }

    public static void onPause(LaunchActivity activity) {
        if (host.get() == activity) {
            contentGesture = false;
            foregroundSession = null;
            host.clear();
            removeCurrent();
            setQuotePanel(null);
            focusLostToDialog = false;
            focused = false;
            generation++;
        }
    }

    public static void onDestroy(LaunchActivity activity) {
        if (activity == null || lifecycleOwner.get() != activity) return;
        onPause(activity);
        lifecycleOwner.clear();
        dismiss();
    }

    public static void onWindowFocusChanged(LaunchActivity activity, boolean hasFocus) {
        if (host.get() != activity || focused == hasFocus) return;
        focusLostToDialog = !hasFocus && (activity.getVisibleDialog() != null
                || dialogShowing(visibleLayer(activity))
                || dialogShowing(LaunchActivity.getLastFragmentIncludeMainTabs())
                || dialogShowing(LaunchActivity.getLastFragment()));
        focused = hasFocus;
        if (!hasFocus) {
            contentGesture = false;
            generation++;
            if (banner != null) {
                banner.setReadingState(Banner.ReadingState.HELD);
                banner.pauseInteraction();
            }
        } else if (banner != null) {
            banner.invalidate();
        }
    }

    public static boolean isAvailable() {
        return (focused || quotePanel.get() != null) && isHostVisible();
    }

    public static void onQuotePanelFocusChanged(LaunchActivity activity, boolean hasFocus) {
        if (host.get() != activity) return;
        setQuotePanel(lookupQuotePanel(LaunchActivity.getLastFragmentIncludeMainTabs()));
    }

    private static void setQuotePanel(AnimatedLinearLayout next) {
        if (quotePanel.get() == next) return;
        quotePanel = new WeakReference<>(next);
        quoteFocusEpoch++;
        if (banner != null && !banner.hasCurrentQuoteHost()) {
            Banner old = banner;
            banner = null;
            remove(old);
        }
        if (retiringBanner != null && !retiringBanner.hasCurrentQuoteHost()) {
            Banner old = retiringBanner;
            retiringBanner = null;
            remove(old);
        }
    }

    private static AnimatedLinearLayout lookupQuotePanel(BaseFragment owner) {
        if (owner instanceof app.nimarkogram.messenger.feed.ChannelFeedActivity feed) owner = feed.getVisibleNativeChat();
        LaunchActivity activity = host.get();
        if (!(owner instanceof ChatActivity) || activity == null || !isHostVisible() || owner.getParentActivity() != activity
                || owner.getCurrentAccount() != UserConfig.selectedAccount || owner.getParentLayout() == null
                || owner.getParentLayout().isSheet() || owner.hasShownSheet() || activity.getVisibleDialog() != null
                || owner.getParentLayout() instanceof ActionBarLayout
                && ((ActionBarLayout) owner.getParentLayout()).hasShownLayoutSheet()) return null;
        BaseFragment layer = visibleLayer(activity);
        if (layer != null && layer.getParentLayout() != owner.getParentLayout()) return null;
        AnimatedLinearLayout panel = QuoteCreator.getNotificationPanel(owner);
        return panel != null && panel.isAttachedToWindow() && panel.isShown() && panel.hasWindowFocus() ? panel : null;
    }

    private static AnimatedLinearLayout currentQuotePanel(BaseFragment owner) {
        AnimatedLinearLayout expected = quotePanel.get();
        return expected != null && lookupQuotePanel(owner) == expected ? expected : null;
    }

    public static boolean canFinishPendingDelivery() {
        return isAvailable() || focusLostToDialog && isHostVisible();
    }

    private static boolean isHostVisible() {
        LaunchActivity activity = host.get();
        return AppConfig.inAppNotifications && activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && !ApplicationLoader.mainInterfacePaused && ApplicationLoader.isScreenOn
                && !SharedConfig.appLocked && !SharedConfig.isWaitingForPasscodeEnter && !AndroidUtilities.needShowPasscode();
    }

    public static boolean canNotify(int account, long dialogId, long topicId) {
        return canNotify(account, dialogId, topicId, null);
    }

    public static boolean canNotify(int account, long dialogId, long topicId, Boolean channelHint) {
        MessagesController controller = MessagesController.getInstance(account);
        if (channelHint == null || !DialogObject.isChatDialog(dialogId) || controller.getChat(-dialogId) != null) {
            return !controller.isDialogMuted(dialogId, topicId);
        }
        SharedPreferences p = MessagesController.getNotificationsSettings(account);
        int mute = p.getInt("notify2_" + NotificationsController.getSharedPrefKey(dialogId, topicId), -1);
        if (mute == -1 && topicId != 0) return canNotify(account, dialogId, 0, channelHint);
        if (mute == -1) return NotificationsController.getInstance(account)
                .isGlobalNotificationsEnabled(dialogId, channelHint, false, false);
        return mute != 2 && (mute != 3 || p.getInt("notifyuntil_"
                + NotificationsController.getSharedPrefKey(dialogId, topicId), 0)
                < org.telegram.tgnet.ConnectionsManager.getInstance(account).getCurrentTime());
    }

    public static boolean canNotifyDelivery(int account, long dialogId, long topicId, Delivery delivery) {
        return canNotifyMessage(account, dialogId, topicId, delivery == null ? null : delivery.channelHint,
                delivery == null ? null : delivery.mentionSender);
    }

    public static boolean canNotifyMessage(int account, long dialogId, long topicId, Boolean channelHint, TLGen_Peer mentionSender) {
        if (mentionSender == null) return canNotify(account, dialogId, topicId, channelHint);
        return canNotify(account, MessageObject.getPeerId(mentionSender), topicId,
                mentionSender instanceof TLGen_Peer_peerChannel);
    }

    public static boolean channelAccessAllowed(int account, long dialogId) {
        if (dialogId >= 0) return true;
        TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
        if (chat != null && (chat.left || ChatObject.isKickedFromChat(chat))) return false;
        if (chat != null && !ChatObject.isChannelAndNotMegaGroup(chat)) return true;
        return !app.nimarkogram.messenger.feed.NativeFeedSources.isServerDenied(account, dialogId);
    }

    public static void onChannelAccessChanged() {
        pruneRetainedBanners();
    }

    public static boolean canPreview(int account, long dialogId, long topicId) {
        return canPreview(account, dialogId, topicId, null);
    }

    public static boolean canPreview(int account, long dialogId, long topicId, Boolean channelHint) {
        if (DialogObject.isEncryptedDialog(dialogId) || !channelAccessAllowed(account, dialogId)
                || ChatsPasswordHelper.isChatLocked(account, dialogId)) return false;
        SharedPreferences p = MessagesController.getNotificationsSettings(account);
        if (!p.getBoolean("EnableInAppPreview", true) || !NotificationsController.getInstance(account)
                .getNotificationsSettingsFacade().getProperty(NotificationsSettingsFacade.PROPERTY_CONTENT_PREVIEW,
                        dialogId, topicId, true)) return false;
        TLGen_Chat chat = dialogId < 0 ? MessagesController.getInstance(account).getChat(-dialogId) : null;
        if (dialogId < 0 && chat == null) return false;
        boolean channel = chat != null ? ChatObject.isChannel(chat) && !chat.megagroup : Boolean.TRUE.equals(channelHint);
        String key = dialogId > 0 ? "EnablePreviewAll" : channel ? "EnablePreviewChannel" : "EnablePreviewGroup";
        return p.getBoolean(key, true);
    }

    public static boolean offer(int account, long owner, long loginSession, long dialogId, long topicId, int messageId, long randomId,
                             String title, String text, boolean preview, Delivery delivery, Consumer<Boolean> completion) {
        final Boolean channelHint = delivery.channelHint;
        if (delivery.getContent() == null) delivery.setContent(new Content(messageId, randomId, title, text, preview));
        if (delivery.receivedIn == null || delivery.receivedIn != foregroundSession || !isAvailable() || !isCurrent(account, owner, loginSession)
                || !canNotifyDelivery(account, dialogId, topicId, delivery)
                || !SharedConfig.showNotificationsForAllAccounts && account != UserConfig.selectedAccount) return false;
        final long session = generation;
        final long offerNumber = delivery.receivedIn.offerSequence.incrementAndGet();
        final long quoteEpoch = quoteFocusEpoch;
        final long deadline = SystemClock.elapsedRealtime() + 4000;
        Runnable present = new Runnable() {
            @Override
            public void run() {
                if (banner != null && banner.waitingForRelease == this) banner.waitingForRelease = null;
                boolean handled = false;
                boolean deferred = false;
                try {
                    if (delivery.receivedIn != foregroundSession || !delivery.isActive() || !delivery.canRetainPrivacy() || session != generation || quoteEpoch != quoteFocusEpoch
                            || !isCurrent(account, owner, loginSession)
                            || !canNotifyDelivery(account, dialogId, topicId, delivery) || !allowed(account, owner, dialogId, topicId, false)) return;
                    if (offerNumber < Math.max(delivery.receivedIn.lastPresented, delivery.receivedIn.latestDeferred)) {
                        handled = true;
                        return;
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (now >= deadline + delivery.getPresentationWaitMillis()) return;
                    Content content = delivery.getContent();
                    final String key = content.messageId == 0 && content.randomId == 0 ? null
                            : account + ":" + owner + ":" + loginSession + ":" + dialogId + ":" + topicId
                            + ":" + (content.messageId != 0 ? "m" + content.messageId : "r" + content.randomId);
                    RecentDelivery shown = recent.get(key);
                    if (shown != null && shown.suppressesDuplicate(now)) {
                        handled = true;
                        return;
                    }
                    boolean recording = recordingRoundVideo();
                    boolean waiting = recording || archivePullGestureInProgress();
                    delivery.setWaitingForPresentation(waiting, now);
                    if (waiting) {
                        if (recording) delivery.receivedIn.latestDeferred = offerNumber;
                        deferred = true;
                        AndroidUtilities.runOnUIThread(this, recording ? 250 : 32);
                        return;
                    }
                    boolean replace = banner != null && retiringBanner == null
                            && (banner.closing || banner.pullAnimator != null
                            && !banner.sameConversation(account, owner, loginSession, dialogId, topicId)) && banner.inListPanel();
                    if (presentationBusy(replace) || retiringBanner != null && banner != null
                            && !banner.sameConversation(account, owner, loginSession, dialogId, topicId)) {
                        if (banner != null && banner.touching && !banner.opening && banner.inListPanel()) {
                            banner.waitingForRelease = this;
                        }
                        deferred = true;
                        AndroidUtilities.runOnUIThread(this, 32);
                        return;
                    }
                    boolean contentPreview = content.preview && canPreview(account, dialogId, topicId, channelHint);
                    if (banner != null && banner.replaceMessage(account, owner, loginSession, dialogId, topicId, content.messageId,
                            content.title, content.text, contentPreview, delivery)
                            || show(new Banner(host.get(), account, owner, loginSession, dialogId, topicId, content.messageId,
                            content.title, content.text, contentPreview, false, delivery))) {
                        handled = true;
                        delivery.presented = banner != null && banner.delivery == delivery;
                        if (delivery.presented) {
                            delivery.receivedIn.lastPresented = offerNumber;
                            banner.boundContent = content;
                        }
                        if (key != null) recent.put(key, new RecentDelivery(now, delivery));
                        while (recent.size() > 64) recent.remove(recent.keySet().iterator().next());
                    }
                } catch (RuntimeException e) {
                    removeCurrent();
                    if (BuildVars.LOGS_ENABLED) FileLog.e(e);
                } finally {
                    if (!deferred) completion.accept(handled);
                }
            }
        };
        return ApplicationLoader.applicationHandler != null && ApplicationLoader.applicationHandler.post(present);
    }

    public static void preview() {
        LaunchActivity activity = host.get();
        int account = UserConfig.selectedAccount;
        long owner = UserConfig.getInstance(account).getClientUserId();
        if (!allowed(account, owner, 0, 0, true)) return;
        final long loginSession = session(account), hostGeneration = generation, request = ++previewRequest;
        final long deadline = SystemClock.elapsedRealtime() + 4000;
        final BaseFragment source = LaunchActivity.getLastFragmentIncludeMainTabs();
        Runnable present = new Runnable() {
            @Override public void run() {
                if (request != previewRequest || hostGeneration != generation || host.get() != activity
                        || UserConfig.selectedAccount != account || !isCurrent(account, owner, loginSession)
                        || !allowed(account, owner, 0, 0, true) || SystemClock.elapsedRealtime() >= deadline
                        || LaunchActivity.getLastFragmentIncludeMainTabs() != source) return;
                if (presentationBusy()) {
                    AndroidUtilities.runOnUIThread(this, 32);
                    return;
                }
                if (banner != null && banner.sample && banner.sameConversation(account, owner, loginSession, 0, 0)
                        && banner.slot != null && banner.isAttachedToWindow() && banner.slot.panel == resolvePanel()) {
                    banner.resetReadingTime();
                    return;
                }
                show(new Banner(activity, account, owner, loginSession, 0, 0, 0, getString(R.string.AppName),
                        getString(R.string.NM_InAppNotificationsSample), true, true, null));
            }
        };
        AndroidUtilities.runOnUIThread(present);
    }

    private static boolean presentationBusy() {
        return presentationBusy(false);
    }

    private static boolean presentationBusy(boolean replace) {
        return navigationRunning(LaunchActivity.getLastFragmentIncludeMainTabs())
                || banner != null && (banner.touching || banner.opening
                || !replace && (banner.closing || banner.pullAnimator != null));
    }

    private static boolean recordingRoundVideo() {
        if (!(LaunchActivity.getLastFragmentIncludeMainTabs() instanceof ChatActivity chat)) return false;
        final var composer = chat.getChatActivityEnterView();
        return composer != null && composer.isRecordingAudioVideo() && composer.isInVideoMode();
    }

    private static boolean archivePullGestureInProgress() {
        BaseFragment fragment = LaunchActivity.getLastFragmentIncludeMainTabs();
        return fragment instanceof DialogsActivity
                && ((DialogsActivity) fragment).isArchivePullGestureInProgress();
    }

    private static boolean allowed(int account, long owner, long dialogId, long topicId, boolean sample) {
        LaunchActivity activity = host.get();
        if (activity == null || !mayRemain(account, owner, dialogId, topicId, sample)) return false;
        if (quotePanel.get() != null) {
            return !sample && currentQuotePanel(LaunchActivity.getLastFragmentIncludeMainTabs()) != null;
        }
        return focused && activity.hasWindowFocus();
    }

    private static boolean mayRemain(int account, long owner, long dialogId, long topicId, boolean sample) {
        return isHostVisible() && mayKeepContent(account, owner, dialogId, topicId, sample);
    }

    private static boolean mayKeepContent(int account, long owner, long dialogId, long topicId, boolean sample) {
        if (!UserConfig.isValidAccount(account)
                || !UserConfig.getInstance(account).isClientActivated()
                || UserConfig.getInstance(account).getClientUserId() != owner) return false;
        if (sample) return true;
        if (!SharedConfig.showNotificationsForAllAccounts && account != UserConfig.selectedAccount) return false;
        if (!MessagesController.getNotificationsSettings(account).getBoolean("EnableInAppPopup", true)) return false;
        if (!channelAccessAllowed(account, dialogId) || ChatsPasswordHelper.isChatLocked(account, dialogId)) return false;
        if (AppConfig.askBiometricsToOpenArchive) {
            TLGen_Dialog dialog = MessagesController.getInstance(account).dialogs_dict.get(dialogId);
            if (dialog == null || dialog.folder_id == 1) return false;
        }
        BaseFragment fragment = LaunchActivity.getLastFragmentIncludeMainTabs();
        return !(fragment instanceof ChatActivity chat && chat.getCurrentAccount() == account
                && chat.getChatMode() == ChatActivity.MODE_DEFAULT && chat.getDialogId() == dialogId
                && (!MessagesController.getInstance(account).isForum(dialogId) || chat.getTopicId() == topicId));
    }

    private static boolean mayRetain(Banner value) {
        return value == null || AppConfig.inAppNotifications && !SharedConfig.appLocked
                && !SharedConfig.isWaitingForPasscodeEnter && !AndroidUtilities.needShowPasscode()
                && (value.delivery == null || value.delivery.isActive() && value.delivery.canRetainPrivacy())
                && isCurrent(value.account, value.owner, value.loginSession)
                && mayKeepContent(value.account, value.owner, value.dialogId, value.topicId, value.sample)
                && (value.sample || canNotifyDelivery(value.account, value.dialogId, value.topicId, value.delivery))
                && (value.sample || !value.preview || canPreview(value.account, value.dialogId, value.topicId, value.delivery == null ? null : value.delivery.channelHint));
    }

    private static void pruneRetainedBanners() {
        if (!mayRetain(banner)) {
            Banner previous = banner;
            banner = null;
            remove(previous);
        }
        if (!mayRetain(retiringBanner)) {
            Banner previous = retiringBanner;
            retiringBanner = null;
            remove(previous);
        }
    }

    private static boolean show(Banner next) {
        LaunchActivity activity = host.get();
        AnimatedLinearLayout panel = resolvePanel(next);
        if (next.delivery != null && !next.delivery.isActive()
                || !next.sample && !canNotifyDelivery(next.account, next.dialogId, next.topicId, next.delivery)
                || activity == null || panel == null || !isCurrent(next.account, next.owner, next.loginSession)
                || !allowed(next.account, next.owner, next.dialogId, next.topicId, next.sample)) return false;
        boolean animate = motionEnabled();
        boolean continuing = animate && banner == null && retiringBanner != null && retiringBanner.inListPanel()
                && retiringBanner.slot.panel == panel && mayRetain(retiringBanner);
        if (!continuing) {
            remove(retiringBanner);
            retiringBanner = banner;
        }
        if (retiringBanner != null && retiringBanner.inListPanel() && retiringBanner.getAlpha() == 0f
                && retiringBanner.getMeasuredHeight() == 0) {
            Banner old = retiringBanner;
            retiringBanner = null;
            remove(old);
        }
        if (animate && retiringBanner != null) {
            Banner old = retiringBanner;
            if (old.delivery != null) old.delivery.retiring = true;
            old.closing = true;
            old.cancelExpansion();
            old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            old.removeCallbacks(old.watch);
            old.animate().cancel();
            old.animate().alpha(0).setDuration(230)
                    .setInterpolator(CubicBezierInterpolator.EASE_BOTH)
                    .withEndAction(() -> {
                        if (retiringBanner == old) {
                            retiringBanner = null;
                            remove(old);
                        }
                    }).start();
        }
        banner = next;
        next.slidingIn = animate && panel instanceof NotificationInlinePanel inline && !inline.isOverlay()
                && retiringBanner == null && (panel.getLayoutVisibility() <= 0f
                || next.screen != null
                && next.screen.getExistingInAppNotificationPanel() == panel);
        if (animate) next.setAlpha(next.slidingIn ? panel.getLayoutVisibility()
                : continuing && retiringBanner != null ? 1f - retiringBanner.getAlpha() : 0f);
        if (animate && !next.slidingIn) {
            next.setTranslationY(-dp(8));
            next.setScaleX(.97f);
            next.setScaleY(.97f);
        }
        next.quoteHosted = panel == quotePanel.get();
        Slot.obtain(panel).attach(next);
        if (!animate && retiringBanner != null) {
            Banner old = retiringBanner;
            retiringBanner = null;
            remove(old);
        }

        if (next.slidingIn) {
            next.animate().alpha(1f).setDuration(300).setInterpolator(CubicBezierInterpolator.DEFAULT).start();
        } else if (animate) {
            next.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setDuration(360)
                    .setInterpolator(CubicBezierInterpolator.Emphasized).start();
        }
        next.postOnAnimation(() -> {
            if (banner == next && !next.opening && !next.closing
                    && (!isHostVisible() || !mayRetain(next) || !next.hasCurrentQuoteHost())) {
                removeCurrent();
            }
        });
        next.postDelayed(next.watch, 250);
        return true;
    }

    public static void dismiss() {
        generation++;
        removeCurrent();
    }

    public static Runnable captureCurrentDismissal() {
        final Banner current = banner;
        final Banner retiring = retiringBanner;
        final Delivery delivery = current == null ? null : current.delivery;
        final int message = current == null ? 0 : current.messageId;
        final long revision = current == null ? 0 : current.contentRevision;
        return () -> {
            if (current != null && banner == current && current.delivery == delivery
                    && current.messageId == message && current.contentRevision == revision) {
                banner = null;
                remove(current);
            }
            if (retiring != null && retiringBanner == retiring) {
                retiringBanner = null;
                remove(retiring);
            }
        };
    }

    private static void removeCurrent() {
        Banner old = banner;
        banner = null;
        remove(old);
        old = retiringBanner;
        retiringBanner = null;
        remove(old);
    }

    private static void remove(Banner old) {
        if (old == null) return;
        if (old.delivery != null) old.delivery.retiring = false;
        old.closing = true;
        old.touching = false;
        old.navigationRequestCurrent = null;
        old.setPressed(false);
        old.cancelExpansion();
        old.cancelContentTransition();
        old.removeCallbacks(old.watch);
        old.animate().cancel();
        old.animate().withEndAction(null);
        if (old.slot != null) old.slot.release(old);
        else if (old.getParent() instanceof ViewGroup) {
            ((ViewGroup) old.getParent()).removeView(old);
        }
        old.opening = false;
    }

    private static void bindAvatar(BackupImageView avatar, int account, long dialogId,
                                   String heading, boolean preview, boolean sample) {
        avatar.getImageReceiver().setCurrentAccount(account);
        avatar.getImageReceiver().setCrossfadeDuration(180);
        avatar.getImageReceiver().setForceCrossfade(avatar.isAttachedToWindow());
        avatar.getImageReceiver().setCrossfadeWithOldImage(true);
        TLObject peer = preview && !sample ? dialogId > 0
                ? MessagesController.getInstance(account).getUser(dialogId)
                : MessagesController.getInstance(account).getChat(-dialogId) : null;
        avatar.setRoundRadius(AppConfig.avatarRadiusPx(dp(36), peer instanceof TLGen_Chat chat && ChatObject.isForum(chat)));
        AvatarDrawable placeholder = new AvatarDrawable();
        if (peer != null) {
            placeholder.setInfo(account, peer);
            avatar.setImage(ImageLocation.getForUserOrChat(account, peer,
                    ImageLocation.TYPE_SMALL), "50_50", placeholder, 0, peer);
        } else {
            String name = preview && heading != null && !heading.trim().isEmpty()
                    ? heading : getString(R.string.AppName);
            placeholder.setInfo(preview && !sample ? dialogId : 0, name, null);
            avatar.setImageDrawable(placeholder);
        }
    }

    private static final class Banner extends FrameLayout implements ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnDrawListener {
        private final BaseFragment screen = LaunchActivity.getLastFragmentIncludeMainTabs();
        private boolean quoteHosted;

        boolean hasCurrentQuoteHost() {
            return !quoteHosted || slot != null && slot.panel == currentQuotePanel(LaunchActivity.getLastFragmentIncludeMainTabs());
        }
        final int account;
        int messageId;
        long contentRevision;
        final long owner, loginSession, dialogId, topicId;
        final boolean preview, sample;
        Delivery delivery;
        private Delivery inlineFrameOwner;
        Content boundContent;
        Slot slot;
        boolean moving;
        private static final long COMPACT_READ_MS = 5000;
        private static final long EXPANDED_READ_MS = 8000;
        private static final long MAX_FRAME_WAIT_MS = 30_000;
        private enum ReadingState { WAITING_FOR_FRAME, READING, HELD }
        private long remainingReadMs = COMPACT_READ_MS;
        private long readingStateSince = SystemClock.elapsedRealtime();
        private ReadingState readingState = ReadingState.WAITING_FOR_FRAME;
        private final Rect readingBounds = new Rect();
        boolean touching, closing, dragged, opening;
        boolean expanded, multiplePointers, verticalDrag;
        BooleanSupplier navigationRequestCurrent;
        float expansion, downExpansion, downTranslation;
        int collapsedHeight, expandedHeight;
        int retainedExpandedHeight;
        NotificationTitleView title;
        TextView body, expandedBody;
        BackupImageView avatar;
        NotificationTextLayout text;
        FrameLayout bodies;
        String avatarHeading;
        String boundAvatarHeading;
        long avatarPhotoId = Long.MIN_VALUE, avatarVolumeId;
        int avatarDcId, avatarLocalId;
        boolean avatarPeerAvailable;
        ValueAnimator pullAnimator;
        Runnable waitingForRelease;
        VelocityTracker velocityTracker;
        float releaseVelocity;
        float pullOffset;
        boolean slidingIn;
        boolean caughtEntrance;
        int replacementExtra;
        float gestureExpansion, gestureOffset;
        boolean gestureFramePending;
        long gestureFrameTime, dragStartTime;
        final Runnable gestureFrame = new Runnable() {
            @Override public void run() {
                if (!gestureFramePending) return;
                gestureFramePending = false;
                if (!touching || closing || opening) return;
                long now = SystemClock.uptimeMillis();
                float ramp = Math.min(1f, (now - dragStartTime) / 64f);
                float follow = 1f - (float) Math.exp(-Math.min(32, Math.max(1, now - gestureFrameTime)) * ramp / 18f);
                gestureFrameTime = now;
                float nextExpansion = expansion + (gestureExpansion - expansion) * follow;
                float nextOffset = pullOffset + (gestureOffset - pullOffset) * follow;
                boolean settled = !motionEnabled() || Math.abs(nextExpansion - gestureExpansion) * Math.max(1, expandedHeight - collapsedHeight) < .5f
                        && Math.abs(nextOffset - gestureOffset) < .5f;
                setExpansion(settled ? gestureExpansion : nextExpansion);
                setPullOffset(settled ? gestureOffset : nextOffset);
                setAlpha(Math.max(.2f, 1f + Math.min(0, pullOffset) / Math.max(1, getHeight())));
                if (!settled) {
                    gestureFramePending = true;
                    postOnAnimation(this);
                }
            }
        };
        final NotificationGlassSurface surface;
        final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Rect visibleFrame = new Rect();
        final int[] viewportLocation = new int[2];
        int measuredAvailableHeight;
        private boolean suspended;
        private boolean checkHeightBeforeDraw;
        int viewportWidth = -1, viewportHeight, viewportTop, viewportInset;
        float downX, downY;
        final int slop;
        final Runnable watch = new Runnable() {
            @Override public void run() {
                removeCallbacks(this);
                if (banner != Banner.this || closing) {
                    return;
                }
                if (delivery != null && (!delivery.isActive() || !delivery.canRetainPrivacy())
                        || !isCurrent(account, owner, loginSession) || !mayRemain(account, owner, dialogId, topicId, sample)
                        || !sample && !canNotifyDelivery(account, dialogId, topicId, delivery)
                        || !sample && preview && !canPreview(account, dialogId, topicId, delivery == null ? null : delivery.channelHint)) {

                    removeCurrent();
                } else if (updateReadingClock(false)) {
                    hide();
                } else {
                    refreshDeliveryContent();
                    refreshAvatar();
                    refreshTitleBadge();
                    followScreen();
                    postDelayed(this, 250);
                }
            }
        };

        Banner(LaunchActivity activity, int account, long owner, long loginSession, long dialogId, long topicId, int messageId,
               String heading, String message, boolean preview, boolean sample, Delivery delivery) {
            super(activity);
            this.account = account; this.owner = owner; this.dialogId = dialogId;
            this.loginSession = loginSession;
            this.delivery = delivery;
            avatarHeading = heading;
            this.topicId = topicId; this.messageId = messageId; this.preview = preview; this.sample = sample;
            slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            setMinimumHeight(dp(68));
            setPadding(0, dp(12), 0, dp(12));
            surface = new NotificationGlassSurface(this);
            animate().setUpdateListener(animation -> {
                if (slot != null) {
                    if (slidingIn) slot.requestLayout();
                    if (this == retiringBanner && slot.replacementProgress >= 0) {
                        slot.replacementProgress = animation.getAnimatedFraction();
                        if (banner == null || getMeasuredHeight() != banner.getMeasuredHeight() || pullOffset != banner.pullOffset
                                || slot.getMeasuredHeight() != banner.getMeasuredHeight()) {
                            slot.requestLayout();
                        }
                    }
                    slot.invalidate();
                }
            });
            setForeground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
            setClipToOutline(true);
            setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

            avatar = new BackupImageView(activity);
            refreshAvatar();
            LayoutParams avatarParams = LayoutHelper.createFrame(36, 36, Gravity.START | Gravity.TOP);
            avatarParams.setMarginStart(dp(10));
            addView(avatar, avatarParams);
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

            text = new NotificationTextLayout(activity);
            text.setOrientation(LinearLayout.VERTICAL);
            LayoutParams textParams = LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP);
            textParams.setMarginStart(dp(58)); textParams.setMarginEnd(dp(14));
            addView(text, textParams);
            title = new NotificationTitleView(activity);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setIncludeFontPadding(false);
            title.setMinimumHeight(dp(20));
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
            title.setTextDirection(LocaleController.isRTL ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            text.addView(title);
            refreshTitleBadge();
            body = label(activity, 14, 1);
            body.setSingleLine(true);
            final String displayMessage = preview ? message : getString(R.string.NotificationHiddenMessage);
            body.setText(compactPreview(displayMessage));
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            bodyParams.topMargin = dp(3);
            bodies = new FrameLayout(activity);
            bodies.addView(body, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            expandedBody = label(activity, 14, 8);
            expandedBody.setText(displayMessage);
            updateTextColors();
            expandedBody.setAlpha(0f);
            expandedBody.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            bodies.addView(expandedBody, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            text.addView(bodies, bodyParams);
            setOnClickListener(v -> animateOpenChat());
        }

        private void updateTextColors() {
            int primary = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
            int secondary = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
            if (title.getCurrentTextColor() != primary) title.setTextColor(primary);
            if (body.getCurrentTextColor() != secondary) body.setTextColor(secondary);
            if (expandedBody.getCurrentTextColor() != secondary) expandedBody.setTextColor(secondary);
        }

        private final class NotificationTextLayout extends LinearLayout {
            final MessagePreviewCrossfade crossfade =
                    new MessagePreviewCrossfade(this, this::onCrossfadeFrame);
            int retainedHeight;
            int naturalHeight;
            private Delivery outgoing;
            private boolean updatingContent;

            NotificationTextLayout(LaunchActivity activity) {
                super(activity);
            }

            private boolean valid(Delivery value) {
                return value == null || value.isActive() && value.canRetainPrivacy();
            }

            private void dropRevokedContent() {
                if (!valid(outgoing)) crossfade.finish();
            }

            void capture(Delivery previous) {
                if (!valid(previous)) {
                    crossfade.finish();
                    return;
                }
                dropRevokedContent();
                if (previous != delivery && outgoing != null) crossfade.finish();
                Delivery source = previous == delivery ? outgoing : previous;
                retainedHeight = getHeight();
                retainedExpandedHeight = expandedHeight;
                crossfade.capture(this::drawContent);
                if (source != null && crossfade.isRunning()) {
                    outgoing = source;
                    source.retiring = true;
                }
            }

            private void onCrossfadeFrame() {
                if (outgoing != null && !crossfade.isRunning()) {
                    outgoing.retiring = false;
                    outgoing = null;
                }
                if (expansion > 0f || !crossfade.isRunning()) {
                    if (slot != null && banner == Banner.this && !closing && !opening) {
                        slot.directResize = slot.getChildCount() == 1;
                    }
                    requestLayout();
                }
            }

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                naturalHeight = getMeasuredHeight();
                if (crossfade.isRunning()) {
                    setMeasuredDimension(getMeasuredWidth(), Math.max(getMeasuredHeight(), retainedHeight));
                }
            }

            private void drawContent(Canvas canvas) {
                super.dispatchDraw(canvas);
            }

            @Override protected void dispatchDraw(Canvas canvas) {
                dropRevokedContent();
                if (crossfade.isRunning() && !motionEnabled()) crossfade.finish();
                crossfade.draw(canvas, this::drawContent);
            }

            @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                if (w != oldw) crossfade.finish();
            }

            @Override protected void onDetachedFromWindow() {
                crossfade.finish();
                super.onDetachedFromWindow();
            }
        }

        private TextView label(LaunchActivity context, int size, int lines) {
            TextView view = new TextView(context);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
            view.setIncludeFontPadding(false);
            view.setMaxLines(lines);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setGravity(Gravity.START);
            return view;
        }

        void refreshDeliveryContent() {
            Content content = delivery == null ? null : delivery.getContent();
            if (content == null || content == boundContent || touching || opening || closing || banner != this) return;
            if (!mayRetain(this)) {
                removeCurrent();
                return;
            }
            if (preview != content.preview) {
                removeCurrent();
                return;
            }
            if (replaceMessage(account, owner, loginSession, dialogId, topicId, content.messageId,
                    content.title, content.text, content.preview, delivery)) boundContent = content;
        }

        boolean sameConversation(int account, long owner, long loginSession, long dialogId, long topicId) {
            return this.account == account && this.owner == owner && this.loginSession == loginSession
                    && this.dialogId == dialogId && this.topicId == topicId;
        }

        boolean replaceMessage(int account, long owner, long loginSession, long dialogId, long topicId, int messageId,
                               String heading, String message, boolean preview, Delivery delivery) {
            if (sample || closing || opening || touching || banner != this || this.preview != preview
                    || !sameConversation(account, owner, loginSession, dialogId, topicId)) return false;
            if (slot == null || !isAttachedToWindow() || slot.panel != resolvePanel()) return false;
            if (this.messageId > 0 && messageId > 0 && messageId < this.messageId
                    && (this.delivery == null || this.delivery.isActive())) return true;
            contentRevision++;
            Delivery previous = this.delivery;
            this.delivery = delivery;
            this.messageId = messageId;
            avatarHeading = heading;
            String name = preview ? heading : getString(R.string.AppName);
            replaceText(name, preview ? message : getString(R.string.NotificationHiddenMessage), previous);
            refreshAvatar();
            refreshTitleBadge();
            if (delivery == null || !delivery.hasVisibleFrame()) resetReadingTime();
            return true;
        }

        void replaceText(String name, String message, Delivery previous) {
            if (TextUtils.equals(title.senderName, name) && TextUtils.equals(expandedBody.getText(), message)) return;
            if (motionEnabled() && text.isShown() && text.isAttachedToWindow()) {
                text.capture(previous);
            } else {
                text.crossfade.finish();
            }
            if (slot != null) slot.directResize = slot.getChildCount() == 1;
            text.updatingContent = true;
            try {
                refreshTitleBadge();
            } finally {
                text.updatingContent = false;
            }
            body.setText(compactPreview(message));
            expandedBody.setText(message);
        }

        private static String compactPreview(String message) {
            if (message == null || message.isEmpty()) return message;
            final StringBuilder result = new StringBuilder(message.length());
            boolean space = false;
            for (int i = 0; i < message.length(); i++) {
                final char value = message.charAt(i);
                if (Character.isWhitespace(value) || Character.isSpaceChar(value)) {
                    space = result.length() > 0;
                } else {
                    if (space) result.append(' ');
                    result.append(value);
                    space = false;
                }
            }
            return result.toString();
        }

        private void refreshTitleBadge() {
            if (title == null) return;
            TLObject peer = preview && !sample ? dialogId > 0
                    ? MessagesController.getInstance(account).getUser(dialogId)
                    : dialogId < 0 ? MessagesController.getInstance(account).getChat(-dialogId) : null : null;
            TLGen_User recipient = null;
            if (preview && !sample && account != UserConfig.selectedAccount) {
                recipient = MessagesController.getInstance(account).getUser(owner);
                if (recipient == null) recipient = UserConfig.getInstance(account).getCurrentUser();
                if (recipient != null && recipient.id != owner) recipient = null;
            }
            long senderId = titleBadgeDocumentId(peer);
            long recipientId = titleBadgeDocumentId(recipient);
            title.setNames(preview ? avatarHeading : getString(R.string.AppName), senderId, titlePremiumStar(peer, senderId),
                    titleHasCustomBadge(peer), recipient == null ? null : UserObject.getFirstName(recipient),
                    recipientId, titlePremiumStar(recipient, recipientId), titleHasCustomBadge(recipient));
        }

        private boolean titleHasCustomBadge(TLObject peer) {
            if (peer == null) return false;
            BadgeDTO badge =
                    BadgesController.getInstance().i(peer);
            return badge != null && badge.getDocumentId() != 0;
        }

        private boolean titlePremiumStar(TLObject peer, long documentId) {
            return documentId == 0 && !AppConfig.disablePremiumStatuses && peer instanceof TLGen_User
                    && MessagesController.getInstance(account).isPremiumUser((TLGen_User) peer);
        }

        private long titleBadgeDocumentId(TLObject peer) {
            if (peer == null) return 0;
            BadgeDTO badge =
                    BadgesController.getInstance().i(peer);
            long documentId = badge != null ? badge.getDocumentId() : 0;

            if (AppConfig.disablePremiumStatuses) return documentId;
            if (documentId == 0 && peer instanceof TLGen_User) {
                Long statusId = UserObject.getEmojiStatusDocumentId((TLGen_User) peer);
                documentId = statusId == null ? 0 : statusId;
            } else if (documentId == 0 && peer instanceof TLGen_Chat) {
                Long statusId = UserObject.getEmojiStatusDocumentId(((TLGen_Chat) peer).emoji_status);
                documentId = statusId == null ? 0 : statusId;
            }
            return documentId;
        }

        private final class NotificationTitleView extends TextView {
            private final SwapAnimatedEmojiDrawable senderBadge;
            private final SwapAnimatedEmojiDrawable recipientBadge;
            private String senderName, recipientName;
            private long senderDocumentId, recipientDocumentId;
            private boolean senderPremiumStar, recipientPremiumStar;
            private boolean senderParticles, recipientParticles;
            private boolean boundRtl;

            NotificationTitleView(LaunchActivity activity) {
                super(activity);
                senderBadge = new SwapAnimatedEmojiDrawable(this, dp(18));
                recipientBadge = new SwapAnimatedEmojiDrawable(this, dp(18));

                senderBadge.setCurrentAccount(account);
                recipientBadge.setCurrentAccount(account);
            }

            void setNames(String sender, long senderId, boolean senderStar, boolean senderHasParticles,
                    String recipient, long recipientId, boolean recipientStar, boolean recipientHasParticles) {
                if (TextUtils.isEmpty(sender)) sender = getString(R.string.AppName);
                if (TextUtils.isEmpty(recipient)) {
                    recipient = null;
                    recipientId = 0;
                    recipientStar = false;
                    recipientHasParticles = false;
                }
                boolean rtl = LocaleController.isRTL;
                if (TextUtils.equals(senderName, sender) && TextUtils.equals(recipientName, recipient)
                        && senderDocumentId == senderId && recipientDocumentId == recipientId
                        && senderPremiumStar == senderStar && recipientPremiumStar == recipientStar
                        && senderParticles == senderHasParticles && recipientParticles == recipientHasParticles
                        && boundRtl == rtl) return;
                boolean animate = motionEnabled() && isAttachedToWindow() && isShown();
                if (!text.updatingContent) {
                    if (animate) text.capture(delivery);
                    else text.crossfade.finish();
                }
                if (slot != null) slot.directResize = false;
                senderName = sender;
                recipientName = recipient;
                senderDocumentId = senderId;
                recipientDocumentId = recipientId;
                senderPremiumStar = senderStar;
                recipientPremiumStar = recipientStar;
                senderParticles = senderHasParticles;
                recipientParticles = recipientHasParticles;
                boundRtl = rtl;

                if (senderStar) {
                    senderBadge.set(PremiumGradient.getInstance().premiumStarDrawableMini, animate);
                } else {
                    senderBadge.set(senderId, animate && senderId != 0);
                }
                if (recipientStar) {
                    recipientBadge.set(PremiumGradient.getInstance().premiumStarDrawableMini, animate);
                } else {
                    recipientBadge.set(recipientId, animate && recipientId != 0);
                }
                senderBadge.setParticles(senderHasParticles, animate && senderId != 0);
                recipientBadge.setParticles(recipientHasParticles, animate && recipientId != 0);
                SpannableStringBuilder value = new SpannableStringBuilder();
                appendPerson(value, sender, senderId != 0 || senderStar, senderBadge);
                if (recipient != null) {
                    value.append(" · ");
                    appendPerson(value, recipient, recipientId != 0 || recipientStar, recipientBadge);
                }
                setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
                setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
                setText(value);
            }

            private void appendPerson(SpannableStringBuilder value, String name, boolean hasBadge,
                                      SwapAnimatedEmojiDrawable badge) {
                TextDirectionHeuristic direction = boundRtl ? TextDirectionHeuristics.FIRSTSTRONG_RTL
                        : TextDirectionHeuristics.FIRSTSTRONG_LTR;
                SpannableStringBuilder person = new SpannableStringBuilder(name);
                if (hasBadge) {
                    int start = person.length();
                    person.append('\uFFFC');
                    person.setSpan(new TitleBadgeSpan(badge, direction.isRtl(name, 0, name.length())),
                            start, person.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }

                value.append(BidiFormatter.getInstance(boundRtl).unicodeWrap(person, direction));
            }

            @Override protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                senderBadge.attach();
                recipientBadge.attach();
            }

            @Override protected void onDetachedFromWindow() {
                senderBadge.detach();
                recipientBadge.detach();
                super.onDetachedFromWindow();
            }

            private final class TitleBadgeSpan extends ReplacementSpan {
                private final SwapAnimatedEmojiDrawable badge;
                private final boolean rtl;

                TitleBadgeSpan(SwapAnimatedEmojiDrawable badge, boolean rtl) {
                    this.badge = badge;
                    this.rtl = rtl;
                }

                @Override public int getSize(Paint paint, CharSequence value, int start, int end, Paint.FontMetricsInt fm) {

                    if (start >= end || value.charAt(start) != '\uFFFC') {
                        return (int) Math.ceil(paint.measureText(value, start, end));
                    }
                    return dp(22);
                }

                @Override public void draw(Canvas canvas, CharSequence value, int start, int end, float x,
                                           int top, int y, int bottom, Paint paint) {
                    if (start >= end || value.charAt(start) != '\uFFFC') {
                        canvas.drawText(value, start, end, x, y, paint);
                        return;
                    }
                    int size = dp(18);
                    int left = Math.round(x) + (rtl ? 0 : dp(4));
                    int badgeTop = y + (paint.getFontMetricsInt().ascent + paint.getFontMetricsInt().descent - size) / 2;
                    badge.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
                    badge.setBounds(left, badgeTop, left + size, badgeTop + size);
                    badge.draw(canvas);
                }
            }
        }

        void cancelContentTransition() {
            text.crossfade.finish();
        }

        private void refreshAvatar() {
            TLObject peer = preview && !sample ? dialogId > 0
                    ? MessagesController.getInstance(account).getUser(dialogId)
                    : MessagesController.getInstance(account).getChat(-dialogId) : null;
            long photoId = 0;
            int dcId = 0;
            TLRPC.FileLocation location = null;
            if (peer instanceof TLGen_User && ((TLGen_User) peer).photo != null) {
                TLRPC.UserProfilePhoto photo = ((TLGen_User) peer).photo;
                photoId = photo.photo_id;
                dcId = photo.dc_id;
                location = photo.photo_small;
            } else if (peer instanceof TLGen_Chat && ((TLGen_Chat) peer).photo != null) {
                TLRPC.ChatPhoto photo = ((TLGen_Chat) peer).photo;
                photoId = photo.photo_id;
                dcId = photo.dc_id;
                location = photo.photo_small;
            }
            long volumeId = location == null ? 0 : location.volume_id;
            int localId = location == null ? 0 : location.local_id;
            boolean available = peer != null;
            if (photoId == avatarPhotoId && dcId == avatarDcId && volumeId == avatarVolumeId
                    && localId == avatarLocalId && available == avatarPeerAvailable
                    && TextUtils.equals(avatarHeading, boundAvatarHeading)) return;
            avatarPhotoId = photoId;
            avatarDcId = dcId;
            avatarVolumeId = volumeId;
            avatarLocalId = localId;
            avatarPeerAvailable = available;
            boundAvatarHeading = avatarHeading;
            bindAvatar(avatar, account, dialogId, avatarHeading, preview, sample);
        }

        private void followScreen() {
            if (touching || closing || opening || contentGesture) {
                return;
            }
            BaseFragment fragment = LaunchActivity.getLastFragmentIncludeMainTabs();
            if (navigationRunning(fragment)) {
                return;
            }
            AnimatedLinearLayout next = resolvePanel(this, slot == null ? null : slot.panel);
            if (next == null) { hide(); return; }
            if (slot != null && slot.panel == next) {
                return;
            }
            if (slot != null && slot.panel != next) {
                removeCurrent();
                return;
            }
            moving = true;
            try {
                if (slot != null) slot.release(this);
                Slot.obtain(next).attach(this);
            } finally { moving = false; }
            settleExpansion(expanded);
            if (motionEnabled()) {
                setAlpha(0f);
                animate().alpha(1f).setDuration(180).start();
            }
        }

        private boolean inListPanel() {
            return screen != null && slot != null
                    && slot.panel instanceof NotificationInlinePanel inline && !inline.isOverlay()
                    && screen.getExistingInAppNotificationPanel() == inline && screen == LaunchActivity.getLastFragmentIncludeMainTabs();
        }

        private boolean inTopPanel() {
            return slot != null && (slot.panel instanceof ChatActivityTopPanelLayout || slot.panel instanceof DialogsActivityTopPanelLayout);
        }

        int availableHeight() {
            View root = getRootView();
            root.getLocationOnScreen(viewportLocation);
            int bottom = viewportLocation[1] + root.getHeight();
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(this);
            int inset = insets == null ? 0 : insets.getInsets(WindowInsetsCompat.Type.ime() | WindowInsetsCompatibility.systemBars()).bottom;
            if (viewportWidth != root.getWidth() || viewportHeight != root.getHeight()
                    || viewportTop != viewportLocation[1] || viewportInset != inset) {
                viewportWidth = root.getWidth();
                viewportHeight = root.getHeight();
                viewportTop = viewportLocation[1];
                viewportInset = inset;
                getWindowVisibleDisplayFrame(visibleFrame);
            }
            if (!visibleFrame.isEmpty()) bottom = Math.min(bottom, visibleFrame.bottom);
            else bottom -= inset;
            if (slot != null && slot.panel instanceof NotificationInlinePanel) {
                NotificationInlinePanel inline = (NotificationInlinePanel) slot.panel;
                if (inline.isOverlay() && inline.getParent() instanceof View) {
                    ((View) inline.getParent()).getLocationOnScreen(viewportLocation);
                    return inline.getAvailableContentHeight(bottom - viewportLocation[1]);
                }
            }
            if (inTopPanel()) {
                final AnimatedLinearLayout panel = slot.panel;
                panel.getLocationOnScreen(viewportLocation);
                int siblings = Math.max(0, panel.getSumHeightOfAllVisibleChild()
                        - (panel.isViewVisible(slot) ? slot.getMeasuredHeight() : 0));
                if (siblings > 0) siblings += dp(8);
                return Math.max(0, bottom - viewportLocation[1] - panel.getPaddingTop() - siblings - dp(64));
            }
            View anchor = slot != null ? slot : this;
            anchor.getLocationOnScreen(viewportLocation);
            return Math.max(dp(68), bottom - viewportLocation[1] - dp(64));
        }

        private int bannerWidth(int available) {
            return Math.min(dp(isLandscapePhone() ? 400 : 560), available);
        }

        private int expandedLines(int room) {
            int bodyLimit = Math.min(dp(220), room - getPaddingTop() - getPaddingBottom() - title.getMeasuredHeight() - dp(3));
            return Math.max(1, Math.min(8, bodyLimit / Math.max(1, expandedBody.getLineHeight())));
        }

        @Override protected void onMeasure(int w, int h) {
            int width = bannerWidth(MeasureSpec.getSize(w));
            measuredAvailableHeight = availableHeight();
            setTextSlotHeight(title, LayoutHelper.WRAP_CONTENT);
            setTextSlotHeight(body, LayoutHelper.WRAP_CONTENT);
            int widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            int heightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            super.onMeasure(widthSpec, heightSpec);
            int lines = expandedLines(measuredAvailableHeight);
            if (expandedBody.getMaxLines() != lines) {
                expandedBody.setMaxLines(lines);
                super.onMeasure(widthSpec, heightSpec);
            }
            if (!closing && !opening || collapsedHeight <= 0) {
                expandedHeight = Math.max(getMinimumHeight(), getPaddingTop() + getPaddingBottom()
                    + Math.max(avatar.getMeasuredHeight(), text.naturalHeight));
                collapsedHeight = Math.max(getMinimumHeight(), getPaddingTop() + getPaddingBottom()
                    + Math.max(avatar.getMeasuredHeight(), getCollapsedTextHeight()));
                expandedHeight = Math.max(collapsedHeight, expandedHeight);
                if (text.crossfade.isRunning()) {
                    float progress = text.crossfade.getProgress();
                    expandedHeight = Math.round(retainedExpandedHeight + (expandedHeight - retainedExpandedHeight) * progress);
                    expandedHeight = Math.max(collapsedHeight, expandedHeight);
                }
                if (preview && expandedBody.getLineCount() > 1) {
                    expandedHeight = Math.max(expandedHeight, collapsedHeight + dp(1));
                }
                expandedHeight = Math.min(expandedHeight, Math.max(collapsedHeight, measuredAvailableHeight));
            }
            setMeasuredDimension(getMeasuredWidth(), replacementExtra
                    + Math.round(collapsedHeight + (expandedHeight - collapsedHeight) * expansion));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            int contentHeight = collapsedHeight - getPaddingTop() - getPaddingBottom();
            centerCollapsedContent(avatar, contentHeight, avatar.getMeasuredHeight());

            int textOffset = Math.round(Math.max(0, (contentHeight - getCollapsedTextHeight()) / 2f) * (1f - expansion));
            text.offsetTopAndBottom(getPaddingTop() + textOffset - text.getTop());
            checkHeightBeforeDraw = true;
        }

        private int getCollapsedTextHeight() {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) bodies.getLayoutParams();
            return text.getPaddingTop() + title.getMeasuredHeight() + params.topMargin
                    + body.getMeasuredHeight() + params.bottomMargin + text.getPaddingBottom();
        }

        private void setTextSlotHeight(TextView view, int height) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params.height != height) {
                params.height = height;
                view.setLayoutParams(params);
            }
        }

        private void centerCollapsedContent(View child, int contentHeight, int childHeight) {
            int childTop = getPaddingTop() + Math.max(0, (contentHeight - childHeight) / 2);
            child.offsetTopAndBottom(childTop - child.getTop());
        }

        void cancelExpansion() {
            if (slidingIn) {
                slidingIn = false;
                animate().cancel();
            }
            gestureFramePending = false;
            removeCallbacks(gestureFrame);
            if (pullAnimator != null) {
                ValueAnimator previous = pullAnimator;
                pullAnimator = null;
                previous.cancel();
            }
        }

        void setExpansion(float value) {
            float next = Math.max(0f, Math.min(1f, value));
            if (expansion == next) return;
            expansion = next;
            body.setAlpha(1f - next);
            expandedBody.setAlpha(next);
            if (slot != null) slot.directResize = true;
            requestLayout();
        }

        void setPullOffset(float offset) {
            offset = Math.max(-getHeight(), offset);
            setTranslationY(offset);
            if (pullOffset == offset) return;
            pullOffset = offset;
            if (slot != null) {
                slot.directResize = true;
                slot.requestLayout();
            }
        }

        void settlePull(float target, long duration, Runnable completion) {
            settleGeometry(target < 0 ? expansion : expanded ? 1f : 0f, target, duration, completion);
        }

        void settleGeometry(float targetExpansion, float targetOffset, long duration, Runnable completion) {
            cancelExpansion();
            animate().cancel();
            if (!motionEnabled()) {
                setReplacementExtra(0);
                setExpansion(targetExpansion);
                setPullOffset(targetOffset);
                if (closing || opening) setAlpha(0f);
                else restoreAppearance();
                if (completion != null) completion.run();
                return;
            }
            if (completion == null && replacementExtra == 0 && expansion == targetExpansion && pullOffset == targetOffset
                    && getTranslationY() == targetOffset && getAlpha() == 1f
                    && getScaleX() == 1f && getScaleY() == 1f) return;
            int previousExtra = replacementExtra;
            float fromExpansion = expansion;
            float fromOffset = getTranslationY();
            float fromAlpha = getAlpha();
            float fromScaleX = getScaleX();
            float fromScaleY = getScaleY();
            ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
            pullAnimator = animator;
            animator.setDuration(duration);
            if (closing) {
                float distance = Math.max(1f, remainingTravel());
                final float slope = Math.max(0f, Math.min(3f, -releaseVelocity * duration / (1000f * distance)));
                animator.setInterpolator(t -> t * (slope + t * (3f - 2f * slope + t * (slope - 2f))));
            } else {
                animator.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            }
            animator.addUpdateListener(a -> {
                if (pullAnimator != a) return;
                float progress = (float) a.getAnimatedValue();
                if (previousExtra > 0 && !closing && !opening) {
                    setReplacementExtra(Math.round(previousExtra * (1f - progress)));
                }
                setExpansion(fromExpansion + (targetExpansion - fromExpansion) * progress);
                setPullOffset(fromOffset + (targetOffset - fromOffset) * progress);
                if (closing || opening) setAlpha(fromAlpha * (1f - progress));
                else if (fromAlpha < 1f) setAlpha(fromAlpha + (1f - fromAlpha) * progress);
                if (opening || !closing && (fromScaleX != 1f || fromScaleY != 1f)) {
                    float scale = opening ? .98f : 1f;
                    setScaleX(fromScaleX + (scale - fromScaleX) * progress);
                    setScaleY(fromScaleY + (scale - fromScaleY) * progress);
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (pullAnimator != animation) return;
                    pullAnimator = null;
                    if (completion != null) {
                        completion.run();
                    }
                }
            });
            animator.start();
        }

        void settleExpansion(boolean open) {
            expanded = preview && open && expandedHeight > collapsedHeight;
            body.setImportantForAccessibility(expanded ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            expandedBody.setImportantForAccessibility(expanded ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            float target = expanded ? 1f : 0f;
            float distance = Math.abs((target - expansion) * (expandedHeight - collapsedHeight) - pullOffset);
            long duration = Math.max(180, Math.min(340, Math.round(220 + distance * 120 / Math.max(1, dp(200))
                    - Math.min(100, Math.abs(releaseVelocity) * 100 / Math.max(1, dp(1800))))));
            settleGeometry(target, 0, duration, null);
        }

        void beginGesture(MotionEvent e) {
            downX = e.getRawX(); downY = e.getRawY();
            downExpansion = expansion;
            downTranslation = pullOffset;
            dragged = multiplePointers = verticalDrag = false;
            touching = true;
            cancelExpansion();
            releaseVelocity = 0;
        }

        void trackGestureDirection(MotionEvent e) {
            if (dragged) return;
            float dx = Math.abs(e.getRawX() - downX), dy = Math.abs(e.getRawY() - downY);
            if (Math.max(dx, dy) <= slop) return;
            dragged = true;
            verticalDrag = dy > dx;
            dragStartTime = verticalDrag && inListPanel() ? SystemClock.uptimeMillis() : -64;
            setPressed(false);
            animate().cancel();
            setPullOffset(getTranslationY());
        }

        float gestureTravel(float dy) {

            float offset = downTranslation > 0
                    ? dp(120) * downTranslation / Math.max(1f, dp(36) - downTranslation) : downTranslation;
            return downExpansion * (preview ? Math.max(0, expandedHeight - collapsedHeight) : 0) + offset + dy;
        }

        void setGestureGeometry(float targetExpansion, float targetOffset) {
            gestureExpansion = Math.max(0, Math.min(1, targetExpansion));
            gestureOffset = Math.max(-collapsedHeight, targetOffset);
            if (!motionEnabled()) {
                if (gestureFramePending) removeCallbacks(gestureFrame);
                gestureFramePending = false;
                setExpansion(gestureExpansion);
                setPullOffset(gestureOffset);
                setAlpha(Math.max(.2f, 1f + Math.min(0, pullOffset) / Math.max(1, getHeight())));
            } else if (!gestureFramePending) {
                gestureFrameTime = SystemClock.uptimeMillis();
                gestureFramePending = true;
                postOnAnimation(gestureFrame);
            }
        }

        private void setReplacementExtra(int extra) {
            if (replacementExtra == extra) return;
            replacementExtra = extra;
            if (slot != null) slot.directResize = true;
            requestLayout();
        }

        private void resumeSlide(int height) {
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
            int measured = Math.max(getMinimumHeight(), getMeasuredHeight());
            if (height > measured) {
                slidingIn = false;
                setAlpha(1f);
                setPullOffset(0f);
                setReplacementExtra(height - measured);
                settleGeometry(expansion, 0f, 230, null);
                return;
            }
            slidingIn = height < measured;
            setAlpha((float) height / measured);
            setPullOffset(height - measured);
            if (slidingIn) {
                animate().alpha(1f).setDuration(300).setInterpolator(CubicBezierInterpolator.DEFAULT).start();
            }
        }

        private void restoreAppearance() {
            animate().cancel();
            if (slidingIn) {
                slidingIn = false;
                setPullOffset(0f);
            }
            setAlpha(1f);
            setScaleX(1f);
            setScaleY(1f);
            setTranslationY(pullOffset);
        }

        @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
            return insets;
        }

        void hide() {
            releaseVelocity = 0f;
            hideAfterRelease();
        }

        private float remainingTravel() {
            float distance = Math.max(0, getHeight() + pullOffset);
            if (retiringBanner == null && slot != null
                    && slot.panel instanceof NotificationInlinePanel inline && !inline.isOverlay()) {
                distance = Math.max(distance, inline.getAnimatedHeightWithPadding());
            }
            return distance;
        }

        private void hideAfterRelease() {
            if (closing || banner != this) return;
            closing = true;
            setPressed(false);
            cancelExpansion();
            removeCallbacks(watch);
            animate().cancel();
            float distance = remainingTravel();
            if (retiringBanner == null && (distance <= 0f || getAlpha() == 0f)) {
                removeCurrent();
                return;
            }
            long duration = releaseVelocity < -dp(100)
                    ? Math.max(100, Math.min(200, Math.round(2000f * distance / -releaseVelocity))) : 230;
            settlePull(-getHeight(), duration, () -> {
                if (banner == this) removeCurrent();
            });
        }

        private boolean canInteract() {
            return banner == this && !closing && !opening && hasVisibleContent()
                    && Math.round(text.crossfade.getProgress() * 255) > 0
                    && slot.panel == resolvePanel(this);
        }

        void animateOpenChat() {
            if (!canInteract()) return;
            BaseFragment source = LaunchActivity.getLastFragmentIncludeMainTabs();
            if (navigationRunning(source) || !allowed(account, owner, dialogId, topicId, sample)) return;
            if (!sample) {
                final LaunchActivity activity = host.get();
                final long hostGeneration = generation;
                final int sourceAccount = UserConfig.selectedAccount;
                final long sourceOwner = UserConfig.getInstance(sourceAccount).getClientUserId();
                final long sourceSession = session(sourceAccount);
                final BooleanSupplier sourceCurrent = source.captureNavigationRequest();
                navigationRequestCurrent = () -> host.get() == activity && generation == hostGeneration
                        && UserConfig.selectedAccount == sourceAccount
                        && isCurrent(sourceAccount, sourceOwner, sourceSession)
                        && LaunchActivity.getLastFragmentIncludeMainTabs() == source
                        && !navigationRunning(source) && sourceCurrent.getAsBoolean()
                        && (quoteHosted || slot != null && slot.panel == resolvePanel(this));
            }
            opening = true;
            touching = true;
            setPressed(false);
            cancelExpansion();
            animate().cancel();
            if (!sample && account != UserConfig.selectedAccount) {
                openChat();
                return;
            }

            settleGeometry(expansion, -getHeight(), 220,
                    () -> { if (banner == this && opening) openChat(); });
        }

        void pauseInteraction() {
            if (touching && getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
            touching = false;
            navigationRequestCurrent = null;
            setPressed(false);
            if (!closing && (opening || dragged || pullOffset != 0f || expansion != (expanded ? 1f : 0f))) {
                animate().cancel();
                opening = false;
                dragged = false;
                settleExpansion(expanded);
            }
        }

        void openChat() {
            if (banner != this) return;
            if (closing || delivery != null && (!delivery.isActive() || !delivery.canRetainPrivacy())
                    || !isCurrent(account, owner, loginSession) || !allowed(account, owner, dialogId, topicId, sample)) {
                removeCurrent(); return;
            }
            if (!sample && (navigationRequestCurrent == null || !navigationRequestCurrent.getAsBoolean())) {
                pauseInteraction();
                return;
            }
            if (!sample && (!canNotifyDelivery(account, dialogId, topicId, delivery)
                    || preview && !canPreview(account, dialogId, topicId, delivery == null ? null : delivery.channelHint))) {
                removeCurrent(); return;
            }
            Content latest = delivery == null ? null : delivery.getContent();
            if (latest != null) messageId = latest.messageId;
            LaunchActivity activity = host.get();
            if (sample || activity == null) {
                removeCurrent(); return;
            }
            if (!quoteHosted && account == UserConfig.selectedAccount) {
                removeCurrent();
            }
            Intent intent = new Intent(activity, LaunchActivity.class).setAction("com.tmessages.openchat")
                    .putExtra("nm_banner_owner", owner).putExtra("nm_banner_session", loginSession)
                    .putExtra("currentAccount", account).putExtra("message_id", Math.max(0, messageId));
            if (DialogObject.isEncryptedDialog(dialogId)) intent.putExtra("encId", DialogObject.getEncryptedChatId(dialogId));
            else if (dialogId > 0) {
                intent.putExtra("userId", dialogId);
                if (topicId > 0 && UserObject.isBotForum(account, dialogId)) intent.putExtra("topicId", topicId);
            }
            else intent.putExtra("chatId", -dialogId).putExtra("topicId", topicId);
            if (quoteHosted) {
                openAfterQuoteDismiss(activity, intent);
                return;
            }
            activity.openInAppNotification(intent);
            if (banner == this) {

                pauseInteraction();
                resetReadingTime();
            }
        }

        private void openAfterQuoteDismiss(LaunchActivity activity, Intent intent) {
            BaseFragment source = LaunchActivity.getLastFragmentIncludeMainTabs();
            if (source == null || source.visibleDialog == null || !hasCurrentQuoteHost()) return;
            android.app.Dialog dialog = source.visibleDialog;
            BooleanSupplier requestCurrent = navigationRequestCurrent;
            long deadline = SystemClock.elapsedRealtime() + 1500;
            dialog.dismiss();
            AndroidUtilities.runOnUIThread(new Runnable() {
                @Override public void run() {
                    if (host.get() != activity || !isHostVisible() || !mayRetain(Banner.this)
                            || source != LaunchActivity.getLastFragmentIncludeMainTabs()
                            || source.visibleDialog != null && source.visibleDialog != dialog
                            || SystemClock.elapsedRealtime() >= deadline) return;
                    if (dialog.isShowing() || !focused || !activity.hasWindowFocus()) {
                        AndroidUtilities.runOnUIThread(this, 32);
                        return;
                    }
                    if (requestCurrent != null && requestCurrent.getAsBoolean()) {
                        Content content = delivery.getContent();
                        if (content != null) intent.putExtra("message_id", Math.max(0, content.messageId));
                        activity.openInAppNotification(intent);
                    }
                }
            });
        }

        private final Matrix inverseTouch = new Matrix();
        private final float[] touchPoint = new float[2];

        private boolean mapTouch(View root, View child) {
            if (child == root) return true;
            if (!(child.getParent() instanceof View parent) || !mapTouch(root, parent)) return false;
            touchPoint[0] += parent.getScrollX() - child.getLeft();
            touchPoint[1] += parent.getScrollY() - child.getTop();
            if (!child.getMatrix().isIdentity()) {
                if (!child.getMatrix().invert(inverseTouch)) return false;
                inverseTouch.mapPoints(touchPoint);
            }
            return child != slot.panel || touchPoint[1] >= 0
                    && touchPoint[1] < slot.panel.getPaddingTop() + slot.panel.getMetadata().getTotalHeight();
        }

        private boolean containsTouch(float x, float y) {
            int w = getWidth(), h = getHeight();
            if (!(x >= 0 && x < w && y >= 0 && y < h)) return false;
            float radius = Math.min(dp(18), Math.min(w, h) * .5f);
            float dx = Math.max(0, radius - Math.min(x, w - x));
            float dy = Math.max(0, radius - Math.min(y, h - y));
            return dx * dx + dy * dy <= radius * radius;
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            if (opening || closing || !touching && e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (!containsTouch(e.getX(), e.getY())) return false;
                if (!canInteract()) return true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                touching = true;
                caughtEntrance = slidingIn;
                setReadingState(ReadingState.HELD);
                if (velocityTracker != null) velocityTracker.recycle();
                velocityTracker = VelocityTracker.obtain();
            }
            if (velocityTracker != null) {
                MotionEvent screenEvent = MotionEvent.obtain(e);
                try {
                    screenEvent.offsetLocation(e.getRawX() - e.getX(), e.getRawY() - e.getY());
                    velocityTracker.addMovement(screenEvent);
                } finally {
                    screenEvent.recycle();
                }
            }
            if (e.getPointerCount() > 1 && !multiplePointers) {
                multiplePointers = dragged = true;
                cancelExpansion();
                setPressed(false);
            }
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                touching = false;
                resetReadingTime();
                if (velocityTracker != null) {
                    velocityTracker.computeCurrentVelocity(1000, dp(4000));
                    releaseVelocity = e.getActionMasked() == MotionEvent.ACTION_UP && !multiplePointers ? velocityTracker.getYVelocity() : 0;
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
            }
            ViewParent touchParent = getParent();
            try {
                return super.dispatchTouchEvent(e);
            } finally {
                if (touchParent != null && (e.getActionMasked() == MotionEvent.ACTION_UP
                        || e.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
                    touchParent.requestDisallowInterceptTouchEvent(false);
                    if (waitingForRelease != null && dragged && !opening) {
                        AndroidUtilities.cancelRunOnUIThread(waitingForRelease);
                        AndroidUtilities.runOnUIThread(waitingForRelease);
                        waitingForRelease = null;
                    }
                }
            }
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                beginGesture(e);
            }
            if (dragged || multiplePointers) return true;
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) trackGestureDirection(e);
            return dragged;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (closing) return true;
            float dy = e.getRawY() - downY;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    beginGesture(e);
                    drawableHotspotChanged(e.getX(), e.getY());
                    setPressed(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (multiplePointers) return true;
                    trackGestureDirection(e);
                    if (!dragged || !verticalDrag) return true;
                    setPressed(false);
                    animate().cancel();
                    touching = true;
                    float range = preview ? Math.max(0, expandedHeight - collapsedHeight) : 0;
                    float travel = gestureTravel(dy);
                    float overscroll = Math.max(0, travel - range);
                    float offset = travel < 0 ? travel : dp(36) * overscroll / (overscroll + dp(120));
                    setGestureGeometry(range > 0 ? travel / range : 0, offset);
                    return true;
                case MotionEvent.ACTION_UP:
                    touching = false;
                    setPressed(false);
                    if (!multiplePointers) {
                        trackGestureDirection(e);
                        if (!dragged) {
                            settleExpansion(expanded);
                            if (containsTouch(e.getX(), e.getY())) performClick();
                            return true;
                        }
                        if (verticalDrag) {
                            float remainingTravel = caughtEntrance ? dy : gestureTravel(dy);
                            if (remainingTravel < 0 && (releaseVelocity < -dp(650)
                                    || releaseVelocity <= dp(650) && remainingTravel < -dp(24))) { hideAfterRelease(); return true; }
                            settleExpansion(preview && (releaseVelocity > dp(650)
                                    || releaseVelocity >= -dp(650) && remainingTravel >= (expandedHeight - collapsedHeight) * .5f));
                            resetReadingTime();
                            return true;
                        }
                    }

                case MotionEvent.ACTION_CANCEL:
                    touching = false;
                    setPressed(false);
                    settleExpansion(expanded);
                    resetReadingTime();
                    return true;
            }
            return true;
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (preview && expandedHeight > collapsedHeight) {
                handlePaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
                handlePaint.setAlpha(85);
                canvas.drawRoundRect(getWidth() / 2f - dp(12), getHeight() - dp(5),
                        getWidth() / 2f + dp(12), getHeight() - dp(3), dp(1), dp(1), handlePaint);
            }
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (banner != this || opening || closing) {
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                info.setClickable(false);
                return;
            }
            if (preview && (expanded || expandedHeight > collapsedHeight)) {
                info.addAction(expanded ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                        : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
            }
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            if ((action == AccessibilityNodeInfo.ACTION_CLICK || action == AccessibilityNodeInfo.ACTION_DISMISS
                    || action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE)
                    && !canInteract()) return false;
            if (action == AccessibilityNodeInfo.ACTION_DISMISS) { hide(); return true; }
            if (preview && (action == AccessibilityNodeInfo.ACTION_EXPAND && expandedHeight > collapsedHeight
                    || action == AccessibilityNodeInfo.ACTION_COLLAPSE && expanded)) {
                releaseVelocity = 0;
                settleExpansion(action == AccessibilityNodeInfo.ACTION_EXPAND);
                resetReadingTime();
                return true;
            }
            return super.performAccessibilityAction(action, args);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            viewportWidth = -1;
            getViewTreeObserver().addOnPreDrawListener(this);
            getViewTreeObserver().addOnDrawListener(this);
            avatar.getImageReceiver().setForceCrossfade(true);
            surface.attach();
        }

        @Override public boolean onPreDraw() {
            if (!hasCurrentQuoteHost() || !quoteHosted && !matchesHostWindow(this)) {
                if (banner == this) banner = null;
                if (retiringBanner == this) retiringBanner = null;
                remove(this);
                return false;
            }
            if ((banner == this || retiringBanner == this) && !mayRetain(this)) {
                pruneRetainedBanners();
                return false;
            }
            text.dropRevokedContent();
            if ((retiringBanner == this || pullAnimator != null || text.crossfade.isRunning()
                    || getAlpha() != 1f || getScaleX() != 1f || getTranslationY() != pullOffset) && !motionEnabled()) {
                if (retiringBanner == this) {
                    retiringBanner = null;
                    remove(this);
                    return false;
                }
                if (pullAnimator != null) {
                    pullAnimator.end();
                    if (banner != this) return false;
                }
                if (text.crossfade.isRunning()) text.crossfade.finish();
                if (!closing && !opening && !(touching && dragged)) restoreAppearance();
                if (isLayoutRequested() || slot != null && slot.isLayoutRequested()) return false;
            }
            if (banner == this && !closing && !opening && touching && slot != null
                    && slot.panel instanceof NotificationInlinePanel && screen != null
                    && screen == LaunchActivity.getLastFragmentIncludeMainTabs()
                    && screen.getExistingInAppNotificationPanel() == slot.panel
                    && !screen.isPaused() && screen.getInAppNotificationPanel() != slot.panel) {
                banner = null;
                remove(this);
                return false;
            }
            updateTextColors();
            if (!closing && !opening) {
                View root = getRootView();
                boolean resized = viewportWidth != root.getWidth() || viewportHeight != root.getHeight();
                boolean stacked = inTopPanel() && banner == this;
                if (checkHeightBeforeDraw || resized || stacked) {
                    checkHeightBeforeDraw = false;
                    int room = availableHeight();
                    if (stacked) {
                        boolean hold = recordingRoundVideo() || room < Math.max(dp(68), collapsedHeight);
                        if (hold != suspended) {
                            suspended = hold;
                            if (hold && touching) pauseInteraction();
                            setReadingState(ReadingState.HELD);
                            slot.panel.setViewVisible(slot, !hold, false);
                            return false;
                        }
                        if (hold) return true;
                    }
                    boolean resizeText = room != measuredAvailableHeight && (!stacked || expansion > 0f
                            || expandedLines(room) != expandedBody.getMaxLines());
                    if (resizeText || slot != null && bannerWidth(slot.getWidth()) != getWidth()) {
                        requestLayout();
                        if (resized) return false;
                    }
                }
            }
            if (banner == this && !closing) {
                if (delivery != null && !delivery.hasVisibleFrame() && slot != null && slot.panel instanceof NotificationInlinePanel) {
                    inlineFrameOwner = screen != null && screen == LaunchActivity.getLastFragmentIncludeMainTabs()
                            && !screen.isPaused() && screen.getExistingInAppNotificationPanel() == slot.panel
                            && screen.getInAppNotificationPanel() == slot.panel ? delivery : null;
                }
                updateReadingClock(true);
            }
            return true;
        }

        @Override public void onDraw() {
            if (banner == this && !closing && delivery != null) delivery.allowDraw(this);
        }

        private boolean hasVisibleContent() {
            LaunchActivity activity = host.get();
            if (!ApplicationLoader.isScreenOn || !quoteHosted && (!focused || activity == null || !activity.hasWindowFocus())
                    || screen != LaunchActivity.getLastFragmentIncludeMainTabs()) return false;
            if (slot == null || suspended || slot.contentAlpha == 0 || recordingRoundVideo() || !isShown() || getWindowVisibility() != VISIBLE
                    || !getGlobalVisibleRect(readingBounds)) return false;
            float alpha = 1f;
            for (View view = this; view != null; view = view.getParent() instanceof View ? (View) view.getParent() : null) {
                alpha *= view.getAlpha();
                if (alpha < 1f / 255f) return false;
            }
            slot.panel.getLocationInWindow(viewportLocation);
            float visibleHeight;
            if (slot.panel instanceof DialogsActivityTopPanelLayout || slot.panel instanceof ChatActivityTopPanelLayout) {
                if ((screen instanceof ChatActivity || screen instanceof DialogsActivity)
                        && screen.getInAppNotificationPanel() != slot.panel) return false;
                if (slot.panel.getMetadata().getTotalVisibility() <= 0f) return false;
                visibleHeight = slot.panel.getHeight();
            } else {
                visibleHeight = slot.panel.getAnimatedHeightWithPadding();
                if (slot.panel instanceof NotificationInlinePanel inline && !inline.isOverlay()) {
                    float top = inline.getClipToPadding() ? inline.getPaddingTop() : 0f;
                    if (Math.min(visibleHeight, slot.getY() + slot.getHeight()) - top < 1f) return false;
                }
            }
            return visibleHeight > 0 && readingBounds.bottom > viewportLocation[1]
                    && readingBounds.top < viewportLocation[1] + visibleHeight;
        }

        private void setReadingState(ReadingState next) {
            if (readingState == next) return;
            long now = SystemClock.elapsedRealtime();
            if (readingState == ReadingState.READING) {
                remainingReadMs = Math.max(0, remainingReadMs - (now - readingStateSince));
            }
            readingStateSince = now;
            readingState = next;
        }

        private void resetReadingTime() {
            setReadingState(ReadingState.WAITING_FOR_FRAME);
            readingStateSince = SystemClock.elapsedRealtime();
            remainingReadMs = expanded ? EXPANDED_READ_MS : COMPACT_READ_MS;
            invalidate();
        }

        private boolean updateReadingClock(boolean frame) {
            if (suspended || (!focused && !quoteHosted) || touching || opening || contentGesture || recordingRoundVideo() || archivePullGestureInProgress()
                    || navigationRunning(LaunchActivity.getLastFragmentIncludeMainTabs())) {
                setReadingState(ReadingState.HELD);
                return false;
            }
            if (readingState == ReadingState.HELD) setReadingState(ReadingState.WAITING_FOR_FRAME);
            long now = SystemClock.elapsedRealtime();
            if (!hasVisibleContent()) {
                setReadingState(ReadingState.WAITING_FOR_FRAME);
                return now - readingStateSince >= MAX_FRAME_WAIT_MS;
            }
            if (frame) setReadingState(ReadingState.READING);
            else if (readingState == ReadingState.WAITING_FOR_FRAME) invalidate();
            return readingState == ReadingState.READING && now - readingStateSince >= remainingReadMs;
        }

        @Override protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnPreDrawListener(this);
            getViewTreeObserver().removeOnDrawListener(this);
            avatar.getImageReceiver().setForceCrossfade(false);
            surface.detach();
            if (!moving) {
                if (delivery != null) {
                    delivery.retiring = false;
                    delivery.state.getAndUpdate(value -> value & ~Delivery.VISIBLE_FRAME);
                }
                closing = true;
                setVisibility(INVISIBLE);
                if (banner == this) banner = null;
                if (retiringBanner == this) retiringBanner = null;
                removeCallbacks(watch);
                Slot previous = slot;
                AndroidUtilities.runOnUIThread(() -> {
                    if (previous != null && getParent() == previous) {
                        previous.release(this);
                    }
                });
            }
            cancelExpansion();
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
            cancelContentTransition();
            animate().cancel();
            super.onDetachedFromWindow();
        }
    }
}
