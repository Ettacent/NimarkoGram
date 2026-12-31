/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.utils.twidget;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;

import org.telegram.messenger.AppGlobalConfig;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

final class WidgetRemoteEngine extends WidgetEngine {
    static final WidgetRemoteEngine INSTANCE = new WidgetRemoteEngine();

    private static final long BIND_TIMEOUT_MS = 10_000, CREATE_TIMEOUT_MS = 15_000, IDLE_UNBIND_MS = 30_000,
            REUSE_MS = 5_000, BACKGROUND_TRIM_MS = 30_000, SPARE_RETRY_MS = 60_000, EXPECT_MS = 4_000, REFILL_MS = 250;
    private static final int EXTRA_SPARES = 3;
    private static final int PROCESSES_LIMIT = 8, PROCESSES_DEFAULT = 6;
    private static final int SPARE_FAILURES = 3;
    private static final int MAX_LARGE = 16 * 1024 * 1024;
    static final int MAX_TEXT = 256 * 1024;
    private static final int SESSION_CALLS = 4, ALL_CALLS = 12;
    private static final int SIGNALS_PER_SECOND = 1000, SIGNALS_BURST = 2000, MAX_SIGNAL = 1024 * 1024;

    private static final Executor DIRECT = Runnable::run;

    private final Object lock = new Object();
    private final Executor unbindQueue = java.util.concurrent.Executors.newSingleThreadExecutor(
            task -> new Thread(task, "WidgetUnbind"));
    private int closing;
    private boolean refillAfterClose;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<EngineProcess> processes = new ArrayList<>();
    private final ArrayList<EngineProcess> spares = new ArrayList<>();
    private int expected;
    private long expectUntil;
    private final ConcurrentHashMap<Long, Client> clients = new ConcurrentHashMap<>();
    private final AtomicLong nextId = new AtomicLong();
    private final Semaphore calls = new Semaphore(ALL_CALLS);
    private Context context;
    private boolean kept, foreground = true, accountReady;
    private int nextProcess, spareFailures;
    private long spareRetryAt;
    private long settledAt;
    private static final long SETTLE_MS = 1_000;
    private boolean forked = Build.VERSION.SDK_INT >= 29;
    private Boolean lowRam;
    private volatile String unsupported;
    private boolean libraryChecked;

    private boolean shouldKeepSpare() {
        return kept && foreground && accountReady;
    }

    private WidgetRemoteEngine() {}

    private int maxProcesses() {
        if (Build.VERSION.SDK_INT < 29) return 1;
        if (lowRam == null && context != null) {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            lowRam = manager != null && manager.isLowRamDevice();
        }
        if (lowRam != null && lowRam) return 1;
        int asked = PROCESSES_DEFAULT;
        try {
            asked = AppGlobalConfig.getInstance(UserConfig.selectedAccount).widgetsProcesses.get();
        } catch (Exception ignored) {
        }
        return Math.max(1, Math.min(PROCESSES_LIMIT, asked));
    }

    void prewarm(Context context) {
        boolean hasAccount = UserConfig.getActivatedAccountsCount() > 0;
        synchronized (lock) {
            if (this.context == null) this.context = context.getApplicationContext();
            kept = true;
            foreground = true;
            main.removeCallbacks(trim);
            accountReady = hasAccount;
            if (accountReady) {
                topUp();
            } else {
                main.removeCallbacks(refill);
                expectUntil = 0;
                for (EngineProcess process : new ArrayList<>(processes)) {
                    if (process.live == 0) close(process);
                }
            }
        }
    }

    void expect() {
        boolean hasAccount = UserConfig.getActivatedAccountsCount() > 0;
        synchronized (lock) {
            accountReady = hasAccount;
            if (!shouldKeepSpare() || maxProcesses() <= 1) return;
            long now = SystemClock.elapsedRealtime();
            if (now >= expectUntil) expected = 1;
            expected = Math.min(1 + EXTRA_SPARES, expected + 1);
            expectUntil = now + EXPECT_MS;
            topUp();
        }
        main.removeCallbacks(refill);
        main.postDelayed(refill, EXPECT_MS + 50);
    }

