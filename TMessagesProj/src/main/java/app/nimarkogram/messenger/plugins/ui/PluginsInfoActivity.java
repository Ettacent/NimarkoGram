/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.ui;

import android.view.View;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.Cells.TextCheckCell;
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

        items.add(UItem.asCheck(PreferenceItem.COMPACT_VIEW.getId(),
                        LocaleController.getString(R.string.PluginsCompactView), R.drawable.msg_topics)
                .setChecked(AppConfig.pluginsCompactView)
                .setEnabled(AppConfig.pluginsEngine));

        UItem disableArt = UItem.asCheck(PreferenceItem.PLUGINS_DISABLE_ART_OPTS.getId(),
                        LocaleController.getString(R.string.PluginsDisableArt),
                        LocaleController.getString(R.string.PluginsDisableArtInfo),
                        true)
                .setChecked(AppConfig.pluginsDisableArtOpts)
                .setEnabled(AppConfig.pluginsEngine);
        items.add(disableArt);

        items.add(UItem.asCheck(PreferenceItem.SAFE_MODE.getId(),
                        LocaleController.getString(R.string.PluginsSafeMode), R.drawable.msg_secret)
                .setChecked(AppConfig.pluginsSafeMode));
        items.add(UItem.asShadow(AppConfig.pluginsSafeMode
                ? PluginCrashReports.safeModeExplanation()
                : LocaleController.getString(R.string.PluginsSafeModeInfo2)));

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

        if (view instanceof TextCheckCell) {
            TextCheckCell checkCell = (TextCheckCell) view;
            if (AppConfig.pluginsEngine || preferenceItem == PreferenceItem.SAFE_MODE) {
                switch (preferenceItem) {
                    case COMPACT_VIEW:
                        AppConfig.togglePluginsCompactView();
                        checkCell.setChecked(AppConfig.pluginsCompactView);
                        uItem.checked = AppConfig.pluginsCompactView;
                        NotificationCenter.getGlobalInstance()
                                .postNotificationName(NotificationCenter.reloadInterface);
                        break;
                    case PLUGINS_DISABLE_ART_OPTS:
                        AppConfig.setPluginsDisableArtOpts(!AppConfig.pluginsDisableArtOpts);
                        checkCell.setChecked(AppConfig.pluginsDisableArtOpts);
                        uItem.checked = AppConfig.pluginsDisableArtOpts;
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check,
                                LocaleController.getString(R.string.RestartRequired)).show();
                        break;
                    case SAFE_MODE:
                        AppConfig.togglePluginsSafeMode();
                        checkCell.setChecked(AppConfig.pluginsSafeMode);
                        uItem.checked = AppConfig.pluginsSafeMode;
                        PluginsController.getInstance().restart();
                        break;
                    default:
                        break;
                }
                this.listView.adapter.update(true);
                return;
            }
        }

        }
    }
