/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.banners;

import android.graphics.Bitmap;
import android.text.TextUtils;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.util.AtomicFile;

import app.nimarkogram.messenger.utils.InlineAuth;

import androidx.annotation.StringRes;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

public final class BannerController {

    private static final long VIDEO_RETRY_DELAY_MS = 5_000L;
    private static final long FAIL_CD       = 30_000L;
    private static final long VER_CHECK_INT = 60_000L;
    private static final long STATUS_INT    = 300_000L;

    private static final String[] ALLOWED_EXT = {".mp4", ".jpg", ".jpeg", ".png"};

    private static volatile BannerController instance;

    public static BannerController getInstance() {
        BannerController local = instance;
        if (local == null) {
            synchronized (BannerController.class) {
                local = instance;
                if (local == null) {
                    local = new BannerController();
                    instance = local;
                }
            }
        }
        return local;
    }

    private static final class Meta {
        String version = "";
        String type = "jpg";
        boolean hasSound;
        boolean hideAvatar;
    }

    private static final class Scope {
        final int account;
        final long uid;
        final int loginTime;
        Scope(int account, long uid) {
            this.account = account;
            this.uid = uid;
            loginTime = UserConfig.getInstance(account).loginTime;
        }
        boolean ownsSlot() {
            UserConfig config = UserConfig.getInstance(account);
            return uid == config.getClientUserId() && loginTime == config.loginTime;
        }
        String fileTag() { return account + "_" + uid; }
        @Override public boolean equals(Object o) {
            return o instanceof Scope && ((Scope) o).account == account && ((Scope) o).uid == uid;
        }
        @Override public int hashCode() { return 31 * account + Long.hashCode(uid); }
    }

    private static final class CacheKey {
        final Scope scope;
        final long eid;
        CacheKey(Scope scope, long eid) { this.scope = scope; this.eid = eid; }
        @Override public boolean equals(Object o) {
            return o instanceof CacheKey && ((CacheKey) o).eid == eid && ((CacheKey) o).scope.equals(scope);
        }
        @Override public int hashCode() { return 31 * scope.hashCode() + Long.hashCode(eid); }
    }

    private volatile String myStatus = "none";
    private volatile boolean myHideAvatar;
    private volatile boolean myHasSound;
    private volatile String myStatusRaw;
    private volatile boolean statusEverFetched;
    private static final int STATUS_SKIPPED = -2;

    private final Map<CacheKey, String> cachedBanners = new ConcurrentHashMap<>();
    private final Map<String, CacheKey> bannerByPath = new ConcurrentHashMap<>();
    private final Map<CacheKey, Meta> bannersMeta = new ConcurrentHashMap<>();
    private final Map<CacheKey, Object> loading = new ConcurrentHashMap<>();
    private final Set<CacheKey> usersNoBanner = ConcurrentHashMap.newKeySet();
    private final Map<CacheKey, Long> failTimes = new ConcurrentHashMap<>();
    private final Map<CacheKey, Long> checkTimes = new ConcurrentHashMap<>();
    private final Map<CacheKey, Long> existsTimes = new ConcurrentHashMap<>();
    private final Set<Scope> statusFetching = ConcurrentHashMap.newKeySet();
    private final Set<Scope> moderationSending = ConcurrentHashMap.newKeySet();
    private volatile Scope checkingSubmission;
    private final Set<Scope> settingsRefreshing = ConcurrentHashMap.newKeySet();
    private Scope settingsRefreshOwner;
    private long settingsRefreshAfter;
    private int settingsRefreshError;

    private final Object cacheLock = new Object();
    private final Object authLock = new Object();
    private final Object indexPersistenceLock = new Object();
    private final Object statusStateLock = new Object();
    private final Object localBannerLock = new Object();
    private final Map<Scope, Long> indexRevisions = new HashMap<>();
    private long statusRevision;
    private long moderationRevision, hideAvatarRevision;
    private long statusActivityRevision;
    private boolean hideAvatarWorkerRunning;
    private Scope hideAvatarPendingScope;
    private Scope hideAvatarRequestedScope;
    private boolean hideAvatarPendingValue;
    private long hideAvatarRequestSerial;
    private Scope hideAvatarReconcileScope;
    private int hideAvatarReconcileAttemptsLeft;
    private volatile long localBannerGeneration;
    private volatile String checkedLocalPath;
    private volatile long checkLocalAfter;
    private final Map<CacheKey, Long> videoRetryAfter = new ConcurrentHashMap<>();
    private final Gson gson = new Gson();

