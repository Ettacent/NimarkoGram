// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import android.text.TextUtils;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.UserConfig;
import java.util.Set;
import java.util.TreeSet;

final class FeedViewportCheckpoint {
    private static final String KEY = "nm_feed_viewports_v1";

    private FeedViewportCheckpoint() {}

    private static JSONObject owned(UserConfig user) throws JSONException {
        try {
            String encoded = user.getPreferences().getString(KEY, "");
            if (encoded != null && !encoded.isEmpty()) {
                JSONObject saved = new JSONObject(encoded);
                if (saved.getLong("uid") == user.getClientUserId() && saved.getInt("login") == user.loginTime
                        && saved.optJSONObject("categories") != null) return saved;
            }
        } catch (ClassCastException | JSONException ignored) {
        }
        return new JSONObject().put("uid", user.getClientUserId()).put("login", user.loginTime)
                .put("categories", new JSONObject());
    }

    private static String scope(Set<Long> channels) {
        return TextUtils.join(",", new TreeSet<>(channels));
    }

    static TimelineController.SavedScrollPosition read(UserConfig user, String category, Set<Long> channels) {
        if (user.getClientUserId() == 0 || TextUtils.isEmpty(category) || channels.isEmpty()) return null;
        try {
            JSONObject entry = owned(user).getJSONObject("categories").optJSONObject(category);
            if (entry == null) return null;
            long dialog = entry.getLong("dialog");
            Set<String> previous = new java.util.HashSet<>(java.util.Arrays.asList(entry.getString("channels").split(",")));
            if (!previous.contains(Long.toString(dialog))) return null;
            for (long channel : channels) if (!previous.contains(Long.toString(channel))) return null;
            int mid = Math.toIntExact(entry.getLong("mid"));
            int top = Math.toIntExact(entry.getLong("top"));
            if (mid <= 0 || !channels.contains(dialog)) return null;
            return new TimelineController.SavedScrollPosition(dialog, mid, top);
        } catch (JSONException | ArithmeticException ignored) {
            return null;
        }
    }

    static void save(UserConfig user, String category, Set<Long> channels, TimelineController.SavedScrollPosition anchor) {
        if (user.getClientUserId() == 0 || TextUtils.isEmpty(category) || anchor.messageId <= 0
                || !channels.contains(anchor.dialogId)) return;
        try {
            JSONObject saved = owned(user);
            JSONObject categories = saved.getJSONObject("categories");
            String scope = scope(channels);
            JSONObject old = categories.optJSONObject(category);
            if (old != null && old.optLong("dialog") == anchor.dialogId && old.optInt("mid") == anchor.messageId
                    && old.optInt("top") == anchor.offsetTop && scope.equals(old.optString("channels"))) return;
            categories.remove(category);
            while (categories.length() >= FeedGroups.MAX_GROUPS) categories.remove(categories.keys().next());
            categories.put(category, new JSONObject().put("channels", scope).put("dialog", anchor.dialogId)
                    .put("mid", anchor.messageId).put("top", anchor.offsetTop));
            user.getPreferences().edit().putString(KEY, saved.toString()).apply();
        } catch (JSONException ignored) {
        }
    }
}
