
/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences.folders.helpers;

import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;

import java.util.LinkedHashMap;

import app.nimarkogram.messenger.AppConfig;

public class FolderIconHelper {

    public static LinkedHashMap<String, Integer> folderIcons = new LinkedHashMap<>();

    static {
        folderIcons.put("🐱", R.drawable.filter_cat_solar);
        folderIcons.put("📕", R.drawable.filter_book_solar);
        folderIcons.put("💰", R.drawable.filter_money_solar);
        folderIcons.put("🎮", R.drawable.filter_game_solar);
        folderIcons.put("💡", R.drawable.filter_light_solar);
        folderIcons.put("👌", R.drawable.filter_like_solar);
        folderIcons.put("🎵", R.drawable.filter_note_solar);
        folderIcons.put("🎨", R.drawable.filter_palette_solar);
        folderIcons.put("✈", R.drawable.filter_travel_solar);
        folderIcons.put("⚽", R.drawable.filter_sport_solar);
        folderIcons.put("⭐", R.drawable.filter_favorite_solar);
        folderIcons.put("🎓", R.drawable.filter_study_solar);
        folderIcons.put("🛫", R.drawable.filter_airplane);
        folderIcons.put("👤", R.drawable.filter_private_solar);
        folderIcons.put("👥", R.drawable.filter_groups);
        folderIcons.put("💬", R.drawable.filter_all);
        folderIcons.put("✅", R.drawable.filter_unread);
        folderIcons.put("🤖", R.drawable.filter_bots_solar);
        folderIcons.put("👑", R.drawable.filter_crown);
        folderIcons.put("🌹", R.drawable.filter_flower_solar);
        folderIcons.put("🏠", R.drawable.filter_home_solar);
        folderIcons.put("❤", R.drawable.filter_love_solar);
        folderIcons.put("🎭", R.drawable.filter_mask_solar);
        folderIcons.put("🍸", R.drawable.filter_party_solar);
        folderIcons.put("📈", R.drawable.filter_trade_solar);
        folderIcons.put("💼", R.drawable.filter_work_solar);
        folderIcons.put("🔔", R.drawable.filter_unmuted_solar);
        folderIcons.put("📢", R.drawable.filter_channel);
        folderIcons.put("📁", R.drawable.filter_custom_solar);
        folderIcons.put("📋", R.drawable.filter_setup_solar);
    }

    public static String[] getEmoticonData(int filterFlags) {
        int types = filterFlags & MessagesController.DIALOG_FILTER_FLAG_ALL_CHATS;
        if (types == MessagesController.DIALOG_FILTER_FLAG_ALL_CHATS) {
            if ((filterFlags & MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_READ) != 0) {
                return new String[]{getString(R.string.FilterNameUnread), "✅"};
            }
            if ((filterFlags & MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_MUTED) != 0) {
                return new String[]{getString(R.string.FilterNameNonMuted), "🔔"};
            }
        } else if (types == MessagesController.DIALOG_FILTER_FLAG_CONTACTS
                || types == (MessagesController.DIALOG_FILTER_FLAG_CONTACTS | MessagesController.DIALOG_FILTER_FLAG_NON_CONTACTS)) {
            return new String[]{getString(R.string.FilterContacts), "👤"};
        } else if (types == MessagesController.DIALOG_FILTER_FLAG_NON_CONTACTS) {
            return new String[]{getString(R.string.FilterNonContacts), "👤"};
        } else if (types == MessagesController.DIALOG_FILTER_FLAG_GROUPS) {
            return new String[]{getString(R.string.FilterGroups), "👥"};
        } else if (types == MessagesController.DIALOG_FILTER_FLAG_BOTS) {
            return new String[]{getString(R.string.FilterBots), "🤖"};
        } else if (types == MessagesController.DIALOG_FILTER_FLAG_CHANNELS) {
            return new String[]{getString(R.string.FilterChannels), "📢"};
        }
        return new String[]{"", ""};
    }

    public static String resolveEmoticon(String emoji, int flags) {
        if (emoji == null || emoji.isEmpty()) {
            return getEmoticonData(flags)[1];
        }
        return emoji.replace("\uFE0F", "");
    }

    public static int getFolderIcon(MessagesController.DialogFilter filter) {
        return getTabIcon(filter.isDefault() ? "💬" : resolveEmoticon(filter.emoticon, filter.flags));
    }

    public static int getIconWidth() {
        return AndroidUtilities.dp(28);
    }

    public static int getPadding() {

        if (AppConfig.tabMode == AppConfig.TAB_TYPE_MIX) {
            return AndroidUtilities.dp(3);
        }
        return 0;
    }

    public static int getTotalIconWidth() {
        int result = 0;
        if (AppConfig.tabMode != AppConfig.TAB_TYPE_TEXT) {
            result = getIconWidth() + getPadding();
        }
        return result;
    }

    public static int getPaddingTabWidth() {
        return 24;
    }

    public static int getInternalPaddingTab() {
        return (int) 12.5f;
    }

    public static int getTabIcon(String emoji) {
        if (emoji != null) {
            var folderIcon = folderIcons.get(emoji.replace("\uFE0F", ""));
            if (folderIcon != null) {
                return folderIcon;
            }
        }
        return R.drawable.filter_custom_solar;
    }

}
