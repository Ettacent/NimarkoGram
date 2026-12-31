/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.ui;

import android.graphics.Canvas;
import androidx.recyclerview.widget.LinearLayoutManager;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import app.nimarkogram.messenger.plugins.models.CustomSetting;
import app.nimarkogram.messenger.plugins.models.RuntimeSettingsFactory;
import java.util.HashMap;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chaquo.python.PyObject;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import app.nimarkogram.messenger.plugins.Plugin;
import app.nimarkogram.messenger.plugins.PluginsConstants;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.PythonPluginsEngine;
import app.nimarkogram.messenger.plugins.models.DividerSetting;
import app.nimarkogram.messenger.plugins.models.EditTextSetting;
import app.nimarkogram.messenger.plugins.models.HeaderSetting;
import app.nimarkogram.messenger.plugins.models.InputSetting;
import app.nimarkogram.messenger.plugins.models.SelectorSetting;
import app.nimarkogram.messenger.plugins.models.SettingItem;
import app.nimarkogram.messenger.plugins.models.SwitchSetting;
import app.nimarkogram.messenger.plugins.models.TextSetting;
import app.nimarkogram.messenger.plugins.ui.components.PluginEditTextCell;
import android.view.HapticFeedbackConstants;
import java.lang.ref.WeakReference;
import app.nimarkogram.messenger.preferences.BasePreferencesActivity;

