/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.tgnet;

import app.nimarkogram.messenger.notifications.InAppNotifications;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.Keep;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import com.google.android.gms.tasks.Task;
import com.google.android.play.core.integrity.IntegrityManager;
import com.google.android.play.core.integrity.IntegrityManagerFactory;
import com.google.android.play.core.integrity.IntegrityTokenRequest;
import com.google.android.play.core.integrity.IntegrityTokenResponse;

import org.json.JSONArray;
import org.json.JSONObject;
import app.nimarkogram.messenger.feed.ScopedPostRequests;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BaseController;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.CaptchaController;
import org.telegram.messenger.EmuDetector;
import org.telegram.messenger.FeedReports;
import org.telegram.messenger.FileLoadOperation;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.FileUploadOperation;
import org.telegram.messenger.KeepAliveJob;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.PushListenerController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.StatsController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.utils.proxy.WebProxyConnectionTester;
import org.telegram.utils.proxy.WebProxyTransport;
import org.telegram.utils.proxy.ProxySettings;
import org.telegram.ui.Components.VideoPlayer;
import org.telegram.ui.LoginActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLConnection;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.TimeZone;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLException;
public class ConnectionsManager extends BaseController {

    public final static int ConnectionTypeGeneric = 1;
    public final static int ConnectionTypeDownload = 2;
    public final static int ConnectionTypeUpload = 4;
    public final static int ConnectionTypePush = 8;
    public final static int ConnectionTypeDownload2 = ConnectionTypeDownload | (1 << 16);
    public final static int DownloadConnectionsCount = 8;
    public final static int UploadConnectionsCountPremium = 8;

    public static final int ERROR_RESPONSE_DESERIALIZATION_FAILED = -1001;
    public static final String RESPONSE_DESERIALIZATION_FAILED = "RESPONSE_DESERIALIZATION_FAILED";

    public final static int FileTypePhoto = 0x01000000;
    public final static int FileTypeVideo = 0x02000000;
    public final static int FileTypeAudio = 0x03000000;
    public final static int FileTypeFile = 0x04000000;

    public final static int RequestFlagEnableUnauthorized = 1;
    public final static int RequestFlagFailOnServerErrors = 2;
    public final static int RequestFlagCanCompress = 4;
    public final static int RequestFlagWithoutLogin = 8;
    public final static int RequestFlagTryDifferentDc = 16;
    public final static int RequestFlagForceDownload = 32;
    public final static int RequestFlagInvokeAfter = 64;
    public final static int RequestFlagNeedQuickAck = 128;
    public final static int RequestFlagDoNotWaitFloodWait = 1024;
    public final static int RequestFlagListenAfterCancel = 2048;
    public final static int RequestFlagFailOnServerErrorsExceptFloodWait = 65536;
    public final static int RequestFlagSmallDownload = 131072;
    public final static int RequestFlagDownloadByteBudget = 262144;

    public final static int ConnectionStateConnecting = 1;
    public final static int ConnectionStateWaitingForNetwork = 2;
    public final static int ConnectionStateConnected = 3;
    public final static int ConnectionStateConnectingToProxy = 4;
    public final static int ConnectionStateUpdating = 5;

    public final static byte USE_IPV4_ONLY = 0;
    public final static byte USE_IPV6_ONLY = 1;
    public final static byte USE_IPV4_IPV6_RANDOM = 2;

    private static long lastDnsRequestTime;

    public final static int DEFAULT_DATACENTER_ID = Integer.MAX_VALUE;

    private long lastPauseTime = System.currentTimeMillis();
    private boolean appPaused = true;
    private boolean isUpdating;
    private int connectionState;
    private AtomicInteger lastRequestToken = new AtomicInteger(1);
    private int appResumeCount;

    private static AsyncTask currentTask;

    private static HashMap<String, ResolveHostByNameTask> resolvingHostnameTasks = new HashMap<>();

    public static final Executor DNS_THREAD_POOL_EXECUTOR;
    public static final int CPU_COUNT = Runtime.getRuntime().availableProcessors();
    private static final int CORE_POOL_SIZE = Math.max(2, Math.min(CPU_COUNT - 1, 4));
    private static final int MAXIMUM_POOL_SIZE = CPU_COUNT * 2 + 1;
    private static final int KEEP_ALIVE_SECONDS = 30;
    private static final BlockingQueue<Runnable> sPoolWorkQueue = new LinkedBlockingQueue<>(128);
    private static final ThreadFactory sThreadFactory = new ThreadFactory() {
        private final AtomicInteger mCount = new AtomicInteger(1);

        public Thread newThread(Runnable r) {
            return new Thread(r, "DnsAsyncTask #" + mCount.getAndIncrement());
        }
    };

    private volatile boolean forceTryIpV6;
    private volatile boolean nativeInitialized;
    private volatile long nativeInitEpoch;
    private volatile int lastNetworkType;
    private volatile boolean lastNetworkSlow;
    private volatile long ipAppliedGeneration = -1;
    private volatile long ipAppliedInitEpoch = -1;
    private volatile long ipAppliedRequestEpoch = -1;
    private volatile boolean ipAppliedOnline;
    private final AtomicLong connectionUpdateEpoch = new AtomicLong();
    private static final AtomicLongArray NATIVE_INIT_EPOCHS = new AtomicLongArray(UserConfig.MAX_ACCOUNT_COUNT);

    static {
        ThreadPoolExecutor threadPoolExecutor = new ThreadPoolExecutor(CORE_POOL_SIZE, MAXIMUM_POOL_SIZE, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS, sPoolWorkQueue, sThreadFactory);
        threadPoolExecutor.allowCoreThreadTimeOut(true);
        DNS_THREAD_POOL_EXECUTOR = threadPoolExecutor;
    }

    public void setForceTryIpV6(boolean forceTryIpV6) {
        final long initEpoch, requestEpoch;
        synchronized (IpStrategyCoordinator.PUBLICATION_LOCK) {
            if (this.forceTryIpV6 == forceTryIpV6) return;
            this.forceTryIpV6 = forceTryIpV6;
            initEpoch = nativeInitEpoch;
            requestEpoch = connectionUpdateEpoch.incrementAndGet();
        }
        IpStrategyCoordinator.request(this, initEpoch, requestEpoch);
    }

    public void discardConnection(int dcId, int connectionType) {
        discardConnection(dcId, connectionType, null);
    }

    public void discardConnection(int dcId, int connectionType, Runnable afterDiscard) {
        Utilities.stageQueue.postRunnable(() -> {
            native_discardConnection(currentAccount, dcId, connectionType);
            if (afterDiscard != null) {
                afterDiscard.run();
            }
        });
    }

    public void failNotRunningRequest(int requestToken) {
        Utilities.stageQueue.postRunnable(() -> {
            native_failNotRunningRequest(currentAccount, requestToken);
        });
    }

    private static class ResolvedDomain {

        public ArrayList<String> addresses;
        long ttl;

        public ResolvedDomain(ArrayList<String> a, long t) {
            addresses = a;
            ttl = t;
        }

        public String getAddress() {
            return addresses.get(Utilities.random.nextInt(addresses.size()));
        }
    }

    private static HashMap<String, ResolvedDomain> dnsCache = new HashMap<>();

    private static int lastClassGuid = 1;

