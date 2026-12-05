/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.TimeAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.Interpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.Insets;
import androidx.core.math.MathUtils;
import androidx.core.view.NestedScrollingParent;
import androidx.core.view.NestedScrollingParentHelper;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.utils.LeakDetector;
import org.telegram.messenger.utils.WindowVisibilityManager;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.inset.WindowAnimatedInsetsProvider;
import org.telegram.ui.Components.inset.WindowInsetsStateHolder;
import org.telegram.utils.glass.GlassEngine;

import java.util.ArrayList;

public abstract class AttachSheetDialog extends Dialog {

    protected int currentAccount = UserConfig.selectedAccount;
    protected final Theme.ResourcesProvider resourcesProvider;

    public final RootView container;
    private final View focusSink;
    protected ViewGroup containerView;

    protected final GlassEngine glassEngine = new GlassEngine();

    protected final Drawable backDrawable = new DimDrawable(this::onDimAlphaChanged);
    protected boolean dimBehind = true;
    protected int dimBehindAlpha = 51;

    protected final Drawable shadowDrawable;
    protected final int backgroundPaddingTop;
    protected final int backgroundPaddingLeft;

    protected BottomSheet.BottomSheetDelegateInterface delegate;

    protected AnimatorSet currentSheetAnimation;
    protected int currentSheetAnimationType;
    protected Interpolator openInterpolator = CubicBezierInterpolator.EASE_OUT_QUINT;

    protected boolean keyboardVisible;

    protected final WindowInsetsStateHolder keyboardInsets = new WindowInsetsStateHolder(this::onKeyboardFrame) {
        @Nullable
        @Override
        protected WindowInsetsCompat filterInsets(@Nullable WindowInsetsCompat insets) {
            return insets != null && !hasOwnIme(insets) ? withoutIme(insets) : insets;
        }
    };
    private final WindowAnimatedInsetsProvider keyboardAnimation;

    protected boolean allowNestedScroll = true;
    private boolean allowCustomAnimation = true;
    private boolean canDismissWithTouchOutside = true;

    private boolean focusable;
    private boolean softInputStateVisible;

    private boolean dismissed;
    private Runnable startAnimationRunnable;
    private boolean openWaitsForInsets;
    private int layoutCount;

    private OnDismissListener onHideListener;
    private WindowVisibilityManager windowVisibilityManager;

    public AttachSheetDialog(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context, R.style.TransparentDialog);
        this.resourcesProvider = resourcesProvider;
        if (BuildConfig.DEBUG_PRIVATE_VERSION) {
            LeakDetector.getInstance().add(this);
        }

        final Window window = getWindow();
        AndroidUtilities.enableEdgeToEdge(window);
        if (Build.VERSION.SDK_INT >= 30) {
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        }

