/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.ui;

import android.view.View;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.utils.PluginCrashReports;
import app.nimarkogram.messenger.preferences.BasePreferencesActivity;

public class PluginsInfoActivity extends BasePreferencesActivity {

    public enum PreferenceItem {
        COMPACT_VIEW,
        SAFE_MODE,
        PLUGINS_DISABLE_ART_OPTS,
        DOCUMENTATION;

        public int getId() {
            return ordinal() + 1;
        }
    }

    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.PluginsEngine);
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.Settings)));

        items.add(SettingsHelper.asSwitchCG(PreferenceItem.COMPACT_VIEW.getId(),
                        LocaleController.getString(R.string.PluginsCompactView),
                        LocaleController.getString(R.string.NM_CP_PluginsCompact))
                .setChecked(AppConfig.pluginsCompactView)
                .setEnabled(AppConfig.pluginsEngine));
        items.add(SettingsHelper.asSwitchCG(PreferenceItem.PLUGINS_DISABLE_ART_OPTS.getId(),
                        LocaleController.getString(R.string.PluginsDisableArt),
                        LocaleController.getString(R.string.PluginsDisableArtInfo))
                .setChecked(AppConfig.pluginsDisableArtOpts)
                .setEnabled(AppConfig.pluginsEngine));
        items.add(SettingsHelper.asSwitchCG(PreferenceItem.SAFE_MODE.getId(),
                        LocaleController.getString(R.string.PluginsSafeMode),
                        LocaleController.getString(R.string.PluginsSafeModeInfo2))
                .setChecked(AppConfig.pluginsSafeMode));
        items.add(UItem.asShadow(AppConfig.pluginsSafeMode ? PluginCrashReports.safeModeExplanation() : null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.Links)));

        items.add(UItem.asButton(PreferenceItem.DOCUMENTATION.getId(), R.drawable.msg_openin,
                LocaleController.getString(R.string.PluginsDocumentation)));
    }

    @Override
    public void onClick(UItem uItem, View view, int position, float x, float y) {
        int id = uItem.id;
        if (id <= 0 || id > PreferenceItem.values().length) {
            return;
        }
        PreferenceItem preferenceItem = PreferenceItem.values()[id - 1];

        if (preferenceItem == PreferenceItem.DOCUMENTATION) {
            if (getParentActivity() != null) {
                String language = LocaleController.getInstance().getCurrentLocale().getLanguage();
                Browser.openUrl(getParentActivity(), "ru".equals(language)
                        ? "https://docs.nimarko.org/" : "https://docs.nimarko.org/en/");
            }
            return;
        }

        if (!AppConfig.pluginsEngine && preferenceItem != PreferenceItem.SAFE_MODE) return;
        switch (preferenceItem) {
            case COMPACT_VIEW:
                AppConfig.togglePluginsCompactView();
                SettingsHelper.updateCheckState(uItem, view, AppConfig.pluginsCompactView);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
                break;
            case PLUGINS_DISABLE_ART_OPTS:
                AppConfig.setPluginsDisableArtOpts(!AppConfig.pluginsDisableArtOpts);
                SettingsHelper.updateCheckState(uItem, view, AppConfig.pluginsDisableArtOpts);
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check,
                        LocaleController.getString(R.string.RestartRequired)).show();
                break;
            case SAFE_MODE:
                AppConfig.togglePluginsSafeMode();
                SettingsHelper.updateCheckState(uItem, view, AppConfig.pluginsSafeMode);
                PluginsController.getInstance().restart();
                break;
            default:
                return;
        }
        if (listView != null && listView.adapter != null) listView.adapter.update(true);
    }
}
