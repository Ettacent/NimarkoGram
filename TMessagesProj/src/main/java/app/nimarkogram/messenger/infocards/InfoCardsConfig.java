/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import java.util.Locale;
import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class InfoCardsConfig {

    public static final int SIDE_RIGHT = 0;
    public static final int SIDE_LEFT = 1;
    private static final String PREFS_NAME = "nm_pillstack";

    private static volatile SharedPreferences cached;

    public static SharedPreferences prefs() {
        SharedPreferences p = cached;
        if (p == null) {
            synchronized (InfoCardsConfig.class) {
                p = cached;
                if (p == null) {
                    p = ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                    cached = p;
                }
            }
        }
        return p;
    }

    public static boolean isEnabled() {
        return prefs().getBoolean("enabled", false);
    }

    public static void setEnabled(boolean v) {
        prefs().edit().putBoolean("enabled", v).apply();
        if (v) {
            InfoCardRates.prefetch();
        }
        notifyLayoutChanged();
    }

    public static int getSide() {
        int side = prefs().getInt("side", LocaleController.isRTL ? SIDE_LEFT : SIDE_RIGHT);
        return side == SIDE_LEFT ? SIDE_LEFT : SIDE_RIGHT;
    }

    public static boolean isOnLeft() {
        return getSide() == SIDE_LEFT;
    }

    public static void setSide(int side) {
        side = side == SIDE_LEFT ? SIDE_LEFT : SIDE_RIGHT;
        int previous = getSide();
        SharedPreferences p = prefs();
        if (!p.contains("side") || p.getInt("side", SIDE_RIGHT) != side) {
            p.edit().putInt("side", side).apply();
        }
        if (previous != side) {
            notifyLayoutChanged();
        }
    }

    private static List<Integer> defaultActive() {
        ArrayList<Integer> out = new ArrayList<>();
        for (InfoCardRegistry.CardInfo info : InfoCardRegistry.all()) out.add(info.id);
        return out;
    }

    public static List<Integer> getActiveCards() {
        return reconcileLayout(null, null, false, 0)[0];
    }

    public static List<Integer> getHiddenCards() {
        return reconcileLayout(null, null, false, 0)[1];
    }

    public static void setLayout(List<Integer> active, List<Integer> hidden) {
        reconcileLayout(active, hidden, true, 0);
        notifyLayoutChanged();
    }

    public static void onUserCardDefinitionsChanged(int created) {
        reconcileLayout(null, null, false, created);
        notifyLayoutChanged();
    }

    @SuppressWarnings("unchecked")
    private static synchronized List<Integer>[] reconcileLayout(List<Integer> requestedActive,
                                                                  List<Integer> requestedHidden,
                                                                  boolean forcePersist, int created) {
        List<Integer> known = defaultActive();
        boolean configured = requestedActive != null
                || prefs().getBoolean("layoutCustomized", false)
                || prefs().contains("activePills");
        List<Integer> rawActive = requestedActive != null
                ? requestedActive : parseList(prefs().getString("activePills", null));
        List<Integer> rawHidden = requestedHidden != null
                ? requestedHidden : parseList(prefs().getString("hiddenPills", ""));
        LinkedHashSet<Integer> active = new LinkedHashSet<>();
        LinkedHashSet<Integer> hidden = new LinkedHashSet<>();
        if (!configured) {
            active.addAll(known);
        } else {
            for (Integer id : rawActive) if (known.contains(id)) active.add(id);
            for (Integer id : rawHidden) if (known.contains(id) && !active.contains(id)) hidden.add(id);
            if (created != 0 && known.contains(created)) {
                hidden.remove(created);
                active.add(created);
            }
            for (Integer id : known) if (!active.contains(id) && !hidden.contains(id)) hidden.add(id);
            if (active.isEmpty() && !known.isEmpty()) {
                Integer first = known.get(0);
                hidden.remove(first);
                active.add(first);
            }
        }
        ArrayList<Integer> outActive = new ArrayList<>(active);
        ArrayList<Integer> outHidden = new ArrayList<>(hidden);
        if (!InfoCardRegistry.canPersistLayout()) return new List[]{outActive, outHidden};
        int selected = prefs().getInt("lastActivePillId", -1);
        if (selected >= 0 && !active.contains(selected)) {
            prefs().edit().putInt("lastActivePillId", outActive.isEmpty() ? -1 : outActive.get(0)).apply();
        }
        String activeString = serializeList(outActive);
        String hiddenString = serializeList(outHidden);
        if (configured && (forcePersist || !activeString.equals(prefs().getString("activePills", null))
                || !hiddenString.equals(prefs().getString("hiddenPills", "")))) {
            prefs().edit().putString("activePills", activeString)
                    .putString("hiddenPills", hiddenString)
                    .putBoolean("layoutCustomized", true).apply();
        }
        return new List[]{outActive, outHidden};
    }

    public static boolean isCardActive(int id) {
        return getActiveCards().contains(id);
    }

    public static String getTargetCurrency(int pillId) {
        return normalizeTargetCurrency(pillId, prefs().getString("ccy_" + pillId, "AUTO"));
    }

    public static void setTargetCurrency(int pillId, String ccy) {
        prefs().edit().putString("ccy_" + pillId, normalizeTargetCurrency(pillId, ccy)).apply();
        notifySettingsChanged(pillId);
    }
    public static boolean isTargetCurrencyAllowed(int pillId, String ccy) {
        return pillId != InfoCardType.USD.id || !"USD".equalsIgnoreCase(ccy == null ? "" : ccy.trim());
    }
    private static String normalizeTargetCurrency(int pillId, String ccy) {
        if (ccy == null || !isTargetCurrencyAllowed(pillId, ccy)) return "AUTO";
        return ccy.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isInfiniteScrolling() {
        return prefs().getBoolean("infiniteScrolling", true);
    }

    public static void setInfiniteScrolling(boolean v) {
        prefs().edit().putBoolean("infiniteScrolling", v).apply();
    }

    public static boolean isAutoScroll() {
        return prefs().getBoolean("autoScroll", false);
    }

    public static void setAutoScroll(boolean v) {
        prefs().edit().putBoolean("autoScroll", v).apply();
    }

    public static final int COLOR_MODE_CUSTOM = 0;
    public static final int COLOR_MODE_THEME = 1;

    public static int getColorMode() {
        int mode = prefs().getInt("colorMode", COLOR_MODE_CUSTOM);
        return mode == COLOR_MODE_THEME ? COLOR_MODE_THEME : COLOR_MODE_CUSTOM;
    }

    public static void setColorMode(int mode) {
        prefs().edit().putInt("colorMode", mode == COLOR_MODE_THEME ? COLOR_MODE_THEME : COLOR_MODE_CUSTOM).apply();
        notifyColorModeChanged();
    }

    public static int getLastActiveCardId() {
        return prefs().getInt("lastActivePillId", -1);
    }

    public static void setLastActiveCardId(int id) {
        prefs().edit().putInt("lastActivePillId", id).apply();
    }

    public static boolean useCurrentLocation() {
        return prefs().getBoolean("weatherUseCurrentLocation", true);
    }

    public static void setUseCurrentLocation(boolean v) {
        prefs().edit().putBoolean("weatherUseCurrentLocation", v).apply();
        notifySettingsChanged(InfoCardType.WEATHER.id);
    }

    public static String getCustomWeatherLocation() {
        return prefs().getString("weatherCustomLocation", null);
    }

    public static String getCustomWeatherAddress() {
        return prefs().getString("weatherCustomAddress", null);
    }

    public static void setCustomWeather(String locationJson, String address) {
        prefs().edit()
                .putString("weatherCustomLocation", locationJson)
                .putString("weatherCustomAddress", address)
                .apply();
        notifySettingsChanged(InfoCardType.WEATHER.id);
    }

    private static boolean custom(int id) {
        return id >= app.nimarkogram.messenger.infocards.custom.UserCards.FIRST_ID;
    }

    public static String portableLayout(String value) {
        List<Integer> ids = parseList(value);
        ids.removeIf(InfoCardsConfig::custom);
        return serializeList(ids);
    }

    private static List<Integer> layoutIds(Object value) {
        return parseList(value instanceof String ? (String) value : null);
    }

    private static void insertLocalCards(List<Integer> from, List<Integer> into) {
        for (int i = 0; i < from.size(); i++) {
            int id = from.get(i);
            if (custom(id)) into.add(Math.min(i, into.size()), id);
        }
    }

    private static List<Integer> localDefaultsForRestore() {
        synchronized (InfoCardRegistry.class) {
            List<Integer> ids = defaultActive();
            if (!InfoCardRegistry.canPersistLayout()) throw new IllegalStateException();
            return ids;
        }
    }

    public static void restoreLayout(java.util.Map<String, Object> incoming, java.util.Map<String, ?> local) {
        boolean hasIncoming = incoming.containsKey("activePills") || Boolean.TRUE.equals(incoming.get("layoutCustomized"));
        boolean hasLocal = local.containsKey("activePills") || Boolean.TRUE.equals(local.get("layoutCustomized"));
        Object selected = incoming.get("lastActivePillId");
        if (selected instanceof Integer && custom((int) selected)) incoming.remove("lastActivePillId");
        Object previous = local.get("lastActivePillId");
        boolean keepSelection = !incoming.containsKey("lastActivePillId")
                && previous instanceof Integer && custom((int) previous);
        if (!hasIncoming && !hasLocal) {
            if (keepSelection && localDefaultsForRestore().contains(previous)) {
                incoming.put("lastActivePillId", previous);
            }
            return;
        }
        List<Integer> active = hasIncoming ? layoutIds(incoming.get("activePills")) : defaultActive();
        List<Integer> hidden = hasIncoming ? layoutIds(incoming.get("hiddenPills")) : new ArrayList<>();
        active.removeIf(InfoCardsConfig::custom);
        hidden.removeIf(InfoCardsConfig::custom);
        List<Integer> localActive = hasLocal ? layoutIds(local.get("activePills")) : localDefaultsForRestore();
        List<Integer> localHidden = layoutIds(local.get("hiddenPills"));
        insertLocalCards(localActive, active);
        insertLocalCards(localHidden, hidden);
        if (keepSelection && active.contains(previous)) {
            incoming.put("lastActivePillId", previous);
        }
        incoming.put("activePills", serializeList(active));
        incoming.put("hiddenPills", serializeList(hidden));
        incoming.put("layoutCustomized", true);
    }

    private static List<Integer> parseList(String s) {
        ArrayList<Integer> out = new ArrayList<>();
        if (s == null) return out;
        s = s.replace("[", "").replace("]", "").trim();
        if (s.isEmpty()) return out;
        LinkedHashSet<Integer> seen = new LinkedHashSet<>();
        for (String part : s.split(",")) {
            part = part.trim();
            if (part.isEmpty()) continue;
            try {
                seen.add(Integer.parseInt(part));
            } catch (NumberFormatException ignore) {
            }
        }
        out.addAll(seen);
        return out;
    }

    private static String serializeList(List<Integer> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    static void notifyLayoutChanged() {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsLayoutChanged));
    }

    static void notifyColorModeChanged() {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsColorModeChanged));
    }

    static void notifySettingsChanged(int... pillIds) {
        final Object[] args = new Object[pillIds.length];
        for (int i = 0; i < pillIds.length; i++) args[i] = pillIds[i];
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsSettingsChanged, args));
    }

    private InfoCardsConfig() {}
}
