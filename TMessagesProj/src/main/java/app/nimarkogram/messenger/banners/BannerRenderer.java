/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.banners;

import org.telegram.tlgen.*;
import app.nimarkogram.messenger.utils.MotionBlurEffect;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaMetadataRetriever;
import android.os.SystemClock;
import android.view.ViewParent;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.VideoPlayer;

import org.telegram.messenger.voip.VoIPService;
import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

public final class BannerRenderer {

    private static final double AV_HIDE_DUR = 1.0;
    private static final double FADE_DUR = 0.85;
    private static final float BASE_VOL = 0.05f;
    private static final int BLUR_DS = 8;
    private static final int BLUR_SR = 10;
    private static final double BLUR_INT = 4.0;
    private static final double BLUR_FADE_DUR = 0.5;
    private static final int VID_FADE = 700;
    private static final double BANNER_BLEED = 1.02;
    private static final int BMP_MAX = 2048;
    private static final long PHOTO_CACHE_BYTES = Math.max(32L << 20,
            Math.min(64L << 20, Runtime.getRuntime().maxMemory() / 8));
    private static final double COLL_SETTLE = 0.55;
    private static final double FX_MIN_INTERVAL = 0.012;
    private static final double LIVE_BLUR_MIN_INTERVAL = 0.032;
    private static final double VID_ATTACH_INT = 0.15;
    private static final float AUDIO_VOL_UPDATE_THRESHOLD = 0.0001f;
    private static final float AUDIO_MUTE_EPSILON = 0.02f;
    private static final double FAIL_CD_S = 30.0;

    public static volatile boolean suppressActionsColor = false;

    public static volatile boolean suppressGifts = false;

    private static volatile BannerRenderer instance;

    public static BannerRenderer getInstance() {
        BannerRenderer local = instance;
        if (local == null) {
            synchronized (BannerRenderer.class) {
                local = instance;
                if (local == null) { local = new BannerRenderer(); instance = local; }
            }
        }
        return local;
    }

    public static BannerRenderer peek() { return instance; }

    public static final class FrameDecision {
        public boolean suppressBackground;
    }

    private final BannerController ctrl = BannerController.getInstance();
    private final BannerAudioFocus bannerAudioFocus = new BannerAudioFocus(() -> !bannerAudioBlocked());
    private final FrameDecision decision = new FrameDecision();