    private final ExecutorService executor = Executors.newFixedThreadPool(4, new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "nimarko-banner");
            t.setDaemon(true);
            return t;
        }
    });

    private String storageDir = "";
    private String cacheFolder = "";
    private File placeholderFile;
    private volatile boolean phReady;
    private volatile boolean phDownloading;
    private volatile boolean started;
    private volatile Thread statusLoopThread;
    private volatile Scope currentScope;
    private Scope cacheRestoreScheduledFor;
    private Scope pendingCacheRestore;
    private final Set<CacheKey> deferredBannerLoads = new HashSet<>();
    private final Set<CacheKey> pausedVideoRetries = new HashSet<>();

    private volatile Runnable settingsReloader;

    private BannerController() {}


    public void ensureStarted() {
        if (started) {
            if (BannerConfig.enabled) startStatusLoop();
            return;
        }
        synchronized (this) {
            if (started) return;
            try {
                File folder = new File(ApplicationLoader.getFilesDirFixed(), "nimarkobanner");
                if (!folder.exists()) //noinspection ResultOfMethodCallIgnored
                    folder.mkdirs();
                storageDir = folder.getAbsolutePath();
                File cache = new File(folder, "cache");
                if (!cache.exists()) //noinspection ResultOfMethodCallIgnored
                    cache.mkdirs();
                cacheFolder = cache.getAbsolutePath();
                File shared = new File(ApplicationLoader.getFilesDirFixed().getParentFile(), "cache/ettacent_shared");
                if (!shared.exists()) //noinspection ResultOfMethodCallIgnored
                    shared.mkdirs();
                placeholderFile = new File(shared, "zaglus.mp4");
            } catch (Throwable t) {
                FileLog.e("nimarko-banner: dir setup failed", t);
            }
            started = true;
            myId();
            scheduleCacheRestore(currentScope, null);
            if (BannerConfig.enabled) startStatusLoop();
        }
    }

    public synchronized void setPollingEnabled(boolean enabled) {
        if (enabled) {
            ensureStarted();
            startStatusLoop();
        } else {
            Thread thread = statusLoopThread;
            statusLoopThread = null;
            if (thread != null) thread.interrupt();
        }
    }

    public synchronized void onAppVisibilityChanged() {
        if (ApplicationLoader.mainInterfacePaused) {
            setPollingEnabled(false);
        } else {
            if (started) startStatusLoop();
            for (CacheKey key : pausedVideoRetries) {
                executor.submit(() -> retryVideo(key));
            }
            pausedVideoRetries.clear();
        }
    }
    public synchronized void setSettingsReloader(Runnable r) { settingsReloader = r; }
    public synchronized void clearSettingsReloader(Runnable r) {
        if (settingsReloader == r) settingsReloader = null;
    }
    public boolean isModerationSending() {
        Scope owner = currentScope;
        return owner != null && moderationSending.contains(owner);
    }
    public boolean isCheckingSubmission() {
        Scope owner = currentScope;
        return owner != null && owner == checkingSubmission;
    }
    public boolean isStatusRefreshing() {
        Scope owner = currentScope;
        return owner != null && settingsRefreshing.contains(owner);
    }
    public int settingsStatusError() {
        synchronized (statusStateLock) {
            return currentScope != null && currentScope.equals(settingsRefreshOwner) ? settingsRefreshError : 0;
        }
    }

    private void reloadSettings() {
        Runnable r = settingsReloader;
        if (r != null) AndroidUtilities.runOnUIThread(r);
    }


    public long myId() {
        int acc = UserConfig.selectedAccount;
        long uid;
        try {
            uid = UserConfig.getInstance(acc).getClientUserId();
        } catch (Throwable t) {
            uid = 0L;
        }
        Scope scope = currentScope;
        if (scope == null || scope.account != acc || scope.uid != uid
                || scope.loginTime != UserConfig.getInstance(acc).loginTime) {
            switchScope(new Scope(acc, uid));
        }
        return uid;
    }

    private void switchScope(Scope next) {
        Scope previous;
        synchronized (this) {
            if (next.account != UserConfig.selectedAccount || !next.ownsSlot()) return;
            previous = currentScope;
            if (next.equals(previous) && next.loginTime == previous.loginTime) return;
            pausedVideoRetries.clear();
            synchronized (statusStateLock) {
                statusRevision++;
                moderationRevision++;
                checkingSubmission = null;
                hideAvatarRevision++;
                statusActivityRevision++;
                hideAvatarPendingScope = null;
                hideAvatarRequestedScope = null;
                hideAvatarReconcileScope = null;
                hideAvatarReconcileAttemptsLeft = 0;
                hideAvatarRequestSerial++;
                myStatus = "none";
                myStatusRaw = null;
                statusEverFetched = false;
                myHideAvatar = false;
                myHasSound = false;
            }
            synchronized (localBannerLock) {
                localBannerGeneration++;
            }
            clearMemoryCaches();
            long displacedUid = BannerConfig.activateScope(next.account, next.uid);
            BannerConfig.reloadAccount();
            synchronized (statusStateLock) {
                currentScope = next;
            }
            scheduleCacheRestore(next, displacedUid != 0L ? new Scope(next.account, displacedUid) : null);
        }
        if (previous != null) invalidate();
    }
    private synchronized void scheduleCacheRestore(Scope next, Scope displacedScope) {
        if (!started || next == null || next.uid == 0L || !isCurrentScope(next)
                || cacheRestoreScheduledFor == next) return;
        final long indexStartRevision;
        synchronized (indexPersistenceLock) {
            indexStartRevision = indexRevisions.getOrDefault(next, 0L);
        }
        cacheRestoreScheduledFor = next;
        synchronized (cacheLock) {
            pendingCacheRestore = next;
        }
        executor.submit(() -> {
            try {
                if (displacedScope != null) cleanupScopeFiles(displacedScope);
                if (!isCurrentScope(next)) return;
                readStatusCache(next);
                readIndex(next, indexStartRevision);
            } finally {
                ArrayList<CacheKey> deferred = new ArrayList<>();
                synchronized (cacheLock) {
                    if (pendingCacheRestore == next) pendingCacheRestore = null;
                    Iterator<CacheKey> iterator = deferredBannerLoads.iterator();
                    while (iterator.hasNext()) {
                        CacheKey key = iterator.next();
                        if (key.scope == next) {
                            deferred.add(key);
                            iterator.remove();
                        }
                    }
                }
                if (isCurrentScope(next)) {
                    for (CacheKey key : deferred) loadBannerAsync(key);
                    reloadSettings();
                    AndroidUtilities.runOnUIThread(this::invalidate);
                }
            }
        });
    }

    private void clearMemoryCaches() {
        synchronized (cacheLock) {
            cachedBanners.clear();
            bannerByPath.clear();
            bannersMeta.clear();
            loading.clear();
            usersNoBanner.clear();
            failTimes.clear();
            videoRetryAfter.clear();
            checkedLocalPath = null;
            checkTimes.clear();
            existsTimes.clear();
            deferredBannerLoads.clear();
        }
    }

    private boolean isCurrentScope(Scope scope) {
        try {
            return scope != null && scope == currentScope
                    && scope.account == UserConfig.selectedAccount
                    && scope.ownsSlot();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isScopeOwner(Scope scope) {
        try {
            return scope != null && scope.uid != 0L
                    && scope.ownsSlot();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private Scope scope() {
        myId();
        return currentScope;
    }

    private CacheKey key(long eid) { return new CacheKey(scope(), eid); }
    private static CacheKey key(Scope scope, long eid) { return new CacheKey(scope, eid); }

    private void cleanupScopeFiles(Scope scope) {
        safeRemove(statusFile(scope));
        safeRemove(indexFile(scope));
        synchronized (indexPersistenceLock) {
            indexRevisions.remove(scope);
        }
        File[] files = new File(cacheFolder).listFiles();
        if (files != null) {
            String prefix = scope.fileTag() + "_";
            for (File file : files) {
                if (file.getName().startsWith(prefix)) safeRemove(file);
            }
        }
        for (String ext : ALLOWED_EXT) {
            safeRemove(new File(storageDir, "local_banner_" + scope.fileTag() + ext));
        }
    }


    public static final class Resolved {
        public final String path;
        public final boolean isVideo;
        public final boolean loading;
        Resolved(String path, boolean isVideo, boolean loading) {
            this.path = path; this.isVideo = isVideo; this.loading = loading;
        }
    }

    public java.util.function.BooleanSupplier captureSelectionOwner() {
        Scope owner = scope();
        return () -> owner.uid != 0 && isCurrentScope(owner);
    }

    private void checkLocalFile(Scope owner, String path) {
        long time = SystemClock.elapsedRealtime();
        if (path.equals(checkedLocalPath) && time < checkLocalAfter) return;
        checkedLocalPath = path;
        checkLocalAfter = time + FAIL_CD;
        executor.submit(() -> {
            if (new File(path).isFile()) return;
            synchronized (localBannerLock) {
                if (!isCurrentScope(owner) || !path.equals(BannerConfig.getLocalBannerPath(owner.account, owner.uid))) return;
                BannerConfig.setLocalBannerPath(owner.account, owner.uid, "");
            }
            reloadSettings();
            invalidate();
        });
    }

    public Resolved resolve(long eid) {
        long my = myId();
        CacheKey k = key(eid);
        String bf = null;
        boolean isLoading = false;
        if (eid == my) {
            if ("approved".equals(myStatus)) {
                bf = findCachedBanner(k);
                if (bf == null && shouldCheckBanner(k)) {
                    loadBannerAsync(k);
                }
            } else {
                String lp = BannerConfig.getLocalBannerPath(k.scope.account, k.scope.uid);
                if (!TextUtils.isEmpty(lp)) {
                    bf = lp;
                    checkLocalFile(k.scope, lp);
                }
            }
        } else {
            bf = findCachedBanner(k);
            if (bf == null && shouldCheckBanner(k)) {
                loadBannerAsync(k);
            }
        }
        isLoading = loading.containsKey(k);
        boolean iv = bf != null && isVideo(bf);
        return new Resolved(bf, iv, isLoading);
    }

    public void maybeKickLoad(long eid) {
        CacheKey k = key(eid);
        if (!cachedBanners.containsKey(k) && shouldCheckBanner(k)) {
            loadBannerAsync(k);
        }
    }

    private boolean shouldCheckBanner(CacheKey k) {
        return !usersNoBanner.contains(k) || !isRecent(checkTimes, k, now(), VER_CHECK_INT);
    }

    public boolean shouldHideAvatar(long eid) {
        long my = myId();
        if (eid == my && !"approved".equals(myStatus)) return false;
        CacheKey k = key(eid);
        String p = cachedBanners.get(k);
        if (p == null) return false;
        if (eid == my) return myHideAvatar;
        Meta m = bannersMeta.get(k);
        return m != null && m.hideAvatar;
    }

    public boolean hasNoRealBanner(long eid) {
        long my = myId();
        if (eid == my) {
            if ("approved".equals(myStatus)) return false;
            if (!statusEverFetched) return false;
            Scope owner = scope();
            return TextUtils.isEmpty(BannerConfig.getLocalBannerPath(owner.account, owner.uid));
        }
        return usersNoBanner.contains(key(eid));
    }

    public boolean hasSound(long eid) {
        long my = myId();
        if (eid == my) return myHasSound;
        Meta m = bannersMeta.get(key(eid));
        return m != null && m.hasSound;
    }

    public long eidForPath(String path) {
        CacheKey e = bannerByPath.get(path);
        return e == null || !e.scope.equals(scope()) ? 0 : e.eid;
    }


    public boolean placeholderReady() { return phReady && placeholderFile != null; }
    public String placeholderPath() { return placeholderFile != null ? placeholderFile.getAbsolutePath() : ""; }
    public boolean hasMeta(long eid) { return bannersMeta.containsKey(key(eid)); }

    private void dlPlaceholder() {
        if (phDownloading || placeholderFile == null) return;
        phDownloading = true;
        try {
            if (validDownload(placeholderFile, "mp4")) {
                phReady = true;
                return;
            }
            //noinspection ResultOfMethodCallIgnored
            placeholderFile.delete();
            if (BannerHttp.download(BannerHttp.PLACEHOLDER_URL, placeholderFile)
                    && validDownload(placeholderFile, "mp4")) {
                phReady = true;
            }
        } catch (Throwable t) {
            FileLog.e("nimarko-banner: placeholder dl failed", t);
        } finally {
            phDownloading = false;
        }
    }

    private String findCachedBanner(CacheKey k) {
        String p = cachedBanners.get(k);
        if (p == null) return null;
        long now = now();
        if (!isRecent(existsTimes, k, now, FAIL_CD)) {
            existsTimes.put(k, now);
            final String expectedPath = p;
            executor.submit(() -> verifyCachedBanner(k, expectedPath));
        }
        if (!isRecent(checkTimes, k, now, VER_CHECK_INT)) {
            loadBannerAsync(k);
        }
        return p;
    }

    private void verifyCachedBanner(CacheKey key, String expectedPath) {
        if (new File(expectedPath).exists()) {
            return;
        }
        synchronized (cacheLock) {
            if (!isCurrentScope(key.scope) || !expectedPath.equals(cachedBanners.get(key))) {
                return;
            }
            cachedBanners.remove(key);
            bannerByPath.remove(expectedPath);
            bannersMeta.remove(key);
            checkTimes.remove(key);
            existsTimes.remove(key);
        }
        writeIndexAsync(key.scope);
        loadBannerAsync(key);
        invalidate();
    }

    private void loadBannerAsync(CacheKey k) {
        final Object request = new Object();
        synchronized (cacheLock) {
            if (k == null || !isCurrentScope(k.scope)) return;
            if (pendingCacheRestore == k.scope) {
                deferredBannerLoads.add(k);
                return;
            }
            if (SystemClock.elapsedRealtime() < getOr(videoRetryAfter, k)
                    || isRecent(failTimes, k, now(), FAIL_CD)
                    || loading.putIfAbsent(k, request) != null) return;
            videoRetryAfter.remove(k);
        }
        executor.submit(() -> syncBanner(k, request));
    }

    private boolean ownsBannerRequest(CacheKey k, Object request) {
        return isCurrentScope(k.scope) && loading.get(k) == request;
    }

    private void syncBanner(CacheKey k, Object request) {
        final long eid = k.eid;
        File candidate = null;
        try {
            if (!ownsBannerRequest(k, request)) return;
            BannerHttp.BannerInfo info = BannerHttp.getBanner(eid);
            if (!ownsBannerRequest(k, request)) return;
            if (info.httpCode == 404 || info.httpCode == 200 && !info.hasBanner) {
                synchronized (cacheLock) {
                    if (!ownsBannerRequest(k, request)) return;
                    rmCachedUnlocked(k);
                    usersNoBanner.add(k);
                    checkTimes.put(k, now());
                    failTimes.remove(k);
                }
                writeIndexAsync(k.scope);
                return;
            }
            if (info.httpCode != 200) { recordBannerFailure(k, request); return; }
            boolean needDl, upd = false;
            synchronized (cacheLock) {
                if (!ownsBannerRequest(k, request)) return;
                Meta lm = bannersMeta.get(k);
                boolean fileCached = cachedBanners.containsKey(k)
                        && cachedBanners.get(k) != null && new File(cachedBanners.get(k)).exists();
                needDl = lm == null || !fileCached || !TextUtils.equals(info.version, lm.version)
                        || !TextUtils.equals(info.type, lm.type);
                if (!needDl) {
                    if (lm.hasSound != info.hasSound) { lm.hasSound = info.hasSound; upd = true; }
                    if (lm.hideAvatar != info.hideAvatar) { lm.hideAvatar = info.hideAvatar; upd = true; }
                    if (upd) bannersMeta.put(k, lm);
                    checkTimes.put(k, now());
                    failTimes.remove(k);
                }
            }
            if (!needDl) {
                if (upd) writeIndexAsync(k.scope);
                return;
            }
            if (TextUtils.isEmpty(info.url)) { recordBannerFailure(k, request); return; }
            String filePrefix = k.scope.fileTag() + "_" + eid;
            String ext = "mp4".equals(info.type) ? ".mp4" : "." + info.type;
            String vtag = TextUtils.isEmpty(info.version) ? "" : "_" + info.version.replaceAll("[^A-Za-z0-9]", "");
            candidate = new File(cacheFolder, filePrefix + vtag + "_" + UUID.randomUUID() + ext);
            if (!BannerHttp.download(info.url, candidate) || !validDownload(candidate, info.type)) {
                recordBannerFailure(k, request);
                return;
            }
            String previousPath;
            synchronized (cacheLock) {
                if (!ownsBannerRequest(k, request)) return;
                String path = candidate.getAbsolutePath();
                previousPath = cachedBanners.put(k, path);
                if (previousPath != null) bannerByPath.remove(previousPath);
                bannerByPath.put(path, k);
                Meta m = new Meta();
                m.version = info.version; m.type = info.type;
                m.hasSound = info.hasSound; m.hideAvatar = info.hideAvatar;
                bannersMeta.put(k, m);
                long n = now();
                checkTimes.put(k, n); existsTimes.put(k, n);
                usersNoBanner.remove(k);
                failTimes.remove(k);
                candidate = null;
            }
            if (previousPath != null) safeRemove(new File(previousPath));
            writeIndexAsync(k.scope);
        } catch (Throwable t) {
            recordBannerFailure(k, request);
        } finally {
            safeRemove(candidate);
            if (loading.remove(k, request) && isCurrentScope(k.scope)) invalidate();
        }
    }
    private void recordBannerFailure(CacheKey k, Object request) {
        synchronized (cacheLock) {
            if (ownsBannerRequest(k, request)) failTimes.put(k, now());
        }
    }

    private void rmCachedUnlocked(CacheKey k) {
        String old = cachedBanners.remove(k);
        if (old != null) {
            bannerByPath.remove(old);
            safeRemove(new File(old));
        }
        bannersMeta.remove(k);
        checkTimes.remove(k);
        existsTimes.remove(k);
    }


    private File indexFile(Scope scope) { return new File(cacheFolder, "cache_index_" + scope.fileTag() + ".json"); }

    private void readIndex(Scope scope, long startRevision) {
        try {
            if (!isCurrentScope(scope)) return;
            JsonObject d = readJson(indexFile(scope));
            if (d == null || !isCurrentScope(scope)) return;
            long diskRevision = 0L;
            if (d.has("revision") && d.get("revision").isJsonPrimitive()) {
                try { diskRevision = Math.max(0L, d.get("revision").getAsLong()); } catch (Throwable ignored) {}
            }
            JsonObject paths = d.has("paths") && d.get("paths").isJsonObject() ? d.getAsJsonObject("paths") : new JsonObject();
            JsonObject meta = d.has("meta") && d.get("meta").isJsonObject() ? d.getAsJsonObject("meta") : new JsonObject();
            long now = now();
            ArrayList<CacheKey> redl = new ArrayList<>();
            synchronized (indexPersistenceLock) {
                if (indexRevisions.getOrDefault(scope, 0L) != startRevision
                        || !isCurrentScope(scope)) {
                    return;
                }
                synchronized (cacheLock) {
                    if (!isCurrentScope(scope)) return;
                    for (Map.Entry<String, com.google.gson.JsonElement> e : paths.entrySet()) {
                        long eid;
                        try { eid = Long.parseLong(e.getKey()); } catch (NumberFormatException nf) { continue; }
                        if (!e.getValue().isJsonPrimitive()) continue;
                        String v = e.getValue().getAsString();
                        CacheKey k = new CacheKey(scope, eid);
                        File f = new File(v);
                        if (validFileSize(f)) {
                            cachedBanners.put(k, v);
                            bannerByPath.put(v, k);
                            existsTimes.put(k, now);
                        } else {
                            redl.add(k);
                        }
                    }
                    for (Map.Entry<String, com.google.gson.JsonElement> e : meta.entrySet()) {
                        long eid;
                        try { eid = Long.parseLong(e.getKey()); } catch (NumberFormatException nf) { continue; }
                        if (!e.getValue().isJsonObject()) continue;
                        JsonObject mo = e.getValue().getAsJsonObject();
                        Meta m = new Meta();
                        if (mo.has("version") && mo.get("version").isJsonPrimitive()) m.version = mo.get("version").getAsString();
                        if (mo.has("type") && mo.get("type").isJsonPrimitive()) m.type = mo.get("type").getAsString();
                        if (mo.has("has_sound") && mo.get("has_sound").isJsonPrimitive()) m.hasSound = mo.get("has_sound").getAsBoolean();
                        if (mo.has("hide_avatar") && mo.get("hide_avatar").isJsonPrimitive()) m.hideAvatar = mo.get("hide_avatar").getAsBoolean();
                        bannersMeta.put(new CacheKey(scope, eid), m);
                    }
                    indexRevisions.put(scope, Math.max(startRevision, diskRevision));
                }
            }
            if (!isCurrentScope(scope)) return;
            for (CacheKey k : redl) {
                if (!usersNoBanner.contains(k)) loadBannerAsync(k);
            }
        } catch (Throwable t) {
            FileLog.e("nimarko-banner: readIndex failed", t);
        }
    }

    private void writeIndexAsync(Scope scope) {
        if (scope == null || scope.uid == 0L || !isCurrentScope(scope)) return;
        final long revision;
        synchronized (indexPersistenceLock) {
            revision = indexRevisions.getOrDefault(scope, 0L) + 1L;
            indexRevisions.put(scope, revision);
        }
        executor.submit(() -> writeIndex(scope, revision));
    }

    private void writeIndex(Scope scope, long revision) {
        try {
            if (!isCurrentScope(scope)) return;
            JsonObject paths = new JsonObject();
            JsonObject meta = new JsonObject();
            synchronized (cacheLock) {
                for (Map.Entry<CacheKey, String> e : cachedBanners.entrySet()) {
                    if (!scope.equals(e.getKey().scope)) continue;
                    paths.addProperty(String.valueOf(e.getKey().eid), e.getValue());
                }
                for (Map.Entry<CacheKey, Meta> e : bannersMeta.entrySet()) {
                    if (!scope.equals(e.getKey().scope)) continue;
                    Meta m = e.getValue();
                    JsonObject mo = new JsonObject();
                    mo.addProperty("version", m.version);
                    mo.addProperty("type", m.type);
                    mo.addProperty("has_sound", m.hasSound);
                    mo.addProperty("hide_avatar", m.hideAvatar);
                    meta.add(String.valueOf(e.getKey().eid), mo);
                }
            }
            JsonObject root = new JsonObject();
            root.addProperty("revision", revision);
            root.add("paths", paths);
            root.add("meta", meta);
            synchronized (indexPersistenceLock) {
                if (!isCurrentScope(scope)
                        || indexRevisions.getOrDefault(scope, 0L) != revision) {
                    return;
                }
                writeJsonAtomic(indexFile(scope), root);
            }
        } catch (Throwable t) {
            FileLog.e("nimarko-banner: writeIndex failed", t);
        }
    }

    public String statusString() { return myStatus; }
    public boolean hasKnownStatus() { return statusEverFetched; }
    public boolean hideAvatarFlag() {
        synchronized (statusStateLock) {
            return hideAvatarWorkerRunning && hideAvatarRequestedScope == currentScope
                    ? hideAvatarPendingValue : myHideAvatar;
        }
    }

    private File statusFile(Scope scope) { return new File(storageDir, "server_status_" + scope.fileTag() + ".json"); }

    private void readStatusCache(Scope scope) {
        try {
            final long startRevision;
            final long startActivityRevision;
            synchronized (statusStateLock) {
                if (!isCurrentScope(scope) || statusFetching.contains(scope) || moderationSending.contains(scope)) return;
                startRevision = statusRevision;
                startActivityRevision = statusActivityRevision;
            }
            JsonObject d = readJson(statusFile(scope));
            if (d == null || !isCurrentScope(scope)) return;
            synchronized (statusStateLock) {
                if (!isCurrentScope(scope) || moderationSending.contains(scope)
                        || statusRevision != startRevision
                        || statusActivityRevision != startActivityRevision) {
                    return;
                }
                if (d.has("_client_revision") && d.get("_client_revision").isJsonPrimitive()) {
                    try { statusRevision = Math.max(statusRevision, d.get("_client_revision").getAsLong()); }
                    catch (Throwable ignored) {}
                }
                if (d.has("status") && d.get("status").isJsonPrimitive()) { myStatus = d.get("status").getAsString(); statusEverFetched = true; }
                if (d.has("hide_avatar") && d.get("hide_avatar").isJsonPrimitive()) myHideAvatar = d.get("hide_avatar").getAsBoolean();
                if (d.has("has_sound") && d.get("has_sound").isJsonPrimitive()) myHasSound = d.get("has_sound").getAsBoolean();
                myStatusRaw = d.toString();
            }
        } catch (Throwable ignored) {}
    }

    private void writeStatusCacheLocked(Scope scope, String rawJson, long revision) {
        try {
            if (rawJson != null && isCurrentScope(scope) && statusRevision == revision) {
                JsonObject d = gson.fromJson(rawJson, JsonObject.class);
                if (d != null) {
                    d.addProperty("_client_revision", revision);
                    writeJsonAtomic(statusFile(scope), d);
                    myStatusRaw = d.toString();
                }
            }
        } catch (Throwable ignored) {}
    }

    private long beginStatusMutation(Scope scope, boolean moderation) {
        synchronized (statusStateLock) {
            if (!isCurrentScope(scope)) return -1L;
            statusActivityRevision++;
            statusRevision++;
            return moderation ? ++moderationRevision : ++hideAvatarRevision;
        }
    }

    private boolean statusRevisionMatches(Scope scope, long revision) {
        return revision >= 0L && isCurrentScope(scope) && statusRevision == revision;
    }

    private long finishStatusMutationLocked(Scope scope, long revision, boolean moderation) {
        long currentRevision = moderation ? moderationRevision : hideAvatarRevision;
        if (revision < 0L || !isCurrentScope(scope) || revision != currentRevision) return -1L;
        return ++statusRevision;
    }

    private void persistCurrentStatusLocked(Scope scope, long revision) {
        JsonObject d = null;
        try {
            if (!TextUtils.isEmpty(myStatusRaw)) d = gson.fromJson(myStatusRaw, JsonObject.class);
        } catch (Throwable ignored) {}
        if (d == null) d = new JsonObject();
        d.addProperty("status", myStatus);
        d.addProperty("hide_avatar", myHideAvatar);
        d.addProperty("has_sound", myHasSound);
        writeStatusCacheLocked(scope, d.toString(), revision);
    }

    public boolean fetchStatus() {
        return fetchStatus(scope()) == 200;
    }

    private int fetchStatus(Scope scope) {
        if (scope == null || scope.uid == 0L) return STATUS_SKIPPED;
        final long requestRevision;
        synchronized (statusStateLock) {
            if (!isCurrentScope(scope) || moderationSending.contains(scope)) return STATUS_SKIPPED;
            if (hideAvatarWorkerRunning) {
                hideAvatarReconcileScope = scope;
                hideAvatarReconcileAttemptsLeft = 2;
                return STATUS_SKIPPED;
            }
            if (!statusFetching.add(scope)) return STATUS_SKIPPED;
            statusActivityRevision++;
            requestRevision = statusRevision;
        }
        try {
            BannerHttp.Status s = BannerHttp.fetchStatus(scope.uid);
            if (!s.ok) return s.httpCode == 200 ? -1 : s.httpCode;
            final String old;
            final boolean displayChanged;
            synchronized (statusStateLock) {
                if (!statusRevisionMatches(scope, requestRevision)) return STATUS_SKIPPED;
                displayChanged = !statusEverFetched || !myStatus.equals(s.status)
                        || myHideAvatar != s.hideAvatar || myHasSound != s.hasSound;
                statusEverFetched = true;
                old = myStatus;
                myStatus = s.status;
                myHideAvatar = s.hideAvatar;
                myHasSound = s.hasSound;
                myStatusRaw = s.rawJson;
                writeStatusCacheLocked(scope, s.rawJson, requestRevision);
            }
            if ("pending".equals(old) && "approved".equals(s.status)) {
                CacheKey ownKey = key(scope, scope.uid);
                clearMyCache(ownKey);
                loadBannerAsync(ownKey);
            }
            if (displayChanged) invalidate();
            return 200;
        } finally {
            statusFetching.remove(scope);
            requestHideAvatarReconciliation();
        }
    }

    private synchronized void startStatusLoop() {
        if (!BannerConfig.enabled || ApplicationLoader.mainInterfacePaused || statusLoopThread != null) return;
        Thread t = new Thread(() -> {
            try {
            try { Thread.sleep(2000); } catch (InterruptedException ie) { return; }
                while (Thread.currentThread() == statusLoopThread && BannerConfig.enabled
                        && !ApplicationLoader.mainInterfacePaused) {
                fetchStatus();
                reloadSettings();
                try { Thread.sleep(STATUS_INT); } catch (InterruptedException ie) { return; }
                }
            } finally {
                synchronized (BannerController.this) {
                    if (Thread.currentThread() == statusLoopThread) statusLoopThread = null;
                }
            }
        }, "nimarko-banner-status");
        t.setDaemon(true);
        statusLoopThread = t;
        t.start();
    }

    private void clearMyCache(CacheKey k) {
        synchronized (cacheLock) {
            if (!isCurrentScope(k.scope)) return;
            loading.remove(k);
            String old = cachedBanners.remove(k);
            if (old != null) { bannerByPath.remove(old); safeRemove(new File(old)); }
            bannersMeta.remove(k);
            checkTimes.remove(k);
            existsTimes.remove(k);
            usersNoBanner.remove(k);
            videoRetryAfter.remove(k);
        }
        writeIndexAsync(k.scope);
    }

    private String ensureToken(final Scope scope) {
        if (!isScopeOwner(scope)) return null;
        return InlineAuth.ensureToken(scope.account, authLock, new InlineAuth.Backend() {
            @Override public String cachedToken() {
                return BannerConfig.getAuthToken(scope.account, scope.uid);
            }
            @Override public void cacheToken(String t) {
                BannerConfig.setAuthToken(scope.account, scope.uid, t);
            }
            @Override public InlineAuth.Reg register(long uid) {
                BannerHttp.AuthRegister r = BannerHttp.authRegister(uid);
                InlineAuth.Reg reg = new InlineAuth.Reg();
                reg.code = r.code;
                reg.botUsername = r.botUsername;
                reg.ok = r.ok;
                return reg;
            }
            @Override public String poll(long uid, String code) {
                String t = BannerHttp.authPoll(uid, code);
                return BannerHttp.AUTH_GIVE_UP.equals(t) ? InlineAuth.GIVE_UP : t;
            }
        }, () -> isScopeOwner(scope));
    }


    private boolean ownsSubmission(Scope scope, long revision) {
        synchronized (statusStateLock) {
            return revision >= 0 && revision == moderationRevision && isCurrentScope(scope);
        }
    }

    private boolean commitModerationStatus(Scope scope, long revision, String status) {
        synchronized (statusStateLock) {
            long committed = finishStatusMutationLocked(scope, revision, true);
            if (committed < 0) return false;
            myStatus = status;
            statusEverFetched = true;
            persistCurrentStatusLocked(scope, committed);
            return true;
        }
    }

    private void reconcileSubmission(Scope scope, long revision) {
        final long avatarSerial;
        final boolean avatarWasIdle;
        synchronized (statusStateLock) {
            if (!ownsSubmission(scope, revision)) return;
            checkingSubmission = scope;
            avatarSerial = hideAvatarRequestSerial;
            avatarWasIdle = !hideAvatarWorkerRunning;
        }
        reloadSettings();
        uiModeration(scope, revision, R.string.NM_BAN_SubmitChecking);
        BannerHttp.Status status = BannerHttp.checkSubmissionStatus(scope.uid);
        int notice = R.string.NM_BAN_SubmitUnconfirmed;
        if (status.ok) {
            synchronized (statusStateLock) {
                long committed = finishStatusMutationLocked(scope, revision, true);
                if (committed < 0) return;
                myStatus = status.status;
                if (avatarWasIdle && !hideAvatarWorkerRunning && avatarSerial == hideAvatarRequestSerial) {
                    myHideAvatar = status.hideAvatar;
                    myHasSound = status.hasSound;
                    myStatusRaw = status.rawJson;
                }
                statusEverFetched = true;
                persistCurrentStatusLocked(scope, committed);
            }
            if ("pending".equals(status.status)) {
                clearMyCache(key(scope, scope.uid));
                notice = R.string.NM_BAN_SubmitPendingOnServer;
            } else if ("approved".equals(status.status)) {
                loadBannerAsync(key(scope, scope.uid));
                notice = R.string.NM_BAN_SubmitApprovedOnServer;
            } else if ("blocked".equals(status.status)) {
                notice = R.string.NM_BAN_BlockedError;
            }
        }
        uiModeration(scope, revision, notice);
    }
    public void submitModeration(File tmp, String ext, long size) {
        final Scope operationScope = scope();
        if (!moderationSending.add(operationScope)) {
            safeRemove(tmp);
            return;
        }
        final long operationRevision = beginStatusMutation(operationScope, true);
        reloadSettings();
        executor.submit(() -> {
            try {
                long my = operationScope.uid;
                if (!ownsSubmission(operationScope, operationRevision) || !BannerConfig.enabled
                        || "pending".equals(myStatus) || "blocked".equals(myStatus)) return;
                if (my == 0) { uiModeration(operationScope, operationRevision, R.string.NM_BAN_IdError); return; }
                uiModeration(operationScope, operationRevision, R.string.NM_BAN_Sending);
                String token = ensureToken(operationScope);
                if (!ownsSubmission(operationScope, operationRevision) || !BannerConfig.enabled) return;
                if (TextUtils.isEmpty(token)) { uiModeration(operationScope, operationRevision, R.string.NM_BAN_IdError); return; }
                BannerHttp.SubmitResult r = BannerHttp.submit(tmp, ext, my, size, token);
                if (r.httpCode == 401) {
                    if (!ownsSubmission(operationScope, operationRevision)) return;
                    BannerConfig.setAuthToken(operationScope.account, operationScope.uid, "");
                    token = ensureToken(operationScope);
                    if (!ownsSubmission(operationScope, operationRevision)) return;
                    if (BannerConfig.enabled && !TextUtils.isEmpty(token)) r = BannerHttp.submit(tmp, ext, my, size, token);
                }
                if (!ownsSubmission(operationScope, operationRevision)) return;
                if (r.needsStatusCheck()) {
                    reconcileSubmission(operationScope, operationRevision);
                    return;
                }
                final int notice;
                if (r.httpCode == 200 && r.success) {
                    if (!commitModerationStatus(operationScope, operationRevision, "pending")) return;
                    clearMyCache(key(operationScope, operationScope.uid));
                    notice = R.string.NM_BAN_SentOk;
                } else if (r.httpCode == 401) {
                    notice = R.string.NM_BAN_IdError;
                } else if (r.httpCode == 413) {
                    notice = R.string.NM_BAN_FileTooBig;
                } else if (r.httpCode == 429) {
                    notice = R.string.NM_BAN_RateLimited;
                } else if (r.httpCode == 400 && "invalid_file_type".equals(r.error)) {
                    notice = R.string.NM_BAN_InvalidFormat;
                } else if (r.httpCode == 403 && "user_blocked".equals(r.error)) {
                    if (!commitModerationStatus(operationScope, operationRevision, "blocked")) return;
                    notice = R.string.NM_BAN_BlockedError;
                } else if (r.httpCode == 409) {
                    if (!commitModerationStatus(operationScope, operationRevision, "pending")) return;
                    notice = R.string.NM_BAN_PendingError;
                } else {
                    notice = R.string.NM_BAN_SubmitRefused;
                }
                uiModeration(operationScope, operationRevision, notice);
            } catch (RuntimeException t) {
                FileLog.e("nimarko-banner: submitModeration failed", t);
                uiModeration(operationScope, operationRevision, R.string.NM_BAN_SubmitUnconfirmed);
            } finally {
                safeRemove(tmp);
                synchronized (statusStateLock) {
                    if (checkingSubmission == operationScope) checkingSubmission = null;
                }
                moderationSending.remove(operationScope);
                if (isCurrentScope(operationScope)) invalidate();
                reloadSettings();
                requestHideAvatarReconciliation();
            }
        });
    }


    public void setHideAvatarRemote(boolean v) {
        final Scope operationScope = scope();
        if (operationScope == null || operationScope.uid == 0L) {
            uiErr(R.string.NM_BAN_IdError);
            return;
        }
        synchronized (statusStateLock) {
            if (!isCurrentScope(operationScope) || !"approved".equals(myStatus) || !BannerConfig.enabled) return;
            statusRevision++;
            statusActivityRevision++;
            hideAvatarRequestSerial++;
            hideAvatarRequestedScope = operationScope;
            hideAvatarPendingScope = operationScope;
            hideAvatarPendingValue = v;
            hideAvatarReconcileScope = operationScope;
            hideAvatarReconcileAttemptsLeft = 2;
            if (hideAvatarWorkerRunning) return;
            hideAvatarWorkerRunning = true;
        }
        try {
            executor.submit(this::drainHideAvatarWrites);
        } catch (RuntimeException e) {
            final Scope failedScope;
            final long failedSerial;
            synchronized (statusStateLock) {
                failedScope = hideAvatarPendingScope;
                failedSerial = hideAvatarRequestSerial;
                hideAvatarPendingScope = null;
                hideAvatarWorkerRunning = false;
                statusRevision++;
            }
            FileLog.e("nimarko-banner: hide worker rejected", e);
            postHideAvatarResult(failedScope, failedSerial, -1);
            requestHideAvatarReconciliation();
        }
    }

    private void drainHideAvatarWrites() {
        Scope lastScope = null;
        long lastSerial = -1L;
        int lastCode = -1;
        while (true) {
            final Scope operationScope;
            final boolean value;
            final long serial;
            final long operationRevision;
            synchronized (statusStateLock) {
                operationScope = hideAvatarPendingScope;
                if (operationScope == null || !isCurrentScope(operationScope)
                        || !"approved".equals(myStatus) || !BannerConfig.enabled) {
                    hideAvatarPendingScope = null;
                    hideAvatarWorkerRunning = false;
                    break;
                }
                value = hideAvatarPendingValue;
                serial = hideAvatarRequestSerial;
                hideAvatarPendingScope = null;
                operationRevision = beginStatusMutation(operationScope, false);
            }
            int responseCode = -1;
            try {
                if (isCurrentScope(operationScope)) {
                    responseCode = BannerHttp.setHideAvatar(operationScope.uid, value);
                }
            } catch (Throwable t) {
                FileLog.e("nimarko-banner: hide request failed", t);
            }
            boolean acknowledged = false;
            synchronized (statusStateLock) {
                if (isCurrentScope(operationScope)) {
                    statusRevision++;
            if (responseCode == 200) {
                        long committedRevision = finishStatusMutationLocked(operationScope, operationRevision, false);
                        if (committedRevision >= 0L) {
                            myHideAvatar = value;
                    statusEverFetched = true;
                    persistCurrentStatusLocked(operationScope, committedRevision);
                            acknowledged = true;
                        }
                    }
            } else {
                    Scope active = currentScope;
                    if (isCurrentScope(active) && active.account == operationScope.account
                            && active.uid == operationScope.uid) {
                        hideAvatarReconcileScope = active;
                        hideAvatarReconcileAttemptsLeft = 2;
                    }
                }
            }
            if (acknowledged && isCurrentScope(operationScope)) invalidate();
            lastScope = operationScope;
            lastSerial = serial;
            lastCode = responseCode;
        }
        postHideAvatarResult(lastScope, lastSerial, lastCode);
            reloadSettings();
        requestHideAvatarReconciliation();
    }

    private void requestHideAvatarReconciliation() {
        final Scope operationScope;
        final long serial;
        synchronized (statusStateLock) {
            operationScope = hideAvatarReconcileScope;
            if (operationScope == null || hideAvatarWorkerRunning
                    || !isCurrentScope(operationScope) || statusFetching.contains(operationScope)
                    || moderationSending.contains(operationScope)
                    || hideAvatarReconcileAttemptsLeft <= 0) return;
            serial = hideAvatarRequestSerial;
            hideAvatarReconcileScope = null;
            hideAvatarReconcileAttemptsLeft--;
        }
        try {
            executor.submit(() -> {
                synchronized (statusStateLock) {
                    if (!isCurrentScope(operationScope) || serial != hideAvatarRequestSerial) return;
                }
                int responseCode = fetchStatus(operationScope);
                if (responseCode == STATUS_SKIPPED) {
                    synchronized (statusStateLock) {
                        if (isCurrentScope(operationScope) && serial == hideAvatarRequestSerial
                                && hideAvatarReconcileAttemptsLeft > 0
                                && hideAvatarReconcileScope == null) {
                            hideAvatarReconcileScope = operationScope;
                        }
                    }
                    requestHideAvatarReconciliation();
                }
                if (isCurrentScope(operationScope)) reloadSettings();
            });
        } catch (RuntimeException e) {
            FileLog.e("nimarko-banner: hide reconciliation rejected", e);
        }
    }

    private void postHideAvatarResult(Scope operationScope, long serial, int responseCode) {
        AndroidUtilities.runOnUIThread(() -> {
            synchronized (statusStateLock) {
                if (!isCurrentScope(operationScope) || serial != hideAvatarRequestSerial
                        || hideAvatarWorkerRunning || hideAvatarPendingScope != null) return;
            }
            try {
                int message = responseCode == 200 ? R.string.NM_BAN_HaUpdated
                        : responseCode == 429 ? R.string.NM_BAN_RateLimited : R.string.NM_BAN_HaError;
                String text = LocaleController.getString(message);
                BaseFragment fragment = LaunchActivity.getLastFragment();
                if (fragment != null) {
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, text).show();
                } else {
                    BulletinFactory.global().createSimpleBulletin(R.raw.info, text).show();
                }
            } catch (Throwable ignored) {}
        });
    }

    public void refreshStatus() {
        refreshStatus(true);
    }
    public void refreshStatus(boolean notify) {
        Scope operationScope = scope();
        if (operationScope.uid == 0 || moderationSending.contains(operationScope)) return;
        synchronized (statusStateLock) {
            if (operationScope.equals(settingsRefreshOwner) && SystemClock.elapsedRealtime() < settingsRefreshAfter) return;
            if (!settingsRefreshing.add(operationScope)) return;
            settingsRefreshOwner = operationScope;
            settingsRefreshAfter = SystemClock.elapsedRealtime() + 30_000;
            settingsRefreshError = 0;
        }
        CacheKey ownKey = key(operationScope, operationScope.uid);
        usersNoBanner.remove(ownKey);
        reloadSettings();
        executor.submit(() -> {
            int responseCode = -1;
            try {
                responseCode = fetchStatus(operationScope);
            } finally {
                settingsRefreshing.remove(operationScope);
                synchronized (statusStateLock) {
                    if (isCurrentScope(operationScope) && operationScope.equals(settingsRefreshOwner)) {
                        settingsRefreshError = responseCode == 200 || responseCode == STATUS_SKIPPED ? 0 : responseCode;
                        settingsRefreshAfter = SystemClock.elapsedRealtime()
                                + (responseCode == 429 ? 300_000 : responseCode == 200 ? 30_000 : 60_000);
                    }
                }
                reloadSettings();
            }
            if (!notify || !isCurrentScope(operationScope) || responseCode == STATUS_SKIPPED) return;
            if (responseCode == 200) uiOk(R.string.NM_BAN_StatusUpdated);
            else if (responseCode == 429) uiErr(R.string.NM_BAN_RateLimited);
            else uiErr(R.string.NM_BAN_StatusRefreshFailed);
        });
    }

    public void onAccountSwitched() {
        if (!started) {
            BannerConfig.reloadAccount();
            return;
        }
        myId();
        Scope operationScope = scope();
        CacheKey ownKey = key(operationScope, operationScope.uid);
        usersNoBanner.remove(ownKey);
        reloadSettings();
        invalidate();
        if (!BannerConfig.enabled) return;
        executor.submit(() -> {
            fetchStatus(operationScope);
            reloadSettings();
            if (isCurrentScope(operationScope) && "approved".equals(myStatus)
                    && findCachedBanner(ownKey) == null) {
                loadBannerAsync(ownKey);
            }
            invalidate();
        });
    }

    public void setLocalBanner(File tmp, String ext) {
        final Scope operationScope = scope();
        final long operationGeneration;
        synchronized (localBannerLock) {
            operationGeneration = ++localBannerGeneration;
        }
        executor.submit(() -> {
            String detectedExtension = detectBannerExtension(tmp);
            if (detectedExtension == null || !detectedExtension.equals(ext)) {
                safeRemove(tmp);
                uiErr(R.string.NM_BAN_InvalidFormat);
                return;
            }
            File dest = new File(storageDir, "local_banner_" + operationScope.fileTag()
                    + "_" + UUID.randomUUID() + ext);
            boolean saved = false;
            synchronized (localBannerLock) {
                if (operationGeneration != localBannerGeneration || !BannerConfig.enabled
                        || "approved".equals(myStatus) || !isCurrentScope(operationScope)) {
                    safeRemove(tmp);
                    return;
                }
            }
            AtomicFile atomic = new AtomicFile(dest);
            FileOutputStream out = null;
            try (FileInputStream in = new FileInputStream(tmp)) {
                out = atomic.startWrite();
                byte[] buffer = new byte[8192];
                long total = 0;
                int n;
                while ((n = in.read(buffer)) > 0) {
                    total += n;
                    if (total > BannerHttp.MAX_SIZE) throw new IOException("banner too large");
                    out.write(buffer, 0, n);
                }
                atomic.finishWrite(out);
                out = null;
                saved = true;
            } catch (IOException | SecurityException t) {
                if (out != null) atomic.failWrite(out);
                FileLog.e("nimarko-banner: local save failed", t);
            } finally {
                safeRemove(tmp);
            }
            synchronized (localBannerLock) {
                if (saved && operationGeneration == localBannerGeneration && BannerConfig.enabled
                        && !"approved".equals(myStatus) && isCurrentScope(operationScope)) {
                    for (String oe : ALLOWED_EXT) {
                        File old = new File(storageDir, "local_banner_" + operationScope.fileTag() + oe);
                        if (!old.equals(dest)) safeRemove(old);
                    }
                    String previousPath = BannerConfig.getLocalBannerPath(
                            operationScope.account, operationScope.uid);
                    BannerConfig.setLocalBannerPath(
                            operationScope.account, operationScope.uid, dest.getAbsolutePath());
                    if (!TextUtils.isEmpty(previousPath) && !previousPath.equals(dest.getAbsolutePath())) {
                        safeRemove(new File(previousPath));
                    }
                } else if (saved) {
                    safeRemove(dest);
                    return;
                }
            }
            if (saved && isCurrentScope(operationScope)
                    && operationGeneration == localBannerGeneration) {
                uiOk(R.string.NM_BAN_LocalSet);
                reloadSettings();
                invalidate();
            } else if (!saved) {
                uiErr(R.string.NM_BAN_NoAccess);
            }
        });
    }

    public void removeLocalBanner() {
        Scope operationScope = scope();
        synchronized (localBannerLock) {
            localBannerGeneration++;
            String path = BannerConfig.getLocalBannerPath(operationScope.account, operationScope.uid);
            if (!TextUtils.isEmpty(path)) safeRemove(new File(path));
            for (String ext : ALLOWED_EXT) {
                safeRemove(new File(storageDir, "local_banner_" + operationScope.fileTag() + ext));
            }
            BannerConfig.setLocalBannerPath(operationScope.account, operationScope.uid, "");
        }
        uiOk(R.string.NM_BAN_LocalDeleted);
        reloadSettings();
        invalidate();
    }

    public String storageDir() { return storageDir; }

    private void scheduleVideoRetry(CacheKey key) {
        AndroidUtilities.runOnUIThread(() -> executor.submit(() -> retryVideo(key)), VIDEO_RETRY_DELAY_MS);
    }

    private void retryVideo(CacheKey key) {
        synchronized (this) {
            if (!BannerConfig.enabled || key != null && !isCurrentScope(key.scope)) return;
            if (ApplicationLoader.mainInterfacePaused) {
                pausedVideoRetries.add(key);
                return;
            }
        }
        if (key == null) {
            dlPlaceholder();
            return;
        }
        synchronized (cacheLock) {
            if (!cachedBanners.containsKey(key) && shouldCheckBanner(key)) {
                loadBannerAsync(key);
            }
        }
    }

    public void handleVideoFail(String path) {
        try {
            if (placeholderFile != null && path != null && path.equals(placeholderFile.getAbsolutePath())) {
                phReady = false;
                safeRemove(placeholderFile);
                phDownloading = false;
                scheduleVideoRetry(null);
                return;
            }
            final CacheKey k;
            synchronized (cacheLock) {
                k = path == null ? null : bannerByPath.get(path);
                if (k == null || !isCurrentScope(k.scope) || !path.equals(cachedBanners.get(k))) {
                    return;
                }
                rmCachedUnlocked(k);
                videoRetryAfter.put(k, SystemClock.elapsedRealtime() + VIDEO_RETRY_DELAY_MS);
                usersNoBanner.remove(k);
            }
            writeIndexAsync(k.scope);
            scheduleVideoRetry(k);
        } catch (Throwable ignored) {}
    }

    public static boolean isBannerPluginFile(File file) {
        if (file == null) return false;
        String n = file.getName().toLowerCase(java.util.Locale.ROOT);
        return n.contains("nimarkobanner") && n.endsWith(".plugin");
    }

    private void invalidate() {
        BannerRenderer r = BannerRenderer.peek();
        if (r != null) r.invalidateBannerState();
    }

    private static boolean isVideo(String p) {
        if (p == null) return false;
        return p.toLowerCase().endsWith(".mp4");
    }

    static boolean validFileSize(File file) {
        if (file == null || !file.isFile()) return false;
        long size = file.length();
        return size > 0 && size <= BannerHttp.MAX_SIZE;
    }

    private static boolean validDownload(File f, String type) {
        try {
            if (f == null || !f.exists()) return false;
            String actual = detectBannerExtension(f);
            if ("mp4".equals(type)) return ".mp4".equals(actual);
            return ("jpg".equals(type) || "jpeg".equals(type)) ? ".jpg".equals(actual)
                    : "png".equals(type) && ".png".equals(actual);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String detectBannerExtension(File file) {
        if (!validFileSize(file)) return null;
        byte[] header = new byte[16];
        int headerSize = 0;
        try (FileInputStream in = new FileInputStream(file)) {
            headerSize = in.read(header);
        } catch (Throwable ignored) {}

        boolean png = headerSize >= 8
                && (header[0] & 0xff) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G'
                && header[4] == 0x0d && header[5] == 0x0a && header[6] == 0x1a && header[7] == 0x0a;
        boolean jpeg = headerSize >= 3 && (header[0] & 0xff) == 0xff && (header[1] & 0xff) == 0xd8
                && (header[2] & 0xff) == 0xff;
        if (png || jpeg) {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
                BitmapFactory.Options decode = new BitmapFactory.Options();
                decode.inSampleSize = 1;
                int max = Math.max(bounds.outWidth, bounds.outHeight);
                while (max > 2048L * decode.inSampleSize) decode.inSampleSize <<= 1;
                Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), decode);
                if (bitmap == null) return null;
                bitmap.recycle();
                return png ? ".png" : ".jpg";
            } catch (Throwable ignored) {
                return null;
            }
        }

        boolean mp4 = headerSize >= 12 && header[4] == 'f' && header[5] == 't'
                && header[6] == 'y' && header[7] == 'p';
        if (!mp4) return null;
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("video/")) continue;
                extractor.selectTrack(i);
                if (extractor.getSampleTime() >= 0) return ".mp4";
                extractor.unselectTrack(i);
            }
        } catch (Throwable ignored) {
        } finally {
            try { extractor.release(); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private static boolean isRecent(Map<CacheKey, Long> times, CacheKey key, long time, long interval) {
        Long previous = times.get(key);
        return previous != null && previous <= time && time - previous < interval;
    }

    private static long getOr(Map<CacheKey, Long> m, CacheKey k) {
        Long v = m.get(k);
        return v == null ? 0 : v;
    }

    private static void safeRemove(File f) {
        try { if (f != null && f.exists())
            f.delete(); } catch (Throwable ignored) {}
    }

    private JsonObject readJson(File f) {
        try {
            if (f == null || !f.exists()) return null;
            if (f.length() <= 0 || f.length() > 256 * 1024L) return null;
            byte[] data = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0, n;
                while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            }
            return gson.fromJson(new String(data, "UTF-8"), JsonObject.class);
        } catch (Throwable t) {
            return null;
        }
    }

    private void writeJsonAtomic(File f, JsonObject obj) {
        AtomicFile atomic = new AtomicFile(f);
        FileOutputStream out = null;
        try {
            out = atomic.startWrite();
            out.write(obj.toString().getBytes("UTF-8"));
            atomic.finishWrite(out);
            out = null;
        } catch (Throwable t) {
            if (out != null) atomic.failWrite(out);
        }
    }


    private void uiOk(@StringRes int res) { uiBulletin(LocaleController.getString(res)); }
    private void uiErr(@StringRes int res) { uiBulletin(LocaleController.getString(res)); }

    private void uiBulletin(String text) {
        uiBulletin(text, null, -1, false);
    }

    private void uiModeration(Scope scope, long revision, @StringRes int res) {
        uiBulletin(LocaleController.getString(res), scope, revision, res == R.string.NM_BAN_SubmitChecking);
    }

    private void uiBulletin(String text, Scope owner, long revision, boolean checking) {
        AndroidUtilities.runOnUIThread(() -> {
            if (owner != null && (!ownsSubmission(owner, revision) || checking && checkingSubmission != owner)) return;
            try {
                BaseFragment f = LaunchActivity.getLastFragment();
                if (f != null) {
                    BulletinFactory.of(f).createSimpleBulletin(R.raw.info, text).show();
                } else {
                    BulletinFactory.global().createSimpleBulletin(R.raw.info, text).show();
                }
            } catch (Throwable ignored) {}
        });
    }
}
