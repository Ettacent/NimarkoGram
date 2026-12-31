/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import android.view.View;

import java.util.ArrayList;

import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import app.nimarkogram.messenger.AppConfig;

public class RecentEmojisStickersPreferencesActivity extends BasePreferencesActivity {
    private static final int ID_EMOJI_SLIDER = 1;
    private static final int ID_STICKERS_SLIDER = 2;

    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.NM_CH_RecentEmojisStickers);
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.Emoji)));
        items.add(
                UItem.asIntSlideView(
                        ID_EMOJI_SLIDER,
                        25,
                        AppConfig.recentEmojisAmplifier,
                        80,
                        String::valueOf,
                        AppConfig::setRecentEmojisAmplifier
                ).setId(ID_EMOJI_SLIDER)
        );
        items.add(UItem.asShadow(LocaleController.getString(R.string.NM_SettingsDesc_RecentEmoji)));

        items.add(UItem.asHeader(LocaleController.getString(R.string.AccDescrStickers)));
        items.add(
                UItem.asIntSlideView(
                        ID_STICKERS_SLIDER,
                        10,
                        AppConfig.recentStickersAmplifier,
                        50,
                        String::valueOf,
                        AppConfig::setRecentStickersAmplifier
                ).setId(ID_STICKERS_SLIDER)
        );
        items.add(UItem.asShadow(LocaleController.getString(R.string.NM_SettingsDesc_RecentStickers)));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
    }

    @Override
    public void onPause() {
        super.onPause();
        notifyReload();
    }

    @Override
    public boolean onFragmentCreate() {
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        notifyReload();
        super.onFragmentDestroy();
    }

    private int appliedEmojis = AppConfig.recentEmojisAmplifier;
    private int appliedStickers = AppConfig.recentStickersAmplifier;

    private void notifyReload() {
        if (appliedEmojis != AppConfig.recentEmojisAmplifier) {
            appliedEmojis = AppConfig.recentEmojisAmplifier;
            Emoji.sortEmoji();
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.emojiLoaded, Emoji.RECENT_CHANGED);
        }
        if (appliedStickers != AppConfig.recentStickersAmplifier) {
            appliedStickers = AppConfig.recentStickersAmplifier;
            getNotificationCenter().postNotificationName(
                    NotificationCenter.recentDocumentsDidLoad, false, MediaDataController.TYPE_IMAGE);
        }
    }
}
