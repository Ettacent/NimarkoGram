/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import app.nimarkogram.messenger.icons.ControlIconStyle;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.messenger.utils.Choreographer60FpsContent;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Stories.recorder.FlashViews;
import org.telegram.utils.recorder.round.RoundVideoSession;
import org.telegram.utils.roundvideo.RoundVideoDualLayout;
import org.telegram.utils.roundvideo.RoundVideoShapes;
import org.telegram.utils.settings.SharedSettings;
import app.nimarkogram.messenger.AppConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;

/** Telegram UI adapter for the standalone Camera2 round-video session. */
public final class InstantCameraView2 extends InstantCameraViewBase {

    private static final long MINIMUM_DURATION_MS = 800L;
    private static final float ZOOM_GESTURE_EFFORT = 1.5f;
    private static final int SWITCH_PREVIEW_BITMAP_SIZE = 180;
    private static final long UI_FRAME_FALLBACK_DELAY_NS = 70_000_000L;

    private static final long CAMERA_FLIP_MINIMUM_DURATION_MS = 580L;
    private final Delegate delegate;
    private final Theme.ResourcesProvider resourcesProvider;
    private final int currentAccount = UserConfig.selectedAccount;
    private final int recordingGuid;
    private final boolean secretChat;
    private boolean plainRound;
    private boolean allowMetadata;
    private boolean allowDual;
    private final View parentView;
    private final CameraContainer cameraContainer;
    private final RoundVideoProgressView progressView;
    private final FrameLayout previewContainer;
    private final TextureView textureView;
    private final BackupImageView textureOverlayView;
    private final LinearLayout buttonsLayout;
    private final FlashViews.ImageViewInvertable switchCameraButton;
    private final FlashViews.ImageViewInvertable flashButton;
    private final ImageView muteImageView;
    private final int[] screenPosition = new int[2];
    private final Matrix previewBitmapMatrix = new Matrix();
    private final float[] previewBitmapMatrixValues = new float[9];
    private final Paint previewBitmapPaint = new Paint(
            Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG
    );

    private final int[] anchorLoc = new int[2];
    private final VideoMessageGlyph flipGlyph, flashGlyph;

    private RoundVideoSession session;
    private Object sessionToken;
    private Object audioFocusToken;
    private long audioFocusGeneration = -1;
    private Object interruptedRecording;
    private final Runnable pauseForInterruption = this::interruptRecording;
    private RoundVideoSession.OutputResolution activeOutputResolution;
    private RoundVideoSession.StateInfo stateInfo;
    private RoundVideoSession.CameraCapabilities capabilities;
    private TelegramRoundVideoUpload upload;
    private VideoEditedInfo videoEditedInfo;
    private SendOptions pendingSend;
    private ScheduledSend scheduledSend;
    private boolean finishRequested;
    private boolean sendDetached;
    private AnimatorSet visibilityAnimator;
    private ValueAnimator zoomResetAnimator;
    private ValueAnimator cameraFlipAnimator;
    private boolean startedNotificationSent;
    private boolean stopNotificationSent;
    private boolean muted;
    private boolean sent;
    private boolean opened;
    private int decidedSize, decidedTop, decidedWidth, decidedHeight;
    private boolean setVisibilityFromPause;
    private boolean drawInitialPlaceholder;
    private boolean cameraFlipInProgress;
    private boolean cameraFlipSessionReady;
    private boolean cameraFlipFirstFrameReady;
    private boolean cameraFlipAnimationCompleted;
    private long cameraFlipStartedRealtimeMs;
    private int cameraFlipGeneration;
    private Bitmap lastBitmap;
    private long lastVisibleDurationMs;
    private float panTranslationY;
    private float animationTranslationY;
    private float pinchStartDistance;
    private float zoomProgress;
    private int zoomPointerId1 = -1;
    private int zoomPointerId2 = -1;
    private boolean pinchZoomActive;
    private boolean heavyOperationsStopped;
    private int textureViewSize;
    private long lastPreviewUiFrameRealtimeNs;
    private boolean recordingUiFallbackRegistered;
    private boolean handlingPreviewTextureInvalidate;

    private final Runnable recordingUiFallback = () -> {
        if (!isRecordingState()) return;
        long nowNs = SystemClock.elapsedRealtimeNanos();
        if (lastPreviewUiFrameRealtimeNs == 0L
                || nowNs - lastPreviewUiFrameRealtimeNs >= UI_FRAME_FALLBACK_DELAY_NS) {
            updateRecordingUiFrame();
        }
    };

