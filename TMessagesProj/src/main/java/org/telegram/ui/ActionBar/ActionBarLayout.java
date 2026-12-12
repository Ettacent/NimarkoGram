/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.ActionBar;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.Utilities.clamp01;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.RoundedCorner;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.math.MathUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.utils.ViewOutlineProviderImpl;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.BackButtonMenu;
import org.telegram.ui.EmptyBaseFragment;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.bots.BotWebViewSheet;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.AttachSheetDialog;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FloatingDebug.FloatingDebugController;
import org.telegram.ui.Components.FloatingDebug.FloatingDebugProvider;
import org.telegram.ui.Components.GroupCallPip;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Stories.StoryViewer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class ActionBarLayout extends FrameLayout implements INavigationLayout, FloatingDebugProvider {

    public boolean highlightActionButtons = false;
    private boolean attached;
    private boolean isSheet;
    private Window window;

    @Override
    public void setHighlightActionButtons(boolean highlightActionButtons) {
        this.highlightActionButtons = highlightActionButtons;
    }

    public boolean storyViewerAttached() {
        BaseFragment lastFragment = null;
        if (!fragmentsStack.isEmpty()) {
            lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
        }
        return lastFragment != null && lastFragment.getLastStoryViewer() != null && lastFragment.getLastStoryViewer().attachedToParent();
    }

    public class LayoutContainer extends FrameLayout {

        private Rect rect = new Rect();
        private boolean isKeyboardVisible;

        private int fragmentPanTranslationOffset;
        private Paint backgroundPaint = new Paint();
        private int backgroundColor;

        private boolean wasPortrait;

        public LayoutContainer(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        public void onViewAdded(View child) {
            super.onViewAdded(child);
            updateChildrenAccessibilityImportance();
            if (child instanceof BaseFragment.AttachedSheetWindow) {
                ViewCompat.requestApplyInsets(ActionBarLayout.this);
            }
        }

        @Override
        public void onViewRemoved(View child) {
            super.onViewRemoved(child);
            updateChildrenAccessibilityImportance();
            if (child instanceof BaseFragment.AttachedSheetWindow) {
                ViewCompat.requestApplyInsets(ActionBarLayout.this);
            }
        }

        private boolean topSheetDrawsBehindNavigationBar() {
            for (int i = getChildCount() - 1; i >= 0; i--) {
                final View child = getChildAt(i);
                if (child instanceof BaseFragment.AttachedSheetWindow && child.getVisibility() == VISIBLE) {
                    return attachedSheetDrawsBehindNavigationBar((BaseFragment.AttachedSheetWindow) child);
                }
            }
            return false;
        }

        private void updateChildrenAccessibilityImportance() {
            try {
                int topSheetIndex = -1;
                final int count = getChildCount();
                for (int i = count - 1; i >= 0; i--) {
                    View v = getChildAt(i);
                    if (v instanceof BaseFragment.AttachedSheetWindow && v.getVisibility() == VISIBLE) {
                        topSheetIndex = i;
                        break;
                    }
                }
                for (int i = 0; i < count; i++) {
                    View v = getChildAt(i);
                    if (v == null) continue;
                    int desired;
                    if (topSheetIndex == -1 || i == topSheetIndex) {
                        desired = IMPORTANT_FOR_ACCESSIBILITY_AUTO;
                    } else {
                        desired = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
                    }
                    if (v.getImportantForAccessibility() != desired) {
                        v.setImportantForAccessibility(desired);
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        private int navbarHeight;
        private int navbarColor;
        private LinearGradient navbarGradient;
        private Matrix navbarGradientMatrix = new Matrix();
        private Paint navbarPaint;

        @Override
        protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
            BaseFragment lastFragment = null;
            if (!fragmentsStack.isEmpty()) {
                lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
            }
            if (sheetFragment != null && sheetFragment.sheetsStack != null && !sheetFragment.sheetsStack.isEmpty()) {
                lastFragment = sheetFragment;
            }
            BaseFragment.AttachedSheet lastSheet = null;
            if (lastFragment != null) lastSheet = lastFragment.getLastSheet();
            if (lastSheet != null && lastSheet.isFullyVisible() && lastSheet.getWindowView() != child) {
                return true;
            }
            if (child instanceof ActionBar) {
                return super.drawChild(canvas, child, drawingTime);
            } else {
                int actionBarHeight = 0;
                int actionBarY = 0;
                int actionBarShadowAlpha = 0;
                int childCount = getChildCount();
                for (int a = 0; a < childCount; a++) {
                    View view = getChildAt(a);
                    if (view == child) {
                        continue;
                    }
                    if (view instanceof ActionBar && view.getVisibility() == VISIBLE) {
                        final ActionBar actionBar = (ActionBar) view;
                        if (actionBar.getCastShadows() && actionBar.getShadowAlpha() > 0) {
                            actionBarHeight = view.getMeasuredHeight();
                            actionBarY = (int) view.getY();
                            actionBarShadowAlpha = actionBar.getShadowAlpha();
                        }
                        break;
                    }
                }
                boolean result = super.drawChild(canvas, child, drawingTime);
                if (actionBarHeight != 0 && headerShadowDrawable != null) {
                    int wasAlpha = headerShadowDrawable.getAlpha();
                    headerShadowDrawable.setBounds(0, actionBarY + actionBarHeight, getMeasuredWidth(), actionBarY + actionBarHeight + headerShadowDrawable.getIntrinsicHeight());
                    headerShadowDrawable.setAlpha(actionBarShadowAlpha);
                    headerShadowDrawable.draw(canvas);
                    headerShadowDrawable.setAlpha(wasAlpha);
                }
                drawNavigationBarGradient(canvas, lastFragment);
                return result;
            }
        }

        private void drawNavigationBarGradient(Canvas canvas, BaseFragment fragment) {
            if (isLayersLayout || !drawNavigationBar || !isSupportEdgeToEdge || fragment == null || fragment.getListViewForSimpleGlass() != null) return;

            int height = AndroidUtilities.navigationBarHeight;
            if (height < dp(32)) return;
            height = (int) (height * 1.33f);

            final int color = fragment.getNavigationBarColor();

            if (height != navbarHeight || navbarColor != color || navbarPaint == null) {
                if (navbarPaint == null) {
                    navbarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                }
                navbarColor = color;
                navbarGradient = new LinearGradient(0, 0, 0, navbarHeight = height, new int[] { Theme.multAlpha(color, 0.1f), Theme.multAlpha(color, 1.0f) }, new float[] { 0, 0.88f }, Shader.TileMode.CLAMP);
                navbarPaint.setShader(navbarGradient);
            }
            navbarGradientMatrix.reset();
            navbarGradientMatrix.postTranslate(0, getHeight() - height);
            navbarGradient.setLocalMatrix(navbarGradientMatrix);
            canvas.drawRect(0, getHeight() - height, getWidth(), getHeight(), navbarPaint);
        }

        @Override
        public boolean hasOverlappingRendering() {
            if (materialTransitionActive || Build.VERSION.SDK_INT >= 28) {
                return true;
            }
            return false;
        }

        @Override
        protected void dispatchDraw(@NonNull Canvas canvas) {
            if (isLayersLayout) {
                super.dispatchDraw(canvas);
                return;
            }

            final int color = drawerLayoutContainer != null ?
                drawerLayoutContainer.getInternalNavbarPaint().getColor() :
                Theme.getColor(Theme.key_windowBackgroundGray);

            if (this == sheetContainer) {
                final float hasSheets = hasSheetsAnimator.set(sheetFragment != null && sheetFragment.hasSheet());
                if (hasSheets > 0) {
                    drawInsets(canvas, Theme.multAlpha(color, hasSheets), drawNavigationBar);
                }
            } else {
                final BaseFragment fragment = getLastFragment();
                if (fragment != null && !fragment.inPreviewMode) {
                    boolean drawNavbar = false;
                    if (this == containerView && edgeToEdgeSupportMode != EdgeToEdgeSupportMode.NONE) {
                        for (int a = getChildCount() - 1; a >= 0; a--) {
                            View child2 = getChildAt(a);
                            if (child2 instanceof BaseFragment.AttachedSheetWindow && child2.getVisibility() == VISIBLE) {
                                drawNavbar = !attachedSheetDrawsBehindNavigationBar((BaseFragment.AttachedSheetWindow) child2);
                                break;
                            }
                        }
                    }

                    drawInsets(canvas, color, drawNavbar);
                    if (drawNavbar && isSupportEdgeToEdge && getBottomTabsHeight(false) <= 0 && systemAndDisplayInsets != null && systemAndDisplayInsets.bottom > 0) {
                        super.dispatchDraw(canvas);
                        canvas.drawRect(0, getHeight() - systemAndDisplayInsets.bottom, getWidth(), getHeight(), Theme.fillingPaint(color));
                        return;
                    }
                }
            }
            super.dispatchDraw(canvas);
        }

        private void drawInsets(Canvas canvas, int color, boolean drawNavigationBar) {
            final int pLeft = getPaddingLeft();
            final int pRight = getPaddingRight();
            final int pBottom = getPaddingBottom();

            final Paint paint = Theme.fillingPaint(color);
            if (pLeft > 0 && edgeToEdgeSupportMode != EdgeToEdgeSupportMode.FULL) {
                canvas.drawRect(0, 0, pLeft + 1, getHeight(), paint);
            }
            if (pRight > 0 && edgeToEdgeSupportMode != EdgeToEdgeSupportMode.FULL) {
                canvas.drawRect(getWidth() - (pRight + 1), 0, getWidth(), getHeight(), paint);
            }
            if (pBottom > 0 && (edgeToEdgeSupportMode == EdgeToEdgeSupportMode.NONE || drawNavigationBar)) {
                canvas.drawRect(0, getHeight() - (pBottom + 1), getWidth(), getHeight(), paint);
            }
        }

        private boolean attachedSheetDrawsBehindNavigationBar(BaseFragment.AttachedSheetWindow sheet) {
            return sheet.drawBehindNavigationBar();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            boolean isPortrait = height > width;
            if (wasPortrait != isPortrait && isInPreviewMode()) {
                schedulePreviewCloseAfterRotation();
            }
            wasPortrait = isPortrait;

            int count = getChildCount();
            int actionBarHeight = 0;

            getWindowVisibleDisplayFrame(rect);

            if (bottomSheetTabs != null) {
                bottomSheetTabs.updateCurrentAccount();
            }

            for (int a = 0; a < count; a++) {
                View child = getChildAt(a);
                if (child instanceof ActionBar) {
                    child.measure(
                        MeasureSpec.makeMeasureSpec(width - getPaddingLeft() - getPaddingRight(), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.UNSPECIFIED));
                    actionBarHeight = child.getMeasuredHeight();
                    break;
                }
            }
            for (int a = 0; a < count; a++) {
                View child = getChildAt(a);
                if (!(child instanceof ActionBar)) {
                    if (child instanceof SimpleActionBarMenuOverlay) {
                        measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, 0);
                    } else if (child instanceof BaseFragment.AttachedSheetWindow) {
                        boolean drawBehindNavigationBar = attachedSheetDrawsBehindNavigationBar((BaseFragment.AttachedSheetWindow) child);
                        measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, getBottomTabsHeight(false) > 0 || !isSupportEdgeToEdge || drawBehindNavigationBar ? 0 : systemAndDisplayInsets.bottom);
                    } else if (child.getTag(R.id.sheet_attached_to_fragment_tag) != null || child.getFitsSystemWindows()) {
                        int addHeight = isSupportEdgeToEdge ? systemAndDisplayInsets.bottom : 0;
                        measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, addHeight);
                    } else {
                        measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, actionBarHeight);
                    }
                }
            }
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            final int count = getChildCount();
            final int paddingLeft = getPaddingLeft();

            int actionBarHeight = 0;
            for (int a = 0; a < count; a++) {
                View child = getChildAt(a);
                if (child instanceof ActionBar) {
                    actionBarHeight = child.getMeasuredHeight();
                    child.layout(paddingLeft, 0, paddingLeft + child.getMeasuredWidth(), actionBarHeight);
                    break;
                }
            }
            for (int a = 0; a < count; a++) {
                View child = getChildAt(a);
                if (!(child instanceof ActionBar)) {
                    FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) child.getLayoutParams();
                    if (child instanceof SimpleActionBarMenuOverlay || child.getTag(R.id.sheet_attached_to_fragment_tag) != null || child.getFitsSystemWindows() || child instanceof BaseFragment.AttachedSheetWindow) {
                        child.layout(
                            paddingLeft + layoutParams.leftMargin,
                            layoutParams.topMargin,
                            paddingLeft + layoutParams.leftMargin + child.getMeasuredWidth(),
                            layoutParams.topMargin + child.getMeasuredHeight()
                        );
                    } else {
                        child.layout(
                            paddingLeft + layoutParams.leftMargin,
                            layoutParams.topMargin + actionBarHeight,
                            paddingLeft + layoutParams.leftMargin + child.getMeasuredWidth(),
                            layoutParams.topMargin + actionBarHeight + child.getMeasuredHeight()
                        );
                    }
                }
            }

            isKeyboardVisible = isKeyboardVisibleForNavigation();
            if (waitingForKeyboardCloseRunnable != null && !containerView.isKeyboardVisible && !containerViewBack.isKeyboardVisible) {
                AndroidUtilities.cancelRunOnUIThread(waitingForKeyboardCloseRunnable);
                waitingForKeyboardCloseRunnable.run();
                waitingForKeyboardCloseRunnable = null;
            }
        }

        @Override
        public void addView(View child, int index, ViewGroup.LayoutParams params) {
            super.addView(child, index, params);
            applyInsets(this);
        }

        private void applyInsets(View fallback) {
            if (lastWindowInsetsCompat != null && getParent() == ActionBarLayout.this) {
                dispatchApplyWindowInsetsInternal(this, lastWindowInsetsCompat);
            } else if (fallback != null) {
                ViewCompat.requestApplyInsets(fallback);
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                /*final int bottomSheetHeight = isKeyboardVisible ? 0 : getBottomTabsHeight(true);
                if (ev.getY() > getHeight() - bottomSheetHeight) {
                    return false;
                }*/
            }
//            processMenuButtonsTouch(ev);
            boolean passivePreview = inPreviewMode && previewMenu == null;
            if ((passivePreview || transitionAnimationPreviewMode) && (ev.getActionMasked() == MotionEvent.ACTION_DOWN || ev.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN)) {
                return false;
            }
            try {
                return (!passivePreview || this != containerView) && super.dispatchTouchEvent(ev);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            return false;
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (fragmentPanTranslationOffset != 0) {
                int color = Theme.getColor(Theme.key_windowBackgroundWhite);
                if (backgroundColor != color) {
                    backgroundPaint.setColor(backgroundColor = Theme.getColor(Theme.key_windowBackgroundWhite));
                }
                canvas.drawRect(0, getMeasuredHeight() - fragmentPanTranslationOffset - 3, getMeasuredWidth(), getMeasuredHeight(), backgroundPaint);
            }
            super.onDraw(canvas);
        }

        private EdgeToEdgeSupportMode edgeToEdgeSupportMode;
        private boolean isSupportEdgeToEdge;
        private boolean drawNavigationBar;

        public void setShouldHandleBottomInsets(EdgeToEdgeSupportMode edgeToEdgeSupportMode) {
            if (this.edgeToEdgeSupportMode != edgeToEdgeSupportMode) {
                this.edgeToEdgeSupportMode = edgeToEdgeSupportMode;
                this.isSupportEdgeToEdge = edgeToEdgeSupportMode != EdgeToEdgeSupportMode.NONE;
                applyInsets((View) getParent());
            }
        }
        public void setDrawNavigationBar(boolean drawNavigationBar) {
            if (this.drawNavigationBar != drawNavigationBar) {
                this.drawNavigationBar = drawNavigationBar;
                invalidate();
            }
        }

        public void setFragmentPanTranslationOffset(int fragmentPanTranslationOffset) {
            this.fragmentPanTranslationOffset = fragmentPanTranslationOffset;
            invalidate();
        }

        float lastY, startY;
        // for menu buttons to be clicked by hover:
        private float pressX, pressY;
        private boolean allowToPressByHover;
        public void processMenuButtonsTouch(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                startY = event.getY();
            }
            if (isInPreviewMode() && previewMenu == null) {
                lastY = event.getY();
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    finishPreviewFragment();
                } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
                    float dy = startY - lastY;
                    movePreviewFragment(dy);
                    if (dy < 0) {
                        startY = lastY;
                    }
                }
                return;
            }
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                pressX = event.getX();
                pressY = event.getY();
                allowToPressByHover = false;
            } else if (event.getAction() == MotionEvent.ACTION_MOVE || event.getAction() == MotionEvent.ACTION_UP) {
                if (previewMenu != null && highlightActionButtons) {
//                    movePreviewFragment(Math.min(pressY, AndroidUtilities.displaySize.y * .4f) - event.getY());
                    if (!allowToPressByHover && Math.sqrt(Math.pow(pressX - event.getX(), 2) + Math.pow(pressY - event.getY(), 2)) > dp(30)) {
                        allowToPressByHover = true;
                    }
                    if (allowToPressByHover && (previewMenu.getSwipeBack() == null || !previewMenu.getSwipeBack().isForegroundOpen())) {
                        for (int i = 0; i < previewMenu.getItemsCount(); ++i) {
                            ActionBarMenuSubItem button = (ActionBarMenuSubItem) previewMenu.getItemAt(i);
                            if (button != null) {
                                Drawable ripple = button.getBackground();
                                button.getGlobalVisibleRect(AndroidUtilities.rectTmp2);
                                boolean shouldBeEnabled = AndroidUtilities.rectTmp2.contains((int) event.getX(), (int) event.getY()),
                                        enabled = ripple.getState().length == 2;
                                if (event.getAction() == MotionEvent.ACTION_MOVE) {
                                    if (shouldBeEnabled != enabled) {
                                        ripple.setState(shouldBeEnabled ? new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled} : new int[]{});
                                        if (shouldBeEnabled) {
                                            if (!app.nimarkogram.messenger.AppConfig.disableVibration) {
                                                AndroidUtilities.vibrateCursor(button);
                                            }
                                        }
                                    }
                                } else if (event.getAction() == MotionEvent.ACTION_UP) {
                                    if (shouldBeEnabled) {
                                        button.performClick();
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                if (previewMenu != null && highlightActionButtons) {
                    int alpha = 255;
                    alpha = Theme.moveUpDrawable.getAlpha();
                    ValueAnimator arrowAlphaUpdate = ValueAnimator.ofFloat(alpha, 0);
                    arrowAlphaUpdate.addUpdateListener(a -> {
                        Theme.moveUpDrawable.setAlpha(((Float) a.getAnimatedValue()).intValue());
                        if (drawerLayoutContainer != null) {
                            drawerLayoutContainer.invalidate();
                        }
                        if (containerView != null) {
                            containerView.invalidate();
                        }
                        ActionBarLayout.this.invalidate();
                    });
                    arrowAlphaUpdate.setDuration(150);
                    arrowAlphaUpdate.setInterpolator(CubicBezierInterpolator.DEFAULT);
                    arrowAlphaUpdate.start();
                    ObjectAnimator containerTranslationUpdate = ObjectAnimator.ofFloat(containerView, View.TRANSLATION_Y, 0);
                    containerTranslationUpdate.setDuration(150);
                    containerTranslationUpdate.setInterpolator(CubicBezierInterpolator.DEFAULT);
                    containerTranslationUpdate.start();
                }
                highlightActionButtons = false;
            }
        }
    }

    @Override
    public boolean allowSwipe() {
        return (sheetFragment == null || sheetFragment.getLastSheet() == null || !sheetFragment.getLastSheet().isShown());
    }

    public boolean hasShownLayoutSheet() {
        return sheetFragment != null && sheetFragment.hasShownSheet();
    }

    private static Drawable headerShadowDrawable;
    private static Drawable layerShadowDrawable;

    private Runnable waitingForKeyboardCloseRunnable;
    private Runnable delayedOpenAnimationRunnable;

    private boolean inBubbleMode;

    private boolean inPreviewMode;
    private BaseFragment previewRotationCloseFragment;
    private boolean previewOpenAnimationInProgress;
    private ColorDrawable previewBackgroundDrawable;

    public LayoutContainer containerView;
    public LayoutContainer containerViewBack;
    public LayoutContainer sheetContainer;
    private DrawerLayoutContainer drawerLayoutContainer;
    private ActionBar currentActionBar;
    private BottomSheetTabs bottomSheetTabs;
    private final Runnable invalidateBottomSheetTabs = this::invalidate;
    private final Runnable relayoutBottomSheetTabs = this::relayout;
    private BottomSheetTabs.ClipTools bottomSheetTabsClip;

    private EmptyBaseFragment sheetFragment;
    public EmptyBaseFragment getSheetFragment() {
        return getSheetFragment(true);
    }
    public EmptyBaseFragment getSheetFragment(boolean create) {
        if (parentActivity == null)
            return null;
        if (sheetFragment == null) {
            sheetFragment = new EmptyBaseFragment() {
                @Override
                protected void updateSheetsVisibility() {
                    super.updateSheetsVisibility();
                    invalidate();
                }
            };
            sheetFragment.setParentLayout(this);
            View fragmentView = sheetFragment.fragmentView;
            if (fragmentView == null) {
                fragmentView = sheetFragment.performCreateView(parentActivity);
            }
            if (fragmentView.getParent() != sheetContainer) {
                AndroidUtilities.removeFromParent(fragmentView);
                sheetContainer.addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                sheetContainer.setShouldHandleBottomInsets(sheetFragment.getEdgeToEdgeSupportMode());
                sheetContainer.setDrawNavigationBar(sheetFragment.drawEdgeNavigationBar());
            }
            sheetFragment.onResume();
            sheetFragment.onBecomeFullyVisible();
        }
        return sheetFragment;
    }

    private BaseFragment newFragment;
    private BaseFragment oldFragment;

    /* Contest */
    private ActionBarPopupWindow.ActionBarPopupWindowLayout previewMenu;

    private AnimatorSet currentAnimation;
    private DecelerateInterpolator decelerateInterpolator = new DecelerateInterpolator(1.5f);
    private OvershootInterpolator overshootInterpolator = new OvershootInterpolator(1.02f);
    private AccelerateDecelerateInterpolator accelerateDecelerateInterpolator = new AccelerateDecelerateInterpolator();

    public float innerTranslationX;

    private boolean maybeStartTracking;
    protected boolean startedTracking;
    private int startedTrackingX;
    private int startedTrackingY;
    protected boolean animationInProgress;
    private VelocityTracker velocityTracker;
    private View layoutToIgnore;
    private boolean beginTrackingSent;
    private boolean transitionAnimationInProgress;
    private boolean transitionAnimationPreviewMode;
    private ArrayList<int[]> animateStartColors = new ArrayList<>();
    private ArrayList<int[]> animateEndColors = new ArrayList<>();

    StartColorsProvider startColorsProvider = new StartColorsProvider();
    public MessageDrawable messageDrawableOutStart;
    public MessageDrawable messageDrawableOutMediaStart;
    public ThemeAnimationSettings.onAnimationProgress animationProgressListener;

    private ArrayList<ArrayList<ThemeDescription>> themeAnimatorDescriptions = new ArrayList<>();
    private ArrayList<ThemeDescription> presentingFragmentDescriptions;
    private ArrayList<ThemeDescription.ThemeDescriptionDelegate> themeAnimatorDelegate = new ArrayList<>();

    private int[] themeKeysStart;
    private int[] animatedThemeKeys, animatedThemeKeysStart, animatedThemeKeysEnd;
    private int animatedThemeKeysCount;
    private Theme.ResourcesProvider animatedThemeKeysProvider;

    private static int themeKeyColor(int key, Theme.ResourcesProvider resourcesProvider, boolean ignoreAnimation) {
        if (resourcesProvider != null) {
            return resourcesProvider.getColor(key);
        }
        return Theme.getColor(key, null, ignoreAnimation);
    }

    private int[] snapshotThemeKeysStart(Theme.ResourcesProvider resourcesProvider) {
        try {
            final int n = Theme.colorsCount;
            final int[] colors = new int[n];
            for (int key = 0; key < n; ++key) {
                colors[key] = themeKeyColor(key, resourcesProvider, false);
            }
            return colors;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private void snapshotThemeKeysEnd(Theme.ResourcesProvider resourcesProvider) {
        animatedThemeKeysCount = 0;
        animatedThemeKeysProvider = resourcesProvider;
        if (themeKeysStart == null) {
            return;
        }
        try {
            final int n = Math.min(Theme.colorsCount, themeKeysStart.length);
            if (animatedThemeKeys == null || animatedThemeKeys.length < n) {
                animatedThemeKeys = new int[n];
                animatedThemeKeysStart = new int[n];
                animatedThemeKeysEnd = new int[n];
            }
            for (int key = 0; key < n; ++key) {
                final int end = themeKeyColor(key, resourcesProvider, true);
                if (end != themeKeysStart[key] && isInterpolatableThemeKey(key, themeKeysStart[key], end)) {
                    animatedThemeKeys[animatedThemeKeysCount] = key;
                    animatedThemeKeysStart[animatedThemeKeysCount] = themeKeysStart[key];
                    animatedThemeKeysEnd[animatedThemeKeysCount] = end;
                    animatedThemeKeysCount++;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
            animatedThemeKeysCount = 0;
        } finally {
            themeKeysStart = null;
        }
    }

    private static boolean isInterpolatableThemeKey(int key, int start, int end) {
        if (key == Theme.key_wallpaperFileOffset || key == Theme.key_chat_outBubbleGradientAnimated || key == Theme.key_chat_wallpaper_gradient_rotation) {
            return false;
        }
        if (key == Theme.key_chat_outBubbleGradient1 || key == Theme.key_chat_outBubbleGradient2 || key == Theme.key_chat_outBubbleGradient3
                || key == Theme.key_chat_wallpaper || key == Theme.key_chat_wallpaper_gradient_to1 || key == Theme.key_chat_wallpaper_gradient_to2 || key == Theme.key_chat_wallpaper_gradient_to3) {
            return start != 0 && end != 0;
        }
        return true;
    }

    private void applyAnimatedThemeKeys(float value) {
        for (int i = 0; i < animatedThemeKeysCount; ++i) {
            final int color = ColorUtils.blendARGB(animatedThemeKeysStart[i], animatedThemeKeysEnd[i], value);
            if (animatedThemeKeysProvider != null) {
                animatedThemeKeysProvider.setAnimatedColor(animatedThemeKeys[i], color);
            } else {
                Theme.setAnimatedColor(animatedThemeKeys[i], color);
            }
        }
    }

    private void clearAnimatedThemeKeys() {
        animatedThemeKeysCount = 0;
        animatedThemeKeysProvider = null;
        themeKeysStart = null;
    }
    private AnimatorSet themeAnimatorSet;
    private int themeAnimationGeneration;
    private float themeAnimationValue;
    private boolean animateThemeAfterAnimation;
    private Theme.ThemeInfo animateSetThemeAfterAnimation;
    private boolean animateSetThemeAfterAnimationApply;
    private boolean animateSetThemeNightAfterAnimation;
    private int animateSetThemeAccentIdAfterAnimation;
    private boolean rebuildAfterAnimation;
    private boolean rebuildLastAfterAnimation;
    private boolean showLastAfterAnimation;
    private long pendingIconPackRebuildGeneration = Long.MIN_VALUE;
    private long appliedIconPackRebuildGeneration = Long.MIN_VALUE;
    private long navigationEpoch;
    private long deferredProfileNavigationGeneration;
    private long transitionAnimationStartTime;
    private boolean inActionMode;
    private int startedTrackingPointerId = -1;
    private Runnable onCloseAnimationEndRunnable;
    private Runnable onOpenAnimationEndRunnable;
    private Runnable previewTransitionTimeoutRunnable;
    private Runnable slideTransitionTimeoutRunnable;
    private SpringAnimation slideTransitionSpring;
    private boolean useAlphaAnimations;
    private View backgroundView;
    private boolean removeActionBarExtraHeight;
    private Runnable animationRunnable;

    private float animationProgress;
    private long lastFrameTime;
    private boolean materialTransitionActive;
    private View materialRoundedSurface;
    private ViewOutlineProvider materialOriginalOutline;
    private boolean materialOriginalClip;
    private int materialGestureOutlineBottom = -1;
    private final ViewOutlineProvider materialGestureOutline = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            float radius = dp(28) * MaterialSharedAxisMotion.gestureCornerProgress(materialGestureProgress);
            materialGestureOutlineBottom = getMaterialGestureOutlineBottom(view);
            outline.setRoundRect(0, 0, view.getWidth(), materialGestureOutlineBottom, radius);
        }
    };
    private View materialTopSurface;
    private float materialTopAlpha;
    private float materialBottomAlpha = 1f;
    private final Paint materialTopPaint = new Paint();
    private final Paint materialBottomPaint = new Paint();
    private boolean materialGestureActive;
    private float materialGestureProgress;
    private float materialGestureDirection = 1f;
    private final Paint materialTransitionPaint = new Paint();

    private String titleOverlayText;
    private int titleOverlayTextId;
    private Runnable overlayAction;

    private INavigationLayoutDelegate delegate;
    protected Activity parentActivity;
    private final boolean main;
    private boolean isLayersLayout;
    private boolean isRightLayout;

    private List<BaseFragment> fragmentsStack;
    private List<BackButtonMenu.PulledDialog> pulledDialogs;
    private Rect rect = new Rect();
    private boolean delayedAnimationResumed;
    private Runnable onFragmentStackChangedListener;

    private int overrideWidthOffset = -1;

    private boolean withShadow;
    private final Path clipPath = new Path();
    private float[] radii = new float[8];

    public ActionBarLayout(Context context, boolean main) {
        super(context);
        parentActivity = (Activity) context;
        this.main = main;

        if (layerShadowDrawable == null) {
            layerShadowDrawable = getResources().getDrawable(R.drawable.layer_shadow);
            headerShadowDrawable = getResources().getDrawable(R.drawable.header_shadow).mutate();
        }

        // the default FrameLayout willNotDraw optimisation and pre-create the MenuDrawable
        // so the draw() override that crossfades both action bars is reliably invoked.
        if (USE_ACTIONBAR_CROSSFADE) {
            setWillNotDraw(false);
            menuDrawable = new MenuDrawable(MenuDrawable.TYPE_DEFAULT);
            menuDrawable.setRoundCap();
        }

        ViewCompat.setOnApplyWindowInsetsListener(this, this::onApplyWindowInsets);
    }

    public void setIsLayersLayout() {
        isLayersLayout = true;
    }

    public void setIsRightLayout() {
        isRightLayout = true;
    }

    @Override
    public boolean isRightLayout() {
        return isRightLayout;
    }

    @Override
    public boolean isLayersLayout() {
        return isLayersLayout;
    }

    @Override
    public void setFragmentStack(@NonNull List<BaseFragment> stack) {
        Objects.requireNonNull(stack, "stack");
        if (fragmentsStack != null) {
            cancelNavigationAnimationsForStackReset();
        }
        this.fragmentsStack = stack;

        if (bottomSheetTabs != null) {
            bottomSheetTabs.stopListening(invalidateBottomSheetTabs, relayoutBottomSheetTabs);
            AndroidUtilities.removeFromParent(bottomSheetTabs);
            bottomSheetTabs = null;
        }

        LayoutParams layoutParams;
        if (main) {
            bottomSheetTabs = new BottomSheetTabs(parentActivity, this);
            bottomSheetTabsClip = new BottomSheetTabs.ClipTools(bottomSheetTabs);
            bottomSheetTabs.listen(invalidateBottomSheetTabs, relayoutBottomSheetTabs);
            layoutParams = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68 + 8));
            layoutParams.gravity = Gravity.BOTTOM | Gravity.FILL_HORIZONTAL;
            addView(bottomSheetTabs, layoutParams);

            if (LaunchActivity.instance.getBottomSheetTabsOverlay() != null) {
                LaunchActivity.instance.getBottomSheetTabsOverlay().setTabsView(bottomSheetTabs);
            }
        }

        if (containerViewBack != null) {
            AndroidUtilities.removeFromParent(containerViewBack);
        }
        this.containerViewBack = new LayoutContainer(parentActivity);
        addView(containerViewBack);
        layoutParams = (LayoutParams) containerViewBack.getLayoutParams();
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
        containerViewBack.setLayoutParams(layoutParams);

        if (containerView != null) {
            AndroidUtilities.removeFromParent(containerView);
        }
        containerView = new LayoutContainer(parentActivity);
        addView(containerView);
        layoutParams = (LayoutParams) containerView.getLayoutParams();
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
        containerView.setLayoutParams(layoutParams);

        if (sheetContainer != null) {
            AndroidUtilities.removeFromParent(sheetContainer);
        }
        sheetContainer = new LayoutContainer(parentActivity);
        hasSheetsAnimator.setParent(sheetContainer);
        addView(sheetContainer);
        layoutParams = (LayoutParams) sheetContainer.getLayoutParams();
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
        sheetContainer.setLayoutParams(layoutParams);
        if (sheetFragment != null) {
            sheetFragment.setParentLayout(this);
            View fragmentView = sheetFragment.fragmentView;
            if (fragmentView == null) {
                fragmentView = sheetFragment.performCreateView(parentActivity);
            }
            if (fragmentView.getParent() != sheetContainer) {
                AndroidUtilities.removeFromParent(fragmentView);
                sheetContainer.addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                sheetContainer.setShouldHandleBottomInsets(sheetFragment.getEdgeToEdgeSupportMode());
            }
            sheetFragment.onResume();
            sheetFragment.onBecomeFullyVisible();
        }

        for (BaseFragment fragment : fragmentsStack) {
            fragment.setParentLayout(this);
        }
        checkNeedRebuild();
    }

    @Override
    public void setIsSheet(boolean isSheet) {
        this.isSheet = isSheet;
    }

    @Override
    public boolean isSheet() {
        return isSheet;
    }

    @Override
    public void updateTitleOverlay() {
        BaseFragment fragment = getLastFragment();
        if (fragment != null) {
            fragment.setTitleOverlayText(titleOverlayText, titleOverlayTextId, overlayAction);
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!fragmentsStack.isEmpty()) {
            for (int a = 0, N = fragmentsStack.size(); a < N; a++) {
                BaseFragment fragment = fragmentsStack.get(a);
                fragment.onConfigurationChanged(newConfig);
                if (fragment.visibleDialog instanceof BottomSheet) {
                    ((BottomSheet) fragment.visibleDialog).onConfigurationChanged(newConfig);
                }
            }
        }
    }

    public boolean isKeyboardVisible;
    private int[] measureSpec = new int[2];
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        isKeyboardVisible = isKeyboardVisibleForNavigation();
        BaseFragment lastFragment = null;
        if (!fragmentsStack.isEmpty()) {
            lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
        }
        if (lastFragment != null && !lastFragment.isSupportEdgeToEdge() && storyViewerAttached()) {
            //remeasure only storyViewer if keyboard visibility changed
            int keyboardHeight = measureKeyboardHeight();
            lastFragment.setKeyboardHeightFromParent(keyboardHeight);
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec) + keyboardHeight, MeasureSpec.EXACTLY));
            return;
        }
        if (delegate != null) {
            measureSpec[0] = widthMeasureSpec;
            measureSpec[1] = heightMeasureSpec;
            delegate.onMeasureOverride(measureSpec);
            widthMeasureSpec = measureSpec[0];
            heightMeasureSpec = measureSpec[1];
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private boolean lastPortrait;
    private int savedBottomSheetTabsTop;
    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        final boolean isPortrait = getHeight() > getWidth();
        if (lastPortrait != isPortrait) {
            lastPortrait = isPortrait;
            savedBottomSheetTabsTop = 0;
        }

        final int count = getChildCount();

        final int parentLeft = getPaddingLeft();
        final int parentRight = right - left - getPaddingRight();

        final int parentTop = getPaddingTop();
        final int parentBottom = bottom - top - getPaddingBottom();

        for (int i = 0; i < count; i++) {
            final View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                if (child == bottomSheetTabs) {
                    bottomSheetTabs.updateCurrentAccount();
                }

                final LayoutParams lp = (LayoutParams) child.getLayoutParams();

                final int width = child.getMeasuredWidth();
                final int height = child.getMeasuredHeight();

                int childLeft;
                int childTop;

                int gravity = lp.gravity;
                if (gravity == -1) {
                    gravity = Gravity.TOP | Gravity.START;
                }

                final int layoutDirection = getLayoutDirection();
                final int absoluteGravity = Gravity.getAbsoluteGravity(gravity, layoutDirection);
                final int verticalGravity = gravity & Gravity.VERTICAL_GRAVITY_MASK;

                switch (absoluteGravity & Gravity.HORIZONTAL_GRAVITY_MASK) {
                    case Gravity.CENTER_HORIZONTAL:
                        childLeft = parentLeft + (parentRight - parentLeft - width) / 2 +
                                lp.leftMargin - lp.rightMargin;
                        break;
                    case Gravity.RIGHT:
                        childLeft = parentRight - width - lp.rightMargin;
                        break;
                    case Gravity.LEFT:
                    default:
                        childLeft = parentLeft + lp.leftMargin;
                }

                switch (verticalGravity) {
                    case Gravity.TOP:
                        childTop = parentTop + lp.topMargin;
                        break;
                    case Gravity.CENTER_VERTICAL:
                        childTop = parentTop + (parentBottom - parentTop - height) / 2 +
                                lp.topMargin - lp.bottomMargin;
                        break;
                    case Gravity.BOTTOM:
                        childTop = parentBottom - height - lp.bottomMargin;
                        break;
                    default:
                        childTop = parentTop + lp.topMargin;
                }

                if (child == bottomSheetTabs && savedBottomSheetTabsTop != 0 && (isKeyboardVisible || getParent() instanceof View && ((View) getParent()).getHeight() > getHeight())) {
                    childTop = savedBottomSheetTabsTop;
                } else if (child == bottomSheetTabs) {
                    savedBottomSheetTabsTop = childTop;
                }
                child.layout(childLeft, childTop, childLeft + width, childTop + height);
            }
        }
    }

    @Override
    public void setInBubbleMode(boolean value) {
        inBubbleMode = value;
    }

    @Override
    public boolean isInBubbleMode() {
        return inBubbleMode;
    }

    @Override
    public void drawHeaderShadow(Canvas canvas, int alpha, int y) {
        if (headerShadowDrawable != null && SharedConfig.drawActionBarShadow) {
            alpha = alpha / 2;
            if (headerShadowDrawable.getAlpha() != alpha) {
                headerShadowDrawable.setAlpha(alpha);
            }
            headerShadowDrawable.setBounds(0, y, getMeasuredWidth(), y + headerShadowDrawable.getIntrinsicHeight());
            headerShadowDrawable.draw(canvas);
        }
    }

    @Keep
    public void setInnerTranslationX(float value) {
        innerTranslationX = value;
        invalidate();

        if (fragmentsStack.size() >= 2 && containerView.getMeasuredWidth() > 0) {
            float progress;

            if (materialGestureActive) {
                progress = materialGestureProgress;
            } else if (newBackTransitions() && slideTransitionSpring == null) {
                progress = Utilities.clamp01(value / (6 * dp(56)));
            } else {
                progress = value / containerView.getMeasuredWidth();
            }
            final BaseFragment prevFragment = fragmentsStack.get(fragmentsStack.size() - 2);
            prevFragment.onSlideProgress(false, progress);
            final BaseFragment currFragment = fragmentsStack.get(fragmentsStack.size() - 1);
            float ratio = MathUtils.clamp(2f * progress, 0f, 1f);
            if (currFragment.isBeginToShow()) {
                int currNavigationBarColor = currFragment.getNavigationBarColor();
                int prevNavigationBarColor = prevFragment.getNavigationBarColor();
                if (currNavigationBarColor != prevNavigationBarColor) {
                    currFragment.setNavigationBarColor(ColorUtils.blendARGB(currNavigationBarColor, prevNavigationBarColor, ratio));
                }
            }
            // NimarkoGram: the per-fragment status-bar overlay blend that used to live here was DROPPED — 12.9.0
            // removed the whole slide-time setStatusBarColor block (and the LIGHT/DARK_STATUS_BAR_OVERLAY
            // constants + SharedConfig.noStatusBar it relied on), moving status-bar handling to edge-to-edge.
            // Following upstream; our NG refinement is moot with the block gone.
        }
    }

    @Keep
    public float getInnerTranslationX() {
        return innerTranslationX;
    }

    @Override
    public void onResume() {
//        if (transitionAnimationInProgress) {
//            if (currentAnimation != null) {
//                currentAnimation.cancel();
//                currentAnimation = null;
//            }
//            if (animationRunnable != null) {
//                AndroidUtilities.cancelRunOnUIThread(animationRunnable);
//                animationRunnable = null;
//            }
//            if (waitingForKeyboardCloseRunnable != null) {
//                AndroidUtilities.cancelRunOnUIThread(waitingForKeyboardCloseRunnable);
//                waitingForKeyboardCloseRunnable = null;
//            }
//            if (onCloseAnimationEndRunnable != null) {
//                onCloseAnimationEnd();
//            } else if (onOpenAnimationEndRunnable != null) {
//                onOpenAnimationEnd();
//            }
//        }
        if (!fragmentsStack.isEmpty()) {
            BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
            lastFragment.onResume();
        }
        if (sheetFragment != null) {
            sheetFragment.onResume();
        }
    }

    @Override
    public void onUserLeaveHint() {
        if (!fragmentsStack.isEmpty()) {
            BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
            lastFragment.onUserLeaveHint();
        }
        if (sheetFragment != null) {
            sheetFragment.onUserLeaveHint();
        }
    }

    @Override
    public void onPause() {
        if (transitionAnimationInProgress && (getLastFragment() instanceof org.telegram.ui.ProfileActivity
                || oldFragment instanceof org.telegram.ui.ProfileActivity
                || newFragment instanceof org.telegram.ui.ProfileActivity)) {
            onAnimationEndCheck(true);
        }
        if (!fragmentsStack.isEmpty()) {
            BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
            lastFragment.onPause();
        }
        if (sheetFragment != null) {
            sheetFragment.onPause();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return animationInProgress || checkTransitionAnimation() || onTouchEvent(ev);
    }

    @Override
    public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
        // A child may ask us not to intercept while the edge gesture is still pending. Honor that
        // request, but never tear down a swipe which ActionBarLayout has already intercepted: the
        // old onTouchEvent(null) path only cleared the tracking flags and left both containers at
        // their current translations, permanently stranding the page between two fragments.
        if (disallowIntercept && maybeStartTracking && !startedTracking) {
            clearPendingSlideTracking();
        }
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
    }

    @Override
    public boolean dispatchKeyEventPreIme(KeyEvent event) {
        if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
            return delegate != null && delegate.onPreIme() || super.dispatchKeyEventPreIme(event);
        }
        return super.dispatchKeyEventPreIme(event);
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        refreshMaterialGestureOutlineBounds();
        if (bottomSheetTabs != null && getBottomTabsHeight(true) > 0) {
            canvas.drawRect(0, getHeight() - (systemAndDisplayInsets.bottom + bottomSheetTabs.getMeasuredHeight()),
                    getWidth(), getHeight(), bottomSheetTabs.getBackgroundPaint());
        }

        withShadow = true;
        if (isLayersLayout) {
            canvas.save();
            final float r = dp(24);
            AndroidUtilities.rectTmp.set(0, 0, getWidth(), getHeight());
            clipPath.rewind();
            clipPath.addRoundRect(AndroidUtilities.rectTmp, r, r, Path.Direction.CW);
            canvas.clipPath(clipPath);
        }
        if (materialTransitionActive) {
            final int transitionSaveCount = canvas.save();
            if (bottomSheetTabsClip != null) {
                bottomSheetTabsClip.clip(canvas, false, isKeyboardVisible, getWidth(), (int) getY() + getHeight(), 1.0f);
            }
            canvas.drawRect(getPaddingLeft(), 0, getWidth() - getPaddingRight(), getHeight(), materialTransitionPaint);
            canvas.restoreToCount(transitionSaveCount);
        }
        super.dispatchDraw(canvas);
        if (isLayersLayout) {
            canvas.restore();
        }
    }

    private final AnimatedFloat hasSheetsAnimator = new AnimatedFloat(this, 280, CubicBezierInterpolator.EASE_OUT_QUINT);

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (drawerLayoutContainer != null && drawerLayoutContainer.isDrawCurrentPreviewFragmentAbove()) {
            if (inPreviewMode || transitionAnimationPreviewMode || previewOpenAnimationInProgress) {
                if (child == (oldFragment != null && oldFragment.inPreviewMode ? containerViewBack : containerView)) {
                    drawerLayoutContainer.invalidate();
                    return false;
                }
            }
        }

        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int translationX = (int) innerTranslationX + getPaddingRight();
        int clipLeft = getPaddingLeft();
        int clipRight = width + getPaddingLeft();
        int backOffset = 0;

        if (child == containerViewBack) {
            clipRight = translationX + dp(1);
        } else if (child == containerView) {
            clipLeft = translationX;
        }

        final int restoreCount2 = canvas.save();
        if (child != bottomSheetTabs && bottomSheetTabsClip != null) {
            bottomSheetTabsClip.clip(canvas, withShadow, isKeyboardVisible, getWidth(), (int) getY() + getHeight(), 1.0f);
            withShadow = false;
        }
        if (!materialTransitionActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isSheet && (!USE_SPRING_ANIMATION || !isTransitionAnimationInProgress() && !animationInProgress) && (translationX != 0 || overrideWidthOffset != -1)) {
            if (child == containerView) {
                final WindowInsets insets = getRootWindowInsets();
                if (insets != null) {
                    AndroidUtilities.rectTmp.set(translationX, 0, translationX + getWidth(), getHeight());
                    if (newBackTransitions()) {
                        final float scale;
                        if (predictiveBackInProgress) {
                            scale = lerp(1.00f, lerp(0.90f, 0.85f, 1.0f - containerView.getAlpha()), clamp01(translationX / dpf2(56)));
                        } else {
                            scale = 1.00f - Math.min(0.25f, 0.05f * translationX / dpf2(56));
                        }
                        float dx = translationX > dp(56) && !animationInProgress && predictiveBackInProgress ? translationX : Utilities.clamp(translationX, dp(56), 0);
                        if (!predictiveBackInProgress || predictiveBackLeft) {
                            canvas.translate(-dx, 0);
                            clipRight += dx;
                            backOffset += dx;
                        } else {
                            canvas.translate(-dx, 0);
                            clipRight += dx;
                            AndroidUtilities.rectTmp.set(translationX, 0, translationX + getWidth(), getHeight());
                        }
                        canvas.scale(scale, scale, predictiveBackLeft ? AndroidUtilities.rectTmp.right - dp(82) : AndroidUtilities.rectTmp.left + dp(82), predictiveBackInProgress ? predictiveBackY : AndroidUtilities.rectTmp.centerY());
                    }

                    final RoundedCorner topLeft = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT);
                    final RoundedCorner topRight = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_RIGHT);
                    final RoundedCorner bottomRight = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT);
                    final RoundedCorner bottomLeft = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT);
                    radii[0] = radii[1] = topLeft == null ? 0 : topLeft.getRadius();
                    radii[2] = radii[3] = topRight == null ? 0 : topRight.getRadius();
                    radii[4] = radii[5] = bottomRight == null ? 0 : bottomRight.getRadius();
                    radii[6] = radii[7] = bottomLeft == null ? 0 : bottomLeft.getRadius();

                    if (isRightLayout) {
                        final float factor = Utilities.clamp01(Math.abs(translationX) / dpf2(12));
                        radii[0] *= factor;
                        radii[1] *= factor;
                        radii[6] *= factor;
                        radii[7] *= factor;
                    }

                    clipPath.rewind();
                    clipPath.addRoundRect(AndroidUtilities.rectTmp, radii, Path.Direction.CW);
                    canvas.clipPath(clipPath);
                }
            } else if (child == containerViewBack) {
                final WindowInsets insets = getRootWindowInsets();
                if (insets != null) {
                    final RoundedCorner topLeft = insets.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT);
                    final RoundedCorner bottomLeft = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT);
                    clipRight += Math.max(topLeft == null ? 0 : topLeft.getRadius(), bottomLeft == null ? 0 : bottomLeft.getRadius());
                    if (newBackTransitions()) {
                        clipRight = width + getPaddingLeft();
                    }
                }
            }
        }

        final int restoreCount = canvas.save();
        if (!materialTransitionActive && !isTransitionAnimationInProgress() && !inPreviewMode) {
            canvas.clipRect(clipLeft, 0, clipRight, getHeight());
        }
        if ((inPreviewMode || transitionAnimationPreviewMode) && child == containerView) {
            drawPreviewDrawables(canvas, containerView);
        }

        int materialLayer = -1;
        if (materialTransitionActive && (child == containerView || child == containerViewBack)) {
            boolean top = child == materialTopSurface;
            int alpha = Math.round(255f * (top ? materialTopAlpha : materialBottomAlpha));
            if (alpha < 255) {
                materialLayer = canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), alpha);
            }
            if (!materialGestureActive) {
                canvas.drawRect(getPaddingLeft(), 0, getWidth() - getPaddingRight(), getHeight(), top ? materialTopPaint : materialBottomPaint);
            }
        }
        final boolean result = super.drawChild(canvas, child, drawingTime);
        if (materialLayer >= 0) canvas.restoreToCount(materialLayer);
        canvas.restoreToCount(restoreCount);

        if (!materialTransitionActive && (translationX != 0 || overrideWidthOffset != -1)) {
            int widthOffset = overrideWidthOffset != -1 ? overrideWidthOffset : width - translationX;
            // the action bar height so they don't paint over the bar currently crossfading.
            int top = getTop(widthOffset, (float) width);
            // NimarkoGram: taper shadow/scrim toward 0 over the last dp(20) of cancel-back so the
            // back-gesture shadow fades out smoothly instead of snapping when translationX hits 0.
            // Without this factor, the inner `if (translationX != 0)` guard clips the shadow off
            // abruptly at the end of a cancel animation -- very visible on the white theme.
            final float edgeTaper = overrideWidthOffset != -1
                    ? 1f
                    : MathUtils.clamp(translationX / (float) dp(20), 0f, 1f);
            if (child == containerView) {
                int baseAlpha = USE_SPRING_ANIMATION ? MathUtils.clamp(255 * widthOffset / width, 0, 255) : MathUtils.clamp(255 * widthOffset / dp(20), 0, 255);
                final int alpha = (int) (baseAlpha * edgeTaper);
                if (alpha > 0) {
                    final int tabsHeight = getBottomTabsHeight(false);
                    final int additionalHeight;
                    if (tabsHeight == 0) {
                        MarginLayoutParams mlp = (MarginLayoutParams) child.getLayoutParams();
                        additionalHeight = mlp.bottomMargin;
                    } else {
                        additionalHeight = 0;
                    }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isSheet) {
                        layerShadowDrawable.setBounds(
                                translationX - layerShadowDrawable.getIntrinsicWidth(),
                                top + child.getTop(),
                                translationX,
                                child.getBottom() + additionalHeight
                        );
                        layerShadowDrawable.setAlpha(alpha);
                        layerShadowDrawable.draw(canvas);
                    }
                }
            }
        }
        canvas.restoreToCount(restoreCount2);

        return result;
    }

    public void parentDraw(View parent, Canvas canvas) {
        if (bottomSheetTabs != null && getHeight() < parent.getHeight()) {
            canvas.save();
            canvas.translate(getX() + bottomSheetTabs.getX(), getY() + bottomSheetTabs.getY());
            bottomSheetTabs.draw(canvas);
            canvas.restore();
        }
    }

    public void setOverrideWidthOffset(int overrideWidthOffset) {
        this.overrideWidthOffset = overrideWidthOffset;
        invalidate();
    }

    @Override
    public float getCurrentPreviewFragmentAlpha() {
        if (inPreviewMode || transitionAnimationPreviewMode || previewOpenAnimationInProgress) {
            return (oldFragment != null && oldFragment.inPreviewMode ? containerViewBack : containerView).getAlpha();
        } else {
            return 0f;
        }
    }

    @Override
    public void drawCurrentPreviewFragment(Canvas canvas, Drawable foregroundDrawable) {
        if (inPreviewMode || transitionAnimationPreviewMode || previewOpenAnimationInProgress) {
            final ViewGroup v = oldFragment != null && oldFragment.inPreviewMode ? containerViewBack : containerView;
            drawPreviewDrawables(canvas, v);
            if (v.getAlpha() < 1f) {
                canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (v.getAlpha() * 255), Canvas.ALL_SAVE_FLAG);
            } else {
                canvas.save();
            }
            canvas.concat(v.getMatrix());
            v.draw(canvas);
            if (foregroundDrawable != null) {
                final View child = v.getChildAt(0);
                if (child != null) {
                    final MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
                    final Rect rect = new Rect();
                    child.getLocalVisibleRect(rect);
                    rect.offset(lp.leftMargin, lp.topMargin);
                    rect.top += AndroidUtilities.statusBarHeight - 1;
                    foregroundDrawable.setAlpha((int) (v.getAlpha() * 255));
                    foregroundDrawable.setBounds(rect);
                    foregroundDrawable.draw(canvas);
                }
            }
            canvas.restore();
        }
    }

    private void drawPreviewDrawables(Canvas canvas, ViewGroup containerView) {
        View view = containerView.getChildAt(0);
        if (view != null) {
            previewBackgroundDrawable.setBounds(0, 0, getMeasuredWidth(), getMeasuredHeight());
            previewBackgroundDrawable.draw(canvas);
            if (previewMenu == null) {
                int width = dp(32), height = width / 2;
                int x = (getMeasuredWidth() - width) / 2;
                int y = (int) (view.getTop() + containerView.getTranslationY() - dp(12));
                Theme.moveUpDrawable.setBounds(x, y, x + width, y + height);
                Theme.moveUpDrawable.draw(canvas);
            }
        }
    }

    @Override
    public void setDelegate(INavigationLayoutDelegate INavigationLayoutDelegate) {
        delegate = INavigationLayoutDelegate;
    }

    private void onSlideAnimationEnd(final boolean backAnimation) {
        restoreMaterialGestureOutline();
        cancelSlideTransitionTimeout();
        materialTopSurface = null;
        materialGestureActive = false;
        materialTransitionActive = false;
        materialGestureProgress = 0f;
        if (!backAnimation) {
            if (fragmentsStack.size() < 2) {
                checkBlackScreen("onSlideAnimationEnd exit");
                resetAbortedSlideAnimation();
                return;
            }
            BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
            lastFragment.prepareFragmentToSlide(true, false);
            lastFragment.onPause();
            lastFragment.onFragmentDestroy();
            lastFragment.setParentLayout(null);

            fragmentsStack.remove(fragmentsStack.size() - 1);
            onFragmentStackChanged("onSlideAnimationEnd");

            LayoutContainer temp = containerView;
            containerView.setAlpha(1.0f);
            containerView = containerViewBack;
            containerViewBack = temp;
            bringChildToFront(containerView);
            if (sheetContainer != null) {
                bringChildToFront(sheetContainer);
            }

            if (fragmentsStack.size() > 0) {
                lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                currentActionBar = lastFragment.actionBar;
                lastFragment.onBecomeFullyVisible();
                lastFragment.prepareFragmentToSlide(false, false);
            }

            layoutToIgnore = containerView;
        } else {
            if (fragmentsStack.size() >= 2) {
                BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                lastFragment.prepareFragmentToSlide(true, false);

                lastFragment = fragmentsStack.get(fragmentsStack.size() - 2);
                lastFragment.prepareFragmentToSlide(false, false);
                lastFragment.onPause();
                if (lastFragment.fragmentView != null) {
                    ViewGroup parent = (ViewGroup) lastFragment.fragmentView.getParent();
                    if (parent != null) {
                        lastFragment.onRemoveFromParent();
                        parent.removeViewInLayout(lastFragment.fragmentView);
                    }
                }
                if (lastFragment.actionBar != null && lastFragment.actionBar.shouldAddToContainer()) {
                    ViewGroup parent = (ViewGroup) lastFragment.actionBar.getParent();
                    if (parent != null) {
                        parent.removeViewInLayout(lastFragment.actionBar);
                    }
                }
                lastFragment.detachSheets();
            }
            layoutToIgnore = null;
        }
        maybeStartTracking = false;
        startedTracking = false;
        startedTrackingPointerId = -1;
        beginTrackingSent = false;
        animationInProgress = false;
        containerView.setAlpha(1f);
        containerView.setScaleX(1f);
        containerView.setScaleY(1f);
        containerView.setTranslationX(0f);
        containerView.setTranslationY(0f);
        containerView.setLayerType(LAYER_TYPE_NONE, null);
        containerViewBack.setAlpha(1f);
        containerViewBack.setScaleX(1f);
        containerViewBack.setScaleY(1f);
        containerViewBack.setTranslationX(0f);
        containerViewBack.setTranslationY(0f);
        containerViewBack.setLayerType(LAYER_TYPE_NONE, null);
        containerViewBack.setVisibility(View.INVISIBLE);
        setInnerTranslationX(0f);
        swipeProgress = 0f;
        // swipe finishes so the next swipe / present doesn't inherit stale alpha.
        if (USE_ACTIONBAR_CROSSFADE) {
            invalidateActionBars();
        }
        if (backAnimation && !fragmentsStack.isEmpty()) {
            fragmentsStack.get(fragmentsStack.size() - 1).restoreHeaderMenusAfterSlide();
        }
        checkNeedRebuild();
    }

    private void resetAbortedSlideAnimation() {
        restoreMaterialGestureOutline();
        cancelSlideTransitionTimeout();
        materialTopSurface = null;
        materialGestureActive = false;
        materialTransitionActive = false;
        materialGestureProgress = 0f;
        maybeStartTracking = false;
        startedTracking = false;
        startedTrackingPointerId = -1;
        beginTrackingSent = false;
        animationInProgress = false;
        predictiveBackInProgress = false;
        layoutToIgnore = null;
        if (containerView != null) {
            containerView.setAlpha(1f);
            containerView.setScaleX(1f);
            containerView.setScaleY(1f);
            containerView.setTranslationX(0f);
            containerView.setLayerType(LAYER_TYPE_NONE, null);
        }
        if (containerViewBack != null) {
            containerViewBack.setAlpha(1f);
            containerViewBack.setScaleX(1f);
            containerViewBack.setScaleY(1f);
            containerViewBack.setTranslationX(0f);
            containerViewBack.setVisibility(View.INVISIBLE);
            containerViewBack.setLayerType(LAYER_TYPE_NONE, null);
        }
        if (containerView != null) {
            setInnerTranslationX(0f);
        } else {
            innerTranslationX = 0f;
        }
        swipeProgress = 0f;
        invalidateActionBars();
        if (!fragmentsStack.isEmpty()) {
            fragmentsStack.get(fragmentsStack.size() - 1).restoreHeaderMenusAfterSlide();
        }
        checkNeedRebuild();
    }

    private void recycleSlideVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    /** Clears a gesture which has not yet been intercepted, without touching visible containers. */
    private void clearPendingSlideTracking() {
        maybeStartTracking = false;
        startedTrackingPointerId = -1;
        beginTrackingSent = false;
        layoutToIgnore = null;
        if (containerView != null) {
            containerView.setLayerType(LAYER_TYPE_NONE, null);
        }
        recycleSlideVelocityTracker();
        checkNeedRebuild();
    }

    /**
     * Ends an interrupted touch stream deterministically. Once the page has started moving we
     * settle it back through the regular transition path so fragment lifecycle and visibility are
     * restored together. A missing pointer/CANCEL must never leave a translated live container.
     */
    private void cancelActiveSlideTracking() {
        maybeStartTracking = false;
        startedTrackingPointerId = -1;
        recycleSlideVelocityTracker();
        if (!startedTracking) {
            clearPendingSlideTracking();
            return;
        }
        if (containerView == null || fragmentsStack == null || fragmentsStack.size() < 2) {
            resetAbortedSlideAnimation();
            return;
        }
        if (Math.abs(containerView.getTranslationX()) < 0.5f) {
            onSlideAnimationEnd(true);
        } else {
            animateBackEndAnimation(true, 0f);
        }
    }

    private void prepareForMoving() {
        maybeStartTracking = false;
        startedTracking = true;
        layoutToIgnore = containerViewBack;
        containerViewBack.setVisibility(View.VISIBLE);
        beginTrackingSent = false;

        BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 2);
        View fragmentView = lastFragment.fragmentView;
        if (fragmentView == null) {
            fragmentView = lastFragment.performCreateView(parentActivity);
            if (fragmentView != null && lastFragment.isSupportEdgeToEdge() && lastFragment.drawEdgeNavigationBar()) {
                if (app.nimarkogram.messenger.AppConfig.disableVibration) {
                    app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
                }
                ViewCompat.setOnApplyWindowInsetsListener(fragmentView, lastFragment::onInsetsInternal);
                containerViewBack.invalidate();
            }
        }
        ViewGroup parent = (ViewGroup) fragmentView.getParent();
        if (parent != null) {
            lastFragment.onRemoveFromParent();
            parent.removeView(fragmentView);
        }
        containerViewBack.addView(fragmentView);
        containerViewBack.setShouldHandleBottomInsets(lastFragment.getEdgeToEdgeSupportMode());
        containerViewBack.setDrawNavigationBar(lastFragment.drawEdgeNavigationBar());
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) fragmentView.getLayoutParams();
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        layoutParams.topMargin = layoutParams.bottomMargin = layoutParams.rightMargin = layoutParams.leftMargin = 0;
        fragmentView.setLayoutParams(layoutParams);
        if (lastFragment.actionBar != null && lastFragment.actionBar.shouldAddToContainer()) {
            AndroidUtilities.removeFromParent(lastFragment.actionBar);
            if (removeActionBarExtraHeight) {
                lastFragment.actionBar.setOccupyStatusBar(false);
            }
            containerViewBack.addView(lastFragment.actionBar);
        }
        lastFragment.setTitleOverlayTextIfActionBarAttached(titleOverlayText, titleOverlayTextId, overlayAction);
        lastFragment.attachSheets(containerViewBack);
        if (!lastFragment.hasOwnBackground && fragmentView.getBackground() == null) {
            ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundWhite);
        }
        lastFragment.onResume();
        if (themeAnimatorSet != null) {
            presentingFragmentDescriptions = lastFragment.getThemeDescriptions();
        }

        containerView.setLayerType(LAYER_TYPE_HARDWARE, null);

        BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
        currentFragment.prepareFragmentToSlide(true, true);
        lastFragment.prepareFragmentToSlide(false, true);

        // so the first frame doesn't inherit a leftover value from a previous animation.
        if (USE_ACTIONBAR_CROSSFADE) {
            swipeProgress = 0f;
            invalidateActionBars();
        }
        if (shouldUseMaterialAnimationForStack()) {
            materialGestureActive = true;
            materialTransitionActive = true;

            materialGestureDirection = predictiveBackInProgress && !predictiveBackLeft ? -1f : 1f;
            applyMaterialGestureProgress(0f);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!checkTransitionAnimation() && !inActionMode && !animationInProgress && !predictiveBackInProgress) {
            if (fragmentsStack.size() > 1 && allowSwipe()) {
                final int action = ev == null ? -1 : ev.getActionMasked();
                if (ev != null && action == MotionEvent.ACTION_DOWN) {
                    // A new stream is also a recovery boundary for an OEM stream which never
                    // delivered its terminal event. Settle the old page before accepting it.
                    if (startedTracking) {
                        cancelActiveSlideTracking();
                        return true;
                    }
                    BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                    if (!currentFragment.isSwipeBackEnabled(ev)) {
                        clearPendingSlideTracking();
                        return false;
                    }
                    final int pointerIndex = ev.getActionIndex();
                    startedTrackingPointerId = ev.getPointerId(pointerIndex);
                    maybeStartTracking = true;
                    startedTrackingX = (int) ev.getX(pointerIndex);
                    startedTrackingY = (int) ev.getY(pointerIndex);
                    if (velocityTracker != null) {
                        velocityTracker.clear();
                    }
                } else if (ev != null && action == MotionEvent.ACTION_MOVE) {
                    // requestDisallowInterceptTouchEvent(true) deliberately clears a
                    // *pending* edge swipe. If a child later allows interception again
                    // during the same stream, MOVE arrives without an edge owner. It is
                    // not an interrupted back gesture and must stay with the child.
                    if (!maybeStartTracking && !startedTracking) {
                        return false;
                    }
                    final int pointerIndex = ev.findPointerIndex(startedTrackingPointerId);
                    if (pointerIndex < 0) {
                        if (startedTracking) {
                            cancelActiveSlideTracking();
                            return true;
                        }
                        clearPendingSlideTracking();
                        return false;
                    }
                    if (velocityTracker == null) {
                        velocityTracker = VelocityTracker.obtain();
                    }
                    int dx = Math.max(0, (int) (ev.getX(pointerIndex) - startedTrackingX));
                    int dy = Math.abs((int) ev.getY(pointerIndex) - startedTrackingY);
                    velocityTracker.addMovement(ev);
                    if (!transitionAnimationInProgress && !inPreviewMode && maybeStartTracking && !startedTracking && dx >= AndroidUtilities.getPixelsInCM(0.4f, true) && Math.abs(dx) / 3 > dy) {
                        BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                        if (currentFragment.canBeginSlide() && findScrollingChild(this, ev.getX(pointerIndex), ev.getY(pointerIndex)) == null) {
                            startedTrackingX = (int) ev.getX(pointerIndex);
                            prepareForMoving();
                        } else {
                            maybeStartTracking = false;
                        }
                    } else if (startedTracking) {
                        if (!beginTrackingSent) {
                            if (parentActivity.getCurrentFocus() != null) {
                                AndroidUtilities.hideKeyboard(parentActivity.getCurrentFocus());
                            }
                            BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                            currentFragment.onBeginSlide();
                            beginTrackingSent = true;
                        }
                        if (materialGestureActive) {
                            applyMaterialGestureProgress(MaterialSharedAxisMotion.dragProgress(dx, containerView.getMeasuredWidth()));
                        } else if (newBackTransitions()) {
                            containerView.setTranslationX(dx / (float) getWidth() * (5 * dp(56)));
                            setInnerTranslationX(dx / (float) getWidth() * (5 * dp(56)));
                        } else {
                            containerView.setTranslationX(dx);
                            if (shouldUseSpringAnimationForStack()) {
                                containerViewBack.setTranslationX(-(containerView.getMeasuredWidth() - dx) * 0.35f);
                                if (USE_ACTIONBAR_CROSSFADE) {
                                    swipeProgress = MathUtils.clamp((float) dx / containerView.getMeasuredWidth(), 0f, 1f);
                                }
                            }
                            setInnerTranslationX(dx);
                        }
                    }
                } else if (ev != null && action == MotionEvent.ACTION_CANCEL) {
                    final boolean intercepted = startedTracking;
                    if (startedTracking || maybeStartTracking) {
                        cancelActiveSlideTracking();
                    } else {
                        clearPendingSlideTracking();
                    }
                    return intercepted;
                } else if (ev != null && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)) {
                    if ((!maybeStartTracking && !startedTracking) || startedTrackingPointerId < 0) {
                        clearPendingSlideTracking();
                        return false;
                    }
                    final int actionIndex = action == MotionEvent.ACTION_POINTER_UP ? ev.getActionIndex() : 0;
                    if (actionIndex < 0 || actionIndex >= ev.getPointerCount()) {
                        cancelActiveSlideTracking();
                        return true;
                    }
                    final int releasedPointerId = ev.getPointerId(actionIndex);
                    if (releasedPointerId != startedTrackingPointerId) {
                        // A secondary finger was lifted; the edge pointer continues owning the
                        // gesture. Raw getAction() used to lose this distinction on some devices.
                        if (velocityTracker != null) {
                            velocityTracker.addMovement(ev);
                        }
                        return startedTracking;
                    }
                    if (velocityTracker == null) {
                        velocityTracker = VelocityTracker.obtain();
                    }
                    velocityTracker.addMovement(ev);
                    velocityTracker.computeCurrentVelocity(1000);
                    BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                    if (!inPreviewMode && !transitionAnimationPreviewMode && !startedTracking && currentFragment.isSwipeBackEnabled(ev)) {
                        float velX = velocityTracker.getXVelocity(startedTrackingPointerId);
                        float velY = velocityTracker.getYVelocity(startedTrackingPointerId);
                        if (velX >= 3500 && velX > Math.abs(velY) && currentFragment.canBeginSlide()) {
                            startedTrackingX = (int) ev.getX(actionIndex);
                            prepareForMoving();
                            if (!beginTrackingSent) {
                                if (((Activity) getContext()).getCurrentFocus() != null) {
                                    AndroidUtilities.hideKeyboard(((Activity) getContext()).getCurrentFocus());
                                }
                                beginTrackingSent = true;
                            }
                        }
                    }
                    if (startedTracking) {
                        float x = containerView.getTranslationX();
                        float velX = velocityTracker.getXVelocity(startedTrackingPointerId);
                        float velY = velocityTracker.getYVelocity(startedTrackingPointerId);
                        final boolean reverseFling = velX < -1000 && -velX > Math.abs(velY);
                        final boolean backAnimation = materialGestureActive
                                ? MaterialSharedAxisMotion.cancelDrag(materialGestureProgress, velX, velY)
                                : reverseFling || (newBackTransitions() ? x < dp(56) / 2 || velX < -1000 : x < containerView.getMeasuredWidth() / 3.0f) && (velX < 3500 || Math.abs(velX) < Math.abs(velY));
                        animateBackEndAnimation(backAnimation, velX);
                    } else {
                        clearPendingSlideTracking();
                    }
                    startedTrackingPointerId = -1;
                    recycleSlideVelocityTracker();
                    checkNeedRebuild();
                } else if (ev == null) {
                    cancelActiveSlideTracking();
                }
            }
            return startedTracking;
        }
        return false;
    }

    private boolean predictiveInput;
    private boolean predictiveBackInProgress;
    private boolean predictiveBackHasProgress;
    private float predictiveBackY;
    private boolean predictiveBackLeft;
    public boolean onBackStarted(float touchX, float touchY) {
        return onBackStarted(touchX, touchY, touchX < AndroidUtilities.displaySize.x / 2f);
    }

    public boolean onBackStarted(float touchX, float touchY, boolean fromLeftEdge) {
        finishSettlingSlideForNextBack();
        if (animationInProgress) {
            if (backAnimator != null) {
                backAnimator.end();
                backAnimator = null;
            } else {
                return false;
            }
            if (animationInProgress) return false;
        }
        if (predictiveBackInProgress || predictiveInput) {
            return false;
        }
        if (transitionAnimationPreviewMode || startedTracking || checkTransitionAnimation() || fragmentsStack.size() <= 1) {
            return false;
        }
        if (isInPreviewMode()) {
            return false;
        }
        if (sheetFragment != null && sheetFragment.hasShownSheet()) {
            return false;
        }
        final BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
        if (currentFragment.handleMenuOverlayBack(false)) {
            return false;
        }
        if (!currentFragment.onBackPressed(false)) {
            return false;
        }
        if (currentFragment.simpleActionBar != null && currentFragment.simpleActionBar.hasBackAction()) {
            return false;
        }
        if (currentFragment.hasShownSheet() || !currentFragment.canBeginSlide()) {
            return false;
        }
        predictiveBackHasProgress = false;
        predictiveBackInProgress = true;
        predictiveInput = true;
        predictiveBackLeft = fromLeftEdge;
        predictiveBackY = touchY;
        prepareForMoving();
        if (parentActivity != null && parentActivity.getCurrentFocus() != null) {
            AndroidUtilities.hideKeyboard(parentActivity.getCurrentFocus());
        }
        currentFragment.onBeginSlide();
        return true;
    }

    public void onBackProgress(float t) {
        if (!predictiveInput) return;
        float dx = dp(56) * CubicBezierInterpolator.StandardDecelerate.getInterpolation(t);
        predictiveBackHasProgress = t > 0;

        if (materialGestureActive) {
            applyMaterialGestureProgress(t);
        } else if (shouldUseSpringAnimationForStack()) {
            swipeProgress = t;

            float maxMovement = containerView.getMeasuredWidth() * 0.15f;
            float interpolatedTime = (float) (1.0f - Math.pow(1.0f - t, 2));
            dx = maxMovement * interpolatedTime;

            updateTransitionProgress(dx, t, false);
        } else {
            containerView.setTranslationX(dx);
            setInnerTranslationX(dx);
        }
    }

    private void updateTransitionProgress(float dx, float progress, boolean backAnimation) {
        containerView.setTranslationX(dx);
        // NimarkoGram: this method is the PREDICTIVE-back driver (onBackProgress) — dx here is only a small
        // ~15% peek of the gesture. Keep innerTranslationX pinned (the original 1f). Feeding the peek dx made
        // the back-swipe scrim treat the predictive preview as a real swipe and slam to full dim = the broken
        // predictive animation. The spring RELEASE path sets the live innerTranslationX in its own update
        // listener, so the back-swipe scrim fix does NOT need this method to do it.
        setInnerTranslationX(1f);

        if (shouldUseSpringAnimationForStack() && containerViewBack != null) {
            float backDx = -(containerView.getMeasuredWidth() - dx) * 0.35f;
            containerViewBack.setTranslationX(backDx);

            float scale = 1f;
            containerViewBack.setScaleX(scale);
            containerViewBack.setScaleY(scale);

            if (USE_ACTIONBAR_CROSSFADE) {
                swipeProgress = progress;
            }
        }

        BaseFragment current = getLastFragment();
        if (current != null) current.onTransitionAnimationProgress(false, progress);

        BaseFragment background = getBackgroundFragment();
        if (background != null) background.onTransitionAnimationProgress(true, backAnimation ? (1f - progress) : progress);
    }

    public void onBackCancelled() {
        if (!predictiveInput) return;
        predictiveInput = false;
        animateBackEndAnimation(true, 0f);
    }

    public void onBackInvoked() {
        if (!predictiveInput) {
            onBackPressed();
            return;
        }
        predictiveInput = false;
        animateBackEndAnimation(false, 0f);
    }

    private boolean newBackTransitions() {
        return predictiveBackInProgress && predictiveBackHasProgress;
    }

    private boolean backAnimatorIsBack;
    private AnimatorSet backAnimator;

    private void animateBackEndAnimation(boolean backAnimation, float velX) {
        final BaseFragment currentFragment = !fragmentsStack.isEmpty() ? fragmentsStack.get(fragmentsStack.size() - 1) : null;
        if (currentFragment == null) return;
        if (materialGestureActive) {
            settleMaterialGesture(backAnimation, velX);
            return;
        }

        float x = containerView.getTranslationX();
        AnimatorSet animatorSet = new AnimatorSet();
        float distToMove;
        boolean overrideTransition = currentFragment.shouldOverrideSlideTransition(false, backAnimation);

        if (shouldUseSpringAnimationForStack()) {
            final float transitionWidth = Math.max(1, containerView.getMeasuredWidth());
            FloatValueHolder valueHolder = new FloatValueHolder(MathUtils.clamp(x / transitionWidth, 0f, 1f) * SPRING_MULTIPLIER);
            final SpringAnimation springAnimation;
            if (!backAnimation) {
                springAnimation = new SpringAnimation(valueHolder)
                        .setSpring(new SpringForce(SPRING_MULTIPLIER)
                                .setStiffness(SPRING_STIFFNESS)
                                .setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
            } else {
                springAnimation = new SpringAnimation(valueHolder)
                        .setSpring(new SpringForce(0f)
                                .setStiffness(SPRING_STIFFNESS)
                                .setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
            }

            if (Float.isFinite(velX)) {
                springAnimation.setStartVelocity(velX * SPRING_MULTIPLIER / transitionWidth);
            }
            springAnimation.setMinValue(0f);
            springAnimation.setMaxValue(SPRING_MULTIPLIER);
            setSpringPixelPrecision(springAnimation, transitionWidth);
            currentSpringAnimation = springAnimation;
            final long ownerEpoch = navigationEpoch;
            final boolean backAnimationFinal = backAnimation;
            DynamicAnimation.OnAnimationUpdateListener updateListener = (animation, value, velocity) -> {
                if (animation != currentSpringAnimation || ownerEpoch != navigationEpoch) {
                    return;
                }
                float progress = MathUtils.clamp(value / SPRING_MULTIPLIER, 0f, 1f);
                containerView.setTranslationX(progress * containerView.getMeasuredWidth());
                containerViewBack.setTranslationX(-(containerView.getMeasuredWidth() - progress * containerView.getMeasuredWidth()) * 0.35f);
                setInnerTranslationX(progress * containerView.getMeasuredWidth());
                if (USE_ACTIONBAR_CROSSFADE) {
                    swipeProgress = progress;
                }
                if (!backAnimationFinal) {
                    if (getLastFragment() != null) getLastFragment().onTransitionAnimationProgress(false, progress);
                    if (getBackgroundFragment() != null) getBackgroundFragment().onTransitionAnimationProgress(true, progress);
                } else {
                    if (getBackgroundFragment() != null) getBackgroundFragment().onTransitionAnimationProgress(true, 1f - progress);
                }
                // NimarkoGram: do NOT call updateTransitionProgress() here. This listener already drives both
                // panels, swipeProgress and the fragment progress callbacks above, AND sets the LIVE
                // innerTranslationX (line above) that the back-swipe scrim reads. updateTransitionProgress is
                // the PREDICTIVE-back driver and pins innerTranslationX to 1f — calling it here clobbered that
                // live value (re-introducing the mid-release dim flash) and double-fired the progress callbacks.
            };
            DynamicAnimation.OnAnimationEndListener endListener = (animation, canceled, value, velocity) -> {
                if (animation == slideTransitionSpring) {
                    cancelSlideTransitionTimeout();
                }
                if (animation != currentSpringAnimation || ownerEpoch != navigationEpoch) {
                    return;
                }
                currentSpringAnimation = null;
                currentSpringUpdateListener = null;
                currentSpringEndListener = null;
                if (canceled) {
                    predictiveBackInProgress = false;
                    onSlideAnimationEnd(true);
                    return;
                }
                predictiveBackInProgress = false;
                onSlideAnimationEnd(backAnimationFinal);
            };
            currentSpringUpdateListener = updateListener;
            currentSpringEndListener = endListener;
            springAnimation.addUpdateListener(updateListener);
            springAnimation.addEndListener(endListener);
            animationInProgress = true;
            layoutToIgnore = containerViewBack;
            armSlideTransitionTimeout(springAnimation, backAnimationFinal, currentFragment);
            springAnimation.start();

            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
            return;
        }

        if (!backAnimation) {
            distToMove = Math.abs(containerView.getMeasuredWidth() - x);
            int duration = Math.max((int) (200.0f / containerView.getMeasuredWidth() * distToMove), newBackTransitions() ? 380 : 50);
            if (!overrideTransition) {
                animatorSet.playTogether(
                    ObjectAnimator.ofFloat(containerView, View.TRANSLATION_X, (containerView.getMeasuredWidth() + (predictiveBackInProgress ? dp(56) : 0))).setDuration(duration),
                    ObjectAnimator.ofFloat(this, "innerTranslationX", (float) containerView.getMeasuredWidth()).setDuration(duration)
                );
                if (newBackTransitions()) {
                    animatorSet.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
                }
            }
        } else {
            distToMove = x;
            int duration = Math.max((int) (320.0f / containerView.getMeasuredWidth() * distToMove), newBackTransitions() ? 320 : 120);
            if (!overrideTransition) {
                animatorSet.playTogether(
                    ObjectAnimator.ofFloat(containerView, View.TRANSLATION_X, 0).setDuration(duration),
                    ObjectAnimator.ofFloat(this, "innerTranslationX", 0.0f).setDuration(duration)
                );
                if (newBackTransitions()) {
                    animatorSet.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
                }
            }
        }

        Animator customTransition = currentFragment.getCustomSlideTransition(false, backAnimation, distToMove);
        if (customTransition != null) {
            animatorSet.playTogether(customTransition);
        }

        BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 2);
        if (lastFragment != null) {
            customTransition = lastFragment.getCustomSlideTransition(false, backAnimation, distToMove);
            if (customTransition != null) {
                animatorSet.playTogether(customTransition);
            }
        }

        final long ownerEpoch = navigationEpoch;
        animatorSet.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override
            public void onAnimationCancel(Animator animation) {
                if (animation != backAnimator || ownerEpoch != navigationEpoch) {
                    return;
                }
                cancelled = true;
                predictiveBackInProgress = false;
                containerView.setAlpha(1.0f);
                backAnimator = null;
                onSlideAnimationEnd(true);
            }
            @Override
            public void onAnimationEnd(Animator animator) {
                if (cancelled || animator != backAnimator || ownerEpoch != navigationEpoch) {
                    return;
                }
                predictiveBackInProgress = false;
                containerView.setAlpha(1.0f);
                backAnimator = null;
                onSlideAnimationEnd(backAnimation);
            }
        });
        backAnimator = animatorSet;
        backAnimatorIsBack = backAnimation;
        animationInProgress = true;
        layoutToIgnore = containerViewBack;
        animatorSet.start();
    }

    @Override
    public void onBackPressed() {
        invalidateDeferredProfileNavigation();
        finishSettlingSlideForNextBack();
        if (transitionAnimationPreviewMode || startedTracking || checkTransitionAnimation() || fragmentsStack.isEmpty()) {
            return;
        }
        if (GroupCallPip.onBackPressed()) {
            return;
        }
        if (!storyViewerAttached() && sheetFragment != null && sheetFragment.handleMenuOverlayBack(true)) {
            return;
        }
        if (!storyViewerAttached() && sheetFragment == null
                && fragmentsStack.get(fragmentsStack.size() - 1).handleMenuOverlayBack(true)) {
            return;
        }
        if (!storyViewerAttached() && currentActionBar != null && !currentActionBar.isActionModeShowed() && currentActionBar.isSearchFieldVisible) {
            currentActionBar.closeSearchField();
            return;
        }
        final BaseFragment lastFragmentForBar = fragmentsStack.get(fragmentsStack.size() - 1);
        if (!storyViewerAttached() && lastFragmentForBar.simpleActionBar != null && lastFragmentForBar.simpleActionBar.onBackPressed()) {
            return;
        }
        if (sheetFragment != null && !sheetFragment.onBackPressed(true)) {
            return;
        }
        BaseFragment lastFragment = fragmentsStack.get(fragmentsStack.size() - 1);
        if (lastFragment.onBackPressed(true)) {
            if (!fragmentsStack.isEmpty()) {
                closeLastFragment(true);
            }
        }
    }

    @Override
    public void onLowMemory() {
        for (BaseFragment fragment : fragmentsStack) {
            fragment.onLowMemory();
        }
    }

    private void finishSettlingSlideForNextBack() {
        if (animationInProgress && slideTransitionSpring != null
                && currentSpringAnimation == slideTransitionSpring && slideTransitionTimeoutRunnable != null) {

            final Runnable completion = slideTransitionTimeoutRunnable;
            AndroidUtilities.cancelRunOnUIThread(completion);
            completion.run();
        }
    }

    private void cancelCurrentSpringAnimationWithoutCallbacks() {
        cancelSlideTransitionTimeout();
        if (currentSpringAnimation == null) {
            return;
        }
        SpringAnimation animation = currentSpringAnimation;
        DynamicAnimation.OnAnimationUpdateListener updateListener = currentSpringUpdateListener;
        DynamicAnimation.OnAnimationEndListener endListener = currentSpringEndListener;
        currentSpringAnimation = null;
        currentSpringUpdateListener = null;
        currentSpringEndListener = null;
        if (updateListener != null) {
            animation.removeUpdateListener(updateListener);
        }
        if (endListener != null) {
            animation.removeEndListener(endListener);
        }
        animation.cancel();
    }

    private void cancelSlideTransitionTimeout() {
        Runnable timeout = slideTransitionTimeoutRunnable;
        slideTransitionTimeoutRunnable = null;
        slideTransitionSpring = null;
        if (timeout != null) {
            AndroidUtilities.cancelRunOnUIThread(timeout);
        }
    }

    /** A lost OEM frame/end callback must not leave the live page between fragments forever. */
    private void armSlideTransitionTimeout(SpringAnimation springAnimation, boolean backAnimation, BaseFragment ownerFragment) {
        cancelSlideTransitionTimeout();
        final long ownerEpoch = navigationEpoch;
        slideTransitionSpring = springAnimation;
        slideTransitionTimeoutRunnable = new Runnable() {
            @Override
            public void run() {
                if (slideTransitionTimeoutRunnable != this || slideTransitionSpring != springAnimation) {
                    return;
                }
                slideTransitionTimeoutRunnable = null;
                slideTransitionSpring = null;
                if (ownerEpoch != navigationEpoch
                        || currentSpringAnimation != springAnimation
                        || !animationInProgress
                        || fragmentsStack == null
                        || fragmentsStack.isEmpty()
                        || fragmentsStack.get(fragmentsStack.size() - 1) != ownerFragment) {
                    return;
                }
                cancelCurrentSpringAnimationWithoutCallbacks();
                predictiveBackInProgress = false;
                onSlideAnimationEnd(backAnimation);
            }
        };
        AndroidUtilities.runOnUIThread(slideTransitionTimeoutRunnable, 1500);
    }

    private void cancelPreviewTransitionTimeout() {
        Runnable timeout = previewTransitionTimeoutRunnable;
        previewTransitionTimeoutRunnable = null;
        if (timeout != null) {
            AndroidUtilities.cancelRunOnUIThread(timeout);
        }
    }

    /**
     * A preview transition owns an input-blocking container until its completion callback runs.
     * DynamicAnimation normally invokes its end listener, but replacing/cancelling the shared
     * navigation spring can retire that listener. Cover both opening and closing so neither an
     * unfinished transitionAnimationPreviewMode nor an invisible closing preview can freeze the
     * main content.
     */
    private void armPreviewTransitionTimeout(boolean opening) {
        cancelPreviewTransitionTimeout();
        final long ownerEpoch = navigationEpoch;
        previewTransitionTimeoutRunnable = new Runnable() {
            @Override
            public void run() {
                if (previewTransitionTimeoutRunnable != this) {
                    return;
                }
                previewTransitionTimeoutRunnable = null;
                final boolean ownsPreviewState = opening
                        ? transitionAnimationPreviewMode
                        : inPreviewMode || transitionAnimationPreviewMode;
                final boolean hasCompletion = opening
                        ? onOpenAnimationEndRunnable != null
                        : onCloseAnimationEndRunnable != null;
                if (ownerEpoch == navigationEpoch
                        && transitionAnimationInProgress
                        && ownsPreviewState
                        && hasCompletion) {
                    onAnimationEndCheck(true);
                }
            }
        };
        AndroidUtilities.runOnUIThread(previewTransitionTimeoutRunnable, 1500);
    }

    private void normalizePreviewExpandView() {
        if (previewExpandView != null) {
            previewExpandView.setScaleX(1f);
            previewExpandView.setScaleY(1f);
            previewExpandView.setPivotX(previewExpandView.getWidth() / 2f);
            previewExpandView.setPivotY(previewExpandView.getHeight() / 2f);
            previewExpandView = null;
        }
    }

    /**
     * Invalidates every callback that captured the previous stack and cancels
     * navigation-owned animators without running their completion logic.
     */
    private void cancelNavigationAnimationsForStackReset() {
        restoreMaterialGestureOutline();
        previewRotationCloseFragment = null;
        navigationEpoch++;
        materialTopSurface = null;
        materialTransitionActive = false;
        materialGestureActive = false;
        materialGestureProgress = 0f;

        // Retire navigation ownership before cancel(). AnimatorSet cancellation
        // propagates to child custom animators synchronously; those children can
        // invoke their completion callback from onAnimationCancel/onAnimationEnd.
        // They must observe an already-retired transition and therefore no-op.
        onCloseAnimationEndRunnable = null;
        onOpenAnimationEndRunnable = null;
        transitionAnimationInProgress = false;
        transitionAnimationPreviewMode = false;
        transitionAnimationStartTime = 0;
        animationInProgress = false;
        previewOpenAnimationInProgress = false;
        predictiveBackInProgress = false;
        predictiveBackHasProgress = false;
        predictiveInput = false;
        maybeStartTracking = false;
        startedTracking = false;
        beginTrackingSent = false;
        layoutToIgnore = null;
        newFragment = null;
        oldFragment = null;

        if (backAnimator != null) {
            AnimatorSet animator = backAnimator;
            backAnimator = null;
            animator.removeAllListeners();
            animator.cancel();
        }
        if (currentAnimation != null) {
            AnimatorSet animator = currentAnimation;
            currentAnimation = null;
            retireCustomTransition(animator);
            animator.removeAllListeners();
            animator.cancel();
        }
        if (previewExpandAnimator != null) {
            AnimatorSet animator = previewExpandAnimator;
            previewExpandAnimator = null;
            animator.removeAllListeners();
            animator.cancel();
        }
        cancelCurrentSpringAnimationWithoutCallbacks();
        normalizePreviewExpandView();
        if (waitingForKeyboardCloseRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(waitingForKeyboardCloseRunnable);
            waitingForKeyboardCloseRunnable = null;
        }
        if (delayedOpenAnimationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(delayedOpenAnimationRunnable);
            delayedOpenAnimationRunnable = null;
        }
        if (animationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(animationRunnable);
            removeCallbacks(animationRunnable);
            animationRunnable = null;
        }
        cancelPreviewTransitionTimeout();
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }

        if (previewMenu != null) {
            AndroidUtilities.removeFromParent(previewMenu);
            previewMenu = null;
        }
        inPreviewMode = false;
        setAlpha(1f);
        setScaleX(1f);
        setScaleY(1f);
        if (containerView != null) {
            containerView.setAlpha(1f);
            containerView.setScaleX(1f);
            containerView.setScaleY(1f);
            containerView.setTranslationX(0f);
            containerView.setTranslationY(0f);
            containerView.setLayerType(LAYER_TYPE_NONE, null);
        }
        if (containerViewBack != null) {
            containerViewBack.setAlpha(1f);
            containerViewBack.setScaleX(1f);
            containerViewBack.setScaleY(1f);
            containerViewBack.setTranslationX(0f);
            containerViewBack.setTranslationY(0f);
            containerViewBack.setVisibility(View.INVISIBLE);
            containerViewBack.setLayerType(LAYER_TYPE_NONE, null);
        }
        if (containerView != null) {
            setInnerTranslationX(0f);
        } else {
            innerTranslationX = 0f;
        }
        swipeProgress = 0f;
        invalidateActionBars();
    }

    /**
     * Lets a delayed custom transition verify that this layout still owns it.
     */
    public boolean ownsCurrentTransitionAnimation(Animator animation) {
        return transitionAnimationInProgress && currentAnimation == animation;
    }

    private final java.util.IdentityHashMap<Animator, Runnable> customTransitionCleanups = new java.util.IdentityHashMap<>();
    private Animator completingCustomTransition;

    public boolean isCompletingCustomTransition(Animator animation) {
        return animation != null && completingCustomTransition == animation;
    }

    public void registerCustomTransitionCleanup(Animator animation, Runnable cleanup) {
        customTransitionCleanups.put(animation, cleanup);
    }

    public void unregisterCustomTransitionCleanup(Animator animation) {
        customTransitionCleanups.remove(animation);
    }

    private void retireCustomTransition(Animator animation) {
        final Runnable cleanup = customTransitionCleanups.remove(animation);
        if (cleanup != null) cleanup.run();
    }

    private void onAnimationEndCheck(boolean byCheck) {
        final boolean closing = transitionAnimationInProgress && onCloseAnimationEndRunnable != null;
        final Runnable endRunnable = !transitionAnimationInProgress ? null
                : closing ? onCloseAnimationEndRunnable : onOpenAnimationEndRunnable;

        onCloseAnimationEndRunnable = null;
        onOpenAnimationEndRunnable = null;
        transitionAnimationInProgress = false;
        materialTopSurface = null;
        restoreMaterialGestureOutline();
        materialTransitionActive = false;
        transitionAnimationPreviewMode = false;
        transitionAnimationStartTime = 0;
        layoutToIgnore = null;
        newFragment = null;
        oldFragment = null;
        cancelPreviewTransitionTimeout();

        if (delayedOpenAnimationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(delayedOpenAnimationRunnable);
            delayedOpenAnimationRunnable = null;
        }
        if (waitingForKeyboardCloseRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(waitingForKeyboardCloseRunnable);
            waitingForKeyboardCloseRunnable = null;
        }
        if (currentAnimation != null) {
            AnimatorSet animation = currentAnimation;
            currentAnimation = null;
            if (byCheck || closing) {
                Animator previousCompletion = completingCustomTransition;
                completingCustomTransition = endRunnable != null ? animation : null;
                try {
                    retireCustomTransition(animation);
                    animation.cancel();
                } finally {
                    completingCustomTransition = previousCompletion;
                }
            }
        }
        cancelCurrentSpringAnimationWithoutCallbacks();
        if (previewExpandView != null) {
            normalizePreviewExpandView();
            previewOpenAnimationInProgress = false;
        }
        if (animationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(animationRunnable);
            removeCallbacks(animationRunnable);
            animationRunnable = null;
        }
        setAlpha(1.0f);
        setScaleX(1.0f);
        setScaleY(1.0f);
        containerView.setAlpha(1.0f);
        containerView.setScaleX(1.0f);
        containerView.setScaleY(1.0f);
        containerView.setTranslationX(0);
        containerView.setTranslationY(0);
        containerViewBack.setAlpha(1.0f);
        containerViewBack.setScaleX(1.0f);
        containerViewBack.setScaleY(1.0f);
        containerViewBack.setTranslationX(0);
        containerViewBack.setTranslationY(0);
        setInnerTranslationX(0);
        swipeProgress = 0f;
        if (USE_ACTIONBAR_CROSSFADE) {
            invalidateActionBars();
        }
        if (endRunnable != null) {
            endRunnable.run();
            checkNeedRebuild();
        }
    }

    public BaseFragment getLastFragment() {
        if (fragmentsStack.isEmpty()) {
            return null;
        }
        return fragmentsStack.get(fragmentsStack.size() - 1);
    }

    private final Rect foregroundSurfaceVisibleRect = new Rect();

    public boolean hasVisibleForegroundSurface(BaseFragment fragment) {
        final BaseFragment foreground = getLastFragment();
        if (foreground == null || foreground.getParentLayout() != this || foreground.isPaused()
                || foreground.getFragmentView() == null || foreground.getFragmentView().getParent() != containerView
                || fragment == null || fragment.getParentLayout() != this || fragment.isPaused()) return false;
        if (fragment != foreground && (!(foreground instanceof MainTabsActivity)
                || !((MainTabsActivity) foreground).hasExposedPage(fragment))) return false;
        if (foreground.hasShownFullyVisibleSheet() || fragment != foreground && fragment.hasShownFullyVisibleSheet()
                || sheetFragment != null && sheetFragment.hasShownFullyVisibleSheet()) return false;

        final View root = fragment.getFragmentView();
        if (!root.isAttachedToWindow() || root.getWindowVisibility() != View.VISIBLE || !root.isShown()
                || root.getWidth() <= 0 || root.getHeight() <= 0
                || !root.getGlobalVisibleRect(foregroundSurfaceVisibleRect)) return false;
        for (View view = root; view != null;
                view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (!(view.getAlpha() > 0f)) return false;
        }
        if (!materialTransitionActive) return true;
        final int topAlpha = Math.round(255f * materialTopAlpha);
        return materialTopSurface == containerView ? topAlpha > 0
                : topAlpha < 255 && Math.round(255f * materialBottomAlpha) > 0;
    }

    public BaseFragment getLastFragmentIncludeMainTabs() {
        BaseFragment lastFragment = getLastFragment();
        if (lastFragment instanceof MainTabsActivity) {
            return ((MainTabsActivity) lastFragment).getCurrentVisibleFragment();
        }
        return lastFragment;
    }

    @Override
    public boolean checkTransitionAnimation() {
        if (transitionAnimationPreviewMode) {
            if (transitionAnimationInProgress && transitionAnimationStartTime < SystemClock.uptimeMillis() - 1500) {
                onAnimationEndCheck(true);
            }
            return false;
        }
        if (transitionAnimationInProgress && (transitionAnimationStartTime < SystemClock.uptimeMillis() - 1500 || inPreviewMode)) {
            onAnimationEndCheck(true);
        }
        return transitionAnimationInProgress;
    }

    @Override
    public boolean isPreviewOpenAnimationInProgress() {
        return previewOpenAnimationInProgress;
    }

    @Override
    public boolean isSwipeInProgress() {
        return startedTracking;
    }

    @Override
    public boolean isTransitionAnimationInProgress() {
        return transitionAnimationInProgress || animationInProgress;
    }

    private void presentFragmentInternalRemoveOld(boolean removeLast, final BaseFragment fragment) {
        if (fragment == null) {
            return;
        }
        fragment.onBecomeFullyHidden();
        fragment.onPause();
        if (removeLast) {
            fragment.onFragmentDestroy();
            fragment.setParentLayout(null);
            fragmentsStack.remove(fragment);
            onFragmentStackChanged("presentFragmentInternalRemoveOld");
        } else {
            if (fragment.fragmentView != null) {
                ViewGroup parent = (ViewGroup) fragment.fragmentView.getParent();
                if (parent != null) {
                    fragment.onRemoveFromParent();
                    try {
                        parent.removeViewInLayout(fragment.fragmentView);
                    } catch (Exception e) {
                        FileLog.e(e);
                        try {
                            parent.removeView(fragment.fragmentView);
                        } catch (Exception e2) {
                            FileLog.e(e2);
                        }
                    }
                }
            }
            if (fragment.actionBar != null && fragment.actionBar.shouldAddToContainer()) {
                ViewGroup parent = (ViewGroup) fragment.actionBar.getParent();
                if (parent != null) {
                    parent.removeViewInLayout(fragment.actionBar);
                }
            }
            fragment.detachSheets();
        }
        containerViewBack.setVisibility(View.INVISIBLE);
    }

    private void startLayoutAnimation(final boolean open, final boolean first, final boolean preview) {
        if (!preview && shouldUseMaterialAnimationForTransition()) {
            startMaterialLayoutAnimation(open);
            return;
        }
        if (first) {
            animationProgress = 0.0f;
            lastFrameTime = SystemClock.uptimeMillis();
            if (preview) {
                armPreviewTransitionTimeout(open);
            }
        }

        if (shouldUseSpringAnimationForTransition()) {
            if (!preview) {
                final float travel = getWidth() - getPaddingLeft() - getPaddingRight();
                if (open) {

                    containerView.setTranslationX(travel > 0f ? travel : AndroidUtilities.displaySize.x);
                } else {

                    containerView.setTranslationX(-Math.max(0f, travel) * .35f);
                }
            }
            if (USE_ACTIONBAR_CROSSFADE) {
                swipeProgress = open ? 1f : 0f;
                invalidateActionBars();
            }
            FloatValueHolder valueHolder = new FloatValueHolder(0);
            final SpringAnimation springAnimation = new SpringAnimation(valueHolder)
                    .setSpring(new SpringForce(SPRING_MULTIPLIER)
                            .setStiffness(preview ? open ? SPRING_STIFFNESS_PREVIEW : SPRING_STIFFNESS_PREVIEW_OUT : SPRING_STIFFNESS)
                            .setDampingRatio(preview ? 0.6f : 1f));
            float springTravel = preview ? Math.max(getWidth(), getHeight())
                    : getWidth() - getPaddingLeft() - getPaddingRight();
            if (springTravel <= 0f) {
                springTravel = preview ? Math.max(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y)
                        : AndroidUtilities.displaySize.x;
            }
            setSpringPixelPrecision(springAnimation, springTravel);
            currentSpringAnimation = springAnimation;
            final long ownerEpoch = navigationEpoch;
            DynamicAnimation.OnAnimationUpdateListener updateListener = (animation, value, velocity) -> {
                if (animation != currentSpringAnimation || ownerEpoch != navigationEpoch) {
                    return;
                }

                final float springProgress = value / SPRING_MULTIPLIER;
                final float logicalProgress = MathUtils.clamp(springProgress, 0f, 1f);
                animationProgress = preview ? Math.max(animationProgress, logicalProgress) : logicalProgress;
                if (USE_ACTIONBAR_CROSSFADE) {
                    swipeProgress = MathUtils.clamp(open ? (1f - animationProgress) : animationProgress, 0f, 1f);
                }
                if (newFragment != null) {
                    newFragment.onTransitionAnimationProgress(true, animationProgress);
                }
                if (oldFragment != null) {
                    oldFragment.onTransitionAnimationProgress(false, animationProgress);
                }
                if (preview) {
                    Integer oldNavigationBarColor = oldFragment != null ? oldFragment.getNavigationBarColor() : null;
                    Integer newNavigationBarColor = newFragment != null ? newFragment.getNavigationBarColor() : null;
                    if (newFragment != null && oldNavigationBarColor != null && newNavigationBarColor != null) {
                        float ratio = MathUtils.clamp(4f * animationProgress, 0f, 1f);
                        newFragment.setNavigationBarColor(ColorUtils.blendARGB(oldNavigationBarColor, newNavigationBarColor, ratio));
                    }
                }
                float interpolated = preview ? springProgress : animationProgress;
                float widthNoPaddings = getWidth() - getPaddingLeft() - getPaddingRight();
                if (widthNoPaddings <= 0f) {
                    widthNoPaddings = AndroidUtilities.displaySize.x;
                }
                if (open) {
                    float clampedInterpolated = MathUtils.clamp(interpolated, 0, 1);
                    if (preview) {
                        containerView.setTranslationX(0);
                        containerView.setTranslationY(0);

                        float scale = 0.5f + interpolated * 0.5f;
                        containerView.setScaleX(scale);
                        containerView.setScaleY(scale);
                        containerView.setAlpha(clampedInterpolated);

                        if (previewMenu != null) {
                            containerView.setTranslationY(dp(40) * (1f - interpolated));
                            previewMenu.setTranslationY(-dp(40 + 30) * (1f - interpolated));
                            previewMenu.setScaleX(0.95f + 0.05f * interpolated);
                            previewMenu.setScaleY(0.95f + 0.05f * interpolated);
                        }
                        previewBackgroundDrawable.setAlpha((int) (0x2e * clampedInterpolated));
                        Theme.moveUpDrawable.setAlpha((int) (255 * clampedInterpolated));
                        containerView.invalidate();
                        invalidate();
                    } else {
                        containerView.setTranslationX((1.0f - interpolated) * widthNoPaddings);
                        containerViewBack.setTranslationX(-interpolated * 0.35f * widthNoPaddings);
                        setInnerTranslationX((1.0f - interpolated) * widthNoPaddings);
                    }
                } else {
                    float clampedReverseInterpolated = MathUtils.clamp(1f - interpolated, 0, 1);
                    if (preview) {
                        containerViewBack.setTranslationX(0);
                        containerViewBack.setTranslationY(0);

                        float scale = 0.5f + (1f - interpolated) * 0.5f;
                        containerViewBack.setScaleX(scale);
                        containerViewBack.setScaleY(scale);
                        containerViewBack.setAlpha(clampedReverseInterpolated);
                        previewBackgroundDrawable.setAlpha((int) (0x2e * clampedReverseInterpolated));
                        if (previewMenu == null) {
                            Theme.moveUpDrawable.setAlpha((int) (255 * clampedReverseInterpolated));
                        }
                        containerView.invalidate();
                        invalidate();
                    } else {
                        containerViewBack.setTranslationX(interpolated * widthNoPaddings);
                        containerView.setTranslationX(-(1f - interpolated) * 0.35f * widthNoPaddings);
                        setInnerTranslationX(interpolated * widthNoPaddings);
                    }
                }
            };
            DynamicAnimation.OnAnimationEndListener endListener = (animation, canceled, value, velocity) -> {
                if (animation != currentSpringAnimation || ownerEpoch != navigationEpoch) {
                    return;
                }
                currentSpringAnimation = null;
                currentSpringUpdateListener = null;
                currentSpringEndListener = null;
                if (canceled) {
                    // External cancellation while this spring still owns the transition must run
                    // the same lifecycle/preview cleanup as a natural end. Internal cancellations
                    // retire currentSpringAnimation before cancel(), so they do not enter here.
                    onAnimationEndCheck(true);
                    return;
                }
                onAnimationEndCheck(false);
            };
            currentSpringUpdateListener = updateListener;
            currentSpringEndListener = endListener;
            springAnimation.addUpdateListener(updateListener);
            springAnimation.addEndListener(endListener);
            springAnimation.start();
            return;
        }
        animationRunnable = new Runnable() {
            @Override
            public void run() {
                if (animationRunnable != this) {
                    return;
                }
                animationRunnable = null;
                if (first) {
                    transitionAnimationStartTime = SystemClock.uptimeMillis();
                }
                long newTime = SystemClock.uptimeMillis();
                long dt = newTime - lastFrameTime;
                if (dt > 40 && first) {
                    dt = 0;
                } else if (dt > 18) {
                    dt = 18;
                }
                lastFrameTime = newTime;
                float duration = preview && open ? 190.0f : 150.0f;
                animationProgress += dt / duration;
                if (animationProgress > 1.0f) {
                    animationProgress = 1.0f;
                }
                if (newFragment != null) {
                    newFragment.onTransitionAnimationProgress(true, animationProgress);
                }
                if (oldFragment != null) {
                    oldFragment.onTransitionAnimationProgress(false, animationProgress);
                }
                Integer oldNavigationBarColor = oldFragment != null ? oldFragment.getNavigationBarColor() : null;
                Integer newNavigationBarColor = newFragment != null ? newFragment.getNavigationBarColor() : null;
                if (oldFragment != null && oldFragment.isSupportEdgeToEdge() && newNavigationBarColor != null) {
                    oldNavigationBarColor = newNavigationBarColor;
                }
                if (newFragment != null && newFragment.isSupportEdgeToEdge() && oldNavigationBarColor != null) {
                    newNavigationBarColor = oldNavigationBarColor;
                }

                if (newFragment != null && oldNavigationBarColor != null && newNavigationBarColor != null) {
                    float ratio = MathUtils.clamp(4f * animationProgress, 0f, 1f);
                    int color = ColorUtils.blendARGB(oldNavigationBarColor, newNavigationBarColor, ratio);
                    if (sheetFragment != null) {
                        if (sheetFragment.sheetsStack != null) {
                            for (int i = 0; i < sheetFragment.sheetsStack.size(); ++i) {
                                BaseFragment.AttachedSheet sheet = sheetFragment.sheetsStack.get(i);
                                if (sheet.attachedToParent()) {
                                    color = sheet.getNavigationBarColor(color);
                                }
                            }
                        }
                    }
                    newFragment.setNavigationBarColor(color);
                }
                float interpolated;
                if (preview) {
                    if (open) {
                        interpolated = overshootInterpolator.getInterpolation(animationProgress);
                    } else {
                        interpolated = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(animationProgress);
                    }
                } else {
                    interpolated = decelerateInterpolator.getInterpolation(animationProgress);
                }
                if (open) {
                    float clampedInterpolated = MathUtils.clamp(interpolated, 0, 1);
                    containerView.setAlpha(clampedInterpolated);
                    if (preview) {
                        containerView.setScaleX(0.7f + 0.3f * interpolated);
                        containerView.setScaleY(0.7f + 0.3f * interpolated);
                        if (previewMenu != null) {
                            containerView.setTranslationY(dp(40) * (1f - interpolated));
                            previewMenu.setTranslationY(-dp(40 + 30) * (1f - interpolated));
                            previewMenu.setScaleX(0.95f + 0.05f * interpolated);
                            previewMenu.setScaleY(0.95f + 0.05f * interpolated);
                        }
                        previewBackgroundDrawable.setAlpha((int) (0x2e * clampedInterpolated));
                        Theme.moveUpDrawable.setAlpha((int) (255 * clampedInterpolated));
                        containerView.invalidate();
                        invalidate();
                    } else {
                        containerView.setTranslationX(dp(48) * (1.0f - interpolated));
                    }
                } else {
                    float clampedReverseInterpolated = MathUtils.clamp(1f - interpolated, 0, 1);
                    containerViewBack.setAlpha(clampedReverseInterpolated);
                    if (preview) {
                        containerViewBack.setScaleX(0.9f + 0.1f * (1.0f - interpolated));
                        containerViewBack.setScaleY(0.9f + 0.1f * (1.0f - interpolated));
                        previewBackgroundDrawable.setAlpha((int) (0x2e * clampedReverseInterpolated));
                        if (previewMenu == null) {
                            Theme.moveUpDrawable.setAlpha((int) (255 * clampedReverseInterpolated));
                        }
                        containerView.invalidate();
                        invalidate();
                    } else {
                        containerViewBack.setTranslationX(dp(48) * interpolated);
                    }
                }
                if (animationProgress < 1) {
                    startLayoutAnimation(open, false, preview);
                } else {
                    onAnimationEndCheck(false);
                }
            }
        };
        postOnAnimation(animationRunnable);
    }

    private void prepareMaterialLayoutAnimation(boolean open) {
        materialTransitionActive = true;
        applyMaterialLayoutProgress(open, 0f);
    }

    private void applyMaterialLayoutProgress(boolean open, float progress) {

        applyMaterialSurfaces(open, progress, containerView, containerViewBack, newFragment, oldFragment,
                LocaleController.isRTL ? -1f : 1f);
    }

    private void applyMaterialSurfaces(boolean forward, float progress, View entering, View leaving,
                                       BaseFragment destination, BaseFragment source, float direction) {
        float p = MaterialSharedAxisMotion.clamp(progress);
        float paneWidth = getWidth() - getPaddingLeft() - getPaddingRight();
        if (paneWidth <= 0) paneWidth = Math.max(entering.getMeasuredWidth(), leaving.getMeasuredWidth());
        if (paneWidth <= 0) paneWidth = AndroidUtilities.displaySize.x;
        float distance = MaterialSharedAxisMotion.slideDistance(paneWidth) * direction;
        BaseFragment foreground = forward ? destination : source;
        boolean holdBackdrop = foreground != null && foreground.keepMaterialBackdropStationary();
        entering.setTranslationX(!forward && holdBackdrop ? 0f : distance * MaterialSharedAxisMotion.enteringOffset(forward, p));
        leaving.setTranslationX(forward && holdBackdrop ? 0f : distance * MaterialSharedAxisMotion.leavingOffset(forward, p));
        entering.setScaleX(1f);
        entering.setScaleY(1f);
        leaving.setScaleX(1f);
        leaving.setScaleY(1f);
        configureMaterialComposition(entering, leaving, destination, source, MaterialSharedAxisMotion.enteringAlpha(p));
        invalidate();
    }

    private int materialSurfaceColor(BaseFragment fragment) {
        if (fragment == null) return Theme.getColor(Theme.key_windowBackgroundGray);

        if (fragment instanceof MainTabsActivity) {
            return ((MainTabsActivity) fragment).getNavigationBackgroundColor();
        }
        View root = fragment.getFragmentView();
        Drawable background = root != null ? root.getBackground() : null;

        if (fragment instanceof DialogsActivity) {
            return fragment.getThemedColor(Theme.key_windowBackgroundWhite);
        }
        if (fragment instanceof ChatActivity && root instanceof org.telegram.ui.Components.SizeNotifierFrameLayout) {
            Drawable wallpaper = ((org.telegram.ui.Components.SizeNotifierFrameLayout) root).getBackgroundImage();
            if (wallpaper instanceof org.telegram.ui.ChatBackgroundDrawable) {
                wallpaper = ((org.telegram.ui.ChatBackgroundDrawable) wallpaper).getDrawable(false);
            }
            if (wallpaper instanceof ColorDrawable && Color.alpha(((ColorDrawable) wallpaper).getColor()) == 255) {
                return ((ColorDrawable) wallpaper).getColor();
            }
        }
        if (background instanceof ColorDrawable && Color.alpha(((ColorDrawable) background).getColor()) == 255) {
            return ((ColorDrawable) background).getColor();
        }

        return fragment.getThemedColor(fragment instanceof ChatActivity
                ? Theme.key_windowBackgroundWhite : Theme.key_windowBackgroundGray);
    }

    private void configureMaterialComposition(View entering, View leaving, BaseFragment destination, BaseFragment source, float mix) {
        entering.setAlpha(1f);
        leaving.setAlpha(1f);
        int from = materialSurfaceColor(source);
        int to = materialSurfaceColor(destination);
        boolean enteringOnTop = indexOfChild(entering) > indexOfChild(leaving);
        materialTopSurface = enteringOnTop ? entering : leaving;
        materialTopAlpha = MaterialSharedAxisMotion.topAlpha(enteringOnTop, mix);
        materialBottomAlpha = 1f;
        materialTopPaint.setColor(enteringOnTop ? to : from);
        materialBottomPaint.setColor(enteringOnTop ? from : to);
        materialTransitionPaint.setColor(ColorUtils.setAlphaComponent(materialGestureActive ? (enteringOnTop ? from : to)
                : ColorUtils.blendARGB(from, to, mix), 255));
    }

    private void applyMaterialGestureProgress(float progress) {
        if (!materialGestureActive) return;
        materialGestureProgress = MaterialSharedAxisMotion.clamp(progress);
        if (materialRoundedSurface != containerView) {
            restoreMaterialGestureOutline();
            materialRoundedSurface = containerView;
            materialOriginalOutline = containerView.getOutlineProvider();
            materialOriginalClip = containerView.getClipToOutline();
            containerView.setOutlineProvider(materialGestureOutline);
            containerView.setClipToOutline(true);
        }
        containerView.invalidateOutline();
        final BaseFragment destination = getBackgroundFragment();
        final BaseFragment source = getLastFragment();
        final long ownerEpoch = navigationEpoch;

        float width = containerView.getWidth();

        float scale = MaterialSharedAxisMotion.gestureScale(materialGestureProgress);
        containerView.setScaleX(scale);
        containerView.setScaleY(scale);
        containerView.setTranslationX(materialGestureDirection * MaterialSharedAxisMotion.gestureOffset(width, materialGestureProgress));
        containerView.setTranslationY(0f);
        containerViewBack.setTranslationX(0f);
        containerViewBack.setTranslationY(0f);
        containerViewBack.setScaleX(1f);
        containerViewBack.setScaleY(1f);
        configureMaterialComposition(containerViewBack, containerView, destination, source,
                MaterialSharedAxisMotion.gestureMix(materialGestureProgress));
        setInnerTranslationX(0f); // full surfaces crossfade; never use the stock reveal clip/scrim
        if (ownerEpoch != navigationEpoch || !materialGestureActive) return;
        if (source != null) source.onTransitionAnimationProgress(false, materialGestureProgress);
        if (ownerEpoch != navigationEpoch || !materialGestureActive) return;
        if (destination != null) destination.onTransitionAnimationProgress(true, materialGestureProgress);
    }

    private int getMaterialGestureOutlineBottom(View view) {
        int bottom = view.getHeight();
        if (bottomSheetTabs != null && !isKeyboardVisible
                && (getBottomTabsHeight(false) > 0 || getBottomTabsHeight(true) > 0)) {
            bottom = Math.min(bottom, view.getHeight() - view.getPaddingBottom());
            if (bottomSheetTabsClip != null) {
                bottom = Math.min(bottom, (int) Math.floor(bottomSheetTabsClip.getClipBottom(false, 1f) - view.getTop()));
            }
        }
        return Math.max(0, bottom);
    }

    private void refreshMaterialGestureOutlineBounds() {
        if (materialGestureActive && materialRoundedSurface != null) {
            int bottom = getMaterialGestureOutlineBottom(materialRoundedSurface);
            if (bottom != materialGestureOutlineBottom) {
                materialGestureOutlineBottom = bottom;
                materialRoundedSurface.invalidateOutline();
            }
        }
    }

    private void restoreMaterialGestureOutline() {
        materialGestureOutlineBottom = -1;
        if (materialRoundedSurface == null) return;
        materialRoundedSurface.setOutlineProvider(materialOriginalOutline);
        materialRoundedSurface.setClipToOutline(materialOriginalClip);
        materialRoundedSurface.invalidateOutline();
        materialRoundedSurface = null;
        materialOriginalOutline = null;
    }

    private void settleMaterialGesture(boolean cancel, float velocity) {
        final long ownerEpoch = navigationEpoch;
        final AnimatorSet owner = new AnimatorSet();
        final float start = materialGestureProgress;
        final float width = containerView.getMeasuredWidth();
        final long duration = MaterialSharedAxisMotion.settleDuration(start, cancel, velocity, width);
        ValueAnimator progress = ValueAnimator.ofFloat(0f, 1f);
        progress.setDuration(duration);
        progress.setInterpolator(new android.view.animation.LinearInterpolator());
        progress.addUpdateListener(value -> {
            if (backAnimator == owner && navigationEpoch == ownerEpoch && materialGestureActive) {
                applyMaterialGestureProgress(MaterialSharedAxisMotion.settleProgress(start, cancel, velocity,
                        width, duration, (float) value.getAnimatedValue()));
            }
        });
        owner.playTogether(progress);
        owner.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (backAnimator != owner || navigationEpoch != ownerEpoch) return;
                backAnimator = null;
                predictiveBackInProgress = false;
                predictiveInput = false;
                predictiveBackHasProgress = false;
                onSlideAnimationEnd(cancelled || cancel);
            }
        });
        backAnimator = owner;
        backAnimatorIsBack = cancel;
        animationInProgress = true;
        layoutToIgnore = containerViewBack;
        owner.start();
    }

    private void startMaterialLayoutAnimation(boolean open) {
        prepareMaterialLayoutAnimation(open);
        transitionAnimationStartTime = SystemClock.uptimeMillis();
        final long ownerEpoch = navigationEpoch;
        final AnimatorSet owner = new AnimatorSet();
        final BaseFragment entering = newFragment;
        final BaseFragment leaving = oldFragment;
        final Integer fromBar = leaving != null ? leaving.getNavigationBarColor() : null;
        final Integer toBar = entering != null ? entering.getNavigationBarColor() : null;
        ValueAnimator progress = ValueAnimator.ofFloat(0f, 1f);
        progress.setDuration(MaterialSharedAxisMotion.DURATION_MS);
        progress.setInterpolator(new android.view.animation.LinearInterpolator());
        progress.addUpdateListener(value -> {
            if (currentAnimation != owner || ownerEpoch != navigationEpoch || !transitionAnimationInProgress) return;
            animationProgress = MaterialSharedAxisMotion.clamp((float) value.getAnimatedValue());
            applyMaterialLayoutProgress(open, animationProgress);
            if (entering != null) entering.onTransitionAnimationProgress(true, animationProgress);
            if (currentAnimation != owner || ownerEpoch != navigationEpoch) return;
            if (leaving != null) leaving.onTransitionAnimationProgress(false, animationProgress);
            if (currentAnimation != owner || ownerEpoch != navigationEpoch) return;
            if (entering != null && fromBar != null && toBar != null) {
                entering.setNavigationBarColor(ColorUtils.blendARGB(fromBar, toBar, animationProgress));
            }
        });
        owner.playTogether(progress);
        owner.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (currentAnimation == owner && ownerEpoch == navigationEpoch) {
                    onAnimationEndCheck(false);
                }
            }
        });
        currentAnimation = owner;
        owner.start();
    }

    @Override
    public boolean isMaterialNavigationEnabled() {
        return USE_MATERIAL_ANIMATION;
    }

    private boolean shouldUseMaterialAnimationForTransition() {
        return USE_MATERIAL_ANIMATION
                && !isCommunityDialogsFragment(oldFragment)
                && !isCommunityDialogsFragment(newFragment);
    }

    private boolean shouldUseMaterialAnimationForStack() {
        return USE_MATERIAL_ANIMATION && !inPreviewMode && !transitionAnimationPreviewMode
                && MessagesController.getGlobalMainSettings().getBoolean("view_animations", true)
                && !isCommunityDialogsFragment(getLastFragment())
                && !isCommunityDialogsFragment(getBackgroundFragment());
    }

    private static boolean isCommunityDialogsFragment(BaseFragment fragment) {
        return fragment instanceof DialogsActivity && ((DialogsActivity) fragment).isCommunityDialogList();
    }

    private boolean shouldUseSpringAnimationForTransition() {
        return USE_SPRING_ANIMATION
                && !isCommunityDialogsFragment(oldFragment)
                && !isCommunityDialogsFragment(newFragment);
    }

    private boolean shouldUseSpringAnimationForStack() {
        return USE_SPRING_ANIMATION
                && !isCommunityDialogsFragment(getLastFragment())
                && !isCommunityDialogsFragment(getBackgroundFragment());
    }

    @Override
    public void resumeDelayedFragmentAnimation() {
        delayedAnimationResumed = true;
        if (delayedOpenAnimationRunnable == null || waitingForKeyboardCloseRunnable != null) {
            return;
        }
        AndroidUtilities.cancelRunOnUIThread(delayedOpenAnimationRunnable);
        delayedOpenAnimationRunnable.run();
        delayedOpenAnimationRunnable = null;
    }

    public boolean isInPreviewMode() {
        return inPreviewMode || transitionAnimationPreviewMode;
    }

    @Override
    public boolean isInPassivePreviewMode() {
        return (inPreviewMode && previewMenu == null) || transitionAnimationPreviewMode;
    }

    public boolean isInPreviewMenuMode() {
        return isInPreviewMode() && previewMenu != null;
    }

    @Override
    public java.util.function.BooleanSupplier captureNavigationRequest() {
        final long request = ++deferredProfileNavigationGeneration;
        final java.util.function.BooleanSupplier activityCurrent = parentActivity instanceof LaunchActivity
                ? ((LaunchActivity) parentActivity).captureFragmentPresentationRequest() : () -> true;
        final BaseFragment source = getLastFragmentIncludeMainTabs();
        final long epoch = navigationEpoch;
        final int selectedAccount = org.telegram.messenger.UserConfig.selectedAccount;
        return () -> request == deferredProfileNavigationGeneration && epoch == navigationEpoch
                        && activityCurrent.getAsBoolean()
                        && org.telegram.messenger.UserConfig.selectedAccount == selectedAccount
                        && getLastFragmentIncludeMainTabs() == source
                        && parentActivity != null && !parentActivity.isFinishing() && !parentActivity.isDestroyed()
                        && !(getLastFragment() instanceof org.telegram.ui.ViewPagerActivity
                                && ((org.telegram.ui.ViewPagerActivity) getLastFragment()).isPageTransitionRunning())
                        && !animationInProgress && !startedTracking && !predictiveBackInProgress
                        && !predictiveInput && !transitionAnimationInProgress && !previewOpenAnimationInProgress;
    }

    private void invalidateDeferredProfileNavigation() {
        deferredProfileNavigationGeneration++;
        if (parentActivity instanceof LaunchActivity) {
            ((LaunchActivity) parentActivity).invalidateFragmentPresentationRequests();
        }
    }

    private static boolean canDeferChatNavigation(NavigationParams params) {
        return !params.preview && !params.removeLast && !params.noAnimation
                && params.fragment instanceof ChatActivity chat && chat.needsPeerPreparation();
    }

    private boolean deferPeerNavigation(BaseFragment fragment, NavigationParams deferred) {
        if (deferred == null) {
            invalidateDeferredProfileNavigation();
            return false;
        }
        final BaseFragment source = getLastFragmentIncludeMainTabs();
        final java.util.function.BooleanSupplier requestCurrent = source != null && source.getParentLayout() != null
                ? source.captureNavigationRequest() : captureNavigationRequest();
        if (fragment instanceof ChatActivity chat) {
            return chat.preparePeerForNavigation(requestCurrent, () -> {
                if (chat.getMessagesController().checkCanOpenChat(chat.getArguments(), source)) presentFragment(deferred);
            }, () -> {
                if (requestCurrent.getAsBoolean() && source != null && source.getParentActivity() != null) {
                    org.telegram.ui.Components.BulletinFactory.of(source).createErrorBulletin(
                            org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.ErrorOccurred)).show();
                }
            });
        }
        return ((org.telegram.ui.ProfileActivity) fragment).prepareChatForNavigation(requestCurrent, () -> presentFragment(deferred));
    }

    @Override
    public boolean presentFragment(NavigationParams params) {
        BaseFragment fragment = params.fragment;
        if (fragment instanceof ChatActivity) {
            Bundle arguments = fragment.getArguments();
            if (arguments != null) {
                long userId = arguments.getLong("user_id");
                long chatId = arguments.getLong("chat_id");
                int encId = arguments.getInt("enc_id");
                int account = fragment.getCurrentAccount();
                boolean required = app.nimarkogram.messenger.utils.chats.ChatsPasswordHelper
                        .shouldRequireBiometrics(userId, chatId, encId, account);
                if (required && !app.nimarkogram.messenger.security.AppBiometricPrompt
                        .isRecentlyVerified(account, userId, chatId, encId)) {
                    if (parentActivity == null) {
                        return false;
                    }
                    app.nimarkogram.messenger.security.AppBiometricPrompt.promptForChat(
                            parentActivity,
                            account,
                            userId, chatId, encId,
                            () -> {
                                app.nimarkogram.messenger.security.AppBiometricPrompt
                                        .markVerified(account, userId, chatId, encId);
                                presentFragment(params);
                            },
                            null
                    );
                    return true;
                }
            }
        }
        boolean removeLast = params.removeLast;
        boolean forceWithoutAnimation = params.noAnimation;
        boolean check = params.checkPresentFromDelegate;
        boolean preview = params.preview;
        ActionBarPopupWindow.ActionBarPopupWindowLayout menu = params.menuView;

        if (fragment == null || animationInProgress || startedTracking || predictiveBackInProgress || predictiveInput || checkTransitionAnimation()) {
            return false;
        }
        final NavigationParams deferredParams;
        if (fragment instanceof org.telegram.ui.ProfileActivity || canDeferChatNavigation(params)) {
            deferredParams = new NavigationParams(fragment);
            deferredParams.removeLast = params.removeLast;
            deferredParams.noAnimation = params.noAnimation;
            deferredParams.checkPresentFromDelegate = params.checkPresentFromDelegate;
            deferredParams.preview = params.preview;
            deferredParams.menuView = params.menuView;
            deferredParams.needDelayWithoutAnimation = params.needDelayWithoutAnimation;
            deferredParams.forceRightLayout = params.forceRightLayout;
            deferredParams.isFromDelay = params.isFromDelay;
            deferredParams.delayDone = params.delayDone;
        } else {
            deferredParams = null;
        }
        if (deferPeerNavigation(fragment, deferredParams)) {
            return true;
        }

        if (delegate != null && check && !delegate.needPresentFragment(this, params)) {
            return false;
        }
        boolean fragmentCreated = fragment.onFragmentCreate();
        if (!fragmentCreated) {
            return false;
        }
        final EdgeToEdgeSupportMode edgeToEdgeSupportMode = fragment.getEdgeToEdgeSupportMode();
        final boolean isSupportEdgeToEdge = edgeToEdgeSupportMode != EdgeToEdgeSupportMode.NONE;
        final boolean drawNavigationBar = fragment.drawEdgeNavigationBar();

        BaseFragment lastFragment = getLastFragment();
        Dialog dialog = lastFragment != null ? lastFragment.getVisibleDialog() : null;
        if (dialog == null && LaunchActivity.instance != null && LaunchActivity.instance.getVisibleDialog() != null) {
            dialog = LaunchActivity.instance.getVisibleDialog();
        }
        if (lastFragment != null && shouldOpenFragmentOverlay(dialog)) {
            BaseFragment.BottomSheetParams bottomSheetParams = new BaseFragment.BottomSheetParams();
            bottomSheetParams.transitionFromLeft = true;
            bottomSheetParams.allowNestedScroll = false;
            lastFragment.showAsSheet(fragment, bottomSheetParams);
            return true;
        }
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("present fragment " + fragment.getClass().getSimpleName() + " args=" + fragment.getArguments());
        }
        StoryViewer.closeGlobalInstances();
        if (bottomSheetTabs != null && !bottomSheetTabs.doNotDismiss) {
            LaunchActivity.dismissAllWeb();
        }
        if (inPreviewMode && transitionAnimationPreviewMode) {
            if (delayedOpenAnimationRunnable != null) {
                AndroidUtilities.cancelRunOnUIThread(delayedOpenAnimationRunnable);
                delayedOpenAnimationRunnable = null;
            }
            closeLastFragment(false, true);
        }
        fragment.setInPreviewMode(preview);
        if (previewMenu != null) {
            if (previewMenu.getParent() != null) {
                ((ViewGroup) previewMenu.getParent()).removeView(previewMenu);
            }
            previewMenu = null;
        }
        previewMenu = menu;
        fragment.setInMenuMode(previewMenu != null);
        if (parentActivity.getCurrentFocus() != null && fragment.hideKeyboardOnShow() && !preview) {
            AndroidUtilities.hideKeyboard(parentActivity.getCurrentFocus());
        }
        boolean needAnimation = preview || !forceWithoutAnimation && MessagesController.getGlobalMainSettings().getBoolean("view_animations", true);

        final BaseFragment currentFragment = !fragmentsStack.isEmpty() ? fragmentsStack.get(fragmentsStack.size() - 1) : null;

        fragment.setParentLayout(this);
        View fragmentView = fragment.fragmentView;
        if (fragmentView == null) {
            fragmentView = fragment.performCreateView(parentActivity);
            if (fragmentView != null && fragment.isSupportEdgeToEdge() && fragment.drawEdgeNavigationBar()) {
                if (app.nimarkogram.messenger.AppConfig.disableVibration) {
                    app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
                }
                ViewCompat.setOnApplyWindowInsetsListener(fragmentView, fragment::onInsetsInternal);
                containerViewBack.invalidate();
            }
        } else {
            ViewGroup parent = (ViewGroup) fragmentView.getParent();
            if (parent != null) {
                fragment.onRemoveFromParent();
                parent.removeView(fragmentView);
            }
        }

        View wrappedView = fragmentView;
        containerViewBack.addView(wrappedView);
        containerViewBack.setShouldHandleBottomInsets(!preview ? edgeToEdgeSupportMode : EdgeToEdgeSupportMode.NONE);
        containerViewBack.setDrawNavigationBar(!preview && drawNavigationBar);
        int menuHeight = 0;
        if (menu != null) {
            containerViewBack.addView(menu);
            menu.measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.AT_MOST));
            menuHeight = menu.getMeasuredHeight() + dp(24);
            FrameLayout.LayoutParams menuParams = (FrameLayout.LayoutParams) menu.getLayoutParams();
            menuParams.width = LayoutHelper.WRAP_CONTENT;
            menuParams.height = LayoutHelper.WRAP_CONTENT;
            menuParams.topMargin = (getMeasuredHeight() - AndroidUtilities.navigationBarHeight)  - menuHeight - dp(6);
            menu.setLayoutParams(menuParams);
        }
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) wrappedView.getLayoutParams();
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        if (preview) {
            int height = fragment.getPreviewHeight();
            int statusBarHeight = AndroidUtilities.statusBarHeight;
            if (height > 0 && height < getMeasuredHeight() - statusBarHeight) {
                layoutParams.height = height;
                layoutParams.topMargin = statusBarHeight + (getMeasuredHeight() - statusBarHeight - height) / 2;
            } else {
                layoutParams.topMargin = layoutParams.bottomMargin = dp(menu != null ? 0 : 24);
                layoutParams.topMargin += AndroidUtilities.statusBarHeight;
                if (isSupportEdgeToEdge) {
                    layoutParams.topMargin += AndroidUtilities.statusBarHeight;
                }
            }
            if (menu != null) {
                layoutParams.bottomMargin += menuHeight + dp(8);
//                layoutParams.topMargin += AndroidUtilities.dp(32);
            }
            layoutParams.rightMargin = layoutParams.leftMargin = dp(8);
        } else {
            layoutParams.topMargin = layoutParams.bottomMargin = layoutParams.rightMargin = layoutParams.leftMargin = 0;
        }
        wrappedView.setLayoutParams(layoutParams);
        if (fragment.actionBar != null && fragment.actionBar.shouldAddToContainer()) {
            if (removeActionBarExtraHeight) {
                fragment.actionBar.setOccupyStatusBar(false);
            }
            AndroidUtilities.removeFromParent(fragment.actionBar);
            containerViewBack.addView(fragment.actionBar);
        }
        fragment.setTitleOverlayTextIfActionBarAttached(titleOverlayText, titleOverlayTextId, overlayAction);
        fragment.attachSheets(containerViewBack);
        fragmentsStack.add(fragment);

        onFragmentStackChanged("presentFragment");
        fragment.onResume();

        currentActionBar = fragment.actionBar;
        if (!fragment.hasOwnBackground && fragmentView.getBackground() == null) {
            ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundWhite);
        }

        LayoutContainer temp = containerView;
        containerView = containerViewBack;
        containerViewBack = temp;
        containerView.setVisibility(View.VISIBLE);
        if (USE_ACTIONBAR_CROSSFADE) {
            swipeProgress = 1f;
        }
        setInnerTranslationX(0);
        containerView.setTranslationY(0);

        if (preview) {
            if (fragment instanceof ChatActivity) {
                if (menu != null) {
                    fragmentView.setOutlineProvider(new ViewOutlineProvider() {
                        private final Path path = new Path();

                        @Override
                        public void getOutline(View view, Outline outline) {
                            final float rTop = dp(29);
                            final float rBottom = dp(12);
                            final float[] radii = new float[] {
                                rTop, rTop, rTop, rTop,
                                rBottom, rBottom, rBottom, rBottom
                            };

                            path.rewind();
                            path.addRoundRect(0, 0, view.getWidth(), view.getHeight(), radii, Path.Direction.CW);
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                outline.setPath(path);
                            } else {
                                outline.setConvexPath(path);
                            }
                        }
                    });
                } else {
                    fragmentView.setOutlineProvider(ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0, dp(29)));
                }
            } else {
                fragmentView.setOutlineProvider(ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0, dp(menu == null ? 24 : 12)));
            }
            fragmentView.setClipToOutline(true);
            fragmentView.setElevation(dp(4));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                 fragmentView.setOutlineSpotShadowColor(0xB0000000);
                 fragmentView.setOutlineAmbientShadowColor(0xB0000000);
            }
            if (previewBackgroundDrawable == null) {
                previewBackgroundDrawable = new ColorDrawable(0x2e000000);
            }
            previewBackgroundDrawable.setAlpha(0);
            Theme.moveUpDrawable.setAlpha(0);
        }

        bringChildToFront(containerView);
        if (sheetContainer != null) {
            bringChildToFront(sheetContainer);
        }
        if (!needAnimation) {
            presentFragmentInternalRemoveOld(removeLast, currentFragment);
            if (backgroundView != null) {
                backgroundView.setVisibility(VISIBLE);
            }
        }

        if (themeAnimatorSet != null) {
            presentingFragmentDescriptions = fragment.getThemeDescriptions();
        }

        if (needAnimation || preview) {
            // Opening and closing completions are mutually exclusive. Retire a stale close
            // callback before installing the owner of this transition.
            onCloseAnimationEndRunnable = null;
            if (useAlphaAnimations && fragmentsStack.size() == 1) {
                presentFragmentInternalRemoveOld(removeLast, currentFragment);

                transitionAnimationStartTime = SystemClock.uptimeMillis();
                transitionAnimationInProgress = true;
                layoutToIgnore = containerView;
                onOpenAnimationEndRunnable = () -> {
                    if (currentFragment != null) {
                        currentFragment.onTransitionAnimationEnd(false, false);
                    }
                    fragment.onTransitionAnimationEnd(true, false);
                    fragment.onBecomeFullyVisible();
                };
                ArrayList<Animator> animators = new ArrayList<>();
                animators.add(ObjectAnimator.ofFloat(this, View.ALPHA, 0.0f, 1.0f));
                animators.add(ObjectAnimator.ofFloat(this, View.SCALE_X, 0.9f, 1.0f));
                animators.add(ObjectAnimator.ofFloat(this, View.SCALE_Y, 0.9f, 1.0f));
                if (backgroundView != null) {
                    backgroundView.setVisibility(VISIBLE);
                    animators.add(ObjectAnimator.ofFloat(backgroundView, View.ALPHA, 0.0f, 1.0f));
                }
                if (currentFragment != null) {
                    currentFragment.onTransitionAnimationStart(false, false);
                }
                fragment.onTransitionAnimationStart(true, false);
                currentAnimation = new AnimatorSet();
                currentAnimation.playTogether(animators);
                currentAnimation.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
                currentAnimation.setDuration(200);
                currentAnimation.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (animation == currentAnimation) {
                            onAnimationEndCheck(false);
                        }
                    }
                });
                currentAnimation.start();
            } else {
                transitionAnimationPreviewMode = preview;
                transitionAnimationStartTime = SystemClock.uptimeMillis();
                transitionAnimationInProgress = true;
                layoutToIgnore = containerView;
                onOpenAnimationEndRunnable = () -> {
                    if (preview) {
                        inPreviewMode = true;
                        previewMenu = menu;
                        transitionAnimationPreviewMode = false;
                        containerView.setScaleX(1.0f);
                        containerView.setScaleY(1.0f);
                    } else {
                        presentFragmentInternalRemoveOld(removeLast, currentFragment);
                        containerView.setTranslationX(0);
                    }
                    if (currentFragment != null) {
                        currentFragment.onTransitionAnimationEnd(false, false);
                    }
                    fragment.onTransitionAnimationEnd(true, false);
                    fragment.onBecomeFullyVisible();
                };

                final boolean noDelay = !fragment.needDelayOpenAnimation();
                if (noDelay) {
                    if (currentFragment != null) {
                        currentFragment.onTransitionAnimationStart(false, false);
                    }
                    fragment.onTransitionAnimationStart(true, false);
                }

                delayedAnimationResumed = false;
                oldFragment = currentFragment;
                newFragment = fragment;
                AnimatorSet animation = null;
                if (!preview) {
                    final Runnable completion = onOpenAnimationEndRunnable;
                    animation = fragment.onCustomTransitionAnimation(true, () -> {
                        if (completion != null && onOpenAnimationEndRunnable == completion) {
                            onAnimationEndCheck(false);
                        }
                    });
                }
                if (animation == null) {
                    if (!preview && shouldUseMaterialAnimationForTransition()) {
                        prepareMaterialLayoutAnimation(true);
                    } else if (shouldUseSpringAnimationForTransition()) {
                        if (preview) {
                            containerView.setAlpha(0.0f);
                            containerView.setTranslationX(0.0f);
                            containerView.setScaleX(0.5f);
                            containerView.setScaleY(0.5f);
                        } else {
                            containerView.setTranslationX(getWidth() - getPaddingLeft() - getPaddingRight());
                        }
                    } else {
                        containerView.setAlpha(0.0f);
                        if (preview) {
                            containerView.setTranslationX(0.0f);
                            containerView.setScaleX(0.9f);
                            containerView.setScaleY(0.9f);
                        } else {
                            containerView.setTranslationX(dp(48));
                            containerView.setScaleX(1.0f);
                            containerView.setScaleY(1.0f);
                        }
                    }
                    if (containerView.isKeyboardVisible || containerViewBack.isKeyboardVisible) {
                        if (currentFragment != null && !preview && getOpenDelay() != 100) {
                            currentFragment.saveKeyboardPositionBeforeTransition();
                        }
                        waitingForKeyboardCloseRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (waitingForKeyboardCloseRunnable != this) {
                                    return;
                                }
                                waitingForKeyboardCloseRunnable = null;
                                if (noDelay) {
                                    startLayoutAnimation(true, true, preview);
                                } else if (delayedOpenAnimationRunnable != null) {
                                    AndroidUtilities.cancelRunOnUIThread(delayedOpenAnimationRunnable);
                                    if (delayedAnimationResumed) {
                                        delayedOpenAnimationRunnable.run();
                                    } else {
                                        AndroidUtilities.runOnUIThread(delayedOpenAnimationRunnable, 200);
                                    }
                                }
                            }
                        };
                        if (!noDelay) {
                            delayedOpenAnimationRunnable = new Runnable() {
                                @Override
                                public void run() {
                                    if (delayedOpenAnimationRunnable != this) {
                                        return;
                                    }
                                    delayedOpenAnimationRunnable = null;
                                    if (currentFragment != null) {
                                        currentFragment.onTransitionAnimationStart(false, false);
                                    }
                                    fragment.onTransitionAnimationStart(true, false);
                                    startLayoutAnimation(true, true, preview);
                                }
                            };
                        }
                        AndroidUtilities.runOnUIThread(waitingForKeyboardCloseRunnable, getOpenDelay());
                    } else if (!noDelay) {
                        delayedOpenAnimationRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (delayedOpenAnimationRunnable != this) {
                                    return;
                                }
                                delayedOpenAnimationRunnable = null;
                                if (currentFragment != null) {
                                    currentFragment.onTransitionAnimationStart(false, false);
                                }
                                fragment.onTransitionAnimationStart(true, false);
                                startLayoutAnimation(true, true, preview);
                            }
                        };
                        AndroidUtilities.runOnUIThread(delayedOpenAnimationRunnable, getOpenDelay());
                    } else {
                        startLayoutAnimation(true, true, preview);
                    }
                } else {
                    if (!preview && (containerView.isKeyboardVisible || containerViewBack.isKeyboardVisible) && currentFragment != null) {
                        currentFragment.saveKeyboardPositionBeforeTransition();
                    }
                    currentAnimation = animation;
                }
            }
        } else {
            if (backgroundView != null) {
                backgroundView.setAlpha(1.0f);
                backgroundView.setVisibility(VISIBLE);
            }
            if (currentFragment != null) {
                currentFragment.onTransitionAnimationStart(false, false);
                currentFragment.onTransitionAnimationEnd(false, false);
            }
            fragment.onTransitionAnimationStart(true, false);
            fragment.onTransitionAnimationEnd(true, false);
            fragment.onBecomeFullyVisible();
        }
        return true;
    }

    private boolean shouldOpenFragmentOverlay(Dialog visibleDialog) {
        return (visibleDialog != null && visibleDialog.isShowing()) && (visibleDialog instanceof ChatAttachAlert || visibleDialog instanceof BotWebViewSheet);
    }

    @Override
    public List<BaseFragment> getFragmentStack() {
        return fragmentsStack;
    }

    @Override
    public void setFragmentStackChangedListener(Runnable onFragmentStackChanged) {
        this.onFragmentStackChangedListener = onFragmentStackChanged;
    }

    private void onFragmentStackChanged(String action) {
        invalidateDeferredProfileNavigation();
        if (onFragmentStackChangedListener != null) {
            onFragmentStackChangedListener.run();
        }
        ImageLoader.getInstance().onFragmentStackChanged();
        checkBlackScreen(action);
    }

    @Override
    public boolean addFragmentToStack(BaseFragment fragment, int position) {
        invalidateDeferredProfileNavigation();
        if (fragment == null || delegate != null && !delegate.needAddFragmentToStack(fragment, this)) {
            return false;
        }
        if (fragmentsStack.contains(fragment)) {
            return false;
        }

        if (!fragment.onFragmentCreate()) {
            return false;
        }
        fragment.setParentLayout(this);
        if (position == -1 || position == INavigationLayout.FORCE_NOT_ATTACH_VIEW) {
            if (!fragmentsStack.isEmpty()) {
                BaseFragment previousFragment = fragmentsStack.get(fragmentsStack.size() - 1);
                previousFragment.onPause();
                if (previousFragment.actionBar != null && previousFragment.actionBar.shouldAddToContainer()) {
                    ViewGroup parent = (ViewGroup) previousFragment.actionBar.getParent();
                    if (parent != null) {
                        parent.removeView(previousFragment.actionBar);
                    }
                }
                if (previousFragment.fragmentView != null) {
                    ViewGroup parent = (ViewGroup) previousFragment.fragmentView.getParent();
                    if (parent != null) {
                        previousFragment.onRemoveFromParent();
                        parent.removeView(previousFragment.fragmentView);
                    }
                }
                previousFragment.detachSheets();
            }
            fragmentsStack.add(fragment);
            if (position != INavigationLayout.FORCE_NOT_ATTACH_VIEW) {
                attachView(fragment);
                fragment.onResume();
                fragment.onTransitionAnimationEnd(false, true);
                fragment.onTransitionAnimationEnd(true, true);
                fragment.onBecomeFullyVisible();
            }
            onFragmentStackChanged("addFragmentToStack " + position);
        } else {
            if (position == INavigationLayout.FORCE_ATTACH_VIEW_AS_FIRST) {
                position = 0;
                attachViewTo(fragment, position);
            }
            fragmentsStack.add(position, fragment);
            onFragmentStackChanged("addFragmentToStack");
        }
        if (!useAlphaAnimations) {
            setVisibility(VISIBLE);
            if (backgroundView != null) {
                backgroundView.setVisibility(VISIBLE);
            }
        }
        return true;
    }

    private void attachView(BaseFragment fragment) {
        View fragmentView = fragment.fragmentView;
        if (fragmentView == null) {
            fragmentView = fragment.performCreateView(parentActivity);
            if (fragmentView != null && fragment.isSupportEdgeToEdge() && fragment.drawEdgeNavigationBar()) {
                if (app.nimarkogram.messenger.AppConfig.disableVibration) {
                    app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
                }
                ViewCompat.setOnApplyWindowInsetsListener(fragmentView, fragment::onInsetsInternal);
                containerView.invalidate();
            }
        } else {
            ViewGroup parent = (ViewGroup) fragmentView.getParent();
            if (parent != null) {
                fragment.onRemoveFromParent();
                parent.removeView(fragmentView);
            }
        }
        if (!fragment.hasOwnBackground && fragmentView.getBackground() == null) {
            ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundWhite);
        }
        containerView.addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        containerView.setShouldHandleBottomInsets(fragment.getEdgeToEdgeSupportMode());
        containerView.setDrawNavigationBar(fragment.drawEdgeNavigationBar());
        if (fragment.actionBar != null && fragment.actionBar.shouldAddToContainer()) {
            if (removeActionBarExtraHeight) {
                fragment.actionBar.setOccupyStatusBar(false);
            }
            ViewGroup parent = (ViewGroup) fragment.actionBar.getParent();
            if (parent != null) {
                parent.removeView(fragment.actionBar);
            }
            containerView.addView(fragment.actionBar);
        }
        fragment.setTitleOverlayTextIfActionBarAttached(titleOverlayText, titleOverlayTextId, overlayAction);
        fragment.attachSheets(containerView);
    }

    private void attachViewTo(BaseFragment fragment, int position) {
        View fragmentView = fragment.fragmentView;
        if (fragmentView == null) {
            fragmentView = fragment.performCreateView(parentActivity);
            if (fragmentView != null && fragment.isSupportEdgeToEdge() && fragment.drawEdgeNavigationBar()) {
                if (app.nimarkogram.messenger.AppConfig.disableVibration) {
                    app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
                }
                ViewCompat.setOnApplyWindowInsetsListener(fragmentView, fragment::onInsetsInternal);
                containerView.invalidate();
            }
        } else {
            ViewGroup parent = (ViewGroup) fragmentView.getParent();
            if (parent != null) {
                fragment.onRemoveFromParent();
                parent.removeView(fragmentView);
            }
        }
        if (!fragment.hasOwnBackground && fragmentView.getBackground() == null) {
            ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundWhite);
        }
        containerView.addView(fragmentView, Utilities.clamp(position, containerView.getChildCount(), 0), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        containerView.setShouldHandleBottomInsets(fragment.getEdgeToEdgeSupportMode());
        containerView.setDrawNavigationBar(fragment.drawEdgeNavigationBar());
        if (fragment.actionBar != null && fragment.actionBar.shouldAddToContainer()) {
            if (removeActionBarExtraHeight) {
                fragment.actionBar.setOccupyStatusBar(false);
            }
            ViewGroup parent = (ViewGroup) fragment.actionBar.getParent();
            if (parent != null) {
                parent.removeView(fragment.actionBar);
            }
            containerView.addView(fragment.actionBar);
        }
        fragment.setTitleOverlayTextIfActionBarAttached(titleOverlayText, titleOverlayTextId, overlayAction);
        fragment.attachSheets(containerView);
    }

    private void closeLastFragmentInternalRemoveOld(BaseFragment fragment) {
        fragment.finishing = true;
        fragment.onPause();
        fragment.onFragmentDestroy();
        fragment.setParentLayout(null);
        fragmentsStack.remove(fragment);
        containerViewBack.setVisibility(View.INVISIBLE);
        containerViewBack.setTranslationY(0);
        bringChildToFront(containerView);
        if (sheetContainer != null) {
            bringChildToFront(sheetContainer);
        }
        onFragmentStackChanged("closeLastFragmentInternalRemoveOld");
    }

    @Override
    public void movePreviewFragment(float dy) {
        if (!inPreviewMode || previewMenu != null || transitionAnimationPreviewMode) {
            return;
        }
        float currentTranslation = containerView.getTranslationY();
        float nextTranslation = -dy;
        if (nextTranslation > 0) {
            nextTranslation = 0;
        } else if (nextTranslation < -dp(60)) {
            nextTranslation = 0;
            expandPreviewFragment();
        }
        if (currentTranslation != nextTranslation) {
            containerView.setTranslationY(nextTranslation);
            invalidate();
        }
    }

    @Override
    public void expandPreviewFragment() {
        previewOpenAnimationInProgress = true;
        inPreviewMode = false;

        BaseFragment prevFragment = fragmentsStack.get(fragmentsStack.size() - 2);
        BaseFragment fragment = fragmentsStack.get(fragmentsStack.size() - 1);

        fragment.fragmentView.setOutlineProvider(null);
        fragment.fragmentView.setClipToOutline(false);
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) fragment.fragmentView.getLayoutParams();
        layoutParams.topMargin = layoutParams.bottomMargin = layoutParams.rightMargin = layoutParams.leftMargin = 0;
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        fragment.fragmentView.setLayoutParams(layoutParams);

        if (USE_SPRING_ANIMATION && !isCommunityDialogsFragment(fragment)) {
            final View view = fragment.fragmentView;
            previewExpandView = view;

            final Rect previewBounds = new Rect(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
            final float fromMenuY = previewMenu != null ? previewMenu.getTranslationY() : 0;

            FloatValueHolder valueHolder = new FloatValueHolder(0);
            final SpringAnimation springAnimation = new SpringAnimation(valueHolder)
                    .setSpring(new SpringForce(SPRING_MULTIPLIER)
                            .setStiffness(SPRING_STIFFNESS_PREVIEW_EXPAND)
                            .setDampingRatio(0.6f));
            setSpringPixelPrecision(springAnimation, Math.max(getWidth(), getHeight()));
            currentSpringAnimation = springAnimation;
            final long ownerEpoch = navigationEpoch;
            DynamicAnimation.OnAnimationUpdateListener updateListener = (animation, value, velocity) -> {
                if (animation != currentSpringAnimation || ownerEpoch != navigationEpoch) {
                    return;
                }
                float progress = value / SPRING_MULTIPLIER;
                if (view.getWidth() == 0 || view.getHeight() == 0) {
                    return;
                }

                view.setPivotX(view.getWidth() * .5f);
                view.setPivotY(view.getHeight() * .5f);
                view.setScaleX(AndroidUtilities.lerp(previewBounds.width() / (float) view.getWidth(), 1f, progress));
                view.setScaleY(AndroidUtilities.lerp(previewBounds.height() / (float) view.getHeight(), 1f, progress));
                if (previewMenu != null) {
                    previewMenu.setTranslationY(AndroidUtilities.lerp(fromMenuY, (float) getHeight(), progress));
                }
            };
            DynamicAnimation.OnAnimationEndListener endListener = (animation, canceled, value, velocity) -> {
                if (animation != currentSpringAnimation || ownerEpoch != navigationEpoch) {
                    return;
                }
                currentSpringAnimation = null;
                currentSpringUpdateListener = null;
                currentSpringEndListener = null;
                if (canceled) {
                    normalizePreviewExpandView();
                    previewOpenAnimationInProgress = false;
                    return;
                }
                normalizePreviewExpandView();
                presentFragmentInternalRemoveOld(false, prevFragment);
                previewOpenAnimationInProgress = false;
                fragment.onPreviewOpenAnimationEnd();
            };
            currentSpringUpdateListener = updateListener;
            currentSpringEndListener = endListener;
            springAnimation.addUpdateListener(updateListener);
            springAnimation.addEndListener(endListener);
            springAnimation.start();
            if (!app.nimarkogram.messenger.AppConfig.disableVibration) {
                try {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                } catch (Exception ignore) {}
            }

            fragment.setInPreviewMode(false);
            fragment.setInMenuMode(false);
            return;
        }

        presentFragmentInternalRemoveOld(false, prevFragment);

        final long ownerEpoch = navigationEpoch;
        AnimatorSet animatorSet = new AnimatorSet();
        previewExpandAnimator = animatorSet;
        previewExpandView = fragment.fragmentView;
        animatorSet.playTogether(
                ObjectAnimator.ofFloat(fragment.fragmentView, View.SCALE_X, 1.0f, 1.05f, 1.0f),
                ObjectAnimator.ofFloat(fragment.fragmentView, View.SCALE_Y, 1.0f, 1.05f, 1.0f));
        animatorSet.setDuration(200);
        animatorSet.setInterpolator(new CubicBezierInterpolator(0.42, 0.0, 0.58, 1.0));
        animatorSet.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                if (animation == previewExpandAnimator) {
                    previewExpandAnimator = null;
                    normalizePreviewExpandView();
                    previewOpenAnimationInProgress = false;
                }
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (animation != previewExpandAnimator || ownerEpoch != navigationEpoch) {
                    return;
                }
                previewExpandAnimator = null;
                normalizePreviewExpandView();
                previewOpenAnimationInProgress = false;
                fragment.onPreviewOpenAnimationEnd();
            }
        });
        animatorSet.start();
        if (!app.nimarkogram.messenger.AppConfig.disableVibration) {
            try {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            } catch (Exception ignore) {}
        }

        containerView.setShouldHandleBottomInsets(fragment.getEdgeToEdgeSupportMode());
        containerView.setDrawNavigationBar(fragment.drawEdgeNavigationBar());
        fragment.setInPreviewMode(false);
        fragment.setInMenuMode(false);

        try {
            AndroidUtilities.setLightStatusBar(parentActivity, Theme.getColor(Theme.key_actionBarDefault) == Color.WHITE || (fragment.hasForceLightStatusBar() && !Theme.getCurrentTheme().isDark()));
        } catch (Exception ignore) {}
    }

    private void schedulePreviewCloseAfterRotation() {
        final BaseFragment preview = getLastFragment();
        if (preview == null || previewRotationCloseFragment == preview) return;
        previewRotationCloseFragment = preview;
        post(() -> {
            if (previewRotationCloseFragment != preview) return;
            previewRotationCloseFragment = null;
            if (getLastFragment() == preview && isInPreviewMode()) {
                finishPreviewFragment();
            }
        });
    }

    @Override
    public void finishPreviewFragment() {
        if (onCloseAnimationEndRunnable != null) return;
        if (!inPreviewMode && !transitionAnimationPreviewMode) {
            return;
        }
        if (transitionAnimationInProgress && onCloseAnimationEndRunnable != null) {
            return;
        }
        if (delayedOpenAnimationRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(delayedOpenAnimationRunnable);
            delayedOpenAnimationRunnable = null;
        }
        closeLastFragment(true);
    }

    public void closeLastFragment(boolean animated) {
        closeLastFragment(animated, false);
    }

    private boolean attachPreviousFragmentForClose(BaseFragment previous, BaseFragment current,
                                                   View view, LayoutContainer target) {
        final LayoutContainer foreground = containerView;
        final long epoch = navigationEpoch;
        if (!ownsCloseAttachment(previous, current, view, target, foreground, epoch)) return false;
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent == target) return true;
        if (parent != null) {
            previous.onRemoveFromParent();
            if (!ownsCloseAttachment(previous, current, view, target, foreground, epoch)) return false;
            if (view.getParent() != parent) return false;
            try {
                parent.removeView(view);
            } catch (Exception e) {
                FileLog.e(e);
                return false;
            }
        }
        if (!ownsCloseAttachment(previous, current, view, target, foreground, epoch)
                || view.getParent() != null) return false;
        target.addView(view);
        return ownsCloseAttachment(previous, current, view, target, foreground, epoch)
                && view.getParent() == target;
    }

    private boolean ownsCloseAttachment(BaseFragment previous, BaseFragment current, View view,
                                        LayoutContainer target, LayoutContainer foreground, long epoch) {
        return view != null && previous.fragmentView == view && navigationEpoch == epoch
                && containerView == foreground && containerViewBack == target
                && fragmentsStack.size() > 1 && getLastFragment() == current
                && fragmentsStack.get(fragmentsStack.size() - 2) == previous;
    }

    public void closeLastFragment(boolean animated, boolean forceNoAnimation) {
        // A preview may be dismissed while its opening spring is still running (fast release,
        // biometric/window transition, or an OEM-delivered CANCEL). Finish the opening lifecycle
        // first so the closing transition cannot orphan its callback or invisible touch layer.
        if (transitionAnimationInProgress && transitionAnimationPreviewMode && onOpenAnimationEndRunnable != null) {
            onAnimationEndCheck(true);
        }
        BaseFragment fragment = getLastFragment();
        if (fragment != null && fragment.closeLastFragment()) {
            return;
        }
        if (delegate != null && !delegate.needCloseLastFragment(this) || animationInProgress || startedTracking || predictiveBackInProgress || predictiveInput || checkTransitionAnimation() || fragmentsStack.isEmpty() || getLastFragment() != fragment) {
            return;
        }
        if (parentActivity.getCurrentFocus() != null) {
            AndroidUtilities.hideKeyboard(parentActivity.getCurrentFocus());
        }
        setInnerTranslationX(0);
        boolean needAnimation = !forceNoAnimation && (inPreviewMode || transitionAnimationPreviewMode || animated && MessagesController.getGlobalMainSettings().getBoolean("view_animations", true));
        final BaseFragment currentFragment = fragmentsStack.get(fragmentsStack.size() - 1);
        BaseFragment previousFragment = null;
        if (fragmentsStack.size() > 1) {
            previousFragment = fragmentsStack.get(fragmentsStack.size() - 2);
        }
        if (previousFragment != null) {
            AndroidUtilities.setLightStatusBar(parentActivity, Theme.getColor(Theme.key_actionBarDefault) == Color.WHITE || (previousFragment.hasForceLightStatusBar() && !Theme.getCurrentTheme().isDark()));
            final LayoutContainer closeTarget = containerViewBack;
            previousFragment.setParentLayout(this);
            View fragmentView = previousFragment.fragmentView;
            if (fragmentView == null) {
                fragmentView = previousFragment.performCreateView(parentActivity);
                if (fragmentView != null && previousFragment.isSupportEdgeToEdge() && previousFragment.drawEdgeNavigationBar()) {
                    if (app.nimarkogram.messenger.AppConfig.disableVibration) {
                        app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
                    }
                    ViewCompat.setOnApplyWindowInsetsListener(fragmentView, previousFragment::onInsetsInternal);
                    closeTarget.invalidate();
                }
            }

            if (!inPreviewMode && !attachPreviousFragmentForClose(previousFragment, currentFragment,
                    fragmentView, closeTarget)) return;
            LayoutContainer temp = containerView;
            containerView = containerViewBack;
            containerViewBack = temp;

            if (!inPreviewMode) {
                containerView.setVisibility(View.VISIBLE);
                containerView.setShouldHandleBottomInsets(previousFragment.getEdgeToEdgeSupportMode());
                containerView.setDrawNavigationBar(previousFragment.drawEdgeNavigationBar());
                FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) fragmentView.getLayoutParams();
                layoutParams.width = LayoutHelper.MATCH_PARENT;
                layoutParams.height = LayoutHelper.MATCH_PARENT;
                layoutParams.topMargin = layoutParams.bottomMargin = layoutParams.rightMargin = layoutParams.leftMargin = 0;
                fragmentView.setLayoutParams(layoutParams);
                if (previousFragment.actionBar != null && previousFragment.actionBar.shouldAddToContainer()) {
                    if (removeActionBarExtraHeight) {
                        previousFragment.actionBar.setOccupyStatusBar(false);
                    }
                    AndroidUtilities.removeFromParent(previousFragment.actionBar);
                    containerView.addView(previousFragment.actionBar);
                }
                previousFragment.setTitleOverlayTextIfActionBarAttached(titleOverlayText, titleOverlayTextId, overlayAction);
                previousFragment.attachSheets(containerView);
            }

            newFragment = previousFragment;
            oldFragment = currentFragment;
            previousFragment.onTransitionAnimationStart(true, true);
            currentFragment.onTransitionAnimationStart(false, true);
            previousFragment.onResume();
            if (themeAnimatorSet != null) {
                presentingFragmentDescriptions = previousFragment.getThemeDescriptions();
            }
            currentActionBar = previousFragment.actionBar;
            if (!previousFragment.hasOwnBackground && fragmentView.getBackground() == null) {
                ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundWhite);
            }

            if (needAnimation) {
                // A close transition supersedes every pending open completion. Keeping both lets
                // a later animation execute lifecycle code for an already removed preview.
                onOpenAnimationEndRunnable = null;
                transitionAnimationStartTime = SystemClock.uptimeMillis();
                transitionAnimationInProgress = true;
                layoutToIgnore = containerView;
                final BaseFragment previousFragmentFinal = previousFragment;
                currentFragment.setRemovingFromStack(true);
                onCloseAnimationEndRunnable = () -> {
                    if (previewMenu != null) {
                        ViewGroup parent = (ViewGroup) previewMenu.getParent();
                        if (parent != null) {
                            //ViewGroup grandparent = (ViewGroup) parent.getParent();
                            parent.removeView(previewMenu);
                            /*if (grandparent != null) {
                                grandparent.removeView(parent);
                            }*/
                        }
                    }
                    if (inPreviewMode || transitionAnimationPreviewMode) {
                        containerViewBack.setScaleX(1.0f);
                        containerViewBack.setScaleY(1.0f);
                        inPreviewMode = false;
                        previewMenu = null;
                        transitionAnimationPreviewMode = false;
                        highlightActionButtons = false;
                    } else {
                        containerViewBack.setTranslationX(0);
                    }
                    closeLastFragmentInternalRemoveOld(currentFragment);
                    currentFragment.setRemovingFromStack(false);
                    currentFragment.onTransitionAnimationEnd(false, true);
                    previousFragmentFinal.onTransitionAnimationEnd(true, true);
                    previousFragmentFinal.onBecomeFullyVisible();
                };
                AnimatorSet animation = null;
                if (!inPreviewMode && !transitionAnimationPreviewMode) {
                    final Runnable completion = onCloseAnimationEndRunnable;
                    animation = currentFragment.onCustomTransitionAnimation(false, () -> {
                        if (completion != null && onCloseAnimationEndRunnable == completion) {
                            onAnimationEndCheck(false);
                        }
                    });
                }
                if (animation == null) {
                    if (!inPreviewMode && (containerView.isKeyboardVisible || containerViewBack.isKeyboardVisible)) {
                        waitingForKeyboardCloseRunnable = new Runnable() {
                            @Override
                            public void run() {
                                if (waitingForKeyboardCloseRunnable != this) {
                                    return;
                                }
                                waitingForKeyboardCloseRunnable = null;
                                startLayoutAnimation(false, true, false);
                            }
                        };
                        AndroidUtilities.runOnUIThread(waitingForKeyboardCloseRunnable, 200);
                    } else {
                        startLayoutAnimation(false, true, inPreviewMode || transitionAnimationPreviewMode);
                    }
                } else {
                    currentAnimation = animation;
                    if (Bulletin.getVisibleBulletin() != null && Bulletin.getVisibleBulletin().isShowing()) {
                        Bulletin.getVisibleBulletin().hide();
                    }
                }
            } else {
                closeLastFragmentInternalRemoveOld(currentFragment);
                currentFragment.onTransitionAnimationEnd(false, true);
                previousFragment.onTransitionAnimationEnd(true, true);
                previousFragment.onBecomeFullyVisible();
            }
        } else {
            if (useAlphaAnimations && !forceNoAnimation) {
                onOpenAnimationEndRunnable = null;
                transitionAnimationStartTime = SystemClock.uptimeMillis();
                transitionAnimationInProgress = true;
                layoutToIgnore = containerView;

                onCloseAnimationEndRunnable = () -> {
                    removeFragmentFromStackInternal(currentFragment, false);
                    setVisibility(GONE);
                    if (backgroundView != null) {
                        backgroundView.setVisibility(GONE);
                    }
                };

                ArrayList<Animator> animators = new ArrayList<>();
                animators.add(ObjectAnimator.ofFloat(this, View.ALPHA, 1.0f, 0.0f));
                animators.add(ObjectAnimator.ofFloat(this, View.SCALE_X, 1.0f, 0.9f));
                animators.add(ObjectAnimator.ofFloat(this, View.SCALE_Y, 1.0f, 0.9f));
                if (backgroundView != null) {
                    animators.add(ObjectAnimator.ofFloat(backgroundView, View.ALPHA, 1.0f, 0.0f));
                }

                currentAnimation = new AnimatorSet();
                currentAnimation.playTogether(animators);
                currentAnimation.setInterpolator(accelerateDecelerateInterpolator);
                currentAnimation.setDuration(200);
                currentAnimation.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationStart(Animator animation) {
                        transitionAnimationStartTime = SystemClock.uptimeMillis();
                    }

                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (animation == currentAnimation) {
                            onAnimationEndCheck(false);
                        }
                    }
                });
                currentAnimation.start();
            } else {
                removeFragmentFromStackInternal(currentFragment, false);
                setVisibility(GONE);
                if (backgroundView != null) {
                    backgroundView.setVisibility(GONE);
                }
            }
        }
        currentFragment.onFragmentClosed();
    }

    @Override
    public void bringToFront(int i) {
        if (fragmentsStack.isEmpty() || !fragmentsStack.isEmpty() && fragmentsStack.size() - 1 == i && fragmentsStack.get(i).fragmentView != null) {
            return;
        }
        for (int a = 0; a < i; a++) {
            BaseFragment previousFragment = fragmentsStack.get(a);
            if (previousFragment.actionBar != null && previousFragment.actionBar.shouldAddToContainer()) {
                ViewGroup parent = (ViewGroup) previousFragment.actionBar.getParent();
                if (parent != null) {
                    parent.removeView(previousFragment.actionBar);
                }
            }
            if (previousFragment.fragmentView != null) {
                ViewGroup parent = (ViewGroup) previousFragment.fragmentView.getParent();
                if (parent != null) {
                    previousFragment.onPause();
                    previousFragment.onRemoveFromParent();
                    parent.removeView(previousFragment.fragmentView);
                }
            }
        }
        BaseFragment previousFragment = fragmentsStack.get(i);
        previousFragment.setParentLayout(this);
        View fragmentView = previousFragment.fragmentView;
        if (fragmentView == null) {
            fragmentView = previousFragment.performCreateView(parentActivity);
            if (fragmentView != null && previousFragment.isSupportEdgeToEdge() && previousFragment.drawEdgeNavigationBar()) {
                if (app.nimarkogram.messenger.AppConfig.disableVibration) {
                    app.nimarkogram.messenger.utils.VibrateUtils.disableHapticFeedback(fragmentView);
                }
                ViewCompat.setOnApplyWindowInsetsListener(fragmentView, previousFragment::onInsetsInternal);
                containerView.invalidate();
            }
        }
        ViewGroup parent = (ViewGroup) fragmentView.getParent();
        if (parent != containerView) {
            if (parent != null) {
                previousFragment.onRemoveFromParent();
                if (fragmentView.getParent() == parent) parent.removeView(fragmentView);
            }
            if (fragmentView.getParent() == null) {
                containerView.addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            } else if (fragmentView.getParent() != containerView) {
                return;
            }
        }
        containerView.setShouldHandleBottomInsets(previousFragment.getEdgeToEdgeSupportMode());
        containerView.setDrawNavigationBar(previousFragment.drawEdgeNavigationBar());
        if (previousFragment.actionBar != null && previousFragment.actionBar.shouldAddToContainer()) {
            if (removeActionBarExtraHeight) {
                previousFragment.actionBar.setOccupyStatusBar(false);
            }
            AndroidUtilities.removeFromParent(previousFragment.actionBar);
            containerView.addView(previousFragment.actionBar);
        }
        previousFragment.setTitleOverlayTextIfActionBarAttached(titleOverlayText, titleOverlayTextId, overlayAction);
        previousFragment.attachSheets(containerView);
        previousFragment.onResume();
        previousFragment.onBecomeFullyVisible();
        currentActionBar = previousFragment.actionBar;
        if (!previousFragment.hasOwnBackground && fragmentView.getBackground() == null) {
            ThemeBind.backgroundColor(fragmentView, Theme.key_windowBackgroundWhite);
        }
    }

    public void showLastFragment() {
        if (fragmentsStack.isEmpty()) {
            return;
        }
        bringToFront(fragmentsStack.size() - 1);
    }

    private void removeFragmentFromStackInternal(BaseFragment fragment, boolean allowFinishFragment) {
        if (!fragmentsStack.contains(fragment)) {
            return;
        }
        if (allowFinishFragment && fragmentsStack.get(fragmentsStack.size() - 1) == fragment) {
            fragment.finishFragment();
        } else {
            if (fragmentsStack.get(fragmentsStack.size() - 1) == fragment && fragmentsStack.size() > 1) {
                fragment.finishFragment(false);
            } else {
                fragment.onPause();
                fragment.onFragmentDestroy();
                fragment.setParentLayout(null);
                fragmentsStack.remove(fragment);
                onFragmentStackChanged("removeFragmentFromStackInternal " + allowFinishFragment);
            }
        }
    }

    @Override
    public void removeFragmentFromStack(BaseFragment fragment, boolean immediate) {
        if (animationInProgress || previewOpenAnimationInProgress) {
            cancelNavigationAnimationsForStackReset();
        }
        if (transitionAnimationInProgress && ((fragmentsStack.size() > 0 && fragmentsStack.get(fragmentsStack.size() - 1) == fragment) || (fragmentsStack.size() > 1 && fragmentsStack.get(fragmentsStack.size() - 2) == fragment))) {
            onAnimationEndCheck(true);
        }
        checkBlackScreen("removeFragmentFromStack " + immediate);
        if (useAlphaAnimations && fragmentsStack.size() == 1 && AndroidUtilities.isTablet()) {
            closeLastFragment(true);
        } else {
            if (delegate != null && fragmentsStack.size() == 1 && AndroidUtilities.isTablet()) {
                delegate.needCloseLastFragment(this);
            }
            removeFragmentFromStackInternal(fragment, fragment.allowFinishFragmentInsteadOfRemoveFromStack() && !immediate);
        }
        checkNeedRebuild();
    }

    public void removeAllFragments() {
        cancelNavigationAnimationsForStackReset();
        for (int a = 0; a < fragmentsStack.size(); a++) {
            removeFragmentFromStackInternal(fragmentsStack.get(a), false);
            a--;
        }
        if (backgroundView != null) {
            backgroundView.animate().alpha(0.0f).setDuration(180).withEndAction(() -> {
                backgroundView.setVisibility(View.GONE);
            }).start();
        }
        checkNeedRebuild();
    }

    @Keep
    public void setThemeAnimationValue(float value) {
        themeAnimationValue = value;
        applyAnimatedThemeKeys(value);
        for (int j = 0, N = themeAnimatorDescriptions.size(); j < N; j++) {
            ArrayList<ThemeDescription> descriptions = themeAnimatorDescriptions.get(j);
            int[] startColors = animateStartColors.get(j);
            int[] endColors = animateEndColors.get(j);
            int rE, gE, bE, aE, rS, gS, bS, aS, a, r, g, b;
            for (int i = 0, N2 = descriptions.size(); i < N2; i++) {
                rE = Color.red(endColors[i]);
                gE = Color.green(endColors[i]);
                bE = Color.blue(endColors[i]);
                aE = Color.alpha(endColors[i]);

                rS = Color.red(startColors[i]);
                gS = Color.green(startColors[i]);
                bS = Color.blue(startColors[i]);
                aS = Color.alpha(startColors[i]);

                a = Math.min(255, (int) (aS + (aE - aS) * value));
                r = Math.min(255, (int) (rS + (rE - rS) * value));
                g = Math.min(255, (int) (gS + (gE - gS) * value));
                b = Math.min(255, (int) (bS + (bE - bS) * value));
                int color = Color.argb(a, r, g, b);
                ThemeDescription description = descriptions.get(i);
                description.setAnimatedColor(color);
                description.setColor(color, false, false);
            }
        }
        for (int j = 0, N = themeAnimatorDelegate.size(); j < N; j++) {
            ThemeDescription.ThemeDescriptionDelegate delegate = themeAnimatorDelegate.get(j);
            if (delegate != null) {
                delegate.didSetColor();
                delegate.onAnimationProgress(value);
            }
        }
        if (presentingFragmentDescriptions != null) {
            for (int i = 0, N = presentingFragmentDescriptions.size(); i < N; i++) {
                ThemeDescription description = presentingFragmentDescriptions.get(i);
                int key = description.getCurrentKey();
                description.setColor(Theme.getColor(key, description.resourcesProvider), false, false);
            }
        }
        if (animationProgressListener != null) {
            animationProgressListener.setProgress(value);
        }
        if (delegate != null) {
            delegate.onThemeProgress(value);
        }
        ThemeBind.updateAllForFrame(value, this);
        notifyFragmentsThemeColorsChanged();
    }

    public void notifyFragmentsThemeColorsChanged() {
        for (int i = 0; i < fragmentsStack.size(); ++i) {
            if (fragmentsStack.get(i).getFragmentView() == null) {
                continue;
            }
            try {
                fragmentsStack.get(i).onThemeColorsChanged();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    @Keep
    @Override
    public float getThemeAnimationValue() {
        return themeAnimationValue;
    }

    private static class ThemeAnimationState {
        final ArrayList<ArrayList<ThemeDescription>> descriptions = new ArrayList<>();
        final ArrayList<int[]> colors = new ArrayList<>();
        final ArrayList<ThemeDescription.ThemeDescriptionDelegate> delegates = new ArrayList<>();

        void add(ArrayList<ThemeDescription> values) {
            if (values == null) {
                return;
            }
            descriptions.add(values);
            int[] start = new int[values.size()];
            colors.add(start);
            for (int i = 0; i < values.size(); i++) {
                ThemeDescription description = values.get(i);
                start[i] = description.getSetColor();
                ThemeDescription.ThemeDescriptionDelegate delegate = description.setDelegateDisabled();
                if (delegate != null && !delegates.contains(delegate)) {
                    delegates.add(delegate);
                }
            }
        }

        void holdColors() {
            for (int i = 0; i < descriptions.size(); i++) {
                ArrayList<ThemeDescription> values = descriptions.get(i);
                int[] start = colors.get(i);
                for (int j = 0; j < values.size(); j++) {
                    values.get(j).setAnimatedColor(start[j]);
                }
            }
        }
    }

    private void addEndDescriptions(ArrayList<ThemeDescription> descriptions) {
        if (descriptions == null) {
            return;
        }
        int[] endColors = new int[descriptions.size()];
        animateEndColors.add(endColors);
        for (int a = 0, N = descriptions.size(); a < N; a++) {
            endColors[a] = descriptions.get(a).getSetColor();
        }
    }

    @Override
    public void animateThemedValues(ThemeAnimationSettings settings, Runnable onDone) {
        animateThemedValues(settings, onDone, onDone);
    }

    public void animateThemedValues(ThemeAnimationSettings settings, Runnable onDone, Runnable onCancelled) {
        if (transitionAnimationInProgress || startedTracking) {
            animateThemeAfterAnimation = true;
            animateSetThemeAfterAnimation = settings.theme;
            animateSetThemeNightAfterAnimation = settings.nightTheme;
            animateSetThemeAccentIdAfterAnimation = settings.accentId;
            // Preserve the caller's complete apply decision when a theme animation is
            // deferred by a fragment transition. ChatActivity deliberately sets
            // applyTheme=false for per-chat colors; keeping only applyTrulyTheme made
            // the deferred pass apply the default day/night theme globally.
            animateSetThemeAfterAnimationApply = settings.applyTheme && settings.applyTrulyTheme;
            if (onCancelled != null) {
                onCancelled.run();
            }
            return;
        }
        final int generation = ++themeAnimationGeneration;
        final int fragmentCount = settings.onlyTopFragment ? 1 : fragmentsStack.size();
        final int[] displayedThemeKeys = snapshotThemeKeysStart(settings.resourcesProvider);
        final ThemeAnimationState startState = new ThemeAnimationState();
        for (int i = 0; i < Math.min(fragmentCount, 2); i++) {
            BaseFragment fragment;
            if (i == 0) {
                fragment = getLastFragment();
            } else {
                if (!inPreviewMode && !transitionAnimationPreviewMode || fragmentsStack.size() <= 1) {
                    continue;
                }
                fragment = fragmentsStack.get(fragmentsStack.size() - 2);
            }
            if (fragment != null) {
                if (settings.resourcesProvider != null) {
                    if (messageDrawableOutStart == null) {
                        messageDrawableOutStart = new MessageDrawable(MessageDrawable.TYPE_TEXT, true, false, startColorsProvider);
                        messageDrawableOutStart.isCrossfadeBackground = true;
                        messageDrawableOutMediaStart = new MessageDrawable(MessageDrawable.TYPE_MEDIA, true, false, startColorsProvider);
                        messageDrawableOutMediaStart.isCrossfadeBackground = true;
                    }
                    startColorsProvider.saveColors(settings.resourcesProvider);
                }
                ArrayList<ThemeDescription> descriptions = fragment.getThemeDescriptions();
                startState.add(descriptions);
                if (fragment.visibleDialog instanceof BottomSheet) {
                    BottomSheet sheet = (BottomSheet) fragment.visibleDialog;
                    startState.add(sheet.getThemeDescriptions());
                } else if (fragment.visibleDialog instanceof AlertDialog) {
                    AlertDialog dialog = (AlertDialog) fragment.visibleDialog;
                    startState.add(dialog.getThemeDescriptions());
                } else if (fragment.visibleDialog instanceof AttachSheetDialog sheet) {
                    startState.add(sheet.getThemeDescriptions());
                }
            }
        }
        if (themeAnimatorSet != null) {
            themeAnimatorSet.cancel();
        }
        if (generation != themeAnimationGeneration) {
            return;
        }
        themeKeysStart = displayedThemeKeys;
        final boolean holdPalette = settings.applyTheme && settings.applyTrulyTheme && fragmentCount > 0;
        if (holdPalette) {
            Theme.setAnimatingColor(true);
            if (displayedThemeKeys != null) {
                for (int key = 0; key < displayedThemeKeys.length; key++) {
                    Theme.setAnimatedColor(key, displayedThemeKeys[key]);
                }
            }
            startState.holdColors();
        }
        Runnable cancelled = () -> {
            if (generation == themeAnimationGeneration && holdPalette) {
                Theme.setAnimatingColor(false);
                for (ArrayList<ThemeDescription> descriptions : startState.descriptions) {
                    for (ThemeDescription description : descriptions) {
                        description.setColor(description.getSetColor(), false, false);
                    }
                }
                for (ThemeDescription.ThemeDescriptionDelegate listener : startState.delegates) {
                    listener.didSetColor();
                }
                clearAnimatedThemeKeys();
                ThemeBind.updateAllForFrame(1f, this);
                notifyFragmentsThemeColorsChanged();
            }
            if (onCancelled != null) {
                onCancelled.run();
            }
        };
        Runnable next = () -> {
            if (generation != themeAnimationGeneration) {
                cancelled.run();
                return;
            }
            if (holdPalette) {
                Theme.setAnimatingColor(false);
            }
            themeAnimatorDescriptions.clear();
            themeAnimatorDescriptions.addAll(startState.descriptions);
            animateStartColors.clear();
            animateStartColors.addAll(startState.colors);
            animateEndColors.clear();
            themeAnimatorDelegate.clear();
            themeAnimatorDelegate.addAll(startState.delegates);
            if (fragmentCount > 0) {
                if (settings.afterStartDescriptionsAddedRunnable != null) {
                    settings.afterStartDescriptionsAddedRunnable.run();
                }
                if (generation != themeAnimationGeneration) {
                    return;
                }
                snapshotThemeKeysEnd(settings.resourcesProvider);
                for (ArrayList<ThemeDescription> descriptions : startState.descriptions) {
                    addEndDescriptions(descriptions);
                }
                if (!settings.onlyTopFragment) {
                    int count = fragmentsStack.size() - (inPreviewMode || transitionAnimationPreviewMode ? 2 : 1);
                    for (int a = 0; a < count; a++) {
                        BaseFragment fragment = fragmentsStack.get(a);
                        fragment.clearViews();
                        fragment.setParentLayout(this);
                    }
                }

                if (settings.instant) {
                    setThemeAnimationValue(1.0f);
                    themeAnimatorDescriptions.clear();
                    animateStartColors.clear();
                    animateEndColors.clear();
                    themeAnimatorDelegate.clear();
                    clearAnimatedThemeKeys();
                    presentingFragmentDescriptions = null;
                    animationProgressListener = null;

                    if (settings.afterAnimationRunnable != null) {
                        settings.afterAnimationRunnable.run();
                    }
                    if (onDone != null) {
                        onDone.run();
                    }
                    return;
                }
                Theme.setAnimatingColor(true);
                setThemeAnimationValue(0f);
                if (settings.beforeAnimationRunnable != null) {
                    settings.beforeAnimationRunnable.run();
                }
                animationProgressListener = settings.animationProgress;
                if (animationProgressListener != null) {
                    animationProgressListener.setProgress(0);
                }
                final AnimationNotificationsLocker notificationsLocker = new AnimationNotificationsLocker();
                notificationsLocker.lock();
                themeAnimatorSet = new AnimatorSet();
                themeAnimatorSet.addListener(new AnimatorListenerAdapter() {
                    private void updateDetachedThemeViews() {
                        for (int i = 0, count = themeAnimatorDescriptions.size(); i < count; i++) {
                            ArrayList<ThemeDescription> descriptions = themeAnimatorDescriptions.get(i);
                            for (int j = 0, size = descriptions.size(); j < size; j++) {
                                descriptions.get(j).updateCachedRecyclerViewsAfterAnimation();
                            }
                        }
                    }

                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (animation.equals(themeAnimatorSet)) {
                            Theme.setAnimatingColor(false);
                            if (settings.applyTheme && settings.applyTrulyTheme) {
                                org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory.invalidateGlassSettings();
                            }
                            updateDetachedThemeViews();
                            themeAnimatorDescriptions.clear();
                            animateStartColors.clear();
                            animateEndColors.clear();
                            themeAnimatorDelegate.clear();
                            clearAnimatedThemeKeys();
                            presentingFragmentDescriptions = null;
                            animationProgressListener = null;

                            ThemeBind.updateAllForFrame(1f, ActionBarLayout.this);
                            notifyFragmentsThemeColorsChanged();

                            themeAnimatorSet = null;
                            if (settings.afterAnimationRunnable != null) {
                                settings.afterAnimationRunnable.run();
                            }
                        }
                        notificationsLocker.unlock();
                    }

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        if (animation.equals(themeAnimatorSet)) {
                            Theme.setAnimatingColor(false);
                            if (settings.applyTheme && settings.applyTrulyTheme) {
                                org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory.invalidateGlassSettings();
                            }
                            updateDetachedThemeViews();
                            themeAnimatorDescriptions.clear();
                            animateStartColors.clear();
                            animateEndColors.clear();
                            themeAnimatorDelegate.clear();
                            clearAnimatedThemeKeys();
                            presentingFragmentDescriptions = null;
                            animationProgressListener = null;

                            themeAnimatorSet = null;
                            if (settings.afterAnimationRunnable != null) {
                                settings.afterAnimationRunnable.run();
                            }
                        }
                    }
                });
                themeAnimatorSet.playTogether(ObjectAnimator.ofFloat(this, "themeAnimationValue", 0.0f, 1.0f));
                themeAnimatorSet.setDuration(settings.duration);
                themeAnimatorSet.start();
            }
            if (onDone != null) {
                onDone.run();
            }
        };
        if (fragmentCount >= 1 && settings.applyTheme && settings.applyTrulyTheme) {
            if (settings.accentId != -1 && settings.theme != null) {
                settings.theme.setCurrentAccentId(settings.accentId);
                Theme.saveThemeAccents(settings.theme, true, false, true, false);
            }
            // Theme files and dynamic Monet palettes require file parsing and may
            // verify/copy bundled assets. Keep that work off the render thread for
            // every switch, not only for callers which happened to pass a callback.
            Theme.applyThemeInBackground(settings.theme, settings.nightTheme, next, cancelled, () -> {
                if (generation == themeAnimationGeneration && holdPalette) {
                    Theme.setAnimatingColor(false);
                }
            });
        } else {
            next.run();
        }
    }

    @Override
    public void rebuildLogout() {
        cancelNavigationAnimationsForStackReset();
        containerView.removeAllViews();
        containerViewBack.removeAllViews();
        currentActionBar = null;
        newFragment = null;
        oldFragment = null;
    }

    @Override
    public void rebuildAllFragmentViews(boolean last, boolean showLastAfter) {
        if (isFragmentRebuildUnsafe()) {
            rebuildAfterAnimation = true;
            rebuildLastAfterAnimation = last;
            this.showLastAfterAnimation = showLastAfter;
            return;
        }
        rebuildAllFragmentViewsNow(last, showLastAfter);
    }

    /**
     * Coalesced rebuild used by icon-pack changes. Only the newest generation
     * survives, and it is never allowed to clear fragment views while an
     * interactive back gesture or its settle animation owns the containers.
     */
    public void rebuildAllFragmentViewsForIconPack(long generation) {
        if (generation <= appliedIconPackRebuildGeneration
                || generation < pendingIconPackRebuildGeneration) {
            return;
        }
        pendingIconPackRebuildGeneration = generation;
        checkNeedRebuild();
    }

    private boolean isFragmentRebuildUnsafe() {
        return transitionAnimationInProgress || maybeStartTracking || startedTracking || animationInProgress
                || predictiveBackInProgress;
    }

    @Override
    public boolean canRebuildFragmentViewsNow() {
        return !isFragmentRebuildUnsafe();
    }

    private void rebuildAllFragmentViewsNow(boolean last, boolean showLastAfter) {
        rebuildAllFragmentViewsNow(last, showLastAfter, false);
    }

    private boolean isAttachedIconRefreshTop(BaseFragment fragment) {
        if (fragment == null || fragment != getLastFragment() || fragment.getFragmentView() == null
                || fragment.getFragmentView().getParent() != containerView
                || fragment.getActionBar() != currentActionBar) {
            return false;
        }
        ActionBar bar = fragment.getActionBar();
        return bar == null || !bar.shouldAddToContainer() || bar.getParent() == containerView;
    }

    private void rebuildAllFragmentViewsNow(boolean last, boolean showLastAfter, boolean iconPackOnly) {
        int size = fragmentsStack.size();
        if (!last) {
            size--;
        }
        if (inPreviewMode) {
            size--;
        }
        BaseFragment retainedTop = null;
        for (int a = 0; a < size; a++) {
            BaseFragment fragment = fragmentsStack.get(a);
            boolean top = fragment == getLastFragment();
            if (iconPackOnly && fragment.getFragmentView() != null
                    && (!top || isAttachedIconRefreshTop(fragment))
                    && fragment.onIconPackResourcesChanged()) {
                if (top) retainedTop = fragment;
                continue;
            }
            fragment.clearViews();
            fragment.setParentLayout(this);
        }
        if (delegate != null) {
            delegate.onRebuildAllFragments(this, last);
        }
        if (showLastAfter) {
            if (retainedTop == null || !isAttachedIconRefreshTop(retainedTop)) {
                if (retainedTop != null && retainedTop == getLastFragment()) {
                    retainedTop.clearViews();
                    retainedTop.setParentLayout(this);
                }
                showLastFragment();
            }
        }
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU && !checkTransitionAnimation() && !startedTracking && currentActionBar != null) {
            currentActionBar.onMenuButtonPressed();
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onActionModeStarted(Object mode) {
        if (currentActionBar != null) {
            currentActionBar.setVisibility(GONE);
        }
        inActionMode = true;
    }

    @Override
    public void onActionModeFinished(Object mode) {
        if (currentActionBar != null) {
            currentActionBar.setVisibility(VISIBLE);
        }
        inActionMode = false;
    }

    private void checkNeedRebuild() {
        if (isFragmentRebuildUnsafe()) {
            return;
        }
        if (pendingIconPackRebuildGeneration > appliedIconPackRebuildGeneration) {
            final boolean iconPackOnly = !rebuildAfterAnimation;
            appliedIconPackRebuildGeneration = pendingIconPackRebuildGeneration;
            pendingIconPackRebuildGeneration = Long.MIN_VALUE;
            // A full icon rebuild subsumes any older generic rebuild request.
            rebuildAfterAnimation = false;
            rebuildAllFragmentViewsNow(true, true, iconPackOnly);
        } else if (rebuildAfterAnimation) {
            final boolean last = rebuildLastAfterAnimation;
            final boolean showLastAfter = showLastAfterAnimation;
            // Clear before executing: a reentrant deferral must remain queued.
            rebuildAfterAnimation = false;
            rebuildAllFragmentViews(last, showLastAfter);
        } else if (animateThemeAfterAnimation) {
            ThemeAnimationSettings settings = new ThemeAnimationSettings(animateSetThemeAfterAnimation, animateSetThemeAccentIdAfterAnimation, animateSetThemeNightAfterAnimation, true);
            if (!animateSetThemeAfterAnimationApply) {
                settings.applyTheme = settings.applyTrulyTheme = animateSetThemeAfterAnimationApply;
            }
            animateThemedValues(settings, null);
            animateSetThemeAfterAnimation = null;
            animateThemeAfterAnimation = false;
        }
    }

    @Override
    public void startActivityForResult(final Intent intent, final int requestCode) {
        if (parentActivity == null) {
            return;
        }
        if (transitionAnimationInProgress) {

            onAnimationEndCheck(true);
            containerView.invalidate();
        }
        if (intent != null) {
            parentActivity.startActivityForResult(intent, requestCode);
        }
    }

    @Override
    public MessageDrawable getMessageDrawableOutStart() {
        return messageDrawableOutStart;
    }

    @Override
    public MessageDrawable getMessageDrawableOutMediaStart() {
        return messageDrawableOutMediaStart;
    }

    @Override
    public List<BackButtonMenu.PulledDialog> getPulledDialogs() {
        return pulledDialogs;
    }

    @Override
    public void setPulledDialogs(List<BackButtonMenu.PulledDialog> pulledDialogs) {
        this.pulledDialogs = pulledDialogs;
    }

    @Override
    public void setUseAlphaAnimations(boolean value) {
        useAlphaAnimations = value;
    }

    @Override
    public void setBackgroundView(View view) {
        backgroundView = view;
    }

    @Override
    public void setDrawerLayoutContainer(DrawerLayoutContainer layout) {
        drawerLayoutContainer = layout;
    }

    public DrawerLayoutContainer getDrawerLayoutContainer() {
        return drawerLayoutContainer;
    }

    public void setRemoveActionBarExtraHeight(boolean value) {
        removeActionBarExtraHeight = value;
    }

    @Override
    public void setTitleOverlayText(String title, int titleId, Runnable action) {
        titleOverlayText = title;
        titleOverlayTextId = titleId;
        overlayAction = action;
        for (int a = 0; a < fragmentsStack.size(); a++) {
            BaseFragment fragment = fragmentsStack.get(a);
            fragment.setTitleOverlayText(titleOverlayText, titleOverlayTextId, action);
        }
    }

    @Override
    public boolean extendActionMode(Menu menu) {
        return !fragmentsStack.isEmpty() && fragmentsStack.get(fragmentsStack.size() - 1).extendActionMode(menu);
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    public void setFragmentPanTranslationOffset(int offset) {
        if (containerView != null) {
            containerView.setFragmentPanTranslationOffset(offset);
        }
    }

    @Override
    public FrameLayout getOverlayContainerView() {
        return this;
    }

    @Override
    public List<FloatingDebugController.DebugItem> onGetDebugItems() {
        BaseFragment fragment = getLastFragment();
        if (fragment != null) {
            List<FloatingDebugController.DebugItem> items = new ArrayList<>();
            if (fragment instanceof FloatingDebugProvider) {
                items.addAll(((FloatingDebugProvider) fragment).onGetDebugItems());
            }
            observeDebugItemsFromView(items, fragment.getFragmentView());
            return items;
        }
        return Collections.emptyList();
    }

    private void observeDebugItemsFromView(List<FloatingDebugController.DebugItem> items, View v) {
        if (v instanceof FloatingDebugProvider) {
            items.addAll(((FloatingDebugProvider) v).onGetDebugItems());
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                observeDebugItemsFromView(items, vg.getChildAt(i));
            }
        }
    }

    public static View findScrollingChild(ViewGroup parent, float x, float y) {
        int n = parent.getChildCount();
        for (int i = 0; i < n; i++) {
            View child = parent.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) {
                continue;
            }
            child.getHitRect(AndroidUtilities.rectTmp2);
            if (AndroidUtilities.rectTmp2.contains((int) x, (int) y)) {
                if (child.canScrollHorizontally(-1)) {
                    return child;
                } else if (child instanceof ViewGroup) {
                    View v = findScrollingChild((ViewGroup) child, x - AndroidUtilities.rectTmp2.left, y - AndroidUtilities.rectTmp2.top);
                    if (v != null) {
                        return v;
                    }
                }
            }
        }
        return null;
    }

    ArrayList<String> lastActions = new ArrayList<>();
    Runnable debugBlackScreenRunnable = () -> {
        if (attached && getLastFragment() != null && containerView.getChildCount() == 0) {
            if (BuildVars.DEBUG_VERSION) {
                FileLog.e(new RuntimeException(TextUtils.join(", ", lastActions)));
            }
            rebuildAllFragmentViews(true, true);
        }
    };

    public void checkBlackScreen(String action) {
//        if (!BuildVars.DEBUG_VERSION) {
//            return;
//        }
        if (BuildVars.DEBUG_VERSION) {
            lastActions.add(0, action + " " + fragmentsStack.size());
            if (lastActions.size() > 20) {
                ArrayList<String> actions = new ArrayList<>();
                for (int i = 0; i < 10; i++) {
                    actions.add(lastActions.get(i));
                }
                lastActions = actions;
            }
        }
        AndroidUtilities.cancelRunOnUIThread(debugBlackScreenRunnable);
        AndroidUtilities.runOnUIThread(debugBlackScreenRunnable, 500);
    }
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        invalidateDeferredProfileNavigation();
        attached = false;
    }

    private boolean isKeyboardVisibleForNavigation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && lastWindowInsetsCompat != null) {
            return lastWindowInsetsCompat.isVisible(WindowInsetsCompat.Type.ime())
                    && lastWindowInsetsCompat.getInsets(WindowInsetsCompat.Type.ime()).bottom > systemAndDisplayInsets.bottom;
        }
        return measureKeyboardHeight() > dp(20);
    }

    public int measureKeyboardHeight() {
        View rootView = getRootView();
        getWindowVisibleDisplayFrame(rect);
        if (rect.bottom == 0 && rect.top == 0) {
            return 0;
        }
        int usableViewHeight = rootView.getHeight() - (rect.top != 0 ? AndroidUtilities.statusBarHeight : 0) - AndroidUtilities.getViewInset(rootView);
        return Math.max(0, usableViewHeight - (rect.bottom - rect.top));
    }

    private boolean tabsEvents;
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        final boolean tabs = ev.getY() > getHeight() - getBottomTabsHeight(true) - systemAndDisplayInsets.bottom;

        BaseFragment.AttachedSheet lastSheet = null;
        if (lastSheet == null && sheetFragment != null && sheetFragment.getLastSheet() != null) {
            lastSheet = sheetFragment.getLastSheet();
            if (!lastSheet.attachedToParent() || lastSheet.getWindowView() == null) lastSheet = null;
        }
        if (lastSheet == null && getLastFragment() != null && getLastFragment().getLastSheet() != null) {
            lastSheet = getLastFragment().getLastSheet();
            if (!lastSheet.attachedToParent() || lastSheet.getWindowView() == null) lastSheet = null;
        }
        if (lastSheet != null) {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                tabsEvents = tabs;
            }
            if (!tabsEvents) {
                if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                    tabsEvents = false;
                }
                return lastSheet.getWindowView().dispatchTouchEvent(ev);
            }
        }
        if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
            tabsEvents = false;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public void setWindow(Window window) {
        this.window = window;
    }

    @Override
    public Window getWindow() {
        if (window != null) {
            return window;
        }
        if (getParentActivity() != null) {
            return getParentActivity().getWindow();
        }
        return null;
    }

    @Override
    public BottomSheetTabs getBottomSheetTabs() {
        return bottomSheetTabs;
    }

    private int currentNavigationBarColor;

    @Override
    public void setNavigationBarColor(int color) {
        if (currentNavigationBarColor != color) {
            currentNavigationBarColor = color;
            invalidate();
        }

        if (drawerLayoutContainer != null) {
            drawerLayoutContainer.setInternalNavigationBarColor(color);
        }
        if (bottomSheetTabs != null) {
            bottomSheetTabs.setNavigationBarColor(color, !(startedTracking || animationInProgress));
        }
    }

    public void relayout() {
        requestLayout();
        containerView.requestLayout();
        containerViewBack.requestLayout();
        sheetContainer.requestLayout();
    }

    @Override
    public int getBottomTabsHeight(boolean animated) {
        if (main && bottomSheetTabs != null)
            return bottomSheetTabs.getHeight(animated);
        return 0;
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        super.addView(child, index, params);
        if (lastWindowInsetsCompat != null) {
            dispatchApplyWindowInsetsInternal(child, lastWindowInsetsCompat);
        }
        // if (bottomSheetTabs != null && indexOfChild(bottomSheetTabs) < getChildCount() - 1) {
        //    bottomSheetTabs.bringToFront();
        // }
    }

    private @Nullable WindowInsetsCompat lastWindowInsetsCompat;
    private Insets systemAndDisplayInsets = Insets.NONE;
    private Insets systemAndDisplayAndImeInsets = Insets.NONE;

    private void dispatchApplyWindowInsetsInternal(View child, WindowInsetsCompat insets) {
        if (isLayersLayout) {
            if (child instanceof LayoutContainer && ((LayoutContainer) child).isSupportEdgeToEdge) {
                final int imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
                final View parent = getParent() instanceof View ? (View) getParent() : null;
                final int bottomGap = parent != null ? Math.max(0, parent.getHeight() - getBottom()) : 0;
                final int imeOverlap = Math.max(0, imeBottom - bottomGap);
                final WindowInsetsCompat layersInsets = new WindowInsetsCompat.Builder(WindowInsetsCompat.CONSUMED)
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imeOverlap))
                    .build();
                ViewCompat.dispatchApplyWindowInsets(child, layersInsets);
            } else {
                ViewCompat.dispatchApplyWindowInsets(child, WindowInsetsCompat.CONSUMED);
            }
            return;
        }

        final boolean isRightLayout = isRightLayout();
        final boolean isLeftLayout = !isLayersLayout() && !isRightLayout && getParent() instanceof RelativeLayout;

        final Insets systemInsets = systemAndDisplayInsets;
        final Insets systemWithImeInsets = systemAndDisplayAndImeInsets;

        if (child instanceof BottomSheetTabs) {
            AndroidUtilities.setViewLayoutMargins(child,
                isRightLayout ? 0 : systemInsets.left, 0,
                isLeftLayout ? 0 : systemInsets.right,
                systemInsets.bottom);
            return;
        }

        if (child instanceof LayoutContainer) {
            final MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            final LayoutContainer layoutContainer = (LayoutContainer) child;

            final int tabsHeight = getBottomTabsHeight(false);
            final int tabsInset = tabsHeight > 0 ? systemInsets.bottom + tabsHeight : 0;

            final boolean isFullSupportEdgeToEdge = layoutContainer.edgeToEdgeSupportMode == EdgeToEdgeSupportMode.FULL;

            final int paddingLeft = isFullSupportEdgeToEdge || isRightLayout ? 0 : systemWithImeInsets.left;
            final int paddingRight = isFullSupportEdgeToEdge || isLeftLayout ? 0 : systemWithImeInsets.right;
            final int paddingBottom;
            final int consumedLeft = !isFullSupportEdgeToEdge || isRightLayout ? systemWithImeInsets.left : 0;
            final int consumedRight = !isFullSupportEdgeToEdge || isLeftLayout ? systemWithImeInsets.right : 0;
            final int consumedBottom;

            if (layoutContainer.edgeToEdgeSupportMode == EdgeToEdgeSupportMode.NONE) {
                if (layoutContainer.topSheetDrawsBehindNavigationBar()) {
                    final int imeInset = systemWithImeInsets.bottom > systemInsets.bottom
                            ? systemWithImeInsets.bottom
                            : 0;
                    paddingBottom = Math.max(tabsInset, imeInset);
                } else {
                    paddingBottom = Math.max(tabsInset, systemWithImeInsets.bottom);
                }
                consumedBottom = paddingBottom;

                ViewCompat.dispatchApplyWindowInsets(child, WindowInsetsCompat.CONSUMED);
            } else {
                paddingBottom = tabsInset;
                consumedBottom = tabsInset;

                final WindowInsetsCompat consumed = insets.inset(consumedLeft, 0, consumedRight, consumedBottom);
                ViewCompat.dispatchApplyWindowInsets(child, consumed);
            }
            child.setPadding(paddingLeft, 0, paddingRight, paddingBottom);
        }
    }

    @NonNull
    private WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(insets, false);
        final Insets systemAndImeInsets = AndroidUtilities.getDefaultWindowInsets(insets, true);

        this.systemAndDisplayInsets = systemInsets;
        this.systemAndDisplayAndImeInsets = systemAndImeInsets;
        this.lastWindowInsetsCompat = insets;

        final boolean keyboardVisible = isKeyboardVisibleForNavigation();
        if (isKeyboardVisible != keyboardVisible) {
            isKeyboardVisible = keyboardVisible;
            requestLayout();
            invalidate();
        }

        for (int a = 0, N = getChildCount(); a < N; a++) {
            final View child = getChildAt(a);
            dispatchApplyWindowInsetsInternal(child, insets);
        }

        return WindowInsetsCompat.CONSUMED;
    }

    /** NimarkoGram spring transition runtime. */
    private float swipeProgress;
    private MenuDrawable menuDrawable;

    private SpringAnimation currentSpringAnimation;
    private DynamicAnimation.OnAnimationUpdateListener currentSpringUpdateListener;
    private DynamicAnimation.OnAnimationEndListener currentSpringEndListener;
    private AnimatorSet previewExpandAnimator;
    private View previewExpandView;
    private final boolean USE_SPRING_ANIMATION = app.nimarkogram.messenger.AppConfig.isSpringAnimationEnabled();
    private final boolean USE_MATERIAL_ANIMATION = app.nimarkogram.messenger.AppConfig.isMaterialAnimationEnabled();
    private static final boolean USE_ACTIONBAR_CROSSFADE = false;
    private final float SPRING_STIFFNESS = 700f;
    private final float SPRING_STIFFNESS_PREVIEW = 650f;
    private final float SPRING_STIFFNESS_PREVIEW_OUT = 800f;
    private final float SPRING_STIFFNESS_PREVIEW_EXPAND = 750f;
    private final float SPRING_MULTIPLIER = 1000f;

    private void setSpringPixelPrecision(SpringAnimation animation, float travelPixels) {

        animation.setMinimumVisibleChange(.5f * SPRING_MULTIPLIER / Math.max(1f, travelPixels));
    }

    private int getOpenDelay() {
        return shouldUseSpringAnimationForTransition() || shouldUseMaterialAnimationForTransition() ? 100 : 250;
    }

    private void invalidateActionBars() {
        BaseFragment foregroundFragment = getLastFragment();
        if (foregroundFragment != null && foregroundFragment.getActionBar() != null) {
            foregroundFragment.getActionBar().invalidate();
        }
        BaseFragment backgroundFragment = getBackgroundFragment();
        if (backgroundFragment != null && backgroundFragment.getActionBar() != null) {
            backgroundFragment.getActionBar().invalidate();
        }
    }

    @Override
    public boolean isActionBarInCrossfade() {
        if (!USE_ACTIONBAR_CROSSFADE || !shouldUseSpringAnimationForStack()) {
            return false;
        }
        boolean crossfadeNoFragments = SharedConfig.animationsEnabled() && !isInPreviewMode() && (isSwipeInProgress() || isTransitionAnimationInProgress()) && currentAnimation == null;
        BaseFragment foregroundFragment = getLastFragment();
        BaseFragment backgroundFragment = getBackgroundFragment();
        return crossfadeNoFragments &&
                foregroundFragment != null && foregroundFragment.isActionBarCrossfadeEnabled() &&
                backgroundFragment != null && backgroundFragment.isActionBarCrossfadeEnabled();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        super.draw(canvas);

        if (isActionBarInCrossfade()) {
            if (containerView == null || containerViewBack == null) {
                return;
            }

            BaseFragment foregroundFragment = getLastFragment();
            BaseFragment backgroundFragment = getBackgroundFragment();

            if (foregroundFragment == null || backgroundFragment == null) {
                return;
            }

            ActionBar fgActionBar = foregroundFragment.getActionBar();
            ActionBar bgActionBar = backgroundFragment.getActionBar();

            if (fgActionBar == null || bgActionBar == null) {
                return;
            }

            boolean useBackDrawable = false;
            boolean backDrawableReverse = false;
            Float backDrawableForcedProgress = null;
            INavigationLayout.BackButtonState bgBackButtonState = backgroundFragment.getBackButtonState();
            INavigationLayout.BackButtonState fgBackButtonState = foregroundFragment.getBackButtonState();
            boolean bgCanDrawMenu = bgBackButtonState == INavigationLayout.BackButtonState.MENU;
            boolean fgCanDrawMenu = fgBackButtonState == INavigationLayout.BackButtonState.MENU;
            boolean bgCanDrawBack = bgBackButtonState == INavigationLayout.BackButtonState.BACK;
            boolean fgCanDrawBack = fgBackButtonState == INavigationLayout.BackButtonState.BACK;

            if (!AndroidUtilities.isTablet()) {
                if (bgCanDrawMenu && fgCanDrawBack) {
                    useBackDrawable = true;
                } else if (bgCanDrawBack && fgCanDrawMenu) {
                    useBackDrawable = true;
                    backDrawableReverse = true;
                } else if (bgCanDrawBack && fgCanDrawBack) {
                    useBackDrawable = true;
                    backDrawableForcedProgress = 0f;
                } else if (bgCanDrawMenu && fgCanDrawMenu) {
                    useBackDrawable = true;
                    backDrawableForcedProgress = 1f;
                }
            }

            AndroidUtilities.rectTmp.set(getPaddingLeft(), getPaddingTop(), getWidth() - getPaddingLeft(), bgActionBar.getY() + getPaddingTop() + bgActionBar.getHeight());
            canvas.saveLayerAlpha(AndroidUtilities.rectTmp, (int) (swipeProgress * 0xFF), Canvas.ALL_SAVE_FLAG);
            canvas.translate(getPaddingLeft(), getPaddingTop());
            bgActionBar.onDrawCrossfadeBackground(canvas);
            canvas.restore();

            canvas.saveLayerAlpha(AndroidUtilities.rectTmp, (int) ((1 - swipeProgress) * 0xFF), Canvas.ALL_SAVE_FLAG);
            canvas.translate(getPaddingLeft(), getPaddingTop());
            fgActionBar.onDrawCrossfadeBackground(canvas);
            canvas.restore();

            if (useBackDrawable) {
                if (menuDrawable == null) {
                    menuDrawable = new MenuDrawable();
                }
                AndroidUtilities.rectTmp.set(0, 0, getWidth(), bgActionBar.getY() + bgActionBar.getHeight());
                float progress = backDrawableForcedProgress != null ? backDrawableForcedProgress : swipeProgress;
                float bgAlpha = 1f - (bgActionBar.getY() / -(bgActionBar.getHeight() - AndroidUtilities.statusBarHeight));
                float fgAlpha = 1f - (fgActionBar.getY() / -(fgActionBar.getHeight() - AndroidUtilities.statusBarHeight));
                canvas.saveLayerAlpha(AndroidUtilities.rectTmp, (int) (AndroidUtilities.lerp(bgAlpha, fgAlpha, 1f - swipeProgress) * 0xFF), Canvas.ALL_SAVE_FLAG);
                canvas.translate(AndroidUtilities.dp(16 - 0.5f), AndroidUtilities.dp(16) + (fgActionBar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0));
                int color = ColorUtils.blendARGB(bgActionBar.getItemsColor(), fgActionBar.getItemsColor(), backDrawableReverse ? swipeProgress : 1f - swipeProgress);
                menuDrawable.setIconColor(color);
                menuDrawable.setRotation(backDrawableReverse ? progress : 1f - progress, false);
                menuDrawable.draw(canvas);
                canvas.restore();
            }

            AndroidUtilities.rectTmp.set(getPaddingLeft(), !AndroidUtilities.isTablet() ? AndroidUtilities.statusBarHeight : getPaddingTop(), getWidth() - getPaddingLeft(),  bgActionBar.getY() + getPaddingTop() + bgActionBar.getHeight() - containerViewBack.fragmentPanTranslationOffset);
            canvas.saveLayerAlpha(AndroidUtilities.rectTmp, (int) (swipeProgress * 0xFF), Canvas.ALL_SAVE_FLAG);
            canvas.translate(getPaddingLeft(), bgActionBar.getY() + getPaddingTop() - containerViewBack.fragmentPanTranslationOffset);
            bgActionBar.onDrawCrossfadeContent(canvas, false, useBackDrawable, swipeProgress);
            canvas.restore();

            AndroidUtilities.rectTmp.set(getPaddingLeft(), !AndroidUtilities.isTablet() ? AndroidUtilities.statusBarHeight : getPaddingTop(), getWidth() - getPaddingLeft(),  fgActionBar.getY() + getPaddingTop() + fgActionBar.getHeight() - containerView.fragmentPanTranslationOffset);
            canvas.saveLayerAlpha(AndroidUtilities.rectTmp, (int) ((1 - swipeProgress) * 0xFF), Canvas.ALL_SAVE_FLAG);
            canvas.translate(getPaddingLeft(), fgActionBar.getY() + getPaddingTop() - containerView.fragmentPanTranslationOffset);
            fgActionBar.onDrawCrossfadeContent(canvas, true, useBackDrawable, swipeProgress);
            canvas.restore();
        }
    }

    // and dim scrim must be pushed below the action bar so they don't paint over the
    // crossfading bar itself. Returns 0 outside crossfade so non-crossfade paths are unaffected.
    private int getTop(int widthOffset, float width) {
        int top = 0;
        if (isActionBarInCrossfade()) {
            BaseFragment backgroundFragment = getBackgroundFragment();
            BaseFragment foregroundFragment = getLastFragment();
            ActionBar bgActionBar = backgroundFragment != null ? backgroundFragment.getActionBar() : null;
            ActionBar fgActionBar = foregroundFragment != null ? foregroundFragment.getActionBar() : null;
            if (bgActionBar != null && fgActionBar != null) {
                top += getPaddingTop();
                top += AndroidUtilities.lerp(bgActionBar.getHeight(), fgActionBar.getHeight(), 1f - widthOffset / width);
            }
        }
        return top;
    }
    /** NimarkoGram finish */
}
