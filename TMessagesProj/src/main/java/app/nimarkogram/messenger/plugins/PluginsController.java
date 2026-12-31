/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins;

import org.telegram.tlgen.*;
import app.nimarkogram.messenger.banners.BannerController;
import app.nimarkogram.messenger.plugins.intents.IntentsController;
import app.nimarkogram.messenger.plugins.ui.PluginUiRegistry;
import app.nimarkogram.messenger.plugins.utils.PluginsWatchdog;
import app.nimarkogram.messenger.utils.AppRestartHelper;
import java.util.Objects;
import java.util.function.Predicate;

import android.content.SharedPreferences;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import com.chaquo.python.PyObject;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.plugins.hooks.EventHookRecord;
import app.nimarkogram.messenger.plugins.hooks.HookRecord;
import app.nimarkogram.messenger.plugins.partial.PartialHooks;
import app.nimarkogram.messenger.plugins.hooks.MenuItemRecord;
import app.nimarkogram.messenger.plugins.hooks.PluginsHooks;
import app.nimarkogram.messenger.plugins.hooks.XposedHookRecord;
import app.nimarkogram.messenger.plugins.models.SettingItem;
import app.nimarkogram.messenger.plugins.models.EditTextSetting;
import app.nimarkogram.messenger.plugins.models.InputSetting;
import app.nimarkogram.messenger.plugins.models.SelectorSetting;
import app.nimarkogram.messenger.plugins.models.SwitchSetting;
import app.nimarkogram.messenger.plugins.ui.PluginsActivity;
import app.nimarkogram.messenger.plugins.ui.components.InstallPluginBottomSheet;
import app.nimarkogram.messenger.plugins.ui.components.SafeModeBottomSheet;
import app.nimarkogram.messenger.plugins.utils.ClassProxy;
import app.nimarkogram.messenger.plugins.utils.MenuContextBuilder;
import app.nimarkogram.messenger.plugins.utils.NativeCrashHandler;
import app.nimarkogram.messenger.plugins.utils.PluginCrashReports;
import app.nimarkogram.messenger.utils.chats.ChatUtils;
import de.robv.android.xposed.XC_MethodHook;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.function.Supplier;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ForegroundDetector;
import org.telegram.ui.LaunchActivity;

public class PluginsController implements PluginsHooks {
    public static final String PREF_PLUGIN_ENABLED_KEY_PREFIX = "plugin_enabled_";
    private static final long ENGINE_INIT_TIMEOUT_MS = 90_000L;
    private static final long ENGINE_SHUTDOWN_TIMEOUT_MS = 30_000L;
    public static final ConcurrentHashMap<String, PluginsEngine> engines = new ConcurrentHashMap<>();
    private static final DispatchQueue pluginRegistryCleanupQueue =
            new DispatchQueue("pluginRegistryCleanupQueue");
    private final PluginsWatchdog watchdog =
            new PluginsWatchdog(this);
    private final Object controllerLifecycleLock = new Object();
    private final Object appLifecycleLock = new Object();
    private boolean appResumed;
    private long appLifecycleGeneration;
    private long deliveredStartEpoch = -1;
    private long deliveredResumeGeneration = -1;
    private long deliveredResumeEpoch = -1;
    private final ArrayList<Runnable> shutdownCompletionCallbacks =
            new ArrayList<>();
    private final ArrayList<Runnable> initializationCompletionCallbacks =
            new ArrayList<>();
    private boolean shutdownInProgress;
    private boolean initializationInProgress;
    private long initializationAttempt;
    private long initializationProgressAt;
    private boolean initializationForegroundListenerAttached;
    private final ForegroundDetector.Listener initializationForegroundListener = new ForegroundDetector.Listener() {
        @Override public void onBecameForeground() {
            reportInitializationProgress(getInitializationAttempt());
        }
        @Override public void onBecameBackground() {
            reportInitializationProgress(getInitializationAttempt());
        }
    };
    private boolean shutdownRequiresProcessRestart;
    private final AtomicLong controllerLifecycleEpoch =
            new AtomicLong(1L);

    public PluginsWatchdog getWatchdog() { return watchdog; }

    static {
        engines.put(PluginsConstants.PYTHON, new com.exteragram.messenger.plugins.PythonPluginsEngine());
    }

    private volatile Map<String, List<EventHookRecord>> exactMatchEventHooksCache;
    public File pluginsDir;
    private volatile List<EventHookRecord> substringMatchEventHooksCache;
    public final ConcurrentHashMap<String, Plugin> plugins = new ConcurrentHashMap<>();
    public final ConcurrentHashMap<String, List<SettingItem>> settings = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PluginRuntimeToken> settingsRuntimeTokens =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> settingsUiRevisions =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> settingsUiCompletedResets =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, MenuItemRecord> menuItemsById = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<MenuItemRecord>> menuItemsByMenuType = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<HookRecord>> hooks = new ConcurrentHashMap<>();
    private static final class InterestedPlugin {
        final String pluginId;
        final PluginRuntimeToken runtimeToken;

        final String eventName;

