/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import static app.nimarkogram.messenger.preferences.MainPreferencesActivity.*;
import static org.telegram.messenger.LocaleController.getString;

import android.view.View;

import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.R;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;

import app.nimarkogram.messenger.AppConfig;

public final class AboutPreferencesActivity extends BasePreferencesActivity {
    @Override
    public String getTitle() {
        return getString(R.string.NM_About);
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(AppConfig.APP_NAME));
        if (!BuildConfig.NIMARKO_PLAY) {
            items.add(category(this, ID_UPDATES, IconBackgroundColors.BLUE, R.drawable.msg_info_solar,
                    R.string.UP_CheckForUpdates, R.string.NM_SettingsSummaryUpdates, "nimarko_updates"));
        }
        items.add(category(this, ID_SOURCE_CODE, IconBackgroundColors.BLUE_DEEP, R.drawable.msg_link_2_solar,
                R.string.NM_HUB_SourceCode, R.string.NM_SettingsSummarySource, "nimarko_source_code"));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.NM_Maintenance)));
        items.add(category(this, ID_DEBUG, IconBackgroundColors.GRAY, R.drawable.msg_log_solar,
                R.string.NM_SettingsAdvanced, R.string.NM_SettingsSummaryAdvanced, "nimarko_debug"));
        items.add(category(this, ID_RESTART, IconBackgroundColors.ORANGE_DEEP, R.drawable.msg_retry_solar,
                R.string.NM_HUB_Restart, R.string.NM_SettingsSummaryRestart, "nimarko_restart"));
        items.add(UItem.asShadow(null));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_DEBUG) {
            presentFragment(new DebugPreferencesActivity());
        } else {
            openAction(this, item.id);
        }
    }
}
