/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Stories;

import app.nimarkogram.messenger.utils.AppMotionBlur;

import static android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.isContextSafe;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.LongSparseArray;
import android.util.SparseArray;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewpager.widget.ViewPager;

import androidx.media3.exoplayer.ExoPlayer;
import org.telegram.ui.AspectRatioFrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.BotWebViewVibrationEffect;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.FileStreamLoadOperation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.messenger.video.VideoPlayerHolderBase;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.AdjustPanLayoutHelper;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ArticleViewer;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgress;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Stories.recorder.LivePlayerView;

import java.util.ArrayList;

public class StoryViewer implements NotificationCenter.NotificationCenterDelegate, BaseFragment.AttachedSheet {

    public static boolean animationInProgress;

    public boolean USE_SURFACE_VIEW = SharedConfig.useSurfaceInStories;
    public boolean ATTACH_TO_FRAGMENT = true;
    public boolean ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE = false;
    public boolean foundViewToClose = false;

    public int allowScreenshotsCounter;
    public boolean allowScreenshots = true;
    public static ArrayList<StoryViewer> globalInstances = new ArrayList<>();

    BaseFragment fragment;
    public int currentAccount;
    WindowManager windowManager;
    WindowManager.LayoutParams windowLayoutParams;
    public SizeNotifierFrameLayout windowView;
    HwFrameLayout containerView;
    SelfStoryViewsView selfStoryViewsView;

    Paint inputBackgroundPaint;
    boolean keyboardVisible;
    private static TL_stories.StoryItem lastStoryItem;

    Theme.ResourcesProvider resourcesProvider = new DarkThemeResourceProvider();
    private boolean opening;
    ValueAnimator openCloseAnimator;
    private int transitionLayoutGeneration;
    private boolean openCloseNotificationsLocked;
    private boolean bannerOverlayPaused;
    ValueAnimator swipeToDissmissBackAnimator;
    ValueAnimator swipeToReplyBackAnimator;

    long lastDialogId;
    int lastPosition;

    float fromXCell;
    float fromYCell;
    StoriesListPlaceProvider.AvatarOverlaysView animateFromCell;
    float fromX;
    float fromY;

    float clipTop;
    float clipBottom;
    boolean hasTransitionClip;

    float fromWidth;
    float fromHeight;

    RectF avatarRectTmp = new RectF();
    float progressToOpen;
    float progressToDismiss;
    float swipeToDismissOffset;
    float swipeToDismissHorizontalOffset;
    float swipeToDismissHorizontalDirection;
    float swipeToReplyOffset;
    boolean swipeToReplyWaitingKeyboard;

    float fromDismissOffset;

    boolean allowSelfStoriesView;
    float swipeToReplyProgress;
    float progressToSelfStoryViewsViews;
    float selfStoriesViewsOffset;


    boolean allowIntercept;
    boolean verticalScrollDetected;
    boolean allowSwipeToDissmiss;
    GestureDetector gestureDetector;
    boolean inSwipeToDissmissMode;
    boolean inSeekingMode;
    boolean allowSwipeToReply;
    boolean isShowing;
    public StoriesViewPager storiesViewPager;
    float pointPosition[] = new float[2];

    private int realKeyboardHeight;
    private boolean isInTouchMode;
    private float hideEnterViewProgress;
    public final TransitionViewHolder transitionViewHolder = new TransitionViewHolder();
    public PlaceProvider placeProvider;
    Dialog currentDialog;
    BaseFragment.AttachedSheet currentSheet;
    private boolean allowTouchesByViewpager = false;
    boolean openedFromLightNavigationBar;
    ArrayList<Runnable> doOnAnimationReadyRunnables = new ArrayList<>();

    AspectRatioFrameLayout aspectRatioFrameLayout;
    VideoPlayerHolder playerHolder;
    LivePlayer livePlayer;
    int livePlayerGeneration;
    private int viewerGeneration;
    private WindowNotificationObserver windowNotificationObserver;
    private static final int[] WINDOW_NOTIFICATIONS = {
            NotificationCenter.storiesListUpdated, NotificationCenter.storiesUpdated,
            NotificationCenter.articleClosed, NotificationCenter.openArticle, NotificationCenter.storyDeleted
    };
    private TextureView textureView;
    private SurfaceView surfaceView;
    public LivePlayerView liveView;
    Uri lastUri;
    PeerStoriesView.VideoPlayerSharedScope currentPlayerScope;
    private boolean isClosed = true;
    private boolean isRecording;
    AnimationNotificationsLocker locker = new AnimationNotificationsLocker();
    private final AnimationNotificationsLocker swipeToViewsLocker = new AnimationNotificationsLocker();
    private boolean isWaiting;
    private boolean fullyVisible;
    private boolean isCaption;
    LaunchActivity parentActivity;
    ArrayList<VideoPlayerHolder> preparedPlayers = new ArrayList<>();

    boolean isSingleStory;
    StoriesController.StoriesList storiesList;
    public int dayStoryId;
    TL_stories.PeerStories overrideUserStories;
    boolean reversed;

    boolean singleStoryDeleted;
    TL_stories.StoryItem singleStory;
    private int messageId;
    private boolean animateAvatar;
    private int[] fromRadius;
    private static boolean runOpenAnimationAfterLayout;
    private boolean isPopupVisible;
    private boolean isBulletinVisible;
    public boolean isTranslating = false;

    public static float currentSpeed = 1f;

    public boolean isLongpressed;

    Runnable longPressRunnable;

    public boolean unreadStateChanged;
    private StoriesVolumeControl volumeControl;
    private static boolean checkSilentMode = true;
    private static boolean isInSilentMode;

    public LongSparseIntArray savedPositions = new LongSparseIntArray();
    private boolean isInPinchToZoom;
    private boolean flingCalled;
    private boolean invalidateOutRect;
    private boolean isHintVisible;
    private boolean isInTextSelectionMode;
    private boolean isOverlayVisible;
    Bitmap playerStubBitmap;
    public Paint playerStubPaint;
    private boolean isSwiping;
    private boolean isCaptionPartVisible;
    private Runnable delayedTapRunnable;
    private Runnable onCloseListener;
    private boolean isLikesReactions;
    private float lastStoryContainerHeight;

    private static final LongSparseArray<CharSequence> replyDrafts = new LongSparseArray<>();
    public boolean fromBottomSheet;
    private boolean paused;
    private long playerSavedPosition;
    private StoriesIntro storiesIntro;

    public static boolean isShowingImage(MessageObject messageObject) {
        if (lastStoryItem == null || messageObject.type != MessageObject.TYPE_STORY && !messageObject.isWebpage() || runOpenAnimationAfterLayout) {
            return false;
        }
        return lastStoryItem.messageId == messageObject.getId() && lastStoryItem.messageType != 3;
    }

    public static void closeGlobalInstances() {
        for (int i = 0; i < globalInstances.size(); i++) {
            globalInstances.get(i).close(false);
        }
        globalInstances.clear();
    }

    private void scheduleLongPress(View window) {
        final StoriesViewPager pager = storiesViewPager;
        if (window == null || window != windowView || pager == null || !isShowing || isClosed) {
            return;
        }
        cancelPendingStoryLongPress();
        final int generation = viewerGeneration;
        final Runnable callback = new Runnable() {
            @Override
            public void run() {
                if (longPressRunnable != this) {
                    return;
                }
                longPressRunnable = null;
                if (generation == viewerGeneration && window == windowView
                        && pager == storiesViewPager && isShowing && !isClosed) {
                    setLongPressed(true);
                }
            }
        };
        longPressRunnable = callback;
        AndroidUtilities.runOnUIThread(callback, 400);
    }

    private void cancelPendingStoryLongPress() {
        final Runnable callback = longPressRunnable;
        longPressRunnable = null;
        if (callback != null) {
            AndroidUtilities.cancelRunOnUIThread(callback);
        }
    }

    private void setLongPressed(boolean b) {
        if (isLongpressed != b) {
            final StoriesViewPager pager = storiesViewPager;
            if (b && (pager == null || windowView == null || !isShowing || isClosed)) {
                return;
            }
            isLongpressed = b;
            if (b && !isInPinchToZoom) {
                PeerStoriesView peerView = pager.getCurrentPeerView();
                if (peerView != null && peerView.currentStory != null && !peerView.currentStory.isLive() && peerView.currentStory.uploadingStory == null) {
                    if (!inSeekingMode && !inSwipeToDissmissMode && currentPlayerScope != null && currentPlayerScope.player != null) {
                        peerView.storyContainer.invalidate();
                        BotWebViewVibrationEffect.IMPACT_LIGHT.vibrate();
                    }
                    if (currentPlayerScope != null && currentPlayerScope.player != null && !inSeekingMode) {
                        currentPlayerScope.player.setSeeking(true);
                    }
                    inSeekingMode = true;
                }
            }
            updatePlayingMode();
            if (pager != null && pager == storiesViewPager) {
                PeerStoriesView peerStoriesView = pager.getCurrentPeerView();
                if (peerStoriesView != null) {
                    peerStoriesView.setLongpressed(isLongpressed);
                }
            }
        }
    }

    public StoryViewer(BaseFragment fragment) {
        inputBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.fragment = fragment;
    }

    public void setSpeed(float speed) {
        currentSpeed = speed;
        if (playerHolder != null) {
            playerHolder.setSpeed(speed);
        }
    }

    public void open(Context context, TL_stories.StoryItem storyItem, PlaceProvider placeProvider) {
        open(UserConfig.selectedAccount, context, storyItem, placeProvider);
    }
    public void open(int account, Context context, TL_stories.StoryItem storyItem, PlaceProvider placeProvider) {
        if (storyItem == null) {
            return;
        }
        currentAccount = account;
        if (storyItem.dialogId > 0 && MessagesController.getInstance(currentAccount).getUser(storyItem.dialogId) == null) {
            return;
        }
        if (storyItem.dialogId < 0 && MessagesController.getInstance(currentAccount).getChat(-storyItem.dialogId) == null) {
            return;
        }
        ArrayList<Long> peerIds = new ArrayList<>();
        peerIds.add(storyItem.dialogId);
        open(account, context, storyItem, peerIds, 0, null, null, placeProvider, false);
    }

    public void open(Context context, long dialogId, PlaceProvider placeProvider) {
        currentAccount = UserConfig.selectedAccount;
        int position = 0;
        ArrayList<Long> peerIds = new ArrayList<>();
        peerIds.add(dialogId);
        MessagesController.getInstance(currentAccount).getStoriesController().checkExpiredStories(dialogId);
        open(context, null, peerIds, position, null, null, placeProvider, false);
    }

    public void open(Context context, int startStoryId, StoriesController.StoriesList storiesList, PlaceProvider placeProvider) {
        currentAccount = UserConfig.selectedAccount;
        ArrayList<Long> peerIds = new ArrayList<>();
        peerIds.add(storiesList.dialogId);
        dayStoryId = startStoryId;
        open(context, null, peerIds, 0, storiesList, null, placeProvider, false);
    }

    public void open(Context context, TL_stories.PeerStories userStories, PlaceProvider placeProvider) {
        if (userStories == null || userStories.stories == null || userStories.stories.isEmpty()) {
            doOnAnimationReadyRunnables.clear();
            return;
        }
        currentAccount = UserConfig.selectedAccount;
        ArrayList<Long> peerIds = new ArrayList<>();
        peerIds.add(DialogObject.getPeerDialogId(userStories.peer));
        open(context, userStories.stories.get(0), peerIds, 0, null, userStories, placeProvider, false);
    }

    public void open(Context context, TL_stories.StoryItem storyItem, int startStoryId, StoriesController.StoriesList storiesList, boolean reversed, PlaceProvider placeProvider) {
        currentAccount = UserConfig.selectedAccount;
        ArrayList<Long> peerIds = new ArrayList<>();
        peerIds.add(storiesList.dialogId);
        dayStoryId = startStoryId;
        open(context, storyItem, peerIds, 0, storiesList, null, placeProvider, reversed);
    }

