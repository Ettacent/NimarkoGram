/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import app.nimarkogram.messenger.utils.AppMotionBlur;
import app.nimarkogram.messenger.utils.UiAnimationClock;
import app.nimarkogram.messenger.utils.UiAnimationLifecycle;
import org.telegram.messenger.simbinding.SimBindController;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.telephony.TelephonyManager;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GooglePlayServicesUtil;

import org.json.JSONObject;
import org.telegram.messenger.utils.Choreographer60FpsContent;
import org.telegram.messenger.voip.VideoCapturerDevice;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ForegroundDetector;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.IUpdateLayout;
import org.telegram.ui.LauncherIconController;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class ApplicationLoader extends Application implements androidx.work.Configuration.Provider {

    @Override
    public androidx.work.Configuration getWorkManagerConfiguration() {
        return new androidx.work.Configuration.Builder().build();
    }

    public static ApplicationLoader applicationLoaderInstance;

    @SuppressLint("StaticFieldLeak")
    public static volatile Context applicationContext;
    public static volatile NetworkInfo currentNetworkInfo;
    public static volatile Handler applicationHandler;

    private static volatile ConnectivityManager connectivityManager;
    private static volatile boolean networkInfoChecked;
    private static volatile long networkInfoCheckedAt;
    private static final AtomicBoolean networkRefreshQueued = new AtomicBoolean();
    private static final AtomicBoolean pendingNetworkChange = new AtomicBoolean();
    private static volatile boolean applicationInited = false;
    private static volatile  ConnectivityManager.NetworkCallback networkCallback;
    private static final AtomicBoolean networkCallbackRegistering = new AtomicBoolean();
    private static volatile long nextNetworkCallbackAttempt;
    private static final java.util.concurrent.atomic.AtomicInteger networkRevision = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile long lastNetworkCheckTypeTime;
    private static volatile DownloadNetwork lastDownloadNetwork;

    private static final class DownloadNetwork {
        final NetworkInfo network;
        final int type;

        DownloadNetwork(NetworkInfo network, int type) {
            this.network = network;
            this.type = type;
        }
    }

    public static long startTime;

    public static volatile boolean isScreenOn = false;
    public static volatile boolean mainInterfacePaused = true;
    public static volatile boolean mainInterfaceStopped = true;
    public static volatile boolean externalInterfacePaused = true;
    public static volatile boolean mainInterfacePausedStageQueue = true;
    public static boolean canDrawOverlays;
    public static volatile long mainInterfacePausedStageQueueTime;

    private static PushListenerController.IPushListenerServiceProvider pushProvider;
    private static IMapsProvider mapsProvider;
    private static final Object locationProviderLock = new Object();
    private static volatile ILocationServiceProvider locationServiceProvider;
    private boolean documentRendererProcess;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        documentRendererProcess = isRendererProcess(base);
        if (documentRendererProcess) return;
        warmStartupPreferences(base);
        try {
            ru.noties.jlatexmath.JLatexMathAndroid.init(base);
        } catch (Throwable ignored) {
        }

        try {
            app.nimarkogram.messenger.CrashHandler.install(base);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isRendererProcess(Context base) {
        if (app.nimarkogram.messenger.documents.DocumentProcess.isIsolated(base)) return true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            String name = Application.getProcessName();
            if (name != null && !name.isEmpty()) return name.contains(":widgets");
        }
        return org.telegram.utils.twidget.WidgetEngineService.isEngineProcess();
    }

    private static void requestPreferenceLoad(Context storage, String name) {
        try {
            storage.getSharedPreferences(name, Context.MODE_PRIVATE);
        } catch (RuntimeException ignored) {
        }
    }

    private static void warmStartupPreferences(Context storage) {
        try {
            new Thread(() -> {
                requestPreferenceLoad(storage, "userconfing");
                requestPreferenceLoad(storage, "mainconfig");
                requestPreferenceLoad(storage, "systemConfig");
                requestPreferenceLoad(storage, "nimarko_pine_runtime");
                requestPreferenceLoad(storage, "Notifications");
                requestPreferenceLoad(storage, "nimarkoconfig");
                requestPreferenceLoad(storage, "langconfig");
            }, "ng-startup-prefs").start();
        } catch (RuntimeException ignored) {
        }
    }

    public static ILocationServiceProvider getLocationServiceProvider() {
        ILocationServiceProvider provider = locationServiceProvider;
        if (provider == null) {
            synchronized (locationProviderLock) {
                provider = locationServiceProvider;
                if (provider == null) {
                    provider = applicationLoaderInstance.onCreateLocationServiceProvider();
                    provider.init(applicationContext);
                    locationServiceProvider = provider;
                }
            }
        }
        return provider;
    }

    protected ILocationServiceProvider onCreateLocationServiceProvider() {
        return new GoogleLocationProvider();
    }

    public static IMapsProvider getMapsProvider() {
        if (mapsProvider == null) {
            mapsProvider = applicationLoaderInstance.onCreateMapsProvider();
        }
        return mapsProvider;
    }

    protected IMapsProvider onCreateMapsProvider() {
        return new GoogleMapsProvider();
    }

    public static PushListenerController.IPushListenerServiceProvider getPushProvider() {
        if (pushProvider == null) {
            pushProvider = applicationLoaderInstance.onCreatePushProvider();
        }
        return pushProvider;
    }

    protected PushListenerController.IPushListenerServiceProvider onCreatePushProvider() {
        return PushListenerController.GooglePushListenerServiceProvider.INSTANCE;
    }

    public static String getApplicationId() {
        return applicationLoaderInstance.onGetApplicationId();
    }

    protected String onGetApplicationId() {
        return null;
    }

    public static boolean isHuaweiStoreBuild() {
        return applicationLoaderInstance.isHuaweiBuild();
    }

    public static boolean isStandaloneBuild() {
        return applicationLoaderInstance.isStandalone();
    }

    public static boolean isBetaBuild() {
        return applicationLoaderInstance.isBeta();
    }

    public static boolean isAndroidTestEnvironment() {
        return applicationLoaderInstance.isAndroidTestEnv();
    }

    protected boolean isHuaweiBuild() {
        return false;
    }

    protected boolean isStandalone() {
        return false;
    }

    protected boolean isBeta() {
        return false;
    }

    protected boolean isAndroidTestEnv() {
        return false;
    }

    public static File getFilesDirFixed() {
        for (int a = 0; a < 10; a++) {
            File path = ApplicationLoader.applicationContext.getFilesDir();
            if (path != null) {
                return path;
            }
        }
        try {
            ApplicationInfo info = applicationContext.getApplicationInfo();
            File path = new File(info.dataDir, "files");
            path.mkdirs();
            return path;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return new File("/data/data/org.telegram.messenger/files");
    }

    public static File getFilesDirFixed(String child) {
        try {
            File path = getFilesDirFixed();
            File dir = new File(path, child);
            dir.mkdirs();

            return dir;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    private static void warmNextAccountPreferences(int account) {
        if (account >= UserConfig.MAX_ACCOUNT_COUNT) return;
        final Context storage = applicationContext;
        Utilities.globalQueue.postRunnable(() -> {
            requestPreferenceLoad(storage, "userconfig" + account);
            requestPreferenceLoad(storage, "mainconfig" + account);
            requestPreferenceLoad(storage, "Notifications" + account);
            requestPreferenceLoad(storage, "emoji" + account);
        });
    }

    private static void warmMediaPreferences(int account, long userId) {
        if (userId == 0) return;
        final Context storage = applicationContext;
        Utilities.globalQueue.postRunnable(() -> {
            if (UserConfig.getInstance(account).getClientUserId() != userId) return;
            requestPreferenceLoad(storage, account == 0 ? "drafts" : "drafts" + account);
            requestPreferenceLoad(storage, "avatar_constructor" + account);
            requestPreferenceLoad(storage, "ringtones_pref_" + userId);
        });
    }

    private static void prewarmChatPreferences() {
        Context context = applicationContext;
        if (context == null) return;
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            try {
                context.getSharedPreferences("bot_drafts" + account, Context.MODE_PRIVATE).contains("");
                context.getSharedPreferences("hashtag_search_history" + account, Context.MODE_PRIVATE).contains("");
                context.getSharedPreferences("saved_reactions_" + account, Context.MODE_PRIVATE).contains("");
            } catch (Throwable ignored) {}
        }
    }

    private static final class InitialImageCache {
        final Context context;
        final String selection;
        final File directory;
        final long started;

        InitialImageCache(Context context, String selection, File directory, long started) {
            this.context = context;
            this.selection = selection;
            this.directory = directory;
            this.started = started;
        }
    }

    private static final InitialImageCache imageCacheConsumed = new InitialImageCache(null, null, null, 0);
    private static final AtomicReference<InitialImageCache> initialImageCache = new AtomicReference<>();

    private static void warmImageCache() {
        if (initialImageCache.get() != null || applicationContext == null) return;
        final long start = SystemClock.elapsedRealtime();
        final Context context = applicationContext;
        final String selection = SharedConfig.storageCacheDir;
        try {
            final File dir = AndroidUtilities.externalCacheDir(true, selection);
            if (dir != null && dir.isDirectory() && dir.canWrite()) {
                initialImageCache.compareAndSet(null, new InitialImageCache(context, selection, dir, start));
            }
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    static File takeImageCacheDir() {
        final InitialImageCache cache = initialImageCache.getAndSet(imageCacheConsumed);
        if (cache != null && cache != imageCacheConsumed && cache.context == applicationContext
                && TextUtils.equals(cache.selection, SharedConfig.storageCacheDir)
                && SystemClock.elapsedRealtime() - cache.started < 5000) {
            try {
                if (cache.directory.isDirectory() && cache.directory.canWrite()) return cache.directory;
            } catch (SecurityException e) {
                FileLog.e(e);
            }
        }
        return AndroidUtilities.getCacheDir();
    }

    private static boolean needsStartupControllers(int account) {
        return account == 0 || account == UserConfig.selectedAccount || UserConfig.isValidAccount(account);
    }

    public static void postInitApplication() {
        if (applicationInited || applicationContext == null) {
            return;
        }
        applicationInited = true;
        NativeLoader.initNativeLibs(ApplicationLoader.applicationContext);

        try {
            LocaleController.getInstance();
        } catch (Exception e) {
            e.printStackTrace();
        }

        try {
            connectivityManager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            BroadcastReceiver networkStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    requestNetworkRefresh(true);
                }
            };
            IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
            ApplicationLoader.applicationContext.registerReceiver(networkStateReceiver, filter);
        } catch (Exception e) {
            e.printStackTrace();
        }

        try {
            final IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            final BroadcastReceiver mReceiver = new ScreenReceiver();
            applicationContext.registerReceiver(mReceiver, filter);
        } catch (Exception e) {
            e.printStackTrace();
        }

        LiteMode.registerBatteryReceiver();

        try {
            PowerManager pm = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
            isScreenOn = pm.isScreenOn();
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("screen state = " + isScreenOn);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        SharedConfig.loadConfig();
        SharedPrefsHelper.init(applicationContext);
        try {
            Utilities.globalQueue.postRunnable(ApplicationLoader::prewarmChatPreferences, 1500);
        } catch (Throwable ignored) {}

        try {
            if (app.nimarkogram.messenger.camera.CameraXUtils.isCurrentCameraCameraX()) {
                app.nimarkogram.messenger.camera.CameraXUtils.warmUpAsync(applicationContext);

                app.nimarkogram.messenger.camera.CameraXUtils.loadCameraXSizes();
            }
        } catch (Throwable ignored) {}
        try {
            Utilities.globalQueue.postRunnable(org.telegram.ui.CastSync::preload);
        } catch (Throwable ignored) {}

        app.nimarkogram.messenger.distribution.ClientRelays.start();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig.getInstance(a).loadConfig();
            warmNextAccountPreferences(a + 1);
            if (!needsStartupControllers(a)) continue;
            MessagesController.getInstance(a);
            if (a == 0) {
                SharedConfig.pushStringStatus = "__FIREBASE_GENERATING_SINCE_" + ConnectionsManager.getInstance(a).getCurrentTime() + "__";
            } else {
                ConnectionsManager.getInstance(a);
            }
            TLGen_User user = UserConfig.getInstance(a).getCurrentUser();
            if (user != null) {
                warmMediaPreferences(a, user.id);
                MessagesController.getInstance(a).putUser(user, true);
                SendMessagesHelper.getInstance(a).checkUnsentMessages();
                FeedReports.resume(a);
            }
        }

        try {
            app.nimarkogram.messenger.distribution.ClientRelays.suspendForVpn();
        } catch (Throwable ignored) {}

        ApplicationLoader app = (ApplicationLoader) ApplicationLoader.applicationContext;
        app.initPushServices();
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("app initied");
        }

        MediaController.getInstance();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!needsStartupControllers(a)) continue;
            ContactsController.getInstance(a).checkAppAccount();
            DownloadController.getInstance(a);
        }
        BillingController.getInstance().startConnection();
        AndroidUtilities.runOnUIThread(() -> Utilities.globalQueue.postRunnable(() -> {
            org.telegram.utils.twidget.WidgetSandboxSession.prewarmEngine(applicationContext);
            org.telegram.ui.Dictation.DictationLid.ensureOnStartup(applicationContext);
        }), 3000);
    }

    public ApplicationLoader() {
        super();
    }

    private volatile app.nimarkogram.messenger.icons.IconResources nmAppResources;
    private static final ThreadLocal<Boolean> nmWrappingResources = new ThreadLocal<>();
    private final Object nmAppResourcesLock = new Object();
    private volatile boolean nmAppResourcesReady;

    @Override
    public android.content.res.Resources getResources() {
        android.content.res.Resources base = super.getResources();
        try {
            if (base == null || !nmAppResourcesReady || applicationContext == null
                    || app.nimarkogram.messenger.AppConfig.iconReplacement == app.nimarkogram.messenger.AppConfig.ICON_REPLACE_NONE) {
                return base;
            }
            if (Boolean.TRUE.equals(nmWrappingResources.get())) {
                return base;
            }

            app.nimarkogram.messenger.icons.IconResources resources = nmAppResources;
            if (resources == null || resources.getAssets() != base.getAssets()) {
                final app.nimarkogram.messenger.icons.IconResources candidate;
                nmWrappingResources.set(Boolean.TRUE);
                try {
                    candidate = new app.nimarkogram.messenger.icons.IconResources(base, false);
                } finally {
                    nmWrappingResources.remove();
                }
                boolean installed = false;
                synchronized (nmAppResourcesLock) {
                    resources = nmAppResources;
                    if (resources == null || resources.getAssets() != base.getAssets()) {
                        resources = candidate;
                        resources.publishAsInstalled();
                        nmAppResources = resources;
                        installed = true;
                    }
                }
                if (installed) {
                    resources.prepareAsync();
                }
            }
            return resources != null ? resources : base;
        } catch (Throwable t) {
            return base;
        }
    }

    public static void reloadAppIconResources() {
        try {
            ApplicationLoader inst = applicationLoaderInstance;
            if (inst != null && inst.nmAppResources != null) {
                inst.nmAppResources.reloadReplacements(null);
            }
        } catch (Throwable ignore) {}
    }

    android.content.res.Resources nmRawResources() {
        return super.getResources();
    }

    public static android.content.res.Resources rawResources() {
        ApplicationLoader inst = applicationLoaderInstance;
        if (inst != null) {
            try { return inst.nmRawResources(); } catch (Throwable ignore) {}
        }
        return applicationContext != null ? applicationContext.getResources() : null;
    }

    public static final java.util.concurrent.CountDownLatch ngPineReady = PluginRuntimeBootstrap.ngPineReady;
    public static void ensurePineInited() { PluginRuntimeBootstrap.ensurePineInited(); }
    public static boolean isPineAvailable() { return PluginRuntimeBootstrap.isPineAvailable(); }
    public static boolean wasPineInitializationAttempted() { return PluginRuntimeBootstrap.wasPineInitializationAttempted(); }
    public static String getPineUnavailableReason() { return PluginRuntimeBootstrap.getPineUnavailableReason(); }
    public static boolean awaitPineInitializationForHooks() { return PluginRuntimeBootstrap.awaitPineInitializationForHooks(); }
    public static void ngAwaitPine() { ensurePineInited(); }

    @androidx.annotation.Keep
    private static int pineRuntimeStaticProbe(int value) {
        return value + 1;
    }

    @androidx.annotation.Keep
    static final class PineRuntimeProbe {
        int constructorValue;

        @androidx.annotation.Keep
        PineRuntimeProbe() {
        }

        @androidx.annotation.Keep
        PineRuntimeProbe(int value) {
            constructorValue = value;
        }

        @androidx.annotation.Keep
        long mixedProbe(
                Object marker1, int a, long b,
                Object marker2, int c, long d,
                Object marker3, int e, long f,
                Object marker4, int g, long h,
                double tail) {
            if (marker1 != marker2 || marker1 != marker3
                    || marker1 != marker4) {
                return Long.MIN_VALUE;
            }
            return a + b + c + d + e + f + g + h + (long) tail;
        }
    }

    @Override
    public void onCreate() {
        if (documentRendererProcess) {
            super.onCreate();
            return;
        }
        applicationLoaderInstance = this;
        AppMotionBlur.install(this);
        try {
            applicationContext = getApplicationContext();
        } catch (Throwable ignore) {

        }

        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.install(this);
        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.recordEvent("startup", "on_create", "begin");

        try {
            app.nimarkogram.messenger.CrashHandler.install(this);
        } catch (Throwable ignored) {}

        try {
            PluginRuntimeBootstrap.installPineRuntimeGuardIfNeeded();
        } catch (Throwable ignored) {
        }

        try {
            org.telegram.messenger.SharedConfig.loadConfig();
            int ignoredSel = app.nimarkogram.messenger.AppConfig.iconReplacement;
            nmAppResourcesReady = true;
        } catch (Throwable ignored) {}
        try {
            new Thread(() -> {
                BuildVars.configureLogging(applicationContext);
                ConnectionsManager.preloadPackageMetadata();
                try { org.telegram.messenger.FileLog.getInstance().init(); } catch (Throwable ignored) {}
                warmImageCache();
            }, "ng-filelog-init").start();
        } catch (Throwable ignored) {}

        super.onCreate();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && app.nimarkogram.messenger.AppConfig.systemFonts) {
            Configuration configuration = nmRawResources().getConfiguration();
            if (configuration.fontWeightAdjustment != 0 && configuration.fontWeightAdjustment != Integer.MAX_VALUE) {
                app.nimarkogram.messenger.utils.ui.SystemTextPaint.configure(configuration, true);
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                app.nimarkogram.messenger.distribution.ClientPlugins.exitDiagnostics();
            }
        } catch (Throwable t) {
            FileLog.e("nimarko: unable to schedule previous-exit diagnostics", t);
        }

        try {
            app.nimarkogram.messenger.badges.BadgesController.getInstance()
                    .init(applicationContext);
        } catch (Throwable t) {
            FileLog.e("nimarko-badges: init failed", t);
        }

        try {
            app.nimarkogram.messenger.textanim.TextAnim.initIfEnabled();
        } catch (Throwable t) {
            FileLog.e("nimarko-textanim: init failed", t);
        }

        final String helloWorld = AndroidUtilities.getHelloWorld();

        if (BuildVars.LOGS_ENABLED) {
            FileLog.d(helloWorld);
            FileLog.d("app start time = " + (startTime = SystemClock.elapsedRealtime()));
            try {
                final PackageInfo info = ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
                final String abi;
                switch (info.versionCode % 10) {
                    case 1:
                    case 2:
                        abi = "store bundled " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                        break;
                    default:
                    case 9:
                        if (ApplicationLoader.isStandaloneBuild()) {
                            abi = "direct " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                        } else {
                            abi = "universal " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                        }
                        break;
                }
                FileLog.d("buildVersion = " + String.format(Locale.US, "v%s (%d[%d]) %s", info.versionName, info.versionCode / 10, info.versionCode % 10, abi));
            } catch (Exception e) {
                FileLog.e(e);
            }
            FileLog.d("device = manufacturer=" + Build.MANUFACTURER + ", device=" + Build.DEVICE + ", model=" + Build.MODEL + ", product=" + Build.PRODUCT);
        }
        if (applicationContext == null) {
            applicationContext = getApplicationContext();
        }

        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.recordEvent("startup", "native_library", "begin");
        NativeLoader.initNativeLibs(ApplicationLoader.applicationContext);
        if (!NativeLoader.loaded()) {
            app.nimarkogram.messenger.diagnostics.CrashDiagnostics.recordEvent("startup", "native_library", "load_failed");
            throw new RuntimeException("can't load native libraries " + Build.CPU_ABI + " lookup folder " + NativeLoader.getAbiFolder(), NativeLoader.getLoadError());
        }
        try {
            ConnectionsManager.native_setJava(false);
        } catch (UnsatisfiedLinkError error) {
            app.nimarkogram.messenger.diagnostics.CrashDiagnostics.recordEvent("startup", "native_library", "jni_failed");
            throw new RuntimeException("can't initialize native libraries " + Build.CPU_ABI + " lookup folder " + NativeLoader.getAbiFolder(), error);
        }
        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.recordEvent("startup", "native_library", "complete");
        new ForegroundDetector(this) {
            @Override
            public void onActivityStarted(Activity activity) {
                boolean wasInBackground = isBackground();
                super.onActivityStarted(activity);
                if (wasInBackground) {
                    requestNetworkRefresh(false);
                    SimBindController.onAppForeground();
                }
            }

            @Override
            public void onActivityStopped(Activity activity) {
                final boolean wasInBackground = isBackground();
                super.onActivityStopped(activity);
                if (!wasInBackground && isBackground()) {
                    SimBindController.onAppBackground();
                }
            }
        };
        UiAnimationClock.install(ForegroundDetector.getInstance());
        UiAnimationLifecycle.install(this);
        if (BuildConfig.DEBUG_VERSION) {
            new ANRDetector(FileLog::dumpANR);
        }

        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("load libs time = " + (SystemClock.elapsedRealtime() - startTime));
        }

        applicationHandler = new Handler(applicationContext.getMainLooper());


        app.nimarkogram.messenger.CrashContext.install(applicationContext);

        AndroidUtilities.runOnUIThread(ApplicationLoader::startPushService);

        LauncherIconController.scheduleLauncherIconRepair(applicationContext);
        ProxyRotationController.init();

        try {
            app.nimarkogram.messenger.FeatureHooks.setDiscussInsteadOfMute(
                    app.nimarkogram.messenger.AppConfig.discussInsteadOfMute);
        } catch (Throwable ignored) {}

        try {
            if (app.nimarkogram.messenger.distribution.ClientPlugins.supported() && app.nimarkogram.messenger.AppConfig.pluginsEngine) {
                app.nimarkogram.messenger.distribution.ClientPlugins.init();
            } else {
                FileLog.d("NimarkoGram: pluginsEngine disabled, skipping plugin init");
            }
        } catch (Throwable t) {
            FileLog.e("PluginsController.init failed at app start", t);
        }

        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.startupCompleted();
    }

    private final Runnable debugEverySecondChecks = () -> AndroidUtilities.runOnUIThread(() -> {
        NotificationCenter.sanitize();
    });

    public static void startPushService() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Utilities.globalQueue.postRunnable(ApplicationLoader::startPushService);
            return;
        }
        SharedPreferences preferences = applicationContext.getSharedPreferences("Notifications", Context.MODE_PRIVATE);
        boolean enabled;
        if (preferences.contains("pushService")) {
            enabled = preferences.getBoolean("pushService", false);
        } else {
            int account = UserConfig.selectedAccount;
            SharedPreferences mainSettings = applicationContext.getSharedPreferences(
                    account == 0 ? "mainconfig" : "mainconfig" + account, Context.MODE_PRIVATE);
            enabled = mainSettings.getBoolean("keepAliveService", false);
        }

        boolean residentEnabled = app.nimarkogram.messenger.AppConfig.residentNotification
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && Build.VERSION.SDK_INT < 35;
        if (residentEnabled) {
            enabled = true;
        }
        final boolean shouldStart = enabled;
        final boolean shouldRunForeground = residentEnabled;
        AndroidUtilities.runOnUIThread(() -> {
            try {
                Intent svc = new Intent(applicationContext, NotificationsService.class);
                if (shouldStart) {
                    if (shouldRunForeground) {
                        applicationContext.startForegroundService(svc);
                    } else {
                        applicationContext.startService(svc);
                    }
                } else {
                    applicationContext.stopService(svc);
                }
            } catch (Throwable ignore) {
            }
        });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (org.telegram.utils.twidget.WidgetEngineService.isEngineProcess()) {
            return;
        }
        if (documentRendererProcess) return;
        app.nimarkogram.messenger.utils.ui.SystemTextPaint.configure(
                newConfig, app.nimarkogram.messenger.AppConfig.systemFonts);
        try {
            LocaleController.getInstance().onDeviceConfigurationChange(newConfig);
            AndroidUtilities.checkDisplaySize(applicationContext, newConfig);
            VideoCapturerDevice.checkScreenCapturerSize();
            AndroidUtilities.resetTabletFlag();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (documentRendererProcess) return;
        app.nimarkogram.messenger.diagnostics.CrashDiagnostics.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
                && level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)) {
            app.nimarkogram.messenger.banners.BannerRenderer.trimMemoryIfInitialized();
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                ImageLoader.clearMemoryIfInitialized();
            }
        }
    }

    private void initPushServices() {
        AndroidUtilities.runOnUIThread(() -> {
            if (getPushProvider().hasServices()) {
                getPushProvider().onRequestPushToken();
            } else {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("No valid " + getPushProvider().getLogTitle() + " APK found.");
                }
                SharedConfig.pushStringStatus = "__NO_GOOGLE_PLAY_SERVICES__";
                PushListenerController.sendRegistrationToServer(getPushProvider().getPushType(), null);
            }
        }, 1000);
    }

    private boolean checkPlayServices() {
        try {
            int resultCode = GooglePlayServicesUtil.isGooglePlayServicesAvailable(this);
            return resultCode == ConnectionResult.SUCCESS;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return true;
    }

    public static void refreshConnectionPolicy() {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            ConnectionsManager manager = ConnectionsManager.getInstanceIfInitialized(account);
            if (manager != null) manager.checkConnection();
        }
    }

    static void requestNetworkRefresh(boolean notifyAccounts) {
        if (notifyAccounts) {
            networkRevision.incrementAndGet();
            pendingNetworkChange.set(true);
        }
        if (!networkRefreshQueued.compareAndSet(false, true)) return;
        if (!Utilities.globalQueue.postRunnable(() -> {
            networkRefreshQueued.set(false);
            boolean changed = pendingNetworkChange.getAndSet(false);
            int revision = networkRevision.get();
            ensureCurrentNetworkGet(true);
            if (!changed) return;
            NetworkInfo snapshot = currentNetworkInfo;
            lastNetworkCheckTypeTime = 0;
            int networkType = autodownloadNetworkType(snapshot);
            boolean slow = (snapshot != null && isConnectionSlow()) || app.nimarkogram.messenger.AppConfig.slowNetworkMode;
            if (networkRevision.get() != revision) return;
            AndroidUtilities.runOnUIThread(() -> {
                if (networkRevision.get() != revision) return;
                DownloadController.applyNetworkType(networkType);
            });
            for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
                ConnectionsManager connections = ConnectionsManager.getInstanceIfInitialized(account);
                if (connections != null) connections.checkConnection();
                FileLoader.notifyNetworkIfInitialized(account, slow);
            }
        })) {
            networkRefreshQueued.set(false);
        }
    }

    private static long lastNetworkCheck = -1;
    private static void ensureCurrentNetworkGet() {
        final long now = System.currentTimeMillis();
        ensureCurrentNetworkGet(now - lastNetworkCheck > 5000);
        lastNetworkCheck = now;
    }

    private static void ensureCurrentNetworkGet(boolean force) {
        if (force || currentNetworkInfo == null && (!networkInfoChecked
                || SystemClock.elapsedRealtime() - networkInfoCheckedAt >= 5000)) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                requestNetworkRefresh(true);
                return;
            }
            try {
                if (connectivityManager == null) {
                    connectivityManager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
                }
                currentNetworkInfo = connectivityManager.getActiveNetworkInfo();
                networkInfoCheckedAt = SystemClock.elapsedRealtime();
                networkInfoChecked = true;
            } catch (Throwable ignore) {

            }
        }
        ensureNetworkCallback(connectivityManager);
    }

    private static void ensureNetworkCallback(ConnectivityManager manager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || manager == null || networkCallback != null
                || SystemClock.elapsedRealtime() < nextNetworkCallbackAttempt
                || !networkCallbackRegistering.compareAndSet(false, true)) return;
        if (networkCallback != null) {
            networkCallbackRegistering.set(false);
            return;
        }
        try {
            new Thread(() -> {
                try {
                    ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
                        @Override
                        public void onAvailable(@NonNull Network network) {
                            lastNetworkCheckTypeTime = 0;
                        }

                        @Override
                        public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities capabilities) {
                            lastNetworkCheckTypeTime = 0;
                        }

                        @Override
                        public void onLost(@NonNull Network network) {
                            lastNetworkCheckTypeTime = 0;
                        }
                    };
                    manager.registerDefaultNetworkCallback(callback);
                    networkCallback = callback;
                } catch (Exception error) {
                    nextNetworkCallbackAttempt = SystemClock.elapsedRealtime() + 5000;
                } finally {
                    networkCallbackRegistering.set(false);
                }
            }, "network-callback-register").start();
        } catch (Throwable error) {
            nextNetworkCallbackAttempt = SystemClock.elapsedRealtime() + 5000;
            networkCallbackRegistering.set(false);
        }
    }

    public static boolean isRoaming() {
        try {
            ensureCurrentNetworkGet(false);
            return currentNetworkInfo != null && currentNetworkInfo.isRoaming();
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static boolean isConnectedOrConnectingToWiFi() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null && (currentNetworkInfo.getType() == ConnectivityManager.TYPE_WIFI || currentNetworkInfo.getType() == ConnectivityManager.TYPE_ETHERNET)) {
                NetworkInfo.State state = currentNetworkInfo.getState();
                if (state == NetworkInfo.State.CONNECTED || state == NetworkInfo.State.CONNECTING || state == NetworkInfo.State.SUSPENDED) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static boolean isConnectedToWiFi() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null && (currentNetworkInfo.getType() == ConnectivityManager.TYPE_WIFI || currentNetworkInfo.getType() == ConnectivityManager.TYPE_ETHERNET) && currentNetworkInfo.getState() == NetworkInfo.State.CONNECTED) {
                return true;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static boolean isConnectionSlow() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null && currentNetworkInfo.getType() == ConnectivityManager.TYPE_MOBILE) {
                switch (currentNetworkInfo.getSubtype()) {
                    case TelephonyManager.NETWORK_TYPE_1xRTT:
                    case TelephonyManager.NETWORK_TYPE_CDMA:
                    case TelephonyManager.NETWORK_TYPE_EDGE:
                    case TelephonyManager.NETWORK_TYPE_GPRS:
                    case TelephonyManager.NETWORK_TYPE_IDEN:
                        return true;
                }
            }
        } catch (Throwable ignore) {

        }
        return false;
    }

    static boolean deferAutomaticDownload() {
        NetworkInfo info = currentNetworkInfo;
        DownloadNetwork known = lastDownloadNetwork;
        boolean unknown = info == null ? !networkInfoChecked :
                (info.getType() == ConnectivityManager.TYPE_WIFI || info.getType() == ConnectivityManager.TYPE_ETHERNET)
                        && (known == null || known.network != info);
        if (unknown) requestNetworkRefresh(true);
        return unknown;
    }

    public static int getAutodownloadNetworkType() {
        ensureCurrentNetworkGet(false);
        return autodownloadNetworkType(currentNetworkInfo);
    }

    private static int autodownloadNetworkType(NetworkInfo snapshot) {
        try {
            if (snapshot == null) {
                return StatsController.TYPE_MOBILE;
            }
            if (snapshot.getType() == ConnectivityManager.TYPE_WIFI || snapshot.getType() == ConnectivityManager.TYPE_ETHERNET) {
                DownloadNetwork saved = lastDownloadNetwork;
                boolean confirmed = saved != null && saved.network == snapshot;
                long last = lastNetworkCheckTypeTime;
                if (confirmed && last != 0 && SystemClock.elapsedRealtime() - last < 5000) return saved.type;
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    requestNetworkRefresh(true);
                    return confirmed ? saved.type : StatsController.TYPE_MOBILE;
                }
                int type = connectivityManager.isActiveNetworkMetered()
                        ? StatsController.TYPE_MOBILE : StatsController.TYPE_WIFI;
                if (snapshot == currentNetworkInfo) {
                    lastDownloadNetwork = new DownloadNetwork(snapshot, type);
                    lastNetworkCheckTypeTime = SystemClock.elapsedRealtime();
                }
                return type;
            }
            if (snapshot.isRoaming()) {
                return StatsController.TYPE_ROAMING;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return StatsController.TYPE_MOBILE;
    }

    public static int getCurrentNetworkType() {
        if (isConnectedOrConnectingToWiFi()) {
            return StatsController.TYPE_WIFI;
        } else if (isRoaming()) {
            return StatsController.TYPE_ROAMING;
        } else {
            return StatsController.TYPE_MOBILE;
        }
    }

    public static boolean isNetworkOnlineFast() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null
                    && (currentNetworkInfo.isConnectedOrConnecting() || currentNetworkInfo.isAvailable())) {
                return true;
            }

            if (Looper.myLooper() == Looper.getMainLooper()) return !networkInfoChecked;
            NetworkInfo netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);
            if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                return true;
            } else {
                netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
            return true;
        }
        return false;
    }

    public static boolean isNetworkOnlineRealtime() {
        try {
            ConnectivityManager connectivityManager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo netInfo = connectivityManager.getActiveNetworkInfo();
            if (netInfo != null && (netInfo.isConnectedOrConnecting() || netInfo.isAvailable())) {
                return true;
            }

            netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);

            if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                return true;
            } else {
                netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
            return true;
        }
        return false;
    }

    public static boolean isNetworkOnline() {
        return Looper.myLooper() == Looper.getMainLooper()
                ? isNetworkOnlineFast() : isNetworkOnlineRealtime();
    }

    public static void startAppCenter(Activity context) {
        applicationLoaderInstance.startAppCenterInternal(context);
    }

    public static void checkForUpdates() {
        applicationLoaderInstance.checkForUpdatesInternal();
    }

    public static void appCenterLog(Throwable e) {
        applicationLoaderInstance.appCenterLogInternal(e);
    }

    protected void appCenterLogInternal(Throwable e) {

    }

    protected void checkForUpdatesInternal() {

    }

    protected void startAppCenterInternal(Activity context) {

    }

    public static void logDualCamera(boolean success, boolean vendor) {
        applicationLoaderInstance.logDualCameraInternal(success, vendor);
    }

    protected void logDualCameraInternal(boolean success, boolean vendor) {

    }

    public boolean checkApkInstallPermissions(final Context context) {
        return false;
    }

    public boolean openApkInstall(Activity activity, TLRPC.Document document) {
        return false;
    }

    public boolean showUpdateAppPopup(Context context, TLGen_help_AppUpdate_appUpdate update, int account) {
        return false;
    }

    public boolean showCustomUpdateAppPopup(Context context, BetaUpdate update, int account) {
        return false;
    }

    public IUpdateLayout takeUpdateLayout(Activity activity, ViewGroup sideMenuContainer) {
        return null;
    }

    public void processUpdate(int currentAccount, TLGen_Update update) {

    }

    public boolean onSuggestionFill(String suggestion, CharSequence[] output, boolean[] closeable) {
        return false;
    }

    public boolean onSuggestionClick(String suggestion) {
        return false;
    }

    public void addItemOptions(ItemOptions itemOptions) {

    }

    public boolean checkRequestPermissionResult(int requestCode, String[] permissions, int[] grantResults) {
        return false;
    }

    public boolean consumePush(int account, JSONObject json) {
        return false;
    }

    public void onResume() {

    }

    public boolean onPause() {
        return false;
    }

    public BaseFragment openSettings(int n) {
        return null;
    }

    public boolean isCustomUpdate() {
        return false;
    }
    public void downloadUpdate() {}
    public void cancelDownloadingUpdate() {}
    public boolean isDownloadingUpdate() {
        return false;
    }
    public float getDownloadingUpdateProgress() {
        return 0.0f;
    }
    public void checkUpdate(boolean force, Runnable whenDone) {}
    public BetaUpdate getUpdate() {
        return null;
    }
    public File getDownloadedUpdateFile() {
        return null;
    }
}
