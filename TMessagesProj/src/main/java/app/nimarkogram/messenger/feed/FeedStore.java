// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.UserConfig;

import java.util.ArrayList;
import java.util.HashSet;

public final class FeedStore {
    public static final String PREFERENCE_KEY = "nm_channel_feed";

    private FeedStore() {}

    static FeedGroups load(UserConfig config) {
        ArrayList<FeedGroups.Group> groups = new ArrayList<>();
        String selected = "";
        long owner = config.getClientUserId();
        int loginTime = config.loginTime;
        if (owner != 0) {
            try {
                String value = config.getPreferences().getString(PREFERENCE_KEY, "");
                if (!value.isEmpty()) {
                    JSONObject data = new JSONObject(value);
                    if (data.optLong("user") == owner && data.optInt("loginTime", -1) == loginTime) {
                        selected = data.optString("selected");
                        JSONArray saved = data.getJSONArray("groups");
                        HashSet<String> ids = new HashSet<>();
                        for (int i = 0; i < Math.min(saved.length(), FeedGroups.MAX_GROUPS); i++) {
                            try {
                                JSONObject record = saved.getJSONObject(i);
                                JSONArray channels = record.getJSONArray("channels");
                                if (channels.length() > FeedGroups.MAX_SOURCES) {
                                    continue;
                                }
                                ArrayList<Long> peers = new ArrayList<>();
                                for (int j = 0; j < channels.length(); j++) {
                                    peers.add(channels.getLong(j));
                                }
                                FeedGroups.Group group = new FeedGroups.Group(record.getString("id"),
                                        record.getString("name"), peers);
                                if (ids.add(group.id)) {
                                    groups.add(group);
                                }
                            } catch (JSONException | IllegalArgumentException ignored) {
                            }
                        }
                    }
                }
            } catch (JSONException | IllegalArgumentException | ClassCastException ignored) {
            }
        }
        return new FeedGroups(groups, selected);
    }

    static boolean save(UserConfig config, FeedLifetime lifetime, FeedGroups state) {
        return save(config, lifetime, state, null, null);
    }

    static boolean save(UserConfig config, FeedLifetime lifetime, FeedGroups state,
                        java.util.function.Predicate<java.util.Set<Long>> visibleScope, Runnable beforeReload) {
        long owner = config.getClientUserId();
        int loginTime = config.loginTime;
        if (!lifetime.owns(UserConfig.selectedAccount, owner, loginTime)) {
            return false;
        }
        if (!write(config, owner, loginTime, state, lifetime)) return false;
        TimelineController.sourcesChanged(UserConfig.selectedAccount, visibleScope, beforeReload);
        return true;
    }

    static boolean removeChannel(UserConfig config, NativeFeedSources.AccessStamp owner, long peer) {
        FeedGroups previous = load(config);
        FeedGroups next = previous.withoutChannel(peer);
        return next != previous && write(config, owner.user(), owner.login(), next, null);
    }

    private static boolean write(UserConfig config, long owner, int loginTime, FeedGroups state, FeedLifetime lifetime) {
        SharedPreferences preferences = config.getPreferences();
        try {
            JSONArray records = new JSONArray();
            for (FeedGroups.Group group : state.groups) {
                records.put(new JSONObject().put("id", group.id).put("name", group.name)
                        .put("channels", new JSONArray(group.peers)));
            }
            JSONObject data = new JSONObject().put("user", owner).put("loginTime", loginTime)
                    .put("selected", state.selected).put("groups", records);
            if (config.getClientUserId() != owner || config.loginTime != loginTime
                    || lifetime != null && !lifetime.owns(UserConfig.selectedAccount, owner, loginTime)) {
                return false;
            }
            preferences.edit().putString(PREFERENCE_KEY, data.toString()).apply();
            return true;
        } catch (JSONException ignored) {
            return false;
        }
    }
}