public class PluginSettingsActivity extends BasePreferencesActivity implements
        NotificationCenter.NotificationCenterDelegate,
        PluginUiRegistry.RuntimeOwnedUi {
    private volatile PyObject createSubFragmentCallback;
    private final String customTitle;
    private final Plugin plugin;
    private final PluginsController.PluginRuntimeToken runtimeToken;
    private final PluginsController.PluginSettingsUiSource settingsUiSource;
    private List<SettingItem> renderedDefinitions;
    private final Runnable onEditRejected = this::refreshChangedDefinitions;
    private ActionBarMenuItem resetItem;
    private String settingsLinkPrefix;
    private String targetSettingName;
    private boolean runtimeLossFinishScheduled;

    private volatile boolean settingsUiDestroyed;
    private boolean resetPending;
    private long resetOperation;
    private long resetRevision;
    private record PendingSwitch(PluginsController.PluginSettingsUiEdit edit, boolean checked) {}
    private final HashMap<String, PendingSwitch> pendingSwitches = new HashMap<>();
    private final HashMap<Object, View[]> customViewCache = new HashMap<>();

    public PluginSettingsActivity(Plugin plugin) {
        this(plugin, null, null, null, null);
    }

    public PluginSettingsActivity(Plugin plugin, String str) {
        this(plugin, null, null, null, str);
    }

    public PluginSettingsActivity(Plugin plugin, String str, List<SettingItem> list, PyObject pyObject) {
        this(plugin, str, list, pyObject, null);
    }

    public PluginSettingsActivity(Plugin plugin, String str, List<SettingItem> list, PyObject pyObject, String str2) {
        this.plugin = plugin;
        PluginsController.PluginRuntimeToken definitionsToken =
                list != null && !list.isEmpty() ? list.get(0).runtimeToken : null;
        this.runtimeToken = definitionsToken != null ? definitionsToken
                : plugin != null
                        ? PluginsController.getInstance().getCurrentPluginRuntime(plugin.getId())
                        : null;
        this.customTitle = str;
        this.createSubFragmentCallback = pyObject;
        final PluginsController.PluginRuntimeToken definitionsRuntime = runtimeToken;
        this.settingsUiSource = PluginsController.getInstance().createPluginSettingsUiSource(
                plugin != null ? plugin.getId() : null, runtimeToken, list,
                pyObject == null ? null : () -> parseSettingsResult(pyObject.call(), definitionsRuntime));
        this.targetSettingName = str2;
        this.settingsLinkPrefix = null;
    }

    public PluginSettingsActivity setSettingsLinkPrefix(String str) {
        this.settingsLinkPrefix = str;
        return this;
    }

    private interface PluginResultMapper<T> {
        T map(PyObject result) throws Throwable;
    }

    private <T> T callPluginCallback(
            PyObject callback,
            PluginResultMapper<T> resultMapper,
            T staleResult,
            Object... args) {
        return invokePluginCallback(plugin, runtimeToken, callback, resultMapper, staleResult, args);
    }

    private static <T> T invokePluginCallback(Plugin plugin, PluginsController.PluginRuntimeToken runtimeToken,
            PyObject callback, PluginResultMapper<T> resultMapper, T staleResult, Object... args) {
        if (callback == null || plugin == null) {
            return staleResult;
        }
        PluginsController controller = PluginsController.getInstance();

        boolean entered = runtimeToken != null
                && controller.getPluginRuntimeTaskDecision(runtimeToken)
                        == PluginsController.RUNTIME_TASK_RUN
                && controller.enterPluginRuntime(runtimeToken);
        if (!entered) {
            return staleResult;
        }
        controller.getWatchdog().onPluginExecutionStarted(plugin.getId());
        try {
            PyObject result = callback.call(args);
            return resultMapper != null
                    ? resultMapper.map(result)
                    : staleResult;
        } catch (Throwable failure) {
            controller.getWatchdog()
                    .onPluginExecutionFailed(plugin.getId(), failure);
            if (failure instanceof RuntimeException) throw (RuntimeException) failure;
            if (failure instanceof Error) throw (Error) failure;
            throw new RuntimeException(failure);
        } finally {
            controller.getWatchdog().onPluginExecutionFinished(plugin.getId());
            if (runtimeToken != null) {
                controller.exitPluginRuntime(runtimeToken);
            }
        }
    }

    private void runPluginCallback(PyObject callback, Object... args) {
        callPluginCallback(callback, result -> null, null, args);
    }

    private static List<SettingItem> parseSettingsResult(PyObject result,
            PluginsController.PluginRuntimeToken runtimeToken) {
            ArrayList<SettingItem> items = new ArrayList<>();
        if (result == null) return items;
        PluginsController.PluginsEngine engine = PluginsController.engines.get(PluginsConstants.PYTHON);
        if (engine instanceof PythonPluginsEngine) {
            items.addAll(((PythonPluginsEngine) engine).parsePySettingDefinitions(result.asList(), runtimeToken));
        }
                return items;
            }

    @Override
    public boolean onFragmentCreate() {
        settingsUiDestroyed = false;
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.pluginSettingsRegistered);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.pluginSettingsUnregistered);
        if (!super.onFragmentCreate()) {
            NotificationCenter.getGlobalInstance().removeObserver(
                    this, NotificationCenter.pluginSettingsRegistered);
            NotificationCenter.getGlobalInstance().removeObserver(
                    this, NotificationCenter.pluginSettingsUnregistered);
            return false;
        }
        if (runtimeToken != null
                && !PluginUiRegistry.registerRuntimeOwnedUi(
                        runtimeToken, this)) {
            clearPluginUiReferences(runtimeToken);
        }
        return true;
    }

    @Override
    public void clearViews() {
        customViewCache.clear();
        renderedDefinitions = null;
        resetItem = null;
        super.clearViews();
        listView = null;
        layoutManager = null;
    }

    @Override
    public void onFragmentDestroy() {
        settingsUiDestroyed = true;
        renderedDefinitions = null;
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.pluginSettingsRegistered);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.pluginSettingsUnregistered);
        PluginUiRegistry.unregisterRuntimeOwnedUi(runtimeToken, this);

        createSubFragmentCallback = null;
        resetOperation++;
        resetPending = false;
        pendingSwitches.clear();
        resetItem = null;
        customViewCache.clear();
        super.onFragmentDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (resetItem != null) {
            resetItem.setEnabled(!resetPending);
            AndroidUtilities.updateViewVisibilityAnimated(resetItem,
                    PluginsController.getInstance().hasPluginSettingsPreferences(plugin.getId()), 0.5f, false);
        }
    }

    @Override
    public void clearPluginUiReferences(
            PluginsController.PluginRuntimeToken ownerToken) {
        if (runtimeToken == null || !runtimeToken.equals(ownerToken)) {
            return;
        }
        clearRetainedPythonReferences();
        scheduleFinishForRuntimeLoss();
    }

    private void clearRetainedPythonReferences() {
        createSubFragmentCallback = null;
        renderedDefinitions = null;
        settingsUiSource.clearPluginUiReferences(runtimeToken);
        pendingSwitches.clear();
        customViewCache.clear();
    }


    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (settingsUiDestroyed || isFinished) return;
        if (id == NotificationCenter.pluginSettingsRegistered) {
            String pluginId = (args.length > 0 && args[0] instanceof String) ? (String) args[0] : null;
            if (this.plugin != null && (pluginId == null || this.plugin.getId().equals(pluginId))) {
                PluginsController.PluginRuntimeToken eventRuntime =
                        args.length > 1
                                && args[1] instanceof PluginsController.PluginRuntimeToken
                                ? (PluginsController.PluginRuntimeToken) args[1]
                                : null;
                if ((eventRuntime != null
                        && !eventRuntime.equals(runtimeToken))
                        || !isExactRuntimeCurrent()) {
                    scheduleFinishForRuntimeLoss();
                    return;
                }
                if (this.createSubFragmentCallback != null) {
                    WeakReference<PluginSettingsActivity> owner = new WeakReference<>(this);
                    Utilities.pluginsQueue.postRunnable(() -> refreshSubSettings(owner));
                    return;
                }
                if (this.listView != null && this.listView.adapter != null) {
                    this.listView.adapter.update(true);
                    if (this.resetItem != null) {
                        AndroidUtilities.updateViewVisibilityAnimated(this.resetItem, PluginsController.getInstance().hasPluginSettingsPreferences(this.plugin.getId()), 0.5f, true);
                    }
                }
            }
        } else if (id == NotificationCenter.pluginSettingsUnregistered) {
            String pluginId = (args.length > 0 && args[0] instanceof String) ? (String) args[0] : null;
            if (this.plugin != null && (pluginId == null || this.plugin.getId().equals(pluginId))) {
                scheduleFinishForRuntimeLoss();
            }
        }
    }

    private boolean isExactRuntimeCurrent() {
        return runtimeToken != null
                && PluginsController.getInstance()
                        .getPluginRuntimeTaskDecision(runtimeToken)
                        == PluginsController.RUNTIME_TASK_RUN;
    }

    private void scheduleFinishForRuntimeLoss() {
        if (runtimeLossFinishScheduled || settingsUiDestroyed || isFinished) {
            return;
        }
        runtimeLossFinishScheduled = true;
        PluginUiRegistry.runAfterTraversal(() -> {
            runtimeLossFinishScheduled = false;
            if (settingsUiDestroyed || isFinished || plugin == null) {
                return;
            }
            PluginsController controller =
                    PluginsController.getInstance();
            if (!isExactRuntimeCurrent()
                    || !controller.hasPluginSettings(plugin.getId())) {
                finishFragment();
            }
        });
    }

    private static PluginsController.PluginSettingsUiSource liveSource(WeakReference<PluginSettingsActivity> owner) {
        PluginSettingsActivity screen = owner.get();
        return screen == null || screen.settingsUiDestroyed || screen.createSubFragmentCallback == null
                ? null : screen.settingsUiSource;
    }

    private static void refreshSubSettings(WeakReference<PluginSettingsActivity> owner) {
        PluginsController.PluginSettingsUiSource source = liveSource(owner);
        if (source == null) return;
        try {
            if (!PluginsController.getInstance().refreshPluginSettingsUiSource(source)) return;
            AndroidUtilities.runOnUIThread(() -> {
                PluginSettingsActivity screen = owner.get();
                if (screen == null || !screen.isRuntimeCurrentForUi()) return;
                screen.customViewCache.clear();
                if (screen.listView != null && screen.listView.adapter != null) {
                    screen.listView.adapter.update(true);
                }
            });
        } catch (Exception unused) {
        }
    }

    @Override
    public String getTitle() {
        return this.customTitle != null ? this.customTitle : (this.plugin != null ? this.plugin.getName() : "");
    }

    @Override
    public View createView(Context context) {
        customViewCache.clear();
        resetItem = null;
        super.createView(context);

        if (this.createSubFragmentCallback == null && this.plugin != null) {
            ActionBarMenuItem actionBarMenuItemAddItem = this.actionBar.createMenu().addItem(0, R.drawable.msg_reset);
            this.resetItem = actionBarMenuItemAddItem;
            actionBarMenuItemAddItem.setContentDescription(LocaleController.getString(R.string.Reset));
            actionBarMenuItemAddItem.setEnabled(!resetPending);
            AndroidUtilities.updateViewVisibilityAnimated(this.resetItem, PluginsController.getInstance().hasPluginSettingsPreferences(this.plugin.getId()), 0.5f, false);
            this.resetItem.setOnClickListener(view -> {
                if (resetPending || !isSettingsUiActive()) return;
                AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
                builder.setTitle(LocaleController.getString(R.string.Reset));
                builder.setMessage(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.ResetPluginSettingsInfo, this.plugin.getName())));
                builder.setPositiveButton(LocaleController.getString(R.string.Reset), (alertDialog, i) -> {
                    if (resetPending || !isSettingsUiActive()) return;
                    resetPending = true;
                    final long operation = ++resetOperation;
                    if (resetItem != null) resetItem.setEnabled(false);
                    PluginsController controller = PluginsController.getInstance();
                    WeakReference<PluginSettingsActivity> owner = new WeakReference<>(this);
                    resetRevision = controller.resetPluginSettingsUi(settingsUiSource, result -> {
                        PluginSettingsActivity screen = owner.get();
                        if (screen != null) screen.onResetComplete(operation, result);
                    });
                });
                builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
                AlertDialog alertDialogCreate = builder.create();
                showDialog(alertDialogCreate);
                TextView textView = (TextView) alertDialogCreate.getButton(-1);
                if (textView != null) {
                    textView.setTextColor(Theme.getColor(Theme.key_text_RedBold));
                }
            });
        }
        return this.fragmentView;
    }

    public void checkTargetSetting() {
        if (TextUtils.isEmpty(targetSettingName) || listView == null || listView.adapter == null) return;
        for (int i = 0; i < listView.adapter.getItemCount(); i++) {
            SettingItem item = listView.adapter.getItem(i).settingItem;
            if (item == null || !targetSettingName.equals(item.linkAlias)) continue;
            targetSettingName = null;
            final int pos = i;
            final LinearLayoutManager manager = layoutManager;
            listView.highlightRow(() -> {
                manager.scrollToPositionWithOffset(pos, AndroidUtilities.dp(60.0f));
                return pos;
            });
            return;
        }
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (this.plugin == null) return;

        List<SettingItem> currentSettings = settingsUiSource.getDefinitions();
        if (createSubFragmentCallback != null) renderedDefinitions = currentSettings;
        if (!customViewCache.isEmpty()) {
            if (currentSettings == null) customViewCache.clear();
            else customViewCache.keySet().retainAll(currentSettings);
        }

        if (currentSettings == null && this.createSubFragmentCallback != null) {

            for (int i = 0; i < 3; i++) {
                items.add(UItem.asFlicker(0xF11C0000 + i, FlickerLoadingView.CHECKBOX_TYPE));
            }
            return;
        }
        if (currentSettings == null || currentSettings.isEmpty()) return;

        boolean lastWasDivider = false;
        for (int idx = 0; idx < currentSettings.size(); idx++) {
            SettingItem item = currentSettings.get(idx);
            if (item == null) continue;
            if ("divider".equals(item.type)) {
                lastWasDivider = true;
            } else if ("header".equals(item.type)) {
                if (!lastWasDivider) {
                    UItem shadow = UItem.asShadow(null);
                    shadow.id = 0xC0DE0000 + idx;
                    items.add(shadow);
                }
                lastWasDivider = false;
            } else {
                lastWasDivider = false;
            }
            renderSettingItem(item, items);
        }
    }

    private void renderSettingItem(SettingItem item, ArrayList<UItem> items) {
        {

            int iconRes = 0;
            if (!TextUtils.isEmpty(item.icon)) {
                try {

                    Context context = ApplicationLoader.applicationContext;
                    iconRes = context.getResources().getIdentifier(item.icon, "drawable", context.getPackageName());
                } catch (Exception ignored) {}
            }

            UItem uItem = null;
            String type = item.type;

            switch (type) {
                case "divider":
                    DividerSetting ds = (DividerSetting) item;

                    uItem = UItem.asShadow(ds.text != null ? ds.text : "");
                    break;
                case "selector":
                    SelectorSetting ss = (SelectorSetting) item;
                    if (ss.key != null && ss.text != null && ss.items != null && ss.items.length > 0) {
                        int val = PluginsController.getInstance().getPluginSettingInt(this.plugin.getId(), ss.key, ss.defaultValue);
                        if (val < 0 || val >= ss.items.length) {
                            val = Math.max(0, Math.min(ss.defaultValue, ss.items.length - 1));
                            PluginsController.getInstance().setPluginSetting(this.plugin.getId(), ss.key, val);
                        }
                        uItem = UItem.asButton(0, ss.text, ss.items[val]);
                        uItem.texts = ss.items;
                        uItem.intValue = val;
                        uItem.iconResId = iconRes;
                        uItem.object2 = ss.key;
                        uItem.settingItem = ss;
                    }
                    break;
                case "input":
                    InputSetting is = (InputSetting) item;
                    if (is.key != null && is.text != null) {
                        String val = PluginsController.getInstance().getPluginSettingString(this.plugin.getId(), is.key, is.defaultValue);
                        uItem = UItem.asButton(0, is.text, val);
                        uItem.iconResId = iconRes;
                        uItem.object2 = is.key;
                        uItem.settingItem = is;
                    }
                    break;
                case "text":
                    TextSetting ts = (TextSetting) item;
                    uItem = UItem.asButton(0, ts.text);
                    uItem.settingItem = ts;
                    uItem.iconResId = iconRes;
                    uItem.accent = ts.accent;
                    uItem.red = ts.red;
                    break;
                case "switch":
                    SwitchSetting sws = (SwitchSetting) item;
                    if (sws.key != null && sws.text != null) {
                        PluginsController controller = PluginsController.getInstance();
                        PendingSwitch pending = pendingSwitches.get(sws.key);
                        boolean val = pending != null && controller.isPluginSettingsUiEditCurrent(pending.edit())
                                ? pending.checked()
                                : controller.getPluginSettingBoolean(this.plugin.getId(), sws.key, sws.defaultValue);
                        if (sws.subtext != null) {
                            uItem = UItem.asButtonCheck(0, sws.text, sws.subtext);
                        } else {
                            uItem = UItem.asCheck(0, sws.text);
                        }
                        if (iconRes != 0) {
                            uItem.iconResId = iconRes;
                        }
                        uItem.setChecked(val);
                        uItem.object2 = sws.key;
                        uItem.settingItem = sws;
                    }
                    break;
                case "header":
                    HeaderSetting hs = (HeaderSetting) item;
                    if (hs.text != null) {
                        uItem = UItem.asHeader(hs.text);
                        uItem.settingItem = hs;
                    }
                    break;
                case "edit_text":
                    EditTextSetting ets = (EditTextSetting) item;
                    if (ets.key != null && ets.hint != null) {
                        uItem = PluginEditTextCell.Factory.as(this.plugin, ets, settingsUiSource);
                        if (createSubFragmentCallback != null) {
                            uItem.onBind(view -> ((PluginEditTextCell) view).setOnEditRejected(onEditRejected));
                        }
                    }
                    break;
                case "custom":
                    CustomSetting custs =
                            (CustomSetting) item;
                    if (custs.getFactory() != null || custs.getItem() != null) {
                        if (!Objects.equals(runtimeToken, custs.runtimeToken) || !isExactRuntimeCurrent()) break;
                        RuntimeSettingsFactory factory = factoryFor(custs);
                        uItem = factory != null ? factory.create(plugin, custs, custs.getFactoryArgs()) : custs.getItem();
                        if (uItem != null) {
                            UItem.UItemFactory<?> renderer = UItem.findFactory(uItem.viewType);
                            if (renderer instanceof RuntimeSettingsFactory
                                    && !((RuntimeSettingsFactory) renderer).belongsTo(runtimeToken)) {
                                uItem = null;
                                break;
                            }
                            if (uItem.view != null && uItem.view.getParent() != null
                                    && boundSetting(uItem.view) != custs) {
                                uItem = null;
                                break;
                            }
                            uItem.settingItem = custs;
                        }
                        break;
                    }
                    com.chaquo.python.PyObject cvCb = custs.getCreateViewCallback();
                    if (cvCb != null) {
                        try {
                            View[] cachedCustom = customViewCache.get(custs);
                            if (cachedCustom != null && cachedCustom[0] != null) {

                                com.chaquo.python.PyObject bvCbR = custs.getBindViewCallback();
                                if (bvCbR != null && cachedCustom[1] != null) {
                                    try {
                                        runPluginCallback(
                                                bvCbR, cachedCustom[1]);
                                    } catch (Throwable ignored) {
                                    }
                                }
                                View cachedHost = cachedCustom[0];
                                View cachedPluginView = cachedCustom[1];
                                if (cachedPluginView == null
                                        || cachedPluginView.getParent()
                                                != cachedHost) {

                                    customViewCache.remove(custs);
                                    FileLog.e(
                                            "nimarko: plugin custom setting "
                                                    + "re-parented its cached view");
                                    break;
                                }
                                uItem = UItem.asCustom(cachedCustom[0]);
                                uItem.settingItem = custs;
                                break;
                            }

                            Context vctx = getParentActivity();
                            if (vctx == null || !isRuntimeCurrentForUi()) {
                                break;
                            }
                            View v = callPluginCallback(
                                    cvCb,
                                    result -> result != null
                                            ? result.toJava(View.class)
                                            : null,
                                    null,
                                    vctx);
                            if (v != null) {
                                if (v.getParent() != null) {
                                    FileLog.e(
                                            "nimarko: attached plugin custom "
                                                    + "setting view rejected");
                                    break;
                                }
                                com.chaquo.python.PyObject bvCb = custs.getBindViewCallback();
                                if (bvCb != null) {
                                    try {
                                        runPluginCallback(bvCb, v);
                                    } catch (Throwable ignored) {
                                    }
                                }
                                if (v.getParent() != null) {
                                    FileLog.e(
                                            "nimarko: bind_view attached a "
                                                    + "plugin custom setting "
                                                    + "view; row rejected");
                                    break;
                                }

                                final View pluginView = v;
                                View hosted = null;
                                FrameLayout host = null;
                                try {
                                    host = new FrameLayout(vctx) {
                                        @Override
                                        protected boolean drawChild(Canvas c, View child, long dt) {
                                            try {
                                                return super.drawChild(c, child, dt);
                                            } catch (VirtualMachineError
                                                    | ThreadDeath
                                                    | LinkageError fatal) {
                                                throw fatal;
                                            } catch (Throwable ignored) {
                                                return false;
                                            }
                                        }
                                    };
                                    ViewGroup.LayoutParams orig = pluginView.getLayoutParams();
                                    host.addView(pluginView, new FrameLayout.LayoutParams(-1, orig != null ? orig.height : -2));
                                    configureCustomSettingActions(host, pluginView, custs);
                                    hosted = host;
                                } catch (VirtualMachineError
                                        | ThreadDeath
                                        | LinkageError fatal) {
                                    throw fatal;
                                } catch (Throwable failure) {
                                    if (host != null
                                            && pluginView.getParent() == host) {
                                        host.removeView(pluginView);
                                    }
                                    FileLog.e(
                                            "nimarko: unable to host plugin "
                                                    + "custom setting view",
                                            failure);
                                }
                                if (hosted == null) {
                                    break;
                                }
                                customViewCache.put(custs, new View[]{hosted, v});
                                uItem = UItem.asCustom(hosted);
                                uItem.settingItem = custs;
                            }
                        } catch (Throwable t) {
                            FileLog.e("nimarko: custom setting view failed", t);
                        }
                    }
                    break;
            }

            if (uItem != null) {
                uItem.id = getStableId(item);
                items.add(uItem);
            }
        }
    }

    private void configureCustomSettingActions(View host, View pluginView, CustomSetting setting) {
        if (setting.getOnClickCallback() != null || setting.getCreateSubFragmentCallback() != null) {
            host.setOnClickListener(view -> {
                if (!isCurrentCustomSetting(view, setting)) return;
                handleCustomClick(setting, null, pluginView);
            });
        }
        if (setting.onLongClickCallback != null || !TextUtils.isEmpty(setting.linkAlias)) {
            host.setOnLongClickListener(view -> {
                if (!isCurrentCustomSetting(view, setting)) return false;
                View row = view.getParent() instanceof View ? (View) view.getParent() : view;
                return onSettingLongClick(setting, row);
            });
        }
    }

    private boolean isCurrentCustomSetting(View host, CustomSetting setting) {
        if (!host.isAttachedToWindow() || !isSettingsUiActive()
                || !runtimeToken.equals(setting.runtimeToken)) return false;
        List<SettingItem> current = settingsUiSource.getDefinitions();
        return current != null && current.contains(setting) && boundSetting(host) == setting;
    }

    @Override
    protected boolean isSamePreferenceTarget(UItem before, UItem now) {
        if (!super.isSamePreferenceTarget(before, now)) return false;
        SettingItem old = before.settingItem;
        SettingItem current = now.settingItem;
        if (old == current) return true;
        if (old == null || current == null || old.getClass() != current.getClass()
                || !Objects.equals(old.runtimeToken, current.runtimeToken)
                || !TextUtils.equals(old.linkAlias, current.linkAlias)) return false;
        if (old instanceof TextSetting text && current instanceof TextSetting next) {
            return TextUtils.equals(text.text, next.text) && (!TextUtils.isEmpty(text.linkAlias)
                    || text.onClickCallback == next.onClickCallback && text.onLongClickCallback == next.onLongClickCallback
                    && text.createSubFragmentCallback == next.createSubFragmentCallback);
        }
        return before.object2 instanceof String && before.object2.equals(now.object2);
    }

    @Override
    public void onClick(final UItem uItem, View view, int i, float f, float f2) {
        if (uItem == null || this.plugin == null || !isSettingsUiActive()) return;

        SettingItem settingItem = uItem.settingItem;
        if (settingItem instanceof CustomSetting) {
            CustomSetting custom = (CustomSetting) settingItem;
            if (isCurrentCustomSetting(view, custom)) handleCustomClick(custom, uItem, view);
            return;
        }
        if (settingItem instanceof TextSetting) {
            if (!isCurrentActionSetting(settingItem)) return;
            final TextSetting textSetting = (TextSetting) settingItem;
            if (textSetting.createSubFragmentCallback != null) {
                openNestedSettings(uItem.text, textSetting, textSetting.createSubFragmentCallback);
                return;
            }
            if (textSetting.onClickCallback != null) {
                try {
                    runPluginCallback(textSetting.onClickCallback, view);
                } catch (Exception e) {
                    FileLog.e("nimarko: TextSetting.onClickCallback threw", e);
                }
                return;
            }
        }

        if (uItem.object2 instanceof String) {
            String key = (String) uItem.object2;
            if (settingItem instanceof SwitchSetting && (view instanceof TextCheckCell || view instanceof NotificationsCheckCell)) {
                PluginsController.PluginSettingsUiEdit edit =
                        PluginsController.getInstance().capturePluginSettingsUiEdit(settingsUiSource, settingItem);
                if (edit == null) return;
                boolean newState = !uItem.checked;
                if (view instanceof TextCheckCell cell) {
                    cell.setChecked(newState);
                } else {
                    ((NotificationsCheckCell) view).setChecked(newState);
                }
                uItem.setChecked(newState);
                applySettingsUiEdit(key, edit, newState);
            } else if (view instanceof TextCell) {
                if (settingItem instanceof SelectorSetting) {
                    showSelectorDialog(uItem, view, key);
                } else if (settingItem instanceof InputSetting) {
                    showStringInputDialog(uItem, view, key);
                }
            }
        }
    }

    private SettingItem boundSetting(View view) {
        if (listView == null || listView.adapter == null) return null;
        View row = listView.findContainingItemView(view);
        UItem item = row == null ? null : listView.adapter.getItem(listView.getChildAdapterPosition(row));
        return item == null ? null : item.settingItem;
    }

    private RuntimeSettingsFactory factoryFor(CustomSetting setting) {
        CustomSetting.Factory<?> factory = setting.getFactory();
        return factory == null ? null : RuntimeSettingsFactory.forDefinition(factory, runtimeToken);
    }

    private void handleCustomClick(CustomSetting setting, UItem item, View view) {
        RuntimeSettingsFactory factory = factoryFor(setting);
        if (setting.getFactory() != null && factory == null) return;
        if (setting.getCreateSubFragmentCallback() != null) {
            openNestedSettings(item == null ? null : item.text, setting, setting.getCreateSubFragmentCallback());
        } else if (factory != null) {
            factory.onClick(plugin, item, view);
        } else if (setting.getOnClickCallback() != null) {
            try {
                runPluginCallback(setting.getOnClickCallback(), view);
            } catch (Exception e) {
                FileLog.e("nimarko: CustomSetting.onClickCallback threw", e);
            }
        }
    }

    private boolean isCurrentActionSetting(SettingItem setting) {
        if (settingsUiDestroyed || !isExactRuntimeCurrent() || !runtimeToken.equals(setting.runtimeToken)) return false;
        List<SettingItem> current = settingsUiSource.getDefinitions();
        if (current == null || !current.contains(setting)) return false;
        if (!(setting instanceof CustomSetting)) return true;
        CustomSetting custom = (CustomSetting) setting;
        return custom.getFactory() == null || factoryFor(custom) != null;
    }

    private void openNestedSettings(CharSequence text, SettingItem setting, PyObject callback) {
        final WeakReference<PluginSettingsActivity> owner = new WeakReference<>(this);
        final WeakReference<View> ownerView = new WeakReference<>(fragmentView);
        final String title = !TextUtils.isEmpty(text) ? text.toString()
                : customTitle != null ? customTitle : plugin.getName();
        final String alias = setting.linkAlias;
        final String prefix = TextUtils.isEmpty(alias) ? settingsLinkPrefix
                : TextUtils.isEmpty(settingsLinkPrefix) ? alias : settingsLinkPrefix + ":" + alias;
        final Plugin target = plugin;
        final PluginsController.PluginRuntimeToken token = runtimeToken;
        Utilities.pluginsQueue.postRunnable(() -> {
            if (!canOpenNestedSettings(owner, ownerView, setting)) return;
            try {
                List<SettingItem> items = invokePluginCallback(target, token, callback,
                        result -> parseSettingsResult(result, token), null);
                if (items == null || items.isEmpty()) return;
                AndroidUtilities.runOnUIThread(() -> {
                    PluginSettingsActivity screen = owner.get();
                    if (screen != null && screen.fragmentView == ownerView.get() && screen.isSettingsUiActive()
                            && screen.isCurrentActionSetting(setting) && screen.getParentActivity() != null) {
                        PluginSettingsActivity sub =
                                new com.exteragram.messenger.plugins.ui.PluginSettingsActivity(target, title, items, callback);
                        screen.presentFragment(sub.setSettingsLinkPrefix(prefix));
                    }
                });
            } catch (Throwable t) {
                FileLog.e("nimarko: plugin create_sub_fragment failed", t);
            }
        });
    }

    private static boolean canOpenNestedSettings(WeakReference<PluginSettingsActivity> owner,
                                                 WeakReference<View> ownerView, SettingItem setting) {
        PluginSettingsActivity screen = owner.get();
        return screen != null && ownerView.get() != null && ownerView.get() == screen.fragmentView
                && screen.isCurrentActionSetting(setting);
    }

    private boolean isRuntimeCurrentForUi() {
        if (settingsUiDestroyed || isFinished || plugin == null || fragmentView == null) return false;
        PluginsController controller = PluginsController.getInstance();
        return runtimeToken != null
                && controller.getPluginRuntimeTaskDecision(runtimeToken)
                        == PluginsController.RUNTIME_TASK_RUN;
    }

    private boolean isSettingsUiActive() {
        return isRuntimeCurrentForUi() && PluginUiRegistry.isFragmentUiActive(this);
    }

    private void onResetComplete(long operation, PluginsController.PluginSettingsUiResult result) {
        PluginsController controller = PluginsController.getInstance();
        if (operation != resetOperation) return;
        resetPending = false;
        if (!isSettingsUiActive()) return;
        if (resetItem != null) resetItem.setEnabled(true);
        refreshSettingsUi();
        if (resetRevision != controller.getPluginSettingsUiRevision(plugin.getId())) return;
        if (result == PluginsController.PluginSettingsUiResult.APPLIED) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info,
                    AndroidUtilities.replaceTags(LocaleController.formatString(
                            R.string.ResetPluginSettings, plugin.getName()))).show();
        } else if (result == PluginsController.PluginSettingsUiResult.FAILED) {
            BulletinFactory.of(this).createErrorBulletin(
                    LocaleController.getString(R.string.PluginCallbackError)).show();
        }
    }

    private void refreshChangedDefinitions() {
        if (listView != null && listView.adapter != null && isSettingsUiActive()
                && renderedDefinitions != settingsUiSource.getDefinitions()) {
            listView.adapter.update(true);
        }
    }

    private void refreshSettingsUi() {
        if (listView != null && listView.adapter != null) listView.adapter.update(true);
        if (resetItem != null) {
            resetItem.setEnabled(!resetPending);
            AndroidUtilities.updateViewVisibilityAnimated(resetItem,
                    PluginsController.getInstance().hasPluginSettingsPreferences(plugin.getId()), 0.5f, true);
        }
    }

    private void applySettingsUiEdit(String key, PluginsController.PluginSettingsUiEdit edit, Object value) {
        PendingSwitch pending = value instanceof Boolean checked ? new PendingSwitch(edit, checked) : null;
        if (pending != null) pendingSwitches.put(key, pending);
        PluginsController controller = PluginsController.getInstance();
        WeakReference<PluginSettingsActivity> owner = new WeakReference<>(this);
        controller.applyPluginSettingsUiEdit(edit, value, result -> {
            PluginSettingsActivity screen = owner.get();
            if (screen == null || pending != null && !screen.pendingSwitches.remove(key, pending)) return;
            if (!screen.isSettingsUiActive() || !controller.isPluginSettingsUiEditCurrent(edit)) return;
            screen.refreshSettingsUi();
            if (result == PluginsController.PluginSettingsUiResult.FAILED) {
                BulletinFactory.of(screen).createErrorBulletin(
                        LocaleController.getString(R.string.PluginCallbackError)).show();
            }
        });
    }
    @Override
    public boolean onLongClick(final UItem uItem, View view, int i, float f, float f2) {
        if (!isSettingsUiActive() || uItem == null || uItem.settingItem == null) return false;
        if (uItem.settingItem instanceof CustomSetting) {
            CustomSetting setting = (CustomSetting) uItem.settingItem;
            if (!isCurrentCustomSetting(view, setting)) return false;
            if (setting.getFactory() != null) {
                RuntimeSettingsFactory factory = factoryFor(setting);
                if (factory == null) return false;
                if (factory.isLegacy()) {
                    if (!TextUtils.isEmpty(setting.linkAlias)) return onSettingLongClick(setting, view);
                    if (setting.onLongClickCallback == null) return false;
                } else if (setting.onLongClickCallback != null) {
                    try {
                        runPluginCallback(setting.onLongClickCallback, view);
                    } catch (Exception error) { FileLog.e(error); }
                    return true;
                } else if (!TextUtils.isEmpty(setting.linkAlias)) {
                    return onSettingLongClick(setting, view);
                }
                factory.onLongClick(plugin, uItem, view);
                return true;
            }
        }
        return isCurrentActionSetting(uItem.settingItem) && onSettingLongClick(uItem.settingItem, view);
    }

    private boolean onSettingLongClick(SettingItem setting, View anchor) {
        if (!TextUtils.isEmpty(setting.linkAlias)) {
            anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, 1);
            ItemOptions.makeOptions(this, anchor).add(R.drawable.msg_copy, LocaleController.getString(R.string.CopyLink), () -> {
                String link = setting.getLink(this.plugin.getId(), this.settingsLinkPrefix);
                if (AndroidUtilities.addToClipboard(link)) {
                    BulletinFactory.of(this).createCopyBulletin(LocaleController.getString(R.string.LinkCopied)).show();
                }
            }).show();
            return true;
        }
        if (setting.onLongClickCallback != null) {
            try {
                runPluginCallback(setting.onLongClickCallback, anchor);
            } catch (Exception ignored) {}
            return true;
        }
        return false;
    }

    private void showStringInputDialog(UItem uItem, final View view, final String key) {
        if (getParentActivity() == null) return;

        InputSetting setting = (InputSetting) uItem.settingItem;
        final PluginsController.PluginSettingsUiEdit edit = PluginsController.getInstance()
                .capturePluginSettingsUiEdit(settingsUiSource, setting);
        if (edit == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
        builder.setTitle(uItem.text);

        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);

        if (setting.subtext != null) {
            TextView textView = new TextView(getContext());
            textView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
            textView.setTextSize(1, 16.0f);
            textView.setText(setting.subtext);
            layout.addView(textView, LayoutHelper.createLinear(-1, -2, 24.0f, 5.0f, 24.0f, 12.0f));
        }

        EditTextBoldCursor editText = new EditTextBoldCursor(getContext());
        editText.lineYFix = true;
        editText.setTextSize(1, 18.0f);
        editText.setText(PluginsController.getInstance().getPluginSettingString(this.plugin.getId(), key, setting.defaultValue));
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider()));
        editText.setHintColor(Theme.getColor(Theme.key_groupcreate_hintText, getResourceProvider()));
        editText.setHintText(LocaleController.getString(R.string.EnterValue));
        editText.setFocusable(true);
        editText.setInputType(147457);
        int activated = Theme.key_windowBackgroundWhiteInputFieldActivated;
        editText.setCursorColor(Theme.getColor(activated, getResourceProvider()));
        editText.setLineColors(
                Theme.getColor(Theme.key_windowBackgroundWhiteInputField, getResourceProvider()),
                Theme.getColor(activated, getResourceProvider()),
                Theme.getColor(Theme.key_text_RedRegular, getResourceProvider()));
        editText.setBackgroundDrawable(null);
        editText.setPadding(0, AndroidUtilities.dp(6.0f), 0, AndroidUtilities.dp(6.0f));
        layout.addView(editText, LayoutHelper.createLinear(-1, -2, 24.0f, 0.0f, 24.0f, 10.0f));

        builder.setView(layout);
        builder.setPositiveButton(LocaleController.getString(R.string.Done), (dialog, which) -> {
            String val = editText.getText().toString();
            if (isSettingsUiActive()) applySettingsUiEdit(key, edit, val);
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            editText.setSelection(editText.length());
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(dialog);
    }

    private void showSelectorDialog(UItem uItem, final View view, final String key) {
        if (getParentActivity() == null) return;

        SelectorSetting setting = (SelectorSetting) uItem.settingItem;
        final PluginsController.PluginSettingsUiEdit edit = PluginsController.getInstance()
                .capturePluginSettingsUiEdit(settingsUiSource, setting);
        if (edit == null) return;
        final String[] displayedItems = edit.getSelectorItems();
        if (displayedItems == null || displayedItems.length == 0) return;
        final int selected = uItem.intValue >= 0 && uItem.intValue < displayedItems.length
                ? uItem.intValue : Math.max(0, Math.min(setting.defaultValue, displayedItems.length - 1));
        AtomicReference<AlertDialog> dialogRef = new AtomicReference<>();

        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);

        for (int i = 0; i < displayedItems.length; i++) {
            final int index = i;
            RadioColorCell cell = new RadioColorCell(getParentActivity());
            cell.setPadding(AndroidUtilities.dp(4.0f), 0, AndroidUtilities.dp(4.0f), 0);
            cell.setCheckColor(Theme.getColor(Theme.key_radioBackground), Theme.getColor(Theme.key_dialogRadioBackgroundChecked));
            cell.setTextAndValue(displayedItems[i], selected == i);
            cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
            layout.addView(cell);
            cell.setOnClickListener(v -> {
                if (dialogRef.get() != null) dialogRef.get().dismiss();
                if (isSettingsUiActive()) applySettingsUiEdit(key, edit, index);
            });
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity()).setTitle(uItem.text).setView(layout).setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        dialogRef.set(builder.create());
        showDialog(dialogRef.get());
    }

    private int getStableId(SettingItem settingItem) {
        if (settingItem instanceof SwitchSetting) return Objects.hash(PluginsConstants.Settings.TYPE_SWITCH, ((SwitchSetting) settingItem).key);
        if (settingItem instanceof InputSetting) return Objects.hash(PluginsConstants.Settings.TYPE_INPUT, ((InputSetting) settingItem).key);
        if (settingItem instanceof EditTextSetting) return Objects.hash("edit", ((EditTextSetting) settingItem).key);
        if (settingItem instanceof SelectorSetting) return Objects.hash(PluginsConstants.Settings.TYPE_SELECTOR, ((SelectorSetting) settingItem).key);
        if (settingItem instanceof HeaderSetting) return Objects.hash(PluginsConstants.Settings.TYPE_HEADER, ((HeaderSetting) settingItem).text);
        if (settingItem instanceof DividerSetting) return Objects.hash(PluginsConstants.Settings.TYPE_DIVIDER, ((DividerSetting) settingItem).text);
        if (settingItem instanceof TextSetting) return Objects.hash("text", ((TextSetting) settingItem).text);
        return settingItem.hashCode();
    }

}
