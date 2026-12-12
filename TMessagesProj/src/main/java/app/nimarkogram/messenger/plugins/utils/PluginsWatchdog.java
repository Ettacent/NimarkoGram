/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.utils;

import org.telegram.messenger.ApplicationLoader;
import android.app.Activity;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import app.nimarkogram.messenger.notifications.InAppNotifications;

import app.nimarkogram.messenger.plugins.Plugin;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.ui.PluginUiRegistry;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.LaunchActivity;

public final class PluginsWatchdog {

    public static final PluginsWatchdog INSTANCE_HOLDER = null; 

    private static volatile PluginsWatchdog activeWatchdog;
    private final PluginsController controller;
    private final Map<Thread, ExecutionInfo> executingPlugins =
            Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Thread, CrashSnapshot> callbackFailures =
            Collections.synchronizedMap(new WeakHashMap<>());
    private record FrozenCall(Thread thread, ExecutionInfo info, Plugin plugin) {}
    private volatile FrozenCall reported;
    private FrozenCall shown;
    private final AtomicReference<PendingRestart> actionPending = new AtomicReference<>();
    private final Consumer<Activity> restart;
    private volatile ScheduledExecutorService scheduler;
     
    private volatile boolean wasBackgrounded;
     
    private volatile long foregroundResumedAtMs;
    private volatile WeakReference<AlertDialog> visibleAlert = new WeakReference<>(null);

    public PluginsWatchdog(PluginsController controller) {
        this(controller, PluginsWatchdog::doRestart);
    }

    PluginsWatchdog(PluginsController controller, Consumer<Activity> restart) {
        this.restart = restart;
        this.controller = controller;
        activeWatchdog = this;
    }

    public static String findCrashingPlugin(Thread thread, Throwable error) {
        PluginsWatchdog active = activeWatchdog;
        return active != null ? active.getCrashingPluginId(thread, error) : null;
    }
    public static String currentExecutingPluginId() {
        PluginsWatchdog active = activeWatchdog;
        if (active == null) return null;
        PluginsController.PluginRuntimeToken runtime = active.controller != null
                ? active.controller.captureCurrentPluginRuntime() : null;
        return runtime != null ? runtime.getPluginId()
                : active.getExecutingPluginId(Thread.currentThread());
    }

    public static Plugin getKnownPlugin(String id) {
        PluginsWatchdog active = activeWatchdog;
        return active != null && active.controller != null && id != null
                ? active.controller.plugins.get(id) : null;
    }

