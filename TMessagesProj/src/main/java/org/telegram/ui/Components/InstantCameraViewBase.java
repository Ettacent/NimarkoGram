/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import org.telegram.utils.recorder.round.RoundVideoSession.CameraFacing;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.camera.CameraXUtils;

import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MessageObject;
import org.telegram.utils.roundvideo.RoundVideoState;
import org.telegram.utils.roundvideo.RoundVideoTimebase;
import org.telegram.utils.roundvideo.RoundVideoTimeline;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.utils.roundvideo.RoundVideoShapes;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.utils.settings.SharedSettings;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;

import java.util.ArrayList;

public abstract class InstantCameraViewBase extends FrameLayout {

    public interface Delegate {

        View getFragmentView();
        void sendMedia(MediaController.PhotoEntry entry, VideoEditedInfo videoEditedInfo, boolean notify, int scheduleDate, int scheduleRepeatPeriod, boolean b1, long stars);
        Activity getParentActivity();
        int getClassGuid();
        long getDialogId();

        default boolean isSecretChat() {
            return false;
        }

        default boolean isInScheduleMode() {
            return false;
        }

        default boolean getRecordControlsAnchor(int[] outCenterInWindow) {
            return false;
        }

        default boolean isRecordLocked() {
            return false;
        }

        default float getRecordButtonSlide() {
            return 0f;
        }

        default boolean getRecordTrashAnchor(int[] outCenterInWindow) {
            return false;
        }

        default void setRecordPlaceholderFrame(Bitmap frame) {
        }

        default void setRecordPlaceholderKeyframes(ArrayList<Bitmap> keyframes) {
            for (Bitmap bitmap : keyframes) bitmap.recycle();
        }

        default boolean dustRecordCircle(Bitmap picture, RectF circle, Runnable onDone) {
            return false;
        }
    }


    public interface AnimationCallback {
        void onAnimation(boolean open, boolean fromPaused);
    }


    public interface TrimCallback {
        void onTrimChanged(float start, float end);
    }


    public interface RecordingUiFrameCallback {
        void onActiveChanged(boolean active);
        void onFrame(long durationMs);
    }

    private AnimationCallback animationCallback;
    private TrimCallback trimCallback;
    private RecordingUiFrameCallback recordingUiFrameCallback;
    private boolean recordingUiFrameClockActive;

    protected InstantCameraViewBase(Context context) {
        super(context);
    }

    public static InstantCameraViewBase create(
            Context context,
            Delegate delegate,
            Theme.ResourcesProvider resourcesProvider,
            boolean isNewDesign
    ) {
        return isCamera2Enabled(UserConfig.selectedAccount)
                ? new InstantCameraView2(context, delegate, resourcesProvider, isNewDesign)
                : new InstantCameraView(context, delegate, resourcesProvider, isNewDesign);
    }


    public static void setUseCamera2Implementation(boolean enabled) {
        SharedSettings.roundVideoUseTelegramRecorder.set(enabled);
    }

    public static boolean isUsingCamera2Implementation() {
        return isCamera2Enabled(UserConfig.selectedAccount);
    }

    public static boolean hasTelegramRecorderSettings() {
        return true;
    }

    public static boolean isCamera2Enabled(int account) {
        if (SharedSettings.roundVideoUseTelegramRecorder.isSet()) {
            return SharedSettings.roundVideoUseTelegramRecorder.get();
        }
        return !CameraXUtils.isCurrentCameraCameraX() && AppConfig.cameraType != AppConfig.CAMERA_2
                && SharedSettings.roundVideoCamera2Enabled.get();
    }

    public static int preferredShape() {
        int selected = MessagesController.getGlobalMainSettings().getInt("vm_last_shape", RoundVideoShapes.CIRCLE);
        return selected >= 0 && selected < RoundVideoShapes.COUNT ? selected : RoundVideoShapes.CIRCLE;
    }

    public static void setPreferredShape(int shape) {
        if (shape >= 0 && shape < RoundVideoShapes.COUNT) {
            MessagesController.getGlobalMainSettings().edit().putInt("vm_last_shape", shape).apply();
        }
    }

    protected abstract boolean needsRecorderReplacement();

    public final boolean removeIfRecorderChanged() {
        if (getVisibility() == VISIBLE || !needsRecorderReplacement()) return false;
        destroy(true);
        if (getParent() instanceof android.view.ViewGroup parent) parent.removeView(this);
        return true;
    }

    public final void setAnimationCallback(AnimationCallback animationCallback) {
        this.animationCallback = animationCallback;
    }


    public final void setTrimCallback(TrimCallback trimCallback) {
        this.trimCallback = trimCallback;
    }


