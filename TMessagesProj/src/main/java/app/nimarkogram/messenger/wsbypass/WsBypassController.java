/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.wsbypass;

import app.nimarkogram.messenger.wsbypass.voip.VoipBypassConfig;
import app.nimarkogram.messenger.wsbypass.voip.VoipRelayAuth;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.MessagesController;
import org.telegram.utils.proxy.ProxySettings;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class WsBypassController {

    public static final String STATE_OFF = "off";
    public static final String STATE_STARTING = "starting";
    public static final String STATE_RUNNING = "running";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_VPN = "vpn";

    private static final long WATCHDOG_INTERVAL_SEC = 30L;

    private static volatile WsBypassController instance;

    public static WsBypassController getInstance() {
        WsBypassController local = instance;
        if (local == null) {
            synchronized (WsBypassController.class) {
                local = instance;
                if (local == null) {
                    local = new WsBypassController();
                    instance = local;
                }
            }
        }
        return local;
    }

    private final Object lifecycleLock = new Object();
    private final AtomicBoolean starting = new AtomicBoolean(false);
    private final AtomicBoolean resumeCheckPending = new AtomicBoolean(false);

    private long nextStartToken;
    private long activeStartToken;
    private long watchdogGeneration;
    private volatile boolean running;
    private volatile boolean lastStartFailed;
    private volatile String lastError = "";
    private volatile int currentPort;
    private volatile String currentSecret = "";
    private volatile Runnable settingsReloader;
    private volatile ScheduledExecutorService watchdogPool;
    private volatile ScheduledFuture<?> watchdogTask;

    private WsBypassController() {
    }

    public void setSettingsReloader(Runnable reloader) {
        this.settingsReloader = reloader;
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isStarting() {
        return starting.get();
    }

    public String getLastError() {
        return lastError == null ? "" : lastError;
    }

    public boolean blockedByVpn() {
        return VoipBypassConfig
                .isSuspendOnVpnEnabled() && VpnDetector.isVpnActive();
    }

    private boolean blockedByVpnFresh() {
        return VoipBypassConfig
                .isSuspendOnVpnEnabled() && VpnDetector.isVpnActiveFresh();
    }

    private boolean enforceVpnSuspensionFresh() {
        if (!blockedByVpnFresh()) return false;
        onVpnStateChanged(true);
        return true;
    }

    public void reevaluateForVpnToggle() {
        onVpnStateChanged(VpnDetector.isVpnActiveFresh());
    }

    public String getConnectionState() {
        if (!VoipBypassConfig
                .isDataBypassEnabled()) return STATE_OFF;
        if (blockedByVpn()) return STATE_VPN;
        if (running) {

            try {
                WsBypassCore core = WsBypassCore.getInstance();
                if (!core.isRunning() || !core.isAcceptThreadAlive()) return STATE_FAILED;
                if (!core.hasActiveBridge() || core.getLastBridgeOkAtMs() == 0L) return STATE_STARTING;
            } catch (Throwable ignored) {}
            return STATE_RUNNING;
        }
        if (starting.get()) return STATE_STARTING;
        if (lastStartFailed) return STATE_FAILED;
        return STATE_OFF;
    }

    public void ensureStarted() {
        if (!VoipBypassConfig
                .isDataBypassEnabled() || enforceVpnSuspensionFresh()) return;
        if (running || starting.get()) return;
        startAsync();
    }

    public void ensureStartedSync() {
        ProxyApplier.restoreForVpn();
        if (!VoipBypassConfig
                .isDataBypassEnabled() || enforceVpnSuspensionFresh()) return;
        long token = claimStart();
        if (token == 0L) return;
        try {
            startSync(token);
        } catch (Throwable t) {
            FileLog.e("WsBypassController.ensureStartedSync", t);
            releaseStart(token);
        }
    }

    public void beforeExternalProxySelection(ProxySettings settings) {
        synchronized (lifecycleLock) {
            boolean restoreCalls = ProxyApplier.releaseForSelection(settings);
            if (VoipBypassConfig.isDataBypassEnabled()) setEnabled(false);
            if (restoreCalls) {
                MessagesController.getGlobalMainSettings().edit().putBoolean("proxy_enabled_calls", true).apply();
            }
        }
    }

    public void setEnabled(boolean v) {
        long token = 0L;
        synchronized (lifecycleLock) {

            WsBypassConfig.setEnabled(v);
            if (v) {
                if (blockedByVpnFresh()) {
                    suspendForVpn();
                } else {
                    token = claimStartLocked();
                }
            } else {
                stop();
            }
            notifyReloader();
        }
        if (token != 0L) launchStartThread(token);
    }

    public void onVpnStateChanged(boolean vpnActive) {

        boolean suspend = vpnActive
                && VoipBypassConfig
                .isSuspendOnVpnEnabled();
        if (suspend) {
            suspendForVpn();
        } else {
            resumeAfterVpn();
        }
    }

    private void suspendForVpn() {
        synchronized (lifecycleLock) {

            if (!blockedByVpn()) return;
            invalidateStartLocked();
            cancelRelayAuthConnections();
            cancelWatchdogLocked();
            try { WsBypassCore.getInstance().stop(); } catch (Throwable ignored) {}

            try { ProxyApplier.suspendForVpn(WsBypassCore.LOCAL_PROXY_HOST); } catch (Throwable ignored) {}
            try { ProxyApplier.removeLocalFromList(WsBypassCore.LOCAL_PROXY_HOST); } catch (Throwable ignored) {}
            running = false;
            currentPort = 0;
            currentSecret = "";
            notifyReloader();
        }
    }

    private void resumeAfterVpn() {
        long token = 0L;
        synchronized (lifecycleLock) {

            if (blockedByVpnFresh()) return;
            try { ProxyApplier.restoreForVpn(); } catch (Throwable ignored) {}
            if (VoipBypassConfig
                    .isDataBypassEnabled()) {
                token = claimStartLocked();
            }
            notifyReloader();
        }
        if (token != 0L) launchStartThread(token);
    }

    public void stop() {
        synchronized (lifecycleLock) {
            invalidateStartLocked();
            cancelRelayAuthConnections();
            cancelWatchdogLocked();
            try {
                WsBypassCore.getInstance().stop();
            } catch (Throwable t) {
                FileLog.e("WsBypassController.stop core error", t);
            }
            try {
                ProxyApplier.apply(0, false, "", WsBypassCore.LOCAL_PROXY_HOST);
            } catch (Throwable t) {
                FileLog.e("WsBypassController.stop proxy error", t);
            }
            try {
                ProxyApplier.removeLocalFromList(WsBypassCore.LOCAL_PROXY_HOST);
            } catch (Throwable ignored) {}
            running = false;
            currentPort = 0;
            currentSecret = "";
            notifyReloader();
        }
    }

    public void onAppResume() {
        WlAccess.warm();
        final boolean dataEnabled = VoipBypassConfig
                .isDataBypassEnabled();
        final boolean suspendOnVpn = VoipBypassConfig
                .isSuspendOnVpnEnabled();
        if (!dataEnabled && !suspendOnVpn) {
            return;
        }
        if (!resumeCheckPending.compareAndSet(false, true)) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            try {

                VpnDetector.recheckNow();
                WsBypassCore.getInstance().resetResilienceState();
                if (VoipBypassConfig
                        .isDataBypassEnabled() && !enforceVpnSuspensionFresh()) {
                    if (!running && !starting.get()) {
                    startAsync();
                    } else if (running) {
                        int account = UserConfig.selectedAccount;
                        WsRelayAuth.prefetchAsync(account);
                        if (VoipBypassConfig.isVoipBypassEnabled()) {
                            VoipRelayAuth.prefetchAsync(account);
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                resumeCheckPending.set(false);
                notifyReloader();
            }
        });
    }

    private void startAsync() {
        long token = claimStart();
        if (token == 0L) return;
        launchStartThread(token);
    }

    private long claimStart() {
        synchronized (lifecycleLock) {
            return claimStartLocked();
        }
    }

    private long claimStartLocked() {
        if (running || activeStartToken != 0L) return 0L;
        long token = ++nextStartToken;
        if (token == 0L) token = ++nextStartToken;
        activeStartToken = token;
        starting.set(true);
        return token;
    }

    private void invalidateStartLocked() {
        activeStartToken = 0L;
        starting.set(false);
    }

    private void releaseStart(long token) {
        synchronized (lifecycleLock) {
            releaseStartLocked(token);
        }
    }

    private void releaseStartLocked(long token) {
        if (activeStartToken != token) return;
        activeStartToken = 0L;
        starting.set(false);
    }

    private void launchStartThread(final long token) {
        notifyReloader();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                startSync(token);
            }
        }, "wsbypass-start");
        t.setDaemon(true);
        try {
            t.start();
        } catch (Throwable startFailure) {
            synchronized (lifecycleLock) {
                releaseStartLocked(token);
                lastError = String.valueOf(startFailure.getMessage());
                lastStartFailed = true;
                if (VoipBypassConfig
                        .isDataBypassEnabled() && !blockedByVpn()) {
                    ensureWatchdogLocked();
                }
            }
            FileLog.e("WsBypassController start thread failed", startFailure);
            notifyReloader();
        }
    }

    private void startSync(long token) {
        synchronized (lifecycleLock) {
            if (activeStartToken != token) return;
            try {

                if (!VoipBypassConfig
                        .isDataBypassEnabled()) {
                    return;
                }
                if (blockedByVpnFresh()) {
                    suspendForVpn();
                    return;
                }
                int desiredPort = WsBypassConfig.localPort;
                String secret = WsBypassConfig.mtprotoSecret;
                if (secret == null || secret.isEmpty()) {
                    secret = MtprotoHandshake.generateSecretHex();
                    WsBypassConfig.setMtprotoSecret(secret);
                }

                WsBypassCore core = WsBypassCore.getInstance();
                String err = core.start(desiredPort, secret);
                if (err != null && !err.isEmpty()) {
                    lastError = err;
                    lastStartFailed = true;
                    running = false;
                    ensureWatchdogLocked();
                    return;
                }

                int boundPort = core.getPort();
                currentPort = boundPort;
                currentSecret = core.getSecretHex();
                if (boundPort > 0 && boundPort != desiredPort) {
                    WsBypassConfig.setLocalPort(boundPort);
                }

                boolean proxyApplied;
                try {
                    proxyApplied = ProxyApplier.apply(
                            boundPort, true, currentSecret, WsBypassCore.LOCAL_PROXY_HOST);
                } catch (Throwable t) {
                    FileLog.e("WsBypassController.startSync proxy apply error", t);
                    lastError = String.valueOf(t.getMessage());
                    lastStartFailed = true;
                    running = false;
                    try { core.stop(); } catch (Throwable ignored) {}
                    currentPort = 0;
                    currentSecret = "";
                    ensureWatchdogLocked();
                    return;
                }
                if (!proxyApplied) {
                    if (blockedByVpnFresh()) {

                        lastStartFailed = false;
                        lastError = "";
                        suspendForVpn();
                        return;
                    }
                    lastError = "proxy apply failed";
                    lastStartFailed = true;
                    running = false;
                    try { core.stop(); } catch (Throwable ignored) {}
                    try { ProxyApplier.apply(0, false, "", WsBypassCore.LOCAL_PROXY_HOST); } catch (Throwable ignored) {}
                    try { ProxyApplier.removeLocalFromList(WsBypassCore.LOCAL_PROXY_HOST); } catch (Throwable ignored) {}
                    currentPort = 0;
                    currentSecret = "";
                    ensureWatchdogLocked();
                    return;
                }

                running = true;
                lastStartFailed = false;
                lastError = "";
                try {
                    int account = UserConfig.selectedAccount;
                    WlAccess.warm();
                    WsRelayAuth.prefetchAsync(account);
                    if (VoipBypassConfig.isVoipBypassEnabled()) {
                        VoipRelayAuth.prefetchAsync(account);
                    }
                } catch (Throwable ignored) {}
                ensureWatchdogLocked();
                FileLog.d("WsBypassController: started on 127.0.0.1:" + boundPort);
            } catch (Throwable t) {
                FileLog.e("WsBypassController.startSync error", t);
                if (blockedByVpnFresh()) {
                    lastStartFailed = false;
                    lastError = "";
                    suspendForVpn();
                } else {
                    lastError = String.valueOf(t.getMessage());
                    lastStartFailed = true;
                    running = false;
                    try { WsBypassCore.getInstance().stop(); } catch (Throwable ignored) {}
                    try {
                        ProxyApplier.apply(0, false, "", WsBypassCore.LOCAL_PROXY_HOST);
                    } catch (Throwable ignored) {}
                    try {
                        ProxyApplier.removeLocalFromList(WsBypassCore.LOCAL_PROXY_HOST);
                    } catch (Throwable ignored) {}
                    currentPort = 0;
                    currentSecret = "";
                    ensureWatchdogLocked();
                }
            } finally {
                releaseStartLocked(token);
                notifyReloader();
            }
        }
    }

    private void startWatchdogLocked() {
        cancelWatchdogLocked();
        final long generation = ++watchdogGeneration;
        ScheduledExecutorService pool = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "wsbypass-watchdog");
                t.setDaemon(true);
                return t;
            }
        });
        watchdogPool = pool;
        try {
            watchdogTask = pool.scheduleAtFixedRate(new Runnable() {
                @Override
                public void run() {
                    try {
                        watchdogTick(generation);
                    } catch (Throwable t) {
                        FileLog.e("WsBypassController watchdog tick error", t);
                    }
                }
            }, WATCHDOG_INTERVAL_SEC, WATCHDOG_INTERVAL_SEC, TimeUnit.SECONDS);
        } catch (Throwable scheduleFailure) {
            watchdogTask = null;
            watchdogPool = null;
            pool.shutdownNow();
            FileLog.e("WsBypassController watchdog start failed", scheduleFailure);
        }
    }

    private void watchdogTick(long generation) {
        synchronized (lifecycleLock) {
            if (generation != watchdogGeneration || watchdogTask == null) return;
            if (!VoipBypassConfig
                    .isDataBypassEnabled()) return;

            if (blockedByVpnFresh()) {

                suspendForVpn();
                return;
            }
            if (activeStartToken != 0L) return;

            if (!running) {
                FileLog.d("WsBypassController watchdog: enabled but not running, restarting");
                restartCoreLocked();
                return;
            }

            boolean coreAlive;
            try {
                WsBypassCore core = WsBypassCore.getInstance();
                coreAlive = core.isRunning() && core.isAcceptThreadAlive();
            } catch (Throwable t) {
                coreAlive = false;
            }
            if (!coreAlive) {
                FileLog.d("WsBypassController watchdog: core dead while running, restarting");
                restartCoreLocked();
                return;
            }

            int p = currentPort;
            if (p <= 0) return;
            if (!ProxyApplier.isLocalProxyActive(
                    WsBypassCore.LOCAL_PROXY_HOST, p, currentSecret)) {
                FileLog.d("WsBypassController watchdog: proxy state diverged, re-applying");
                if (!ProxyApplier.apply(
                        p, true, currentSecret, WsBypassCore.LOCAL_PROXY_HOST)) {
                    restartCoreLocked();
                }
            }
        }
    }

    private void restartCoreLocked() {
        if (!VoipBypassConfig
                .isDataBypassEnabled() || activeStartToken != 0L) {
            return;
        }
        if (blockedByVpnFresh()) {
            suspendForVpn();
            return;
        }
        try {
            running = false;
            try { WsBypassCore.getInstance().stop(); } catch (Throwable ignored) {}
            long token = claimStartLocked();
            if (token != 0L) startSync(token);
        } catch (Throwable t) {
            FileLog.e("WsBypassController.restartCore error", t);
        }
    }

    private void cancelWatchdogLocked() {
        watchdogGeneration++;
        ScheduledFuture<?> task = watchdogTask;
        watchdogTask = null;
        if (task != null) task.cancel(false);
        ScheduledExecutorService pool = watchdogPool;
        watchdogPool = null;
        if (pool != null) pool.shutdownNow();
    }

    private static void cancelRelayAuthConnections() {
        WsRelayAuth.cancelPendingAuth();
        VoipRelayAuth.cancelPendingAuth();
    }

    private void ensureWatchdogLocked() {
        ScheduledFuture<?> task = watchdogTask;
        if (task == null || task.isCancelled() || task.isDone()) {
            startWatchdogLocked();
        }
    }

    private void notifyReloader() {
        final Runnable r = settingsReloader;
        if (r == null) return;
        try {
            AndroidUtilities.runOnUIThread(r);
        } catch (Throwable ignored) {}
    }
}
