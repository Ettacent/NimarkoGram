/* Modifications Copyright (C) 2026 Ettacent */
/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.SurfaceTexture;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;
import android.util.LongSparseArray;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.VideoListener;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.RetiringPlayerRelease;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.common.AudioAttributes;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException;
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.source.LoopingMediaSource;
import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.common.TrackGroup;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.trackselection.MappingTrackSelector;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.video.SurfaceNotValidException;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.FilePathDatabase;
import org.telegram.messenger.FourierTransform;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoPlaybackFocus;
import org.telegram.messenger.chromecast.ChromecastMedia;
import org.telegram.messenger.chromecast.ChromecastMediaVariations;
import org.telegram.messenger.secretmedia.ExtendedDefaultDataSourceFactory;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Stories.recorder.StoryEntry;
import org.telegram.utils.roundvideo.ShownFrameClock;

import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@SuppressLint("NewApi")
@OptIn(markerClass = UnstableApi.class)
public class VideoPlayer implements Player.Listener, VideoListener, AnalyticsListener, NotificationCenter.NotificationCenterDelegate {

    public static ExoPlayer.Builder withSteadyPositionUpdates(ExoPlayer.Builder builder) {
        return builder.experimentalSetDynamicSchedulingEnabled(false);
    }


    private static int lastPlayerId = 0;
    public final int playerId = lastPlayerId++;
    public static final HashSet<Integer> activePlayers = new HashSet<>();

    private DispatchQueue workerQueue;
    private boolean isStory;

    public boolean createdWithAudioTrack() {
        return !audioDisabled;
    }

    public interface VideoPlayerDelegate {
        void onStateChanged(boolean playWhenReady, int playbackState);
        void onError(VideoPlayer player, Exception e);
        void onVideoSizeChanged(int width, int height, int unappliedRotationDegrees, float pixelWidthHeightRatio);
        void onRenderedFirstFrame();
        default void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {

        }
        default boolean onSurfaceDestroyed(SurfaceTexture surfaceTexture) {
            return false;
        }
        default void onRenderedFirstFrame(EventTime eventTime) {

        }
        default void onSeekStarted(EventTime eventTime) {

        }
        default void onSeekFinished(AnalyticsListener.EventTime eventTime) {

        }
        default void onCues(CueGroup cueGroup) {

        }
    }

    public interface AudioVisualizerDelegate {
        void onVisualizerUpdate(boolean playing, boolean animate, float[] values);
        boolean needUpdate();
    }

    public interface AudioPcmListener {
        void onPcmFlush(int sampleRate, int channelCount, int encoding);
        void onPcm(ByteBuffer buffer);
    }

    public ExoPlayer player;
    private ExoPlayer audioPlayer;
    private DefaultBandwidthMeter bandwidthMeter;
    private MappingTrackSelector trackSelector;
    private ExtendedDefaultDataSourceFactory mediaDataSourceFactory;
    private final FileLoader.PlayerStreamScope playerStreamScope;
    private TextureView textureView;
    private SurfaceView surfaceView;
    private Surface surface;
    private boolean isStreaming;
    private boolean autoplay;
    private boolean mixedAudio;
    public boolean allowMultipleInstances;
    private VideoPlayer concurrentPlaybackPeer;

    public void setConcurrentPlaybackPeer(VideoPlayer peer) {
        if (!released) concurrentPlaybackPeer = peer;
    }

    private volatile int sourceGeneration;
    private int reinitializedGeneration = -1;

    private Uri currentUri;

    private boolean videoPlayerReady;
    private boolean audioPlayerReady;
    private boolean mixedPlayWhenReady;

    private volatile VideoPlayerDelegate delegate;
    private volatile AudioVisualizerDelegate audioVisualizerDelegate;
    private volatile AudioPcmListener audioPcmListener;
    private int lastReportedPlaybackState;
    private boolean lastReportedPlayWhenReady;
    private volatile boolean released;

    private ArrayList<Quality> videoQualities;
    private Quality videoQualityToSelect;
    private VideoUri currentQualityUri;
    private ArrayList<VideoUri> manifestUris;
    private Uri videoUri, audioUri;
    private String videoType, audioType;
    private long videoByteOffset;
    private boolean loopingMediaSource;
    private boolean looping;
    private int repeatCount;

    private boolean shouldPauseOther;
    private boolean playingAudioNotified;
    private boolean playbackFinishing;
    private VideoPlaybackFocus videoAudioFocus;
    private boolean inlineAudioDenied;
    private boolean applyingVideoFocus;
    private boolean videoPausedByUser;
    private int localAutoplayGeneration = -1;
    private boolean waitingForLocalTracks;
    private float videoFocusVolume = 1f;
    private boolean muteDuringCalls;
    private boolean viewerMuted;
    private boolean callAudioEnabled;
    private MediaController.ViewerAudioRoute viewerAudioRoute;
    private volatile boolean inlineCallMuted;

    private long videoFocusCommand;
    private final VideoPlaybackFocus.Client videoFocusClient = new VideoPlaybackFocus.Client() {
        public boolean isCurrent() { return !released && !playbackFinishing && videoAudioFocus != null; }
        public boolean canPlayAudio() { return MediaController.getInstance().canStartVideoPlayback(); }
        public void pauseForFocus() {
            if (!isCurrent()) return;
            if (!videoAudioFocus.canAutoStart() || !MediaController.getInstance().canStartVideoPlaybackOutsideCall()) {
                videoPausedByUser = true;
            }
            silenceDeniedAudio();
            applyingVideoFocus = true;
            try { pause(); } finally { applyingVideoFocus = false; }
        }
        public void resumeForFocus() {
            if (!isCurrent()) return;
            applyingVideoFocus = true;
            try { play(); } finally { applyingVideoFocus = false; }
        }
    };

    public boolean usesTransientAudioFocus() { return videoAudioFocus != null || customAudioFocusDelegate != null; }

    public interface CustomAudioFocusDelegate {
        void onPlaybackChanged(VideoPlayer player, boolean audible);
        void onReleased(VideoPlayer player);
    }

    private CustomAudioFocusDelegate customAudioFocusDelegate;
    private boolean customAudioFocusGranted;
    private boolean customAudioFocusWanted;
    private float customSourceVolume;

    public void setCustomAudioFocusDelegate(CustomAudioFocusDelegate owner) {
        if (released || owner == null || mixedAudio || videoAudioFocus != null
                || !(customRenderersFactory instanceof SourceVolumeController)
                || Looper.myLooper() != Looper.getMainLooper()
                || looper != null && looper != Looper.getMainLooper()
                || player != null && player.getApplicationLooper() != Looper.getMainLooper()) {
            throw new IllegalStateException("Custom audio focus requires a main-thread split-gain player");
        }
        if (customAudioFocusDelegate != null && customAudioFocusDelegate != owner) {
            throw new IllegalStateException("Custom audio focus already owned");
        }
        customAudioFocusDelegate = owner;
        customSourceVolume = ((SourceVolumeController) customRenderersFactory).getSourceVolume();
        updateCustomAudioFocus();
        applyCustomAudioFocusVolume();
    }

    public void setCustomAudioFocusGranted(CustomAudioFocusDelegate owner, boolean granted) {
        if (released || customAudioFocusDelegate != owner) return;
        customAudioFocusGranted = granted && customAudioFocusWanted;
        applyCustomAudioFocusVolume();
    }

    private void applyCustomAudioFocusVolume() {
        if (player != null && customAudioFocusDelegate != null) {
            player.setVolume(customAudioFocusGranted ? customInitialVolume : 0f);
        }
    }

