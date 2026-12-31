/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.ui.components;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;


import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.EditTextCell;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import app.nimarkogram.messenger.plugins.Plugin;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.models.EditTextSetting;
import app.nimarkogram.messenger.plugins.models.SettingItem;
import app.nimarkogram.messenger.plugins.ui.PluginUiRegistry;

@SuppressLint({"ViewConstructor"})
public class PluginEditTextCell extends EditTextCell
        implements PluginUiRegistry.RuntimeOwnedUi {
    private static final int SAVE_DEBOUNCE_MS = 750;
    private EditTextSetting currentSetting;
    private PluginsController.PluginRuntimeToken ownedRuntimeToken;
    private PluginsController.PluginSettingsUiSource settingsUiSource;
    private PluginsController.PluginSettingsUiEdit pendingEdit;
    private PluginsController.PluginSettingsUiEdit latestEdit;
    private Runnable pendingSaveRunnable;
    private WeakReference<Runnable> onEditRejected;
    private String pluginId;
    private final TextWatcher saveTextWatcher;

    private long boundResetRevision = -1;
    private long editedRevision = -1;
    public PluginEditTextCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context, null, true, false, -1, resourcesProvider);
        ThemeBind.backgroundColor(this, Theme.key_windowBackgroundWhite, resourcesProvider);
        TextWatcher textWatcher = new TextWatcher() {
            @Override
            public void afterTextChanged(Editable editable) {
            }

            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i2, int i3) {
            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i2, int i3) {
                PluginEditTextCell.this.scheduleSave();
            }
        };
        this.saveTextWatcher = textWatcher;
        this.editText.addTextChangedListener(textWatcher);
    }

    private void scheduleSave() {
        Runnable runnable = this.pendingSaveRunnable;
        if (runnable != null) {
            AndroidUtilities.cancelRunOnUIThread(runnable);
        }
        final PluginsController.PluginSettingsUiEdit edit = PluginsController.getInstance()
                .capturePluginSettingsUiEdit(settingsUiSource, currentSetting);
        pendingEdit = edit;
        latestEdit = edit;
        if (edit == null) {
            pendingSaveRunnable = null;
            return;
        }
        editedRevision = edit.getRevision();
        Runnable runnable2 = () -> onSaveDebounce(edit);
        this.pendingSaveRunnable = runnable2;
        AndroidUtilities.runOnUIThread(runnable2, SAVE_DEBOUNCE_MS);
    }

    private void onSaveDebounce(PluginsController.PluginSettingsUiEdit edit) {
        if (pendingEdit != edit) return;
        this.pendingSaveRunnable = null;
        pendingEdit = null;
        performSave(edit, editText.getText().toString());
    }

    public void setOnEditRejected(Runnable callback) {
        onEditRejected = new WeakReference<>(callback);
    }

    private void performSave(PluginsController.PluginSettingsUiEdit edit, String value) {
        PluginsController controller = PluginsController.getInstance();
        WeakReference<Runnable> owner = onEditRejected;
        controller.applyPluginSettingsUiEdit(edit, value, result -> {
            if (result != PluginsController.PluginSettingsUiResult.APPLIED) {
                Runnable rejected = owner == null ? null : owner.get();
                if (rejected != null) rejected.run();
                return;
            }
            if (latestEdit != edit) return;
            latestEdit = null;
            if (!isAttachedToWindow() || !controller.isPluginSettingsUiEditCurrent(edit)
                    || currentSetting == null || pluginId == null) return;
            String saved = controller.getPluginSettingString(pluginId, currentSetting.key, currentSetting.defaultValue);
            if (!TextUtils.equals(saved, editText.getText().toString())) {
                setWatchersEnabled(false);
        try {
                    setText(saved);
        } finally {
                    setWatchersEnabled(true);
                }
            }
        });
    }

    @Override
    protected void onFocusChanged(boolean z) {
        super.onFocusChanged(z);
        if (z) {
            return;
        }
        flushPendingSave();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        flushPendingSave();
    }

    private void flushPendingSave() {
        Runnable runnable = this.pendingSaveRunnable;
        if (runnable != null) {
            AndroidUtilities.cancelRunOnUIThread(runnable);
            this.pendingSaveRunnable.run();
            this.pendingSaveRunnable = null;
        }
    }

    private void dropPendingSave() {
        Runnable runnable = pendingSaveRunnable;
        pendingSaveRunnable = null;
        pendingEdit = null;
        latestEdit = null;
        if (runnable != null) {
            AndroidUtilities.cancelRunOnUIThread(runnable);
        }
    }

    @Override
    public void clearPluginUiReferences(
            PluginsController.PluginRuntimeToken runtimeToken) {
        if (ownedRuntimeToken == null
                || !ownedRuntimeToken.equals(runtimeToken)) {
            return;
        }
        dropPendingSave();
        currentSetting = null;
        pluginId = null;
        ownedRuntimeToken = null;
        settingsUiSource = null;
        onEditRejected = null;
        boundResetRevision = editedRevision = -1;
    }

    public void bind(String pId, EditTextSetting editTextSetting) {
        bind(pId, editTextSetting, null);
    }

    public void bind(String pId, EditTextSetting editTextSetting,
            PluginsController.PluginSettingsUiSource source) {
        if (editTextSetting == null) return;
        PluginsController controller = PluginsController.getInstance();
        PluginsController.PluginRuntimeToken newToken =
                editTextSetting.runtimeToken;
        PluginsController.PluginSettingsUiSource nextSource = source != null ? source
                : controller.createPluginSettingsUiSource(pId, newToken,
                        Collections.singletonList(editTextSetting), null);
        if (!Objects.equals(ownedRuntimeToken, newToken)) {
            PluginsController.PluginRuntimeToken oldToken =
                    ownedRuntimeToken;
            if (oldToken != null) {
                PluginUiRegistry.unregisterRuntimeOwnedUi(
                        oldToken, this);
            }
            dropPendingSave();
            currentSetting = null;
            pluginId = null;
            boundResetRevision = editedRevision = -1;
            ownedRuntimeToken = newToken;
            if (newToken == null
                    || !PluginUiRegistry.registerRuntimeOwnedUi(
                            newToken, this)) {
                clearPluginUiReferences(newToken);
                return;
            }
        }
        EditTextSetting oldSetting = this.currentSetting;
        boolean sameSetting = oldSetting != null && TextUtils.equals(oldSetting.key, editTextSetting.key)
                && TextUtils.equals(pluginId, pId) && (settingsUiSource == nextSource || source == null);
        if (!sameSetting) {
            flushPendingSave();
            editedRevision = -1;
            latestEdit = null;
        }
        boolean nestedEdit = onEditRejected != null;
        onEditRejected = null;
        this.pluginId = pId;
        this.currentSetting = editTextSetting;
        this.settingsUiSource = nextSource;
        long revision = controller.getPluginSettingsUiRevision(pId);
        long completedReset = controller.getCompletedPluginSettingsUiResetRevision(pId);
        if (pendingEdit != null && !controller.isPluginSettingsUiEditCurrent(pendingEdit)) dropPendingSave();
        boolean preserveInput = sameSetting && latestEdit != null
                && (boundResetRevision == completedReset || editedRevision == revision);
        boundResetRevision = completedReset;
        setWatchersEnabled(false);
        if (!sameSetting || oldSetting.multiline != editTextSetting.multiline) {
            setMultiline(editTextSetting.multiline);
        }
        int inputType = (editTextSetting.multiline ? 131072 : 0) | 573441;
        if (this.editText.getInputType() != inputType) {
            this.editText.setInputType(inputType);
        }
        int maxLen = editTextSetting.maxLength;
        if (maxLen > 0) {
            setShowLimitWhenNear(maxLen / Math.min(maxLen, 4));
        } else {
            setShowLimitWhenNear(-1);
        }
        ArrayList<InputFilter> arrayList = new ArrayList<>();
        InputFilter inputFilterCreateInputFilter = createInputFilter(editTextSetting.mask);
        if (inputFilterCreateInputFilter != null) {
            arrayList.add(inputFilterCreateInputFilter);
        }
        if (!editTextSetting.multiline) {
            arrayList.add((text, start, end, dest, dstart, dend) ->
                    TextUtils.indexOf(text, '\n', start, end) < 0 && TextUtils.indexOf(text, '\r', start, end) < 0
                            ? null : text.subSequence(start, end).toString().replace("\r", "").replace("\n", ""));
        }
        if (editTextSetting.maxLength > 0) {
            arrayList.add(new InputFilter.LengthFilter(editTextSetting.maxLength));
        }
        if (!arrayList.isEmpty()) {
            this.editText.setFilters(arrayList.toArray(new InputFilter[0]));
        } else {
            this.editText.setFilters(new InputFilter[0]);
        }

        this.editText.setHint(editTextSetting.hint);
        if (sameSetting && pendingEdit != null) {
            if (oldSetting.maxLength != editTextSetting.maxLength
                    || oldSetting.multiline != editTextSetting.multiline
                    || !TextUtils.equals(oldSetting.mask, editTextSetting.mask)) {
                setText(editText.getText().toString());
            }
            setWatchersEnabled(true);
            return;
        }
        String pluginSettingString = PluginsController.getInstance().getPluginSettingString(pId, editTextSetting.key, editTextSetting.defaultValue);
        if (!TextUtils.equals(pluginSettingString, this.editText.getText().toString())) {
            if (preserveInput && (editText.hasFocus()
                    || nestedEdit && controller.isPluginSettingsUiEditCurrent(latestEdit))) {
                setWatchersEnabled(true);
                return;
            }
            setText(pluginSettingString);
        }
        setWatchersEnabled(true);
    }

    private void setWatchersEnabled(boolean z) {
        if (z) {
            this.editText.removeTextChangedListener(this.saveTextWatcher);
            this.editText.addTextChangedListener(this.saveTextWatcher);
        } else {
            this.editText.removeTextChangedListener(this.saveTextWatcher);
        }
    }

    public void setMultiline(boolean z) {
        editText.setSingleLine(!z);
        editText.setMaxLines(z ? 5 : 1);
    }

    public static class Factory extends UItem.UItemFactory {
        static {
            UItem.UItemFactory.setup(new Factory());
        }

        @Override
        public boolean isClickable() {
            return false;
        }

        @Override
        public PluginEditTextCell createView(Context context, org.telegram.ui.Components.RecyclerListView listView, int i, int i2, Theme.ResourcesProvider resourcesProvider) {
            return new PluginEditTextCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem uItem, boolean z, UniversalAdapter universalAdapter, UniversalRecyclerView universalRecyclerView) {
            if (view instanceof PluginEditTextCell) {
                PluginEditTextCell pluginEditTextCell = (PluginEditTextCell) view;
                SettingItem settingItem = uItem.settingItem;
                if (settingItem instanceof EditTextSetting) {
                    EditTextSetting editTextSetting = (EditTextSetting) settingItem;
                    Plugin plugin = uItem.plugin;
                    if (plugin != null) {
                        PluginsController.PluginSettingsUiSource source = uItem.object instanceof PluginsController.PluginSettingsUiSource
                                ? (PluginsController.PluginSettingsUiSource) uItem.object : null;
                        pluginEditTextCell.bind(plugin.getId(), editTextSetting, source);
                        pluginEditTextCell.setDivider(z);
                    }
                }
            }
        }

        public static UItem as(Plugin plugin, EditTextSetting editTextSetting) {
            return as(plugin, editTextSetting, null);
        }

        public static UItem as(Plugin plugin, EditTextSetting editTextSetting,
                PluginsController.PluginSettingsUiSource source) {
            UItem uItemOfFactory = UItem.ofFactory(Factory.class);
            uItemOfFactory.plugin = plugin;
            uItemOfFactory.settingItem = editTextSetting;
            uItemOfFactory.object = source;
            return uItemOfFactory;
        }
    }

    private InputFilter createInputFilter(String mask) {
        if (TextUtils.isEmpty(mask)) {
            return null;
        }
        try {
            final Pattern pattern = Pattern.compile(mask);
            return (charSequence, i, i2, spanned, i3, i4) -> checkPattern(pattern, charSequence, i, i2);
        } catch (PatternSyntaxException e) {
            FileLog.e("Invalid mask for EditText: " + mask, e);
            return null;
        }
    }

    private static CharSequence checkPattern(Pattern pattern, CharSequence charSequence, int i, int i2) {
        StringBuilder sb = new StringBuilder(i2 - i);
        boolean mismatch = true;
        while (i < i2) {
            int end = i + 1;
            if (end < i2 && Character.isSurrogatePair(charSequence.charAt(i), charSequence.charAt(end))) end++;
            if (pattern.matcher(charSequence.subSequence(i, end)).matches()) {
                sb.append(charSequence, i, end);
            } else {
                mismatch = false;
            }
            i = end;
        }
        if (mismatch) {
            return null;
        }
        return sb.toString();
    }
}
