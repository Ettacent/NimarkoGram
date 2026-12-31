/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.utils.recorder.round;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.TextureView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import org.telegram.tlgen.*;
import org.telegram.ui.Components.VideoPlayer;
import org.telegram.utils.roundvideo.RoundVideoDualLayout;
import org.telegram.utils.roundvideo.RoundVideoEffect;
import org.telegram.utils.roundvideo.RoundVideoShapes;
import org.telegram.utils.roundvideo.RoundVideoTimeline;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RoundVideoSession {

    public enum OutputResolution {
        P480(480),
        P360(360);

        private final int size;

        OutputResolution(int size) {
            this.size = size;
        }

        public int getSize() {
            return size;
        }
    }

    public enum CameraResolution {
        HIGH,
        MEDIUM,
        LOW
    }

    public enum CameraFacing {
        FRONT,
        BACK
    }

    public enum FrameRate {
        FPS_30(30),
        FPS_60(60);

        private final int value;

        FrameRate(int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }

    public enum State {
        IDLE,
        STARTING,
        RECORDING,
        PAUSING,
        PREVIEWING,
        RESUMING,
        FINISHING,
        COMPLETED,
        ERROR,
        RELEASED
    }

    public enum FlashType {
        NONE,
        TORCH,
        SCREEN
    }

    public enum OutputInvalidationReason {
        TRIMMED,
        AUDIO_REMOVED,
        CANCELLED,
        ERROR
    }

    public interface Listener {
        default void onStateChanged(@NonNull StateInfo stateInfo) {}

        default void onCameraCapabilitiesChanged(@NonNull CameraCapabilities capabilities) {}

        default void onCameraSwitchStarted(@NonNull CameraFacing facing) {}

        default void onCameraSwitchCompleted(@NonNull CameraFacing facing) {}

        default void onCameraSwitchFirstFrame() {}

        default void onLivePreviewFirstFrame() {}

        default void onPreviewReady(long durationMs, long trimStartMs, long trimEndMs) {}

        default void onPreviewFirstFrame() {}

        default void onPreviewPlaybackChanged(boolean playing) {}

        default void onPreviewProgress(long positionMs, long durationMs) {}

        default void onCompleted(@NonNull Result result) {}

        default void onError(@NonNull Exception error) {}
    }

    public interface OutputListener {
        default void onOutputStarted(long outputId, @NonNull File file) {}

        default void onBytesAvailable(
                long outputId,
                @NonNull File file,
                long offset,
                long length
        ) {}

        default void onOutputInvalidated(
                long outputId,
                @NonNull OutputInvalidationReason reason
        ) {}

        default void onOutputCompleted(
                long outputId,
                @NonNull File file,
                long finalSize,
                long durationMs,
                boolean hasAudio
        ) {}

        default void onOutputError(long outputId, @NonNull Exception error) {}
    }

    public interface ScreenFlashController {
        void setScreenFlashEnabled(boolean enabled);
    }

    public static final class Builder {
        private final Context context;
        private final TextureView previewView;
        private File outputDirectory;
        private CameraFacing initialFacing;
        private OutputResolution outputResolution;
        private CameraResolution cameraResolution;
        private FrameRate frameRate;
        private int videoBitrate;
        private long maximumDurationMs = DEFAULT_MAXIMUM_DURATION_MS;
        private boolean compositionEnabled = true;
        private boolean appendOnlyOutput;
        private boolean displayMetadata;
        private boolean dualPacking = true;
        private Listener listener;
        private OutputListener outputListener;
        private ScreenFlashController screenFlashController;

        public Builder(@NonNull Context context, @NonNull TextureView previewView) {
            this.context = context;
            this.previewView = previewView;
        }

        public @NonNull Builder setInitialFacing(@NonNull CameraFacing facing) {
            initialFacing = facing;
            return this;
        }

        public @NonNull Builder setOutputResolution(@NonNull OutputResolution resolution) {
            outputResolution = resolution;
            return this;
        }

        public @NonNull Builder setVideoBitrate(int bitrate) {
            videoBitrate = bitrate;
            return this;
        }

        public @NonNull Builder setCameraResolution(@NonNull CameraResolution resolution) {
            cameraResolution = resolution;
            return this;
        }

        public @NonNull Builder setFrameRate(@NonNull FrameRate rate) {
            frameRate = rate;
            return this;
        }

        public @NonNull Builder setMaximumDurationMs(long durationMs) {
            maximumDurationMs = durationMs;
            return this;
        }

        public @NonNull Builder setCompositionEnabled(boolean enabled) {
            compositionEnabled = enabled;
            return this;
        }

        public @NonNull Builder setAppendOnlyOutput(boolean enabled) {
            appendOnlyOutput = enabled;
            return this;
        }

        public @NonNull Builder setDisplayMetadataEnabled(boolean enabled) {
            displayMetadata = enabled;
            return this;
        }

        public @NonNull Builder setDualPackingEnabled(boolean enabled) {
            dualPacking = enabled;
            return this;
        }

        public @NonNull Builder setOutputDirectory(@NonNull File directory) {
            outputDirectory = directory;
            return this;
        }

        public @NonNull Builder setListener(@NonNull Listener value) {
            listener = value;
            return this;
        }

        public @NonNull Builder setOutputListener(@NonNull OutputListener value) {
            outputListener = value;
            return this;
        }

        public @NonNull Builder setScreenFlashController(@Nullable ScreenFlashController value) {
            screenFlashController = value;
            return this;
        }

        public @NonNull RoundVideoSession build() {
            if (initialFacing == null) throw new IllegalStateException("Initial camera is required");
            if (outputResolution == null) throw new IllegalStateException("Output resolution is required");
            if (videoBitrate <= 0) throw new IllegalStateException("Video bitrate is required");
            if (cameraResolution == null) throw new IllegalStateException("Camera resolution is required");
            if (frameRate == null) throw new IllegalStateException("Frame rate is required");
            if (maximumDurationMs <= 0) throw new IllegalStateException("Invalid duration limit");
            if (listener == null) throw new IllegalStateException("Session listener is required");
            if (outputListener == null) throw new IllegalStateException("Output listener is required");
            return new RoundVideoSession(this);
        }
    }

    public static final class StateInfo {
        private final State state;
        private final long recordedDurationMs;
        private final long recordingStartedAtRealtimeMs;
        private final long maximumDurationMs;
        private final long trimStartMs;
        private final long trimEndMs;
        private final boolean previewPlaying;
        private final boolean cameraSwitching;
        private final boolean flashEnabled;
        private final float zoomProgress;

        private StateInfo(
                State state,
                long recordedDurationMs,
                long recordingStartedAtRealtimeMs,
                long maximumDurationMs,
                long trimStartMs,
                long trimEndMs,
                boolean previewPlaying,
                boolean cameraSwitching,
                boolean flashEnabled,
                float zoomProgress
        ) {
            this.state = state;
            this.recordedDurationMs = recordedDurationMs;
            this.recordingStartedAtRealtimeMs = recordingStartedAtRealtimeMs;
            this.maximumDurationMs = maximumDurationMs;
            this.trimStartMs = trimStartMs;
            this.trimEndMs = trimEndMs;
            this.previewPlaying = previewPlaying;
            this.cameraSwitching = cameraSwitching;
            this.flashEnabled = flashEnabled;
            this.zoomProgress = zoomProgress;
        }

        public @NonNull State getState() { return state; }

        public long getRecordedDurationMs() { return recordedDurationMs; }

        public long getRecordingStartedAtRealtimeMs() { return recordingStartedAtRealtimeMs; }

        public long getMaximumDurationMs() { return maximumDurationMs; }

        public long getTrimStartMs() { return trimStartMs; }

        public long getTrimEndMs() { return trimEndMs; }

        public boolean isPreviewPlaying() { return previewPlaying; }

        public boolean isCameraSwitching() { return cameraSwitching; }

        public boolean isFlashEnabled() { return flashEnabled; }

        public float getZoomProgress() { return zoomProgress; }

        public boolean canPauseRecording() { return state == State.RECORDING; }

        public boolean canResumeRecording() {
            return state == State.PREVIEWING && trimEndMs - trimStartMs < maximumDurationMs;
        }

        public boolean canControlPreview() { return state == State.PREVIEWING; }

        public boolean canControlCamera() { return state == State.RECORDING && !cameraSwitching; }

        public boolean canFinish() { return state == State.RECORDING || state == State.PREVIEWING; }
    }

    public static final class CameraCapabilities {
        private final CameraFacing requestedFacing;
        private final CameraFacing activeFacing;
        private final CameraResolution requestedResolution;
        private final CameraResolution activeResolution;
        private final FrameRate requestedFrameRate;
        private final FrameRate activeFrameRate;
        private final FlashType flashType;
        private final float maximumZoomRatio;

        private CameraCapabilities(
                CameraFacing requestedFacing,
                CameraFacing activeFacing,
                CameraResolution requestedResolution,
                CameraResolution activeResolution,
                FrameRate requestedFrameRate,
                FrameRate activeFrameRate,
                FlashType flashType,
                float maximumZoomRatio
        ) {
            this.requestedFacing = requestedFacing;
            this.activeFacing = activeFacing;
            this.requestedResolution = requestedResolution;
            this.activeResolution = activeResolution;
            this.requestedFrameRate = requestedFrameRate;
            this.activeFrameRate = activeFrameRate;
            this.flashType = flashType;
            this.maximumZoomRatio = maximumZoomRatio;
        }

        public @NonNull CameraFacing getRequestedFacing() { return requestedFacing; }

        public @Nullable CameraFacing getActiveFacing() { return activeFacing; }

        public @NonNull CameraResolution getRequestedResolution() { return requestedResolution; }

        public @Nullable CameraResolution getActiveResolution() { return activeResolution; }

        public @NonNull FrameRate getRequestedFrameRate() { return requestedFrameRate; }

        public @Nullable FrameRate getActiveFrameRate() { return activeFrameRate; }

        public @NonNull FlashType getFlashType() { return flashType; }

        public float getMaximumZoomRatio() { return maximumZoomRatio; }

        public boolean isZoomSupported() { return maximumZoomRatio > 1f; }
    }

    public static final class Result {
        private final long outputId;
        private final File file;
        private final long durationMs;
        private final boolean hasAudio;
        private final FrameRate frameRate;
        private final int frameWidth;
        private final int frameHeight;
        private final TLGen_VideoMessageDisplayMetadata displayMetadata;

        private Result(
                long outputId,
                File file,
                long durationMs,
                boolean hasAudio,
                FrameRate frameRate,
                int frameWidth,
                int frameHeight,
                @Nullable TLGen_VideoMessageDisplayMetadata displayMetadata
        ) {
            this.outputId = outputId;
            this.file = file;
            this.durationMs = durationMs;
            this.hasAudio = hasAudio;
            this.frameRate = frameRate;
            this.frameWidth = frameWidth;
            this.frameHeight = frameHeight;
            this.displayMetadata = displayMetadata;
        }

        public int getFrameWidth() { return frameWidth; }

        public int getFrameHeight() { return frameHeight; }

        public @Nullable TLGen_VideoMessageDisplayMetadata getDisplayMetadata() { return displayMetadata; }

        public long getOutputId() { return outputId; }

        public @NonNull File getFile() { return file; }

        public long getDurationMs() { return durationMs; }

        public boolean hasAudio() { return hasAudio; }

        public @NonNull FrameRate getFrameRate() { return frameRate; }
    }

    private static final long DEFAULT_MAXIMUM_DURATION_MS = 60_000L;
    private static final int VIDEO_TIMESCALE = 90_000;
    private static final long MINIMUM_TRIM_DURATION_MS = 800L;
    private static final long PREVIEW_PROGRESS_DELAY_MS = 33L;

    private final Context context;
    private final TextureView previewView;
    private final File outputDirectory;
    private final Listener listener;
    private final OutputListener outputListener;
    private final ScreenFlashController screenFlashController;
    private final Object outputLock = new Object();
    private final Matrix identityPreviewTransform = new Matrix();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService fileExecutor = Executors.newSingleThreadExecutor(
            runnable -> new Thread(runnable, "RoundVideoFiles")
    );
    private final ExecutorService outputExecutor = Executors.newSingleThreadExecutor(
            runnable -> new Thread(runnable, "RoundVideoOutput")
    );
    private final RoundVideoCameraController cameraController;
    private final RoundVideoDisplayState displayState = new RoundVideoDisplayState();
    @Nullable
    private final RoundVideoDisplayLog displayLog;
    private final RoundVideoDiagnostics diagnostics;
    private final OutputResolution outputResolution;
    private final int videoBitrate;
    private final CameraResolution requestedCameraResolution;
    private final FrameRate requestedFrameRate;
    private final boolean compositionEnabled;
    private final boolean appendOnlyOutput;
    private final long maximumDurationMs;

    private State state = State.IDLE;
    private CameraFacing requestedFacing;
    private CameraFacing activeFacing;
    private CameraResolution activeCameraResolution;
    private FrameRate activeFrameRate;
    private FlashType flashType = FlashType.NONE;
    private float maximumZoomRatio = 1f;
    private float zoomProgress;
    private boolean flashEnabled;
    private boolean flashRestoreAfterSwitch;
    private CameraFacing mainFacing;
    private boolean screenFlashEnabled;
    private boolean cameraSwitching;
    private boolean previewPlaying;
    private boolean finishAfterCameraStops;
    private boolean finishWithAudio;
    private boolean cancelAfterCameraStops;
    private boolean pauseAfterRecordingStarts;
    private boolean cameraStopPending;
    private boolean cleanupStarted;
    private boolean releaseAfterCompletion;
    private volatile boolean cancelRequested;
    private long recordedDurationMs;
    private long recordingStartedAtRealtimeMs;
    private static final int MAX_KEYFRAMES = 48;
    private final ArrayList<Bitmap> keyframes = new ArrayList<>();
    private final ArrayList<Long> keyframeTimesUs = new ArrayList<>();
    private long keyframeSpacingUs;
    private long trimStartMs;
    private long trimEndMs;
    private long nextOutputId = 1;
    private long previewSnapshotStartedNs;
    private long previewSourceDurationMs;
    private int pauseCount;
    private int resumeCount;
    private int cameraSwitchCount;
    private boolean summaryLogged;
    private volatile OutputGeneration outputGeneration;
    private volatile RoundVideoMp4Writer writer;
    private volatile File previewFile;
    private ExoPlayer player;

    private final Runnable durationLimitRunnable = () -> {
        if (state == State.RECORDING) pauseRecording();
    };

    private final Runnable previewProgressRunnable = new Runnable() {
        @Override
        public void run() {
            if (state != State.PREVIEWING || player == null || !previewPlaying) return;
            long positionMs = player.getCurrentPosition();
            if (positionMs < trimStartMs || positionMs >= trimEndMs) {
                player.seekTo(trimStartMs);
                positionMs = trimStartMs;
            }
            listener.onPreviewProgress(positionMs, recordedDurationMs);
            mainHandler.postDelayed(this, PREVIEW_PROGRESS_DELAY_MS);
        }
    };

    private RoundVideoSession(@NonNull Builder builder) {
        requireMainThread();
        Context context = builder.context;
        Context applicationContext = context.getApplicationContext();
        this.context = applicationContext == null ? context : applicationContext;
        previewView = builder.previewView;
        outputDirectory = builder.outputDirectory == null
                ? this.context.getCacheDir()
                : builder.outputDirectory;
        requestedFacing = builder.initialFacing;
        outputResolution = builder.outputResolution;
        videoBitrate = builder.videoBitrate;
        requestedCameraResolution = builder.cameraResolution;
        requestedFrameRate = builder.frameRate;
        maximumDurationMs = builder.maximumDurationMs;
        compositionEnabled = builder.compositionEnabled;
        appendOnlyOutput = builder.appendOnlyOutput;
        listener = builder.listener;
        outputListener = builder.outputListener;
        screenFlashController = builder.screenFlashController;
        diagnostics = new RoundVideoDiagnostics();
        diagnostics.log("session created: device=" + Build.MANUFACTURER + " " + Build.MODEL
                + ", sdk=" + Build.VERSION.SDK_INT
                + ", output=" + outputResolution.getSize() + "x" + outputResolution.getSize()
                + ", bitrate=" + videoBitrate
                + ", cameraMode=" + requestedCameraResolution
                + ", fps=" + requestedFrameRate.getValue()
                + ", composition=" + compositionEnabled
                + ", appendOnlyOutput=" + appendOnlyOutput
                + ", facing=" + requestedFacing
                + ", maxDurationMs=" + maximumDurationMs);
        cameraController = new RoundVideoCameraController(
                this.context,
                previewView,
                outputResolution,
                videoBitrate,
                requestedCameraResolution,
                requestedFrameRate,
                compositionEnabled,
                diagnostics,
                cameraCallback
        );
        displayLog = builder.displayMetadata ? new RoundVideoDisplayLog() : null;
        if (displayLog != null) {
            cameraController.setDisplay(displayState, displayLog, builder.dualPacking);
        }
    }

    @MainThread
    public boolean start() {
        requireMainThread();
        flushPendingPlayerRelease();
        if (state != State.IDLE) return false;
        try {
            diagnostics.log("start requested");
            createOutputGeneration(true);
            setState(State.STARTING);
            cameraController.startSegment(writer, 0, requestedFacing);
            return true;
        } catch (Exception e) {
            fail(asException(e));
            return false;
        }
    }

    @MainThread
    public boolean pauseRecording() {
        requireMainThread();
        if (state != State.RECORDING) return false;
        recordedDurationMs = getRecordedDurationMs();
        pauseCount++;
        diagnostics.log("pause requested: durationMs=" + recordedDurationMs);
        disableCameraEffects();
        mainHandler.removeCallbacks(durationLimitRunnable);
        setState(State.PAUSING);
        cameraStopPending = cameraController.stopSegment();
        if (!cameraStopPending) fail(new IllegalStateException("Unable to stop the camera segment"));
        return true;
    }

    @MainThread
    public boolean pauseWhenRecordingStarts() {
        requireMainThread();
        if (state != State.STARTING && state != State.RESUMING) return false;
        diagnostics.log("pause requested while starting: state=" + state);
        pauseAfterRecordingStarts = true;
        return true;
    }

    @MainThread
    public boolean resumeRecording() {
        requireMainThread();
        if (state != State.PREVIEWING || trimEndMs - trimStartMs >= maximumDurationMs) return false;
        resumeCount++;
        pauseAfterRecordingStarts = false;
        diagnostics.log("resume requested: trim=" + trimStartMs + ".." + trimEndMs
                + ", sourceDurationMs=" + recordedDurationMs);
        releasePlayer();
        setState(State.RESUMING);
        rebuildForResume();
        return true;
    }

    @MainThread
    public boolean setTrimRange(long startMs, long endMs) {
        requireMainThread();
        if (state != State.PREVIEWING) return false;
        long clampedStart = clamp(startMs, 0, recordedDurationMs);
        long clampedEnd = clamp(endMs, clampedStart, recordedDurationMs);
        if (clampedEnd - clampedStart < Math.min(MINIMUM_TRIM_DURATION_MS, recordedDurationMs)) {
            return false;
        }
        trimStartMs = clampedStart;
        trimEndMs = clampedEnd;
        if (player != null) player.seekTo(trimStartMs);
        listener.onPreviewProgress(trimStartMs, recordedDurationMs);
        notifyState();
        return true;
    }

    @MainThread
    public boolean playPreview() {
        requireMainThread();
        if (state != State.PREVIEWING || player == null) return false;
        long position = player.getCurrentPosition();
        if (position < trimStartMs || position >= trimEndMs) player.seekTo(trimStartMs);
        player.play();
        updatePreviewPlaying(true);
        return true;
    }

    @MainThread
    public boolean pausePreview() {
        requireMainThread();
        if (state != State.PREVIEWING || player == null) return false;
        player.pause();
        updatePreviewPlaying(false);
        listener.onPreviewProgress(player.getCurrentPosition(), recordedDurationMs);
        return true;
    }

    @MainThread
    public boolean setPreviewMuted(boolean muted) {
        requireMainThread();
        if (state != State.PREVIEWING || player == null) return false;
        player.setVolume(muted ? 0f : 1f);
        return true;
    }

    @MainThread
    public boolean seekPreview(long positionMs) {
        requireMainThread();
        if (state != State.PREVIEWING || player == null) return false;
        long position = clamp(positionMs, trimStartMs, Math.max(trimStartMs, trimEndMs - 1));
        player.seekTo(position);
        listener.onPreviewProgress(position, recordedDurationMs);
        return true;
    }

    @MainThread
    public boolean setCameraFacing(@NonNull CameraFacing facing) {
        requireMainThread();
        if (isTerminalState()) return false;
        if (requestedFacing == facing) return true;
        diagnostics.log("camera facing requested: " + requestedFacing + " -> " + facing
                + ", state=" + state);
        requestedFacing = facing;
        if (state == State.RECORDING || state == State.STARTING) {
            final boolean keepFlash = flashEnabled;
            disableCameraEffects();
            flashRestoreAfterSwitch = keepFlash && state == State.RECORDING;
            cameraSwitching = cameraController.setCameraFacing(facing);
        }
        notifyCapabilities();
        notifyState();
        return true;
    }

    @MainThread
    public boolean isDualPipAvailable() {
        return cameraController.isDualActive() && cameraController.isDualRecordable();
    }

    @MainThread
    public boolean isDualRuledOut() {
        return cameraController.isDualRuledOut();
    }

    public static boolean isDualRuledOutByDevice(@NonNull Context context) {
        return RoundVideoCameraController.isDualRuledOutByDevice(context);
    }

    @MainThread
    public void setDualPip(boolean on, float cx, float cy, float radius, float alpha, float swap) {
        cameraController.setDualPip(on, cx, cy, radius, alpha, swap);
    }

    public boolean isPipCutShown() {
        return cameraController.isPipCutShown();
    }

    @MainThread
    public void setDualSwapTimeline(float from, float to, long startUptimeMs) {
        cameraController.setDualSwapTimeline(from, to, startUptimeMs);
    }

    @MainThread
    public void setDisplayShape(int shape) {
        displayState.shape = shape;
    }

    @MainThread
    public void setDisplayDual(boolean dual, boolean swapped) {
        displayState.layout = (dual ? RoundVideoDisplayState.DUAL : 0) | (swapped ? RoundVideoDisplayState.SWAPPED : 0);
    }

    @MainThread
    public void setDisplayPipCorner(int corner) {
        displayState.corner = corner;
    }

    @MainThread
    public void setDisplayPipDrag(boolean dragging, float x, float y) {
        displayState.pipX = x;
        displayState.pipY = y;
        displayState.dragging = dragging;
    }

    @MainThread
    public void armFlip() {
        cameraController.armFlip();
    }

    @MainThread
    public void setShapeRadii(@Nullable float[] radii) {
        cameraController.setShapeRadii(radii);
    }

    @MainThread
    public void setWindowFrameCost(long costNs) {
        cameraController.setWindowFrameCost(costNs);
    }

    public boolean isShapeTurning() {
        return cameraController.isShapeTurning();
    }

    public void setPreviewShapeByView(boolean byView) {
        cameraController.setPreviewShapeByView(byView);
    }

    @MainThread
    public boolean setZoom(float progress) {
        requireMainThread();
        if (state != State.RECORDING || cameraSwitching) return false;
        zoomProgress = clamp(progress, 0f, 1f);
        return cameraController.setZoom(zoomProgress);
    }

    @MainThread
    public boolean setFlashEnabled(boolean enabled) {
        requireMainThread();
        if (state != State.RECORDING || cameraSwitching || flashType == FlashType.NONE) return false;
        flashEnabled = enabled;
        applyFlash();
        notifyState();
        return true;
    }

    @MainThread
    public void setMainFacing(@Nullable CameraFacing facing) {
        requireMainThread();
        if (mainFacing == facing) return;
        mainFacing = facing;
        if (activeFacing == null) return;
        updateFlashType();
        notifyCapabilities();
        if (flashEnabled && state == State.RECORDING && !cameraSwitching) {
            if (flashType == FlashType.NONE) flashEnabled = false;
            applyFlash();
            notifyState();
        }
    }

    private CameraFacing flashFacing() {
        return mainFacing != null && cameraController.isDualActive() ? mainFacing : activeFacing;
    }

    private void updateFlashType() {
        final CameraFacing target = flashFacing();
        if (target == CameraFacing.FRONT) {
            flashType = screenFlashController == null ? FlashType.NONE : FlashType.SCREEN;
        } else if (target == activeFacing) {
            flashType = activeTorchAvailable ? FlashType.TORCH : FlashType.NONE;
        } else {
            flashType = FlashType.TORCH;
        }
    }

    private boolean activeTorchAvailable;

    private void applyFlash() {
        final CameraFacing target = flashFacing();
        final boolean on = flashEnabled && flashType != FlashType.NONE;
        diagnostics.log("flash applied: enabled=" + on + ", target=" + target + ", active=" + activeFacing + ", type=" + flashType);
        setScreenFlashEnabled(on && target == CameraFacing.FRONT);
        cameraController.setTorchEnabled(on && target == CameraFacing.BACK && target == activeFacing);
        cameraController.setStandbyTorchEnabled(on && target == CameraFacing.BACK && target != activeFacing);
    }

    @MainThread
    public boolean finish(boolean includeAudio) {
        requireMainThread();
        if (state != State.RECORDING && state != State.PREVIEWING) return false;
        diagnostics.log("finish requested: state=" + state
                + ", includeAudio=" + includeAudio
                + ", durationMs=" + getRecordedDurationMs()
                + ", trim=" + trimStartMs + ".." + trimEndMs);
        finishWithAudio = includeAudio;
        if (state == State.RECORDING) {
            recordedDurationMs = getRecordedDurationMs();
            finishAfterCameraStops = true;
            disableCameraEffects();
            mainHandler.removeCallbacks(durationLimitRunnable);
            setState(State.FINISHING);
            cameraStopPending = cameraController.stopSegment();
            if (!cameraStopPending) fail(new IllegalStateException("Unable to stop the camera segment"));
        } else {
            releasePlayerLater();
            setState(State.FINISHING);
            finishFromPreview(includeAudio);
        }
        return true;
    }

    @MainThread
    public boolean cancel() {
        requireMainThread();
        if (state == State.RELEASED || state == State.COMPLETED) return false;
        diagnostics.log("cancel requested: state=" + state);
        cancelOutput(OutputInvalidationReason.CANCELLED, true);
        disableCameraEffects();
        releasePlayerLater();
        setState(State.RELEASED);
        if (cameraStopPending || cameraController.stopSegment()) {
            cameraStopPending = true;
            cancelAfterCameraStops = true;
        } else {
            finishCancellation();
        }
        return true;
    }

    @MainThread
    public void release() {
        requireMainThread();
        if (cleanupStarted) return;
        if (state == State.RELEASED) {
            if (!cameraStopPending) finishCancellation();
            return;
        }
        if (state == State.FINISHING) {
            if (releaseAfterCompletion) return;
            releaseAfterCompletion = true;
            diagnostics.log("release deferred: output is still finishing");
            disableCameraEffects();
            releasePlayer();
            return;
        }
        if (state != State.COMPLETED) {
            cancel();
            return;
        }
        releaseCompletedOutput();
    }

    private void releaseCompletedOutput() {
        if (cleanupStarted) return;
        cleanupStarted = true;
        disableCameraEffects();
        releasePlayer();
        cameraController.release();
        setState(State.RELEASED);
        logSummary("released");
        shutdownExecutors();
    }

    @MainThread
    public @NonNull StateInfo getStateInfo() {
        requireMainThread();
        return createStateInfo();
    }

    @MainThread
    public @Nullable File getPreviewFile() {
        requireMainThread();
        return previewFile;
    }

    public @NonNull OutputResolution getOutputResolution() {
        return outputResolution;
    }

    public int getVideoBitrate() {
        return videoBitrate;
    }

    public @NonNull FrameRate getRequestedFrameRate() {
        return requestedFrameRate;
    }

    public @Nullable FrameRate getActiveFrameRate() {
        return activeFrameRate;
    }

    @MainThread
    public long getRecordedDurationMs() {
        requireMainThread();
        if (state != State.RECORDING) return recordedDurationMs;
        return Math.min(
                maximumDurationMs,
                recordedDurationMs + SystemClock.elapsedRealtime() - recordingStartedAtRealtimeMs
        );
    }

    private final RoundVideoCameraController.Callback cameraCallback =
            new RoundVideoCameraController.Callback() {
                @Override
                public void onConfigured(
                        @NonNull RoundVideoCameraController.CameraInfo info,
                        boolean cameraSwitch
                ) {
                    mainHandler.post(() -> handleCameraConfigured(info, cameraSwitch));
                }

                @Override
                public void onRecordingStarted() {
                    mainHandler.post(RoundVideoSession.this::handleRecordingStarted);
                }

                @Override
                public void onCameraSwitchStarted(@NonNull CameraFacing facing) {
                    mainHandler.post(() -> {
                        cameraSwitchCount++;
                        cameraSwitching = true;
                        diagnostics.log("camera switch started: target=" + facing);
                        listener.onCameraSwitchStarted(facing);
                        notifyState();
                    });
                }

                @Override
                public void onCameraSwitchFirstFrame() {
                    mainHandler.post(listener::onCameraSwitchFirstFrame);
                }

                @Override
                public void onLivePreviewFirstFrame() {
                    mainHandler.post(listener::onLivePreviewFirstFrame);
                }

                @Override
                public void onRecordingStopped() {
                    mainHandler.post(RoundVideoSession.this::handleRecordingStopped);
                }

                @Override
                public void onKeyframe(long timelineUs, @NonNull Bitmap bitmap) {
                    mainHandler.post(() -> addKeyframe(timelineUs, bitmap));
                }

                @Override
                public void onSegmentInterrupted(@NonNull Exception error) {
                    mainHandler.post(() -> handleSegmentInterrupted(error));
                }

                @Override
                public void onError(@NonNull Exception error) {
                    mainHandler.post(() -> handleSegmentError(error));
                }
            };

    private void handleCameraConfigured(
            @NonNull RoundVideoCameraController.CameraInfo info,
            boolean cameraSwitch
    ) {
        if (isTerminalState()) return;
        activeFacing = info.facing;
        activeCameraResolution = info.cameraResolution;
        activeFrameRate = info.frameRate;
        maximumZoomRatio = info.maximumZoomRatio;
        activeTorchAvailable = info.torchAvailable;
        updateFlashType();
        notifyCapabilities();
        diagnostics.log("camera configured: facing=" + info.facing
                + ", mode=" + info.cameraResolution
                + ", recording=" + info.recordingSize
                + ", fps=" + info.frameRate.getValue()
                + ", maxZoom=" + maximumZoomRatio
                + ", flash=" + flashType
                + ", switch=" + cameraSwitch);
        if (cameraSwitch || cameraSwitching) {
            cameraSwitching = false;
            if (flashRestoreAfterSwitch && state == State.RECORDING && flashType != FlashType.NONE) {
                flashEnabled = true;
                applyFlash();
            }
            flashRestoreAfterSwitch = false;
            listener.onCameraSwitchCompleted(info.facing);
            notifyState();
        }
    }

    private void handleRecordingStarted() {
        if (state != State.STARTING && state != State.RESUMING) return;
        recordingStartedAtRealtimeMs = SystemClock.elapsedRealtime();
        diagnostics.log("recording started: retainedDurationMs=" + recordedDurationMs);
        setState(State.RECORDING);
        long remaining = maximumDurationMs - recordedDurationMs;
        if (remaining <= 0 || pauseAfterRecordingStarts) {
            pauseAfterRecordingStarts = false;
            pauseRecording();
        } else {
            mainHandler.postDelayed(durationLimitRunnable, remaining);
        }
    }

    private void handleSegmentInterrupted(@NonNull Exception error) {
        diagnostics.error("recording segment interrupted in state=" + state, error);
        if (state == State.RECORDING) {
            pauseRecording();
        } else if (state == State.STARTING) {
            pauseAfterRecordingStarts = true;
        }
    }

    private void handleSegmentError(@NonNull Exception error) {
        if (state == State.RECORDING) {
            diagnostics.error("recording segment failed", error);
            segmentFailed = true;
            pauseRecording();
        } else if (state == State.STARTING && recordedDurationMs > 0) {
            diagnostics.error("resumed segment failed to start", error);
            segmentFailed = true;
            pauseAfterRecordingStarts = false;
            setState(State.PAUSING);
            cameraStopPending = cameraController.stopSegment();
            if (!cameraStopPending) createPreviewSnapshot();
        } else if (state == State.PAUSING && segmentFailed) {
            diagnostics.error("error while the failed segment stops", error);
        } else {
            fail(error);
        }
    }

    private boolean segmentFailed;

    private void handleRecordingStopped() {
        cameraStopPending = false;
        segmentFailed = false;
        diagnostics.log("recording segment stopped: state=" + state
                + ", retainedDurationMs=" + recordedDurationMs);
        if (cancelAfterCameraStops) {
            cancelAfterCameraStops = false;
            finishCancellation();
            return;
        }
        if (finishAfterCameraStops) {
            finishAfterCameraStops = false;
            finishActiveRecording(finishWithAudio);
            return;
        }
        if (state != State.PAUSING) return;
        createPreviewSnapshot();
    }

    private void createPreviewSnapshot() {
        File snapshot;
        try {
            snapshot = createTemporaryFile("round_video_preview_");
        } catch (IOException e) {
            fail(e);
            return;
        }
        previewFile = snapshot;
        previewSnapshotStartedNs = System.nanoTime();
        diagnostics.log("preview snapshot started: file=" + snapshot.getName());
        RoundVideoMp4Writer currentWriter = writer;
        fileExecutor.execute(() -> {
            try {
                currentWriter.createPreview(snapshot);
                ensureNotCancelled();
                long duration = currentWriter.getDurationMs();
                diagnostics.log("preview snapshot completed: durationMs=" + duration
                        + ", size=" + snapshot.length()
                        + ", elapsedMs=" + elapsedMs(previewSnapshotStartedNs));
                mainHandler.post(() -> enterPreview(duration));
            } catch (Exception e) {
                mainHandler.post(() -> fail(asException(e)));
            }
        });
    }

    private void enterPreview(long durationMs) {
        if (state != State.PAUSING) return;
        previewSourceDurationMs = durationMs;
        recordedDurationMs = Math.min(maximumDurationMs, durationMs);
        trimStartMs = 0;
        trimEndMs = recordedDurationMs;
        previewView.setSurfaceTextureListener(null);
        previewView.setTransform(identityPreviewTransform);
        player = VideoPlayer.withSteadyPositionUpdates(new ExoPlayer.Builder(context)).build();
        player.setVideoTextureView(previewView);
        final RoundVideoTimeline timeline = previewTimeline();
        previewComposed = timeline != null;
        if (previewComposed) {
            player.setVideoEffects(Collections.singletonList(new RoundVideoEffect(timeline, 0, false)));
        }
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(previewFile)));
        player.setRepeatMode(Player.REPEAT_MODE_OFF);
        player.setVolume(1f);
        player.addListener(playerListener);
        player.prepare();
        player.seekTo(trimStartMs);
        diagnostics.log("preview player prepared: durationMs=" + recordedDurationMs
                + ", trim=" + trimStartMs + ".." + trimEndMs);
        setState(State.PREVIEWING);
        listener.onPreviewReady(recordedDurationMs, trimStartMs, trimEndMs);
        playPreview();
    }

    private boolean previewComposed;

    @MainThread
    public boolean isPreviewComposed() {
        return previewComposed && state == State.PREVIEWING;
    }

    @Nullable
    private RoundVideoTimeline previewTimeline() {
        if (displayLog == null) {
            return null;
        }
        final int frameWidth = writer.getFrameWidth();
        final int frameHeight = writer.getFrameHeight();
        return RoundVideoTimeline.compile(displayLog.build(VIDEO_TIMESCALE, frameWidth, frameHeight), frameWidth, frameHeight, VIDEO_TIMESCALE);
    }

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onRenderedFirstFrame() {
            if (state == State.PREVIEWING) listener.onPreviewFirstFrame();
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            diagnostics.log("preview player error: code=" + error.errorCode);
            if (state != State.PREVIEWING) {
                fail(error);
                return;
            }
            releasePlayer();
            listener.onPreviewPlaybackChanged(false);
            notifyState();
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            if (state == State.PREVIEWING) updatePreviewPlaying(isPlaying);
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            diagnostics.log("preview playback state=" + playbackState);
            if (state == State.PREVIEWING
                    && playbackState == Player.STATE_ENDED
                    && player != null) {
                player.seekTo(trimStartMs);
                player.play();
            }
        }
    };

    private void updatePreviewPlaying(boolean playing) {
        if (previewPlaying == playing) return;
        previewPlaying = playing;
        mainHandler.removeCallbacks(previewProgressRunnable);
        if (playing) mainHandler.post(previewProgressRunnable);
        listener.onPreviewPlaybackChanged(playing);
        notifyState();
    }

    private void rebuildForResume() {
        final boolean trimChanged = isTrimChanged();
        final File sourcePreview = previewFile;
        final RoundVideoMp4Writer oldWriter = writer;
        final OutputGeneration oldGeneration = outputGeneration;
        fileExecutor.execute(() -> {
            long rebuildStartedNs = System.nanoTime();
            File replacedFile = null;
            try {
                ensureNotCancelled();
                long retainedDuration = recordedDurationMs;
                long keptStartMs = 0;
                if (trimChanged) {
                    oldWriter.closeForReplacement();
                    ensureNotCancelled();
                    invalidateOutput(oldGeneration, OutputInvalidationReason.TRIMMED);
                    File oldFile = oldWriter.getFile();
                    replacedFile = oldFile;
                    createOutputGenerationOnFileThread(true);
                    RoundVideoRemuxer.Result result = RoundVideoRemuxer.copyRange(
                            sourcePreview,
                            writer,
                            trimStartMs,
                            trimEndMs,
                            true,
                            encoderConfig(oldWriter)
                    );
                    retainedDuration = result.durationMs;
                    keptStartMs = result.startMs;
                    if (displayLog != null) {
                        displayLog.keepRange(result.startMs * 1000L, trimEndMs * 1000L);
                    }
                    diagnostics.log("resume trim remux completed: requested="
                            + trimStartMs + ".." + trimEndMs
                            + ", actualStartMs=" + result.startMs
                            + ", mode=" + result.mode
                            + ", retainedDurationMs=" + retainedDuration
                            + ", outputSize=" + writer.getFile().length()
                            + ", elapsedMs=" + elapsedMs(rebuildStartedNs));
                }
                ensureNotCancelled();
                previewFile = null;
                long finalRetainedDuration = retainedDuration;
                final long finalKeptStartMs = keptStartMs;
                if (!trimChanged) {
                    diagnostics.log("resume prepared without remux: retainedDurationMs="
                            + retainedDuration + ", elapsedMs=" + elapsedMs(rebuildStartedNs));
                }
                mainHandler.post(() -> {
                    if (state != State.RESUMING) return;
                    if (trimChanged) trimKeyframes(finalKeptStartMs, finalKeptStartMs + finalRetainedDuration, finalKeptStartMs);
                    recordedDurationMs = finalRetainedDuration;
                    previewSourceDurationMs = 0;
                    trimStartMs = 0;
                    trimEndMs = recordedDurationMs;
                    setState(State.STARTING);
                    cameraController.startSegment(
                            writer,
                            recordedDurationMs * 1000L,
                            requestedFacing
                    );
                });
            } catch (Exception e) {
                mainHandler.post(() -> fail(asException(e)));
            } finally {
                if (sourcePreview != null) RoundVideoRemuxer.erase(sourcePreview);
                if (replacedFile != null) RoundVideoRemuxer.erase(replacedFile);
            }
        });
    }

    private void finishActiveRecording(boolean includeAudio) {
        RoundVideoMp4Writer currentWriter = writer;
        OutputGeneration currentGeneration = outputGeneration;
        fileExecutor.execute(() -> {
            long finishStartedNs = System.nanoTime();
            try {
                currentWriter.finish();
                long actualDurationMs = currentWriter.getDurationMs();
                diagnostics.log("active output finalized: size=" + currentWriter.getFile().length()
                        + ", durationMs=" + actualDurationMs
                        + ", elapsedMs=" + elapsedMs(finishStartedNs));
                ensureNotCancelled();
                boolean exceedsLimit = actualDurationMs > maximumDurationMs;
                if (includeAudio && !exceedsLimit) {
                    completeOutput(currentGeneration, currentWriter.getFile(), actualDurationMs, true);
                } else {
                    File source = currentWriter.getFile();
                    try {
                        replaceWithFinalRange(
                                source,
                                currentWriter,
                                0,
                                Math.min(maximumDurationMs, actualDurationMs),
                                includeAudio,
                                exceedsLimit
                                        ? OutputInvalidationReason.TRIMMED
                                        : OutputInvalidationReason.AUDIO_REMOVED
                        );
                    } finally {
                        RoundVideoRemuxer.erase(source);
                    }
                }
            } catch (Exception e) {
                mainHandler.post(() -> fail(asException(e)));
            }
        });
    }

    private void finishFromPreview(boolean includeAudio) {
        final boolean replace = isTrimChanged() || !includeAudio;
        final OutputInvalidationReason reason = isTrimChanged()
                ? OutputInvalidationReason.TRIMMED
                : OutputInvalidationReason.AUDIO_REMOVED;
        final File source = previewFile;
        final RoundVideoMp4Writer currentWriter = writer;
        final OutputGeneration currentGeneration = outputGeneration;
        fileExecutor.execute(() -> {
            long finishStartedNs = System.nanoTime();
            try {
                currentWriter.finish();
                diagnostics.log("preview output finalized: size=" + currentWriter.getFile().length()
                        + ", replace=" + replace
                        + ", elapsedMs=" + elapsedMs(finishStartedNs));
                ensureNotCancelled();
                if (replace) {
                    replaceWithFinalRange(
                            source,
                            currentWriter,
                            trimStartMs,
                            trimEndMs,
                            includeAudio,
                            reason
                    );
                } else {
                    completeOutput(
                            currentGeneration,
                            currentWriter.getFile(),
                            previewSourceDurationMs > 0
                                    ? previewSourceDurationMs
                                    : recordedDurationMs,
                            true
                    );
                }
                previewFile = null;
            } catch (Exception e) {
                mainHandler.post(() -> fail(asException(e)));
            } finally {
                if (source != null) RoundVideoRemuxer.erase(source);
                if (replace) RoundVideoRemuxer.erase(currentWriter.getFile());
            }
        });
    }

    private void replaceWithFinalRange(
            @NonNull File source,
            @NonNull RoundVideoMp4Writer sourceWriter,
            long startMs,
            long endMs,
            boolean includeAudio,
            @NonNull OutputInvalidationReason reason
    ) throws IOException {
        long remuxStartedNs = System.nanoTime();
        diagnostics.log("final range remux started: range=" + startMs + ".." + endMs
                + ", includeAudio=" + includeAudio + ", reason=" + reason);
        ensureNotCancelled();
        OutputGeneration oldGeneration = outputGeneration;
        invalidateOutput(oldGeneration, reason);
        createOutputGenerationOnFileThread(includeAudio);
        ensureNotCancelled();
        RoundVideoRemuxer.Result result = RoundVideoRemuxer.copyRange(
                source,
                writer,
                startMs,
                endMs,
                includeAudio,
                encoderConfig(sourceWriter)
        );
        writer.finish();
        if (displayLog != null) {
            displayLog.keepRange(result.startMs * 1000L, endMs * 1000L);
        }
        long outputDurationMs = writer.getDurationMs();
        diagnostics.log("final range remux completed: durationMs=" + outputDurationMs
                + ", requestedDurationMs=" + (endMs - startMs)
                + ", actualStartMs=" + result.startMs
                + ", mode=" + result.mode
                + ", size=" + writer.getFile().length()
                + ", elapsedMs=" + elapsedMs(remuxStartedNs));
        ensureNotCancelled();
        completeOutput(outputGeneration, writer.getFile(), outputDurationMs, includeAudio);
    }

    @NonNull
    private RoundVideoRemuxer.EncoderConfig encoderConfig(@NonNull RoundVideoMp4Writer sourceWriter) {
        return encoderConfig(sourceWriter.getEncoderFrameRate(), sourceWriter.getFrameWidth(), sourceWriter.getFrameHeight());
    }

    @NonNull
    private RoundVideoRemuxer.EncoderConfig encoderConfig(int sourceEncoderFrameRate, int frameWidth, int frameHeight) {
        return new RoundVideoRemuxer.EncoderConfig(
                frameWidth,
                frameHeight,
                frameHeight > outputResolution.getSize() ? videoBitrate * 3 / 2 : videoBitrate,
                sourceEncoderFrameRate > 0
                        ? sourceEncoderFrameRate
                        : requestedFrameRate.getValue()
        );
    }

    private void completeOutput(
            @NonNull OutputGeneration generation,
            @NonNull File file,
            long durationMs,
            boolean hasAudio
    ) {
        final int frameWidth = writer.getFrameWidth();
        final int frameHeight = writer.getFrameHeight();
        final TLGen_VideoMessageDisplayMetadata metadata = displayLog == null ? null : displayLog.build(VIDEO_TIMESCALE, frameWidth, frameHeight);
        outputExecutor.execute(() -> {
            synchronized (outputLock) {
                if (cancelRequested || generation.invalidated || generation.completed) return;
                generation.completed = true;
            }
            outputListener.onOutputCompleted(
                    generation.id,
                    file,
                    file.length(),
                    durationMs,
                    hasAudio
            );
            mainHandler.post(() -> {
                if (state == State.RELEASED || state == State.ERROR) return;
                setState(State.COMPLETED);
                if (state != State.COMPLETED) return;
                diagnostics.log("output completed: generation=" + generation.id
                        + ", durationMs=" + durationMs
                        + ", size=" + file.length()
                        + ", hasAudio=" + hasAudio);
                logSummary("completed");
                listener.onCompleted(new Result(
                        generation.id,
                        file,
                        durationMs,
                        hasAudio,
                        activeFrameRate == null ? FrameRate.FPS_30 : activeFrameRate,
                        frameWidth,
                        frameHeight,
                        metadata
                ));
                if (releaseAfterCompletion) release();
            });
        });
    }

    private void createOutputGeneration(boolean includeAudio) throws IOException {
        createOutputGenerationOnFileThread(includeAudio);
    }

    private void createOutputGenerationOnFileThread(boolean includeAudio) throws IOException {
        synchronized (outputLock) {
            ensureNotCancelled();
            File file = createTemporaryFile("round_video_");
            OutputGeneration generation = new OutputGeneration(nextOutputId++, file);
            outputGeneration = generation;
            writer = new RoundVideoMp4Writer(
                    file,
                    outputResolution.getSize(),
                    includeAudio,
                    appendOnlyOutput,
                    diagnostics,
                    availableSize -> {
                        synchronized (outputLock) {
                            long offset = generation.availableSize;
                            long length = availableSize - offset;
                            if (length <= 0 || generation.invalidated) return;
                            generation.availableSize = availableSize;
                            outputExecutor.execute(() -> {
                                synchronized (outputLock) {
                                    if (generation.invalidated || generation.completed) return;
                                }
                                outputListener.onBytesAvailable(
                                        generation.id,
                                        generation.file,
                                        offset,
                                        length
                                );
                            });
                        }
                    }
            );
            if (displayLog != null) {
                displayLog.startFile();
                writer.setDisplayLog(displayLog);
            }
            diagnostics.log("output generation started: id=" + generation.id
                    + ", includeAudio=" + includeAudio
                    + ", file=" + file.getName());
            outputExecutor.execute(() -> outputListener.onOutputStarted(generation.id, file));
        }
    }

    private void invalidateOutput(@NonNull OutputInvalidationReason reason) {
        OutputGeneration generation = outputGeneration;
        if (generation != null) invalidateOutput(generation, reason);
    }

    private void invalidateOutput(
            @NonNull OutputGeneration generation,
            @NonNull OutputInvalidationReason reason
    ) {
        synchronized (outputLock) {
            if (generation.invalidated || generation.completed) return;
            generation.invalidated = true;
            diagnostics.log("output generation invalidated: id=" + generation.id
                    + ", reason=" + reason
                    + ", availableSize=" + generation.availableSize);
            outputExecutor.execute(() -> outputListener.onOutputInvalidated(generation.id, reason));
        }
    }

    private void setState(@NonNull State newState) {
        State oldState = state;
        state = newState;
        diagnostics.log("state: " + oldState + " -> " + newState
                + ", durationMs=" + getRecordedDurationMs());
        notifyState();
    }

    private void notifyState() {
        listener.onStateChanged(createStateInfo());
    }

    @NonNull
    private StateInfo createStateInfo() {
        return new StateInfo(
                state,
                recordedDurationMs,
                recordingStartedAtRealtimeMs,
                maximumDurationMs,
                trimStartMs,
                trimEndMs,
                previewPlaying,
                cameraSwitching,
                flashEnabled,
                zoomProgress
        );
    }

    private void notifyCapabilities() {
        listener.onCameraCapabilitiesChanged(new CameraCapabilities(
                requestedFacing,
                activeFacing,
                requestedCameraResolution,
                activeCameraResolution,
                requestedFrameRate,
                activeFrameRate,
                flashType,
                maximumZoomRatio
        ));
    }

    private void disableCameraEffects() {
        zoomProgress = 0f;
        flashEnabled = false;
        cameraController.setZoom(0f);
        flashRestoreAfterSwitch = false;
        cameraController.setTorchEnabled(false);
        cameraController.setStandbyTorchEnabled(false);
        setScreenFlashEnabled(false);
    }

    private void setScreenFlashEnabled(boolean enabled) {
        if (screenFlashEnabled == enabled) return;
        screenFlashEnabled = enabled;
        if (screenFlashController != null) screenFlashController.setScreenFlashEnabled(enabled);
    }

    private void releasePlayerLater() {
        mainHandler.removeCallbacks(previewProgressRunnable);
        previewPlaying = false;
        final ExoPlayer p = player;
        if (p == null) return;
        player = null;
        p.removeListener(playerListener);
        p.pause();
        final TextureView view = previewView;
        final Runnable release = new Runnable() {
            @Override
            public void run() {
                view.removeCallbacks(this);
                if (pendingPlayerRelease == this) pendingPlayerRelease = null;
                p.clearVideoTextureView(view);
                p.release();
            }
        };
        flushPendingPlayerRelease();
        pendingPlayerRelease = release;
        view.postDelayed(release, 1500);
    }

    private static Runnable pendingPlayerRelease;

    static void flushPendingPlayerRelease() {
        final Runnable r = pendingPlayerRelease;
        if (r != null) r.run();
    }

    private void releasePlayer() {
        mainHandler.removeCallbacks(previewProgressRunnable);
        previewPlaying = false;
        if (player == null) return;
        player.removeListener(playerListener);
        player.clearVideoTextureView(previewView);
        player.release();
        player = null;
    }

    private boolean isTrimChanged() {
        long sourceDurationMs = previewSourceDurationMs > 0
                ? previewSourceDurationMs
                : recordedDurationMs;
        return sourceDurationMs > maximumDurationMs
                || trimStartMs > 0
                || trimEndMs + 10 < sourceDurationMs;
    }

    private void addKeyframe(long timeUs, @NonNull Bitmap bitmap) {
        final int last = keyframeTimesUs.size() - 1;
        if (cleanupStarted || isTerminalState()
                || last >= 0 && timeUs < keyframeTimesUs.get(last) + keyframeSpacingUs) {
            bitmap.recycle();
            return;
        }
        keyframes.add(bitmap);
        keyframeTimesUs.add(timeUs);
        if (keyframes.size() > MAX_KEYFRAMES) {
            for (int i = keyframes.size() - 1; i >= 0; i--) {
                if (i % 2 == 1) {
                    keyframes.remove(i).recycle();
                    keyframeTimesUs.remove(i);
                }
            }
            keyframeSpacingUs = keyframeSpacingUs == 0 ? 500_000L : keyframeSpacingUs * 2;
        }
    }

    private void trimKeyframes(long startMs, long endMs, long shiftMs) {
        for (int i = keyframes.size() - 1; i >= 0; i--) {
            final long t = keyframeTimesUs.get(i);
            if (t < startMs * 1000L || t > endMs * 1000L) {
                keyframes.remove(i).recycle();
                keyframeTimesUs.remove(i);
            } else {
                keyframeTimesUs.set(i, Math.max(0, t - shiftMs * 1000L));
            }
        }
    }

    private void clearKeyframes() {
        for (Bitmap bitmap : keyframes) bitmap.recycle();
        keyframes.clear();
        keyframeTimesUs.clear();
        keyframeSpacingUs = 0;
    }

    @MainThread
    public @NonNull ArrayList<Bitmap> getPreviewKeyframes(long durationMs) {
        requireMainThread();
        final ArrayList<Bitmap> result = new ArrayList<>();
        final int count = keyframes.size();
        if (count == 0 || durationMs <= 0) return result;
        final Bitmap[] copies = new Bitmap[count];
        int k = 0;
        for (int i = 0; i < count; i++) {
            final long t = durationMs * 1000L * i / count;
            while (k + 1 < count && Math.abs(keyframeTimesUs.get(k + 1) - t) <= Math.abs(keyframeTimesUs.get(k) - t)) k++;
            if (copies[k] == null) {
                final Bitmap source = keyframes.get(k);
                copies[k] = source.isRecycled() ? null : source.copy(Bitmap.Config.ARGB_8888, false);
                if (copies[k] == null) {
                    for (Bitmap b : copies) if (b != null) b.recycle();
                    result.clear();
                    return result;
                }
                copies[k].setHasAlpha(false);
            }
            result.add(copies[k]);
        }
        return result;
    }

    private boolean isTerminalState() {
        return state == State.FINISHING
                || state == State.COMPLETED
                || state == State.ERROR
                || state == State.RELEASED;
    }

    private void fail(@NonNull Exception error) {
        if (state == State.ERROR || state == State.RELEASED) return;
        diagnostics.error("fatal error in state=" + state, error);
        if (!cancelOutput(OutputInvalidationReason.ERROR, false)) return;
        disableCameraEffects();
        releasePlayer();
        mainHandler.removeCallbacks(durationLimitRunnable);
        OutputGeneration generation = outputGeneration;
        if (generation != null) {
            outputExecutor.execute(() -> outputListener.onOutputError(generation.id, error));
        }
        setState(State.ERROR);
        logSummary("error");
        listener.onError(error);
        if (cameraStopPending || cameraController.stopSegment()) {
            cameraStopPending = true;
            cancelAfterCameraStops = true;
        } else {
            finishCancellation();
        }
    }

    private void deleteMediaFiles() {
        fileExecutor.execute(() -> {
            RoundVideoMp4Writer currentWriter = writer;
            File currentPreview = previewFile;
            if (currentWriter != null) {
                try {
                    currentWriter.closeForReplacement();
                } catch (IOException ignore) {
                }
                RoundVideoRemuxer.erase(currentWriter.getFile());
            }
            if (currentPreview != null) RoundVideoRemuxer.erase(currentPreview);
        });
    }

    private void finishCancellation() {
        if (cleanupStarted) return;
        cleanupStarted = true;
        logSummary("cancelled");
        deleteMediaFiles();
        cameraController.release();
        shutdownExecutors();
    }

    private void shutdownExecutors() {
        mainHandler.removeCallbacksAndMessages(null);
        clearKeyframes();
        fileExecutor.shutdown();
        outputExecutor.shutdown();
    }

    private void ensureNotCancelled() throws IOException {
        if (cancelRequested) throw new IOException("Round-video operation was cancelled");
    }

    private @NonNull File createTemporaryFile(@NonNull String prefix) throws IOException {
        if (outputDirectory.exists()) {
            if (!outputDirectory.isDirectory()) {
                throw new IOException("Round-video output path is not a directory: "
                        + outputDirectory);
            }
        } else if (!outputDirectory.mkdirs() && !outputDirectory.isDirectory()) {
            throw new IOException("Cannot create round-video output directory: "
                    + outputDirectory);
        }
        return File.createTempFile(prefix, ".mp4", outputDirectory);
    }

    private boolean cancelOutput(
            @NonNull OutputInvalidationReason reason,
            boolean includeCompleted
    ) {
        synchronized (outputLock) {
            OutputGeneration generation = outputGeneration;
            if (generation != null && generation.completed && !includeCompleted) return false;
            cancelRequested = true;
            if (generation != null && !generation.invalidated) {
                generation.invalidated = true;
                diagnostics.log("output generation invalidated: id=" + generation.id
                        + ", reason=" + reason
                        + ", availableSize=" + generation.availableSize);
                outputExecutor.execute(() -> outputListener.onOutputInvalidated(
                        generation.id,
                        reason
                ));
            }
            return true;
        }
    }

    private static long clamp(long value, long minimum, long maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static float clamp(float value, float minimum, float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private void logSummary(@NonNull String terminalReason) {
        if (summaryLogged) return;
        summaryLogged = true;
        OutputGeneration generation = outputGeneration;
        diagnostics.log("session summary: terminal=" + terminalReason
                + ", state=" + state
                + ", durationMs=" + getRecordedDurationMs()
                + ", pauses=" + pauseCount
                + ", resumes=" + resumeCount
                + ", cameraSwitches=" + cameraSwitchCount
                + ", facing=" + activeFacing
                + ", cameraMode=" + activeCameraResolution
                + ", generation=" + (generation == null ? 0 : generation.id)
                + ", availableSize=" + (generation == null ? 0 : generation.availableSize));
    }

    private static long elapsedMs(long startedNs) {
        return (System.nanoTime() - startedNs) / 1_000_000L;
    }

    @NonNull
    private static Exception asException(@NonNull Exception error) {
        return error;
    }

    private static final class OutputGeneration {
        final long id;
        final File file;
        volatile long availableSize;
        volatile boolean invalidated;
        volatile boolean completed;

        OutputGeneration(long id, File file) {
            this.id = id;
            this.file = file;
        }
    }

    private static void requireMainThread() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw new IllegalStateException("RoundVideoSession must be used from the main thread");
        }
    }
}