    @SuppressLint("WrongConstant")
    public void open(Context context, TL_stories.StoryItem storyItem, ArrayList<Long> peerIds, int position, StoriesController.StoriesList storiesList, TL_stories.PeerStories userStories, PlaceProvider placeProvider, boolean reversed) {
        open(UserConfig.selectedAccount, context, storyItem, peerIds, position, storiesList, userStories, placeProvider, reversed);
    }
    public void open(int account, Context context, TL_stories.StoryItem storyItem, ArrayList<Long> peerIds, int position, StoriesController.StoriesList storiesList, TL_stories.PeerStories userStories, PlaceProvider placeProvider, boolean reversed) {
        if (!isContextSafe(context)) {
            doOnAnimationReadyRunnables.clear();
            return;
        }
        if (isShowing) {
            doOnAnimationReadyRunnables.clear();
            return;
        }
        releaseLivePlayer();
        ++viewerGeneration;
        cancelOpenCloseAnimator();
        ++transitionLayoutGeneration;
        acquireBannerOverlay();
        setSpeed(1f);
        BaseFragment fragment = LaunchActivity.getLastFragment();
        ATTACH_TO_FRAGMENT = !AndroidUtilities.isTablet() && !fromBottomSheet
                && fragment != null && fragment.getLayoutContainer() != null
                && !fragment.isSupportEdgeToEdge();
        USE_SURFACE_VIEW = SharedConfig.useSurfaceInStories && ATTACH_TO_FRAGMENT;
        messageId = storyItem == null ? 0 : storyItem.messageId;
        isSingleStory = storyItem != null && storiesList == null && userStories == null;
        singleStoryDeleted = false;
        if (storyItem != null) {
            singleStory = storyItem;
            lastStoryItem = storyItem;
        }
        this.storiesList = storiesList;
        overrideUserStories = userStories;
        this.placeProvider = placeProvider;
        this.reversed = reversed;
        currentAccount = account;
        swipeToDismissOffset = 0;
        swipeToDismissHorizontalOffset = 0;
        if (storiesViewPager != null) {
            storiesViewPager.setHorizontalProgressToDismiss(0);
            storiesViewPager.currentState = ViewPager.SCROLL_STATE_IDLE;
        }
        swipeToReplyProgress = 0;
        swipeToReplyOffset = 0;
        allowSwipeToReply = false;
        progressToDismiss = 0;
        isShowing = true;
        isLongpressed = false;
        isTranslating = false;
        savedPositions.clear();
        cancelPendingStoryLongPress();
        windowLayoutParams = new WindowManager.LayoutParams();
        windowLayoutParams.height = WindowManager.LayoutParams.MATCH_PARENT;
        windowLayoutParams.format = PixelFormat.TRANSLUCENT;
        windowLayoutParams.width = WindowManager.LayoutParams.MATCH_PARENT;
        windowLayoutParams.gravity = Gravity.TOP | Gravity.LEFT;
        windowLayoutParams.type = WindowManager.LayoutParams.LAST_APPLICATION_WINDOW;

        windowLayoutParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;

        AndroidUtilities.applyEdgeToEdgeLayoutParams(windowLayoutParams);
        windowLayoutParams.flags =
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
            WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR |
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS |
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        isClosed = false;
        unreadStateChanged = false;

        if (windowView == null) {
            gestureDetector = new GestureDetector(new GestureDetector.OnGestureListener() {
                @Override
                public boolean onDown(@NonNull MotionEvent e) {
                    flingCalled = false;
                    if (findClickableView(windowView, e.getX(), e.getY(), false)) {
                        return false;
                    }
                    return true;
                }

                @Override
                public void onShowPress(@NonNull MotionEvent e) {

                }

                @Override
                public boolean onSingleTapUp(@NonNull MotionEvent e) {
                    if (selfStoriesViewsOffset != 0) {
                        return false;
                    }
                    if (allowIntercept) {
                        if (keyboardVisible || isCaption || isCaptionPartVisible || isHintVisible || isInTextSelectionMode) {
                            closeKeyboardOrEmoji();
                        } else {
                            final PeerStoriesView peerView = getCurrentPeerView();
                            if (peerView != null && peerView.currentStory.isLive()) {
                                return false;
                            }
                            switchByTap(e.getX() > containerView.getMeasuredWidth() * 0.33f);
                        }
                    }
                    return false;
                }

                @Override
                public boolean onScroll(@NonNull MotionEvent e1, @NonNull MotionEvent e2, float distanceX, float distanceY) {
                    if (inSwipeToDissmissMode) {
                        if (allowSwipeToReply) {
                            swipeToReplyOffset += distanceY;
                            int maxOffset = dp(200);
                            if (swipeToReplyOffset > maxOffset && !swipeToReplyWaitingKeyboard) {
                                swipeToReplyWaitingKeyboard = true;
                                showKeyboard();
                                try {
                                    windowView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                } catch (Exception ignored) {}
                            }
                            swipeToReplyProgress = Utilities.clamp(swipeToReplyOffset / maxOffset, 1f, 0);
                            if (storiesViewPager.getCurrentPeerView() != null) {
                                storiesViewPager.getCurrentPeerView().invalidate();
                            }
                            if (swipeToReplyOffset < 0) {
                                swipeToReplyOffset = 0;
                                allowSwipeToReply = false;
                            } else {
                                return true;
                            }
                        }
                        if (allowSelfStoriesView) {
                            if (selfStoriesViewsOffset > selfStoryViewsView.maxSelfStoriesViewsOffset && distanceY > 0) {
                                selfStoriesViewsOffset += distanceY * 0.05f;
                            } else {
                                selfStoriesViewsOffset += distanceY;
                            }
                            Bulletin.hideVisible(windowView);
                            if (storiesViewPager.getCurrentPeerView() != null) {
                                storiesViewPager.getCurrentPeerView().invalidate();
                            }
                            containerView.invalidate();
                            if (selfStoriesViewsOffset < 0) {
                                selfStoriesViewsOffset = 0;
                                allowSelfStoriesView = false;
                            } else {
                                return true;
                            }
                        }
                        float k = 0.6f;
                        if (progressToDismiss > 0.8f && ((-distanceY > 0 && swipeToDismissOffset > 0) || (-distanceY < 0 && swipeToDismissOffset < 0))) {
                            k = 0.3f;
                        }
                        swipeToDismissOffset -= distanceY * k;
                        Bulletin.hideVisible(windowView);
                        updateProgressToDismiss();
                        return true;
                    }
                    return false;
                }

                @Override
                public void onLongPress(@NonNull MotionEvent e) {

                }

                @Override
                public boolean onFling(@NonNull MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY) {
                    if (swipeToReplyOffset != 0 && storiesIntro == null) {
                        if (velocityY < -1000 && !swipeToReplyWaitingKeyboard) {
                            swipeToReplyWaitingKeyboard = true;
                            try {
                                windowView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                            } catch (Exception ignored) {}
                            showKeyboard();
                        }
                    }
                    if (selfStoriesViewsOffset != 0) {
                        if (velocityY < -1000) {
                            cancelSwipeToViews(true);
                        } else {
                            if (velocityY > 1000) {
                                cancelSwipeToViews(false);
                            } else {
                                cancelSwipeToViews(selfStoryViewsView.progressToOpen > 0.5f);
                            }
                        }
                    }
                    flingCalled = true;
                    return false;
                }
            });
            windowView = new SizeNotifierFrameLayout(context) {

                float startX, startY;
                float lastTouchX;

                final float[] radii = new float[8];
                final Path path = new Path();
                final RectF rect1 = new RectF();
                final RectF rect2 = new RectF();
                final RectF rect3 = new RectF();
                final RectF outFromRectAvatar = new RectF();
                final RectF outFromRectContainer = new RectF();

                @Override
                protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
                    if (child == aspectRatioFrameLayout) {
                        return false;
                    }
                    return super.drawChild(canvas, child, drawingTime);
                }


                @Override
                protected void dispatchDraw(Canvas canvas) {
                    if (this != windowView || storiesViewPager == null) {
                        return;
                    }
                    float blackoutAlpha = getBlackoutAlpha();
                    canvas.drawColor(ColorUtils.setAlphaComponent(Color.BLACK, (int) (255 * blackoutAlpha)));

                    if (ATTACH_TO_FRAGMENT) {
                        boolean localFullyVisible = progressToOpen * (1f - progressToDismiss) == 1f;
                        if (fullyVisible != localFullyVisible) {
                            fullyVisible = localFullyVisible;
                            if (fragment.getLayoutContainer() != null) {
                                fragment.getLayoutContainer().invalidate();
                            }
                        }
                    }

                    PeerStoriesView currentView = storiesViewPager.getCurrentPeerView();
                    PeerStoriesView.PeerHeaderView headerView = null;
                    if (currentView != null) {
                        headerView = currentView.headerView;
                        if (animateAvatar) {
                            headerView.backupImageView.getImageReceiver().setVisible(progressToOpen == 1f, true);
                        } else {
                            headerView.backupImageView.getImageReceiver().setVisible(true, false);
                        }

                        if (invalidateOutRect) {
                            invalidateOutRect = false;
                            View child = headerView.backupImageView;
                            float toX = 0, toY = 0;
                            while (child != this) {
                                if (child.getParent() == this) {
                                    toX += child.getLeft();
                                    toY += child.getTop();
                                } else if (child.getParent() != storiesViewPager) {
                                    toX += child.getX();
                                    toY += child.getY();
                                }
                                child = (View) child.getParent();
                            }
                            outFromRectAvatar.set(toX, toY, toX + headerView.backupImageView.getMeasuredWidth(), toY + headerView.backupImageView.getMeasuredHeight());
                            outFromRectContainer.set(0, currentView.getTop() + currentView.storyContainer.getTop(), containerView.getMeasuredWidth(), containerView.getMeasuredHeight());
                            containerView.getMatrix().mapRect(outFromRectAvatar);
                            containerView.getMatrix().mapRect(outFromRectContainer);
                        }
                    }

                    volumeControl.setAlpha(1f - progressToDismiss);

                    float dismissScaleProgress = 1f;
                    if (swipeToDismissHorizontalOffset == 0) {
                        dismissScaleProgress = 1f - Utilities.clamp(Math.abs(swipeToDismissOffset / getMeasuredHeight()), 1f, 0);
                    }
                    storiesViewPager.setHorizontalProgressToDismiss((swipeToDismissHorizontalOffset / (float) containerView.getMeasuredWidth()) * progressToOpen);
                    if ((fromX == 0 && fromY == 0) || progressToOpen == 1f) {
                        containerView.setAlpha(progressToOpen);
                        float scale = 0.75f + 0.1f * progressToOpen + 0.15f * dismissScaleProgress;
                        containerView.setScaleX(scale);
                        containerView.setScaleY(scale);
                        containerView.setTranslationY(swipeToDismissOffset);
                        containerView.setTranslationX(swipeToDismissHorizontalOffset);
                        super.dispatchDraw(canvas);
                    } else {
                        float progress2 = progressToOpen;
                        float progressToCircle = progressToOpen;
                        if (isClosed && animateAvatar) {
                            progress2 = progressToOpen;
                            progressToCircle = progressToOpen;
                            float startAlpha = 0.8f;
                            float endAlpha = startAlpha  + 0.1f;
                            float alpha = 1f - Utilities.clamp(((1f - progressToOpen) - startAlpha) / (endAlpha - startAlpha), 1f, 0f);
                            progressToCircle = Utilities.clamp(progressToCircle - 0.05f * (1f - alpha), 1f, 0);
                            containerView.setAlpha(alpha);
                        } else {
                            containerView.setAlpha(1f);
                        }
                        if (isClosed && transitionViewHolder != null && transitionViewHolder.storyImage != null) {
                            containerView.setAlpha(containerView.getAlpha() * (float) Math.pow(progress2, .2f));
                        } else if (isClosed) {
                        }
                        containerView.setTranslationX((fromX - containerView.getLeft() - containerView.getMeasuredWidth() / 2f) * (1f - progressToOpen) + swipeToDismissHorizontalOffset * progressToOpen);
                        containerView.setTranslationY((fromY - containerView.getTop() - containerView.getMeasuredHeight() / 2f) * (1f - progressToOpen) + swipeToDismissOffset * progressToOpen);
                        float s1 = 0.85f + 0.15f * dismissScaleProgress;
                        float scale = lerp(fromWidth / (float) containerView.getMeasuredWidth(), s1, progressToCircle);
                        containerView.setScaleX(scale);
                        containerView.setScaleY(scale);

                        path.rewind();
                        rect1.set(
                                fromX - fromWidth / 2f, fromY - fromHeight / 2f,
                                fromX + fromWidth / 2f, fromY + fromHeight / 2f
                        );
                        if (isClosed && animateAvatar) {
                            rect2.set(outFromRectContainer);
                        } else if (currentView != null) {
                            rect2.set(0, currentView.storyContainer.getTop() + fromDismissOffset, getMeasuredWidth(), getMeasuredHeight() + fromDismissOffset);
                        } else {
                            rect2.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                        }

                        if (isClosed && animateAvatar) {
                            rect1.inset(dp(12), dp(12));
                        }
                        float cx = lerp(rect1.centerX(), rect2.centerX(), progressToOpen);
                        float cy = lerp(rect1.centerY(), rect2.centerY(), progressToOpen);
                        float rectHeight = lerp(rect1.height(), rect2.height(), progressToCircle);
                        float rectWidth = lerp(rect1.width(), rect2.width(), progressToCircle);
                        if (isClosed && animateAvatar) {
                            rect1.inset(-dp(12), -dp(12));
                        }

                        AndroidUtilities.rectTmp.set(cx - rectWidth / 2f, cy - rectHeight / 2f, cx + rectWidth / 2f, cy + rectHeight / 2f);
                        if (animateAvatar) {
                            radii[0] = radii[1] = radii[2] = radii[3] =
                            radii[4] = radii[5] = radii[6] = radii[7] = lerp(fromWidth / 2f, 0, progressToCircle);
                        } else if (fromRadius != null) {
                            radii[0] = radii[1] = lerp(fromRadius[0], 0, progress2);
                            radii[2] = radii[3] = lerp(fromRadius[1], 0, progress2);
                            radii[4] = radii[5] = lerp(fromRadius[2], 0, progress2);
                            radii[6] = radii[7] = lerp(fromRadius[3], 0, progress2);
                        } else {
                            radii[0] = radii[1] = radii[2] = radii[3] =
                            radii[4] = radii[5] = radii[6] = radii[7] = 0;
                        }
                        path.addRoundRect(
                            AndroidUtilities.rectTmp,
                            radii,
                            Path.Direction.CCW
                        );
                        canvas.save();
                        if (hasTransitionClip) {
                            canvas.clipRect(
                                    0,
                                    lerp(0, clipTop, (float) Math.pow(1f - progressToOpen, .4f)),
                                    getMeasuredWidth(),
                                    lerp(getMeasuredHeight(), clipBottom, (1f - progressToOpen))
                            );
                        }

                        if (transitionViewHolder != null && transitionViewHolder.params != null && transitionViewHolder.params.drawnLive && animateAvatar) {
                            canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (0xFF * progress2), Canvas.ALL_SAVE_FLAG);
                        } else {
                            canvas.save();
                        }
                        canvas.clipPath(path);
                        super.dispatchDraw(canvas);
                        if (transitionViewHolder != null && transitionViewHolder.storyImage != null) {
                            PeerStoriesView page = storiesViewPager.getCurrentPeerView();
                            if (page != null && page.storyContainer != null) {
                                boolean wasVisible = transitionViewHolder.storyImage.getVisible();
                                rect2.set(
                                        swipeToDismissHorizontalOffset + containerView.getLeft() + page.getX() + page.storyContainer.getX(),
                                        swipeToDismissOffset + containerView.getTop() + page.getY() + page.storyContainer.getY(),
                                        swipeToDismissHorizontalOffset + containerView.getRight() - (containerView.getWidth() - page.getRight()) - (page.getWidth() - page.storyContainer.getRight()),
                                        swipeToDismissOffset + containerView.getBottom() - (containerView.getHeight() - page.getBottom()) - (page.getHeight() - page.storyContainer.getBottom())
                                );
                                lerp(rect1, rect2, progress2, rect3);
                                float x = transitionViewHolder.storyImage.getImageX();
                                float y = transitionViewHolder.storyImage.getImageY();
                                float w = transitionViewHolder.storyImage.getImageWidth();
                                float h = transitionViewHolder.storyImage.getImageHeight();
                                float oldAlpha = transitionViewHolder.storyImage.getAlpha();
                                transitionViewHolder.storyImage.setImageCoords(rect3);
                                transitionViewHolder.storyImage.setAlpha(1f - progress2);
                                transitionViewHolder.storyImage.setVisible(true, false);
                                int r = canvas.getSaveCount();
                                if (transitionViewHolder.drawClip != null) {
                                    transitionViewHolder.drawClip.clip(canvas, rect3, 1f - progress2, opening);
                                }
                                transitionViewHolder.storyImage.draw(canvas);
                                if (transitionViewHolder.drawAbove != null) {
                                    transitionViewHolder.drawAbove.draw(canvas, rect3, 1f - progress2, opening);
                                }
                                transitionViewHolder.storyImage.setAlpha(oldAlpha);
                                transitionViewHolder.storyImage.setVisible(wasVisible, false);
                                transitionViewHolder.storyImage.setImageCoords(x, y, w, h);
                                canvas.restoreToCount(r);
                            }
                        }
                        canvas.restore();

                        if (headerView != null) {
                            float toX = swipeToDismissHorizontalOffset, toY = swipeToDismissOffset;
                            View child = headerView.backupImageView;
                            if (isClosed && animateAvatar) {
                                rect2.set(outFromRectAvatar);
                            } else {
                                while (child != this && child != null) {
                                    if (child.getParent() == this) {
                                        toX += child.getLeft();
                                        toY += child.getTop();
                                    } else if (child.getParent() != storiesViewPager) {
                                        toX += child.getX();
                                        toY += child.getY();
                                    }
                                    if (!(child.getParent() instanceof View)) {
                                        break;
                                    }
                                    child = (View) child.getParent();
                                }
                                rect2.set(toX, toY, toX + headerView.backupImageView.getMeasuredWidth(), toY + headerView.backupImageView.getMeasuredHeight());
                            }

                            lerp(rect1, rect2, progressToOpen, rect3);

                            int r = canvas.getSaveCount();
                            if (transitionViewHolder != null && transitionViewHolder.drawClip != null) {
                                transitionViewHolder.drawClip.clip(canvas, rect3, 1f - progress2, opening);
                            }
                            if (animateAvatar) {
                                boolean crossfade = transitionViewHolder != null && transitionViewHolder.crossfadeToAvatarImage != null;
                                if (!crossfade || progressToOpen != 0) {
                                    if (transitionViewHolder != null && transitionViewHolder.params != null && transitionViewHolder.params.drawnLive) {
                                        canvas.saveLayerAlpha(rect3.left - dp(4), rect3.top - dp(4), rect3.right + dp(4), rect3.bottom + dp(4), 0xFF, Canvas.ALL_SAVE_FLAG);
                                    }
                                    headerView.backupImageView.getImageReceiver().setImageCoords(rect3);

                                    Integer cellAvatarImageRadius = transitionViewHolder != null ? transitionViewHolder.getAvatarImageRoundRadius() : null;
                                    int newRoundRadius = (int) (lerp(rect3.width() / 2f, cellAvatarImageRadius != null ? cellAvatarImageRadius : rect3.width() / 2f, 1f - progressToOpen));

                                    headerView.backupImageView.getImageReceiver().setRoundRadius(newRoundRadius);
                                    headerView.backupImageView.getImageReceiver().setVisible(true, false);
                                    final float alpha = crossfade ? progressToOpen : 1f;
                                    float thisAlpha = alpha;
                                    if (transitionViewHolder != null && transitionViewHolder.alpha < 1 && transitionViewHolder.bgPaint != null) {
                                        transitionViewHolder.bgPaint.setAlpha((int) (0xFF * (1f - progress2)));
                                        canvas.drawCircle(rect3.centerX(), rect3.centerY(), rect3.width() / 2f, transitionViewHolder.bgPaint);
                                        thisAlpha = lerp(transitionViewHolder.alpha, thisAlpha, progress2);
                                    }
                                    headerView.backupImageView.getImageReceiver().setAlpha(thisAlpha);
                                    headerView.drawUploadingProgress(canvas, rect3, !runOpenAnimationAfterLayout, progressToOpen);
                                    headerView.backupImageView.getImageReceiver().draw(canvas);
                                    headerView.backupImageView.getImageReceiver().setAlpha(alpha);
                                    headerView.backupImageView.getImageReceiver().setVisible(false, false);
                                    if (transitionViewHolder != null && transitionViewHolder.params != null && transitionViewHolder.params.drawnLive) {
                                        AndroidUtilities.rectTmp.set(rect3);
                                        StoriesUtilities.drawLive(canvas, AndroidUtilities.rectTmp, 1.0f - progressToOpen, true, 0);
                                        canvas.restore();
                                    }
                                }
                                if (progressToOpen != 1f && crossfade) {
                                    avatarRectTmp.set(
                                            transitionViewHolder.crossfadeToAvatarImage.getImageX(),
                                            transitionViewHolder.crossfadeToAvatarImage.getImageY(),
                                            transitionViewHolder.crossfadeToAvatarImage.getImageX2(),
                                            transitionViewHolder.crossfadeToAvatarImage.getImageY2()
                                    );
                                    int oldRadius = transitionViewHolder.crossfadeToAvatarImage.getRoundRadius()[0];
                                    boolean isVisible = transitionViewHolder.crossfadeToAvatarImage.getVisible();
                                    transitionViewHolder.crossfadeToAvatarImage.setImageCoords(rect3);
                                    transitionViewHolder.crossfadeToAvatarImage.setRoundRadius((int) (rect3.width() / 2f));
                                    transitionViewHolder.crossfadeToAvatarImage.setVisible(true, false);
                                    canvas.saveLayerAlpha(rect3, (int) (255 * (1f - progressToOpen)), Canvas.ALL_SAVE_FLAG);
                                    transitionViewHolder.crossfadeToAvatarImage.draw(canvas);
                                    canvas.restore();
                                    transitionViewHolder.crossfadeToAvatarImage.setVisible(isVisible, false);
                                    transitionViewHolder.crossfadeToAvatarImage.setImageCoords(avatarRectTmp);
                                    transitionViewHolder.crossfadeToAvatarImage.setRoundRadius(oldRadius);
                                }

                                if (transitionViewHolder != null && transitionViewHolder.drawAbove != null) {
                                    transitionViewHolder.drawAbove.draw(canvas, rect3, 1f - progress2, opening);
                                }
                            }
                            canvas.restoreToCount(r);
                        }


                        if (animateFromCell != null) {
                            float progressHalf = Utilities.clamp(progressToOpen / 0.4f, 1f, 0);
                            if (progressHalf != 1) {
                                AndroidUtilities.rectTmp.set(fromX, fromY, fromX + fromWidth, fromY + fromHeight);
                                AndroidUtilities.rectTmp.inset(-dp(16), -dp(16));
                                if (progressHalf != 0) {
                                    canvas.saveLayerAlpha(AndroidUtilities.rectTmp, (int) (255 * (1f - progressHalf)), Canvas.ALL_SAVE_FLAG);
                                } else {
                                    canvas.save();
                                }
                                canvas.translate(fromXCell, fromYCell);
                                animateFromCell.drawAvatarOverlays(canvas);
                                canvas.restore();
                            }
                        }
                        canvas.restore();
                    }

                    if (runOpenAnimationAfterLayout) {
                        startOpenAnimation();
                        runOpenAnimationAfterLayout = false;
                    }
                }

                @Override
                public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
                    super.requestDisallowInterceptTouchEvent(disallowIntercept);
                    allowIntercept = false;
                }

