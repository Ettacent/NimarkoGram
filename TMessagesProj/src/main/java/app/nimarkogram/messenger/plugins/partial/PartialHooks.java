/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.plugins.partial;

import android.content.Context;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.bridge.PythonBoundarySanitizer;
import app.nimarkogram.messenger.plugins.hooks.HookRecord;
import com.chaquo.python.PyObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import static app.nimarkogram.messenger.plugins.partial.PartialBody.*;

public final class PartialHooks {
    private static final ConcurrentHashMap<Method, Slot> ACTIVE = new ConcurrentHashMap<>();
    private static final Object[] locks = new Object[32];
    static {
        for (int i = 0; i < locks.length; i++) locks[i] = new Object();
    }

    private PartialHooks() {}

    private static Object lock(Method method) {
        return locks[method.hashCode() & (locks.length - 1)];
    }

    private static final class Slot extends MethodHook {
        final List<Entry> entries = new ArrayList<>();
        volatile PartialBody body;
        MethodHook.Unhook marker;
    }

    public static PartialBody body(Pine.HookRecord record) {
        Slot slot = ACTIVE.isEmpty() ? null : ACTIVE.get(record.target);
        return slot == null ? null : slot.body;
    }

    public static final class Handle implements HookRecord {
        private final Method source;
        private final Entry entry;
        private final PluginsController.PluginRuntimeToken owner;

        private Handle(Method source, Entry entry, PluginsController.PluginRuntimeToken owner) {
            this.source = source;
            this.entry = entry;
            this.owner = owner;
        }

        public boolean active() { return entry.callback != null; }
        @Override public boolean matches(Object value) { return this == value; }
        @Override public PluginsController.PluginRuntimeToken getRuntimeToken() { return owner; }

        public void unhook() {
            PluginsController.getInstance().removePartialHook(owner.getPluginId(), this);
        }

        @Override public void cleanup() {
            entry.callback = null;
            synchronized (lock(source)) {
                Slot slot = ACTIVE.get(source);
                if (slot == null || !slot.entries.remove(entry)) return;
                if (slot.entries.isEmpty()) {
                    ACTIVE.remove(source, slot);
                    slot.body = null;
                    slot.marker.unhook();
                }
            }
        }
    }

    public static Handle install(Method source, String operation, Object target, int occurrence,
                                 int priority, PyObject callback) throws Exception {
        PluginsController controller = PluginsController.getInstance();
        PluginsController.PluginRuntimeToken token = controller.captureCurrentPluginRuntime();
        if (token == null || callback == null || !controller.isPluginRuntimeCurrent(token)) return null;
        Kind kind = Kind.valueOf(operation);
        validate(source, kind, target);
        Context context = ApplicationLoader.applicationContext;
        String apk = context.getApplicationInfo().sourceDir;
        Entry entry = new Entry(kind, target, occurrence, priority, chain -> invoke(token, callback, chain));
        Handle handle = new Handle(source, entry, token);
        synchronized (lock(source)) {
            Slot current = ACTIVE.get(source);
            Slot slot = current == null ? new Slot() : current;
            for (Entry registered : slot.entries) {
                if (registered.callback != null && kind == registered.kind
                        && java.util.Objects.equals(target, registered.member)
                        && (registered.occurrence == -1) != (occurrence == -1)) {
                    throw new IllegalArgumentException("Overlapping partial hooks");
                }
            }
            List<Entry> entries = new ArrayList<>(slot.entries);
            entries.add(entry);
            PartialBody compiled = new BodyCompiler(source, AppMethods.read(apk, source), entries)
                    .compile(context.getCodeCacheDir());
            if (!controller.isPluginRuntimeCurrent(token)) return null;
            if (current == null) {
                if (!de.robv.android.xposed.XposedBridge.ensureHookBackend(source)) return null;
                slot.marker = Pine.hook(source, slot);
                if (slot.marker == null) return null;
            }
            slot.entries.add(entry);
            slot.body = compiled;
            if (current == null) ACTIVE.put(source, slot);
        }
        try {
            controller.addPartialHook(token.getPluginId(), handle);
            return handle.active() ? handle : null;
        } catch (RuntimeException | Error failure) {
            handle.cleanup();
            throw failure;
        }
    }

    private static void validate(Method source, Kind kind, Object target) {
        if (source == null || Modifier.isNative(source.getModifiers()) || Modifier.isAbstract(source.getModifiers())
                || source.getDeclaringClass().getClassLoader() != PartialHooks.class.getClassLoader()) {
            throw new IllegalArgumentException("Expected a concrete app method");
        }
        String owner = source.getDeclaringClass().getName();
        if (!owner.startsWith("org.telegram.") && !owner.startsWith("app.nimarkogram.messenger.")
                || owner.startsWith("app.nimarkogram.messenger.plugins.")) {
            throw new IllegalArgumentException("Unsupported partial hook owner");
        }
        if (kind == Kind.CONSTRUCT || kind == Kind.INITIALIZE || kind == Kind.SUPER
                || kind == Kind.CALL && !(target instanceof Method)
                || (kind == Kind.READ || kind == Kind.WRITE) && !(target instanceof Field)
                || kind == Kind.STRING && !(target instanceof String)
                || kind == Kind.RETURN && (source.getReturnType() == void.class || target != null)) {
            throw new IllegalArgumentException("Invalid target for " + kind);
        }
    }

    private static Object invoke(PluginsController.PluginRuntimeToken owner, PyObject callback, Chain chain) throws Throwable {
        PluginsController controller = PluginsController.getInstance();
        if (PythonBoundarySanitizer.isScanning()
                || controller.getPluginRuntimeTaskDecision(owner) != PluginsController.RUNTIME_TASK_RUN
                || !controller.enterPluginRuntime(owner)) return chain.proceed();
        String id = owner.getPluginId();
        boolean started = false;
        try {
            controller.getWatchdog().onPluginExecutionStarted(id);
            started = true;
            chain.validateWith(args -> !PythonBoundarySanitizer.containsRawPythonProxy(args));
            PyObject result = callback.call(chain);
            if (chain.failed()) return chain.fallback();
            if (chain.resultType() == void.class) return null;
            Object value = PythonBoundarySanitizer.convertPythonResult(result, chain.resultType(), owner);
            if (value == PythonBoundarySanitizer.UNSAFE_VALUE) return chain.fallback();
            return coerce(chain.resultType(), value);
        } catch (RuntimeException failure) {
            if (chain.failed()) return chain.fallback();
            controller.getWatchdog().onPluginExecutionFailed(id, failure);
            FileLog.e(failure);
            return chain.fallback();
        } finally {
            try {
                if (started) controller.getWatchdog().onPluginExecutionFinished(id);
            } finally {
                controller.exitPluginRuntime(owner);
            }
        }
    }
}