    public InstantCameraView2(
            Context context,
            Delegate delegate,
            Theme.ResourcesProvider resourcesProvider,
            boolean isNewDesign
    ) {
        super(context);
        this.delegate = delegate;
        this.resourcesProvider = resourcesProvider;
        recordingGuid = delegate.getClassGuid();
        secretChat = delegate.isSecretChat();
        updatePlainRound();
        parentView = delegate.getFragmentView();
        setWillNotDraw(false);

        frontLight = new View(context);
        frontLight.setBackgroundColor(0xFFFFF9ED);
        frontLight.setAlpha(0f);
        ChatActivityEnterView.vmIslandFlashK = 0f;
        addView(frontLight, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        cameraContainer = new CameraContainer(context);
        progressView = new RoundVideoProgressView(context);
        previewContainer = new FrameLayout(context) {
            @Override
            protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                drawPipExit(canvas);
            }

            @Override
            protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
                final float[] flight = cameraContainer.flightOutline();
                final float[] radii = flight != null ? flight : shownShapeRadii;
                if (child == textureView && child.getWidth() > 0) {
                    final boolean live = !textureShowsFile();
                    if (!live && session != null && session.isPreviewComposed()) return super.drawChild(canvas, child, drawingTime);
                    if (live && session != null && session.isShapeTurning()) return super.drawChild(canvas, child, drawingTime);
                    if (live && glCutsAll()) return super.drawChild(canvas, child, drawingTime);
                    final float w = child.getWidth(), h = child.getHeight(), l = child.getLeft(), t = child.getTop();
                    final float[] clipRadii = live || flight != null ? radii : null;
                    shapeClip.rewind();
                    if (clipRadii != null) RoundVideoShapes.outline(shapeClip, clipRadii, l + w / 2f, t + h / 2f, w / 2f);
                    else shapeClip.addCircle(l + w / 2f, t + h / 2f, w / 2f, Path.Direction.CW);
                    if (live && (pipK > 0.001f || swapK > 0.001f) && pipShownR > 0f) {
                        pipClip.rewind();
                        pipClip.addCircle(l + pipShownX * w, t + (pipShownY + pipShownR * 0.06f) * h, pipShownR * 1.10f * w, Path.Direction.CW);
                        pipClip.addCircle(l + pipShownX * w, t + pipShownY * h, pipShownR * w + 1f, Path.Direction.CW);
                        shapeClip.op(pipClip, Path.Op.UNION);
                    }
                    canvas.save();
                    canvas.clipPath(shapeClip);
                    final boolean r = super.drawChild(canvas, child, drawingTime);
                    canvas.restore();
                    return r;
                }
                if (radii == null || child.getWidth() == 0 || child != textureOverlayView) {
                    return super.drawChild(canvas, child, drawingTime);
                }
                RoundVideoShapes.outline(shapeClip, radii,
                        child.getLeft() + child.getWidth() / 2f, child.getTop() + child.getHeight() / 2f, child.getWidth() / 2f);
                canvas.save();
                canvas.clipPath(shapeClip);
                final boolean r = super.drawChild(canvas, child, drawingTime);
                canvas.restore();
                return r;
            }
        };
        textureView = createTextureView(context);
        previewContainer.addView(textureView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT,
                Gravity.FILL
        ));
        Paint placeholderDimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        placeholderDimPaint.setColor(Color.argb(40, 0, 0, 0));
        textureOverlayView = new BackupImageView(context) {
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                if (!drawInitialPlaceholder) return;
                final float radius = shownShapeRadii != null ? 0f : Math.min(getWidth(), getHeight()) * 0.5f;
                AndroidUtilities.rectTmp.set(0, 0, getWidth(), getHeight());
                canvas.drawRoundRect(AndroidUtilities.rectTmp, radius, radius, placeholderDimPaint);
            }
        };
        textureOverlayView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View target, Outline outline) {
                if (shownShapeRadii != null) {
                    outline.setRect(0, 0, target.getWidth(), target.getHeight());
                    return;
                }
                outline.setOval(0, 0, target.getWidth(), target.getHeight());
            }
        });
        textureOverlayView.setClipToOutline(true);
        previewContainer.addView(textureOverlayView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT,
                Gravity.FILL
        ));
        zoomDial = new VideoMessageZoomDial(context);
        zoomDial.setListener(this::zoomTo);
        previewContainer.addView(zoomDial, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        progressView.addView(previewContainer, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT,
                Gravity.FILL,
                CONTAINER_INSET,
                CONTAINER_INSET,
                CONTAINER_INSET,
                CONTAINER_INSET
        ));
        progressView.setArcInset(dp(CONTAINER_INSET));
        progressView.setDayTheme(resourcesProvider == null || !resourcesProvider.isDark());
        cameraContainer.addView(progressView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.MATCH_PARENT,
                Gravity.FILL
        ));
        addView(cameraContainer, new LayoutParams(
                AndroidUtilities.roundPlayingMessageSize,
                AndroidUtilities.roundPlayingMessageSize,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        ));
        genieView = new VideoMessageGenieView(context);
        genieView.mouthShift = () -> !Float.isNaN(closeMouthShift) ? closeMouthShift : delegate != null ? delegate.getRecordButtonSlide() : 0f;
        addView(genieView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));

        buttonsLayout = new LinearLayout(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && !cameraControlsActive()) return false;
                return super.dispatchTouchEvent(event);
            }

            @Override
            public void setAlpha(float alpha) {
                super.setAlpha(alpha);
                if (shapeIsland != null) shapeIsland.setAlpha(alpha * shapeOpacity);
            }
        };
        buttonsLayout.setOrientation(LinearLayout.HORIZONTAL);
        buttonsLayout.setClipChildren(false);
        buttonsLayout.setClipToPadding(false);
        addView(buttonsLayout, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT,
                ISLAND + 6,
                Gravity.LEFT | Gravity.TOP
        ));

        switchCameraButton = new FlashViews.ImageViewInvertable(context);
        switchCameraButton.setScaleType(ImageView.ScaleType.CENTER);
        switchCameraButton.setContentDescription(
                LocaleController.getString(R.string.AccDescrSwitchCamera)
        );
        switchCameraButton.setOnClickListener(v -> {
            if (canTapIsland(v)) switchCamera();
        });

        flashButton = new FlashViews.ImageViewInvertable(context);
        flashButton.setScaleType(ImageView.ScaleType.CENTER);
        flashButton.setOnClickListener(v -> {
            if (canTapIsland(v)) toggleFlash();
        });
        flashButton.setOnLongClickListener(v -> flashTouchDown && canTapIsland(v) && startFlashLevel());
        flashButton.setOnTouchListener((v, e) -> handleFlashLevelTouch(e));
        final int island = ISLAND + 6;
        buttonsLayout.addView(flashButton, LayoutHelper.createLinear(island, island));
        buttonsLayout.addView(switchCameraButton, LayoutHelper.createLinear(island, island, ROW_GAP - 6, 0, 0, 0));
        dualIcon = new VideoMessageDualIcon();
        dualIcon.setIslandRadius(dp(ISLAND / 2f));
        if (resourcesProvider != null && resourcesProvider.isDark()) dualIcon.setColors(0xFFD0D0D0, 0xFF2C9BF0);
        dualButton = new ImageView(context) {
            @Override
            public boolean hasOverlappingRendering() {
                return isEnabled();
            }
        };
        dualButton.setScaleType(ImageView.ScaleType.CENTER);
        dualButton.setImageDrawable(dualIcon);
        dualButton.setContentDescription(LocaleController.getString(R.string.AccDescrDualCameraOff));
        setDualEnabled(false, false);
        dualButton.setOnClickListener(v -> {
            if (canTapIsland(v)) toggleDual();
        });
        buttonsLayout.addView(dualButton, LayoutHelper.createLinear(island, island, ROW_GAP - 6, 0, 0, 0));
        shapeIsland = new VideoMessageShapeIsland(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                        && (plainRound || !cameraControlsActive() || getAlpha() <= 0.01f)) return false;
                return super.dispatchTouchEvent(event);
            }
        };
        if (resourcesProvider != null && resourcesProvider.isDark()) shapeIsland.setColors(0xFFD0D0D0, 0xFFF2F2F2);
        currentShape = plainRound ? RoundVideoShapes.CIRCLE : preferredShape();
        shapeIsland.setVisibility(plainRound ? GONE : VISIBLE);
        shapeIsland.setSelected(currentShape);
        shapeIsland.setListener(new VideoMessageShapeIsland.Listener() {
            @Override
            public void onShapeSelected(int shape) {
                if (plainRound || !canChangeRecording() || !rowShown || lockGateK <= 0f) {
                    shapeIsland.setSelected(currentShape);
                    return;
                }
                currentShape = shape;
                if (session != null) session.setDisplayShape(shape);
                setPreferredShape(shape);
                startShapeMorph();
            }

            @Override
            public void onWidthChanged(float widthPx) {
                positionShapes(widthPx);
            }
        });
        addView(shapeIsland, LayoutHelper.createFrame(VideoMessageShapeIsland.OPEN_DP + 6, ISLAND + 6, Gravity.LEFT | Gravity.TOP));

        flipGlyph = new VideoMessageGlyph(VideoMessageGlyph.FLIP);
        flipGlyph.setFrameDriven(true);
        switchCameraButton.setImageDrawable(flipGlyph);
        flashGlyph = new VideoMessageGlyph(VideoMessageGlyph.FLASH);
        flashGlyph.setOff(true, false);
        flashButton.setImageDrawable(flashGlyph);
        updateFlashIcon();

        if (isNewDesign && resourcesProvider != null && !resourcesProvider.isDark()) {
            switchCameraButton.setInvert(0.75f);
            flashButton.setInvert(0.75f);
        }

        muteImageView = new ImageView(context);
        muteImageView.setScaleType(ImageView.ScaleType.CENTER);
        MediaControlIconHelper.setImageResource(muteImageView, R.drawable.video_mute);
        muteImageView.setAlpha(0f);
        addView(muteImageView, LayoutHelper.createFrame(48, 48, Gravity.CENTER));

        textureView.setOnTouchListener(this::handleZoomTouch);
        super.setVisibility(INVISIBLE);
    }

    @Override
    public void setButtonsBackground(
            BlurredBackgroundDrawableViewFactory factory,
            BlurredBackgroundColorProvider colorProvider
    ) {
        final boolean dark = resourcesProvider != null && resourcesProvider.isDark();
        final BlurredBackgroundColorProvider base = colorProvider;
        colorProvider = new BlurredBackgroundColorProvider() {
            @Override public int getShadowColor() { return base.getShadowColor(); }
            @Override public int getBackgroundColor() {
                return ColorUtils.blendARGB(ChatActivityEnterView.vmIslandSurface(base.getBackgroundColor(), dark), dark ? ChatActivityEnterView.VM_FLASH_NIGHT : ChatActivityEnterView.VM_FLASH_DAY, frontLight.getAlpha());
            }
            @Override public int getStrokeColorTop() { final int c = base.getStrokeColorTop(); return Color.alpha(c) != 0 ? c : dark ? 0x1FFFFFFF : 0x4DFFFFFF; }
            @Override public int getStrokeColorBottom() { final int c = base.getStrokeColorBottom(); return Color.alpha(c) != 0 ? c : dark ? 0x12FFFFFF : 0x2EFFFFFF; }
            @Override public int getOutlineColor() { return dark ? 0x24FFFFFF : 0x17000000; }
            @Override public float getOutlineWidth() { return Math.max(1f, AndroidUtilities.dpf2(.5f)); }
        };
        shapeGlass = factory.create(shapeIsland, colorProvider);
        shapeGlass.setPadding(0);
        shapeIsland.setGlass(shapeGlass);
        for (View button : new View[]{flashButton, switchCameraButton, dualButton}) {
            BlurredBackgroundDrawable island = factory.create(button, colorProvider);
            island.setPadding(dp(3));
            island.setRadius(dp(ISLAND / 2f));
            button.setBackground(island);
        }
    }

    @Override
    public void setInternalPadding(int padding) {
        setPadding(0, 0, 0, padding);
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        buttonsLayout.setAlpha(0f);
        ChatActivityEnterView.vmCameraRow = new WeakReference<>(buttonsLayout);
        cameraContainer.setAlpha(0f);
        cameraContainer.setScaleX(setVisibilityFromPause ? 1f : 0.1f);
        cameraContainer.setScaleY(setVisibilityFromPause ? 1f : 0.1f);
        cameraContainer.setTranslationX(0f);
        muteImageView.setAlpha(0f);
        muteImageView.setScaleX(1f);
        muteImageView.setScaleY(1f);
        progressView.getPaint().setAlpha(0);
        try {
            Activity activity = (Activity) getContext();
            if (visibility == VISIBLE) {
                activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            } else {
                activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void stopDisplayGestures() {
        removeCallbacks(pipTick);
        removeCallbacks(shapeTick);
        shapeLoopPosted = pipLoopPosted = pipDown = pipDragging = false;
        if (pipVelocity != null) {
            pipVelocity.recycle();
            pipVelocity = null;
        }
    }

    private void restoreWindow() {
        stopDisplayGestures();
        resetShapeOptions();
        setShapeOpacity(0f, 0, 0);
        cancelFlashGesture();
        setDisplayRate(false);
        watchWindowFrames(false);
        clearFrontLight();
        if (cameraWindow != null) {
            cameraWindow.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            cameraWindow = null;
        }
    }

    @Override
    protected boolean needsRecorderReplacement() {
        return session == null && scheduledSend == null && !isUsingCamera2Implementation();
    }

    @Override
    public void destroy(boolean async) {
        setLockGate(false, false);
        restoreWindow();
        if (scheduledSend != null) {
            discardScheduledSend(scheduledSend, false, 6);
            return;
        }
        final Object token = sessionToken;
        final boolean finishingSend = isSendFinishing();
        if (!finishingSend) sessionToken = null;
        setRecordingUiFrameClockActive(false);
        cancelCameraFlipAnimation();
        if (zoomResetAnimator != null) zoomResetAnimator.cancel();
        if (zoomDialAnimator != null) zoomDialAnimator.cancel();
        removeCallbacks(dualAfterZoom);
        if (session != null && finishingSend) {
            sendDetached = true;
            session.release();
        } else if (session != null) {
            session.release();
            session = null;
        }
        if (upload != null && !sendDetached) {
            upload.release(!sent);
            upload = null;
        }
        clearFrontLight();
        dispatchRecordingUiFrameClockActive(false);
        releaseAudioFocus(token);
        startHeavyOperations();
    }

    @Override
    public void togglePause() {
        if (session == null || stateInfo == null || recordingToken() == null) return;
        final RoundVideoSession.State state = stateInfo.getState();
        if (state == RoundVideoSession.State.RECORDING) {
            pauseForPreview();
        } else if (state == RoundVideoSession.State.STARTING || state == RoundVideoSession.State.RESUMING) {
            if (session.pauseWhenRecordingStarts()) postRecordStopped(2);
        } else if (state == RoundVideoSession.State.PREVIEWING) {
            if (!MediaController.getInstance().canResumeRoundRecording(audioFocusGeneration)) return;
            final Object token = sessionToken;
            Bitmap frozen = null;
            if (textureView.isAvailable()) {
                try {
                    final int side = Math.min(textureView.getWidth(), dp(240));
                    if (side > 0) frozen = textureView.getBitmap(side, side);
                } catch (Throwable ignore) {
                }
            }
            if (!session.resumeRecording() || sessionToken != token) {
                if (frozen != null) frozen.recycle();
                return;
            }
            if (frozen != null) {
                textureOverlayView.animate().cancel();
                textureOverlayView.setImageBitmap(frozen);
                textureOverlayView.setAlpha(1f);
                resumeBridgeVisible = true;
            }
            videoEditedInfo = null;
            stopNotificationSent = false;
            resumingFromPreview = true;
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.recordResumed, recordingGuid);
            if (sessionToken != token || stateInfo == null) return;
            dispatchRecordingUiFrameClockActive(true);
            dispatchRecordingUiFrame(stateInfo.getRecordedDurationMs());
        }
    }

    private boolean resumingFromPreview;
    private boolean resumeBridgeVisible;

    private void hideResumeBridge(boolean animated) {
        if (!resumeBridgeVisible) return;
        resumeBridgeVisible = false;
        textureOverlayView.animate().cancel();
        if (animated && ControlIconStyle.animationsEnabled()) {
            textureOverlayView.animate().alpha(0f).setStartDelay(0).setDuration(100L).setInterpolator(CubicBezierInterpolator.EASE_BOTH).start();
        } else {
            textureOverlayView.setAlpha(0f);
        }
    }

    private boolean textureShowsFile() {
        if (stateInfo == null) return false;
        final RoundVideoSession.State state = stateInfo.getState();
        return state == RoundVideoSession.State.PREVIEWING && previewFrameShown || resumingFromPreview
                && (state == RoundVideoSession.State.RESUMING || state == RoundVideoSession.State.STARTING);
    }

    private boolean previewFrameShown;
    private boolean previewFrameReported, previewTextureUpdated;

    private void onPreviewFrame(boolean reported) {
        if (previewFrameShown || stateInfo == null || stateInfo.getState() != RoundVideoSession.State.PREVIEWING) return;
        if (reported) previewFrameReported = true;
        else previewTextureUpdated = true;
        if (previewFrameReported && previewTextureUpdated) {
            previewFrameShown = true;
            previewContainer.invalidate();
        }
    }

    @Override
    public boolean isPaused() {
        return stateInfo != null && (
                stateInfo.getState() == RoundVideoSession.State.PAUSING
                        || stateInfo.getState() == RoundVideoSession.State.PREVIEWING
                        || stateInfo.getState() == RoundVideoSession.State.RESUMING
        );
    }

    @Override
    public void showCamera(boolean fromPaused) {
        openCamera(fromPaused, null);
    }

    @Override
    public void startWithCamera(RoundVideoSession.CameraFacing selectedCamera) {
        openCamera(false, selectedCamera);
    }

    private void openCamera(boolean fromPaused, RoundVideoSession.CameraFacing selectedCamera) {
        if (session != null) {
            if (!closing) return;
            closeGen++;
            if (genieView != null) genieView.stop();
            dust = null;
            if (visibilityAnimator != null) {
                visibilityAnimator.removeAllListeners();
                visibilityAnimator.cancel();
            }
            hideCamera(true);
            if (session != null) return;
        }
        closing = false;
        buttonsLayout.animate().cancel();
        final boolean animateButtons = ControlIconStyle.animationsEnabled();
        for (int i = 0; i < buttonsLayout.getChildCount(); ++i) {
            final View button = buttonsLayout.getChildAt(i);
            button.setFocusable(true);
            if (animateButtons && button.getStateListAnimator() == null) {
                ScaleStateListAnimator.apply(button, .08f, 1.4f);
            } else if (!animateButtons) {
                ScaleStateListAnimator.reset(button);
            }
        }
        app.nimarkogram.messenger.utils.VibrateUtils.applyPreference(flashButton);
        decidedSize = 0;
        genieLayoutWaited = false;
        closeMouthShift = Float.NaN;
        Activity activity = delegate.getParentActivity();
        if (activity == null) activity = AndroidUtilities.findActivity(getContext());
        cameraWindow = activity != null && !activity.isFinishing() && !activity.isDestroyed() ? activity.getWindow() : null;
        setDisplayRate(true);
        watchWindowFrames(true);
        final Object token = sessionToken = new Object();
        stateInfo = null;
        capabilities = null;
        resumingFromPreview = false;
        shapeCloseGesture = shapeOptionsShown = false;
        cancelledFromPreview = cancelledBySlide = false;
        setVisibilityFromPause = fromPaused;
        setVisibility(VISIBLE);
        progressView.getPaint().setAlpha(255);
        sent = false;
        muted = false;
        pendingSend = null;
        finishRequested = false;
        startedNotificationSent = false;
        stopNotificationSent = false;
        lastVisibleDurationMs = 0L;
        progressView.setProgress(0f);
        showInitialPlaceholder();
        updatePlainRound();
        upload = new TelegramRoundVideoUpload(currentAccount, secretChat);
        activeOutputResolution = SharedSettings.roundVideoOutputResolution.get();
        session = new RoundVideoSession.Builder(getContext(), textureView)
                .setOutputDirectory(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE))
                .setInitialFacing(switch (SharedSettings.roundVideoStartCamera.get()) {
                    case FRONT -> RoundVideoSession.CameraFacing.FRONT;
                    case REAR -> RoundVideoSession.CameraFacing.BACK;
                    case ASK -> selectedCamera != null ? selectedCamera : SharedSettings.roundVideoLastCamera.get();
                    case LAST_USED -> SharedSettings.roundVideoLastCamera.get();
                })
                .setOutputResolution(activeOutputResolution)
                .setVideoBitrate(SharedSettings.roundVideoVideoBitrate.get())
                .setCameraResolution(SharedSettings.roundVideoCameraResolution.get())
                .setFrameRate(SharedSettings.roundVideoFrameRate.get())
                .setCompositionEnabled(SharedSettings.roundVideoComposition.get())
                .setAppendOnlyOutput(secretChat)
                .setDisplayMetadataEnabled(allowMetadata)
                .setDualPackingEnabled(allowDual)
                .setListener(new SessionListener(token))
                .setOutputListener(upload)
                .setScreenFlashController(enabled -> {
                    if (sessionToken == token) setScreenFlashEnabled(enabled);
                })
                .build();
        final RoundVideoSession recordingSession = session;
        final MediaController mediaController = MediaController.getInstance();
        final long focusGeneration = mediaController.acquireRecordAudioFocus();
        if (sessionToken != token || session != recordingSession) {
            mediaController.releaseRecordingAudioFocus(focusGeneration);
            return;
        }
        audioFocusToken = token;
        audioFocusGeneration = focusGeneration;
        mediaController.registerRoundRecording(focusGeneration, pauseForInterruption);
        if (!recordingSession.start() || sessionToken != token || session != recordingSession) return;
        cameraContainer.setRotation(0f);
        cameraContainer.setTranslationZ(0f);
        cameraContainer.setTranslationX(0f);
        cameraContainer.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        resetDual();
        zoomRatioShown = 1f;
        zoomDial.setShown(false);
        zoomDial.setRatio(1f);
        currentShape = plainRound ? RoundVideoShapes.CIRCLE : preferredShape();
        session.setDisplayShape(currentShape);
        shapeIsland.setVisibility(plainRound ? GONE : VISIBLE);
        resetShapeOptions();
        shapeIsland.setSelected(currentShape);
        shapeIsland.animate().cancel();
        setShapeOpacity(0f, 0, 0);
        shapeIsland.setScaleX(1f);
        shapeIsland.setScaleY(1f);
        shapeMorphByView = false;
        shapeClipUntil = 0;
        if (currentShape != 0) {
            final float[] p = RoundVideoShapes.profile(currentShape);
            System.arraycopy(p, 0, shapeR, 0, shapeR.length);
            Arrays.fill(shapeV, 0f);
            shapeInit = true;
            session.setShapeRadii(p.clone());
            setShownShape(p.clone());
            setShapeMorphByView(shapeMorphByViewAllowed());
        } else {
            setShownShape(null);
            Arrays.fill(shapeR, 1f);
            Arrays.fill(shapeV, 0f);
            shapeInit = true;
        }
        placeRow();
        rowShown = true;
        sentHidden = false;
        for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
            View child = buttonsLayout.getChildAt(i);
            child.animate().cancel();
            child.setAlpha(1f);
            child.setScaleX(1f);
            child.setScaleY(1f);
            child.setTranslationX(0f);
            child.setTranslationY(0f);
            if (child instanceof ImageView) ((ImageView) child).setImageAlpha(255);
        }
        lockGateK = fromPaused ? 0f : 1f;
        setLockGate(fromPaused, false);
        startAnimation(true, fromPaused);
    }

    @Override
    public void startAnimation(boolean open, boolean fromPaused) {
        final boolean animate = ControlIconStyle.animationsEnabled();
        if (animate && !open && !fromPaused && cancelledFromPreview) {
            final int gen = closeGen;
            postDelayed(() -> {
                if (gen == closeGen) dispatchAnimationState(false, false);
            }, 260);
        } else {
            dispatchAnimationState(open, fromPaused);
        }
        if (visibilityAnimator != null) {
            visibilityAnimator.removeAllListeners();
            visibilityAnimator.cancel();
        }
        MediaController.getInstance().setRoundPipHidden(open);
        if (!animate) {
            opened = open;
            pendingGenieOpen = false;
            if (genieView != null) genieView.stop();
            if (arcRevealAnimator != null) arcRevealAnimator.cancel();
            resetArcFade();
            progressView.setArcReveal(open ? 1f : 0f);
            cameraContainer.setScaleX(1f);
            cameraContainer.setScaleY(1f);
            cameraContainer.setAlpha(open ? 1f : 0f);
            cameraContainer.setTranslationX(0f);
            animationTranslationY = 0f;
            updateTranslationY();
            buttonsLayout.setAlpha(open ? 1f : 0f);
            muteImageView.setAlpha(open && muted ? 1f : 0f);
            if (!open) {
                hideCamera(true);
                if (sessionToken == null) setVisibility(INVISIBLE);
            }
            if (parentView != null) parentView.invalidate();
            return;
        }
        if (!fromPaused && startGenie(open)) return;
        if (open && !opened) {
            cameraContainer.setTranslationX(0f);
            animationTranslationY = fromPaused ? 0f : getMeasuredHeight() * 0.5f;
            updateTranslationY();
        }
        opened = open;
        if (parentView != null) parentView.invalidate();
        float targetTranslationX = !open
                && Math.max(getCurrentDurationMs(), lastVisibleDurationMs) > 300L
                ? dp(24) - getMeasuredWidth() * 0.5f
                : 0f;
        ValueAnimator translationYAnimator = ValueAnimator.ofFloat(
                open ? 1f : 0f,
                open ? 0f : 1f
        );
        translationYAnimator.addUpdateListener(animation -> {
            animationTranslationY = fromPaused
                    ? 0f
                    : getMeasuredHeight() * 0.5f * (float) animation.getAnimatedValue();
            updateTranslationY();
        });
        visibilityAnimator = new AnimatorSet();
        visibilityAnimator.playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, View.ALPHA, open ? 1f : 0f),
                ObjectAnimator.ofFloat(cameraContainer, View.ALPHA, open ? 1f : 0f),
                ObjectAnimator.ofFloat(cameraContainer, View.SCALE_X, open ? 1f : 0.1f),
                ObjectAnimator.ofFloat(cameraContainer, View.SCALE_Y, open ? 1f : 0.1f),
                ObjectAnimator.ofFloat(cameraContainer, View.TRANSLATION_X, targetTranslationX),
                ObjectAnimator.ofFloat(muteImageView, View.ALPHA, muted && open ? 1f : 0f),
                translationYAnimator
        );
        visibilityAnimator.setDuration(180L);
        visibilityAnimator.setInterpolator(new DecelerateInterpolator());
        animateArcReveal(open);
        if (!open) {
            visibilityAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (animation == visibilityAnimator) {
                        hideCamera(true);
                        setVisibilityFromPause = false;
                        setVisibility(INVISIBLE);
                    }
                }
            });
        } else {
            setTranslationX(0f);
        }
        visibilityAnimator.start();
    }

    @Override
    public RectF getCameraRect() {
        textureView.getLocationOnScreen(screenPosition);
        return new RectF(
                screenPosition[0],
                screenPosition[1],
                screenPosition[0] + textureView.getWidth(),
                screenPosition[1] + textureView.getHeight()
        );
    }

    @Override
    public void changeVideoPreviewState(int state, float progress) {
        if (session == null || stateInfo == null
                || stateInfo.getState() != RoundVideoSession.State.PREVIEWING) {
            return;
        }
        applyExternalTrim();
        if (state == 0) {
            session.playPreview();
        } else if (state == 1) {
            session.pausePreview();
        } else if (state == 2) {
            session.seekPreview((long) (progress * stateInfo.getRecordedDurationMs()));
        }
    }

    @Override
    public void send(
            int state,
            boolean notify,
            int scheduleDate,
            int scheduleRepeatPeriod,
            int ttl,
            long effectId,
            long stars
    ) {
        if (session == null || stateInfo == null) return;
        if (state == 3) {
            pauseForPreview();
            return;
        }
        if (state != 1 && state != 4 || pendingSend != null) return;
        final RoundVideoSession sendingSession = session;
        final Object token = sessionToken;
        long duration = getCurrentDurationMs();
        if (duration < MINIMUM_DURATION_MS) {
            NotificationCenter.getInstance(currentAccount).postNotificationName(
                    NotificationCenter.audioRecordTooShort,
                    recordingGuid,
                    true,
                    (int) duration
            );
            cancel(false);
            return;
        }
        final SendOptions options = new SendOptions(
                notify,
                scheduleDate,
                scheduleRepeatPeriod,
                ttl,
                effectId,
                stars
        );
        final ScheduledSend scheduled = scheduleDate == 0 && delegate.isInScheduleMode()
                ? new ScheduledSend(token, sendingSession, upload, options, delegate.getParentActivity(),
                        delegate.getFragmentView(), delegate.getDialogId(),
                        UserConfig.getInstance(currentAccount).getClientUserId(),
                        app.nimarkogram.messenger.notifications.InAppNotifications.session(currentAccount)) : null;
        pendingSend = options;
        scheduledSend = scheduled;
        if (stateInfo.getState() == RoundVideoSession.State.RECORDING) {
            postRecordStopped(5);
        }
        if (session != sendingSession || sessionToken != token || pendingSend != options) return;
        resumingFromPreview = false;
        if (scheduled != null && !isCurrentScheduledSend(scheduled)) {
            discardScheduledSend(scheduled, true, 6);
            return;
        }
        sentHidden = true;
        rowShown = false;
        updateRowFocus();
        zoomDial.setShown(false);
        if (!ControlIconStyle.animationsEnabled()) {
            shapeIsland.setOpen(false);
            shapeIsland.animate().cancel();
            buttonsLayout.animate().cancel();
            buttonsLayout.setAlpha(0f);
            finishPendingSend();
            return;
        }
        buttonsLayout.animate().cancel();
        for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
            final View child = buttonsLayout.getChildAt(i);
            child.animate().cancel();
            child.animate().alpha(0f).setStartDelay(0).setDuration(120L).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        }
        shapeIsland.setOpen(false);
        shapeIsland.animate().cancel();
        setShapeOpacity(0f, 0, 120);
        buttonsLayout.animate().alpha(0f).setStartDelay(0).setDuration(120L)
                .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        finishPendingSend();
    }

    private boolean isSendFinishing() {
        return pendingSend != null
                && finishRequested
                && session != null
                && session.getStateInfo().getState() == RoundVideoSession.State.FINISHING;
    }

    private void finishPendingSend() {
        if (pendingSend == null || finishRequested || session == null || stateInfo == null) return;
        RoundVideoSession.State state = stateInfo.getState();
        if (state == RoundVideoSession.State.PREVIEWING) {
            applyExternalTrim();
        } else if (state != RoundVideoSession.State.RECORDING) {
            return;
        }
        finishRequested = session.finish(!muted);
    }

    @Override
    public void cancel(boolean byGesture) {
        if (scheduledSend != null) {
            discardScheduledSend(scheduledSend, true, byGesture ? 0 : 6);
            return;
        }
        if (isSendFinishing()) return;
        final Object token = sessionToken;
        final boolean fromPreview = isPaused();
        if (session == null || !session.cancel() || sessionToken != token) return;
        closing = true;
        updateRowFocus();
        cancelledFromPreview = fromPreview;
        cancelledBySlide = byGesture && !fromPreview;
        closeMouthShift = cancelledBySlide ? Math.min(0f, delegate.getRecordButtonSlide()) : Float.NaN;
        pendingSend = null;
        postRecordStopped(byGesture ? 0 : 6);
        if (sessionToken != token) return;
        if (upload != null) upload.release(true);
        upload = null;
        releaseAudioFocus(token);
        startAnimation(false, false);
    }

    @Override
    public View getButtonsLayout() {
        return buttonsLayout;
    }

    @Override
    public View getMuteImageView() {
        return muteImageView;
    }

    @Override
    public Paint getPaint() {
        return progressView.getPaint();
    }

    @Override
    public void hideCamera(boolean async) {
        destroy(async);
        if (sessionToken != null) return;
        cameraContainer.setTranslationX(0f);
        animationTranslationY = 0f;
        updateTranslationY();
        cameraContainer.setImageReceiver(null);
        MediaController.getInstance().resumeByRewind();
    }

    @Override
    public TextureView getTextureView() {
        return textureView;
    }

    @Override
    public InstantCameraViewBase.InstantViewCameraContainer getCameraContainer() {
        return cameraContainer;
    }

    @Override
    public void setIsMessageTransition(boolean messageTransition) {
        cameraContainer.messageTransition = messageTransition;
    }

    @Override
    public void resetCameraFile() {
    }

    @Override
    public void onPanTranslationUpdate(float translationY) {
        panTranslationY = translationY * 0.5f;
        updateTranslationY();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN
                && event.getY() > getMeasuredHeight() - getPaddingBottom()) {
            return false;
        }
        vmAnywhereZoom(event);
        return true;
    }

    private boolean anywhereZoom, shapeCloseGesture;

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) shapeCloseGesture = false;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && shapeIsland.isOpen()) {
            shapeIsland.getHitRect(shapeHit);
            final float x = event.getX() - (shapeIsland.getParent() == this ? 0 : ((View) shapeIsland.getParent()).getLeft());
            final float y = event.getY() - (shapeIsland.getParent() == this ? 0 : ((View) shapeIsland.getParent()).getTop());
            if (!shapeHit.contains((int) x, (int) y)) {
                shapeIsland.setOpen(false);
                if (!hitsChild(buttonsLayout, event.getX(), event.getY())) {
                    shapeCloseGesture = true;
                    return true;
                }
            }
        }
        if (shapeCloseGesture) {
            final int am = event.getActionMasked();
            if (am == MotionEvent.ACTION_UP || am == MotionEvent.ACTION_CANCEL) shapeCloseGesture = false;
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private final Rect shapeHit = new Rect();

    private static boolean hitsChild(ViewGroup g, float x, float y) {
        if (g == null || g.getVisibility() != VISIBLE || g.getAlpha() <= 0.01f) return false;
        final float gx = x - g.getLeft() - g.getTranslationX(), gy = y - g.getTop() - g.getTranslationY();
        for (int i = 0; i < g.getChildCount(); i++) {
            final View c = g.getChildAt(i);
            if (c.getVisibility() != VISIBLE || c.getAlpha() <= 0.01f) continue;
            if (gx >= c.getLeft() + c.getTranslationX() && gx < c.getRight() + c.getTranslationX()
                    && gy >= c.getTop() + c.getTranslationY() && gy < c.getBottom() + c.getTranslationY()) return true;
        }
        return false;
    }

    private void vmAnywhereZoom(MotionEvent event) {
        final int am = event.getActionMasked();
        if (am == MotionEvent.ACTION_DOWN) {
            anywhereZoom = session != null && stateInfo != null && stateInfo.canControlCamera() && !dualOn && event.getPointerCount() == 1;
        }
        if (!anywhereZoom) return;
        if (event.getPointerCount() > 1) {
            final MotionEvent c = MotionEvent.obtain(event);
            c.setAction(MotionEvent.ACTION_CANCEL);
            zoomDial.handleTouch(c);
            c.recycle();
            anywhereZoom = false;
            return;
        }
        if (am == MotionEvent.ACTION_UP && !zoomDial.isDragging()) {
            final MotionEvent c = MotionEvent.obtain(event);
            c.setAction(MotionEvent.ACTION_CANCEL);
            zoomDial.handleTouch(c);
            c.recycle();
        } else {
            zoomDial.handleTouch(event);
        }
        if (am == MotionEvent.ACTION_UP || am == MotionEvent.ACTION_CANCEL) anywhereZoom = false;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        return super.onInterceptTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        final Object token = sessionToken;
        if (token != null && !sendDetached && pendingSend == null && !closing) pauseForHiddenWindow();
        super.onDetachedFromWindow();
        if (scheduledSend != null) discardScheduledSend(scheduledSend, false, 6);
        if (sessionToken == null || sessionToken == token) restoreWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) {
            pauseForHiddenWindow();
            clearFrontLight();
        }
    }

    private void interruptRecording() {
        if (session == null || sessionToken == null || audioFocusToken != sessionToken
                || finishRequested || pendingSend != null || sendDetached || scheduledSend != null) return;
        clearFrontLight();
        RoundVideoSession.StateInfo info = session.getStateInfo();
        if (info.getState() == RoundVideoSession.State.RECORDING) {
            pauseForPreview();
        } else if (info.getState() == RoundVideoSession.State.STARTING || info.getState() == RoundVideoSession.State.RESUMING) {
            interruptedRecording = sessionToken;
        } else if (info.isPreviewPlaying()) {
            session.pausePreview();
        }
    }

    private void pauseForHiddenWindow() {
        if (scheduledSend != null) {
            discardScheduledSend(scheduledSend, false, 6);
            return;
        }
        if (session == null || stateInfo == null) return;
        final RoundVideoSession.State state = stateInfo.getState();
        if (state == RoundVideoSession.State.RECORDING) {
            pauseForPreview();
        } else if (resumingFromPreview && (state == RoundVideoSession.State.STARTING || state == RoundVideoSession.State.RESUMING)) {
            if (session.pauseWhenRecordingStarts()) postRecordStopped(2);
        } else if (stateInfo.isPreviewPlaying()) {
            session.pausePreview();
        }
    }

    private int circleTop;

    private boolean readControlsAnchor(int width, int height) {
        if (!delegate.getRecordControlsAnchor(anchorLoc)) return false;
        int x = anchorLoc[0], y = anchorLoc[1];
        getLocationInWindow(anchorLoc);
        anchorLoc[0] = x - anchorLoc[0];
        anchorLoc[1] = y - anchorLoc[1];
        if (!AppConfig.centerCameraControlButtons && AppConfig.cameraControlButtonsRight) anchorLoc[0] = dp(40);
        return anchorLoc[0] > 0 && anchorLoc[0] < width && anchorLoc[1] > 0 && anchorLoc[1] < height;
    }

    private int measureCircle(int width, int height) {
        final int roomTop = AndroidUtilities.statusBarHeight + dp(24);
        int controlsTop = height - dp(CONTROLS_ROOM);
        int rowTop = 0, columnLeft = 0;
        final boolean anchored = readControlsAnchor(width, height);
        if (anchored) {
            controlsTop = anchorLoc[1] - (int) (dp(ISLAND) * 1.5f) - dp(ROW_GAP);
            rowTop = anchorLoc[1] - dp(ISLAND) / 2;
            columnLeft = Math.max(anchorLoc[0], width - anchorLoc[0]) - dp(ISLAND) / 2;
        }
        int roomBottom = controlsTop - dp(16);
        final int minSize = anchored ? Math.max(1, Math.min(dp(160), rowTop - roomTop - dp(28))) : dp(160);
        int newSize = Math.max(minSize, Math.min(dp(370), Math.min(width - dp(32), roomBottom - roomTop)));
        int top = Math.min(Math.max(roomTop, (int) (height * 0.4f) - newSize / 2), Math.max(roomTop, roomBottom - newSize));
        if (anchored) {
            final int rowRoomBottom = rowTop - dp(28);
            final int narrowSize = Math.min(Math.min(dp(370), width - dp(32)), Math.min(2 * (columnLeft - dp(16)) - width, rowRoomBottom - roomTop));
            if (narrowSize > newSize) {
                newSize = narrowSize;
                top = roomTop + (rowRoomBottom - roomTop - newSize) / 2;
            }
        }
        circleTop = top;
        return newSize;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int height = MeasureSpec.getSize(heightMeasureSpec);
        final boolean anchored = readControlsAnchor(width, height);
        int newSize = measureCircle(width, height);
        int top = circleTop;
        if (session == null || decidedWidth != width || (decidedWidth > decidedHeight) != (width > height)
                || height < decidedTop + decidedSize) {
            decidedSize = 0;
        }
        if (decidedSize > 0) {
            newSize = decidedSize;
            top = decidedTop;
        } else if (anchored && session != null) {
            decidedWidth = width;
            decidedHeight = height;
            decidedSize = newSize;
            decidedTop = top;
        }
        final int inset = dp(CONTAINER_INSET);
        ((LayoutParams) cameraContainer.getLayoutParams()).topMargin = top - inset;
        ((LayoutParams) muteImageView.getLayoutParams()).gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        ((LayoutParams) muteImageView.getLayoutParams()).topMargin = top + newSize / 2 - dp(24);
        if (textureViewSize != newSize) {
            textureViewSize = newSize;
            cameraContainer.getLayoutParams().width = newSize + inset * 2;
            cameraContainer.getLayoutParams().height = newSize + inset * 2;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        frontLight.layout(0, 0, right - left, bottom - top);
        placeRow();
        if (pendingGenieOpen) {
            pendingGenieOpen = false;
            final Object token = sessionToken;
            post(() -> {
                if (token == null || sessionToken != token || !opened || getVisibility() != VISIBLE) return;
                if (!startGenie(true)) {
                    cameraContainer.setAlpha(1f);
                    cameraContainer.setScaleX(1f);
                    cameraContainer.setScaleY(1f);
                    buttonsLayout.setAlpha(1f);
                }
            });
        }
    }

    private ImageView dualButton;
    private VideoMessageDualIcon dualIcon;
    private boolean dualOn, dualSwapped;
    private int pipCorner;
    private float pipK, pipKVel;
    private float pipX = 0.71f, pipY = 0.29f, pipVX, pipVY;
    private float swapK, swapVel;
    private boolean pipDragging, pipDown;
    private float pipDownX, pipDownY, pipGrabDX, pipGrabDY;
    private long pipDownTime, pipLastTickMs;
    private VelocityTracker pipVelocity;
    private boolean pipLoopPosted;
    private static final float PIP_R = RoundVideoDualLayout.PIP_RADIUS, PIP_HIDDEN_R = RoundVideoDualLayout.PIP_HIDDEN_RADIUS,
            PIP_DIST = RoundVideoDualLayout.PIP_DISTANCE, PIP_HIDDEN_DIST = RoundVideoDualLayout.PIP_HIDDEN_DISTANCE;

    private void updateMainFacing() {
        if (session == null) return;
        final RoundVideoSession.CameraFacing active = capabilities != null ? capabilities.getActiveFacing() : null;
        session.setMainFacing(dualSwapped && active != null
                ? (active == RoundVideoSession.CameraFacing.FRONT ? RoundVideoSession.CameraFacing.BACK : RoundVideoSession.CameraFacing.FRONT)
                : null);
    }

    private void resetDual() {
        stopDisplayGestures();
        dualOn = false;
        dualSwapped = false;
        pipK = pipKVel = swapK = swapVel = 0f;
        swapStartMs = 0;
        if (pipExitSnap != null) { pipExitSnap.recycle(); pipExitSnap = null; pipExitPaint.setShader(null); }
        pipShownOn = false;
        clipMode = -1;
        pipCorner = 0;
        pipX = cornerX(0, PIP_DIST);
        pipY = cornerY(0, PIP_DIST);
        pipVX = pipVY = 0f;
        pipDragging = pipDown = false;
        if (dualIcon != null) {
            dualIcon.setActive(false);
            dualIcon.setCorner(0);
        }
        if (dualButton != null) setDualEnabled(false, false);
    }

    private static final float DUAL_DISABLED_ALPHA = 0.45f;

    private float islandAlpha(View child) {
        return child == dualButton && !dualButton.isEnabled() ? DUAL_DISABLED_ALPHA : 1f;
    }

    private void setDualEnabled(boolean enabled, boolean animated) {
        animated = animated && ControlIconStyle.animationsEnabled();
        dualButton.setVisibility(!allowDual || isDualRuledOut() ? GONE : VISIBLE);
        dualButton.setEnabled(enabled);
        if (!enabled) dualButton.setContentDescription(LocaleController.getString(R.string.AccDescrDualCameraOff));
        dualButton.setClickable(enabled);
        dualButton.animate().cancel();
        final boolean shown = rowShown && lockGateK > 0f && !coveredByShapes(dualButton);
        final float to = (enabled ? 1f : DUAL_DISABLED_ALPHA) * (shown ? 1f : 0f), sc = shown ? 1f : 0.6f;
        if (animated) {
            dualButton.animate().alpha(to).scaleX(sc).scaleY(sc).setStartDelay(0).setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
        } else {
            dualButton.setAlpha(to);
            dualButton.setScaleX(sc);
            dualButton.setScaleY(sc);
        }
    }

    private boolean canTapIsland(View v) {
        return cameraControlsActive() && v.isEnabled() && v.getAlpha() > .01f && !coveredByShapes(v);
    }

    private boolean cameraControlsActive() {
        return rowShown && lockGateK > 0f && buttonsLayout.getAlpha() > 0.01f && canChangeRecording();
    }

    boolean canPauseForPreview() {
        if (recordingToken() == null || stateInfo == null || session == null) return false;
        final RoundVideoSession.State state = stateInfo.getState();
        return state == RoundVideoSession.State.RECORDING || state == RoundVideoSession.State.STARTING
                || state == RoundVideoSession.State.RESUMING;
    }

    private boolean canChangeRecording() {
        return session != null && stateInfo != null && stateInfo.canControlCamera()
                && sessionToken != null && !closing && !sendDetached && pendingSend == null;
    }

    Object recordingToken() {
        return closing || pendingSend != null || sendDetached ? null : sessionToken;
    }

    private void updatePlainRound() {
        plainRound = secretChat;
        allowMetadata = !plainRound;
        allowDual = allowMetadata && MessagesController.getInstance(currentAccount).config.roundVideoEffectsEnabled.get();
    }

    private boolean isDualRuledOut() {
        return RoundVideoSession.isDualRuledOutByDevice(getContext()) || session != null && session.isDualRuledOut();
    }

    private void updateDualAvailability() {
        if (dualButton == null || session == null) return;
        final boolean available = allowDual && session.isDualPipAvailable();
        if (available == dualButton.isEnabled()) {
            if (!available && dualButton.getVisibility() == VISIBLE && isDualRuledOut()) setDualEnabled(false, false);
            return;
        }
        if (!available) {
            dualOn = false;
            if (dualIcon != null) dualIcon.setActive(false);
            syncShapeCut();
            startPipLoop();
        }
        setDualEnabled(available, true);
    }

    private static float cornerX(int corner, float dist) {
        return RoundVideoDualLayout.cornerX(corner, dist);
    }

    private static float cornerY(int corner, float dist) {
        return RoundVideoDualLayout.cornerY(corner, dist);
    }

    private void toggleDual() {
        if (!allowDual || !canChangeRecording() || !session.isDualPipAvailable()) return;
        dualOn = !dualOn;
        dualButton.setContentDescription(LocaleController.getString(dualOn ? R.string.AccDescrDualCameraOn : R.string.AccDescrDualCameraOff));
        if (!dualOn && !dualSwapped && pipK > 0.95f && swapK < 0.001f) startPipExit();
        if (!dualOn && dualSwapped) startSwap();
        syncShapeCut();
        if (dualIcon != null) dualIcon.setActive(dualOn);
        try {
            app.nimarkogram.messenger.utils.VibrateUtils.performHaptic(dualButton, HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Exception ignore) {}
        startPipLoop();
    }

    private void startPipLoop() {
        pipLastTickMs = 0;
        if (pipLoopPosted) return;
        pipLoopPosted = true;
        postOnAnimation(pipTick);
    }

    private static float[] springStep(float x, float v, float t, float response, float damping, float dt) {
        final float w = (float) (2 * Math.PI / response);
        final float a = w * w * (t - x) - 2f * damping * w * v;
        v += a * dt;
        x += v * dt;
        return new float[]{x, v};
    }

    private final Runnable pipTick = new Runnable() {
        @Override
        public void run() {
            pipLoopPosted = false;
            if (session == null || closing || sendDetached) return;
            final long now = SystemClock.uptimeMillis();
            final float dt = pipLastTickMs == 0 ? 1f / 60f : Math.min(0.033f, (now - pipLastTickMs) / 1000f);
            pipLastTickMs = now;
            boolean moving = false;
            float[] r = springStep(pipK, pipKVel, dualOn ? 1f : 0f, dualOn ? 0.24f : 0.18f, dualOn ? 0.8f : 1f, dt);
            pipK = r[0]; pipKVel = r[1];
            if (Math.abs(pipK - (dualOn ? 1f : 0f)) > 0.002f || Math.abs(pipKVel) > 0.01f) moving = true;
            else pipK = dualOn ? 1f : 0f;
            if (!pipDragging) {
                final float tx = cornerX(pipCorner, PIP_DIST), ty = cornerY(pipCorner, PIP_DIST);
                r = springStep(pipX, pipVX, tx, 0.42f, 0.86f, dt);
                pipX = r[0]; pipVX = r[1];
                r = springStep(pipY, pipVY, ty, 0.42f, 0.86f, dt);
                pipY = r[0]; pipVY = r[1];
                pipX = Math.max(PIP_MIN_X, Math.min(1f - PIP_MIN_X, pipX));
                pipY = Math.max(PIP_MIN_TOP, Math.min(1f - PIP_MIN_BOTTOM, pipY));
                if (Math.abs(pipX - tx) + Math.abs(pipY - ty) > 0.001f || Math.abs(pipVX) + Math.abs(pipVY) > 0.01f) moving = true;
                else { pipX = tx; pipY = ty; }
            }
            final float swapTarget = dualSwapped ? 1f : 0f;
            if (swapStartMs != 0) {
                final float s = Math.min(1f, (AnimationUtils.currentAnimationTimeMillis() - swapStartMs) / (float) RoundVideoDualLayout.SWAP_DURATION_MS);
                swapK = swapFrom + (swapTarget - swapFrom) * RoundVideoDualLayout.swapEase(s);
                if (s >= 1f) {
                    swapK = swapTarget;
                    swapStartMs = 0;
                } else {
                    moving = true;
                }
            } else if (swapK != swapTarget) {
                swapK = swapTarget;
            }
            pushPip();
            syncShapeCut();
            syncClipMode();
            if (moving || pipDragging) {
                pipLoopPosted = true;
                postOnAnimation(this);
            }
        }
    };

    private static final float PIP_MIN_X = PIP_R * 1.10f, PIP_MIN_TOP = PIP_R * 1.04f, PIP_MIN_BOTTOM = PIP_R * 1.16f;

    private static float rubber(float v, float lo, float hi) {
        final float m = 0.02f;
        if (v > hi - m) return hi - m + m * (float) Math.tanh((v - (hi - m)) / m);
        if (v < lo + m) return lo + m - m * (float) Math.tanh(((lo + m) - v) / m);
        return v;
    }

    private long swapStartMs;
    private float swapFrom;

    private void startSwap() {
        dualSwapped = !dualSwapped;
        updateMainFacing();
        swapFrom = swapK;
        swapStartMs = AnimationUtils.currentAnimationTimeMillis();
        if (session != null) session.setDualSwapTimeline(swapFrom, dualSwapped ? 1f : 0f, swapStartMs);
        startPipLoop();
    }

    private Bitmap pipExitSnap;
    private long pipExitStartMs;
    private float pipExitCx, pipExitCy, pipExitHalf, pipExitPx, pipExitPy, pipExitR;
    private final RectF pipExitSrc = new RectF();
    private final RectF pipExitDst = new RectF();
    private final Matrix pipExitMatrix = new Matrix();
    private final Paint pipExitPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private static final float PIP_EXIT_MS = 170f;

    private void startPipExit() {
        final int w = textureView.getWidth(), h = textureView.getHeight();
        if (w <= 0 || h <= 0 || !textureView.isAvailable()) return;
        try {
            final int bw = w / 2, bh = h / 2;
            final Bitmap frame = textureView.getBitmap(bw, bh);
            if (frame == null) return;
            final float half = PIP_R * 1.24f;
            final int l = Math.max(0, Math.round((pipX - half) * bw)), t = Math.max(0, Math.round((pipY - half) * bh));
            final int r = Math.min(bw, Math.round((pipX + half) * bw)), b = Math.min(bh, Math.round((pipY + half) * bh));
            if (r - l < 4 || b - t < 4) { frame.recycle(); return; }
            if (pipExitSnap != null) pipExitSnap.recycle();
            pipExitSnap = Bitmap.createBitmap(frame, l, t, r - l, b - t);
            frame.recycle();
            pipExitSrc.set(0, 0, pipExitSnap.getWidth(), pipExitSnap.getHeight());
            pipExitCx = (l + r) / 2f / bw;
            pipExitCy = (t + b) / 2f / bh;
            pipExitHalf = (r - l) / 2f / bw;
            pipExitPx = pipShownX;
            pipExitPy = pipShownY;
            pipExitR = pipShownR;
            pipExitPaint.setShader(new BitmapShader(pipExitSnap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        } catch (Throwable e) {
            pipExitSnap = null;
            return;
        }
        pipExitStartMs = AnimationUtils.currentAnimationTimeMillis();
        pipK = pipKVel = 0f;
        pushPip();
        if (previewContainer != null) previewContainer.invalidate();
    }

    private void drawPipExit(Canvas canvas) {
        final Bitmap snap = pipExitSnap;
        if (snap == null || textureView == null) return;
        final float t = Math.min(1f, (AnimationUtils.currentAnimationTimeMillis() - pipExitStartMs) / PIP_EXIT_MS);
        if (t >= 1f) {
            pipExitSnap = null;
            pipExitPaint.setShader(null);
            snap.recycle();
            return;
        }
        final float e = t * t, s = 1f - 0.4f * e;
        final float w = textureView.getWidth(), h = textureView.getHeight();
        final float cx = textureView.getLeft() + pipExitCx * w, cy = textureView.getTop() + pipExitCy * h, half = pipExitHalf * w * s;
        pipExitDst.set(cx - half, cy - half, cx + half, cy + half);
        pipExitPaint.setAlpha((int) (255 * (1f - e)));
        pipExitMatrix.setRectToRect(pipExitSrc, pipExitDst, Matrix.ScaleToFit.FILL);
        pipExitPaint.getShader().setLocalMatrix(pipExitMatrix);
        final float px = cx + (pipExitPx - pipExitCx) * w * s, py = cy + (pipExitPy - pipExitCy) * h * s;
        canvas.drawCircle(px, py, pipExitR * w * s + 0.5f, pipExitPaint);
        previewContainer.postInvalidateOnAnimation();
    }

    private void pushPip() {
        if (session == null) return;
        final float k = Math.max(0f, pipK);
        final int c = pipCorner;
        final float hx = cornerX(c, PIP_HIDDEN_DIST), hy = cornerY(c, PIP_HIDDEN_DIST);
        final float cx = hx + (pipX - hx) * k, cy = hy + (pipY - hy) * k;
        final float rad = PIP_HIDDEN_R + (PIP_R - PIP_HIDDEN_R) * k;
        final boolean out = k > 0.001f || swapK > 0.001f;
        if (out && !pipWasOut) {
            pipHandoffUntil = SystemClock.uptimeMillis() + SHAPE_GL_HANDOFF_MS;
            if (previewContainer != null) previewContainer.postInvalidateDelayed(SHAPE_GL_HANDOFF_MS + 16);
        }
        pipWasOut = out;
        session.setDualPip(out, cx, cy, rad, 1f, swapK);
        pipShownOn = k > 0.001f && (swapK < 0.001f || swapK > 0.999f);
        session.setDisplayDual(dualOn, dualSwapped);
        session.setDisplayPipCorner(pipCorner);
        session.setDisplayPipDrag(pipDragging, pipX, pipY);
        pipShownX = cx;
        pipShownY = cy;
        pipShownR = rad;
        if (previewContainer != null) previewContainer.invalidate();
    }

    private boolean pipShownOn;
    private boolean pipWasOut;
    private boolean closing;
    private int closeGen;

    private boolean glCutsAll() {
        return (pipK > 0.001f || swapK > 0.001f) && !shapeClipByView();
    }
    private final Path pipClip = new Path();
    private float pipShownX, pipShownY, pipShownR;
    private boolean shapeMorphByView;
    private long shapeClipUntil;

    private boolean shapeClipByView() {
        final long now = SystemClock.uptimeMillis();
        if (now < pipHandoffUntil && (session == null || !session.isPipCutShown())) return true;
        return shapeMorphByView || now < shapeClipUntil;
    }

    private long pipHandoffUntil;

    private boolean shapeMorphByViewAllowed() {
        return !dualOn && pipK <= 0.001f;
    }

    private void setShapeMorphByView(boolean on) {
        if (shapeMorphByView == on) return;
        shapeMorphByView = on;
        if (on) {
            if (session != null) session.setPreviewShapeByView(true);
        } else {
            shapeClipUntil = SystemClock.uptimeMillis() + SHAPE_GL_HANDOFF_MS;
            if (session != null) session.setPreviewShapeByView(false);
            if (previewContainer != null) previewContainer.postInvalidateDelayed(SHAPE_GL_HANDOFF_MS + 16);
        }
        if (previewContainer != null) previewContainer.invalidate();
    }

    private static final long SHAPE_GL_HANDOFF_MS = 150;

    private void syncShapeCut() {
        if (shapeLoopPosted) return;
        setShapeMorphByView(shownShapeRadii != null && shapeMorphByViewAllowed());
    }

    private boolean handlePipTouch(View view, MotionEvent event) {
        if (!dualOn || pipK < 0.95f || view.getWidth() == 0 || view.getHeight() == 0 || !canChangeRecording()) {
            pipDown = pipDragging = false;
            if (pipVelocity != null) {
                pipVelocity.recycle();
                pipVelocity = null;
            }
            return false;
        }
        final float w = view.getWidth(), h = view.getHeight();
        final float nx = event.getX() / w, ny = event.getY() / h;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                final float d = (float) Math.hypot(nx - pipX, ny - pipY);
                if (d > PIP_R * 1.25f) return false;
                pipDown = true;
                pipDragging = false;
                pipDownX = nx;
                pipDownY = ny;
                pipGrabDX = pipX - nx;
                pipGrabDY = pipY - ny;
                pipDownTime = event.getEventTime();
                if (pipVelocity != null) pipVelocity.recycle();
                pipVelocity = VelocityTracker.obtain();
                pipVelocity.addMovement(event);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!pipDown) return false;
                if (pipVelocity != null) pipVelocity.addMovement(event);
                if (!pipDragging && Math.hypot((nx - pipDownX) * w, (ny - pipDownY) * h) > dp(8)) {
                    pipDragging = true;
                    startPipLoop();
                }
                if (pipDragging) {
                    float x = nx + pipGrabDX, y = ny + pipGrabDY;
                    x = rubber(x, PIP_MIN_X, 1f - PIP_MIN_X);
                    y = rubber(y, PIP_MIN_TOP, 1f - PIP_MIN_BOTTOM);
                    pipX = x;
                    pipY = y;
                    pushPip();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!pipDown) return false;
                pipDown = false;
                if (pipVelocity != null) {
                    pipVelocity.addMovement(event);
                    pipVelocity.computeCurrentVelocity(1000);
                }
                if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    pipDragging = false;
                    pipVX = pipVY = 0f;
                } else if (pipDragging) {
                    final float vx = pipVelocity != null ? pipVelocity.getXVelocity() / w : 0f;
                    final float vy = pipVelocity != null ? pipVelocity.getYVelocity() / h : 0f;
                    final float px = pipX + vx * 0.12f, py = pipY + vy * 0.12f;
                    final boolean right = px >= 0.5f, bottom = py >= 0.5f;
                    final int corner = right ? (bottom ? 1 : 0) : (bottom ? 2 : 3);
                    final float sp = (float) Math.hypot(vx, vy), cap = 1.2f;
                    pipVX = sp > cap ? vx * cap / sp : vx;
                    pipVY = sp > cap ? vy * cap / sp : vy;
                    pipDragging = false;
                    if (corner != pipCorner) {
                        pipCorner = corner;
                        if (dualIcon != null) dualIcon.setCorner(corner);
                    }
                    try {
                        app.nimarkogram.messenger.utils.VibrateUtils.performHaptic(view, HapticFeedbackConstants.KEYBOARD_TAP);
                    } catch (Exception ignore) {}
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    startSwap();
                    try {
                        app.nimarkogram.messenger.utils.VibrateUtils.performHaptic(view, HapticFeedbackConstants.KEYBOARD_TAP);
                    } catch (Exception ignore) {}
                }
                if (pipVelocity != null) {
                    pipVelocity.recycle();
                    pipVelocity = null;
                }
                startPipLoop();
                return true;
            }
        }
        return pipDown;
    }

    private VideoMessageShapeIsland shapeIsland;
    private int shapeRight;
    private int shapeTop;
    private int shapeMinLeft;
    private int currentShape;
    private final float[] shapeR = new float[RoundVideoShapes.SAMPLES];
    private final float[] shapeV = new float[RoundVideoShapes.SAMPLES];
    private boolean shapeLoopPosted, shapeInit;
    private volatile float[] shownShapeRadii;
    private final Path shapeClip = new Path();

    private void setShownShape(float[] radii) {
        final boolean outlineChanged = (shownShapeRadii == null) != (radii == null);
        shownShapeRadii = radii;
        if (outlineChanged && textureOverlayView != null) textureOverlayView.invalidateOutline();
        if (previewContainer != null) previewContainer.invalidate();
        if (genieView != null) genieView.setShape(radii);
        if (progressView != null) progressView.setShapeRadii(radii);
        if (zoomDial != null) zoomDial.setShape(radii);
    }
    private long shapeLastMs;

    private void startShapeMorph() {
        if (!ControlIconStyle.animationsEnabled()) {
            removeCallbacks(shapeTick);
            shapeLoopPosted = false;
            shapeInit = true;
            System.arraycopy(RoundVideoShapes.profile(currentShape), 0, shapeR, 0, shapeR.length);
            Arrays.fill(shapeV, 0f);
            final float[] still = currentShape == RoundVideoShapes.CIRCLE ? null : shapeR.clone();
            if (session != null) session.setShapeRadii(still);
            setShownShape(still);
            syncShapeCut();
            return;
        }
        if (!shapeInit) {
            Arrays.fill(shapeR, 1f);
            shapeInit = true;
        }
        shapeLastMs = 0;
        if (!shapeLoopPosted) {
            shapeLoopPosted = true;
            postOnAnimation(shapeTick);
        }
    }

    private final Runnable shapeTick = new Runnable() {
        @Override
        public void run() {
            shapeLoopPosted = false;
            if (session == null) return;
            final long now = SystemClock.uptimeMillis();
            final float dt = shapeLastMs == 0 ? 1f / 60f : Math.min(0.033f, (now - shapeLastMs) / 1000f);
            shapeLastMs = now;
            final float[] target = RoundVideoShapes.profile(currentShape);
            final float w0 = (float) (2 * Math.PI / 0.46f), z = 1f;
            boolean moving = false;
            final float[] out = new float[shapeR.length];
            for (int i = 0; i < shapeR.length; i++) {
                shapeV[i] += (w0 * w0 * (target[i] - shapeR[i]) - 2f * z * w0 * shapeV[i]) * dt;
                shapeR[i] += shapeV[i] * dt;
                if (Math.abs(target[i] - shapeR[i]) > 0.0015f || Math.abs(shapeV[i]) > 0.01f) moving = true;
                out[i] = Math.min(1f, shapeR[i]);
            }
            if (!moving) {
                System.arraycopy(target, 0, shapeR, 0, shapeR.length);
                Arrays.fill(shapeV, 0f);
                final float[] still = currentShape == RoundVideoShapes.CIRCLE ? null : target.clone();
                session.setShapeRadii(still);
                setShownShape(still);
                setShapeMorphByView(still != null && shapeMorphByViewAllowed());
                return;
            }
            setShapeMorphByView(shapeMorphByViewAllowed());
            session.setShapeRadii(out);
            setShownShape(out);
            shapeLoopPosted = true;
            postOnAnimation(this);
        }
    };

    private VideoMessageZoomDial zoomDial;
    private float zoomRatioShown = 1f;
    private ValueAnimator zoomDialAnimator;
    private final Runnable dualAfterZoom = this::updateDualAvailability;

    private void scheduleDualCheck() {
        removeCallbacks(dualAfterZoom);
        if (recordingToken() != null) postDelayed(dualAfterZoom, 1500);
    }

    private void zoomTo(float ratio) {
        if (session == null || capabilities == null) return;
        final float max = Math.max(1.01f, Math.min(10f, capabilities.getMaximumZoomRatio()));
        if (zoomDialAnimator != null) zoomDialAnimator.cancel();
        final boolean dragging = zoomDial != null && zoomDial.isDragging();
        if (dragging || !ControlIconStyle.animationsEnabled()) {
            zoomRatioShown = Math.max(1f, Math.min(max, ratio));
            zoomProgress = (zoomRatioShown - 1f) / (max - 1f);
            session.setZoom(zoomProgress);
            if (!dragging) scheduleDualCheck();
            return;
        }
        final float from = (float) Math.log(zoomRatioShown), to = (float) Math.log(Math.max(1f, Math.min(max, ratio)));
        zoomDialAnimator = ValueAnimator.ofFloat(from, to);
        zoomDialAnimator.addUpdateListener(a -> {
            zoomRatioShown = (float) Math.exp((float) a.getAnimatedValue());
            zoomProgress = (zoomRatioShown - 1f) / (max - 1f);
            session.setZoom(zoomProgress);
        });
        zoomDialAnimator.setDuration(260);
        zoomDialAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                scheduleDualCheck();
            }
        });
        zoomDialAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        zoomDialAnimator.start();
    }

    public void vmHoldZoom(float k) {
        if (session == null || capabilities == null || stateInfo == null || !stateInfo.canControlCamera()) return;
        final float max = Math.max(1.01f, Math.min(10f, capabilities.getMaximumZoomRatio()));
        if (zoomDialAnimator != null) zoomDialAnimator.cancel();
        zoomRatioShown = (float) Math.exp(k * Math.log(max));
        zoomProgress = (zoomRatioShown - 1f) / (max - 1f);
        session.setZoom(zoomProgress);
        if (!dualOn) zoomDial.holdDial(zoomRatioShown);
    }

    public float vmVideoBottomInWindow() {
        if (cameraContainer == null || cameraContainer.getHeight() == 0) return Float.NaN;
        cameraContainer.getLocationInWindow(vmTmpLoc);
        return vmTmpLoc[1] + (cameraContainer.getHeight() - dp(CONTAINER_INSET)) * cameraContainer.getScaleY();
    }

    private final int[] vmTmpLoc = new int[2];

    public void vmHoldZoomEnd() {
        zoomDial.endHoldDial();
    }

    private final VideoMessageGenieView genieView;
    private final RectF genieCircle = new RectF(), genieMouth = new RectF();
    private boolean pendingGenieOpen, genieLayoutWaited;

    private boolean laidOutForOtherRoom() {
        if (getMeasuredWidth() == 0) return false;
        final int size = measureCircle(getMeasuredWidth(), getMeasuredHeight());
        return size != textureViewSize || circleTop - dp(CONTAINER_INSET) != ((LayoutParams) cameraContainer.getLayoutParams()).topMargin;
    }
    private boolean cancelledFromPreview, cancelledBySlide;
    private float closeMouthShift = Float.NaN;
    private VideoMessageDust dust;

    private Bitmap cutToShape(Bitmap source) {
        final float[] radii = shownShapeRadii;
        if (radii == null) return source;
        final Bitmap out = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(out);
        final Path path = new Path();
        RoundVideoShapes.outline(path, radii, out.getWidth() / 2f, out.getHeight() / 2f, out.getWidth() / 2f);
        c.clipPath(path);
        c.drawBitmap(source, 0, 0, null);
        return out;
    }

    private Bitmap recentReadback;
    private long recentReadbackMs;

    private Bitmap takeRecentReadback() {
        final Bitmap b = recentReadback;
        recentReadback = null;
        if (b == null || b.isRecycled()) return null;
        if (SystemClock.uptimeMillis() - recentReadbackMs > 150) {
            b.recycle();
            return null;
        }
        return b;
    }

    private float savedRefreshRate = Float.NaN;

    private Object windowFrameListener;
    private float windowFrameCostMs;
    private static final int WINDOW_FRAMES_TO_SKIP = 8;
    private int windowFramesSeen;

    private void watchWindowFrames(boolean watch) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || watch == (windowFrameListener != null)) return;
        if (cameraWindow == null) return;
        if (watch) {
            windowFrameCostMs = 0f;
            windowFramesSeen = 0;
            windowFrameListener = WindowFrames.watch(cameraWindow, this::onWindowFrame);
        } else {
            WindowFrames.unwatch(cameraWindow, windowFrameListener);
            windowFrameListener = null;
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    private static final class WindowFrames {
        static Object watch(Window window, Utilities.Callback<Long> onFrame) {
            final Window.OnFrameMetricsAvailableListener listener = (w, metrics, dropped) ->
                    onFrame.run(metrics.getMetric(FrameMetrics.TOTAL_DURATION));
            window.addOnFrameMetricsAvailableListener(listener, new Handler(Looper.getMainLooper()));
            return listener;
        }

        static void unwatch(Window window, Object listener) {
            window.removeOnFrameMetricsAvailableListener((Window.OnFrameMetricsAvailableListener) listener);
        }
    }

    private void onWindowFrame(Long costNs) {
        if (session == null || stateInfo == null || stateInfo.getState() != RoundVideoSession.State.RECORDING
                || cameraFlipInProgress || session.isShapeTurning() || ++windowFramesSeen <= WINDOW_FRAMES_TO_SKIP) return;
        final float costMs = costNs / 1_000_000f;
        windowFrameCostMs = windowFrameCostMs == 0f ? costMs : windowFrameCostMs + (costMs - windowFrameCostMs) * 0.1f;
        session.setWindowFrameCost((long) (windowFrameCostMs * 1_000_000f));
    }

    private void setDisplayRate(boolean camera) {
        if (cameraWindow == null) return;
        final WindowManager.LayoutParams at = cameraWindow.getAttributes();
        if (camera) {
            if (Float.isNaN(savedRefreshRate)) savedRefreshRate = at.preferredRefreshRate;
            if (at.preferredRefreshRate == 60f) return;
            at.preferredRefreshRate = 60f;
        } else {
            if (Float.isNaN(savedRefreshRate)) return;
            if (at.preferredRefreshRate != 60f) {
                savedRefreshRate = Float.NaN;
                return;
            }
            at.preferredRefreshRate = savedRefreshRate;
            savedRefreshRate = Float.NaN;
        }
        cameraWindow.setAttributes(at);
    }

    private static Bitmap mutableCopy(Bitmap b) {
        if (b == null || b.isMutable()) return b;
        try {
            return b.copy(Bitmap.Config.ARGB_8888, true);
        } catch (Throwable e) {
            return b;
        }
    }

    private Bitmap cutOutPip(Bitmap source, Bitmap picture, RectF outRect, float px, float py, float pr) {
        if (picture == null || !picture.isMutable() || genieCircle.width() <= 0) return null;
        try {
            final float w = picture.getWidth(), h = picture.getHeight();
            final float r = pr * w * 1.03f, cx = px * w, cy = py * h;
            final int side = Math.max(2, Math.round(2 * r));
            final Bitmap snap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            final Canvas sc = new Canvas(snap);
            final Path clip = new Path();
            clip.addCircle(side / 2f, side / 2f, side / 2f, Path.Direction.CW);
            sc.clipPath(clip);
            sc.drawBitmap(source, side / 2f - cx, side / 2f - cy, null);
            final Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            new Canvas(picture).drawCircle(cx, cy, r, clear);
            final float k = genieCircle.width() / w;
            outRect.set(genieCircle.left + (cx - r) * k, genieCircle.top + (cy - r) * k, genieCircle.left + (cx + r) * k, genieCircle.top + (cy + r) * k);
            return snap;
        } catch (Throwable e) {
            return null;
        }
    }

    private boolean startGenie(boolean open) {
        if (open && (getMeasuredWidth() == 0 || textureViewSize == 0 || !genieLayoutWaited && laidOutForOtherRoom())) {
            genieLayoutWaited = true;
            pendingGenieOpen = true;
            cameraContainer.setAlpha(0f);
            buttonsLayout.setAlpha(0f);
            opened = true;
            requestLayout();
            return true;
        }
        pendingGenieOpen = false;
        if (getMeasuredWidth() == 0 || textureViewSize == 0) return false;
        final float inset = dp(CONTAINER_INSET);
        final float left = (getMeasuredWidth() - textureViewSize) / 2f;
        final float top = ((LayoutParams) cameraContainer.getLayoutParams()).topMargin + inset + panTranslationY;
        genieCircle.set(left, top, left + textureViewSize, top + textureViewSize);

        Bitmap picture = lastBitmap;
        Bitmap rawLive = null;
        if (!open) {
            try {
                Bitmap live = takeRecentReadback();
                if (live == null) live = textureView.getBitmap(Math.min(textureViewSize, dp(240)), Math.min(textureViewSize, dp(240)));
                if (live != null) picture = cutToShape(rawLive = live);
            } catch (Throwable ignore) {
            }
            final boolean bySlide = cancelledBySlide;
            cancelledBySlide = false;
            if ((cancelledFromPreview || bySlide) && picture != null && delegate.getRecordTrashAnchor(pourLoc)) {
                cancelledFromPreview = false;
                final int trashX = pourLoc[0], trashY = pourLoc[1];
                getLocationInWindow(anchorLoc);
                final RectF windowCircle = new RectF(genieCircle);
                windowCircle.offset(anchorLoc[0], anchorLoc[1]);
                if (delegate.dustRecordCircle(picture, windowCircle, null)) {
                    final RectF pipRect = new RectF();
                    final boolean file = textureShowsFile();
                    final boolean pipShown = !file && dualOn && pipK > 0.95f;
                    final Bitmap pipSnap = pipShown && rawLive != null ? cutOutPip(rawLive, picture = mutableCopy(picture), pipRect,
                            pipShownX, pipShownY, pipShownR) : null;
                    dust = new VideoMessageDust(picture, new RectF(genieCircle), trashX - anchorLoc[0], trashY - anchorLoc[1], null, bySlide ? 1.6f : 1f);
                    final int gen = closeGen;
                    genieView.startDust(dust, () -> {
                        if (gen != closeGen) return;
                        dust = null;
                        hideCamera(true);
                        setVisibilityFromPause = false;
                        setVisibility(INVISIBLE);
                    });
                    if (pipSnap != null) genieView.setDustFadeSnap(pipSnap, pipRect);
                    opened = false;
                    if (parentView != null) parentView.invalidate();
                    cameraContainer.animate().cancel();
                    cameraContainer.setAlpha(0f);
                    buttonsLayout.animate().alpha(0f).setDuration(160L).start();
                    setShapeOpacity(0f, 0, 160);
                    muteImageView.setAlpha(0f);
                    return true;
                }
            }
            cancelledFromPreview = false;
        }
        if (!delegate.getRecordControlsAnchor(anchorLoc)) return false;
        final int lockCx = anchorLoc[0], lockCy = anchorLoc[1];
        getLocationInWindow(anchorLoc);
        final float buttonCx = lockCx - anchorLoc[0] + dp(ChatActivityEnterView.VM_COLUMN_SHIFT);
        final float buttonCy = lockCy - anchorLoc[1] + dp(97);
        final float mouthR = dp(20);
        genieMouth.set(buttonCx - mouthR, buttonCy - mouthR, buttonCx + mouthR, buttonCy + mouthR);
        opened = open;
        if (parentView != null) parentView.invalidate();
        cameraContainer.animate().cancel();
        cameraContainer.setScaleX(1f);
        cameraContainer.setScaleY(1f);
        cameraContainer.setTranslationX(0f);
        animationTranslationY = 0f;
        updateTranslationY();
        cameraContainer.setAlpha(0f);
        final int gen = closeGen;
        genieView.start(open, picture, genieCircle, genieMouth, open && drawInitialPlaceholder ? 40 / 255f : 0f, wasOpen -> {
            if (gen != closeGen) return;
            if (wasOpen) {
                cameraContainer.setAlpha(1f);
            } else {
                hideCamera(true);
                setVisibilityFromPause = false;
                setVisibility(INVISIBLE);
            }
        });

        visibilityAnimator = new AnimatorSet();
        visibilityAnimator.playTogether(
                ObjectAnimator.ofFloat(buttonsLayout, View.ALPHA, open ? 1f : 0f),
                ObjectAnimator.ofFloat(muteImageView, View.ALPHA, muted && open ? 1f : 0f)
        );
        visibilityAnimator.setStartDelay(open ? 120L : 0L);
        visibilityAnimator.setDuration(open ? 260L : 180L);
        visibilityAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        visibilityAnimator.start();
        if (open) {
            setTranslationX(0f);
            for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
                View child = buttonsLayout.getChildAt(i);
                child.setScaleX(0.7f);
                child.setScaleY(0.7f);
                child.animate().scaleX(1f).scaleY(1f)
                        .setStartDelay(120L + 50L * (buttonsLayout.getChildCount() - 1 - i))
                        .setDuration(360L).setInterpolator(CubicBezierInterpolator.EASE_OUT_BACK).start();
            }
            resetArcFade();
            progressView.setArcReveal(0f);
            if (arcRevealAnimator != null) arcRevealAnimator.cancel();
            arcRevealAnimator = ValueAnimator.ofFloat(0f, 1f);
            arcRevealAnimator.addUpdateListener(a -> progressView.setArcReveal((float) a.getAnimatedValue()));
            arcRevealAnimator.setStartDelay(420L);
            arcRevealAnimator.setDuration(380L);
            arcRevealAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            arcRevealAnimator.start();
        }
        return true;
    }

    private ValueAnimator arcRevealAnimator, arcFadeAnimator;
    private boolean rowShown = true, sentHidden;
    private float arcFadeK = 1f;

    private void animateArcFade(boolean show) {
        if (arcFadeAnimator != null) arcFadeAnimator.cancel();
        if (arcRevealAnimator != null) arcRevealAnimator.cancel();
        arcFadeAnimator = ValueAnimator.ofFloat(arcFadeK, show ? 1f : 0f);
        arcFadeAnimator.addUpdateListener(a -> {
            arcFadeK = (float) a.getAnimatedValue();
            progressView.setArcFade(arcFadeK);
            progressView.setArcReveal(0.7f + 0.3f * arcFadeK);
        });
        arcFadeAnimator.setDuration(show ? 320L : 240L);
        arcFadeAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        arcFadeAnimator.start();
    }

    private void resetArcFade() {
        if (arcFadeAnimator != null) arcFadeAnimator.cancel();
        arcFadeK = 1f;
        progressView.setArcFade(1f);
    }

    private void animateArcReveal(boolean open) {
        if (arcRevealAnimator != null) arcRevealAnimator.cancel();
        if (!open) return;
        resetArcFade();
        progressView.setArcReveal(0f);
        arcRevealAnimator = ValueAnimator.ofFloat(0f, 1f);
        arcRevealAnimator.addUpdateListener(a -> progressView.setArcReveal((float) a.getAnimatedValue()));
        arcRevealAnimator.setStartDelay(140L);
        arcRevealAnimator.setDuration(380L);
        arcRevealAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        arcRevealAnimator.start();
    }

    private final int[] pourLoc = new int[2];

    private void updateRow(RoundVideoSession.State state) {
        final boolean show = state == RoundVideoSession.State.IDLE
                || state == RoundVideoSession.State.STARTING
                || state == RoundVideoSession.State.RECORDING;
        if (sentHidden) return;
        if (show == rowShown) return;
        rowShown = show;
        if (!show) zoomDial.setShown(false);
        updateRowFocus();
        animateArcFade(show);
        if (!show && lastBitmap != null && !lastBitmap.isRecycled()) {
            try {
                delegate.setRecordPlaceholderFrame(Bitmap.createScaledBitmap(lastBitmap, dp(64), dp(64), true));
            } catch (Throwable ignore) {
            }
        }
        if (!show && session != null) {
            final ArrayList<Bitmap> keyframes = session.getPreviewKeyframes(Math.max(1L, getCurrentDurationMs()));
            if (!keyframes.isEmpty()) delegate.setRecordPlaceholderKeyframes(keyframes);
        }
        final float to = show ? lockGateK : 0f;
        if (!ControlIconStyle.animationsEnabled()) {
            if (arcFadeAnimator != null) arcFadeAnimator.cancel();
            arcFadeK = show ? 1f : 0f;
            progressView.setArcFade(arcFadeK);
            progressView.setArcReveal(1f);
            for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
                final View child = buttonsLayout.getChildAt(i);
                child.animate().cancel();
                child.setAlpha(to * islandAlpha(child));
                child.setScaleX(show ? 1f : 0.6f);
                child.setScaleY(show ? 1f : 0.6f);
            }
            shapeIsland.setOpen(false);
            shapeIsland.animate().cancel();
            setShapeOpacity(to, 0, 0);
            shapeIsland.setScaleX(1f);
            shapeIsland.setScaleY(1f);
            return;
        }
        for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
            View child = buttonsLayout.getChildAt(i);
            child.animate().cancel();
            child.setTranslationX(0f);
            child.setTranslationY(0f);
            if (child instanceof ImageView) ((ImageView) child).setImageAlpha(255);
            child.animate().alpha(to * islandAlpha(child)).scaleX(show ? 1f : 0.6f).scaleY(show ? 1f : 0.6f).setStartDelay(0)
                    .setDuration(show ? 320L : 200L).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        }
        if (shapeIsland.getVisibility() == VISIBLE) {
            shapeIsland.setOpen(false);
            shapeIsland.animate().cancel();
            setShapeOpacity(to, 0, show ? 320 : 200);
            shapeIsland.animate().scaleX(show ? 1f : 0.6f).scaleY(show ? 1f : 0.6f).setStartDelay(0)
                    .setDuration(show ? 320L : 200L).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        }
    }

    private float lockGateK = 1f;
    private static final Interpolator LOCK_CASCADE_CURVE = new OvershootInterpolator(1.1f);

    private void setLockGate(boolean on, boolean animated) {
        animated = animated && ControlIconStyle.animationsEnabled();
        final float to = on ? 1f : 0f;
        if (lockGateK == to) return;
        lockGateK = to;
        updateRowFocus();
        if (!rowShown) return;
        final int n = buttonsLayout.getChildCount();
        for (int i = 0; i < n; i++) {
            View child = buttonsLayout.getChildAt(i);
            child.animate().cancel();
            if (!animated) {
                child.setAlpha(to * islandAlpha(child));
                child.setScaleX(on ? 1f : 0.6f);
                child.setScaleY(on ? 1f : 0.6f);
                continue;
            }
            if (on) {
                child.setScaleX(0.8f);
                child.setScaleY(0.8f);
            }
            child.animate().alpha(to * islandAlpha(child)).scaleX(on ? 1f : 0.6f).scaleY(on ? 1f : 0.6f)
                    .setStartDelay(on ? 72L + 22L * (n - 1 - i) : 0)
                    .setDuration(on ? 240L : 160L).setInterpolator(on ? LOCK_CASCADE_CURVE : CubicBezierInterpolator.EASE_OUT_QUINT).start();
        }
        if (shapeIsland.getVisibility() == VISIBLE) {
            shapeIsland.animate().cancel();
            setShapeOpacity(to, on ? 50 : 0, animated ? (on ? 240 : 160) : 0);
        }
    }

    private void updateRowFocus() {
        final boolean shown = rowShown && !sentHidden && !closing && lockGateK > 0f;
        buttonsLayout.setDescendantFocusability(shown ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        buttonsLayout.setImportantForAccessibility(shown ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        final boolean shapes = shown && !plainRound;
        shapeIsland.setEnabled(shapes);
        shapeIsland.setFocusable(shapes);
        shapeIsland.setImportantForAccessibility(shapes ? IMPORTANT_FOR_ACCESSIBILITY_YES
                : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (!shown) {
            resetShapeOptions();
            cancelFlashGesture();
        }
    }

    private static void placeButton(View child, int left) {
        if (child.getVisibility() == GONE) return;
        final int x = left - dp(3);
        child.layout(x, 0, x + child.getMeasuredWidth(), child.getMeasuredHeight());
    }

    private void placeRow() {
        final int width = getMeasuredWidth(), height = getMeasuredHeight();
        if (width <= 0 || height <= 0) return;
        final boolean centered = AppConfig.centerCameraControlButtons;
        final boolean right = !centered && AppConfig.cameraControlButtonsRight;
        final boolean dual = dualButton.getVisibility() != GONE;
        final boolean shapes = shapeIsland.getVisibility() != GONE;
        final boolean anchored = readControlsAnchor(width, height);
        final int side = dp(ISLAND), edge = dp(12);
        final int stop = anchored ? anchorLoc[0] : right ? 0 : width;
        final int left = right && anchored ? stop + side / 2 + dp(12) : edge;
        final int end = !right && anchored ? stop - side / 2 - dp(12) : width - edge;
        final int top = anchored ? anchorLoc[1] - dp(ISLAND / 2f + 3)
                : height - getPaddingBottom() - dp(ISLAND + 3 + 40);
        buttonsLayout.setTranslationY(top);
        int flash, flip, dualLeft;
        shapeTop = top;
        if (centered) {
            final int count = 2 + (dual ? 1 : 0) + (shapes ? 1 : 0);
            final int first = Math.max(left + side / 2, width - stop);
            final boolean split = anchored && shapes && stop - first < count * (side + dp(12));
            final int intervals = split ? count - 1 : count;
            final float spacing = anchored ? (stop - first) / (float) intervals
                    : Math.min(dp(64), (end - left - side) / (float) (count - 1));
            final int start = anchored ? first - side / 2 : Math.round((width - side - spacing * (count - 1)) / 2f);
            flash = start;
            flip = start + Math.round(spacing);
            dualLeft = start + Math.round(2 * spacing);
            if (split) {
                shapeRight = start + side;
                shapeTop -= side + dp(ChatActivityEnterView.VM_ROW_GAP);
            } else {
                shapeRight = start + Math.round((count - 1) * spacing) + side;
            }
        } else {
            final int count = 2 + (dual ? 1 : 0) + (shapes ? 1 : 0);
            final int gap = Math.max(dp(6), Math.min(dp(12), (end - left - count * side) / (count - 1)));
            final int step = side + gap;
            flash = right ? end - side - step : left;
            flip = flash + step;
            dualLeft = right ? flash - step : flip + step;
            shapeRight = right ? (dual ? dualLeft : flash) - gap : (dual ? dualLeft : flip) + step + side;
        }
        placeButton(flashButton, flash);
        placeButton(switchCameraButton, flip);
        placeButton(dualButton, dualLeft);
        if (!shapes) return;
        if (shapeRight - side < left || shapeRight > end) {
            shapeTop -= side + dp(12);
            shapeRight = right ? end : left + side;
        }
        shapeMinLeft = centered && shapeTop != top ? flash : left;
        shapeIsland.setTranslationY(shapeTop);
        positionShapes(shapeIsland.currentWidth());
    }

    private float shapeOpacity;
    private ValueAnimator shapeFade;

    private void setShapeOpacity(float target, int delay, int duration) {
        if (shapeFade != null) {
            shapeFade.cancel();
            shapeFade = null;
        }
        if (duration == 0 || target == shapeOpacity || !ControlIconStyle.animationsEnabled()) {
            shapeOpacity = target;
            shapeIsland.setAlpha(shapeOpacity * buttonsLayout.getAlpha());
            return;
        }
        shapeFade = ValueAnimator.ofFloat(shapeOpacity, target);
        shapeFade.setStartDelay(delay);
        shapeFade.setDuration(duration);
        shapeFade.setInterpolator(target > 0 ? CubicBezierInterpolator.EASE_OUT : CubicBezierInterpolator.EASE_OUT_QUINT);
        shapeFade.addUpdateListener(a -> {
            shapeOpacity = (float) a.getAnimatedValue();
            shapeIsland.setAlpha(shapeOpacity * buttonsLayout.getAlpha());
        });
        shapeFade.start();
    }

    private void resetShapeOptions() {
        shapeIsland.setOpen(false);
        shapeIsland.finishWidthAnimation();
        positionShapes(shapeIsland.currentWidth());
    }

    private boolean coveredByShapes(View button) {
        if (shapeIsland == null || !shapeOptionsShown || shapeTop != buttonsLayout.getTranslationY()) return false;
        final float width = shapeIsland.isOpen() ? dp(VideoMessageShapeIsland.OPEN_DP) : shapeIsland.currentWidth();
        final float right = Math.max(shapeRight, shapeMinLeft + width);
        return button.getRight() > right - width - dp(3) && button.getLeft() < right + dp(3);
    }

    private void positionShapes(float width) {
        if (shapeIsland.getVisibility() == GONE || shapeIsland.getLayoutParams() == null) return;
        final float right = Math.max(shapeRight, shapeMinLeft + width);
        shapeIsland.setTranslationX(right + dp(3) - shapeIsland.getLayoutParams().width);
        final boolean wasOpen = shapeOptionsShown;
        shapeOptionsShown = shapeIsland.isOpen() || width > dp(VideoMessageShapeIsland.CLOSED_DP);
        if (!wasOpen && !shapeOptionsShown) return;
        for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
            final View button = buttonsLayout.getChildAt(i);
            final boolean covered = coveredByShapes(button);
            final boolean wasCovered = button.getImportantForAccessibility() == IMPORTANT_FOR_ACCESSIBILITY_NO;
            if (wasCovered != covered) {
                button.setFocusable(!covered);
                button.setImportantForAccessibility(covered ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            }
            if ((!covered && !wasCovered) || button.getVisibility() == GONE || !rowShown || sentHidden || lockGateK == 0f) continue;
            if (!wasCovered) {
                button.animate().cancel();
                button.setScaleX(1f);
                button.setScaleY(1f);
            }
            final float gap = Math.max(right - width - button.getRight(), button.getLeft() - right) + dp(3);
            final float visible = covered ? Utilities.clamp01(gap / dp(6f)) : 1f;
            button.setAlpha(visible * islandAlpha(button));
        }
    }

    private boolean shapeOptionsShown;

    private boolean isRecordingState() {
        return stateInfo != null
                && stateInfo.getState() == RoundVideoSession.State.RECORDING;
    }

    private void setRecordingUiFrameClockActive(boolean active) {
        if (active == recordingUiFallbackRegistered) return;
        recordingUiFallbackRegistered = active;
        lastPreviewUiFrameRealtimeNs = 0L;
        if (active) {
            Choreographer60FpsContent.getInstance().addFrameCallback(
                    recordingUiFallback,
                    30
            );
        } else {
            Choreographer60FpsContent.getInstance().removeFrameCallback(recordingUiFallback);
        }
        dispatchRecordingUiFrameClockActive(active);
    }

    private void updateRecordingUiFrame() {
        RoundVideoSession.StateInfo info = stateInfo;
        if (info == null || info.getState() != RoundVideoSession.State.RECORDING) return;
        long duration = Math.min(
                info.getMaximumDurationMs(),
                info.getRecordedDurationMs()
                        + SystemClock.elapsedRealtime()
                        - info.getRecordingStartedAtRealtimeMs()
        );
        lastVisibleDurationMs = duration;
        progressView.setProgress(duration / (float) info.getMaximumDurationMs());
        if (lockGateK < 1f && delegate.isRecordLocked()) setLockGate(true, true);
        dispatchRecordingUiFrame(duration);
    }

    private final class SessionListener implements RoundVideoSession.Listener {
        private final Object token;
        private final long userId = UserConfig.getInstance(currentAccount).getClientUserId();
        private final long accountSession = app.nimarkogram.messenger.notifications.InAppNotifications.session(currentAccount);

        SessionListener(Object token) {
            this.token = token;
        }
        @Override
        public void onStateChanged(@NonNull RoundVideoSession.StateInfo info) {
            if (sessionToken != token) return;
            if (sendDetached) {
                stateInfo = info;
                return;
            }
            RoundVideoSession.State previous = stateInfo == null ? null : stateInfo.getState();
            stateInfo = info;
            if (previous == RoundVideoSession.State.RECORDING
                    && info.getState() != RoundVideoSession.State.RECORDING) {
                saveLastCameraBitmap();
                cancelCameraFlipAnimation();
            }
            lastVisibleDurationMs = Math.max(lastVisibleDurationMs, info.getRecordedDurationMs());
            if (info.getState() != RoundVideoSession.State.RESUMING && info.getState() != RoundVideoSession.State.STARTING) {
                resumingFromPreview = false;
                hideResumeBridge(info.getState() == RoundVideoSession.State.RECORDING);
            }
            if (info.getState() == RoundVideoSession.State.RECORDING) {
                stopHeavyOperations();
                hideInitialPlaceholder();
                setRecordingUiFrameClockActive(true);
                updateRecordingUiFrame();
                if (!startedNotificationSent) {
                    startedNotificationSent = true;
                    NotificationCenter.getInstance(currentAccount).postNotificationName(
                            NotificationCenter.recordStarted,
                            recordingGuid,
                            false
                    );
                }
            } else {
                setRecordingUiFrameClockActive(false);
                if (!resumingFromPreview) dispatchRecordingUiFrameClockActive(false);
                progressView.setProgress(
                        info.getRecordedDurationMs() / (float) info.getMaximumDurationMs()
                );
            }
            if (info.getState() == RoundVideoSession.State.COMPLETED
                    || info.getState() == RoundVideoSession.State.ERROR
                    || info.getState() == RoundVideoSession.State.RELEASED) {
                cancelCameraFlipAnimation();
                if (info.getState() != RoundVideoSession.State.COMPLETED || scheduledSend == null) {
                startHeavyOperations();
                }
            }
            if ((previous == RoundVideoSession.State.RECORDING || previous == RoundVideoSession.State.STARTING)
                    && info.getState() == RoundVideoSession.State.PAUSING) {
                postRecordStopped(2);
            }
            if (sessionToken != token || session == null || stateInfo != info || sendDetached) return;
            updateButtons();
            updateRow(info.getState());
            if (info.getState() == RoundVideoSession.State.RECORDING) {
                updateDualAvailability();
                if (currentShape != 0 && !shapeLoopPosted) {
                    session.setShapeRadii(RoundVideoShapes.profile(currentShape).clone());
                    setShownShape(currentShape == 0 ? null : RoundVideoShapes.profile(currentShape).clone());
                }
                pipWasOut = false;
                pushPip();
            }
            if (pendingSend != null && !finishRequested) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (sessionToken == token) finishPendingSend();
                });
            }
            if (info.isPreviewPlaying() || info.getState() == RoundVideoSession.State.RECORDING) {
                if (interruptedRecording == token || getWindowVisibility() != VISIBLE) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (sessionToken != token) return;
                        if (interruptedRecording == token) {
                            interruptedRecording = null;
                            interruptRecording();
                        } else if (getWindowVisibility() != VISIBLE) {
                            pauseForHiddenWindow();
                        }
                    });
                }
            }
        }

        @Override
        public void onCameraCapabilitiesChanged(
                @NonNull RoundVideoSession.CameraCapabilities cameraCapabilities
        ) {
            if (sessionToken != token) return;
            capabilities = cameraCapabilities;
            zoomDial.setMaxRatio(Math.min(10f, cameraCapabilities.getMaximumZoomRatio()));
            if (cameraCapabilities.getActiveFacing() != null) {
                SharedSettings.roundVideoLastCamera.set(cameraCapabilities.getActiveFacing());
            }
            if (isDualRuledOut()) updateDualAvailability();
            updateButtons();
        }

        @Override
        public void onCameraSwitchStarted(@NonNull RoundVideoSession.CameraFacing facing) {
            if (sessionToken != token) return;
            startCameraFlipAnimation(facing);
        }

        @Override
        public void onCameraSwitchCompleted(@NonNull RoundVideoSession.CameraFacing facing) {
            if (sessionToken != token) return;
            cameraFlipSessionReady = true;
            FileLog.d("RoundVideo camera flip session ready: facing=" + facing
                    + ", elapsedMs=" + getCameraFlipElapsedMs());
            maybeFinishCameraFlip();
        }

        @Override
        public void onLivePreviewFirstFrame() {
            if (sessionToken != token || sendDetached || closing) return;
            hideInitialPlaceholder();
            hideResumeBridge(true);
        }

        @Override
        public void onCameraSwitchFirstFrame() {
            if (sessionToken != token) return;
            cameraFlipFirstFrameReady = true;
            FileLog.d("RoundVideo camera flip first frame: elapsedMs="
                    + getCameraFlipElapsedMs());
            maybeFinishCameraFlip();
        }

        @Override
        public void onPreviewReady(long durationMs, long trimStartMs, long trimEndMs) {
            if (sessionToken != token) return;
            previewFrameShown = previewFrameReported = previewTextureUpdated = false;
            progressView.setProgress(durationMs / 60_000f);
            muted = false;
            muteImageView.setAlpha(0f);
            if (pendingSend != null) return;
            File previewFile = session == null ? null : session.getPreviewFile();
            if (previewFile == null) return;
            videoEditedInfo = createVideoEditedInfo(previewFile, durationMs, null);
            videoEditedInfo.startTime = trimStartMs > 0 ? trimStartMs : -1;
            videoEditedInfo.endTime = trimEndMs < durationMs ? trimEndMs : -1;
            NotificationCenter.getInstance(currentAccount).postNotificationName(
                    NotificationCenter.audioDidSent,
                    recordingGuid,
                    videoEditedInfo,
                    previewFile.getAbsolutePath(),
                    session.getPreviewKeyframes(durationMs)
            );
            float duration = Math.max(1L, durationMs);
            dispatchTrimRange(trimStartMs / duration, trimEndMs / duration);
        }

        @Override
        public void onPreviewFirstFrame() {
            if (sessionToken != token || sendDetached || closing) return;
            onPreviewFrame(true);
            hideInitialPlaceholder();
        }

        @Override
        public void onCompleted(@NonNull RoundVideoSession.Result result) {
            if (sessionToken != token) return;
            if (!app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(currentAccount, userId, accountSession)) {
                final RoundVideoSession retired = session;
                sessionToken = null;
                session = null;
                pendingSend = null;
                sendDetached = false;
                if (upload != null) upload.release(true);
                upload = null;
                releaseAudioFocus(token);
                if (retired != null) retired.release();
                return;
            }
            completeSend(result);
        }

        @Override
        public void onError(@NonNull Exception error) {
            if (sessionToken != token) return;
            if (scheduledSend != null) {
                FileLog.e(error);
                discardScheduledSend(scheduledSend, true, 6);
                return;
            }
            startHeavyOperations();
            FileLog.e(error);
            if (upload != null) upload.release(true);
            upload = null;
            releaseAudioFocus(token);
            if (sendDetached) {
                sendDetached = false;
                session = null;
                sessionToken = null;
                return;
            }
            if (startedNotificationSent) {
                postRecordStopped(6);
            } else {
            NotificationCenter.getInstance(currentAccount).postNotificationName(
                    NotificationCenter.recordStartError,
                    recordingGuid
            );
        }
            startAnimation(false, false);
        }
    }

    private void stopHeavyOperations() {
        if (heavyOperationsStopped) return;
        heavyOperationsStopped = true;
        NotificationCenter.getGlobalInstance().postNotificationName(
                NotificationCenter.stopAllHeavyOperations,
                512
        );
    }

    private void startHeavyOperations() {
        if (!heavyOperationsStopped) return;
        heavyOperationsStopped = false;
        NotificationCenter.getGlobalInstance().postNotificationName(
                NotificationCenter.startAllHeavyOperations,
                512
        );
    }

    private void pauseForPreview() {
        if (session == null || stateInfo == null
                || stateInfo.getState() != RoundVideoSession.State.RECORDING) {
            return;
        }
        final RoundVideoSession owner = session;
        postRecordStopped(2);
        if (session == owner && recordingToken() != null) owner.pauseRecording();
    }

    private void postRecordStopped(int reason) {
        if (stopNotificationSent && reason == 2) return;
        stopNotificationSent = true;
        NotificationCenter.getInstance(currentAccount).postNotificationName(
                NotificationCenter.recordStopped,
                recordingGuid,
                reason
        );
    }

    private long getCurrentDurationMs() {
        if (session == null || stateInfo == null) return 0L;
        if (stateInfo.getState() == RoundVideoSession.State.RECORDING) {
            return session.getRecordedDurationMs();
        }
        return stateInfo.getRecordedDurationMs();
    }

    private void applyExternalTrim() {
        if (session == null || stateInfo == null || videoEditedInfo == null) return;
        long duration = stateInfo.getRecordedDurationMs();
        long start = Math.max(0L, videoEditedInfo.startTime);
        long end = videoEditedInfo.endTime < 0
                ? duration
                : Math.min(duration, videoEditedInfo.endTime);
        session.setTrimRange(start, end);
    }

    private void completeSend(@NonNull RoundVideoSession.Result result) {
        final ScheduledSend scheduled = scheduledSend;
        if (scheduled != null) {
            if (scheduled.result != null) return;
            scheduled.result = result;
            if (!isCurrentScheduledSend(scheduled)) {
                discardScheduledSend(scheduled, true, 6);
                return;
            }
            releaseAudioFocus(scheduled.token);
            startHeavyOperations();
            if (!isCurrentScheduledSend(scheduled)) {
                discardScheduledSend(scheduled, true, 6);
                return;
            }
            try {
                final BottomSheet.Builder builder = AlertsCreator.createScheduleDatePickerDialog(
                        scheduled.activity, scheduled.dialogId, -1, scheduled.options.scheduleRepeatPeriod,
                        (notify, scheduleDate, scheduleRepeatPeriod) -> {
                            if (!isCurrentScheduledSend(scheduled) || scheduleDate <= 0) {
                                discardScheduledSend(scheduled, true, 6);
                                return;
                            }
                            scheduledSend = null;
                            scheduled.picker = null;
                            pendingSend = null;
                            deliverResult(scheduled.result, new SendOptions(notify, scheduleDate, scheduleRepeatPeriod,
                                    scheduled.options.ttl, scheduled.options.effectId, scheduled.options.stars),
                                    scheduled.token, scheduled.upload);
                        }, () -> discardScheduledSend(scheduled, true, 6), resourcesProvider);
                final BottomSheet picker = builder == null ? null : builder.create();
                if (scheduledSend != scheduled) {
                    if (picker != null) picker.dismiss();
                    return;
                }
                scheduled.picker = picker;
                if (picker == null || !picker.isShowing() || !isCurrentScheduledSend(scheduled)) {
                    discardScheduledSend(scheduled, true, 6);
                }
            } catch (Exception error) {
                FileLog.e(error);
                discardScheduledSend(scheduled, true, 6);
            }
            return;
        }
        SendOptions options = pendingSend;
        if (options == null) return;
        pendingSend = null;
        deliverResult(result, options, sessionToken, upload);
    }

    private boolean isCurrentScheduledSend(ScheduledSend owner) {
        if (delegate instanceof BaseFragment) {
            final BaseFragment fragment = (BaseFragment) delegate;
            if (fragment.isFinished || fragment.isPaused() || fragment.getCurrentAccount() != currentAccount) return false;
        }
        return owner != null && scheduledSend == owner && sessionToken == owner.token && session == owner.session
                && upload == owner.upload && pendingSend == owner.options && !sent
                && UserConfig.selectedAccount == currentAccount
                && app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(currentAccount, owner.userId, owner.accountSession)
                && owner.activity != null && !owner.activity.isFinishing() && !owner.activity.isDestroyed()
                && owner.fragmentView != null && delegate.getParentActivity() == owner.activity
                && delegate.getFragmentView() == owner.fragmentView
                && delegate.getClassGuid() == recordingGuid && delegate.getDialogId() == owner.dialogId
                && delegate.isInScheduleMode() && isAttachedToWindow() && getWindowVisibility() == VISIBLE;
    }

    private void discardScheduledSend(ScheduledSend owner, boolean animate, int reason) {
        if (owner == null || scheduledSend != owner) return;
        scheduledSend = null;
        if (pendingSend == owner.options) pendingSend = null;
        final BottomSheet picker = owner.picker;
        owner.picker = null;
        final boolean current = session == owner.session && sessionToken == owner.token;
        if (current) {
            sessionToken = null;
            session = null;
            finishRequested = false;
        }
        if (upload == owner.upload) upload = null;
        if (current) {
            restoreWindow();
            setRecordingUiFrameClockActive(false);
            cancelCameraFlipAnimation();
            if (zoomResetAnimator != null) zoomResetAnimator.cancel();
            if (zoomDialAnimator != null) zoomDialAnimator.cancel();
            removeCallbacks(dualAfterZoom);
            if (sessionToken == null) {
                clearFrontLight();
                releaseAudioFocus(owner.token);
                startHeavyOperations();
            }
        }
        owner.session.cancel();
        owner.session.release();
        if (owner.upload != null) owner.upload.release(true);
        if (owner.result != null) owner.result.getFile().delete();
        if (picker != null) picker.dismiss();
        if (!current || sessionToken != null) return;
        postRecordStopped(reason);
        if (sessionToken != null) return;
        if (animate) {
            startAnimation(false, false);
        } else {
            opened = false;
            dispatchAnimationState(false, false);
            if (sessionToken == null) setVisibility(INVISIBLE);
        }
    }

    private void releaseAudioFocus(Object token) {
        if (token == null || audioFocusToken != token) return;
        final long generation = audioFocusGeneration;
        audioFocusToken = null;
        interruptedRecording = null;
        audioFocusGeneration = -1;
        MediaController.getInstance().releaseRecordingAudioFocus(generation);
    }

    private void deliverResult(RoundVideoSession.Result result, SendOptions options,
                               Object token, TelegramRoundVideoUpload sendingUpload) {
        sent = true;
        if (upload == sendingUpload) upload = null;
        TelegramRoundVideoUpload.UploadInfo uploadInfo = sendingUpload == null
                ? null
                : sendingUpload.getUploadInfo(result.getOutputId(), result.getFile());
        VideoEditedInfo info = createVideoEditedInfo(
                result.getFile(),
                result.getDurationMs(),
                uploadInfo
        );
        info.muted = !result.hasAudio();
        info.resultWidth = info.originalWidth = result.getFrameWidth();
        info.resultHeight = info.originalHeight = result.getFrameHeight();
        info.displayMetadata = result.getDisplayMetadata();
        MediaController.PhotoEntry entry = new MediaController.PhotoEntry(
                0,
                0,
                0,
                result.getFile().getAbsolutePath(),
                0,
                true,
                0,
                0,
                0
        );
        entry.ttl = options.ttl;
        entry.effectId = options.effectId;
        try {
        delegate.sendMedia(
                entry,
                info,
                options.notify,
                options.scheduleDate,
                options.scheduleRepeatPeriod,
                false,
                options.stars
        );
        } finally {
            if (sendingUpload != null) sendingUpload.release(false);
            releaseAudioFocus(token);
            if (sendDetached && sessionToken == token) {
                sendDetached = false;
                session = null;
                sessionToken = null;
            }
        }
    }

    private VideoEditedInfo createVideoEditedInfo(
            @NonNull File file,
            long durationMs,
            TelegramRoundVideoUpload.UploadInfo uploadInfo
    ) {
        VideoEditedInfo info = new VideoEditedInfo();
        info.startTime = -1;
        info.endTime = -1;
        info.estimatedDuration = durationMs;
        info.estimatedSize = Math.max(1L, uploadInfo == null ? file.length() : uploadInfo.size);
        info.roundVideo = true;
        info.framerate = session == null || session.getActiveFrameRate() == null
                ? RoundVideoSession.FrameRate.FPS_30.getValue()
                : session.getActiveFrameRate().getValue();
        int outputSize = activeOutputResolution == null
                ? RoundVideoSession.OutputResolution.P480.getSize()
                : activeOutputResolution.getSize();
        info.resultWidth = info.originalWidth = outputSize;
        info.resultHeight = info.originalHeight = outputSize;
        info.originalPath = file.getAbsolutePath();
        if (uploadInfo != null) {
            info.file = uploadInfo.inputFile;
            info.encryptedFile = uploadInfo.encryptedFile;
            info.key = uploadInfo.key;
            info.iv = uploadInfo.iv;
        }
        return info;
    }

    private void switchCamera() {
        if (session == null || stateInfo == null || capabilities == null
                || !stateInfo.canControlCamera() || cameraFlipInProgress) {
            return;
        }
        RoundVideoSession.CameraFacing facing =
                capabilities.getRequestedFacing() == RoundVideoSession.CameraFacing.FRONT
                        ? RoundVideoSession.CameraFacing.BACK
                        : RoundVideoSession.CameraFacing.FRONT;
        if (dualOn && pipK > 0.95f) {
            startSwap();
            flipGlyph.spin();
            return;
        }
        session.armFlip();
        if (session.setCameraFacing(facing)) {
            flipGlyph.spin();
        }
    }

    private void toggleFlash() {
        if (session == null || stateInfo == null || capabilities == null) return;
        if (session.setFlashEnabled(!stateInfo.isFlashEnabled())) {
            updateFlashIcon();
        }
    }

    private float flashTintK;
    private ValueAnimator flashTintAnimator;
    private GradientDrawable flashTint;
    private View flashLevelView;
    private boolean flashLevelActive, flashTouchDown;
    private float flashLevel = MessagesController.getGlobalMainSettings().getFloat("vm_flash_level", 1f);
    private float flashLevelStretchK, flashLevelDownY, flashLevelDownLevel;
    private int flashLevelLastTick = -1;

    private final Paint flashTintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void animateFlashTint(boolean on) {
        if (flashTint == null) {
            flashTint = new GradientDrawable();
            flashTint.setShape(GradientDrawable.OVAL);
            flashTint.setColor(0xE6FFD60A);
            if (Build.VERSION.SDK_INT >= 23) flashButton.setForeground(new Drawable() {
                private final PorterDuffColorFilter boltFilter = new PorterDuffColorFilter(0xFF2A2A2A, PorterDuff.Mode.SRC_IN);
                private final Rect oldBounds = new Rect();

                @Override
                public void draw(@NonNull Canvas canvas) {
                    if (flashTintK <= 0.001f) return;
                    flashTintPaint.setColor(0xE6FFD60A);
                    final float dayLight = resourcesProvider != null && resourcesProvider.isDark() ? 0f : frontLight.getAlpha();
                    flashTintPaint.setAlpha((int) (0xE6 * flashTintK * (1f - dayLight)));
                    canvas.drawCircle(flashButton.getWidth() / 2f, flashButton.getHeight() / 2f,
                            Math.min(flashButton.getWidth(), flashButton.getHeight()) / 2f - AndroidUtilities.dpf2(3) + AndroidUtilities.dpf2(.5f), flashTintPaint);
                    final Drawable icon = flashButton.getDrawable();
                    if (icon == null) return;
                    final int iw = icon.getIntrinsicWidth(), ih = icon.getIntrinsicHeight();
                    oldBounds.set(icon.getBounds());
                    icon.setBounds((flashButton.getWidth() - iw) / 2, (flashButton.getHeight() - ih) / 2, (flashButton.getWidth() + iw) / 2, (flashButton.getHeight() + ih) / 2);
                    icon.setColorFilter(boltFilter);
                    icon.setAlpha((int) (255 * flashTintK));
                    icon.draw(canvas);
                    icon.setAlpha(255);
                    icon.setColorFilter(flashButton.getColorFilter());
                    icon.setBounds(oldBounds);
                }

                @Override public void setAlpha(int alpha) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            });
        }
        if (flashTintAnimator != null) flashTintAnimator.cancel();
        flashTintAnimator = ValueAnimator.ofFloat(flashTintK, on ? 1f : 0f);
        flashTintAnimator.addUpdateListener(a -> {
            flashTintK = (float) a.getAnimatedValue();
            final int inset = dp(3);
            flashTint.setBounds(inset, inset, flashButton.getWidth() - inset, flashButton.getHeight() - inset);
            flashTint.setAlpha((int) (255 * flashTintK));
            flashButton.invalidate();
        });
        flashTintAnimator.setDuration(220);
        flashTintAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        flashTintAnimator.start();
        if (!ControlIconStyle.animationsEnabled()) flashTintAnimator.end();
    }

    private boolean startFlashLevel() {
        if (!canChangeRecording() || capabilities == null
                || capabilities.getFlashType() == RoundVideoSession.FlashType.NONE) return false;
        if (!stateInfo.isFlashEnabled()) toggleFlash();
        shapeIsland.setOpen(false);
        flashLevelActive = true;
        flashLevelLastTick = Math.round(flashLevel * 10);
        if (flashLevelView == null) {
            flashLevelView = new View(getContext()) {
                private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF r = new RectF();
                private final Path clip = new Path(), level = new Path();

                @Override
                protected void onDraw(@NonNull Canvas canvas) {
                    if (flashLevelStretchK <= 0.001f) return;
                    flashButton.getLocationInWindow(pourLoc);
                    final int bx = pourLoc[0], by = pourLoc[1];
                    getLocationInWindow(pourLoc);
                    final float cx = bx - pourLoc[0] + flashButton.getWidth() / 2f;
                    final float bottom = by - pourLoc[1] + flashButton.getHeight() - dp(3);
                    final float w = dp(ISLAND);
                    final float h = w + (dp(160) - w) * flashLevelStretchK;
                    r.set(cx - w / 2f, bottom - h, cx + w / 2f, bottom);
                    glass.setColor(0xF2F2F2F0);
                    glass.setShadowLayer(dp(8), 0, dp(2), 0x29000000);
                    canvas.drawRoundRect(r, w / 2f, w / 2f, glass);
                    clip.rewind();
                    clip.addRoundRect(r, w / 2f, w / 2f, Path.Direction.CW);
                    level.rewind();
                    level.addRect(r.left - 1, r.bottom - r.height() * flashLevel, r.right + 1, r.bottom + 1, Path.Direction.CW);
                    clip.op(level, Path.Op.INTERSECT);
                    fill.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0xF5FFFFF7, 0xF5FFF2C7, Shader.TileMode.CLAMP));
                    canvas.drawPath(clip, fill);
                    final Drawable icon = flashButton.getDrawable();
                    if (icon != null) {
                        final int iw = icon.getIntrinsicWidth(), ih = icon.getIntrinsicHeight();
                        canvas.save();
                        canvas.translate(cx - iw / 2f, bottom - w / 2f - ih / 2f);
                        icon.draw(canvas);
                        canvas.restore();
                    }
                }
            };
            addView(flashLevelView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        }
        animateFlashStretch(1f);
        return true;
    }

    private ValueAnimator flashStretchAnimator;

    private void animateFlashStretch(float to) {
        if (flashStretchAnimator != null) flashStretchAnimator.cancel();
        flashStretchAnimator = ValueAnimator.ofFloat(flashLevelStretchK, to);
        flashStretchAnimator.addUpdateListener(a -> {
            flashLevelStretchK = (float) a.getAnimatedValue();
            flashButton.setAlpha(flashLevelStretchK > 0.01f ? 0f : 1f);
            if (flashLevelView != null) flashLevelView.invalidate();
        });
        flashStretchAnimator.setDuration(to > 0 ? 380 : 300);
        flashStretchAnimator.setInterpolator(to > 0 ? CubicBezierInterpolator.EASE_OUT_BACK : CubicBezierInterpolator.EASE_OUT_QUINT);
        flashStretchAnimator.start();
        if (!ControlIconStyle.animationsEnabled()) flashStretchAnimator.end();
    }

    private void cancelFlashGesture() {
        if (flashTouchDown || flashLevelActive) {
            flashButton.cancelLongPress();
            flashButton.setPressed(false);
        }
        flashTouchDown = false;
        if (flashLevelActive) {
            flashLevelActive = false;
            flashLevel = flashLevelDownLevel;
            applyScreenBrightness(flashLevel);
        }
        if (flashStretchAnimator != null) {
            flashStretchAnimator.cancel();
            flashStretchAnimator = null;
        }
        if (flashLevelStretchK != 0f) {
            flashLevelStretchK = 0f;
            flashButton.setAlpha(1f);
            if (flashLevelView != null) flashLevelView.invalidate();
        }
    }

    private boolean handleFlashLevelTouch(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            flashTouchDown = true;
            flashLevelDownY = e.getRawY();
            flashLevelDownLevel = flashLevel;
            return false;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            flashTouchDown = false;
        }
        if (!flashLevelActive) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            final float lv = Utilities.clamp(flashLevelDownLevel + (flashLevelDownY - e.getRawY()) / dp(160 - ISLAND / 2f), 1f, 0.1f);
            flashLevel = lv;
            final int tickNow = Math.round(lv * 10);
            if (tickNow != flashLevelLastTick) {
                flashLevelLastTick = tickNow;
                try {
                    app.nimarkogram.messenger.utils.VibrateUtils.performHaptic(flashButton, HapticFeedbackConstants.CLOCK_TICK);
                } catch (Exception ignore) {}
            }
            applyScreenBrightness(lv);
            if (flashLevelView != null) flashLevelView.invalidate();
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            flashLevelActive = false;
            flashButton.setPressed(false);
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                MessagesController.getGlobalMainSettings().edit().putFloat("vm_flash_level", flashLevel).apply();
            } else {
                flashLevel = flashLevelDownLevel;
                applyScreenBrightness(flashLevel);
            }
            animateFlashStretch(0f);
            return true;
        }
        return false;
    }

    private Window cameraWindow;
    private Window frontLightWindow;
    private float previousWindowBrightness = Float.NaN;
    private float appliedBrightness = Float.NaN;
    private final View frontLight;
    private BlurredBackgroundDrawable shapeGlass;
    private ValueAnimator frontLightAnimator;

    private void frontLightTo(float alpha, float fromBrightness, float toBrightness) {
        if (frontLightAnimator != null) {
            final ValueAnimator previous = frontLightAnimator;
            frontLightAnimator = null;
            previous.cancel();
        }
        final float a0 = frontLight.getAlpha();
        frontLightAnimator = ValueAnimator.ofFloat(0f, 1f);
        frontLightAnimator.addUpdateListener(an -> {
            final float t = (float) an.getAnimatedValue();
            frontLight.setAlpha(a0 + (alpha - a0) * t);
            progressView.setFlashK(frontLight.getAlpha());
            ChatActivityEnterView.vmIslandFlashK = frontLight.getAlpha();
            ChatActivityEnterView.vmOnFlashChanged();
            for (int i = 0; i < buttonsLayout.getChildCount(); i++) {
                final View b = buttonsLayout.getChildAt(i);
                if (b.getBackground() instanceof BlurredBackgroundDrawable) ((BlurredBackgroundDrawable) b.getBackground()).updateColors();
                b.invalidate();
            }
            if (shapeGlass != null) shapeGlass.updateColors();
            shapeIsland.invalidate();
            if (frontLightWindow == null || an != frontLightAnimator) return;
            final float brightness = toBrightness < 0 && t >= 1f ? -1f
                    : Math.max(0.01f, fromBrightness + ((toBrightness < 0 ? fromBrightness : toBrightness) - fromBrightness) * t);
            applyOwnedBrightness(brightness);
        });
        frontLightAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animation == frontLightAnimator && alpha == 0f) clearFrontLight();
            }
        });
        frontLightAnimator.setDuration(250);
        frontLightAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        final ValueAnimator animation = frontLightAnimator;
        animation.start();
        if (!ControlIconStyle.animationsEnabled()) animation.end();
    }

    private void applyScreenBrightness(float level) {
        applyOwnedBrightness(Math.max(0.1f, level));
    }

    private void applyOwnedBrightness(float brightness) {
        if (frontLightWindow == null || Float.isNaN(appliedBrightness)) return;
        final WindowManager.LayoutParams attributes = frontLightWindow.getAttributes();
        if (attributes.screenBrightness != appliedBrightness) {
            appliedBrightness = Float.NaN;
            return;
        }
        if (attributes.screenBrightness == brightness) return;
        attributes.screenBrightness = appliedBrightness = brightness;
        frontLightWindow.setAttributes(attributes);
    }

    private void updateFlashIcon() {
        boolean enabled = stateInfo != null && stateInfo.isFlashEnabled();
        flashButton.setContentDescription(LocaleController.getString(enabled
                ? R.string.AccDescrCameraFlashOff : R.string.AccDescrCameraFlashOn));
        if ((flashTintK > 0.5f) != enabled) animateFlashTint(enabled);
        flashGlyph.setOff(!enabled, true);
        if (flashButton.getDrawable() != flashGlyph) flashButton.setImageDrawable(flashGlyph);
    }

    private void updateButtons() {
        boolean cameraControls = stateInfo != null
                && stateInfo.canControlCamera()
                && !cameraFlipInProgress;
        switchCameraButton.setEnabled(cameraControls);
        flashButton.setEnabled(cameraControls
                && capabilities != null
                && capabilities.getFlashType() != RoundVideoSession.FlashType.NONE);
        updateFlashIcon();
    }

    private void togglePreviewMuted() {
        if (session == null || stateInfo == null
                || stateInfo.getState() != RoundVideoSession.State.PREVIEWING) {
            return;
        }
        muted = !muted;
        session.setPreviewMuted(muted);
        if (videoEditedInfo != null) videoEditedInfo.muted = muted;
        muteImageView.animate().cancel();
        if (ControlIconStyle.animationsEnabled()) {
            muteImageView.animate().alpha(muted ? 1f : 0f).setDuration(180L).start();
        } else {
            muteImageView.setAlpha(muted ? 1f : 0f);
        }
    }

    private boolean handleZoomTouch(View view, MotionEvent event) {
        if (session == null || stateInfo == null) {
            return false;
        }
        if (handlePipTouch(view, event)) {
            return true;
        }
        if (event.getPointerCount() == 1 && !pinchZoomActive && !dualOn
                && stateInfo.canControlCamera() && zoomDial.handleTouch(event)) {
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (zoomResetAnimator != null) zoomResetAnimator.cancel();
            pinchZoomActive = false;
            zoomPointerId1 = event.getPointerId(0);
            zoomPointerId2 = -1;
            if (stateInfo.getState() == RoundVideoSession.State.PREVIEWING) {
                togglePreviewMuted();
            }
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                && event.getPointerCount() == 2
                && stateInfo.canControlCamera()) {
            zoomPointerId1 = event.getPointerId(0);
            zoomPointerId2 = event.getPointerId(1);
            pinchStartDistance = pointerDistance(event, 0, 1);
            pinchZoomActive = pinchStartDistance > 0f;
            zoomProgress = 0f;
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && pinchZoomActive) {
            int index1 = event.findPointerIndex(zoomPointerId1);
            int index2 = event.findPointerIndex(zoomPointerId2);
            if (index1 < 0 || index2 < 0) {
                finishZoomGesture();
                return true;
            }
            float scale = pointerDistance(event, index1, index2) / pinchStartDistance;
            float maximumZoomRatio = capabilities == null
                    ? 1f
                    : capabilities.getMaximumZoomRatio();
            float requestedZoomRatio = 1f
                    + Math.max(0f, scale - 1f) / ZOOM_GESTURE_EFFORT;
            zoomProgress = maximumZoomRatio <= 1f
                    ? 0f
                    : clamp(
                            (requestedZoomRatio - 1f) / (maximumZoomRatio - 1f),
                            0f,
                            1f
                    );
            session.setZoom(zoomProgress);
            if (!dualOn) zoomDial.holdDial(1f + zoomProgress * (Math.max(1.01f, maximumZoomRatio) - 1f));
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_UP && pinchZoomActive) {
            int pointerId = event.getPointerId(event.getActionIndex());
            if (pointerId == zoomPointerId1 || pointerId == zoomPointerId2) {
                finishZoomGesture();
            }
            return true;
        }
        if ((event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) && pinchZoomActive) {
            finishZoomGesture();
            return true;
        }
        return true;
    }

    private static float pointerDistance(MotionEvent event, int index1, int index2) {
        return (float) Math.hypot(
                event.getX(index2) - event.getX(index1),
                event.getY(index2) - event.getY(index1)
        );
    }

    private void finishZoomGesture() {
        if (!pinchZoomActive) return;
        zoomDial.endHoldDial();
        pinchZoomActive = false;
        zoomPointerId1 = -1;
        zoomPointerId2 = -1;
        animateZoomReset();
    }

    private void animateZoomReset() {
        if (session == null) return;
        if (zoomResetAnimator != null) zoomResetAnimator.cancel();
        if (!ControlIconStyle.animationsEnabled()) {
            zoomProgress = 0f;
            zoomRatioShown = 1f;
            zoomDial.setRatio(1f);
            session.setZoom(0f);
            return;
        }
        zoomResetAnimator = ValueAnimator.ofFloat(zoomProgress, 0f);
        zoomResetAnimator.setDuration(350L);
        zoomResetAnimator.addUpdateListener(animation -> {
            zoomProgress = (float) animation.getAnimatedValue();
            if (session != null) session.setZoom(zoomProgress);
        });
        zoomResetAnimator.start();
    }

    private void clearFrontLight() {
        if (frontLightWindow == null) return;
        final Window target = frontLightWindow;
        frontLightWindow = null;
        if (frontLightAnimator != null) {
            ValueAnimator previous = frontLightAnimator;
            frontLightAnimator = null;
            previous.cancel();
        }
        frontLight.setAlpha(0f);
        progressView.setFlashK(0f);
        ChatActivityEnterView.vmIslandFlashK = 0f;
        ChatActivityEnterView.vmOnFlashChanged();
        final WindowManager.LayoutParams attributes = target.getAttributes();
        if (!Float.isNaN(previousWindowBrightness) && attributes.screenBrightness == appliedBrightness
                && previousWindowBrightness != appliedBrightness) {
            attributes.screenBrightness = previousWindowBrightness;
            target.setAttributes(attributes);
        }
        previousWindowBrightness = appliedBrightness = Float.NaN;
    }

    private void setScreenFlashEnabled(boolean enabled) {
        if (enabled) {
            if (cameraWindow == null || getWindowVisibility() != VISIBLE || recordingToken() == null) return;
            if (frontLightWindow != null && frontLightWindow != cameraWindow) clearFrontLight();
            frontLightWindow = cameraWindow;
            final float brightness = frontLightWindow.getAttributes().screenBrightness;
            if (Float.isNaN(previousWindowBrightness) || brightness != appliedBrightness) {
                previousWindowBrightness = appliedBrightness = brightness;
            }
            frontLightTo(1f, brightness < 0 ? 0.5f : brightness, Math.max(0.1f, flashLevel));
        } else if (frontLightWindow != null && !Float.isNaN(previousWindowBrightness)) {
            frontLightTo(0f, frontLightWindow.getAttributes().screenBrightness, previousWindowBrightness);
        }
    }

    private void updateTranslationY() {
        cameraContainer.setTranslationY(animationTranslationY + panTranslationY);
    }

    private void showInitialPlaceholder() {
        if (drawInitialPlaceholder) return;
        if (lastBitmap == null) {
            try {
                File file = new File(ApplicationLoader.getFilesDirFixed(), "icthumb.jpg");
                lastBitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
            } catch (Throwable ignore) {
            }
        }
        if (lastBitmap != null) {
            textureOverlayView.setImageBitmap(lastBitmap);
        } else {
            textureOverlayView.setImageResource(R.drawable.icplaceholder);
        }
        drawInitialPlaceholder = true;
        textureOverlayView.animate().cancel();
        textureOverlayView.setAlpha(1f);
        textureOverlayView.invalidate();
    }

    private void hideInitialPlaceholder() {
        if (!drawInitialPlaceholder) return;
        drawInitialPlaceholder = false;
        textureOverlayView.invalidate();
        textureOverlayView.animate().cancel();
        if (!ControlIconStyle.animationsEnabled()) {
            textureOverlayView.setAlpha(0f);
            return;
        }
        textureOverlayView.animate()
                .alpha(0f)
                .setDuration(110L)
                .setInterpolator(CubicBezierInterpolator.EASE_BOTH)
                .start();
    }

    private void startCameraFlipAnimation(
            @NonNull RoundVideoSession.CameraFacing facing
    ) {
        cameraFlipGeneration++;
        if (cameraFlipAnimator != null) {
            cameraFlipAnimator.removeAllListeners();
            cameraFlipAnimator.cancel();
            cameraFlipAnimator = null;
        }
        cameraFlipInProgress = true;
        cameraFlipSessionReady = false;
        cameraFlipFirstFrameReady = false;
        cameraFlipAnimationCompleted = false;
        cameraFlipStartedRealtimeMs = SystemClock.elapsedRealtime();
        int generation = cameraFlipGeneration;
        cameraFlipAnimator = ValueAnimator.ofFloat(0f, 1f);
        cameraFlipAnimator.setDuration(CAMERA_FLIP_MINIMUM_DURATION_MS);
        cameraFlipAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (generation != cameraFlipGeneration) return;
                cameraFlipAnimationCompleted = true;
                cameraFlipAnimator = null;
                FileLog.d("RoundVideo camera flip visual animation completed: elapsedMs="
                        + getCameraFlipElapsedMs());
                maybeFinishCameraFlip();
            }
        });
        cameraFlipAnimator.start();
        FileLog.d("RoundVideo camera flip started: facing=" + facing
                + ", minimumDurationMs=" + CAMERA_FLIP_MINIMUM_DURATION_MS);
        updateButtons();
    }

    private void maybeFinishCameraFlip() {
        if (!cameraFlipInProgress
                || !cameraFlipAnimationCompleted
                || !cameraFlipSessionReady
                || !cameraFlipFirstFrameReady) {
            return;
        }
        cameraFlipInProgress = false;
        FileLog.d("RoundVideo camera flip completed: elapsedMs="
                + getCameraFlipElapsedMs());
        updateButtons();
    }

    private void cancelCameraFlipAnimation() {
        if (!cameraFlipInProgress && cameraFlipAnimator == null) return;
        cameraFlipGeneration++;
        if (cameraFlipAnimator != null) {
            cameraFlipAnimator.removeAllListeners();
            cameraFlipAnimator.cancel();
            cameraFlipAnimator = null;
        }
        cameraFlipInProgress = false;
        cameraFlipSessionReady = false;
        cameraFlipFirstFrameReady = false;
        cameraFlipAnimationCompleted = false;
    }

    private long getCameraFlipElapsedMs() {
        return cameraFlipStartedRealtimeMs == 0L
                ? 0L
                : Math.max(0L, SystemClock.elapsedRealtime() - cameraFlipStartedRealtimeMs);
    }

    private void saveLastCameraBitmap() {
        if (!textureView.isAvailable()) return;
        Bitmap bitmap;
        if (textureViewSize > 0) {
            final int side = Math.min(textureViewSize, dp(240));
            final Bitmap raw = textureView.getBitmap(side, side);
            if (raw == null) return;
            if (recentReadback != null && !recentReadback.isRecycled()) recentReadback.recycle();
            recentReadback = raw;
            recentReadbackMs = SystemClock.uptimeMillis();
            bitmap = Bitmap.createScaledBitmap(raw, SWITCH_PREVIEW_BITMAP_SIZE, SWITCH_PREVIEW_BITMAP_SIZE, true);
        } else {
            bitmap = textureView.getBitmap(SWITCH_PREVIEW_BITMAP_SIZE, SWITCH_PREVIEW_BITMAP_SIZE);
        }
        if (bitmap == null) return;
        try {
            if (bitmap.getWidth() == 0
                    || bitmap.getHeight() == 0
                    || bitmap.getPixel(bitmap.getWidth() / 2, bitmap.getHeight() / 2) == 0) {
                return;
            }
            bitmap = applyPreviewBitmapTransform(bitmap);
            final Bitmap filled = fillAroundShape(bitmap);
            if (filled != bitmap) {
                bitmap.recycle();
                bitmap = filled;
            }
            Utilities.stackBlurBitmap(bitmap, 15);
            Bitmap previous = lastBitmap;
            lastBitmap = bitmap;
            if (previous != null && previous != bitmap && !previous.isRecycled()) {
                previous.recycle();
            }
            final Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (copy != null) Utilities.globalQueue.postRunnable(() -> {
                try (FileOutputStream stream = new FileOutputStream(
                        new File(ApplicationLoader.getFilesDirFixed(), "icthumb.jpg")
                )) {
                    copy.compress(Bitmap.CompressFormat.JPEG, 87, stream);
                } catch (Throwable ignore) {
                } finally {
                    copy.recycle();
                }
            });
        } finally {
            if (bitmap != lastBitmap) bitmap.recycle();
        }
    }

    private Bitmap fillAroundShape(@NonNull Bitmap source) {
        final int w = source.getWidth(), h = source.getHeight();
        final Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final Canvas c = new Canvas(out);
        final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawColor(Color.BLACK);
        c.save();
        c.scale(1.4f, 1.4f, w / 2f, h / 2f);
        c.drawBitmap(source, 0, 0, p);
        c.restore();
        c.drawBitmap(source, 0, 0, p);
        return out;
    }

    private Bitmap applyPreviewBitmapTransform(@NonNull Bitmap source) {
        if (textureView.getWidth() <= 0 || textureView.getHeight() <= 0) return source;
        textureView.getTransform(previewBitmapMatrix);
        if (previewBitmapMatrix.isIdentity()) return source;

        previewBitmapMatrix.getValues(previewBitmapMatrixValues);
        float scaleX = source.getWidth() / (float) textureView.getWidth();
        float scaleY = source.getHeight() / (float) textureView.getHeight();
        previewBitmapMatrixValues[Matrix.MSKEW_X] *= scaleX / scaleY;
        previewBitmapMatrixValues[Matrix.MTRANS_X] *= scaleX;
        previewBitmapMatrixValues[Matrix.MSKEW_Y] *= scaleY / scaleX;
        previewBitmapMatrixValues[Matrix.MTRANS_Y] *= scaleY;
        previewBitmapMatrixValues[Matrix.MPERSP_0] /= scaleX;
        previewBitmapMatrixValues[Matrix.MPERSP_1] /= scaleY;
        previewBitmapMatrix.setValues(previewBitmapMatrixValues);

        Bitmap transformed = Bitmap.createBitmap(
                source.getWidth(),
                source.getHeight(),
                Bitmap.Config.ARGB_8888
        );
        Canvas canvas = new Canvas(transformed);
        canvas.drawBitmap(source, previewBitmapMatrix, previewBitmapPaint);
        source.recycle();
        return transformed;
    }

    private TextureView createTextureView(Context context) {
        TextureView view = new TextureView(context) {
            @Override
            public void invalidate() {
                onPreviewTextureInvalidated();
                super.invalidate();
            }
        };
        view.setOpaque(false);
        view.setClickable(true);
        view.setCameraDistance(dp(8000));
        return view;
    }

    private int clipMode = -1;

    private void syncClipMode() {
        if (previewContainer == null) return;
        final int mode = (session != null && session.isShapeTurning() ? 1 : 0) | (glCutsAll() ? 2 : 0);
        if (mode != clipMode) {
            clipMode = mode;
            previewContainer.invalidate();
        }
    }

    private void onPreviewTextureInvalidated() {
        flipGlyph.onFrame();
        syncClipMode();
        onPreviewFrame(false);
        if (handlingPreviewTextureInvalidate || !isRecordingState()) return;
        handlingPreviewTextureInvalidate = true;
        try {
            lastPreviewUiFrameRealtimeNs = SystemClock.elapsedRealtimeNanos();
            updateRecordingUiFrame();
        } finally {
            handlingPreviewTextureInvalidate = false;
        }
    }

    private static final int ISLAND = 44;
    private static final int ROW_GAP = 20;
    private static final int CONTAINER_INSET = 32;
    private static final int CONTROLS_ROOM = 250;

    private static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private final class CameraContainer extends InstantCameraViewBase.InstantViewCameraContainer {
        private ImageReceiver imageReceiver;
        private float imageProgress;
        private boolean messageTransition;

        CameraContainer(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected float[] currentOutline() {
            return shownShapeRadii;
        }

        @Override
        protected void invalidateOutlineFrame() {
            previewContainer.invalidate();
            invalidate();
        }

        @Override
        public void setImageReceiver(ImageReceiver imageReceiver) {
            clearFlightOutline();
            if (this.imageReceiver == null) imageProgress = 0f;
            this.imageReceiver = imageReceiver;
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (imageReceiver == null) return;
            if (imageProgress < 1f) {
                imageProgress = Math.min(1f, imageProgress + 16f / 250f);
                invalidate();
            }
            canvas.save();
            canvas.translate(
                    progressView.getLeft() + previewContainer.getLeft() + textureView.getLeft(),
                    progressView.getTop() + previewContainer.getTop() + textureView.getTop()
            );
            if (flightOutline() != null) {
                float radius = textureView.getWidth() * 0.5f;
                RoundVideoShapes.outline(shapeClip, flightOutline(), radius, textureView.getHeight() * 0.5f, radius);
                canvas.clipPath(shapeClip);
            }
            if (imageReceiver.getImageWidth() != textureView.getWidth()) {
                float scale = textureView.getWidth() / imageReceiver.getImageWidth();
                canvas.scale(scale, scale);
            }
            canvas.translate(-imageReceiver.getImageX(), -imageReceiver.getImageY());
            float oldAlpha = imageReceiver.getAlpha();
            imageReceiver.setAlpha(flightAlpha(imageProgress));
            imageReceiver.draw(canvas);
            imageReceiver.setAlpha(oldAlpha);
            canvas.restore();
        }
    }

    private static final class ScheduledSend {
        final Object token;
        final RoundVideoSession session;
        final TelegramRoundVideoUpload upload;
        final SendOptions options;
        final Activity activity;
        final View fragmentView;
        final long dialogId, userId, accountSession;
        RoundVideoSession.Result result;
        BottomSheet picker;

        ScheduledSend(Object token, RoundVideoSession session, TelegramRoundVideoUpload upload, SendOptions options,
                      Activity activity, View fragmentView, long dialogId, long userId, long accountSession) {
            this.token = token;
            this.session = session;
            this.upload = upload;
            this.options = options;
            this.activity = activity;
            this.fragmentView = fragmentView;
            this.dialogId = dialogId;
            this.userId = userId;
            this.accountSession = accountSession;
        }
    }
    private static final class SendOptions {
        final boolean notify;
        final int scheduleDate;
        final int scheduleRepeatPeriod;
        final int ttl;
        final long effectId;
        final long stars;

        SendOptions(
                boolean notify,
                int scheduleDate,
                int scheduleRepeatPeriod,
                int ttl,
                long effectId,
                long stars
        ) {
            this.notify = notify;
            this.scheduleDate = scheduleDate;
            this.scheduleRepeatPeriod = scheduleRepeatPeriod;
            this.ttl = ttl;
            this.effectId = effectId;
            this.stars = stars;
        }
    }
}