    public final void setRecordingUiFrameCallback(RecordingUiFrameCallback callback) {
        recordingUiFrameCallback = callback;
        if (callback != null) callback.onActiveChanged(recordingUiFrameClockActive);
    }


    protected final void dispatchAnimationState(boolean open, boolean fromPaused) {
        if (animationCallback != null) animationCallback.onAnimation(open, fromPaused);
    }


    protected final void dispatchTrimRange(float start, float end) {
        if (trimCallback != null) trimCallback.onTrimChanged(start, end);
    }


    protected final void dispatchRecordingUiFrameClockActive(boolean active) {
        if (recordingUiFrameClockActive == active) return;
        recordingUiFrameClockActive = active;
        if (recordingUiFrameCallback != null) {
            recordingUiFrameCallback.onActiveChanged(active);
        }
    }


    protected final void dispatchRecordingUiFrame(long durationMs) {
        if (recordingUiFrameCallback != null) recordingUiFrameCallback.onFrame(durationMs);
    }


    public abstract void setButtonsBackground(
            BlurredBackgroundDrawableViewFactory factory,
            BlurredBackgroundColorProvider colorProvider
    );


    public abstract void setInternalPadding(int padding);


    public abstract void destroy(boolean async);


    public abstract void togglePause();


    public abstract boolean isPaused();


    public abstract void showCamera(boolean fromPaused);

    public void startWithCamera(CameraFacing selectedCamera) {
        showCamera(false);
    }


    public abstract void startAnimation(boolean open, boolean fromPaused);


    public abstract RectF getCameraRect();


    public abstract void changeVideoPreviewState(int state, float progress);


    public abstract void send(
            int state,
            boolean notify,
            int scheduleDate,
            int scheduleRepeatPeriod,
            int ttl,
            long effectId,
            long stars
    );


    public abstract void cancel(boolean byGesture);


    public abstract View getButtonsLayout();


    public abstract View getMuteImageView();


    public abstract Paint getPaint();


    public abstract void hideCamera(boolean async);


    public abstract TextureView getTextureView();


    public abstract InstantViewCameraContainer getCameraContainer();


    public abstract void setIsMessageTransition(boolean messageTransition);


    public abstract void resetCameraFile();


    public abstract void onPanTranslationUpdate(float translationY);


    public abstract static class InstantViewCameraContainer extends FrameLayout {

        public InstantViewCameraContainer(Context context) {
            super(context);
        }


        public abstract void setImageReceiver(ImageReceiver imageReceiver);

        private float[] flightRadii;
        private float flightMix;

        protected float[] currentOutline() {
            return null;
        }

        final float[] flightOutline() {
            return flightRadii;
        }

        final float flightAlpha(float fallback) {
            return flightRadii != null ? flightMix : fallback;
        }

        final void clearFlightOutline() {
            flightRadii = null;
        }

        protected void invalidateOutlineFrame() {
            invalidate();
        }

        public final void matchMessageOutline(ValueAnimator flight, MessageObject message, ImageReceiver receiver) {
            clearFlightOutline();
            if (message == null || message.getDocument() == null || !app.nimarkogram.messenger.icons.ControlIconStyle.animationsEnabled()) return;
            final RoundVideoTimeline timeline = message.getRoundVideoTimeline(RoundVideoTimebase.get(message.getDocument().id));
            if (timeline == null) return;
            final RoundVideoState state = new RoundVideoState();
            timeline.evaluate(0, state);
            if (state.isDrawn(RoundVideoState.SECONDARY)) return;
            final float[] live = currentOutline();
            final float[] from = live == null ? RoundVideoShapes.profile(RoundVideoShapes.CIRCLE) : live.clone();
            final float[] target = new float[from.length];
            for (int i = 0; i < target.length; i++) {
                target[i] = 2f * RoundVideoShapes.mixedRadius(state.shape, i);
            }
            final float[] radii = flightRadii = from.clone();
            final float span = Math.min(1f, RoundVideoTimeline.TRANSITION_MS / (float) Math.max(1L, flight.getDuration()));
            flightMix = 0f;
            flight.addUpdateListener(value -> {
                if (flightRadii != radii) return;
                float phase = Math.max(0f, Math.min(1f, 1f - (1f - value.getAnimatedFraction()) / span));
                if (phase == 0f) return;
                flightMix = phase * phase * (3f - 2f * phase);
                for (int i = 0; i < radii.length; i++) {
                    radii[i] = from[i] + (target[i] - from[i]) * flightMix;
                }
                invalidateOutlineFrame();
            });
        }
    }
}