        final Rect padding = new Rect();
        shadowDrawable = context.getResources().getDrawable(R.drawable.sheet_shadow_round).mutate();
        shadowDrawable.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_dialogBackground), PorterDuff.Mode.MULTIPLY));
        shadowDrawable.getPadding(padding);
        backgroundPaddingLeft = padding.left;
        backgroundPaddingTop = padding.top;

        container = new RootView(context);
        focusSink = new View(context);
        container.setClipChildren(false);
        container.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= 30) {
            container.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } else {
            container.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
        backDrawable.setAlpha(0);
        ViewCompat.setOnApplyWindowInsetsListener(container, this::applyWindowInsets);
        keyboardAnimation = new WindowAnimatedInsetsProvider(container) {
            @Override
            public void onPrepare(@NonNull WindowInsetsAnimationCompat animation) {
                super.onPrepare(animation);
                if (Build.VERSION.SDK_INT >= 30 && (animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    imeAnimationPreparing = true;
                    container.removeCallbacks(clearImeAnimationPreparing);
                    container.postDelayed(clearImeAnimationPreparing, IME_ANIMATION_START_WAIT);
                }
            }

            @NonNull
            @Override
            public WindowInsetsAnimationCompat.BoundsCompat onStart(@NonNull WindowInsetsAnimationCompat animation, @NonNull WindowInsetsAnimationCompat.BoundsCompat bounds) {
                if ((animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    endImeAnimationPreparing();
                }
                return super.onStart(animation, bounds);
            }

            @Override
            public void onEnd(@NonNull WindowInsetsAnimationCompat animation) {
                if ((animation.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) {
                    endImeAnimationPreparing();
                }
                super.onEnd(animation);
            }
        };
        keyboardInsets.setupAnimatedInsetsProvider(keyboardAnimation, container);
        keyboardInsets.setUseLastInsetsOnAnimationEnd(true);
    }


    public static final class SheetInsets {
        public static final SheetInsets NONE = new SheetInsets(false, 0, 0, 0, 0, 0, 0, 0, 0);

        public final boolean valid;
        public final int left, top, right, bottom;
        public final int stableNavigationBottom;
        public final int ime;
        public final int cornerBottomLeft, cornerBottomRight;

        SheetInsets(boolean valid, int left, int top, int right, int bottom, int stableNavigationBottom, int ime, int cornerBottomLeft, int cornerBottomRight) {
            this.valid = valid;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.stableNavigationBottom = stableNavigationBottom;
            this.ime = ime;
            this.cornerBottomLeft = cornerBottomLeft;
            this.cornerBottomRight = cornerBottomRight;
        }

        static SheetInsets of(@NonNull WindowInsetsCompat insets, boolean withIme) {
            final Insets safe = AndroidUtilities.getDefaultWindowInsets(insets, false);
            final int stableNavigation = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars()).bottom;
            final int ime = withIme ? insets.getInsets(WindowInsetsCompat.Type.ime()).bottom : 0;
            int cornerLeft = 0, cornerRight = 0;
            if (Build.VERSION.SDK_INT >= 31) {
                final android.view.WindowInsets platform = insets.toWindowInsets();
                if (platform != null) {
                    cornerLeft = RoundedCorners.bottomLeftRadius(platform);
                    cornerRight = RoundedCorners.bottomRightRadius(platform);
                }
            }
            return new SheetInsets(true, safe.left, safe.top, safe.right, safe.bottom, stableNavigation, ime, cornerLeft, cornerRight);
        }

        public boolean sameSafeArea(@NonNull SheetInsets other) {
            return valid == other.valid && left == other.left && top == other.top && right == other.right && bottom == other.bottom
                && stableNavigationBottom == other.stableNavigationBottom
                && cornerBottomLeft == other.cornerBottomLeft && cornerBottomRight == other.cornerBottomRight;
        }

        public boolean sameAs(@NonNull SheetInsets other) {
            return sameSafeArea(other) && ime == other.ime;
        }

        @RequiresApi(31)
        private static final class RoundedCorners {

            static int bottomLeftRadius(@NonNull android.view.WindowInsets insets) {
                final android.view.RoundedCorner corner = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT);
                return corner == null ? 0 : corner.getRadius();
            }

            static int bottomRightRadius(@NonNull android.view.WindowInsets insets) {
                final android.view.RoundedCorner corner = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT);
                return corner == null ? 0 : corner.getRadius();
            }
        }

        @NonNull
        @Override
        public String toString() {
            return "SheetInsets{" + left + "," + top + "," + right + "," + bottom + " nav=" + stableNavigationBottom + " ime=" + ime
                + " corners=" + cornerBottomLeft + "," + cornerBottomRight + (valid ? "" : " none") + "}";
        }
    }

    @NonNull
    private SheetInsets sheetInsets = SheetInsets.NONE;

    @NonNull
    private static WindowInsetsCompat withoutIme(@NonNull WindowInsetsCompat insets) {
        return new WindowInsetsCompat.Builder(insets).setInsets(WindowInsetsCompat.Type.ime(), Insets.NONE).build();
    }

    private boolean hasOwnIme(@NonNull WindowInsetsCompat insets) {
        if (!focusable) {
            return false;
        }
        if (Build.VERSION.SDK_INT < 30) {
            final int ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            final Insets navigation = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars());
            final Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            final int thickness = Math.max(Math.max(navigation.left, navigation.right), Math.max(navigation.bottom,
                Math.max(bars.bottom, Math.max(bars.left, bars.right))));
            return ime > thickness;
        }
        return true;
    }

    @NonNull
    private WindowInsetsCompat applyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        final SheetInsets old = sheetInsets;
        final SheetInsets next = SheetInsets.of(insets, hasOwnIme(insets));
        final boolean changed = !next.sameAs(old);
        imeChangePredicted = false;
        if (Build.VERSION.SDK_INT < 30 && old.valid && old.ime != next.ime) {
            if (predictedIme >= 0 && next.ime == predictedIme) {
                endImePrediction();
                imeChangePredicted = true;
            } else {
                endImePrediction();
                startCompatImeFollow(next.ime > old.ime);
            }
        }
        if (changed) {
            sheetInsets = next;
            keyboardVisible = next.ime > dp(20);
        }
        if (Build.VERSION.SDK_INT < 30 && old.valid && old.ime != next.ime) {
            keyboardInsets.setInsetsWithoutAnimation(insets);
        } else {
            keyboardInsets.setInsets(insets);
        }
        if (changed) {
            container.requestLayout();
            if (containerView != null) {
                containerView.requestLayout();
            }
            onWindowInsetsChanged(old, next);
            if (!old.valid && startAnimationRunnable == null && openWaitsForInsets) {
                openWaitsForInsets = false;
                scheduleOpenAnimation();
            }
        }
        return WindowInsetsCompat.CONSUMED;
    }

    private void resetKeyboardState() {
        sheetInsets = SheetInsets.NONE;
        keyboardVisible = false;
        endCompatImeFollow();
        endImePrediction();
        lastObstruction = 0;
        if (keyboardAnimation != null) {
            keyboardAnimation.resetActiveAnimations();
        }
        endImeAnimationPreparing();
        keyboardInsets.reset();
        onKeyboardStateReset();
        if (container.isAttachedToWindow()) {
            container.requestApplyInsets();
        }
    }

    protected void onKeyboardStateReset() {
    }

    protected int onSheetContentDraggedDown(@NonNull View target, int distance) {
        return 0;
    }

    protected void onSheetDragged() {
    }

    protected int onSheetContentPreScroll(@NonNull View target, int dy) {
        return 0;
    }

    protected boolean onSheetContentPreFling(@NonNull View target, float velocityY) {
        return false;
    }

    protected void onSheetContentDragStart(@NonNull View target) {
    }

    protected boolean canSheetContentTakeDragDown(@NonNull View target) {
        return false;
    }

    protected void onWindowSizeChanged() {
    }

    protected void onWindowInsetsChanged(@NonNull SheetInsets old, @NonNull SheetInsets insets) {
    }

    protected void onKeyboardFrame() {
    }

    public boolean isKeyboardAnimating() {
        return compatImeFollowing || focusable && (imeAnimationPreparing || keyboardAnimation != null && keyboardAnimation.hasActiveAnimations());
    }

    private boolean imeAnimationPreparing;
    private static final long IME_ANIMATION_START_WAIT = 150;
    private final Runnable clearImeAnimationPreparing = () -> {
        imeAnimationPreparing = false;
        if (!dismissed) {
            onKeyboardFrame();
        }
    };

    private void endImeAnimationPreparing() {
        imeAnimationPreparing = false;
        container.removeCallbacks(clearImeAnimationPreparing);
    }

    private static final long COMPAT_IME_SHOW_DURATION = 200;
    private static final long COMPAT_IME_HIDE_DURATION = 160;
    private static final Interpolator COMPAT_IME_SHOW = new android.view.animation.DecelerateInterpolator(1.5f);
    private static final Interpolator COMPAT_IME_HIDE = new androidx.interpolator.view.animation.FastOutLinearInInterpolator();
    private static final long COMPAT_IME_PREDICTED_DELAY = 32;
    private static final long COMPAT_IME_PREDICTED_DURATION = 180;
    private boolean compatImeFollowing;
    private float compatImeFrom, compatImeFraction;
    @Nullable
    private TimeAnimator compatImeAnimator;
    private static final long COMPAT_IME_MAX_FRAME_STEP = 34;
    private float lastObstruction;

    private void startCompatImeFollow(boolean showing) {
        startCompatImeFollow(showing, false);
    }

    private void startCompatImeFollow(boolean showing, boolean predicted) {
        endCompatImeFollow();
        compatImeFollowing = true;
        compatImeFrom = lastObstruction;
        compatImeFraction = 0;
        final long delay = predicted ? COMPAT_IME_PREDICTED_DELAY : 0;
        final long duration = predicted ? COMPAT_IME_PREDICTED_DURATION : showing ? COMPAT_IME_SHOW_DURATION : COMPAT_IME_HIDE_DURATION;
        final Interpolator interpolator = showing ? COMPAT_IME_SHOW : COMPAT_IME_HIDE;
        final float scale = Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale() : AndroidUtilities.getAnimatorDurationScale();
        final float total = (delay + duration) * (scale > 0 ? scale : 1f);
        final float step = scale > 0 ? COMPAT_IME_MAX_FRAME_STEP * scale : total;
        final TimeAnimator animator = new TimeAnimator();
        final float[] elapsed = new float[1];
        animator.setTimeListener((a, totalTime, deltaTime) -> {
            if (compatImeAnimator != a) {
                return;
            }
            elapsed[0] = Math.min(total, elapsed[0] + Math.min(deltaTime, step));
            final float time = elapsed[0] / total * (delay + duration) - delay;
            compatImeFraction = interpolator.getInterpolation(MathUtils.clamp(time / duration, 0f, 1f));
            if (elapsed[0] >= total) {
                compatImeAnimator = null;
                compatImeFollowing = false;
                a.cancel();
            }
            onKeyboardFrame();
        });
        compatImeAnimator = animator;
        animator.start();
    }

    private void endCompatImeFollow() {
        compatImeFollowing = false;
        if (compatImeAnimator != null) {
            final TimeAnimator animator = compatImeAnimator;
            compatImeAnimator = null;
            animator.cancel();
        }
    }

    protected float getLastKeyboardObstruction() {
        return lastObstruction;
    }

    protected float getKeyboardObstruction() {
        float value;
        final float inApp = keyboardInsets.isAnimating() && keyboardInsets.inAppViewIsVisible() && sheetInsets.ime == 0
            ? keyboardInsets.getHolderAnimatedImeBottomInset() : keyboardInsets.getInAppKeyboardHeight();
        if (compatImeFollowing) {
            final float to = Math.max(getObstructionImeInset(), inApp);
            value = compatImeFrom + (to - compatImeFrom) * compatImeFraction;
        } else if (predictedIme >= 0) {
            value = Math.max(predictedIme, inApp);
        } else if (Build.VERSION.SDK_INT < 30) {
            value = keyboardInsets.getHolderAnimatedImeBottomInset();
        } else if (keyboardInsets.isSystemImeAnimating() && sheetInsets.ime < keyboardInsets.getSystemAnimatedImeBottomInset()) {
            value = Math.max(keyboardInsets.getSystemAnimatedImeBottomInset(), Math.min(keyboardInsets.getInAppKeyboardHeight(), keyboardInsets.getHolderAnimatedImeBottomInset()));
        } else {
            value = keyboardInsets.getAnimatedImeBottomInset();
        }
        lastObstruction = value;
        return value;
    }

    private static final long IME_PREDICTION_TIMEOUT = 400;
    private static final long IME_PREDICTION_CONFIRMED_TIMEOUT = 2500;
    private int predictedIme = -1;
    private int imePredictionGeneration;
    private boolean imeShowAsked;
    private final Runnable imePredictionTimeout = () -> {
        if (dismissed) {
            return;
        }
        if (predictedIme >= 0 && sheetInsets.ime > 0) {
            revertImePrediction();
        } else {
            endImePrediction();
        }
    };

    private boolean imeChangePredicted;

    protected boolean isImeChangePredicted() {
        return imeChangePredicted;
    }

    protected int getObstructionImeInset() {
        return predictedIme >= 0 ? predictedIme : sheetInsets.ime;
    }

    protected boolean allowsImePrediction() {
        return true;
    }

    private boolean predictImeHidden(boolean byBack) {
        if (Build.VERSION.SDK_INT >= 30 || predictedIme >= 0 || sheetInsets.ime <= 0 || !focusable || !allowsImePrediction()) {
            return false;
        }
        predictedIme = 0;
        imePredictionGeneration++;
        imeShowAsked = false;
        startCompatImeFollow(false, true);
        armImePredictionTimeout(byBack ? IME_PREDICTION_CONFIRMED_TIMEOUT : IME_PREDICTION_TIMEOUT);
        onImePredictionChanged(false);
        return true;
    }

    private void armImePredictionTimeout(long timeout) {
        AndroidUtilities.cancelRunOnUIThread(imePredictionTimeout);
        AndroidUtilities.runOnUIThread(imePredictionTimeout, timeout);
    }

    public void onImeShowRequested() {
        if (predictedIme >= 0) {
            imeShowAsked = true;
            armImePredictionTimeout(IME_PREDICTION_TIMEOUT);
        }
    }

    private void confirmBackImeHide() {
        if (predictedIme < 0 || container.getWindowToken() == null) {
            return;
        }
        try {
            final InputMethodManager imm = (InputMethodManager) container.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && !imm.hideSoftInputFromWindow(container.getWindowToken(), 0, new ImeHideResult(this, imePredictionGeneration))
                && !imeShowAsked) {
                armImePredictionTimeout(IME_PREDICTION_CONFIRMED_TIMEOUT);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    protected void onImePredictionChanged(boolean visible) {
    }

    private void onImeHideResult(int generation, int resultCode) {
        if (dismissed || generation != imePredictionGeneration || predictedIme < 0) {
            return;
        }
        if (resultCode == InputMethodManager.RESULT_UNCHANGED_SHOWN) {
            revertImePrediction();
        } else if ((resultCode == InputMethodManager.RESULT_HIDDEN || resultCode == InputMethodManager.RESULT_UNCHANGED_HIDDEN) && !imeShowAsked) {
            armImePredictionTimeout(IME_PREDICTION_CONFIRMED_TIMEOUT);
        }
    }

    private static final class ImeHideResult extends ResultReceiver {
        private final java.lang.ref.WeakReference<AttachSheetDialog> sheet;
        private final int generation;

        ImeHideResult(AttachSheetDialog sheet, int generation) {
            super(new Handler(Looper.getMainLooper()));
            this.sheet = new java.lang.ref.WeakReference<>(sheet);
            this.generation = generation;
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle resultData) {
            final AttachSheetDialog sheet = this.sheet.get();
            if (sheet != null) {
                sheet.onImeHideResult(generation, resultCode);
            }
        }
    }

    private void endImePrediction() {
        AndroidUtilities.cancelRunOnUIThread(imePredictionTimeout);
        predictedIme = -1;
        imeShowAsked = false;
    }

    private void revertImePrediction() {
        if (predictedIme < 0) {
            return;
        }
        endImePrediction();
        startCompatImeFollow(true);
        onImePredictionChanged(true);
    }

    public void clearInputFocus(@Nullable View view) {
        if (view == null || !view.hasFocus()) {
            return;
        }
        if (Build.VERSION.SDK_INT < 28) {
            focusSink.requestFocus();
        } else {
            view.clearFocus();
        }
    }

    public void showSoftInput(@Nullable View view) {
        if (view == null) {
            return;
        }
        onImeShowRequested();
        AndroidUtilities.showKeyboard(view);
    }

    public void hideSoftInput(@Nullable View view) {
        if (view == null) {
            return;
        }
        try {
            final InputMethodManager imm = (InputMethodManager) view.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm == null || !imm.isActive()) {
                return;
            }
            if (Build.VERSION.SDK_INT < 30 && sheetInsets.ime > 0 && view.getWindowToken() == container.getWindowToken()) {
                final boolean predicted = predictImeHidden(false);
                if (!imm.hideSoftInputFromWindow(view.getWindowToken(), 0, new ImeHideResult(this, imePredictionGeneration)) && predicted) {
                    revertImePrediction();
                }
            } else {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @NonNull
    public SheetInsets getSheetInsets() {
        return sheetInsets;
    }

    public int getSafeInsetTop() {
        return sheetInsets.top;
    }

    public int getSafeInsetBottom() {
        return sheetInsets.bottom;
    }

    public int getSafeInsetLeft() {
        return sheetInsets.left;
    }

    public int getSafeInsetRight() {
        return sheetInsets.right;
    }

    public int getImeInsetBottom() {
        return sheetInsets.ime;
    }

    public boolean isKeyboardVisible() {
        return keyboardVisible;
    }


    private int windowWidth, windowHeight;

    public int getWindowWidth() {
        return windowWidth;
    }

    public int getWindowHeight() {
        return windowHeight;
    }

    public boolean isWindowLandscape() {
        return windowWidth > windowHeight;
    }

    public boolean isLargeScreen() {
        return Math.min(windowWidth, windowHeight) >= dp(600);
    }

    public boolean isLandscapeSheet() {
        return !isLargeScreen() && isWindowLandscape();
    }


    private static final int DISMISS_FLING_DP = 700;
    private static final int DISMISS_FLING_TRAVEL_DP = 24;
    private static final int KEEP_FLING_DP = 400;

    public class RootView extends FrameLayout implements NestedScrollingParent, Theme.Colorable {

        private final NestedScrollingParentHelper nestedScrollingParentHelper;
        private final Paint backgroundPaint = new Paint();
        private AnimatorSet currentAnimation;
        private boolean maybeStartTracking;
        private int startedTrackingPointerId = -1;

        public RootView(Context context) {
            super(context);
            nestedScrollingParentHelper = new NestedScrollingParentHelper(this);
            setWillNotDraw(false);
        }

        @Override
        public void updateColors() {
            onThemeColorsChanged();
        }


        @Override
        public boolean onStartNestedScroll(@NonNull View child, @NonNull View target, int nestedScrollAxes) {
            return !dismissed && (allowNestedScroll || canSheetContentTakeDragDown(target)) && nestedScrollAxes == ViewCompat.SCROLL_AXIS_VERTICAL;
        }

        private boolean contentDragGesture;
        private boolean sheetBackInterrupted;
        private boolean sheetDraggedInGesture;
        private float gestureStartTranslation;

        private void onGestureMovesSheet() {
            onSheetDragged();
            if (!sheetDraggedInGesture) {
                sheetDraggedInGesture = true;
                gestureStartTranslation = containerView.getTranslationY();
            }
        }

        @Override
        public void onNestedScrollAccepted(@NonNull View child, @NonNull View target, int nestedScrollAxes) {
            nestedScrollingParentHelper.onNestedScrollAccepted(child, target, nestedScrollAxes);
            onSheetContentDragStart(target);
            contentDragGesture = !dismissed && canSheetContentTakeDragDown(target);
            sheetBackInterrupted = false;
            sheetDraggedInGesture = false;
            if (dismissed || !allowNestedScroll) {
                return;
            }
            sheetBackInterrupted = currentAnimation != null;
            cancelCurrentAnimation();
        }

        @Override
        public void onStopNestedScroll(@NonNull View target) {
            nestedScrollingParentHelper.onStopNestedScroll(target);
            if (contentDragGesture) {
                contentDragGesture = false;
                if (sheetBackInterrupted && !dismissed && allowNestedScroll && containerView.getTranslationY() > 0) {
                    animateSheetBack();
                }
                return;
            }
            if (dismissed || !allowNestedScroll) {
                return;
            }
            if (!sheetDraggedInGesture) {
                if (currentSheetAnimation == null && currentAnimation == null && containerView.getTranslationY() > 0) {
                    animateSheetBack();
                }
                return;
            }
            checkDismiss();
        }

        @Override
        public void onNestedScroll(@NonNull View target, int dxConsumed, int dyConsumed, int dxUnconsumed, int dyUnconsumed) {
            if (dismissed) {
                return;
            }
            if (dyUnconsumed < 0 && containerView.getTranslationY() == 0) {
                dyUnconsumed += Math.max(0, Math.min(-dyUnconsumed, onSheetContentDraggedDown(target, -dyUnconsumed)));
            }
            if (!allowNestedScroll || contentDragGesture) {
                return;
            }
            cancelCurrentAnimation();
            if (dyUnconsumed != 0) {
                onGestureMovesSheet();
                containerView.setTranslationY(Math.max(0, containerView.getTranslationY() - dyUnconsumed));
                invalidate();
            }
        }

        @Override
        public void onNestedPreScroll(@NonNull View target, int dx, int dy, @NonNull int[] consumed) {
            if (!dismissed && dy != 0) {
                final int taken = onSheetContentPreScroll(target, dy);
                if (taken != 0) {
                    consumed[1] = taken;
                    return;
                }
            }
            if (dismissed || !allowNestedScroll) {
                return;
            }
            cancelCurrentAnimation();
            final float translationY = containerView.getTranslationY();
            if (translationY > 0 && dy > 0) {
                consumed[1] = dy;
                onGestureMovesSheet();
                containerView.setTranslationY(Math.max(0, containerView.getTranslationY() - dy));
                invalidate();
            }
        }

        @Override
        public boolean onNestedFling(@NonNull View target, float velocityX, float velocityY, boolean consumed) {
            return false;
        }

        @Override
        public boolean onNestedPreFling(@NonNull View target, float velocityX, float velocityY) {
            return !dismissed && onSheetContentPreFling(target, velocityY);
        }

        @Override
        public int getNestedScrollAxes() {
            return nestedScrollingParentHelper.getNestedScrollAxes();
        }

        private void checkDismiss() {
            final float travel = containerView.getTranslationY() - gestureStartTranslation;
            final float threshold = AndroidUtilities.getPixelsInCM(0.8f, false);
            final float velocity = getDragVelocityY();
            final boolean dismissByFling = !dragGestureCancelled && velocity >= AndroidUtilities.dp(DISMISS_FLING_DP)
                && travel >= AndroidUtilities.dp(DISMISS_FLING_TRAVEL_DP);
            if (velocity > -AndroidUtilities.dp(KEEP_FLING_DP) && (travel >= threshold || dismissByFling)) {
                final boolean allowOld = allowCustomAnimation;
                allowCustomAnimation = false;
                dismiss();
                allowCustomAnimation = allowOld;
                if (!dismissed) {
                    animateSheetBack();
                }
                return;
            }
            animateSheetBack();
        }

        private void animateSheetBack() {
            final float translationY = containerView.getTranslationY();
            final float threshold = AndroidUtilities.getPixelsInCM(0.8f, false);
            cancelCurrentAnimation();
            maybeStartTracking = false;
            currentAnimation = new AnimatorSet();
            final ValueAnimator invalidateContainer = ValueAnimator.ofFloat(0, 1);
            invalidateContainer.addUpdateListener(a -> invalidate());
            currentAnimation.playTogether(
                ObjectAnimator.ofFloat(containerView, View.TRANSLATION_Y, 0),
                invalidateContainer
            );
            currentAnimation.setDuration((int) (250 * Math.min(1f, Math.max(0, translationY) / threshold)));
            currentAnimation.setInterpolator(CubicBezierInterpolator.DEFAULT);
            currentAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (currentAnimation != null && currentAnimation.equals(animation)) {
                        currentAnimation = null;
                    }
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.startAllHeavyOperations, 512);
                }
            });
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.stopAllHeavyOperations, 512);
            currentAnimation.start();
        }

        private void cancelCurrentAnimation() {
            if (currentAnimation != null) {
                currentAnimation.cancel();
                currentAnimation = null;
            }
        }


        private boolean processTouchEvent(MotionEvent ev) {
            if (dismissed) {
                return false;
            }
            if (onContainerTouchEvent(ev)) {
                return true;
            }
            if (canDismissWithTouchOutside() && ev != null && (ev.getAction() == MotionEvent.ACTION_DOWN || ev.getAction() == MotionEvent.ACTION_MOVE) && !maybeStartTracking && ev.getPointerCount() == 1) {
                if (isTouchOutside(ev.getX(), ev.getY())) {
                    onDismissWithTouchOutside();
                    return true;
                }
                startedTrackingPointerId = ev.getPointerId(0);
                maybeStartTracking = true;
                cancelCurrentAnimation();
            } else if (ev == null || ev.getPointerId(0) == startedTrackingPointerId && (ev.getAction() == MotionEvent.ACTION_CANCEL || ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_POINTER_UP)) {
                maybeStartTracking = false;
                startedTrackingPointerId = -1;
                if (!dismissed && currentAnimation == null && currentSheetAnimation == null && containerView.getTranslationY() > 0) {
                    animateSheetBack();
                }
            }
            return true;
        }

        private boolean isTouchOutside(float x, float y) {
            return isTouchOutsideSheet(x, y);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            return processTouchEvent(ev);
        }

        @Override
        public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if (maybeStartTracking) {
                processTouchEvent(null);
            }
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }

        @Override
        public boolean dispatchKeyEventPreIme(KeyEvent event) {
            if (super.dispatchKeyEventPreIme(event)) {
                return true;
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        backDownSeen = true;
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (backDownSeen && !event.isCanceled() && predictImeHidden(true)) {
                        post(AttachSheetDialog.this::confirmBackImeHide);
                    }
                    backDownSeen = false;
                }
            }
            return false;
        }

        private boolean backDownSeen;

        @Override
        public void onWindowFocusChanged(boolean hasWindowFocus) {
            super.onWindowFocusChanged(hasWindowFocus);
            if (!hasWindowFocus) {
                backDownSeen = false;
            }
        }


        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            final int fullHeight = MeasureSpec.getSize(heightMeasureSpec);
            final boolean sizeChanged = windowWidth != 0 && (windowWidth != width || windowHeight != fullHeight);
            windowWidth = width;
            windowHeight = fullHeight;
            if (sizeChanged) {
                onWindowSizeChanged();
            }

            setMeasuredDimension(width, fullHeight);

            final int height = fullHeight;
            final int availableWidth = width - getSafeInsetLeft() - getSafeInsetRight();
            final boolean isPortrait = availableWidth < height;
            if (containerView != null) {
                int sheetWidth;
                if (isLargeScreen()) {
                    sheetWidth = (int) Math.min(dp(500), Math.min(width, fullHeight) * 0.8f);
                } else {
                    sheetWidth = isPortrait ? availableWidth : (int) Math.max(availableWidth * 0.8f, Math.min(dp(480), availableWidth));
                }
                if (getSheetAnchor(sheetAnchor) && sheetAnchor.width() < width) {
                    sheetWidth = Math.min(sheetWidth, sheetAnchor.width());
                }
                containerView.measure(
                    MeasureSpec.makeMeasureSpec(sheetWidth + backgroundPaddingLeft * 2, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST)
                );
            }
            final int childCount = getChildCount();
            for (int i = 0; i < childCount; i++) {
                final View child = getChildAt(i);
                if (child.getVisibility() == GONE || child == containerView) {
                    continue;
                }
                if (!onCustomMeasure(child, width, height)) {
                    measureChildWithMargins(child, MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), 0, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY), 0);
                }
            }
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            layoutCount--;
            if (containerView != null) {
                final int t = (bottom - top) - containerView.getMeasuredHeight();
                final int insetLeft = getSafeInsetLeft();
                int l = insetLeft + ((right - left) - insetLeft - getSafeInsetRight() - containerView.getMeasuredWidth()) / 2;
                if (getSheetAnchor(sheetAnchor) && sheetAnchor.width() < right - left) {
                    l = MathUtils.clamp(sheetAnchor.centerX() - containerView.getMeasuredWidth() / 2, 0, Math.max(0, (right - left) - containerView.getMeasuredWidth()));
                }
                containerView.layout(l, t, l + containerView.getMeasuredWidth(), t + containerView.getMeasuredHeight());
            }

            final int count = getChildCount();
            for (int i = 0; i < count; i++) {
                final View child = getChildAt(i);
                if (child.getVisibility() == GONE || child == containerView) {
                    continue;
                }
                if (onCustomLayout(child, left, top, right, bottom)) {
                    continue;
                }
                final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
                final int width = child.getMeasuredWidth();
                final int height = child.getMeasuredHeight();

                int gravity = lp.gravity;
                if (gravity == -1) {
                    gravity = Gravity.TOP | Gravity.LEFT;
                }
                final int childLeft;
                switch (gravity & Gravity.HORIZONTAL_GRAVITY_MASK) {
                    case Gravity.CENTER_HORIZONTAL:
                        childLeft = (right - left - width) / 2 + lp.leftMargin - lp.rightMargin;
                        break;
                    case Gravity.RIGHT:
                        childLeft = right - width - lp.rightMargin;
                        break;
                    case Gravity.LEFT:
                    default:
                        childLeft = lp.leftMargin;
                }
                final int childTop;
                switch (gravity & Gravity.VERTICAL_GRAVITY_MASK) {
                    case Gravity.CENTER_VERTICAL:
                        childTop = (bottom - top - height) / 2 + lp.topMargin - lp.bottomMargin;
                        break;
                    case Gravity.BOTTOM:
                        childTop = (bottom - top) - height - lp.bottomMargin;
                        break;
                    default:
                        childTop = lp.topMargin;
                }
                child.layout(childLeft, childTop, childLeft + width, childTop + height);
            }
            if (layoutCount == 0 && startAnimationRunnable != null) {
                final Runnable start = startAnimationRunnable;
                AndroidUtilities.cancelRunOnUIThread(start);
                start.run();
            }
        }

        @Override
        protected void onConfigurationChanged(Configuration newConfig) {
            super.onConfigurationChanged(newConfig);
            requestApplyInsets();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            Bulletin.addDelegate(this, new Bulletin.Delegate() {
                @Override
                public int getTopOffset(int tag) {
                    return getSafeInsetTop();
                }
            });
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            Bulletin.removeDelegate(this);
            resetKeyboardState();
            recycleDragVelocity();
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }


        @Override
        protected void onDraw(Canvas canvas) {
            if (containerView == null) {
                return;
            }
            final float left = containerView.getLeft() + backgroundPaddingLeft;
            final float right = containerView.getRight() - backgroundPaddingLeft;
            if (left > 0) {
                drawDim(canvas, 0, 0, left, getMeasuredHeight());
            }
            if (right < getMeasuredWidth()) {
                drawDim(canvas, right, 0, getMeasuredWidth(), getMeasuredHeight());
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (containerView == null) {
                return;
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && sheetInsets.ime == 0 && getSafeInsetBottom() > 0) {
                backgroundPaint.setColor(0xff000000);
                canvas.drawRect(0, getMeasuredHeight() - getSafeInsetBottom(), getMeasuredWidth(), getMeasuredHeight(), backgroundPaint);
            }
        }

        @Override
        protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
            try {
                return super.drawChild(canvas, child, drawingTime);
            } catch (Exception e) {
                FileLog.e(e);
            }
            return true;
        }
    }

    private static final class DimDrawable extends Drawable {
        private final Runnable onAlphaChanged;
        private int alpha = 255;

        DimDrawable(Runnable onAlphaChanged) {
            this.onAlphaChanged = onAlphaChanged;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
        }

        @Override
        public void setAlpha(int alpha) {
            if (this.alpha != alpha) {
                this.alpha = alpha;
                onAlphaChanged.run();
            }
        }

        @Override
        public int getAlpha() {
            return alpha;
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private final Paint dimPaint = new Paint();

    protected final void drawDim(@NonNull Canvas canvas, float l, float t, float r, float b) {
        final int alpha = backDrawable.getAlpha();
        if (alpha <= 0 || r <= l || b <= t || AndroidUtilities.makingGlobalBlurBitmap) {
            return;
        }
        dimPaint.setColor(0xFF000000);
        dimPaint.setAlpha(alpha);
        canvas.drawRect(l, t, r, b, dimPaint);
    }

    protected void onDimAlphaChanged() {
        container.invalidate();
        if (containerView != null) {
            containerView.invalidate();
        }
    }

    protected final boolean isTouchOutsideSheet(float x, float y) {
        if (containerView == null || isOpening()) {
            return false;
        }
        return x < containerView.getLeft() + backgroundPaddingLeft || x > containerView.getRight() - backgroundPaddingLeft
            || y < containerView.getY() + getSheetVisibleTop();
    }

    private final Rect sheetAnchor = new Rect();

    protected boolean getSheetAnchor(@NonNull Rect out) {
        return false;
    }

    protected float getSheetVisibleTop() {
        return 0;
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Window window = getWindow();
        window.setWindowAnimations(R.style.DialogNoAnimation);
        setContentView(container, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (Theme.getColor(Theme.key_actionBarDefault, null, true) == 0xffffffff) {
            container.setSystemUiVisibility(container.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        containerView.setVisibility(View.INVISIBLE);
        container.addView(containerView, 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));
        focusSink.setFocusable(true);
        focusSink.setFocusableInTouchMode(true);
        focusSink.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        container.addView(focusSink, new FrameLayout.LayoutParams(0, 0));

        final WindowManager.LayoutParams params = window.getAttributes();
        params.width = ViewGroup.LayoutParams.MATCH_PARENT;
        params.height = ViewGroup.LayoutParams.MATCH_PARENT;
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.dimAmount = 0;
        params.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
        AndroidUtilities.applyEdgeToEdgeLayoutParams(params);
        params.preferredRefreshRate = AndroidUtilities.screenMaxRefreshRate;
        window.setAttributes(params);
        writeSoftInputParams();
    }

    private void writeSoftInputParams() {
        final Window window = getWindow();
        if (window == null) {
            return;
        }
        final WindowManager.LayoutParams params = window.getAttributes();
        int mode = Build.VERSION.SDK_INT >= 30 || !focusable ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        if (focusable && softInputStateVisible) {
            mode |= WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
        }
        int flags = params.flags;
        if (focusable) {
            flags &= ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        } else {
            flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        }
        if (params.softInputMode != mode || params.flags != flags) {
            params.softInputMode = mode;
            params.flags = flags;
            window.setAttributes(params);
        }
    }

    public boolean isFocusable() {
        return focusable;
    }

    public void setFocusable(boolean value) {
        setFocusable(value, false);
    }

    public void setFocusable(boolean value, boolean showKeyboard) {
        if (focusable == value && softInputStateVisible == (value && showKeyboard)) {
            return;
        }
        final boolean focusChanged = focusable != value;
        focusable = value;
        softInputStateVisible = value && showKeyboard;
        writeSoftInputParams();
        if (focusChanged) {
            container.requestApplyInsets();
        }
    }

    public WindowVisibilityManager.Controller obtainWindowVisibilityController() {
        if (windowVisibilityManager == null) {
            windowVisibilityManager = new WindowVisibilityManager(getWindow());
        }
        return windowVisibilityManager.obtainController();
    }


    @Override
    public void show() {
        if (!AndroidUtilities.isSafeToShow(getContext())) {
            return;
        }
        super.show();
        writeSoftInputParams();
        resetKeyboardState();
        dismissed = false;
        cancelSheetAnimation();
        backDrawable.setAlpha(0);
        containerView.setTranslationY(Math.max(containerView.getHeight(), container.getHeight()));
        scheduleOpenAnimation();
    }

    private void scheduleOpenAnimation() {
        if (startAnimationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(startAnimationRunnable);
        }
        layoutCount = 2;
        AndroidUtilities.runOnUIThread(startAnimationRunnable = new Runnable() {
            @Override
            public void run() {
                if (startAnimationRunnable != this || dismissed) {
                    return;
                }
                startAnimationRunnable = null;
                if (!sheetInsets.valid) {
                    openWaitsForInsets = true;
                    return;
                }
                startOpenAnimation();
            }
        }, 150);
    }

    private void startOpenAnimation() {
        if (dismissed) {
            return;
        }
        containerView.setVisibility(View.VISIBLE);
        if (!onCustomOpenAnimation()) {
            containerView.setTranslationY(0);
            backDrawable.setAlpha(dimBehind ? dimBehindAlpha : 0);
            if (delegate != null) {
                delegate.onOpenAnimationEnd();
            }
        }
    }

    protected boolean onCustomOpenAnimation() {
        return false;
    }


    @Override
    public void dismiss() {
        if (delegate != null && !delegate.canDismiss()) {
            return;
        }
        if (dismissed) {
            return;
        }
        dismissed = true;
        openWaitsForInsets = false;
        if (onHideListener != null) {
            onHideListener.onDismiss(this);
        }
        cancelSheetAnimation();
        long duration = 0;
        onDismissAnimationStart();
        if (!allowCustomAnimation || !onCustomCloseAnimation()) {
            hideSoftInput(container.findFocus() != null ? container.findFocus() : container);
            currentSheetAnimationType = 2;
            currentSheetAnimation = new AnimatorSet();
            final ArrayList<Animator> animators = new ArrayList<>();
            if (containerView != null) {
                animators.add(ObjectAnimator.ofFloat(containerView, View.TRANSLATION_Y, getContainerViewHeight() + dp(10)));
            }
            animators.add(ObjectAnimator.ofInt(backDrawable, AnimationProperties.COLOR_DRAWABLE_ALPHA, 0));
            currentSheetAnimation.playTogether(animators);
            currentSheetAnimation.setDuration(duration = 250);
            currentSheetAnimation.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            currentSheetAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (currentSheetAnimation != null && currentSheetAnimation.equals(animation)) {
                        currentSheetAnimation = null;
                        currentSheetAnimationType = 0;
                        AndroidUtilities.runOnUIThread(() -> {
                            try {
                                dismissInternal();
                            } catch (Exception e) {
                                FileLog.e(e);
                            }
                        });
                    }
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.startAllHeavyOperations, 512);
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    if (currentSheetAnimation != null && currentSheetAnimation.equals(animation)) {
                        currentSheetAnimation = null;
                        currentSheetAnimationType = 0;
                    }
                }
            });
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.stopAllHeavyOperations, 512);
            currentSheetAnimation.start();
        }

        final Bulletin bulletin = Bulletin.getVisibleBulletin();
        if (bulletin != null && bulletin.isShowing() && bulletin.hideAfterBottomSheet) {
            if (duration > 0) {
                bulletin.hide((long) (duration * 0.6f));
            } else {
                bulletin.hide();
            }
        }
    }

    public void dismissWithButtonClick(int item) {
        if (dismissed) {
            return;
        }
        dismissed = true;
        cancelSheetAnimation();
        currentSheetAnimationType = 2;
        currentSheetAnimation = new AnimatorSet();
        currentSheetAnimation.playTogether(
            ObjectAnimator.ofFloat(containerView, View.TRANSLATION_Y, getContainerViewHeight() + dp(10)),
            ObjectAnimator.ofInt(backDrawable, AnimationProperties.COLOR_DRAWABLE_ALPHA, 0)
        );
        currentSheetAnimation.setDuration(180);
        currentSheetAnimation.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        currentSheetAnimation.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (currentSheetAnimation != null && currentSheetAnimation.equals(animation)) {
                    currentSheetAnimation = null;
                    currentSheetAnimationType = 0;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (onHideListener != null) {
                            onHideListener.onDismiss(AttachSheetDialog.this);
                        }
                        try {
                            dismissInternal();
                        } catch (Exception e) {
                            FileLog.e(e);
                        }
                    });
                }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.startAllHeavyOperations, 512);
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (currentSheetAnimation != null && currentSheetAnimation.equals(animation)) {
                    currentSheetAnimation = null;
                    currentSheetAnimationType = 0;
                }
            }
        });
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.stopAllHeavyOperations, 512);
        currentSheetAnimation.start();
    }

    protected void beginDismissNow() {
        if (startAnimationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(startAnimationRunnable);
            startAnimationRunnable = null;
        }
        openWaitsForInsets = false;
        cancelSheetAnimation();
        if (dismissed) {
            return;
        }
        dismissed = true;
        if (onHideListener != null) {
            onHideListener.onDismiss(this);
        }
        onDismissAnimationStart();
    }

    protected boolean isOpening() {
        return !dismissed && (startAnimationRunnable != null || openWaitsForInsets || currentSheetAnimationType == 1);
    }

    public void dismissInternal() {
        try {
            super.dismiss();
        } catch (Exception e) {
            FileLog.e(e, false);
        }
    }

    public void onDismissAnimationStart() {
    }

    protected boolean onCustomCloseAnimation() {
        return false;
    }

    protected void cancelSheetAnimation() {
        if (currentSheetAnimation != null) {
            currentSheetAnimation.cancel();
            currentSheetAnimation = null;
        }
        currentSheetAnimationType = 0;
    }

    public boolean isDismissed() {
        return dismissed;
    }

    @Override
    public boolean dispatchTouchEvent(@NonNull MotionEvent ev) {
        if (dismissed) {
            return false;
        }
        trackDragVelocity(ev);
        final boolean handled = super.dispatchTouchEvent(ev);
        if (predictedIme >= 0 && ev.getActionMasked() == MotionEvent.ACTION_UP && isTap(ev)) {
            final View focused = container.findFocus();
            if (focused instanceof android.widget.EditText && isTouchInside(focused, ev)) {
                onImeShowRequested();
            }
        }
        return handled;
    }

    private float touchDownX, touchDownY;
    private VelocityTracker dragVelocity;
    private int dragPointerId = -1;
    private boolean dragGestureCancelled;

    private void trackDragVelocity(@NonNull MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = ev.getRawX();
                touchDownY = ev.getRawY();
                dragPointerId = ev.getPointerId(0);
                dragGestureCancelled = false;
                if (dragVelocity == null) {
                    dragVelocity = VelocityTracker.obtain();
                } else {
                    dragVelocity.clear();
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragPointerId = ev.getPointerId(ev.getActionIndex());
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (ev.getPointerId(ev.getActionIndex()) == dragPointerId) {
                    dragPointerId = ev.getPointerId(ev.getActionIndex() == 0 ? 1 : 0);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                dragGestureCancelled = true;
                break;
        }
        if (dragVelocity != null) {
            dragVelocity.addMovement(ev);
        }
    }

    private void recycleDragVelocity() {
        if (dragVelocity != null) {
            dragVelocity.recycle();
            dragVelocity = null;
        }
        dragPointerId = -1;
    }

    protected float getDragVelocityY() {
        if (dragVelocity == null) {
            return 0;
        }
        dragVelocity.computeCurrentVelocity(1000);
        return dragPointerId >= 0 ? dragVelocity.getYVelocity(dragPointerId) : dragVelocity.getYVelocity();
    }

    private boolean isTap(@NonNull MotionEvent up) {
        final float slop = android.view.ViewConfiguration.get(container.getContext()).getScaledTouchSlop();
        final float dx = up.getRawX() - touchDownX, dy = up.getRawY() - touchDownY;
        return dx * dx + dy * dy <= slop * slop;
    }

    private final int[] touchLocation = new int[2];

    private boolean isTouchInside(@NonNull View view, @NonNull MotionEvent ev) {
        view.getLocationOnScreen(touchLocation);
        final float x = ev.getRawX(), y = ev.getRawY();
        return x >= touchLocation[0] && x < touchLocation[0] + view.getWidth() && y >= touchLocation[1] && y < touchLocation[1] + view.getHeight();
    }


    protected boolean onContainerTouchEvent(MotionEvent event) {
        return false;
    }

    protected boolean canDismissWithTouchOutside() {
        return canDismissWithTouchOutside;
    }

    public void setCanDismissWithTouchOutside(boolean value) {
        canDismissWithTouchOutside = value;
    }

    protected void onDismissWithTouchOutside() {
        dismiss();
    }

    protected boolean onCustomMeasure(View view, int width, int height) {
        return false;
    }

    protected boolean onCustomLayout(View view, int left, int top, int right, int bottom) {
        return false;
    }

    public void onThemeColorsChanged() {
    }

    public ArrayList<ThemeDescription> getThemeDescriptions() {
        return null;
    }

    public void setAllowNestedScroll(boolean value) {
        allowNestedScroll = value;
        if (!allowNestedScroll) {
            containerView.setTranslationY(0);
        }
    }


    public void setDelegate(BottomSheet.BottomSheetDelegateInterface delegate) {
        this.delegate = delegate;
    }

    public void setOnHideListener(OnDismissListener listener) {
        onHideListener = listener;
    }

    public RootView getContainer() {
        return container;
    }

    public ViewGroup getSheetContainer() {
        return containerView;
    }

    public ViewGroup getContainerView() {
        return containerView;
    }

    public int getContainerViewHeight() {
        return containerView != null ? containerView.getMeasuredHeight() : 0;
    }

    public Drawable getBackDrawable() {
        return backDrawable;
    }

    public int getBackgroundPaddingTop() {
        return backgroundPaddingTop;
    }

    public int getBackgroundPaddingLeft() {
        return backgroundPaddingLeft;
    }

    public int getSheetAnimationType() {
        return currentSheetAnimationType;
    }

    public int getCurrentAccount() {
        return currentAccount;
    }

    public Theme.ResourcesProvider getResourcesProvider() {
        return resourcesProvider;
    }

    protected int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }
}
