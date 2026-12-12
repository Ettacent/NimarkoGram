/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

public class NewsHints {

    private static final String ARCHIVE = "news_src_archive_answered", FOLDERS = "news_src_folders_answered",
        TRANSLATE = "news_tr_answered", PINCH = "news_pinch_done";

    private static SharedPreferences prefs(int account) {
        return MessagesController.getMainSettings(account);
    }

    private static String key(int account, String name) {
        return NewsSettings.Owner.capture(account).key(name);
    }

    public static boolean isArchiveAnswered(int account) {
        return prefs(account).getBoolean(key(account, ARCHIVE), false);
    }

    public static void setArchiveAnswered(int account) {
        if (!isArchiveAnswered(account)) prefs(account).edit().putBoolean(key(account, ARCHIVE), true).apply();
    }

    public static boolean isFoldersAnswered(int account) {
        return prefs(account).getBoolean(key(account, FOLDERS), false);
    }

    public static void setFoldersAnswered(int account) {
        if (!isFoldersAnswered(account)) prefs(account).edit().putBoolean(key(account, FOLDERS), true).apply();
    }

    public static boolean isTranslateAnswered(int account) {
        return prefs(account).getBoolean(key(account, TRANSLATE), false);
    }

    public static void setTranslateAnswered(int account) {
        if (!isTranslateAnswered(account)) prefs(account).edit().putBoolean(key(account, TRANSLATE), true).apply();
    }

    public static boolean isPinchHintDone(int account) {
        return prefs(account).getBoolean(key(account, PINCH), false);
    }

    public static void setPinchHintDone(int account) {
        prefs(account).edit().putBoolean(key(account, PINCH), true).apply();
    }

    public static void resetAll() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            prefs(a).edit().remove(key(a, ARCHIVE)).remove(key(a, FOLDERS)).remove(key(a, TRANSLATE)).remove(key(a, PINCH)).apply();
            final int account = a;
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated));
        }
    }
}