    private volatile boolean inCall;
    private boolean callObserverRegistered;
    private NotificationCenter.NotificationCenterDelegate callObserver;
    private float lastAudioExtra;
    private VideoPlayer outgoingAudioPlayer;
    private long outgoingAudioStarted;
    private final Runnable outgoingAudioTick = this::updateOutgoingAudio;
    public void onProfileMusicPlaybackChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(this::onProfileMusicPlaybackChanged);
            return;
        }
        bannerAudioFocus.onProfileMusicPlaybackChanged();
    }

    public void onAudioBecomingNoisy() {
        bannerAudioFocus.onAudioBecomingNoisy();
    }

    private boolean bannerAudioBlocked() {
        return inCall || profileExitActive || !BannerConfig.enabled || !isProfileOpen
                || appPaused || overlayOpen || videoPausedByTab || profileCoveredByNavigation || removingPath != null;
    }
    private float bannerExpansionVolume() {
        float expanded = clamp01(lastAudioExtra / Math.max(maxEh, 400f));
        return expanded <= AUDIO_MUTE_EPSILON ? 0f : BASE_VOL * expanded * expanded;
    }
    private float incomingBannerAudioProgress() {
        if (curIv || videoPlayer != null && isVideoAttachedTo(currentTopView)) {
            if (!hasVisibleVideoFrame(currentTopView)) return 0f;
            return clamp01(videoCrossfadeBitmap != null && vidFreeze != null
                    ? 1f - vidFreeze.getAlpha() : videoTexture.getAlpha());
        }
        if (curBf == null || !("f" + curBf).equals(photoFadeKey.get(viewedProfileId))) return 0f;
        double start = photoFadeStart.getOrDefault(viewedProfileId, 0.0);
        float progress = clamp01((float) ((t() - start) / FADE_DUR));
        return (float) (0.5 - 0.5 * Math.cos(Math.PI * progress));
    }
    private void releaseOutgoingAudio() {
        AndroidUtilities.cancelRunOnUIThread(outgoingAudioTick);
        VideoPlayer old = outgoingAudioPlayer;
        outgoingAudioPlayer = null;
        if (old != null) {
            try { old.setVolume(0f); } catch (Throwable ignored) {}
            try { old.releasePlayer(true); } catch (Throwable ignored) {}
        }
    }
    private void updateOutgoingAudio() {
        VideoPlayer old = outgoingAudioPlayer;
        if (old == null) return;
        if (bannerAudioBlocked() || !old.isPlaying()) {
            releaseOutgoingAudio();
            return;
        }
        float timeout = clamp01((SystemClock.uptimeMillis() - outgoingAudioStarted - 2000) / 700f);
        float progress = Math.max(incomingBannerAudioProgress(), timeout);
        if (progress >= 1f) {
            releaseOutgoingAudio();
            applyAudioVolume(lastAudioExtra);
        } else {
            try {
                old.setVolume(bannerExpansionVolume());
                old.setPlaybackEnvelope(1f - progress);
            } catch (Throwable ignored) {}
            applyAudioVolume(lastAudioExtra);
            AndroidUtilities.runOnUIThread(outgoingAudioTick, 16);
        }
    }

    private void ensureCallObserver() {
        if (callObserverRegistered) return;
        callObserverRegistered = true;
        try { inCall = VoIPService.getSharedInstance() != null; } catch (Throwable ignored) {}
        AndroidUtilities.runOnUIThread(() -> {
            callObserver = (id, account, args) -> {
                boolean active = id != NotificationCenter.didEndCall;
                inCall = active;
                if (active) {
                    releaseOutgoingAudio();
                    VideoPlayer p = videoPlayer;
                    if (p != null) { try { p.setVolume(0f); lastVol = 0f; } catch (Throwable ignored) {} }
                } else {
                    applyAudioVolume(lastAudioExtra);
                }
            };
            NotificationCenter nc = NotificationCenter.getGlobalInstance();
            nc.addObserver(callObserver, NotificationCenter.didStartedCall);
            nc.addObserver(callObserver, NotificationCenter.voipServiceCreated);
            nc.addObserver(callObserver, NotificationCenter.didEndCall);
        });
    }

    private final ExecutorService executor = Executors.newFixedThreadPool(3, new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "nimarko-banner-fx");
            t.setDaemon(true);
            return t;
        }
    });

    private View avatarImage, avatarContainer, avatarsViewPager, storyView, giftsView, avatarGooey;
    private long avViewsKey;
    private float avLastAlpha = -1f, avLastGifts = -1f;
    private int avSvVis = -1;
    private float entryAlpha = 1f;
    private float lastFadeA = -1f, lastFadeGifts = -1f;

    private final Map<Long, Float> avAlpha = new HashMap<>();
    private final Map<Long, Double> avTimes = new HashMap<>();
    private final Map<Long, Float> avBase = new HashMap<>();
    private final Set<Long> avAnim = new HashSet<>();
    private final Set<Long> avShow = new HashSet<>();
    private static final double AVATAR_RESUME_HOLD = 3.0;

    private static final class AvatarFadeState {
        final long dialogId;
        final float avatarAlpha;
        final float giftsAlpha;

        final WeakReference<View> avatar, stories, gifts;

        AvatarFadeState(long dialogId, float avatarAlpha, float giftsAlpha, View avatar, View stories, View gifts) {
            this.dialogId = dialogId;
            this.avatarAlpha = avatarAlpha;
            this.giftsAlpha = giftsAlpha;
            this.avatar = new WeakReference<>(avatar);
            this.stories = new WeakReference<>(stories);
            this.gifts = new WeakReference<>(gifts);
        }

        private static void restore(WeakReference<View> reference, float saved) {
            View view = reference.get();
            if (view != null && saved < 0.999f && Math.abs(view.getAlpha() - saved) < 0.002f) {
                setViewAlphaIfNeeded(view, 1f);
            }
        }

        void restore() {
            restore(avatar, avatarAlpha);
            restore(stories, avatarAlpha);
            restore(gifts, giftsAlpha);
        }
    }

    private final Map<ViewGroup, AvatarFadeState> pausedAvatarStates = new WeakHashMap<>();
    private ViewGroup avatarResumeHoldView;
    private long avatarResumeHoldDialogId;
    private double avatarResumeHoldUntil;

    private ViewGroup currentTopView;
    private final int[] resumeFadeRootLocation = new int[2];
    private long viewedProfileId;
    private volatile boolean isProfileOpen, appPaused, overlayOpen, videoPausedByTab;
    private boolean preferencesLoadRequested;
    private static final Object LEGACY_OVERLAY_OWNER = new Object();
    private final Object overlayOwnersLock = new Object();
    private final Set<Object> overlayOwners = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean openAnimDone, showingPh;
    private volatile boolean collapseSettling;
    private volatile boolean pagerOwnedByProfile;
    private volatile double animDoneTime;
    private double frameTime;
    private double firstCommitTime;
    private float headerExtraHint;
    private float frameLastExtra = -999f;
    private float frameLastExpand = -1f;
    private double setupVideoAfter;
    private String curBf;
    private boolean curIv, curLoading;
    private boolean suppressBg;

    private final Set<ViewGroup> bannerHosts = Collections.newSetFromMap(new WeakHashMap<>());
    private String removingPath;
    private boolean removingVideo, removalVideoHidden;
    private Bitmap removingPhoto;
    private float removingForeground, removalPhotoAlpha, lastPhotoAlpha;
    private double removalProgress, removalTick;
    private Paint pBmp, pBlur, pDark, pGrad;
    private Paint photoAddPaint;
    private Matrix matrix;
    private int matKeyW = -1, matKeyY1 = -1, matKeyBw = -1, matKeyBh = -1;
    private LinearGradient grad;
    private int gradKeyY1q = -1;
    private float maxEh;
    private final HashMap<Long, String> photoFadeKey = new HashMap<>();
    private final HashMap<Long, Double> photoFadeStart = new HashMap<>();


    private final HashMap<Long, String> frameBfByEid = new HashMap<>();
    private final HashMap<Long, Boolean> frameIvByEid = new HashMap<>();
    private Bitmap xfadeBmp;
    private double xfadeStart;
    private Matrix xfadeMatrix;
    private String xfadeMatKey;
    private final BitmapLru<String, Bitmap> bitmaps =
            new BitmapLru<>(32, PHOTO_CACHE_BYTES, value -> value, this::visiblePhotoKeys);
    private final BitmapLru<String, PhotoBlur> blurBmps =
            new BitmapLru<>(16, PHOTO_CACHE_BYTES / 2, value -> value.bitmap, this::visibleBlurKeys);
    private int memoryGeneration;
    private final Set<String> preloading = ConcurrentSet();
    private final Set<String> blurReq = ConcurrentSet();
    private int avatarObserverAccount = -1;
    private NotificationCenter.NotificationCenterDelegate avatarObserver;
    private volatile int rendererAccount = UserConfig.selectedAccount;
    private volatile long rendererUserId = UserConfig.getInstance(rendererAccount).getClientUserId();
    private volatile int rendererLogin = UserConfig.getInstance(rendererAccount).loginTime;
    private volatile int accountGeneration;
    private int viewedAccount = -1;
    private static final int AV_BMP_MAX = 6;
    private static final class AvatarBitmap {
        final String path;
        Bitmap bitmap;
        String bitmapPath;
        boolean attempted;
        boolean loading;
        AvatarBitmap(String path) { this.path = path; }
    }
    private final BitmapLru<Long, AvatarBitmap> avBmpByEid =
            new BitmapLru<>(AV_BMP_MAX, PHOTO_CACHE_BYTES / 2, value -> value.bitmap,
                    () -> Collections.singleton(viewedProfileId));

    private volatile VideoPlayer videoPlayer;
    private volatile TextureView videoTexture;
    private volatile long videoSessionId;
    private VideoPlayer lifecyclePausedPlayer;
    private long lifecyclePausedSession;
    private boolean lifecycleResumeWanted;
    private long videoHierarchyGeneration;
    private ImageView vidFreeze, vidBlur;
    private View vidContrast, vidDark;
    private volatile Bitmap freezeBmp;
    private volatile Bitmap vidBlurBmp;
    private Bitmap previousVideoBlur;
    private ValueAnimator videoBlurTransition;
    private float liveVideoBlurRadius = -1f;
    private volatile String frozenPath, curVidPath;
    private final Object latestVideoFrameLock = new Object();
    private Bitmap latestVideoFrame;
    private volatile long renderedFrame;
    private long sampledFrame = -1;
    private String latestVideoFramePath;
    private static final Handler VIDEO_CAPTURE_HANDLER = new Handler(Looper.getMainLooper());
    private String videoPreparing;
    private volatile boolean vidReady, curVidSound, waitFrame;
    private boolean videoFrameReady;
    private boolean videoDecoderFrameReady;
    private boolean resumeAudioUnchanged;
    private volatile int vidW, vidH;
    private int maxVh, lastLh, lastDa = -1;
    private float lastBa = -1f, lastVol = -1f;
    private boolean profileExitActive;
    private VideoPlayer motionExitPausedPlayer;
    private long motionExitPausedSession;
    private long profileExitEid;
    private long profileExitVideoSession;
    private float profileExitTextureAlpha;
    private float profileExitFreezeAlpha;
    private float profileExitBlurAlpha;
    private float profileExitContrastAlpha;
    private float profileExitDarkAlpha;
    private float profileExitAvatarAlpha = 1f;
    private float profileExitAvatarProgress = 1f;
    private long vidTexAttachedTvId;
    private double lastVidAttach;
    private Matrix vidMatrix;
    private final Map<String, Double> failVids = new ConcurrentHashMap<>();
    private int videoViewH;
    private ProfileInfoViewport profileInfoViewport;
    private final Rect videoViewportClip = new Rect();
    private final Matrix coverViewportMatrix = new Matrix();
    private final View.OnAttachStateChangeListener viewportAttachListener = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) {
            if (profileInfoViewport != null && profileInfoViewport.host == view) clearProfileInfoViewport();
        }
    };

    private static final class ProfileInfoViewport {
        final ViewGroup host;
        final int account, generation;
        int fromHeight, toHeight;
        final long eid;
        Object owner;
        int logicalHeight, layoutHeight;
        boolean settling, frozen;

        ProfileInfoViewport(ViewGroup host, int account, int generation, long eid,
                            Object owner, int fromHeight, int toHeight) {
            this.host = host;
            this.account = account;
            this.generation = generation;
            this.eid = eid;
            this.owner = owner;
            this.fromHeight = logicalHeight = fromHeight;
            this.toHeight = toHeight;
            layoutHeight = Math.max(fromHeight, toHeight);
        }
    }
    private boolean reparentCover;
    private boolean freshCoverReveal;
    private double freshCoverRevealElapsed, freshCoverRevealTick;
    private Bitmap reopenFreeze;
    private String reopenFreezePath;
    private long reopenFreezeEid;
    private int reopenFreezeAccount = -1;
    private Runnable replacementCaptureTimeout;
    private String replacementCapturePath;
    private int replacementCaptureGeneration;
    private double vidFirstFrameTime;
    private int resumeCaptureGeneration;
    private Runnable resumeCaptureTimeout;
    private Bitmap videoCrossfadeBitmap;
    private long videoCoverSession = -1;
    private boolean resumeFadeWaitingForFrame;
    private boolean profileCoveredByNavigation;

    private final View[] fxViews = new View[5];
    private double lastFxTime, lastFxExtra = -1, lastFxExpand = -1;
    private double lastLiveBlurTime;
    private double blurFadeStart;
    private volatile Thread blurThread;
    private volatile AtomicBoolean blurStop;
    private volatile int blurGen;

    private BannerRenderer() {}
    public void onAccountSwitched(int account) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> onAccountSwitched(account));
            return;
        }
        if (account != UserConfig.selectedAccount) return;
        UserConfig config = UserConfig.getInstance(account);
        long userId = config.getClientUserId();
        int login = config.loginTime;
        if (rendererAccount == account && rendererUserId == userId && rendererLogin == login) return;
        entryAlpha = 1f;
        removeAvatarObserver();
        if (lastFadeA >= 0f) setAvAlpha(1f, 1f);
        rendererAccount = account;
        rendererUserId = userId;
        rendererLogin = login;
        accountGeneration++;
        resetState();
        recycle(reopenFreeze);
        reopenFreeze = null;
        reopenFreezePath = null;
        failVids.clear();
        photoFadeKey.clear();
        photoFadeStart.clear();
        frameBfByEid.clear();
        frameIvByEid.clear();
        preloading.clear();
        blurReq.clear();
        for (AvatarBitmap entry : avBmpByEid.values()) recycle(entry.bitmap);
        avBmpByEid.clear();
        clearBmps();
        restorePausedAvatars();
        bannerHosts.clear();
        clearProfileViews();
    }

    private void clearProfileViews() {
        avatarImage = null;
        avatarContainer = null;
        avatarsViewPager = null;
        storyView = null;
        avatarGooey = null;
        giftsView = null;
        currentTopView = null;
    }
    private boolean ensureAccount(int account) {
        if (account != UserConfig.selectedAccount) return false;
        onAccountSwitched(account);
        return isActiveAccount(account);
    }
    private boolean isActiveAccount(int account) {
        return account == rendererAccount && account == UserConfig.selectedAccount
                && rendererUserId == UserConfig.getInstance(account).getClientUserId()
                && rendererLogin == UserConfig.getInstance(account).loginTime;
    }
    private boolean isCurrentAccountGeneration(int generation) {
        return generation == accountGeneration && isActiveAccount(rendererAccount);
    }

    private static <T> Set<T> ConcurrentSet() { return Collections.newSetFromMap(new ConcurrentHashMap<>()); }

    private static double t() { return System.nanoTime() / 1e9; }
    private static float clamp01(double v) { return (float) Math.max(0.0, Math.min(1.0, v)); }
    private static boolean okBmp(Bitmap b) { try { return b != null && !b.isRecycled(); } catch (Throwable e) { return false; } }
    private static void recycle(Bitmap b) {
        if (b == null) return;
        synchronized (b) {
            if (okBmp(b)) {
                try { b.recycle(); } catch (Throwable ignored) {}
            }
        }
    }
    private static boolean isVideoPath(String p) { return p != null && p.toLowerCase().endsWith(".mp4"); }

    private boolean isCurrentVideoSession(long sessionId, VideoPlayer player, String path) {
        return sessionId == videoSessionId
                && isActiveAccount(rendererAccount)
                && player != null
                && player == videoPlayer
                && pathEq(path, curVidPath);
    }

    public void invalidateTopView() {
        ViewGroup tv = currentTopView;
        if (tv != null) AndroidUtilities.runOnUIThread(tv::postInvalidateOnAnimation);
    }
    public void invalidateBannerState() {
        AndroidUtilities.runOnUIThread(() -> {
            frameLastExtra = -999f;
            frameLastExpand = -1f;
            lastFxTime = 0;
            lastLiveBlurTime = 0;
            lastFxExtra = -1;
            lastFxExpand = -1;
            if (videoPlayer != null) {
                long eid = ctrl.eidForPath(curVidPath);
                if (eid != 0 || !isActiveAccount(viewedAccount) || !ctrl.hasMeta(viewedProfileId)) {
                    curVidSound = eid != 0 && ctrl.hasSound(eid);
                }
                applyAudioVolume(lastAudioExtra);
            }
            postInv();
        });
    }
    public void onSettingsChanged() {
        if (!BannerConfig.enabled || !BannerConfig.useAvatar) removeAvatarObserver();
        if (!BannerConfig.enabled) {
            entryAlpha = 1f;
            if (lastFadeA >= 0f) setAvAlpha(1f, 1f);
            resetState();
            postInv();
            clearProfileViews();
            frameBfByEid.clear();
            frameIvByEid.clear();
            photoFadeKey.clear();
            photoFadeStart.clear();
            restorePausedAvatars();
            bannerHosts.clear();
        } else if (BannerConfig.liteMode) {
            stopBlur();
        } else if (videoPlayer != null && vidReady && isProfileOpen
                && !appPaused && !videoPausedByTab && !overlayOpen) {
            startBlur();
        }
        invalidateBannerState();
    }

    private Runnable profileRedraw;

    private void cancelProfileRedraws() {
        if (profileRedraw == null) return;
        AndroidUtilities.cancelRunOnUIThread(profileRedraw);
        profileRedraw = null;
    }

    private void postInv() {
        ViewGroup tv = currentTopView;
        if (tv != null) {
            try { tv.postInvalidateOnAnimation(); } catch (Throwable e) { try { tv.invalidate(); } catch (Throwable ignored) {} }
        }
    }


    public void setAvatarViews(int account, View avatarImage, View avatarContainer, View avatarsViewPager,
                               View storyView, View giftsView, View avatarGooey) {
        if (!ensureAccount(account)) return;
        if (isProfileOpen && (this.avatarContainer != avatarContainer || this.avatarImage != avatarImage)) {
            saveAvatarState(currentTopView);
        }
        this.avatarImage = avatarImage;
        this.avatarContainer = avatarContainer;
        this.avatarsViewPager = avatarsViewPager;
        this.storyView = storyView;
        this.giftsView = giftsView;
        this.avatarGooey = avatarGooey;
        avLastAlpha = -1f; avLastGifts = -1f; avSvVis = -1;
    }

    private void restorePausedAvatars() {
        for (AvatarFadeState state : pausedAvatarStates.values()) state.restore();
        pausedAvatarStates.clear();
    }

    private void saveAvatarState(ViewGroup topView) {
        if (topView == null || topView != currentTopView || viewedProfileId == 0) return;
        long dialogId = viewedProfileId;
        if (!ctrl.shouldHideAvatar(dialogId) && !avAlpha.containsKey(dialogId)) {
            pausedAvatarStates.remove(topView);
            return;
        }
        float alpha = lastFadeA >= 0f ? lastFadeA : getOr(avAlpha, dialogId, -1f);
        if (alpha < 0f) {
            View view = avatarContainer != null ? avatarContainer : avatarImage;
            alpha = view != null ? view.getAlpha() : 1f;
        }
        float giftsAlpha = lastFadeGifts;
        if (giftsAlpha < 0f) giftsAlpha = giftsView != null ? giftsView.getAlpha() : alpha;
        pausedAvatarStates.put(topView, new AvatarFadeState(
                dialogId, clamp01(alpha), clamp01(giftsAlpha),
                avatarContainer != null ? avatarContainer : avatarImage, storyView, giftsView));
    }

    private void restoreAvatarState(ViewGroup topView, long dialogId) {
        AvatarFadeState state = topView == null ? null : pausedAvatarStates.get(topView);
        if (state == null || state.dialogId != dialogId) {
            clearAvatarResumeHold();
            return;
        }
        if (!ctrl.shouldHideAvatar(dialogId) || !canCoverAvatar(topView, dialogId)
                || (!Boolean.TRUE.equals(frameIvByEid.get(dialogId))
                    && state.avatarAlpha + getForegroundProgress(topView, viewedAccount, dialogId) < 0.999f)) {
            restoreVisibleAvatar(dialogId);
            return;
        }
        if (state.avatarAlpha >= 0.999f && state.giftsAlpha >= 0.999f) {
            clearAvatarResumeHold();
            return;
        }
        avAlpha.put(dialogId, state.avatarAlpha);
        avTimes.remove(dialogId);
        if (state.giftsAlpha < state.avatarAlpha) avBase.put(dialogId, state.giftsAlpha);
        else avBase.remove(dialogId);
        avAnim.remove(dialogId);
        avShow.remove(dialogId);
        setAvAlpha(state.avatarAlpha, state.giftsAlpha);
        avatarResumeHoldView = topView;
        avatarResumeHoldDialogId = dialogId;
        avatarResumeHoldUntil = t() + AVATAR_RESUME_HOLD;
    }

    private void restoreVisibleAvatar(long eid) {
        clearAvatarResumeHold();
        pausedAvatarStates.remove(currentTopView);
        avAlpha.remove(eid);
        avTimes.remove(eid);
        avBase.remove(eid);
        avAnim.remove(eid);
        avShow.remove(eid);
        suppressGifts = false;
        setAvAlpha(1f, 1f);
    }

    private boolean hasVisibleVideoFrame(ViewGroup host) {
        return vidReady && videoFrameReady && vidFirstFrameTime > 0 && isVideoAttachedTo(host)
                && host.getVisibility() == View.VISIBLE && host.getAlpha() > 0f
                && videoTexture.isAvailable() && videoTexture.getWidth() > 0 && videoTexture.getHeight() > 0
                && videoTexture.getVisibility() == View.VISIBLE && videoTexture.getAlpha() > 0f;
    }

    private boolean hasVisibleVideoCover(ViewGroup host) {
        return host != null && vidFreeze != null && vidFreeze.getParent() == host
                && vidFreeze.getVisibility() == View.VISIBLE && vidFreeze.getWidth() > 0 && vidFreeze.getHeight() > 0
                && vidFreeze.getAlpha() > 0f && vidFreeze.getDrawable() != null;
    }

    private boolean canCoverAvatar(ViewGroup host, long eid) {
        String path = frameBfByEid.get(eid);
        if (path == null) return false;
        if (isVideoAttachedTo(host) && !showingPh && !removalVideoHidden) {
            if (hasVisibleVideoCover(host) || hasVisibleVideoFrame(host)) return true;
        }
        if (Boolean.TRUE.equals(frameIvByEid.get(eid))) return false;
        if (okBmp(bannerBitmap(path)) || okBmp(xfadeBmp) && xfadeStart > 0) return true;
        String old = photoFadeKey.get(eid);
        return old != null && old.startsWith("f") && okBmp(bitmaps.get(old.substring(1)));
    }

    private void clearAvatarResumeHold() {
        avatarResumeHoldView = null;
        avatarResumeHoldDialogId = 0;
        avatarResumeHoldUntil = 0;
    }

    public void setCollapseSettling(boolean settling) {
        if (collapseSettling == settling) return;
        collapseSettling = settling;
        if (!settling) {
            try {
                long eid = viewedProfileId;
                if (eid != 0 && avAlpha.containsKey(eid) && !avBase.containsKey(eid)
                        && !avShow.contains(eid) && ctrl.shouldHideAvatar(eid)) {
                    float ca = getOr(avAlpha, eid, 1f);
                    if (ca > 0.01f && ca < 0.999f) {
                        avAnim.add(eid);
                        anchorFadeStart(eid, ca, t());
                    }
                }
            } catch (Throwable ignored) {}
        }
        postInv();
    }

    public void setPagerOwnedByProfile(boolean owned) {
        pagerOwnedByProfile = owned;
    }

    private void clearSettleState() {
        setPagerOwnedByProfile(false);
        setCollapseSettling(false);
    }

    public void onProfileResumed(ViewGroup topView, int account, long dialogId) {
        float visibility = isCurrentProfile(topView, account, dialogId) && videoPausedByTab ? 0f : 1f;
        onProfileResumed(topView, account, dialogId, visibility);
    }

    public void onProfileResumed(ViewGroup topView, int account, long dialogId, float tabVisibility) {
        if (!ensureAccount(account)) return;
        if (isProfileOpen && viewedAccount == account && viewedProfileId == dialogId && currentTopView == topView) {
            onTabVisibilityChanged(topView, account, dialogId, tabVisibility);
            postInv();
            return;
        }
        bitmaps.clearFailed();
        blurBmps.clearFailed();
        for (AvatarBitmap entry : avBmpByEid.values()) {
            if (!okBmp(entry.bitmap) || !pathEq(entry.path, entry.bitmapPath)) entry.attempted = false;
        }
        ViewGroup prevTopView = currentTopView;
        boolean samePeer = viewedAccount == account && viewedProfileId != 0 && viewedProfileId == dialogId;
        boolean topViewChanged = samePeer && prevTopView != topView;
        if (prevTopView != topView) clearProfileInfoViewport();
        currentTopView = topView;
        if (topViewChanged) {
            cancelResumeCapture();
            releaseOutgoingAudio();
            if (!isVideoAttachedTo(topView)) {
                pauseBannerVideo();
                stopBlur();
            }
            clearBannerRemoval();
            profileCoveredByNavigation = false;
            videoHierarchyGeneration++;
            firstCommitTime = 0;
            frameLastExtra = -999f;
            frameLastExpand = -1f;
            setupVideoAfter = 0;
            suppressBg = false;
            profileExitActive = false;
            profileExitEid = 0;
            motionExitPausedPlayer = null;
            motionExitPausedSession = 0;
        }
        if (viewedAccount != account || viewedProfileId != 0 && viewedProfileId != dialogId) resetState();
        viewedAccount = account;
        viewedProfileId = dialogId;
        videoPausedByTab = tabVisibility < 0.01f;
        if (videoPausedByTab) {
            cancelResumeCapture();
            pauseBannerVideo();
            stopBlur();
        }
        isProfileOpen = true;
        openAnimDone = false;
        restoreAvatarState(topView, dialogId);
        if (appPaused && !ApplicationLoader.mainInterfacePaused) {
            appPaused = false;
        }
        ctrl.ensureStarted();
        boolean texOnThisTv = isVideoAttachedTo(topView);
        if (!topViewChanged || texOnThisTv) {
            resumePlayerIfReady();
        } else {
        }
        if (curIv && videoPlayer == null && videoTexture == null) {
            firstCommitTime = 0;
            setupVideoAfter = 0;
        }
        cancelProfileRedraws();
        profileRedraw = new Runnable() {
            @Override public void run() {
                if (profileRedraw == this && isProfileOpen && !appPaused && !videoPausedByTab) postInv();
            }
        };
        for (long d : new long[]{150, 500, 1200, 2200}) {
            AndroidUtilities.runOnUIThread(profileRedraw, d);
        }
        postInv();
    }

    public void onProfilePaused() {
        onProfilePaused(null, rendererAccount);
    }
    public void onProfileFullyHidden(ViewGroup topView, int account, long dialogId) {
        if (!isCurrentProfile(topView, account, dialogId)) return;
        profileCoveredByNavigation = true;
        onProfilePaused(topView, account);
    }
    public void onProfileFullyVisible(ViewGroup topView, int account, long dialogId) {
        if (!isCurrentProfile(topView, account, dialogId)) return;
        boolean returningFromNavigation = profileCoveredByNavigation;
        profileCoveredByNavigation = false;
        if (profileExitActive) endProfileExit(topView, account, dialogId);
        if (returningFromNavigation && okBmp(videoCrossfadeBitmap) && vidFreeze != null) {
            resumeAudioUnchanged = true;
            resumeFadeWaitingForFrame = true;
        }
        resumePlayerIfReady();
    }

    public void onProfilePaused(ViewGroup topView, int account) {
        if (!isActiveAccount(account) || viewedAccount != account) return;
        if (topView != null && currentTopView != null && topView != currentTopView) {
            return;
        }
        cancelProfileRedraws();
        releaseOutgoingAudio();
        saveAvatarState(topView);
        if (profileInfoViewport != null && !profileInfoViewport.frozen) clearProfileInfoViewport();
        cancelResumeCapture();
        isProfileOpen = false;
        openAnimDone = false;
        setupVideoAfter = 0;
        clearSettleState();
        stopBlur();
        pauseBannerVideo();
    }

    public void onProfileDestroyed(long dialogId) {
        onProfileDestroyed(null, rendererAccount, dialogId);
    }

    private void forgetProfileFrame(long dialogId) {
        frameBfByEid.remove(dialogId);
        frameIvByEid.remove(dialogId);
        photoFadeKey.remove(dialogId);
        photoFadeStart.remove(dialogId);
    }

    public void onProfileDestroyed(ViewGroup topView, int account, long dialogId) {
        if (topView != null) {
            pausedAvatarStates.remove(topView);
            bannerHosts.remove(topView);
        }
        if (!isActiveAccount(account)) return;
        if (viewedAccount != account) {
            if (dialogId != 0 && viewedAccount == -1) forgetProfileFrame(dialogId);
            return;
        }
        if (dialogId != 0 && viewedProfileId != 0 && dialogId != viewedProfileId) {
            forgetProfileFrame(dialogId);
            return;
        }
        if (topView != null && currentTopView != null && topView != currentTopView) {
            return;
        }
        if (dialogId != 0) {
            forgetProfileFrame(dialogId);
        }
        resetState();
        removeAvatarObserver();
        clearProfileViews();
    }

    public void onOverlayOpen() {
        onOverlayOpen(LEGACY_OVERLAY_OWNER);
    }

    public void onOverlayOpen(Object owner) {
        Object key = owner != null ? owner : LEGACY_OVERLAY_OWNER;
        synchronized (overlayOwnersLock) {
            if (!overlayOwners.add(key)) {
                return;
            }
            overlayOpen = true;
        }
        releaseOutgoingAudio();
        cancelResumeCapture();
        stopBlur();
        pauseBannerVideo();
    }

    public void onOverlayClose() {
        onOverlayClose(LEGACY_OVERLAY_OWNER);
    }

    public void onOverlayClose(Object owner) {
        Object key = owner != null ? owner : LEGACY_OVERLAY_OWNER;
        synchronized (overlayOwnersLock) {
            if (!overlayOwners.remove(key)) {
                return;
            }
            overlayOpen = !overlayOwners.isEmpty();
            if (overlayOpen) {
                return;
            }
        }
        boolean playGate = videoPlayer != null && vidReady && isProfileOpen && !appPaused && !videoPausedByTab;
        if (playGate) {
            resumePlayerIfReady();
        }
    }

    public void onTabVisibilityChanged(float visibility) {
        onTabVisibilityChanged(currentTopView, viewedAccount, viewedProfileId, visibility);
    }

    public void onTabVisibilityChanged(ViewGroup topView, int account, long dialogId, float visibility) {
        if (!isCurrentProfile(topView, account, dialogId) || !BannerConfig.enabled) return;
        if (visibility < 0.01f) {
            if (!videoPausedByTab) {
                releaseOutgoingAudio();
                cancelResumeCapture();
                videoPausedByTab = true;
                pauseBannerVideo();
                stopBlur();
            }
        } else {
            if (videoPausedByTab) {
                videoPausedByTab = false;
                boolean showGate = isProfileOpen && videoPlayer != null && vidReady && !appPaused && !overlayOpen;
                if (showGate) {
                    resumePlayerIfReady();
                }
                invalidateTopView();
            }
        }
    }

    public void onAppPause() {
        releaseOutgoingAudio();
        cancelResumeCapture();
        appPaused = true;
        ctrl.onAppVisibilityChanged();
        stopBlur();
        pauseBannerVideo();
    }
    private void pauseBannerVideo() {
        removalTick = 0;
        freshCoverRevealTick = 0;
        final VideoPlayer player = videoPlayer;
        if (player == null) return;
        if (lifecyclePausedPlayer != player || lifecyclePausedSession != videoSessionId) {
            lifecyclePausedPlayer = player;
            lifecyclePausedSession = videoSessionId;
            lifecycleResumeWanted = player.canAutoStartTransientPlayback() && (player.isPlaying() || !vidReady);
        }
        try {
            player.pause();
        } catch (Throwable e) {
            FileLog.e("nimarko-banner: pause video failed", e);
        }
    }

    public void onAppResume() {
        appPaused = false;
        ctrl.onAppVisibilityChanged();
        final long sessionId = videoSessionId;
        final VideoPlayer player = videoPlayer;
        final String path = curVidPath;
        if (player != null && vidReady) {
            AndroidUtilities.runOnUIThread(() -> {
                if (isCurrentVideoSession(sessionId, player, path)) {
                    resumePlayerIfReady();
                }
            });
        }
        if (!preferencesLoadRequested) {
            Context context = ApplicationLoader.applicationContext;
            if (context != null) {
                preferencesLoadRequested = Utilities.globalQueue.postRunnable(() -> {
                    try {
                        context.getSharedPreferences(BannerConfig.PREFS, Context.MODE_PRIVATE);
                    } catch (IllegalStateException ignored) {
                    }
                });
            }
        }
    }

    private boolean canResumeBannerPlayer(VideoPlayer player) {
        return BannerConfig.enabled && player != null && player == videoPlayer && player.canAutoStartTransientPlayback()
                && (player.isPlaying() || lifecyclePausedPlayer != player
                    || lifecyclePausedSession != videoSessionId || lifecycleResumeWanted);
    }

    private void resumeBannerPlayer(VideoPlayer player) {
        if (!canResumeBannerPlayer(player)) return;
        try {
            player.play();
            if (player == videoPlayer && player.isPlaying()) lifecyclePausedPlayer = null;
        } catch (Throwable ignored) {}
    }

    private void resumePlayerIfReady() {
        final long sessionId = videoSessionId;
        final VideoPlayer player = videoPlayer;
        final String path = curVidPath;
        if (!isCurrentVideoSession(sessionId, player, path) || !vidReady || !canResumeBannerPlayer(player)) {
            return;
        }
        if (appPaused || videoPausedByTab || overlayOpen || !isProfileOpen || profileCoveredByNavigation || profileExitActive
                || removingPath != null) {
            return;
        }
        if (!isVideoAttachedTo(currentTopView)) {
            invalidateTopView();
            return;
        }
        if (resumeCaptureTimeout != null) return;
        if (!waitFrame && videoFrameReady && vidFreeze != null
                && okBmp(freezeBmp) && pathEq(frozenPath, path)) {
            Bitmap cover = freezeBmp;
            freezeBmp = null;
            frozenPath = null;
            resumeAudioUnchanged = true;
            armResumeCrossfade(cover);
        }
        if (!player.isPlaying() && okBmp(videoCrossfadeBitmap) && vidFreeze != null) {
            resumeAudioUnchanged = true;
            resumeFadeWaitingForFrame = true;
        }
        if (!player.isPlaying() && videoFrameReady && vidFirstFrameTime > 0
                && !waitFrame && videoTexture.isAvailable() && videoTexture.getAlpha() >= 0.99f
                && vidFreeze != null && !okBmp(freezeBmp) && !okBmp(videoCrossfadeBitmap)) {
            final int generation = ++resumeCaptureGeneration;
            final TextureView texture = videoTexture;
            resumeAudioUnchanged = true;
            resumeCaptureTimeout = () -> finishResumeCapture(generation, sessionId, player, path, texture, null);
            applyAudioVolume(lastAudioExtra);
            AndroidUtilities.runOnUIThread(resumeCaptureTimeout, 200);
            captureVideoFrameAsync(sessionId, path, frame -> AndroidUtilities.runOnUIThread(
                    () -> finishResumeCapture(generation, sessionId, player, path, texture, frame)));
            return;
        }
        applyAudioVolume(lastAudioExtra);
        resumeBannerPlayer(player);
        startBlur();
        invalidateTopView();
    }
    private void cancelResumeCapture() {
        ++resumeCaptureGeneration;
        if (resumeCaptureTimeout != null) AndroidUtilities.cancelRunOnUIThread(resumeCaptureTimeout);
        resumeCaptureTimeout = null;
    }
    private void finishResumeCapture(int generation, long sessionId, VideoPlayer player, String path,
                                     TextureView texture, Bitmap frame) {
        if (generation != resumeCaptureGeneration || resumeCaptureTimeout == null) {
            recycle(frame);
            return;
        }
        cancelResumeCapture();
        if (!isCurrentVideoSession(sessionId, player, path) || texture != videoTexture
                || !isVideoAttachedTo(currentTopView) || appPaused || videoPausedByTab
                || overlayOpen || !isProfileOpen || profileCoveredByNavigation || profileExitActive
                || !canResumeBannerPlayer(player)) {
            recycle(frame);
            return;
        }
        armResumeCrossfade(frame);
        applyAudioVolume(lastAudioExtra);
        resumeBannerPlayer(player);
        startBlur();
        invalidateTopView();
    }

    private void resetState() {
        cancelProfileRedraws();
        clearBannerRemoval();
        removalVideoHidden = false;
        lastPhotoAlpha = 0f;
        profileCoveredByNavigation = false;
        isProfileOpen = false; openAnimDone = false; animDoneTime = 0; frameTime = 0;
        firstCommitTime = 0;
        suppressBg = false;
        headerExtraHint = 0;
        frameLastExtra = -999f; setupVideoAfter = 0; videoPausedByTab = false;
        frameLastExpand = -1f;
        videoHierarchyGeneration++;
        destroyVideo();
        avAlpha.clear(); avTimes.clear(); avBase.clear(); avAnim.clear(); avShow.clear();
        clearAvatarResumeHold();
        clearSettleState();
        maxEh = 0; matKeyW = -1; matKeyY1 = -1; matKeyBw = -1; matKeyBh = -1; grad = null; gradKeyY1q = -1;
        lastDa = -1; lastBa = -1f; lastLh = 0; lastVol = -1f;
        viewedAccount = -1; viewedProfileId = 0; maxVh = 0;
        curBf = null; curIv = false; curLoading = false;
        avViewsKey = 0; avLastAlpha = -1f; avLastGifts = -1f; avSvVis = -1;
        entryAlpha = 1f;
        lastFadeA = -1f; lastFadeGifts = -1f; vidFirstFrameTime = 0;
        profileExitActive = false; profileExitEid = 0;
        profileExitAvatarAlpha = 1f; profileExitAvatarProgress = 1f;
        lastFxExtra = -1; lastFxExpand = -1;
        clearXfade();
        clearBmpsKeepLru();
        suppressActionsColor = false; suppressGifts = false;
    }

    private void clearBmpsKeepLru() {
        maxEh = 0; matKeyW = -1; matKeyY1 = -1; matKeyBw = -1; matKeyBh = -1; grad = null; gradKeyY1q = -1;
    }

    public static void trimMemoryIfInitialized() {
        BannerRenderer renderer = instance;
        if (renderer == null) return;
        renderer.memoryGeneration++;
        renderer.blurBmps.trimUnused();
        renderer.bitmaps.trimUnused();
        renderer.avBmpByEid.trimUnused();
    }

    private Set<String> visiblePhotoKeys() {
        Set<String> keys = new HashSet<>();
        if (curBf != null) keys.add(curBf);
        String displayed = frameBfByEid.get(viewedProfileId);
        if (displayed != null) keys.add(displayed);
        String fading = photoFadeKey.get(viewedProfileId);
        if (fading != null && fading.startsWith("f")) keys.add(fading.substring(1));
        return keys;
    }

    private static String blurKey(Bitmap bitmap) {
        return System.identityHashCode(bitmap) + ":" + bitmap.getWidth() + "x" + bitmap.getHeight();
    }

    private static void keepBlur(Set<String> keys, Bitmap bitmap) {
        if (okBmp(bitmap)) keys.add(blurKey(bitmap));
    }

    private Set<String> visibleBlurKeys() {
        Set<String> keys = new HashSet<>();
        for (String path : visiblePhotoKeys()) keepBlur(keys, bitmaps.get(path));
        keepBlur(keys, cachedAvatarBitmap(viewedProfileId));
        keepBlur(keys, removingPhoto);
        keepBlur(keys, xfadeBmp);
        keepBlur(keys, freezeBmp);
        return keys;
    }

    private void clearBmps() {
        bitmaps.clearAll(); blurBmps.clearAll();
        maxEh = 0; matKeyW = -1; matKeyY1 = -1; matKeyBw = -1; matKeyBh = -1; grad = null; gradKeyY1q = -1;
    }

    private void markFirstCommit(double now) {
        if (firstCommitTime == 0) {
            firstCommitTime = now;
            if (headerExtraHint > maxEh) maxEh = headerExtraHint;
        }
    }

    private float collapseEnvelope(float rawColl) {
        double fc = firstCommitTime;
        if (fc <= 0) return rawColl;
        double el = (frameTime != 0 ? frameTime : t()) - fc;
        if (el >= COLL_SETTLE || el < 0) return rawColl;
        float p = (float) (el / COLL_SETTLE);
        float w = p * p * (3f - 2f * p);
        return rawColl * w;
    }



    public void getResumeFadeExclusion(View root, Rect out) {
        out.setEmpty();
        ViewGroup top = currentTopView;
        if (!BannerConfig.enabled || !isProfileOpen || top == null || !top.isShown()
                || top.getAlpha() <= 0f || !top.isAttachedToWindow() || top.getWindowToken() != root.getWindowToken()
                || getForegroundProgress(top, viewedAccount, viewedProfileId) <= 0f) return;
        if (!top.getGlobalVisibleRect(out)) {
            out.setEmpty();
            return;
        }
        root.getLocationInWindow(resumeFadeRootLocation);
        out.offset(-resumeFadeRootLocation[0], -resumeFadeRootLocation[1]);
        if (!out.intersect(0, 0, root.getWidth(), root.getHeight())) out.setEmpty();
    }


    public boolean isCurrentProfile(ViewGroup topView, int account, long eid) {
        return isActiveAccount(account) && viewedAccount == account
                && topView != null && currentTopView == topView && viewedProfileId == eid;
    }

    private boolean isVideoAttachedTo(ViewGroup topView) {
        return topView != null && videoTexture != null && videoTexture.getParent() == topView;
    }
    public boolean isVideoLayer(View child) {
        return child != null && (child == videoTexture || child == vidFreeze
                || child == vidBlur || child == vidContrast || child == vidDark);
    }

    public boolean beginProfileInfoViewport(ViewGroup host, int account, long eid, Object owner,
                                            int fromHeight, int toHeight) {
        if (Looper.myLooper() != Looper.getMainLooper() || owner == null
                || !isCurrentProfile(host, account, eid) || !isProfileOpen
                || !host.isAttachedToWindow() || profileExitActive
                || fromHeight <= 0 || toHeight <= 0) return false;
        ProfileInfoViewport viewport = profileInfoViewport;
        if (ownsProfileInfoViewport(host, account, eid, owner)) {
            if (viewport.fromHeight == fromHeight && viewport.toHeight == toHeight) return true;
            clearProfileInfoViewport();
            return false;
        }
        clearProfileInfoViewport();
        profileInfoViewport = new ProfileInfoViewport(host, account, accountGeneration, eid,
                owner, fromHeight, toHeight);
        host.addOnAttachStateChangeListener(viewportAttachListener);
        syncVideoViewport(toHeight);
        return true;
    }

    public boolean retargetProfileInfoViewport(ViewGroup host, int account, long eid, Object owner,
                                               int fromHeight, int toHeight) {
        if (Looper.myLooper() != Looper.getMainLooper()
                || !ownsProfileInfoViewport(host, account, eid, owner)) return false;
        if (fromHeight <= 0 || toHeight <= 0) {
            clearProfileInfoViewport();
            return false;
        }
        ProfileInfoViewport viewport = profileInfoViewport;
        viewport.fromHeight = fromHeight;
        viewport.toHeight = toHeight;
        viewport.layoutHeight = Math.max(viewport.layoutHeight, Math.max(fromHeight, toHeight));
        syncVideoViewport(toHeight);
        return true;
    }

    public int updateProfileInfoViewport(ViewGroup host, int account, long eid, Object owner, int height) {
        if (Looper.myLooper() != Looper.getMainLooper()
                || !ownsProfileInfoViewport(host, account, eid, owner)) return -1;
        ProfileInfoViewport viewport = profileInfoViewport;
        if (height < Math.min(viewport.fromHeight, viewport.toHeight)
                || height > Math.max(viewport.fromHeight, viewport.toHeight)) {
            if (height > 0) endProfileInfoViewport(host, account, eid, owner, height);
            else clearProfileInfoViewport();
            return -1;
        }
        int admitted = height;
        if (isVideoAttachedTo(host) && videoVisualProgress() > 0f && videoTexture.getHeight() > 0) {
            admitted = Math.min(admitted, videoTexture.getHeight());
        }
        viewport.logicalHeight = admitted;
        syncVideoViewport(height);
        return admitted;
    }

    public void endProfileInfoViewport(ViewGroup host, int account, long eid, Object owner, int height) {
        if (Looper.myLooper() != Looper.getMainLooper() || height <= 0
                || !ownsProfileInfoViewport(host, account, eid, owner)) return;
        ProfileInfoViewport viewport = profileInfoViewport;
        viewport.owner = null;
        viewport.settling = true;
        viewport.logicalHeight = viewport.layoutHeight = height;
        syncVideoViewport(height);
    }

    private boolean ownsProfileInfoViewport(ViewGroup host, int account, long eid, Object owner) {
        ProfileInfoViewport viewport = profileInfoViewport;
        return owner != null && viewport != null && viewport.owner == owner
                && viewport.host == host && viewport.account == account && viewport.eid == eid
                && viewport.generation == accountGeneration && !viewport.frozen && !viewport.settling
                && host.isAttachedToWindow() && isCurrentProfile(host, account, eid);
    }

    private void clearProfileInfoViewport() {
        ProfileInfoViewport viewport = profileInfoViewport;
        if (viewport == null) return;
        profileInfoViewport = null;
        viewport.host.removeOnAttachStateChangeListener(viewportAttachListener);
        collectVideoFxViews();
        for (View view : fxViews) if (view != null) view.setClipBounds(null);
        updateVidTransform(0, 0);
        if (vidFreeze != null) vidFreeze.invalidate();
        if (vidBlur != null) vidBlur.invalidate();
        if (vidContrast != null) vidContrast.invalidate();
    }

    private void collectVideoFxViews() {
        fxViews[0] = videoTexture;
        fxViews[1] = vidFreeze;
        fxViews[2] = vidBlur;
        fxViews[3] = vidContrast;
        fxViews[4] = vidDark;
    }

    private boolean hasLogicalVideoViewport(View view) {
        return profileInfoViewport != null && view != null
                && view.getParent() == profileInfoViewport.host;
    }

    private final class ViewportImageView extends ImageView {
        Bitmap photoCover;

        ViewportImageView(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            Drawable drawable = getDrawable();
            boolean photo = drawable instanceof BitmapDrawable
                    && ((BitmapDrawable) drawable).getBitmap() == photoCover && photoCover != null;
            if (!hasLogicalVideoViewport(this) && !photo) {
                super.onDraw(canvas);
                return;
            }
            int height = hasLogicalVideoViewport(this) ? profileInfoViewport.logicalHeight : getHeight();
            int save = canvas.save();
            try {
                canvas.clipRect(0, 0, getWidth(), height);
                drawViewportDrawable(canvas, drawable, getWidth(), height, photo ? (float) BANNER_BLEED : 1f);
            } finally {
                canvas.restoreToCount(save);
            }
        }
    }

    private void drawViewportDrawable(Canvas canvas, Drawable drawable, int width, int height, float bleed) {
        if (drawable instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) drawable;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                drawViewportDrawable(canvas, layers.getDrawable(i), width, height, bleed);
            }
            return;
        }
        if (!(drawable instanceof BitmapDrawable) || width <= 0 || height <= 0) return;
        BitmapDrawable image = (BitmapDrawable) drawable;
        Bitmap bitmap = image.getBitmap();
        if (!okBmp(bitmap)) return;
        int iw = bitmap.getWidth(), ih = bitmap.getHeight();
        if (iw <= 0 || ih <= 0) return;
        float scale = Math.max((float) width / iw, (float) height / ih) * bleed;
        coverViewportMatrix.setScale(scale, scale);
        coverViewportMatrix.postTranslate((width - iw * scale) / 2f, (height - ih * scale) / 2f);
        canvas.drawBitmap(bitmap, coverViewportMatrix, image.getPaint());
    }
    public float getProfileExitAlpha(ViewGroup topView, int account, long eid) {
        if (!isCurrentProfile(topView, account, eid) || !isVideoAttachedTo(topView)) return 1f;
        float exit = profileExitActive && profileExitEid == eid ? profileExitAvatarProgress : 1f;
        return removalVideoHidden ? 0f : exit * bannerRemovalAlpha();
    }

    private float bannerRemovalAlpha() {
        return removingPath == null ? 1f : (float) (0.5 + 0.5 * Math.cos(Math.PI * removalProgress));
    }

    private Bitmap bannerBitmap(String path) {
        if (profileInfoViewport != null && pathEq(path, frozenPath) && !isVideoPath(path)
                && okBmp(freezeBmp)) return freezeBmp;
        return removingPath != null && pathEq(path, removingPath) && okBmp(removingPhoto)
                ? removingPhoto : bitmaps.get(path);
    }

    private void clearBannerRemoval() {
        if (okBmp(removingPhoto)) bitmaps.put(removingPath, removingPhoto);
        removingPhoto = null;
        removingPath = null;
        removalProgress = removalTick = 0;
    }

    private BannerController.Resolved resolveBannerRemoval(BannerController.Resolved requested, double now) {
        if (removalVideoHidden && requested.path != null && isVideoAttachedTo(currentTopView)) {
            videoHierarchyGeneration++;
            removalVideoHidden = false;
            removingPath = curVidPath;
            removingVideo = true;
            removalProgress = 1;
            removalTick = 0;
        }
        if (removingPath == null && !removalVideoHidden && requested.path == null) {
            boolean displayedVideo = curVidPath != null && isVideoAttachedTo(currentTopView)
                    && videoVisualProgress() > 0f;
            String displayedPath = displayedVideo ? curVidPath : frameBfByEid.get(viewedProfileId);
            float visible = getForegroundProgress(currentTopView, viewedAccount, viewedProfileId);
            if (displayedPath != null && visible > 0f) {
                removingForeground = visible;
                removingVideo = displayedVideo || Boolean.TRUE.equals(frameIvByEid.get(viewedProfileId));
                removingPath = removingVideo ? displayedPath : photoReplacementPath(viewedProfileId, displayedPath, now);
                removalPhotoAlpha = lastPhotoAlpha;
                removalProgress = 0;
                removalTick = 0;
                if (!removingVideo) removingPhoto = bitmaps.remove(removingPath);
                cancelResumeCapture();
                if (videoTexture != null) videoTexture.animate().cancel();
                if (vidFreeze != null) vidFreeze.animate().withEndAction(null).cancel();
                if (vidXfade != null) vidXfade.cancel();
                if (videoBlurTransition != null) videoBlurTransition.pause();
                releaseOutgoingAudio();
                stopBlur();
                pauseBannerVideo();
                applyAudioVolume(lastAudioExtra);
            }
        }
        if (removingPath == null) return requested;
        boolean restoring = requested.path != null;
        if (appPaused || overlayOpen || videoPausedByTab || !isProfileOpen
                || profileCoveredByNavigation || profileExitActive) {
            removalTick = 0;
        } else {
            double delta = removalTick > 0 ? Math.max(0, now - removalTick) / FADE_DUR : 0;
            removalTick = now;
            removalProgress = clamp01(removalProgress + (restoring ? -delta : delta));
            if (!restoring && removalProgress >= 1) {
                photoFadeKey.remove(viewedProfileId);
                photoFadeStart.remove(viewedProfileId);
                removalVideoHidden = removingVideo;
                clearBannerRemoval();
                return requested;
            }
            if (restoring && removalProgress <= 0) {
                if (!removingVideo && photoFadeStart.containsKey(viewedProfileId)) {
                    double phase = Math.acos(1.0 - 2.0 * clamp01(removalPhotoAlpha)) / Math.PI;
                    photoFadeStart.put(viewedProfileId, now - phase * FADE_DUR);
                }
                clearBannerRemoval();
                if (videoBlurTransition != null) videoBlurTransition.resume();
                if (videoTexture != null && vidFirstFrameTime > 0 && videoCrossfadeBitmap == null) {
                    videoTexture.animate().alpha(1f).setDuration(VID_FADE)
                            .setInterpolator(new AccelerateDecelerateInterpolator())
                            .setUpdateListener(animation -> invalidateTopView()).start();
                }
                resumePlayerIfReady();
                return requested;
            }
            postInv();
        }
        return new BannerController.Resolved(removingPath, removingVideo, false);
    }

    public FrameDecision prepareFrame(ViewGroup topView, int account, long eid, float extra, int w, int y1Hint,
                                      boolean openAnim, boolean transAnim, boolean searchMode,
                                      float expand, int playProfileAnimation, boolean hasMainTabs,
                                      boolean profileClosing,
                                      int headerExtra) {
        try {
            if (!ensureAccount(account)) {
                decision.suppressBackground = false;
                return decision;
            }
            if (!isCurrentProfile(topView, account, eid)) {
                return prepareFrameNonCommitted(topView, eid);
            }
            if (headerExtra > 0) headerExtraHint = headerExtra;
            int h = topView.getMeasuredHeight();
            if (w <= 0 || h <= 0) { decision.suppressBackground = suppressBg; return decision; }

            double now = t();
            frameTime = now;

            markFirstCommit(now);
            ctrl.maybeKickLoad(eid);
            BannerController.Resolved resolved = resolveBannerRemoval(ctrl.resolve(eid), now);

            if (removingPath == null && extra == frameLastExtra && expand == frameLastExpand && avAnim.isEmpty() && blurFadeStart == 0.0
                    && isVideoAvatarStateSettled(eid, expand)
                    && videoPlayer != null && isVideoAttachedTo(topView)
                    && curVidPath != null && curVidPath.equals(curBf) && curBf != null
                    && pathEq(curBf, resolved.path) && !resolved.loading && !searchMode
                    && !showingPh && !curLoading
                    && openAnimDone && !(openAnim || transAnim)) {
                boolean qpHide = ctrl.shouldHideAvatar(eid);
                suppressGifts = qpHide && (getOr(avAlpha, eid, 1f) <= 0.05f);
                suppressActionsColor = true;
                suppressBg = vidReady && videoVisualProgress() >= 1f;
                decision.suppressBackground = suppressBg;
                return decision;
            }
            frameLastExtra = extra;
            frameLastExpand = expand;
            boolean animNow = (openAnim || transAnim) && !profileClosing;

            if (hasMainTabs) {
                if (!openAnimDone) { openAnimDone = true; animDoneTime = now; }
            } else {
                if (animNow) {
                    if (openAnimDone) {
                        boolean freshOpen = firstCommitTime > 0 && (now - firstCommitTime) < COLL_SETTLE;
                        if (openAnim && !freshOpen) {
                            if (videoPlayer != null || videoTexture != null) scheduleDestroyVideo();
                            decision.suppressBackground = suppressBg;
                            return decision;
                        }
                        if (!openAnim && videoTexture != null && videoPlayer != null && vidReady
                                && videoVisualProgress() >= 1f
                                && (!okBmp(freezeBmp) || !pathEq(frozenPath, curVidPath))) {
                            try { captureFreezeFrame(); } catch (Throwable ignored) {}
                        }
                        if (!freshOpen) {
                            decision.suppressBackground = suppressBg;
                            return decision;
                        }
                    }
                } else {
                    if (!openAnimDone) { openAnimDone = true; animDoneTime = now; }
                }
            }

            if (searchMode) {
                clearBannerRemoval();
                if (videoPlayer != null || videoTexture != null) scheduleDestroyVideo();
                suppressBg = false;
                decision.suppressBackground = false;
                suppressActionsColor = false;
                suppressGifts = false;
                return decision;
            }

            if (eid == 0) { decision.suppressBackground = suppressBg; return decision; }

            BannerController.Resolved r = resolved;
            String bf = r.path;
            boolean iv = r.isVideo;
            String displayedPath = frameBfByEid.get(eid);
            boolean keepPhoto = iv && (!isVideoAttachedTo(topView)
                    || profileInfoViewport != null && videoTexture.getHeight() <= 0) && bannerHosts.contains(topView)
                    && !Boolean.TRUE.equals(frameIvByEid.get(eid)) && displayedPath != null
                    && !isVideoPath(displayedPath);
            frameBfByEid.put(eid, keepPhoto ? displayedPath : bf);
            frameIvByEid.put(eid, keepPhoto ? false : iv);
            curBf = bf; curIv = iv; curLoading = r.loading;
            lastAudioExtra = extra;

            boolean wantHide = ctrl.shouldHideAvatar(eid);
            boolean hide = wantHide && canCoverAvatar(topView, eid);
            boolean entering = openAnim && playProfileAnimation == 1 && !profileClosing;
            if (entering) entryAlpha = clamp01(expand);
            else if (!hide || !avAnim.contains(eid)) entryAlpha = 1f;
            if (removingPath == null && !hide && avAlpha.containsKey(eid)
                    && !profileExitActive && (wantHide || !canCoverAvatar(topView, eid))) {
                restoreVisibleAvatar(eid);
            }
            updateAvFade(eid, removingPath == null && hide, now, openAnim, playProfileAnimation, entering ? 0f : expand);
            suppressGifts = hide && (getOr(avAlpha, eid, 1f) <= 0.05f);
            if (!avAnim.isEmpty()) postInv();

            showingPh = false;

            boolean avatarFallback = bf == null && BannerConfig.useAvatar && ctrl.hasNoRealBanner(eid);
            if (avatarFallback) {
                avatarBitmapFor(eid);
            }


            if (removingPath != null) {
                suppressBg = false;
                suppressActionsColor = bannerRemovalAlpha() > 0f;
            } else if (bf != null) {
                if (iv) {
                    boolean freshOpen = firstCommitTime > 0 && (now - firstCommitTime) < COLL_SETTLE;
                    if (!animNow || hasMainTabs || freshOpen) {
                        if (setupVideoAfter == 0.0) setupVideoAfter = now + 0.1;
                        if (now < setupVideoAfter && videoPlayer == null && videoTexture == null) {
                            try { topView.postInvalidateOnAnimation(); } catch (Throwable ignored) {}
                        } else {
                            if (pathEq(curVidPath, ctrl.placeholderPath()) && !bf.equals(ctrl.placeholderPath())) {
                                try { captureXfadeBmp(); } catch (Throwable ignored) {}
                            } else if (xfadeBmp != null && Boolean.TRUE.equals(frameIvByEid.get(eid))) {
                                try { clearXfade(); } catch (Throwable ignored) {}
                            }
                            scheduleSetupVideo(topView, bf, w, y1Hint);
                        }
                    }
                    boolean texShown = vidReady && videoVisualProgress() >= 1f;
                    suppressBg = videoPlayer != null && isVideoAttachedTo(topView) && texShown;
                } else {
                    if (videoPlayer != null || videoTexture != null) {
                        boolean canReplace = isProfileOpen && !appPaused && !overlayOpen && !videoPausedByTab
                                && !profileCoveredByNavigation && !profileExitActive;
                        if (!canReplace || videoReplacementInFlight() || !prepareReplacementFrame(bf)) {
                            frameBfByEid.put(eid, curVidPath);
                            frameIvByEid.put(eid, true);
                            suppressBg = videoVisualProgress() >= 1f;
                            decision.suppressBackground = suppressBg;
                            if (canReplace) postInv();
                            return decision;
                        }
                        try { captureXfadeBmp(); } catch (Throwable ignored) {}
                        photoFadeKey.remove(eid);
                        photoFadeStart.remove(eid);
                        scheduleDestroyVideo();
                    }
                    Bitmap cached = bannerBitmap(bf);
                    if (!okBmp(cached)) preloadBmp(bf);
                    double pfs = photoFadeStart.getOrDefault(eid, 0.0);
                    suppressBg = okBmp(cached) && !cached.hasAlpha() && pfs > 0 && ("f" + bf).equals(photoFadeKey.get(eid))
                            && (now - pfs) >= FADE_DUR;
                }
                suppressActionsColor = true;
            } else {
                boolean avatarShown = avatarFallback && okBmp(cachedAvatarBitmap(eid));
                double afs = photoFadeStart.getOrDefault(eid, 0.0);
                suppressBg = avatarShown && afs > 0 && avatarFadeKey(eid).equals(photoFadeKey.get(eid))
                        && (now - afs) >= FADE_DUR;
                suppressActionsColor = avatarShown;
                if (videoPlayer != null || videoTexture != null) {
                    if (pathEq(curVidPath, ctrl.placeholderPath())) {
                        try { captureXfadeBmp(); } catch (Throwable ignored) {}
                    }
                    scheduleDestroyVideo();
                }
                if (xfadeBmp != null && !pathEq(curVidPath, ctrl.placeholderPath())) {
                    try { clearXfade(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
        }
        decision.suppressBackground = suppressBg;
        return decision;
    }

    private FrameDecision prepareFrameNonCommitted(ViewGroup topView, long eid) {
        boolean sb = false;
        try {
            String bf;
            boolean iv;
            if (eid == viewedProfileId) {
                bf = frameBfByEid.get(eid);
                iv = Boolean.TRUE.equals(frameIvByEid.get(eid));
            } else {
            BannerController.Resolved r = ctrl.resolve(eid);
                bf = r.path;
                iv = r.isVideo;
            frameBfByEid.put(eid, bf);
            frameIvByEid.put(eid, iv);
            }
            AvatarFadeState state = pausedAvatarStates.get(topView);
            if (state != null && state.dialogId == eid && getForegroundProgress(topView, viewedAccount, eid) <= 0f) {
                state.restore();
            }
            double now = t();
            if (bf != null && iv) {
                sb = isVideoAttachedTo(topView) && pathEq(bf, curVidPath)
                        && videoVisualProgress() >= 1f;
            } else if (bf != null && !iv) {
                Bitmap cached = bannerBitmap(bf);
                double pfs = photoFadeStart.getOrDefault(eid, 0.0);
                sb = okBmp(cached) && !cached.hasAlpha() && pfs > 0
                        && ("f" + bf).equals(photoFadeKey.get(eid))
                        && (now - pfs) >= FADE_DUR;
            } else if (bf == null && BannerConfig.useAvatar && ctrl.hasNoRealBanner(eid)) {
                double afs = photoFadeStart.getOrDefault(eid, 0.0);
                sb = okBmp(avatarBitmapFor(eid)) && afs > 0
                        && avatarFadeKey(eid).equals(photoFadeKey.get(eid))
                        && (now - afs) >= FADE_DUR;
            }
        } catch (Throwable ignored) {}
        decision.suppressBackground = sb;
        return decision;
    }

    private static boolean pathEq(String a, String b) { return a != null && a.equals(b); }
    private static float getOr(Map<Long, Float> m, long k, float def) { Float v = m.get(k); return v == null ? def : v; }


    private void updateAvFade(long eid, boolean hide, double now,
                              boolean openAnim, int playProfileAnimation, float exp) {
        try {
            if (profileExitActive && profileExitEid == eid) return;

            if (avatarResumeHoldView == currentTopView && avatarResumeHoldDialogId == eid) {
                if (!ctrl.shouldHideAvatar(eid) || now >= avatarResumeHoldUntil) {
                    clearAvatarResumeHold();
                } else if (!hide) {
                    setAvAlpha(getOr(avAlpha, eid, 0f), lastFadeGifts < 0f ? 0f : lastFadeGifts);
                    postInv();
                    return;
                } else {
                    clearAvatarResumeHold();
                    float restoredAlpha = getOr(avBase, eid, getOr(avAlpha, eid, 0f));
                    if (restoredAlpha > 0.001f && restoredAlpha < 0.999f) {
                        avAnim.add(eid);
                        anchorFadeStart(eid, restoredAlpha, now);
                    }
                }
            }
            if (!hide) {
                if (!avAlpha.containsKey(eid)) return;
                float ca = getOr(avAlpha, eid, 1f);
                if (ca >= 0.999f) {
                    setAvAlpha(1f, 1f);
                    avAlpha.remove(eid); avTimes.remove(eid);
                    avAnim.remove(eid); avBase.remove(eid); avShow.remove(eid);
                    return;
                }
                if (!avShow.contains(eid)) {
                    avShow.add(eid); avAnim.add(eid); avBase.remove(eid);
                    anchorFadeStart(eid, 1f - ca, now);
                }
                double el = now - getOr(avTimes, eid, now);
                double p = Math.max(0.0, el / AV_HIDE_DUR);
                float fa = (float) Math.min(1.0, 1.0 - smoothFade(p));
                if (Math.abs(fa - ca) >= 0.003f || fa >= 0.999f) { setAvAlpha(fa, fa); avAlpha.put(eid, fa); }
                postInv();
                return;
            }

            if (openAnim && playProfileAnimation == 2) return;
            boolean wasShowing = avShow.remove(eid);
            float ca = getOr(avAlpha, eid, -1f);
            boolean hasBl = avBase.containsKey(eid);
            boolean isA = avAnim.contains(eid);
            if (ca < 0) {
                if (!isA) {
                    avAnim.add(eid); avAlpha.put(eid, 1f); avTimes.put(eid, now);
                    setAvAlpha(1f, 1f); postInv();
                }
                return;
            }
            if (wasShowing) { avAnim.add(eid); anchorFadeStart(eid, ca, now); }
            if (exp > 0f) {
                float bl = getOr(avBase, eid, ca);
                if (isA || wasShowing) {
                    bl = (float) smoothFade((now - getOr(avTimes, eid, now)) / AV_HIDE_DUR);
                    if (bl <= 0f) avAnim.remove(eid);
                    else postInv();
                }
                avBase.put(eid, bl);
                float na = clamp01(bl + exp * (1f - bl));
                if (Math.abs(na - ca) >= 0.002f || Math.abs(bl - lastFadeGifts) >= 0.002f
                        || bl == 0f && lastFadeGifts != 0f) {
                    setAvAlpha(na, bl);
                    avAlpha.put(eid, na);
                }
                return;
            }
            if (hasBl) avBase.remove(eid);
            if (!isA && !wasShowing) {
                if (ca != 0f || hasBl) { setAvAlpha(0f, 0f); avAlpha.put(eid, 0f); }
                return;
            }
            double el = now - getOr(avTimes, eid, now);
            if (el < AV_HIDE_DUR) {
                float fa = (float) smoothFade(el / AV_HIDE_DUR);
                if (hasBl || Math.abs(fa - ca) >= 0.003f) { setAvAlpha(fa, fa); avAlpha.put(eid, fa); }
                postInv();
                return;
            }
            avAnim.remove(eid); avAlpha.put(eid, 0f); setAvAlpha(0f, 0f);
        } catch (Throwable ignored) {}
    }

    private static double getOr(Map<Long, Double> m, long k, double def) { Double v = m.get(k); return v == null ? def : v; }

    private static double smoothFade(double p) {
        if (p <= 0.0) return 1.0;
        if (p >= 1.0) return 0.0;
        return 1.0 - p * p * (3.0 - 2.0 * p);
    }

    private static double fadeProgressForAlpha(float alpha) {
        double a = Math.max(0.0, Math.min(1.0, alpha));
        double p = 0.5 - Math.sin(Math.asin(2.0 * a - 1.0) / 3.0);
        return Math.max(0.0, Math.min(1.0, p));
    }

    private void anchorFadeStart(long eid, float currentAlpha, double now) {
        double p = fadeProgressForAlpha(currentAlpha);
        avTimes.put(eid, now - (p * AV_HIDE_DUR));
    }

    private void setAvAlpha(float a, float giftsA) {
        float af = a <= 0.001f ? 0f : (a >= 0.999f ? 1f : clamp01(a));
        float gf = giftsA <= 0.001f ? 0f : (giftsA >= 0.999f ? 1f : clamp01(giftsA));
        lastFadeA = a; lastFadeGifts = giftsA;
        avLastAlpha = af;
        avLastGifts = gf;

        if (avatarContainer != null) {
            setViewAlphaIfNeeded(avatarContainer, af);
        } else {
            setViewAlphaIfNeeded(avatarImage, af);
        }
        if (storyView != null) {
            try {
                setViewAlphaIfNeeded(storyView, viewedProfileId > 0 ? af * entryAlpha : af);
            } catch (Throwable ignored) {}
        }
        setViewAlphaIfNeeded(giftsView, gf * entryAlpha);
    }

    private static void setViewAlphaIfNeeded(View view, float alpha) {
        if (view == null) return;
        try {
            if (Math.abs(view.getAlpha() - alpha) >= 0.001f) {
                view.setAlpha(alpha);
            }
        } catch (Throwable ignored) {}
    }

    public void reassertAvatarFade() {
        try {
            long eid = viewedProfileId;
            if (eid == 0 || lastFadeA < 0) return;
            if (profileExitActive && profileExitEid == eid) {
                applyProfileExitAvatarAlpha();
                return;
            }
            if (!ctrl.shouldHideAvatar(eid)) return;
            Float target = avAlpha.get(eid);
            if (target == null) return;
            float alpha = target;
            if (removingPath == null) {
                boolean video = Boolean.TRUE.equals(frameIvByEid.get(eid));
                float photo = video ? 0f : okBmp(xfadeBmp) ? 1f : lastPhotoAlpha;
                if (photo < 1f) alpha = Math.max(alpha, 1f - Math.max(photo, videoVisualProgress()));
            }
            setAvAlpha(alpha, lastFadeGifts);
        } catch (Throwable ignored) {}
    }

    public float getForegroundProgress(ViewGroup topView, int account, long eid) {
        try {
            if (!isActiveAccount(account) || eid == 0) return 0f;
            String bf = frameBfByEid.get(eid);
            boolean iv = Boolean.TRUE.equals(frameIvByEid.get(eid));
            boolean committed = isCurrentProfile(topView, account, eid);
            if (committed && removingPath != null) return removingForeground * bannerRemovalAlpha();
            float retainedVideo = committed && bf != null && isVideoAttachedTo(topView)
                    ? videoVisualProgress() : 0f;
            if (retainedVideo > 0f) bannerHosts.add(topView);
            if (bf != null && iv) {
                return committed ? retainedVideo
                        : isVideoAttachedTo(topView) && pathEq(bf, curVidPath) ? videoVisualProgress() : 0f;
            }

            if (committed && okBmp(xfadeBmp)) {
                return 1f;
            }

            String key;
            Bitmap bmp;
            if (bf != null) {
                key = "f" + bf;
                bmp = bannerBitmap(bf);
            } else if (BannerConfig.useAvatar && ctrl.hasNoRealBanner(eid)) {
                key = avatarFadeKey(eid);
                bmp = cachedAvatarBitmap(eid);
            } else {
                return 0f;
            }
            if (!okBmp(bmp) || !key.equals(photoFadeKey.get(eid))) return retainedVideo;
            double fs = photoFadeStart.getOrDefault(eid, 0.0);
            if (fs <= 0) return retainedVideo;
            double progress = clamp01((t() - fs) / FADE_DUR);
            progress = 0.5 - 0.5 * Math.cos(Math.PI * progress);
            if (avAnim.contains(eid) && ctrl.shouldHideAvatar(eid)) {
                progress = Math.max(progress, 1.0 - getOr(avAlpha, eid, 1f));
            }
            return Math.max(retainedVideo, clamp01(progress));
        } catch (Throwable ignored) {
            return 0f;
        }
    }
    private boolean isVideoAvatarStateSettled(long eid, float expand) {
        if (!ctrl.shouldHideAvatar(eid)) return !avAlpha.containsKey(eid);
        return vidReady && vidFirstFrameTime > 0 && avAlpha.containsKey(eid) && canCoverAvatar(currentTopView, eid)
                && Math.abs(getOr(avAlpha, eid, 1f) - clamp01(expand)) < .001f;
    }

    private float videoVisualProgress() {
        float progress = 0f;
        try {
            if (hasVisibleVideoFrame(currentTopView)) {
                progress = Math.max(progress, videoTexture.getAlpha());
            }
            if (hasVisibleVideoCover(currentTopView)) {
                progress = Math.max(progress, vidFreeze.getAlpha());
            }
        } catch (Throwable ignored) {}
        return clamp01(progress);
    }


    public void drawImageBanner(Canvas canvas, int w, int y1, float extra, int account, long callerEid) {
        int removalLayer = -1;
        try {
            if (!isActiveAccount(account) || canvas == null || w <= 0 || y1 <= 0) return;
            long eid = callerEid;
            if (eid == 0) return;
            double now = t();
            boolean ownsXfade = viewedAccount == account && viewedProfileId == eid;

            if (ownsXfade && removingPath != null) {
                removalLayer = canvas.saveLayerAlpha(0, 0, w, y1, Math.round(255 * bannerRemovalAlpha()));
            }
            String bf = frameBfByEid.get(eid);
            Boolean ivBoxed = frameIvByEid.get(eid);
            boolean iv = ivBoxed != null && ivBoxed;
            if (iv) return;

            if (ownsXfade && removingPath == null && bf != null && !iv) bf = photoReplacementPath(eid, bf, now);

            if (ownsXfade && bf != null && !iv) {
                String prevKey = photoFadeKey.get(eid);
                if (prevKey != null && prevKey.length() > 1 && prevKey.charAt(0) == 'f') {
                    String prevPath = prevKey.substring(1);
                    if (!prevPath.equals(bf) && !isVideoPath(prevPath)) {
                        armPhotoXfade(prevPath);
                    }
                }
            }

            Bitmap bmp = null;
            if (bf != null && !iv) {
                Bitmap cached = bannerBitmap(bf);
                if (okBmp(cached)) bmp = cached;
                else {
                    if (ownsXfade) drawXfadeOnly(canvas, w, y1, extra);
                    preloadBmp(bf);
                    return;
                }
            }
            if (!okBmp(bmp) && BannerConfig.useAvatar && ctrl.hasNoRealBanner(eid)) {
                Bitmap ab = avatarBitmapFor(eid);
                if (okBmp(ab)) bmp = ab;
            }
            if (!okBmp(bmp)) return;

            String dk = bf != null ? ("f" + bf) : avatarFadeKey(eid);
            String curKey = photoFadeKey.get(eid);
            if (!dk.equals(curKey)) { photoFadeKey.put(eid, dk); photoFadeStart.put(eid, now); }
            double fs = photoFadeStart.getOrDefault(eid, 0.0);
            int fa = 255;
            boolean needInv = false;
            if (fs > 0) {
                double pr = clamp01((now - fs) / FADE_DUR);
                pr = 0.5 - 0.5 * Math.cos(Math.PI * pr);
                if (ownsXfade && removingPath != null) pr = removalPhotoAlpha;
                if (!(ownsXfade && (removingPath != null || okBmp(xfadeBmp)))
                        && avAnim.contains(eid) && ctrl.shouldHideAvatar(eid)) {
                    double hideComplement = 1.0 - getOr(avAlpha, eid, 1f);
                    if (hideComplement > pr) { pr = hideComplement; needInv = true; }
                }
                fa = (int) (pr * 255);
                if (fa < 1) {
                    if (ownsXfade && removingPath == null && !okBmp(xfadeBmp)) lastPhotoAlpha = 0f;
                    if (ownsXfade) drawXfadeOnly(canvas, w, y1, extra);
                    postInv();
                    return;
                }
                if (pr < 1.0) needInv = true;
            }

            initPaints();
            int bw = bmp.getWidth(), bh = bmp.getHeight();
            if (bw <= 0 || bh <= 0) return;
            if (y1 <= 0) return;

            if (ownsXfade && extra > maxEh) maxEh = extra;
            float me = Math.max(Math.max(maxEh, extra), 400f);
            float coll = collapseEnvelope(clamp01(1.0 - extra / me));
            if (firstCommitTime > 0 && (now - firstCommitTime) < COLL_SETTLE) needInv = true;

            if (matKeyW != w || matKeyY1 != y1 || matKeyBw != bw || matKeyBh != bh) {
                float sc = (float) (Math.max(w / (double) bw, y1 / (double) bh) * BANNER_BLEED);
                float dx = (w - bw * sc) * 0.5f, dy = (y1 - bh * sc) * 0.5f;
                matrix.reset(); matrix.postScale(sc, sc); matrix.postTranslate(dx, dy);
                matKeyW = w; matKeyY1 = y1; matKeyBw = bw; matKeyBh = bh;
            }

            boolean lite = BannerConfig.liteMode;
            Bitmap bb = null;
            float photoBlurProgress = 0f;
            if (!lite) {
                String bk = blurKey(bmp);
                PhotoBlur photoBlur = blurBmps.get(bk);
                if (photoBlur != null && okBmp(photoBlur.bitmap)) {
                    bb = photoBlur.bitmap;
                    photoBlurProgress = photoBlur.progress(now);
                    if (photoBlurProgress < 1f && coll > 0.05f) needInv = true;
                }
                if (photoBlur == null && !blurReq.contains(bk)) {
                    blurReq.add(bk);
                    final Bitmap ref = bmp;
                    final int generation = accountGeneration;
                    final int memory = memoryGeneration;
                    executor.submit(() -> {
                        final Bitmap result = preparePhotoBlur(ref);
                        AndroidUtilities.runOnUIThread(() -> {
                            try {
                                if (isCurrentAccountGeneration(generation) && (memory == memoryGeneration || visibleBlurKeys().contains(bk))) {
                                    PhotoBlur previous = blurBmps.put(bk, new PhotoBlur(result, t()));
                                    if (previous != null && previous.bitmap != result) {
                                        recycle(previous.bitmap);
                                    }
                                    invalidateTopView();
                                } else {
                                    recycle(result);
                                }
                            } finally {
                                if (generation == accountGeneration) blurReq.remove(bk);
                            }
                        });
                    });
                }
            }

            int y1q = (y1 + 3) & ~3;
            if (grad == null || gradKeyY1q != y1q) {
                int gh = Math.max(1, (int) (y1q * 0.4));
                grad = new LinearGradient(0, y1q - gh, 0, y1q, Color.argb(0, 0, 0, 0), Color.argb(120, 0, 0, 0), Shader.TileMode.CLAMP);
                gradKeyY1q = y1q;
            }

            float ff = fa / 255f;
            int sid = canvas.save();
            try {
                canvas.clipRect(0, 0, w, y1);
                int xa = 0;
                boolean alphaComposite = false;
                if (ownsXfade && okBmp(xfadeBmp) && xfadeStart > 0 && fa < 255) {
                    xa = 255;
                    int xbw = xfadeBmp.getWidth(), xbh = xfadeBmp.getHeight();
                    if (xbw > 0 && xbh > 0) {
                        String xmk = w + "x" + y1 + "x" + xbw + "x" + xbh;
                        if (xfadeMatrix == null) xfadeMatrix = new Matrix();
                        if (!xmk.equals(xfadeMatKey)) {
                            float xsc = (float) (Math.max(w / (double) xbw, y1 / (double) xbh) * BANNER_BLEED);
                            float xdx = (w - xbw * xsc) * 0.5f, xdy = (y1 - xbh * xsc) * 0.5f;
                            xfadeMatrix.reset(); xfadeMatrix.postScale(xsc, xsc); xfadeMatrix.postTranslate(xdx, xdy);
                            xfadeMatKey = xmk;
                        }
                        try {
                            if (bmp.hasAlpha()) {
                                drawAlphaPhotoCrossfade(canvas, bmp, bb, w, y1, fa, coll, photoBlurProgress, now);
                                alphaComposite = true;
                            } else {
                                pBmp.setAlpha(xa);
                                canvas.drawBitmap(xfadeBmp, xfadeMatrix, pBmp);
                                drawCachedPhotoBlur(canvas, xfadeBmp, xfadeMatrix, coll, now);
                            }
                        } catch (Throwable ignored) {}
                        needInv = true;
                    }
                }
                if (!alphaComposite) {
                    pBmp.setAlpha(fa); canvas.drawBitmap(bmp, matrix, pBmp);
                }
                float visFactor = xa > 0 ? 1f : ff;
                if (!alphaComposite && !lite && okBmp(bb) && coll > 0.05f) {
                    pBlur.setAlpha((int) (coll * 255 * ff * photoBlurProgress)); drawPhotoBlur(canvas, bmp, bb, matrix);
                }
                int da = Math.min(100 + (int) (coll * 100), 220);
                pDark.setARGB((int) (da * visFactor), 0, 0, 0); canvas.drawRect(0, 0, w, y1, pDark);
                if (grad != null) {
                    pGrad.setShader(grad); pGrad.setAlpha((int) (255 * visFactor));
                    int gh = Math.max(1, (int) (y1 * 0.4)); canvas.drawRect(0, y1 - gh, w, y1, pGrad);
                }
                if (ownsXfade && xa <= 0 && xfadeBmp != null) { try { clearXfade(); } catch (Throwable ignored) {} }
            } finally {
                try { canvas.restoreToCount(sid); } catch (Throwable e) { try { canvas.restore(); } catch (Throwable ignored) {} }
            }
            if (ownsXfade) {
                lastPhotoAlpha = ff;
                bannerHosts.add(currentTopView);
            }
            if (needInv && removingPath == null) postInv();
        } catch (Throwable ignored) {
        } finally {
            if (removalLayer >= 0) canvas.restoreToCount(removalLayer);
        }
    }
    private void drawAlphaPhotoCrossfade(Canvas canvas, Bitmap incoming, Bitmap incomingBlur,
                                         int w, int y1, int alpha, float coll, float blurProgress, double now) {
        if (photoAddPaint == null) {
            photoAddPaint = new Paint();
            photoAddPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        }
        photoAddPaint.setAlpha(alpha);
        int composite = canvas.saveLayer(0, 0, w, y1, null);
        try {
            int outgoing = canvas.saveLayerAlpha(0, 0, w, y1, 255 - alpha);
            try {
                pBmp.setAlpha(255);
                canvas.drawBitmap(xfadeBmp, xfadeMatrix, pBmp);
                drawCachedPhotoBlur(canvas, xfadeBmp, xfadeMatrix, coll, now);
            } finally {
                canvas.restoreToCount(outgoing);
            }
            int next = canvas.saveLayer(0, 0, w, y1, photoAddPaint);
            try {
                pBmp.setAlpha(255);
                canvas.drawBitmap(incoming, matrix, pBmp);
                if (!BannerConfig.liteMode && okBmp(incomingBlur) && coll > 0.05f) {
                    pBlur.setAlpha((int) (coll * 255 * blurProgress));
                    drawPhotoBlur(canvas, incoming, incomingBlur, matrix);
                }
            } finally {
                canvas.restoreToCount(next);
            }
        } finally {
            canvas.restoreToCount(composite);
        }
    }

    private void drawXfadeOnly(Canvas canvas, int w, int y1, float extra) {
        try {
            if (!okBmp(xfadeBmp) || xfadeStart <= 0 || canvas == null || w <= 0 || y1 <= 0) return;
            int xbw = xfadeBmp.getWidth(), xbh = xfadeBmp.getHeight();
            if (xbw <= 0 || xbh <= 0) return;
            initPaints();
            ensurePhotoGradient(y1);
            String xmk = w + "x" + y1 + "x" + xbw + "x" + xbh;
            if (xfadeMatrix == null) xfadeMatrix = new Matrix();
            if (!xmk.equals(xfadeMatKey)) {
                float xsc = (float) (Math.max(w / (double) xbw, y1 / (double) xbh) * BANNER_BLEED);
                float xdx = (w - xbw * xsc) * 0.5f, xdy = (y1 - xbh * xsc) * 0.5f;
                xfadeMatrix.reset(); xfadeMatrix.postScale(xsc, xsc); xfadeMatrix.postTranslate(xdx, xdy);
                xfadeMatKey = xmk;
            }
            int sid = canvas.save();
            try {
                canvas.clipRect(0, 0, w, y1);
                pBmp.setAlpha(255); canvas.drawBitmap(xfadeBmp, xfadeMatrix, pBmp);
                float coll = collapseEnvelope(clamp01(1.0 - extra / Math.max(maxEh, 400f)));
                drawCachedPhotoBlur(canvas, xfadeBmp, xfadeMatrix, coll, t());
                int darkAlpha = Math.min(100 + (int) (coll * 100), 220);
                pDark.setARGB(darkAlpha, 0, 0, 0); canvas.drawRect(0, 0, w, y1, pDark);
                if (grad != null) {
                    pGrad.setShader(grad); pGrad.setAlpha(255);
                    int gh = Math.max(1, (int) (y1 * 0.4)); canvas.drawRect(0, y1 - gh, w, y1, pGrad);
                }
            } finally {
                try { canvas.restoreToCount(sid); } catch (Throwable e) { try { canvas.restore(); } catch (Throwable ignored) {} }
            }
        } catch (Throwable ignored) {}
    }
    private void ensurePhotoGradient(int y1) {
        int y1q = (y1 + 3) & ~3;
        if (grad == null || gradKeyY1q != y1q) {
            int gh = Math.max(1, (int) (y1q * 0.4));
            grad = new LinearGradient(0, y1q - gh, 0, y1q,
                    Color.argb(0, 0, 0, 0), Color.argb(120, 0, 0, 0), Shader.TileMode.CLAMP);
            gradKeyY1q = y1q;
        }
    }
    private void drawCachedPhotoBlur(Canvas canvas, Bitmap bitmap, Matrix transform, float coll, double now) {
        if (BannerConfig.liteMode || coll <= 0.05f) return;
        String key = blurKey(bitmap);
        PhotoBlur blur = blurBmps.get(key);
        if (blur == null || !okBmp(blur.bitmap)) return;
        pBlur.setAlpha((int) (coll * 255 * blur.progress(now)));
        drawPhotoBlur(canvas, bitmap, blur.bitmap, transform);
    }

    private void initPaints() {
        if (pBmp == null) {
            pBmp = new Paint(); pBmp.setFilterBitmap(true); pBmp.setDither(true); pBmp.setAntiAlias(true);
            pBlur = new Paint(); pBlur.setFilterBitmap(true); pBlur.setDither(true); pBlur.setAntiAlias(true);
            pDark = new Paint(); pDark.setStyle(Paint.Style.FILL); pDark.setAntiAlias(true);
            pGrad = new Paint(); matrix = new Matrix(); vidMatrix = new Matrix();
        }
    }

    private static final int MAX_BLUR_PIXELS = 768 * 768;
    private static final int PHOTO_BLUR_RADIUS = 25;
    private final Matrix photoBlurMatrix = new Matrix();

    private void drawPhotoBlur(Canvas canvas, Bitmap photo, Bitmap blurred, Matrix transform) {
        if (photo.getWidth() == blurred.getWidth() && photo.getHeight() == blurred.getHeight()) {
            canvas.drawBitmap(blurred, transform, pBlur);
        } else {
            photoBlurMatrix.set(transform);
            photoBlurMatrix.preScale((float) photo.getWidth() / blurred.getWidth(), (float) photo.getHeight() / blurred.getHeight());
            canvas.drawBitmap(blurred, photoBlurMatrix, pBlur);
        }
    }

    private static Bitmap preparePhotoBlur(Bitmap source) {
        if (source == null) return null;
        Bitmap result = null;
        int sample = 1;
        try {
            synchronized (source) {
                if (!okBmp(source)) return null;
                int width = source.getWidth(), height = source.getHeight();
                while ((long) ((width + sample / 2) / sample) * ((height + sample / 2) / sample) > MAX_BLUR_PIXELS) {
                    sample *= 2;
                }
                if (sample == 1) {
                    result = source.copy(Bitmap.Config.ARGB_8888, true);
                } else {
                    Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
                    Matrix half = new Matrix();
                    half.setScale(0.5f, 0.5f);
                    Bitmap input = source;
                    for (int step = 2; step <= sample; step *= 2) {
                        int w = Math.max(1, (width + step / 2) / step);
                        int h = Math.max(1, (height + step / 2) / step);
                        if (Build.VERSION.SDK_INT >= 26 && source.getColorSpace() != null) {
                            result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, source.hasAlpha(), source.getColorSpace());
                        } else {
                            result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        }
                        Shader shader = new android.graphics.BitmapShader(input, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                        shader.setLocalMatrix(half);
                        filter.setShader(shader);
                        new Canvas(result).drawPaint(filter);
                        filter.setShader(null);
                        if (input != source) recycle(input);
                        input = result;
                    }
                }
            }
            if (okBmp(result)) Utilities.stackBlurBitmap(result, Math.max(1, Math.round((PHOTO_BLUR_RADIUS + 1f) / sample) - 1));
            return result;
        } catch (Throwable ignored) {
            recycle(result);
            return null;
        }
    }

    private Bitmap decodeCapped(String path) {
        try {
            if (path == null || !new File(path).exists()) return null;
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int w = o.outWidth, h = o.outHeight;
            if (w <= 0 || h <= 0) return null;
            int s = 1;
            while (Math.max(w, h) > (long) BMP_MAX * s) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s; o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap source = BitmapFactory.decodeFile(path, o2);
            if (source == null) return null;
            android.util.Pair<Integer, Integer> orientation = AndroidUtilities.getImageOrientation(path);
            if (orientation.first == 0 && orientation.second == 0) return source;
            Matrix transform = new Matrix();
            transform.setRotate(orientation.first);
            if (orientation.second == 1) transform.postScale(-1, 1);
            if (orientation.second == 2) transform.postScale(1, -1);
            Bitmap oriented = null;
            try {
                oriented = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), transform, false);
                return oriented;
            } finally {
                if (oriented != source) recycle(source);
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private void preloadBmp(String path) {
        if (path == null || isVideoPath(path) || preloading.contains(path)) return;
        if (bitmaps.containsKey(path)) return;
        preloading.add(path);
        final int generation = accountGeneration;
        final int memory = memoryGeneration;
        executor.submit(() -> {
            Bitmap decoded = null;
            try {
                if (new File(path).exists()) {
                    decoded = decodeCapped(path);
                }
            } catch (Throwable ignored) {}
            final Bitmap result = decoded;
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    if (isCurrentAccountGeneration(generation) && (memory == memoryGeneration || visiblePhotoKeys().contains(path))) {
                        Bitmap previous = bitmaps.put(path, result);
                        if (previous != null && previous != result) {
                            recycle(previous);
                        }
                        invalidateTopView();
                    } else {
                        recycle(result);
                    }
                } finally {
                    if (generation == accountGeneration) preloading.remove(path);
                }
            });
        });
    }

    private String avatarPathFor(long eid, int account) {
        try {
            MessagesController mc = MessagesController.getInstance(account);
            TLRPC.FileLocation fl = null;
            if (eid > 0) {
                TLGen_User u = mc.getUser(eid);
                if (u != null && u.photo != null) fl = u.photo.photo_big;
            } else {
                TLGen_Chat c = mc.getChat(-eid);
                if (c != null && c.photo != null) fl = c.photo.photo_big;
            }
            if (fl == null) return null;
            File af = FileLoader.getInstance(account).getPathToAttach(fl, true);
            return af == null ? null : af.getAbsolutePath();
        } catch (Throwable ignored) {}
        return null;
    }

    private Bitmap avatarBitmapFor(long eid) {
        ensureAvatarObserver();
        String path = avatarPathFor(eid, rendererAccount);
        AvatarBitmap entry = avBmpByEid.get(eid);
        if (path == null) {
            if (entry != null) {
                avBmpByEid.remove(eid);
                recycle(entry.bitmap);
            }
            return null;
        }
        if (entry == null || !pathEq(entry.path, path)) {
            AvatarBitmap replacement = new AvatarBitmap(path);
            if (entry != null) {
                replacement.bitmap = entry.bitmap;
                replacement.bitmapPath = entry.bitmapPath;
                entry.bitmap = null;
            }
            avBmpByEid.put(eid, replacement);
            entry = replacement;
        }
        kickAvatarDecode(eid, entry);
        return entry.bitmap;
    }
    private Bitmap cachedAvatarBitmap(long eid) {
        AvatarBitmap entry = avBmpByEid.get(eid);
        return entry == null ? null : entry.bitmap;
    }
    private String avatarFadeKey(long eid) {
        AvatarBitmap entry = avBmpByEid.get(eid);
        return "a" + eid + ":" + (entry == null ? "" : entry.bitmapPath);
    }
    private void kickAvatarDecode(long eid, AvatarBitmap entry) {
        if (entry.attempted || entry.loading) return;
        entry.attempted = true;
        entry.loading = true;
        final int generation = accountGeneration;
        final int account = rendererAccount;
        executor.submit(() -> {
            final Bitmap result = isCurrentAccountGeneration(generation)
                    ? decodeCapped(entry.path) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (!isCurrentAccountGeneration(generation) || account != rendererAccount
                        || avBmpByEid.get(eid) != entry) {
                    recycle(result);
                    return;
                }
                entry.loading = false;
                if (okBmp(result)) {
                    Bitmap previous = entry.bitmap;
                    entry.bitmap = result;
                    entry.bitmapPath = entry.path;
                    entry.attempted = true;
                    avBmpByEid.trimToBudget(eid);
                    if (okBmp(previous) && isProfileOpen && viewedProfileId == eid && curBf == null
                            && BannerConfig.useAvatar) {
                        clearXfade();
                        xfadeBmp = previous;
                        xfadeStart = t();
                    } else {
                        recycle(previous);
                    }
                }
                invalidateTopView();
            });
        });
    }
    private void ensureAvatarObserver() {
        if (avatarObserverAccount == rendererAccount) return;
        removeAvatarObserver();
        avatarObserverAccount = rendererAccount;
        avatarObserver = (id, account, args) -> {
            if (!isActiveAccount(account)) return;
            if (id == NotificationCenter.fileLoaded && args.length > 0) {
                String name = String.valueOf(args[0]);
                boolean changed = false;
                for (AvatarBitmap entry : avBmpByEid.values()) {
                    if (new File(entry.path).getName().equals(name) && !pathEq(entry.path, entry.bitmapPath)) {
                        entry.attempted = false;
                        changed = true;
                    }
                }
                if (changed) postInv();
            } else if (id == NotificationCenter.updateInterfaces && args.length > 0 && args[0] instanceof Integer) {
                int mask = (Integer) args[0];
                if (mask == 0 || (mask & (MessagesController.UPDATE_MASK_AVATAR
                        | MessagesController.UPDATE_MASK_CHAT_AVATAR)) != 0) postInv();
            }
        };
        NotificationCenter nc = NotificationCenter.getInstance(avatarObserverAccount);
        nc.addObserver(avatarObserver, NotificationCenter.fileLoaded);
        nc.addObserver(avatarObserver, NotificationCenter.updateInterfaces);
    }
    private void removeAvatarObserver() {
        if (avatarObserverAccount < 0) return;
        NotificationCenter nc = NotificationCenter.getInstance(avatarObserverAccount);
        nc.removeObserver(avatarObserver, NotificationCenter.fileLoaded);
        nc.removeObserver(avatarObserver, NotificationCenter.updateInterfaces);
        avatarObserverAccount = -1;
        avatarObserver = null;
    }

    public void beginProfileExit(ViewGroup topView, int account, long eid) {
        if (!isCurrentProfile(topView, account, eid)) return;
        if (profileExitActive && profileExitEid == eid) return;
        if (profileInfoViewport != null) {
            profileInfoViewport.owner = null;
            profileInfoViewport.frozen = true;
            profileInfoViewport.settling = false;
        }
        freshCoverRevealTick = 0;
        removalTick = 0;
        motionExitPausedPlayer = null;
        motionExitPausedSession = 0;
        cancelResumeCapture();
        profileExitActive = true;
        profileExitEid = eid;
        profileExitVideoSession = videoSessionId;
        profileExitAvatarProgress = 1f;
        float liveAvatarAlpha = lastFadeA >= 0f
                ? clamp01(lastFadeA)
                : avatarContainer != null ? clamp01(avatarContainer.getAlpha())
                : avatarImage != null ? clamp01(avatarImage.getAlpha()) : 1f;
        profileExitAvatarAlpha = liveAvatarAlpha;
        profileExitTextureAlpha = videoTexture != null ? videoTexture.getAlpha() : 0f;
        profileExitFreezeAlpha = vidFreeze != null ? vidFreeze.getAlpha() : 0f;
        profileExitBlurAlpha = vidBlur != null ? vidBlur.getAlpha() : 0f;
        profileExitContrastAlpha = vidContrast != null ? vidContrast.getAlpha() : 0f;
        profileExitDarkAlpha = vidDark != null ? vidDark.getAlpha() : 0f;
        try { if (videoTexture != null) videoTexture.animate().cancel(); } catch (Throwable ignored) {}
        try { if (vidFreeze != null) vidFreeze.animate().cancel(); } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= 31 && app.nimarkogram.messenger.AppConfig.motionBlur
                && SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_AVERAGE
                && videoPlayer != null && videoFrameReady && videoTexture != null
                && videoTexture.isHardwareAccelerated()
                && videoPlayer.isPlaying()) {
            try {
                pauseBannerVideo();
                motionExitPausedPlayer = videoPlayer;
                motionExitPausedSession = videoSessionId;
                stopBlur();
            } catch (Throwable ignored) {}
        }
        applyAudioVolume(lastAudioExtra);
    }

    public void applyProfileExitAlpha(int account, long eid, float alpha) {
        if (!isActiveAccount(account) || viewedAccount != account
                || !profileExitActive || profileExitEid != eid) return;
        alpha = clamp01(alpha);
        profileExitAvatarProgress = alpha;
        applyProfileExitAvatarAlpha();
    }

    private void applyProfileExitAvatarAlpha() {
        if (!profileExitActive) return;
        float reveal = 1f - clamp01(profileExitAvatarProgress);
        float alpha = profileExitAvatarAlpha
                + (1f - profileExitAvatarAlpha) * reveal;
        if (avatarContainer != null) {
            setViewAlphaIfNeeded(avatarContainer, alpha);
        } else {
            setViewAlphaIfNeeded(avatarImage, alpha);
        }
    }

    public void endProfileExit(ViewGroup topView, int account, long eid) {
        if (!isCurrentProfile(topView, account, eid)) return;
        if (!profileExitActive || profileExitEid != eid) return;
        if (profileExitVideoSession == videoSessionId) {
            try { if (videoTexture != null) videoTexture.setAlpha(profileExitTextureAlpha); } catch (Throwable ignored) {}
            try { if (vidFreeze != null) vidFreeze.setAlpha(profileExitFreezeAlpha); } catch (Throwable ignored) {}
            try { if (vidBlur != null) vidBlur.setAlpha(profileExitBlurAlpha); } catch (Throwable ignored) {}
            try { if (vidContrast != null) vidContrast.setAlpha(profileExitContrastAlpha); } catch (Throwable ignored) {}
            try { if (vidDark != null) vidDark.setAlpha(profileExitDarkAlpha); } catch (Throwable ignored) {}
        }
        if (avatarContainer != null) {
            setViewAlphaIfNeeded(avatarContainer, profileExitAvatarAlpha);
        } else {
            setViewAlphaIfNeeded(avatarImage, profileExitAvatarAlpha);
        }
        profileExitActive = false;
        profileExitEid = 0;
        profileExitAvatarProgress = 1f;
        if (videoFrameReady && vidFirstFrameTime > 0 && !waitFrame && removingPath == null
                && isVideoAttachedTo(topView) && videoReplacementInFlight()) {
            resumeFadeWaitingForFrame = true;
        }
        if (profileInfoViewport != null && profileInfoViewport.frozen) {
            clearProfileInfoViewport();
        }
        applyAudioVolume(lastAudioExtra);
        VideoPlayer pausedPlayer = motionExitPausedPlayer;
        long pausedSession = motionExitPausedSession;
        motionExitPausedPlayer = null;
        motionExitPausedSession = 0;
        if (pausedPlayer != null && pausedPlayer == videoPlayer && pausedSession == videoSessionId
                && vidReady && videoFrameReady && isProfileOpen && !appPaused && !videoPausedByTab && !overlayOpen
                && !profileCoveredByNavigation && isVideoAttachedTo(topView) && topView != null && topView.isShown()) {
            resumeBannerPlayer(pausedPlayer);
            startBlur();
        } else if (pausedPlayer != null && pausedPlayer == videoPlayer && pausedSession == videoSessionId
                && topView != null && !topView.isShown()) {
            profileCoveredByNavigation = true;
            motionExitPausedPlayer = pausedPlayer;
            motionExitPausedSession = pausedSession;
        }
    }


    public void applyVideoFx(float extra, int y1, float expand) {
        if (videoPlayer == null || !isVideoAttachedTo(currentTopView)) return;
        if (removingPath != null) { syncVideoViewport(y1); return; }
        advanceFreshCoverReveal();
        applyAudioVolume(extra);
        float visualProgress = videoVisualProgress();
        if (vidContrast != null) vidContrast.setAlpha(visualProgress);
        if (vidDark != null) vidDark.setAlpha(visualProgress);
        syncVideoViewport(y1);
        if (blurFadeStart > 0) postInv();
        double now = frameTime != 0 ? frameTime : t();
        boolean liveBlur = usesLiveVideoBlur();
        if (liveBlur) {
            if (now - lastLiveBlurTime < LIVE_BLUR_MIN_INTERVAL) return;
            lastLiveBlurTime = now;
        } else if (now - lastFxTime < FX_MIN_INTERVAL) return;
        lastFxTime = now;
        try {
            boolean blurFading = blurFadeStart > 0;
            boolean enveloping = firstCommitTime > 0 && (now - firstCommitTime) < COLL_SETTLE;
            if (!liveBlur && !blurFading && !enveloping
                    && Math.abs(extra - lastFxExtra) < 0.5 && Math.abs(expand - lastFxExpand) < 0.005) return;
            lastFxExtra = extra; lastFxExpand = expand;
            float baseH = Math.max(maxEh, 400f);
            float er = clamp01(extra / baseH);
            float x = 1f - er;
            float scrollColl = x * x * (3f - 2f * x);
            float coll = collapseEnvelope(scrollColl * (1f - expand));
            if (enveloping) postInv();

            int nd = (int) (coll * 140);
            if (nd != lastDa) {
                lastDa = nd;
                if (vidDark != null) try { vidDark.setBackgroundColor(Color.argb(nd, 0, 0, 0)); } catch (Throwable ignored) {}
            }

            if (!BannerConfig.liteMode) {
                float blurAlpha = clamp01(coll * Math.max(0f, 1f - er * 3f));
                if (liveBlur) {
                    updateLiveVideoBlur(blurAlpha);
                    blurAlpha = 0f;
                } else if (!okBmp(vidBlurBmp)) blurAlpha = 0f;
                else if (blurFadeStart > 0) {
                    double elapsed = now - blurFadeStart;
                    if (elapsed >= BLUR_FADE_DUR) blurFadeStart = 0;
                    else blurAlpha *= clamp01(elapsed / BLUR_FADE_DUR);
                }
                blurAlpha *= visualProgress;
                if (blurAlpha != lastBa && (blurAlpha == 0f || blurAlpha == 1f
                        || Math.abs(blurAlpha - lastBa) > 0.002f)) {
                    lastBa = blurAlpha;
                    if (vidBlur != null) try { vidBlur.setAlpha(blurAlpha); } catch (Throwable ignored) {}
                }
            } else {
                updateLiveVideoBlur(0f);
                blurFadeStart = 0;
                if (lastBa != 0f) {
                    lastBa = 0f;
                    if (vidBlur != null) try { vidBlur.setAlpha(0f); } catch (Throwable ignored) {}
                }
            }

        } catch (Throwable ignored) {}
    }
    private boolean usesLiveVideoBlur() {
        return Build.VERSION.SDK_INT >= 31;
    }
    private void updateLiveVideoBlur(float amount) {
        if (!usesLiveVideoBlur()) return;
        float radius = Math.round(clamp01(amount) * BLUR_DS * BLUR_SR);
        if (radius == liveVideoBlurRadius) return;
        RenderEffect effect = radius > 0f
                ? RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) : null;
        if (videoTexture != null) MotionBlurEffect.setBaseEffect(videoTexture, effect);
        if (vidFreeze != null) MotionBlurEffect.setBaseEffect(vidFreeze, effect);
        liveVideoBlurRadius = radius;
    }

    private void syncVideoViewport(int y1) {
        ProfileInfoViewport viewport = profileInfoViewport;
        if (viewport != null) {
            if (viewport.generation != accountGeneration || !viewport.host.isAttachedToWindow()
                    || !isCurrentProfile(viewport.host, viewport.account, viewport.eid)) {
                clearProfileInfoViewport();
            } else {
                layoutVideoViewport(viewport.layoutHeight);
                collectVideoFxViews();
                boolean settled = viewport.settling;
                for (View view : fxViews) {
                    if (view == null || view.getParent() != viewport.host) continue;
                    videoViewportClip.set(0, 0, view.getWidth(), viewport.logicalHeight);
                    view.setClipBounds(videoViewportClip);
                    view.invalidate();
                    settled &= view.getHeight() == viewport.layoutHeight && !view.isLayoutRequested();
                }
                updateVidTransform(0, 0);
                if (settled) clearProfileInfoViewport();
                return;
            }
        }
        layoutVideoViewport(y1);
    }

    private void layoutVideoViewport(int y1) {
        final int vh = Math.max(y1, 1);
        if (vh > maxVh) {
            maxVh = vh;
        }
        if (vh == lastLh) {
            return;
        }
        lastLh = vh;

        collectVideoFxViews();
        boolean layoutRequired = false;
        for (View view : fxViews) {
            if (view == null) {
                continue;
            }
            try {
                final ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params != null && params.height != vh) {
                    params.height = vh;
                    layoutRequired = true;
                }
            } catch (Throwable ignored) {}
        }

        if (layoutRequired && videoTexture != null) {
            videoTexture.requestLayout();
        }
    }

    public void applyAudioVolume(float extra) {
        lastAudioExtra = extra;
        VideoPlayer p = videoPlayer;
        if (p == null) return;
        try {
            float envelope = bannerAudioBlocked() || !curVidSound || showingPh
                    ? 0f : incomingBannerAudioProgress();
            if (envelope <= 0f) p.setPlaybackEnvelope(envelope);
            if (curVidSound && !showingPh && !inCall && !profileExitActive
                    && BannerConfig.enabled
                    && (!isProfileOpen || appPaused || overlayOpen || videoPausedByTab
                    || profileCoveredByNavigation)) return;
            if (!curVidSound || showingPh || inCall || profileExitActive
                    || !BannerConfig.enabled || !isProfileOpen
                    || appPaused || overlayOpen || videoPausedByTab || profileCoveredByNavigation) {
                if (lastVol != 0f) { lastVol = 0f; p.setVolume(0f); }
                return;
            }
            float baseH = Math.max(maxEh, 400f);
            float er = clamp01(extra / baseH);
            float targetVol;
            if (er <= AUDIO_MUTE_EPSILON) {
                targetVol = 0f;
            } else if (er >= 1f - AUDIO_MUTE_EPSILON) {
                targetVol = BASE_VOL;
            } else {
                targetVol = BASE_VOL * er * er;
            }
            boolean terminal = targetVol == 0f || targetVol == BASE_VOL;
            if (targetVol != lastVol
                    && (terminal || Math.abs(targetVol - lastVol) > AUDIO_VOL_UPDATE_THRESHOLD)) {
                lastVol = targetVol;
                p.setVolume(targetVol);
            }
            if (envelope > 0f) p.setPlaybackEnvelope(envelope);
        } catch (Throwable ignored) {}
    }


    private void scheduleSetupVideo(ViewGroup tv, String path, int w, int y1) {
        if (tv == null || path == null) return;
        final long generation = ++videoHierarchyGeneration;
        final long ownerId = viewedProfileId;
        final String requestedPath = path;
        final Runnable transaction = () -> {
            if (generation != videoHierarchyGeneration
                    || ownerId != viewedProfileId
                    || tv != currentTopView
                    || !isProfileOpen
                    || !curIv
                    || !pathEq(requestedPath, curBf)) {
                return;
            }
            setupVideo(tv, requestedPath, w, y1);
        };
        try {
            tv.post(transaction);
        } catch (Throwable ignored) {
            AndroidUtilities.runOnUIThread(transaction, 1);
        }
    }

    private void scheduleDestroyVideo() {
        final long generation = ++videoHierarchyGeneration;
        final VideoPlayer expectedPlayer = videoPlayer;
        final TextureView expectedTexture = videoTexture;
        final String expectedPath = curVidPath;
        final Runnable transaction = () -> {
            if (generation != videoHierarchyGeneration
                    || videoPlayer != expectedPlayer
                    || videoTexture != expectedTexture
                    || (expectedPath == null
                        ? curVidPath != null
                        : !pathEq(curVidPath, expectedPath))) {
                return;
            }
            destroyVideo();
        };
        ViewGroup host = currentTopView;
        try {
            if (host != null) {
                host.post(transaction);
            } else {
                AndroidUtilities.runOnUIThread(transaction, 1);
            }
        } catch (Throwable ignored) {
            AndroidUtilities.runOnUIThread(transaction, 1);
        }
    }

    private void setupVideo(ViewGroup tv, String path, int w, int y1) {
        ensureCallObserver();
        try {
            double now = frameTime != 0 ? frameTime : t();
            if (path.equals(curVidPath) && videoPlayer != null && videoTexture != null && !videoPausedByTab) {
                if (isVideoAttachedTo(tv)) { return; }
            }
            boolean changingHost = videoTexture != null && !isVideoAttachedTo(tv);
            if (!changingHost && now - lastVidAttach < VID_ATTACH_INT) {
                tv.postInvalidateOnAnimation();
                return;
            }
            if (now - getOrD(failVids, path) < FAIL_CD_S) { clearProfileInfoViewport(); return; }
            if (curVidPath != null && !curVidPath.equals(path)) {
                if (isVideoAttachedTo(tv) && videoReplacementInFlight()) {
                    tv.postInvalidateOnAnimation();
                    return;
                }
                if (!prepareReplacementFrame(path)) return;
                captureFreezeFrame();
                removeVidViews(okBmp(freezeBmp));
                releasePlayer(true);
            }
            videoViewH = profileInfoViewport != null ? profileInfoViewport.layoutHeight : Math.max(y1, 1);
            String photoCoverPath = null;
            if (videoPlayer == null && !okBmp(freezeBmp)) {
                String photoKey = photoFadeKey.get(viewedProfileId);
                if (photoKey != null && photoKey.startsWith("f") && !isVideoPath(photoKey.substring(1))) {
                    if (bannerHosts.contains(tv) && now - photoFadeStart.getOrDefault(viewedProfileId, 0.0) < FADE_DUR) {
                        tv.postInvalidateOnAnimation();
                        return;
                    }
                    photoCoverPath = photoKey.substring(1);
                }
            }
            if (!prepVideo(path)) return;
            if (photoCoverPath != null) {
                Bitmap photo = bitmaps.remove(photoCoverPath);
                    if (okBmp(photo)) {
                        freezeBmp = photo;
                    frozenPath = photoCoverPath;
                }
            }
            boolean reparentKeepFreeze = okBmp(freezeBmp);
            if (videoTexture != null) {
                ViewParent par = videoTexture.getParent();
                boolean parIsTv = par == tv;
                if (par == tv) {
                    vidTexAttachedTvId = System.identityHashCode(tv);
                    if (videoPlayer != null) { return; } else { removeVidViews(); }
                } else if (par != null) {
                    reparentKeepFreeze = path.equals(curVidPath) && videoPlayer != null;
                    if (reparentKeepFreeze && (!okBmp(freezeBmp) || !pathEq(frozenPath, curVidPath))) {
                        try { captureFreezeFrame(); } catch (Throwable ignored) {}
                    }
                    reparentKeepFreeze = okBmp(freezeBmp) && pathEq(frozenPath, curVidPath);
                    removeVidViews(reparentKeepFreeze);
                    reparentCover = reparentKeepFreeze;
                }
            }
            lastVidAttach = now;
            removeVidViews(reparentKeepFreeze);
            addVidViews(tv);
            if (isVideoAttachedTo(tv) && (profileInfoViewport == null || videoTexture.getHeight() > 0)) {
                frameBfByEid.put(viewedProfileId, path);
                frameIvByEid.put(viewedProfileId, true);
            }
        } catch (Throwable ignored) {}
    }

    private boolean prepVideo(String path) {
        try {
            if (t() - getOrD(failVids, path) < FAIL_CD_S) { clearProfileInfoViewport(); return false; }
            File f = new File(path);
            if (!BannerController.validFileSize(f)) {
                clearProfileInfoViewport();
                failVids.put(path, t()); return false;
            }
            if (videoPlayer != null && path.equals(curVidPath)) { return true; }
            if (path.equals(videoPreparing)) { return false; }
            if (videoPlayer != null) destroyVideo();
            if (path.equals(ctrl.placeholderPath())) curVidSound = false;
            else { long eid = ctrl.eidForPath(path); curVidSound = eid != 0 && ctrl.hasSound(eid); }
            videoPreparing = path;
            resumeAudioUnchanged = false;
            VideoPlayer player = null;
            long sessionId = ++videoSessionId;
            try {
                float initialVolume = curVidSound && !bannerAudioBlocked()
                        ? bannerExpansionVolume() : 0f;
                player = new VideoPlayer(new BannerAudioRenderersFactory(ApplicationLoader.applicationContext), 0f, false);
                player.setCustomAudioFocusDelegate(bannerAudioFocus);
                player.setVolume(initialVolume);
                player.setDelegate(new BannerDelegate(sessionId, player, path));
                player.setLooping(true);
                videoPlayer = player; curVidPath = path; vidReady = false; lastVol = initialVolume;
                readVidSizeAsync(sessionId, player, path);
                if (videoTexture != null) { try { player.setTextureView(videoTexture); } catch (Throwable ignored) {} }
                player.preparePlayer(Uri.fromFile(new File(path)), "other");
                videoPreparing = null;
                invalidateTopView();
                return true;
            } catch (Throwable e) {
                if (isCurrentVideoSession(sessionId, player, path)) {
                    removeVidViews();
                    releasePlayer();
                } else if (player != null) {
                    try { player.releasePlayer(true); } catch (Throwable ignored) {}
                }
                videoPreparing = null;
                failVids.put(path, t());
                executor.submit(() -> handleVidFail(path));
                return false;
            }
        } catch (Throwable e) {
            videoPlayer = null; curVidPath = null; curVidSound = false; lastVol = -1f;
            failVids.put(path, t());
            executor.submit(() -> handleVidFail(path));
            return false;
        }
    }
    private boolean prepareReplacementFrame(String incomingPath) {
        if (videoPlayer == null || videoTexture == null || !videoFrameReady
                || okBmp(freezeBmp) || pathEq(replacementCapturePath, incomingPath)) return true;
        if (replacementCaptureTimeout != null) return false;
        final int generation = ++replacementCaptureGeneration;
        final long session = videoSessionId;
        final String outgoingPath = curVidPath;
        final ViewGroup host = currentTopView;
        replacementCaptureTimeout = () -> finishReplacementFrame(
                generation, session, host, outgoingPath, incomingPath, null);
        AndroidUtilities.runOnUIThread(replacementCaptureTimeout, 200);
        captureVideoFrameAsync(session, outgoingPath, frame -> AndroidUtilities.runOnUIThread(
                () -> finishReplacementFrame(generation, session, host, outgoingPath, incomingPath, frame)));
        return false;
    }
    private boolean videoReplacementInFlight() {
        return videoCrossfadeBitmap != null || waitFrame && okBmp(freezeBmp)
                || videoTexture != null && vidFirstFrameTime > 0 && videoTexture.getAlpha() < 1f;
    }
    private String photoReplacementPath(long eid, String requestedPath, double now) {
        String key = photoFadeKey.get(eid);
        if (key != null && key.startsWith("f")
                && now - photoFadeStart.getOrDefault(eid, 0.0) < FADE_DUR) {
            String visiblePath = key.substring(1);
            if (!isVideoPath(visiblePath) && okBmp(bitmaps.get(visiblePath))) return visiblePath;
        }
        return requestedPath;
    }
    private void finishReplacementFrame(int generation, long session, ViewGroup host,
                                         String outgoingPath, String incomingPath, Bitmap frame) {
        if (generation != replacementCaptureGeneration || replacementCaptureTimeout == null) {
            recycle(frame);
            return;
        }
        AndroidUtilities.cancelRunOnUIThread(replacementCaptureTimeout);
        replacementCaptureTimeout = null;
        if (session != videoSessionId || host != currentTopView || !isProfileOpen
                || !pathEq(outgoingPath, curVidPath) || !pathEq(incomingPath, curBf)) {
            recycle(frame);
        } else {
            if (okBmp(frame)) publishLatestVideoFrame(frame, outgoingPath, session);
            replacementCapturePath = incomingPath;
        }
        invalidateTopView();
    }

    private void addVidViews(ViewGroup tv) {
        try {
            if (videoPlayer == null) { reparentCover = false; return; }
            try { if (tv.getWindowToken() == null) { reparentCover = false; return; } } catch (Throwable ignored) {}
            int vh = Math.max(videoViewH, 1);
            maxVh = vh; lastLh = vh; lastDa = -1; lastBa = -1f; lastVol = -1f;
            lastFxExtra = -1; lastFxExpand = -1;
            vidFirstFrameTime = 0;
            videoFrameReady = false;
            videoDecoderFrameReady = false;
            freshCoverReveal = adoptReopenFreeze();
            freshCoverRevealElapsed = freshCoverRevealTick = 0;
            boolean hasFr = okBmp(freezeBmp);
            freshCoverReveal |= hasFr && !bannerHosts.contains(tv);
            reparentCover = false;
            Context ctx = ApplicationLoader.applicationContext;

            videoTexture = new TextureView(ctx) {
                @Override
                protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                    super.onSizeChanged(width, height, oldWidth, oldHeight);
                    if (this == BannerRenderer.this.videoTexture && width > 0 && height > 0) {
                        if (profileInfoViewport != null) syncVideoViewport(height);
                        else updateVidTransform(width, height);
                    }
                }
            };
            videoTexture.setLayoutParams(lp(vh)); videoTexture.setOpaque(false);
            videoTexture.setAlpha(0f); videoTexture.setVisibility(View.VISIBLE); tv.addView(videoTexture, 0);

            vidFreeze = new ViewportImageView(ctx); vidFreeze.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (profileInfoViewport != null && hasFr && frozenPath != null && !isVideoPath(frozenPath)) {
                ((ViewportImageView) vidFreeze).photoCover = freezeBmp;
            }
            vidFreeze.setLayoutParams(lp(vh)); vidFreeze.setBackgroundColor(Color.TRANSPARENT);
            if (hasFr) vidFreeze.setImageBitmap(freezeBmp);
            vidFreeze.setAlpha(hasFr && !freshCoverReveal ? 1f : 0f);
            waitFrame = true; tv.addView(vidFreeze, 1);

            vidBlur = new ViewportImageView(ctx); vidBlur.setScaleType(ImageView.ScaleType.CENTER_CROP);
            vidBlur.setAlpha(0f); vidBlur.setLayoutParams(lp(vh)); tv.addView(vidBlur, 2);

            vidContrast = new View(ctx) {
                @Override public void draw(Canvas canvas) {
                    Drawable background = getBackground();
                    if (!hasLogicalVideoViewport(this)) {
                        if (background != null) background.setBounds(0, 0, getWidth(), getHeight());
                        super.draw(canvas);
                        return;
                    }
                    if (background == null) return;
                    background.setBounds(0, 0, getWidth(), profileInfoViewport.logicalHeight);
                    background.draw(canvas);
                }
            };
            GradientDrawable contrast = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x70000000, 0x18000000, 0xB0000000});
            vidContrast.setBackground(contrast);
            vidContrast.setAlpha(0f);
            vidContrast.setLayoutParams(lp(vh)); tv.addView(vidContrast, 3);

            vidDark = new View(ctx); vidDark.setBackgroundColor(Color.TRANSPARENT);
            vidDark.setAlpha(0f);
            vidDark.setLayoutParams(lp(vh)); tv.addView(vidDark, 4);

            vidTexAttachedTvId = System.identityHashCode(tv);

            if (profileInfoViewport != null) syncVideoViewport(vh);
            VideoPlayer p = videoPlayer;
            if (p != null) {
                try { p.setPlaybackEnvelope(0f); } catch (Throwable ignored) {}
                try { p.setTextureView(videoTexture); } catch (Throwable ignored) {}
                try { updateVidTransform(0, 0); } catch (Throwable ignored) {}
                boolean playGate = vidReady && !appPaused && isProfileOpen && !videoPausedByTab && !overlayOpen && !profileCoveredByNavigation;
                if (playGate) {
                    resumeBannerPlayer(p);
                }
                startBlur();
            }
        } catch (Throwable ignored) {}
    }

    private FrameLayout.LayoutParams lp(int h) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, h);
        l.gravity = Gravity.TOP;
        return l;
    }

    private void removeVidViews() { clearProfileInfoViewport(); removeVidViews(false); }

    private void removeVidViews(boolean keepFreeze) {
        freshCoverReveal = false;
        freshCoverRevealElapsed = freshCoverRevealTick = 0;
        cancelResumeCapture();
        resumeFadeWaitingForFrame = false;
        ArrayList<Bitmap> bmps = new ArrayList<>();
        try {
            stopBlur();
            if (videoBlurTransition != null) videoBlurTransition.cancel();
            try { if (vidXfade != null) { vidXfade.cancel(); vidXfade = null; } } catch (Throwable ignored) {}
            if (videoPlayer != null) { try { videoPlayer.setTextureView(null); } catch (Throwable ignored) {} }
            if (videoTexture != null) try { videoTexture.animate().cancel(); } catch (Throwable ignored) {}
            if (vidFreeze != null) try { vidFreeze.animate().withEndAction(null).cancel(); } catch (Throwable ignored) {}
            if (videoCrossfadeBitmap != null) { bmps.add(videoCrossfadeBitmap); videoCrossfadeBitmap = null; }
            if (vidBlur != null) try { vidBlur.setImageBitmap(null); } catch (Throwable ignored) {}
            if (vidFreeze != null && !keepFreeze) try { vidFreeze.setImageBitmap(null); } catch (Throwable ignored) {}
            if (vidBlurBmp != null) { bmps.add(vidBlurBmp); vidBlurBmp = null; }
            if (previousVideoBlur != null) { bmps.add(previousVideoBlur); previousVideoBlur = null; }
            if (!keepFreeze) {
                if (freezeBmp != null) { bmps.add(freezeBmp); freezeBmp = null; }
                frozenPath = null;
                reparentCover = false;
            }
            waitFrame = false;
            for (View v : new View[]{videoTexture, vidFreeze, vidBlur, vidContrast, vidDark}) {
                if (v != null) {
                    try {
                        ViewParent par = v.getParent();
                        if (par instanceof ViewGroup) ((ViewGroup) par).removeView(v);
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        videoTexture = null; vidFreeze = null; vidBlur = null; vidContrast = null; vidDark = null;
        collectVideoFxViews();
        removalVideoHidden = false;
        blurFadeStart = 0;
        liveVideoBlurRadius = -1f;
        vidTexAttachedTvId = 0; vidFirstFrameTime = 0;
        videoFrameReady = false;
        for (Bitmap b : bmps) recycle(b);
    }

    private void releasePlayer() {
        releasePlayer(false);
    }
    private void releasePlayer(boolean retainAudio) {
        lifecyclePausedPlayer = null;
        lifecycleResumeWanted = false;
        boolean retireAsync = !isProfileOpen && videoPlayer != null;
        motionExitPausedPlayer = null;
        motionExitPausedSession = 0;
        resumeAudioUnchanged = false;
        ++replacementCaptureGeneration;
        if (replacementCaptureTimeout != null) AndroidUtilities.cancelRunOnUIThread(replacementCaptureTimeout);
        replacementCaptureTimeout = null;
        replacementCapturePath = null;
        cancelResumeCapture();
        stopBlur();
        VideoPlayer p = videoPlayer; videoPlayer = null;
        releaseOutgoingAudio();
        boolean keepSound = retainAudio && p != null && curVidSound && !showingPh
                && !bannerAudioBlocked() && p.isPlaying();
        videoSessionId++;
        clearLatestVideoFrame();
        curVidPath = null; vidReady = false; curVidSound = false; lastVol = -1f;
        videoPreparing = null; vidW = 0; vidH = 0;
        if (keepSound) {
            outgoingAudioPlayer = p;
            outgoingAudioStarted = SystemClock.uptimeMillis();
            try { p.setTextureView(null); } catch (Throwable ignored) {}
            AndroidUtilities.runOnUIThread(outgoingAudioTick, 16);
        } else if (p != null) {
            try {
                if (retireAsync) {
                    p.releasePlayerForRetiringBanner(videoTexture);
                } else {
                    p.releasePlayer(true);
                }
            } catch (Throwable ignored) {}
        }
    }

    public void destroyVideo() {
        clearProfileInfoViewport();
        captureFreezeFrame();
        if (okBmp(freezeBmp) && frozenPath != null) {
            recycle(reopenFreeze);
            reopenFreeze = freezeBmp; reopenFreezePath = frozenPath;
            reopenFreezeEid = viewedProfileId;
            reopenFreezeAccount = viewedAccount;
            freezeBmp = null; frozenPath = null;
        }
        stopBlur(); releasePlayer(isProfileOpen && curBf != null && !curIv); removeVidViews();
        frozenPath = null; maxVh = 0; vidFirstFrameTime = 0;
        lastDa = -1; lastBa = -1f; lastLh = 0; lastVol = -1f;
    }
    private boolean adoptReopenFreeze() {
        boolean adopted = false;
        if (!okBmp(freezeBmp) && okBmp(reopenFreeze)
                && !pathEq(reopenFreezePath, curVidPath)
                && reopenFreezeEid == viewedProfileId && reopenFreezeAccount == viewedAccount) {
            freezeBmp = reopenFreeze;
            frozenPath = reopenFreezePath;
            reopenFreeze = null;
            adopted = true;
        }
        recycle(reopenFreeze);
        reopenFreeze = null;
        reopenFreezePath = null;
        reopenFreezeEid = 0;
        reopenFreezeAccount = -1;
        return adopted;
    }

    private void advanceFreshCoverReveal() {
        if (!freshCoverReveal) return;
        if (vidFreeze == null || !okBmp(freezeBmp)) {
            freshCoverReveal = false;
            freshCoverRevealTick = 0;
            return;
        }
        if (appPaused || videoPausedByTab || overlayOpen || profileCoveredByNavigation
                || !isProfileOpen || profileExitActive) {
            freshCoverRevealTick = 0;
            return;
        }
        double now = t();
        if (freshCoverRevealTick > 0) freshCoverRevealElapsed += Math.max(0, now - freshCoverRevealTick);
        freshCoverRevealTick = now;
        float progress = clamp01(freshCoverRevealElapsed / (VID_FADE / 1000.0));
        vidFreeze.setAlpha((float) (0.5 - 0.5 * Math.cos(Math.PI * progress)));
        if (progress >= 1f) {
            freshCoverReveal = false;
            freshCoverRevealTick = 0;
            dismissFreeze();
        } else {
            postInv();
        }
    }

    private void handleVidFail(String path) {
        try { ctrl.handleVideoFail(path); } catch (Throwable ignored) {}
    }


    private interface VideoFrameCallback {
        void onFrame(Bitmap bitmap);
    }

    private static Bitmap newCaptureTarget(int width, int height) {
        final float scale = Math.min(1f, (float) BMP_MAX / Math.max(width, height));
        return Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
    }

    private void captureVideoFrameAsync(long expectedSession, String expectedPath, VideoFrameCallback callback) {
        captureVideoFrameAsync(expectedSession, expectedPath, null, callback);
    }

    private void captureVideoFrameAsync(long expectedSession, String expectedPath, Bitmap prepared, VideoFrameCallback callback) {
        final Runnable request = () -> {
            final TextureView texture = videoTexture;
            if (texture == null || !texture.isAvailable()
                    || expectedSession != videoSessionId
                    || !pathEq(expectedPath, curVidPath)) {
                recycle(prepared);
                callback.onFrame(null);
                return;
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                Bitmap bitmap = null;
                try {
                    bitmap = texture.getBitmap();
                } catch (Throwable ignored) {}
                if (expectedSession == videoSessionId && pathEq(expectedPath, curVidPath)) {
                    callback.onFrame(bitmap);
                } else {
                    recycle(bitmap);
                    callback.onFrame(null);
                }
                return;
            }

            final int width = vidW;
            final int height = vidH;
            if (width <= 0 || height <= 0 || texture.getSurfaceTexture() == null) {
                recycle(prepared);
                callback.onFrame(null);
                return;
            }
            final Bitmap target;
            final Surface surface;
            final SurfaceTexture sourceTexture = texture.getSurfaceTexture();
            try {
                surface = new Surface(sourceTexture);
            } catch (IllegalArgumentException | Surface.OutOfResourcesException error) {
                recycle(prepared);
                callback.onFrame(null);
                return;
            }
            try {
                target = prepared != null ? prepared : newCaptureTarget(width, height);
            } catch (IllegalArgumentException | OutOfMemoryError error) {
                surface.release();
                callback.onFrame(null);
                return;
            }
            try {
                PixelCopy.request(surface, target, result -> {
                    try {
                        surface.release();
                    } catch (Throwable ignored) {}
                    if (result == PixelCopy.SUCCESS
                            && expectedSession == videoSessionId
                            && texture == videoTexture
                            && texture.getSurfaceTexture() == sourceTexture
                            && pathEq(expectedPath, curVidPath)) {
                        callback.onFrame(target);
                    } else {
                        recycle(target);
                        callback.onFrame(null);
                    }
                }, VIDEO_CAPTURE_HANDLER);
            } catch (Throwable error) {
                try {
                    surface.release();
                } catch (Throwable ignored) {}
                recycle(target);
                callback.onFrame(null);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            request.run();
        } else {
            AndroidUtilities.runOnUIThread(request);
        }
    }

    private void publishLatestVideoFrame(Bitmap bitmap, String path, long session) {
        final Bitmap old;
        synchronized (latestVideoFrameLock) {
            if (!okBmp(bitmap) || session != videoSessionId || !pathEq(path, curVidPath)
                    || !isActiveAccount(rendererAccount)) {
                recycle(bitmap);
                return;
            }
            old = latestVideoFrame;
            latestVideoFrame = bitmap;
            latestVideoFramePath = path;
        }
        if (old != bitmap) {
            recycle(old);
        }
    }

    private void clearLatestVideoFrame() {
        final Bitmap old;
        synchronized (latestVideoFrameLock) {
            old = latestVideoFrame;
            latestVideoFrame = null;
            latestVideoFramePath = null;
        }
        recycle(old);
    }

    private boolean captureFreezeFrame() {
        try {
            if (videoTexture == null || videoPlayer == null || !vidReady) { return false; }
            if (removingPath != null || freshCoverReveal || okBmp(videoCrossfadeBitmap)) return false;
            if (okBmp(freezeBmp) && pathEq(frozenPath, curVidPath)) { return true; }
            final Bitmap fr;
            synchronized (latestVideoFrameLock) {
                if (!pathEq(latestVideoFramePath, curVidPath) || !okBmp(latestVideoFrame)) {
                    return false;
                }
                fr = latestVideoFrame;
                latestVideoFrame = null;
                latestVideoFramePath = null;
            }
            if (!okBmp(fr)) { return false; }
            Bitmap old = freezeBmp; freezeBmp = fr; frozenPath = curVidPath;
            if (vidFreeze != null) {
                try { vidFreeze.animate().cancel(); vidFreeze.setImageBitmap(fr); vidFreeze.setAlpha(1f); } catch (Throwable ignored) {}
            }
            if (old != null && old != fr) recycle(old);
            return true;
        } catch (Throwable e) { return false; }
    }

    private void armResumeCrossfade(Bitmap frame) {
        if (vidFreeze == null || videoTexture == null) {
            recycle(frame);
            return;
        }
        if (!okBmp(frame)) {
            resumeFadeWaitingForFrame = okBmp(videoCrossfadeBitmap);
            recycle(frame);
            return;
        }
        vidFreeze.animate().withEndAction(null).cancel();
        vidFreeze.setImageBitmap(frame);
        vidFreeze.setAlpha(1f);
        vidFreeze.setVisibility(View.VISIBLE);
        Bitmap previous = videoCrossfadeBitmap;
        videoCrossfadeBitmap = frame;
        videoCoverSession = videoSessionId;
        if (previous != frame) recycle(previous);
        resumeFadeWaitingForFrame = true;
    }
    private void startResumeCrossfadeOnFrame() {
        if (!resumeFadeWaitingForFrame || profileCoveredByNavigation || appPaused || videoPausedByTab
                || overlayOpen || !isProfileOpen || profileExitActive || removingPath != null
                || !isVideoAttachedTo(currentTopView)) return;
        resumeFadeWaitingForFrame = false;
        if (okBmp(videoCrossfadeBitmap)) {
            doFreezeSwap(videoTexture, vidFreeze, videoCrossfadeBitmap, RESUME_FADE);
        } else if (videoFrameReady && vidFirstFrameTime > 0 && !waitFrame && videoTexture.isAvailable()) {
            videoTexture.animate().alpha(1f).setDuration(VID_FADE)
                    .setInterpolator(new AccelerateDecelerateInterpolator()).start();
        }
    }

    private void fadeInFreeze(ImageView fv, Bitmap bmp) {
        if (fv == null) return;
        try {
            fv.animate().cancel();
            fv.setImageBitmap(bmp);
            fv.setAlpha(0f);
            fv.animate().alpha(1f).setDuration(VID_FADE)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .start();
        } catch (Throwable e) {
            try { fv.setImageBitmap(bmp); fv.setAlpha(1f); } catch (Throwable ignored) {}
        }
    }

    private ValueAnimator vidXfade;
    private void runFreezeCrossfade(final TextureView tex, final ImageView fv, final Bitmap old) {
        float fa = fv != null ? fv.getAlpha() : 1f;
        if (fv != null && fa < 0.98f) {
            long remain = (long) (VID_FADE * (1f - fa)) + 30;
            final long sessionId = videoSessionId;
            final VideoPlayer player = videoPlayer;
            final String path = curVidPath;
            AndroidUtilities.runOnUIThread(() -> {
                if (isCurrentVideoSession(sessionId, player, path)
                        && fv == vidFreeze && tex == videoTexture) {
                    doFreezeSwap(tex, fv, old);
                }
                else recycle(old);
            }, remain);
            return;
        }
        doFreezeSwap(tex, fv, old);
    }

    private void doFreezeSwap(final TextureView tex, final ImageView fv, final Bitmap old) {
        doFreezeSwap(tex, fv, old, VID_FADE);
    }

    private static final long RESUME_FADE = VID_FADE;

    private void doFreezeSwap(final TextureView tex, final ImageView fv, final Bitmap old, final long dur) {
        try {
            try { if (vidXfade != null) vidXfade.cancel(); } catch (Throwable ignored) {}
            if (tex != null) { try { tex.animate().cancel(); tex.setAlpha(1f); tex.setVisibility(View.VISIBLE); } catch (Throwable ignored) {} }
            if (fv != null) {
                fv.animate().cancel();
                Bitmap previous = videoCrossfadeBitmap;
                videoCrossfadeBitmap = old;
                if (previous != old) recycle(previous);
                fv.animate().alpha(0f).setDuration(dur)
                        .setInterpolator(new AccelerateDecelerateInterpolator())
                        .setUpdateListener(animation -> {
                            if (videoTexture == tex && vidFreeze == fv) {
                                applyAudioVolume(lastAudioExtra);
                                invalidateTopView();
                            }
                        })
                        .withEndAction(() -> {
                            if (videoCrossfadeBitmap == old) {
                                videoCrossfadeBitmap = null;
                                try { fv.setImageBitmap(null); } catch (Throwable ignored) {}
                            }
                            recycle(old);
                        })
                        .start();
            } else {
                recycle(old);
            }
        } catch (Throwable e) {
            if (videoCrossfadeBitmap == old) videoCrossfadeBitmap = null;
            try { if (tex != null) { tex.setVisibility(View.VISIBLE); tex.setAlpha(1f); } } catch (Throwable ignored) {}
            try { if (fv != null) { fv.setAlpha(0f); fv.setImageBitmap(null); } } catch (Throwable ignored) {}
            recycle(old);
        }
    }

    private void resetVideoSurface() {
        final boolean resumePending = resumeCaptureTimeout != null;
        cancelResumeCapture();
        resumeFadeWaitingForFrame = false;
        final float alpha = clamp01(videoTexture.getAlpha());
        final boolean keepFrame = videoFrameReady && vidFirstFrameTime > 0 && alpha > 0f
                && isVideoAttachedTo(currentTopView) && !showingPh && !removalVideoHidden
                && removingPath == null && vidFreeze != null && vidFreeze.getParent() == currentTopView
                && pathEq(curVidPath, frameBfByEid.get(viewedProfileId));
        videoDecoderFrameReady = false;
        videoFrameReady = false;
        vidFirstFrameTime = 0;
        waitFrame = true;
        videoTexture.animate().cancel();
        videoTexture.setAlpha(0f);
        profileExitTextureAlpha = 0f;

        Bitmap previous = videoCrossfadeBitmap;
        videoCrossfadeBitmap = null;
        final boolean sameVideo = videoCoverSession == videoSessionId && okBmp(previous);
        videoCoverSession = -1;
        float opacity = alpha;
        if (previous != null && vidFreeze != null) {
            vidFreeze.animate().withEndAction(null).cancel();
            if (sameVideo && vidFreeze.getVisibility() == View.VISIBLE) {
                opacity += (1f - alpha) * clamp01(vidFreeze.getAlpha());
            }
            vidFreeze.setImageDrawable(null);
            vidFreeze.setAlpha(0f);
        }
        if (keepFrame) {
            if (!captureFreezeFrame() && sameVideo && !okBmp(freezeBmp)) {
                freezeBmp = previous;
                frozenPath = curVidPath;
            }
            if (okBmp(freezeBmp) && pathEq(frozenPath, curVidPath)) {
                vidFreeze.setImageBitmap(freezeBmp);
                vidFreeze.setVisibility(View.VISIBLE);
                vidFreeze.setAlpha(opacity);
                if (opacity < 1f) {
                    freshCoverReveal = true;
                    freshCoverRevealElapsed = Math.acos(1.0 - 2.0 * opacity) / Math.PI * VID_FADE / 1000.0;
                    freshCoverRevealTick = 0;
                }
            }
        }
        if (previous != freezeBmp) recycle(previous);
        if (profileExitActive) profileExitFreezeAlpha = vidFreeze == null ? 0f : vidFreeze.getAlpha();
        if (resumePending) resumePlayerIfReady();
    }

    private void dismissFreeze() {
        try {
            if (!videoFrameReady || !isVideoAttachedTo(currentTopView) || !videoTexture.isAvailable()) return;
            if (!vidReady || appPaused || videoPausedByTab || overlayOpen
                    || profileCoveredByNavigation || !isProfileOpen || profileExitActive) return;
            if (removingPath != null) return;
            if (freshCoverReveal) { postInv(); return; }
            if (vidW <= 0 || vidH <= 0) { return; }
            if (videoTexture.getWidth() <= 0 || videoTexture.getHeight() <= 0) return;
            try { updateVidTransform(0, 0); } catch (Throwable ignored) {}
            if (vidFirstFrameTime != 0) { waitFrame = false; return; }
            waitFrame = false;
            vidFirstFrameTime = t();
            TextureView tex = videoTexture; ImageView fv = vidFreeze;
            videoCoverSession = pathEq(frozenPath, curVidPath) ? videoSessionId : -1;
            frozenPath = null;
            boolean coverVisible = fv != null && fv.getVisibility() == View.VISIBLE
                    && fv.getAlpha() > 0.5f && fv.getDrawable() != null;
            if (coverVisible) {
                Bitmap old = freezeBmp; freezeBmp = null;
                doFreezeSwap(tex, fv, old, RESUME_FADE);
            } else {
                if (fv != null) { try { fv.animate().cancel(); fv.setVisibility(View.GONE); fv.setImageDrawable(null); } catch (Throwable ignored) {} }
                if (tex != null) {
                    try {
                        tex.animate().cancel();
                        tex.setAlpha(0f); tex.setVisibility(View.VISIBLE);
                        tex.animate().alpha(1f).setDuration(VID_FADE)
                                .setInterpolator(new AccelerateDecelerateInterpolator())
                                .setUpdateListener(animation -> {
                                    if (videoTexture == tex) {
                                        applyAudioVolume(lastAudioExtra);
                                        invalidateTopView();
                                    }
                                })
                                .start();
                    } catch (Throwable e) { try { tex.setVisibility(View.VISIBLE); tex.setAlpha(1f); } catch (Throwable ignored) {} }
                }
                Bitmap old = freezeBmp; freezeBmp = null; recycle(old);
            }
        } catch (Throwable ignored) {}
    }

    private boolean captureXfadeBmp() {
        try {
            if (videoTexture == null || videoPlayer == null) return false;
            final Bitmap fr;
            synchronized (latestVideoFrameLock) {
                if (!pathEq(latestVideoFramePath, curVidPath) || !okBmp(latestVideoFrame)) {
                    return false;
                }
                fr = latestVideoFrame;
                latestVideoFrame = null;
                latestVideoFramePath = null;
            }
            if (!okBmp(fr)) return false;
            Bitmap old = xfadeBmp; xfadeBmp = fr; xfadeStart = t();
            if (old != null && old != fr) recycle(old);
            return true;
        } catch (Throwable e) { return false; }
    }

    private void clearXfade() {
        Bitmap old = xfadeBmp; xfadeBmp = null; xfadeStart = 0;
        xfadeMatKey = null;
        if (old != null) { final Bitmap o = old; executor.submit(() -> recycle(o)); }
    }

    private void armPhotoXfade(String oldPath) {
        try {
            if (oldPath == null || oldPath.isEmpty() || isVideoPath(oldPath)) return;
            Bitmap out = bitmaps.remove(oldPath);
            if (!okBmp(out)) { if (out != null) recycle(out); return; }
            Bitmap prev = xfadeBmp;
            xfadeBmp = out; xfadeStart = t(); xfadeMatKey = null;
            if (prev != null && prev != out) { final Bitmap p = prev; executor.submit(() -> recycle(p)); }
        } catch (Throwable ignored) {}
    }

    private void freezeAndRelease() {
        boolean captured = false;
        try { if (vidXfade != null) vidXfade.cancel(); } catch (Throwable ignored) {}
        try {
            if (videoTexture != null && videoPlayer != null && videoTexture.isAvailable()) {
                captured = captureFreezeFrame();
                if (captured) {
                    if (vidFreeze != null) {
                        try { vidFreeze.animate().cancel(); } catch (Throwable ignored) {}
                        vidFreeze.setImageBitmap(freezeBmp);
                        vidFreeze.setAlpha(1f);
                    }
                    waitFrame = true;
                }
            }
        } catch (Throwable ignored) {}
        if (!captured) {
            try { if (videoTexture != null) { videoTexture.setAlpha(0f); videoTexture.setVisibility(View.INVISIBLE); } } catch (Throwable ignored) {}
            waitFrame = true;
        }
        releasePlayer();
    }

    private void readVidSizeAsync(long sessionId, VideoPlayer player, String path) {
        final String fp = path;
        executor.submit(() -> {
            int w = 0, h = 0, rot = 0;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(fp);
                w = parseIntSafe(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                h = parseIntSafe(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                rot = parseIntSafe(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            } catch (Throwable ignored) {
            } finally { try { r.release(); } catch (Throwable ignored) {} }
            if (rot == 90 || rot == 270) { int t = w; w = h; h = t; }
            final int fw = w, fh = h;
            if (fw <= 0 || fh <= 0) return;
            AndroidUtilities.runOnUIThread(() -> {
                if (isCurrentVideoSession(sessionId, player, fp)
                        && (vidW <= 0 || vidH <= 0)) {
                    vidW = fw; vidH = fh;
                    try { updateVidTransform(0, 0); } catch (Throwable ignored) {}
                    if (waitFrame && videoFrameReady) dismissFreeze();
                }
            });
        });
    }

    private static int parseIntSafe(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (Throwable t) { return 0; }
    }

    private void updateVidTransform(int tw, int th) {
        try {
            if (videoTexture == null || videoPlayer == null) return;
            int vw = vidW, vh = vidH;
            if (tw == 0) tw = videoTexture.getWidth();
            if (th == 0) th = videoTexture.getHeight();
            if (vw <= 0 || vh <= 0 || tw <= 0 || th <= 0) {
                return;
            }
            int logicalHeight = hasLogicalVideoViewport(videoTexture) ? profileInfoViewport.logicalHeight : th;
            float sc = Math.max((float) tw / vw, (float) logicalHeight / vh);
            float sw = vw * sc, sh = vh * sc;
            if (vidMatrix == null) vidMatrix = new Matrix();
            vidMatrix.reset();
            vidMatrix.setScale(sw / tw, sh / th);
            vidMatrix.postTranslate((tw - sw) / 2f, (logicalHeight - sh) / 2f);
            videoTexture.setTransform(vidMatrix);
        } catch (Throwable ignored) {}
    }


    private void startBlur() {
        if (BannerConfig.liteMode || !isProfileOpen || appPaused || overlayOpen || videoPausedByTab
                || profileCoveredByNavigation || profileExitActive || removingPath != null) return;
        Thread cur = blurThread;
        AtomicBoolean curStop = blurStop;
        if (cur != null && cur.isAlive() && curStop != null && !curStop.get()) return;
        final int gen = ++blurGen;
        AtomicBoolean stop = new AtomicBoolean(false);
        blurStop = stop;
        blurThread = new Thread(() -> blurWork(stop, gen), "nimarko-banner-blur");
        blurThread.setDaemon(true);
        blurThread.start();
    }

    private void stopBlur() {
        Thread retiring = blurThread;
        if (blurStop != null) blurStop.set(true);
        blurThread = null; blurStop = null;
        blurGen++;
        if (retiring != null) retiring.interrupt();
    }

    private void blurWork(AtomicBoolean stop, int gen) {
        try {
            boolean gotFirst = false;
            for (double d : new double[]{1.0, 1.0, 1.0, 1.5}) {
                if (sleepStop(stop, d) || gen != blurGen) return;
                if (BannerConfig.liteMode) return;
                if (overlayOpen || appPaused || videoPausedByTab) continue;
                if (t() - animDoneTime < 0.5) continue;
                if (videoTexture != null && videoPlayer != null && vidReady) {
                    if (grabBlur(gen)) { gotFirst = true; break; }
                }
            }
            if (!gotFirst) {
                if (sleepStop(stop, 1.5) || gen != blurGen) return;
                if (videoTexture != null && videoPlayer != null && vidReady) grabBlur(gen);
            }
            while (!stop.get() && gen == blurGen) {
                if (sleepStop(stop, BLUR_INT)) break;
                if (BannerConfig.liteMode) continue;
                if (overlayOpen || appPaused || videoPausedByTab) continue;
                if (videoTexture != null && videoPlayer != null && vidReady) grabBlur(gen);
            }
        } catch (Throwable ignored) {}
    }

    private boolean sleepStop(AtomicBoolean stop, double secs) {
        if (stop.get()) return true;
        long ms = (long) (secs * 1000);
        try {
            if (ms > 0) Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
        return stop.get();
    }

    private boolean grabBlur(int gen) {
        if (BannerConfig.liteMode) return false;
        if (gen != blurGen) return false;
        try {
            if (videoTexture == null || videoPlayer == null || !vidReady) return false;
            final Bitmap[] cap = {null};
            final boolean[] acceptingCapture = {true};
            final Object captureLock = new Object();
            final CountDownLatch latch = new CountDownLatch(1);
            final long captureSession = videoSessionId;
            final String capturePath = curVidPath;
            final long frame = renderedFrame;
            synchronized (latestVideoFrameLock) {
                if (usesLiveVideoBlur() && sampledFrame == frame && okBmp(latestVideoFrame)
                        && pathEq(latestVideoFramePath, capturePath)) return true;
            }
            final int width = vidW, height = vidH;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                if (width <= 0 || height <= 0) return false;
                cap[0] = newCaptureTarget(width, height);
            }
            AndroidUtilities.runOnUIThread(() -> {
                final Bitmap prepared;
                synchronized (captureLock) {
                    if (!acceptingCapture[0]) return;
                    prepared = cap[0];
                    cap[0] = null;
                }
                if (gen != blurGen || width != vidW || height != vidH || !canRefreshVideoBlur(captureSession, capturePath)) {
                    recycle(prepared);
                    latch.countDown();
                    return;
                }
                captureVideoFrameAsync(captureSession, capturePath, prepared, captured -> {
                    Bitmap discard = null;
                    synchronized (captureLock) {
                        if (acceptingCapture[0] && gen == blurGen) {
                            cap[0] = captured;
                        } else {
                            discard = captured;
                        }
                    }
                    recycle(discard);
                    latch.countDown();
                });
            });
            boolean capturedInTime;
            try {
                capturedInTime = latch.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                capturedInTime = false;
            }
            final Bitmap fr;
            synchronized (captureLock) {
                acceptingCapture[0] = false;
                fr = cap[0];
                cap[0] = null;
            }
            if (!capturedInTime || gen != blurGen) {
                recycle(fr);
                return false;
            }
            if (!okBmp(fr)) return false;
            int fw = fr.getWidth(), fh = fr.getHeight();
            if (fw <= 0 || fh <= 0) { recycle(fr); return false; }
            if (usesLiveVideoBlur()) {
                publishBlurVideoFrame(fr, capturePath, captureSession, gen, frame);
                return true;
            }
            Bitmap sm = Bitmap.createScaledBitmap(fr, Math.max(1, fw / BLUR_DS), Math.max(1, fh / BLUR_DS), true);
            if (sm == fr) sm = fr.copy(Bitmap.Config.ARGB_8888, true);
            if (gen != blurGen || captureSession != videoSessionId || !pathEq(capturePath, curVidPath)) {
                recycle(fr);
                recycle(sm);
                return false;
            }
            publishBlurVideoFrame(fr, capturePath, captureSession, gen, frame);
            if (!okBmp(sm)) return false;
            Utilities.stackBlurBitmap(sm, BLUR_SR);
            final Bitmap fin = sm;
            AndroidUtilities.runOnUIThread(() -> {
                ImageView blurView = vidBlur;
                if (gen != blurGen || blurView == null
                        || !canRefreshVideoBlur(captureSession, capturePath)) { recycle(fin); return; }
                Bitmap old = vidBlurBmp;
                boolean isFirst = !okBmp(old);
                try {
                    blurView.animate().cancel();
                    if (isFirst) blurView.setImageBitmap(fin);
                    else {
                        BitmapDrawable incoming = new BitmapDrawable(blurView.getResources(), fin);
                        incoming.setAlpha(0);
                        LayerDrawable transition = new LayerDrawable(new Drawable[]{
                                new BitmapDrawable(blurView.getResources(), old), incoming});
                        blurView.setImageDrawable(transition);
                        previousVideoBlur = old;
                        ValueAnimator animator = ValueAnimator.ofInt(0, 255);
                        videoBlurTransition = animator;
                        animator.setDuration(300);
                        animator.setInterpolator(new LinearInterpolator());
                        animator.addUpdateListener(a -> incoming.setAlpha((Integer) a.getAnimatedValue()));
                        animator.addListener(new AnimatorListenerAdapter() {
                            @Override public void onAnimationEnd(Animator animation) {
                                if (videoBlurTransition != animation) return;
                                videoBlurTransition = null;
                                if (vidBlur != blurView || vidBlurBmp != fin) return;
                                blurView.setImageBitmap(fin);
                                previousVideoBlur = null;
                                recycle(old);
                            }
                        });
                    }
                } catch (Throwable e) {
                    ValueAnimator failedAnimation = videoBlurTransition;
                    videoBlurTransition = null;
                    if (failedAnimation != null) failedAnimation.cancel();
                    previousVideoBlur = null;
                    try { blurView.setImageBitmap(old); } catch (Throwable ignored) {}
                    recycle(fin);
                    return;
                }
                vidBlurBmp = fin;
                if (videoBlurTransition != null) videoBlurTransition.start();
                if (isFirst) {
                    blurFadeStart = t(); lastBa = -2f;
                    try { blurView.setAlpha(0f); } catch (Throwable ignored) {}
                    invalidateTopView();
                }
            });
            return true;
        } catch (Throwable e) { return false; }
    }
    private void publishBlurVideoFrame(Bitmap bitmap, String path, long session, int generation, long frame) {
        AndroidUtilities.runOnUIThread(() -> {
            if (generation != blurGen || !canRefreshVideoBlur(session, path)) {
                recycle(bitmap);
                return;
            }
            publishLatestVideoFrame(bitmap, path, session);
            synchronized (latestVideoFrameLock) {
                if (latestVideoFrame == bitmap) sampledFrame = frame;
            }
        });
    }
    private boolean canRefreshVideoBlur(long session, String path) {
        return isActiveAccount(rendererAccount) && session == videoSessionId
                && pathEq(path, curVidPath) && isProfileOpen && vidReady && vidFirstFrameTime > 0
                && !appPaused && !overlayOpen && !videoPausedByTab
                && !profileExitActive && !BannerConfig.liteMode
                && isVideoAttachedTo(currentTopView) && vidBlur != null
                && previousVideoBlur == null;
    }

    private static double getOrD(Map<String, Double> m, String k) { Double v = m.get(k); return v == null ? 0 : v; }


    private final class BannerDelegate implements VideoPlayer.VideoPlayerDelegate {
        private final long sessionId;
        private final VideoPlayer player;
        private final String cp;
        BannerDelegate(long sessionId, VideoPlayer player, String cp) {
            this.sessionId = sessionId;
            this.player = player;
            this.cp = cp;
        }

        @Override public void onStateChanged(boolean playWhenReady, int playbackState) {
            try {
                if (!isCurrentVideoSession(sessionId, player, cp)) return;
                if (playbackState == 3 && !vidReady) {
                    if (!player.isPlaying() && lifecyclePausedPlayer != player
                            && player.canAutoStartTransientPlayback()) {
                        lifecyclePausedPlayer = player;
                        lifecyclePausedSession = sessionId;
                        lifecycleResumeWanted = true;
                    }
                    vidReady = true;
                    failVids.remove(cp);
                    lastFxExtra = -1; lastFxExpand = -1;
                    if (!appPaused && isProfileOpen && !videoPausedByTab && !overlayOpen) {
                        resumePlayerIfReady();
                    }
                    try { updateVidTransform(0, 0); } catch (Throwable ignored) {}
                    if (waitFrame && videoFrameReady) dismissFreeze();
                    startBlur();
                    invalidateTopView();
                }
            } catch (Throwable ignored) {}
        }

        @Override public void onError(VideoPlayer player, Exception e) {
            try {
                AndroidUtilities.runOnUIThread(() -> {
                    if (!isCurrentVideoSession(sessionId, this.player, cp)
                            || player != this.player) {
                        return;
                    }
                    failVids.put(cp, t());
                    removeVidViews();
                    releasePlayer();
                    executor.submit(() -> handleVidFail(cp));
                });
            } catch (Throwable ignored) {}
        }

        @Override public void onVideoSizeChanged(int width, int height, int unappliedRotationDegrees, float pixelWidthHeightRatio) {
            try {
                if (!isCurrentVideoSession(sessionId, player, cp)) return;
                if (width <= 0 || height <= 0) return;
                int displayWidth = pixelWidthHeightRatio > 0f ? Math.max(1, Math.round(width * pixelWidthHeightRatio)) : width;
                boolean rotated = unappliedRotationDegrees == 90 || unappliedRotationDegrees == 270;
                vidW = rotated ? height : displayWidth;
                vidH = rotated ? displayWidth : height;
                updateVidTransform(0, 0);
                if (waitFrame && videoFrameReady) dismissFreeze();
            } catch (Throwable ignored) {}
        }

        @Override public void onRenderedFirstFrame() {
            try {
                if (isCurrentVideoSession(sessionId, player, cp)) {
                    videoDecoderFrameReady = true;
                    invalidateTopView();
                }
            } catch (Throwable ignored) {}
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
            try {
                if (isCurrentVideoSession(sessionId, player, cp) && videoDecoderFrameReady
                        && isVideoAttachedTo(currentTopView)
                        && videoTexture.getSurfaceTexture() == surfaceTexture) {
                    renderedFrame++;
                    if (!videoFrameReady) {
                        videoFrameReady = true;
                        captureVideoFrameAsync(sessionId, cp, frame -> publishLatestVideoFrame(frame, cp, sessionId));
                    }
                    if (waitFrame) dismissFreeze();
                    startResumeCrossfadeOnFrame();
                }
            } catch (Throwable ignored) {}
        }

        @Override public boolean onSurfaceDestroyed(SurfaceTexture surfaceTexture) {
            if (surfaceTexture != null && isCurrentVideoSession(sessionId, player, cp)
                    && videoTexture != null && videoTexture.getSurfaceTexture() == surfaceTexture) {
                resetVideoSurface();
                releaseOutgoingAudio();
                applyAudioVolume(lastAudioExtra);
                invalidateTopView();
            }
            return false;
        }
    }
    private static final class PhotoBlur {
        final Bitmap bitmap;
        final double readyAt;
        PhotoBlur(Bitmap bitmap, double readyAt) {
            this.bitmap = bitmap;
            this.readyAt = readyAt;
        }
        float progress(double now) {
            float p = clamp01((now - readyAt) / BLUR_FADE_DUR);
            return p * p * (3f - 2f * p);
        }
    }
    private static final class BitmapLru<K, V> extends LinkedHashMap<K, V> {
        private final int maxCount;
        private final long maxBytes;
        private final Function<V, Bitmap> bitmapOf;
        private final Supplier<Set<K>> visibleKeys;

        BitmapLru(int maxCount, long maxBytes, Function<V, Bitmap> bitmapOf, Supplier<Set<K>> visibleKeys) {
            super(16, 0.75f, true);
            this.maxCount = maxCount;
            this.maxBytes = maxBytes;
            this.bitmapOf = bitmapOf;
            this.visibleKeys = visibleKeys;
        }

        private long bytes(V value) {
            Bitmap bitmap = value == null ? null : bitmapOf.apply(value);
            return okBmp(bitmap) ? bitmap.getAllocationByteCount() : 0;
        }

        @Override public synchronized V get(Object key) { return super.get(key); }
        @Override public synchronized V remove(Object key) { return super.remove(key); }

        @Override public synchronized V put(K key, V value) {
            V previous = super.put(key, value);
            trimToBudget(key);
            return previous;
        }

        synchronized void trimToBudget(K newest) {
            long total = 0;
            for (V value : values()) total += bytes(value);
            if (total <= maxBytes && size() <= maxCount) return;
            Set<K> visible = visibleKeys.get();
            Iterator<Map.Entry<K, V>> it = entrySet().iterator();
            while ((total > maxBytes || size() > maxCount) && it.hasNext()) {
                Map.Entry<K, V> entry = it.next();
                if (java.util.Objects.equals(newest, entry.getKey()) || visible.contains(entry.getKey())) continue;
                total -= bytes(entry.getValue());
                it.remove();
            }
        }

        synchronized void trimUnused() {
            if (!isEmpty()) keySet().retainAll(visibleKeys.get());
        }

        synchronized void clearAll() {
            for (V value : values()) {
                if (value != null) recycle(bitmapOf.apply(value));
            }
            clear();
        }

        synchronized void clearFailed() {
            values().removeIf(value -> value == null || !okBmp(bitmapOf.apply(value)));
        }
    }
}
