/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.utils.folders;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.RectF;
import android.os.Build;
import android.view.ViewGroup;

import androidx.annotation.RequiresApi;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.FilterTabsView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.DownscaleScrollableNoiseSuppressor;
import org.telegram.ui.Components.blur3.capture.IBlur3Capture;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.nimarkogram.messenger.AppConfig;

public final class FoldersHelper {

    private FoldersHelper() {
    }

    public static boolean moveFoldersToBottom() {
        return false;
    }

    public static int getFloatingButtonsOffset(FilterTabsView filterTabsView) {
        return 0;
    }

    public static void setupFilterTabs(
            Context context,
            ViewGroup contentView,
            FilterTabsView filterTabsView,
            Theme.ResourcesProvider resourceProvider,
            BlurredBackgroundDrawableViewFactory iBlur3FactoryLiquidGlass,
            BlurredBackgroundDrawableViewFactory iBlur3FactoryFade,
            boolean inForwardMode
    ) {
    }

    @RequiresApi(Build.VERSION_CODES.S)
    public static void blur3_InvalidateBlur(
            DialogsActivity dialogsActivity,
            IBlur3Capture iBlur3Capture,
            RectF iBlur3PositionActionBar,
            RectF iBlur3PositionFolders,
            RectF iBlur3PositionMainTabs,
            ArrayList<RectF> iBlur3Positions,
            DownscaleScrollableNoiseSuppressor scrollableViewNoiseSuppressor
    ) {
    }

    public static void updateFoldersOffset(
            DialogsActivity dialogsActivity,
            boolean inForwardMode
    ) {
    }

    private static final Gson GSON = new Gson();
    private static final Object GROUPS_LOCK = new Object();

    public static final int COLOR_UNSET = 0;

    private static String styleKey(long owner, int folderId, String name) {
        return "nimarkoFolder." + owner + "." + folderId + "." + name;
    }