    private void tick(ScheduledExecutorService source) {
        try {
            
            long now = SystemClock.elapsedRealtime();
            long worst = 0L;
            ExecutionInfo frozenInfo = null;
            Thread frozenThread = null;
            Map<Thread, ExecutionInfo> executions;
            synchronized (executingPlugins) {
                if (source != scheduler) return;
                wasBackgrounded |= ApplicationLoader.mainInterfacePaused;
                if (wasBackgrounded && !ApplicationLoader.mainInterfacePaused) {
                    wasBackgrounded = false;
                    foregroundResumedAtMs = now;
                }
                executions = wasBackgrounded ? Collections.emptyMap() : new HashMap<>(executingPlugins);
            }
            for (Map.Entry<Thread, ExecutionInfo> entry : executions.entrySet()) {
                Thread thread = entry.getKey();
                ExecutionInfo info = entry.getValue();
                if (!thread.isAlive() || info.runtimeToken == null && (info.legacyOwner == null
                        || info.legacyOwner != controller.plugins.get(info.pluginId))
                        || !Objects.equals(info.runtimeToken, controller.getCurrentPluginRuntime(info.pluginId))
                        || info.runtimeToken != null && !controller.isPluginRuntimeExecuting(info.runtimeToken)) continue;
                long elapsed = now - Math.max(info.getStartTime(), foregroundResumedAtMs);
                if (elapsed > 5000L && elapsed > worst) {
                    frozenInfo = info;
                    frozenThread = thread;
                    worst = elapsed;
                }
            }
            Plugin plugin = frozenInfo == null ? null : frozenInfo.runtimeToken == null
                    ? frozenInfo.legacyOwner : controller.plugins.get(frozenInfo.pluginId);
            synchronized (executingPlugins) {
                if (source != scheduler) return;
                if (frozenInfo != null && executingPlugins.get(frozenThread) != frozenInfo) return;
                if (plugin == null) {
                    if (reported == null) return;
                    reported = null;
                } else {
                    if (reported != null && reported.info == frozenInfo && reported.plugin == plugin) return;
                    reported = new FrozenCall(frozenThread, frozenInfo, plugin);
                }
            }
            if (plugin != null) {
                String frozen = frozenInfo.getPluginId();
                FileLog.w("nimarko: PluginsWatchdog detected stuck plugin id=" + frozen + " elapsedMs=" + worst);
            }
            AndroidUtilities.runOnUIThread(this::refreshAlert);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static final class ExecutionInfo {
        private final String pluginId;
        private final PluginsController.PluginRuntimeToken runtimeToken;
        private final long startTime;
        private final Plugin legacyOwner;
         
        final ExecutionInfo prev;

        public ExecutionInfo(String pluginId, long startTime) {
            this(pluginId, null, startTime, null);
        }

        public ExecutionInfo(
                String pluginId,
                PluginsController.PluginRuntimeToken runtimeToken,
                long startTime, ExecutionInfo prev) {
            this(pluginId, runtimeToken, startTime, prev, null);
        }

        private ExecutionInfo(String pluginId, PluginsController.PluginRuntimeToken runtimeToken,
                              long startTime, ExecutionInfo prev, Plugin legacyOwner) {
            this.legacyOwner = legacyOwner;
            this.pluginId = pluginId;
            this.runtimeToken = runtimeToken;
            this.startTime = startTime;
            this.prev = prev;
        }

        public String getPluginId() { return pluginId; }
        public long getStartTime() { return startTime; }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ExecutionInfo)) return false;
            ExecutionInfo other = (ExecutionInfo) o;
            return Objects.equals(pluginId, other.pluginId)
                    && Objects.equals(runtimeToken, other.runtimeToken)
                    && startTime == other.startTime;
        }
        @Override public int hashCode() {
            return Objects.hash(pluginId, runtimeToken, startTime);
        }
        @Override public String toString() {
            return "ExecutionInfo(pluginId=" + pluginId + ", startTime=" + startTime + ')';
        }
    }

    private static final class CrashSnapshot {
        private static final int MAX_CAUSES = 16;
        final String pluginId;
        final List<WeakReference<Throwable>> throwables = new ArrayList<>();
        CrashSnapshot(String pluginId, Throwable throwable) {
            this.pluginId = pluginId;
            for (int depth = 0; throwable != null && depth < MAX_CAUSES;
                    depth++, throwable = throwable.getCause()) {
                throwables.add(new WeakReference<>(throwable));
            }
        }

        boolean matches(Throwable throwable) {
            for (int depth = 0; throwable != null && depth < MAX_CAUSES;
                    depth++, throwable = throwable.getCause()) {
                for (WeakReference<Throwable> reference : throwables) {
                    if (reference.get() == throwable) return true;
                }
            }
            return false;
        }
    }

    public synchronized void start() {
        ScheduledExecutorService s = scheduler;
        if (s == null || s.isShutdown()) {
            ScheduledExecutorService ns = Executors.newSingleThreadScheduledExecutor();
            scheduler = ns;
            ns.scheduleWithFixedDelay(() -> tick(ns), 1L, 1L, TimeUnit.SECONDS);
        }
    }

    public synchronized void stop() {
        ScheduledExecutorService s = scheduler;
        synchronized (executingPlugins) {
            scheduler = null;
            actionPending.set(null);
            reported = null;
            wasBackgrounded = false;
            foregroundResumedAtMs = 0L;
            executingPlugins.clear();
            callbackFailures.clear();
        }
        if (s != null) s.shutdownNow();
        AndroidUtilities.runOnUIThread(this::refreshAlert);
    }

    public void onPluginExecutionStarted(String pluginId) {
        if (pluginId == null) return;
        Thread t = Thread.currentThread();
        
        PluginsController.PluginRuntimeToken runtime = controller.captureCurrentPluginRuntime();
        Plugin legacyOwner = runtime == null ? controller.plugins.get(pluginId) : null;
        long started = SystemClock.elapsedRealtime();
        synchronized (executingPlugins) {
            ExecutionInfo previous = executingPlugins.get(t);
            if (previous == null) callbackFailures.remove(t);
            executingPlugins.put(t, new ExecutionInfo(pluginId, runtime, started, previous, legacyOwner));
        }
    }

    public void onPluginExecutionFailed(String pluginId, Throwable throwable) {
        onPluginExecutionFailed(pluginId, throwable, "callback");
    }

    public void onPluginExecutionFailed(String pluginId, Throwable throwable, String phase) {
        if (pluginId == null || throwable == null) return;
        Thread thread = Thread.currentThread();
        CrashSnapshot previous = callbackFailures.get(thread);

        if (previous != null && previous.matches(throwable)) return;
        callbackFailures.put(thread, new CrashSnapshot(pluginId, throwable));
        try {

            PluginCrashReports.recordFailure(pluginId, phase, throwable);
        } catch (Throwable ignored) {
        }
    }

    public void onPluginExecutionFinished(String pluginId) {
        Thread t = Thread.currentThread();
        synchronized (executingPlugins) {
            ExecutionInfo info = executingPlugins.get(t);
            if (info == null || !Objects.equals(info.getPluginId(), pluginId)) return;
            if (info.prev != null) executingPlugins.put(t, info.prev);
            else executingPlugins.remove(t);
            if (reported == null || reported.info != info) return;
            reported = null;
        }
        AndroidUtilities.runOnUIThread(this::refreshAlert);
    }

    public String getExecutingPluginId(Thread thread) {
        if (thread == null) return null;
        ExecutionInfo info = executingPlugins.get(thread);
        return info != null ? info.getPluginId() : null;
    }

    public String getCrashingPluginId(Thread thread, Throwable uncaught) {
        if (thread == null || uncaught == null) return null;
        CrashSnapshot snapshot = callbackFailures.get(thread);
        if (snapshot != null && snapshot.matches(uncaught)) return snapshot.pluginId;
        String dexOwner = PluginDexTracking.findOwner(uncaught);
        if (dexOwner != null) return dexOwner;
        ExecutionInfo active = executingPlugins.get(thread);
        return active != null ? active.getPluginId() : null;
    }

    private boolean isCurrent(FrozenCall call) {
        if (call == null || reported != call || !call.thread.isAlive() || ApplicationLoader.mainInterfacePaused
                || controller.plugins.get(call.info.pluginId) != call.plugin
                || !Objects.equals(controller.getCurrentPluginRuntime(call.info.pluginId), call.info.runtimeToken)) return false;
        synchronized (executingPlugins) {
            return reported == call && executingPlugins.get(call.thread) == call.info;
        }
    }

    private void refreshAlert() {
        FrozenCall next = reported;
        if (next != null && !isCurrent(next)) {
            synchronized (executingPlugins) {
                if (reported == next) reported = null;
            }
            next = null;
        }
        if (shown == next) return;
        dismissStaleAlert();
        if (shown != null) shown.plugin.setNotResponding(false);
        shown = next;
        if (next != null) next.plugin.setNotResponding(true);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.pluginIsNotResponding);
        if (next != null) showNotRespondingAlertInternal(next);
    }

    private void dismissStaleAlert() {
        AlertDialog dialog = visibleAlert.get();
        visibleAlert = new WeakReference<>(null);
        if (dialog != null) {
            
            PluginUiRegistry.dismissDialog(dialog);
        }
    }

    public void forceDisablePlugin(String pluginId, Activity activity) {
        forceAction(pluginId, activity, false);
    }

    public void forceDeletePlugin(String pluginId, Activity activity) {
        forceAction(pluginId, activity, true);
    }

    private void forceAction(String pluginId, Activity activity, boolean delete) {
        if (pluginId == null || pluginId.isEmpty()) return;
        Plugin plugin = controller.plugins.get(pluginId);
        PendingRestart pending = new PendingRestart(activity, pluginId, plugin);
        if (actionPending.compareAndSet(null, pending)) {
            commitAction(pending, plugin, controller.getCurrentPluginRuntime(pluginId), delete);
        }
    }

    private final class PendingRestart implements Runnable {
        final WeakReference<Activity> host;
        final WeakReference<Plugin> owner;
        final InAppNotifications.ForegroundSession foreground;
        final String pluginId;
        final int committedGeneration;
        final long lifecycle;

        PendingRestart(Activity activity, String pluginId, Plugin plugin) {
            host = new WeakReference<>(activity);
            owner = new WeakReference<>(plugin);
            foreground = InAppNotifications.foregroundSession();
            this.pluginId = pluginId;
            committedGeneration = controller.getPluginToggleGeneration(pluginId) + 1;
            lifecycle = controller.getControllerLifecycleEpoch();
        }

        @Override public void run() {
            if (!actionPending.compareAndSet(this, null)) return;
            Activity activity = host.get();
            Plugin plugin = owner.get();
            if (activity == null || activity != LaunchActivity.instance || !LaunchActivity.isActive
                    || activity.isFinishing() || activity.isDestroyed() || activity.isChangingConfigurations()
                    || foreground == null || foreground != InAppNotifications.foregroundSession()
                    || ApplicationLoader.mainInterfacePaused || !ApplicationLoader.isScreenOn
                    || activeWatchdog != PluginsWatchdog.this
                    || controller.getControllerLifecycleEpoch() != lifecycle
                    || controller.getPluginToggleGeneration(pluginId) != committedGeneration
                    || plugin == null || controller.plugins.get(pluginId) != plugin || plugin.isEnabled()
                    || controller.getCurrentPluginRuntime(pluginId) != null) return;
            restart.accept(activity);
        }
    }

    private void commitAction(PendingRestart pending, Plugin plugin,
                              PluginsController.PluginRuntimeToken runtime, boolean delete) {
        boolean scheduled = false;
        try {
            if (actionPending.get() != pending) return;
            boolean committed = delete
                    ? controller.forceDeletePluginDurably(pending.pluginId, plugin, runtime)
                    : controller.forceDisablePluginDurably(pending.pluginId, plugin, runtime);
            if (committed && actionPending.get() == pending) {
                AndroidUtilities.runOnUIThread(pending, 200L);
                scheduled = true;
            }
        } finally {
            if (!scheduled) actionPending.compareAndSet(pending, null);
        }
    }

    private static void doRestart(Activity activity) {
        try {
            PackageManager pm = activity.getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage(activity.getPackageName());
            if (launch == null) return;
            activity.finishAffinity();
            activity.startActivity(launch);
        } catch (RuntimeException failure) {
            FileLog.e(failure);
            return;
        }
        System.exit(0);
    }

    public static void showNotRespondingAlert(final Plugin plugin) {
        PluginsController controller = PluginsController.getInstance();
        PluginsWatchdog watchdog = controller.getWatchdog();
        FrozenCall call = watchdog.reported;
        if (call != null && call.plugin == plugin) watchdog.showNotRespondingAlertInternal(call);
    }

    private void requestAction(FrozenCall call, Activity activity, boolean delete) {
        if (!isCurrent(call)) return;
        PendingRestart pending = new PendingRestart(activity, call.info.pluginId, call.plugin);
        if (!actionPending.compareAndSet(null, pending)) return;
        try {
            new Thread(() -> {
                try {
                    commitAction(pending, call.plugin, call.info.runtimeToken, delete);
                } catch (RuntimeException failure) {
                    FileLog.e(failure);
                }
            }, "pluginWatchdogAction").start();
        } catch (RuntimeException failure) {
            actionPending.compareAndSet(pending, null);
            FileLog.e(failure);
        }
    }

    private void showNotRespondingAlertInternal(FrozenCall call) {
        if (!isCurrent(call)) return;
        final Plugin plugin = call.plugin;
        BaseFragment last = LaunchActivity.getLastFragment();
        if (last == null) return;
        final Activity parent = last.getParentActivity();
        if (parent == null || parent.isFinishing() || parent.isDestroyed()) return;
        dismissStaleAlert();
        AlertDialog dlg = new AlertDialog.Builder(parent, last.getResourceProvider())
                .setTitle(LocaleController.formatString(R.string.PluginIsNotRespondingAlert, plugin.getName()))
                .setItems(
                        new CharSequence[] {
                                LocaleController.getString(R.string.WaitMore),
                                LocaleController.getString(R.string.Disable),
                                LocaleController.getString(R.string.Delete)
                        },
                        new int[] { R.drawable.msg_recent, R.drawable.msg_block, R.drawable.msg_delete },
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 1 || which == 2) requestAction(call, parent, which == 2);
                            }
                        }
                ).create();
        visibleAlert = new WeakReference<>(dlg);
        dlg.setOnDismissListener(dialog -> {
            if (visibleAlert.get() == dlg) {
                visibleAlert = new WeakReference<>(null);
            }
        });
        if (parent.isFinishing() || parent.isDestroyed() || !isCurrent(call)) {
            dismissStaleAlert();
            return;
        }
        try {
            dlg.show();
        } catch (Throwable showFailure) {
            FileLog.e("nimarko: unable to show plugin watchdog dialog", showFailure);
            dismissStaleAlert();
            return;
        }
        try {
            dlg.setItemColor(dlg.getItemsCount() - 1, Theme.getColor(Theme.key_text_RedBold), Theme.getColor(Theme.key_text_RedRegular));
        } catch (Throwable ignored) {}
    }
}
