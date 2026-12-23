/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils.ui;

import androidx.core.util.Pair;

import org.telegram.messenger.AndroidUtilities;
import app.nimarkogram.messenger.preferences.folders.helpers.FolderIconHelper;

import java.util.LinkedHashMap;

public abstract class FolderIcons {

    public static final LinkedHashMap<String, Integer> folderIcons = new LinkedHashMap<>(FolderIconHelper.folderIcons);

    public static Pair<String, String> getEmoticonFromFlags(int flags) {
        String[] result = FolderIconHelper.getEmoticonData(flags);
        return Pair.create(result[0], result[1]);
    }

    public static int getIconWidth() {
        return AndroidUtilities.dp(24.0f);
    }

    public static int getPadding() {
        
        return AndroidUtilities.dp(4.0f);
    }

    public static int getPaddingTab() {
        return AndroidUtilities.dp(24.0f);
    }

    public static int getTabIcon(String emoticon) {
        Integer icon = emoticon == null ? null : folderIcons.get(emoticon);
        if (icon == null && emoticon != null) {
            icon = folderIcons.get(emoticon.replace("\uFE0F", ""));
        }
        return icon != null ? icon : org.telegram.messenger.R.drawable.filter_custom_solar;
    }

    public static int getTotalIconWidth() {
        
        return getIconWidth() + getPadding();
    }
}