    private final Runnable refill = () -> {
        synchronized (lock) {
            int wanted = SystemClock.elapsedRealtime() < expectUntil ? expected : 1;
            while (spares.size() > wanted) close(spares.get(spares.size() - 1));
            topUp();
        }
    };

    void background() {
        synchronized (lock) {
            foreground = false;
        }
        main.removeCallbacks(trim);
        main.postDelayed(trim, BACKGROUND_TRIM_MS);
    }

    private final Runnable trim = () -> {
        synchronized (lock) {
            if (foreground) return;
            for (EngineProcess process : new ArrayList<>(processes)) {
                if (process.live == 0) close(process);
            }
        }
    };

    private final class EngineProcess implements ServiceConnection, IBinder.DeathRecipient {
        final int id;
        final boolean fromZygote;
        final boolean shared;
        volatile IWidgetEngine engine;
        int live, creating;
        boolean used, closed, warm;
        long key;
        volatile int pid;
        final long startedAt = SystemClock.uptimeMillis();
        final Runnable bindTimeout = () -> {
            synchronized (lock) {
                if (closed || engine != null || used || live != 0) return;
                spareFailures = SPARE_FAILURES;
                spareRetryAt = SystemClock.elapsedRealtime() + SPARE_RETRY_MS;
                close(this);
            }
        };
        final Runnable idle = () -> {
            synchronized (lock) {
                if (closed || live > 0 || maxProcesses() <= 1 && shouldKeepSpare()) return;
                close(this);
                topUp();
            }
        };

        EngineProcess(int id, boolean fromZygote, boolean shared) {
            this.id = id;
            this.fromZygote = fromZygote;
            this.shared = shared;
        }

        boolean full() {
            return !shared && live >= WidgetEngineService.SESSIONS_PER_PROCESS;
        }

        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (lock) {
                if (closed) return;
                try {
                    binder.linkToDeath(this, 0);
                } catch (RemoteException error) {
                    return;
                }
                IWidgetEngine connected = IWidgetEngine.Stub.asInterface(binder);
                try {
                    connected.files(WidgetFileGate.instance());
                } catch (RemoteException error) {
                    return;
                } catch (RuntimeException error) {
                    String message = error.getMessage();
                    if (message != null && message.startsWith(WidgetEngineService.NO_LIBRARY)) off(WidgetEngineService.NO_LIBRARY, message);
                    close(this);
                    return;
                }
                engine = connected;
                main.removeCallbacks(bindTimeout);
                if (BuildVars.LOGS_ENABLED)
                    android.util.Log.d("WidgetEngine", "process " + id + " up in " + (SystemClock.uptimeMillis() - startedAt) + " ms"
                            + (fromZygote ? " (app zygote)" : ""));
                if (warm) {
                    try {
                        connected.warmup();
                    } catch (RemoteException ignored) {
                    }
                }
                lock.notifyAll();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            lost(this, "died");
        }

        @Override
        public void onBindingDied(ComponentName name) {
            lost(this, "died");
        }

        @Override
        public void onNullBinding(ComponentName name) {
            lost(this, "no binding");
        }

        @Override
        public void binderDied() {
            lost(this, "died");
        }
    }

