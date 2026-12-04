/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.models;

import android.content.Context;
import android.graphics.Canvas;
import android.util.LongSparseArray;
import android.view.View;
import android.widget.FrameLayout;

import com.chaquo.python.PyObject;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.lang.reflect.Field;
import java.util.Map;

import app.nimarkogram.messenger.plugins.Plugin;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.PluginsController.PluginRuntimeToken;
import app.nimarkogram.messenger.plugins.ui.PluginUiRegistry;
import app.nimarkogram.messenger.plugins.ui.components.templates.PluginRuntimeDelegate;

public final class RuntimeSettingsFactory extends com.exteragram.messenger.plugins.models.CustomSetting.Factory<View>
        implements PluginsController.RuntimeCallbackHolder {
    private final PluginRuntimeToken owner;
    private final boolean legacy;
    private volatile PyObject callbacks;
    private volatile CustomSetting.Factory<?> nativeFactory;
    private volatile boolean released;

    private volatile PyObject attachedViewHandler;
    private volatile PyObject itemEqualsHandler;
    private volatile PyObject contentEqualsHandler;
    private volatile PyObject clickHandler;
    private volatile PyObject longClickHandler;

    public static final class Args implements PluginsController.RuntimeCallbackHolder {
        public volatile PyObject obj;
        private Args(PyObject obj) { this.obj = obj; }
        @Override public void onPluginRuntimeActive() {}
        @Override public void revokePluginRuntime() { obj = null; }
    }

    public Args packArgs(PyObject tuple) {
        Args args = new Args(tuple);
        if (released || !PluginsController.getInstance().registerRuntimeCallbackHolder(owner, args)) {
            args.revokePluginRuntime();
            throw new IllegalStateException("Settings factory has been released");
        }
        return args;
    }

    public RuntimeSettingsFactory(PluginRuntimeToken owner, PyObject callbacks, boolean legacy,
                                  boolean clickable, boolean shadow) {
        this(owner, callbacks, legacy, null);
        setClickableValue(clickable);
        setShadowValue(shadow);
        register();
    }

    private RuntimeSettingsFactory(PluginRuntimeToken owner, PyObject callbacks, boolean legacy,
                                   CustomSetting.Factory<?> nativeFactory) {
        this.owner = owner;
        this.callbacks = callbacks;
        this.legacy = legacy;
        this.nativeFactory = nativeFactory;
    }

    public static RuntimeSettingsFactory forDefinition(CustomSetting.Factory<?> factory, PluginRuntimeToken owner) {
        synchronized (factory) {
            RuntimeSettingsFactory adapter;
            if (factory instanceof RuntimeSettingsFactory) {
                adapter = (RuntimeSettingsFactory) factory;
            } else {
                adapter = factory.registration;
                if (adapter == null) {
                    adapter = new RuntimeSettingsFactory(owner, null, false, factory);
                    factory.registration = adapter;
                    adapter.register();
                }
            }
            return adapter.belongsTo(owner) ? adapter : null;
        }
    }

    private void register() {
        if (!PluginsController.getInstance().registerRuntimeCallbackHolder(owner, this)) {
            revokePluginRuntime();
            throw new IllegalStateException("Settings factory requires a live plugin runtime");
        }
        onMain(() -> {
            try {
                publish();
            } catch (RuntimeException error) {
                release();
                FileLog.e("Unable to register settings row factory", error);
            }
        });
    }

    private static void onMain(Runnable operation) {
        if (PluginUiRegistry.isMainThread()) operation.run();
        else AndroidUtilities.runOnUIThread(operation);
    }

    private static Object index(String name) {
        try {
            Field field = UItem.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to access settings row registry", e);
        }
    }

    @SuppressWarnings("unchecked")
    private synchronized void publish() {
        if (released) return;
        UItem.UItemFactory<?> identity = nativeFactory == null ? this : nativeFactory;
        UItem.UItemFactory<?> registered = UItem.findFactory(identity.viewType);
        if (registered == this) return;
        if (registered != null && registered != identity) {
            throw new IllegalStateException("Duplicate settings view type");
        }
        UItem.UItemFactory.setup(identity);
        LongSparseArray<UItem.UItemFactory<?>> byType =
                (LongSparseArray<UItem.UItemFactory<?>>) index("factories");
        byType.put(identity.viewType, this);
    }

    @SuppressWarnings("unchecked")
    private void removeRegistration(UItem.UItemFactory<?> factory) {
        LongSparseArray<UItem.UItemFactory<?>> byType =
                (LongSparseArray<UItem.UItemFactory<?>>) index("factories");
        if (byType == null || byType.get(factory.viewType) != this) return;
        byType.remove(factory.viewType);
        Map<Class<?>, UItem.UItemFactory<?>> byClass =
                (Map<Class<?>, UItem.UItemFactory<?>>) index("factoryInstances");
        if (byClass == null || byClass.get(factory.getClass()) != factory) return;
        byClass.remove(factory.getClass());
        for (int i = 0; i < byType.size(); i++) {
            UItem.UItemFactory<?> candidate = byType.valueAt(i);
            if (candidate instanceof RuntimeSettingsFactory) {
                RuntimeSettingsFactory adapter = (RuntimeSettingsFactory) candidate;
                if (adapter.released) continue;
                if (adapter.nativeFactory != null) candidate = adapter.nativeFactory;
            }
            if (candidate != null && candidate.getClass() == factory.getClass()) {
                byClass.put(factory.getClass(), candidate);
                break;
            }
        }
    }

    public PyObject getAttachedViewHandler() { return attachedViewHandler; }
    public synchronized void setAttachedViewHandler(PyObject handler) {
        if (!released) attachedViewHandler = handler;
    }

    public PyObject getEqualsHandler() { return itemEqualsHandler; }
    public synchronized void setEqualsHandler(PyObject handler) {
        if (!released) itemEqualsHandler = handler;
    }

    public PyObject getContentEqualsHandler() { return contentEqualsHandler; }
    public synchronized void setContentEqualsHandler(PyObject handler) {
        if (!released) contentEqualsHandler = handler;
    }

    public PyObject getOnClickHandler() { return clickHandler; }
    public synchronized void setOnClickHandler(PyObject handler) {
        if (!released) clickHandler = handler;
    }

    public PyObject getOnLongClickHandler() { return longClickHandler; }
    public synchronized void setOnLongClickHandler(PyObject handler) {
        if (!released) longClickHandler = handler;
    }

    public boolean belongsTo(PluginRuntimeToken runtime) {
        return !released && owner.equals(runtime);
    }

    public boolean isReleased() { return released; }

    public boolean isLegacy() { return legacy; }

    public boolean release() {
        if (!retire()) return false;
        PluginsController.getInstance().unregisterRuntimeCallbackHolder(owner, this);
        return true;
    }

    private synchronized boolean retire() {
        if (released) return false;
        released = true;
        callbacks = null;
        attachedViewHandler = itemEqualsHandler = contentEqualsHandler = clickHandler = longClickHandler = null;
        CustomSetting.Factory<?> previous = nativeFactory;
        nativeFactory = null;
        onMain(() -> removeRegistration(previous == null ? this : previous));
        return true;
    }

    @Override public void onPluginRuntimeActive() {}
    @Override public void revokePluginRuntime() { retire(); }

    private <T> T call(PluginRuntimeDelegate.Callback<T> body, T fallback) {
        if (released || !PluginsController.getInstance().isPluginRuntimeCallbackAllowed(owner)) return fallback;
        return PluginRuntimeDelegate.call(owner, () -> released ? fallback : body.run(), fallback);
    }

    @Override public UItem create(com.exteragram.messenger.plugins.Plugin plugin,
                                  com.exteragram.messenger.plugins.models.CustomSetting setting, PyObject args) {
        return create((Plugin) plugin, (CustomSetting) setting, args);
    }

    @Override public UItem create(Plugin plugin, CustomSetting setting, PyObject args) {
        if (!owner.equals(setting.runtimeToken)) return null;
        return call(() -> {
            publish();
            CustomSetting.Factory<?> source = nativeFactory;
            if (source != null) {
                return source.create(plugin, setting, args);
            }
            PyObject peer = callbacks;
            if (peer == null) return null;
            PyObject result = peer.callAttr("_item", plugin, setting, args);
            return result == null ? null : result.toJava(UItem.class);
        }, null);
    }

    @Override public View createView(Context context, RecyclerListView list, int account, int guid, Theme.ResourcesProvider theme) {
        View view = call(() -> {
            if (legacy) return new LegacyHost(context);
            CustomSetting.Factory<?> source = nativeFactory;
            PyObject peer = callbacks;
            if (source == null && peer == null) return null;
            View child = source != null ? source.createView(context, list, account, guid, theme)
                    : peer.get("instance").callAttr("create_view_fn", context, list, account, guid, theme).toJava(View.class);
            if (child == null || child.getParent() != null) throw new IllegalArgumentException("Expected an unattached row view");
            return child;
        }, null);
        return view != null ? view : new FailedView(context);
    }

    private static final class FailedView extends View {
        FailedView(Context context) { super(context); }
    }

    private static final class LegacyHost extends FrameLayout {
        SettingItem bound;
        LegacyHost(Context context) { super(context); }
        @Override protected boolean drawChild(Canvas canvas, View child, long time) {
            try {
                return super.drawChild(canvas, child, time);
            } catch (VirtualMachineError | ThreadDeath | LinkageError fatal) {
                throw fatal;
            } catch (Throwable failure) {
                return false;
            }
        }
    }

    @Override public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView list) {
        if (!owns(item) || view instanceof FailedView) return;
        call(() -> {
            CustomSetting.Factory<?> source = nativeFactory;
            PyObject peer = callbacks;
            if (source == null && peer == null) return null;
            if (legacy) {
                LegacyHost host = (LegacyHost) view;
                if (host.bound != item.settingItem || host.getChildCount() == 0) {
                    host.bound = null;
                    host.removeAllViews();
                    PyObject child = peer.callAttr("_legacy_view", host.getContext(), item);
                    if (child == null) return null;
                    View inner = child.toJava(View.class);
                    if (inner.getParent() != null) throw new IllegalArgumentException("Legacy row view already attached");
                    host.addView(inner, new FrameLayout.LayoutParams(-1, inner.getLayoutParams() == null ? -2 : inner.getLayoutParams().height));
                    host.bound = item.settingItem;
                }
                View child = host.getChildAt(0);
                peer.callAttr("_legacy_bind", child, item);
                if (child.getParent() != host) {
                    host.bound = null;
                    throw new IllegalStateException("Legacy bind re-parented its row");
                }
            } else if (source != null) {
                source.bindView(view, item, divider, adapter, list);
            } else {
                peer.get("instance").callAttr("bind_view_fn", view, item, divider, adapter, list);
            }
            return null;
        }, null);
    }

    private boolean owns(UItem item) {
        return item != null && item.settingItem != null && owner.equals(item.settingItem.runtimeToken);
    }

    private View inner(View view) {
        return legacy && view instanceof LegacyHost ? ((LegacyHost) view).getChildAt(0) : view;
    }

    @Override public void attachedView(RecyclerListView list, View view, UItem item) {
        if (!owns(item) || view instanceof FailedView) return;
        call(() -> {
            CustomSetting.Factory<?> source = nativeFactory;
            if (source != null) source.attachedView(list, view, item);
            else {
                PyObject handler = attachedViewHandler;
                if (handler != null) {
                    if (legacy) handler.call(inner(view));
                    else handler.call(list, view, item);
                }
            }
            return null;
        }, null);
    }

    @Override public boolean equals(UItem a, UItem b) { return compare(a, b, false); }
    @Override public boolean contentsEquals(UItem a, UItem b) { return compare(a, b, true); }

    private boolean compare(UItem a, UItem b, boolean contents) {
        if (!owns(a) || !owns(b)) return false;
        return call(() -> {
            CustomSetting.Factory<?> source = nativeFactory;
            if (source != null) return contents ? source.contentsEquals(a, b) : source.equals(a, b);
            PyObject handler = contents ? contentEqualsHandler : itemEqualsHandler;
            if (handler != null) return handler.call(a, b).toBoolean();
            return contents ? a.itemContentEquals(b) : a.itemEquals(b);
        }, false);
    }

    @Override public void onClick(Plugin plugin, UItem item, View view) { action(plugin, item, view, false); }
    @Override public void onLongClick(Plugin plugin, UItem item, View view) { action(plugin, item, view, true); }

    @Override public void onClick(com.exteragram.messenger.plugins.Plugin plugin, UItem item, View view) {
        action(plugin, item, view, false);
    }

    @Override public void onLongClick(com.exteragram.messenger.plugins.Plugin plugin, UItem item, View view) {
        action(plugin, item, view, true);
    }

    private void action(Plugin plugin, UItem item, View view, boolean longClick) {
        if (legacy && !longClick && !isClickable()) return;
        if (!owns(item) || view instanceof FailedView) return;
        call(() -> {
            CustomSetting.Factory<?> source = nativeFactory;
            if (source != null) {
                if (longClick) source.onLongClick(plugin, item, view);
                else source.onClick(plugin, item, view);
            } else {
                PyObject handler = longClick ? longClickHandler : clickHandler;
                if (handler != null) {
                    if (legacy) handler.call(inner(view));
                    else handler.call(plugin, item, view);
                }
            }
            return null;
        }, null);
    }

    @Override public boolean isClickable() {
        CustomSetting.Factory<?> source = nativeFactory;
        return source == null ? !released && super.isClickable() : call(source::isClickable, false);
    }

    @Override public boolean isShadow() {
        CustomSetting.Factory<?> source = nativeFactory;
        return source == null ? super.isShadow() : call(source::isShadow, false);
    }
}