    private void updateCustomAudioFocus() {
        CustomAudioFocusDelegate owner = customAudioFocusDelegate;
        if (owner == null) return;
        int state = player == null ? Player.STATE_IDLE : player.getPlaybackState();
        boolean audible = !released && !playbackFinishing && !audioDisabled
                && customSourceVolume > 0f && customInitialVolume > 0f
                && player != null && player.getPlayWhenReady()
                && (state == Player.STATE_READY || state == Player.STATE_BUFFERING)
                && (player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO)
                    || state == Player.STATE_BUFFERING && customAudioFocusWanted);
        if (customAudioFocusWanted != audible) {
            customAudioFocusWanted = audible;
            if (!audible) {
                customAudioFocusGranted = false;
                applyCustomAudioFocusVolume();
            }
            owner.onPlaybackChanged(this, audible);
        }
    }

    public boolean canAutoStartTransientPlayback() {
        return !videoPausedByUser && (videoAudioFocus == null || videoAudioFocus.canAutoStart()
                && (!videoAudioFocus.isAudioDenied() || !hasFocusAudio()));
    }

    public boolean enableTransientAudioFocus(VideoPlaybackFocus previous) {
        return enableTransientAudioFocus(previous, false);
    }

    public boolean enableTransientAudioFocus(VideoPlaybackFocus previous, boolean muteDuringCalls) {
        if (released || mixedAudio || customRenderersFactory != null
                || Looper.myLooper() != Looper.getMainLooper()
                || looper != null && looper != Looper.getMainLooper()
                || player != null && player.getApplicationLooper() != Looper.getMainLooper()) return false;
        observePlaybackCalls(muteDuringCalls);
        if (videoAudioFocus != null) {
            if (previous != null && previous != videoAudioFocus) previous.release();
            return true;
        }
        videoAudioFocus = previous != null ? previous : new VideoPlaybackFocus();
        videoAudioFocus.attach(videoFocusClient);
        if (inlineAudioDenied) {
            videoAudioFocus.restoreAudioDenial();
            inlineAudioDenied = false;
        }
        if (player != null) {
            if (!inlineCallMuted) videoFocusVolume = player.getVolume();
            else if (muteDuringCalls && videoFocusVolume <= 0f) videoFocusVolume = 1f;
            inlineCallMuted = false;
            player.setHandleAudioBecomingNoisy(true);
            if (isFocusPlaybackRequested()) allowVideoFocusStart();
        }
        return true;
    }

    public void startLocalViewerAutoplay() {
        localAutoplayGeneration = sourceGeneration;
        setPlayWhenReady(true);
    }

    protected boolean canCommitLocalAutoplay() {
        return true;
    }

    private boolean isLocalViewerSource() {
        return !released && !playbackFinishing && videoAudioFocus != null
                && player != null && localAutoplayGeneration == sourceGeneration;
    }

    private boolean hasLocalMediaTracks() {
        Tracks tracks = player.getCurrentTracks();
        return tracks.containsType(C.TRACK_TYPE_VIDEO) || tracks.containsType(C.TRACK_TYPE_AUDIO);
    }

    public boolean isWaitingForLocalTracks() {
        return waitingForLocalTracks && isLocalViewerSource();
    }

    public VideoPlaybackFocus detachTransientAudioFocus() {
        clearCallAudio();
        localAutoplayGeneration = -1;
        observePlaybackCalls(false);
        viewerMuted = false;
        VideoPlaybackFocus focus = videoAudioFocus;
        if (focus != null) {
            inlineAudioDenied = focus.isAudioDenied();
            focus.detach(videoFocusClient, true);
        }
        videoAudioFocus = null;
        return focus;
    }

    public void stopTransientPlayback() {
        pause();
        final VideoPlaybackFocus focus = videoAudioFocus;
        try {
            if (player != null) player.stop();
        } finally {
            if (focus != null) focus.finish(videoFocusClient);
        }
    }

    private boolean isFocusPlaybackRequested() {
        return player != null && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED && player.getPlaybackState() != Player.STATE_IDLE;
    }

    private boolean hasFocusAudio() {
        if (muteDuringCalls && viewerMuted) return false;
        if (isLocalViewerSource()) {
            Tracks tracks = player.getCurrentTracks();
            return !audioDisabled && videoFocusVolume > 0f && (tracks.containsType(C.TRACK_TYPE_AUDIO)
                    || !tracks.containsType(C.TRACK_TYPE_VIDEO));
        }
        return !audioDisabled && videoFocusVolume > 0f && (player == null
                || player.getPlaybackState() != Player.STATE_READY
                || player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO));
    }

    private void observePlaybackCalls(boolean observe) {
        if (muteDuringCalls == observe) return;
        if (!observe) clearCallAudio();
        muteDuringCalls = observe;
        NotificationCenter global = NotificationCenter.getGlobalInstance();
        if (observe) global.addObserver(this, NotificationCenter.playbackCallStateChanged);
        else global.removeObserver(this, NotificationCenter.playbackCallStateChanged);
    }

    public void setInlineVideoVolume(float volume, boolean duringCall) {
        inlineCallMuted = duringCall;
        if (!duringCall && volume > 0f) inlineAudioDenied = false;
        if (duringCall && !inlineAudioDenied) videoFocusVolume = volume;
        setVolume(duringCall ? 0f : volume);
    }

    public boolean isInlineCallMuted() {
        return inlineCallMuted;
    }

    public boolean isViewerMuteRequested() {
        return muteDuringCalls ? viewerMuted || videoFocusVolume <= 0f : isMuted();
    }

    public boolean hasCallAudio() {
        return viewerAudioRoute != null;
    }

    public boolean hasCurrentCallAudio() {
        return callAudioEnabled ? MediaController.getInstance().isViewerAudioActive(this)
                : viewerAudioRoute != null && viewerAudioRoute.isCurrent();
    }

    public void startViewerAudio(MediaController.ViewerAudioRoute route) {
        if (route == null || Looper.myLooper() != Looper.getMainLooper() || hasCallAudio()
                || !muteDuringCalls || !videoFocusClient.isCurrent() || videoPausedByUser || viewerMuted
                || audioDisabled || mixedAudio || audioPlayer != null || handleAudioFocus || player == null
                || videoFocusVolume <= 0f || (!isWaitingForLocalTracks() && !player.getPlayWhenReady())
                || !route.isCurrent()) return;
        if (player.getPlaybackState() == Player.STATE_ENDED
                || player.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return;
        viewerAudioRoute = route;
        videoAudioFocus.watchForNoisyRoute(videoFocusClient);
        tryStartCallAudio();
    }

    private void tryStartCallAudio() {
        final MediaController.ViewerAudioRoute route = viewerAudioRoute;
        if (callAudioEnabled || route == null || player == null || !player.isPlaying()) return;
        final Tracks tracks = player.getCurrentTracks();
        if (tracks.isEmpty()) return;
        final MediaController media = MediaController.getInstance();
        if (!tracks.isTypeSelected(C.TRACK_TYPE_VIDEO) || !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
                || !videoFocusClient.isCurrent() || videoPausedByUser || !hasFocusAudio() || !media.beginViewerAudio(this, route)) {
            if (viewerAudioRoute == route) viewerAudioRoute = null;
            return;
        }
        if (viewerAudioRoute != route) {
            media.endViewerAudio(this);
            return;
        }
        callAudioEnabled = true;
        boolean started = false;
        try {
            setViewerOutputVolume(0f);
            setStreamType(AudioManager.STREAM_VOICE_CALL);
            started = callAudioEnabled && media.isViewerAudioActive(this) && isFocusPlaybackRequested()
                    && applyInCallVolume(media, true) && callAudioEnabled;
        } finally {
            if (!started) clearCallAudio();
        }
    }

    public void onCallAudioReady() {
        if (callAudioEnabled && !videoPausedByUser && isFocusPlaybackRequested()) applyViewerVolume(true);
    }

    public void silenceCallAudio() {
        if (callAudioEnabled) setViewerOutputVolume(0f);
    }

    public Runnable captureCallVideoResume() {
        final MediaController.ViewerAudioRoute route = viewerAudioRoute;
        final VideoPlaybackFocus focus = videoAudioFocus;
        if (focus == null) return null;
        final long noisy = VideoPlaybackFocus.getNoisyRouteGeneration();
        final int generation = sourceGeneration;
        return () -> {
            if (generation != sourceGeneration || focus != videoAudioFocus || !videoFocusClient.isCurrent()
                    || videoPausedByUser || noisy != VideoPlaybackFocus.getNoisyRouteGeneration()
                    || route != null && !route.isCurrent()) return;
            play();
            if (route != null && generation == sourceGeneration) startViewerAudio(route);
        };
    }

    private void clearCallAudio() {
        viewerAudioRoute = null;
        if (!callAudioEnabled) return;
        callAudioEnabled = false;
        MediaController.getInstance().endViewerAudio(this);
        setViewerOutputVolume(0f);
        setStreamType(AudioManager.STREAM_MUSIC);
    }

    private boolean allowVideoFocusStart() {
        if (videoPausedByUser) return false;
        if (muteDuringCalls) return applyViewerVolume(true);
        final VideoPlaybackFocus focus = videoAudioFocus;
        if (focus == null) return true;
        if (silenceDeniedAudio()) return !hasFocusAudio();
        final long command = videoFocusCommand;
        final int generation = sourceGeneration;
        final boolean audible = hasFocusAudio();
        if (!applyingVideoFocus && !focus.beforePlay(videoFocusClient, audible)) return false;
        if (focus != videoAudioFocus || command != videoFocusCommand || generation != sourceGeneration) return false;
        if (audible && player != null && player.getVolume() == 0f) setViewerOutputVolume(videoFocusVolume);
        return true;
    }

    private boolean silenceDeniedAudio() {
        if (videoAudioFocus == null || !videoAudioFocus.isAudioDenied()) return false;
        setViewerOutputVolume(0f);
        return true;
    }

    private boolean applyViewerVolume(boolean playing) {
        final VideoPlaybackFocus focus = videoAudioFocus;
        if (focus == null || released || playbackFinishing) return false;
        final long command = videoFocusCommand;
        final int generation = sourceGeneration;
        final MediaController media = MediaController.getInstance();
        if (hasCallAudio() && !hasCurrentCallAudio()) {
            pauseByUser();
            return false;
        }
        if (media.isViewerCallActive()) return applyInCallVolume(media, playing);
        if (silenceDeniedAudio()) return !hasFocusAudio();
        boolean granted = !playing || applyingVideoFocus || focus.beforePlay(videoFocusClient, hasFocusAudio());
        if (!videoFocusClient.isCurrent() || focus != videoAudioFocus || command != videoFocusCommand
                || generation != sourceGeneration || (playing && videoPausedByUser)) return false;
        if (playing && media.isViewerCallActive()) {
            return focus.canAutoStart() && applyInCallVolume(media, true);
        }
        if (!granted) return false;
        float volume = viewerMuted || videoPausedByUser && !playing ? 0f : videoFocusVolume;
        setViewerOutputVolume(volume);
        if (!playing && volume == 0f) focus.finish(videoFocusClient);
        return true;
    }

    private boolean applyInCallVolume(MediaController media, boolean playing) {
        if (callAudioEnabled && playing && hasFocusAudio() && media.isViewerAudioActive(this)) {
            if (!videoAudioFocus.beforePlay(videoFocusClient, false)) return false;
            videoAudioFocus.watchForNoisyRoute(videoFocusClient);
            setViewerOutputVolume(media.viewerAudioVolume(this) * Math.min(1f, videoFocusVolume));
            return true;
        }
        if (callAudioEnabled) clearCallAudio();
        setViewerOutputVolume(0f);
        if (!playing) {
            if (isWaitingForLocalTracks() && !videoPausedByUser) {
                videoAudioFocus.watchForNoisyRoute(videoFocusClient);
            } else if (videoPausedByUser || !hasFocusAudio() || !videoAudioFocus.awaitingGain(videoFocusClient)) {
                videoAudioFocus.finish(videoFocusClient);
            }
            return true;
        }
        boolean wantsSound = hasFocusAudio();
        if (!videoAudioFocus.beforePlay(videoFocusClient, wantsSound && !media.canStartVideoPlaybackOutsideCall())) return false;
        if (wantsSound) videoAudioFocus.watchForNoisyRoute(videoFocusClient);
        return true;
    }

    private void setViewerOutputVolume(float volume) {
        if (player != null && player.getVolume() != volume) player.setVolume(volume);
        if (audioPlayer != null && audioPlayer.getVolume() != volume) audioPlayer.setVolume(volume);
    }

    private boolean allowPlaybackStart() {
        if (!isLocalViewerSource()) return allowVideoFocusStart();
        waitingForLocalTracks = !videoPausedByUser && !applyingVideoFocus
                && !player.getPlayWhenReady() && !hasLocalMediaTracks();
        if (waitingForLocalTracks) {
            videoAudioFocus.watchForNoisyRoute(videoFocusClient);
            maybeReportPlayerState();
            return false;
        }
        return allowVideoFocusStart() && isLocalViewerSource();
    }

    private long beginVideoFocusCommand() {
        if (videoAudioFocus != null && !applyingVideoFocus) ++videoFocusCommand;
        return videoFocusCommand;
    }

    public void markPlaybackFinishing() {
        clearCallAudio();
        playbackFinishing = true;
        playingAudioNotified = false;
        updateCustomAudioFocus();
    }
    private DefaultRenderersFactory customRenderersFactory;
    private float customInitialVolume = 1f;
    MediaSource.Factory dashMediaSourceFactory;
    HlsMediaSource.Factory hlsMediaSourceFactory;
    ProgressiveMediaSource.Factory progressiveMediaSourceFactory;

    Handler audioUpdateHandler = new Handler(Looper.getMainLooper());

    boolean audioDisabled;

    public VideoPlayer() {
        this(true, false);
    }

    private boolean voiceMessagePlayback;

    public static VideoPlayer forVoiceMessage() {
        VideoPlayer player = new VideoPlayer();
        player.voiceMessagePlayback = true;
        return player;
    }

    public VideoPlayer(DefaultRenderersFactory renderersFactory, float initialVolume) {
        this(renderersFactory, initialVolume, true);
    }

    public VideoPlayer(DefaultRenderersFactory renderersFactory, float initialVolume, boolean pauseOther) {
        this(pauseOther, false);
        customRenderersFactory = renderersFactory;
        customInitialVolume = Math.max(0f, Math.min(1f, initialVolume));
    }

    static int playerCounter = 0;
    public VideoPlayer(boolean pauseOther, boolean audioDisabled) {
        this(pauseOther, audioDisabled, null);
    }

    public VideoPlayer(boolean pauseOther, boolean audioDisabled, FileLoader.PlayerStreamScope playerStreamScope) {
        this.audioDisabled = audioDisabled;
        this.playerStreamScope = playerStreamScope;
        mediaDataSourceFactory = new ExtendedDefaultDataSourceFactory(ApplicationLoader.applicationContext, "Mozilla/5.0 (X11; Linux x86_64; rv:10.0) Gecko/20150101 Firefox/47.0 (Chrome)", null, playerStreamScope);
        trackSelector = new DefaultTrackSelector(ApplicationLoader.applicationContext, new AdaptiveTrackSelection.Factory());
        if (audioDisabled) {
            trackSelector.setParameters(trackSelector.getParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build());
        }
        lastReportedPlaybackState = ExoPlayer.STATE_IDLE;
        shouldPauseOther = pauseOther;
        if (pauseOther) {
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.playerDidStartPlaying);
        }
        playerCounter++;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.playbackCallStateChanged) {
            if (viewerAudioRoute != null && !viewerAudioRoute.isCurrent()) {
                pauseByUser();
                return;
            }
            if (muteDuringCalls && videoFocusClient.isCurrent() && !videoPausedByUser
                    && videoAudioFocus.canAutoStart() && isFocusPlaybackRequested()) {
                beginVideoFocusCommand();
                applyViewerVolume(true);
            }
            return;
        }
        if (id == NotificationCenter.playerDidStartPlaying) {
            VideoPlayer p = (VideoPlayer) args[0];
            if (customAudioFocusDelegate != null && !customAudioFocusGranted) return;
            if (muteDuringCalls && MediaController.getInstance().isViewerCallActive()) {
                if (hasCallAudio() && p != this) pauseByUser();
                return;
            }
            if (videoAudioFocus != null && (isWaitingForLocalTracks() || !hasFocusAudio())) return;
            if (p != this && p != concurrentPlaybackPeer && !allowMultipleInstances) {
                if (videoAudioFocus != null && videoAudioFocus.awaitingGain(videoFocusClient)) pauseByUser();
                else if (isPlaying()) pause();
            }
        }
    }

    private Looper looper;
    public void setLooper(Looper looper) {
        this.looper = looper;
    }

    private List<Effect> videoEffects;
    private ShownFrameClock shownFrameClock;

    public void setVideoEffects(List<Effect> effects) {
        if (released) return;
        videoEffects = effects;
        if (shownFrameClock == null && effects != null && !effects.isEmpty()) {
            shownFrameClock = new ShownFrameClock();
        }
        if (player != null) {
            player.setVideoEffects(effects);
            if (shownFrameClock != null) {
                player.setVideoFrameMetadataListener(shownFrameClock);
            }
        }
    }

    public long getShownFrameTimeMs() {
        final long position = getCurrentPosition();
        if (shownFrameClock == null) {
            return position;
        }
        final long shown = shownFrameClock.getShownFrameMs(System.nanoTime());
        return shown < 0 || Math.abs(shown - position) > 500 ? position : shown;
    }

    private DefaultLoadControl createLoadControl() {
        return new DefaultLoadControl.Builder()
            .setAllocator(new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                isStory ? 1000 : 100,
                isStory ? 1000
                        : DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
            .setTargetBufferBytes(DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(
                DefaultLoadControl.DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS)
            .setBackBuffer(
                DefaultLoadControl.DEFAULT_BACK_BUFFER_DURATION_MS,
                DefaultLoadControl.DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME)
            .build();
    }

    private void ensurePlayerCreated() {
        if (player == null) {
            DefaultRenderersFactory factory;
            if (customRenderersFactory != null) {
                factory = customRenderersFactory;
            } else if (audioVisualizerDelegate != null) {
                factory = new AudioVisualizerRenderersFactory(ApplicationLoader.applicationContext);
            } else {
                factory = new DefaultRenderersFactory(ApplicationLoader.applicationContext);
            }
            factory.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON);
            factory.setEnableDecoderFallback(true);
            ExoPlayer.Builder builder = new ExoPlayer.Builder(ApplicationLoader.applicationContext).setRenderersFactory(factory)
                    .setTrackSelector(trackSelector)
                    .setLoadControl(createLoadControl());
            withSteadyPositionUpdates(builder);
            if (looper != null) {
                builder.setLooper(looper);
            }
            player = builder.build();
            if (customRenderersFactory != null) {
                player.setVolume(customAudioFocusDelegate == null || customAudioFocusGranted ? customInitialVolume : 0f);
            }
            if (videoAudioFocus != null && videoAudioFocus.isAudioDenied()) {
                player.setVolume(0f);
            } else if (muteDuringCalls) {
                player.setVolume(viewerMuted || MediaController.getInstance().isViewerCallActive() ? 0f : videoFocusVolume);
            } else if (videoAudioFocus != null) {
                player.setVolume(videoFocusVolume);
            }
            if (videoAudioFocus != null) {
                player.setHandleAudioBecomingNoisy(true);
            }
            if (videoEffects != null) {
                player.setVideoEffects(videoEffects);
            }
            if (shownFrameClock != null) {
                player.setVideoFrameMetadataListener(shownFrameClock);
            }
            player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), false);

            player.addAnalyticsListener(this);
            player.addListener(this);
            player.addVideoListener(this);
            if (textureView != null) {
                player.setVideoTextureView(textureView);
            } else if (surface != null) {
                player.setVideoSurface(surface);
            } else if (surfaceView != null) {
                player.setVideoSurfaceView(surfaceView);
            }
            player.setPlayWhenReady(autoplay && (!muteDuringCalls || allowVideoFocusStart()));
            if (released) return;
            player.setRepeatMode(looping ? ExoPlayer.REPEAT_MODE_ALL : ExoPlayer.REPEAT_MODE_OFF);
        }
        if (mixedAudio) {
            if (audioPlayer == null) {
                DefaultTrackSelector audioTrackSelector = new DefaultTrackSelector(
                        ApplicationLoader.applicationContext, new AdaptiveTrackSelection.Factory());
                audioTrackSelector.setParameters(trackSelector.getParameters());
                audioPlayer = withSteadyPositionUpdates(new ExoPlayer.Builder(ApplicationLoader.applicationContext)
                        .setLooper(player.getApplicationLooper())
                        .setTrackSelector(audioTrackSelector)
                        .setLoadControl(createLoadControl())).build();
                audioPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), false);
                audioPlayer.addListener(new Player.Listener() {

                    @Override
                    public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
                        if (released) {
                            return;
                        }
                        if (!audioPlayerReady && playbackState == Player.STATE_READY) {
                            audioPlayerReady = true;
                            checkPlayersReady();
                        }
                        maybeNotifyPlayingWithAudio();
                    }

                    @Override
                    public void onTracksChanged(Tracks tracks) {
                        if (released) {
                            return;
                        }
                        maybeNotifyPlayingWithAudio();
                    }

                    @Override
                    public void onIsPlayingChanged(boolean playing) {
                        maybeNotifyPlayingWithAudio();
                    }

                    @Override
                    public void onVolumeChanged(float volume) {
                        if (released) {
                            return;
                        }
                        maybeNotifyPlayingWithAudio();
                    }
                });
                if (muteDuringCalls) applyViewerVolume(false);
                audioPlayer.setPlayWhenReady(autoplay && (!muteDuringCalls || allowVideoFocusStart()));
            }
        }
    }

    public void preparePlayerLoop(Uri videoUri, String videoType, Uri audioUri, String audioType) {
        if (released) return;
        beginSource();
        preparePlayerLoop(videoUri, videoType, audioUri, audioType, true);
    }

    private void preparePlayerLoop(Uri videoUri, String videoType, Uri audioUri, String audioType, boolean resetPosition) {
        clearCallAudio();
        this.videoQualities = null;
        this.videoQualityToSelect = null;
        this.currentQualityUri = null;
        this.hlsDownstreamDocumentId = 0;
        this.videoUri = videoUri;
        this.audioUri = audioUri;
        this.videoType = videoType;
        this.audioType = audioType;
        this.loopingMediaSource = true;
        currentStreamIsHls = false;

        mixedAudio = true;
        audioPlayerReady = false;
        videoPlayerReady = false;
        ensurePlayerCreated();
        if (released) return;
        MediaSource mediaSource1 = null, mediaSource2 = null;
        for (int a = 0; a < 2; a++) {
            MediaSource mediaSource;
            String type;
            Uri uri;
            if (a == 0) {
                type = videoType;
                uri = videoUri;
            } else {
                type = audioType;
                uri = audioUri;
            }
            mediaSource = mediaSourceFromUri(uri, 0, type);
            mediaSource = new LoopingMediaSource(mediaSource);
            if (a == 0) {
                mediaSource1 = mediaSource;
            } else {
                mediaSource2 = mediaSource;
            }
        }
        final int generation = sourceGeneration;
        player.setMediaSource(mediaSource1, resetPosition);
        if (released || generation != sourceGeneration) return;
        player.prepare();
        if (released || generation != sourceGeneration) return;
        audioPlayer.setMediaSource(mediaSource2, resetPosition);
        if (released || generation != sourceGeneration) return;
        audioPlayer.prepare();
        if (!released && generation == sourceGeneration) activePlayers.add(playerId);
    }

    private MediaSource mediaSourceFromUri(VideoUri videoUri, String type) {
        currentQualityUri = videoUri;
        return mediaSourceFromUri(videoUri.uri, videoUri.fileVideoOffset, type);
    }

    private MediaSource mediaSourceFromUri(Uri uri, long videoByteOffset, String type) {
        final MediaItem mediaItem = new MediaItem.Builder().setUri(uri).build();
        if (videoByteOffset != 0) {
            return new ProgressiveMediaSource.Factory(
                () -> new OffsetDataSource(mediaDataSourceFactory.createDataSource(), videoByteOffset)
            ).createMediaSource(mediaItem);
        }
        switch (type) {
            case "dash":
                if (dashMediaSourceFactory == null) {
                    dashMediaSourceFactory = new DashMediaSource.Factory(mediaDataSourceFactory);
                }
                return dashMediaSourceFactory.createMediaSource(mediaItem);
            case "hls":
                if (hlsMediaSourceFactory == null) {
                    hlsMediaSourceFactory = new HlsMediaSource.Factory(mediaDataSourceFactory);
                }
                return hlsMediaSourceFactory.createMediaSource(mediaItem);
            default:
                if (progressiveMediaSourceFactory == null) {
                    progressiveMediaSourceFactory = new ProgressiveMediaSource.Factory(mediaDataSourceFactory);
                }
                return progressiveMediaSourceFactory.createMediaSource(mediaItem);
        }
    }

    public void preparePlayer(Uri uri, String type) {
        preparePlayer(uri, type, FileLoader.PRIORITY_HIGH, 0);
    }

    public void preparePlayer(Uri uri, String type, int priority, long videoByteOffset) {
        if (released) return;
        beginSource();
        preparePlayer(uri, type, videoByteOffset, true);
    }

    private void preparePlayer(Uri uri, String type, long videoByteOffset, boolean resetPosition) {
        clearCallAudio();
        this.videoQualities = null;
        this.videoQualityToSelect = null;
        this.currentQualityUri = null;
        this.hlsDownstreamDocumentId = 0;
        this.videoUri = uri;
        this.videoType = type;
        this.videoByteOffset = videoByteOffset;
        this.audioUri = null;
        this.audioType = null;
        this.loopingMediaSource = false;
        this.autoIsOriginal = false;
        this.currentStreamIsHls = false;

        videoPlayerReady = false;
        mixedAudio = false;
        currentUri = uri;
        String scheme = uri != null ? uri.getScheme() : null;
        isStreaming = scheme != null && !scheme.startsWith("file");
        ensurePlayerCreated();
        if (released) return;
        MediaSource mediaSource = mediaSourceFromUri(uri, videoByteOffset, type);
        final int generation = sourceGeneration;
        player.setMediaSource(mediaSource, resetPosition);
        if (!released && generation == sourceGeneration) player.prepare();
    }

    public void preparePlayer(ArrayList<Quality> qualities, Quality select) {
        if (released) return;
        beginSource();
        prepareQualities(qualities, select);
    }

    private void prepareQualities(ArrayList<Quality> qualities, Quality select) {
        clearCallAudio();
        this.videoQualities = qualities;
        this.videoQualityToSelect = select;
        this.currentQualityUri = null;
        this.hlsDownstreamDocumentId = 0;
        this.videoUri = null;
        this.videoType = "hls";
        this.audioUri = null;
        this.audioType = null;
        this.loopingMediaSource = false;
        this.autoIsOriginal = false;

        videoPlayerReady = false;
        mixedAudio = false;
        currentUri = null;
        isStreaming = true;
        ensurePlayerCreated();
        if (released) return;

        currentStreamIsHls = false;
        selectedQualityIndex = select == null || videoQualities == null ? QUALITY_AUTO : videoQualities.indexOf(select);
        setSelectedQuality(true, select);
        if (autoIsOriginal) {
            selectedQualityIndex = QUALITY_AUTO;
        }
    }

    public static Quality getSavedQuality(ArrayList<Quality> qualities, MessageObject messageObject) {
        if (messageObject == null) return null;
        return getSavedQuality(qualities, messageObject.getDialogId(), messageObject.getId());
    }

    public static Quality getSavedQuality(ArrayList<Quality> qualities, long did, int mid) {
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("media_saved_pos", Activity.MODE_PRIVATE);
        final String setting = preferences.getString(did + "_" + mid + "q2", "");
        if (TextUtils.isEmpty(setting)) return null;
        for (Quality q : qualities) {
            final String idx = q.width + "x" + q.height + (q.original ? "s" : "");
            if (TextUtils.equals(setting, idx)) return q;
        }
        return null;
    }

    public static void saveQuality(Quality q, MessageObject messageObject) {
        if (messageObject == null) return;
        saveQuality(q, messageObject.getDialogId(), messageObject.getId());
    }

    public static void saveQuality(Quality q, long did, int mid) {
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("media_saved_pos", Activity.MODE_PRIVATE);
        final SharedPreferences.Editor editor = preferences.edit();
        if (q == null) {
            editor.remove(did + "_" + mid + "q2");
        } else {
            editor.putString(did + "_" + mid + "q2", q.width + "x" + q.height + (q.original ? "s" : ""));
        }
        editor.apply();
    }

    public static void saveLooping(boolean looping, MessageObject messageObject) {
        if (messageObject == null) return;
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("media_saved_pos", Activity.MODE_PRIVATE);
        final String key = messageObject.getDialogId() + "_" + messageObject.getId() + "loop";
        preferences.edit().putBoolean(key, looping).apply();
    }

    public static Boolean getLooping(MessageObject messageObject) {
        if (messageObject == null) return null;
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("media_saved_pos", Activity.MODE_PRIVATE);
        final String key = messageObject.getDialogId() + "_" + messageObject.getId() + "loop";
        if (!preferences.contains(key)) return null;
        return preferences.getBoolean(key, false);
    }

    public static final int QUALITY_AUTO = -1; // HLS
    private boolean autoIsOriginal = false;
    private int selectedQualityIndex = QUALITY_AUTO;
    private boolean currentStreamIsHls;

    public Quality getQuality(int index) {
        if (videoQualities == null) return getHighestQuality(false);
        if (index < 0 || index >= videoQualities.size()) return getHighestQuality(false);
        return videoQualities.get(index);
    }

    public Quality getOriginalQuality() {
        for (int i = 0; i < getQualitiesCount(); ++i) {
            final Quality q = getQuality(i);
            if (q.original) return q;
        }
        return null;
    }

    public Quality getHighestQuality(Boolean original) {
        Quality max = null;
        for (int i = 0; i < getQualitiesCount(); ++i) {
            final Quality q = getQuality(i);
            if (original != null && q.original != original) continue;
            if (max == null || max.width * max.height < q.width * q.height) {
                max = q;
            }
        }
        return max;
    }

    public int getHighestQualityIndex(Boolean original) {
        int maxIndex = -1;
        Quality max = null;
        for (int i = 0; i < getQualitiesCount(); ++i) {
            final Quality q = getQuality(i);
            if (original != null && q.original != original) continue;
            if (max == null || max.width * max.height < q.width * q.height) {
                max = q;
                maxIndex = i;
            }
        }
        return maxIndex;
    }

    public Quality getLowestQuality() {
        Quality min = null;
        for (int i = 0; i < getQualitiesCount(); ++i) {
            final Quality q = getQuality(i);
            if (min == null || min.width * min.height > q.width * q.height) {
                min = q;
            }
        }
        return min;
    }

    public int getQualitiesCount() {
        if (videoQualities == null) return 0;
        return videoQualities.size();
    }

    public File getFile() {
        if (videoQualities != null) {
            for (Quality q : videoQualities) {
                for (VideoUri v : q.uris) {
                    if (v.isCached())
                        return new File(v.uri.getPath());
                }
            }
        }
        if (videoUri != null) {
            if ("file".equalsIgnoreCase(videoUri.getScheme()))
                return new File(videoUri.getPath());
        }
        return null;
    }

    public File getLowestFile() {
        if (videoQualities != null) {
            for (int i = videoQualities.size() - 1; i >= 0; --i) {
                Quality q = videoQualities.get(i);
                for (VideoUri v : q.uris) {
                    if (!v.isCached())
                        v.updateCached(true);
                    if (v.isCached())
                        return new File(v.uri.getPath());
                }
            }
        }
        if (videoUri != null) {
            if ("file".equalsIgnoreCase(videoUri.getScheme()))
                return new File(videoUri.getPath());

        }
        return null;
    }

    public int getSelectedQuality() {
        return selectedQualityIndex;
    }

    public TLRPC.Document getCurrentDocument() {
        if (player == null) return null;
        if (!currentStreamIsHls && currentQualityUri != null && currentQualityUri.document != null) {
            return currentQualityUri.document;
        }
        final Format format = player.getVideoFormat();
        long documentId = format == null ? 0 : format.documentId;
        if (documentId == 0 && currentStreamIsHls) {
            documentId = hlsDownstreamDocumentId;
        }
        if (documentId == 0)
            return null;
        if (videoQualities != null) {
            for (Quality q : videoQualities) {
                for (VideoUri u : q.uris) {
                    if (u.docId == documentId)
                        return u.document;
                }
            }
        }
        return null;
    }

    private long hlsDownstreamDocumentId;

    @Override
    public void onDownstreamFormatChanged(@NonNull EventTime eventTime, @NonNull MediaLoadData mediaLoadData) {
        if (released) return;
        if (mediaLoadData.trackType != C.TRACK_TYPE_DEFAULT && mediaLoadData.trackType != C.TRACK_TYPE_VIDEO) return;
        final Format trackFormat = mediaLoadData.trackFormat;
        if (trackFormat == null || trackFormat.documentId == 0 || trackFormat.documentId == hlsDownstreamDocumentId) return;
        hlsDownstreamDocumentId = trackFormat.documentId;
        if (onQualityChangeListener != null) {
            AndroidUtilities.runOnUIThread(onQualityChangeListener);
        }
    }

    public int getCurrentQualityIndex() {
        if (selectedQualityIndex == QUALITY_AUTO) {
            try {
                if (autoIsOriginal) {
                    for (int j = 0; j < getQualitiesCount(); ++j) {
                        final Quality q = getQuality(j);
                        if (q.original) {
                            return j;
                        }
                    }
                }

                if (player == null) return -1;
                final TLRPC.Document document = currentStreamIsHls ? getCurrentDocument() : null;
                if (document != null) {
                    for (int j = 0; j < getQualitiesCount(); ++j) {
                        final Quality q = getQuality(j);
                        for (VideoUri u : q.uris) {
                            if (u.docId == document.id) {
                                return j;
                            }
                        }
                    }
                }
                final Format format = player.getVideoFormat();
                if (format == null) return -1;
                for (int j = 0; j < getQualitiesCount(); ++j) {
                    final Quality q = getQuality(j);
                    if (!q.original && format.width == q.width && format.height == q.height && format.bitrate == (int) Math.floor(q.uris.get(0).bitrate * 8)) {
                        return j;
                    }
                }

//                final MappingTrackSelector.MappedTrackInfo mapTrackInfo = trackSelector.getCurrentMappedTrackInfo();
//                for (int renderIndex = 0; renderIndex < mapTrackInfo.getRendererCount(); ++renderIndex) {
//                    final TrackGroupArray trackGroups = mapTrackInfo.getTrackGroups(renderIndex);
//                    for (int groupIndex = 0; groupIndex < trackGroups.length; ++groupIndex) {
//                        final TrackGroup trackGroup = trackGroups.get(groupIndex);
//                        for (int trackIndex = 0; trackIndex < trackGroup.length; ++trackIndex) {
//                            final Format format = trackGroup.getFormat(trackIndex);
//                            int formatIndex;
//                            try {
//                                formatIndex = Integer.parseInt(format.id);
//                            } catch (Exception e) {
//                                formatIndex = -1;
//                            }
//                            if (formatIndex >= 0) {
//                                int formatOrder = 0;
//                                for (int j = 0; j < getQualitiesCount(); ++j) {
//                                    final Quality q = getQuality(j);
//                                    for (int i = 0; i < q.uris.size(); ++i){
//                                        if (q.uris.get(i).m3u8uri != null) {
//                                            if (formatOrder == formatIndex) {
//                                                return j;
//                                            }
//                                            formatOrder++;
//                                        }
//                                    }
//                                }
//                            }
//                            for (int j = 0; j < getQualitiesCount(); ++j) {
//                                final Quality q = getQuality(j);
//                                if (format.width == q.width && format.height == q.height) {
//                                    return j;
//                                }
//                            }
//                        }
//                    }
//                }
            } catch (Exception e) {
                FileLog.e(e);
                return -1;
            }
        }
        return selectedQualityIndex;
    }

    private TrackSelectionOverride getQualityTrackSelection(VideoUri videoUri) {
        try {
            int qualityOrder = manifestUris.indexOf(videoUri);
            final MappingTrackSelector.MappedTrackInfo mapTrackInfo = trackSelector.getCurrentMappedTrackInfo();
            for (int renderIndex = 0; renderIndex < mapTrackInfo.getRendererCount(); ++renderIndex) {
                final TrackGroupArray trackGroups = mapTrackInfo.getTrackGroups(renderIndex);
                for (int groupIndex = 0; groupIndex < trackGroups.length; ++groupIndex) {
                    final TrackGroup trackGroup = trackGroups.get(groupIndex);
                    for (int trackIndex = 0; trackIndex < trackGroup.length; ++trackIndex) {
                        final Format format = trackGroup.getFormat(trackIndex);

                        int formatIndex;
                        try {
                            formatIndex = Integer.parseInt(format.id);
                        } catch (Exception e) {
                            formatIndex = -1;
                        }
                        if (formatIndex >= 0) {
                            if (qualityOrder == formatIndex) {
                                return new TrackSelectionOverride(trackGroup, trackIndex);
                            }
                        }
                        if (format.width == videoUri.width && format.height == videoUri.height) {
                            return new TrackSelectionOverride(trackGroup, trackIndex);
                        }
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    @Override
    public void onTrackSelectionParametersChanged(TrackSelectionParameters parameters) {
        Player.Listener.super.onTrackSelectionParametersChanged(parameters);
        if (onQualityChangeListener != null) {
            AndroidUtilities.runOnUIThread(onQualityChangeListener);
        }
    }

    private long fallbackDuration = C.TIME_UNSET;
    private long fallbackPosition = C.TIME_UNSET;
    private long seekGeneration;

    private void beginSource() {
        sourceGeneration++;
        if (shownFrameClock != null) shownFrameClock.reset();
        fallbackPosition = C.TIME_UNSET;
        fallbackDuration = C.TIME_UNSET;
    }

    private void seekPlayer(long positionMs) {
        seekGeneration++;
        if (shownFrameClock != null) shownFrameClock.reset();
        if (fallbackPosition != C.TIME_UNSET) fallbackPosition = Math.max(0, positionMs);
        player.seekTo(positionMs);
    }

    public void setSelectedQuality(int index) {
        if (player == null) return;
        if (index != selectedQualityIndex) {
            selectedQualityIndex = index;
            Quality q = null;
            if (videoQualities != null && index >= 0 && index < videoQualities.size())  q = videoQualities.get(index);
            final MediaController.ViewerAudioRoute route = viewerAudioRoute;
            final int generation = sourceGeneration;
            setSelectedQuality(false, q);
            if (generation == sourceGeneration) startViewerAudio(route);
        }
    }

    private void setSelectedQuality(boolean start, Quality quality) {
        clearCallAudio();
        if (released || player == null) return;
        final int generation = sourceGeneration;

        final boolean lastPlaying = player.isPlaying();
        final long focusCommandAtSelection = videoFocusCommand;
        final long seekAtSelection = seekGeneration;
        final long lastPosition = player.getCurrentPosition();
        if (!start) {
            fallbackPosition = lastPosition;
            fallbackDuration = player.getDuration();
        }

        boolean reset = false;

        videoQualityToSelect = quality;
        if (quality == null) { // AUTO
            final Uri hlsManifest = makeManifest(videoQualities);
            final Quality original = getOriginalQuality();
            if (original != null && original.uris.size() == 1 && original.uris.get(0).isCached()) {
                currentStreamIsHls = false;
                autoIsOriginal = true;
                quality = original;
                videoQualityToSelect = quality;
                player.setMediaSource(mediaSourceFromUri(quality.getDownloadUri(), "other"), false);
                reset = true;
            } else if (hlsManifest != null) {
                autoIsOriginal = false;
                trackSelector.setParameters(trackSelector.getParameters().buildUpon().clearOverrides().build());
                if (!currentStreamIsHls) {
                    currentStreamIsHls = true;
                    currentQualityUri = null;
                    hlsDownstreamDocumentId = 0;
                    player.setMediaSource(mediaSourceFromUri(hlsManifest, 0, "hls"), false);
                    reset = true;
                }
            } else {
                quality = getHighestQuality(true);
                if (quality == null) quality = getHighestQuality(false);
                if (quality == null || quality.uris.isEmpty()) return;
                currentStreamIsHls = false;
                videoQualityToSelect = quality;
                autoIsOriginal = quality.original;
                player.setMediaSource(mediaSourceFromUri(quality.getDownloadUri(), "other"), false);
                reset = true;
            }
        } else {
            autoIsOriginal = false;
            if (quality.uris.isEmpty()) return;
            Uri hlsManifest = null;
            if (quality.uris.size() > 1) {
                hlsManifest = makeManifest(videoQualities);
            }
            if (hlsManifest == null || quality.uris.size() == 1 || trackSelector.getCurrentMappedTrackInfo() == null) {
                currentStreamIsHls = false;
                player.setMediaSource(mediaSourceFromUri(quality.getDownloadUri(), "other"), false);
                reset = true;
            } else {
                if (!currentStreamIsHls) {
                    currentStreamIsHls = true;
                    currentQualityUri = null;
                    hlsDownstreamDocumentId = 0;
                    player.setMediaSource(mediaSourceFromUri(hlsManifest, 0, "hls"), false);
                    reset = true;
                }
                TrackSelectionParameters.Builder selector = trackSelector.getParameters().buildUpon().clearOverrides();
                for (VideoUri uri : quality.uris) {
                    TrackSelectionOverride override = getQualityTrackSelection(uri);
                    if (override == null) continue;
                    selector.addOverride(override);
                }
                trackSelector.setParameters(selector.build());
            }
        }

        if (reset && !released && generation == sourceGeneration) {
            player.prepare();
            if (released || generation != sourceGeneration) return;
            if (!start) {
                if (seekGeneration == seekAtSelection) player.seekTo(lastPosition);
                if (released || generation != sourceGeneration) return;
                if (lastPlaying) {
                    if (videoAudioFocus == null) player.play();
                    else if (focusCommandAtSelection == videoFocusCommand && canAutoStartTransientPlayback()) play();
                }
            }
            if (onQualityChangeListener != null) {
                AndroidUtilities.runOnUIThread(onQualityChangeListener);
            }
            if (!released && generation == sourceGeneration) activePlayers.add(playerId);
        }
    }

    public Quality getCurrentQuality() {
        final int index = getCurrentQualityIndex();
        if (index < 0 || index >= getQualitiesCount()) return null;
        return getQuality(index);
    }

    private Runnable onQualityChangeListener;
    public void setOnQualityChangeListener(Runnable listener) {
        if (onQualityChangeListener != null) AndroidUtilities.cancelRunOnUIThread(onQualityChangeListener);
        onQualityChangeListener = listener == null || released ? null : () -> {
            if (!released) listener.run();
        };
    }

    public static ArrayList<Quality> getQualities(int currentAccount, TLRPC.Document original, ArrayList<TLRPC.Document> alt_documents, int reference, boolean forThumb) {
        return getQualities(currentAccount, original, alt_documents, reference, forThumb, true);
    }
    public static ArrayList<Quality> getQualities(int currentAccount, TLRPC.Document original, ArrayList<TLRPC.Document> alt_documents, int reference, boolean forThumb, boolean useFileDatabaseQueue) {
        ArrayList<TLRPC.Document> documents = new ArrayList<>();
        if (original != null) {
            documents.add(original);
        }
        if (!MessagesController.getInstance(currentAccount).config.videoIgnoreAltDocuments.get() && alt_documents != null) {
            documents.addAll(alt_documents);
        }

        final LongSparseArray<TLRPC.Document> manifests = new LongSparseArray<>();
        for (int i = 0; i < documents.size(); ++i) {
            final TLRPC.Document document = documents.get(i);
            if ("application/x-mpegurl".equalsIgnoreCase(document.mime_type)) {
                if (document.file_name_fixed == null || !document.file_name_fixed.startsWith("mtproto")) continue;
                try {
                    long videoDocumentId = Long.parseLong(document.file_name_fixed.substring(7));
                    manifests.put(videoDocumentId, document);
                    documents.remove(i);
                    i--;
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }

        ArrayList<VideoUri> result = new ArrayList<>();
        for (int i = 0; i < documents.size(); ++i) {
            try {
                final TLRPC.Document document = documents.get(i);
                if (
                    "application/x-mpegurl".equalsIgnoreCase(document.mime_type) ||
                    "application/x-tgstoryboard".equalsIgnoreCase(document.mime_type) ||
                    "application/x-tgstoryboardmap".equalsIgnoreCase(document.mime_type)
                ) {
                    continue;
                }
                VideoUri q = VideoUri.of(currentAccount, document, manifests.get(document.id), reference, useFileDatabaseQueue, false);
                if (q.width <= 0 || q.height <= 0) {
                    continue;
                }
                if (document == original) {
                    q.original = true;
                }
                result.add(q);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        ArrayList<VideoUri> filtered = new ArrayList<>();
        for (int i = 0; i < result.size(); ++i) {
            final VideoUri q = result.get(i);
            if (q.codec != null) {
                if (forThumb) {
                    if (!("avc".equals(q.codec) || "h264".equals(q.codec) || "vp9".equals(q.codec) || "vp8".equals(q.codec) || ("av1".equals(q.codec) || "av01".equals(q.codec)) && supportsHardwareDecoder(q.codec))) {
                        continue;
                    }
                } else {
                    if (("av1".equals(q.codec) || "av01".equals(q.codec) || "hevc".equals(q.codec) || "h265".equals(q.codec) || "vp9".equals(q.codec)) && !supportsHardwareDecoder(q.codec)) {
                        continue;
                    }
                }
            }
            filtered.add(q);
        }

        ArrayList<VideoUri> qualities = new ArrayList<>();
        if (filtered.isEmpty())
            qualities.addAll(result);
        else
            qualities.addAll(filtered);

        for (int i = 0; i < qualities.size(); ++i) {
            qualities.get(i).updateCached(useFileDatabaseQueue);
        }

        return Quality.group(qualities);
    }

    public static ArrayList<Quality> getQualities(int currentAccount, TLRPC.MessageMedia media, boolean useFileDatabaseQueue) {
        if (!(media instanceof TLRPC.TL_messageMediaDocument))
            return new ArrayList<>();
        return getQualities(currentAccount, media.document, media.alt_documents, 0, false, useFileDatabaseQueue);
    }

    public static boolean hasQualities(int currentAccount, TLRPC.MessageMedia media) {
        if (!(media instanceof TLRPC.TL_messageMediaDocument))
            return false;
        ArrayList<Quality> qualities = getQualities(currentAccount, media.document, media.alt_documents, 0, false);
        return qualities != null && qualities.size() > 1;
    }

    public static TLRPC.Document getDocumentForThumb(int currentAccount, TLRPC.MessageMedia media) {
        if (!(media instanceof TLRPC.TL_messageMediaDocument))
            return null;
        final VideoUri videoUri = getQualityForThumb(getQualities(currentAccount, media.document, media.alt_documents, 0, true));
        return videoUri == null ? null : videoUri.document;
    }

    public static VideoUri getQualityForThumb(ArrayList<Quality> qualities) {
        for (final Quality q : qualities) {
            for (final VideoUri v : q.uris) {
                if (v.isCached())
                    return v;
            }
        }

        final int MAX_SIZE = 900;
        VideoUri uri = null;
        for (final Quality q : qualities) {
            for (final VideoUri v : q.uris) {
                if (!v.original && (uri == null || uri.width * uri.height > v.width * v.height || v.bitrate < uri.bitrate) && v.width <= MAX_SIZE && v.height <= MAX_SIZE) {
                    uri = v;
                }
            }
        }
        if (uri == null) {
            for (final Quality q : qualities) {
                for (final VideoUri v : q.uris) {
                    if ((uri == null || uri.width * uri.height > v.width * v.height || v.bitrate < uri.bitrate)) {
                        uri = v;
                    }
                }
            }
        }
        return uri;
    }

    public static VideoUri getCachedQuality(ArrayList<Quality> qualities) {
        if (qualities == null) return null;
        for (final Quality q : qualities)
        for (final VideoUri v : q.uris)
            if (v.isCached())
                return v;
        return null;
    }

    public static VideoUri getQualityForPlayer(ArrayList<Quality> qualities) {
        for (final Quality q : qualities) {
            for (final VideoUri v : q.uris) {
                if (v.original && v.isCached())
                    return v;
            }
        }

        VideoUri uri = null;
        if (uri == null) {
            for (final Quality q : qualities) {
                for (final VideoUri v : q.uris) {
                    if (!v.original && VideoPlayer.supportsHardwareDecoder(v.codec) && (uri == null || v.width * v.height > uri.width * uri.height || v.width * v.height == uri.width * uri.height && v.bitrate < uri.bitrate)) {
                        uri = v;
                    }
                }
            }
        }
        if (uri == null) {
            for (final Quality q : qualities) {
                for (final VideoUri v : q.uris) {
                    if (uri == null || uri.width * uri.height > v.width * v.height || v.bitrate < uri.bitrate) {
                        uri = v;
                    }
                }
            }
        }
        return uri;
    }

    public static String toMime(String codec) {
        if (codec == null) return null;
        switch (codec) {
            case "h264":
            case "avc": return "video/avc";
            case "vp8": return "video/x-vnd.on2.vp8";
            case "vp9": return "video/x-vnd.on2.vp9";
            case "h265":
            case "hevc": return "video/hevc";
            case "av1": case "av01": return "video/av01";
            default: return "video/" + codec;
        }
    }

    private static HashMap<String, Boolean> cachedSupportedCodec;
    public static boolean supportsHardwareDecoder(String codec) {
        try {
            final String mime = toMime(codec);
            if (mime == null) return false;
            if (cachedSupportedCodec == null) cachedSupportedCodec = new HashMap<>();
            Boolean cached = cachedSupportedCodec.get(mime);
            if (cached != null) return cached;
            if (MessagesController.getGlobalMainSettings().getBoolean("unsupport_" + mime, false)) {
                return false;
            }
            final int count = MediaCodecList.getCodecCount();
            for (int i = 0; i < count; i++) {
                final MediaCodecInfo info = MediaCodecList.getCodecInfoAt(i);
                if (info.isEncoder()) continue;
                if (!MediaCodecUtil.isHardwareAccelerated(info, mime)) continue;
                final String[] supportedTypes = info.getSupportedTypes();
                for (int j = 0; j < supportedTypes.length; ++j) {
                    if (supportedTypes[j].equalsIgnoreCase(mime)) {
                        cachedSupportedCodec.put(mime, true);
                        return true;
                    }
                }
            }
            cachedSupportedCodec.put(mime, false);
            return false;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    public Uri makeManifest(ArrayList<Quality> qualities) {
        final StringBuilder sb = new StringBuilder();
        sb.append("#EXTM3U\n");
        sb.append("#EXT-X-VERSION:6\n");
        sb.append("#EXT-X-INDEPENDENT-SEGMENTS\n\n");
        manifestUris = new ArrayList<>();
        boolean hasManifests = false;
        ArrayList<String> streams = new ArrayList<>();
        for (Quality q : qualities) {
            for (VideoUri v : q.uris) {
                mediaDataSourceFactory.putDocumentUri(v.docId, v.uri);
                mediaDataSourceFactory.putDocumentUri(v.manifestDocId, v.m3u8uri);
                if (v.m3u8uri != null) {
                    manifestUris.add(v);
                    final StringBuilder stream = new StringBuilder();
                    stream.append("#EXT-X-STREAM-INF:BANDWIDTH=").append((int) Math.floor(v.bitrate * 8)).append(",RESOLUTION=").append(v.width).append("x").append(v.height);
                    final String mime = toMime(v.codec);
                    if (mime != null) {
                        stream.append(",MIME=\"").append(mime).append("\"");
                    }
                    if (v.isCached() && v.isManifestCached()) {
                        stream.append(",CACHED=\"true\"");
                    }
                    stream.append(",DOCID=\"").append(v.docId).append("\"");
                    stream.append(",ACCOUNT=\"").append(v.currentAccount).append("\"");
                    stream.append("\n");
                    if (v.isManifestCached()) {
                        stream.append(v.m3u8uri).append("\n\n");
                    } else {
                        stream.append("mtproto:").append(v.manifestDocId).append("\n\n");
                    }
                    hasManifests = true;
                    streams.add(stream.toString());
                }
            }
        }
        if (!hasManifests) return null;
        Collections.reverse(streams);
        sb.append(TextUtils.join("", streams));
        final String base64 = Base64.encodeToString(sb.toString().getBytes(), Base64.NO_WRAP);
        return Uri.parse("data:application/x-mpegurl;base64," + base64);
    }

    public static class Quality {

        public boolean original;
        public int width, height;
        public final ArrayList<VideoUri> uris = new ArrayList<>();

        public Quality(VideoUri uri) {
            original = uri.original;
            width = uri.width;
            height = uri.height;
            uris.add(uri);
        }

        public static ArrayList<Quality> group(ArrayList<VideoUri> uris) {
            final ArrayList<Quality> qualities = new ArrayList<>();

            for (VideoUri uri : uris) {
                if (uri.original) {
                    qualities.add(new Quality(uri));
                    continue;
                }

                Quality q = null;
                for (Quality _q : qualities) {
                    if (!_q.original && _q.width == uri.width && _q.height == uri.height) {
                        q = _q;
                        break;
                    }
                }

                if (q != null && !SharedConfig.debugVideoQualities) {
                    q.uris.add(uri);
                } else {
                    qualities.add(new Quality(uri));
                }
            }

//            if (BuildVars.LOGS_ENABLED) {
//                for (Quality q : qualities) {
//                    FileLog.d("debug_loading_player: Quality "+q.p()+"p (" + q.width + "x" + q.height + ")" + (q.original ? " (source)" : "") + ":");
//                    for (VideoUri uri : q.uris) {
//                        FileLog.d("debug_loading_player: - video " + uri.width + "x" + uri.height + ", codec=" + uri.codec + ", bitrate=" + (int) (uri.bitrate*8) + ", doc#" + uri.docId + (uri.isCached() ? " (cached)" : "") + ", manifest#" + uri.manifestDocId + (uri.isManifestCached() ? " (cached)" : ""));
//                    }
//                }
//                FileLog.d("debug_loading_player: ");
//            }

            return qualities;
        }

        public static ArrayList<Quality> filterByCodec(ArrayList<Quality> qualities) {
            if (qualities == null) return null;
            for (int i = 0; i < qualities.size(); ++i) {
                Quality q = qualities.get(i);
                for (int j = 0; j < q.uris.size(); ++j) {
                    VideoUri u = q.uris.get(j);
                    if (!TextUtils.isEmpty(u.codec) && !supportsHardwareDecoder(u.codec)) {
                        q.uris.remove(j);
                        j--;
                    }
                }
                if (q.uris.isEmpty()) {
                    qualities.remove(i);
                    i--;
                }
            }
            return qualities;
        }

        @NonNull
        @Override
        public String toString() {
            if (SharedConfig.debugVideoQualities) {
                return width + "x" + height +
                    (original ? " (" + getString(R.string.QualitySource) + ")" : "") + "\n" +
                    AndroidUtilities.formatFileSize((long) uris.get(0).bitrate).replace(" ", "") + "/s" +
                    (uris.get(0).codec != null ? ", " + uris.get(0).codec : "");
            } else {
                return p() + "p" + (original ? " (" + getString(R.string.QualitySource) + ")" : "");
            }
        }

        public int p() {
            int p = Math.min(width, height);
            if      (Math.abs(p - 2160) < 55) p = 2160;
            else if (Math.abs(p - 1440) < 55) p = 1440;
            else if (Math.abs(p - 1080) < 55) p = 1080;
            else if (Math.abs(p - 720) <  55) p = 720;
            else if (Math.abs(p - 480) <  55) p = 480;
            else if (Math.abs(p - 360) <  55) p = 360;
            else if (Math.abs(p - 240) <  55) p = 240;
            else if (Math.abs(p - 144) <  55) p = 144;
            return p;
        }

        public TLRPC.Document getDownloadDocument() {
            if (uris.isEmpty()) return null;
            for (VideoUri uri : uris) {
                if (uri.isCached())
                    return uri.document;
            }
            long min_size = Long.MAX_VALUE;
            VideoUri selected_uri = null;
            for (int i = 0; i < uris.size(); ++i) {
                VideoUri uri = uris.get(i);
                if (uri.size < min_size && supportsHardwareDecoder(uri.codec)) {
                    min_size = uri.size;
                    selected_uri = uri;
                }
            }
            if (selected_uri != null) {
                return selected_uri.document;
            }
            return uris.get(0).document;
        }

        public VideoUri getDownloadUri() {
            if (uris.isEmpty()) return null;
            for (VideoUri uri : uris) {
                if (uri.isCached())
                    return uri;
            }
            long min_size = Long.MAX_VALUE;
            VideoUri selected_uri = null;
            for (int i = 0; i < uris.size(); ++i) {
                VideoUri uri = uris.get(i);
                if (uri.size < min_size && supportsHardwareDecoder(uri.codec)) {
                    min_size = uri.size;
                    selected_uri = uri;
                }
            }
            if (selected_uri != null) {
                return selected_uri;
            }
            return uris.get(0);
        }
    }

    public static class VideoUri {

        public int currentAccount;
        public boolean original;
        public long docId;
        public Uri uri;
        public long manifestDocId;
        public Uri m3u8uri;
        public long fileVideoOffset;

        public TLRPC.Document document;
        public TLRPC.Document manifestDocument;

        public boolean isCached() {
            return uri != null && "file".equalsIgnoreCase(uri.getScheme());
        }

        public boolean isManifestCached() {
            return m3u8uri != null && "file".equalsIgnoreCase(m3u8uri.getScheme());
        }

        public void updateCached(boolean useFileDatabaseQueue) {
            if (!isCached() && document != null) {
                File file = FileLoader.getInstance(currentAccount).getPathToAttach(document, null, false, useFileDatabaseQueue);
                if (FilePathDatabase.fileExists(file)) {
                    this.uri = Uri.fromFile(file);
                } else {
                    file = FileLoader.getInstance(currentAccount).getPathToAttach(document, null, true, useFileDatabaseQueue);
                    if (FilePathDatabase.fileExists(file)) {
                        this.uri = Uri.fromFile(file);
                    }
                }
            }
            if (!isManifestCached() && manifestDocument != null) {
                File file = FileLoader.getInstance(currentAccount).getPathToAttach(manifestDocument, null, false, useFileDatabaseQueue);
                if (FilePathDatabase.fileExists(file)) {
                    this.m3u8uri = Uri.fromFile(file);
                } else {
                    file = FileLoader.getInstance(currentAccount).getPathToAttach(manifestDocument, null, true, useFileDatabaseQueue);
                    if (FilePathDatabase.fileExists(file)) {
                        this.m3u8uri = Uri.fromFile(file);
                    }
                }
            }
        }

        public int width, height;
        public double duration;
        public long size;
        public double bitrate;

        public String codec;
        public MediaItem mediaItem;

        public static Uri getUri(int currentAccount, TLRPC.Document document, int reference) throws UnsupportedEncodingException {
            final String params =
                "?account=" + currentAccount +
                "&id=" + document.id +
                "&hash=" + document.access_hash +
                "&dc=" + document.dc_id +
                "&size=" + document.size +
                "&mime=" + URLEncoder.encode(document.mime_type, "UTF-8") +
                "&rid=" + reference +
                "&name=" + URLEncoder.encode(FileLoader.getDocumentFileName(document), "UTF-8") +
                "&reference=" + Utilities.bytesToHex(document.file_reference != null ? document.file_reference : new byte[0]);
            return Uri.parse("tg://" + MessageObject.getFileName(document) + params);
        }

        public static VideoUri of(int currentAccount, TLRPC.Document document, TLRPC.Document manifest, int reference, boolean useFileDatabaseQueue) throws UnsupportedEncodingException {
            return of(currentAccount, document, manifest, reference, useFileDatabaseQueue, true);
        }

        public static VideoUri of(int currentAccount, TLRPC.Document document, TLRPC.Document manifest, int reference, boolean useFileDatabaseQueue, boolean checkCached) throws UnsupportedEncodingException {
            final VideoUri videoUri = new VideoUri();
            TLRPC.TL_documentAttributeVideo attributeVideo = null;
            for (int i = 0; i < document.attributes.size(); ++i) {
                final TLRPC.DocumentAttribute attribute = document.attributes.get(i);
                if (attribute instanceof TLRPC.TL_documentAttributeVideo) {
                    attributeVideo = (TLRPC.TL_documentAttributeVideo) attribute;
                    break;
                }
            }
            final String codec = attributeVideo == null || attributeVideo.video_codec == null ? null : attributeVideo.video_codec.toLowerCase();

            videoUri.currentAccount = currentAccount;
            videoUri.document = document;
            videoUri.docId = document.id;
            videoUri.uri = getUri(currentAccount, document, reference);
            if (manifest != null) {
                videoUri.manifestDocument = manifest;
                videoUri.manifestDocId = manifest.id;
                videoUri.m3u8uri = getUri(currentAccount, manifest, reference);
            }

            videoUri.codec = codec;
            videoUri.size = document.size;
            if (attributeVideo != null) {
                videoUri.duration = attributeVideo.duration;
                videoUri.width = attributeVideo.w;
                videoUri.height = attributeVideo.h;

                videoUri.bitrate = videoUri.size / videoUri.duration;
            }

            if (checkCached) {
                videoUri.updateCached(useFileDatabaseQueue);
            }

            return videoUri;
        }

        public MediaItem getMediaItem() {
            if (mediaItem == null) {
                mediaItem = new MediaItem.Builder().setUri(uri).build();
            }
            return mediaItem;
        }

    }

    public boolean isPlayerPrepared() {
        return player != null;
    }

    public void releasePlayer(boolean async) {
        releasePlayerInternal(null, false);
    }

    public void releasePlayerForRetiringBanner(TextureView retiringTexture) {
        if (released) {
            return;
        }
        if (retiringTexture != textureView
                || surface != null || surfaceView != null) {
            releasePlayer(true);
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()
                || player != null && player.getApplicationLooper() != Looper.myLooper()
                || audioPlayer != null && audioPlayer.getApplicationLooper() != Looper.myLooper()) {
            throw new IllegalStateException("Retiring banner release requires the main application looper");
        }
        releasePlayerInternal(retiringTexture, true);
    }

    private void releasePlayerInternal(TextureView retiringTexture, boolean retireAsync) {
        if (released) {
            return;
        }
        clearCallAudio();
        released = true;
        concurrentPlaybackPeer = null;
        setOnQualityChangeListener(null);
        observePlaybackCalls(false);
        if (customAudioFocusDelegate != null) {
            CustomAudioFocusDelegate owner = customAudioFocusDelegate;
            customAudioFocusDelegate = null;
            customAudioFocusGranted = customAudioFocusWanted = false;
            try {
                if (player != null) player.setVolume(0f);
            } catch (Exception error) {
                FileLog.e(error);
            } finally {
                try {
                    owner.onReleased(this);
                } catch (Exception error) {
                    FileLog.e(error);
                }
            }
        }
        if (videoAudioFocus != null) {
            final VideoPlaybackFocus focus = videoAudioFocus;
            videoAudioFocus = null;
            try {
                if (player != null) player.setPlayWhenReady(false);
            } catch (Exception error) {
                FileLog.e(error);
            } finally {
                focus.detach(videoFocusClient, false);
            }
        }
        if (playerStreamScope != null) playerStreamScope.close();
        activePlayers.remove(playerId);
        audioUpdateHandler.removeCallbacksAndMessages(null);
        audioVisualizerDelegate = null;
        audioPcmListener = null;
        shownFrameClock = null;
        videoEffects = null;
        delegate = null;
        seekFinishedListeners.clear();
        if (player != null) {
            try {
                if (!retireAsync || !RetiringPlayerRelease.release(player, retiringTexture)) {
                    player.release();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            player = null;
        }
        if (audioPlayer != null) {
            try {
                if (!retireAsync || !RetiringPlayerRelease.release(audioPlayer, null)) {
                    audioPlayer.release();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            audioPlayer = null;
        }
        textureView = null;
        surfaceView = null;
        surface = null;
        if (shouldPauseOther) {
            NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.playerDidStartPlaying);
        }
        playerCounter = Math.max(0, playerCounter - 1);
    }

    @Override
    public void onSeekStarted(EventTime eventTime) {
        if (released) {
            return;
        }
        VideoPlayerDelegate currentDelegate = delegate;
        if (currentDelegate != null) {
            currentDelegate.onSeekStarted(eventTime);
        }
    }

    private final ArrayList<Runnable> seekFinishedListeners = new ArrayList<>();

    @Override
    public void onPositionDiscontinuity(
            EventTime eventTime,
            Player.PositionInfo oldPosition,
            Player.PositionInfo newPosition,
            int reason) {
        if (released) {
            return;
        }
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            VideoPlayerDelegate currentDelegate = delegate;
            if (currentDelegate != null) {
                currentDelegate.onSeekFinished(eventTime);
            }
            for (Runnable r : seekFinishedListeners) {
                r.run();
            }
            seekFinishedListeners.clear();
        }
    }

    @Override
    public void onRenderedFirstFrame(EventTime eventTime, Object output, long renderTimeMs) {
        if (released) {
            return;
        }
        fallbackPosition = C.TIME_UNSET;
        fallbackDuration = C.TIME_UNSET;
        VideoPlayerDelegate currentDelegate = delegate;
        if (!released && currentDelegate != null) {
            currentDelegate.onRenderedFirstFrame(eventTime);
        }
    }

    public void setTextureView(TextureView texture) {
        if (released || textureView == texture) {
            return;
        }
        textureView = texture;
        if (player == null) {
            return;
        }
        player.setVideoTextureView(textureView);
    }

    public void setSurfaceView(SurfaceView surfaceView) {
        if (released || this.surfaceView == surfaceView) {
            return;
        }
        this.surfaceView = surfaceView;
        if (player == null) {
            return;
        }
        player.setVideoSurfaceView(surfaceView);
    }

    void clearSurfaceIfCurrent(Surface expected) {
        if (expected == null || surface != expected) return;
        surface = null;
        if (!released && player != null) player.clearVideoSurface(expected);
    }

    public void setSurface(Surface s) {
        if (released || surface == s) {
            return;
        }
        surface = s;
        if (player == null) {
            return;
        }
        player.setVideoSurface(surface);
    }

    public boolean getPlayWhenReady() {
        return player.getPlayWhenReady();
    }

    public int getPlaybackState() {
        return player.getPlaybackState();
    }

    public Uri getCurrentUri() {
        return currentUri;
    }

    public boolean rebufferPausedCustomPlayback() {
        if (released || player == null || customRenderersFactory == null
                || mixedAudio || player.getPlayWhenReady()) {
            return false;
        }
        player.stop();
        player.prepare();
        return true;
    }

    public final void playByUser() {
        videoPausedByUser = false;
        if (videoAudioFocus != null) videoAudioFocus.retryAudio();
        play();
    }

    public void play() {
        final long command = beginVideoFocusCommand();
        if (!allowPlaybackStart() || command != videoFocusCommand) return;
        mixedPlayWhenReady = true;
        if (mixedAudio) {
            if (!audioPlayerReady || !videoPlayerReady) {
                if (player != null) {
                    player.setPlayWhenReady(false);
                }
                if (audioPlayer != null) {
                    audioPlayer.setPlayWhenReady(false);
                }
                return;
            }
        }
        if (player != null) {
            player.setPlayWhenReady(true);
        }
        if (audioPlayer != null) {
            audioPlayer.setPlayWhenReady(true);
        }
        updateCustomAudioFocus();
    }

    public final void pauseByUser() {
        final VideoPlaybackFocus focus = videoAudioFocus;
        if (muteDuringCalls || customAudioFocusDelegate != null || focus != null && (isLocalViewerSource() || hasFocusAudio() || focus.hasLease(videoFocusClient))) {
            videoPausedByUser = true;
            autoplay = false;
            if (focus != null) focus.pause(videoFocusClient);
        }
        pause();
        if (focus != null && focus == videoAudioFocus) focus.releasePaused(videoFocusClient);
    }

    public void pause() {
        clearCallAudio();
        boolean wasWaiting = isWaitingForLocalTracks();
        waitingForLocalTracks = false;
        beginVideoFocusCommand();
        if (videoAudioFocus != null && !applyingVideoFocus) videoAudioFocus.pause(videoFocusClient);
        mixedPlayWhenReady = false;
        if (player != null) {
            player.setPlayWhenReady(false);
        }
        if (audioPlayer != null) {
            audioPlayer.setPlayWhenReady(false);
        }
        updateCustomAudioFocus();
        if (wasWaiting) maybeReportPlayerState();

        AudioVisualizerDelegate visualizerDelegate = audioVisualizerDelegate;
        if (visualizerDelegate != null) {
            audioUpdateHandler.removeCallbacksAndMessages(null);
            visualizerDelegate.onVisualizerUpdate(false, true, null);
        }
    }

    public void setPlaybackSpeed(float speed) {
        try {
            if (player != null) {
                player.setPlaybackParameters(new PlaybackParameters(speed, speed > 1.0f ? 0.98f : 1.0f));
            }
        } catch (Exception ignore) {}
    }

    public float getPlaybackSpeed() {
        if (player == null) return 1.0f;
        final PlaybackParameters params = player.getPlaybackParameters();
        if (params == null) return 1.0f;
        return params.speed;
    }

    public void setPlayWhenReady(boolean playWhenReady) {
        if (!playWhenReady) clearCallAudio();
        final long command = beginVideoFocusCommand();
        boolean cancelledLocalStart = !playWhenReady && isWaitingForLocalTracks();
        if (cancelledLocalStart) waitingForLocalTracks = false;
        if (playWhenReady && (!allowPlaybackStart() || command != videoFocusCommand)) return;
        if (!playWhenReady && videoAudioFocus != null && !applyingVideoFocus) videoAudioFocus.pause(videoFocusClient);
        mixedPlayWhenReady = playWhenReady;
        if (playWhenReady && mixedAudio) {
            if (!audioPlayerReady || !videoPlayerReady) {
                if (player != null) {
                    player.setPlayWhenReady(false);
                }
                if (audioPlayer != null) {
                    audioPlayer.setPlayWhenReady(false);
                }
                return;
            }
        }
        autoplay = playWhenReady;
        if (player != null) {
            player.setPlayWhenReady(playWhenReady);
        }
        if (audioPlayer != null) {
            audioPlayer.setPlayWhenReady(playWhenReady);
        }
        updateCustomAudioFocus();
        if (cancelledLocalStart) maybeReportPlayerState();
    }

    public long getDuration() {
        if (fallbackDuration != C.TIME_UNSET) {
            return fallbackDuration;
        }
        return player != null ? player.getDuration() : 0;
    }

    public long getCurrentPosition() {
        if (fallbackPosition != C.TIME_UNSET) {
            return fallbackPosition;
        }
        return player != null ? player.getCurrentPosition() : 0;
    }

    public boolean isMuted() {
        return player != null && player.getVolume() == 0.0f;
    }

    public void setMute(boolean value) {
        if (muteDuringCalls) {
            beginVideoFocusCommand();
            viewerMuted = value;
            if (value) clearCallAudio();
            applyViewerVolume(!videoPausedByUser && isFocusPlaybackRequested());
            return;
        }
        if (customAudioFocusDelegate != null) {
            setVolume(value ? 0f : 1f);
            return;
        }
        final long command = beginVideoFocusCommand();
        if (videoAudioFocus != null) {
            videoFocusVolume = value ? 0f : 1f;
            if (silenceDeniedAudio()) return;
            if (!value && isFocusPlaybackRequested() && !allowVideoFocusStart()) return;
        }
        if (command != videoFocusCommand) return;
        if (player != null) {
            player.setVolume(value ? 0.0f : 1.0f);
        }
        if (audioPlayer != null) {
            audioPlayer.setVolume(value ? 0.0f : 1.0f);
        }
        if (value && videoAudioFocus != null) videoAudioFocus.finish(videoFocusClient);
    }

    @Override
    public void onRepeatModeChanged(int repeatMode) {

    }

    public interface SourceVolumeController {
        void setSourceVolume(float volume);
        float getSourceVolume();
    }

    public void setPlaybackEnvelope(float envelope) {
        if (!(customRenderersFactory instanceof SourceVolumeController)) return;
        customInitialVolume = Float.isNaN(envelope) ? 0f : Math.max(0f, Math.min(1f, envelope));
        updateCustomAudioFocus();
        if (customAudioFocusDelegate != null) applyCustomAudioFocusVolume();
        else if (player != null) player.setVolume(customInitialVolume);
    }

    public void setVolume(float volume) {
        final long command = beginVideoFocusCommand();
        if (muteDuringCalls) {
            videoFocusVolume = Math.max(0f, volume);
            if (videoFocusVolume == 0f) clearCallAudio();
            applyViewerVolume(!videoPausedByUser && isFocusPlaybackRequested());
            return;
        }
        if (videoAudioFocus != null) {
            videoFocusVolume = Math.max(0f, volume);
            if (silenceDeniedAudio()) return;
            if (volume > 0f && isFocusPlaybackRequested() && !allowVideoFocusStart()) return;
        }
        if (command != videoFocusCommand) return;
        if (customRenderersFactory instanceof SourceVolumeController) {
            customSourceVolume = Float.isNaN(volume) ? 0f : Math.max(0f, volume);
            updateCustomAudioFocus();
            ((SourceVolumeController) customRenderersFactory).setSourceVolume(volume);
            maybeNotifyPlayingWithAudio();
            return;
        }
        if (customRenderersFactory != null) {
            customInitialVolume = Math.max(0f, Math.min(1f, volume));
        }
        if (player != null) {
            player.setVolume(volume);
        }
        if (audioPlayer != null) {
            audioPlayer.setVolume(volume);
        }
        if (volume <= 0f && videoAudioFocus != null) videoAudioFocus.finish(videoFocusClient);
    }

    public float getVolume() {
        if (customRenderersFactory instanceof SourceVolumeController) {
            return ((SourceVolumeController) customRenderersFactory).getSourceVolume();
        }
        if (player != null) {
            return player.getVolume();
        }
        return 1.0f;
    }

    public void seekTo(long positionMs) {
        seekTo(positionMs, false);
    }

    public boolean isSeekable() {
        return player != null && player.isCurrentMediaItemSeekable();
    }

    public void seekTo(long positionMs, boolean fast) {
        if (player != null) {
            player.setSeekParameters(fast ? SeekParameters.CLOSEST_SYNC : SeekParameters.EXACT);
            seekPlayer(positionMs);
        }
    }

    public void seekTo(long positionMs, boolean fast, Runnable whenDone) {
        if (player != null) {
            if (whenDone != null) {
                seekFinishedListeners.add(whenDone);
            }
            player.setSeekParameters(fast ? SeekParameters.CLOSEST_SYNC : SeekParameters.EXACT);
            seekPlayer(positionMs);
        }
    }

    public void seekToBack(long positionMs, boolean fast, Runnable whenDone) {
        if (player != null) {
            if (whenDone != null) {
                seekFinishedListeners.add(whenDone);
            }
            player.setSeekParameters(fast ? SeekParameters.PREVIOUS_SYNC : SeekParameters.EXACT);
            seekPlayer(positionMs);
        }
    }

    public void seekToForward(long positionMs, boolean fast, Runnable whenDone) {
        if (player != null) {
            if (whenDone != null) {
                seekFinishedListeners.add(whenDone);
            }
            player.setSeekParameters(fast ? SeekParameters.NEXT_SYNC : SeekParameters.EXACT);
            seekPlayer(positionMs);
        }
    }

    public void setDelegate(VideoPlayerDelegate videoPlayerDelegate) {
        if (!released) delegate = videoPlayerDelegate;
    }

    public void setAudioVisualizerDelegate(AudioVisualizerDelegate audioVisualizerDelegate) {
        if (!released) this.audioVisualizerDelegate = audioVisualizerDelegate;
    }

    public void setAudioPcmListener(AudioPcmListener audioPcmListener) {
        if (!released) this.audioPcmListener = audioPcmListener;
    }

    public int getBufferedPercentage() {
        return isStreaming ? (player != null ? player.getBufferedPercentage() : 0) : 100;
    }

    public long getBufferedPosition() {
        return player != null ? (isStreaming ? player.getBufferedPosition() : player.getDuration()) : 0;
    }

    public boolean isStreaming() {
        return isStreaming;
    }

    public boolean isReleased() {
        return released;
    }

    public boolean isPlaying() {
        return isWaitingForLocalTracks() || mixedAudio && mixedPlayWhenReady || player != null && player.getPlayWhenReady();
    }

    public boolean isBuffering() {
        return player != null && lastReportedPlaybackState == ExoPlayer.STATE_BUFFERING;
    }


    private boolean handleAudioFocus = false;
    public void handleAudioFocus(boolean handleAudioFocus) {
        if (handleAudioFocus) clearCallAudio();
        this.handleAudioFocus = handleAudioFocus;
        if (player != null) {
            player.setAudioAttributes(player.getAudioAttributes(), handleAudioFocus);
        }
    }

    public void setStreamType(int type) {
        if (player != null) {
            player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(type == AudioManager.STREAM_VOICE_CALL ? C.USAGE_VOICE_COMMUNICATION : C.USAGE_MEDIA)
                .setContentType(type == AudioManager.STREAM_VOICE_CALL ? C.AUDIO_CONTENT_TYPE_SPEECH : C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), handleAudioFocus);
        }
        if (audioPlayer != null) {
            audioPlayer.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(type == AudioManager.STREAM_VOICE_CALL ? C.USAGE_VOICE_COMMUNICATION : C.USAGE_MEDIA)
                .setContentType(type == AudioManager.STREAM_VOICE_CALL ? C.AUDIO_CONTENT_TYPE_SPEECH : C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true);
        }
    }

    public void setLooping(boolean looping) {
        if (this.looping != looping) {
            this.looping = looping;
            if (player != null) {
                player.setRepeatMode(looping ? ExoPlayer.REPEAT_MODE_ALL : ExoPlayer.REPEAT_MODE_OFF);
            }
        }
    }

    public boolean isLooping() {
        return looping;
    }

    private void checkPlayersReady() {
        if (audioPlayerReady && videoPlayerReady && mixedPlayWhenReady) {
            play();
        }
    }

    @Override
    public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
        if (released) {
            return;
        }
        if (playbackState == Player.STATE_ENDED || !isWaitingForLocalTracks() && (!playWhenReady || playbackState == Player.STATE_IDLE)) {
            clearCallAudio();
        } else {
            tryStartCallAudio();
        }
        updateCustomAudioFocus();
        if (videoAudioFocus != null && (playbackState == Player.STATE_ENDED
                || playbackState == Player.STATE_READY && !hasFocusAudio())) {
            videoAudioFocus.finish(videoFocusClient);
        }
        maybeReportPlayerState();
        maybeNotifyPlayingWithAudio();
        if (!videoPlayerReady && playbackState == Player.STATE_READY) {
            videoPlayerReady = true;
            checkPlayersReady();
        }
        if (playbackState != Player.STATE_READY) {
            audioUpdateHandler.removeCallbacksAndMessages(null);
            AudioVisualizerDelegate visualizerDelegate = audioVisualizerDelegate;
            if (visualizerDelegate != null) {
                visualizerDelegate.onVisualizerUpdate(false, true, null);
            }
        }
    }

    @Override
    public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, @Player.DiscontinuityReason int reason) {
        if (released) {
            return;
        }
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
            repeatCount++;
        }
    }

    @Override
    public void onPlayerError(PlaybackException error) {
        clearCallAudio();
        final ExoPlayer failedPlayer = player;
        final int generation = sourceGeneration;
        AndroidUtilities.runOnUIThread(() -> {
            if (released || failedPlayer == null || player != failedPlayer || generation != sourceGeneration) {
                return;
            }
            Throwable cause = error.getCause();
            if (cause instanceof MediaCodecDecoderException) {
                if (cause.toString().contains("av1") || cause.toString().contains("av01")) {
                    FileLog.e(error);
                    FileLog.e("av1 codec failed, we think this codec is not supported");
                    MessagesController.getGlobalMainSettings().edit().putBoolean("unsupport_video/av01", true).commit();
                    if (cachedSupportedCodec != null) {
                        cachedSupportedCodec.clear();
                    }
                    videoQualities = Quality.filterByCodec(videoQualities);
                    if (videoQualities != null && !videoQualities.isEmpty()) {
                        if (!videoQualities.contains(videoQualityToSelect)) {
                            videoQualityToSelect = null;
                        }
                        recoverPlayer(failedPlayer, null, generation);
                        return;
                    }
                }
            }
            TextureView currentTextureView = textureView;
            if (reinitializedGeneration != generation && currentTextureView != null
                    && player != null
                    && (cause instanceof MediaCodecRenderer.DecoderInitializationException
                    || cause instanceof SurfaceNotValidException)) {
                reinitializedGeneration = generation;
                ViewParent textureParent = currentTextureView.getParent();
                if (textureParent instanceof ViewGroup) {
                    ViewGroup parent = (ViewGroup) textureParent;
                    int i = parent.indexOfChild(currentTextureView);
                    parent.removeView(currentTextureView);
                    parent.addView(currentTextureView, i);
                }
                recoverPlayer(failedPlayer, currentTextureView, generation);
            } else {
                final VideoPlaybackFocus focus = videoAudioFocus;
                if (focus != null) {
                    videoFocusClient.pauseForFocus();
                    focus.finish(videoFocusClient);
                }
                if (customAudioFocusDelegate != null) {
                    customAudioFocusWanted = customAudioFocusGranted = false;
                    applyCustomAudioFocusVolume();
                    customAudioFocusDelegate.onPlaybackChanged(this, false);
                }
                VideoPlayerDelegate currentDelegate = delegate;
                if (!released && currentDelegate != null) {
                    currentDelegate.onError(this, error);
                }
            }
        });
    }

    private void recoverPlayer(ExoPlayer failedPlayer, TextureView failedTextureView, int generation) {
        Runnable recover = () -> {
            if (released || player != failedPlayer || generation != sourceGeneration
                    || failedTextureView != null && textureView != failedTextureView) {
                return;
            }
            if (failedTextureView != null) {
                failedPlayer.clearVideoTextureView(failedTextureView);
                failedPlayer.setVideoTextureView(failedTextureView);
            }
            if (videoQualities != null) {
                prepareQualities(videoQualities, videoQualityToSelect);
            } else if (loopingMediaSource) {
                preparePlayerLoop(videoUri, videoType, audioUri, audioType, false);
            } else {
                preparePlayer(videoUri, videoType, videoByteOffset, false);
            }
            if (!released && player == failedPlayer && generation == sourceGeneration) {
                setPlayWhenReady(mixedAudio ? mixedPlayWhenReady : isWaitingForLocalTracks() || failedPlayer.getPlayWhenReady());
            }
        };
        Looper applicationLooper = failedPlayer.getApplicationLooper();
        if (Looper.myLooper() == applicationLooper) {
            recover.run();
        } else {
            new Handler(applicationLooper).post(recover);
        }
    }

    public VideoSize getVideoSize() {
        return player != null ? player.getVideoSize() : null;
    }

    @Override
    public void onVideoSizeChanged(VideoSize videoSize) {
        VideoPlayerDelegate currentDelegate = delegate;
        if (!released && currentDelegate != null && !Objects.equals(videoSize, VideoSize.UNKNOWN)) {
            currentDelegate.onVideoSizeChanged(videoSize.width, videoSize.height, videoSize.unappliedRotationDegrees, videoSize.pixelWidthHeightRatio);
        }
        Player.Listener.super.onVideoSizeChanged(videoSize);
    }

    @Override
    public void onRenderedFirstFrame() {
        VideoPlayerDelegate currentDelegate = delegate;
        if (!released && currentDelegate != null) {
            currentDelegate.onRenderedFirstFrame();
        }
    }

    @Override
    public boolean onSurfaceDestroyed(SurfaceTexture surfaceTexture) {
        VideoPlayerDelegate currentDelegate = delegate;
        return !released && currentDelegate != null && currentDelegate.onSurfaceDestroyed(surfaceTexture);
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
        VideoPlayerDelegate currentDelegate = delegate;
        if (!released && currentDelegate != null) {
            currentDelegate.onSurfaceTextureUpdated(surfaceTexture);
        }
    }

    @Override
    public void onPlaybackParametersChanged(PlaybackParameters playbackParameters) {

    }

    private void maybeReportPlayerState() {
        VideoPlayerDelegate currentDelegate = delegate;
        if (released || player == null || currentDelegate == null) {
            return;
        }
        boolean playWhenReady = isWaitingForLocalTracks() || player.getPlayWhenReady();
        int playbackState = player.getPlaybackState();
        if (lastReportedPlayWhenReady != playWhenReady || lastReportedPlaybackState != playbackState) {
            lastReportedPlayWhenReady = playWhenReady;
            lastReportedPlaybackState = playbackState;
            currentDelegate.onStateChanged(playWhenReady, playbackState);
        }
    }

    public int getRepeatCount() {
        return repeatCount;
    }

    private class AudioVisualizerRenderersFactory extends DefaultRenderersFactory {

        public AudioVisualizerRenderersFactory(Context context) {
            super(context);
        }

        @Nullable
        @Override
        protected AudioSink buildAudioSink(
                @NonNull Context context,
                boolean enableFloatOutput,
                boolean enableAudioTrackPlaybackParams) {
            return new DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(new AudioProcessor[]{
                            new TeeAudioProcessor(new VisualizerBufferSink())
                    })
                    .build();
        }
    }

    private class VisualizerBufferSink implements TeeAudioProcessor.AudioBufferSink {

        private final int BUFFER_SIZE = 1024;
        private final int MAX_BUFFER_SIZE = BUFFER_SIZE * 8;
        FourierTransform.FFT fft = new FourierTransform.FFT(BUFFER_SIZE, 48000);
        float[] real = new float[BUFFER_SIZE];
        ByteBuffer byteBuffer;
        int position = 0;

        public VisualizerBufferSink() {
            byteBuffer = ByteBuffer.allocateDirect(MAX_BUFFER_SIZE);
            byteBuffer.position(0);
        }

        @Override
        public void flush(int sampleRateHz, int channelCount, int encoding) {
            final AudioPcmListener listener = audioPcmListener;
            if (!released && listener != null) {
                listener.onPcmFlush(sampleRateHz, channelCount, encoding);
            }
        }


        long lastUpdateTime;

        @Override
        public void handleBuffer(ByteBuffer buffer) {
            final AudioPcmListener listener = audioPcmListener;
            if (!released && listener != null && buffer != AudioProcessor.EMPTY_BUFFER) {
                listener.onPcm(buffer);
            }
            AudioVisualizerDelegate visualizerDelegate = audioVisualizerDelegate;
            if (released || visualizerDelegate == null) {
                return;
            }
            if (buffer == AudioProcessor.EMPTY_BUFFER || !mixedPlayWhenReady) {
                audioUpdateHandler.postDelayed(() -> {
                    audioUpdateHandler.removeCallbacksAndMessages(null);
                    AudioVisualizerDelegate currentDelegate = audioVisualizerDelegate;
                    if (!released && currentDelegate != null) {
                        currentDelegate.onVisualizerUpdate(false, true, null);
                    }
                }, 80);
                return;
            }

            if (!visualizerDelegate.needUpdate()) {
                return;
            }

            int len = buffer.limit();
            if (len > MAX_BUFFER_SIZE) {
                audioUpdateHandler.removeCallbacksAndMessages(null);
                visualizerDelegate.onVisualizerUpdate(false, true, null);
                return;
//                len = MAX_BUFFER_SIZE;
//                byte[] bytes = new byte[BUFFER_SIZE];
//                buffer.get(bytes);
//                byteBuffer.put(bytes, 0, BUFFER_SIZE);
            } else {
                byteBuffer.put(buffer);
            }
            position += len;

            if (position >= BUFFER_SIZE) {
                len = BUFFER_SIZE;
                byteBuffer.position(0);
                for (int i = 0; i < len; i++) {
                    real[i] = (byteBuffer.getShort()) / 32768.0F;
                }
                byteBuffer.rewind();
                position = 0;

                fft.forward(real);
                float sum = 0;
                for (int i = 0; i < len; i++) {
                    float r = fft.getSpectrumReal()[i];
                    float img = fft.getSpectrumImaginary()[i];
                    float peak = (float) Math.sqrt(r * r + img * img) / 30f;
                    if (peak > 1f) {
                        peak = 1f;
                    } else if (peak < 0) {
                        peak = 0;
                    }
                    sum += peak * peak;
                }
                float amplitude = (float) (Math.sqrt(sum / len));

                float[] partsAmplitude = new float[7];
                partsAmplitude[6] = amplitude;
                if (amplitude < 0.4f) {
                    for (int k = 0; k < 7; k++) {
                        partsAmplitude[k] = 0;
                    }
                } else {
                    int part = len / 6;

                    for (int k = 0; k < 6; k++) {
                        int start = part * k;
                        float r = fft.getSpectrumReal()[start];
                        float img = fft.getSpectrumImaginary()[start];
                        partsAmplitude[k] = (float) (Math.sqrt(r * r + img * img) / 30f);

                        if (partsAmplitude[k] > 1f) {
                            partsAmplitude[k] = 1f;
                        } else if (partsAmplitude[k] < 0) {
                            partsAmplitude[k] = 0;
                        }
                    }
                }

                int updateInterval = 64;

                if (System.currentTimeMillis() - lastUpdateTime < updateInterval) {
                    return;
                }
                lastUpdateTime = System.currentTimeMillis();

                audioUpdateHandler.postDelayed(() -> {
                    AudioVisualizerDelegate currentDelegate = audioVisualizerDelegate;
                    if (!released && currentDelegate != null) {
                        currentDelegate.onVisualizerUpdate(true, true, partsAmplitude);
                    }
                }, 130);
            }
        }
    }

    public boolean isHDR() {
        if (player == null) {
            return false;
        }
        try {
            Format format = player.getVideoFormat();
            if (format == null || format.colorInfo == null) {
                return false;
            }
            return (
                format.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084 ||
                format.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG
            );
        } catch (Exception ignore) {}
        return false;
    }


    public StoryEntry.HDRInfo getHDRStaticInfo(StoryEntry.HDRInfo hdrInfo) {
        if (hdrInfo == null) {
            hdrInfo = new StoryEntry.HDRInfo();
        }
        try {
            MediaFormat mediaFormat = ((MediaCodecRenderer) player.getRenderer(0)).getCodecOutputMediaFormat();
            ByteBuffer byteBuffer = mediaFormat.getByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO);
            byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
            if (byteBuffer.get() == 0) {
                hdrInfo.maxlum = byteBuffer.getShort(17);
                hdrInfo.minlum = byteBuffer.getShort(19) * 0.0001f;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (mediaFormat.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                    hdrInfo.colorTransfer = mediaFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER);
                }
                if (mediaFormat.containsKey(MediaFormat.KEY_COLOR_STANDARD)) {
                    hdrInfo.colorStandard = mediaFormat.getInteger(MediaFormat.KEY_COLOR_STANDARD);
                }
                if (mediaFormat.containsKey(MediaFormat.KEY_COLOR_RANGE)) {
                    hdrInfo.colorRange = mediaFormat.getInteger(MediaFormat.KEY_COLOR_RANGE);
                }
            }
        } catch (Exception ignore) {
            hdrInfo.maxlum = hdrInfo.minlum = 0;
        }
        return hdrInfo;
    }

    public void setWorkerQueue(DispatchQueue dispatchQueue) {
        workerQueue = dispatchQueue;
        if (dispatchQueue != null) {
            player.setWorkerQueue(dispatchQueue::postRunnable);
        } else {
            player.setWorkerQueue(null);
        }
    }

    public void setIsStory() {
        isStory = true;
    }

    @Override
    public void onTracksChanged(Tracks tracks) {
        if (released) return;
        Player.Listener.super.onTracksChanged(tracks);
        if (callAudioEnabled && (!tracks.isTypeSelected(C.TRACK_TYPE_AUDIO) || !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO))) clearCallAudio();
        updateCustomAudioFocus();
        if (videoAudioFocus != null && player != null && player.getPlaybackState() == Player.STATE_READY && !hasFocusAudio()) {
            videoAudioFocus.finish(videoFocusClient);
        }
        if (isWaitingForLocalTracks() && hasLocalMediaTracks()) {
            waitingForLocalTracks = false;
            if (canCommitLocalAutoplay() && !videoPausedByUser) setPlayWhenReady(true);
            else clearCallAudio();
            maybeReportPlayerState();
        } else if (videoAudioFocus != null && isFocusPlaybackRequested()) {
            allowVideoFocusStart();
        }
        tryStartCallAudio();
        maybeNotifyPlayingWithAudio();
        if (onQualityChangeListener != null) {
            AndroidUtilities.runOnUIThread(onQualityChangeListener);
        }
    }

    private static boolean hasPlayingAudio(ExoPlayer source) {
        return source != null && source.isPlaying() && source.getVolume() > 0f
                && source.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO);
    }

    private void maybeNotifyPlayingWithAudio() {
        final boolean playingAudio = !released && !playbackFinishing && shouldPauseOther
                && (hasPlayingAudio(player)
                    && (!(customRenderersFactory instanceof SourceVolumeController)
                        || ((SourceVolumeController) customRenderersFactory).getSourceVolume() > 0f)
                    || mixedAudio && hasPlayingAudio(audioPlayer));
        final boolean notify = playingAudio && !playingAudioNotified;
        playingAudioNotified = playingAudio;
        if (notify) {
            NotificationCenter.getGlobalInstance().postNotificationNameInternal(NotificationCenter.playerDidStartPlaying, true, this);
        }
    }

    @Override
    public void onVolumeChanged(float volume) {
        maybeNotifyPlayingWithAudio();
    }

    @Override
    public void onIsPlayingChanged(boolean isPlaying) {
        if (isPlaying) tryStartCallAudio();
        maybeNotifyPlayingWithAudio();
    }

    @Override
    public void onPlaybackSuppressionReasonChanged(int reason) {
        if (hasCallAudio() && reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) pauseByUser();
    }

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (!playWhenReady && !isWaitingForLocalTracks()) clearCallAudio();
        updateCustomAudioFocus();
        if (!playWhenReady && videoAudioFocus != null
                && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
            videoPausedByUser = true;
            videoAudioFocus.pauseForNoisyRoute(videoFocusClient);
            if (isWaitingForLocalTracks()) pause();
        }
    }

    @Override
    public void onCues(CueGroup cueGroup) {
        VideoPlayerDelegate currentDelegate = delegate;
        if (!released && currentDelegate != null) {
            currentDelegate.onCues(cueGroup);
        }
    }

    public static final class SubtitleTrack {
        private final TrackGroup group;
        private final int trackIndex;
        public final String label;

        private SubtitleTrack(TrackGroup group, int trackIndex, String label) {
            this.group = group;
            this.trackIndex = trackIndex;
            this.label = label;
        }
    }

    public ArrayList<SubtitleTrack> getSubtitleTracks() {
        ArrayList<SubtitleTrack> result = new ArrayList<>();
        MappingTrackSelector.MappedTrackInfo info = trackSelector.getCurrentMappedTrackInfo();
        if (info == null) return result;
        int fallbackIndex = 1;
        for (int renderer = 0; renderer < info.getRendererCount(); renderer++) {
            if (info.getRendererType(renderer) != C.TRACK_TYPE_TEXT) continue;
            TrackGroupArray groups = info.getTrackGroups(renderer);
            for (int groupIndex = 0; groupIndex < groups.length; groupIndex++) {
                TrackGroup group = groups.get(groupIndex);
                for (int trackIndex = 0; trackIndex < group.length; trackIndex++) {
                    Format format = group.getFormat(trackIndex);
                    String label = format.label;
                    if (TextUtils.isEmpty(label)) label = format.language;
                    if (TextUtils.isEmpty(label)) label = getString(R.string.ChooseSubtitles) + " " + fallbackIndex;
                    result.add(new SubtitleTrack(group, trackIndex, label));
                    fallbackIndex++;
                }
            }
        }
        return result;
    }

    public void selectSubtitleTrack(SubtitleTrack track) {
        if (track == null) return;
        TrackSelectionParameters.Builder parameters = trackSelector.getParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .addOverride(new TrackSelectionOverride(track.group, track.trackIndex));
        trackSelector.setParameters(parameters.build());
    }

    public void disableSubtitles() {
        trackSelector.setParameters(trackSelector.getParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build());
    }

    public boolean isSubtitlesEnabled() {
        return !trackSelector.getParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT);
    }

    public ChromecastMediaVariations getCurrentChromecastMedia(String defaultId, String title, String subtitle) {
        if (videoQualities == null) {
            if (videoUri == null) {
                return null;
            }

            final String path = "/mtproto_" + defaultId;
            String mime = videoUri.getQueryParameter("mime");
            if (TextUtils.isEmpty(mime)) {
                mime = ChromecastMedia.VIDEO_MP4;
            }
            final ChromecastMedia media = ChromecastMedia.Builder.fromUri(videoUri, path, mime)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .build();

            return ChromecastMediaVariations.of(media);
        }

        final ChromecastMediaVariations.Builder builder = new ChromecastMediaVariations.Builder();
        for (Quality quality : videoQualities) {
            for (VideoUri vUri : quality.uris) {
                final String path = "/mtproto_" + vUri.docId;
                String mime = null;
                if (vUri.document != null) {
                    mime = vUri.document.mime_type;
                }
                if (TextUtils.isEmpty(mime)) {
                    mime = ChromecastMedia.VIDEO_MP4;
                }
                final ChromecastMedia media = ChromecastMedia.Builder.fromUri(vUri.uri, path, mime)
                        .setTitle(title)
                        .setSubtitle(subtitle)
                        .setSize(vUri.width, vUri.height)
                        .build();

                builder.add(media);
            }
        }

        return builder.build();
    }

    public static class OffsetDataSource implements DataSource {
        private final DataSource upstream;
        private final long byteOffset;

        public OffsetDataSource(DataSource upstream, long byteOffset) {
            this.upstream = upstream;
            this.byteOffset = byteOffset;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
            upstream.addTransferListener(transferListener);
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            DataSpec offsetDataSpec = dataSpec.buildUpon()
                .setPosition(dataSpec.position + byteOffset)
                .build();
            return upstream.open(offsetDataSpec);
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return upstream.read(buffer, offset, length);
        }

        @Override
        public Uri getUri() { return upstream.getUri(); }

        @Override
        public void close() throws IOException { upstream.close(); }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return upstream.getResponseHeaders();
        }
    }

}