    private EngineProcess start(boolean warm) {
        checkLibrary();
        if (unsupported != null) throw new IllegalStateException(unsupported);
        boolean zygote = forked;
        boolean shared = maxProcesses() <= 1;
        EngineProcess created = new EngineProcess(++nextProcess, zygote, shared);
        created.warm = warm;
        Intent intent = new Intent(context, zygote ? WidgetEngineService.Forked.class : WidgetEngineService.class);
        intent.putExtra(WidgetEngineService.EXTRA_SHARED, shared);
        int flags = Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT;
        boolean bound;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                bound = context.bindIsolatedService(intent, flags, "w" + created.id, DIRECT, created);
            } else {
                bound = context.bindService(intent, created, flags);
            }
        } catch (RuntimeException error) {
            FileLog.e(error);
            bound = false;
        }
        if (!bound) {
            close(created);
            if (zygote) {
                forked = false;
                return start(warm);
            }
            throw new IllegalStateException("Widget engine service is unavailable");
        }
        if (created.closed) throw new IllegalStateException("Widget engine did not start");
        processes.add(created);
        if (warm && created.engine == null && !created.closed) {
            main.postDelayed(created.bindTimeout, BIND_TIMEOUT_MS);
        }
        return created;
    }

    private void checkLibrary() {
        if (libraryChecked || context == null) return;
        libraryChecked = true;
        try {
            ApplicationInfo info = context.getApplicationInfo();
            if ((info.flags & ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS) != 0 && info.nativeLibraryDir != null
                    && !new File(info.nativeLibraryDir, "libtwidget.so").isFile()) {
                off(WidgetEngineService.NO_LIBRARY, WidgetEngineService.NO_LIBRARY + ": no libtwidget.so in " + info.nativeLibraryDir);
            }
        } catch (RuntimeException error) {
            FileLog.e(error);
        }
    }

    private void off(String reason, String details) {
        if (unsupported != null) return;
        unsupported = reason;
        if (WidgetEngineService.NO_LIBRARY.equals(reason)) FileLog.e(new IllegalStateException("widgets are off: " + details));
        else FileLog.e("widgets are off: " + details);
        for (EngineProcess other : new ArrayList<>(processes)) {
            if (other.live == 0) close(other);
        }
    }

    private void topUp() {
        if (context == null || !shouldKeepSpare()) return;
        if (closing != 0) {
            refillAfterClose = true;
            return;
        }
        checkLibrary();
        if (unsupported != null) return;
        int max = maxProcesses();
        try {
            long now = SystemClock.elapsedRealtime();
            if (Build.VERSION.SDK_INT < 29 && now < settledAt) {
                main.removeCallbacks(refill);
                main.postDelayed(refill, settledAt - now + 20);
                return;
            }
            boolean mayStart = spareFailures < SPARE_FAILURES || now >= spareRetryAt;
            if (max <= 1) {
                if (processes.isEmpty() && mayStart) start(true);
                return;
            }
            int wanted = now < expectUntil ? expected : 1;
            while (closing == 0 && spares.size() < wanted && processes.size() < max && mayStart) {
                spares.add(start(true));
            }
        } catch (RuntimeException error) {
            FileLog.e(error);
        }
    }

    private EngineProcess acquire(long key, ArrayList<Client> evicted) {
        int max = maxProcesses();
        EngineProcess process = null;
        if (max > 1) {
            if (key != 0) {
                for (EngineProcess candidate : processes) {
                    if (candidate.live == 0 && candidate.used && candidate.key == key && candidate.engine != null) {
                        process = candidate;
                        break;
                    }
                }
            }
            if (process == null && !spares.isEmpty()) {
                process = spares.get(0);
                for (EngineProcess candidate : spares) {
                    if (candidate.engine != null) {
                        process = candidate;
                        break;
                    }
                }
                spares.remove(process);
            }
            if (process == null) {
                if (closing != 0 && processes.size() + closing >= max) return null;
                if (processes.size() >= max) {
                    for (EngineProcess candidate : processes) {
                        if (candidate.live == 0 && candidate.used) {
                            close(candidate);
                            return null;
                        }
                    }
                }
                if (processes.size() < max) process = start(false);
            }
            if (process == null && key != 0) {
                for (EngineProcess candidate : processes) {
                    if (candidate.used && candidate.key == key && !candidate.full() && (process == null || candidate.live < process.live))
                        process = candidate;
                }
            }
            if (process == null) {
                EngineProcess victim = victim();
                if (victim == null) return null;
                Iterator<Map.Entry<Long, Client>> it = clients.entrySet().iterator();
                while (it.hasNext()) {
                    Client client = it.next().getValue();
                    if (client.process == victim) {
                        evicted.add(client);
                        it.remove();
                    }
                }
                if (BuildVars.LOGS_ENABLED)
                    android.util.Log.d("WidgetEngine", "process " + victim.id + " with " + victim.live + " sessions makes room for another bot");
                close(victim);
                return null;
            }
        } else {
            for (EngineProcess candidate : processes) {
                if (!candidate.full()) {
                    process = candidate;
                    break;
                }
            }
            if (process == null) {
                if (closing != 0) return null;
                long wait;
                while (Build.VERSION.SDK_INT < 29 && (wait = settledAt - SystemClock.elapsedRealtime()) > 0) {
                    try {
                        lock.wait(wait);
                    } catch (InterruptedException interrupted) {
                        throw new IllegalStateException("Widget engine did not start");
                    }
                    if (!processes.isEmpty()) return acquire(key, evicted);
                    if (closing != 0) return null;
                }
                process = start(false);
            }
        }
        main.removeCallbacks(process.idle);
        main.removeCallbacks(process.bindTimeout);
        if (!process.used) process.key = key;
        else if (process.key != key) process.key = 0;
        process.used = true;
        process.live++;
        process.creating++;
        return process;
    }

    private EngineProcess victim() {
        EngineProcess hidden = null, extra = null;
        for (EngineProcess candidate : processes) {
            if (!candidate.used || candidate.live == 0 || candidate.creating > 0) continue;
            boolean shown = false;
            for (Client client : clients.values()) {
                if (client.process == candidate && client.backend.session().shown()) {
                    shown = true;
                    break;
                }
            }
            if (!shown) {
                if (hidden == null || candidate.live < hidden.live) hidden = candidate;
                continue;
            }
            if (candidate.key == 0) continue;
            int owned = 0;
            for (EngineProcess other : processes) {
                if (other.used && other.key == candidate.key) owned++;
            }
            if (owned > 1 && (extra == null || candidate.live < extra.live)) extra = candidate;
        }
        return hidden != null ? hidden : extra;
    }

    private void release(EngineProcess process) {
        if (process.closed || --process.live > 0) return;
        lock.notifyAll();
        main.removeCallbacks(process.idle);
        if (maxProcesses() <= 1) {
            if (!shouldKeepSpare()) main.postDelayed(process.idle, IDLE_UNBIND_MS);
        } else if (process.key != 0) {
            main.postDelayed(process.idle, REUSE_MS);
        } else {
            close(process);
            topUp();
        }
    }

    private void close(EngineProcess process) {
        if (process.closed) return;
        process.closed = true;
        process.engine = null;
        boolean wasBound = processes.remove(process);
        spares.remove(process);
        main.removeCallbacks(process.idle);
        main.removeCallbacks(process.bindTimeout);
        closing++;
        unbindQueue.execute(() -> {
            Context owner;
            synchronized (lock) {
                owner = context;
            }
            try {
                owner.unbindService(process);
            } catch (RuntimeException ignored) {
            } finally {
                synchronized (lock) {
                    if (wasBound && Build.VERSION.SDK_INT < 29) {
                        settledAt = SystemClock.elapsedRealtime() + SETTLE_MS;
                    }
                    closing--;
                    lock.notifyAll();
                    if (closing == 0 && refillAfterClose) {
                        refillAfterClose = false;
                        topUp();
                    }
                }
            }
        });
        lock.notifyAll();
    }

    private void lost(EngineProcess process, String why) {
        ArrayList<Client> dead = new ArrayList<>();
        synchronized (lock) {
            if (process.closed) return;
            Iterator<Map.Entry<Long, Client>> it = clients.entrySet().iterator();
            while (it.hasNext()) {
                Client client = it.next().getValue();
                if (client.process == process) {
                    dead.add(client);
                    it.remove();
                }
            }
            if (why != null) {
                if (process.engine == null && process.fromZygote) forked = false;
                if (!process.used && ++spareFailures >= SPARE_FAILURES) spareRetryAt = SystemClock.elapsedRealtime() + SPARE_RETRY_MS;
            }
            close(process);
            topUp();
        }
        if (why != null) logExit(process, why, dead.size());
        for (Client client : dead) client.backend.session().onEngineDied();
    }

    private void logExit(EngineProcess process, String why, int sessions) {
        String line = "widget engine process " + process.id + " " + why + " with " + sessions + " sessions";
        android.util.Log.w("WidgetEngine", line);
        if (Build.VERSION.SDK_INT < 30 || process.pid == 0 || context == null) {
            FileLog.d(line);
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            String reason = "";
            try {
                ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                List<android.app.ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(context.getPackageName(), process.pid, 1);
                if (!exits.isEmpty()) {
                    android.app.ApplicationExitInfo exit = exits.get(0);
                    reason = ": exit reason " + exit.getReason() + ", status " + exit.getStatus() + ", " + exit.getDescription()
                            + ", rss " + (exit.getRss() >> 10) + " MB";
                }
            } catch (Exception ignored) {
            }
            android.util.Log.w("WidgetEngine", "process " + process.id + reason);
            FileLog.d(line + reason);
        }, 700);
    }

    @Override
    long create(Context context, String html, String theme, float width, float density,
            int cpuMultiplier, String locale, String storage, String sdk, String stoppedLabel, boolean visible,
            WidgetSandboxBackend backend) throws Exception {
        String off = unsupported;
        if (off != null) throw new IllegalStateException(off);
        long start = SystemClock.uptimeMillis();
        long key = backend.session().processKey;
        EngineProcess process = null;
        IWidgetEngine engine = null;
        boolean cold = false;
        ArrayList<Client> evicted = new ArrayList<>();
        try {
            synchronized (lock) {
                if (this.context == null) this.context = context.getApplicationContext();
                for (int attempt = 0; attempt < 2 && engine == null; attempt++) {
                    if (unsupported != null) throw new IllegalStateException(unsupported);
                    long deadline = SystemClock.elapsedRealtime() + BIND_TIMEOUT_MS;
                    while ((process = acquire(key, evicted)) == null) {
                        long left = deadline - SystemClock.elapsedRealtime();
                        if (left <= 0) throw new IllegalStateException("Widget engine: every process shows another bot's widget");
                        lock.wait(Math.min(left, 500));
                    }
                    cold |= process.engine == null;
                    while (process.engine == null && !process.closed) {
                        long left = deadline - SystemClock.elapsedRealtime();
                        if (left <= 0) break;
                        lock.wait(left);
                    }
                    engine = process.engine;
                    if (engine == null) {
                        process.creating--;
                        if (!process.closed) {
                            if (process.fromZygote) forked = false;
                            close(process);
                        }
                    }
                }
                if (engine == null) throw new IllegalStateException("Widget engine did not start");
            }
        } finally {
            for (Client client : evicted) client.backend.session().onEngineEvicted();
        }
        long bound = SystemClock.uptimeMillis() - start;
        main.removeCallbacks(refill);
        main.postDelayed(refill, REFILL_MS);
        Client client = new Client(process, backend);
        final EngineProcess made = process;
        Runnable stuck = () -> lost(made, "did not make a session in " + CREATE_TIMEOUT_MS + " ms");
        main.postDelayed(stuck, CREATE_TIMEOUT_MS);
        long nativeId;
        try {
            nativeId = engine.create(utf8(html), utf8(theme), width, density, cpuMultiplier, utf8(locale),
                    utf8(storage), utf8(sdk), utf8(stoppedLabel), visible, client);
        } catch (Exception error) {
            String message = error instanceof IllegalStateException ? error.getMessage() : null;
            synchronized (lock) {
                process.creating--;
                release(process);
                if (WidgetEngineService.NO_FILTER.equals(message)) {
                    off(WidgetEngineService.NO_FILTER, "the kernel has no seccomp filter for the engine's process");
                } else if (message != null && message.startsWith(WidgetEngineService.NO_LIBRARY)) {
                    off(WidgetEngineService.NO_LIBRARY, message);
                }
            }
            throw error;
        } finally {
            main.removeCallbacks(stuck);
        }
        client.nativeId = nativeId;
        if (BuildVars.LOGS_ENABLED)
            android.util.Log.d("WidgetEngine", "create " + (SystemClock.uptimeMillis() - start) + " ms in process " + process.id
                    + (cold ? " (" + bound + " ms to its start)" : ""));
        long id = nextId.incrementAndGet();
        clients.put(id, client);
        boolean died;
        synchronized (lock) {
            process.creating--;
            spareFailures = 0;
            died = process.closed && clients.remove(id) != null;
        }
        if (died) backend.session().onEngineDied();
        return id;
    }

    @Override
    void destroy(long session) {
        Client client = clients.remove(session);
        if (client == null) return;
        IWidgetEngine engine = client.process.engine;
        if (engine != null) {
            try {
                engine.destroy(client.nativeId);
            } catch (RemoteException ignored) {
            }
        }
        synchronized (lock) {
            release(client.process);
        }
    }

    @Override
    void hung(long session) {
        Client client = clients.get(session);
        if (client != null) lost(client.process, "did not answer a tick");
    }

    private interface Call {
        void run(IWidgetEngine engine, long session) throws RemoteException;
    }

    private interface Body<T> {
        T run() throws Exception;
    }

    private void call(long session, Call call) {
        Client client = clients.get(session);
        IWidgetEngine engine = client == null ? null : client.process.engine;
        if (engine == null) return;
        try {
            call.run(engine, client.nativeId);
        } catch (RemoteException ignored) {
        }
    }

    @Override
    void visible(long session, boolean visible) {
        call(session, (e, id) -> e.visible(id, visible));
    }

    @Override
    void theme(long session, byte[] theme) {
        call(session, (e, id) -> e.theme(id, theme));
    }

    @Override
    void width(long session, float width) {
        call(session, (e, id) -> e.width(id, width));
    }

    @Override
    void data(long session, byte[] data) {
        call(session, (e, id) -> e.data(id, data));
    }

    @Override
    void safeArea(long session, byte[] area) {
        call(session, (e, id) -> e.safeArea(id, area));
    }

    @Override
    void answerRequest(long session, long request, int failure, byte[] result) {
        call(session, (e, id) -> e.answerRequest(id, request, failure, result));
    }

    @Override
    void repaint(long session) {
        call(session, IWidgetEngine::repaint);
    }

    @Override
    void tick(long session, float timeMs, boolean frame, boolean animate, boolean paint) {
        call(session, (e, id) -> e.tick(id, timeMs, frame, animate, paint));
    }

    @Override
    void touch(long session, int action, float x, float y, int pointer, boolean primary, boolean mouse, int modifiers,
            int button) {
        call(session, (e, id) -> e.touch(id, action, x, y, pointer, primary, mouse, modifiers, button));
    }

    @Override
    void hover(long session, int action, float x, float y, int modifiers) {
        call(session, (e, id) -> e.hover(id, action, x, y, modifiers));
    }

    private final class Client extends IWidgetEngineCallback.Stub {
        final EngineProcess process;
        final WidgetSandboxBackend backend;
        volatile long nativeId;
        private final ByteArrayOutputStream large = new ByteArrayOutputStream();
        private final Semaphore own = new Semaphore(SESSION_CALLS);
        private double signals = SIGNALS_BURST;
        private long signalsAt = SystemClock.elapsedRealtime();

        private synchronized boolean signalAllowed() {
            long now = SystemClock.elapsedRealtime();
            signals = Math.min(SIGNALS_BURST, signals + (now - signalsAt) * (SIGNALS_PER_SECOND / 1000.0));
            signalsAt = now;
            if (signals < 1) return false;
            signals--;
            return true;
        }

        Client(EngineProcess process, WidgetSandboxBackend backend) {
            this.process = process;
            this.backend = backend;
        }

        private <T> T guard(Body<T> body) {
            if (process.pid == 0) process.pid = Binder.getCallingPid();
            if (!own.tryAcquire()) throw new IllegalStateException("Widget engine: too many calls at once");
            try {
                if (!calls.tryAcquire()) throw new IllegalStateException("Widget engine: too many calls at once");
                try {
                    return body.run();
                } finally {
                    calls.release();
                }
            } catch (Throwable error) {
                throw new IllegalStateException(error.getClass().getSimpleName() + ": " + error.getMessage());
            } finally {
                own.release();
            }
        }

        private synchronized byte[] large(byte[] value) {
            if (value != null) return value;
            byte[] whole = large.toByteArray();
            large.reset();
            return whole;
        }

        @Override
        public void part(byte[] value) {
            guard(() -> {
                synchronized (this) {
                    if (value == null || large.size() + value.length > MAX_LARGE) {
                        large.reset();
                        throw new IllegalStateException("Widget engine: argument too large");
                    }
                    large.write(value, 0, value.length);
                }
                return null;
            });
        }

        @Override
        public float[] defineFont(int id, byte[] families, float size, int weight, boolean italic, byte[] features) {
            return guard(() -> backend.defineFont(id, families, size, weight, italic, features));
        }

        @Override
        public float textWidth(int id, byte[] text) {
            return guard(() -> {
                if (text == null || text.length > MAX_TEXT) throw new IllegalArgumentException("Text too long");
                return backend.textWidth(id, text);
            });
        }

        @Override
        public void deleteFont(int id) {
            guard(() -> {
                backend.deleteFont(id);
                return null;
            });
        }

        @Override
        public void defineImage(int id, int width, int height, byte[] pixels) {
            guard(() -> {
                backend.defineImage(id, width, height, large(pixels));
                return null;
            });
        }

        @Override
        public void record(byte[] list, byte[] composition, double clock, int width, int height, float density,
                float layoutMs, int passes, int builds) {
            guard(() -> {
                byte[] whole = large(list);
                if (width < 0 || height < 0 || width > 16384 || height > 16384 || !(density > 0 && density <= 10))
                    throw new IllegalArgumentException("Frame size");
                backend.record(whole, composition == null ? new byte[] {'{', '}'} : composition, clock, width, height,
                        density, layoutMs, passes, builds);
                return null;
            });
        }

        @Override
        public void recordLayer(int index, int version, byte[] list) {
            guard(() -> {
                backend.recordLayer(index, version, large(list));
                return null;
            });
        }

        @Override
        public void selectableText(byte[] runs) {
            guard(() -> {
                backend.selectableText(large(runs));
                return null;
            });
        }

        @Override
        public void signal(int kind, byte[] message) {
            guard(() -> {
                byte[] whole = large(message);
                if (whole.length > MAX_SIGNAL) throw new IllegalArgumentException("Signal too long");
                if (!signalAllowed()) throw new IllegalStateException("Widget engine: too many signals");
                backend.signal(kind, whole);
                return null;
            });
        }

        @Override
        public void state(int bits, float delay) {
            try {
                backend.state(bits, delay);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void canvasRun(int id, int width, int height, int[] ops) {
            guard(() -> {
                backend.canvasRun(id, width, height, ops == null ? new int[0] : ops);
                return null;
            });
        }

        @Override
        public byte[] canvasRead(int id, int x, int y, int width, int height) {
            return guard(() -> backend.canvasRead(id, x, y, width, height));
        }

        @Override
        public void canvasRelease(int id) {
            guard(() -> {
                backend.canvasRelease(id);
                return null;
            });
        }
    }
}
