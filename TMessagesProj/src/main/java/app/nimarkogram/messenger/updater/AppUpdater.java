/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.updater;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.view.WindowManager;
import androidx.core.content.pm.PackageInfoCompat;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.telegram.ui.LaunchActivity;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;

import androidx.core.app.NotificationCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class AppUpdater {

    private static final String ENDPOINT = "https://update.ettacent.dev/api/app-version?id=nimarkogram";

    public static final DispatchQueue otaQueue = new DispatchQueue("nimarkoOtaQueue");

    public static String downloadURL = null;
    public static String version, changelog, size, uploadDate;
    public static int versionCode;
    public static long expectedSizeBytes = 0;
    public static String expectedSha256 = null;
    private static final long MAX_APK_BYTES = 512L * 1024L * 1024L;
    private static final Pattern SHA256_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{64}$");

    public static boolean isApkValid(File file) {
        String wantHash = wantedApkHash();
        if (Looper.myLooper() == Looper.getMainLooper()) return false;
        return validateApkFully(file, wantHash);
    }

    private static String wantedApkHash() {
        String wantHash = expectedSha256;
        if (wantHash == null || wantHash.isEmpty()) wantHash = UpdateConfig.getApkSha256();
        return wantHash == null ? "" : wantHash.toLowerCase(Locale.ROOT);
    }

    private static boolean validateApkFully(File file, String wantHash) {
        int expectedCode = versionCode > 0 ? versionCode : UpdateConfig.getLastUpdateVersionCode();
        return validateApkFully(file, wantHash, expectedSizeBytes, expectedCode);
    }

    private static boolean validateApkFully(File file, String wantHash, long expectedLength, int expectedCode) {
        if (expectedCode <= 0) return false;
        if (file == null || !file.exists() || file.length() <= 0) return false;
        if (file.length() > MAX_APK_BYTES) return false;
        if (expectedLength > 0 && file.length() != expectedLength) return false;
        String contentDigest = sha256OfFile(file);
        if (contentDigest == null) return false;
        if (wantHash != null && !wantHash.isEmpty()) {
            if (!SHA256_PATTERN.matcher(wantHash).matches()) return false;
            if (!contentDigest.equalsIgnoreCase(wantHash)) return false;
        }
        if (matchesValidatedDigest(file, wantHash, contentDigest, expectedLength, expectedCode)) return true;
        try {
            String signer = trustedSignerFingerprint(file, expectedCode);
            boolean trustedPackage = signer != null;
            if (trustedPackage) {
                validatedApk = new ValidatedApk(file, wantHash == null ? "" : wantHash.toLowerCase(Locale.ROOT),
                        contentDigest, signer, expectedLength, expectedCode);
            }
            return trustedPackage;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private static String trustedSignerFingerprint(File file, int expectedCode) throws Exception {
        Context context = ApplicationLoader.applicationContext;
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        PackageInfo installed = pm.getPackageInfo(context.getPackageName(), flags);
        if (archive == null || installed == null
                || PackageInfoCompat.getLongVersionCode(archive) != expectedCode
                || expectedCode <= PackageInfoCompat.getLongVersionCode(installed)
                || !context.getPackageName().equals(archive.packageName)) {
            return null;
        }
        Signature[] archiveSignatures = signaturesOf(archive);
        Signature[] installedSignatures = signaturesOf(installed);
        if (archiveSignatures.length == 0 || installedSignatures.length == 0) return null;
        for (Signature archiveSignature : archiveSignatures) {
            for (Signature installedSignature : installedSignatures) {
                if (archiveSignature.equals(installedSignature)) return signatureSha256(archiveSignature);
            }
        }
        return null;
    }

    private static String signatureSha256(Signature signature) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(signature.toByteArray());
        StringBuilder out = new StringBuilder(digest.length * 2);
        for (byte b : digest) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    private static Signature[] signaturesOf(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            Signature[] signatures = info.signingInfo.hasMultipleSigners()
                    ? info.signingInfo.getApkContentsSigners()
                    : info.signingInfo.getSigningCertificateHistory();
            return signatures == null ? new Signature[0] : signatures;
        }
        return info.signatures == null ? new Signature[0] : info.signatures;
    }

    private static final class ValidatedApk {
        final String path;
        final String expectedHash;
        final String contentDigest;
        final String signer;
        final long expectedLength;
        final long verifiedLength;
        final int expectedVersionCode;

        ValidatedApk(File file, String expectedHash, String contentDigest, String signer,
                     long expectedLength, int expectedCode) {
            this.path = file.getAbsolutePath();
            this.expectedHash = expectedHash;
            this.contentDigest = contentDigest;
            this.signer = signer;
            this.expectedLength = expectedLength;
            this.verifiedLength = file.length();
            this.expectedVersionCode = expectedCode;
        }
    }

    private static volatile ValidatedApk validatedApk;

    private static boolean isApkValidatedCached(File file, String wantHash) {
        if (file == null || !file.isFile() || file.length() <= 0 || file.length() > MAX_APK_BYTES
                || wantHash == null || Looper.myLooper() == Looper.getMainLooper()) return false;
        if (expectedSizeBytes > 0 && file.length() != expectedSizeBytes) return false;
        String norm = wantHash.toLowerCase(Locale.ROOT);
        if (!norm.isEmpty() && !SHA256_PATTERN.matcher(norm).matches()) return false;
        String digest = sha256OfFile(file);
        return digest != null && matchesValidatedDigest(file, norm, digest, expectedSizeBytes, versionCode);
    }

    private static boolean matchesValidatedDigest(File file, String wantHash, String contentDigest,
                                                  long expectedLength, int expectedCode) {
        ValidatedApk cached = validatedApk;
        String norm = wantHash == null ? "" : wantHash.toLowerCase(Locale.ROOT);
        return file != null && cached != null && cached.signer != null && contentDigest != null
                && cached.path.equals(file.getAbsolutePath())
                && cached.expectedLength == expectedLength
                && cached.expectedVersionCode == expectedCode
                && norm.equals(cached.expectedHash)
                && contentDigest.equalsIgnoreCase(cached.contentDigest);
    }

    public static String sha256OfFile(File file) {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 14];
            int read;
            while ((read = in.read(buf)) != -1) md.update(buf, 0, read);
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    public static String getCurrentVersionName() {
        return BuildVars.BUILD_VERSION_STRING;
    }
    private static volatile int installedVersionCode;

    public static int getCurrentVersionCode() {
        int cached = installedVersionCode;
        if (cached > 0) return cached;
        try {
            Context context = ApplicationLoader.applicationContext;
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            int installed = (int) PackageInfoCompat.getLongVersionCode(info);
            if (installed > 0) installedVersionCode = installed;
            return installed;
        } catch (Exception e) {
            FileLog.e(e);
            return 0;
        }
    }
    public static File otaPath, versionPath, apkFile;

    public static long id = 1L;
    private static final long updateCheckInterval = 3600000L;
    private static volatile boolean updateDownloaded = false;
    private static volatile boolean checkingForUpdates = false;
    private static CheckRequest activeCheck;

    public static boolean isUpdateDownloaded() {
        if (!updateDownloaded) return false;
        Update target = getOrRestoreLastUpdate();
        File file = apkFile;
        ValidatedApk cached = validatedApk;
        return target != null && file != null && cached != null
                && cached.expectedVersionCode == target.versionCode
                && cached.path.equals(file.getAbsolutePath())
                && cached.verifiedLength > 0 && file.isFile() && file.length() == cached.verifiedLength
                && (target.sizeBytes <= 0 || target.sizeBytes == cached.verifiedLength)
                && (target.sha256 == null || target.sha256.equalsIgnoreCase(cached.contentDigest));
    }

    public static Update getOrRestoreLastUpdate() {
        synchronized (downloadBindingLock) {
        if (lastUpdate != null) return lastUpdate.isNew() ? lastUpdate : null;
            String v = UpdateConfig.getLastUpdateVersion();
            String url = UpdateConfig.getLastUpdateUrl();
        if (v == null || v.isEmpty() || url == null || url.isEmpty()) return null;
        lastUpdate = new Update(
                v,
                    UpdateConfig.getLastUpdateVersionCode(),
                    UpdateConfig.getLastUpdateChangelog(),
                    UpdateConfig.getLastUpdateSize(),
                url,
                    UpdateConfig.getLastUpdateDate(),
                    UpdateConfig.getLastUpdateChangelogs(),
                    UpdateConfig.getLastUpdateSizeBytes(), UpdateConfig.getLastUpdateSha256());
        return lastUpdate.isNew() ? lastUpdate : null;
    }

    }
    private static volatile Runnable progressRunnable;

    public static boolean restoreDownloadedUpdate() {
        if (Looper.myLooper() == Looper.getMainLooper()) return false;
        final Update target;
        final int generation;
        synchronized (downloadBindingLock) {
            if (downloading || downloadPaused || hasPersistedDownloadLocked()) return false;
            target = getOrRestoreLastUpdate();
            if (target == null || !isSafeVersion(target.version)) return false;
            generation = downloadGeneration;
        }
        Context context = ApplicationLoader.applicationContext;
        if (context == null) return false;
        final File directory;
        final File candidate;
        boolean valid;
        try {
            File external = context.getExternalFilesDir(null);
            if (external == null) return false;
            directory = new File(external, "ota/" + target.version);
            candidate = transferFile(directory);
            valid = validateApkFully(candidate, target.sha256, target.sizeBytes, target.versionCode);
        } catch (RuntimeException error) {
            FileLog.e(error);
            return false;
        }
        synchronized (downloadBindingLock) {
            if (generation != downloadGeneration || downloading || downloadPaused || hasPersistedDownloadLocked()
                    || !target.sameRelease(lastUpdate)) return false;
            if (!valid) {
                updateDownloaded = false;
                return false;
            }
            applyUpdateMetadata(target);
            otaPath = directory.getParentFile();
            versionPath = directory;
            apkFile = candidate;
            updateDownloaded = true;
            dlRealProgress = dlShownProgress = 100;
        }
        return true;
    }
    public interface OnUpdateNotFound { void run(); }

    public static boolean checkDirs() {
        try {
            otaPath = new File(ApplicationLoader.applicationContext.getExternalFilesDir(null), "ota");
            if (version == null || version.isEmpty()) version = UpdateConfig.getUpdateVersionName();
            if (version == null || version.isEmpty()) { updateDownloaded = false; return false; }
            versionPath = new File(otaPath, version);
            if (!versionPath.exists() && !versionPath.mkdirs() && !versionPath.exists()) {
                updateDownloaded = false; return false;
            }
            apkFile = new File(versionPath, "update.apk");
            if (Looper.myLooper() == Looper.getMainLooper()) {
                updateDownloaded = isApkValidatedCached(apkFile, wantedApkHash());
                if (apkFile.exists() && !updateDownloaded) otaQueue.postRunnable(AppUpdater::checkDirs);
                return true;
            }
            boolean valid = isApkValid(apkFile);
            if (apkFile.exists() && !valid) {
                apkFile.delete();
            }
            updateDownloaded = valid;
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            updateDownloaded = false;
            return false;
        }
    }

    public static void checkUpdates(BaseFragment fragment, boolean manual) {
        checkUpdates(fragment, manual, null, null, null);
    }

    private static boolean launchChecked = false;

    private static final Pattern VERSION_PATTERN =
            Pattern.compile("^[A-Za-z0-9._-]+$");

    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    public interface OnCheckFailed { void run(); }

    public static void checkOnLaunch(BaseFragment fragment) {
        if (launchChecked || !UpdateConfig.getAutoOTA()) return;
        launchChecked = true;
        checkUpdates(fragment, false);
    }

    public static void checkUpdates(BaseFragment fragment, boolean manual, OnUpdateNotFound onUpdateNotFound, Runnable onUpdateFound) {
        checkUpdates(fragment, manual, onUpdateNotFound, onUpdateFound, null);
    }

    public static void checkUpdates(BaseFragment fragment, boolean manual, OnUpdateNotFound onUpdateNotFound, Runnable onUpdateFound, OnCheckFailed onCheckFailed) {
        checkUpdates(new CheckUi(fragment, null), manual, onUpdateNotFound, onUpdateFound, onCheckFailed);
    }

    static void checkFromSheet(BaseFragment fragment, UpdaterSheet sheet) {
        checkUpdates(new CheckUi(fragment, sheet), true, null, null, null);
    }

    private static final class CheckUi {
        private final WeakReference<BaseFragment> target;
        private final WeakReference<Activity> window;
        private final WeakReference<UpdaterSheet> source;

        CheckUi(BaseFragment fragment, UpdaterSheet sheet) {
            target = new WeakReference<>(fragment);
            window = new WeakReference<>(fragment == null ? null : fragment.getParentActivity());
            source = sheet == null ? null : new WeakReference<>(sheet);
        }

        private BaseFragment current() {
            BaseFragment fragment = target.get();
            Activity activity = window.get();
            return fragment != null && !fragment.isFinished && activity != null
                    && fragment.getParentActivity() == activity && !activity.isFinishing() && !activity.isDestroyed()
                    ? fragment : null;
        }

        private UpdaterSheet currentSheet() {
            UpdaterSheet sheet = source == null ? null : source.get();
            BaseFragment fragment = current();
            return sheet != null && fragment != null && sheet.isCheckOwner(fragment) ? sheet : null;
        }

        void found(Update update, Runnable callback) {
            if (current() == null) return;
            if (source != null) {
                UpdaterSheet sheet = currentSheet();
                if (sheet == null) return;
                sheet.dismissForReplacement();
            } else if (callback != null) {
                callback.run();
            } else {
                show(update);
                return;
            }
            AndroidUtilities.runOnUIThread(() -> show(update));
        }

        private void show(Update update) {
            BaseFragment fragment = current();
            if (fragment == null || fragment.isPaused()) return;
            if (fragment.getVisibleDialog() != null
                    && (source == null || fragment.getVisibleDialog() != source.get())) return;
            UpdaterSheet.showAlert(fragment, true, update);
        }

        void report(boolean failed) {
            UpdaterSheet sheet = currentSheet();
            if (sheet != null) sheet.reportCheck(failed);
        }
    }

    private static final class CheckRequest {
        CheckUi ui;
        OnUpdateNotFound notFound;
        Runnable found;
        OnCheckFailed failure;

        void retarget(CheckUi ui, OnUpdateNotFound notFound, Runnable found, OnCheckFailed failure) {
            this.ui = ui;
            this.notFound = notFound;
            this.found = found;
            this.failure = failure;
        }

        void finish(Update update, boolean failed) {
            AndroidUtilities.runOnUIThread(() -> {
                synchronized (downloadBindingLock) {
                    if (activeCheck != this) return;
                    activeCheck = null;
                }
                if (failed) {
                    if (failure != null) failure.run();
                    else ui.report(true);
                } else if (update != null) {
                    ui.found(update, found);
                } else if (notFound != null) {
                    notFound.run();
                } else {
                    ui.report(false);
                }
            });
        }
    }

    static void attachPendingCheck(BaseFragment fragment, UpdaterSheet sheet) {
        if (!sheet.isCheckOwner(fragment)) return;
        CheckUi ui = new CheckUi(fragment, sheet);
        synchronized (downloadBindingLock) {
            if (activeCheck != null && activeCheck.ui.source != null) {
                activeCheck.retarget(ui, null, null, null);
            }
        }
    }

    private static void checkUpdates(CheckUi ui, boolean manual, OnUpdateNotFound onUpdateNotFound,
                                     Runnable onUpdateFound, OnCheckFailed onCheckFailed) {
        long lastThrottle = UpdateConfig.getUpdateScheduleTimestamp();
        if (System.currentTimeMillis() - lastThrottle < updateCheckInterval && !manual) {
            return;
        }
        final CheckRequest check;
        boolean reopenActiveDownload = false;
        synchronized (downloadBindingLock) {
            boolean downloadOwned = downloading || downloadPaused || hasPersistedDownloadLocked();
            if (downloadOwned) {
                reopenActiveDownload = manual;
                check = null;
            } else if (activeCheck != null) {
                if (manual) activeCheck.retarget(ui, onUpdateNotFound, onUpdateFound, onCheckFailed);
                return;
            } else {
                check = new CheckRequest();
                check.retarget(ui, onUpdateNotFound, onUpdateFound, onCheckFailed);
                activeCheck = check;
                checkingForUpdates = true;
            }
        }
        if (reopenActiveDownload) {
            Update activeUpdate = getOrRestoreLastUpdate();
            if (activeUpdate != null) AndroidUtilities.runOnUIThread(() -> ui.found(activeUpdate, onUpdateFound));
            return;
        }
        if (check == null) return;
        if (!otaQueue.postRunnable(() -> {
            HttpURLConnection connection = null;
            Update available = null;
            boolean failed = true;
            try {
                UpdateConfig.setLastUpdateCheckTime(System.currentTimeMillis());
                connection = (HttpURLConnection) new URI(ENDPOINT).toURL().openConnection();
                connection.setRequestMethod("GET");
                connection.setRequestProperty("User-Agent", "NimarkoGram-OTA");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);

                if (connection.getResponseCode() != 200) {
                    return;
                }

                long responseLength = connection.getContentLengthLong();
                if (responseLength > MAX_RESPONSE_BYTES) throw new IOException("response body too large");
                ByteArrayOutputStream responseBytes = new ByteArrayOutputStream(
                        responseLength > 0 ? (int) responseLength : 4096);
                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[4096];
                    int total = 0;
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        total += read;
                        if (total > MAX_RESPONSE_BYTES) throw new IOException("response body too large");
                        responseBytes.write(buffer, 0, read);
                    }
                }

                JSONObject obj = new JSONObject(responseBytes.toString(StandardCharsets.UTF_8.name()));
                final String candidateVersion = obj.optString("version", "");
                if (!isSafeVersion(candidateVersion)) {
                    throw new IOException("invalid update version");
                }
                final int candidateVersionCode = obj.optInt("versionCode", 0);
                final String candidateUrl = obj.optString("url", "");
                if (!isHttps(candidateUrl) || candidateVersionCode <= 0) {
                    throw new IOException("invalid update URL or version code");
                }
                if (getCurrentVersionCode() <= 0) throw new IOException("Installed version unavailable");
                final String candidateChangelog = obj.optString("changelog", "");
                long sizeBytes = obj.optLong("size", 0);
                if (sizeBytes < 0 || sizeBytes > MAX_APK_BYTES) {
                    throw new IOException("invalid APK size: " + sizeBytes);
                }
                String candidateHash = obj.optString("sha256", null);
                if (candidateHash != null && candidateHash.isEmpty()) candidateHash = null;
                if (candidateHash != null && !SHA256_PATTERN.matcher(candidateHash).matches()) {
                    throw new IOException("invalid sha256");
                }
                if (candidateHash != null) candidateHash = candidateHash.toLowerCase(Locale.ROOT);
                if (sizeBytes <= 0 && candidateHash == null) {
                    throw new IOException("update has neither size nor sha256");
                }
                final String candidateSize = sizeBytes > 0 ? AndroidUtilities.formatFileSize(sizeBytes) : "";
                long dateMs = obj.optLong("date", 0);
                final String candidateDate = dateMs > 0 ? LocaleController.formatDateTime(dateMs / 1000, true) : "";

                JSONObject translations = obj.optJSONObject("changelogs");
                Update update = new Update(candidateVersion, candidateVersionCode, candidateChangelog, candidateSize,
                        candidateUrl, candidateDate, translations == null ? "" : translations.toString(), sizeBytes, candidateHash);
                synchronized (downloadBindingLock) {
                    applyUpdateMetadata(update);
                lastUpdate = update;
                }
                UpdateConfig.setLastUpdate(update.version, update.versionCode, update.downloadURL, update.changelog,
                        update.size, update.uploadDate, update.getChangelogsJson(), update.sizeBytes, update.sha256);
                boolean newer = update.isNew();
                UpdateConfig.setUpdateAvailable(newer);
                if (newer) {
                    checkDirs();
                    available = update;
                    UpdateConfig.setUpdateIsDownloading(false);
                    if (version != null && !version.isEmpty()) UpdateConfig.setUpdateVersionName(version);
                    UpdateConfig.setUpdateSize(size);
                } else {
                    cleanOtaDir();
                }
                failed = false;
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                try {
                    if (connection != null) connection.disconnect();
                } catch (Exception e) {
                    FileLog.e(e);
                } finally {
                    synchronized (downloadBindingLock) {
                        if (activeCheck == check) checkingForUpdates = false;
                    }
                    check.finish(available, failed);
                }
            }
        }, 200)) {
            synchronized (downloadBindingLock) {
                checkingForUpdates = false;
            }
            check.finish(null, true);
        }
    }

    private static volatile boolean downloadCanceled = false;
    public static volatile Update lastUpdate;
    private static volatile boolean downloading = false;
    private static volatile boolean downloadPaused = false;
    private static volatile int dlRealProgress = 0;
    private static int dlShownProgress = 0;
    private static volatile HttpURLConnection activeConnection;
    private static volatile int downloadGeneration = 0;
    private static volatile int activeDownloadGeneration = -1;
    public interface DownloadUiOwner {
        void onDownloadComplete();
        void onDownloadError();
    }

    public static final class DownloadUiState {
        public final boolean downloading;
        public final boolean paused;
        public final boolean finished;
        public final int progress;

        private DownloadUiState(boolean downloading, boolean paused, boolean finished, int progress) {
            this.downloading = downloading;
            this.paused = paused;
            this.finished = finished;
            this.progress = progress;
        }
    }

    private static final class DownloadUiBinding {
        final long ownerToken;
        final int generation;
        final WeakReference<ButtonWithCounterView> button;
        final WeakReference<DownloadUiOwner> owner;

        DownloadUiBinding(long ownerToken, int generation, ButtonWithCounterView button,
                          DownloadUiOwner owner) {
            this.ownerToken = ownerToken;
            this.generation = generation;
            this.button = new WeakReference<>(button);
            this.owner = new WeakReference<>(owner);
        }
    }

    private static final Object downloadBindingLock = new Object();
    private static long nextBindingToken;
    private static DownloadUiBinding activeBinding;

    private static boolean hasPersistedDownloadLocked() {
        if (!UpdateConfig.getUpdateIsDownloading() || getCurrentVersionCode() <= 0) return false;
        Update target = getOrRestoreLastUpdate();
        if (target != null && isSafeVersion(target.version) && isHttps(target.downloadURL)
                && target.sizeBytes >= 0 && target.sizeBytes <= MAX_APK_BYTES
                && (target.sizeBytes > 0 || target.sha256 != null)
                && (target.sha256 == null || SHA256_PATTERN.matcher(target.sha256).matches())
                && target.versionCode == UpdateConfig.getPausedDownloadVersionCode(target.versionCode)
                && target.version.equals(UpdateConfig.getPausedDownloadVersion())
                && target.downloadURL.equals(UpdateConfig.getPausedDownloadLink())
                && target.sizeBytes == UpdateConfig.getPausedDownloadSize()
                && (target.sha256 == null ? "" : target.sha256)
                        .equalsIgnoreCase(UpdateConfig.getPausedDownloadSha256())) {
            return true;
        }
        discardTransferLocked();
        return false;
    }

    private static void discardTransferLocked() {
        downloadPaused = false;
        dlRealProgress = dlShownProgress = 0;
        UpdateConfig.clearPausedDownload();
        cancelUpdateNotification();
    }

    public static long bindDownloadUi(ButtonWithCounterView button, DownloadUiOwner owner) {
        if (button == null || owner == null) return 0L;
        final long token;
        final int generation;
        synchronized (downloadBindingLock) {
            token = ++nextBindingToken;
            generation = downloadGeneration;
            activeBinding = new DownloadUiBinding(token, generation, button, owner);
        }
        if (downloading) {
            startProgressSmoother(generation);
        }
        return token;
    }

    public static void unbindDownloadUi(long ownerToken) {
        synchronized (downloadBindingLock) {
            if (activeBinding != null && activeBinding.ownerToken == ownerToken) {
                activeBinding = null;
                stopProgressSmoother();
            }
        }
    }

    public static DownloadUiState getDownloadUiState() {
        synchronized (downloadBindingLock) {
            boolean paused = downloadPaused || !downloading && hasPersistedDownloadLocked();
            int progress = Math.max(dlShownProgress, dlRealProgress);
            if (progress <= 0) {
                progress = Math.max(0, Math.round(UpdateConfig.getUpdateDownloadingProgress()));
            }
            return new DownloadUiState(downloading, paused, isUpdateDownloaded(),
                    Math.max(0, Math.min(100, progress)));
        }
    }

    public static void downloadApk(Context context, String link, String title, long ownerToken) {
        Update update = getOrRestoreLastUpdate();
        if (update != null && java.util.Objects.equals(link, update.downloadURL)) {
            downloadApk(context, update, ownerToken);
        }
    }

    private static boolean isSafeVersion(String value) {
        return value != null && VERSION_PATTERN.matcher(value).matches()
                && !value.equals(".") && !value.equals("..");
    }

    private static void applyUpdateMetadata(Update update) {
        version = update.version;
        versionCode = update.versionCode;
        downloadURL = update.downloadURL;
        changelog = update.changelog;
        size = update.size;
        uploadDate = update.uploadDate;
        expectedSizeBytes = update.sizeBytes;
        expectedSha256 = update.sha256;
    }

    public static boolean downloadApk(Context context, Update update, long ownerToken) {
        if (context == null || update == null || !update.isNew()
                || !isSafeVersion(update.version) || !isHttps(update.downloadURL)
                || update.sizeBytes < 0 || update.sizeBytes > MAX_APK_BYTES
                || update.sizeBytes == 0 && update.sha256 == null
                || update.sha256 != null && !SHA256_PATTERN.matcher(update.sha256).matches()) return false;
        Context appContext = context.getApplicationContext();
        final int generation;
        synchronized (downloadBindingLock) {
            if (activeBinding == null || activeBinding.ownerToken != ownerToken
                    || checkingForUpdates || downloading || downloadPaused || hasPersistedDownloadLocked()
                    || !update.sameRelease(lastUpdate)) {
                return false;
            }
            downloading = true;
            generation = ++downloadGeneration;
            activeDownloadGeneration = generation;
            ButtonWithCounterView button = activeBinding.button.get();
            DownloadUiOwner owner = activeBinding.owner.get();
            activeBinding = button != null && owner != null
                    ? new DownloadUiBinding(ownerToken, generation, button, owner) : null;
            if (activeBinding == null) {
                downloading = false;
                activeDownloadGeneration = -1;
                return false;
            }
            applyUpdateMetadata(update);
            if (apkFile != null && apkFile.exists()) apkFile.delete();
            updateDownloaded = false;
            downloadCanceled = false;
            downloadPaused = false;
            dlRealProgress = 0;
            dlShownProgress = 0;
            UpdateConfig.beginDownload(update);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateLoading);
        }
        AndroidUtilities.runOnUIThread(() -> {
            updateBoundButton(generation, 0, false);
            startProgressSmoother(generation);
        });
        return nmDownloadLoop(appContext, update, generation, false);
    }

    private static File transferFile(File dir) {
        return new File(dir, "update.apk");
    }

    private static FileOutputStream openTransferOutput(File file, boolean append) throws IOException {
        return new FileOutputStream(file, append);
    }

    private static FileOutputStream openCurrentOutput(File file, boolean append, int generation)
            throws IOException {
        synchronized (downloadBindingLock) {
            if (generation != downloadGeneration || downloadCanceled || downloadPaused) return null;
            return openTransferOutput(file, append);
        }
    }

    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)",
            Pattern.CASE_INSENSITIVE);

    private static long rangeTotal(HttpURLConnection connection, long offset, long expected, long length)
            throws IOException {
        String range = connection.getHeaderField("Content-Range");
        java.util.regex.Matcher m = CONTENT_RANGE.matcher(range == null ? "" : range.trim());
        if (offset <= 0 || !m.matches() || Long.parseLong(m.group(1)) != offset) {
            throw new IOException("Unexpected OTA range");
        }
        long end = Long.parseLong(m.group(2));
        long total = Long.parseLong(m.group(3));
        if (total > MAX_APK_BYTES || end < offset || end >= total
                || expected > 0 && total != expected || length >= 0 && end - offset + 1 != length) {
            throw new IOException("Invalid OTA range length");
        }
        return total;
    }

    private static void reportTransferFailure(int generation) {
        AndroidUtilities.runOnUIThread(() -> {
            if (generation != downloadGeneration || downloading || updateDownloaded) return;
            stopProgressSmoother();
            updateBoundButtonError(generation);
            dispatchDownloadError(generation);
        });
    }

    private static boolean nmDownloadLoop(Context context, Update target, int myGeneration, boolean resume) {
        final String link = target.downloadURL;
        final String version = target.version;
        final long expectedSizeBytes = target.sizeBytes;
        final String expectedSha256 = target.sha256;
        boolean queued = otaQueue.postRunnable(() -> {
            HttpURLConnection connection = null;
            File outFile = null;
            boolean failed = false;
            boolean interrupted = false;
            boolean readingResponse = false;
            boolean wroteFile = false;
            long expectedTotal = expectedSizeBytes;
            try {
                if (myGeneration != downloadGeneration) return;
                File external = context.getExternalFilesDir(null);
                if (external == null) throw new IOException("OTA storage unavailable");
                File baseDir = new File(external, "ota/" + version);
                if (!baseDir.isDirectory() && !baseDir.mkdirs() && !baseDir.isDirectory()) {
                    throw new IOException("Cannot create OTA directory");
                }
                outFile = transferFile(baseDir);
                lastNotifProgress = -1;
                long offset = resume && outFile.isFile() ? outFile.length() : 0;
                boolean completeFile = offset > 0 && offset <= MAX_APK_BYTES
                        && (expectedSizeBytes > 0 ? offset == expectedSizeBytes : expectedSha256 != null)
                        && validateApkFully(outFile, expectedSha256, expectedSizeBytes, target.versionCode);
                if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused) return;
                long downloaded = offset;
                if (completeFile) {
                    expectedTotal = offset;
                } else {
                    if (offset >= MAX_APK_BYTES || expectedSizeBytes > 0 && offset >= expectedSizeBytes) {
                        offset = 0;
                    }
                    readingResponse = true;
                    connection = openApkConnection(link, offset);
                    synchronized (downloadBindingLock) {
                        if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused) return;
                        activeConnection = connection;
                    }
                    int status = connection.getResponseCode();
                    if (status < 0) throw new java.io.EOFException("Missing OTA response");
                    readingResponse = false;
                    boolean append = status == 206;
                    long length = connection.getContentLengthLong();
                    if (append) {
                        expectedTotal = rangeTotal(connection, offset, expectedSizeBytes, length);
                    } else {
                        offset = 0;
                        expectedTotal = expectedSizeBytes > 0 ? expectedSizeBytes : length;
                    }
                    if (expectedTotal > MAX_APK_BYTES || length > MAX_APK_BYTES) {
                        throw new IOException("Invalid OTA length");
                    }
                    downloaded = offset;
                    byte[] buf = new byte[1 << 14];
                    readingResponse = true;
                    InputStream response = connection.getInputStream();
                    readingResponse = false;
                    try (InputStream in = response;
                         FileOutputStream out = openCurrentOutput(outFile, append, myGeneration)) {
                        if (out == null) return;
                        wroteFile = true;
                        synchronized (downloadBindingLock) {
                            if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused) return;
                            dlRealProgress = dlShownProgress = expectedTotal > 0 ? (int) (offset * 100L / expectedTotal) : 0;
                            UpdateConfig.recordDownloadProgress(offset, dlRealProgress);
                            showProgressNotification(context, dlRealProgress);
                        }
                        IOException readFailure = null;
                        while (myGeneration == downloadGeneration && !downloadCanceled && !downloadPaused) {
                            int read;
                            try {
                                read = in.read(buf);
                            } catch (IOException e) {
                                readFailure = e;
                                break;
                            }
                            if (read == -1 || myGeneration != downloadGeneration || downloadCanceled || downloadPaused) break;
                            downloaded += read;
                            if ((expectedTotal > 0 && downloaded > expectedTotal) || downloaded > MAX_APK_BYTES) {
                                throw new IOException("download exceeded expected length");
                            }
                            out.write(buf, 0, read);
                            int progress = expectedTotal > 0 ? (int) (downloaded * 100L / expectedTotal) : 0;
                            if (progress != dlRealProgress) {
                                synchronized (downloadBindingLock) {
                                    if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused) break;
                                    dlRealProgress = progress;
                                    UpdateConfig.recordDownloadProgress(downloaded, progress);
                                    if (progress != lastNotifProgress && (progress % 5 == 0 || progress >= 99)) {
                                        lastNotifProgress = progress;
                                        showProgressNotification(context, progress);
                                    }
                                }
                            }
                        }
                        out.flush();
                        out.getFD().sync();
                        if (readFailure != null) {
                            interrupted = true;
                            throw readFailure;
                        }
                    }
                }
                if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused) return;
                if (expectedTotal > 0 && downloaded != expectedTotal) {
                    interrupted = true;
                    throw new IOException("incomplete download " + downloaded + "/" + expectedTotal);
                }

                boolean hashVerified = false;
                if (expectedSha256 != null && !expectedSha256.isEmpty()) {
                    String got = sha256OfFile(outFile);
                    if (got == null || !got.equalsIgnoreCase(expectedSha256)) {
                        outFile.delete();
                        throw new IOException("sha256 mismatch: expected="
                                + expectedSha256 + " got=" + got);
                    }
                    hashVerified = true;
                }

                boolean sizeVerified = (expectedSizeBytes > 0 && outFile.length() == expectedSizeBytes)
                        || (expectedTotal > 0 && downloaded == expectedTotal);
                if (!hashVerified && !sizeVerified) {
                    outFile.delete();
                    throw new IOException("unverifiable download: no sha256 and size unknown/mismatch");
                }

                if (myGeneration != downloadGeneration) {
                    return;
                }

                String warmHash = expectedSha256;
                if (!completeFile && !validateApkFully(outFile, warmHash, expectedSizeBytes, target.versionCode)) {
                    outFile.delete();
                    throw new IOException("APK package/version/signature validation failed");
                }

                synchronized (downloadBindingLock) {
                    if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused) {
                        return;
                    }
                    UpdateConfig.setApkSha256(expectedSha256);
                    dlRealProgress = 100;
                    apkFile = outFile;
                    versionPath = baseDir;
                    updateDownloaded = true;
                    downloading = false;
                    activeDownloadGeneration = -1;
                    UpdateConfig.setUpdateIsDownloading(false);
                    UpdateConfig.clearPausedDownload();
                }
                showReadyNotification(context, outFile);
                AndroidUtilities.runOnUIThread(() -> {
                    if (myGeneration != downloadGeneration || !updateDownloaded) return;
                    stopProgressSmoother();
                    updateBoundButton(myGeneration, 100, false);
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateAvailable);
                    dispatchDownloadComplete(myGeneration);
                });
            } catch (Exception e) {
                FileLog.e(e);
                synchronized (downloadBindingLock) {
                    if (myGeneration != downloadGeneration || downloadCanceled || downloadPaused || updateDownloaded) return;
                    long bytes = outFile != null && outFile.isFile() ? outFile.length() : 0;
                    boolean networkFailure = interrupted || (readingResponse && e instanceof IOException
                            && !(e instanceof java.net.ProtocolException)
                            && !(e instanceof javax.net.ssl.SSLHandshakeException)
                            && !(e instanceof javax.net.ssl.SSLPeerUnverifiedException));
                    if (networkFailure && (resume || wroteFile) && bytes > 0 && bytes < MAX_APK_BYTES
                            && (expectedTotal <= 0 || bytes < expectedTotal)) {
                        downloadPaused = true;
                    } else {
                        if (wroteFile && outFile != null) outFile.delete();
                        discardTransferLocked();
                    }
                }
                failed = true;
            } finally {
                synchronized (downloadBindingLock) {
                    if (myGeneration == downloadGeneration && downloadPaused && !downloadCanceled) {
                        long bytes = outFile != null && outFile.isFile() ? outFile.length() : 0;
                        dlRealProgress = dlShownProgress = expectedTotal > 0
                                ? (int) Math.min(100L, bytes * 100L / expectedTotal) : 0;
                        UpdateConfig.recordDownloadProgress(bytes, dlRealProgress);
                        showPausedNotification(context, dlRealProgress);
                    }
                    if (activeDownloadGeneration == myGeneration) {
                        downloading = false;
                        activeDownloadGeneration = -1;
                    }
                    if (activeConnection == connection) activeConnection = null;
                }
                if (failed) reportTransferFailure(myGeneration);
                if (connection != null) connection.disconnect();
            }
        }, 50);
        if (!queued) {
            synchronized (downloadBindingLock) {
                if (activeDownloadGeneration == myGeneration) {
                    downloading = false;
                    activeDownloadGeneration = -1;
                    if (myGeneration == downloadGeneration) {
                        if (resume) downloadPaused = true;
                        else discardTransferLocked();
                    }
                }
            }
            reportTransferFailure(myGeneration);
        }
        return queued;
    }

    private static HttpURLConnection openApkConnection(String link) throws Exception {
        return openApkConnection(link, 0);
    }

    private static boolean isHttps(String url) {
        if (url == null || url.isEmpty()) return false;
        try {
            String scheme = new URI(url).getScheme();
            return scheme != null && scheme.equalsIgnoreCase("https");
        } catch (Exception e) {
            return false;
        }
    }

    private static HttpURLConnection openApkConnection(String link, long rangeStart) throws Exception {
        String current = link;
        if (!isHttps(current)) throw new java.net.ProtocolException("Invalid OTA URL");
        for (int i = 0; i < 5; i++) {
            HttpURLConnection c = (HttpURLConnection) new URI(current).toURL().openConnection();
            c.setRequestProperty("User-Agent", "NimarkoGram-OTA");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (rangeStart > 0) c.setRequestProperty("Range", "bytes=" + rangeStart + "-");
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            boolean opened = false;
            try {
                c.connect();
                int code = c.getResponseCode();
                if (code < 0) throw new java.io.EOFException("Missing OTA response");
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    if (loc == null) throw new java.net.ProtocolException("Redirect without Location");
                    current = new URI(current).resolve(loc).toString();
                    if (!isHttps(current)) throw new java.net.ProtocolException("Invalid OTA redirect");
                    continue;
                }
                if (code != 200 && code != 206) throw new java.net.ProtocolException("HTTP " + code);
                opened = true;
                return c;
            } finally {
                if (!opened) c.disconnect();
            }
        }
        throw new java.net.ProtocolException("Too many redirects");
    }

    private static boolean canShowProgress(int generation) {
        return generation == downloadGeneration && downloading && !downloadPaused && !downloadCanceled
                && boundButton(generation) != null && boundOwner(generation) != null;
    }

    private static void startProgressSmoother(int generation) {
        if (!canShowProgress(generation)) return;
        stopProgressSmoother();
        if (!canShowProgress(generation)) return;
        Runnable next = new Runnable() {
            @Override
            public void run() {
                if (progressRunnable != this) return;
                if (!canShowProgress(generation)) {
                    if (progressRunnable == this) progressRunnable = null;
                    return;
                }
                if (dlShownProgress < dlRealProgress) {
                    dlShownProgress += Math.max(1, (dlRealProgress - dlShownProgress) / 6);
                    if (dlShownProgress > dlRealProgress) dlShownProgress = dlRealProgress;
                    updateBoundButton(generation, dlShownProgress, false);
                }
                if (progressRunnable == this) AndroidUtilities.runOnUIThread(this, 16);
            }
        };
        progressRunnable = next;
        AndroidUtilities.runOnUIThread(next, 16);
    }

    private static void stopProgressSmoother() {
        Runnable previous = progressRunnable;
        progressRunnable = null;
        if (previous != null) AndroidUtilities.cancelRunOnUIThread(previous);
    }

    private static ButtonWithCounterView boundButton(int generation) {
        synchronized (downloadBindingLock) {
            if (activeBinding == null || activeBinding.generation != generation) return null;
            return activeBinding.button.get();
        }
    }

    private static DownloadUiOwner boundOwner(int generation) {
        synchronized (downloadBindingLock) {
            if (activeBinding == null || activeBinding.generation != generation) return null;
            return activeBinding.owner.get();
        }
    }

    private static void updateBoundButton(int generation, int progress, boolean animated) {
        ButtonWithCounterView button = boundButton(generation);
        if (button != null) {
            button.setText(LocaleController.formatString(R.string.AppUpdateDownloading, progress), animated);
        }
    }

    private static void updateBoundButtonError(int generation) {
        ButtonWithCounterView button = boundButton(generation);
        if (button != null) {
            button.setText(LocaleController.getString(R.string.UP_DownloadFailed), true);
        }
    }

    private static void dispatchDownloadComplete(int generation) {
        DownloadUiOwner owner = boundOwner(generation);
        if (owner != null) owner.onDownloadComplete();
    }

    private static void dispatchDownloadError(int generation) {
        DownloadUiOwner owner = boundOwner(generation);
        if (owner != null) owner.onDownloadError();
    }


    private static final int UPDATE_NOTIF_ID = 0x4E47;
    private static final String UPDATE_CHANNEL = "nimarko_updates";
    private static int lastNotifProgress = -1;

    private static void ensureUpdateChannel(NotificationManager nm) {
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(UPDATE_CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(UPDATE_CHANNEL,
                    LocaleController.getString(R.string.NM_UpdateReady), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private static void showProgressNotification(Context context, int progress) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            ensureUpdateChannel(nm);
            NotificationCompat.Builder b = new NotificationCompat.Builder(context, UPDATE_CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(LocaleController.getString(R.string.NM_UpdateDownloading))
                    .setProgress(100, Math.max(0, progress), progress <= 0)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setContentIntent(openUpdateScreenIntent(context))
                    .addAction(0, LocaleController.getString(R.string.NM_UpdatePause), pauseResumeIntent(context, true))
                    .addAction(0, LocaleController.getString(R.string.Cancel), cancelDownloadIntent(context));
            if (nm != null) nm.notify(UPDATE_NOTIF_ID, b.build());
        } catch (Throwable ignore) {}
    }

    private static void showPausedNotification(Context context, int progress) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            ensureUpdateChannel(nm);
            NotificationCompat.Builder b = new NotificationCompat.Builder(context, UPDATE_CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(LocaleController.getString(R.string.NM_UpdatePaused))
                    .setProgress(100, Math.max(0, progress), false)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setContentIntent(openUpdateScreenIntent(context))
                    .addAction(0, LocaleController.getString(R.string.NM_UpdateResume), pauseResumeIntent(context, false))
                    .addAction(0, LocaleController.getString(R.string.Cancel), cancelDownloadIntent(context));
            if (nm != null) nm.notify(UPDATE_NOTIF_ID, b.build());
        } catch (Throwable ignore) {}
    }

    private static PendingIntent pauseResumeIntent(Context context, boolean pause) {
        Intent i = new Intent(context, UpdaterReceiver.class);
        i.setAction(pause ? UpdaterReceiver.ACTION_PAUSE : UpdaterReceiver.ACTION_RESUME);
        return PendingIntent.getBroadcast(context, pause ? 4 : 5, i, nmPiFlags());
    }

    private static int nmPiFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    private static PendingIntent openUpdateScreenIntent(Context context) {
        Intent open = new Intent(context, LaunchActivity.class);
        open.setAction("app.nimarkogram.messenger.OPEN_UPDATE");
        open.putExtra("nm_open_update", true);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, 2, open, nmPiFlags());
    }

    private static PendingIntent cancelDownloadIntent(Context context) {
        Intent cancel = new Intent(context, UpdaterReceiver.class);
        cancel.setAction(UpdaterReceiver.ACTION_CANCEL);
        return PendingIntent.getBroadcast(context, 3, cancel, nmPiFlags());
    }

    private static void showReadyNotification(Context context, File apk) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            ensureUpdateChannel(nm);
            NotificationCompat.Builder b = new NotificationCompat.Builder(context, UPDATE_CHANNEL)
                    .setSmallIcon(R.drawable.notification)
                    .setContentTitle(LocaleController.getString(R.string.NM_UpdateReady))
                    .setContentText(LocaleController.formatString(R.string.NM_UpdateReadyText, version == null ? "" : version))
                    .setAutoCancel(true)
                    .setContentIntent(openUpdateScreenIntent(context))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT);
            if (nm != null) nm.notify(UPDATE_NOTIF_ID, b.build());
        } catch (Throwable ignore) {}
    }

    private static void cancelUpdateNotification() {
        try {
            NotificationManager nm = (NotificationManager) ApplicationLoader.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(UPDATE_NOTIF_ID);
        } catch (Throwable ignore) {}
    }

    public static void installApk(Context context, String path) {
        if (context == null || path == null) return;
        File file = new File(path);
        if (!file.exists()) return;
        Context applicationContext = context.getApplicationContext();
        if (applicationContext == null) {
            applicationContext = ApplicationLoader.applicationContext;
        }
        final Context appContext = applicationContext;
        final WeakReference<Activity> activityRef =
                new WeakReference<>(AndroidUtilities.findActivity(context));
        String wantHash = wantedApkHash();
        if (!isApkValidatedCached(file, wantHash)) {
            otaQueue.postRunnable(() -> {
                boolean valid = validateApkFully(file, wantHash);
                AndroidUtilities.runOnUIThread(() -> {
                    if (valid) launchInstaller(appContext, activityRef, file);
                    else rejectInvalidApk(file);
                });
            });
            return;
        }
        launchInstaller(appContext, activityRef, file);
    }

    private static void rejectInvalidApk(File file) {
        if (file != null) file.delete();
        updateDownloaded = false;
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateAvailable);
    }

    private static boolean canShowInstallerDialog(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && activity.isDestroyed()) {
            return false;
        }
        return activity.getWindow() != null
                && activity.getWindow().getDecorView() != null
                && activity.getWindow().getDecorView().isAttachedToWindow()
                && activity.getWindow().getDecorView().getWindowToken() != null;
    }

    private static Activity resolveInstallerActivity(WeakReference<Activity> activityRef) {
        Activity activity = activityRef == null ? null : activityRef.get();
        if (canShowInstallerDialog(activity)) {
            return activity;
        }
        activity = AndroidUtilities.getActivity();
        return canShowInstallerDialog(activity) ? activity : null;
    }

    private static void launchInstaller(Context context, WeakReference<Activity> activityRef, File file) {
        if (context == null || file == null || !file.exists()) return;
        Intent install = new Intent(Intent.ACTION_VIEW);
        Uri fileUri;
        if (Build.VERSION.SDK_INT >= 24) {
            fileUri = FileProvider.getUriForFile(context, context.getPackageName() + ".provider", file);
        } else {
            fileUri = Uri.fromFile(file);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ApplicationLoader.applicationContext.getPackageManager().canRequestPackageInstalls()) {
            Activity activity = resolveInstallerActivity(activityRef);
            if (activity == null) {
                showReadyNotification(context, file);
                return;
            }
            try {
                AlertsCreator.createApkRestrictedDialog(activity, null).show();
            } catch (WindowManager.BadTokenException e) {
                FileLog.e(e);
                showReadyNotification(context, file);
            }
            return;
        }
        if (fileUri != null) {
            install.setDataAndType(fileUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (install.resolveActivity(context.getPackageManager()) != null) {
                context.startActivity(install);
                cancelUpdateNotification();
            }
        }
    }

    public static String getOtaDirSize() {
        File external = ApplicationLoader.applicationContext.getExternalFilesDir(null);
        if (external == null) return "0 B";
        File directory = new File(external, "ota");
        if (!directory.isDirectory()) return "0 B";
        return AndroidUtilities.formatFileSize(Utilities.getDirSize(directory.getAbsolutePath(), 5, true), true, false);
    }

    public static void cleanOtaDir() {
        synchronized (downloadBindingLock) {
            if (downloading || downloadPaused || hasPersistedDownloadLocked()) return;
            File external = ApplicationLoader.applicationContext.getExternalFilesDir(null);
            if (external != null) cleanFolder(new File(external, "ota"));
            updateDownloaded = false;
            validatedApk = null;
            apkFile = null;
            dlRealProgress = dlShownProgress = 0;
            UpdateConfig.setUpdateIsDownloading(false);
            UpdateConfig.setUpdateDownloadingProgress(0f);
            UpdateConfig.setApkSha256("");
            UpdateConfig.clearPausedDownload();
            cancelUpdateNotification();
        }
    }

    public static void cleanFolder(File folder) {
        if (folder == null) return;
        if (folder.isDirectory()) {
            File[] files = folder.listFiles();
            if (files != null) for (File f : files) cleanFolder(f);
        }
        try { folder.delete(); } catch (Exception e) { FileLog.e(e); }
    }

    public static void cancelDownload(Context context, long downloadId) {
        final int canceledGeneration;
        final HttpURLConnection c;
        synchronized (downloadBindingLock) {
            if (!downloading && !downloadPaused && !hasPersistedDownloadLocked()) return;
            canceledGeneration = downloadGeneration;
            downloadCanceled = true;
            downloadPaused = false;
            dlRealProgress = dlShownProgress = 0;
            downloadGeneration++;
            c = activeConnection;
            cancelUpdateNotification();
            UpdateConfig.setUpdateIsDownloading(false);
            UpdateConfig.setUpdateDownloadingProgress(0f);
            UpdateConfig.clearPausedDownload();
        }
        if (c != null) {
            try { c.disconnect(); } catch (Throwable ignore) {}
        }
        stopProgressSmoother();
        AndroidUtilities.runOnUIThread(() -> {
            updateBoundButtonError(canceledGeneration);
            dispatchDownloadError(canceledGeneration);
        });
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateAvailable);
    }

    public static void pauseDownload() {
        final HttpURLConnection c;
        synchronized (downloadBindingLock) {
            if (!downloading || downloadPaused) return;
            downloadPaused = true;
            c = activeConnection;
        }
        if (c != null) {
            try { c.disconnect(); } catch (Throwable ignore) {}
        }
        stopProgressSmoother();
    }

    public static void resumeDownload(Context context) {
        if (context == null) return;
        final int resumedGeneration;
        final Update resumedUpdate;
        synchronized (downloadBindingLock) {
            if (checkingForUpdates || downloading && !downloadPaused || !hasPersistedDownloadLocked()) return;
            resumedUpdate = lastUpdate;
            applyUpdateMetadata(resumedUpdate);
            downloadPaused = false;
            downloading = true;
            resumedGeneration = ++downloadGeneration;
            activeDownloadGeneration = resumedGeneration;
            downloadCanceled = false;
            if (activeBinding != null) {
                ButtonWithCounterView button = activeBinding.button.get();
                DownloadUiOwner owner = activeBinding.owner.get();
                activeBinding = button != null && owner != null
                        ? new DownloadUiBinding(activeBinding.ownerToken, resumedGeneration, button, owner)
                        : null;
            }
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateLoading);
        }
        AndroidUtilities.runOnUIThread(() -> startProgressSmoother(resumedGeneration));
        nmDownloadLoop(context.getApplicationContext(), resumedUpdate, resumedGeneration, true);
    }

    public static class Update {
        public final String version, size, downloadURL, uploadDate, changelog;
        public final int versionCode;
        public final long sizeBytes;
        public final String sha256;
        private final LocalizedChangelog localizedChangelog;

        public Update(String version, int versionCode, String changelog, String size, String downloadURL, String uploadDate) {
            this(version, versionCode, changelog, size, downloadURL, uploadDate, "");
        }
        public Update(String version, int versionCode, String changelog, String size, String downloadURL, String uploadDate, String changelogsJson) {
            this(version, versionCode, changelog, size, downloadURL, uploadDate, changelogsJson, 0, null);
        }

        public Update(String version, int versionCode, String changelog, String size, String downloadURL,
                      String uploadDate, String changelogsJson, long sizeBytes, String sha256) {
            this.version = version;
            this.versionCode = versionCode;
            this.changelog = changelog;
            this.size = size;
            this.downloadURL = downloadURL;
            this.uploadDate = uploadDate;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256 == null || sha256.isEmpty() ? null : sha256.toLowerCase(Locale.ROOT);
            Map<String, String> translations = new LinkedHashMap<>();
            try {
                if (changelogsJson != null && !changelogsJson.isEmpty()) {
                    JSONObject json = new JSONObject(changelogsJson);
                    Iterator<String> keys = json.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        Object value = json.opt(key);
                        if (value instanceof String) translations.put(key, (String) value);
                    }
                }
            } catch (org.json.JSONException ignored) {
            }
            localizedChangelog = new LocalizedChangelog(changelog, translations);
        }
        public String getChangelogsJson() {
            return new JSONObject(localizedChangelog.getTranslations()).toString();
        }

        public boolean sameRelease(Update other) {
            return other != null && versionCode == other.versionCode && sizeBytes == other.sizeBytes
                    && java.util.Objects.equals(version, other.version)
                    && java.util.Objects.equals(downloadURL, other.downloadURL)
                    && java.util.Objects.equals(sha256, other.sha256);
        }
        public String getLocalizedChangelog() {
            LocaleController controller = LocaleController.getInstance();
            LocaleController.LocaleInfo info = controller.getCurrentLocaleInfo();
            Locale locale = controller.getCurrentLocale();
            return localizedChangelog.resolve(info == null ? null : info.shortName,
                    info == null ? null : info.baseLangCode,
                    info == null ? null : info.pluralLangCode,
                    locale == null ? null : locale.toLanguageTag());
        }

        public boolean isNew() {
            int installed = getCurrentVersionCode();
            return installed > 0 && versionCode > installed;
        }
    }
}