                SparseArray<Float> lastX = new SparseArray<>();

                @Override
                public boolean dispatchTouchEvent(MotionEvent ev) {
                    if (this != windowView || !isShowing || isClosed || storiesViewPager == null) {
                        return false;
                    }
                    final boolean touchEnded = ev.getActionMasked() == MotionEvent.ACTION_UP
                            || ev.getActionMasked() == MotionEvent.ACTION_CANCEL;
                    if (touchEnded) {
                        cancelPendingStoryLongPress();
                        if (inSeekingMode) {
                            inSeekingMode = false;
                            if (currentPlayerScope != null && currentPlayerScope.player != null) {
                                currentPlayerScope.player.setSeeking(false);
                            }
                        }
                        setLongPressed(false);
                    }
                    boolean swipeToReplyCancelled = false;
                    PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
                    if (peerStoriesView != null && peerStoriesView.checkTextSelectionEvent(ev)) {
                        return true;
                    }
                    if (isLikesReactions) {
                        if (peerStoriesView != null && peerStoriesView.checkReactionEvent(ev)) {
                            return true;
                        }
                    }
                    if (touchEnded) {
                        inSwipeToDissmissMode = false;
                        if (swipeToDismissHorizontalOffset != 0) {
                            swipeToDissmissBackAnimator = ValueAnimator.ofFloat(swipeToDismissHorizontalOffset, 0);
                            swipeToDissmissBackAnimator.addUpdateListener(animation -> {
                                swipeToDismissHorizontalOffset = (float) animation.getAnimatedValue();
                                updateProgressToDismiss();
                            });
                            swipeToDissmissBackAnimator.addListener(new AnimatorListenerAdapter() {
                                @Override
                                public void onAnimationEnd(Animator animation) {
                                    swipeToDismissHorizontalOffset = 0;
                                    updateProgressToDismiss();
                                }
                            });
                            swipeToDissmissBackAnimator.setDuration(250);
                            swipeToDissmissBackAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
                            swipeToDissmissBackAnimator.start();
                        }
                        swipeToReplyCancelled = true;
                        if (progressToDismiss >= 0.3f) {
                            close(true);
                        }
                        setInTouchMode(false);
                    }
                    if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                        swipeToReplyWaitingKeyboard = false;
                        if (peerStoriesView != null) {
                            peerStoriesView.onActionDown(ev);
                        }
                        storiesViewPager.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0, 0, 0));
                    }
                    boolean override = false;
                    boolean enableTouch = !keyboardVisible && !isClosed && !isRecording;
                    if (selfStoriesViewsOffset == 0 && !inSwipeToDissmissMode && storiesViewPager.currentState == ViewPager.SCROLL_STATE_DRAGGING && ev.getAction() == MotionEvent.ACTION_MOVE && enableTouch) {
                        float dx = lastX.get(ev.getPointerId(0), 0f) - ev.getX(0);
                        if (dx != 0 && !storiesViewPager.canScroll(dx) || swipeToDismissHorizontalOffset != 0) {
                            if (swipeToDismissHorizontalOffset == 0) {
                                swipeToDismissHorizontalDirection = -dx;
                            }
                            if (dx < 0 && swipeToDismissHorizontalDirection > 0 || dx > 0 && swipeToDismissHorizontalDirection < 0) {
                                dx *= 0.2f;
                            }
                            swipeToDismissHorizontalOffset -= dx;
                            updateProgressToDismiss();
                            if (swipeToDismissHorizontalOffset > 0 && swipeToDismissHorizontalDirection < 0 || swipeToDismissHorizontalOffset < 0 && swipeToDismissHorizontalDirection > 0) {
                                swipeToDismissHorizontalOffset = 0;
                            }
                            override = true;
                        }
                    }
                    if (peerStoriesView != null && selfStoriesViewsOffset == 0 && !inSwipeToDissmissMode && !isCaption && !isRecording && storiesViewPager.currentState != ViewPager.SCROLL_STATE_DRAGGING) {
                        AndroidUtilities.getViewPositionInParent(peerStoriesView.storyContainer, this, pointPosition);
                        ev.offsetLocation(-pointPosition[0], -pointPosition[1]);
                        storiesViewPager.getCurrentPeerView().checkPinchToZoom(ev);
                        ev.offsetLocation(pointPosition[0], pointPosition[1]);
                    }
                    if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                        lastX.clear();
                    } else {
                        for (int i = 0; i < ev.getPointerCount(); i++) {
                            lastX.put(ev.getPointerId(i), ev.getX(i));
                        }
                    }
                    if (override) {
                        return true;
                    }
                    boolean rezult = super.dispatchTouchEvent(ev);
                    if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                        if (selfStoriesViewsOffset != 0 && !flingCalled && realKeyboardHeight < dp(20)) {
                            cancelSwipeToViews(selfStoryViewsView.progressToOpen > 0.5f);
                        }
                        PeerStoriesView peerView = getCurrentPeerView();
                        if (peerView != null) {
                            peerView.cancelTouch();
                        }
                    }
                    if (swipeToReplyCancelled && !swipeToReplyWaitingKeyboard) {
                        cancelSwipeToReply();
                    }
                    return rezult || animationInProgress && isInTouchMode;
                }

                @Override
                public boolean onInterceptTouchEvent(MotionEvent ev) {
                    if (ev.getAction() == MotionEvent.ACTION_DOWN && progressToOpen == 1f) {
                        startX = lastTouchX = ev.getX();
                        startY = ev.getY();
                        verticalScrollDetected = false;
                        allowIntercept = !isRecording && !findClickableView(windowView, ev.getX(), ev.getY(), false);
                        allowSwipeToDissmiss = !isRecording && !findClickableView(windowView, ev.getX(), ev.getY(), true);
                        setInTouchMode(allowIntercept && !isCaptionPartVisible);
                        final PeerStoriesView peerView = getCurrentPeerView();
                        if (allowIntercept && peerView != null && peerView.liveCommentsView != null) {
                            peerView.liveCommentsView.setAllowTouches(false);
                        }
                        if (allowIntercept && !isRecording && isCaptionPartVisible) {
                            delayedTapRunnable = () -> setInTouchMode(true);
                            AndroidUtilities.runOnUIThread(delayedTapRunnable, 150);
                        }
                        if (allowIntercept && !keyboardVisible && !isRecording && !isInTextSelectionMode) {
                            scheduleLongPress(this);
                        }
                    } else if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                        float dy = Math.abs(startY - ev.getY());
                        float dx = Math.abs(startX - ev.getX());
                        if (isLongpressed && inSeekingMode && !isInPinchToZoom && !inSwipeToDissmissMode && currentPlayerScope != null && currentPlayerScope.player != null) {
                            PeerStoriesView peerView = storiesViewPager.getCurrentPeerView();
                            if (peerView != null && peerView.currentStory != null && peerView.currentStory.uploadingStory == null && peerView.currentStory.isVideo()) {
                                long videoDuration = peerView.videoDuration;
                                if (videoDuration <= 0 && peerView.currentStory.storyItem != null && peerView.currentStory.storyItem.media != null && peerView.currentStory.storyItem.media.document != null) {
                                    videoDuration = (long) (MessageObject.getDocumentDuration(peerView.currentStory.storyItem.media.document) * 1000L);
                                }
                                if (videoDuration > 0) {
                                    final float x = ev.getX();
                                    final float wasSeek = currentPlayerScope.player.currentSeek;
                                    final float nowSeek = currentPlayerScope.player.seek((x - lastTouchX) / dp(220), videoDuration);
                                    if ((int) (nowSeek * 10) != (int) (wasSeek * 10)) {
                                        try {
                                            peerView.performHapticFeedback(9, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
                                        } catch (Exception ignore) {}
                                    }
                                    peerView.storyContainer.invalidate();
                                    lastTouchX = x;
                                }
                            }
                        }
                        if (dy > dx && !inSeekingMode && !verticalScrollDetected && dy > AndroidUtilities.touchSlop * 2) {
                            verticalScrollDetected = true;
                        }
                        if (!inSwipeToDissmissMode && !inSeekingMode && !keyboardVisible && allowSwipeToDissmiss) {
                            if (dy > dx && dy > AndroidUtilities.touchSlop * 2) {
                                inSwipeToDissmissMode = true;
                                PeerStoriesView peerView = storiesViewPager.getCurrentPeerView();
                                if (peerView != null) {
                                    peerView.cancelTextSelection();
                                }
                                boolean viewsAllowed = peerView != null && peerView.viewsAllowed();
                                allowSwipeToReply = !viewsAllowed && peerView != null && !peerView.isChannel && !peerView.isPremiumBlocked && storiesIntro == null;
                                allowSelfStoriesView = viewsAllowed && !peerView.unsupported && peerView.currentStory.storyItem != null && storiesIntro == null;
                                if (allowSelfStoriesView && keyboardHeight != 0) {
                                    allowSelfStoriesView = false;
                                }
                                if (allowSelfStoriesView) {
                                    checkSelfStoriesView();
                                }
                                swipeToReplyOffset = 0;
                                if (delayedTapRunnable != null) {
                                    AndroidUtilities.cancelRunOnUIThread(delayedTapRunnable);
                                    delayedTapRunnable.run();
                                    delayedTapRunnable = null;
                                }
                                cancelPendingStoryLongPress();
                                layoutAndFindView();
                            }
                        }
                    } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                        if (delayedTapRunnable != null) {
                            AndroidUtilities.cancelRunOnUIThread(delayedTapRunnable);
                            delayedTapRunnable = null;
                        }
                        setInTouchMode(false);
                        verticalScrollDetected = false;
                        final PeerStoriesView peerView = getCurrentPeerView();
                        if (peerView != null && peerView.liveCommentsView != null) {
                            peerView.liveCommentsView.setAllowTouches(true);
                        }
                    }
                    boolean selfViewsViewVisible = selfStoryViewsView != null && selfStoryViewsView.progressToOpen == 1f;
                    if (!inSwipeToDissmissMode && !selfViewsViewVisible) {
                        gestureDetector.onTouchEvent(ev);
                    }
                    return inSwipeToDissmissMode || super.onInterceptTouchEvent(ev);
                }

                @Override
                public boolean onTouchEvent(MotionEvent event) {
                    if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                        inSwipeToDissmissMode = false;
                        setInTouchMode(false);
                        if (progressToDismiss >= 1f) {
                            close(true);
                        } else if (!isClosed) {
                            swipeToDissmissBackAnimator = ValueAnimator.ofFloat(swipeToDismissOffset, 0);
                            swipeToDissmissBackAnimator.addUpdateListener(animation -> {
                                swipeToDismissOffset = (float) animation.getAnimatedValue();
                                updateProgressToDismiss();
                            });
                            swipeToDissmissBackAnimator.addListener(new AnimatorListenerAdapter() {
                                @Override
                                public void onAnimationEnd(Animator animation) {
                                    swipeToDismissOffset = 0;
                                    swipeToReplyOffset = 0;
                                    updateProgressToDismiss();
                                }
                            });
                            swipeToDissmissBackAnimator.setDuration(150);
                            swipeToDissmissBackAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
                            swipeToDissmissBackAnimator.start();
                        }
                        final PeerStoriesView peerView = getCurrentPeerView();
                        if (peerView != null && peerView.liveCommentsView != null) {
                            peerView.liveCommentsView.setAllowTouches(true);
                        }
                    }
                    if (inSwipeToDissmissMode || keyboardVisible || swipeToReplyOffset != 0 || (selfStoriesViewsOffset != 0 && (allowIntercept || verticalScrollDetected)) || isInTextSelectionMode) {
                        gestureDetector.onTouchEvent(event);
                        return true;
                    } else {
                        return false;
                    }
                }

                @Override
                public boolean dispatchKeyEventPreIme(KeyEvent event) {
                    if (this != windowView || !isShowing || isClosed || storiesViewPager == null || event == null) {
                        return false;
                    }
                    if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
                        dispatchVolumeEvent(event);
                        return true;
                    }

                    if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                        onAttachedBackPressed();
                        return true;
                    }
                    return super.dispatchKeyEventPreIme(event);
                }

                @Override
                protected void onAttachedToWindow() {
                    super.onAttachedToWindow();
                    if (ATTACH_TO_FRAGMENT && !ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE) {
                        AndroidUtilities.requestAdjustResize(fragment.getParentActivity(), fragment.getClassGuid());
                    }
                    Bulletin.addDelegate(this, new Bulletin.Delegate() {

                        float[] position = new float[2];
                        @Override
                        public int getBottomOffset(int tag) {
                            PeerStoriesView child = getCurrentPeerView();
                            if (child == null) {
                                return 0;
                            }
                            AndroidUtilities.getViewPositionInParent(child.storyContainer, windowView, position);
                            return (int) (getMeasuredHeight() - (position[1] + child.storyContainer.getMeasuredHeight()));
                        }
                    });
                    attachWindowNotifications(this);
                }

                @Override
                protected void onDetachedFromWindow() {
                    super.onDetachedFromWindow();
                    Bulletin.removeDelegate(this);
                    detachWindowNotifications(this);
                }

                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    ((LayoutParams) volumeControl.getLayoutParams()).topMargin = AndroidUtilities.statusBarHeight - dp(2);
                    volumeControl.getLayoutParams().height = dp(2);
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                }
            };
        }

        if (containerView == null) {
            containerView = new HwFrameLayout(context) {

                public int measureKeyboardHeight() {
                    View rootView = getRootView();
                    getWindowVisibleDisplayFrame(AndroidUtilities.rectTmp2);
                    if (AndroidUtilities.rectTmp2.bottom == 0 && AndroidUtilities.rectTmp2.top == 0) {
                        return 0;
                    }
                    int usableViewHeight = rootView.getHeight() - (AndroidUtilities.rectTmp2.top != 0 ? AndroidUtilities.statusBarHeight : 0) - AndroidUtilities.getViewInset(rootView);
                    return Math.max(0, usableViewHeight - (AndroidUtilities.rectTmp2.bottom - AndroidUtilities.rectTmp2.top));
                }

                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    if (this != containerView || windowView == null || storiesViewPager == null) {
                        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
                        return;
                    }
                    int heightWithKeyboard = MeasureSpec.getSize(heightMeasureSpec);
                    if (!ATTACH_TO_FRAGMENT || ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE) {
                        setKeyboardHeightFromParent(measureKeyboardHeight());
                        heightWithKeyboard += realKeyboardHeight;
                    }
                    int width = MeasureSpec.getSize(widthMeasureSpec);
                    int viewPagerHeight;
                    if (heightWithKeyboard > (int) (16f * width / 9f)) {
                        viewPagerHeight = (int) (16f * width / 9f);
                        storiesViewPager.getLayoutParams().width = LayoutParams.MATCH_PARENT;
                    } else {
                        viewPagerHeight = heightWithKeyboard;
                        width = storiesViewPager.getLayoutParams().width = (int) (heightWithKeyboard / 16f * 9f);
                    }
                    aspectRatioFrameLayout.getLayoutParams().height = viewPagerHeight + 1;
                    aspectRatioFrameLayout.getLayoutParams().width = width;
                    FrameLayout.LayoutParams layoutParams = (LayoutParams) aspectRatioFrameLayout.getLayoutParams();
                    layoutParams.topMargin = AndroidUtilities.statusBarHeight;
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                }

                @Override
                protected void dispatchDraw(Canvas canvas) {
                    if (this != containerView || windowView == null || storiesViewPager == null) {
                        return;
                    }
                    PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
                    float pivotY = 0;
                    if (selfStoryViewsView != null && peerStoriesView != null) {
                        selfStoryViewsView.setOffset(selfStoriesViewsOffset);
                        if (selfStoryViewsView.progressToOpen == 1f) {
                            storiesViewPager.setVisibility(View.INVISIBLE);
                        } else {
                            storiesViewPager.setVisibility(View.VISIBLE);
                        }
                        storiesViewPager.checkPageVisibility();

                        pivotY = peerStoriesView.getTop() + peerStoriesView.storyContainer.getTop();

                        float progressHalf = selfStoryViewsView.progressToOpen;
                        if (peerStoriesView.storyContainer.getMeasuredHeight() > 0) {
                            lastStoryContainerHeight = peerStoriesView.storyContainer.getMeasuredHeight();
                        }
                        float storyContainerHeight = lastStoryContainerHeight > 0
                                ? lastStoryContainerHeight
                                : Math.max(1f, selfStoryViewsView.toHeight);
                        float toScale = selfStoryViewsView.toHeight / storyContainerHeight;
                        float s = lerp(1f, toScale, progressHalf);
                        float translationY = (selfStoryViewsView.toY - pivotY) * progressHalf;
                        boolean transformChanged =
                                Float.compare(storiesViewPager.getPivotY(), pivotY) != 0 ||
                                Float.compare(storiesViewPager.getPivotX(), getMeasuredWidth() / 2f) != 0 ||
                                Float.compare(storiesViewPager.getScaleX(), s) != 0 ||
                                Float.compare(storiesViewPager.getScaleY(), s) != 0 ||
                                Float.compare(storiesViewPager.getTranslationY(), translationY) != 0;
                        storiesViewPager.setPivotY(pivotY);
                        storiesViewPager.setPivotX(getMeasuredWidth() / 2f);
                        storiesViewPager.setScaleX(s);
                        storiesViewPager.setScaleY(s);

                        if (selfStoriesViewsOffset == 0) {
                            peerStoriesView.setViewsThumbImageReceiver(0, 0, 0, null);
                        } else {
                            peerStoriesView.setViewsThumbImageReceiver(progressHalf, s, pivotY, selfStoryViewsView.getCrossfadeToImage());
                        }
                        if (transformChanged) {
                            peerStoriesView.forceUpdateOffsets = true;
                            peerStoriesView.invalidate();
                        }
                        int outlineRadius = (int) lerp(10f, 6f / toScale, selfStoryViewsView.progressToOpen);
                        if (peerStoriesView.outlineProvider.radiusInDp != outlineRadius) {
                            peerStoriesView.outlineProvider.radiusInDp = outlineRadius;
                            peerStoriesView.storyContainer.invalidateOutline();
                        }
                        storiesViewPager.setTranslationY(translationY);

                    }
                    if (peerStoriesView != null) {
                        volumeControl.setTranslationY(peerStoriesView.getY() + peerStoriesView.storyContainer.getY() - volumeControl.getTop() - dp(4));
                    }
                    super.dispatchDraw(canvas);
                }
            };
            final int playerRequestAccount = currentAccount;
            final int playerRequestGeneration = viewerGeneration;
            final long playerRequestUserId = UserConfig.getInstance(currentAccount).getClientUserId();
            storiesViewPager = new HwStoriesViewPager(currentAccount, context, this, resourcesProvider) {
                @Override
                public void onStateChanged() {
                    if (!isOwnerCurrent()) return;
                    if (storiesViewPager.currentState == ViewPager.SCROLL_STATE_DRAGGING) {
                        cancelPendingStoryLongPress();
                    }
                }
            };
            final StoriesViewPager pager = storiesViewPager;
            storiesViewPager.setDelegate(new PeerStoriesView.Delegate() {

                private boolean isCurrent() {
                    return isPagerOwner(pager, playerRequestGeneration, playerRequestAccount, playerRequestUserId);
                }

                @Override
                public void onPeerSelected(long dialogId, int position) {
                    if (!isCurrent()) return;
                    if (lastPosition != position || lastDialogId != dialogId) {
                        lastDialogId = dialogId;
                        lastPosition = position;
                    }
                }

                @Override
                public void onCloseClick() {
                    if (!isCurrent()) return;
                    close(true);
                }

                @Override
                public void onCloseLongClick() {

                }


                @Override
                public void onEnterViewClick() {

                }

                @Override
                public void shouldSwitchToNext() {
                    if (!isCurrent()) return;
                    PeerStoriesView peerView = storiesViewPager.getCurrentPeerView();
                    if (!peerView.switchToNext(true)) {
                        if (!storiesViewPager.switchToNext(true)) {
                            close(true);
                        }
                    }
                }

                @Override
                public void switchToNextAndRemoveCurrentPeer() {
                    if (!isCurrent()) return;
                    if (storiesList != null) {
                        if (storiesViewPager.days == null) {
                            return;
                        }
                        ArrayList<ArrayList<Integer>> newDays = new ArrayList<>(storiesViewPager.days);
                        int index = storiesViewPager.getCurrentPeerView() == null ? -1 : newDays.indexOf(storiesViewPager.getCurrentPeerView().getCurrentDay());
                        if (index >= 0) {
                            newDays.remove(index);
                        } else {
                            close(false);
                            return;
                        }
                        if (!storiesViewPager.switchToNext(true)) {
                            close(false);
                        } else {
                            storiesViewPager.onNextIdle(() -> {
                                if (!isCurrent()) return;
                                storiesViewPager.setDays(storiesList.dialogId, newDays, currentAccount);
                            });
                        }
                    } else {
                        ArrayList<Long> newPeers = new ArrayList<>(peerIds);
                        int index = newPeers.indexOf(storiesViewPager.getCurrentPeerView().getCurrentPeer());
                        if (index >= 0) {
                            newPeers.remove(index);
                        } else {
                            close(false);
                            return;
                        }
                        if (!storiesViewPager.switchToNext(true)) {
                            close(false);
                        } else {
                            storiesViewPager.onNextIdle(() -> {
                                if (!isCurrent()) return;
                                storiesViewPager.setPeerIds(newPeers, currentAccount, index);
                            });
                        }
                    }
                }

                @Override
                public void setHideEnterViewProgress(float v) {
                    if (!isCurrent()) return;
                    if (hideEnterViewProgress != v) {
                        hideEnterViewProgress = v;
                        containerView.invalidate();
                    }
                }

                @Override
                public void showDialog(Dialog dialog) {
                    if (!isCurrent()) return;
                    StoryViewer.this.showDialog(dialog);
                }

                @Override
                public void updatePeers() {
                }

                @Override
                public boolean releasePlayer(Runnable whenReleased) {
                    if (!isCurrent()) return false;
                    if (playerHolder != null) {
                        final boolean r = playerHolder.release(whenReleased == null ? null : () -> {
                            if (isCurrent()) whenReleased.run();
                        });
                        playerHolder = null;
                        return r;
                    } else {
                        return false;
                    }
                }

                @Override
                public void requestAdjust(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.requestAdjust(b);
                }

                @Override
                public void setKeyboardVisible(boolean keyboardVisible) {
                    if (!isCurrent()) return;
                    if (StoryViewer.this.keyboardVisible != keyboardVisible) {
                        StoryViewer.this.keyboardVisible = keyboardVisible;
                        updatePlayingMode();
                    }
                }

                @Override
                public void setAllowTouchesByViewPager(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.allowTouchesByViewpager = b;
                    updatePlayingMode();
                }

                @Override
                public void requestPlayer(TL_stories.StoryItem storyItem, long dialogId, int storyId, boolean rtmp_stream, TLRPC.InputGroupCall call, PeerStoriesView.VideoPlayerSharedScope scope) {
                    if (!isCurrent() || call == null || isClosed) return;
                    switchToLive(true, true);
                    if (livePlayer == null || livePlayer.destroyed || livePlayer.currentAccount != currentAccount
                            || livePlayer.dialogId != dialogId || !livePlayer.equals(call)) {
                        if (liveView != null) {
                            liveView.setScope(dialogId, null);
                            liveView.reset();
                        }
                        final LivePlayer fromPip = LiveStoryPipContent.takePlayer(currentAccount, dialogId, call);
                        if (livePlayer != null && livePlayer != fromPip) {
                            if (livePlayer.currentAccount == currentAccount
                                    && (livePlayer.outgoing || LiveStoryPipContent.keepsPlayer(livePlayer))
                                    && fromPip == null && liveView != null && liveView.isAttachedTo(livePlayer)) return;
                            releaseLivePlayer();
                        }
                        if (fromPip != null) {
                            livePlayer = fromPip;
                        }
                        LiveStoryPipContent.closeFloating();
                        if (playerHolder != null) {
                            playerHolder.release(null);
                            playerHolder = null;
                        }
                        if (currentPlayerScope != null) {
                            currentPlayerScope.player = null;
                            currentPlayerScope.livePlayer = null;
                            currentPlayerScope.firstFrameRendered = false;
                            currentPlayerScope.renderView = null;
                            currentPlayerScope.textureView = null;
                            currentPlayerScope.surfaceView = null;
                            currentPlayerScope.invalidate();
                            currentPlayerScope = null;
                        }

                        if (livePlayer == null) {
                            if (LivePlayer.recording != null && !LivePlayer.recording.destroyed
                                    && LivePlayer.recording.currentAccount == currentAccount && LivePlayer.recording.equals(call)) {
                                livePlayer = LivePlayer.recording;
                            } else {
                                livePlayer = LivePlayer.create(context, currentAccount, storyItem, dialogId, storyId, rtmp_stream, call);
                            }
                        }
                        ++livePlayerGeneration;
                        liveView.attachPlayer(livePlayer);
                        LiveStoryPipContent.onPrimary(StoryViewer.this, livePlayer);
                        currentPlayerScope = scope;
                        currentPlayerScope.firstFrameRendered = false;
                        currentPlayerScope.renderView = aspectRatioFrameLayout;
                        currentPlayerScope.textureView = liveView.getVideoTextureView();
                        currentPlayerScope.surfaceView = liveView.surfaceView;
                        currentPlayerScope.livePlayer = livePlayer;
                        liveView.setScope(dialogId, currentPlayerScope);
                        currentPlayerScope.invalidate();
                    }
                }

                @Override
                public void requestPlayer(TLRPC.Document document, Uri uri, long t, PeerStoriesView.VideoPlayerSharedScope scope) {
                    if (!isCurrent()) return;
                    if (paused) {
                        return;
                    }
                    if (isClosed || progressToOpen < .9f) {
                        if (liveView != null) {
                            liveView.setScope(0, null);
                        }
                        releaseLivePlayer();
                        FileLog.d("StoryViewer requestPlayer ignored, because closed: " + isClosed + ", " + progressToOpen);
                        scope.firstFrameRendered = false;
                        scope.player = null;
                        scope.livePlayer = null;
                        return;
                    }
                    boolean sameUri = TextUtils.equals(lastUri == null ? null : lastUri.toString(), uri == null ? null : uri.toString());
                    if (!sameUri || playerHolder == null) {
                        lastUri = uri;
                        if (liveView != null) {
                            liveView.setScope(0, null);
                        }
                        releaseLivePlayer();
                        if (playerHolder != null) {
                            playerHolder.release(null);
                            playerHolder = null;
                        }
                        if (currentPlayerScope != null) {
                            currentPlayerScope.player = null;
                            currentPlayerScope.livePlayer = null;
                            currentPlayerScope.firstFrameRendered = false;
                            currentPlayerScope.renderView = null;
                            currentPlayerScope.textureView = null;
                            currentPlayerScope.surfaceView = null;
                            currentPlayerScope.invalidate();
                            currentPlayerScope = null;
                        }
                        if (uri != null) {
                            currentPlayerScope = scope;
                            for (int i = 0; i < preparedPlayers.size(); i++) {
                                if (preparedPlayers.get(i).uri.equals(uri)) {
                                    playerHolder = preparedPlayers.remove(i);
                                    break;
                                }
                            }
                            if (playerHolder == null) {
                                playerHolder = new VideoPlayerHolder(playerRequestAccount, surfaceView, textureView);
                            }
                            playerHolder.document = document;
                            playerHolder.uri = uri;
                            playerHolder.bindScope(scope);
                            playerHolder.setSpeed(currentSpeed);
                            currentPlayerScope.player = playerHolder;
                            currentPlayerScope.firstFrameRendered = false;
                            currentPlayerScope.renderView = aspectRatioFrameLayout;
                            currentPlayerScope.textureView = textureView;
                            currentPlayerScope.surfaceView = surfaceView;
                            currentPlayerScope.livePlayer = null;
                            playerHolder.setStreamPriority(FileLoader.PRIORITY_HIGH);
                            if (t == 0 && playerSavedPosition != 0) {
                                t = playerSavedPosition;
                            }
                            FileLog.d("StoryViewer requestPlayer: currentPlayerScope.player start " + uri);
                            currentPlayerScope.player.start(false, isPaused(), uri, t, isInSilentMode, currentSpeed);
                            currentPlayerScope.invalidate();
                        } else {
                            FileLog.d("StoryViewer requestPlayer: url is null (1)");
                        }
                    } else if (sameUri) {
                        currentPlayerScope = scope;
                        currentPlayerScope.player = playerHolder;
                        playerHolder.bindScope(scope);
                        currentPlayerScope.livePlayer = null;
                        playerHolder.setSpeed(currentSpeed);
                        currentPlayerScope.firstFrameRendered = playerHolder.firstFrameRendered;
                        currentPlayerScope.renderView = aspectRatioFrameLayout;
                        currentPlayerScope.textureView = textureView;
                        currentPlayerScope.surfaceView = surfaceView;
                        FileLog.d("StoryViewer requestPlayer: same url");
                    }
                    switchToLive(false, uri != null);
                    playerSavedPosition = 0;
                    updatePlayingMode();
                }

                private void switchToLive(boolean live, boolean hasVideo) {
                    if (liveView != null) {
                        liveView.setVisibility(live ? View.VISIBLE : View.GONE);
                    }
                    if (surfaceView != null) {
                        surfaceView.setVisibility(live ? View.GONE : (hasVideo ? View.VISIBLE : View.INVISIBLE));
                    }
                    if (textureView != null) {
                        textureView.setVisibility(live ? View.GONE : View.VISIBLE);
                    }
                }

                @Override
                public boolean isClosed() {
                    return !isCurrent() || isClosed;
                }

                @Override
                public float getProgressToDismiss() {
                    return isCurrent() ? progressToDismiss : 1f;
                }

                @Override
                public void setIsRecording(boolean isRecording) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isRecording = isRecording;
                    updatePlayingMode();
                }

                @Override
                public void setIsWaiting(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isWaiting = b;
                    updatePlayingMode();
                }

                @Override
                public void setIsCaption(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isCaption = b;
                    updatePlayingMode();
                }

                @Override
                public void setIsCaptionPartVisible(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isCaptionPartVisible = b;
                }

                @Override
                public void setPopupIsVisible(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isPopupVisible = b;
                    updatePlayingMode();
                }

                @Override
                public void setTranslating(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isTranslating = b;
                    updatePlayingMode();
                }

                @Override
                public void setBulletinIsVisible(boolean b) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isBulletinVisible = b;
                    updatePlayingMode();
                }

                @Override
                public void setIsInPinchToZoom(boolean b) {
                    if (!isCurrent()) return;
                    if (!StoryViewer.this.isInPinchToZoom && b && StoryViewer.this.inSeekingMode) {
                        StoryViewer.this.inSeekingMode = false;
                        if (currentPlayerScope != null && currentPlayerScope.player != null) {
                            currentPlayerScope.player.setSeeking(false);
                        }
                        PeerStoriesView peerView = getCurrentPeerView();
                        if (peerView != null) {
                            peerView.invalidate();
                        }
                    }
                    StoryViewer.this.isInPinchToZoom = b;
                    updatePlayingMode();
                }

                @Override
                public void setIsHintVisible(boolean visible) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isHintVisible = visible;
                    updatePlayingMode();
                }

                @Override
                public void setIsSwiping(boolean swiping) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isSwiping = swiping;
                    updatePlayingMode();
                }

                @Override
                public void setIsInSelectionMode(boolean selectionMode) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isInTextSelectionMode = selectionMode;
                    updatePlayingMode();
                }

                @Override
                public void setIsLikesReaction(boolean show) {
                    if (!isCurrent()) return;
                    StoryViewer.this.isLikesReactions = show;
                    updatePlayingMode();
                }

                @Override
                public int getKeyboardHeight() {
                    return isCurrent() ? realKeyboardHeight : 0;
                }

                @Override
                public void preparePlayer(ArrayList<TLRPC.Document> documents, ArrayList<Uri> uries) {
                    if (!isCurrent()) return;
                    if (!SharedConfig.deviceIsHigh() || !SharedConfig.allowPreparingHevcPlayers()) {
                        return;
                    }
                    if (isClosed || paused) {
                        return;
                    }
                    for (int i = 0; i < preparedPlayers.size(); i++) {
                        for (int j = uries.size() - 1; j >= 0; j--) {
                            if (uries.get(j).equals(preparedPlayers.get(i).uri)) {
                                uries.remove(j);
                                if (j < documents.size()) {
                                    documents.remove(j);
                                }
                            }
                        }
                    }
                    final int count = Math.min(uries.size(), documents.size());
                    for (int i = 0; i < count; i++) {
                        Uri uri = uries.get(i);
                        VideoPlayerHolder playerHolder = new VideoPlayerHolder(playerRequestAccount, surfaceView, textureView);
                        playerHolder.setOnSeekUpdate(() -> {
                            if (!isCurrent()) return;
                            PeerStoriesView currentPeerView = storiesViewPager.getCurrentPeerView();
                            if (currentPeerView != null && currentPeerView.storyContainer != null && currentPlayerScope != null && currentPlayerScope.player == playerHolder) {
                                currentPeerView.storyContainer.invalidate();
                            }
                        });
                        playerHolder.uri = uri;
                        playerHolder.document = documents.get(i);
                        playerHolder.setStreamPriority(FileLoader.PRIORITY_LOW);
                        playerHolder.preparePlayer(uri, isInSilentMode, currentSpeed);
                        preparedPlayers.add(playerHolder);
                        if (preparedPlayers.size() > 2) {
                            VideoPlayerHolder player = preparedPlayers.remove(0);
                            player.release(null);
                        }
                    }
                }
            });
            containerView.addView(storiesViewPager, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
            aspectRatioFrameLayout = new AspectRatioFrameLayout(context);

            liveView = new LivePlayerView(context, currentAccount, false);
            liveView.setVisibility(View.GONE);
            aspectRatioFrameLayout.addView(liveView);

            volumeControl = new StoriesVolumeControl(context);
            containerView.addView(volumeControl, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, 0, 4, 0, 4, 0));
        }
        ensureVideoOutput(context);
        if (liveView != null) {
            liveView.setAccount(currentAccount);
        }
        AndroidUtilities.removeFromParent(aspectRatioFrameLayout);
        windowView.addView(aspectRatioFrameLayout);
        if (surfaceView != null) {
            surfaceView.setVisibility(View.INVISIBLE);
        }

        AndroidUtilities.removeFromParent(containerView);
        windowView.addView(containerView);
        windowView.setClipChildren(false);

        if (isSingleStory) {
            updateTransitionParams();
        }
        if (storiesList != null) {
            storiesViewPager.setDays(storiesList.dialogId, storiesList.getDays(), currentAccount);
        } else {
            storiesViewPager.setPeerIds(peerIds, currentAccount, position);
        }

        windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE = ATTACH_TO_FRAGMENT && fragment != null && fragment.isSupportEdgeToEdge();
        ViewCompat.setOnApplyWindowInsetsListener(containerView, (v, insets) -> {
            final Insets i = AndroidUtilities.getDefaultWindowInsets(insets, false);

            ViewGroup.MarginLayoutParams layoutParams = (ViewGroup.MarginLayoutParams) containerView.getLayoutParams();
            int topMargin = ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE ? 0 : insets.getSystemWindowInsetTop();
            int bottomMargin = ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE ?
                insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom :
                insets.getSystemWindowInsetBottom();
            if (layoutParams.topMargin != topMargin || layoutParams.bottomMargin != bottomMargin
                    || layoutParams.leftMargin != i.left || layoutParams.rightMargin != i.right) {
                layoutParams.topMargin = topMargin;
                layoutParams.bottomMargin = bottomMargin;
                layoutParams.leftMargin = i.left;
                layoutParams.rightMargin = i.right;
                containerView.setLayoutParams(layoutParams);
            }

            return WindowInsetsCompat.CONSUMED;
        });

        if (ATTACH_TO_FRAGMENT) {
            AndroidUtilities.removeFromParent(windowView);
            windowView.setTag(R.id.sheet_attached_to_fragment_tag, new Object());
            fragment.getLayoutContainer().addView(windowView);
            if (!ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE) {
                AndroidUtilities.requestAdjustResize(fragment.getParentActivity(), fragment.getClassGuid());
            }
        } else {
            windowView.setFocusable(false);
            containerView.setFocusable(false);
            containerView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            AndroidUtilities.setPreferredMaxRefreshRate(windowManager, windowView, windowLayoutParams);
            windowManager.addView(windowView, windowLayoutParams);
            AppMotionBlur.attachRoot(windowView);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                final OnBackInvokedDispatcher dispatcher = windowView.findOnBackInvokedDispatcher();
                final View backWindow = windowView;
                final int backGeneration = viewerGeneration;
                if (dispatcher != null) {
                    dispatcher.registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        () -> {
                            if (backWindow != windowView || backGeneration != viewerGeneration
                                    || !isShowing || isClosed || storiesViewPager == null) {
                                return;
                            }
                            if (LaunchActivity.instance != null) {
                                LaunchActivity.instance.onBackPressed();
                            } else {
                                onAttachedBackPressed();
                            }
                        }
                    );
                }
            }
        }
        windowView.requestLayout();
        runOpenAnimationAfterLayout = true;

        updateTransitionParams();
        progressToOpen = 0f;
        checkNavBarColor();
        animationInProgress = true;

        checkInSilentMode();
        if (ATTACH_TO_FRAGMENT) {
            lockOrientation(true);
        }

        if (!ATTACH_TO_FRAGMENT) {
            globalInstances.add(this);
        }
        if (fragment != null) {
            AndroidUtilities.hideKeyboard(fragment.getFragmentView());
        }
    }

    private void showKeyboard() {
        PeerStoriesView currentPeerView = storiesViewPager.getCurrentPeerView();
        if (currentPeerView != null) {
            if (currentPeerView.showKeyboard()) {
                AndroidUtilities.runOnUIThread(this::cancelSwipeToReply, 200);
                return;
            }
        }
        cancelSwipeToReply();
    }

    ValueAnimator swipeToViewsAnimator;
    private boolean swipeToViewsAnimatorOpening;

    public void cancelSwipeToViews(boolean open) {
        cancelSwipeToViews(open, false);
    }

    private void cancelSwipeToViews(boolean open, boolean forceRetarget) {
        if (!isShowing || isClosed || storiesViewPager == null || selfStoryViewsView == null) {
            cancelSwipeToViewsAnimation();
            return;
        }
        if (swipeToViewsAnimator != null) {
            if (swipeToViewsAnimatorOpening == open || !forceRetarget) {
                return;
            }
            cancelSwipeToViewsAnimation();
        }
        if (realKeyboardHeight != 0) {
            AndroidUtilities.hideKeyboard(selfStoryViewsView);
            return;
        }
        if (allowSelfStoriesView || selfStoriesViewsOffset != 0) {
            final float targetOffset = open ? selfStoryViewsView.maxSelfStoriesViewsOffset : 0;
            if (Math.abs(selfStoriesViewsOffset - targetOffset) <= 0.5f) {
                setSelfStoriesViewsOffset(targetOffset);
                return;
            }
            swipeToViewsLocker.lock();
            if (!open && selfStoriesViewsOffset == selfStoryViewsView.maxSelfStoriesViewsOffset) {
                setSelfStoriesViewsOffset(selfStoryViewsView.maxSelfStoriesViewsOffset - 1);
            }
            final ValueAnimator animator = ValueAnimator.ofFloat(selfStoriesViewsOffset, targetOffset);
            swipeToViewsAnimator = animator;
            swipeToViewsAnimatorOpening = open;
            animator.addUpdateListener(animation -> {
                if (swipeToViewsAnimator == animation) {
                    setSelfStoriesViewsOffset((float) animation.getAnimatedValue());
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override
                public void onAnimationCancel(Animator animation) {
                    cancelled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    swipeToViewsLocker.unlock();
                    if (swipeToViewsAnimator != animation) {
                        return;
                    }
                    swipeToViewsAnimator = null;
                    if (!cancelled) {
                        setSelfStoriesViewsOffset(targetOffset);
                    }
                }
            });
            if (open) {
                animator.setDuration(350);
                animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            } else {
                animator.setDuration(350);
                animator.setInterpolator(CubicBezierInterpolator.DEFAULT);
            }
            animator.start();
        }
    }

    private void cancelSwipeToViewsAnimation() {
        final ValueAnimator animator = swipeToViewsAnimator;
        if (animator != null) {
            swipeToViewsAnimator = null;
            animator.cancel();
        }
    }

    public void checkSelfStoriesView() {
        if (selfStoryViewsView == null) {
            selfStoryViewsView = new SelfStoryViewsView(containerView.getContext(), this);
            containerView.addView(selfStoryViewsView, 0);
        }
        PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
        if (peerStoriesView != null) {
            if (storiesList != null) {
                ArrayList<TL_stories.StoryItem> storyItems = new ArrayList<>();
                for (int i = 0; i < storiesList.messageObjects.size(); i++) {
                    storyItems.add(storiesList.messageObjects.get(i).storyItem);
                }
                selfStoryViewsView.setItems(storiesList.dialogId, storyItems, peerStoriesView.getListPosition());
            } else {
                selfStoryViewsView.setItems(peerStoriesView.getCurrentPeer(), peerStoriesView.getStoryItems(), peerStoriesView.getSelectedPosition());
            }
        }
    }

    @Override
    public boolean showDialog(Dialog dialog) {
        try {
            currentDialog = dialog;
            dialog.setOnDismissListener(dialog1 -> {
                if (dialog1 == currentDialog) {
                    currentDialog = null;
                    updatePlayingMode();
                }
            });
            dialog.show();
            updatePlayingMode();
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            currentDialog = null;
            return false;
        }
    }

    public boolean listenToAttachedSheet(BaseFragment.AttachedSheet sheet) {
        currentSheet = sheet;
        sheet.setOnDismissListener(() -> {
            currentSheet = null;
            updatePlayingMode();
        });
        return true;
    }

    @Override
    public void setOnDismissListener(Runnable onDismiss) {
    }

    public void cancelSwipeToReply() {
        if (swipeToReplyBackAnimator == null) {
            inSwipeToDissmissMode = false;
            allowSwipeToReply = false;
            swipeToReplyBackAnimator = ValueAnimator.ofFloat(swipeToReplyOffset, 0);
            swipeToReplyBackAnimator.addUpdateListener(animation -> {
                swipeToReplyOffset = (float) animation.getAnimatedValue();
                int maxOffset = dp(200);
                swipeToReplyProgress = Utilities.clamp(swipeToReplyOffset / maxOffset, 1f, 0);
                PeerStoriesView peerView = storiesViewPager == null ? null : storiesViewPager.getCurrentPeerView();
                if (peerView != null) {
                    peerView.invalidate();
                }
            });
            swipeToReplyBackAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    swipeToReplyBackAnimator = null;
                    swipeToReplyOffset = 0;
                    swipeToReplyProgress = 0;
                    PeerStoriesView peerView = storiesViewPager == null ? null : storiesViewPager.getCurrentPeerView();
                    if (peerView != null) {
                        peerView.invalidate();
                    }
                }
            });
            swipeToReplyBackAnimator.setDuration(AdjustPanLayoutHelper.keyboardDuration);
            swipeToReplyBackAnimator.setInterpolator(AdjustPanLayoutHelper.keyboardInterpolator);
            swipeToReplyBackAnimator.start();
        }
    }

    public boolean getStoryRect(RectF rectF) {
        if (storiesViewPager == null) {
            return false;
        }
        PeerStoriesView page = storiesViewPager.getCurrentPeerView();
        if (page == null || page.storyContainer == null) {
            return false;
        }
        float x = windowView == null ? 0 : windowView.getX();
        float y = windowView == null ? 0 : windowView.getY();
        rectF.set(
            x + swipeToDismissHorizontalOffset + containerView.getLeft() + page.getX() + page.storyContainer.getX(),
            y + swipeToDismissOffset + containerView.getTop() + page.getY() + page.storyContainer.getY(),
            x + swipeToDismissHorizontalOffset + containerView.getRight() - (containerView.getWidth() - page.getRight()) - (page.getWidth() - page.storyContainer.getRight()),
            y + swipeToDismissOffset + containerView.getBottom() - (containerView.getHeight() - page.getBottom()) - (page.getHeight() - page.storyContainer.getBottom())
        );
        return true;
    }

    public void switchByTap(boolean forward) {
        PeerStoriesView peerView = storiesViewPager.getCurrentPeerView();
        if (peerView == null) {
            return;
        }
        if (!peerView.switchToNext(forward)) {
            if (!storiesViewPager.switchToNext(forward)) {
                if (forward) {
                    close(true);
                } else {
                    if (playerHolder != null) {
                        playerHolder.loopBack();
                    }
                }
            } else {
                storiesViewPager.lockTouchEvent(150);
            }
        }
    }

    @Nullable
    public PeerStoriesView getCurrentPeerView() {
        if (storiesViewPager == null) {
            return null;
        }
        return storiesViewPager.getCurrentPeerView();
    }

    private void lockOrientation(boolean lock) {
        Activity activity = AndroidUtilities.findActivity(fragment.getContext());
        if (activity != null) {
            try {
                activity.setRequestedOrientation(lock ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            } catch (Exception ignore) {}
            if (lock) {
                activity.getWindow().addFlags(FLAG_KEEP_SCREEN_ON);
            } else {
                activity.getWindow().clearFlags(FLAG_KEEP_SCREEN_ON);
            }
        }
    }

    private void dispatchVolumeEvent(KeyEvent event) {
        if (!isShowing || isClosed || storiesViewPager == null || volumeControl == null) return;
        if (isInSilentMode) {
            toggleSilentMode();
            return;
        }
        PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
        if (peerStoriesView != null && !peerStoriesView.currentStory.hasSound() && peerStoriesView.currentStory.isVideo()) {
            peerStoriesView.showNoSoundHint(true);
            return;
        }
        volumeControl.onKeyDown(event.getKeyCode(), event);
    }

    public void toggleSilentMode() {
        if (!isShowing || isClosed || storiesViewPager == null) return;
        isInSilentMode = !isInSilentMode;
        if (playerHolder != null) {
            playerHolder.setAudioEnabled(!isInSilentMode, false);
        }
        for (int i = 0; i < preparedPlayers.size(); i++) {
            preparedPlayers.get(i).setAudioEnabled(!isInSilentMode, true);
        }
        final PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
        if (peerStoriesView != null) {
            peerStoriesView.sharedResources.setIconMuted(!soundEnabled(), true);
        }
        if (!isInSilentMode) {
            volumeControl.unmute();
        }
    }

    private void checkInSilentMode() {
        if (checkSilentMode) {
            checkSilentMode = false;
            AudioManager am = (AudioManager) windowView.getContext().getSystemService(Context.AUDIO_SERVICE);
            isInSilentMode = am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
        }
    }

    private void layoutAndFindView() {
        if (!isShowing || windowView == null || storiesViewPager == null) {
            return;
        }
        final int layoutGeneration = ++transitionLayoutGeneration;
        foundViewToClose = true;
        if (transitionViewHolder.avatarImage != null) {
            transitionViewHolder.avatarImage.setVisible(true, true);
        }
        if (transitionViewHolder.storyImage != null) {
            transitionViewHolder.storyImage.setAlpha(1f);
            transitionViewHolder.storyImage.setVisible(true, true);
        }
        if (storiesList != null) {
            final PeerStoriesView peerView = storiesViewPager.getCurrentPeerView();
            if (peerView != null) {
                int position = peerView.getSelectedPosition();
                if (position >= 0 && position < storiesList.messageObjects.size()) {
                    messageId = storiesList.messageObjects.get(position).getId();
                }
            }
        }
        if (placeProvider != null) {
            long preLayoutDid = storiesViewPager.getCurrentDialogId();
            int preLayoutMessageId = messageId;
            if (storiesList instanceof StoriesController.StoryRepostsList) {
                final PeerStoriesView peerView = storiesViewPager.getCurrentPeerView();
                int position = peerView == null ? 0 : peerView.getSelectedPosition();
                TL_stories.StoryItem si = peerView == null || position < 0 || position >= peerView.storyItems.size() ? null : peerView.storyItems.get(position);
                if (si != null) {
                    preLayoutDid = si.dialogId;
                    preLayoutMessageId = si.id;
                }
            }
            final ValueAnimator targetAnimation = openCloseAnimator;
            final View targetWindow = windowView;
            placeProvider.preLayout(preLayoutDid, preLayoutMessageId, () -> {
                if (!isShowing || transitionLayoutGeneration != layoutGeneration
                        || windowView != targetWindow || openCloseAnimator != targetAnimation) {
                    return;
                }
                updateTransitionParams();
                if (transitionViewHolder.avatarImage != null) {
                    transitionViewHolder.avatarImage.setVisible(false, true);
                }
                if (transitionViewHolder.storyImage != null) {
                    transitionViewHolder.storyImage.setVisible(false, true);
                }
            });
        }
    }

    private void updateTransitionParams() {
        hasTransitionClip = false;
        clipTop = clipBottom = 0;
        final StoriesViewPager pager = storiesViewPager;
        if (!isShowing || windowView == null || pager == null) {
            return;
        }
        if (placeProvider != null) {
            if (transitionViewHolder.avatarImage != null) {
                transitionViewHolder.avatarImage.setVisible(true, true);
            }
            if (transitionViewHolder.storyImage != null) {
                transitionViewHolder.storyImage.setAlpha(1f);
                transitionViewHolder.storyImage.setVisible(true, true);
            }
            final PeerStoriesView peerView = pager.getCurrentPeerView();
            int position = peerView == null ? 0 : peerView.getSelectedPosition();
            int storyId = peerView == null || position < 0 || position >= peerView.storyItems.size() ? 0 : peerView.storyItems.get(position).id;
            TL_stories.StoryItem storyItem = peerView == null || position < 0 || position >= peerView.storyItems.size() ? null : peerView.storyItems.get(position);
            if (storyItem == null && isSingleStory) {
                storyItem = singleStory;
            }
            long did = pager.getCurrentDialogId();
            if (storiesList instanceof StoriesController.SearchStoriesList && storyItem != null) {
                did = storyItem.dialogId;
                storyId = storyItem.messageId;
            } else if (storiesList instanceof StoriesController.StoryRepostsList && storyItem != null) {
                did = storyItem.dialogId;
                storyId = storyItem.id;
            } else if (storiesList != null) {
                storyId = dayStoryId;
            }
            transitionViewHolder.clear();
            if (placeProvider.findView(did, messageId, storyId, storyItem == null ? -1 : storyItem.messageType, transitionViewHolder)) {
                transitionViewHolder.storyId = storyId;
                if (transitionViewHolder.view != null) {
                    int[] loc = new int[2];
                    int[] origin = new int[2];
                    if (windowView != null && windowView.isAttachedToWindow()) {
                        windowView.getLocationOnScreen(origin);
                    } else if (ATTACH_TO_FRAGMENT && fragment != null && fragment.getLayoutContainer() != null) {
                        fragment.getLayoutContainer().getLocationOnScreen(origin);
                    }
                    transitionViewHolder.view.getLocationOnScreen(loc);
                    loc[0] -= origin[0];
                    loc[1] -= origin[1];
                    if (transitionViewHolder.view instanceof ChatMessageCell) {
                        loc[1] += transitionViewHolder.view.getPaddingTop();
                    }
                    fromXCell = loc[0];
                    fromYCell = loc[1];
                    if (transitionViewHolder.view instanceof StoriesListPlaceProvider.AvatarOverlaysView) {
                        animateFromCell = (StoriesListPlaceProvider.AvatarOverlaysView) transitionViewHolder.view;
                    } else {
                        animateFromCell = null;
                    }
                    animateAvatar = false;
                    if (transitionViewHolder.avatarImage != null) {
                        fromX = loc[0] + transitionViewHolder.avatarImage.getCenterX();
                        fromY = loc[1] + transitionViewHolder.avatarImage.getCenterY();
                        fromWidth = transitionViewHolder.avatarImage.getImageWidth();
                        fromHeight = transitionViewHolder.avatarImage.getImageHeight();
                        if (transitionViewHolder.params != null) {
                            fromWidth *= transitionViewHolder.params.getScale();
                            fromHeight *= transitionViewHolder.params.getScale();
                        }
                        if (transitionViewHolder.view.getParent() instanceof View) {
                            View parent = (View) transitionViewHolder.view.getParent();
                            fromX = loc[0] + transitionViewHolder.avatarImage.getCenterX() * parent.getScaleX();
                            fromY = loc[1] + transitionViewHolder.avatarImage.getCenterY() * parent.getScaleY();
                            fromWidth *= parent.getScaleX();
                            fromHeight *= parent.getScaleY();
                        }
                        animateAvatar = true;
                    } else if (transitionViewHolder.storyImage != null) {
                        fromX = loc[0] + transitionViewHolder.storyImage.getCenterX();
                        fromY = loc[1] + transitionViewHolder.storyImage.getCenterY();
                        fromWidth = transitionViewHolder.storyImage.getImageWidth();
                        fromHeight = transitionViewHolder.storyImage.getImageHeight();
                        fromRadius = transitionViewHolder.storyImage.getRoundRadius();
                    }

                    if (transitionViewHolder.clipParent == null
                            || transitionViewHolder.clipTop == 0 && transitionViewHolder.clipBottom == 0) {
                        clipBottom = clipTop = 0;
                    } else {
                        transitionViewHolder.clipParent.getLocationOnScreen(loc);
                        hasTransitionClip = true;
                        clipTop = loc[1] - origin[1] + transitionViewHolder.clipTop;
                        clipBottom = loc[1] - origin[1] + transitionViewHolder.clipBottom;
                    }
                } else {
                    animateAvatar = false;
                    fromX = fromY = 0;
                }
            } else {
                animateAvatar = false;
                fromX = fromY = 0;
            }
        } else {
            animateAvatar = false;
            fromX = fromY = 0;
        }
    }

    private void requestAdjust(boolean nothing) {
        if (ATTACH_TO_FRAGMENT) {
            if (!ATTACHED_FRAGMENT_IS_EDGE_TO_EDGE) {
                if (nothing) {
                    AndroidUtilities.requestAdjustNothing(fragment.getParentActivity(), fragment.getClassGuid());
                } else {
                    AndroidUtilities.requestAdjustResize(fragment.getParentActivity(), fragment.getClassGuid());
                }
            }
        } else {
            windowLayoutParams.softInputMode = (nothing ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            try {
                windowManager.updateViewLayout(windowView, windowLayoutParams);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    private void setInTouchMode(boolean b) {
        isInTouchMode = b;
        if (isInTouchMode) {
            volumeControl.hide();
        }
        updatePlayingMode();
    }

    public void setOverlayVisible(boolean visible) {
        isOverlayVisible = visible;
        updatePlayingMode();
    }

    public void setOnCloseListener(Runnable listener) {
        onCloseListener = listener;
    }

    public boolean isPaused() {
        return (
            paused ||
            isPopupVisible ||
            isTranslating ||
            isBulletinVisible ||
            isCaption ||
            isWaiting ||
            isInTouchMode ||
            keyboardVisible ||
            currentDialog != null ||
            currentSheet != null ||
            allowTouchesByViewpager ||
            isClosed ||
            isRecording ||
            progressToOpen != 1f ||
            selfStoriesViewsOffset != 0 ||
            isHintVisible ||
            (isSwiping && USE_SURFACE_VIEW) ||
            isOverlayVisible ||
            isInTextSelectionMode ||
            isLikesReactions ||
            progressToDismiss != 0 ||
            storiesIntro != null ||
            ATTACH_TO_FRAGMENT && fragment != null && fragment.getLastStoryViewer() != this
        );
    }

    private void ensureVideoOutput(Context context) {
        if (USE_SURFACE_VIEW ? surfaceView != null : textureView != null) {
            return;
        }
        if (surfaceView != null) {
            AndroidUtilities.removeFromParent(surfaceView);
            surfaceView = null;
        }
        if (textureView != null) {
            AndroidUtilities.removeFromParent(textureView);
            textureView = null;
        }
        if (USE_SURFACE_VIEW) {
            surfaceView = new SurfaceView(context);
            surfaceView.setZOrderMediaOverlay(false);
            surfaceView.setZOrderOnTop(false);
            aspectRatioFrameLayout.addView(surfaceView, 0);
        } else {
            textureView = new HwTextureView(context) {
                @Override
                public void invalidate() {
                    super.invalidate();
                    if (currentPlayerScope != null) {
                        currentPlayerScope.invalidate();
                    }
                }
            };
            aspectRatioFrameLayout.addView(textureView, 0);
        }
    }

    public void updatePlayingMode() {
        if (storiesViewPager == null) {
            return;
        }
        boolean pause = isPaused();
        if (ATTACH_TO_FRAGMENT && (fragment.isPaused() || !fragment.isLastFragment())) {
            pause = true;
        }
        if (ArticleViewer.getInstance().isVisible()) {
            pause = true;
        }

        storiesViewPager.setPaused(pause);
        if (playerHolder != null) {
            if (pause) {
                playerHolder.pause();
            } else {
                playerHolder.play(currentSpeed);
            }
        }
        storiesViewPager.enableTouch(!keyboardVisible && !isClosed && !isRecording && !isLongpressed && !isInPinchToZoom && selfStoriesViewsOffset == 0 && !isInTextSelectionMode);
    }

    private boolean findClickableView(FrameLayout windowView, float x, float y, boolean swipeToDissmiss) {
        if (windowView == null) {
            return false;
        }
        if (isPopupVisible) {
            return true;
        }
        if (selfStoryViewsView != null && selfStoriesViewsOffset != 0) {
            return true;
        }
        final PeerStoriesView currentPeerView = storiesViewPager.getCurrentPeerView();
        if (currentPeerView != null) {
            float x1 = x - containerView.getX() - storiesViewPager.getX() - currentPeerView.getX();
            float y1 = y - containerView.getY() - storiesViewPager.getY() - currentPeerView.getY();
            if (currentPeerView.findClickableView(currentPeerView, x1, y1, swipeToDissmiss)) {
                return true;
            }
            if (currentPeerView.keyboardVisible) {
                return false;
            }
        }
        if (swipeToDissmiss) {
            return false;
        }
        if (currentPeerView != null && currentPeerView.chatActivityEnterView != null && currentPeerView.chatActivityEnterView.getVisibility() == View.VISIBLE && y > containerView.getY() + storiesViewPager.getY() + currentPeerView.getY() + currentPeerView.chatActivityEnterView.getY()) {
            return true;
        }
        if (currentPeerView != null && currentPeerView.chatActivityEnterView != null && currentPeerView.chatActivityEnterView.isRecordingAudioVideo()) {
            return true;
        }
        if (storiesIntro != null) {
            return true;
        }
        return AndroidUtilities.findClickableView(windowView, x, y, currentPeerView);
    }

    public boolean closeKeyboardOrEmoji() {
        if (storiesViewPager == null) {
            return false;
        }
        final PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
        if (peerStoriesView != null) {
            return peerStoriesView.closeKeyboardOrEmoji();
        }
        return false;
    }

    private void updateProgressToDismiss() {
        float newProgress = Utilities.clamp01(Math.abs(Math.max(swipeToDismissHorizontalOffset, swipeToDismissOffset) / dp(80)));
        if (progressToDismiss != newProgress) {
            progressToDismiss = newProgress;
            checkNavBarColor();
            final PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
            if (peerStoriesView != null) {
                peerStoriesView.progressToDismissUpdated();
            }
            if (livePlayer != null) {
                livePlayer.setVolume((1.0f - progressToDismiss) * progressToOpen);
            }
        }

        if (windowView != null) {
            windowView.invalidate();
        }
    }

    private boolean showViewsAfterOpening;
    public void showViewsAfterOpening() {
        showViewsAfterOpening = true;
    }

    private void acquireBannerOverlay() {
        if (bannerOverlayPaused || !app.nimarkogram.messenger.banners.BannerConfig.enabled) {
            return;
        }
        try {
            app.nimarkogram.messenger.banners.BannerRenderer.getInstance().onOverlayOpen(this);
            bannerOverlayPaused = true;
        } catch (Throwable ignored) {
        }
    }

    private void releaseBannerOverlay() {
        if (!bannerOverlayPaused) {
            return;
        }
        bannerOverlayPaused = false;
        try {
            app.nimarkogram.messenger.banners.BannerRenderer.getInstance().onOverlayClose(this);
        } catch (Throwable ignored) {
        }
    }

    private void lockOpenCloseNotifications() {
        if (!openCloseNotificationsLocked) {
            openCloseNotificationsLocked = true;
            locker.lock();
        }
    }

    private void unlockOpenCloseNotifications() {
        if (openCloseNotificationsLocked) {
            openCloseNotificationsLocked = false;
            locker.unlock();
        }
    }

    private void cancelOpenCloseAnimator() {
        ValueAnimator animator = openCloseAnimator;
        openCloseAnimator = null;
        if (animator != null) {
            animator.removeAllUpdateListeners();
            animator.removeAllListeners();
            animator.cancel();
        }
        unlockOpenCloseNotifications();
        animationInProgress = false;
    }

    private void startOpenAnimation() {
        cancelOpenCloseAnimator();
        updateTransitionParams();
        progressToOpen = 0f;
        setNavigationButtonsColor(true);
        foundViewToClose = false;
        animationInProgress = true;
        fromDismissOffset = swipeToDismissOffset;
        if (transitionViewHolder.radialProgressUpload != null) {
            final PeerStoriesView peerStoriesView = getCurrentPeerView();
            if (peerStoriesView != null && peerStoriesView.headerView.radialProgress != null) {
                peerStoriesView.headerView.radialProgress.copyParams(transitionViewHolder.radialProgressUpload);
            }
        }
        opening = true;
        final ValueAnimator animator = ValueAnimator.ofFloat(0, 1f);
        openCloseAnimator = animator;
        animator.addUpdateListener(animation -> {
            if (openCloseAnimator != animation) {
                return;
            }
            progressToOpen = (float) animation.getAnimatedValue();
            if (containerView != null) {
                containerView.checkHwAcceleration(progressToOpen);
            }
            if (livePlayer != null) {
                livePlayer.setVolume((1.0f - progressToDismiss) * progressToOpen);
            }
            checkNavBarColor();
            if (windowView != null) {
                windowView.invalidate();
            }
        });
        lockOpenCloseNotifications();
        if (containerView != null) {
            containerView.enableHwAcceleration();
        }
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (openCloseAnimator != animation) {
                    return;
                }
                openCloseAnimator = null;
                progressToOpen = 1f;
                checkNavBarColor();
                animationInProgress = false;
                if (containerView != null) {
                    containerView.disableHwAcceleration();
                }
                if (windowView != null) {
                    windowView.invalidate();
                }
                if (transitionViewHolder.avatarImage != null && !foundViewToClose) {
                    transitionViewHolder.avatarImage.setVisible(true, true);
                    transitionViewHolder.avatarImage = null;
                }
                if (transitionViewHolder.storyImage != null && !foundViewToClose) {
                    transitionViewHolder.storyImage.setAlpha(1f);
                    transitionViewHolder.storyImage.setVisible(true, true);
                    transitionViewHolder.storyImage = null;
                }
                final PeerStoriesView peerStoriesView = getCurrentPeerView();
                if (peerStoriesView != null) {
                    peerStoriesView.updatePosition();
                    peerStoriesView.ensureVideoPlayerAfterOpening();
                }
                if (livePlayer != null) {
                    livePlayer.setVolume((1.0f - progressToDismiss) * progressToOpen);
                }

                if (showViewsAfterOpening) {
                    showViewsAfterOpening = false;
                    openViews();
                } else if (!SharedConfig.storiesIntroShown) {
                    if (storiesIntro == null && containerView != null) {
                        storiesIntro = new StoriesIntro(containerView.getContext(), windowView);
                        storiesIntro.setAlpha(0f);
                        containerView.addView(storiesIntro);
                    }
                    if (storiesIntro != null) {
                        storiesIntro.setOnClickListener(v -> {
                            storiesIntro.animate()
                                    .alpha(0f)
                                    .setDuration(150L)
                                    .setListener(new AnimatorListenerAdapter() {
                                        @Override
                                        public void onAnimationEnd(Animator animation) {
                                            super.onAnimationEnd(animation);
                                            if (storiesIntro != null) {
                                                storiesIntro.stopAnimation();
                                                containerView.removeView(storiesIntro);
                                            }
                                            storiesIntro = null;
                                            updatePlayingMode();
                                        }
                                    })
                                    .start();
                        });
                        storiesIntro.animate()
                                .alpha(1f)
                                .setDuration(150L)
                                .setListener(new AnimatorListenerAdapter() {
                                    @Override
                                    public void onAnimationEnd(Animator animation) {
                                        super.onAnimationEnd(animation);
                                        if (storiesIntro != null) {
                                            storiesIntro.startAnimation(true);
                                        }
                                    }
                                }).start();
                    }

                    SharedConfig.setStoriesIntroShown(true);
                }
                updatePlayingMode();
                unlockOpenCloseNotifications();
            }
        });

        animator.setStartDelay(40);
        animator.setDuration(250);
        animator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        animator.start();

        if (!doOnAnimationReadyRunnables.isEmpty()) {
            for (int i = 0; i < doOnAnimationReadyRunnables.size(); i++) {
                doOnAnimationReadyRunnables.get(i).run();
            }
            doOnAnimationReadyRunnables.clear();
        }
    }

    public void instantClose() {
        if (!isShowing) {
            return;
        }
        isClosed = true;
        cancelPendingStoryLongPress();
        cancelOpenCloseAnimator();
        AndroidUtilities.hideKeyboard(windowView);
        fullyVisible = false;
        progressToOpen = 0;
        progressToDismiss = 0;
        updatePlayingMode();
        fromX = fromY = 0;
        if (transitionViewHolder.avatarImage != null) {
            transitionViewHolder.avatarImage.setVisible(true, true);
        }
        if (transitionViewHolder.storyImage != null) {
            transitionViewHolder.storyImage.setAlpha(1f);
            transitionViewHolder.storyImage.setVisible(true, true);
        }
        transitionViewHolder.storyImage = null;
        transitionViewHolder.avatarImage = null;
        if (containerView != null) {
            containerView.disableHwAcceleration();
        }
        if (currentPlayerScope != null) {
            currentPlayerScope.invalidate();
        }
        release();
        if (ATTACH_TO_FRAGMENT) {
            AndroidUtilities.removeFromParent(windowView);
        } else {
            windowManager.removeView(windowView);
        }
        windowView = null;
        destroyPages();
        isShowing = false;
        foundViewToClose = false;
        checkNavBarColor();
        if (onCloseListener != null) {
            onCloseListener.run();
            onCloseListener = null;
        }
    }

    private void startCloseAnimation(boolean backAnimation) {
        cancelOpenCloseAnimator();
        setNavigationButtonsColor(false);
        updateTransitionParams();
        lockOpenCloseNotifications();
        fromDismissOffset = swipeToDismissOffset;
        opening = false;
        final ValueAnimator animator = ValueAnimator.ofFloat(progressToOpen, 0);
        openCloseAnimator = animator;
        animator.addUpdateListener(animation -> {
            if (openCloseAnimator != animation) {
                return;
            }
            progressToOpen = (float) animation.getAnimatedValue();
            checkNavBarColor();
            if (windowView != null) {
                windowView.invalidate();
            }
            if (livePlayer != null) {
                livePlayer.setVolume((1.0f - progressToDismiss) * progressToOpen);
            }
        });
        if (!backAnimation) {
            fromX = fromY = 0;
            if (transitionViewHolder.avatarImage != null) {
                transitionViewHolder.avatarImage.setVisible(true, true);
            }
            if (transitionViewHolder.storyImage != null) {
                transitionViewHolder.storyImage.setVisible(true, true);
            }
            transitionViewHolder.storyImage = null;
            transitionViewHolder.avatarImage = null;
        } else {
            layoutAndFindView();
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (openCloseAnimator != animator) {
                return;
            }
            if (containerView != null) {
                containerView.enableHwAcceleration();
            }
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (openCloseAnimator != animation) {
                        return;
                    }
                    openCloseAnimator = null;
                    super.onAnimationEnd(animation);
                    if (containerView != null) {
                        containerView.disableHwAcceleration();
                    }
                    checkNavBarColor();
                    unlockOpenCloseNotifications();
                    if (storiesIntro != null) {
                        storiesIntro.stopAnimation();
                        AndroidUtilities.removeFromParent(storiesIntro);
                        storiesIntro = null;
                    }
                    if (transitionViewHolder.avatarImage != null) {
                        transitionViewHolder.avatarImage.setVisible(true, true);
                        transitionViewHolder.avatarImage = null;
                    }
                    if (transitionViewHolder.storyImage != null) {
                        transitionViewHolder.storyImage.setAlpha(1f);
                        transitionViewHolder.storyImage.setVisible(true, true);
                    }
                    if (transitionViewHolder.radialProgressUpload != null) {
                        final PeerStoriesView peerStoriesView = getCurrentPeerView();
                        if (peerStoriesView != null && peerStoriesView.headerView.radialProgress != null) {
                            transitionViewHolder.radialProgressUpload.copyParams(peerStoriesView.headerView.radialProgress);
                        }
                    }
                    if (currentPlayerScope != null) {
                        currentPlayerScope.invalidate();
                    }
                    if (surfaceView != null) {
                        surfaceView.setVisibility(View.INVISIBLE);
                    }
                    final View closingWindow = windowView;
                    final WindowManager closingWindowManager = windowManager;
                    final boolean closingAttachedToFragment = ATTACH_TO_FRAGMENT;
                    final StoriesViewPager closingPager = storiesViewPager;
                    if (closingWindow != null) closingWindow.setVisibility(View.GONE);
                    release();
                    if (windowView == closingWindow) windowView = null;
                    if (storiesViewPager == closingPager) storiesViewPager = null;
                    try {
                        AndroidUtilities.runOnUIThread(() -> {
                            try {
                                if (closingWindow != null && closingWindow.getParent() != null) {
                                    if (closingAttachedToFragment) {
                                        AndroidUtilities.removeFromParent(closingWindow);
                                    } else if (closingWindowManager != null) {
                                        closingWindowManager.removeView(closingWindow);
                                    }
                                }
                            } catch (Exception e2) {

                            } finally {
                                if (closingPager != null) closingPager.onDestroy();
                            }
                        });
                    } catch (Exception e) {

                    }
                    isShowing = false;
                    foundViewToClose = false;
                    final Runnable closeListener = onCloseListener;
                    onCloseListener = null;
                    if (closeListener != null) closeListener.run();
                }
            });
            animator.setDuration(320);
            animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            animator.start();
        }, 16);
    }

    private void destroyPages() {
        if (storiesViewPager != null) {
            storiesViewPager.onDestroy();
        }
    }

    int getViewerGeneration() {
        return viewerGeneration;
    }

    boolean isPagerOwner(StoriesViewPager pager, int generation, int account, long userId) {
        return pager != null && pager == storiesViewPager && generation == viewerGeneration
                && account == currentAccount && userId == UserConfig.getInstance(account).getClientUserId()
                && windowView != null && isShowing;
    }

    @Override
    public void release() {
        cancelPendingStoryLongPress();
        cancelSwipeToViewsAnimation();
        detachWindowNotifications(windowView);
        if (storiesViewPager != null) storiesViewPager.retire();
        ++viewerGeneration;
        isRecording = isWaiting = isCaption = isCaptionPartVisible = false;
        isPopupVisible = isTranslating = isBulletinVisible = isHintVisible = false;
        isInPinchToZoom = isSwiping = isInTextSelectionMode = isLikesReactions = false;
        isOverlayVisible = allowTouchesByViewpager = keyboardVisible = false;
        cancelOpenCloseAnimator();
        releaseBannerOverlay();
        lastUri = null;
        setInTouchMode(false);
        allowScreenshots(true);
        if (playerHolder != null) {
            playerHolder.release(null);
            playerHolder = null;
        }
        if (liveView != null) {
            liveView.setScope(0, null);
        }
        releaseLivePlayer();
        releasePreparedPlayers();
        MessagesController.getInstance(currentAccount).getStoriesController().stopAllPollers();
        if (ATTACH_TO_FRAGMENT) {
            lockOrientation(false);
        }
        if (fragment != null) {
            fragment.removeSheet(this);
        }

        globalInstances.remove(this);
        doOnAnimationReadyRunnables.clear();
        selfStoriesViewsOffset = 0;
        if (selfStoryViewsView != null) {
            selfStoryViewsView.reset();
        }
        lastStoryItem = null;
    }

    public void close(boolean backAnimation) {
        if (!isShowing || isClosed || windowView == null || storiesViewPager == null) {
            return;
        }
        isClosed = true;
        cancelPendingStoryLongPress();
        cancelSwipeToViewsAnimation();
        AndroidUtilities.hideKeyboard(windowView);
        invalidateOutRect = true;
        updatePlayingMode();
        startCloseAnimation(backAnimation);
        if (unreadStateChanged) {
            unreadStateChanged = false;
        }
    }

    @Override
    public View getWindowView() {
        return windowView;
    }

    @Override
    public void dismiss() {
        close(true);
    }

    @Override
    public int getNavigationBarColor(int currentColor) {
        return ColorUtils.blendARGB(currentColor, Color.BLACK, getBlackoutAlpha());
    }

    @Override
    public boolean isAttachedLightStatusBar() {
        return false;
    }

    private float getBlackoutAlpha() {
        return progressToOpen * (0.5f + 0.5f * (1f - progressToDismiss));
    }

    @Override
    public boolean onAttachedBackPressed() {
        if (!isShowing || isClosed || windowView == null || storiesViewPager == null) {
            return true;
        }
        if (selfStoriesViewsOffset != 0 || swipeToViewsAnimator != null && swipeToViewsAnimatorOpening) {
            if (selfStoryViewsView.onBackPressed()) {
                return true;
            }
            cancelSwipeToViews(false, true);
            return true;
        } else if (closeKeyboardOrEmoji()) {
            return true;
        } else {
            close(true);
        }
        return true;
    }

    @Override
    public boolean isShown() {
        return !isClosed;
    }

    public void checkNavBarColor() {
        if (ATTACH_TO_FRAGMENT && LaunchActivity.instance != null) {
            LaunchActivity.instance.checkSystemBarColors(true, true, true);
        }
    }

    private void setNavigationButtonsColor(boolean isOpening) {
        LaunchActivity activity = LaunchActivity.instance;
        if (ATTACH_TO_FRAGMENT && activity != null) {
            if (isOpening) {
                openedFromLightNavigationBar = activity.isLightNavigationBar();
            }
            if (openedFromLightNavigationBar) {
                AndroidUtilities.setLightNavigationBar(activity, !isOpening);
            }
        }
    }

    @Override
    public boolean attachedToParent() {
        if (ATTACH_TO_FRAGMENT) {
            return windowView != null;
        }
        return false;
    }

    public void setKeyboardHeightFromParent(int keyboardHeight) {
        if (realKeyboardHeight != keyboardHeight) {
            realKeyboardHeight = keyboardHeight;
            storiesViewPager.setKeyboardHeight(keyboardHeight);
            storiesViewPager.requestLayout();
            if (selfStoryViewsView != null) {
                selfStoryViewsView.setKeyboardHeight(keyboardHeight);
            }
        }
    }

    @Override
    public boolean isFullyVisible() {
        return fullyVisible;
    }

    public void presentFragment(BaseFragment fragment) {
        BaseFragment lastFragment = LaunchActivity.getLastFragment();
        if (lastFragment == null) return;
        if (ATTACH_TO_FRAGMENT) {
            lastFragment.presentFragment(fragment);
        } else {
            lastFragment.presentFragment(fragment);
            close(false);
        }
    }

    public Theme.ResourcesProvider getResourceProvider() {
        return resourcesProvider;
    }

    public FrameLayout getContainerView() {
        return containerView;
    }

    @Nullable
    public FrameLayout getContainerForBulletin() {
        final PeerStoriesView peerStoriesView = storiesViewPager.getCurrentPeerView();
        if (peerStoriesView != null) {
            return peerStoriesView.storyContainer;
        }
        return null;
    }

    public void startActivityForResult(Intent photoPickerIntent, int code) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        fragment.getParentActivity().startActivityForResult(photoPickerIntent, code);
    }

    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        PeerStoriesView currentPeerView = storiesViewPager.getCurrentPeerView();
        if (currentPeerView != null) {
            currentPeerView.onActivityResult(requestCode, resultCode, data);
        }
    }

    public void dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            dispatchVolumeEvent(event);
        }
    }

    public void dismissVisibleDialogs() {
        if (currentDialog != null) {
            currentDialog.dismiss();
        }
        if (currentSheet != null) {
            currentSheet.dismiss();
        }
        PeerStoriesView peerView = getCurrentPeerView();
        if (peerView != null) {
            if (peerView.reactionsContainerLayout != null && peerView.reactionsContainerLayout.getReactionsWindow() != null) {
                peerView.reactionsContainerLayout.getReactionsWindow().dismiss();
            }
            if (peerView.shareAlert != null) {
                peerView.shareAlert.dismiss();
            }
            peerView.needEnterText();
        }
    }

    public float getProgressToSelfViews() {
        if (selfStoryViewsView == null) {
            return 0;
        }
        return selfStoryViewsView.progressToOpen;
    }

    public void setSelfStoriesViewsOffset(float currentTranslation) {
        selfStoriesViewsOffset = currentTranslation;
        if (selfStoryViewsView != null) {
            selfStoryViewsView.setOffset(currentTranslation);
        }
        final PeerStoriesView peerStoriesView = getCurrentPeerView();
        if (peerStoriesView != null) {
            peerStoriesView.invalidate();
        }
        if (containerView != null) {
            containerView.invalidate();
        }
    }

    public void openViews() {
        if (!isShowing || isClosed || storiesViewPager == null || containerView == null) return;
        checkSelfStoriesView();
        final int generation = viewerGeneration;
        AndroidUtilities.runOnUIThread(() -> {
            if (generation != viewerGeneration || !isShowing || isClosed || storiesViewPager == null) return;
            allowSelfStoriesView = true;
            cancelSwipeToViews(true);
        }, 30);

    }

    public boolean soundEnabled() {
        return !isInSilentMode;
    }

    public void allowScreenshots(boolean allowScreenshots) {
        if (BuildVars.DEBUG_PRIVATE_VERSION) {
            return;
        }
        allowScreenshots = !isShowing || allowScreenshots;
        if (this.allowScreenshots != allowScreenshots) {
            this.allowScreenshots = allowScreenshots;

            if (surfaceView != null) {
                surfaceView.setSecure(!allowScreenshots);
            }
            if (liveView != null) {
                liveView.setSecure(!allowScreenshots);
            }
            if (ATTACH_TO_FRAGMENT) {
                if (fragment.getParentActivity() != null) {
                    if (allowScreenshots) {
                        fragment.getParentActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                        AndroidUtilities.logFlagSecure();
                    } else {
                        fragment.getParentActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                        AndroidUtilities.logFlagSecure();
                    }
                }
            } else {
                if (allowScreenshots) {
                    windowLayoutParams.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
                    AndroidUtilities.logFlagSecure();
                } else {
                    windowLayoutParams.flags |= WindowManager.LayoutParams.FLAG_SECURE;
                    AndroidUtilities.logFlagSecure();
                }
                try {
                    windowManager.updateViewLayout(windowView, windowLayoutParams);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    public void openFor(BaseFragment fragment, RecyclerListView recyclerListView, ChatActionCell cell) {
        MessageObject messageObject = cell.getMessageObject();
        if (fragment == null || fragment.getContext() == null) {
            return;
        }
        if (messageObject.type == MessageObject.TYPE_STORY_MENTION) {
            TL_stories.StoryItem storyItem =  messageObject.messageOwner.media.storyItem;
            storyItem.dialogId = DialogObject.getPeerDialogId(messageObject.messageOwner.media.peer);
            storyItem.messageId = messageObject.getId();
            open(fragment.getContext(), messageObject.messageOwner.media.storyItem, StoriesListPlaceProvider.of(recyclerListView));
        }
    }

    public void doOnAnimationReady(Runnable runnable) {
        if (runnable != null) {
            doOnAnimationReadyRunnables.add(runnable);
        }
    }

    private boolean canReceiveWindowNotification(View window, int generation, int account) {
        return window != null && window == windowView && generation == viewerGeneration
                && account == currentAccount && isShowing && !isClosed && storiesViewPager != null;
    }

    private final class WindowNotificationObserver implements NotificationCenter.NotificationCenterDelegate {
        private final View window;
        private final int account, generation;
        private boolean registered;

        private WindowNotificationObserver(View window, int account, int generation) {
            this.window = window;
            this.account = account;
            this.generation = generation;
        }

        private void attach() {
            if (registered) return;
            registered = true;
            for (int id : WINDOW_NOTIFICATIONS) NotificationCenter.getInstance(account).addWeakObserver(this, id);
        }

        private void detach() {
            if (!registered) return;
            registered = false;
            for (int id : WINDOW_NOTIFICATIONS) NotificationCenter.getInstance(account).removeObserver(this, id);
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (registered && windowNotificationObserver == this && account == this.account
                    && canReceiveWindowNotification(window, generation, account)) {
                StoryViewer.this.didReceivedNotification(id, account, args);
            }
        }
    }

    private void attachWindowNotifications(View window) {
        if (window != windowView || window == null) return;
        WindowNotificationObserver observer = windowNotificationObserver;
        if (observer != null && observer.window == window && observer.account == currentAccount
                && observer.generation == viewerGeneration) return;
        if (observer != null) observer.detach();
        observer = new WindowNotificationObserver(window, currentAccount, viewerGeneration);
        windowNotificationObserver = observer;
        observer.attach();
    }

    private void detachWindowNotifications(View window) {
        WindowNotificationObserver observer = windowNotificationObserver;
        if (observer == null || observer.window != window) return;
        windowNotificationObserver = null;
        observer.detach();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (!canReceiveWindowNotification(windowView, viewerGeneration, account)) return;
        if (id == NotificationCenter.storiesListUpdated) {
            StoriesController.StoriesList list = (StoriesController.StoriesList) args[0];
            if (storiesList == list) {
                PeerStoriesView peerStoriesView = getCurrentPeerView();
                storiesViewPager.setDays(storiesList.dialogId, storiesList.getDays(), currentAccount);
                if (selfStoryViewsView != null) {
                    TL_stories.StoryItem currentSelectedStory = selfStoryViewsView.getSelectedStory();
                    ArrayList<TL_stories.StoryItem> storyItems = new ArrayList<>();
                    int selectedPosition = 0;
                    for (int i = 0; i < storiesList.messageObjects.size(); i++) {
                        if (currentSelectedStory != null && currentSelectedStory.id == storiesList.messageObjects.get(i).storyItem.id) {
                            selectedPosition = i;
                        }
                        storyItems.add(storiesList.messageObjects.get(i).storyItem);
                    }
                    selfStoryViewsView.setItems(storiesList.dialogId, storyItems, selectedPosition);
                }
            }
        } else if (id == NotificationCenter.storiesUpdated) {
            if (placeProvider instanceof StoriesListPlaceProvider) {
                StoriesListPlaceProvider storiesListPlaceProvider = (StoriesListPlaceProvider) placeProvider;
                if (!storiesListPlaceProvider.hasPaginationParams || storiesListPlaceProvider.onlySelfStories) {
                    return;
                }
                StoriesController storiesController = MessagesController.getInstance(currentAccount).getStoriesController();
                ArrayList<TL_stories.PeerStories> allStories = storiesListPlaceProvider.hiddedStories ? storiesController.getHiddenList() : storiesController.getDialogListStories();
                boolean changed = false;
                ArrayList<Long> dialogs = storiesViewPager.getDialogIds();
                for (int i = 0; i < allStories.size(); i++) {
                    TL_stories.PeerStories userStories = allStories.get(i);
                    long dialogId = DialogObject.getPeerDialogId(userStories.peer);
                    if (storiesListPlaceProvider.onlyUnreadStories && !storiesController.hasUnreadStories(dialogId)) {
                        continue;
                    }
                    if (!dialogs.contains(dialogId)) {
                        dialogs.add(dialogId);
                        changed = true;
                    }
                }
                if (changed) {
                    storiesViewPager.getAdapter().notifyDataSetChanged();
                }
            }
            if (selfStoryViewsView != null) {
                selfStoryViewsView.selfStoriesPreviewView.update();
            }
        } else if (id == NotificationCenter.openArticle || id == NotificationCenter.articleClosed) {
            updatePlayingMode();
            if (id == NotificationCenter.openArticle) {
                if (playerHolder != null) {
                    playerSavedPosition = playerHolder.currentPosition;
                    playerHolder.release(null);
                    playerHolder = null;
                } else {
                    playerSavedPosition = 0;
                }
            } else if (!paused) {
                PeerStoriesView peerView = getCurrentPeerView();
                if (peerView != null) {
                    getCurrentPeerView().updatePosition();
                }
            }
        } else if (id == NotificationCenter.storyDeleted) {
            final long dialogId = (long) args[0];
            final int storyId = (int) args[1];
            if (singleStory != null && singleStory.dialogId == dialogId && singleStory.id == storyId) {
                singleStoryDeleted = true;
            }
        }
    }

    public void saveDraft(long dialogId, TL_stories.StoryItem storyItem, CharSequence text) {
        if (dialogId == 0 || storyItem == null) {
            return;
        }
        replyDrafts.put(draftHash(dialogId, storyItem), text);
    }

    public CharSequence getDraft(long dialogId, TL_stories.StoryItem storyItem) {
        if (dialogId == 0 || storyItem == null) {
            return "";
        }
        return replyDrafts.get(draftHash(dialogId, storyItem), "");
    }

    public void clearDraft(long dialogId, TL_stories.StoryItem storyItem) {
        if (dialogId == 0 || storyItem == null) {
            return;
        }
        replyDrafts.remove(draftHash(dialogId, storyItem));
    }

    private long draftHash(long dialogId, TL_stories.StoryItem oldStoryItem) {
        return dialogId + (dialogId >> 16) + ((long) oldStoryItem.id << 16);
    }

    public void onResume() {
        paused = false;
        if (!ArticleViewer.getInstance().isVisible()) {
            PeerStoriesView peerView = getCurrentPeerView();
            if (peerView != null) {
                getCurrentPeerView().updatePosition();
            }
        }
        if (storiesIntro != null) {
            storiesIntro.startAnimation(false);
        }
    }

    private void releaseLivePlayer() {
        final LivePlayer player = livePlayer;
        final boolean keep = LiveStoryPipContent.keepsPlayer(player);
        LiveStoryPipContent.onPrimaryGone(this);
        livePlayer = null;
        ++livePlayerGeneration;
        if (player == null || keep || player.destroyed) return;
        final boolean ownsSink = liveView != null && liveView.isAttachedTo(player);
        if (player.outgoing || player == LivePlayer.recording) {
            if (ownsSink) player.clearDisplay();
        } else if (ownsSink || (player instanceof RtcLivePlayer && ((RtcLivePlayer) player).getDisplaySink() == null || player instanceof RtmpLivePlayer && ((RtmpLivePlayer) player).getVideoOutput() == null)) {
            player.destroy();
        }
    }

    private void releasePreparedPlayers() {
        for (int i = 0; i < preparedPlayers.size(); i++) {
            preparedPlayers.get(i).release(null);
        }
        preparedPlayers.clear();
    }

    public void onPause() {
        paused = true;
        releasePreparedPlayers();
        if (playerHolder != null) {
            playerHolder.release(null);
            playerHolder = null;
        }
        if (!LiveStoryPipContent.keepsPlayer(livePlayer)) {
            if (liveView != null) {
                liveView.setScope(0, null);
            }
            releaseLivePlayer();
        }
        if (storiesIntro != null) {
            storiesIntro.stopAnimation();
        }
    }

    public interface PlaceProvider {
        boolean findView(long dialogId, int messageId, int storyId, int type, TransitionViewHolder holder);

        default void preLayout(long currentDialogId, int messageId, Runnable o) {
            o.run();
        }

        default void loadNext(boolean forward) {

        }
    }

    public interface HolderDrawAbove {
        void draw(Canvas canvas, RectF bounds, float alpha, boolean opening);
    }

    public interface HolderClip {
        void clip(Canvas canvas, RectF bounds, float alpha, boolean opening);
    }

    public static class TransitionViewHolder {
        public View view;
        public ImageReceiver avatarImage;
        public ImageReceiver storyImage;
        public RadialProgress radialProgressUpload;
        public HolderDrawAbove drawAbove;
        public HolderClip drawClip;
        public View clipParent;
        public float clipTop;
        public float clipBottom;
        public Paint bgPaint;
        public float alpha = 1;
        public boolean isLive;
        public ImageReceiver crossfadeToAvatarImage;
        public StoriesUtilities.AvatarStoryParams params;
        public boolean checkParentScale;
        public int storyId;

        public Integer getAvatarImageRoundRadius() {
            if (avatarImage != null) {
                float scale = 1f;
                if (checkParentScale && view != null && view.getParent() != null) {
                    scale = ((ViewGroup) (view.getParent())).getScaleY();
                }
                return (int) (avatarImage.getRoundRadius()[0] * scale);
            }
            return null;
        }

        public void clear() {
            view = null;
            params = null;
            avatarImage = null;
            storyImage = null;
            drawAbove = null;
            drawClip = null;
            clipParent = null;
            radialProgressUpload = null;
            isLive = false;
            crossfadeToAvatarImage = null;
            checkParentScale = false;
            clipTop = 0;
            clipBottom = 0;
            storyId = 0;
            bgPaint = null;
            alpha = 1;
        }
    }

    public class VideoPlayerHolder extends VideoPlayerHolderBase {

        boolean logBuffering;
        private volatile PeerStoriesView.VideoPlayerSharedScope boundScope;
        private volatile Uri boundUri;
        private volatile long bindingGeneration;

        public VideoPlayerHolder(int account, SurfaceView surfaceView, TextureView textureView) {
            super(account);
            if (USE_SURFACE_VIEW) {
                with(surfaceView);
            } else {
                with(textureView);
            }
        }

        void bindScope(PeerStoriesView.VideoPlayerSharedScope scope) {
            Uri newUri = uri;
            boolean mediaChanged = boundUri == null ? newUri != null : !boundUri.equals(newUri);
            boundScope = scope;
            boundUri = newUri;
            if (mediaChanged) {
                bindingGeneration++;
            }
        }


        @Override
        public boolean needRepeat() {
            return isCaptionPartVisible;
        }

        @Override
        protected long getRenderedFrameToken() {
            return bindingGeneration;
        }

        @Override
        protected boolean isRenderedFrameTokenValid(long frameToken) {
            return frameToken == bindingGeneration;
        }

        @Override
        public void onRenderedFirstFrame(long frameToken) {
            PeerStoriesView.VideoPlayerSharedScope scope = boundScope;
            if (frameToken != bindingGeneration || scope == null || currentPlayerScope != scope || scope.player != this || released) {
                return;
            }
            firstFrameRendered = scope.firstFrameRendered = true;
            scope.invalidate();
            if (surfaceView != null) {
                prepareStub();
            }
        }

        @Override
        public void onStateChanged(boolean playWhenReady, int playbackState) {
            if (playbackState == ExoPlayer.STATE_READY || playbackState == ExoPlayer.STATE_BUFFERING) {
                if (firstFrameRendered && playbackState == ExoPlayer.STATE_BUFFERING) {
                    logBuffering = true;
                    AndroidUtilities.runOnUIThread(() -> {
                        final PeerStoriesView storiesView = getCurrentPeerView();
                        if (storiesView != null && storiesView.currentStory.storyItem != null) {
                            FileLog.d("StoryViewer displayed story buffering dialogId=" + storiesView.getCurrentPeer() + " storyId=" + storiesView.currentStory.storyItem.id);
                        }
                    });
                }
                if (logBuffering && playbackState == ExoPlayer.STATE_READY) {
                    logBuffering = false;
                    AndroidUtilities.runOnUIThread(() -> {
                        final PeerStoriesView storiesView = getCurrentPeerView();
                        if (storiesView != null && storiesView.currentStory.storyItem != null) {
                            FileLog.d("StoryViewer displayed story playing dialogId=" + storiesView.getCurrentPeer() + " storyId=" + storiesView.currentStory.storyItem.id);
                        }
                    });
                }
            }
        }
    }

    public void switchToPip() {
        if (livePlayer == null || fragment == null || liveView == null) {
            return;
        }
        final LivePlayer player = livePlayer;
        final int generation = livePlayerGeneration;
        final Activity activity = AndroidUtilities.findActivity(fragment.getContext());
        if (activity != null && LiveStoryPipContent.openFloating(activity, this, player, liveView.getBitmap())) {
            if (livePlayer != player || livePlayerGeneration != generation || currentAccount != player.currentAccount) return;
            livePlayer = null;
            ++livePlayerGeneration;
            if (currentPlayerScope != null && currentPlayerScope.livePlayer == player) {
                currentPlayerScope.livePlayer = null;
            }
            liveView.setScope(0, null);
            dismiss();
        }
    }
}
