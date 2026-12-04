/* Modifications Copyright (C) 2026 Ettacent */

package com.exteragram.messenger.preferences.utils;

import java.util.HashMap;
import java.util.Map;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.UItem;

public class SettingsRegistry {

    public static class Entry extends app.nimarkogram.messenger.preferences.utils.SettingsRegistry.Entry {}

    public static final Map<Class<?>, Boolean> ayuCategories = new HashMap<>();
    public final Map<String, app.nimarkogram.messenger.preferences.utils.SettingsRegistry.Entry> entriesStringAlias;
    public final Map<Integer, app.nimarkogram.messenger.preferences.utils.SettingsRegistry.Entry> preparedEntries;

    private static final SettingsRegistry INSTANCE = new SettingsRegistry();

    private final app.nimarkogram.messenger.preferences.utils.SettingsRegistry registry;

    private SettingsRegistry() {
        registry = app.nimarkogram.messenger.preferences.utils.SettingsRegistry.getInstance();
        entriesStringAlias = registry.entriesStringAlias;
        preparedEntries = registry.preparedEntries;
    }

    public static SettingsRegistry getInstance() {
        return INSTANCE;
    }

    public void createEntriesIfNeeded() {
        registry.createEntriesIfNeeded();
    }

    public void addLinkAliasForOption(String alias, BaseFragment activity, UItem item) {
        registry.addLinkAliasForOption(alias, activity, item);
    }

    public void addSearchEntry(BaseFragment activity, UItem item) {
        registry.addSearchEntry(activity, item);
    }

    public String getFirstSettingLink(Class<?> fragmentClass, UItem item) {
        return registry.getFirstSettingLink(fragmentClass, item);
    }

    public void onSettingNotFound(BaseFragment activity) {
        registry.onSettingNotFound(activity);
    }

    public static boolean isValidForLinkAliases(UItem item) {
        return app.nimarkogram.messenger.preferences.utils.SettingsRegistry.isValidForLinkAliases(item);
    }

    public static boolean isValidForSearch(UItem item) {
        return app.nimarkogram.messenger.preferences.utils.SettingsRegistry.isValidForSearch(item);
    }
}