        InterestedPlugin(String pluginId, PluginRuntimeToken runtimeToken, String eventName) {
            this.eventName = eventName;
            this.pluginId = pluginId;
            this.runtimeToken = runtimeToken;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof InterestedPlugin)) return false;
            InterestedPlugin that = (InterestedPlugin) other;
            return Objects.equals(pluginId, that.pluginId)
                    && Objects.equals(runtimeToken, that.runtimeToken);
        }

        @Override
        public int hashCode() {
            return Objects.hash(pluginId, runtimeToken);
        }
    }

    private final ConcurrentHashMap<String, List<InterestedPlugin>>
            interestedPluginsCache = new ConcurrentHashMap<>();
    private final AtomicLong interestedPluginsRevision = new AtomicLong();
    private final Object hooksCacheLock = new Object();
    private volatile boolean hooksCacheDirty = true;
    public SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("plugin_settings", 0);
    private final Set<String> enablingInProgress =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<String> startupActivations =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    public static final int RUNTIME_TASK_DROP = 0;
    public static final int RUNTIME_TASK_WAIT = 1;
    public static final int RUNTIME_TASK_RUN = 2;

    public static final class PluginRuntimeToken {
        private final String pluginId;
        private final int generation;
        private final long instanceId;

        private static final CountDownLatch RETIRED = new CountDownLatch(0);
        private final AtomicReference<CountDownLatch> stopLatch =
                new AtomicReference<>(new CountDownLatch(1));
        private final AtomicBoolean cleanupPending = new AtomicBoolean();
        private volatile Thread cleanupThread;

        public void markCleanupPending() {
            cleanupPending.set(true);
        }

        public boolean isCleanupThread() {
            return cleanupThread == Thread.currentThread();
        }

        public boolean isStopEventSet() {
            return stopLatch.get().getCount() == 0;
        }

        public void setStopEvent() {
            stopLatch.get().countDown();
        }

        public boolean awaitStopEvent(long timeoutNanos) throws InterruptedException {
            CountDownLatch latch = stopLatch.get();
            if (timeoutNanos >= 0) return latch.await(timeoutNanos, TimeUnit.NANOSECONDS);
            latch.await();
            return true;
        }

        public void clearStopEvent() {
            CountDownLatch previous = stopLatch.get();
            if (previous != RETIRED && previous.getCount() == 0) {
                stopLatch.compareAndSet(previous, new CountDownLatch(1));
            }
        }

        PluginRuntimeToken(String pluginId, int generation, long instanceId) {
            this.pluginId = pluginId;
            this.generation = generation;
            this.instanceId = instanceId;
        }

        public String getPluginId() {
            return pluginId;
        }

        public int getGeneration() {
            return generation;
        }

        public long getInstanceId() {
            return instanceId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof PluginRuntimeToken)) return false;
            PluginRuntimeToken token = (PluginRuntimeToken) other;
            return generation == token.generation
                    && instanceId == token.instanceId
                    && Objects.equals(pluginId, token.pluginId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(pluginId, generation, instanceId);
        }

        @Override
        public String toString() {
            return pluginId + '@' + generation + '#' + instanceId;
        }
    }

    private enum RuntimeState {
        PREPARING,
        ACTIVE,
        REVOKED
    }

    private static final class RuntimeSlot {
        final PluginRuntimeToken token;
        volatile RuntimeState state;
        int activeCalls;
        final ArrayList<Runnable> quiescenceListeners = new ArrayList<>();
        final ArrayList<WeakReference<RuntimeCallbackHolder>> callbackHolders =
                new ArrayList<>();
        final ArrayList<RuntimeCallbackHolder> preparingCallbacks =
                new ArrayList<>();

        RuntimeSlot(PluginRuntimeToken token) {
            this.token = token;
            this.state = RuntimeState.PREPARING;
        }
    }

    public interface RuntimeCallbackHolder {
        void onPluginRuntimeActive();
        void revokePluginRuntime();
    }

    private final AtomicLong nextRuntimeInstanceId = new AtomicLong();
    private final ConcurrentHashMap<String, RuntimeSlot> currentRuntimeByPlugin =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, PluginRuntimeToken> lastPreparedRuntimeByPlugin =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<PluginRuntimeToken, RuntimeSlot> runtimeSlotsByToken =
            new ConcurrentHashMap<>();
    private static final int MAX_RETAINED_RUNTIME_SCOPE_DEPTH = 32;

    private static final class RuntimeScopeStack extends ArrayDeque<PluginRuntimeToken> {
        int peakDepth;

        @Override
        public void push(PluginRuntimeToken token) {
            super.push(token);
            peakDepth = Math.max(peakDepth, size());
        }
    }

    private final ThreadLocal<RuntimeScopeStack> runtimeScopes =
            ThreadLocal.withInitial(RuntimeScopeStack::new);
    private final ThreadLocal<PluginRuntimeToken> pluginWorkerRuntime = new ThreadLocal<>();

    public static final class PluginInitializationToken {
        final String pluginId;
        final int generation;

        PluginInitializationToken(String pluginId, int generation) {
            this.pluginId = pluginId;
            this.generation = generation;
        }

        public String getPluginId() {
            return pluginId;
        }

        public int getGeneration() {
            return generation;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof PluginInitializationToken)) return false;
            PluginInitializationToken token = (PluginInitializationToken) other;
            return generation == token.generation
                    && Objects.equals(pluginId, token.pluginId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(pluginId, generation);
        }
    }
    private final ThreadLocal<PluginInitializationToken> initializationPermit = new ThreadLocal<>();
    private final ThreadLocal<PluginRuntimeToken> pluginUnloadPermit =
            new ThreadLocal<>();
    private final ConcurrentHashMap<PluginInitializationToken, AtomicInteger>
            activePluginInitializations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean> pendingToggleState =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<PendingToggleCallback>>
            pendingToggleCallbacks =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> toggleGenerations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> toggleGenerationLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> runtimeEpochs = new ConcurrentHashMap<>();

    private static final class PendingToggleCallback {
        final boolean requestedState;
        final int generation;
        final long lifecycleEpoch;
        final Utilities.Callback<String> callback;

        PendingToggleCallback(
                boolean requestedState, int generation,
                long lifecycleEpoch,
                Utilities.Callback<String> callback) {
            this.requestedState = requestedState;
            this.generation = generation;
            this.lifecycleEpoch = lifecycleEpoch;
            this.callback = callback;
        }
    }

    private static final class PluginCleanup {
        final String pluginId;
        final PluginRuntimeToken runtimeToken;
        final PluginRuntimeToken quiescenceToken;
        final List<HookRecord> detachedHooks;
        final boolean settingsDetached;
        final boolean menuItemsDetached;
        final boolean cleanPythonRegistries;

        PluginCleanup(String pluginId, List<HookRecord> detachedHooks,
                      boolean settingsDetached, boolean menuItemsDetached,
                      boolean cleanPythonRegistries) {
            this(pluginId, null, null, detachedHooks, settingsDetached, menuItemsDetached,
                    cleanPythonRegistries);
        }

        PluginCleanup(String pluginId, PluginRuntimeToken runtimeToken,
                      List<HookRecord> detachedHooks, boolean settingsDetached,
                      boolean menuItemsDetached, boolean cleanPythonRegistries) {
            this(pluginId, runtimeToken, runtimeToken, detachedHooks,
                    settingsDetached, menuItemsDetached, cleanPythonRegistries);
        }

        PluginCleanup(String pluginId, PluginRuntimeToken runtimeToken,
                      PluginRuntimeToken quiescenceToken,
                      List<HookRecord> detachedHooks, boolean settingsDetached,
                      boolean menuItemsDetached, boolean cleanPythonRegistries) {
            this.pluginId = pluginId;
            this.runtimeToken = runtimeToken;
            this.quiescenceToken = quiescenceToken;
            this.detachedHooks = detachedHooks;
            this.settingsDetached = settingsDetached;
            this.menuItemsDetached = menuItemsDetached;
            this.cleanPythonRegistries = cleanPythonRegistries;
        }
    }

    public boolean isEnablingInProgress(String pluginId) {
        return pluginId != null
                && (enablingInProgress.contains(pluginId)
                || startupActivations.contains(pluginId));
    }

    void setPluginStartupActivationPending(
            String pluginId, boolean pending) {
        if (TextUtils.isEmpty(pluginId)) return;
        if (pending) {
            startupActivations.add(pluginId);
        } else {
            startupActivations.remove(pluginId);
        }
    }

    void clearPluginStartupActivations() {
        startupActivations.clear();
    }

    public boolean isTogglingInProgress(String pluginId) {
        return pluginId != null && pendingToggleState.containsKey(pluginId);
    }

    public long getControllerLifecycleEpoch() {
        return controllerLifecycleEpoch.get();
    }

    public boolean isControllerShuttingDown() {
        synchronized (controllerLifecycleLock) {
            return shutdownInProgress;
        }
    }

    private boolean isControllerLifecycleCurrent(long epoch) {
        synchronized (controllerLifecycleLock) {
            return !shutdownInProgress
                    && controllerLifecycleEpoch.get() == epoch;
        }
    }

    public int getPluginToggleGeneration(String pluginId) {
        return TextUtils.isEmpty(pluginId) ? 0 : toggleGenerations.getOrDefault(pluginId, 0);
    }

    private final ThreadLocal<RuntimeCleanupPhase> runtimeCleanupPhases =
            new ThreadLocal<>();

    private final class RuntimeCleanupPhase {
        int depth;
        ArrayList<Runnable> pending;

        public void close(Throwable bodyFailure) {
            if (--depth != 0) return;
            ArrayList<Runnable> resources = pending;
            if (resources == null) return;
            pending = null;
            runtimeCleanupPhases.remove();
            drainRuntimeResources(resources, bodyFailure);
        }
    }

    private RuntimeCleanupPhase beginRuntimeCleanupPhase() {
        RuntimeCleanupPhase phase = runtimeCleanupPhases.get();
        if (phase == null) {
            phase = new RuntimeCleanupPhase();
            runtimeCleanupPhases.set(phase);
        }
        phase.depth++;
        return phase;
    }

    public void releaseRuntimeResource(Runnable resource) {
        releaseRuntimeResource(resource, null);
    }

    public void releaseRuntimeResource(Runnable resource, Throwable bodyFailure) {
        if (resource == null) return;
        RuntimeCleanupPhase phase = runtimeCleanupPhases.get();
        if (phase != null && phase.depth > 0) {
            if (phase.pending == null) phase.pending = new ArrayList<>();
            phase.pending.add(resource);
        } else {
            drainRuntimeResources(Collections.singletonList(resource), bodyFailure);
        }
    }

    private static void drainRuntimeResources(List<Runnable> resources, Throwable bodyFailure) {
        int count = resources.size();
        Throwable[] cleanupFailures = new Throwable[count];
        Throwable[] loggingFailures = new Throwable[count];
        Throwable primary = bodyFailure;

        for (int i = 0; i < count; i++) {
            try {
                resources.get(i).run();
            } catch (Throwable failure) {
                cleanupFailures[i] = failure;
                if (primary == null && isRuntimeCleanupFatal(failure)) {
                    primary = failure;
                }
            }
        }

        for (int i = 0; i < count; i++) {
            Throwable failure = cleanupFailures[i];
            if (failure == null || isRuntimeCleanupFatal(failure)) continue;
            try {
                FileLog.e("NimarkoGram: runtime resource cleanup failed", failure);
            } catch (Throwable loggingFailure) {
                loggingFailures[i] = loggingFailure;
                if (primary == null && isRuntimeCleanupFatal(loggingFailure)) {
                    primary = loggingFailure;
                }
            }
        }

        for (int i = 0; i < count; i++) {
            addRuntimeCleanupSuppressed(primary, cleanupFailures[i]);
            addRuntimeCleanupSuppressed(primary, loggingFailures[i]);
        }
        if (bodyFailure == null && primary != null) {
            if (primary instanceof VirtualMachineError) {
                throw (VirtualMachineError) primary;
            }
            throw (ThreadDeath) primary;
        }
    }

    private static boolean isRuntimeCleanupFatal(Throwable failure) {
        return failure instanceof VirtualMachineError || failure instanceof ThreadDeath;
    }

    private static void addRuntimeCleanupSuppressed(Throwable primary, Throwable failure) {
        if (primary == null || failure == null || primary == failure) return;
        try {
            for (Throwable existing : primary.getSuppressed()) {
                if (existing == failure) return;
            }
            primary.addSuppressed(failure);
        } catch (Throwable ignored) {
        }
    }

    private Object generationLock(String pluginId) {
        return toggleGenerationLocks.computeIfAbsent(pluginId, ignored -> new Object());
    }

    private int nextToggleGeneration(String pluginId) {
        RuntimeCleanupPhase cleanupPhase1 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure1 = null;
        try { synchronized (generationLock(pluginId)) {
            int next = toggleGenerations.getOrDefault(pluginId, 0) + 1;
            toggleGenerations.put(pluginId, next);
            return next;
        } } catch (Throwable cleanupFailure1) {
            cleanupBodyFailure1 = cleanupFailure1;
            throw cleanupFailure1;
        } finally {
            cleanupPhase1.close(cleanupBodyFailure1);
        }
    }

    public PluginRuntimeToken preparePluginRuntime(String pluginId, int generation) {
        if (TextUtils.isEmpty(pluginId)) return null;
        RuntimeCleanupPhase cleanupPhase2 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure2 = null;
        try { synchronized (generationLock(pluginId)) {
            if (!isPluginEnableRequestedLocked(pluginId, generation)) {
                return null;
            }
            RuntimeSlot previous = currentRuntimeByPlugin.get(pluginId);
            if (previous != null) {
                revokeRuntimeSlotLocked(previous);
            }
            PluginRuntimeToken token = new PluginRuntimeToken(
                    pluginId, generation, nextRuntimeInstanceId.incrementAndGet());
            RuntimeSlot slot = new RuntimeSlot(token);
            currentRuntimeByPlugin.put(pluginId, slot);
            runtimeSlotsByToken.put(token, slot);
            lastPreparedRuntimeByPlugin.put(pluginId, token);
            return token;
        } } catch (Throwable cleanupFailure2) {
            cleanupBodyFailure2 = cleanupFailure2;
            throw cleanupFailure2;
        } finally {
            cleanupPhase2.close(cleanupBodyFailure2);
        }
    }

    public PluginRuntimeToken getCurrentPluginRuntime(String pluginId) {
        if (TextUtils.isEmpty(pluginId)) return null;
        RuntimeSlot slot = currentRuntimeByPlugin.get(pluginId);
        return slot != null && slot.state != RuntimeState.REVOKED ? slot.token : null;
    }

    public PluginRuntimeToken captureCurrentPluginRuntime() {
        Deque<PluginRuntimeToken> stack = runtimeScopes.get();
        PluginRuntimeToken scoped = stack.peek();
        if (scoped != null) return scoped;
        PluginRuntimeToken unloading = pluginUnloadPermit.get();
        if (unloading != null) return unloading;

        PluginInitializationToken initialization = initializationPermit.get();
        if (initialization == null) return null;
        RuntimeSlot slot = currentRuntimeByPlugin.get(initialization.pluginId);
        if (slot == null || slot.state == RuntimeState.REVOKED
                || slot.token.generation != initialization.generation) {
            return null;
        }
        return slot.token;
    }

    public PluginRuntimeToken pushPluginWorkerRuntime(PluginRuntimeToken token) {
        if (token == null) throw new IllegalArgumentException("Missing plugin worker runtime");
        PluginRuntimeToken previous = pluginWorkerRuntime.get();
        pluginWorkerRuntime.set(token);
        return previous;
    }

    public void restorePluginWorkerRuntime(
            PluginRuntimeToken token, PluginRuntimeToken previous) {
        if (token == null || !token.equals(pluginWorkerRuntime.get())) {
            pluginWorkerRuntime.remove();
            throw new IllegalStateException("Mismatched plugin worker runtime");
        }
        if (previous == null) pluginWorkerRuntime.remove();
        else pluginWorkerRuntime.set(previous);
    }

    private PluginRuntimeToken captureBadgePluginRuntime() {
        PluginRuntimeToken token = captureCurrentPluginRuntime();
        if (token != null || initializationPermit.get() != null) return token;
        return pluginWorkerRuntime.get();
    }

    public boolean enterPluginRuntime(PluginRuntimeToken token) {
        if (token == null) return false;
        RuntimeCleanupPhase cleanupPhase3 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure3 = null;
        try { synchronized (generationLock(token.pluginId)) {
            boolean unloading = token.equals(pluginUnloadPermit.get());
            if (unloading) {
                RuntimeSlot oldSlot = runtimeSlotsByToken.get(token);
                if (oldSlot == null) {
                    return false;
                }
                oldSlot.activeCalls++;
                runtimeScopes.get().push(token);
                return true;
            }
            if (AppConfig.pluginsSafeMode) return false;
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            if (slot == null || slot.state == RuntimeState.REVOKED
                    || !slot.token.equals(token)
                    || runtimeSlotsByToken.get(token) != slot
                    || toggleGenerations.getOrDefault(token.pluginId, 0) != token.generation) {
                return false;
            }
            if (slot.state == RuntimeState.PREPARING) {
                PluginInitializationToken permit = initializationPermit.get();
                if (permit == null
                        || permit.generation != token.generation
                        || !Objects.equals(
                                permit.pluginId, token.pluginId)
                        || !isPluginEnableRequestedLocked(
                                token.pluginId, token.generation)) {
                    return false;
                }
            }
            slot.activeCalls++;
            runtimeScopes.get().push(token);
            return true;
        } } catch (Throwable cleanupFailure3) {
            cleanupBodyFailure3 = cleanupFailure3;
            throw cleanupFailure3;
        } finally {
            cleanupPhase3.close(cleanupBodyFailure3);
        }
    }

    public void exitPluginRuntime(PluginRuntimeToken token) {
        if (token == null) return;
        RuntimeScopeStack stack = runtimeScopes.get();
        if (!stack.isEmpty() && token.equals(stack.peek())) {
            stack.pop();
        } else if (!stack.removeFirstOccurrence(token)) {
            return;
        }
        if (stack.isEmpty() && stack.peakDepth > MAX_RETAINED_RUNTIME_SCOPE_DEPTH) {
            runtimeScopes.set(new RuntimeScopeStack());
        }
        List<Runnable> listeners = Collections.emptyList();
        RuntimeCleanupPhase cleanupPhase4 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure4 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = runtimeSlotsByToken.get(token);
            if (slot != null && slot.activeCalls > 0) {
                slot.activeCalls--;
                if (slot.activeCalls == 0 && !slot.quiescenceListeners.isEmpty()) {
                    listeners = new ArrayList<>(slot.quiescenceListeners);
                    slot.quiescenceListeners.clear();
                }
            }
        } } catch (Throwable cleanupFailure4) {
            cleanupBodyFailure4 = cleanupFailure4;
            throw cleanupFailure4;
        } finally {
            cleanupPhase4.close(cleanupBodyFailure4);
        }
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (Throwable t) {
                FileLog.e("Error completing plugin runtime quiescence for " + token, t);
            }
        }
    }

    public void runWhenPluginRuntimeQuiescent(
            PluginRuntimeToken token, Runnable listener) {
        if (listener == null) return;
        if (token == null) {
            listener.run();
            return;
        }
        boolean runNow;
        RuntimeCleanupPhase cleanupPhase5 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure5 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = runtimeSlotsByToken.get(token);
            runNow = slot == null || slot.activeCalls == 0;
            if (!runNow) {
                slot.quiescenceListeners.add(listener);
            }
        } } catch (Throwable cleanupFailure5) {
            cleanupBodyFailure5 = cleanupFailure5;
            throw cleanupFailure5;
        } finally {
            cleanupPhase5.close(cleanupBodyFailure5);
        }
        if (runNow) {
            listener.run();
        }
    }

    public void releasePluginRuntime(PluginRuntimeToken token) {
        if (token == null) return;
        RuntimeCleanupPhase cleanupPhase6 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure6 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = runtimeSlotsByToken.get(token);
            if (slot == null) return;
            if (slot.activeCalls != 0) {
                FileLog.w("nimarko: refusing to release busy runtime " + token
                        + " activeCalls=" + slot.activeCalls);
                return;
            }
            slot.quiescenceListeners.clear();
            runtimeSlotsByToken.remove(token, slot);
        } } catch (Throwable cleanupFailure6) {
            cleanupBodyFailure6 = cleanupFailure6;
            throw cleanupFailure6;
        } finally {
            cleanupPhase6.close(cleanupBodyFailure6);
        }
        scheduleRetiredPluginCleanups(token);
    }

    private void scheduleRetiredPluginCleanups(PluginRuntimeToken token) {
        if (token == null) return;
        runWhenPluginRuntimeQuiescent(token, () -> runRetiredPluginCleanups(token, true));
    }

    void runRetiredPluginCleanups(PluginRuntimeToken token, boolean background) {
        if (token == null || token.stopLatch.get() != PluginRuntimeToken.RETIRED
                || PythonPluginsEngine.isProcessPythonRuntimeAbandoned()
                || !token.cleanupPending.compareAndSet(true, false)) return;
        if (background) {
            Thread worker = new Thread(() -> invokeRetiredPluginCleanups(token),
                    "plugin-cleanup-" + token.instanceId);
            worker.setDaemon(true);
            worker.start();
        } else {
            invokeRetiredPluginCleanups(token);
        }
    }

    private void invokeRetiredPluginCleanups(PluginRuntimeToken token) {
        if (PythonPluginsEngine.isProcessPythonRuntimeAbandoned()) return;
        PluginRuntimeToken previous = pushPluginWorkerRuntime(token);
        token.cleanupThread = Thread.currentThread();
        try {
            com.chaquo.python.Python.getInstance().getModule("plugin_runtime")
                    .callAttr("_retire_cleanups", token);
        } catch (Throwable failure) {
            FileLog.e("Error running plugin cleanup for " + token, failure);
        } finally {
            token.cleanupThread = null;
            restorePluginWorkerRuntime(token, previous);
        }
    }

    public boolean isPluginRuntimeCurrent(PluginRuntimeToken token) {
        if (token == null || AppConfig.pluginsSafeMode) return false;
        RuntimeCleanupPhase cleanupPhase7 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure7 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            return slot != null
                    && slot.state != RuntimeState.REVOKED
                    && slot.token.equals(token)
                    && toggleGenerations.getOrDefault(token.pluginId, 0) == token.generation;
        } } catch (Throwable cleanupFailure7) {
            cleanupBodyFailure7 = cleanupFailure7;
            throw cleanupFailure7;
        } finally {
            cleanupPhase7.close(cleanupBodyFailure7);
        }
    }

    public boolean isPluginRuntimeExecuting(PluginRuntimeToken token) {
        if (token == null) return false;
        RuntimeCleanupPhase cleanupPhase8 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure8 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = runtimeSlotsByToken.get(token);
            return slot != null
                    && slot.token.equals(token)
                    && slot.activeCalls > 0;
        } } catch (Throwable cleanupFailure8) {
            cleanupBodyFailure8 = cleanupFailure8;
            throw cleanupFailure8;
        } finally {
            cleanupPhase8.close(cleanupBodyFailure8);
        }
    }

    public boolean registerRuntimeCallbackHolder(
            PluginRuntimeToken token, RuntimeCallbackHolder holder) {
        if (token == null || holder == null || AppConfig.pluginsSafeMode) {
            return false;
        }
        RuntimeCleanupPhase cleanupPhase9 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure9 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            if (slot == null || slot.state == RuntimeState.REVOKED
                    || !slot.token.equals(token)
                    || runtimeSlotsByToken.get(token) != slot
                    || toggleGenerations.getOrDefault(token.pluginId, 0)
                            != token.generation) {
                return false;
            }
            if (!containsCallbackHolderLocked(slot, holder)) {
                slot.callbackHolders.add(new WeakReference<>(holder));
            }
            return true;
        } } catch (Throwable cleanupFailure9) {
            cleanupBodyFailure9 = cleanupFailure9;
            throw cleanupFailure9;
        } finally {
            cleanupPhase9.close(cleanupBodyFailure9);
        }
    }

    private static boolean containsCallbackHolderLocked(
            RuntimeSlot slot, RuntimeCallbackHolder holder) {
        boolean found = false;
        for (int i = slot.callbackHolders.size() - 1; i >= 0; i--) {
            RuntimeCallbackHolder current = slot.callbackHolders.get(i).get();
            if (current == null) {
                slot.callbackHolders.remove(i);
            } else if (current == holder) {
                found = true;
            }
        }
        return found;
    }

    public int deferRuntimeCallback(
            PluginRuntimeToken token, RuntimeCallbackHolder holder) {
        if (token == null || holder == null || AppConfig.pluginsSafeMode) {
            return RUNTIME_TASK_DROP;
        }
        RuntimeCleanupPhase cleanupPhase10 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure10 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            if (slot == null || slot.state == RuntimeState.REVOKED
                    || !slot.token.equals(token)
                    || runtimeSlotsByToken.get(token) != slot
                    || !containsCallbackHolderLocked(slot, holder)
                    || toggleGenerations.getOrDefault(token.pluginId, 0)
                            != token.generation) {
                return RUNTIME_TASK_DROP;
            }
            if (slot.state == RuntimeState.ACTIVE) {
                return isPluginActive(token.pluginId)
                        ? RUNTIME_TASK_RUN : RUNTIME_TASK_DROP;
            }
            if (!isPluginEnableRequestedLocked(
                    token.pluginId, token.generation)) {
                return RUNTIME_TASK_DROP;
            }
            if (!slot.preparingCallbacks.contains(holder)) {
                slot.preparingCallbacks.add(holder);
            }
            return RUNTIME_TASK_WAIT;
        } } catch (Throwable cleanupFailure10) {
            cleanupBodyFailure10 = cleanupFailure10;
            throw cleanupFailure10;
        } finally {
            cleanupPhase10.close(cleanupBodyFailure10);
        }
    }

    public void unregisterRuntimeCallbackHolder(
            PluginRuntimeToken token, RuntimeCallbackHolder holder) {
        if (token == null || holder == null) return;
        RuntimeCleanupPhase cleanupPhase11 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure11 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = runtimeSlotsByToken.get(token);
            if (slot == null) return;
            slot.preparingCallbacks.remove(holder);
            for (int i = slot.callbackHolders.size() - 1; i >= 0; i--) {
                RuntimeCallbackHolder current = slot.callbackHolders.get(i).get();
                if (current == null || current == holder) {
                    slot.callbackHolders.remove(i);
                }
            }
        } } catch (Throwable cleanupFailure11) {
            cleanupBodyFailure11 = cleanupFailure11;
            throw cleanupFailure11;
        } finally {
            cleanupPhase11.close(cleanupBodyFailure11);
        }
    }

    public int getPluginRuntimeTaskDecision(PluginRuntimeToken token) {
        if (token == null || AppConfig.pluginsSafeMode) return RUNTIME_TASK_DROP;
        RuntimeCleanupPhase cleanupPhase12 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure12 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            if (slot == null || !slot.token.equals(token)
                    || slot.state == RuntimeState.REVOKED
                    || toggleGenerations.getOrDefault(token.pluginId, 0) != token.generation) {
                return RUNTIME_TASK_DROP;
            }
            if (slot.state == RuntimeState.PREPARING) {
                return isPluginEnableRequestedLocked(token.pluginId, token.generation)
                        ? RUNTIME_TASK_WAIT : RUNTIME_TASK_DROP;
            }
            return isPluginActive(token.pluginId)
                    ? RUNTIME_TASK_RUN : RUNTIME_TASK_DROP;
        } } catch (Throwable cleanupFailure12) {
            cleanupBodyFailure12 = cleanupFailure12;
            throw cleanupFailure12;
        } finally {
            cleanupPhase12.close(cleanupBodyFailure12);
        }
    }

    public boolean isPluginRuntimeCallbackAllowed(PluginRuntimeToken token) {
        return getPluginRuntimeTaskDecision(token) == RUNTIME_TASK_RUN;
    }

    public boolean canPluginMutateSettings(PluginRuntimeToken token) {
        if (token == null) return false;
        synchronized (generationLock(token.pluginId)) {
            PluginRuntimeToken scoped = runtimeScopes.get().peek();
            if (scoped != null && !scoped.equals(token)) return false;
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            if (token.equals(pluginUnloadPermit.get())) {
                RuntimeSlot unloading = runtimeSlotsByToken.get(token);
                return token.equals(scoped) && unloading != null && unloading.activeCalls > 0
                        && token.equals(lastPreparedRuntimeByPlugin.get(token.pluginId))
                        && (slot == null || slot == unloading);
            }
            if (AppConfig.pluginsSafeMode || slot == null || !slot.token.equals(token)
                    || slot.state == RuntimeState.REVOKED || runtimeSlotsByToken.get(token) != slot
                    || toggleGenerations.getOrDefault(token.pluginId, 0) != token.generation) {
                return false;
            }
            if (slot.state == RuntimeState.PREPARING) {
                PluginInitializationToken permit = initializationPermit.get();
                return permit != null && permit.generation == token.generation
                        && Objects.equals(permit.pluginId, token.pluginId)
                        && isPluginEnableRequestedLocked(token.pluginId, token.generation);
            }
            return slot.state == RuntimeState.ACTIVE && isPluginActive(token.pluginId);
        }
    }

    public void beginPluginUnload(PluginRuntimeToken token) {
        if (token == null) return;
        PluginRuntimeToken existing = pluginUnloadPermit.get();
        if (existing != null && !existing.equals(token)) {
            throw new IllegalStateException(
                    "Nested unload for a different plugin runtime");
        }
        pluginUnloadPermit.set(token);
    }

    public void endPluginUnload(PluginRuntimeToken token) {
        if (token != null && token.equals(pluginUnloadPermit.get())) {
            pluginUnloadPermit.remove();
        }
    }

    public boolean commitPluginRuntime(PluginRuntimeToken token, Plugin plugin) {
        if (token == null || plugin == null) return false;
        final ArrayList<RuntimeCallbackHolder> callbacksToActivate;
        RuntimeCleanupPhase cleanupPhase13 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure13 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(token.pluginId);
            if (slot == null || !slot.token.equals(token)
                    || slot.state != RuntimeState.PREPARING
                    || !isPluginEnableRequestedLocked(token.pluginId, token.generation)
                    || plugins.get(token.pluginId) != plugin) {
                return false;
            }
            plugin.setError(null);
            plugin.setEnabled(true);
            preferences.edit()
                    .putBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + token.pluginId, true)
                    .commit();
            slot.state = RuntimeState.ACTIVE;
            invalidateInterestedPluginsCache();
            callbacksToActivate =
                    new ArrayList<>(slot.preparingCallbacks);
            slot.preparingCallbacks.clear();
        } } catch (Throwable cleanupFailure13) {
            cleanupBodyFailure13 = cleanupFailure13;
            throw cleanupFailure13;
        } finally {
            cleanupPhase13.close(cleanupBodyFailure13);
        }
        for (RuntimeCallbackHolder holder : callbacksToActivate) {
            try {
                holder.onPluginRuntimeActive();
            } catch (Throwable failure) {
                FileLog.e("Unable to activate callback holder for " + token,
                        failure);
                try {
                    holder.revokePluginRuntime();
                } catch (Throwable ignored) {
                }
            }
        }
        return true;
    }

    public void revokePluginRuntime(PluginRuntimeToken token) {
        if (token == null) return;
        RuntimeCleanupPhase cleanupPhase14 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure14 = null;
        try { synchronized (generationLock(token.pluginId)) {
            RuntimeSlot slot = runtimeSlotsByToken.get(token);
            if (slot != null && slot.token.equals(token)) {
                revokeRuntimeSlotLocked(slot);
                currentRuntimeByPlugin.remove(token.pluginId, slot);
            }
        } } catch (Throwable cleanupFailure14) {
            cleanupBodyFailure14 = cleanupFailure14;
            throw cleanupFailure14;
        } finally {
            cleanupPhase14.close(cleanupBodyFailure14);
        }
    }

    private PluginRuntimeToken revokePluginRuntimeLocked(String pluginId) {
        RuntimeSlot slot = currentRuntimeByPlugin.remove(pluginId);
        if (slot == null) return null;
        revokeRuntimeSlotLocked(slot);
        return slot.token;
    }

    private void revokeRuntimeSlotLocked(RuntimeSlot slot) {
        if (slot == null) return;
        slot.state = RuntimeState.REVOKED;
        invalidateInterestedPluginsCache();
        slot.token.stopLatch.getAndSet(PluginRuntimeToken.RETIRED).countDown();
        ArrayList<RuntimeCallbackHolder> holders =
                new ArrayList<>();
        for (WeakReference<RuntimeCallbackHolder> reference : slot.callbackHolders) {
            RuntimeCallbackHolder holder = reference.get();
            if (holder != null) holders.add(holder);
        }
        slot.preparingCallbacks.clear();
        slot.callbackHolders.clear();
        for (RuntimeCallbackHolder holder : holders) {
            try {
                holder.revokePluginRuntime();
            } catch (Throwable failure) {
                FileLog.e("Unable to revoke callback holder for "
                        + slot.token, failure);
            }
        }
    }

    public boolean getRequestedPluginEnabled(String pluginId) {
        if (TextUtils.isEmpty(pluginId)) return false;
        RuntimeCleanupPhase cleanupPhase15 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure15 = null;
        try { synchronized (generationLock(pluginId)) {
            Boolean pending = pendingToggleState.get(pluginId);
            if (pending != null) return pending;
            if (startupActivations.contains(pluginId)
                    && preferences != null) {
                return preferences.getBoolean(
                        PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId,
                        false);
            }
            Plugin plugin = plugins.get(pluginId);
            return plugin != null && plugin.isEnabled();
        } } catch (Throwable cleanupFailure15) {
            cleanupBodyFailure15 = cleanupFailure15;
            throw cleanupFailure15;
        } finally {
            cleanupPhase15.close(cleanupBodyFailure15);
        }
    }

    public boolean isPluginEnableRequested(String pluginId, int generation) {
        if (TextUtils.isEmpty(pluginId) || AppConfig.pluginsSafeMode) return false;
        RuntimeCleanupPhase cleanupPhase16 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure16 = null;
        try { synchronized (generationLock(pluginId)) {
            return isPluginEnableRequestedLocked(pluginId, generation);
        } } catch (Throwable cleanupFailure16) {
            cleanupBodyFailure16 = cleanupFailure16;
            throw cleanupFailure16;
        } finally {
            cleanupPhase16.close(cleanupBodyFailure16);
        }
    }

    private boolean isPluginEnableRequestedLocked(String pluginId, int generation) {
        if (AppConfig.pluginsSafeMode
                || toggleGenerations.getOrDefault(pluginId, 0) != generation) {
            return false;
        }
        Boolean pending = pendingToggleState.get(pluginId);
        return pending != null ? pending
                : preferences.getBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId, false);
    }

    public boolean claimPluginEnableCode(String pluginId, int generation) {
        RuntimeCleanupPhase cleanupPhase17 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure17 = null;
        try { synchronized (generationLock(pluginId)) {
            return isPluginEnableRequestedLocked(pluginId, generation);
        } } catch (Throwable cleanupFailure17) {
            cleanupBodyFailure17 = cleanupFailure17;
            throw cleanupFailure17;
        } finally {
            cleanupPhase17.close(cleanupBodyFailure17);
        }
    }

    public boolean commitPluginEnable(String pluginId, int generation, Plugin plugin) {
        if (TextUtils.isEmpty(pluginId) || plugin == null) return false;
        PluginRuntimeToken token = getCurrentPluginRuntime(pluginId);
        if (token != null && token.generation == generation) {
            return commitPluginRuntime(token, plugin);
        }
        RuntimeCleanupPhase cleanupPhase18 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure18 = null;
        try { synchronized (generationLock(pluginId)) {
            if (!isPluginEnableRequestedLocked(pluginId, generation)
                    || plugins.get(pluginId) != plugin) {
                return false;
            }
            plugin.setError(null);
            plugin.setEnabled(true);
            preferences.edit()
                    .putBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId, true)
                    .commit();
            return true;
        } } catch (Throwable cleanupFailure18) {
            cleanupBodyFailure18 = cleanupFailure18;
            throw cleanupFailure18;
        } finally {
            cleanupPhase18.close(cleanupBodyFailure18);
        }
    }

    public boolean failPluginEnable(String pluginId, int generation, Throwable failure) {
        return failPluginEnable(pluginId, generation, failure, null);
    }

    public boolean failPluginEnable(
            String pluginId, int generation, Throwable failure,
            PluginRuntimeToken runtimeToken) {
        if (TextUtils.isEmpty(pluginId)) return false;
        final PluginCleanup cleanup;
        RuntimeCleanupPhase cleanupPhase19 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure19 = null;
        try { synchronized (generationLock(pluginId)) {
            if (toggleGenerations.getOrDefault(pluginId, 0) != generation) {
                return false;
            }
            Plugin plugin = plugins.get(pluginId);
            if (plugin != null) {
                plugin.setEnabled(false);
                plugin.setError(failure);
            }
            cleanup = detachPluginRuntimeLocked(pluginId, runtimeToken);
        } } catch (Throwable cleanupFailure19) {
            cleanupBodyFailure19 = cleanupFailure19;
            throw cleanupFailure19;
        } finally {
            cleanupPhase19.close(cleanupBodyFailure19);
        }
        finishPluginDeactivation(cleanup);
        return true;
    }

    public boolean isPluginToggleGenerationCurrent(String pluginId, int generation) {
        if (TextUtils.isEmpty(pluginId)) return false;
        RuntimeCleanupPhase cleanupPhase20 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure20 = null;
        try { synchronized (generationLock(pluginId)) {
            return toggleGenerations.getOrDefault(pluginId, 0) == generation;
        } } catch (Throwable cleanupFailure20) {
            cleanupBodyFailure20 = cleanupFailure20;
            throw cleanupFailure20;
        } finally {
            cleanupPhase20.close(cleanupBodyFailure20);
        }
    }

    public boolean restorePluginEnabledPreference(
            String pluginId, int transactionGeneration,
            boolean transactionEnabled) {
        if (TextUtils.isEmpty(pluginId)) return false;
        RuntimeCleanupPhase cleanupPhase21 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure21 = null;
        try { synchronized (generationLock(pluginId)) {
            boolean effectiveEnabled;
            if (toggleGenerations.getOrDefault(pluginId, 0)
                    == transactionGeneration) {
                effectiveEnabled = transactionEnabled;
            } else {
                Boolean pending = pendingToggleState.get(pluginId);
                effectiveEnabled = pending != null
                        ? pending
                        : preferences.getBoolean(
                                PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId,
                                false);
            }
            preferences.edit()
                    .putBoolean(
                            PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId,
                            effectiveEnabled)
                    .commit();
            return effectiveEnabled;
        } } catch (Throwable cleanupFailure21) {
            cleanupBodyFailure21 = cleanupFailure21;
            throw cleanupFailure21;
        } finally {
            cleanupPhase21.close(cleanupBodyFailure21);
        }
    }

    public boolean runForPluginToggleGeneration(String pluginId, int generation, Runnable action) {
        if (TextUtils.isEmpty(pluginId) || action == null) return false;
        RuntimeCleanupPhase cleanupPhase22 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure22 = null;
        try { synchronized (generationLock(pluginId)) {
            if (toggleGenerations.getOrDefault(pluginId, 0) != generation) return false;
        } } catch (Throwable cleanupFailure22) {
            cleanupBodyFailure22 = cleanupFailure22;
            throw cleanupFailure22;
        } finally {
            cleanupPhase22.close(cleanupBodyFailure22);
        }
        action.run();
        return isPluginToggleGenerationCurrent(pluginId, generation);
    }

    public void beginPluginInitialization(String pluginId, int generation) {
        if (TextUtils.isEmpty(pluginId)) return;
        PluginInitializationToken current = initializationPermit.get();
        PluginInitializationToken token =
                new PluginInitializationToken(pluginId, generation);
        if (token.equals(current)) return;
        if (current != null) {
            finishPluginInitializationPermit(current);
        }
        initializationPermit.set(token);
        activePluginInitializations.compute(token, (ignored, count) -> {
            if (count == null) return new AtomicInteger(1);
            count.incrementAndGet();
            return count;
        });
    }

    public void endPluginInitialization(String pluginId, int generation) {
        PluginInitializationToken permit = initializationPermit.get();
        if (permit != null && permit.generation == generation
                && Objects.equals(permit.pluginId, pluginId)) {
            initializationPermit.remove();
            finishPluginInitializationPermit(permit);
        }
    }

    public void endPluginInitialization(String pluginId) {
        PluginInitializationToken permit = initializationPermit.get();
        if (permit != null && Objects.equals(permit.pluginId, pluginId)) {
            initializationPermit.remove();
            finishPluginInitializationPermit(permit);
        }
    }

    private void finishPluginInitializationPermit(PluginInitializationToken token) {
        activePluginInitializations.computeIfPresent(token, (ignored, count) ->
                count.decrementAndGet() <= 0 ? null : count);
    }

    public PluginInitializationToken captureCurrentPluginInitialization() {
        return initializationPermit.get();
    }

    public boolean isPluginInitializationActive(PluginInitializationToken token) {
        if (token == null) return false;
        AtomicInteger count = activePluginInitializations.get(token);
        return count != null && count.get() > 0;
    }

    public boolean canPluginRegisterRuntime(String pluginId) {
        if (TextUtils.isEmpty(pluginId) || AppConfig.pluginsSafeMode) return false;
        RuntimeCleanupPhase cleanupPhase23 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure23 = null;
        try { synchronized (generationLock(pluginId)) {
            return canPluginRegisterRuntimeLocked(pluginId);
        } } catch (Throwable cleanupFailure23) {
            cleanupBodyFailure23 = cleanupFailure23;
            throw cleanupFailure23;
        } finally {
            cleanupPhase23.close(cleanupBodyFailure23);
        }
    }

    private boolean canPluginRegisterRuntimeLocked(String pluginId) {
        if (AppConfig.pluginsSafeMode) return false;
        Deque<PluginRuntimeToken> stack = runtimeScopes.get();
        PluginRuntimeToken scoped = stack.peek();
        if (scoped != null) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(pluginId);
            return Objects.equals(scoped.pluginId, pluginId)
                    && slot != null
                    && slot.token.equals(scoped)
                    && slot.state != RuntimeState.REVOKED
                    && toggleGenerations.getOrDefault(pluginId, 0) == scoped.generation
                    && isPluginEnableRequestedLocked(pluginId, scoped.generation);
        }
        PluginInitializationToken permit = initializationPermit.get();
        if (permit != null && Objects.equals(permit.pluginId, pluginId)) {
            RuntimeSlot slot = currentRuntimeByPlugin.get(pluginId);
            return slot != null
                    && slot.state != RuntimeState.REVOKED
                    && slot.token.generation == permit.generation
                    && isPluginEnableRequestedLocked(pluginId, permit.generation);
        }
        if (currentRuntimeByPlugin.containsKey(pluginId)) {
            return false;
        }
        return isPluginActive(pluginId);
    }

    public boolean runPluginRuntimePythonMutation(String pluginId, PyObject mutation) {
        if (TextUtils.isEmpty(pluginId) || mutation == null) return false;
        final int runtimeEpoch;
        RuntimeCleanupPhase cleanupPhase24 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure24 = null;
        try { synchronized (generationLock(pluginId)) {
            if (!canPluginRegisterRuntimeLocked(pluginId)) return false;
            runtimeEpoch = runtimeEpochs.getOrDefault(pluginId, 0);
        } } catch (Throwable cleanupFailure24) {
            cleanupBodyFailure24 = cleanupFailure24;
            throw cleanupFailure24;
        } finally {
            cleanupPhase24.close(cleanupBodyFailure24);
        }
        mutation.call();
        RuntimeCleanupPhase cleanupPhase25 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure25 = null;
        try { synchronized (generationLock(pluginId)) {
            return runtimeEpochs.getOrDefault(pluginId, 0) == runtimeEpoch
                    && canPluginRegisterRuntimeLocked(pluginId);
        } } catch (Throwable cleanupFailure25) {
            cleanupBodyFailure25 = cleanupFailure25;
            throw cleanupFailure25;
        } finally {
            cleanupPhase25.close(cleanupBodyFailure25);
        }
    }

    public boolean runPluginRuntimeMutation(String pluginId, Runnable mutation) {
        if (TextUtils.isEmpty(pluginId) || mutation == null) return false;
        RuntimeCleanupPhase cleanupPhase26 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure26 = null;
        try { synchronized (generationLock(pluginId)) {
            if (!canPluginRegisterRuntimeLocked(pluginId)) return false;
            mutation.run();
            return canPluginRegisterRuntimeLocked(pluginId);
        } } catch (Throwable cleanupFailure26) {
            cleanupBodyFailure26 = cleanupFailure26;
            throw cleanupFailure26;
        } finally {
            cleanupPhase26.close(cleanupBodyFailure26);
        }
    }

    public int cancelPluginInitialization(String pluginId, int generation, boolean persistDisabled) {
        if (TextUtils.isEmpty(pluginId)) return -1;
        final int cancellationGeneration;
        final PluginCleanup cleanup;
        RuntimeCleanupPhase cleanupPhase27 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure27 = null;
        try { synchronized (generationLock(pluginId)) {
            if (toggleGenerations.getOrDefault(pluginId, 0) != generation) return -1;
            if (persistDisabled) {
                cancellationGeneration = generation + 1;
                toggleGenerations.put(pluginId, cancellationGeneration);
                if (pendingToggleState.containsKey(pluginId)) {
                    pendingToggleState.put(pluginId, false);
                }
            } else {
                cancellationGeneration = generation;
            }
            enablingInProgress.remove(pluginId);
            Plugin plugin = plugins.get(pluginId);
            if (plugin != null) plugin.setEnabled(false);
            if (persistDisabled && preferences != null) {
                preferences.edit()
                        .putBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId, false)
                        .commit();
            }
            cleanup = detachPluginRuntimeLocked(pluginId);
        } } catch (Throwable cleanupFailure27) {
            cleanupBodyFailure27 = cleanupFailure27;
            throw cleanupFailure27;
        } finally {
            cleanupPhase27.close(cleanupBodyFailure27);
        }
        finishPluginDeactivation(cleanup);
        notifyPluginsChanged();
        return cancellationGeneration;
    }

    private final Runnable updateNotificationRunnable = () -> {
        NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(NotificationCenter.pluginsUpdated);
        NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(NotificationCenter.pluginMenuItemsUpdated);
    };

    public interface PluginsEngine {
        boolean canOpenInExternalApp();
        void checkDevServer();
        boolean clearPluginSettings(String str);
        void deletePlugin(String str, Utilities.Callback<String> callback);
        void executeOnAppEvent(String str);
        HookResult<PluginsHooks.PostRequestResult> executePostRequestHook(String str, int i, TLObject tLObject, TLRPC.TL_error tL_error, String str2);
        HookResult<TLObject> executePreRequestHook(String str, int i, TLObject tLObject, String str2);
        HookResult<SendMessagesHelper.SendMessageParams> executeSendMessageHook(int i, SendMessagesHelper.SendMessageParams sendMessageParams, String str);
        HookResult<TLGen_Update> executeUpdateHook(String str, int i, TLGen_Update update, String str2);
        HookResult<TLGen_Updates> executeUpdatesHook(String str, int i, TLGen_Updates updates, String str2);
        default HookResult<PluginsHooks.PostRequestResult> executePostRequestHook(
                String str, int i, TLObject response, TLRPC.TL_error error,
                String pluginId, PluginRuntimeToken expectedRuntime) {
            return executePostRequestHook(
                    str, i, response, error, pluginId);
        }
        default HookResult<TLObject> executePreRequestHook(
                String str, int i, TLObject request, String pluginId,
                PluginRuntimeToken expectedRuntime) {
            return executePreRequestHook(str, i, request, pluginId);
        }
        default HookResult<SendMessagesHelper.SendMessageParams>
                executeSendMessageHook(
                        int account,
                        SendMessagesHelper.SendMessageParams params,
                        String pluginId,
                        PluginRuntimeToken expectedRuntime) {
            return executeSendMessageHook(account, params, pluginId);
        }
        default HookResult<TLGen_Update> executeUpdateHook(
                String str, int account, TLGen_Update update,
                String pluginId, PluginRuntimeToken expectedRuntime) {
            return executeUpdateHook(str, account, update, pluginId);
        }
        default HookResult<TLGen_Updates> executeUpdatesHook(
                String str, int account, TLGen_Updates updates,
                String pluginId, PluginRuntimeToken expectedRuntime) {
            return executeUpdatesHook(str, account, updates, pluginId);
        }
        Map<String, ?> getAllPluginSettings(String str);
        String getPluginPath(String str);
        Object getPluginSetting(String str, String str2, Object obj);
        void init(Runnable runnable);
        boolean isEngineAvailable();
        boolean isPlugin(File file);
        List<SettingItem> loadPluginSettings(String str);
        void openInExternalApp(String str);
        void openPluginSetting(Plugin plugin, String str, BaseFragment baseFragment);
        void openPluginSetting(String str, String str2, BaseFragment baseFragment);
        void openPluginSettings(Plugin plugin, BaseFragment baseFragment);
        void openPluginSettings(String str, BaseFragment baseFragment);
        void setPluginEnabled(String str, boolean z, Utilities.Callback<String> callback);
        default void setPluginEnabled(String str, boolean z, int generation,
                                      Utilities.Callback<String> callback) {
            setPluginEnabled(str, z, callback);
        }
        void setPluginSetting(String str, String str2, Object obj);
        default boolean setPluginSettingChecked(String str, String str2, Object obj) {
            return false;
        }
        void sharePlugin(String str);
        void showInstallDialog(BaseFragment baseFragment, InstallPluginBottomSheet.PluginInstallParams pluginInstallParams);
        void shutdown(Runnable runnable);
    }

    @FunctionalInterface
    public interface PortablePluginSettingsTransaction<T> {
        T run() throws Exception;
    }

    private static volatile PluginsController diagnosticInstance;

    public static PluginRuntimeToken captureInitializedPluginRuntime() {
        PluginsController controller = diagnosticInstance;
        return controller == null ? null : controller.captureCurrentPluginRuntime();
    }

    public static PluginsController getInstance() {
        return SingletonHolder.INSTANCE;
    }

    public static boolean reloadPortablePluginSettings() {
        PluginsEngine engine = engines.get(PluginsConstants.PYTHON);
        if (engine instanceof PythonPluginsEngine) {
            return ((PythonPluginsEngine) engine).reloadPortablePluginSettings();
        }
        FileLog.e("Python plugin engine unavailable while reloading portable settings");
        return false;
    }

    public static <T> T withPortablePluginSettingsTransaction(
            PortablePluginSettingsTransaction<T> transaction) throws Exception {
        PluginsEngine engine = engines.get(PluginsConstants.PYTHON);
        if (!(engine instanceof PythonPluginsEngine)) {
            throw new IllegalStateException("Python plugin engine unavailable for settings transaction");
        }
        return ((PythonPluginsEngine) engine).withPortablePluginSettingsTransaction(transaction);
    }

    public String attributePluginFromCrashStack(Thread thread, Throwable t) {
        return watchdog.getCrashingPluginId(thread, t);
    }

    public static boolean isPluginEngineSupported() {
        return Build.VERSION.SDK_INT >= 24;
    }

    public static boolean isPluginEngineAvailable() {
        if (isPluginEngineSupported() && AppConfig.pluginsEngine && !AppConfig.pluginsSafeMode) {
            for (PluginsEngine pluginsEngine : engines.values()) {
                if (pluginsEngine != null) {
                    try {
                        if (pluginsEngine.isEngineAvailable()) {
                            return true;
                        }
                    } catch (Throwable th) {
                        FileLog.e("Error checking engine availability.", th);
                    }
                }
            }
        }
        return false;
    }

    public static boolean isPlugin(MessageObject messageObject) {
        String pathToMessage = ChatUtils.getInstance().getPathToMessage(messageObject);
        return (messageObject == null || messageObject.getDocumentName() == null || TextUtils.isEmpty(pathToMessage) || !isPlugin(new File(pathToMessage)) || !isPluginEngineSupported()) ? false : true;
    }

    public static boolean isPlugin(File file) {
        if (file == null) {
            return false;
        }
        for (PluginsEngine engine : engines.values()) {
            if (engine.isPlugin(file)) {
                return true;
            }
        }
        return false;
    }

    public static PluginsEngine getPluginEngine(File file) {
        if (file == null) {
            return null;
        }
        for (PluginsEngine pluginsEngine : engines.values()) {
            if (pluginsEngine.isPlugin(file)) {
                return pluginsEngine;
            }
        }
        return null;
    }

    public static void openPluginSetting(String str, String str2) {
        final BaseFragment lastFragment;
        if (TextUtils.isEmpty(str) || (lastFragment = LaunchActivity.getLastFragment()) == null) {
            return;
        }
        if (!AppConfig.pluginsEngine) {
            BulletinFactory.of(lastFragment).createSimpleBulletin(R.raw.error, AndroidUtilities.replaceTags(LocaleController.formatString(R.string.PluginEngineNotEnabled, str)), LocaleController.getString(R.string.Enable), 2750, () -> lastFragment.presentFragment(new PluginsActivity())).show();
            return;
        }
        Plugin plugin = getInstance().plugins.get(str);
        if (plugin == null) {
            BulletinFactory.of(lastFragment).createEmojiBulletin("🤷\u200d♂️", AndroidUtilities.replaceTags(LocaleController.formatString(R.string.PluginNotFound, str)).toString()).show();
            return;
        }
        if (!plugin.isEnabled()) {
            BulletinFactory.of(lastFragment).createSimpleBulletin(R.raw.info,
                    AndroidUtilities.replaceTags(LocaleController.formatString(R.string.NM_PluginIsDisabled, plugin.getName()))).show();
            return;
        }
        if (!getInstance().hasPluginSettings(str)) {
            BulletinFactory.of(lastFragment).createEmojiBulletin("🤷\u200d♂️", AndroidUtilities.replaceTags(LocaleController.formatString(R.string.PluginHasNoSettings, plugin.getName())).toString()).show();
            return;
        }
        PluginsEngine pluginEngine = getInstance().getPluginEngine(str);
        if (pluginEngine != null) {
            pluginEngine.openPluginSetting(str, str2, lastFragment);
        }
    }

    public File getPluginsDir() {
        if (pluginsDir == null) {
            File file = new File(ApplicationLoader.getFilesDirFixed(), PluginsConstants.PLUGINS);
            this.pluginsDir = file;
            if (!file.exists()) {
                this.pluginsDir.mkdirs();
            }
        }
        return pluginsDir;
    }

    public PluginsEngine getPluginEngine(String str) {
        PluginsEngine pluginsEngine = null;
        if (str != null && !TextUtils.isEmpty(str)) {
            Plugin plugin = this.plugins.get(str);
            if (plugin == null) {
                return null;
            }
            PluginsEngine pluginsEngine2 = plugin.cachedEngine;
            if (pluginsEngine2 != null) {
                return pluginsEngine2;
            }
            String engine = plugin.getEngine();
            if (engine == null) {
                return null;
            }
            pluginsEngine = engines.get(engine);
            if (pluginsEngine != null) {
                plugin.cachedEngine = pluginsEngine;
            }
        }
        return pluginsEngine;
    }

    public static boolean isPluginPinned(String str) {
        return !TextUtils.isEmpty(str) && AppConfig.isPluginPinned(str);
    }

    public static void setPluginPinned(String str, boolean z) {
        if (TextUtils.isEmpty(str)) {
            return;
        }
        AppConfig.setPluginPinned(str, z);
    }

    private DispatchQueue getOrCreatePluginsQueue() {
        DispatchQueue queue = Utilities.pluginsQueue;
        if (queue != null && queue.isAlive()) {
            return queue;
        }
        synchronized (controllerLifecycleLock) {
            queue = Utilities.pluginsQueue;
            if (queue == null || !queue.isAlive()) {
                queue = new DispatchQueue("pluginsQueue");
                Utilities.pluginsQueue = queue;
            }
            return queue;
        }
    }

    public void init() {
        init(false, null);
    }

    public void init(final Runnable runnable) {
        init(false, runnable);
    }

    public void init(final boolean startWithSafeMode, final Runnable runnable) {
        if (!isPluginEngineSupported() || !AppConfig.pluginsEngine) {
            if (runnable != null) {
                runnable.run();
            }
            return;
        }
        final long attempt;
        synchronized (controllerLifecycleLock) {
            if (shutdownInProgress) {
                shutdownCompletionCallbacks.add(
                        () -> init(startWithSafeMode, runnable));
                return;
            }
            if (shutdownRequiresProcessRestart) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (runnable != null) {
                        runnable.run();
                    }
                    FileLog.w("nimarko: refusing in-process plugin "
                            + "initialization after failed shutdown");
                    AppRestartHelper
                            .triggerRebirth(
                                    ApplicationLoader.applicationContext);
                });
                return;
            }
            if (initialized && !initializationInProgress) {
                if (runnable != null) {
                    AndroidUtilities.runOnUIThread(runnable);
                }
                return;
            }
            if (runnable != null) {
                initializationCompletionCallbacks.add(runnable);
            }
            if (initializationInProgress) {
                return;
            }
            initializationInProgress = true;
            attempt = ++initializationAttempt;
            initializationProgressAt = SystemClock.elapsedRealtime();
            ForegroundDetector detector = ForegroundDetector.getInstance();
            if (!initializationForegroundListenerAttached && detector != null) {
                detector.addListener(initializationForegroundListener);
                initializationForegroundListenerAttached = true;
            }
        }
        AndroidUtilities.runOnUIThread(
                () -> checkControllerInitializationDeadline(attempt),
                ENGINE_INIT_TIMEOUT_MS);

        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                AsyncTask.THREAD_POOL_EXECUTOR.execute(
                        () -> enqueueControllerInitialization(startWithSafeMode, attempt));
            } catch (RejectedExecutionException e) {
                FileLog.e(e);
                failControllerInitialization(attempt, "engine_failure");
            }
        } else {
            enqueueControllerInitialization(startWithSafeMode, attempt);
        }
    }

    private void enqueueControllerInitialization(boolean startWithSafeMode, long attempt) {
        synchronized (controllerLifecycleLock) {
            if (!initializationInProgress || initializationAttempt != attempt || shutdownInProgress) {
                return;
            }
        }
        Runnable initializationWork =
                () -> startControllerInitialization(
                        startWithSafeMode, attempt);
        DispatchQueue initializationQueue = getOrCreatePluginsQueue();
        if (Thread.currentThread() == initializationQueue) {
            initializationWork.run();
            return;
        }
        if (!initializationQueue.postRunnable(initializationWork)) {
            FileLog.e("nimarko: could not enqueue plugin initialization");
            failControllerInitialization(attempt, "engine_failure");
        }
    }

    public long getInitializationAttempt() {
        synchronized (controllerLifecycleLock) {
            return initializationInProgress ? initializationAttempt : 0L;
        }
    }

    public void reportInitializationProgress(long attempt) {
        synchronized (controllerLifecycleLock) {
            if (initializationInProgress && initializationAttempt == attempt) {
                initializationProgressAt = SystemClock.elapsedRealtime();
            }
        }
    }

    private void checkControllerInitializationDeadline(long attempt) {
        synchronized (controllerLifecycleLock) {
            if (!initializationInProgress || initializationAttempt != attempt) return;
            long now = SystemClock.elapsedRealtime();
            if (ApplicationLoader.mainInterfacePaused) initializationProgressAt = now;
            long remaining = ENGINE_INIT_TIMEOUT_MS - (now - initializationProgressAt);
            if (remaining > 0L) {
                AndroidUtilities.runOnUIThread(
                        () -> checkControllerInitializationDeadline(attempt), remaining);
                return;
            }
        }
        timeoutControllerInitialization(attempt);
    }

    private void recoverPluginSafetyState(boolean startWithSafeMode) {
        String attributedId = null;
        boolean nativeCorrelation = false;
        long loadStartedAt = 0L;
        boolean manual = startWithSafeMode;
        try {
            synchronized (preferences) {
                String loadingId = preferences.getString("crashed_plugin_id", null);
                manual |= "manual!".equals(loadingId);
                attributedId = preferences.getString("pending_plugin_fatal_id", null);
                if (TextUtils.isEmpty(attributedId)
                        && preferences.getBoolean("had_crash", false)
                        && preferences.getBoolean("crashed_plugin_attribution_exact", false)
                        && !TextUtils.isEmpty(loadingId) && !"manual!".equals(loadingId)) {
                    attributedId = loadingId;
                }
                loadStartedAt = preferences.getLong("crashed_plugin_started_at", 0L);
                if (TextUtils.isEmpty(attributedId)
                        && !TextUtils.isEmpty(loadingId) && !"manual!".equals(loadingId)
                        && NativeCrashHandler.lastExitWasLoadCrashAfter(loadStartedAt,
                                preferences.getInt("crashed_plugin_pid", 0))) {
                    attributedId = loadingId;
                    nativeCorrelation = true;
                }
                SharedPreferences.Editor editor = preferences.edit()
                        .remove("had_crash").remove("unattributed_native_crashes")
                        .remove("crashed_plugin_id").remove("crashed_plugin_started_at")
                        .remove("crashed_plugin_pid").remove("crashed_plugin_load_token")
                        .remove("crashed_plugin_attribution_exact").remove("native_crash_flag_only")
                        .remove("pending_plugin_fatal_id").remove("pending_plugin_fatal_at");
                if (!TextUtils.isEmpty(attributedId)) {
                    String restoreKey = "plugin_enabled_before_quarantine_" + attributedId;
                    if (!preferences.contains(restoreKey)) {
                        editor.putBoolean(restoreKey,
                                preferences.getBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + attributedId, false));
                    }
                    editor.putBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + attributedId, false)
                            .putBoolean("plugin_crashed_" + attributedId, true);
                }
                if (!editor.commit()) throw new IllegalStateException("Cannot persist plugin recovery");
            }
            if (manual) {
                PluginCrashReports.setSafeModeReason("manual");
                AppConfig.setPluginsSafeMode(true);
            }
            if (!TextUtils.isEmpty(attributedId)) {
                if (nativeCorrelation) PluginCrashReports.recordLoadInterruption(attributedId, loadStartedAt);
                final String id = attributedId;
                final int message = nativeCorrelation ? R.string.NM_PluginLoadCrashDisabled : R.string.NM_PluginCrashDisabled;
                AndroidUtilities.runOnUIThread(() -> {
                    BaseFragment fragment = LaunchActivity.getLastFragment();
                    if (fragment != null) {
                        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info,
                                LocaleController.formatString(message, id)).show();
                    }
                }, 800L);
            }
        } catch (Exception failure) {
            FileLog.e("Plugin recovery state could not be saved", failure);
            PluginCrashReports.setSafeModeReason("recovery_failed");
            AppConfig.setPluginsSafeMode(true);
        }
    }

    private void startControllerInitialization(
            final boolean startWithSafeMode, final long attempt) {
        synchronized (controllerLifecycleLock) {
            if (!initializationInProgress
                    || initializationAttempt != attempt
                    || shutdownInProgress) {
                return;
            }
        }
        try {
        NativeCrashHandler.schedulePreviousExitDiagnostics();
        try {
            ClassProxy.setMvelEvaluator((expression, context) -> {
                try {
                    return org.mvel2.MVEL.eval(expression, context);
                } catch (Throwable t) {
                    FileLog.e("nimarko: ClassProxy MVEL eval failed: " + expression, t);
                    return null;
                }
            });
        } catch (Throwable t) {
            FileLog.e("nimarko: ClassProxy.setMvelEvaluator wiring failed", t);
        }

        if (!Utilities.pluginsQueue.isAlive()) {
            Utilities.pluginsQueue = new DispatchQueue("pluginsQueue");
        }

        if (this.preferences == null) {
            this.preferences = ApplicationLoader.applicationContext.getSharedPreferences("plugin_settings", 0);
        }
        PythonPluginsEngine.recoverInterruptedPluginUpdates(this);
        recoverPluginSafetyState(startWithSafeMode);
        if (AppConfig.pluginsSafeMode) {
            AndroidUtilities.runOnUIThread(() -> {
                BaseFragment fragment = LaunchActivity.getLastFragment();
                if (fragment != null) new SafeModeBottomSheet(fragment).show();
            }, 800L);
        }

        File file = new File(ApplicationLoader.getFilesDirFixed(), PluginsConstants.PLUGINS);
        this.pluginsDir = file;
        if (!file.exists()) {
            this.pluginsDir.mkdirs();
        }
        List<PluginsEngine> engineSnapshot =
                new ArrayList<>(engines.values());
        final AtomicInteger remaining =
                new AtomicInteger(engineSnapshot.size());
        final AtomicBoolean aggregateCompleted =
                new AtomicBoolean(false);
        Runnable finishInitialization = () -> {
            if (aggregateCompleted.compareAndSet(false, true)) {
                finishControllerInitialization(attempt, true);
            }
        };
        if (engineSnapshot.isEmpty()) {
            finishInitialization.run();
            return;
        }
        for (PluginsEngine engine : engineSnapshot) {
            AtomicBoolean engineCompleted = new AtomicBoolean(false);
            Runnable engineDone = () -> {
                if (!engineCompleted.compareAndSet(false, true)) {
                    return;
                }
                if (remaining.decrementAndGet() == 0) {
                    finishInitialization.run();
                }
            };
            try {
                engine.init(engineDone);
            } catch (Throwable th) {
                FileLog.e("nimarko: plugin engine init crashed, continuing", th);
                engineDone.run();
            }
        }
        } catch (Throwable failure) {
            FileLog.e("nimarko: plugin controller initialization failed",
                    failure);
            failControllerInitialization(attempt, "engine_failure");
        }
    }

    private void timeoutControllerInitialization(long attempt) {
        failControllerInitialization(attempt, "engine_timeout");
    }

    private void failControllerInitialization(long attempt, String reason) {
        if (!finishControllerInitialization(attempt, false, reason)) {
            return;
        }
        FileLog.e("nimarko: plugin engine initialization stopped: " + reason);
        AndroidUtilities.runOnUIThread(() ->
                AppRestartHelper
                        .triggerRebirth(
                                ApplicationLoader.applicationContext));
    }

    private boolean finishControllerInitialization(
            long attempt, boolean success) {
        return finishControllerInitialization(attempt, success, null);
    }

    private boolean finishControllerInitialization(long attempt, boolean success, String reason) {
        final ArrayList<Runnable> completionCallbacks;
        synchronized (controllerLifecycleLock) {
            if (!initializationInProgress
                    || initializationAttempt != attempt) {
                return false;
            }
            if (!success && "engine_timeout".equals(reason)) {
                long now = SystemClock.elapsedRealtime();
                if (ApplicationLoader.mainInterfacePaused) initializationProgressAt = now;
                long remaining = ENGINE_INIT_TIMEOUT_MS - (now - initializationProgressAt);
                if (remaining > 0L) {
                    AndroidUtilities.runOnUIThread(
                            () -> checkControllerInitializationDeadline(attempt), remaining);
                    return false;
                }
            }
            if (!success) shutdownRequiresProcessRestart = true;
            initialized = success;
            initializationInProgress = false;
            completionCallbacks =
                    new ArrayList<>(initializationCompletionCallbacks);
            initializationCompletionCallbacks.clear();
        }
        if (!success) {
            PluginCrashReports.setSafeModeReason(reason);
            AppConfig.setPluginsSafeMode(true);
        }
        try {
            watchdog.start();
        } catch (Throwable th) {
            FileLog.e("nimarko: watchdog start failed", th);
        }
        for (Runnable completion : completionCallbacks) {
            try {
                completion.run();
            } catch (Throwable completionFailure) {
                FileLog.e("Plugin initialization completion failed",
                        completionFailure);
            }
        }
        if (success) reconcileAppLifecycle();
        return true;
    }

    public volatile boolean initialized = false;
    public boolean isInitialized() { return initialized; }

    public void checkDevServers() {
        for (PluginsEngine engine : engines.values()) {
            engine.checkDevServer();
        }
    }

    public void shutdown(final Runnable runnable) {
        final boolean startShutdown;
        synchronized (controllerLifecycleLock) {
            if (initializationInProgress && !shutdownInProgress) {
                initializationCompletionCallbacks.add(
                        () -> shutdown(runnable));
                return;
            }
            if (runnable != null) {
                shutdownCompletionCallbacks.add(runnable);
            }
            if (shutdownInProgress) {
                return;
            }
            shutdownInProgress = true;
            controllerLifecycleEpoch.incrementAndGet();
            startShutdown = true;
        }
        if (startShutdown) {
            completeCancelledToggleCallbacks(
                    cancelPendingTogglesForLifecycleBoundary());
        }
        List<PluginsEngine> engineSnapshot =
                new ArrayList<>(engines.values());
        final AtomicBoolean aggregateCompleted =
                new AtomicBoolean(false);
        final Runnable timeout = () -> {
            if (!aggregateCompleted.compareAndSet(false, true)) {
                return;
            }
            FileLog.e("nimarko: plugin engine shutdown timed out");
            synchronized (controllerLifecycleLock) {
                shutdownRequiresProcessRestart = true;
            }
            finishControllerShutdown();
        };
        Runnable finishShutdown = () -> {
            if (!aggregateCompleted.compareAndSet(false, true)) {
                return;
            }
            AndroidUtilities.cancelRunOnUIThread(timeout);
            AndroidUtilities.runOnUIThread(
                    this::finishControllerShutdown);
        };
        AndroidUtilities.runOnUIThread(
                timeout, ENGINE_SHUTDOWN_TIMEOUT_MS);
        if (engineSnapshot.isEmpty()) {
            finishShutdown.run();
            return;
        }
        boolean posted = Utilities.pluginsQueue.postRunnable(() -> {
            final AtomicInteger remaining =
                    new AtomicInteger(engineSnapshot.size());
            for (PluginsEngine engine : engineSnapshot) {
                final AtomicBoolean engineCompleted =
                        new AtomicBoolean(false);
                Runnable engineDone = () -> {
                    if (!engineCompleted.compareAndSet(false, true)) {
                        return;
                    }
                    if (remaining.decrementAndGet() == 0) {
                        finishShutdown.run();
                    }
                };
                try {
                    engine.shutdown(engineDone);
                } catch (Throwable shutdownFailure) {
                    FileLog.e("nimarko: plugin engine shutdown failed",
                            shutdownFailure);
                    synchronized (controllerLifecycleLock) {
                        shutdownRequiresProcessRestart = true;
                    }
                    engineDone.run();
                }
            }
        });
        if (!posted && aggregateCompleted.compareAndSet(false, true)) {
            AndroidUtilities.cancelRunOnUIThread(timeout);
            FileLog.e("nimarko: could not enqueue plugin engine shutdown");
            synchronized (controllerLifecycleLock) {
                shutdownRequiresProcessRestart = true;
            }
            AndroidUtilities.runOnUIThread(
                    this::finishControllerShutdown);
        }
    }

    private void finishControllerShutdown() {
        completeCancelledToggleCallbacks(
                cancelPendingTogglesForLifecycleBoundary());

        for (RuntimeSlot slot :
                new ArrayList<>(currentRuntimeByPlugin.values())) {
            if (slot == null) continue;
            revokePluginRuntime(slot.token);
            PluginUiRegistry.cleanup(slot.token);
            IntentsController
                    .getInstance()
                    .removeIntentHooksByPluginId(
                            slot.token.getPluginId(), slot.token);
            runWhenPluginRuntimeQuiescent(
                    slot.token, () -> releasePluginRuntime(slot.token));
        }

        for (Plugin plugin : plugins.values()) plugin.setEnabled(false);
        this.plugins.clear();
        this.startupActivations.clear();
        for (List<SettingItem> definitions :
                new ArrayList<>(this.settings.values())) {
            clearSettingPythonReferences(definitions);
        }
        this.settings.clear();
        this.settingsRuntimeTokens.clear();
        synchronized (menuItemsById) {
            for (MenuItemRecord record : menuItemsById.values()) {
                record.releaseCallback(record.runtimeToken);
            }
            menuItemsById.clear();
            menuItemsByMenuType.clear();
        }
        this.hooks.clear();
        this.activePluginInitializations.clear();
        invalidateHooksCache();
        this.initialized = false;
        try {
            watchdog.stop();
        } catch (Throwable shutdownFailure) {
            FileLog.e("nimarko: watchdog shutdown failed", shutdownFailure);
        }

        final ArrayList<Runnable> completionCallbacks;
        synchronized (controllerLifecycleLock) {
            shutdownInProgress = false;
            completionCallbacks =
                    new ArrayList<>(shutdownCompletionCallbacks);
            shutdownCompletionCallbacks.clear();
        }
        for (Runnable completion : completionCallbacks) {
            try {
                completion.run();
            } catch (Throwable completionFailure) {
                FileLog.e("Plugin shutdown completion failed",
                        completionFailure);
            }
        }
    }

    private ArrayList<PendingToggleCallback>
            cancelPendingTogglesForLifecycleBoundary() {
        ArrayList<PendingToggleCallback> cancelled =
                new ArrayList<>();
        HashSet<String> pendingIds = new HashSet<>();
        pendingIds.addAll(pendingToggleState.keySet());
        pendingIds.addAll(pendingToggleCallbacks.keySet());
        pendingIds.addAll(enablingInProgress);
        for (String pluginId : pendingIds) {
            RuntimeCleanupPhase cleanupPhase28 = beginRuntimeCleanupPhase();
            Throwable cleanupBodyFailure28 = null;
            try { synchronized (generationLock(pluginId)) {
                toggleGenerations.put(
                        pluginId,
                        toggleGenerations.getOrDefault(pluginId, 0) + 1);
                pendingToggleState.remove(pluginId);
                enablingInProgress.remove(pluginId);
                cancelled.addAll(
                        drainPendingToggleCallbacksLocked(pluginId));
            } } catch (Throwable cleanupFailure28) {
                cleanupBodyFailure28 = cleanupFailure28;
                throw cleanupFailure28;
            } finally {
                cleanupPhase28.close(cleanupBodyFailure28);
            }
        }
        return cancelled;
    }

    private void completeCancelledToggleCallbacks(
            List<PendingToggleCallback> callbacks) {
        if (callbacks == null || callbacks.isEmpty()) return;
        AndroidUtilities.runOnUIThread(() -> {
            for (PendingToggleCallback pending : callbacks) {
                if (pending == null || pending.callback == null) continue;
                try {
                    pending.callback.run(null);
                } catch (Throwable callbackFailure) {
                    FileLog.e("Plugin lifecycle callback failed",
                            callbackFailure);
                }
            }
        });
    }

    public boolean clearPluginSettingsPreferences(String pluginId, boolean clearEnabledState) {
        if (TextUtils.isEmpty(pluginId)) return false;
        boolean cleared = true;
        PluginsEngine pluginEngine = getPluginEngine(pluginId);
        if (pluginEngine != null) {
            cleared = pluginEngine.clearPluginSettings(pluginId);
        }
        if (clearEnabledState && this.preferences != null) {
            String key = PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId;
            if (this.preferences.contains(key)) {
                cleared &= this.preferences.edit().remove(key).commit();
            }
        }
        return cleared;
    }

    public void restart() {
        restart(AppConfig.pluginsSafeMode);
    }

    public void restart(final boolean startWithSafeMode) {
        PluginsEngine pythonEngine = engines.get(
                PluginsConstants.PYTHON);
        if (pythonEngine instanceof PythonPluginsEngine
                && ((PythonPluginsEngine) pythonEngine)
                        .requiresProcessRestart()) {
            FileLog.w("nimarko: Python lifecycle is wedged; "
                    + "performing a clean process restart");
            AppRestartHelper
                    .triggerRebirth(
                            ApplicationLoader.applicationContext);
            return;
        }
        shutdown(() -> {
            PluginsEngine latestPythonEngine =
                    engines.get(PluginsConstants.PYTHON);
            final boolean failedShutdown;
            synchronized (controllerLifecycleLock) {
                failedShutdown = shutdownRequiresProcessRestart;
            }
            if (failedShutdown
                    || (latestPythonEngine instanceof PythonPluginsEngine
                    && ((PythonPluginsEngine) latestPythonEngine)
                            .requiresProcessRestart())) {
                FileLog.w("nimarko: Python lifecycle wedged during shutdown; "
                        + "performing a clean process restart");
                AppRestartHelper
                        .triggerRebirth(
                                ApplicationLoader.applicationContext);
                return;
            }
            if (AppConfig.pluginsEngine) {
                init(startWithSafeMode, null);
            }
        });
    }

    public List<SettingItem> getPluginSettingsList(String str) {
        if (TextUtils.isEmpty(str)) {
            return null;
        }
        return this.settings.get(str);
    }

    public void setPluginEnabled(final String str, final boolean z, final Utilities.Callback<String> callback) {
        final long requestEpoch;
        synchronized (controllerLifecycleLock) {
            if (shutdownInProgress) {
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(
                            () -> callback.run(null));
                }
                return;
            }
            requestEpoch = controllerLifecycleEpoch.get();
        }
        if (str == null) {
            Utilities.pluginsQueue.postRunnable(() -> {
                if (!isControllerLifecycleCurrent(requestEpoch)) {
                    if (callback != null) {
                        AndroidUtilities.runOnUIThread(
                                () -> callback.run(null));
                    }
                    return;
                }
                PluginsEngine pluginEngine = getPluginEngine((String) null);
                if (pluginEngine != null) pluginEngine.setPluginEnabled(null, z, callback);
                else if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.run(null));
            });
            return;
        }
        if (z && "NimarkoMedia".equals(str)) {
            final int specialGeneration;
            RuntimeCleanupPhase cleanupPhase29 = beginRuntimeCleanupPhase();
            Throwable cleanupBodyFailure29 = null;
            try { synchronized (generationLock(str)) {
                if (!isControllerLifecycleCurrent(requestEpoch)) {
                    if (callback != null) {
                        AndroidUtilities.runOnUIThread(
                                () -> callback.run(null));
                    }
                    return;
                }
                specialGeneration =
                        toggleGenerations.getOrDefault(str, 0) + 1;
                toggleGenerations.put(str, specialGeneration);
            } } catch (Throwable cleanupFailure29) {
                cleanupBodyFailure29 = cleanupFailure29;
                throw cleanupFailure29;
            } finally {
                cleanupPhase29.close(cleanupBodyFailure29);
            }
            Plugin nm = this.plugins.get(str);
            if (nm != null) {
                nm.setEnabled(false);
            }
            if (this.preferences != null) {
                this.preferences.edit().putBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + str, false).apply();
            }
            cleanupPlugin(str, getCurrentPluginRuntime(str));
            invalidateInterestedPluginsCache();
            enablingInProgress.remove(str);
            pendingToggleState.remove(str);
            final List<PendingToggleCallback> callbacks;
            RuntimeCleanupPhase cleanupPhase30 = beginRuntimeCleanupPhase();
            Throwable cleanupBodyFailure30 = null;
            try { synchronized (generationLock(str)) {
                callbacks = drainPendingToggleCallbacksLocked(str);
                if (callback != null) {
                    callbacks.add(new PendingToggleCallback(
                            z, specialGeneration, requestEpoch, callback));
                }
            } } catch (Throwable cleanupFailure30) {
                cleanupBodyFailure30 = cleanupFailure30;
                throw cleanupFailure30;
            } finally {
                cleanupPhase30.close(cleanupBodyFailure30);
            }
            notifyPluginsChanged();
            AndroidUtilities.runOnUIThread(() -> {
                BaseFragment lastFragment = LaunchActivity.getLastFragment();
                if (lastFragment != null) {
                    BulletinFactory.of(lastFragment).createSimpleBulletin(R.raw.info,
                            AndroidUtilities.replaceTags(LocaleController.getString(R.string.NM_MediaBuiltIn))
                    ).show();
                } else {
                    BulletinFactory.global().createSimpleBulletin(R.raw.info,
                            AndroidUtilities.replaceTags(LocaleController.getString(R.string.NM_MediaBuiltIn))
                    ).show();
                }
            });
            deletePlugin(str, errStr -> {
                deliverToggleCallbacks(
                        callbacks, false, specialGeneration,
                        requestEpoch, errStr);
            });
            return;
        }
        final Boolean prior;
        final List<PendingToggleCallback> batch;
        final int generation;
        final PluginCleanup immediateCleanup;
        RuntimeCleanupPhase cleanupPhase31 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure31 = null;
        try { synchronized (generationLock(str)) {
            if (!isControllerLifecycleCurrent(requestEpoch)) {
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(
                            () -> callback.run(null));
                }
                return;
            }
            PluginRuntimeToken current = z ? getCurrentPluginRuntime(str) : null;
            prior = pendingToggleState.get(str);
            int previous = toggleGenerations.getOrDefault(str, 0);
            boolean sameEnable = z && (Boolean.TRUE.equals(prior)
                    || current != null && getPluginRuntimeTaskDecision(current) != RUNTIME_TASK_DROP);
            generation = sameEnable ? previous : previous + 1;
            toggleGenerations.put(str, generation);
            pendingToggleState.put(str, z);
            batch = pendingToggleCallbacks.computeIfAbsent(str, ignored -> new CopyOnWriteArrayList<>());
            if (callback != null || !batch.isEmpty()) {
                batch.add(new PendingToggleCallback(z, generation, requestEpoch, callback));
            }
            if (!z) {
                enablingInProgress.remove(str);
                Plugin plugin = this.plugins.get(str);
                if (plugin != null) {
                    plugin.setEnabled(false);
                }
                immediateCleanup = detachPluginRuntimeLocked(str);
            } else {
                enablingInProgress.add(str);
                immediateCleanup = null;
            }
        } } catch (Throwable cleanupFailure31) {
            cleanupBodyFailure31 = cleanupFailure31;
            throw cleanupFailure31;
        } finally {
            cleanupPhase31.close(cleanupBodyFailure31);
        }
        if (!z) {
            if (this.preferences != null) {
                this.preferences.edit()
                        .putBoolean(PREF_PLUGIN_ENABLED_KEY_PREFIX + str, false)
                        .apply();
            }
            finishPluginDeactivation(immediateCleanup);
            invalidateInterestedPluginsCache();
            notifyPluginsChanged();
        }
        if (prior != null) {
            FileLog.d("nimarko: coalesced toggle for " + str + " (target=" + z + ")");
            return;
        }
        enqueueToggle(str, generation, requestEpoch, batch);
    }

    private void enqueueToggle(String id, int generation, long epoch, List<PendingToggleCallback> batch) {
        if (Utilities.pluginsQueue.postRunnable(() -> runToggleLoop(id, generation, epoch, batch))) return;
        final List<PendingToggleCallback> callbacks;
        final boolean target;
        final int latest;
        synchronized (generationLock(id)) {
            if (!isControllerLifecycleCurrent(epoch) || pendingToggleCallbacks.get(id) != batch) return;
            Boolean pending = pendingToggleState.remove(id);
            if (pending == null) return;
            target = pending;
            latest = getPluginToggleGeneration(id);
            enablingInProgress.remove(id);
            callbacks = drainPendingToggleCallbacksLocked(id);
        }
        deliverToggleCallbacks(callbacks, target, latest, epoch, "Plugin queue is unavailable");
        notifyPluginsChanged();
    }

    private void runToggleLoop(
            String str, int scheduledGeneration, long scheduledEpoch, List<PendingToggleCallback> batch) {
        if (!isControllerLifecycleCurrent(scheduledEpoch)) {
            return;
        }
        final boolean targetState;
        final int appliedGeneration;
        RuntimeCleanupPhase cleanupPhase32 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure32 = null;
        try { synchronized (generationLock(str)) {
            if (!isControllerLifecycleCurrent(scheduledEpoch) || pendingToggleCallbacks.get(str) != batch) {
                return;
            }
            Boolean target = pendingToggleState.get(str);
            if (target == null) {
                return;
            }
            targetState = target;
            appliedGeneration = toggleGenerations.getOrDefault(
                    str, scheduledGeneration);
        } } catch (Throwable cleanupFailure32) {
            cleanupBodyFailure32 = cleanupFailure32;
            throw cleanupFailure32;
        } finally {
            cleanupPhase32.close(cleanupBodyFailure32);
        }
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine == null) {
            List<PendingToggleCallback> callbacks = Collections.emptyList();
            boolean retry = false;
            int retryGeneration = appliedGeneration;
            RuntimeCleanupPhase cleanupPhase33 = beginRuntimeCleanupPhase();
            Throwable cleanupBodyFailure33 = null;
            try { synchronized (generationLock(str)) {
                if (pendingToggleCallbacks.get(str) != batch) return;
                if (toggleGenerations.getOrDefault(str, 0) == appliedGeneration
                        && pendingToggleState.remove(str, targetState)) {
                    callbacks = drainPendingToggleCallbacksLocked(str);
                    enablingInProgress.remove(str);
                } else if (pendingToggleState.containsKey(str)) {
                    retry = true;
                    retryGeneration = toggleGenerations.getOrDefault(
                            str, appliedGeneration);
                }
            } } catch (Throwable cleanupFailure33) {
                cleanupBodyFailure33 = cleanupFailure33;
                throw cleanupFailure33;
            } finally {
                cleanupPhase33.close(cleanupBodyFailure33);
            }
            if (retry) {
                enqueueToggle(str, retryGeneration, scheduledEpoch, batch);
                return;
            }
            deliverToggleCallbacks(
                    callbacks, targetState, appliedGeneration,
                    scheduledEpoch,
                    "Plugin not found: " + str);
            return;
        }
        final AtomicBoolean completionOnce = new AtomicBoolean(false);
        Utilities.Callback<String> engineCompletion = errStr -> {
            if (!completionOnce.compareAndSet(false, true)) {
                FileLog.w("nimarko: duplicate plugin toggle callback ignored for "
                        + str + "@" + appliedGeneration);
                return;
            }
            if (!isControllerLifecycleCurrent(scheduledEpoch)) {
                return;
            }
            final Boolean latest;
            final int latestGeneration;
            RuntimeCleanupPhase cleanupPhase34 = beginRuntimeCleanupPhase();
            Throwable cleanupBodyFailure34 = null;
            try { synchronized (generationLock(str)) {
                if (pendingToggleCallbacks.get(str) != batch) return;
                latest = pendingToggleState.get(str);
                latestGeneration = toggleGenerations.getOrDefault(
                        str, appliedGeneration);
            } } catch (Throwable cleanupFailure34) {
                cleanupBodyFailure34 = cleanupFailure34;
                throw cleanupFailure34;
            } finally {
                cleanupPhase34.close(cleanupBodyFailure34);
            }
            if (latest != null && (latest != targetState || latestGeneration != appliedGeneration)) {
                FileLog.d("nimarko: reconciling toggle for " + str
                        + " (applied=" + targetState + ", latest=" + latest + ")");
                enqueueToggle(str, latestGeneration, scheduledEpoch, batch);
            } else {
                List<PendingToggleCallback> completionCallbacks;
                RuntimeCleanupPhase cleanupPhase35 = beginRuntimeCleanupPhase();
                Throwable cleanupBodyFailure35 = null;
                try { synchronized (generationLock(str)) {
                    if (!isControllerLifecycleCurrent(scheduledEpoch) || pendingToggleCallbacks.get(str) != batch) {
                        return;
                    }
                    if (toggleGenerations.getOrDefault(str, 0) != appliedGeneration
                            || !pendingToggleState.remove(str, targetState)) {
                        enqueueToggle(str, getPluginToggleGeneration(str), scheduledEpoch, batch);
                        return;
                    }
                    completionCallbacks = drainPendingToggleCallbacksLocked(str);
                    enablingInProgress.remove(str);
                } } catch (Throwable cleanupFailure35) {
                    cleanupBodyFailure35 = cleanupFailure35;
                    throw cleanupFailure35;
                } finally {
                    cleanupPhase35.close(cleanupBodyFailure35);
                }
                deliverToggleCallbacks(
                        completionCallbacks, targetState,
                        appliedGeneration, scheduledEpoch, errStr);
            }
        };
        try {
            pluginEngine.setPluginEnabled(
                    str, targetState, appliedGeneration,
                    engineCompletion);
        } catch (Throwable toggleFailure) {
            FileLog.e("nimarko: plugin toggle call failed for " + str,
                    toggleFailure);
            engineCompletion.run(
                    "Plugin toggle failed: "
                            + String.valueOf(toggleFailure.getMessage()));
        }
        invalidateInterestedPluginsCache();
    }

    private List<PendingToggleCallback> drainPendingToggleCallbacksLocked(
            String pluginId) {
        CopyOnWriteArrayList<PendingToggleCallback> callbacks =
                pendingToggleCallbacks.remove(pluginId);
        if (callbacks == null) return new ArrayList<>();
        List<PendingToggleCallback> drained = new ArrayList<>(callbacks);
        callbacks.clear();
        return drained;
    }

    private void deliverToggleCallbacks(
            List<PendingToggleCallback> callbacks,
            boolean finalState, int appliedGeneration,
            long appliedEpoch,
            String error) {
        if (callbacks == null || callbacks.isEmpty()) return;
        AndroidUtilities.runOnUIThread(() -> {
            PendingToggleCallback latest = callbacks.get(callbacks.size() - 1);
            for (PendingToggleCallback pending : callbacks) {
                if (pending == null || pending.callback == null) continue;
                try {
                    pending.callback.run(
                            pending == latest && pending.requestedState == finalState
                                    && pending.generation
                                            == appliedGeneration
                                    && pending.lifecycleEpoch
                                            == appliedEpoch
                                    ? error : null);
                } catch (Throwable callbackFailure) {
                    FileLog.e("Plugin toggle callback failed", callbackFailure);
                }
            }
        });
    }

    private void deliverToggleCallbacks(
            List<PendingToggleCallback> callbacks,
            boolean finalState, String ignoredError) {
        deliverToggleCallbacks(
                callbacks, finalState, Integer.MIN_VALUE,
                Long.MIN_VALUE, null);
    }

    public void completePluginToggleForAbandonedRuntime(
            String pluginId, String error) {
        if (TextUtils.isEmpty(pluginId)) return;
        final List<PendingToggleCallback> callbacks;
        final boolean requestedState;
        final int generation;
        final long lifecycleEpoch = controllerLifecycleEpoch.get();
        RuntimeCleanupPhase cleanupPhase36 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure36 = null;
        try { synchronized (generationLock(pluginId)) {
            Boolean pending = pendingToggleState.remove(pluginId);
            requestedState = pending != null && pending;
            generation = toggleGenerations.getOrDefault(pluginId, 0);
            callbacks = drainPendingToggleCallbacksLocked(pluginId);
            enablingInProgress.remove(pluginId);
            Plugin plugin = plugins.get(pluginId);
            if (plugin != null) {
                plugin.setEnabled(false);
            }
        } } catch (Throwable cleanupFailure36) {
            cleanupBodyFailure36 = cleanupFailure36;
            throw cleanupFailure36;
        } finally {
            cleanupPhase36.close(cleanupBodyFailure36);
        }
        invalidateInterestedPluginsCache();
        notifyPluginsChanged();
        deliverToggleCallbacks(
                callbacks, requestedState, generation,
                lifecycleEpoch, requestedState ? error : null);
    }

    public boolean forceDisablePluginDurably(String pluginId) {
        return forceDisablePluginDurably(pluginId, null, null);
    }

    public boolean forceDisablePluginDurably(String pluginId, Plugin expected, PluginRuntimeToken runtime) {
        if (TextUtils.isEmpty(pluginId)) return false;
        final PluginCleanup cleanup;
        final List<PendingToggleCallback> supersededCallbacks;
        final boolean preferenceSaved;
        RuntimeCleanupPhase cleanupPhase37 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure37 = null;
        try { synchronized (generationLock(pluginId)) {
            if (expected != null && (plugins.get(pluginId) != expected
                    || !Objects.equals(getCurrentPluginRuntime(pluginId), runtime))) return false;
            toggleGenerations.put(
                    pluginId,
                    toggleGenerations.getOrDefault(pluginId, 0) + 1);
            pendingToggleState.remove(pluginId);
            enablingInProgress.remove(pluginId);
            supersededCallbacks =
                    drainPendingToggleCallbacksLocked(pluginId);

            Plugin plugin = plugins.get(pluginId);
            if (plugin != null) {
                plugin.setEnabled(false);
            }

            boolean committed = false;
            if (preferences != null) {
                try {
                    committed = preferences.edit()
                            .putBoolean(
                                    PREF_PLUGIN_ENABLED_KEY_PREFIX
                                            + pluginId,
                                    false)
                            .commit();
                } catch (Throwable preferenceFailure) {
                    FileLog.e("Could not persist watchdog disable for "
                            + pluginId, preferenceFailure);
                }
            }
            preferenceSaved = committed;
            cleanup = detachPluginRuntimeLocked(pluginId);
        } } catch (Throwable cleanupFailure37) {
            cleanupBodyFailure37 = cleanupFailure37;
            throw cleanupFailure37;
        } finally {
            cleanupPhase37.close(cleanupBodyFailure37);
        }

        finishPluginDeactivation(cleanup);
        deliverToggleCallbacks(
                supersededCallbacks, false, null);
        invalidateInterestedPluginsCache();
        notifyPluginsChanged();
        scheduleRetiredPluginCleanups(cleanup.runtimeToken);
        return preferenceSaved;
    }

    public boolean forceDeletePluginDurably(String pluginId) {
        return forceDeletePluginDurably(pluginId, null, null);
    }

    public boolean forceDeletePluginDurably(String pluginId, Plugin expected, PluginRuntimeToken runtime) {
        if (TextUtils.isEmpty(pluginId)
                || !pluginId.matches("^[a-zA-Z][a-zA-Z0-9_-]{1,31}$")) {
            return false;
        }
        final PluginCleanup cleanup;
        final List<PendingToggleCallback> supersededCallbacks;
        final boolean preferenceSaved;
        RuntimeCleanupPhase cleanupPhase38 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure38 = null;
        try { synchronized (generationLock(pluginId)) {
            if (expected != null && (plugins.get(pluginId) != expected
                    || !Objects.equals(getCurrentPluginRuntime(pluginId), runtime))) return false;
            try {
                if (!PythonPluginsEngine.prepareDurablePluginDeletion(
                        this, pluginId)) {
                    return false;
                }
            } catch (Throwable preparationFailure) {
                FileLog.e("Could not prepare watchdog deletion for "
                        + pluginId, preparationFailure);
                return false;
            }

            toggleGenerations.put(
                    pluginId,
                    toggleGenerations.getOrDefault(pluginId, 0) + 1);
            pendingToggleState.remove(pluginId);
            enablingInProgress.remove(pluginId);
            supersededCallbacks =
                    drainPendingToggleCallbacksLocked(pluginId);

            Plugin plugin = plugins.get(pluginId);
            if (plugin != null) {
                plugin.setEnabled(false);
            }

            boolean committed = false;
            if (preferences != null) {
                try {
                    committed = preferences.edit()
                            .putBoolean(
                                    PREF_PLUGIN_ENABLED_KEY_PREFIX
                                            + pluginId,
                                    false)
                            .commit();
                } catch (Throwable preferenceFailure) {
                    FileLog.e("Could not persist watchdog delete disable for "
                            + pluginId, preferenceFailure);
                }
            }
            preferenceSaved = committed;
            cleanup = detachPluginRuntimeLocked(pluginId);
        } } catch (Throwable cleanupFailure38) {
            cleanupBodyFailure38 = cleanupFailure38;
            throw cleanupFailure38;
        } finally {
            cleanupPhase38.close(cleanupBodyFailure38);
        }

        finishPluginDeactivation(cleanup);
        deliverToggleCallbacks(
                supersededCallbacks, false, null);
        invalidateInterestedPluginsCache();
        notifyPluginsChanged();
        scheduleRetiredPluginCleanups(cleanup.runtimeToken);
        if (!preferenceSaved) {
            FileLog.w("Frozen plugin disable preference was not persisted; "
                    + "durable delete recovery will still remove "
                    + pluginId);
        }
        return true;
    }

    public void deletePlugin(final String str, final Utilities.Callback<String> callback) {
        if (TextUtils.isEmpty(str)
                || !str.matches("^[a-zA-Z][a-zA-Z0-9_-]{1,31}$")) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() ->
                        callback.run("Invalid plugin id"));
            }
            return;
        }
        DispatchQueue queue = getOrCreatePluginsQueue();
        if (Thread.currentThread() != queue) {
            if (!queue.postRunnable(() -> deletePlugin(str, callback))
                    && callback != null) {
                AndroidUtilities.runOnUIThread(() ->
                        callback.run("Plugin queue is unavailable"));
            }
            return;
        }
        PluginCleanup immediateCleanup = null;
        List<PendingToggleCallback> supersededCallbacks =
                Collections.emptyList();
        boolean deletionPrepared;
        RuntimeCleanupPhase cleanupPhase39 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure39 = null;
        try { synchronized (generationLock(str)) {
            try {
                deletionPrepared =
                        PythonPluginsEngine.prepareDurablePluginDeletion(
                                this, str);
            } catch (Throwable preparationFailure) {
                deletionPrepared = false;
                FileLog.e("Could not prepare durable plugin deletion for "
                        + str, preparationFailure);
            }
            if (deletionPrepared) {
                toggleGenerations.put(
                        str, toggleGenerations.getOrDefault(str, 0) + 1);
                pendingToggleState.remove(str);
                enablingInProgress.remove(str);
                supersededCallbacks =
                        drainPendingToggleCallbacksLocked(str);
                Plugin plugin = plugins.get(str);
                if (plugin != null) {
                    plugin.setEnabled(false);
                }
                immediateCleanup = detachPluginRuntimeLocked(str);
            }
        } } catch (Throwable cleanupFailure39) {
            cleanupBodyFailure39 = cleanupFailure39;
            throw cleanupFailure39;
        } finally {
            cleanupPhase39.close(cleanupBodyFailure39);
        }
        if (!deletionPrepared) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() ->
                        callback.run(
                                "Could not prepare plugin deletion: "
                                        + str));
            }
            return;
        }
        if (preferences != null) {
            preferences.edit()
                    .putBoolean(
                            PREF_PLUGIN_ENABLED_KEY_PREFIX + str,
                            false)
                    .commit();
        }
        finishPluginDeactivation(immediateCleanup);
        deliverToggleCallbacks(
                supersededCallbacks, false, null);
        invalidateInterestedPluginsCache();
        notifyPluginsChanged();
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine != null) {
            pluginEngine.deletePlugin(str, callback);
        } else if (callback != null) {
            AndroidUtilities.runOnUIThread(() ->
                    callback.run("Plugin engine is unavailable"));
        }
    }

    public void cleanupPlugin(String str) {
        cleanupPlugin(str, captureCurrentPluginRuntime());
    }

    public void cleanupPlugin(String str, PluginRuntimeToken runtimeToken) {
        if (TextUtils.isEmpty(str)) return;
        final PluginCleanup cleanup;
        RuntimeCleanupPhase cleanupPhase40 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure40 = null;
        try { synchronized (generationLock(str)) {
            if (runtimeToken == null
                    && currentRuntimeByPlugin.get(str) != null) {
                FileLog.w("Skipped tokenless cleanup for exact runtime "
                        + currentRuntimeByPlugin.get(str).token);
                return;
            }
            if (runtimeToken != null
                    && !str.equals(runtimeToken.getPluginId())) {
                FileLog.w("Rejected cleanup token " + runtimeToken
                        + " for plugin " + str);
                return;
            }
            cleanup = detachPluginRuntimeLocked(str, runtimeToken);
        } } catch (Throwable cleanupFailure40) {
            cleanupBodyFailure40 = cleanupFailure40;
            throw cleanupFailure40;
        } finally {
            cleanupPhase40.close(cleanupBodyFailure40);
        }
        finishPluginDeactivation(cleanup);
        if (runtimeToken != null && runtimeToken.equals(captureCurrentPluginRuntime())) {
            scheduleRetiredPluginCleanups(runtimeToken);
        }
    }

    private PluginCleanup detachPluginRuntimeLocked(String str) {
        return detachPluginRuntimeLocked(str, null);
    }

    private PluginCleanup detachPluginRuntimeLocked(
            String str, PluginRuntimeToken runtimeToken) {
        RuntimeSlot currentSlot = currentRuntimeByPlugin.get(str);
        boolean ownsCurrent = runtimeToken == null
                || (currentSlot != null && currentSlot.token.equals(runtimeToken));
        PluginRuntimeToken quiescenceToken = runtimeToken;
        if (runtimeToken == null) {
            quiescenceToken = revokePluginRuntimeLocked(str);
        } else {
            revokePluginRuntime(runtimeToken);
        }
        PluginRuntimeToken detachToken =
                runtimeToken != null ? runtimeToken : quiescenceToken;
        if (ownsCurrent) {
            runtimeEpochs.put(str, runtimeEpochs.getOrDefault(str, 0) + 1);
        }

        Set<HookRecord> pluginHooks = this.hooks.get(str);
        List<HookRecord> detachedHooks = Collections.emptyList();
        if (pluginHooks != null && !pluginHooks.isEmpty()) {
            if (detachToken == null) {
                if (this.hooks.remove(str, pluginHooks)) {
                    detachedHooks = new ArrayList<>(pluginHooks);
                }
            } else {
                detachedHooks = pluginHooks.stream()
                        .filter(record -> detachToken.equals(record.getRuntimeToken()))
                        .collect(Collectors.toList());
                if (!detachedHooks.isEmpty()) {
                    pluginHooks.removeAll(detachedHooks);
                    if (pluginHooks.isEmpty()) {
                        this.hooks.remove(str, pluginHooks);
                    }
                }
            }
        }
        if (!detachedHooks.isEmpty()) {
            invalidateHooksCache();
        }

        boolean settingsDetached = false;
        List<SettingItem> detachedSettings = null;
        if (detachToken == null) {
            settingsRuntimeTokens.remove(str);
            detachedSettings = this.settings.remove(str);
            settingsDetached = detachedSettings != null;
        } else {
            PluginRuntimeToken settingsOwner = settingsRuntimeTokens.get(str);
            if (detachToken.equals(settingsOwner)
                    && settingsRuntimeTokens.remove(str, settingsOwner)) {
                detachedSettings = this.settings.remove(str);
                settingsDetached = detachedSettings != null;
            }
        }
        clearSettingPythonReferences(detachedSettings);
        boolean menuItemsDetached = false;
        for (MenuItemRecord record : new ArrayList<>(this.menuItemsById.values())) {
            if (!str.equals(record.pluginId)
                    || (detachToken != null && !detachToken.equals(record.runtimeToken))
                    || !detachMenuItem(record)) {
                continue;
            }
            menuItemsDetached = true;
        }
        IntentsController.getInstance()
                .removeIntentHooksByPluginId(str, detachToken);
        PluginRuntimeToken delayedCleanupToken = detachToken;
        return new PluginCleanup(str, delayedCleanupToken, quiescenceToken,
                detachedHooks, settingsDetached, menuItemsDetached, true);
    }

    private static void clearSettingPythonReferences(
            List<SettingItem> definitions) {
        if (definitions == null) return;
        for (SettingItem item : definitions) {
            if (item == null) continue;
            try {
                item.clearPythonReferences();
            } catch (Throwable failure) {
                FileLog.e("Unable to clear plugin setting callbacks",
                        failure);
            }
        }
    }

    private void finishPluginDeactivation(PluginCleanup cleanup) {
        if (cleanup == null) return;
        if (cleanup.settingsDetached) {
            AndroidUtilities.runOnUIThread(() ->
                    NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(
                            NotificationCenter.pluginSettingsUnregistered,
                            cleanup.pluginId, cleanup.runtimeToken));
        }
        if (cleanup.menuItemsDetached) {
            AndroidUtilities.runOnUIThread(() ->
                    NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(
                            NotificationCenter.pluginMenuItemsUpdated));
        }
        if (cleanup.cleanPythonRegistries) {
            if (cleanup.runtimeToken != null) {
                PluginUiRegistry.cleanup(
                        cleanup.runtimeToken);
            } else {
                PluginUiRegistry.cleanupPlugin(
                        cleanup.pluginId);
            }
        }
        Runnable externalCleanup = () -> cleanupDetachedHooks(cleanup);
        DispatchQueue queue = Utilities.pluginsQueue;
        if (Thread.currentThread() == queue) {
            externalCleanup.run();
        } else {
            queue.postRunnable(externalCleanup);
        }
        if (cleanup.cleanPythonRegistries) {
            runWhenPluginRuntimeQuiescent(cleanup.quiescenceToken, () -> {
                pluginRegistryCleanupQueue.postRunnable(
                        () -> cleanupPythonRegistries(cleanup));
            });
        }
    }

    private void cleanupDetachedHooks(PluginCleanup cleanup) {
        for (HookRecord hookRecord : cleanup.detachedHooks) {
            try {
                hookRecord.cleanup();
            } catch (Throwable th) {
                FileLog.e("Error cleaning runtime hook for plugin " + cleanup.pluginId, th);
            }
        }
        if (!cleanup.detachedHooks.isEmpty()) {
            FileLog.d("Removed all (" + cleanup.detachedHooks.size()
                    + ") hooks for plugin " + cleanup.pluginId);
        }
    }

    private void cleanupPythonRegistries(PluginCleanup cleanup) {
        try {
            if (cleanup.runtimeToken == null
                    && getCurrentPluginRuntime(cleanup.pluginId) != null) {
                FileLog.d("Skipped stale broad Python cleanup for active plugin "
                        + cleanup.pluginId);
                return;
            }
            if (com.chaquo.python.Python.isStarted()
                    && !PythonPluginsEngine
                            .isProcessPythonRuntimeAbandoned()) {
                com.chaquo.python.Python.getInstance().getModule("intents")
                        .callAttr("_remove_intent_hooks_for_plugin",
                                cleanup.pluginId, cleanup.runtimeToken);
                com.chaquo.python.Python.getInstance().getModule("file_utils")
                        .callAttr("_remove_file_hooks_for_plugin",
                                cleanup.pluginId, cleanup.runtimeToken);
            }
        } catch (Throwable th) {
            FileLog.e("Error cleaning Python registries for plugin " + cleanup.pluginId, th);
        }
    }

    public String getPluginPath(String str) {
        PluginsEngine pluginEngine;
        if (str == null || TextUtils.isEmpty(str) || (pluginEngine = getPluginEngine(str)) == null) {
            return null;
        }
        return pluginEngine.getPluginPath(str);
    }

    public void showInstallDialog(BaseFragment baseFragment, MessageObject messageObject) {
        showInstallDialog(baseFragment, InstallPluginBottomSheet.PluginInstallParams.of(messageObject));
    }

    public static boolean maybeShowInstallDialog(MessageObject messageObject, BaseFragment fragment) {
        try {
            if (fragment != null && isPlugin(messageObject)) {
                getInstance().showInstallDialog(fragment, messageObject);
                return true;
            }
        } catch (Throwable t) {
            FileLog.e("nimarko: maybeShowInstallDialog failed", t);
        }
        return false;
    }

    public void showInstallDialog(BaseFragment baseFragment, String str, boolean z) {
        showInstallDialog(baseFragment, new InstallPluginBottomSheet.PluginInstallParams(str, z));
    }

    private void showInstallDialog(final BaseFragment baseFragment, InstallPluginBottomSheet.PluginInstallParams pluginInstallParams) {
        if (baseFragment == null || !AndroidUtilities.isActivityRunning(baseFragment.getParentActivity()) || TextUtils.isEmpty(pluginInstallParams.filePath)) {
            return;
        }
        File file = new File(pluginInstallParams.filePath);
        if (BannerController.isBannerPluginFile(file)) {
            BulletinFactory.of(baseFragment)
                    .createSimpleBulletin(R.raw.info,
                            AndroidUtilities.replaceTags(LocaleController.getString(R.string.NM_BAN_PluginIntegrated)))
                    .show();
            return;
        }
        if (!AppConfig.pluginsEngine) {
            BulletinFactory.of(baseFragment).createSimpleBulletin(R.raw.error, AndroidUtilities.replaceTags(LocaleController.formatString(R.string.PluginNotEnabled, file.getName())), LocaleController.getString(R.string.Enable), 2750, () -> baseFragment.presentFragment(new PluginsActivity())).show();
            return;
        }
        if (AppConfig.pluginsSafeMode) {
            BulletinFactory.of(baseFragment).createSimpleBulletin(R.raw.error,
                    AndroidUtilities.replaceTags(
                            LocaleController.getString(R.string.PluginsSafeModeOn))).show();
            return;
        }
        PluginsEngine pluginEngine = getPluginEngine(file);
        if (pluginEngine == null) {
            BulletinFactory.of(baseFragment).createSimpleBulletin(R.raw.error,
                    AndroidUtilities.replaceTags(
                            LocaleController.getString(R.string.NM_AddPluginFailed))).show();
            return;
        }
        pluginEngine.showInstallDialog(baseFragment, pluginInstallParams);
    }

    public enum PluginSettingsUiResult {
        APPLIED,
        STALE,
        FAILED
    }

    public static final class PluginSettingsUiSource implements PluginUiRegistry.RuntimeOwnedUi {
        private final PluginsController controller;
        private final String pluginId;
        private final PluginRuntimeToken runtimeToken;
        private final boolean root;
        private volatile Supplier<List<SettingItem>> refresher;
        private volatile List<SettingItem> definitions;
        private volatile Set<SettingItem> rootDefinitions;
        private volatile boolean cleared;

        private PluginSettingsUiSource(PluginsController controller, String pluginId,
                PluginRuntimeToken runtimeToken, List<SettingItem> definitions,
                Supplier<List<SettingItem>> refresher) {
            this.controller = controller;
            this.pluginId = pluginId;
            this.runtimeToken = runtimeToken;
            List<SettingItem> registered = TextUtils.isEmpty(pluginId)
                    ? null : controller.settings.get(pluginId);
            Set<SettingItem> registeredDefinitions = Collections.newSetFromMap(new IdentityHashMap<>());
            if (refresher == null && definitions != null && registered != null) {
                for (SettingItem item : definitions) {
                    if (pluginSettingsUiKey(item) == null) continue;
                    for (SettingItem candidate : registered) {
                        if (candidate == item) { registeredDefinitions.add(item); break; }
                    }
                }
            }
            root = refresher == null && definitions == null;
            rootDefinitions = registeredDefinitions;
            this.definitions = root ? null : definitions;
            this.refresher = root ? null : refresher;
        }

        private boolean isCurrent() {
            return !cleared && runtimeToken != null
                    && Objects.equals(pluginId, runtimeToken.getPluginId())
                    && controller.getPluginRuntimeTaskDecision(runtimeToken) == RUNTIME_TASK_RUN;
        }

        public List<SettingItem> getDefinitions() {
            if (!isCurrent()) return Collections.emptyList();
            List<SettingItem> registered = runtimeToken.equals(controller.settingsRuntimeTokens.get(pluginId))
                    ? controller.settings.get(pluginId) : null;
            if (root) return registered;
            List<SettingItem> current = definitions;
            Set<SettingItem> fromRoot = rootDefinitions;
            if (current == null || fromRoot.isEmpty()) return current;
            ArrayList<SettingItem> result = new ArrayList<>(current.size());
            for (SettingItem item : current) {
                if (!fromRoot.contains(item)) {
                    result.add(item);
                } else {
                    SettingItem replacement = findPluginSettingsUiDefinition(registered, runtimeToken,
                            pluginSettingsUiKey(item), item.type, pluginSettingsUiClass(item));
                    if (replacement != null) result.add(replacement);
                }
            }
            return result;
        }

        private boolean publish(List<SettingItem> next) {
            boolean rejected;
            synchronized (this) {
                rejected = cleared || root;
                if (!rejected) definitions = next;
            }
            if (rejected) { clearOwnedDefinitions(next); return false; }
            return true;
        }

        private synchronized void discard() {
            cleared = true;
            definitions = null;
            refresher = null;
            rootDefinitions = Collections.emptySet();
        }

        private void clearOwnedDefinitions(List<SettingItem> items) {
            if (items == null) return;
            for (SettingItem item : items) {
                if (item != null && Objects.equals(runtimeToken, item.runtimeToken)) {
                    try {
                        item.clearPythonReferences();
                    } catch (Throwable failure) {
                        FileLog.e("Unable to clear plugin settings UI definition", failure);
                    }
                }
            }
        }

        @Override
        public void clearPluginUiReferences(PluginRuntimeToken ownerToken) {
            List<SettingItem> previous;
            synchronized (this) {
                if (!Objects.equals(runtimeToken, ownerToken) || cleared) return;
                cleared = true;
                previous = definitions;
                definitions = null;
                refresher = null;
                rootDefinitions = Collections.emptySet();
            }
            clearOwnedDefinitions(previous);
        }
    }

    public static final class PluginSettingsUiEdit {
        private final PluginSettingsUiSource source;
        private final long revision;
        private final String key;
        private final String type;
        private final Class<?> definitionClass;
        private final String[] selectorItems;

        private PluginSettingsUiEdit(PluginSettingsUiSource source, long revision, SettingItem item) {
            this.source = source;
            this.revision = revision;
            key = pluginSettingsUiKey(item);
            type = item.type;
            definitionClass = pluginSettingsUiClass(item);
            selectorItems = item instanceof SelectorSetting && ((SelectorSetting) item).items != null
                    ? ((SelectorSetting) item).items.clone() : null;
        }

        public long getRevision() {
            return revision;
        }

        public String[] getSelectorItems() {
            return selectorItems == null ? null : selectorItems.clone();
        }
    }

    private static String pluginSettingsUiKey(SettingItem item) {
        if (item instanceof EditTextSetting) return ((EditTextSetting) item).key;
        if (item instanceof InputSetting) return ((InputSetting) item).key;
        if (item instanceof SelectorSetting) return ((SelectorSetting) item).key;
        if (item instanceof SwitchSetting) return ((SwitchSetting) item).key;
        return null;
    }

    private static Class<?> pluginSettingsUiClass(SettingItem item) {
        if (item instanceof EditTextSetting) return EditTextSetting.class;
        if (item instanceof InputSetting) return InputSetting.class;
        if (item instanceof SelectorSetting) return SelectorSetting.class;
        if (item instanceof SwitchSetting) return SwitchSetting.class;
        return null;
    }

    private PluginRuntimeToken registrationCaller() {
        PluginRuntimeToken caller = captureCurrentPluginRuntime();
        return caller != null ? caller : pluginWorkerRuntime.get();
    }

    private boolean isPluginSettingsUiCaller(PluginSettingsUiSource source) {
        PluginRuntimeToken caller = registrationCaller();
        return source != null && source.controller == this
                && (caller == null || caller.equals(source.runtimeToken));
    }

    public PluginSettingsUiSource createPluginSettingsUiSource(String pluginId,
            PluginRuntimeToken runtimeToken, List<SettingItem> definitions,
            Supplier<List<SettingItem>> refresher) {
        PluginSettingsUiSource source = new PluginSettingsUiSource(
                this, pluginId, runtimeToken, definitions, refresher);
        if (!isPluginSettingsUiCaller(source) || runtimeToken == null
                || !Objects.equals(pluginId, runtimeToken.getPluginId())) {
            source.discard();
        } else if (!source.isCurrent()) {
            source.clearPluginUiReferences(runtimeToken);
        } else {
            PluginUiRegistry.trackRuntimeOwnedUi(runtimeToken, source);
        }
        return source;
    }

    public long getPluginSettingsUiRevision(String pluginId) {
        if (TextUtils.isEmpty(pluginId)) return -1;
        return settingsUiRevisions.computeIfAbsent(pluginId, ignored -> new AtomicLong()).get();
    }

    public long getCompletedPluginSettingsUiResetRevision(String pluginId) {
        return TextUtils.isEmpty(pluginId) ? -1 : settingsUiCompletedResets.getOrDefault(pluginId, 0L);
    }

    public PluginSettingsUiEdit capturePluginSettingsUiEdit(
            PluginSettingsUiSource source, SettingItem item) {
        if (!isPluginSettingsUiCaller(source) || !source.isCurrent() || item == null
                || !source.runtimeToken.equals(item.runtimeToken)
                || TextUtils.isEmpty(item.type) || TextUtils.isEmpty(pluginSettingsUiKey(item))) return null;
        return new PluginSettingsUiEdit(source, getPluginSettingsUiRevision(source.pluginId), item);
    }

    public boolean isPluginSettingsUiEditCurrent(PluginSettingsUiEdit edit) {
        return edit != null && edit.source.controller == this && edit.source.isCurrent()
                && edit.revision == getPluginSettingsUiRevision(edit.source.pluginId);
    }

    public boolean refreshPluginSettingsUiSource(PluginSettingsUiSource source) {
        if (!isPluginSettingsUiCaller(source) || !source.isCurrent()) return false;
        Supplier<List<SettingItem>> refresher = source.refresher;
        if (refresher == null) return true;
        if (!enterPluginRuntime(source.runtimeToken)) return false;
        boolean started = false;
        try {
            watchdog.onPluginExecutionStarted(source.pluginId);
            started = true;
            List<SettingItem> next = refresher.get();
            if (!source.isCurrent()) {
                source.clearOwnedDefinitions(next);
                return false;
            }
            return next == null ? source.getDefinitions() != null : source.publish(next);
        } catch (RuntimeException | Error failure) {
            watchdog.onPluginExecutionFailed(source.pluginId, failure);
            throw failure;
        } finally {
            try {
                if (started) watchdog.onPluginExecutionFinished(source.pluginId);
            } finally {
                exitPluginRuntime(source.runtimeToken);
            }
        }
    }

    private SettingItem resolvePluginSettingsUiEdit(PluginSettingsUiEdit edit) {
        return findPluginSettingsUiDefinition(edit.source.getDefinitions(), edit.source.runtimeToken,
                edit.key, edit.type, edit.definitionClass);
    }

    private static SettingItem findPluginSettingsUiDefinition(List<SettingItem> definitions,
            PluginRuntimeToken runtimeToken, String key, String type, Class<?> definitionClass) {
        if (definitions == null || definitionClass == null) return null;
        SettingItem found = null;
        for (SettingItem item : definitions) {
            if (item != null && definitionClass.isInstance(item)
                    && Objects.equals(runtimeToken, item.runtimeToken)
                    && Objects.equals(type, item.type)
                    && Objects.equals(key, pluginSettingsUiKey(item))) {
                if (found != null) return null;
                found = item;
            }
        }
        return found;
    }

    private void completePluginSettingsUiAction(Utilities.Callback<PluginSettingsUiResult> callback,
            PluginSettingsUiResult result, PluginRuntimeToken caller) {
        if (callback == null) return;
        AndroidUtilities.runOnUIThread(() -> {
            if (caller != null && (getPluginRuntimeTaskDecision(caller) != RUNTIME_TASK_RUN
                    || !enterPluginRuntime(caller))) return;
            try {
                callback.run(result);
            } finally {
                if (caller != null) exitPluginRuntime(caller);
            }
        });
    }

    private boolean postPluginSettingsUiTask(Runnable task) {
        try {
            return Utilities.pluginsQueue.postRunnable(task);
        } catch (RuntimeException failure) {
            FileLog.e("Unable to queue plugin settings UI operation", failure);
            return false;
        }
    }

    public void applyPluginSettingsUiEdit(PluginSettingsUiEdit edit, Object value,
            Utilities.Callback<PluginSettingsUiResult> callback) {
        PluginRuntimeToken caller = registrationCaller();
        if (edit == null || !isPluginSettingsUiCaller(edit.source)) {
            completePluginSettingsUiAction(callback, PluginSettingsUiResult.STALE, caller);
            return;
        }
        boolean posted = postPluginSettingsUiTask(() -> {
            PluginSettingsUiResult result = PluginSettingsUiResult.STALE;
            PluginSettingsUiSource source = edit.source;
            boolean entered = false;
            boolean started = false;
            try {
                if (!isPluginSettingsUiEditCurrent(edit) || !refreshPluginSettingsUiSource(source)
                        || !isPluginSettingsUiEditCurrent(edit)) return;
                entered = enterPluginRuntime(source.runtimeToken);
                if (!entered) return;
                watchdog.onPluginExecutionStarted(source.pluginId);
                started = true;
                SettingItem item = resolvePluginSettingsUiEdit(edit);
                if (item == null) return;
                PyObject onChange;
                Object savedValue = value;
                if (item instanceof SelectorSetting) {
                    SelectorSetting selector = (SelectorSetting) item;
                    if (!(value instanceof Integer) || selector.items == null
                            || !Arrays.equals(edit.selectorItems, selector.items)
                            || (Integer) value < 0 || (Integer) value >= selector.items.length) return;
                    onChange = selector.onChangeCallback;
                } else if (item instanceof EditTextSetting) {
                    if (!(value instanceof String)) return;
                    EditTextSetting text = (EditTextSetting) item;
                    if (text.maxLength > 0 && ((String) value).length() > text.maxLength) {
                        String stringValue = (String) value;
                        int end = text.maxLength;
                        if (end > 0 && Character.isHighSurrogate(stringValue.charAt(end - 1))
                                && Character.isLowSurrogate(stringValue.charAt(end))) end--;
                        savedValue = stringValue.substring(0, end);
                    }
                    onChange = text.onChangeCallback;
                } else if (item instanceof InputSetting) {
                    if (!(value instanceof String)) return;
                    onChange = ((InputSetting) item).onChangeCallback;
                } else if (item instanceof SwitchSetting) {
                    if (!(value instanceof Boolean)) return;
                    onChange = ((SwitchSetting) item).onChangeCallback;
                } else return;
                PluginsEngine engine = getPluginEngine(source.pluginId);
                if (engine == null || getPluginRuntimeTaskDecision(source.runtimeToken) != RUNTIME_TASK_RUN) return;
                if (!engine.setPluginSettingChecked(source.pluginId, edit.key, savedValue)) {
                    result = PluginSettingsUiResult.FAILED;
                    return;
                }
                loadPluginSettings(source.pluginId, source.runtimeToken.getGeneration());
                if (getPluginRuntimeTaskDecision(source.runtimeToken) != RUNTIME_TASK_RUN) return;
                if (onChange != null) onChange.call(savedValue);
                result = PluginSettingsUiResult.APPLIED;
            } catch (Throwable failure) {
                result = PluginSettingsUiResult.FAILED;
                if (started) watchdog.onPluginExecutionFailed(source.pluginId, failure);
                FileLog.e("Plugin settings UI change failed: " + source.pluginId + "/" + edit.key, failure);
                if (failure instanceof VirtualMachineError) throw (VirtualMachineError) failure;
                if (failure instanceof ThreadDeath) throw (ThreadDeath) failure;
                if (failure instanceof LinkageError) throw (LinkageError) failure;
            } finally {
                try {
                    if (started) watchdog.onPluginExecutionFinished(source.pluginId);
                } finally {
                    if (entered) exitPluginRuntime(source.runtimeToken);
                }
                completePluginSettingsUiAction(callback, result, caller);
            }
        });
        if (!posted) completePluginSettingsUiAction(callback, PluginSettingsUiResult.FAILED, caller);
    }

    public long resetPluginSettingsUi(PluginSettingsUiSource source,
            Utilities.Callback<PluginSettingsUiResult> callback) {
        PluginRuntimeToken caller = registrationCaller();
        if (!isPluginSettingsUiCaller(source) || !source.isCurrent()) {
            completePluginSettingsUiAction(callback, PluginSettingsUiResult.STALE, caller);
            return -1;
        }
        long revision = settingsUiRevisions.computeIfAbsent(source.pluginId,
                ignored -> new AtomicLong()).incrementAndGet();
        boolean posted = postPluginSettingsUiTask(() -> {
            PluginSettingsUiResult result = PluginSettingsUiResult.STALE;
            boolean entered = false;
            try {
                if (!source.isCurrent() || revision != getPluginSettingsUiRevision(source.pluginId)) return;
                entered = enterPluginRuntime(source.runtimeToken);
                if (!entered) return;
                if (!clearPluginSettingsPreferences(source.pluginId, false)) {
                    result = PluginSettingsUiResult.FAILED;
                    return;
                }
                pluginSettingsLoadTask(source.pluginId, source.runtimeToken.getGeneration()).run();
                result = PluginSettingsUiResult.APPLIED;
            } catch (Throwable failure) {
                result = PluginSettingsUiResult.FAILED;
                FileLog.e("Plugin settings UI reset failed: " + source.pluginId, failure);
                if (failure instanceof VirtualMachineError) throw (VirtualMachineError) failure;
                if (failure instanceof ThreadDeath) throw (ThreadDeath) failure;
                if (failure instanceof LinkageError) throw (LinkageError) failure;
            } finally {
                if (entered) exitPluginRuntime(source.runtimeToken);
                settingsUiCompletedResets.merge(source.pluginId, revision, Math::max);
                completePluginSettingsUiAction(callback, result, caller);
            }
        });
        if (!posted) {
            settingsUiCompletedResets.merge(source.pluginId, revision, Math::max);
            completePluginSettingsUiAction(callback, PluginSettingsUiResult.FAILED, caller);
        }
        return revision;
    }

    public void loadPluginSettings() {
        loadPluginSettings(null);
    }

    public void loadPluginSettings(final String str) {
        if (TextUtils.isEmpty(str)) {
            for (String str2 : this.plugins.keySet()) {
                Plugin plugin = this.plugins.get(str2);
                if (plugin != null && plugin.isEnabled() && plugin.getError() == null) {
                    loadPluginSettings(str2);
                } else if (plugin != null) {
                    invalidatePluginSettings(str2);
                }
            }
            return;
        }
        loadPluginSettings(str, getPluginToggleGeneration(str));
    }

    public void loadPluginSettings(final String str, final int generation) {
        if (TextUtils.isEmpty(str)) return;
        Utilities.pluginsQueue.postRunnable(pluginSettingsLoadTask(str, generation));
    }

    private Runnable pluginSettingsLoadTask(final String str, final int generation) {
        return () -> {
            try {
                PluginsEngine pluginEngine = getPluginEngine(str);
                if (pluginEngine == null) {
                    return;
                }
                PluginRuntimeToken runtimeToken = getCurrentPluginRuntime(str);
                if (runtimeToken == null || runtimeToken.getGeneration() != generation) {
                    return;
                }
                List<SettingItem> listLoadPluginSettings = pluginEngine.loadPluginSettings(str);
                if (listLoadPluginSettings == null) {
                    invalidatePluginSettings(str, generation);
                    return;
                }
                List<SettingItem> replacedSettings = null;
                boolean published = false;
                RuntimeCleanupPhase cleanupPhase41 = beginRuntimeCleanupPhase();
                Throwable cleanupBodyFailure41 = null;
                try { synchronized (generationLock(str)) {
                    if (toggleGenerations.getOrDefault(str, 0) == generation
                            && isPluginActive(str)
                            && isPluginRuntimeCurrent(runtimeToken)) {
                        replacedSettings =
                                this.settings.put(
                                        str, listLoadPluginSettings);
                        this.settingsRuntimeTokens.put(str, runtimeToken);
                        published = true;
                    }
                } } catch (Throwable cleanupFailure41) {
                    cleanupBodyFailure41 = cleanupFailure41;
                    throw cleanupFailure41;
                } finally {
                    cleanupPhase41.close(cleanupBodyFailure41);
                }
                if (!published) {
                    clearSettingPythonReferences(
                            listLoadPluginSettings);
                    return;
                }
                if (replacedSettings != listLoadPluginSettings) {
                    clearSettingPythonReferences(replacedSettings);
                }
                FileLog.d("Registered settings for plugin " + str);
                AndroidUtilities.runOnUIThread(() ->
                        NotificationCenter.getGlobalInstance()
                                .postNotificationNameOnUIThread(
                                        NotificationCenter.pluginSettingsRegistered,
                                        str, runtimeToken));
            } catch (Throwable th) {
                FileLog.e(th);
                invalidatePluginSettings(str, generation);
            }
        };
    }

    public boolean hasPluginSettings(String str) {
        return !TextUtils.isEmpty(str) && this.settings.containsKey(str);
    }

    public void invalidatePluginSettings(final String str) {
        if (TextUtils.isEmpty(str)) {
            return;
        }
        PluginRuntimeToken caller = registrationCaller();
        final PluginRuntimeToken runtimeToken;
        final List<SettingItem> removedSettings;
        synchronized (generationLock(str)) {
            if (caller != null && !caller.equals(settingsRuntimeTokens.get(str))) return;
            runtimeToken = settingsRuntimeTokens.remove(str);
            removedSettings = settings.remove(str);
        }
        clearSettingPythonReferences(removedSettings);
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance()
                        .postNotificationNameOnUIThread(
                                NotificationCenter.pluginSettingsUnregistered,
                                str, runtimeToken));
    }

    private void invalidatePluginSettings(final String str, final int generation) {
        boolean removed;
        PluginRuntimeToken runtimeToken;
        List<SettingItem> removedSettings;
        RuntimeCleanupPhase cleanupPhase42 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure42 = null;
        try { synchronized (generationLock(str)) {
            if (toggleGenerations.getOrDefault(str, 0) != generation) return;
            runtimeToken = this.settingsRuntimeTokens.remove(str);
            removedSettings = this.settings.remove(str);
            removed = removedSettings != null;
        } } catch (Throwable cleanupFailure42) {
            cleanupBodyFailure42 = cleanupFailure42;
            throw cleanupFailure42;
        } finally {
            cleanupPhase42.close(cleanupBodyFailure42);
        }
        clearSettingPythonReferences(removedSettings);
        if (removed) {
            AndroidUtilities.runOnUIThread(() ->
                    NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(
                            NotificationCenter.pluginSettingsUnregistered,
                            str, runtimeToken));
        }
    }

    public boolean clearPluginSettingsPreferences(String str) {
        if (TextUtils.isEmpty(str)) {
            return false;
        }
        boolean cleared = true;
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine != null) {
            cleared = pluginEngine.clearPluginSettings(str);
        }
        if (this.preferences == null) {
            return cleared;
        }
        String str2 = PREF_PLUGIN_ENABLED_KEY_PREFIX + str;
        if (this.preferences.contains(str2)) {
            cleared &= this.preferences.edit().remove(str2).commit();
        }
        return cleared;
    }

    public Map<String, ?> getPluginSettingsPreferences(String str) {
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine != null) {
            return pluginEngine.getAllPluginSettings(str);
        }
        return null;
    }

    public boolean hasPluginSettingsPreferences(String str) {
        Map<String, ?> pluginSettingsPreferences = getPluginSettingsPreferences(str);
        return (pluginSettingsPreferences != null && !pluginSettingsPreferences.isEmpty());
    }

    public boolean getPluginSettingBoolean(String str, String str2, boolean z) {
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine != null) {
            Object pluginSetting = pluginEngine.getPluginSetting(str, str2, Boolean.valueOf(z));
            if (pluginSetting instanceof Boolean) {
                return ((Boolean) pluginSetting).booleanValue();
            }
        }
        return z;
    }

    public String getPluginSettingString(String str, String str2, String str3) {
        Object pluginSetting;
        PluginsEngine pluginEngine = getPluginEngine(str);
        return (pluginEngine == null || (pluginSetting = pluginEngine.getPluginSetting(str, str2, str3)) == null) ? str3 : pluginSetting.toString();
    }

    public int getPluginSettingInt(String str, String str2, int i) {
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine != null) {
            Object pluginSetting = pluginEngine.getPluginSetting(str, str2, Integer.valueOf(i));
            if (pluginSetting instanceof Number) {
                return ((Number) pluginSetting).intValue();
            }
        }
        return i;
    }

    public void setPluginSetting(String str, String str2, Object obj) {
        PluginsEngine pluginEngine = getPluginEngine(str);
        if (pluginEngine != null) {
            pluginEngine.setPluginSetting(str, str2, obj);
            loadPluginSettings(str);
        }
    }

    private void addHook(String str, HookRecord hookRecord, String str2) {
        if (TextUtils.isEmpty(str) || hookRecord == null) {
            return;
        }
        boolean rejected = false;
        RuntimeCleanupPhase cleanupPhase43 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure43 = null;
        try { synchronized (generationLock(str)) {
            if (!canPluginRegisterRuntimeLocked(str)) {
                rejected = true;
            } else if (this.hooks.computeIfAbsent(str, k -> new CopyOnWriteArraySet<>()).add(hookRecord)) {
                FileLog.d(str2);
                invalidateHooksCache();
            }
        } } catch (Throwable cleanupFailure43) {
            cleanupBodyFailure43 = cleanupFailure43;
            throw cleanupFailure43;
        } finally {
            cleanupPhase43.close(cleanupBodyFailure43);
        }
        if (rejected) {
            FileLog.w("Rejected late runtime hook registration for inactive plugin " + str);
            finishPluginDeactivation(new PluginCleanup(
                    str, Collections.singletonList(hookRecord), false, false, false));
        }
    }

    public void addEventHook(String str, String str2, boolean z, int i) {
        addHook(str, new EventHookRecord(str, str2, z, i), "Added event hook '" + str2 + "' for plugin " + str);
    }

    private void removeHook(String str, Predicate<HookRecord> predicate, String str2) {
        if (TextUtils.isEmpty(str)) return;
        final PluginRuntimeToken caller = registrationCaller();
        final List<HookRecord> toRemove;
        RuntimeCleanupPhase cleanupPhase44 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure44 = null;
        try { synchronized (generationLock(str)) {
            Set<HookRecord> set = this.hooks.get(str);
            if (set == null || set.isEmpty()) return;
            toRemove = set.stream().filter(record -> caller == null || caller.equals(record.getRuntimeToken()))
                    .filter(predicate).collect(Collectors.toList());
            if (toRemove.isEmpty()) return;
            set.removeAll(toRemove);
            if (set.isEmpty()) {
                this.hooks.remove(str, set);
            }
            invalidateHooksCache();
        } } catch (Throwable cleanupFailure44) {
            cleanupBodyFailure44 = cleanupFailure44;
            throw cleanupFailure44;
        } finally {
            cleanupPhase44.close(cleanupBodyFailure44);
        }

        FileLog.d(str2);
        finishPluginDeactivation(new PluginCleanup(str, toRemove, false, false, false));
    }

    public void removeEventHook(String str, final String str2) {
        removeHook(str, hookRecord -> (hookRecord instanceof EventHookRecord) && Objects.equals(((EventHookRecord) hookRecord).getHookName(), str2), "Removed event hook(s) matching name '" + str2 + "' for plugin " + str);
    }

    public void addPartialHook(String pluginId, PartialHooks.Handle handle) {
        if (handle == null || !handle.getRuntimeToken().getPluginId().equals(pluginId)
                || !handle.getRuntimeToken().equals(captureCurrentPluginRuntime())) {
            throw new IllegalArgumentException("Invalid partial hook owner");
        }
        addHook(pluginId, handle, "Added partial hook for " + pluginId);
    }

    public void removePartialHook(String pluginId, PartialHooks.Handle handle) {
        if (handle == null || !handle.getRuntimeToken().getPluginId().equals(pluginId)) return;
        removeHook(pluginId, record -> record == handle, "Removed partial hook for " + pluginId);
    }

    public void addXposedHook(String str, XC_MethodHook.Unhook unhook) {
        if (unhook == null) {
            FileLog.w("Ignored null Xposed hook registration for plugin " + str);
            return;
        }
        addHook(str, new XposedHookRecord(unhook), "Added Xposed hook for plugin " + str);
    }

    public void addXposedHooks(String str, ArrayList<XC_MethodHook.Unhook> arrayList) {
        if (TextUtils.isEmpty(str) || arrayList == null || arrayList.isEmpty()) return;
        List<HookRecord> records = new ArrayList<>(arrayList.size());
        for (XC_MethodHook.Unhook unhook : arrayList) {
            if (unhook != null) {
                records.add(new XposedHookRecord(unhook));
            }
        }
        if (records.isEmpty()) return;
        boolean rejected;
        RuntimeCleanupPhase cleanupPhase45 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure45 = null;
        try { synchronized (generationLock(str)) {
            rejected = !canPluginRegisterRuntimeLocked(str);
            if (!rejected) {
                Set<HookRecord> pluginHooks =
                        this.hooks.computeIfAbsent(str, k -> new CopyOnWriteArraySet<>());
                if (pluginHooks.addAll(records)) {
                    invalidateHooksCache();
                }
            }
        } } catch (Throwable cleanupFailure45) {
            cleanupBodyFailure45 = cleanupFailure45;
            throw cleanupFailure45;
        } finally {
            cleanupPhase45.close(cleanupBodyFailure45);
        }
        if (rejected) {
            FileLog.w("Rejected late Xposed hook batch for inactive plugin " + str);
            finishPluginDeactivation(new PluginCleanup(
                    str, records, false, false, false));
        } else {
            FileLog.d("Added " + records.size() + " Xposed hooks for plugin " + str);
        }
    }

    public void removeXposedHook(String str, final XC_MethodHook.Unhook unhook) {
        removeHook(str, hookRecord -> (hookRecord instanceof XposedHookRecord) && hookRecord.matches(unhook), "Removed Xposed hook for plugin " + str);
    }

    public void removeHooksByPluginId(String str) {
        removeHook(str, record -> true, "Removed runtime hooks for plugin " + str);
    }

    private boolean publishMenuItem(MenuItemRecord record) {
        synchronized (menuItemsById) {
            MenuItemRecord previous = menuItemsById.get(record.itemId);
            if (previous != null && !previous.pluginId.equals(record.pluginId)) {
                record.releaseCallback(record.runtimeToken);
                return false;
            }
            menuItemsById.put(record.itemId, record);
            for (Map.Entry<String, CopyOnWriteArrayList<MenuItemRecord>> entry : menuItemsByMenuType.entrySet()) {
                CopyOnWriteArrayList<MenuItemRecord> items = entry.getValue();
                for (MenuItemRecord stale : items) {
                    if (record.itemId.equals(stale.itemId) && items.remove(stale)) {
                        stale.releaseCallback(stale.runtimeToken);
                    }
                }
                if (items.isEmpty()) menuItemsByMenuType.remove(entry.getKey(), items);
            }
            CopyOnWriteArrayList<MenuItemRecord> existing = menuItemsByMenuType.get(record.menuType);
            ArrayList<MenuItemRecord> items = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
            items.add(record);
            items.sort((a, b) -> Integer.compare(b.priority, a.priority));
            menuItemsByMenuType.put(record.menuType, new CopyOnWriteArrayList<>(items));
            return true;
        }
    }

    private boolean detachMenuItem(MenuItemRecord record) {
        synchronized (menuItemsById) {
            if (menuItemsById.get(record.itemId) != record) return false;
            menuItemsById.remove(record.itemId);
            CopyOnWriteArrayList<MenuItemRecord> items = menuItemsByMenuType.get(record.menuType);
            if (items != null) {
                items.remove(record);
                if (items.isEmpty()) menuItemsByMenuType.remove(record.menuType, items);
            }
            record.releaseCallback(record.runtimeToken);
            return true;
        }
    }

    public String addMenuItem(String str, PyObject pyObject) {
        if (TextUtils.isEmpty(str) || pyObject == null) return null;
        if (!isPluginEngineAvailable()) return null;
        try {
            final MenuItemRecord menuItemRecord = new MenuItemRecord(str, pyObject);
            if (menuItemRecord.menuType == null) {
                return null;
            }
            RuntimeCleanupPhase cleanupPhase47 = beginRuntimeCleanupPhase();
            Throwable cleanupBodyFailure47 = null;
            try { synchronized (generationLock(str)) {
                if (!canPluginRegisterRuntimeLocked(str)) {
                    menuItemRecord.releaseCallback(
                            menuItemRecord.runtimeToken);
                    return null;
                }
                if (!publishMenuItem(menuItemRecord)) return null;
            } } catch (Throwable cleanupFailure47) {
                cleanupBodyFailure47 = cleanupFailure47;
                throw cleanupFailure47;
            } finally {
                cleanupPhase47.close(cleanupBodyFailure47);
            }
            FileLog.d("Added menu item: " + menuItemRecord.itemId + " for plugin " + str + " in type " + menuItemRecord.menuType);
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(NotificationCenter.pluginMenuItemsUpdated));
            return menuItemRecord.itemId;
        } catch (Exception e) {
            FileLog.d("nimarko: addMenuItem failed for plugin " + str + ": " + e);
        }
        return null;
    }

    public boolean removeMenuItem(String str, String str2) {
        if (TextUtils.isEmpty(str) || TextUtils.isEmpty(str2)) return false;
        final PluginRuntimeToken caller = registrationCaller();
        RuntimeCleanupPhase cleanupPhase48 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure48 = null;
        try { synchronized (generationLock(str)) {
            MenuItemRecord current = this.menuItemsById.get(str2);
            if (current == null || current.menuType == null || !str.equals(current.pluginId)
                    || caller != null && !caller.equals(current.runtimeToken)
                    || !detachMenuItem(current)) {
                return false;
            }
        } } catch (Throwable cleanupFailure48) {
            cleanupBodyFailure48 = cleanupFailure48;
            throw cleanupFailure48;
        } finally {
            cleanupPhase48.close(cleanupBodyFailure48);
        }
        FileLog.d("Removed menu item: " + str2 + " for plugin " + str);
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(NotificationCenter.pluginMenuItemsUpdated));
        return true;
    }

    public void removeMenuItemsByPluginId(String str) {
        if (TextUtils.isEmpty(str)) return;
        boolean removed = false;
        RuntimeCleanupPhase cleanupPhase49 = beginRuntimeCleanupPhase();
        Throwable cleanupBodyFailure49 = null;
        try { synchronized (generationLock(str)) {
            PluginRuntimeToken caller = registrationCaller();
            for (MenuItemRecord record : new ArrayList<>(this.menuItemsById.values())) {
                if (!str.equals(record.pluginId) || caller != null && !caller.equals(record.runtimeToken)
                        || !detachMenuItem(record)) {
                    continue;
                }
                removed = true;
            }
        } } catch (Throwable cleanupFailure49) {
            cleanupBodyFailure49 = cleanupFailure49;
            throw cleanupFailure49;
        } finally {
            cleanupPhase49.close(cleanupBodyFailure49);
        }
        FileLog.d("Removed all menu items for plugin: " + str);
        if (removed) {
            AndroidUtilities.runOnUIThread(() ->
                    NotificationCenter.getGlobalInstance().postNotificationNameOnUIThread(
                            NotificationCenter.pluginMenuItemsUpdated));
        }
    }

    public boolean isPluginActive(String pluginId) {
        if (TextUtils.isEmpty(pluginId)) {
            return false;
        }
        Plugin plugin = this.plugins.get(pluginId);
        return plugin != null && plugin.isEnabled() && !plugin.hasError();
    }

    public List<MenuItemRecord> getMenuItemsForLocation(String str, MenuContextBuilder menuContextBuilder) {
        if (menuContextBuilder == null) {
            return getMenuItemsForLocation(str, new HashMap<>());
        }
        return getMenuItemsForLocation(str, menuContextBuilder.build());
    }

    public List<MenuItemRecord> getMenuItemsForLocation(String str, Map<String, Object> map) {
        if (!isPluginEngineAvailable() || TextUtils.isEmpty(str)) {
            return Collections.emptyList();
        }
        CopyOnWriteArrayList<MenuItemRecord> copyOnWriteArrayList = this.menuItemsByMenuType.get(str);
        if (copyOnWriteArrayList == null || copyOnWriteArrayList.isEmpty()) {
            return Collections.emptyList();
        }
        ArrayList<MenuItemRecord> arrayList = new ArrayList<>();
        for (MenuItemRecord menuItemRecord : copyOnWriteArrayList) {
            boolean runtimeActive = menuItemRecord.runtimeToken != null
                    && getPluginRuntimeTaskDecision(menuItemRecord.runtimeToken)
                            == RUNTIME_TASK_RUN;
            if (runtimeActive && menuItemRecord.onClickCallback != null
                    && menuItemRecord.checkCondition(map)) {
                arrayList.add(menuItemRecord);
            }
        }
        return arrayList;
    }

    void notifyPluginsChanged() {
        AndroidUtilities.cancelRunOnUIThread(this.updateNotificationRunnable);
        AndroidUtilities.runOnUIThread(this.updateNotificationRunnable, 150L);
    }

    public void executeOnAppEvent(final String str) {
        final long generation;
        synchronized (appLifecycleLock) {
            if (PluginsConstants.APP_RESUME.equals(str)) {
                if (!appResumed) {
                    appResumed = true;
                    appLifecycleGeneration++;
                }
            } else if (PluginsConstants.APP_PAUSE.equals(str) || PluginsConstants.APP_STOP.equals(str)) {
                appResumed = false;
                appLifecycleGeneration++;
            }
            generation = appLifecycleGeneration;
        }
        dispatchAppEvent(str, generation);
    }

    public void reconcileAppLifecycle() {
        final long generation;
        synchronized (appLifecycleLock) {
            if (!appResumed) return;
            generation = appLifecycleGeneration;
        }
        dispatchAppEvent(PluginsConstants.APP_RESUME, generation);
    }

    private void dispatchAppEvent(final String str, final long generation) {
        if (!AppConfig.pluginsEngine || AppConfig.pluginsSafeMode || !isInitialized()) {
            return;
        }
        final long epoch = getControllerLifecycleEpoch();
        if (!isControllerLifecycleCurrent(epoch)) return;
        final Runnable dispatch = () -> {
            if (!AppConfig.pluginsEngine || AppConfig.pluginsSafeMode
                    || !isInitialized() || !isControllerLifecycleCurrent(epoch)
                    || !isPluginEngineAvailable()) {
                return;
            }
            final boolean startRequired;
            synchronized (appLifecycleLock) {
                startRequired = deliveredStartEpoch != epoch;
                if (startRequired) deliveredStartEpoch = epoch;
            }
            if (startRequired) deliverAppEvent(PluginsConstants.APP_START);
            if (PluginsConstants.APP_START.equals(str)) return;
            if (!AppConfig.pluginsEngine || AppConfig.pluginsSafeMode
                    || !isInitialized() || !isControllerLifecycleCurrent(epoch)
                    || !isPluginEngineAvailable()) return;
            if (PluginsConstants.APP_RESUME.equals(str)) {
                synchronized (appLifecycleLock) {
                    if (!appResumed || generation != appLifecycleGeneration
                            || deliveredResumeGeneration == generation && deliveredResumeEpoch == epoch) return;
                    deliveredResumeGeneration = generation;
                    deliveredResumeEpoch = epoch;
                }
            }
            deliverAppEvent(str);
        };
        final DispatchQueue queue = getOrCreatePluginsQueue();
        if (!queue.postRunnable(dispatch)) {
            FileLog.e("Failed to enqueue plugin app event " + str);
        }
    }

    private void deliverAppEvent(String str) {
        FileLog.d("Execute scripts on app event " + str);
        engines.values().forEach(engine -> {
            try { engine.executeOnAppEvent(str); } catch (Throwable t) { FileLog.e(t); }
        });
    }

    private void invalidateInterestedPluginsCache() {
        synchronized (hooksCacheLock) {
            interestedPluginsRevision.incrementAndGet();
            interestedPluginsCache.clear();
        }
    }

    private void invalidateHooksCache() {
        synchronized (hooksCacheLock) {
            hooksCacheDirty = true;
            interestedPluginsRevision.incrementAndGet();
            interestedPluginsCache.clear();
        }
    }

    private boolean isInterestedPluginKnown(InterestedPlugin owner) {
        if (owner == null || TextUtils.isEmpty(owner.pluginId)) return false;
        if (owner.runtimeToken != null) {
            return isPluginRuntimeCallbackAllowed(owner.runtimeToken);
        }
        Plugin plugin = plugins.get(owner.pluginId);
        return plugin != null && plugin.isEnabled() && !plugin.hasError();
    }

    private boolean isInterestedPluginActive(InterestedPlugin owner) {
        if (owner == null || TextUtils.isEmpty(owner.pluginId)) return false;
        if (owner.runtimeToken != null) {
            return getPluginRuntimeTaskDecision(owner.runtimeToken)
                    == RUNTIME_TASK_RUN;
        }
        Plugin plugin = plugins.get(owner.pluginId);
        return plugin != null && plugin.isEnabled() && !plugin.hasError();
    }

    private static void collectInterest(Map<InterestedPlugin, Integer> interests,
                                        EventHookRecord record, String eventName) {
        InterestedPlugin owner = new InterestedPlugin(
                record.getPluginId(), record.getRuntimeToken(), eventName);
        Integer previous = interests.get(owner);
        if (previous == null || record.getPriority() > previous) {
            if (previous != null) interests.remove(owner);
            interests.put(owner, record.getPriority());
        }
    }

    private void collectExact(Map<InterestedPlugin, Integer> interests, String eventName) {
        List<EventHookRecord> records = exactMatchEventHooksCache.get(eventName);
        if (records != null) {
            for (EventHookRecord record : records) {
                collectInterest(interests, record, eventName);
            }
        }
    }

    private List<InterestedPlugin> getInterestedPlugins(String str) {
        if (TextUtils.isEmpty(str)) {
            return Collections.emptyList();
        }
        for (;;) {
            List<InterestedPlugin> cached =
                    this.interestedPluginsCache.get(str);
            if (cached != null) return cached;

            long revision = interestedPluginsRevision.get();
            rebuildHooksCacheIfNeeded();
            HashMap<InterestedPlugin, Integer> map = new HashMap<>();
            String legacy = TlEventNames.legacy(str);
            collectExact(map, str);
            if (legacy != null) collectExact(map, legacy);
            for (EventHookRecord record : this.substringMatchEventHooksCache) {
                if (legacy != null && record.matches(legacy)) {
                    collectInterest(map, record, legacy);
                } else if (record.matches(str)) {
                    collectInterest(map, record, str);
                }
            }
            final List<InterestedPlugin> computed;
            if (map.isEmpty()) {
                computed = Collections.emptyList();
            } else {
                computed = map.entrySet().stream()
                        .sorted(
                                Map.Entry
                                        .<InterestedPlugin, Integer>
                                                comparingByValue()
                                        .reversed()
                                        .thenComparing(
                                                entry ->
                                                        entry.getKey()
                                                                .pluginId))
                        .map(Map.Entry::getKey)
                        .filter(this::isInterestedPluginKnown)
                        .collect(Collectors.toList());
            }
            synchronized (hooksCacheLock) {
                if (interestedPluginsRevision.get() != revision) {
                    continue;
                }
                List<InterestedPlugin> raced =
                        interestedPluginsCache.putIfAbsent(str, computed);
                return raced != null ? raced : computed;
            }
        }
    }

    List<String> getInterestedPluginIds(String str) {
        return getInterestedPlugins(str).stream()
                .map(owner -> owner.pluginId)
                .collect(Collectors.toList());
    }

    private void rebuildHooksCacheIfNeeded() {
        if (this.hooksCacheDirty) {
            synchronized (this.hooksCacheLock) {
                if (this.hooksCacheDirty) {
                    Map<String, List<EventHookRecord>> map = new HashMap<>();
                    List<EventHookRecord> arrayList = new ArrayList<>();

                    for (Set<HookRecord> set : this.hooks.values()) {
                        for (HookRecord hookRecord : set) {
                            if (hookRecord instanceof EventHookRecord) {
                                EventHookRecord eventHookRecord = (EventHookRecord) hookRecord;
                                if (eventHookRecord.isMatchSubstring()) {
                                    arrayList.add(eventHookRecord);
                                } else {
                                    map.computeIfAbsent(eventHookRecord.getHookName(), k -> new ArrayList<>()).add(eventHookRecord);
                                }
                            }
                        }
                    }
                    this.exactMatchEventHooksCache = map;
                    this.substringMatchEventHooksCache = arrayList;
                    this.hooksCacheDirty = false;
                }
            }
        }
    }

    private boolean pluginImplementsHook(String pluginId, String pythonHookName) {
        Plugin p = this.plugins.get(pluginId);
        if (p == null) return false;
        Set<String> impl = p.implementedHooks;
        if (impl == null) return true;
        return impl.contains(pythonHookName);
    }

    @Override
    public TLObject executePreRequestHook(String str, int i, TLObject tLObject) {
        if (isPluginEngineAvailable()) {
            List<InterestedPlugin> interestedPlugins =
                    getInterestedPlugins(str);
            if (!interestedPlugins.isEmpty()) {
                for (InterestedPlugin owner : interestedPlugins) {
                    if (!isInterestedPluginActive(owner)) continue;
                    String str2 = owner.pluginId;
                    if (!pluginImplementsHook(str2, "pre_request_hook")) continue;
                    PluginsEngine pluginEngine = getPluginEngine(str2);
                    if (pluginEngine != null) {
                        HookResult<TLObject> hookResultExecutePreRequestHook =
                                pluginEngine.executePreRequestHook(
                                        owner.eventName, i, tLObject, str2,
                                        owner.runtimeToken);
                        TLObject tLObject2 = hookResultExecutePreRequestHook.result;
                        if (hookResultExecutePreRequestHook.cancel) {
                            return null;
                        }
                        if (hookResultExecutePreRequestHook.isFinal) {
                            return tLObject2;
                        }
                        tLObject = tLObject2;
                    }
                }
                return tLObject;
            }
        }
        return tLObject;
    }

    @Override
    public PluginsHooks.PostRequestResult executePostRequestHook(String str, int i, TLObject tLObject, TLRPC.TL_error tL_error) {
        if (!isPluginEngineAvailable()) {
            return new PluginsHooks.PostRequestResult(tLObject, tL_error);
        }
        List<InterestedPlugin> interestedPlugins =
                getInterestedPlugins(str);
        if (interestedPlugins.isEmpty()) {
            return new PluginsHooks.PostRequestResult(tLObject, tL_error);
        }
        TLObject tLObject2 = tLObject;
        TLRPC.TL_error tL_error2 = tL_error;
        for (InterestedPlugin owner : interestedPlugins) {
            if (!isInterestedPluginActive(owner)) continue;
            String str2 = owner.pluginId;
            if (!pluginImplementsHook(str2, "post_request_hook")) continue;
            PluginsEngine pluginEngine = getPluginEngine(str2);
            if (pluginEngine != null) {
                HookResult<PluginsHooks.PostRequestResult>
                        hookResultExecutePostRequestHook =
                                pluginEngine.executePostRequestHook(
                                        owner.eventName, i, tLObject2, tL_error2, str2,
                                        owner.runtimeToken);
                if (hookResultExecutePostRequestHook.cancel) {
                    return null;
                }
                PluginsHooks.PostRequestResult postRequestResult = hookResultExecutePostRequestHook.result;
                TLObject tLObject3 = postRequestResult.response;
                TLRPC.TL_error tL_error3 = postRequestResult.error;
                if (hookResultExecutePostRequestHook.isFinal) {
                    return new PluginsHooks.PostRequestResult(tLObject3, tL_error3);
                }
                tL_error2 = tL_error3;
                tLObject2 = tLObject3;
            }
        }
        return new PluginsHooks.PostRequestResult(tLObject2, tL_error2);
    }

    @Override
    public TLGen_Update executeUpdateHook(String str, int i, TLGen_Update update) {
        if (isPluginEngineAvailable()) {
            List<InterestedPlugin> interestedPlugins =
                    getInterestedPlugins(str);
            if (!interestedPlugins.isEmpty()) {
                for (InterestedPlugin owner : interestedPlugins) {
                    if (!isInterestedPluginActive(owner)) continue;
                    String str2 = owner.pluginId;
                    if (!pluginImplementsHook(str2, "on_update_hook")) continue;
                    PluginsEngine pluginEngine = getPluginEngine(str2);
                    if (pluginEngine != null) {
                        HookResult<TLGen_Update> hookResultExecuteUpdateHook =
                                pluginEngine.executeUpdateHook(
                                        owner.eventName, i, update, str2,
                                        owner.runtimeToken);
                        TLGen_Update update2 = hookResultExecuteUpdateHook.result;
                        if (hookResultExecuteUpdateHook.cancel) {
                            return null;
                        }
                        if (hookResultExecuteUpdateHook.isFinal) {
                            return update2;
                        }
                        update = update2;
                    }
                }
                return update;
            }
        }
        return update;
    }

    @Override
    public TLGen_Updates executeUpdatesHook(String str, int i, TLGen_Updates updates) {
        if (isPluginEngineAvailable()) {
            List<InterestedPlugin> interestedPlugins =
                    getInterestedPlugins(str);
            if (!interestedPlugins.isEmpty()) {
                for (InterestedPlugin owner : interestedPlugins) {
                    if (!isInterestedPluginActive(owner)) continue;
                    String str2 = owner.pluginId;
                    if (!pluginImplementsHook(str2, "on_updates_hook")) continue;
                    PluginsEngine pluginEngine = getPluginEngine(str2);
                    if (pluginEngine != null) {
                        HookResult<TLGen_Updates> hookResultExecuteUpdatesHook =
                                pluginEngine.executeUpdatesHook(
                                        owner.eventName, i, updates, str2,
                                        owner.runtimeToken);
                        TLGen_Updates updates2 = hookResultExecuteUpdatesHook.result;
                        if (hookResultExecuteUpdatesHook.cancel) {
                            return null;
                        }
                        if (hookResultExecuteUpdatesHook.isFinal) {
                            return updates2;
                        }
                        updates = updates2;
                    }
                }
                return updates;
            }
        }
        return updates;
    }

    @Override
    public SendMessagesHelper.SendMessageParams executeSendMessageHook(int i, SendMessagesHelper.SendMessageParams sendMessageParams) {
        if (isPluginEngineAvailable()) {
            List<InterestedPlugin> interestedPlugins =
                    getInterestedPlugins(
                            PluginsConstants.SEND_MESSAGE_HOOK);
            if (!interestedPlugins.isEmpty()) {
                for (InterestedPlugin owner : interestedPlugins) {
                    if (!isInterestedPluginActive(owner)) continue;
                    String str = owner.pluginId;
                    if (!pluginImplementsHook(str, "on_send_message_hook")) continue;
                    PluginsEngine pluginEngine = getPluginEngine(str);
                    if (pluginEngine != null) {
                        HookResult<SendMessagesHelper.SendMessageParams>
                                hookResultExecuteSendMessageHook =
                                        pluginEngine.executeSendMessageHook(
                                                i, sendMessageParams, str,
                                                owner.runtimeToken);
                        SendMessagesHelper.SendMessageParams sendMessageParams2 = hookResultExecuteSendMessageHook.result;
                        if (hookResultExecuteSendMessageHook.cancel) {
                            return null;
                        }
                        if (hookResultExecuteSendMessageHook.isFinal) {
                            return sendMessageParams2;
                        }
                        sendMessageParams = sendMessageParams2;
                    }
                }
                return sendMessageParams;
            }
        }
        return sendMessageParams;
    }

    private static class SingletonHolder {
        private static final PluginsController INSTANCE = new PluginsController();
        static {
            diagnosticInstance = INSTANCE;
            app.nimarkogram.messenger.badges.BadgePluginOwners.install(
                    new app.nimarkogram.messenger.badges.BadgePluginOwners.Resolver() {
                        @Override public app.nimarkogram.messenger.badges.BadgePluginOwners.Owner capture() {
                            PluginRuntimeToken token = INSTANCE.captureBadgePluginRuntime();
                            if (token == null) return null;
                            RuntimeSlot slot = INSTANCE.currentRuntimeByPlugin.get(token.pluginId);
                            if (slot == null || slot.state == RuntimeState.REVOKED || !slot.token.equals(token)
                                    || INSTANCE.toggleGenerations.getOrDefault(token.pluginId, 0) != token.generation) return null;
                            return new app.nimarkogram.messenger.badges.BadgePluginOwners.Owner(token.pluginId, token);
                        }

                        @Override public boolean isActive(app.nimarkogram.messenger.badges.BadgePluginOwners.Owner owner) {
                            if (!AppConfig.pluginsEngine || AppConfig.pluginsSafeMode) return false;
                            Plugin plugin = INSTANCE.plugins.get(owner.pluginId);
                            RuntimeSlot slot = INSTANCE.currentRuntimeByPlugin.get(owner.pluginId);
                            return plugin != null && plugin.isEnabled() && slot != null && slot.state == RuntimeState.ACTIVE
                                    && INSTANCE.toggleGenerations.getOrDefault(owner.pluginId, 0) == slot.token.generation
                                    && (owner.runtime == null || slot.token.equals(owner.runtime));
                        }
                    });
        }
    }

    public static class HookResult<T> {
        public boolean cancel;
        public boolean isFinal;
        public T result;

        public HookResult(T t, boolean z, boolean z2) {
            this.result = t;
            this.cancel = z;
            this.isFinal = z2;
        }
    }

    public static class PluginValidationResult {
        public String error;
        public Plugin plugin;

        public PluginValidationResult(Plugin plugin, String str) {
            this.plugin = plugin;
            this.error = str;
        }
    }
}