    private static final ConnectionsManager[] Instance = new ConnectionsManager[UserConfig.MAX_ACCOUNT_COUNT];
    private static final AtomicReferenceArray<ConnectionsManager> INITIALIZED = new AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);
    private static final AtomicReferenceArray<Runnable> INITIALIZATION_LISTENERS = new AtomicReferenceArray<>(UserConfig.MAX_ACCOUNT_COUNT);

    public static ConnectionsManager getInstanceIfInitialized(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return null;
        ConnectionsManager manager = INITIALIZED.get(account);
        return manager != null && manager.nativeInitialized
                && manager.nativeInitEpoch == NATIVE_INIT_EPOCHS.get(account) ? manager : null;
    }

    public static void setInitializationListener(int account, Runnable listener) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return;
        INITIALIZATION_LISTENERS.set(account, listener);
    }

    public static void clearInitializationListener(int account, Runnable listener) {
        if (account >= 0 && account < UserConfig.MAX_ACCOUNT_COUNT) {
            INITIALIZATION_LISTENERS.compareAndSet(account, listener, null);
        }
    }

    public static void dispatchInitializationListener(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || INITIALIZATION_LISTENERS.get(account) == null) return;
        ConnectionsManager manager = getInstanceIfInitialized(account);
        if (manager == null) return;
        try {
            if (manager.getCurrentTime() <= 0) return;
        } catch (Throwable ignored) { return; }
        Runnable listener = INITIALIZATION_LISTENERS.getAndSet(account, null);
        if (listener != null) {
            try {
                if (!Utilities.globalQueue.postRunnable(listener)) INITIALIZATION_LISTENERS.compareAndSet(account, null, listener);
            } catch (Throwable ignored) {
                INITIALIZATION_LISTENERS.compareAndSet(account, null, listener);
            }
        }
    }

    public static ConnectionsManager getInstance(int num) {
        ConnectionsManager localInstance = INITIALIZED.get(num);
        boolean created = false;
        if (localInstance == null) {
            synchronized (ConnectionsManager.class) {
                localInstance = Instance[num];
                if (localInstance == null) {
                    Instance[num] = localInstance = new ConnectionsManager(num);
                }
                INITIALIZED.set(num, localInstance);
                created = true;
            }
        }
        if (created) dispatchInitializationListener(num);
        return localInstance;
    }

    private static volatile String cachedInstaller;
    private static volatile PackageVersion cachedPackageVersion;

    private static final class PackageVersion {
        final String name;
        final int code;

        PackageVersion(PackageInfo info) {
            name = info.versionName;
            code = info.versionCode;
        }
    }

    public static void preloadPackageMetadata() {
        if (cachedPackageVersion == null) {
            try {
                getProcessVersion();
            } catch (Exception ignored) {
            }
        }
        getProcessInstaller();
    }

    private static PackageVersion getProcessVersion() throws android.content.pm.PackageManager.NameNotFoundException {
        PackageVersion version = cachedPackageVersion;
        if (version == null) {
            Context context = ApplicationLoader.applicationContext;
            version = new PackageVersion(context.getPackageManager().getPackageInfo(context.getPackageName(), 0));
            cachedPackageVersion = version;
        }
        return version;
    }

    private static String getProcessInstaller() {
        String installer = cachedInstaller;
        if (installer != null) return installer;
        try {
            Context context = ApplicationLoader.applicationContext;
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo installSourceInfo = context.getPackageManager().getInstallSourceInfo(context.getPackageName());
                if (installSourceInfo != null) {
                    installer = installSourceInfo.getInitiatingPackageName();
                    if (installer == null) {
                        installer = installSourceInfo.getInstallingPackageName();
                    }
                }
            } else {
                installer = context.getPackageManager().getInstallerPackageName(context.getPackageName());
            }
        } catch (Exception ignore) {
            return "";
        }
        if (installer == null) {
            installer = "";
        }
        cachedInstaller = installer;
        return installer;
    }

    public ConnectionsManager(int instance) {
        super(instance);
        connectionState = native_getConnectionState(currentAccount);
        String deviceModel;
        String systemLangCode;
        String langCode;
        String appVersion;
        int packageCode = 0;
        String systemVersion;
        File config = ApplicationLoader.getFilesDirFixed();
        if (instance != 0) {
            config = new File(config, "account" + instance);
            config.mkdirs();
        }
        String configPath = config.toString();
        boolean enablePushConnection = isPushConnectionEnabled();
        try {
            systemLangCode = LocaleController.getSystemLocaleStringIso639().toLowerCase();
            langCode = LocaleController.getLocaleStringIso639().toLowerCase();
            deviceModel = Build.MANUFACTURER + Build.MODEL;
            PackageVersion version = getProcessVersion();
            packageCode = version.code;
            appVersion = version.name + " (" + packageCode + ")";
            if (BuildVars.DEBUG_PRIVATE_VERSION) {
                appVersion += " pbeta";
            } else if (BuildVars.DEBUG_VERSION) {
                appVersion += " beta";
            }
            systemVersion = "SDK " + Build.VERSION.SDK_INT;
        } catch (Exception e) {
            systemLangCode = "en";
            langCode = "";
            deviceModel = "Android unknown";
            appVersion = "App version unknown";
            systemVersion = "SDK " + Build.VERSION.SDK_INT;
        }
        if (systemLangCode.trim().length() == 0) {
            systemLangCode = "en";
        }
        if (deviceModel.trim().length() == 0) {
            deviceModel = "Android unknown";
        }
        if (appVersion.trim().length() == 0) {
            appVersion = "App version unknown";
        }
        if (systemVersion.trim().length() == 0) {
            systemVersion = "SDK Unknown";
        }
        getUserConfig().loadConfig();
        String pushString = getRegId();
        String fingerprint = AndroidUtilities.getCertificateSHA256Fingerprint();

        int timezoneOffset = (TimeZone.getDefault().getRawOffset() + TimeZone.getDefault().getDSTSavings()) / 1000;
        SharedPreferences mainPreferences;
        if (currentAccount == 0) {
            mainPreferences = ApplicationLoader.applicationContext.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE);
        } else {
            mainPreferences = ApplicationLoader.applicationContext.getSharedPreferences("mainconfig" + currentAccount, Activity.MODE_PRIVATE);
        }
        forceTryIpV6 = mainPreferences.getBoolean("forceTryIpV6", false);
        boolean userPremium = false;
        if (getUserConfig().getCurrentUser() != null) {
            userPremium = getUserConfig().getCurrentUser().premium;
        }
        if (packageCode == 0) packageCode = SharedConfig.buildVersion();
        init(protocolInitVersion(packageCode, TLRPC.LAYER), TLRPC.LAYER, BuildVars.APP_ID, deviceModel, systemVersion, appVersion, langCode, systemLangCode, configPath, FileLog.getNetworkLogPath(), pushString, fingerprint, timezoneOffset, getUserConfig().getClientUserId(), userPremium, enablePushConnection);
    }

    private String getRegId() {
        String pushString = SharedConfig.pushString;
        if (!TextUtils.isEmpty(pushString) && SharedConfig.pushType == PushListenerController.PUSH_TYPE_HUAWEI) {
            pushString = "huawei://" + pushString;
        }
        if (TextUtils.isEmpty(pushString) && !TextUtils.isEmpty(SharedConfig.pushStringStatus)) {
            pushString = SharedConfig.pushStringStatus;
        }
        if (TextUtils.isEmpty(pushString)) {
            String tag = SharedConfig.pushType == PushListenerController.PUSH_TYPE_FIREBASE ? "FIREBASE" : "HUAWEI";
            pushString = SharedConfig.pushStringStatus = "__" + tag + "_GENERATING_SINCE_" + getCurrentTime() + "__";
        }
        return pushString;
    }

    public boolean isPushConnectionEnabled() {
        SharedPreferences preferences = MessagesController.getGlobalNotificationsSettings();
        if (preferences.contains("pushConnection")) {
            return preferences.getBoolean("pushConnection", false);
        } else {
            return MessagesController.getMainSettings(UserConfig.selectedAccount).getBoolean("backgroundConnection", false);
        }
    }

    public long getCurrentTimeMillis() {
        return native_getCurrentTimeMillis(currentAccount);
    }

    public int getCurrentTime() {
        return native_getCurrentTime(currentAccount);
    }

    public int getCurrentDatacenterId() {
        return native_getCurrentDatacenterId(currentAccount);
    }

    public long getCurrentAuthKeyId() {
        return native_getCurrentAuthKeyId(currentAccount);
    }

    public int getTimeDifference() {
        return native_getTimeDifference(currentAccount);
    }

    public <T extends TLObject> int sendRequestTyped(TLMethod<T> method, Utilities.Callback2<T, TLRPC.TL_error> completionBlock) {
        return sendRequestTyped(method, null, completionBlock);
    }
    public <T extends TLObject> int sendRequestTyped(TLMethod<T> method, Executor executor, Utilities.Callback2<T, TLRPC.TL_error> completionBlock) {
        return sendRequestTyped(method, executor, completionBlock, DEFAULT_DATACENTER_ID, 0);
    }
    public <T extends TLObject> int sendRequestTyped(TLMethod<T> method, Executor executor, Utilities.Callback2<T, TLRPC.TL_error> completionBlock, int requestFlags) {
        return sendRequestTyped(method, executor, completionBlock, DEFAULT_DATACENTER_ID, requestFlags);
    }
    public <T extends TLObject> int sendRequestTyped(TLMethod<T> method, Executor executor, Utilities.Callback2<T, TLRPC.TL_error> completionBlock, int dcId, int requestFlags) {
        return sendRequest(method, (res, err) -> {
            //noinspection unchecked
            T result = (T) res;
            if (executor != null) {
                executor.execute(() -> completionBlock.run(result, err));
            } else {
                completionBlock.run(result, err);
            }
        }, null, null, null, requestFlags, dcId, ConnectionTypeGeneric, true);
    }

    public static class RequestException extends RuntimeException {
        public final int code;
        public final String text;

        public RequestException(TLRPC.TL_error error) {
            super(error != null && error.text != null ? error.text : null);
            if (error != null) {
                this.code = error.code;
                this.text = error.text;
            } else {
                this.code = 0;
                this.text = "NULL";
            }
        }

        @Nullable
        @Override
        public String getMessage() {
            return text;
        }
    }


    public int sendRequestTypedAndProcessUpdates(TLMethod<TLRPC.Updates> method, Executor executor, Utilities.Callback2<TLRPC.Updates, TLRPC.TL_error> completionBlock) {
        return sendRequestTypedAndProcessUpdates(method, executor, completionBlock, DEFAULT_DATACENTER_ID, 0);
    }

    public int sendRequestTypedAndProcessUpdates(TLMethod<TLRPC.Updates> method, Executor executor, Utilities.Callback2<TLRPC.Updates, TLRPC.TL_error> completionBlock, int dcId, int requestFlags) {
        return sendRequestTyped(method, null, (result, err) -> {
            if (result != null) {
                getMessagesController().processUpdates(result, false);
            }
            if (executor != null) {
                executor.execute(() -> completionBlock.run(result, err));
            } else {
                completionBlock.run(result, err);
            }
        }, dcId, requestFlags);
    }


    public interface RequestDelegateWithCancellation extends RequestDelegate {
        void onCancelled();
    }

    static int protocolInitVersion(int versionCode, int layer) {
        int versionBits = (versionCode << 10) | (versionCode >>> 21);
        return Integer.MIN_VALUE | ((versionBits ^ layer) & Integer.MAX_VALUE);
    }

    public int sendRequest(TLObject object, RequestDelegate completionBlock) {
        return sendRequest(object, completionBlock, null, 0);
    }

    public int sendRequest(TLObject object, RequestDelegate completionBlock, int flags) {
        return sendRequest(object, completionBlock, null, null, null, flags, DEFAULT_DATACENTER_ID, ConnectionTypeGeneric, true);
    }

    public int sendRequest(TLObject object, RequestDelegate completionBlock, int flags, int connectionType) {
        return sendRequest(object, completionBlock, null, null, null, flags, DEFAULT_DATACENTER_ID, connectionType, true);
    }

    public int sendRequest(TLObject object, RequestDelegateTimestamp completionBlock, int flags, int connectionType, int datacenterId) {
        return sendRequest(object, null, completionBlock, null, null, flags, datacenterId, connectionType, true);
    }

    public int sendRequest(TLObject object, RequestDelegate completionBlock, QuickAckDelegate quickAckBlock, int flags) {
        return sendRequest(object, completionBlock, null, quickAckBlock, null, flags, DEFAULT_DATACENTER_ID, ConnectionTypeGeneric, true);
    }

    public int sendRequest(final TLObject object, final RequestDelegate onComplete, final QuickAckDelegate onQuickAck, final WriteToSocketDelegate onWriteToSocket, final int flags, final int datacenterId, final int connectionType, final boolean immediate) {
        return sendRequest(object, onComplete, null, onQuickAck, onWriteToSocket, flags, datacenterId, connectionType, immediate);
    }

    public int sendRequestSync(final TLObject object, final RequestDelegate onComplete, final QuickAckDelegate onQuickAck, final WriteToSocketDelegate onWriteToSocket, final int flags, final int datacenterId, final int connectionType, final boolean immediate) {
        final int requestToken = lastRequestToken.getAndIncrement();
        final RequestDelegate callback = prepareRequestCallback(onComplete);
        sendRequestInternal(object, callback, null, onQuickAck, onWriteToSocket, flags, datacenterId, connectionType, immediate, requestToken);
        return requestToken;
    }

    public int sendRequest(final TLObject object, final RequestDelegate onComplete, final RequestDelegateTimestamp onCompleteTimestamp, final QuickAckDelegate onQuickAck, final WriteToSocketDelegate onWriteToSocket, final int flags, final int datacenterId, final int connectionType, final boolean immediate) {
        final int requestToken = lastRequestToken.getAndIncrement();
        final RequestDelegate callback = prepareRequestCallback(onComplete);
        try {
            if (!Utilities.stageQueue.postRunnable(() -> {
                sendRequestInternal(object, callback, onCompleteTimestamp, onQuickAck, onWriteToSocket, flags, datacenterId, connectionType, immediate, requestToken);
            })) {
                cancelManagedRequestCallback(callback);
            }
        } catch (RuntimeException e) {
            RequestCancellation cancellation = requestCancellation(callback);
            if (cancellation != null) cancellation.cancel();
            throw e;
        }
        return requestToken;
    }

    private static void completeCancelledDialogsRequest(TLObject request, RequestDelegate callback) {
        if (request instanceof TLRPC.TL_messages_getDialogs && callback != null) {
            TLRPC.TL_error error = new TLRPC.TL_error();
            error.code = -2000;
            error.text = "PLUGIN_REQUEST_CANCELLED";
            if (!Utilities.stageQueue.postRunnable(() -> callback.run(null, error))) {
                cancelManagedRequestCallback(callback);
            }
        } else {
            cancelManagedRequestCallback(callback);
        }
    }

    private interface ManagedResponseCallback {
        void run(TLObject response, TLRPC.TL_error error,
                app.nimarkogram.messenger.distribution.ClientPlugins.Lease producer);
    }

    private static final class RequestCancellation {
        final RequestDelegateWithCancellation callback;
        final AtomicBoolean completed = new AtomicBoolean();

        RequestCancellation(RequestDelegateWithCancellation callback) {
            this.callback = callback;
        }

        void cancel() {
            if (!completed.compareAndSet(false, true)) return;
            try {
                callback.onCancelled();
            } catch (Throwable t) {
                FileLog.e(t);
            }
        }
    }

    private static final class ManagedRequestDelegate implements RequestDelegate {
        final ManagedResponseCallback callback;
        final RequestDelegate owner;
        final RequestCancellation cancellation;

        ManagedRequestDelegate(ManagedResponseCallback callback,
                RequestDelegate owner,
                RequestCancellation cancellation) {
            this.callback = callback;
            this.owner = owner;
            this.cancellation = cancellation;
        }

        @Override
        public void run(TLObject response, TLRPC.TL_error error) {
            callback.run(response, error, null);
        }
    }

    private static RequestDelegate prepareRequestCallback(RequestDelegate callback) {
        if (!(callback instanceof RequestDelegateWithCancellation)) return callback;
        final RequestCancellation cancellation = new RequestCancellation((RequestDelegateWithCancellation) callback);
        return new ManagedRequestDelegate((response, error, producer) -> {
            if (cancellation.completed.compareAndSet(false, true)) {
                runManagedResponse(callback, response, error, producer);
            }
        }, managedRequestOwner(callback), cancellation);
    }

    private static RequestCancellation requestCancellation(RequestDelegate callback) {
        return callback instanceof ManagedRequestDelegate ? ((ManagedRequestDelegate) callback).cancellation : null;
    }

    private static void runManagedResponse(RequestDelegate callback, TLObject response,
            TLRPC.TL_error error, app.nimarkogram.messenger.distribution.ClientPlugins.Lease producer) {
        if (callback instanceof ManagedRequestDelegate) {
            ((ManagedRequestDelegate) callback).callback.run(response, error, producer);
        } else if (!app.nimarkogram.messenger.distribution.ClientPlugins.dispatchWithLease(callback, response, error, producer)) {
            callback.run(response, error);
        }
    }

    private static void runManagedResponseWithResources(RequestDelegate callback,
            TLObject response, TLRPC.TL_error error) {
        app.nimarkogram.messenger.distribution.ClientPlugins.Lease producer = response == null
                ? null : new app.nimarkogram.messenger.distribution.ClientPlugins.Lease(response);
        Throwable bodyFailure = null;
        try {
            runManagedResponse(callback, response, error, producer);
        } catch (Throwable failure) {
            bodyFailure = failure;
            throw failure;
        } finally {
            if (producer != null) producer.release(bodyFailure);
        }
    }

    private static RequestDelegate managedRequestOwner(RequestDelegate callback) {
        if (callback instanceof ManagedRequestDelegate) {
            return ((ManagedRequestDelegate) callback).owner;
        }
        return app.nimarkogram.messenger.distribution.ClientPlugins.requestOwner(callback);
    }

    private static void cancelManagedRequestCallback(RequestDelegate callback) {
        RequestDelegate owner = managedRequestOwner(callback);
        try {
            if (owner != null) app.nimarkogram.messenger.distribution.ClientPlugins.cancelOwner(owner);
        } finally {
            RequestCancellation cancellation = requestCancellation(callback);
            if (cancellation != null) cancellation.cancel();
        }
    }

    private void sendRequestInternal(TLObject objectIn, RequestDelegate onCompleteIn, RequestDelegateTimestamp onCompleteTimestamp, QuickAckDelegate onQuickAck, WriteToSocketDelegate onWriteToSocket, int flags, int datacenterId, int connectionType, boolean immediate, int requestToken) {
        TLObject hookedObject = objectIn;
        String requestName = "";
        if (org.telegram.messenger.BuildConfig.NIMARKO_PLAY) {
            if (objectIn == null) {
                completeCancelledDialogsRequest(null, onCompleteIn);
                return;
            }
        } else {
            try {
                requestName = objectIn != null ? objectIn.getClass().getSimpleName() : "";
                TLObject pre = app.nimarkogram.messenger.distribution.ClientPlugins
                        .executePreRequestHook(requestName, currentAccount, objectIn);
                if (pre == null) {
                    completeCancelledDialogsRequest(objectIn, onCompleteIn);
                    return;
                }
                hookedObject = pre;
            } catch (Throwable t) {
                FileLog.e("nimarko: pre-request hook threw", t);
            }
        }
        final RequestDelegate userOnComplete = onCompleteIn;
        final String finalRequestName = requestName;
        if (hookedObject != objectIn && ScopedPostRequests.isBound(objectIn)
                || ScopedPostRequests.normalize(currentAccount, objectIn) == null
                || hookedObject != objectIn && ScopedPostRequests.normalize(currentAccount, hookedObject) == null) {
            TLRPC.TL_error error = new TLRPC.TL_error();
            error.code = -400;
            error.text = "LOCAL_FEED_SOURCE_CHANGED";
            if (onCompleteIn != null) runManagedResponseWithResources(onCompleteIn, null, error);
            else if (onCompleteTimestamp != null) onCompleteTimestamp.run(null, error, 0);
            return;
        }
        final TLObject object = hookedObject;
        final RequestDelegate releaseOwner = managedRequestOwner(userOnComplete);
        final RequestCancellation cancellation = requestCancellation(userOnComplete);
        final ManagedResponseCallback postHookCallback = (userOnComplete == null) ? null : (response, error, producer) -> {
            if (org.telegram.messenger.BuildConfig.NIMARKO_PLAY) {
                runManagedResponse(userOnComplete, response, error, producer);
                return;
            }
            try {
                app.nimarkogram.messenger.distribution.ClientPlugins.Post post =
                        app.nimarkogram.messenger.distribution.ClientPlugins
                                .executePostRequestHook(finalRequestName, currentAccount, response, error);
                if (post != null) {
                    response = post.response;
                    error = post.error;
                } else {
                    completeCancelledDialogsRequest(objectIn, userOnComplete);
                    return;
                }
            } catch (Throwable t) {
                FileLog.e("nimarko: post-request hook threw", t);
            }
            runManagedResponse(userOnComplete, response, error, producer);
        };
        final RequestDelegate onComplete = userOnComplete == null ? null
                : releaseOwner == null && cancellation == null ? (response, error) -> postHookCallback.run(response, error, null)
                : new ManagedRequestDelegate(postHookCallback, releaseOwner, cancellation);
        NativeByteBuffer buffer = null;
        boolean submitted = false;
        RequestCallbacks registeredCallbacks = null;
        try {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("send request " + object + " with token = " + requestToken);
            }
            buffer = new NativeByteBuffer(object.getObjectSize());
            object.serializeToStream(buffer);
            object.freeResources();

            long startRequestTime = 0;
            if (BuildVars.DEBUG_PRIVATE_VERSION && BuildVars.LOGS_ENABLED || (connectionType & ConnectionTypeDownload) != 0) {
                startRequestTime = System.currentTimeMillis();
            }
            long finalStartRequestTime = startRequestTime;
            registeredCallbacks = listen(requestToken, (response, errorCode, errorText, networkType, timestamp, requestMsgId, dcId) -> {
                try {
                    TLObject resp = null;
                    TLRPC.TL_error error = null;
                    int responseSize = 0;
                    if (response != 0) {
                        NativeByteBuffer buff = NativeByteBuffer.wrap(response);
                        buff.setDataSourceType(TLDataSourceType.NETWORK);
                        buff.reused = true;
                        responseSize = buff.limit();
                        try {
                            int magic = buff.readInt32(true);
                            resp = object.deserializeResponse(buff, magic, true);
                        } catch (Exception e2) {
                            boolean downloadConn = (connectionType & ConnectionTypeDownload) != 0;
                            if (object instanceof TLRPC.TL_messages_getPeerDialogs || object instanceof TLRPC.TL_messages_getDialogUnreadMarks) {
                                FileLog.e("Unable to deserialize dialog state", e2);
                            } else if (BuildVars.DEBUG_PRIVATE_VERSION && !downloadConn) {
                                throw e2;
                            } else if (downloadConn) {
                                FileLog.e("Unable to deserialize download response", e2);
                            } else {
                                FileLog.fatal(e2);
                            }
                            error = new TLRPC.TL_error();
                            error.code = ERROR_RESPONSE_DESERIALIZATION_FAILED;
                            error.text = RESPONSE_DESERIALIZATION_FAILED;
                        }
                    } else if (errorText != null) {
                        error = new TLRPC.TL_error();
                        error.code = errorCode;
                        error.text = errorText;
                        if (BuildVars.LOGS_ENABLED && error.code != -2000) {
                            FileLog.e(object + " got error " + error.code + " " + error.text);
                        }
                        if (app.nimarkogram.messenger.AppConfig.showRPCErrors && error.code != -2000) {
                            final int dbgCode = error.code;
                            final String dbgText = error.text;
                            final String dbgObj = object.toString();
                            AndroidUtilities.runOnUIThread(() -> {
                                try {
                                    android.widget.Toast.makeText(
                                            ApplicationLoader.applicationContext,
                                            dbgObj + ": " + dbgCode + " " + dbgText,
                                            android.widget.Toast.LENGTH_SHORT
                                    ).show();
                                } catch (Throwable ignored) {}
                            });
                        }
                    }
                    if ((connectionType & ConnectionTypeDownload) != 0 && VideoPlayer.activePlayers.isEmpty()) {
                        long ping_time = native_getCurrentPingTime(currentAccount);
                        final long size = responseSize;
                        final long delta = Math.max(0, (System.currentTimeMillis() - finalStartRequestTime) - ping_time);
                        DefaultBandwidthMeter.getSingletonInstance(ApplicationLoader.applicationContext).onTransfer(size, delta);
                    }
                    if (BuildVars.DEBUG_PRIVATE_VERSION && !getUserConfig().isClientActivated() && error != null && error.code == 400 && Objects.equals(error.text, "CONNECTION_NOT_INITED")) {
                        if (BuildVars.LOGS_ENABLED) {
                            FileLog.d("Cleanup keys for " + currentAccount + " because of CONNECTION_NOT_INITED");
                        }
                        cleanup(true);
                        sendRequest(object, onComplete, onCompleteTimestamp, onQuickAck, onWriteToSocket, flags, datacenterId, connectionType, immediate);
                        return;
                    }
                    if (resp != null) {
                        resp.networkType = networkType;
                    }
                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("java received " + resp + (error != null ? " error = " + error : "") + " messageId = 0x" + Long.toHexString(requestMsgId));
                        FileLog.dumpResponseAndRequest(currentAccount, object, resp, error, requestMsgId, finalStartRequestTime, requestToken);
                    }
                    final TLObject finalResponse = resp;
                    final TLRPC.TL_error finalError = error;
                    if (!Utilities.stageQueue.postRunnable(() -> {
                        if (onComplete != null && releaseOwner != null) {
                            runManagedResponseWithResources(onComplete, finalResponse, finalError);
                            return;
                        }
                        if (onComplete != null) {
                            onComplete.run(finalResponse, finalError);
                        } else if (onCompleteTimestamp != null) {
                            onCompleteTimestamp.run(finalResponse, finalError, timestamp);
                        } else if (finalResponse instanceof TLRPC.Updates) {
                            KeepAliveJob.finishJob();
                            AccountInstance.getInstance(currentAccount).getMessagesController().processUpdates((TLRPC.Updates) finalResponse, false);
                        }
                        if (finalResponse != null) {
                            finalResponse.freeResources();
                        }
                    })) {
                        try {
                            cancelManagedRequestCallback(onComplete);
                        } finally {
                            if (finalResponse != null) {
                                finalResponse.freeResources();
                            }
                        }
                    }
                } catch (Exception e) {
                    cancelManagedRequestCallback(onComplete);
                    FileLog.e(e);
                }
            }, onQuickAck, onWriteToSocket, releaseOwner, cancellation);
            int downloadSize = 0;
            if ((flags & RequestFlagDownloadByteBudget) != 0 && (connectionType & 0xffff) == ConnectionTypeDownload) {
                if (object instanceof TLRPC.TL_upload_getFile) {
                    downloadSize = ((TLRPC.TL_upload_getFile) object).limit;
                } else if (object instanceof TLRPC.TL_upload_getWebFile) {
                    downloadSize = ((TLRPC.TL_upload_getWebFile) object).limit;
                } else if (object instanceof TLRPC.TL_upload_getCdnFile) {
                    downloadSize = ((TLRPC.TL_upload_getCdnFile) object).limit;
                }
            }
            native_sendRequest(currentAccount, buffer.address, flags, datacenterId, connectionType, immediate, requestToken, downloadSize);
            submitted = true;
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            if (!submitted) {
                if (registeredCallbacks == null
                        || requestCallbacks.remove(requestToken, registeredCallbacks)) {
                    cancelManagedRequestCallback(onCompleteIn);
                }
                if (buffer != null) {
                    buffer.reuse();
                }
            }
        }
    }

    private final ConcurrentHashMap<Integer, RequestCallbacks> requestCallbacks = new ConcurrentHashMap<>();
    private static final class RequestCallbacks {
        public final RequestDelegateInternal onComplete;
        public final QuickAckDelegate onQuickAck;
        public final WriteToSocketDelegate onWriteToSocket;
        public final RequestDelegate releaseOwner;
        public final RequestCancellation cancellation;
        public volatile Runnable onCancelled;
        public RequestCallbacks(RequestDelegateInternal onComplete, QuickAckDelegate onQuickAck, WriteToSocketDelegate onWriteToSocket,
                RequestDelegate releaseOwner, RequestCancellation cancellation) {
            this.onComplete = onComplete;
            this.onQuickAck = onQuickAck;
            this.onWriteToSocket = onWriteToSocket;
            this.releaseOwner = releaseOwner;
            this.cancellation = cancellation;
        }
    }

    private RequestCallbacks listen(int requestToken, RequestDelegateInternal onComplete, QuickAckDelegate onQuickAck, WriteToSocketDelegate onWriteToSocket,
            RequestDelegate releaseOwner, RequestCancellation cancellation) {
        RequestCallbacks callbacks = new RequestCallbacks(onComplete, onQuickAck, onWriteToSocket, releaseOwner, cancellation);
        requestCallbacks.put(requestToken, callbacks);
//        FileLog.d("{rc} listen(" + currentAccount + ", " + requestToken + "): " + requestCallbacks.size() + " requests' callbacks");
        return callbacks;
    }

    private void listenCancel(int requestToken, Runnable onCancelled) {
        RequestCallbacks callbacks = requestCallbacks.get(requestToken);
        if (callbacks != null) {
            callbacks.onCancelled = onCancelled;
//            FileLog.d("{rc} listenCancel(" + currentAccount + ", " + requestToken + "): " + requestCallbacks.size() + " requests' callbacks");
        } else {
//            FileLog.d("{rc} listenCancel(" + currentAccount + ", " + requestToken + "): callback not found, " + requestCallbacks.size() + " requests' callbacks");
        }
    }

    public static void onRequestClear(int currentAccount, int requestToken, boolean cancelled) {
        ConnectionsManager connectionsManager = getInstance(currentAccount);
        if (connectionsManager == null) return;
        RequestCallbacks callbacks = connectionsManager.requestCallbacks.remove(requestToken);
        if (callbacks != null) {
            try {
                if (callbacks.releaseOwner != null) {
                    app.nimarkogram.messenger.distribution.ClientPlugins.cancelOwner(callbacks.releaseOwner);
                }
            } finally {
                try {
                    if (callbacks.cancellation != null) callbacks.cancellation.cancel();
                } finally {
                    if (cancelled && callbacks.onCancelled != null) {
                        callbacks.onCancelled.run();
                    }
                }
            }
        }
    }

    public static void onRequestComplete(int currentAccount, int requestToken, long response, int errorCode, String errorText, int networkType, long timestamp, long requestMsgId, int dcId) {
        ConnectionsManager connectionsManager = getInstance(currentAccount);
        if (connectionsManager == null) return;
        RequestCallbacks callbacks = connectionsManager.requestCallbacks.remove(requestToken);
        if (callbacks != null) {
            if (callbacks.onComplete != null) {
                callbacks.onComplete.run(response, errorCode, errorText, networkType, timestamp, requestMsgId, dcId);
            }
//            FileLog.d("{rc} onRequestComplete(" + currentAccount + ", " + requestToken + "): found request " + requestToken + ", " + connectionsManager.requestCallbacks.size() + " requests' callbacks");
        } else {
//            FileLog.d("{rc} onRequestComplete(" + currentAccount + ", " + requestToken + "): not found request " + requestToken + "! " + connectionsManager.requestCallbacks.size() + " requests' callbacks");
        }
    }

    public static void onRequestQuickAck(int currentAccount, int requestToken) {
        ConnectionsManager connectionsManager = getInstance(currentAccount);
        if (connectionsManager == null) return;
        RequestCallbacks callbacks = connectionsManager.requestCallbacks.get(requestToken);
        if (callbacks != null) {
            if (callbacks.onQuickAck != null) {
                callbacks.onQuickAck.run();
            }
//            FileLog.d("{rc} onRequestQuickAck(" + currentAccount + ", " + requestToken + "): found request " + requestToken + ", " + connectionsManager.requestCallbacks.size() + " requests' callbacks");
        } else {
//            FileLog.d("{rc} onRequestQuickAck(" + currentAccount + ", " + requestToken + "): not found request " + requestToken + "! " + connectionsManager.requestCallbacks.size() + " requests' callbacks");
        }
    }

    public static void onRequestWriteToSocket(int currentAccount, int requestToken) {
        ConnectionsManager connectionsManager = getInstance(currentAccount);
        if (connectionsManager == null) return;
        RequestCallbacks callbacks = connectionsManager.requestCallbacks.get(requestToken);
        if (callbacks != null) {
            if (callbacks.onWriteToSocket != null) {
                callbacks.onWriteToSocket.run();
            }
//            FileLog.d("{rc} onRequestWriteToSocket(" + currentAccount + ", " + requestToken + "): found request " + requestToken + ", " + connectionsManager.requestCallbacks.size() + " requests' callbacks");
        } else {
//            FileLog.d("{rc} onRequestWriteToSocket(" + currentAccount + ", " + requestToken + "): not found request " + requestToken + "! " + connectionsManager.requestCallbacks.size() + " requests' callbacks");
        }
    }

    public void cancelRequest(int token, boolean notifyServer) {
        cancelRequest(token, notifyServer, null);
    }

    public void cancelRequest(int token, boolean notifyServer, Runnable onCancelled) {
        Utilities.stageQueue.postRunnable(() -> {
            if (onCancelled != null) {
                listenCancel(token, () -> {
                    Utilities.stageQueue.postRunnable(onCancelled);
                });
            }
            native_cancelRequest(currentAccount, token, notifyServer);
        });
    }

    public void cleanup(boolean resetKeys) {
        native_cleanUp(currentAccount, resetKeys);
    }

    public void cancelRequestsForGuid(int guid) {
        Utilities.stageQueue.postRunnable(() -> {
            native_cancelRequestsForGuid(currentAccount, guid);
        });
    }

    public void bindRequestToGuid(int requestToken, int guid) {
        if (guid == 0) {
            return;
        }
        native_bindRequestToGuid(currentAccount, requestToken, guid);
    }

    public void applyDatacenterAddress(int datacenterId, String ipAddress, int port) {
        native_applyDatacenterAddress(currentAccount, datacenterId, ipAddress, port);
    }

    public int getConnectionState() {
        if (connectionState == ConnectionStateConnected && isUpdating) {
            return ConnectionStateUpdating;
        }
        return connectionState;
    }

    public void setUserId(long id) {
        native_setUserId(currentAccount, id);
    }

    public void checkConnection() {
        final long initEpoch, requestEpoch;
        synchronized (IpStrategyCoordinator.PUBLICATION_LOCK) {
            initEpoch = nativeInitEpoch;
            requestEpoch = connectionUpdateEpoch.incrementAndGet();
        }
        IpStrategyCoordinator.request(this, initEpoch, requestEpoch);
    }

    public void setPushConnectionEnabled(boolean value) {
        native_setPushConnectionEnabled(currentAccount, value);
    }

    public void init(int version, int layer, int apiId, String deviceModel, String systemVersion, String appVersion, String langCode, String systemLangCode, String configPath, String logPath, String regId, String cFingerprint, int timezoneOffset, long userId, boolean userPremium, boolean enablePushConnection) {
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE);
        final ProxySettings proxySettings = ProxySettings.fromSharedPreferences(preferences);
        if (preferences.getBoolean("proxy_enabled", false) && proxySettings.isValid()) {
            if (proxySettings.getType() == ProxySettings.Type.WEB) {
                int localPort = WebProxyTransport.start(proxySettings.getAddress(), proxySettings.getSecret());
                native_setProxySettings(currentAccount, "127.0.0.1", localPort != 0 ? localPort : 9, "", "",
                        proxySettings.getSecret());
            } else {
                native_setProxySettings(currentAccount, proxySettings.getAddress(), proxySettings.getPort(),
                        proxySettings.getUser(), proxySettings.getPassword(), proxySettings.getSecret());
            }
        }
        String installer = getProcessInstaller();
        String packageId = "";
        try {
            packageId = ApplicationLoader.applicationContext.getPackageName();
        } catch (Throwable ignore) {

        }
        if (packageId == null) {
            packageId = "";
        }

        native_setRustEngine(currentAccount, isMtprotoEngineEnabled(currentAccount));
        synchronized (IpStrategyCoordinator.PUBLICATION_LOCK) {
            nativeInitialized = false;
            ipAppliedOnline = false;
            nativeInitEpoch = NATIVE_INIT_EPOCHS.incrementAndGet(currentAccount);
        }
        lastNetworkType = ApplicationLoader.getCurrentNetworkType();
        native_init(currentAccount, version, layer, apiId, deviceModel, systemVersion, appVersion, langCode, systemLangCode, configPath, logPath, regId, cFingerprint, installer, packageId, timezoneOffset, userId, userPremium, enablePushConnection, false, lastNetworkType, SharedConfig.getNetworkPerformanceClass());
        synchronized (IpStrategyCoordinator.PUBLICATION_LOCK) {
            nativeInitialized = nativeInitEpoch == NATIVE_INIT_EPOCHS.get(currentAccount);
        }
        WebProxyChecks.onInitChanged(currentAccount);
        checkConnection();
        dispatchInitializationListener(currentAccount);
    }

    private static boolean isMtprotoEngineEnabled(int account) {
        return org.telegram.messenger.AppGlobalConfig.mtprotoEngineAtStart(account);
    }

    public static void setLangCode(String langCode) {
        langCode = langCode.replace('_', '-').toLowerCase();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            native_setLangCode(a, langCode);
        }
    }

    public static void setRegId(String regId, @PushListenerController.PushType int type, String status) {
        String pushString = regId;
        if (!TextUtils.isEmpty(pushString) && type == PushListenerController.PUSH_TYPE_HUAWEI) {
            pushString = "huawei://" + pushString;
        }
        if (TextUtils.isEmpty(pushString) && !TextUtils.isEmpty(status)) {
            pushString = status;
        }
        if (TextUtils.isEmpty(pushString)) {
            String tag = type == PushListenerController.PUSH_TYPE_FIREBASE ? "FIREBASE" : "HUAWEI";
            pushString = SharedConfig.pushStringStatus = "__" + tag + "_GENERATING_SINCE_" + getInstance(0).getCurrentTime() + "__";
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            native_setRegId(a, pushString);
        }
    }

    public static void setSystemLangCode(String langCode) {
        langCode = langCode.replace('_', '-').toLowerCase();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            native_setSystemLangCode(a, langCode);
        }
    }

    public void switchBackend(boolean restart) {
        SharedPreferences preferences = MessagesController.getGlobalMainSettings();
        preferences.edit().remove("language_showed2").commit();
        native_switchBackend(currentAccount, restart);
    }

    public boolean isTestBackend() {
        return native_isTestBackend(currentAccount) != 0;
    }

    public void resumeNetworkMaybe() {
        native_resumeNetwork(currentAccount, true);
    }

    public void updateDcSettings() {
        native_updateDcSettings(currentAccount);
    }

    public void setDefaultDatacenterId(int dcId) {
        native_moveDatacenter(currentAccount, dcId);
    }

    public long getPauseTime() {
        return lastPauseTime;
    }

    public long checkProxy(String address, int port, String username, String password, String secret, RequestTimeDelegate requestTimeDelegate) {
        return checkProxy(legacyProxySettings(address, port, username, password, secret), requestTimeDelegate);
    }

    private static ProxySettings legacyProxySettings(String address, int port, String username, String password, String secret) {
        return ProxySettings.builder()
                .setType(TextUtils.isEmpty(secret) ? ProxySettings.Type.SOCKS5 : ProxySettings.Type.MTPROTO)
                .setAddress(address).setPort(port).setUser(username).setPassword(password).setSecret(secret)
                .build();
    }

    public long checkProxy(ProxySettings settings, RequestTimeDelegate requestTimeDelegate) {
        if (settings == null || !settings.isValid()) {
            return 0;
        }
        if (settings.getType() == ProxySettings.Type.WEB) {
            if (requestTimeDelegate != null) WebProxyChecks.enqueue(this, nativeInitEpoch, settings, requestTimeDelegate);
            return 0;
        }

        return native_checkProxy(currentAccount, settings.getAddress(), settings.getPort(), settings.getUser(), settings.getPassword(), settings.getSecret(), requestTimeDelegate);
    }

    private static final class WebProxyChecks {
        private static final int MAX_PENDING = 64;
        private static final ArrayDeque<WebCheck> pending = new ArrayDeque<>();
        private static WebCheck active;
        private static boolean pumpQueued;
        private static final Runnable PUMP = () -> { pumpQueued = false; pump(); };

        private static final class WebCheck {
            final ConnectionsManager manager;
            final long initEpoch;
            final ProxySettings settings;
            final String secret;
            final RequestTimeDelegate delegate;
            long networkGeneration;
            boolean userDone, testerDone;
            WebCheck(ConnectionsManager manager, long initEpoch, ProxySettings settings, RequestTimeDelegate delegate) {
                this.manager = manager;
                this.initEpoch = initEpoch;
                this.settings = settings;
                this.secret = settings.getSecret();
                this.delegate = delegate;
            }
            boolean currentInit() {
                return manager.nativeInitEpoch == initEpoch
                        && NATIVE_INIT_EPOCHS.get(manager.currentAccount) == initEpoch;
            }
        }

        static void enqueue(ConnectionsManager manager, long initEpoch, ProxySettings settings, RequestTimeDelegate delegate) {
            IpStrategyCoordinator.UI.post(() -> {
                WebCheck request = new WebCheck(manager, initEpoch, settings, delegate);
                if (!request.currentInit() || pending.size() + (active == null ? 0 : 1) >= MAX_PENDING) {
                    request.userDone = true;
                    delegate.run(-1);
                    return;
                }
                pending.addLast(request);
                schedulePump();
            });
        }

        static void schedulePump() {
            if (active == null && !pending.isEmpty() && !pumpQueued) {
                pumpQueued = true;
                IpStrategyCoordinator.UI.post(PUMP);
            }
        }

        static void onInitChanged(int account) {
            IpStrategyCoordinator.UI.post(() -> {
                ArrayList<WebCheck> retired = new ArrayList<>();
                for (java.util.Iterator<WebCheck> it = pending.iterator(); it.hasNext();) {
                    WebCheck request = it.next();
                    if (request.manager.currentAccount == account && !request.currentInit()) {
                        it.remove();
                        request.userDone = true;
                        retired.add(request);
                    }
                }
                if (active != null && active.manager.currentAccount == account && !active.currentInit() && !active.userDone) {
                    active.userDone = true;
                    retired.add(active);
                }
                schedulePump();
                for (WebCheck request : retired) request.delegate.run(-1);
            });
        }

        private static void pump() {
            if (active != null) return;
            IpStrategyCoordinator.observeNetwork();
            ArrayList<WebCheck> retired = new ArrayList<>();
            for (java.util.Iterator<WebCheck> it = pending.iterator(); it.hasNext();) {
                WebCheck request = it.next();
                if (!request.currentInit()) {
                    it.remove();
                    request.userDone = true;
                    retired.add(request);
                }
            }
            if (!retired.isEmpty()) {
                schedulePump();
                for (WebCheck request : retired) request.delegate.run(-1);
                return;
            }
            WebCheck selected = null;
            for (WebCheck request : pending) {
                if (IpStrategyCoordinator.proxyReady(request.manager, request.initEpoch)) { selected = request; break; }
            }
            if (selected == null) return;
            final WebCheck request = selected;
            synchronized (IpStrategyCoordinator.PUBLICATION_LOCK) {
                if (!request.currentInit() || !IpStrategyCoordinator.proxyReadyLocked(request.manager, request.initEpoch)) return;
                request.networkGeneration = IpStrategyCoordinator.generation.get();
                pending.remove(request);
                active = request;
            }
            WebProxyConnectionTester.getInstance().checkProxy(request.settings,
                    time -> complete(request, time),
                    (settings, port, callback) -> submitPort(request, settings, port, callback));
        }

        private static void submitPort(WebCheck request, ProxySettings settings, int port, RequestTimeDelegate callback) {
            IpStrategyCoordinator.observeNetwork();
            RequestTimeDelegate result = time -> IpStrategyCoordinator.UI.post(() -> {
                if (active == request && !request.testerDone) {
                    callback.run(request.userDone || !request.currentInit() ? -1 : time);
                }
            });
            boolean submitted = false;
            synchronized (IpStrategyCoordinator.PUBLICATION_LOCK) {
                if (active == request && !request.userDone && !request.testerDone && settings == request.settings && port > 0
                        && request.currentInit() && request.networkGeneration == IpStrategyCoordinator.generation.get()
                        && IpStrategyCoordinator.proxyReadyLocked(request.manager, request.initEpoch)) {
                    native_checkProxy(request.manager.currentAccount, "127.0.0.1", port, "", "", request.secret, result);
                    submitted = true;
                }
            }
            if (!submitted) callback.run(-1);
        }

        private static void complete(WebCheck request, long time) {
            if (active != request || request.testerDone) return;
            request.testerDone = true;
            active = null;
            boolean deliver = !request.userDone;
            request.userDone = true;
            long result = request.currentInit() && request.networkGeneration == IpStrategyCoordinator.generation.get() ? time : -1;
            schedulePump();
            if (deliver) request.delegate.run(result);
        }
    }

    public void setAppPaused(final boolean value, final boolean byScreenState) {
        if (!byScreenState) {
            appPaused = value;
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("app paused = " + value);
            }
            if (value) {
                appResumeCount--;
            } else {
                appResumeCount++;
            }
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("app resume count " + appResumeCount);
            }
            if (appResumeCount < 0) {
                appResumeCount = 0;
            }
        }
        if (appResumeCount == 0) {
            if (lastPauseTime == 0) {
                lastPauseTime = System.currentTimeMillis();
            }
            native_pauseNetwork(currentAccount);
        } else {
            if (appPaused) {
                return;
            }
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("reset app pause time");
            }
            if (lastPauseTime != 0 && System.currentTimeMillis() - lastPauseTime > 5000) {
                getContactsController().checkContacts();
            }
            lastPauseTime = 0;
            native_resumeNetwork(currentAccount, false);
        }
    }

    @Keep
    public static void onUnparsedMessageReceived(long address, final int currentAccount, long messageId) {
        try {
            NativeByteBuffer buff = NativeByteBuffer.wrap(address);
            buff.setDataSourceType(TLDataSourceType.NETWORK);
            buff.reused = true;
            int constructor = buff.readInt32(true);
            final TLRPC.Updates message = TLRPC.Updates.TLdeserialize(buff, constructor, true);
            FileLog.dumpUnparsedMessage(message, messageId, currentAccount);
            if (message != null) {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("java received " + message);
                }
                KeepAliveJob.finishJob();
                Utilities.stageQueue.postRunnable(() -> AccountInstance.getInstance(currentAccount).getMessagesController().processUpdates((TLRPC.Updates) message, false));
            } else {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d(String.format("java received unknown constructor 0x%x", constructor));
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void onUpdate(final int currentAccount) {
        dispatchInitializationListener(currentAccount);
        Utilities.stageQueue.postRunnable(() -> AccountInstance.getInstance(currentAccount).getMessagesController().updateTimerProc());
    }

    public static void onSessionCreated(final int currentAccount) {
        Utilities.stageQueue.postRunnable(() -> AccountInstance.getInstance(currentAccount).getMessagesController().getDifference());
    }

    public static void onConnectionStateChanged(final int state, final int currentAccount) {
        AndroidUtilities.runOnUIThread(() -> {
            getInstance(currentAccount).connectionState = state;
            FeedReports.connectionChanged(currentAccount, state);
            AccountInstance.getInstance(currentAccount).getNotificationCenter().postNotificationName(NotificationCenter.didUpdateConnectionState);
        });
    }

    public static void onLogout(final int currentAccount) {
        if (currentAccount < 0 || currentAccount >= UserConfig.MAX_ACCOUNT_COUNT) {
            return;
        }
        final long loginSession = InAppNotifications.session(currentAccount);
        final long userId = UserConfig.getInstance(currentAccount).getClientUserId();
        onLogout(currentAccount, userId, loginSession);
    }

    public static void onLogout(final int currentAccount, final long userId, final long loginSession) {
        if (userId == 0) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (InAppNotifications.isCurrent(currentAccount, userId, loginSession)) {
                AccountInstance.getInstance(currentAccount).getMessagesController().performLogout(0);
            }
        });
    }

    public static int getInitFlags() {
        int flags = 0;
        EmuDetector detector = EmuDetector.with(ApplicationLoader.applicationContext);
        if (detector.detect()) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("detected emu");
            }
            flags |= 1024;
        }
        return flags;
    }

    public static void onBytesSent(int amount, int networkType, final int currentAccount) {
        try {
            AccountInstance.getInstance(currentAccount).getStatsController().incrementSentBytesCount(networkType, StatsController.TYPE_TOTAL, amount);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void onRequestNewServerIpAndPort(final int second, final int currentAccount) {
        Utilities.globalQueue.postRunnable(() -> {
            boolean networkOnline = ApplicationLoader.isNetworkOnline();
            Utilities.stageQueue.postRunnable(() -> {
                FileLog.d("13. currentTask == " + currentTask);
                if (currentTask != null || second == 0 && Math.abs(lastDnsRequestTime - System.currentTimeMillis()) < 10000 || !networkOnline) {
                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("don't start task, current task = " + currentTask + " next task = " + second + " time diff = " + Math.abs(lastDnsRequestTime - System.currentTimeMillis()) + " network = " + ApplicationLoader.isNetworkOnline());
                    }
                    return;
                }
                lastDnsRequestTime = System.currentTimeMillis();
                if (second == 2) {
                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("start mozilla txt task");
                    }
                    MozillaDnsLoadTask task = new MozillaDnsLoadTask(currentAccount);
                    task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, null, null, null);
                    FileLog.d("9. currentTask = mozilla");
                    currentTask = task;
                } else {
                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("start google txt task");
                    }
                    GoogleDnsLoadTask task = new GoogleDnsLoadTask(currentAccount);
                    task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, null, null, null);
                    FileLog.d("11. currentTask = dnstxt");
                    currentTask = task;
                }
            });
        });
    }

    public static void onProxyError() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needShowAlert, 3));
    }

    public static void getHostByName(String hostName, long address) {
        AndroidUtilities.runOnUIThread(() -> {
            ResolvedDomain resolvedDomain = dnsCache.get(hostName);
            if (resolvedDomain != null && SystemClock.elapsedRealtime() - resolvedDomain.ttl < 5 * 60 * 1000) {
                native_onHostNameResolved(hostName, address, resolvedDomain.getAddress());
            } else {
                ResolveHostByNameTask task = resolvingHostnameTasks.get(hostName);
                if (task == null) {
                    task = new ResolveHostByNameTask(hostName);
                    try {
                        task.executeOnExecutor(DNS_THREAD_POOL_EXECUTOR, null, null, null);
                    } catch (Throwable e) {
                        FileLog.e(e);
                        native_onHostNameResolved(hostName, address, "");
                        return;
                    }
                    resolvingHostnameTasks.put(hostName, task);
                }
                task.addAddress(address);
            }
        });
    }

    public static void onBytesReceived(int amount, int networkType, final int currentAccount) {
        try {
            StatsController.getInstance(currentAccount).incrementReceivedBytesCount(networkType, StatsController.TYPE_TOTAL, amount);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void onUpdateConfig(long address, final int currentAccount) {
        try {
            NativeByteBuffer buff = NativeByteBuffer.wrap(address);
            buff.reused = true;
            final TLRPC.TL_config message = TLRPC.TL_config.TLdeserialize(buff, buff.readInt32(true), true);
            if (message != null) {
                Utilities.stageQueue.postRunnable(() -> AccountInstance.getInstance(currentAccount).getMessagesController().updateConfig(message));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void onInternalPushReceived(final int currentAccount) {
        KeepAliveJob.startJob();
    }

    private static final ThreadLocal<ProxySettings> proxySettingsDispatch = new ThreadLocal<>();

    public static void setProxySettings(boolean enabled, String address, int port, String username, String password, String secret) {
        ProxySettings original = proxySettingsDispatch.get();
        proxySettingsDispatch.remove();
        ProxySettings settings = original != null
                && java.util.Objects.equals(address, original.getAddress()) && port == original.getPort()
                && java.util.Objects.equals(username, original.getUser())
                && java.util.Objects.equals(password, original.getPassword())
                && java.util.Objects.equals(secret, original.getSecret())
                ? original : legacyProxySettings(address, port, username, password, secret);
        try {
            applyProxySettings(enabled, settings);
        } finally {
            if (original != null) proxySettingsDispatch.set(original);
        }
    }

    public static void setProxySettings(boolean enabled, ProxySettings settings) {
        ProxySettings previous = proxySettingsDispatch.get();
        ProxySettings value = settings != null ? settings : ProxySettings.EMPTY;
        proxySettingsDispatch.set(value);
        try {
            setProxySettings(enabled, value.getAddress(), value.getPort(), value.getUser(),
                    value.getPassword(), value.getSecret());
        } finally {
            if (previous == null) proxySettingsDispatch.remove();
            else proxySettingsDispatch.set(previous);
        }
    }

    private static void applyProxySettings(boolean enabled, ProxySettings settings) {
        String address = "";
        int port = 0;
        String username = "";
        String password = "";
        String secret = "";

        if (enabled && settings != null && settings.isValid()) {
            address = settings.getAddress();
            port = settings.getPort();
            username = settings.getUser();
            password = settings.getPassword();
            secret = settings.getSecret();

            if (settings.getType() == ProxySettings.Type.WEB) {
                int localPort = WebProxyTransport.start(address, secret);
                address = "127.0.0.1";
                port = localPort != 0 ? localPort : 9;
                username = "";
                password = "";
            } else {
                WebProxyTransport.stop();
            }
        } else {
            WebProxyTransport.stop();
        }

        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (enabled && settings != null && settings.isValid()) {
                native_setProxySettings(a, address, port, username, password, secret);
            } else {
                native_setProxySettings(a, "", 1080, "", "", "");
            }
            AccountInstance accountInstance = AccountInstance.getInstance(a);
            if (accountInstance.getUserConfig().isClientActivated()) {
                accountInstance.getMessagesController().checkPromoInfo(true);
            }
        }
    }

    public static native void native_switchBackend(int currentAccount, boolean restart);
    public static native int native_isTestBackend(int currentAccount);
    public static native void native_pauseNetwork(int currentAccount);
    public static native void native_setIpStrategy(int currentAccount, byte value);
    public static native void native_updateDcSettings(int currentAccount);
    public static native void native_moveDatacenter(int currentAccount, int datacenterId);
    public static native void native_setNetworkAvailable(int currentAccount, boolean value, int networkType, boolean slow);
    public static native void native_resumeNetwork(int currentAccount, boolean partial);
    public static native long native_getCurrentTimeMillis(int currentAccount);
    public static native int native_getCurrentTime(int currentAccount);
    public static native int native_getCurrentPingTime(int currentAccount);
    public static native int native_getCurrentMainPingTime(int currentAccount);
    public static native int native_getCurrentDatacenterId(int currentAccount);
    public static native long native_getCurrentAuthKeyId(int currentAccount);
    public static native int native_getTimeDifference(int currentAccount);
    public static native void native_sendRequest(int currentAccount, long object, int flags, int datacenterId, int connectionType, boolean immediate, int requestToken, int downloadSize);
    public static native void native_cancelRequest(int currentAccount, int token, boolean notifyServer);
    public static native void native_cleanUp(int currentAccount, boolean resetKeys);
    public static native void native_cancelRequestsForGuid(int currentAccount, int guid);
    public static native void native_bindRequestToGuid(int currentAccount, int requestToken, int guid);
    public static native void native_applyDatacenterAddress(int currentAccount, int datacenterId, String ipAddress, int port);
    public static native int native_getConnectionState(int currentAccount);
    public static native void native_setUserId(int currentAccount, long id);
    public static native void native_init(int currentAccount, int version, int layer, int apiId, String deviceModel, String systemVersion, String appVersion, String langCode, String systemLangCode, String configPath, String logPath, String regId, String cFingerprint, String installer, String packageId, int timezoneOffset, long userId, boolean userPremium, boolean enablePushConnection, boolean hasNetwork, int networkType, int performanceClass);
    public static native void native_setProxySettings(int currentAccount, String address, int port, String username, String password, String secret);
    public static native void native_setLangCode(int currentAccount, String langCode);
    public static native void native_setRegId(int currentAccount, String regId);
    public static native void native_setSystemLangCode(int currentAccount, String langCode);
    public static native void native_setJava(boolean useJavaByteBuffers);
    public static native void native_setRustEngine(int currentAccount, boolean value);
    public static native void native_setPushConnectionEnabled(int currentAccount, boolean value);
    public static native void native_applyDnsConfig(int currentAccount, long address, String phone, int date);
    public static native long native_checkProxy(int currentAccount, String address, int port, String username, String password, String secret, RequestTimeDelegate requestTimeDelegate);
    public static native void native_onHostNameResolved(String host, long address, String ip);
    public static native void native_discardConnection(int currentAccount, int datacenterId, int connectionType);
    public static native void native_failNotRunningRequest(int currentAccount, int token);
    public static native void native_receivedIntegrityCheckClassic(int currentAccount, int requestToken, String nonce, String token);
    public static native void native_receivedCaptchaResult(int currentAccount, int requestToken, int generation, String token);
    public static native boolean native_isGoodPrime(byte[] prime, int g);

    public static int generateClassGuid() {
        return lastClassGuid++;
    }

    public void setIsUpdating(final boolean value) {
        AndroidUtilities.runOnUIThread(() -> {
            if (isUpdating == value) {
                return;
            }
            isUpdating = value;
            if (connectionState == ConnectionStateConnected) {
                AccountInstance.getInstance(currentAccount).getNotificationCenter().postNotificationName(NotificationCenter.didUpdateConnectionState);
            }
        });
    }

    private static final class IpFacts {
        final boolean ipv4, ipv6, clat;
        IpFacts(boolean ipv4, boolean ipv6, boolean clat) {
            this.ipv4 = ipv4;
            this.ipv6 = ipv6;
            this.clat = clat;
        }
        byte strategy(boolean force) {
            if (ipv6) {
                if (force) return USE_IPV6_ONLY;
                if (clat) return USE_IPV4_IPV6_RANDOM;
                if (!ipv4) return USE_IPV6_ONLY;
            }
            return USE_IPV4_ONLY;
        }
    }

    private static final class IpSnapshot {
        final long generation;
        final IpFacts facts;
        final boolean online, slow;
        final int networkType;
        IpSnapshot(long generation, IpFacts facts, boolean online, int networkType, boolean slow) {
            this.generation = generation;
            this.facts = facts;
            this.online = online;
            this.networkType = networkType;
            this.slow = slow;
        }
    }

    private static final class IpStrategyCoordinator {
        private static final Object PUBLICATION_LOCK = new Object();
        private static final Handler UI = new Handler(Looper.getMainLooper());
        private static final AtomicLong generation = new AtomicLong();
        private static final AtomicBoolean invalidationQueued = new AtomicBoolean();
        private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1), runnable -> new Thread(runnable, "ng-ip-strategy"));
        private static final ConnectionsManager[] targets = new ConnectionsManager[UserConfig.MAX_ACCOUNT_COUNT];
        private static final long[] initEpochs = new long[UserConfig.MAX_ACCOUNT_COUNT];
        private static final long[] requestEpochs = new long[UserConfig.MAX_ACCOUNT_COUNT];
        private static volatile IpSnapshot snapshot;
        private static volatile boolean callbackRegistered;
        private static volatile long registrationRetryAt;
        private static Network callbackNetwork;
        private static NetworkCapabilities lastCapabilities;
        private static int availabilityCaps = -1;
        private static LinkRoute lastLinkRoute;
        private static long probingGeneration = -1;
        private static boolean refreshAfterProbe;
        private static boolean workOutstanding;
        private static long workRetryAt;
        private static final AtomicReference<NetworkInfo> observedInfo = new AtomicReference<>(ApplicationLoader.currentNetworkInfo);
        private static final Runnable RETRY = () -> ensureWork();
        private static final Runnable INVALIDATE = () -> {
            invalidationQueued.set(false);
            observeNetwork();
            reconcile();
            ensureWork();
        };
        private static final ConnectivityManager.NetworkCallback CALLBACK = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { invalidate(); }
            @Override public void onLost(Network network) { invalidate(); }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { invalidateCapabilities(network, caps); }
            @Override public void onLinkPropertiesChanged(Network network, LinkProperties properties) { invalidateLink(network, properties); }
        };

        private static final class LinkRoute {
            final String iface;
            final HashSet<LinkAddress> addresses;
            final HashSet<RouteInfo> routes;
            final IpPrefix nat64;

            LinkRoute(LinkProperties properties) {
                iface = properties.getInterfaceName();
                addresses = new HashSet<>(properties.getLinkAddresses());
                routes = new HashSet<>(properties.getRoutes());
                nat64 = Build.VERSION.SDK_INT >= 30 ? properties.getNat64Prefix() : null;
            }

            boolean matches(LinkRoute other) {
                return other != null && Objects.equals(iface, other.iface)
                        && addresses.equals(other.addresses) && routes.equals(other.routes)
                        && Objects.equals(nat64, other.nat64);
            }
        }

        static {
            WORKER.allowCoreThreadTimeOut(true);
        }

        private static void invalidate() {
            synchronized (PUBLICATION_LOCK) {
                callbackNetwork = null;
                availabilityCaps = -1;
                lastLinkRoute = null;
                lastCapabilities = null;
                generation.incrementAndGet();
            }
            queueInvalidation();
        }

        private static boolean observeCallbackNetworkLocked(Network network) {
            if (network.equals(callbackNetwork)) return true;
            callbackNetwork = network;
            availabilityCaps = -1;
            lastCapabilities = null;
            lastLinkRoute = null;
            return false;
        }

        private static void refreshLocked(boolean sameRoute) {
            if (sameRoute && probingGeneration == generation.get()) {
                refreshAfterProbe = true;
            } else {
                generation.incrementAndGet();
            }
        }

        private static void invalidateLink(Network network, LinkProperties properties) {
            if (network == null || properties == null) {
                invalidate();
                return;
            }
            observeNetwork();
            LinkRoute route = new LinkRoute(properties);
            synchronized (PUBLICATION_LOCK) {
                boolean same = observeCallbackNetworkLocked(network) && route.matches(lastLinkRoute);
                lastLinkRoute = route;
                lastCapabilities = null;
                refreshLocked(same);
            }
            queueInvalidation();
        }

        private static void invalidateCapabilities(Network network, NetworkCapabilities capabilities) {
            if (network == null || capabilities == null) {
                invalidate();
                return;
            }
            observeNetwork();
            NetworkCapabilities copy = new NetworkCapabilities(capabilities);
            int flags = (copy.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ? 1 : 0)
                    | (Build.VERSION.SDK_INT >= 28 && copy.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED) ? 2 : 0);
            synchronized (PUBLICATION_LOCK) {
                boolean same = observeCallbackNetworkLocked(network);
                if (same && copy.equals(lastCapabilities)) return;
                lastCapabilities = copy;
                refreshLocked(same && flags == availabilityCaps);
                availabilityCaps = flags;
            }
            queueInvalidation();
        }

        private static void queueInvalidation() {
            if (invalidationQueued.compareAndSet(false, true)) UI.post(INVALIDATE);
        }

        private static void observeNetwork() {
            boolean changed = false;
            synchronized (PUBLICATION_LOCK) {
                NetworkInfo current = ApplicationLoader.currentNetworkInfo;
                if (current != observedInfo.get()) {
                    observedInfo.set(current);
                    generation.incrementAndGet();
                    changed = true;
                }
            }
            if (changed) queueInvalidation();
        }

        static void request(ConnectionsManager manager, long initEpoch, long requestEpoch) {
            observeNetwork();
            Runnable update = () -> {
                int account = manager.currentAccount;
                if (!manager.nativeInitialized || manager.nativeInitEpoch != initEpoch
                        || NATIVE_INIT_EPOCHS.get(account) != initEpoch
                        || manager.connectionUpdateEpoch.get() != requestEpoch) return;
                targets[account] = manager;
                initEpochs[account] = initEpoch;
                requestEpochs[account] = requestEpoch;
                observeNetwork();
                if (!callbackRegistered && !workOutstanding && snapshot != null
                        && SystemClock.elapsedRealtime() >= registrationRetryAt) {
                    synchronized (PUBLICATION_LOCK) { generation.incrementAndGet(); }
                }
                reconcile();
                ensureWork();
            };
            if (Looper.myLooper() == Looper.getMainLooper() && !Thread.holdsLock(ConnectionsManager.class)) update.run();
            else UI.post(update);
        }

        private static boolean current(int account, ConnectionsManager target) {
            return target != null && targets[account] == target && target.nativeInitialized
                    && target.nativeInitEpoch == initEpochs[account]
                    && NATIVE_INIT_EPOCHS.get(account) == initEpochs[account];
        }

        private static boolean proxyReadyLocked(ConnectionsManager manager, long initEpoch) {
            int account = manager.currentAccount;
            return manager.nativeInitialized && manager.nativeInitEpoch == initEpoch
                    && NATIVE_INIT_EPOCHS.get(account) == initEpoch
                    && manager.ipAppliedInitEpoch == initEpoch && manager.ipAppliedOnline
                    && manager.ipAppliedGeneration == generation.get()
                    && manager.ipAppliedRequestEpoch == manager.connectionUpdateEpoch.get();
        }

        private static boolean proxyReady(ConnectionsManager manager, long initEpoch) {
            synchronized (PUBLICATION_LOCK) { return proxyReadyLocked(manager, initEpoch); }
        }

        private static void reconcile() {
            IpSnapshot ready;
            synchronized (PUBLICATION_LOCK) {
                ready = snapshot;
                if (ready != null && ready.generation != generation.get()) snapshot = ready = null;
            }
            for (int account = 0; account < targets.length; account++) {
                ConnectionsManager target = targets[account];
                if (!current(account, target)) continue;
                if (ready == null) {
                    boolean slow = target.lastNetworkSlow || app.nimarkogram.messenger.AppConfig.slowNetworkMode;
                    synchronized (PUBLICATION_LOCK) {
                        if (!current(account, target) || target.ipAppliedInitEpoch == initEpochs[account]) continue;
                        target.ipAppliedOnline = false;
                        native_setNetworkAvailable(account, false, target.lastNetworkType, slow);
                    }
                    continue;
                }
                boolean force = target.forceTryIpV6;
                byte selected = target.getIpStrategy();
                boolean slow = ready.slow || app.nimarkogram.messenger.AppConfig.slowNetworkMode;
                boolean online = ready.online;
                if (BuildVars.LOGS_ENABLED) FileLog.d("selected ip strategy " + selected);
                synchronized (PUBLICATION_LOCK) {
                    if (snapshot != ready || ready.generation != generation.get()
                            || !current(account, target) || target.forceTryIpV6 != force
                            || target.connectionUpdateEpoch.get() != requestEpochs[account]) continue;
                    if (!online && target.ipAppliedOnline && refreshAfterProbe && probingGeneration == ready.generation) continue;
                    native_setIpStrategy(account, selected);
                    native_setNetworkAvailable(account, online, ready.networkType, slow);
                    target.lastNetworkType = ready.networkType;
                    target.lastNetworkSlow = ready.slow;
                    target.ipAppliedGeneration = ready.generation;
                    target.ipAppliedInitEpoch = initEpochs[account];
                    target.ipAppliedRequestEpoch = requestEpochs[account];
                    target.ipAppliedOnline = online;
                }
            }
            WebProxyChecks.schedulePump();
        }

        private static void retryWork() {
            workRetryAt = SystemClock.elapsedRealtime() + 1000;
            UI.removeCallbacks(RETRY);
            UI.postDelayed(RETRY, 1000);
        }

        private static void ensureWork() {
            if (workOutstanding || snapshot != null || SystemClock.elapsedRealtime() < workRetryAt) return;
            boolean needed = false;
            for (int account = 0; account < targets.length; account++) {
                if (current(account, targets[account])) { needed = true; break; }
            }
            if (!needed) return;
            final long requestedGeneration;
            synchronized (PUBLICATION_LOCK) {
                probingGeneration = requestedGeneration = generation.get();
                refreshAfterProbe = false;
            }
            workOutstanding = true;
            try {
                WORKER.execute(() -> {
                    IpSnapshot result = null;
                    try {
                        registerCallback();
                        IpFacts facts = scanInterfaces();
                        result = new IpSnapshot(requestedGeneration, facts, ApplicationLoader.isNetworkOnlineRealtime(),
                                ApplicationLoader.getCurrentNetworkType(), ApplicationLoader.isConnectionSlow());
                    } finally {
                        final IpSnapshot completed = result;
                        UI.post(() -> {
                            observeNetwork();
                            boolean retry = false;
                            synchronized (PUBLICATION_LOCK) {
                                if (requestedGeneration == generation.get()) {
                                    snapshot = completed;
                                    retry = completed == null;
                                }
                            }
                            if (retry) retryWork();
                            try {
                                reconcile();
                            } finally {
                                synchronized (PUBLICATION_LOCK) {
                                    if (refreshAfterProbe && requestedGeneration == generation.get()) {
                                        generation.incrementAndGet();
                                        snapshot = null;
                                    }
                                    probingGeneration = -1;
                                    refreshAfterProbe = false;
                                }
                                workOutstanding = false;
                                ensureWork();
                            }
                        });
                    }
                });
            } catch (Throwable ignored) {
                synchronized (PUBLICATION_LOCK) {
                    probingGeneration = -1;
                    refreshAfterProbe = false;
                }
                workOutstanding = false;
                retryWork();
            }
        }

        private static void registerCallback() {
            if (callbackRegistered || SystemClock.elapsedRealtime() < registrationRetryAt) return;
            ConnectivityManager manager = null;
            try {
                Context context = ApplicationLoader.applicationContext;
                if (context == null) return;
                manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (manager == null) return;
                manager.registerDefaultNetworkCallback(CALLBACK);
                callbackRegistered = true;
            } catch (Throwable ignored) {
                if (manager != null) {
                    try { manager.unregisterNetworkCallback(CALLBACK); } catch (Throwable ignoredAgain) {}
                }
            } finally {
                if (!callbackRegistered) registrationRetryAt = SystemClock.elapsedRealtime() + 30_000;
            }
        }

        private static IpFacts scanInterfaces() {
            boolean ipv4 = false, ipv6 = false, clat = false;
            try {
                Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
                while (interfaces != null && interfaces.hasMoreElements()) {
                    NetworkInterface networkInterface = interfaces.nextElement();
                    if (!networkInterface.isUp() || networkInterface.isLoopback()) continue;
                    if (BuildVars.LOGS_ENABLED) FileLog.d("valid interface: " + networkInterface);
                    List<InterfaceAddress> addresses = networkInterface.getInterfaceAddresses();
                    for (InterfaceAddress address : addresses) {
                        InetAddress inetAddress = address.getAddress();
                        if (BuildVars.LOGS_ENABLED) FileLog.d("address: " + inetAddress.getHostAddress());
                        if (inetAddress.isLinkLocalAddress() || inetAddress.isLoopbackAddress() || inetAddress.isMulticastAddress()) continue;
                        if (inetAddress instanceof Inet6Address) ipv6 = true;
                        else if (inetAddress instanceof Inet4Address) {
                            if (inetAddress.getHostAddress().startsWith("192.0.0.")) clat = true;
                            else ipv4 = true;
                        }
                    }
                }
            } catch (Throwable error) {
                FileLog.e(error);
                return new IpFacts(false, false, false);
            }
            return new IpFacts(ipv4, ipv6, clat);
        }
    }

    protected byte getIpStrategy() {
        IpSnapshot ready = IpStrategyCoordinator.snapshot;
        return ready != null && ready.generation == IpStrategyCoordinator.generation.get()
                ? ready.facts.strategy(forceTryIpV6) : USE_IPV4_ONLY;
    }

    private static class ResolveHostByNameTask extends AsyncTask<Void, Void, ResolvedDomain> {

        private ArrayList<Long> addresses = new ArrayList<>();
        private String currentHostName;

        public ResolveHostByNameTask(String hostName) {
            super();
            currentHostName = hostName;
        }

        public void addAddress(long address) {
            if (addresses.contains(address)) {
                return;
            }
            addresses.add(address);
        }

        private static ArrayList<String> ipv4Answers(JSONObject response) {
            ArrayList<String> result = new ArrayList<>();
            JSONArray answers = response.optJSONArray("Answer");
            if (answers == null || response.optInt("Status", -1) != 0) return result;
            for (int i = 0; i < answers.length(); i++) {
                JSONObject record = answers.optJSONObject(i);
                if (record == null || record.optInt("type", -1) != 1) continue;
                String ip = record.optString("data", "");
                if (android.system.Os.inet_pton(android.system.OsConstants.AF_INET, ip) != null && !result.contains(ip)) {
                    result.add(ip);
                }
            }
            return result;
        }

        private static ArrayList<String> systemAddresses(InetAddress[] resolved) {
            ArrayList<String> v4 = new ArrayList<>(), v6 = new ArrayList<>();
            for (InetAddress address : resolved) {
                String ip = address.getHostAddress();
                ArrayList<String> list;
                if (address instanceof Inet4Address) list = v4;
                else if (address instanceof Inet6Address && ip != null && ip.indexOf('%') < 0) list = v6;
                else continue;
                if (ip != null && !list.contains(ip)) list.add(ip);
            }
            return v4.isEmpty() ? v6 : v4;
        }

        protected ResolvedDomain doInBackground(Void... voids) {
            ByteArrayOutputStream outbuf = null;
            InputStream httpConnectionStream = null;
            try {
                URL downloadUrl = new URL("https://www.google.com/resolve?name=" + android.net.Uri.encode(currentHostName) + "&type=A");
                URLConnection httpConnection = downloadUrl.openConnection();
                httpConnection.addRequestProperty("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 10_0 like Mac OS X) AppleWebKit/602.1.38 (KHTML, like Gecko) Version/10.0 Mobile/14A5297c Safari/602.1");
                httpConnection.addRequestProperty("Host", "dns.google.com");
                httpConnection.setConnectTimeout(1000);
                httpConnection.setReadTimeout(2000);
                httpConnection.connect();
                httpConnectionStream = httpConnection.getInputStream();

                outbuf = new ByteArrayOutputStream();

                byte[] data = new byte[1024 * 32];
                while (true) {
                    int read = httpConnectionStream.read(data);
                    if (read > 0) {
                        outbuf.write(data, 0, read);
                    } else if (read == -1) {
                        break;
                    } else {
                        break;
                    }
                }

                ArrayList<String> resolved = ipv4Answers(new JSONObject(outbuf.toString("UTF-8")));
                if (!resolved.isEmpty()) return new ResolvedDomain(resolved, SystemClock.elapsedRealtime());
            } catch (Throwable e) {
                FileLog.e(e, false);
            } finally {
                try {
                    if (httpConnectionStream != null) {
                        httpConnectionStream.close();
                    }
                } catch (Throwable e) {
                    FileLog.e(e, false);
                }
                try {
                    if (outbuf != null) {
                        outbuf.close();
                    }
                } catch (Exception ignore) {

                }
            }
            try {
                ArrayList<String> resolved = systemAddresses(InetAddress.getAllByName(currentHostName));
                if (!resolved.isEmpty()) return new ResolvedDomain(resolved, SystemClock.elapsedRealtime());
            } catch (Exception e) {
                FileLog.e(e, false);
            }
            return null;
        }

        @Override
        protected void onPostExecute(final ResolvedDomain result) {
            if (result != null) {
                dnsCache.put(currentHostName, result);
                for (int a = 0, N = addresses.size(); a < N; a++) {
                    native_onHostNameResolved(currentHostName, addresses.get(a), result.getAddress());
                }
            } else {
                for (int a = 0, N = addresses.size(); a < N; a++) {
                    native_onHostNameResolved(currentHostName, addresses.get(a), "");
                }
            }
            resolvingHostnameTasks.remove(currentHostName);
        }
    }

    private static class GoogleDnsLoadTask extends AsyncTask<Void, Void, NativeByteBuffer> {

        private int currentAccount;
        private int responseDate;

        public GoogleDnsLoadTask(int instance) {
            super();
            currentAccount = instance;
        }

        protected NativeByteBuffer doInBackground(Void... voids) {
            ByteArrayOutputStream outbuf = null;
            InputStream httpConnectionStream = null;
            try {
                String domain = native_isTestBackend(currentAccount) != 0 ? "tapv3.stel.com" : AccountInstance.getInstance(currentAccount).getMessagesController().dcDomainName;
                int len = Utilities.random.nextInt(116) + 13;
                final String characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

                StringBuilder padding = new StringBuilder(len);
                for (int a = 0; a < len; a++) {
                    padding.append(characters.charAt(Utilities.random.nextInt(characters.length())));
                }
                URL downloadUrl = new URL("https://dns.google.com/resolve?name=" + domain + "&type=ANY&random_padding=" + padding);
                URLConnection httpConnection = downloadUrl.openConnection();
                httpConnection.addRequestProperty("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 10_0 like Mac OS X) AppleWebKit/602.1.38 (KHTML, like Gecko) Version/10.0 Mobile/14A5297c Safari/602.1");
                httpConnection.setConnectTimeout(5000);
                httpConnection.setReadTimeout(5000);
                httpConnection.connect();
                httpConnectionStream = httpConnection.getInputStream();
                responseDate = (int) (httpConnection.getDate() / 1000);

                outbuf = new ByteArrayOutputStream();

                byte[] data = new byte[1024 * 32];
                while (true) {
                    if (isCancelled()) {
                        break;
                    }
                    int read = httpConnectionStream.read(data);
                    if (read > 0) {
                        outbuf.write(data, 0, read);
                    } else if (read == -1) {
                        break;
                    } else {
                        break;
                    }
                }

                JSONObject jsonObject = new JSONObject(new String(outbuf.toByteArray()));
                JSONArray array = jsonObject.getJSONArray("Answer");
                len = array.length();
                ArrayList<String> arrayList = new ArrayList<>(len);
                for (int a = 0; a < len; a++) {
                    JSONObject object = array.getJSONObject(a);
                    int type = object.getInt("type");
                    if (type != 16) {
                        continue;
                    }
                    arrayList.add(object.getString("data"));
                }
                Collections.sort(arrayList, (o1, o2) -> {
                    int l1 = o1.length();
                    int l2 = o2.length();
                    if (l1 > l2) {
                        return -1;
                    } else if (l1 < l2) {
                        return 1;
                    }
                    return 0;
                });
                StringBuilder builder = new StringBuilder();
                for (int a = 0; a < arrayList.size(); a++) {
                    builder.append(arrayList.get(a).replace("\"", ""));
                }
                byte[] bytes = Base64.decode(builder.toString(), Base64.DEFAULT);
                NativeByteBuffer buffer = new NativeByteBuffer(bytes.length);
                buffer.writeBytes(bytes);
                return buffer;
            } catch (Throwable e) {
                FileLog.e(e, !(e instanceof SocketTimeoutException || e instanceof SSLException));
            } finally {
                try {
                    if (httpConnectionStream != null) {
                        httpConnectionStream.close();
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                try {
                    if (outbuf != null) {
                        outbuf.close();
                    }
                } catch (Exception ignore) {

                }
            }
            return null;
        }

        @Override
        protected void onPostExecute(final NativeByteBuffer result) {
            Utilities.stageQueue.postRunnable(() -> {
                FileLog.d("3. currentTask = null, result = " + result);
                currentTask = null;
                if (result != null) {
                    native_applyDnsConfig(currentAccount, result.address, AccountInstance.getInstance(currentAccount).getUserConfig().getClientPhone(), responseDate);
                } else {
                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("failed to get google result");
                        FileLog.d("start mozilla task");
                    }
                    MozillaDnsLoadTask task = new MozillaDnsLoadTask(currentAccount);
                    task.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR, null, null, null);
                    FileLog.d("4. currentTask = mozilla");
                    currentTask = task;
                }
            });
        }
    }

    private static class MozillaDnsLoadTask extends AsyncTask<Void, Void, NativeByteBuffer> {

        private int currentAccount;
        private int responseDate;

        public MozillaDnsLoadTask(int instance) {
            super();
            currentAccount = instance;
        }

        protected NativeByteBuffer doInBackground(Void... voids) {
            ByteArrayOutputStream outbuf = null;
            InputStream httpConnectionStream = null;
            try {
                String domain = native_isTestBackend(currentAccount) != 0 ? "tapv3.stel.com" : AccountInstance.getInstance(currentAccount).getMessagesController().dcDomainName;
                int len = Utilities.random.nextInt(116) + 13;
                final String characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

                StringBuilder padding = new StringBuilder(len);
                for (int a = 0; a < len; a++) {
                    padding.append(characters.charAt(Utilities.random.nextInt(characters.length())));
                }
                URL downloadUrl = new URL("https://mozilla.cloudflare-dns.com/dns-query?name=" + domain + "&type=TXT&random_padding=" + padding);
                URLConnection httpConnection = downloadUrl.openConnection();
                httpConnection.addRequestProperty("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 10_0 like Mac OS X) AppleWebKit/602.1.38 (KHTML, like Gecko) Version/10.0 Mobile/14A5297c Safari/602.1");
                httpConnection.addRequestProperty("accept", "application/dns-json");
                httpConnection.setConnectTimeout(5000);
                httpConnection.setReadTimeout(5000);
                httpConnection.connect();
                httpConnectionStream = httpConnection.getInputStream();
                responseDate = (int) (httpConnection.getDate() / 1000);

                outbuf = new ByteArrayOutputStream();

                byte[] data = new byte[1024 * 32];
                while (true) {
                    if (isCancelled()) {
                        break;
                    }
                    int read = httpConnectionStream.read(data);
                    if (read > 0) {
                        outbuf.write(data, 0, read);
                    } else if (read == -1) {
                        break;
                    } else {
                        break;
                    }
                }

                JSONObject jsonObject = new JSONObject(new String(outbuf.toByteArray()));
                JSONArray array = jsonObject.getJSONArray("Answer");
                len = array.length();
                ArrayList<String> arrayList = new ArrayList<>(len);
                for (int a = 0; a < len; a++) {
                    JSONObject object = array.getJSONObject(a);
                    int type = object.getInt("type");
                    if (type != 16) {
                        continue;
                    }
                    arrayList.add(object.getString("data"));
                }
                Collections.sort(arrayList, (o1, o2) -> {
                    int l1 = o1.length();
                    int l2 = o2.length();
                    if (l1 > l2) {
                        return -1;
                    } else if (l1 < l2) {
                        return 1;
                    }
                    return 0;
                });
                StringBuilder builder = new StringBuilder();
                for (int a = 0; a < arrayList.size(); a++) {
                    builder.append(arrayList.get(a).replace("\"", ""));
                }
                byte[] bytes = Base64.decode(builder.toString(), Base64.DEFAULT);
                NativeByteBuffer buffer = new NativeByteBuffer(bytes.length);
                buffer.writeBytes(bytes);
                return buffer;
            } catch (Throwable e) {
                FileLog.e(e, false);
            } finally {
                try {
                    if (httpConnectionStream != null) {
                        httpConnectionStream.close();
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                try {
                    if (outbuf != null) {
                        outbuf.close();
                    }
                } catch (Exception ignore) {

                }
            }
            return null;
        }

        @Override
        protected void onPostExecute(final NativeByteBuffer result) {
            Utilities.stageQueue.postRunnable(() -> {
                FileLog.d("5. currentTask = null");
                currentTask = null;
                if (result != null) {
                    native_applyDnsConfig(currentAccount, result.address, AccountInstance.getInstance(currentAccount).getUserConfig().getClientPhone(), responseDate);
                } else {
                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("failed to get mozilla txt result");
                    }
                }
            });
        }
    }

    public static long lastPremiumFloodWaitShown = 0;
    @Keep
    public static void onPremiumFloodWait(final int currentAccount, final int requestToken, boolean isUpload) {
        AndroidUtilities.runOnUIThread(() -> {
            if (UserConfig.selectedAccount != currentAccount) {
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                boolean updated = false;
                if (isUpload) {
                    FileUploadOperation operation = FileLoader.getInstance(currentAccount).findUploadOperationByRequestToken(requestToken);
                    if (operation != null) {
                        updated = !operation.caughtPremiumFloodWait;
                        operation.caughtPremiumFloodWait = true;
                    }
                } else {
                    FileLoadOperation operation = FileLoader.getInstance(currentAccount).findLoadOperationByRequestToken(requestToken);
                    if (operation != null) {
                        updated = !operation.caughtPremiumFloodWait;
                        operation.caughtPremiumFloodWait = true;
                    }
                }
                final boolean finalUpdated = updated;
                if (finalUpdated) {
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.premiumFloodWaitReceived);
                }
            });
        });
    }

    @Keep
    public static void onIntegrityCheckClassic(final int currentAccount, final int requestToken, final String project, final String nonce) {
        AndroidUtilities.runOnUIThread(() -> {
            long start = System.currentTimeMillis();
            FileLog.d("account"+currentAccount+": server requests integrity classic check with project = "+project+" nonce = " + nonce);
            IntegrityManager integrityManager = IntegrityManagerFactory.create(ApplicationLoader.applicationContext);
            final long project_id;
            try {
                project_id = Long.parseLong(project);
            } catch (Exception e) {
                FileLog.d("account"+currentAccount+": integrity check failes to parse project id");
                native_receivedIntegrityCheckClassic(currentAccount, requestToken, nonce, "PLAYINTEGRITY_FAILED_EXCEPTION_NOPROJECT");
                return;
            }
            Task<IntegrityTokenResponse> integrityTokenResponse = integrityManager.requestIntegrityToken(IntegrityTokenRequest.builder().setNonce(nonce).setCloudProjectNumber(project_id).build());
            integrityTokenResponse
                .addOnSuccessListener(r -> {
                    final String token = r.token();

                    if (token == null) {
                        FileLog.e("account"+currentAccount+": integrity check gave null token in " + (System.currentTimeMillis() - start) + "ms");
                        native_receivedIntegrityCheckClassic(currentAccount, requestToken, nonce, "PLAYINTEGRITY_FAILED_EXCEPTION_NULL");
                        return;
                    }

                    FileLog.d("account"+currentAccount+": integrity check successfully gave token: " + token + " in " + (System.currentTimeMillis() - start) + "ms");
                    try {
                        native_receivedIntegrityCheckClassic(currentAccount, requestToken, nonce, token);
                    } catch (Exception e) {
                        FileLog.e("receivedIntegrityCheckClassic failed", e);
                    }
                })
                .addOnFailureListener(e -> {
                    FileLog.e("account"+currentAccount+": integrity check failed to give a token in " + (System.currentTimeMillis() - start) + "ms", e);
                    native_receivedIntegrityCheckClassic(currentAccount, requestToken, nonce, "PLAYINTEGRITY_FAILED_EXCEPTION_" + LoginActivity.errorString(e));
                });
        });
    }

    @Keep
    public static void onCaptchaCheck(final int currentAccount, final int requestToken, final int generation, final String action, final String key_id) {
        AndroidUtilities.runOnUIThread(() -> CaptchaController.request(currentAccount, requestToken, generation, action, key_id));
    }

}
