/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.utils.twidget;

import android.app.Service;
import android.content.Intent;
import android.content.res.AssetManager;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.system.OsConstants;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class WidgetEngineService extends Service {
    public static final class Forked extends WidgetEngineService {}

    static void preload(String apk) throws Exception {
        long start = SystemClock.uptimeMillis();
        if (!WidgetSandboxNative.available()) throw new IllegalStateException("libtwidget is missing");
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk)) {
            resources(path -> {
                java.util.zip.ZipEntry entry = zip.getEntry("assets/WidgetSandbox/" + path);
                if (entry == null) throw new java.io.FileNotFoundException(path);
                return zip.getInputStream(entry);
            });
        }
        for (String name : new String[] {"WidgetEngineBackend", "WidgetSandboxBackend", "WidgetSandboxIntl", "WidgetPng", "IWidgetEngine$Stub",
                "IWidgetEngineCallback$Stub$Proxy"}) {
            try {
                Class.forName("org.telegram.utils.twidget." + name);
            } catch (Throwable ignored) {
            }
        }
        if (org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION) Log.i(TAG, "app zygote: library and bundles in " + (SystemClock.uptimeMillis() - start) + " ms");
    }

    private static final String TAG = "WidgetEngine";
    private static final String PROCESS_SUFFIX = ":widgets";
    private static volatile String processName;
    private static String resources;
    private static final ThreadPoolExecutor DESTROY = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(), runnable -> {
        Thread thread = new Thread(runnable, "widget-engine-destroy");
        thread.setDaemon(true);
        return thread;
    });

    public static final int SESSIONS_PER_PROCESS = 4;
    public static final String EXTRA_SHARED = "shared";
    private static final int THREADS_PER_SESSION = 5, THREADS_AHEAD = 1;

    public static boolean isEngineProcess() {
        if (Build.VERSION.SDK_INT >= 28 && android.os.Process.isIsolated()) return true;
        String name = processName;
        if (name == null) {
            try (InputStream input = new FileInputStream("/proc/self/cmdline")) {
                byte[] buffer = new byte[256];
                int length = input.read(buffer);
                int end = 0;
                while (end < Math.max(0, length) && buffer[end] != 0) end++;
                name = new String(buffer, 0, end, StandardCharsets.UTF_8);
            } catch (Exception error) {
                name = "";
            }
            processName = name;
        }
        return name.contains(PROCESS_SUFFIX);
    }

    private final IWidgetEngine.Stub engine = new IWidgetEngine.Stub() {
        @Override
        public long create(byte[] html, byte[] theme, float width, float density, int cpuMultiplier, byte[] locale,
                byte[] storage, byte[] sdk, byte[] stoppedLabel, boolean visible, IWidgetEngineCallback callback) {
            if (!WidgetSandboxNative.available()) throw new IllegalStateException(noLibrary());
            if (unfiltered) throw new IllegalStateException(NO_FILTER);
            long start = SystemClock.uptimeMillis();
            String key = resources(assets(getAssets()));
            long bundles = SystemClock.uptimeMillis() - start;
            long session = WidgetSandboxNative.create(key.getBytes(StandardCharsets.UTF_8), html, theme, width, density,
                    cpuMultiplier, locale, storage, sdk, stoppedLabel, visible, new WidgetEngineBackend(callback, density));
            Memory.sessionStarted();
            if (org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION) Log.i(TAG, "session in " + (SystemClock.uptimeMillis() - start) + " ms (bundles " + bundles + " ms)");
            return session;
        }

        @Override
        public void destroy(long session) {
            DESTROY.execute(() -> {
                WidgetSandboxNative.destroy(session);
                Memory.sessionEnded();
            });
        }

        @Override
        public void visible(long session, boolean visible) {
            WidgetSandboxNative.visible(session, visible);
        }

        @Override
        public void theme(long session, byte[] theme) {
            WidgetSandboxNative.theme(session, theme);
        }

        @Override
        public void width(long session, float width) {
            WidgetSandboxNative.width(session, width);
        }

        @Override
        public void data(long session, byte[] data) {
            WidgetSandboxNative.data(session, data);
        }

        @Override
        public void safeArea(long session, byte[] area) {
            WidgetSandboxNative.safeArea(session, area);
        }

        @Override
        public void answerRequest(long session, long request, int failure, byte[] result) {
            WidgetSandboxNative.answerRequest(session, request, failure, result);
        }

        @Override
        public void repaint(long session) {
            WidgetSandboxNative.repaint(session);
        }

        @Override
        public void tick(long session, float timeMs, boolean frame, boolean animate, boolean paint) {
            WidgetSandboxNative.tick(session, timeMs, frame, animate, paint);
        }

        @Override
        public void touch(long session, int action, float x, float y, int pointer, boolean primary, boolean mouse,
                int modifiers, int button) {
            WidgetSandboxNative.touch(session, action, x, y, pointer, primary, mouse, modifiers, button);
        }

        @Override
        public void hover(long session, int action, float x, float y, int modifiers) {
            WidgetSandboxNative.hover(session, action, x, y, modifiers);
        }

        @Override
        public void warmup() {
            if (unfiltered || !WidgetSandboxNative.available()) return;
            long start = SystemClock.uptimeMillis();
            try {
                String key = resources(assets(getAssets()));
                long bundles = SystemClock.uptimeMillis() - start;
                WidgetEngineBackend.warmFonts(getResources().getDisplayMetrics().density);
                long fonts = SystemClock.uptimeMillis() - start - bundles;
                WidgetSandboxNative.prepare(key.getBytes(StandardCharsets.UTF_8));
                if (org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION) Log.i(TAG, "warm: bundles in " + bundles + " ms, fonts in " + fonts + " ms, the validator in "
                        + (SystemClock.uptimeMillis() - start - bundles - fonts) + " ms");
            } catch (RuntimeException error) {
                Log.e(TAG, "warmup failed", error);
            }
        }

        @Override
        public void files(IBinder gate) {
            if (!WidgetSandboxNative.available()) throw new IllegalStateException(noLibrary());
            if (unfiltered || Build.VERSION.SDK_INT < 29) return;
            fileGate(gate);
            if (org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION) selfTest();
        }

        @Override
        public void debug(boolean conformance, boolean reserved, byte[] limits) {
            if (!org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION || !WidgetSandboxNative.available()) return;
            WidgetSandboxNative.conformance(conformance);
            WidgetSandboxNative.limits(limits);
        }
    };

    private static final boolean SECCOMP_ENFORCE = true;

    private static final boolean SECCOMP_AUDIT_PRIVATE = false;

    static final String NO_LIBRARY = "Widget engine: libtwidget did not load";

    private static String noLibrary() {
        return NO_LIBRARY + ": " + WidgetSandboxNative.loadError();
    }

    static final String NO_FILTER = "Widget engine: no seccomp filter on this device";
    private static volatile boolean unfiltered;

    private static native int installSeccomp(boolean enforce, boolean log, boolean threads, int sdk);
    private static native void exitNow(int status);
    private static native void seccompSelfTest(String[] paths);
    private static native void fileGate(IBinder gate);
    private static String[] selfTestProbes;
    private static boolean selfTested;

    private static synchronized void selfTest() {
        if (selfTested) return;
        selfTested = true;
        seccompSelfTest(selfTestProbes);
    }

    private static final class Memory {
        private static final long MAX_NATIVE_BYTES = 400L << 20, CHECK_MS = 500;
        private static final Object lock = new Object();
        private static int sessions;
        private static boolean started;

        static void start() {
            synchronized (lock) {
                if (started) return;
                started = true;
                Thread thread = new Thread(Memory::watch, "widget-engine-memory");
                thread.setDaemon(true);
                thread.start();
            }
        }

        static void sessionStarted() {
            synchronized (lock) {
                sessions++;
                lock.notifyAll();
            }
        }

        static void sessionEnded() {
            synchronized (lock) {
                sessions = Math.max(0, sessions - 1);
            }
        }

        private static void watch() {
            try {
                while (true) {
                    synchronized (lock) {
                        while (sessions == 0) lock.wait();
                    }
                    long bytes = android.os.Debug.getNativeHeapAllocatedSize();
                    if (bytes > MAX_NATIVE_BYTES) {
                        Log.e(TAG, "native heap " + (bytes >> 20) + " MB, over " + (MAX_NATIVE_BYTES >> 20) + " MB: the engine stops");
                        exitNow(1);
                    }
                    Thread.sleep(CHECK_MS);
                }
            } catch (InterruptedException ignored) {
            }
        }
    }

    private static long createdAt, libraryMs;
    private static boolean filterDone;
    private static volatile boolean noThreads;

    @Override
    public void onCreate() {
        super.onCreate();
        createdAt = SystemClock.uptimeMillis();
        if (!WidgetSandboxNative.available()) Log.e(TAG, noLibrary());
        libraryMs = SystemClock.uptimeMillis() - createdAt;
    }

    @Override
    public IBinder onBind(Intent intent) {
        if (org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION && intent.getBooleanExtra("noFilter", false)) unfiltered = true;
        if (!WidgetSandboxNative.available()) return engine;
        String[] probes = null;
        if (org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION) {
            probes = new String[] {getApplicationInfo().dataDir, "/data/data/" + getPackageName(),
                    "/storage/emulated/0/Android/data/" + getPackageName(), "/storage/emulated/0", "/sdcard"};
        }
        filter(Build.VERSION.SDK_INT < 29 || intent.getBooleanExtra(EXTRA_SHARED, true), probes, getAssets());
        return engine;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (noThreads) exitNow(0);
        return false;
    }

    private static synchronized void filter(boolean shared, String[] probes, AssetManager assets) {
        if (filterDone) return;
        filterDone = true;
        noThreads = !shared;
        long start = SystemClock.uptimeMillis();
        final boolean verbose = org.telegram.messenger.BuildConfig.DEBUG_PRIVATE_VERSION;
        Memory.start();
        DESTROY.prestartCoreThread();
        WidgetEngineBackend.Stats.start();
        try {
            resources(assets(assets));
        } catch (RuntimeException error) {
            Log.e(TAG, "bundles", error);
        }
        android.os.Debug.getNativeHeapAllocatedSize();
        long bundles = SystemClock.uptimeMillis() - start;
        int reserved = shared ? 0 : WidgetSandboxNative.reserveThreads(SESSIONS_PER_PROCESS * THREADS_PER_SESSION + THREADS_AHEAD);
        long threads = SystemClock.uptimeMillis() - start - bundles;
        int seccomp = installSeccomp(SECCOMP_ENFORCE && !(SECCOMP_AUDIT_PRIVATE && verbose), verbose, shared, Build.VERSION.SDK_INT);
        if (seccomp == 0) {
            selfTestProbes = probes;
            if (verbose && Build.VERSION.SDK_INT < 29) selfTest();
        } else if (seccomp == OsConstants.ENOSYS || seccomp == OsConstants.EINVAL) {
            unfiltered = true;
            Log.e(TAG, "no seccomp filter in this kernel (errno " + seccomp + "): the engine makes no session");
            return;
        } else {
            Log.e(TAG, "seccomp filter refused (errno " + seccomp + "): the engine does not start");
            android.os.Process.killProcess(android.os.Process.myPid());
            return;
        }
        if (verbose) Log.i(TAG, "engine up: " + (Build.VERSION.SDK_INT >= 24 ? createdAt - android.os.Process.getStartUptimeMillis() : -1)
                + " ms from fork to onCreate, library " + libraryMs + " ms, bundles " + bundles + " ms, " + (shared ? "shared, threads as needed"
                : reserved + " session threads in " + threads + " ms") + ", seccomp " + (SystemClock.uptimeMillis() - start - bundles - threads)
                + " ms" + (resources != null ? ", bundles from the app zygote" : ""));
    }

    private interface Source {
        InputStream open(String path) throws Exception;
    }

    private static Source assets(AssetManager assets) {
        return path -> assets.open("WidgetSandbox/" + path);
    }

    private static synchronized String resources(Source source) {
        if (resources != null) return resources;
        try {
            String manifest;
            try (InputStream stream = source.open("manifest.txt")) {
                manifest = WidgetSandboxResources.read(stream);
            }
            byte[] sandbox = null, validator = null, renderer = null;
            for (String line : manifest.split("\n")) {
                if (line.isEmpty()) continue;
                String[] fields = line.split(" ", 2);
                byte[] value = asset(source, fields[1]);
                StringBuilder actual = new StringBuilder();
                for (byte b : MessageDigest.getInstance("SHA-256").digest(value)) actual.append(String.format("%02x", b & 255));
                if (!fields[0].equals(actual.toString()))
                    throw new IllegalStateException("Bundle checksum mismatch: " + fields[1]);
                switch (fields[1]) {
                    case "sandbox-bundle.js": sandbox = value; break;
                    case "validator-bundle.js": validator = value; break;
                    case "renderer-bundle.js": renderer = value; break;
                }
            }
            if (sandbox == null || validator == null) throw new IllegalStateException("Widget bundles are missing");
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(manifest.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder("assets:");
            for (int i = 0; i < 12; i++) key.append(String.format("%02x", hash[i] & 255));
            WidgetSandboxNative.registerResources(key.toString().getBytes(StandardCharsets.UTF_8), sandbox, validator,
                    renderer);
            resources = key.toString();
            return resources;
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("Widget bundles: " + error);
        }
    }

    private static byte[] asset(Source source, String path) throws Exception {
        if (path.contains("..") || path.startsWith("/")) throw new IllegalArgumentException("Invalid bundle path");
        try (InputStream input = source.open("WidgetJS/" + path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }
}