    private static int readStyle(int account, int folderId, String name) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || folderId < 0) return 0;
        UserConfig config = UserConfig.getInstance(account);
        long owner = config.getClientUserId();
        if (owner <= 0) return 0;
        return config.getPreferences().getInt(styleKey(owner, folderId, name), 0);
    }

    private static void writeStyle(int folderId, String name, int value) {
        int account = UserConfig.selectedAccount;
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || folderId < 0) return;
        UserConfig config = UserConfig.getInstance(account);
        long owner = config.getClientUserId();
        if (owner <= 0) return;
        String key = styleKey(owner, folderId, name);
        SharedPreferences.Editor edit = config.getPreferences().edit();
        if (value == 0) edit.remove(key);
        else edit.putInt(key, value);
        edit.apply();
    }

    public static void clearStyle(int account, int folderId) {
        if (folderId <= 0 || account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return;
        UserConfig config = UserConfig.getInstance(account);
        long owner = config.getClientUserId();
        if (owner <= 0) return;
        String color = styleKey(owner, folderId, "color");
        String badge = styleKey(owner, folderId, "badge");
        SharedPreferences prefs = config.getPreferences();
        GroupStore store = new GroupStore(prefs, owner);
        synchronized (GROUPS_LOCK) {
            SharedPreferences.Editor edit = null;
            if (prefs.contains(store.key)) {
                Map<String, List<Integer>> groups = store.read();
                boolean changed = false;
                for (var it = groups.values().iterator(); it.hasNext();) {
                    List<Integer> ids = it.next();
                    if (ids != null && ids.removeIf(id -> id != null && id == folderId)) {
                        if (ids.isEmpty()) it.remove();
                        changed = true;
                    }
                }
                if (changed) {
                    edit = prefs.edit();
                    store.put(edit, groups);
                }
            }
            if (prefs.contains(color) || prefs.contains(badge)) {
                if (edit == null) edit = prefs.edit();
                edit.remove(color).remove(badge);
            }
            if (edit != null) edit.apply();
        }
    }

    public static int getFolderColor(int folderId, int defaultColor) {
        int color = readStyle(UserConfig.selectedAccount, folderId, "color");
        return color == COLOR_UNSET ? defaultColor : color;
    }

    public static void setFolderColor(int folderId, int color) {
        writeStyle(folderId, "color", color);
    }

    public static boolean hasFolderColor(int folderId) {
        return getFolderColor(folderId, COLOR_UNSET) != COLOR_UNSET;
    }

    private static int badge(int account, int folderId) {
        int mode = readStyle(account, folderId, "badge");
        return mode == AppConfig.FOLDER_BADGE_DOT || mode == AppConfig.FOLDER_BADGE_HIDDEN
                ? mode : AppConfig.FOLDER_BADGE_NUMBER;
    }

    public static int getFolderBadgeMode(int folderId) {
        return badge(UserConfig.selectedAccount, folderId);
    }

    public static void setFolderBadgeMode(int folderId, int mode) {
        writeStyle(folderId, "badge", mode == AppConfig.FOLDER_BADGE_DOT || mode == AppConfig.FOLDER_BADGE_HIDDEN
                ? mode : AppConfig.FOLDER_BADGE_NUMBER);
    }

    public static int filterTabCounter(int folderId, int rawCount) {
        return filterTabCounter(UserConfig.selectedAccount, folderId, rawCount);
    }

    public static int filterTabCounter(int account, int folderId, int rawCount) {
        return AppConfig.tabsNoUnread || badge(account, folderId) != AppConfig.FOLDER_BADGE_NUMBER
                ? 0 : rawCount;
    }

    public static boolean shouldShowDot(int folderId, int rawCount) {
        if (AppConfig.tabsNoUnread) return false;
        if (rawCount <= 0) return false;
        return getFolderBadgeMode(folderId) == AppConfig.FOLDER_BADGE_DOT;
    }

    public static int nextFolderId(int accountNum, int currentId, int direction) {
        if (!AppConfig.folderSwipeEnabled) return currentId;
        if (direction == 0) return currentId;
        List<MessagesController.DialogFilter> filters =
                MessagesController.getInstance(accountNum).getDialogFilters();
        if (filters == null || filters.isEmpty()) return currentId;
        int n = filters.size();

        int idx = -1;
        for (int i = 0; i < n; i++) {
            if (filters.get(i).id == currentId || i == currentId) {
                idx = i; break;
            }
        }
        if (idx < 0) return currentId;
        int target = idx + (direction > 0 ? 1 : -1);
        if (target < 0 || target >= n) return currentId;
        return target;
    }

    private static final class GroupStore {
        final SharedPreferences prefs;
        final String key;

        GroupStore(SharedPreferences prefs, long owner) {
            this.prefs = prefs;
            key = "nimarkoFolder." + owner + ".groups";
        }

        Map<String, List<Integer>> read() {
            String json = prefs.getString(key, null);
            if (json == null || json.isEmpty()) return new LinkedHashMap<>();
            try {
                Map<String, List<Integer>> groups = GSON.fromJson(json,
                        new TypeToken<LinkedHashMap<String, List<Integer>>>() {}.getType());
                if (groups != null) return groups;
            } catch (RuntimeException ignored) {
            }
            return new LinkedHashMap<>();
        }

        void put(SharedPreferences.Editor edit, Map<String, List<Integer>> groups) {
            if (groups == null || groups.isEmpty()) edit.remove(key);
            else edit.putString(key, GSON.toJson(groups));
        }

        void save(Map<String, List<Integer>> groups) {
            SharedPreferences.Editor edit = prefs.edit();
            put(edit, groups);
            edit.apply();
        }
    }

    private static GroupStore selectedGroups() {
        int account = UserConfig.selectedAccount;
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return null;
        UserConfig config = UserConfig.getInstance(account);
        long owner = config.getClientUserId();
        return owner > 0 ? new GroupStore(config.getPreferences(), owner) : null;
    }

    public static Map<String, List<Integer>> getFolderGroups() {
        GroupStore store = selectedGroups();
        return store == null ? new LinkedHashMap<>() : store.read();
    }

    public static void setFolderGroups(Map<String, List<Integer>> groups) {
        GroupStore store = selectedGroups();
        synchronized (GROUPS_LOCK) {
            if (store != null) store.save(groups);
        }
    }

    public static void addFolderToGroup(String groupName, int folderId) {
        if (groupName == null || groupName.isEmpty()) return;
        GroupStore store = selectedGroups();
        if (store == null) return;
        synchronized (GROUPS_LOCK) {
            Map<String, List<Integer>> groups = store.read();
            List<Integer> ids = groups.computeIfAbsent(groupName, name -> new ArrayList<>());
            if (ids.contains(folderId)) return;
            ids.add(folderId);
            store.save(groups);
        }
    }

    public static void removeFolderFromGroup(String groupName, int folderId) {
        if (groupName == null || groupName.isEmpty()) return;
        GroupStore store = selectedGroups();
        if (store == null) return;
        synchronized (GROUPS_LOCK) {
            Map<String, List<Integer>> groups = store.read();
            List<Integer> ids = groups.get(groupName);
            if (ids == null || !ids.removeIf(id -> id != null && id == folderId)) return;
            if (ids.isEmpty()) groups.remove(groupName);
            store.save(groups);
        }
    }

    public static boolean isInGroup(int folderId) {
        Map<String, List<Integer>> groups = getFolderGroups();
        for (List<Integer> ids : groups.values()) {
            if (ids != null && ids.contains(folderId)) return true;
        }
        return false;
    }
}
